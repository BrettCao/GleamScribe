package com.tianshu.miaoji

import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal interface SpeechTaskAPI {
 fun start(ticket:JSONObject,channels:Int,duration:Long)
 fun query(ticket:JSONObject):JSONObject
}
internal class AccountSpeechTaskAPI(private val account:AccountClient,private val volcApiKey:String):SpeechTaskAPI {
 override fun start(ticket:JSONObject,channels:Int,duration:Long){account.startSpeechTask(ticket.getString("id"),ticket.getString("deleteToken"),channels,duration,volcApiKey)}
 override fun query(ticket:JSONObject)=account.speechTask(ticket.getString("id"),ticket.getString("deleteToken"))
}
/** The Go server owns submission and durable Volcengine polling; the App only reads its job. */
internal object VolcFileSpeech {
 class TaskFailed(val code:String):IOException(when(code){
  "auth_denied"->"录音文件识别 2.0 鉴权失败或权限未开通"
  "asr_key_unavailable"->"后端无法读取任务密钥，请检查服务配置后重试"
  "45000151"->"音频格式校验未通过，请重新同步录音后重试（$code）"
  "45000002"->"音频内容为空（$code）"
  "processing_timeout"->"识别处理超时，请重新识别"
  "audio_expired","audio_missing","not_found"->"语音任务已失效，请重试以重新上传"
  else->"录音文件识别任务失败（${code.ifBlank{"未知"}}）"
 })
 fun eligible(bytes:Long,duration:Long,format:String)=format in listOf("ogg","pcm")&&duration in 1..AudioContinuation.MAX_DURATION_MS&&bytes in 1..(AudioContinuation.MAX_BYTES-if(format=="pcm")44 else 0)
 fun transcribe(api:SpeechTaskAPI,ticket:JSONObject,duration:Long,channels:Int,status:(String)->Unit,pause:(Long)->Unit={Thread.sleep(it)},maxWaitMs:Long=21_600_000):JSONObject {
  api.start(ticket,channels,duration) // Idempotent at the backend, including App restart/retry.
  val started=System.nanoTime();var elapsed=0L;var errors=0
  while(elapsed<maxWaitMs){
   val task=try{api.query(ticket).also{errors=0}}catch(e:IOException){if(++errors>=3)throw e;status("网络暂不可用，正在读取任务状态");pause(5000);elapsed+=5000;continue}
   when(task.optString("status")){
    "done"->{val result=task.getJSONObject("response");check(TranscriptContent.complete(result)){"识别服务没有返回完整结果"};return result}
    "failed","cancelled"->throw TaskFailed(task.optString("code").ifBlank{task.optString("status")})
    "queued"->status("识别任务等待处理")
    "submitting"->status("正在提交识别任务")
    "processing"->status(if(task.optString("code")=="20000002")"识别任务排队中" else "正在识别音频")
    else->throw IOException("识别任务状态无效")
   }
   val wait=if(elapsed<60000)5000L else 10000L
   pause(wait);elapsed=maxOf(elapsed+wait,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started))
  }
  throw IOException("识别仍在处理中，稍后重试将继续读取原任务")
 }
}
