package com.tianshu.miaoji

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun RecordingSplitPage(minutes:Int,cloudStatus:String,resumeEpoch:Int,onChange:(Int)->Unit){
 val context=LocalContext.current
 val exact=remember(resumeEpoch){RecordingAlarms.exactAllowed(context)}
 AgentChoiceList(linkedMapOf("10" to "10 分钟","15" to "15 分钟","20" to "20 分钟","0" to "不拆分"),minutes.toString()){onChange(it.toInt())}
 Text("达到所选时长后，结束当前内录并开始下一段。选择不拆分时保持连续录音。",fontSize=13.sp,color=Color(0xff989e99),modifier=Modifier.padding(horizontal=14.dp,vertical=16.dp))
 Text("请保持手机与麦克风蓝牙连接。重新连接或更改时长后重新计时；停止和重启之间可能有短暂停顿。录音时间段结束时不会开启下一段。",fontSize=12.sp,color=Color(0xff989e99),modifier=Modifier.padding(horizontal=14.dp))
 if(minutes!=0&&!exact&&Build.VERSION.SDK_INT>=31){
  Text("开启闹钟与提醒可改善后台分段准时性，未开启时可能延后。",fontSize=12.sp,color=Color(0xff989e99),modifier=Modifier.padding(horizontal=14.dp,vertical=16.dp))
  OutlinedButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+context.packageName)))}}){Text("去开启",color=Color(0xff1c201d))}
 }
 Text(cloudStatus,fontSize=12.sp,color=Color(0xff989e99),modifier=Modifier.padding(14.dp))
}
