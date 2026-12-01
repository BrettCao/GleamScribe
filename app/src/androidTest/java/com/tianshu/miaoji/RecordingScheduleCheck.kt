package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import java.time.ZonedDateTime

internal object RecordingScheduleCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val result=Bundle();var status=Activity.RESULT_OK
  val prefix="schedule_check_"+java.util.UUID.randomUUID()+"_"
  val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=base.getSharedPreferences(prefix+name,mode)}
  try{
   val stopped=RecordingSession().observe("A",true,false,1000)
   val started=stopped.observe("A",true,true,2000)
   check(!started.sinceDetection&&started.seconds(2000)==0L)
   check(started.observe("A",true,true,5000)===started)
   check(started.seconds(3_663_000)==3661L)
   check(recordingElapsedLabel(3661)=="录音已启动 1小时1分钟1秒")
   check(recordingElapsedLabel(86400)=="录音已启动 24小时0分钟0秒")
   check(started.seconds(1000)==0L)
   val disconnected=started.observe("A",false,false,6000)
   check(disconnected.startedElapsed==null&&disconnected.seconds(7000)==null)
   val reconnected=disconnected.observe("A",true,true,8000)
   check(reconnected.sinceDetection&&reconnected.seconds(9000)==1L)
   val switched=started.observe("B",true,true,9000)
   check(switched.sinceDetection&&switched.seconds(9000)==0L)
   val stoppedAgain=started.observe("A",true,false,10000)
   check(stoppedAgain.startedElapsed==null&&!stoppedAgain.observe("A",true,true,11000).sinceDetection)
   fun at(time:String)=ZonedDateTime.parse("2026-11-10T$time:00+08:00[Asia/Hong_Kong]")
   val day=RecordingWindow(true,540,1080)
   check(!day.active(at("08:59"))&&day.active(at("09:00"))&&day.active(at("17:59"))&&!day.active(at("18:00")))
   check(day.nextBoundary(at("08:59"))==at("09:00"));check(day.nextBoundary(at("09:00"))==at("18:00"))
   check(day.nextBoundary(at("18:00"))!!.toLocalDate().toString()=="2026-11-11")
   val night=RecordingWindow(true,22*60,7*60)
   check(night.active(at("23:00"))&&night.active(at("06:59"))&&!night.active(at("07:00"))&&!night.active(at("12:00")))
   check(night.nextBoundary(at("01:00"))==at("07:00"));check(night.nextBoundary(at("22:00"))!!.hour==7)
   check(RecordingWindow().active(at("00:00"))&&RecordingWindow().active(at("23:59")))
   check(runCatching{RecordingWindow(true,10,10)}.isFailure&&runCatching{RecordingWindow(true,-1,1440)}.isFailure)
   val split=RecordingWindow(true,listOf(RecordingPeriod(540,720),RecordingPeriod(840,1080)))
   check(split.active(at("09:00"))&&!split.active(at("12:00"))&&!split.active(at("13:59"))&&split.active(at("14:00"))&&!split.active(at("18:00")))
   check(split.nextBoundary(at("12:00"))==at("14:00"))
   val overlap=RecordingWindow(true,listOf(RecordingPeriod(540,900),RecordingPeriod(720,1080)))
   check(overlap.active(at("15:00"))&&overlap.nextBoundary(at("09:00"))==at("18:00"))
   val adjacent=RecordingWindow(true,listOf(RecordingPeriod(540,720),RecordingPeriod(720,1080)))
   check(adjacent.active(at("12:00"))&&adjacent.nextBoundary(at("09:00"))==at("18:00"))
   val midnight=RecordingWindow(true,listOf(RecordingPeriod(1320,120),RecordingPeriod(60,420)))
   check(midnight.active(at("00:00"))&&midnight.active(at("02:00"))&&!midnight.active(at("07:00")))
   check(midnight.nextBoundary(at("23:00"))!!.hour==7)
   val full=RecordingWindow(true,listOf(RecordingPeriod(0,720),RecordingPeriod(720,0)))
   check(full.nextBoundary(at("11:00"))==null&&full.active(at("00:00"))&&full.active(at("23:59")))
   val empty=RecordingWindow(true,emptyList())
   check(!empty.active(at("12:00"))&&empty.nextBoundary(at("12:00"))==null)
   check(empty.copy(enabled=false).active(at("12:00")))
   check(runCatching{RecordingWindow(true,List(25){RecordingPeriod()})}.isFailure)
   val legacy=org.json.JSONObject().put("version",1).put("allDay",true).put("enabled",true).put("startMinute",1320).put("endMinute",420)
   check(RecordingAutomation.parse(legacy)==RecordingAutomation(true,night))
   val prefs=context.getSharedPreferences("recording_schedule_v1",0)
   prefs.edit().putBoolean("enabled",true).putInt("start",1320).putInt("end",420).commit()
   val store=RecordingScheduleStore(context);check(store.load()==night)
   store.save(split);check(RecordingScheduleStore(context).load()==split)
   val value=RecordingAutomation(true,split);check(RecordingAutomation.parse(value.json())==value)
   for(minutes in listOf(0,10,15,20)){
    val segmented=RecordingAutomation(true,split,minutes)
    check(RecordingAutomation.parse(segmented.json())==segmented)
    store.saveSplitMinutes(minutes);check(RecordingScheduleStore(context).loadSplitMinutes()==minutes)
   }
   check(RecordingAutomation.parse(value.json().apply{remove("splitMinutes")}).splitMinutes==0)
   check(runCatching{RecordingAutomation.parse(value.json().put("splitMinutes",5))}.isFailure)
   val invalid=value.json();invalid.getJSONArray("periods").getJSONObject(0).put("endMinute",540)
   check(runCatching{RecordingAutomation.parse(invalid)}.isFailure)
   store.save(empty);check(store.load()==empty)
   result.putString("stream","\nRecording timer and multi-range schedules: gaps, overlapping/adjacent union, overnight, full-day/empty ranges, next boundaries, legacy migration, v2 JSON and persistence: PASS\n")
  }catch(t:Throwable){status=Activity.RESULT_CANCELED;result.putString("stream","\nRecording schedule FAIL: ${t.javaClass.simpleName}\n")}
  finally{context.getSharedPreferences("recording_schedule_v1",0).edit().clear().commit()}
  return status to result
 }
}
