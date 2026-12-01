package com.tianshu.miaoji

import android.content.Context
import android.util.AtomicFile
import okhttp3.*
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Transcript queue and results are local to the device. */
class SpeechStore(private val context: Context) {
 companion object { private val fileLock=Any() }
 private val prefs=context.getSharedPreferences("speech_v1",0)
 fun pending(key:String){require(key.matches(Regex("[0-9a-f]{64}")));if(hasTranscript(key))clearPending(key) else prefs.edit().putBoolean("pending_$key",true).apply()}
 fun clearPending(key:String){prefs.edit().remove("pending_$key").apply()}
 fun isPending(key:String)=prefs.getBoolean("pending_$key",false)
 fun hasTranscript(key:String)=TranscriptContent.complete(read(key))
 fun needsTranscription(key:String):Boolean {if(!isPending(key))return false;if(hasTranscript(key)){clearPending(key);return false};return true}
 fun summaryText(key:String):String {
  val text=TranscriptContent.text(read(key))
  check(text.isNotBlank()){"尚无可总结的转写原文，请先识别录音"}
  clearPending(key)
  return text
 }
 private fun file(key:String):AtomicFile {require(key.matches(Regex("[0-9a-f]{64}")));val dir=File(context.filesDir,"transcripts");check(dir.exists()||dir.mkdirs());return AtomicFile(File(dir,"$key.json"))}
 fun read(key:String):JSONObject?=synchronized(fileLock){runCatching{file(key).openRead().use{JSONObject(it.bufferedReader().readText())}}.getOrNull()}
 fun write(key:String,json:JSONObject)=synchronized(fileLock){val f=file(key);val out=f.startWrite();try{out.write(json.toString().toByteArray(Charsets.UTF_8));f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}}
 fun update(key:String,change:(JSONObject)->Unit)=synchronized(fileLock){val json=read(key)?:error("转写原文不存在");change(json);write(key,json)}
 fun remove(key:String)=synchronized(fileLock){file(key).delete();SpeechTaskJournal(context,key).remove();clearPending(key)}
}

/** Upload to private COS, then retrieve the durable job owned by the Go backend. */
object VolcSpeech {
 private val client by lazy{OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).build()}
 internal fun transcribe(context:Context,account:AccountClient,recording:MicManager.Recording,format:String="ogg",onTransfer:(String)->Unit={},force:Boolean=false,progress:(JSONObject)->Unit):JSONObject {
  val audio=File(recording.localPath?:error("录音尚未同步"))
  require(audio.isFile&&VolcFileSpeech.eligible(audio.length(),recording.durationMs,format)){"音频大小或时长超出支持范围（最多 100MB、2小时）"}
  val channels=if(format=="ogg")OggOpusInputStream(audio.inputStream()).use{it.channels} else 1
  val storage=CosAudioStorage(account,client)
  val owner=recording.storageKey.takeIf{it.matches(Regex("[0-9a-f]{64}"))}?:"voice-"+java.security.MessageDigest.getInstance("SHA-256").digest(CosAudioStorage.md5(audio,format).toByteArray()).joinToString(""){"%02x".format(it)}
  val journal=SpeechTaskJournal(context,owner)
  var state=journal.read()?:JSONObject()
  if(force&&(state.has("response")||state.optBoolean("failed"))){
   if(state.optString("backendUrl")==account.backendUrl)state.optJSONObject("ticket")?.let{runCatching{storage.remove(it)}}
   journal.remove();state=JSONObject()
  }
  state.optJSONObject("response")?.let{if(TranscriptContent.complete(it)){progress(it);return it}}
  check(account.backendUrl.isNotEmpty()){"请先在设置 → 服务配置中填写后端地址"}
  val volcApiKey=ServiceSettingsStore(context).volcApiKey(account.backendUrl)
  if(state.optString("backendUrl")!=account.backendUrl)state=JSONObject().put("backendUrl",account.backendUrl)
  val ticket=state.optJSONObject("ticket")?:run{
   onTransfer("正在准备音频")
   val uploaded=storage.upload(audio,format,CosAudioStorage.md5(audio,format),volcApiKey.isNotEmpty(),onTransfer)
   state.put("ticket",uploaded);journal.write(state);uploaded
  }
  try{
   val result=VolcFileSpeech.transcribe(AccountSpeechTaskAPI(account,volcApiKey),ticket,recording.durationMs,channels,onTransfer)
   state.put("response",result);journal.write(state)
   progress(result);return result
  }catch(e:VolcFileSpeech.TaskFailed){state.put("failed",true);journal.write(state);throw e}
  catch(e:AccountClient.ApiError){
   if(e.code !in setOf("audio_expired","audio_missing","not_found"))throw e
   state.put("failed",true);journal.write(state);throw VolcFileSpeech.TaskFailed(e.code)
  }
 }
}
