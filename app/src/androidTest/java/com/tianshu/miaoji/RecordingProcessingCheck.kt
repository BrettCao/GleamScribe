package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Isolated queue test: no real audio, credentials, Agent requests or notifications. */
internal object RecordingProcessingCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val result=Bundle();val prefix="processing_check_${UUID.randomUUID()}_"
  val dir=File(base.cacheDir,prefix).apply{mkdirs()};val prefs=mutableSetOf<String>()
  val context=object:ContextWrapper(base){
   override fun getFilesDir()=dir
   override fun getSharedPreferences(name:String,mode:Int):SharedPreferences{prefs.add(prefix+name);return base.getSharedPreferences(prefix+name,mode)}
  }
  context.getSharedPreferences("notification_settings_v1",0).edit().putBoolean("master",false).commit()
  fun recording(letter:Char)=MicManager.Recording("test-$letter",1000,System.currentTimeMillis(),File(dir,"$letter.ogg").apply{writeBytes(byteArrayOf(1))}.absolutePath,letter.toString().repeat(64))
  fun await(predicate:()->Boolean){val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);while(!predicate()){check(System.nanoTime()<until){"Queue did not reach expected state"};Thread.sleep(20)}}
  val uploads=AtomicInteger();val analyses=AtomicInteger();val entered=CountDownLatch(1);val release=CountDownLatch(1)
  var failSummary=false;var configured=true
  val backend=object:RecordingProcessing.Backend {
   override fun transcribe(recording:MicManager.Recording,force:Boolean,progress:(String)->Unit):JSONObject{
    uploads.incrementAndGet();if(recording.id=="test-a"){entered.countDown();check(release.await(8,TimeUnit.SECONDS))}
    progress("识别中");return JSONObject().put("result",JSONObject().put("text","测试原文"))
   }
   override fun analyze(text:String,referenceMillis:Long):AnalysisResult?{
    analyses.incrementAndGet();if(failSummary)error("test failure");if(!configured)return null
    return AnalysisResult("测试摘要",emptyList(),listOf(ProposedEvent("测试待办",null,false)),meeting=JSONObject().put("title","测试标题"))
   }
  }
  val fakeAudio=object:AudioPreparation {
   override fun inspect(recording:MicManager.Recording)=AudioSliceInfo(File(recording.localPath!!).length(),recording.durationMs,recording.id=="slice-d")
   override fun merge(recordings:List<MicManager.Recording>,progress:(String)->Unit):MicManager.Recording? {
    if(recordings.singleOrNull()?.id=="test-0")return null
    if(recordings.size==1)return recordings.single()
    check(recordings.map{it.id}==listOf("slice-d","slice-e"))
    return MicManager.Recording("merged-d-e",recordings.sumOf{it.durationMs},recordings.first().timestamp,File(dir,"merged.ogg").apply{writeBytes(byteArrayOf(1,2))}.absolutePath,"f".repeat(64))
   }
  }
  var processor:RecordingProcessing?=null;var restarted:RecordingProcessing?=null
  try{
   val a=recording('a');val b=recording('b');val store=SpeechStore(context)
   processor=RecordingProcessing(context,backend,fakeAudio);val queue=processor
   val waiting=MicManager.Recording("deferred-sync",1000,System.currentTimeMillis(),null,"9".repeat(64))
   queue.transfer(waiting,"等待录音结束后同步")
   check(queue.states.value[waiting.storageKey]?.stage=="waiting_sync"&&queue.states.value[waiting.storageKey]?.active==false)
   check(uploads.get()==0&&analyses.get()==0){"Deferred BLE sync must not start cloud processing"}
   queue.transfer(waiting,"同步中 20%")
   check(queue.states.value[waiting.storageKey]?.active==true)
   queue.transfer(waiting,"同步失败 · 校验错误")
   check(queue.states.value[waiting.storageKey]?.stage=="sync_failed"&&queue.states.value[waiting.storageKey]?.active==false)
   queue.forget(waiting.storageKey)
   store.pending(a.storageKey);queue.enqueue(a);check(entered.await(5,TimeUnit.SECONDS))
   repeat(3){queue.enqueue(a)};queue.enqueue(b)
   check(queue.states.value[a.storageKey]?.stage=="transcribing")
   check(queue.states.value[b.storageKey]?.stage=="queued_transcript")
   // No screen, collector or Activity is attached; both tasks must still finish.
   release.countDown();await{queue.states.value[b.storageKey]?.stage=="complete"}
   check(uploads.get()==2&&analyses.get()==2)
   check(store.read(a.storageKey)?.optJSONObject("meeting_analysis")?.optString("title")=="测试标题")
   check(store.read(a.storageKey)?.optBoolean("analysis_unread")==true)
   check(SuggestionStore(context).list().size==2)
   val blank=recording('0');store.pending(blank.storageKey);queue.enqueue(blank);await{queue.states.value[blank.storageKey]?.stage=="no_speech"}
   check(uploads.get()==2&&analyses.get()==2&&store.read(blank.storageKey)?.optBoolean("audio_blank")==true&&!store.needsTranscription(blank.storageKey)){"Blank audio reached cloud/Agent"}
   store.pending(blank.storageKey);queue.enqueue(blank);Thread.sleep(60);check(uploads.get()==2&&!store.needsTranscription(blank.storageKey)){"Blank file uploaded again"}
   failSummary=true;queue.enqueue(a,summaryOnly=true,reanalyze=true);await{queue.states.value[a.storageKey]?.stage=="failed_summary"}
   check(uploads.get()==2);failSummary=false;queue.retry(a);await{queue.states.value[a.storageKey]?.stage=="complete"};check(uploads.get()==2)
   configured=false;queue.enqueue(a,summaryOnly=true,reanalyze=true);await{queue.states.value[a.storageKey]?.stage=="unconfigured"}
   configured=true;queue.retry(a);await{queue.states.value[a.storageKey]?.stage=="complete"};check(uploads.get()==2)
   queue.close();processor=null
   // Simulate a process exiting after transcript save while summary was running.
   val saved=JSONObject(context.getSharedPreferences("recording_processing_v1",0).getString(a.storageKey,null)!!)
   saved.put("stage","summarizing");context.getSharedPreferences("recording_processing_v1",0).edit().putString(a.storageKey,saved.toString()).commit()
   restarted=RecordingProcessing(context,backend,fakeAudio);val resumed=restarted
   await{resumed.states.value[a.storageKey]?.stage=="complete"};check(uploads.get()==2)
   val c=recording('c');val gate=CountDownLatch(1);val blocked=CountDownLatch(1)
   val delayed=RecordingProcessing(context,object:RecordingProcessing.Backend{
    override fun transcribe(recording:MicManager.Recording,force:Boolean,progress:(String)->Unit):JSONObject{blocked.countDown();check(gate.await(5,TimeUnit.SECONDS));return JSONObject().put("result",JSONObject().put("text","已删除"))}
    override fun analyze(text:String,referenceMillis:Long):AnalysisResult?=error("Deleted task must not summarize")
   },fakeAudio)
   try{delayed.enqueue(c);check(blocked.await(5,TimeUnit.SECONDS));delayed.forget(c.storageKey);File(c.localPath!!).delete();store.remove(c.storageKey);gate.countDown();Thread.sleep(150);check(store.read(c.storageKey)==null&&!delayed.states.value.containsKey(c.storageKey))}finally{gate.countDown();delayed.close()}
   resumed.close();restarted=null
   val cuts=RecordingSlices(context);val device="test-device"
   val stamp=946684800000L // Device clock is wrong, but cut identity must remain correct.
   val d=MicManager.Recording("slice-d",600000,stamp,File(dir,"d.ogg").apply{writeBytes(byteArrayOf(1))}.absolutePath,"d".repeat(64))
   val e=MicManager.Recording("slice-e",10000,stamp+600000,File(dir,"e.ogg").apply{writeBytes(byteArrayOf(1))}.absolutePath,"e".repeat(64))
   check(cuts.captureCut(device,emptyList(),listOf(d),10,true));check(cuts.entry(d.storageKey)?.hasNext==true)
   val groupUploads=AtomicInteger();val groupAnalyses=AtomicInteger()
   val groupBackend=object:RecordingProcessing.Backend{
    override fun transcribe(recording:MicManager.Recording,force:Boolean,progress:(String)->Unit):JSONObject{
     check(recording.id=="merged-d-e"&&File(recording.localPath!!).length()==2L){"Must upload one merged audio file"};groupUploads.incrementAndGet();val end=recording.durationMs-100
     return JSONObject().put("result",JSONObject().put("text","slice-d\nslice-e").put("utterances",org.json.JSONArray().put(JSONObject().put("text","slice-d\nslice-e").put("start_time",end-500).put("end_time",end))))
    }
    override fun analyze(text:String,referenceMillis:Long):AnalysisResult{
     groupAnalyses.incrementAndGet();check(text=="slice-d\nslice-e"){"Slices must be combined in recording order"}
     return AnalysisResult("连续讲话的合并总结",emptyList(),emptyList(),meeting=JSONObject().put("title","合并会议"))
    }
   }
   processor=RecordingProcessing(context,groupBackend,fakeAudio);val first=processor
   first.enqueue(d);await{first.states.value[d.storageKey]?.stage=="waiting_slice"}
   check(groupAnalyses.get()==0&&groupUploads.get()==0)
   first.close();processor=null
   restarted=RecordingProcessing(context,groupBackend,fakeAudio);val combinedQueue=restarted
   check(combinedQueue.states.value[d.storageKey]?.stage=="waiting_slice")
   cuts.end(device);check(cuts.catalog(device,listOf(d,e)));check(cuts.entry(e.storageKey)?.hasNext==false)
   combinedQueue.enqueue(e);await{combinedQueue.states.value[e.storageKey]?.stage=="complete"}
   check(groupUploads.get()==1&&groupAnalyses.get()==1)
   val merged=store.read(d.storageKey)!!
   check(merged.getJSONArray("analysis_source_keys").length()==2&&merged.optString("analysis_text")=="slice-d\nslice-e")
   check(RecordingLibrary.ready(true,merged)&&!RecordingLibrary.ready(true,store.read(e.storageKey)))
   check(store.read(e.storageKey)?.optString("analysis_group_owner")==d.storageKey)
   combinedQueue.enqueue(d,summaryOnly=true,reanalyze=true);await{groupAnalyses.get()==2&&combinedQueue.states.value[d.storageKey]?.stage=="complete"};check(groupUploads.get()==1){"Re-summary uploaded again"}
   result.putString("stream","\nApplication queue without UI, deduplication, per-file progress, summary-only retry, missing Agent, restart at summary, suggestions/unread, deletion race, pure-blank zero upload/analysis, tail-voice waiting/restart, final-stop flush and single combined note: PASS\n")
   return Activity.RESULT_OK to result
  }catch(t:Throwable){result.putString("stream","\nRecording processing FAIL: ${t.javaClass.simpleName}: ${t.message}\n${t.stackTrace.take(5).joinToString("\n")}\n${processor?.states?.value}\n${restarted?.states?.value}\n");return Activity.RESULT_CANCELED to result}
  finally{release.countDown();processor?.close();restarted?.close();prefs.toList().forEach{base.getSharedPreferences(it,0).edit().clear().commit()};dir.walkBottomUp().forEach{it.delete()}}
 }
}
