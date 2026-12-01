package com.tianshu.miaoji

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal data class RecordingWorkState(val stage:String,val label:String,val error:String="") {
 val active get()=stage in setOf("syncing","queued_transcript","checking_audio","merging","transcribing","queued_summary","summarizing")
 val canRetry get()=stage in setOf("failed_transcript","failed_summary","unconfigured")
}

/** One application-owned queue. No Activity, navigation, dialog or Compose scope owns its work. */
internal class RecordingProcessing(private val context:Context,private val backend:Backend=RealBackend(context),private val audio:AudioPreparation=AudioMedia(context)):AutoCloseable {
 internal interface Backend {
  fun transcribe(recording:MicManager.Recording,force:Boolean,progress:(String)->Unit):JSONObject
  /** null means that no usable Agent has been configured. */
  fun analyze(text:String,referenceMillis:Long):AnalysisResult?
 }
 private class RealBackend(private val context:Context):Backend {
  override fun transcribe(recording:MicManager.Recording,force:Boolean,progress:(String)->Unit)=
   VolcSpeech.transcribe(context,AccountClient(context),recording,force=force,onTransfer=progress){}
  override fun analyze(text:String,referenceMillis:Long):AnalysisResult? {
   val store=AgentStore(context);val data=store.load()
   val config=data.configs.firstOrNull{it.id==data.selected}?:return null
   val auth=ChatGptAuth(context)
   if(config.type=="claude"||(config.type=="codex"&&!auth.isConnected(config.id))||
    (config.type!="codex"&&(config.apiKey.isBlank()||config.apiBase.isBlank()||config.model.isBlank())))return null
   val result=AgentClient.analyze(config,text,referenceMillis,if(config.type=="codex")auth.accessToken(config.id) else null)
   store.touchUsed(config.id)
   return result
  }
 }
 private data class Job(val recording:MicManager.Recording,val summaryOnly:Boolean,val force:Boolean=false,val reanalyze:Boolean=false)
 private val lock=Any()
 private val prefs=context.getSharedPreferences("recording_processing_v1",0)
 private val speech=SpeechStore(context)
 private val infoPrefs=context.getSharedPreferences("recording_audio_info_v1",0)
 private val slices=RecordingSlices(context)
 private val slicePrefs=context.getSharedPreferences("recording_slices_v1",0)
 private val notifications=AppNotifications(context)
 private val executor=Executors.newSingleThreadExecutor()
 private val running=AtomicBoolean()
 private val queue=LinkedHashMap<String,Job>()
 private val owners=HashMap<String,Job>()
 private val _states=MutableStateFlow<Map<String,RecordingWorkState>>(emptyMap())
 val states=_states.asStateFlow()
 private val _revision=MutableStateFlow(0L)
 val revision=_revision.asStateFlow()
 @Volatile private var closed=false
 private val agentPrefs=context.getSharedPreferences("agent_v1",0)
 private val authPrefs=context.getSharedPreferences("chatgpt_oauth_v1",0)
 private val sliceListener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->resumeWaiting()}
 private val configurationListener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->resumeUnconfigured()}

 init {
  synchronized(lock){
   prefs.all.forEach{(key,value)->if(value is String)runCatching{
    val saved=JSONObject(value);val stage=saved.getString("stage")
    val r=MicManager.Recording(saved.getString("id"),saved.optLong("duration"),saved.optLong("timestamp"),saved.optString("path").takeIf{it.isNotEmpty()},key)
    if(available(r)){
     val recover=stage in setOf("queued_transcript","checking_audio","merging","transcribing","queued_summary","summarizing")
     if(recover){val job=Job(r,stage in setOf("queued_summary","summarizing"),saved.optBoolean("force"),saved.optBoolean("reanalyze"));owners[key]=job;queue[key]=job
      publish(key,if(job.summaryOnly)RecordingWorkState("queued_summary","等待总结") else RecordingWorkState("queued_transcript","等待识别"),r,job.force)
     }else publish(key,RecordingWorkState(stage,saved.optString("label"),saved.optString("error")),r)
    }
   }}
  }
  agentPrefs.registerOnSharedPreferenceChangeListener(configurationListener)
  authPrefs.registerOnSharedPreferenceChangeListener(configurationListener)
  slicePrefs.registerOnSharedPreferenceChangeListener(sliceListener)
  resumeUnconfigured();resumeWaiting();schedule()
 }

 private fun available(r:MicManager.Recording)=r.storageKey.matches(Regex("[0-9a-f]{64}"))&&
  !context.getSharedPreferences("recordings_v1",0).getBoolean("hidden_"+r.storageKey,false)&&r.localPath?.let{File(it).isFile}==true

 private fun publish(key:String,state:RecordingWorkState,r:MicManager.Recording?=null,force:Boolean=false){
  _states.value=_states.value+(key to state)
  // Only durable processing stages are saved. BLE progress is transient and restored by discovery.
  if(r!=null)prefs.edit().putString(key,JSONObject().put("id",r.id).put("path",r.localPath).put("duration",r.durationMs)
   .put("timestamp",r.timestamp).put("stage",state.stage).put("label",state.label).put("error",state.error).put("force",force).put("reanalyze",owners[key]?.reanalyze==true).toString()).apply()
 }
 fun transfer(recording:MicManager.Recording,status:String){synchronized(lock){
  if(!recording.storageKey.matches(Regex("[0-9a-f]{64}")))return
  if(context.getSharedPreferences("recordings_v1",0).getBoolean("hidden_"+recording.storageKey,false))return
  publish(recording.storageKey,RecordingWorkState(when{status.startsWith("等待录音结束") -> "waiting_sync";status.startsWith("同步失败") -> "sync_failed";else -> "syncing"},status))
 }}
 fun reconcile(recordings:List<MicManager.Recording>){recordings.filter{available(it)&&speech.needsTranscription(it.storageKey)}.forEach{
  if(states.value[it.storageKey]?.stage !in setOf("failed_transcript","failed_summary","unconfigured","waiting_slice","no_speech"))enqueue(it)
 };resumeWaiting()}
 fun enqueue(recording:MicManager.Recording,summaryOnly:Boolean=false,force:Boolean=false,reanalyze:Boolean=false){
  synchronized(lock){
   if(closed||!available(recording))return
   // Terminal state is visible before the worker's finally block runs. A retry
   // in that interval must replace its owner rather than being silently lost.
   if(owners.containsKey(recording.storageKey)&&states.value[recording.storageKey]?.active!=false)return
   if(!summaryOnly&&!force){val saved=speech.read(recording.storageKey);val blank=saved?.optBoolean("audio_blank")==true||
    saved?.optString("analysis_group_owner")?.takeIf{it.isNotBlank()}?.let{speech.read(it)?.optBoolean("audio_blank")}==true
    if(blank){speech.clearPending(recording.storageKey);publish(recording.storageKey,RecordingWorkState("no_speech","纯空白 · 已跳过"),recording);return}
   }
   if(!summaryOnly&&!force&&speech.hasTranscript(recording.storageKey)){
    if(speech.read(recording.storageKey)?.has("meeting_analysis")==true){speech.clearPending(recording.storageKey);publish(recording.storageKey,RecordingWorkState("complete","已完成"),recording);return}
   }
   val job=Job(recording,summaryOnly,force,reanalyze);owners[recording.storageKey]=job;queue[recording.storageKey]=job
   publish(recording.storageKey,if(summaryOnly)RecordingWorkState("queued_summary","等待总结") else RecordingWorkState("queued_transcript","等待识别"),recording,force)
  }
  schedule()
 }
 fun retry(recording:MicManager.Recording){val stage=states.value[recording.storageKey]?.stage
  enqueue(recording,summaryOnly=stage in setOf("failed_summary","unconfigured"),force=stage=="failed_transcript",reanalyze=stage in setOf("failed_summary","unconfigured"))
 }
 fun forget(key:String){synchronized(lock){
  slices.entry(key)?.let{slice->slices.members(slice).filter{it.key!=key}.forEach{member->
   if(_states.value[member.key]?.stage in setOf("waiting_slice","summarizing"))recordingFor(member.key)?.takeIf{available(it)}?.let{publish(it.storageKey,RecordingWorkState("failed_summary","关联切片已删除"),it)}
  }}
  owners.remove(key);queue.remove(key);_states.value=_states.value-key;prefs.edit().remove(key).apply();_revision.value++
 }}
 private fun resumeUnconfigured(){
  prefs.all.forEach{(key,raw)->if(states.value[key]?.stage=="unconfigured"&&raw is String)runCatching{
   val saved=JSONObject(raw);enqueue(MicManager.Recording(saved.getString("id"),saved.optLong("duration"),saved.optLong("timestamp"),saved.getString("path"),key),summaryOnly=true)
  }}
 }
 private fun recordingFor(key:String):MicManager.Recording?=runCatching{
  val saved=context.getSharedPreferences("recordings_v1",0).getString("m_$key",null)?.let{JSONObject(it)}
  if(saved!=null)MicManager.Recording(saved.getString("id"),saved.optLong("duration"),saved.optLong("timestamp"),File(File(context.filesDir,"recordings"),"$key.ogg").absolutePath,key)
  else prefs.getString(key,null)?.let{JSONObject(it)}?.let{MicManager.Recording(it.getString("id"),it.optLong("duration"),it.optLong("timestamp"),it.getString("path"),key)}
 }.getOrNull()
 private fun audioInfo(key:String):AudioSliceInfo?=runCatching{
  val r=recordingFor(key)?:return null;val file=File(r.localPath?:return null)
  val json=infoPrefs.getString(key,null)?.let{JSONObject(it)}?:return null
  if(json.optString("signature")!="${file.length()}:${file.lastModified()}")return null
  AudioSliceInfo(json.getLong("bytes"),json.getLong("duration"),json.getBoolean("voice"))
 }.getOrNull()
 private fun inspect(recording:MicManager.Recording):AudioSliceInfo {
  audioInfo(recording.storageKey)?.let{return it}
  val value=audio.inspect(recording);check(AudioContinuation.valid(value)){"音频超过 100MB 或 2 小时，请先切割"}
  val file=File(recording.localPath!!)
  infoPrefs.edit().putString(recording.storageKey,JSONObject().put("bytes",value.bytes).put("duration",value.durationMs).put("voice",value.tailVoice).put("signature","${file.length()}:${file.lastModified()}").toString()).commit()
  return value
 }
 private fun groupKeys(r:MicManager.Recording,inspectMissing:Boolean=false):List<String>? {
  val slice=slices.entry(r.storageKey)?:return if(audioInfo(r.storageKey)!=null)listOf(r.storageKey) else null
  return AudioContinuation.group(slice,slices.members(slice)){key->audioInfo(key)?:
   if(inspectMissing)recordingFor(key)?.takeIf(::available)?.let(::inspect) else null}
 }
 fun resumeWaiting(){
  if(closed)return
  states.value.filterValues{it.stage=="waiting_slice"}.keys.forEach{key->recordingFor(key)?.let{r->
   if(available(r)&&runCatching{groupKeys(r)}.getOrNull()!=null)enqueue(r)
  }}
 }
 private fun sameKeys(json:JSONObject?,field:String,keys:List<String>)=json?.optJSONArray(field)?.let{(0 until it.length()).map{index->it.optString(index)}==keys}==true
 private fun saveFollowers(keys:List<String>){
  keys.drop(1).forEach{key->val json=speech.read(key)?:JSONObject();json.put("analysis_group_owner",keys.first());json.remove("meeting_analysis");json.remove("summary");speech.write(key,json)}
  keys.forEach(speech::clearPending)
 }
 private fun groupStatus(keys:List<String>,stage:String,label:String,error:String=""){
  synchronized(lock){keys.forEach{key->recordingFor(key)?.takeIf{available(it)}?.let{publish(key,RecordingWorkState(stage,label,error),it,owners[key]?.force==true)}}}
 }
 private fun schedule(){if(!closed&&running.compareAndSet(false,true))executor.execute{
  try{while(!closed){val job=synchronized(lock){queue.entries.firstOrNull()?.let{queue.remove(it.key);it.value}}?:break
   process(job)
  }}finally{running.set(false);if(synchronized(lock){queue.isNotEmpty()})schedule()}
 }}
 private fun current(job:Job)=!closed&&owners[job.recording.storageKey]===job&&available(job.recording)
 private fun status(job:Job,state:RecordingWorkState){synchronized(lock){if(current(job))publish(job.recording.storageKey,state,job.recording,job.force)}}
 private fun process(job:Job){
  val r=job.recording;var summaryStage=job.summaryOnly;var analyzingKeys=listOf(r.storageKey)
  try{
   if(!synchronized(lock){current(job)})return
   status(job,RecordingWorkState("checking_audio","检查末尾语音"))
   inspect(r)
   val keys=groupKeys(r,inspectMissing=true)
   if(keys==null){status(job,RecordingWorkState("waiting_slice",if(audioInfo(r.storageKey)?.tailVoice==true)"等待下一段" else "等待关联切片"));return}
   analyzingKeys=keys
   val originals=keys.map{recordingFor(it)?.takeIf(::available)?:error("关联切片不可用，无法合并")}
   val leader=keys.first();var cached=speech.read(leader)
   if(!job.force&&!job.reanalyze&&sameKeys(cached,"analysis_source_keys",keys)&&cached?.has("meeting_analysis")==true){
    synchronized(lock){if(!current(job))return;saveFollowers(keys);_revision.value++}
    groupStatus(keys,"complete",if(keys.size>1)"已合并总结" else "已完成");return
   }
   val recognized=TranscriptContent.complete(cached)&&
    (sameKeys(cached,"recognition_source_keys",keys)||keys.size==1||job.summaryOnly)
   if(!job.summaryOnly&&(job.force||!recognized)){
    groupStatus(keys,"merging",if(keys.size>1)"合并并剪辑空白" else "剪辑空白")
    val merged=audio.merge(originals){groupStatus(keys,"merging",it)}
    if(merged==null){synchronized(lock){
     if(!current(job)||originals.any{!available(it)})return
     speech.write(leader,JSONObject().put("audio_blank",true).put("analysis_source_keys",JSONArray(keys)))
     saveFollowers(keys);groupStatus(keys,"no_speech","纯空白 · 已跳过");_revision.value++
    };return}
    check(merged.durationMs in 1..AudioContinuation.MAX_DURATION_MS&&File(merged.localPath!!).length() in 1..AudioContinuation.MAX_BYTES){"合并音频超过 100MB 或 2 小时"}
    if(!synchronized(lock){current(job)})return
    groupStatus(keys,"transcribing","上传识别中")
    val json=backend.transcribe(merged,job.force){progress->groupStatus(keys,"transcribing",progress)}
    synchronized(lock){
     if(!current(job)||originals.any{!available(it)})return
     json.put("recognition_source_keys",JSONArray(keys)).put("analysis_audio_path",merged.localPath)
      .put("analysis_audio_key",merged.storageKey).put("analysis_audio_duration",merged.durationMs)
     speech.write(leader,json);saveFollowers(keys);_revision.value++
    }
    cached=json
   }
   summaryStage=true
   check(TranscriptContent.complete(cached)){"尚无完整识别结果，不能重新总结"}
   val text=if(cached?.optBoolean("analysis_text_edited")==true)cached.optString("analysis_text") else if(job.summaryOnly&&keys.size>1&&!sameKeys(cached,"recognition_source_keys",keys))cached?.optString("analysis_text").orEmpty() else TranscriptContent.text(cached)
   if(text.isBlank()){groupStatus(keys,"no_speech","未识别到语音");return}
   groupStatus(keys,"summarizing",if(keys.size>1)"合并总结中" else "总结中")
   val reference=originals.first().timestamp.takeIf{it>0}?:r.timestamp
   val result=backend.analyze(text,reference)
   if(result==null){groupStatus(keys,"unconfigured","Agent 未配置");return}
   synchronized(lock){
    if(!current(job)||originals.any{!available(it)})return
    speech.update(leader){json->
     json.remove("analysis_group_owner")
     val body=if(json.optBoolean("analysis_text_edited"))json.optJSONObject("analysis_transcript") else TranscriptContent.result(json)
     json.put("analysis_source_keys",JSONArray(keys)).put("analysis_text",text).put("analysis_transcript",body)
      .put("summary",result.summary).put("topics",JSONArray(result.topics)).put("information",JSONArray(result.information))
      .put("agreements",JSONArray(result.agreements)).put("viewpoints",JSONArray(result.viewpoints))
     result.meeting?.let{json.put("meeting_analysis",it).put("analysis_unread",true).put("analysis_created_at",System.currentTimeMillis())}
    }
    saveFollowers(keys)
    SuggestionStore(context).add(leader,result.events+result.todos.map{ProposedEvent(it,null,false)})
    groupStatus(keys,"complete",if(keys.size>1)"已合并总结" else "已完成");_revision.value++
   }
   notifications.show("analysis")
  }catch(e:Exception){if(synchronized(lock){current(job)}){
   groupStatus(analyzingKeys,if(summaryStage)"failed_summary" else "failed_transcript",if(summaryStage)"总结失败 · 重试" else "音频处理失败 · 重试",e.message?:"处理失败")
  }}
  finally{synchronized(lock){if(owners[r.storageKey]===job)owners.remove(r.storageKey)};resumeWaiting()}
 }
 override fun close(){closed=true;slicePrefs.unregisterOnSharedPreferenceChangeListener(sliceListener);agentPrefs.unregisterOnSharedPreferenceChangeListener(configurationListener);authPrefs.unregisterOnSharedPreferenceChangeListener(configurationListener);executor.shutdownNow()}
}

internal object RecordingProcessingRuntime {
 private var shared:RecordingProcessing?=null
 @Synchronized fun get(context:Context)=shared?:RecordingProcessing(context.applicationContext).also{shared=it}
}
