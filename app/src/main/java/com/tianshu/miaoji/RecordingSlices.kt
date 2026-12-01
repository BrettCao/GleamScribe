package com.tianshu.miaoji

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class RecordingSlice(val key:String,val session:String,val index:Int,val hasNext:Boolean)

/** Links only files observed across an actual automatic stop/start boundary, never sync timestamps. */
internal class RecordingSlices(context:Context){
 companion object { private val lock=Any() }
 private val prefs=context.getSharedPreferences("recording_slices_v1",0)
 private fun device(value:String):JSONObject?=prefs.getString("device_$value",null)?.let{runCatching{JSONObject(it)}.getOrNull()}
 fun entry(key:String):RecordingSlice?=synchronized(lock){prefs.getString("entry_$key",null)?.let{runCatching{val o=JSONObject(it);RecordingSlice(key,o.getString("session"),o.getInt("index"),o.getBoolean("next"))}.getOrNull()}}
 fun members(slice:RecordingSlice):List<RecordingSlice> = synchronized(lock){
  prefs.all.keys.filter{it.startsWith("entry_")}.mapNotNull{entry(it.removePrefix("entry_"))}.filter{it.session==slice.session}.sortedBy{it.index}
 }
 private fun putEntry(edit:android.content.SharedPreferences.Editor,key:String,session:String,index:Int,next:Boolean){
  edit.putString("entry_$key",JSONObject().put("session",session).put("index",index).put("next",next).toString())
 }
 fun captureCut(device:String,before:List<MicManager.Recording>,after:List<MicManager.Recording>,minutes:Int,restarted:Boolean)=synchronized(lock){
  val previous=device(device)
  val beforeIds=before.map{it.id}.toSet()
  val minimum=(minutes*60_000L-30_000).coerceAtLeast(1000)
  val eligible=after.filter{it.durationMs>=minimum&&entry(it.storageKey)==null}
  val fresh=eligible.filter{it.id !in beforeIds}
  // An in-progress file may already be listed. Only the newest pre-cut file can be that file.
  val latestBefore=before.maxWithOrNull(compareBy<MicManager.Recording>{it.deviceTimestamp}.thenBy{it.id})
  val ended=if(fresh.size==1)fresh.single() else if(fresh.isEmpty())eligible.singleOrNull{it.id==latestBefore?.id} else null
  if(ended==null)return@synchronized false
  val current=previous?.takeIf{!it.optBoolean("closed")&&!it.optBoolean("ending")}?:JSONObject().put("session",UUID.randomUUID().toString()).put("members",JSONArray())
  val keys=current.getJSONArray("members");val index=keys.length();keys.put(ended.storageKey)
  val next=after.filter{it.id!=ended.id&&it.deviceTimestamp>ended.deviceTimestamp&&it.durationMs<minimum}.minByOrNull{it.deviceTimestamp}
  current.put("baseline",JSONArray(after.map{it.id})).put("nextId",next?.id?:"").put("lastTime",ended.deviceTimestamp).put("lastDuration",ended.durationMs)
   .put("closed",!restarted).put("ending",false)
  val edit=prefs.edit();putEntry(edit,ended.storageKey,current.getString("session"),index,restarted)
  check(edit.putString("device_$device",current.toString()).commit()){"切片关联保存失败"}
  true
 }
 fun end(device:String)=synchronized(lock){
  val current=device(device)?:return@synchronized
  if(!current.optBoolean("closed"))check(prefs.edit().putString("device_$device",current.put("ending",true).toString()).commit())
 }
 /** Resolve the final file only after a real recording stop, before exposing/syncing its catalog. */
 fun catalog(device:String,files:List<MicManager.Recording>)=synchronized(lock){
  val current=device(device)?:return@synchronized false
  if(current.optBoolean("closed")||!current.optBoolean("ending"))return@synchronized false
  val baseline=current.optJSONArray("baseline")?:JSONArray();val ids=(0 until baseline.length()).map{baseline.getString(it)}.toSet()
  val possible=files.filter{it.durationMs>0&&entry(it.storageKey)==null}
  val final=possible.firstOrNull{it.id==current.optString("nextId").takeIf(String::isNotBlank)}?:
   possible.filter{it.id !in ids&&(current.optLong("lastTime")==0L||it.deviceTimestamp>current.optLong("lastTime"))}.minByOrNull{it.deviceTimestamp}
   ?:return@synchronized false
  val keys=current.getJSONArray("members");val index=keys.length();keys.put(final.storageKey)
  val edit=prefs.edit();putEntry(edit,final.storageKey,current.getString("session"),index,false)
  check(edit.putString("device_$device",current.put("closed",true).put("ending",false).toString()).commit())
  true
 }
}

