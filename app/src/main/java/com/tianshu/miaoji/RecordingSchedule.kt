package com.tianshu.miaoji

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.json.JSONArray
import java.time.ZonedDateTime

internal data class RecordingPeriod(val start:Int=9*60,val end:Int=18*60){
 init{require(start in 0..1439&&end in 0..1439&&start!=end){"开始和结束时间不能相同"}}
 fun contains(minute:Int)=if(start<end)minute>=start&&minute<end else minute>=start||minute<end
 fun summary()="${RecordingWindow.time(start)}–${RecordingWindow.time(end)}"+(if(start>end)"（次日）" else "")
 fun json()=JSONObject().put("startMinute",start).put("endMinute",end)
}
internal data class RecordingWindow(val enabled:Boolean=false,val periods:List<RecordingPeriod> = listOf(RecordingPeriod())){
 constructor(enabled:Boolean,start:Int,end:Int):this(enabled,listOf(RecordingPeriod(start,end)))
 init{require(periods.size<=24){"最多可设置 24 个时间段"}}
 fun active(now:ZonedDateTime)=!enabled||periods.any{it.contains(now.hour*60+now.minute)}
 fun nextBoundary(now:ZonedDateTime):ZonedDateTime? {
  if(!enabled)return null
  // Only schedule union edges: overlapping/adjacent ranges never stop recording.
  val boundaries=periods.flatMap{listOf(it.start,it.end)}.distinct().filter{minute->periods.any{it.contains(minute)}!=periods.any{it.contains((minute+1439)%1440)}}
  return boundaries.flatMap{minute->(0L..2L).map{day->now.toLocalDate().plusDays(day).atTime(minute/60,minute%60).atZone(now.zone)}}.filter{it.isAfter(now)}.minByOrNull{it.toInstant()}
 }
 fun summary()=if(!enabled)"全天" else when(periods.size){0->"未设置时间段";1->periods.single().summary();else->"每天 ${periods.size} 个时间段"}
 fun json()=JSONObject().put("version",2).put("enabled",enabled).put("periods",JSONArray().apply{periods.forEach{put(it.json())}})
 companion object{
  fun time(minute:Int)="%02d:%02d".format(java.util.Locale.ROOT,minute/60,minute%60)
  fun parse(json:JSONObject):RecordingWindow=when(json.getInt("version")){
   1->RecordingWindow(json.getBoolean("enabled"),json.getInt("startMinute"),json.getInt("endMinute"))
   2->{val list=json.getJSONArray("periods");require(list.length()<=24){"最多可设置 24 个时间段"};RecordingWindow(json.getBoolean("enabled"),List(list.length()){i->val period=list.getJSONObject(i);RecordingPeriod(period.getInt("startMinute"),period.getInt("endMinute"))})}
   else->error("录音时段配置版本不支持")
  }
 }
}
internal data class RecordingAutomation(val allDay:Boolean,val window:RecordingWindow,val splitMinutes:Int=0){
 init{require(splitMinutes in listOf(0,10,15,20)){"不支持的录音切割时长"}}
 fun json()=window.json().put("allDay",allDay).put("splitMinutes",splitMinutes)
 companion object{fun parse(json:JSONObject):RecordingAutomation {
  return RecordingAutomation(json.getBoolean("allDay"),RecordingWindow.parse(json),json.optInt("splitMinutes",0))
 }}
}
internal class RecordingScheduleStore(context:Context){
 private val prefs=context.getSharedPreferences("recording_schedule_v1",0)
 fun load()=runCatching{prefs.getString("config",null)?.let{RecordingWindow.parse(JSONObject(it))}?:RecordingWindow(prefs.getBoolean("enabled",false),prefs.getInt("start",540),prefs.getInt("end",1080))}.getOrDefault(RecordingWindow())
 fun save(window:RecordingWindow){check(prefs.edit().putString("config",window.json().toString()).commit()){"录音时段保存失败"}}
 fun loadSplitMinutes()=prefs.getInt("splitMinutes",0).takeIf{it in listOf(0,10,15,20)}?:0
 fun saveSplitMinutes(value:Int){require(value in listOf(0,10,15,20));check(prefs.edit().putInt("splitMinutes",value).commit()){"录音切割设置保存失败"}}
}
internal object RecordingAlarms {
 private var lastAt=0L;private var lastExact=false
 fun exactAllowed(context:Context)=Build.VERSION.SDK_INT<31||context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
 @Synchronized fun update(context:Context,force:Boolean=false){
  val alarm=context.getSystemService(AlarmManager::class.java)
  val intent=PendingIntent.getBroadcast(context,7401,Intent(context,RecordingScheduleReceiver::class.java).setAction("com.tianshu.miaoji.RECORDING_BOUNDARY"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val window=RecordingScheduleStore(context).load()
  val enabled=context.getSharedPreferences("all_day_v1",0).getBoolean("enabled",false)&&window.enabled&&context.getSharedPreferences("device_v1",0).getString("address","").orEmpty().isNotEmpty()
  if(!enabled){alarm.cancel(intent);lastAt=0;return}
  val next=window.nextBoundary(ZonedDateTime.now())
  if(next==null){alarm.cancel(intent);lastAt=0;return}
  val at=next.toInstant().toEpochMilli();val exact=exactAllowed(context)
  if(!force&&at==lastAt&&exact==lastExact)return
  if(exact){try{alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,intent)}catch(_:SecurityException){alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,intent)}}
  else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,intent)
  lastAt=at;lastExact=exact
 }
}
class RecordingScheduleReceiver:BroadcastReceiver(){
 override fun onReceive(context:Context,intent:Intent?){
  if(intent?.action==RecordingSplitAlarm.ACTION){
   val saved=context.getSharedPreferences("device_v1",0).getString("address","").orEmpty()
   if(saved.isNotEmpty())runCatching{ContextCompat.startForegroundService(context,Intent(context,MicForegroundService::class.java).setAction("recording_split"))}
   return
  }
  RecordingAlarms.update(context,true)
  val enabled=context.getSharedPreferences("all_day_v1",0).getBoolean("enabled",false)
  val saved=context.getSharedPreferences("device_v1",0).getString("address","").orEmpty()
  if(enabled&&saved.isNotEmpty())runCatching{ContextCompat.startForegroundService(context,Intent(context,MicForegroundService::class.java).setAction("recording_schedule"))}
 }
}
