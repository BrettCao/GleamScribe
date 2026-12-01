package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal object TranscriptCacheCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val result=Bundle();var status=Activity.RESULT_OK
  val prefix="transcript_check_${UUID.randomUUID()}_"
  val dir=File(base.cacheDir,prefix).apply{mkdirs()}
  val context=object:ContextWrapper(base){
   override fun getFilesDir():File=dir
   override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=base.getSharedPreferences(prefix+name,mode)
  }
  val keys=listOf("a".repeat(64),"b".repeat(64),"c".repeat(64))
  val store=SpeechStore(context)
  try{
   val key=keys[0];store.pending(key);check(store.needsTranscription(key))
   val original=JSONObject().put("result",JSONObject().put("text","已保存的转写原文")).put("meeting_analysis",JSONObject().put("title","已有总结"))
   store.write(key,original)
   // Simulate a stale pending flag surviving process death or a duplicate sync callback.
   check(!store.needsTranscription(key)&&!store.isPending(key))
   repeat(3){store.pending(key);check(!store.isPending(key));check(store.summaryText(key)=="已保存的转写原文")}
   check(store.read(key).toString()==original.toString())
   original.getJSONObject("result").put("text","修正后的原文");store.write(key,original)
   check(SpeechStore(context).summaryText(key)=="修正后的原文")
   store.write(keys[1],JSONObject().put("result",JSONObject().put("text","")));store.pending(keys[1]);check(!store.needsTranscription(keys[1]))
   check(runCatching{store.summaryText(keys[1])}.isFailure)
   check(runCatching{store.summaryText(keys[2])}.isFailure&&!store.isPending(keys[2]))
   result.putString("stream","\nTranscript cache: repeated summary reuses latest original, duplicate sync/stale pending skipped, empty final does not reupload, missing original does not enqueue recognition: PASS\n")
  }catch(t:Throwable){status=Activity.RESULT_CANCELED;result.putString("stream","\nTranscript cache FAIL: ${t.javaClass.simpleName}\n")}
  finally{keys.forEach{store.remove(it)};File(dir,"transcripts").delete();dir.delete();context.getSharedPreferences("speech_v1",0).edit().clear().commit()}
  return status to result
 }
}
