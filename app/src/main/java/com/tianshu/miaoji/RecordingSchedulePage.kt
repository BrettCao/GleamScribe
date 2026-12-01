package com.tianshu.miaoji

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun RecordingSchedulePage(window:RecordingWindow,allDay:Boolean,cloudStatus:String,resumeEpoch:Int,onChange:(RecordingWindow)->Unit){
 val context=LocalContext.current;val ink=Color(0xff1c201d);val muted=Color(0xff989e99)
 var error by remember{mutableStateOf("")}
 val exact=remember(resumeEpoch){RecordingAlarms.exactAllowed(context)}
 fun select(index:Int,start:Boolean){val period=window.periods[index];val time=if(start)period.start else period.end
  TimePickerDialog(context,{_,hour,minute->
   runCatching{val changed=if(start)period.copy(start=hour*60+minute) else period.copy(end=hour*60+minute);window.copy(periods=window.periods.toMutableList().apply{set(index,changed)})}.onSuccess{error="";onChange(it)}.onFailure{error="开始和结束时间不能相同"}
  },time/60,time%60,true).show()
 }
 Column(Modifier.fillMaxWidth()){
  Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(24.dp)).padding(horizontal=18.dp)){
   Row(Modifier.fillMaxWidth().padding(vertical=18.dp),verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){Text("限制录音时间段",fontSize=16.sp,color=ink);Text("仅在全天智记开启时生效",fontSize=12.sp,color=muted,modifier=Modifier.padding(top=5.dp))}
    Switch(checked=window.enabled,onCheckedChange={onChange(window.copy(enabled=it))},colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xff53c677)))
   }
  }
  if(window.enabled){
   window.periods.forEachIndexed{index,period->
    Column(Modifier.fillMaxWidth().padding(top=14.dp).background(Color.White,RoundedCornerShape(24.dp)).padding(horizontal=18.dp)){
     Row(Modifier.fillMaxWidth().padding(top=5.dp),verticalAlignment=Alignment.CenterVertically){
      Text("时间段 ${index+1}"+(if(period.start>period.end)" · 跨天" else ""),fontSize=13.sp,color=muted,modifier=Modifier.weight(1f))
      IconButton(onClick={error="";onChange(window.copy(periods=window.periods.filterIndexed{i,_->i!=index}))}){Icon(Icons.Outlined.DeleteOutline,contentDescription="删除时间段 ${index+1}",tint=muted,modifier=Modifier.size(20.dp))}
     }
    listOf(true to "开始时间",false to "结束时间").forEach{(start,title)->
     HorizontalDivider(color=Color(0xfff1f2ef))
     Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable{select(index,start)}.padding(vertical=18.dp),verticalAlignment=Alignment.CenterVertically){
      Text(title,fontSize=16.sp,color=ink,modifier=Modifier.weight(1f))
      Text(RecordingWindow.time(if(start)period.start else period.end),fontSize=20.sp,fontWeight=FontWeight.Medium,color=ink);Text("  ›",fontSize=22.sp,color=muted)
     }
    }
   }
   }
   OutlinedButton(onClick={val start=window.periods.lastOrNull()?.end?:540;error="";onChange(window.copy(periods=window.periods+RecordingPeriod(start,(start+60)%1440)))},enabled=window.periods.size<24,modifier=Modifier.align(Alignment.CenterHorizontally).padding(top=18.dp),shape=RoundedCornerShape(50)){
    Icon(Icons.Outlined.Add,contentDescription=null,modifier=Modifier.size(18.dp));Text("添加时间段",color=ink,modifier=Modifier.padding(start=6.dp))
   }
  }
  Text(if(!window.enabled)"不限制时段，保持全天录音" else if(window.periods.isEmpty())"暂无时间段，添加后才会自动录音" else "每天按以上时间段录音，重叠或相邻时段会连续录音",fontSize=13.sp,color=muted,modifier=Modifier.padding(start=14.dp,top=16.dp))
  if(!allDay)Text("全天智记当前关闭，时间设置暂不执行",fontSize=12.sp,color=muted,modifier=Modifier.padding(start=14.dp,top=8.dp))
  Text("按手机当前时间执行。请保持麦克风开启并连接蓝牙；断连期间无法远程控制，重新连接时会按当前时段调整。",fontSize=12.sp,color=muted,modifier=Modifier.padding(horizontal=14.dp,vertical=16.dp))
  if(window.enabled&&window.periods.isNotEmpty()&&!exact&&Build.VERSION.SDK_INT>=31){
   Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(24.dp)).padding(18.dp)){
    Text("准时执行",fontSize=16.sp,color=ink)
    Text("允许闹钟与提醒后，后台可按设定时间执行；未开启时可能延后。",fontSize=12.sp,color=muted,modifier=Modifier.padding(top=7.dp,bottom=12.dp))
    OutlinedButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+context.packageName)))}.onFailure{error="请在系统设置中允许闹钟与提醒"}}){Text("去开启",color=ink)}
   }
  }
  if(cloudStatus.isNotEmpty())Text(cloudStatus,fontSize=12.sp,color=muted,modifier=Modifier.padding(14.dp))
  if(error.isNotEmpty())Text(error,fontSize=12.sp,color=Color(0xffd65d58),modifier=Modifier.padding(14.dp))
 }
}
