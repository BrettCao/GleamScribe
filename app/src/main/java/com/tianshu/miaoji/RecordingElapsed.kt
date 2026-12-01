package com.tianshu.miaoji

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** One continuously observed recording session; never infer duration across a disconnect. */
internal data class RecordingSession(
 val address:String="",val connected:Boolean=false,val recording:Boolean=false,
 val startedElapsed:Long?=null,val sinceDetection:Boolean=false
) {
 fun observe(address:String,connected:Boolean,recording:Boolean,now:Long):RecordingSession {
  if(!connected)return RecordingSession()
  if(!recording)return RecordingSession(address=address,connected=true)
  if(this.connected&&this.recording&&this.address==address&&startedElapsed!=null)return this
  return RecordingSession(address,true,true,now,!this.connected||this.address!=address)
 }
 fun seconds(now:Long):Long?=startedElapsed?.let{(now-it).coerceAtLeast(0)/1000}
}

internal fun recordingElapsedLabel(seconds:Long):String {
 val elapsed=seconds.coerceAtLeast(0)
 return "录音已启动 ${elapsed/3600}小时${elapsed%3600/60}分钟${elapsed%60}秒"
}

@Composable internal fun DeviceRecordingStatus(connected:Boolean,recording:Boolean,status:String,session:RecordingSession){
 var elapsed by remember(session.startedElapsed){mutableLongStateOf(session.seconds(SystemClock.elapsedRealtime())?:0)}
 LaunchedEffect(session){
  if(connected&&recording)while(true){
   val now=SystemClock.elapsedRealtime()
   elapsed=session.seconds(now)?:0
   val start=session.startedElapsed?:now
   delay(1000-(now-start).coerceAtLeast(0)%1000)
  }
 }
 // Reserve identical space in all states, so the device artwork never jumps.
 Column(Modifier.fillMaxWidth().height(44.dp),horizontalAlignment=Alignment.CenterHorizontally){
  Text(if(!connected)status else if(recording)recordingElapsedLabel(elapsed) else "未录音",modifier=Modifier.fillMaxWidth().height(24.dp),textAlign=TextAlign.Center,color=Color(0xff989e99),fontSize=13.sp,maxLines=1)
  if(connected&&recording&&session.sinceDetection)Text("从本次连接检测到录音起计时",fontSize=11.sp,color=Color(0xff989e99),textAlign=TextAlign.Center)
 }
}
