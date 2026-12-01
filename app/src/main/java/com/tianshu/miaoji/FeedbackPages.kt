package com.tianshu.miaoji

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val FeedbackInk=Color(0xff1c201d)
private val FeedbackMuted=Color(0xffa1a5a1)
internal val feedbackModules=listOf("设备连接","墨水屏图案","妙记录音与同步","语音识别","AI 总结","闪念","日历与待办","Agent 配置","应用设置","其他")
internal class FeedbackDraft{
 var suggestion by mutableStateOf(false)
 var module by mutableStateOf("")
 var description by mutableStateOf("")
 var email by mutableStateOf("")
 var includeLogs by mutableStateOf(false)
 var dateMillis by mutableStateOf<Long?>(null)
 var timeMinutes by mutableStateOf<Int?>(null)
 var notice by mutableStateOf("")
 val images=mutableStateListOf<Uri>()
 val canSubmit get()=module.isNotBlank()&&description.isNotBlank()
}
@Composable private fun FeedbackLabel(title:String,required:Boolean=false,trailing:String?=null){
 Row(Modifier.fillMaxWidth().padding(start=14.dp,end=14.dp,top=25.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically){Text(title,color=FeedbackMuted,fontSize=14.sp);if(required)Text(" *",color=Color(0xffe16859),fontSize=14.sp);Spacer(Modifier.weight(1f));trailing?.let{Text(it,color=FeedbackMuted,fontSize=14.sp)}}
}
@Composable private fun FeedbackThumbnail(uri:Uri){
 val context=LocalContext.current
 val bitmap by produceState<Bitmap?>(null,uri){value=withContext(Dispatchers.IO){runCatching{val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)};val opts=BitmapFactory.Options().apply{inSampleSize=1};while(bounds.outWidth/opts.inSampleSize>320||bounds.outHeight/opts.inSampleSize>320)opts.inSampleSize*=2;context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,opts)}}.getOrNull()}}
 if(bitmap!=null)Image(bitmap!!.asImageBitmap(),"反馈图片",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop) else Icon(Icons.Outlined.Image,null,tint=FeedbackMuted,modifier=Modifier.padding(20.dp).fillMaxSize())
}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun FeedbackPage(draft:FeedbackDraft,onModule:()->Unit){
 val context=LocalContext.current
 val imagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){uris->val available=4-draft.images.size;draft.images.addAll(uris.distinct().filter{it !in draft.images}.take(available));draft.notice=""}
 Column(Modifier.fillMaxWidth().imePadding()){
  Row(Modifier.fillMaxWidth().background(Color(0xffeeeeec),RoundedCornerShape(32.dp)).padding(4.dp)){
   listOf("问题","建议").forEachIndexed{index,title->val selected=draft.suggestion==(index==1);Box(Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).background(if(selected)Color.White else Color.Transparent).flatTab(selected=selected,onClick={draft.suggestion=index==1;draft.notice=""}).padding(vertical=11.dp),contentAlignment=Alignment.Center){Text(title,color=if(selected)FeedbackInk else FeedbackMuted,fontSize=16.sp)}}
  }
  FeedbackLabel("所属模块",required=true)
  Row(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(23.dp)).clip(RoundedCornerShape(23.dp)).clickable(onClick=onModule).padding(horizontal=18.dp,vertical=22.dp),verticalAlignment=Alignment.CenterVertically){Text(draft.module.ifEmpty{"请选择"},fontSize=16.sp,color=if(draft.module.isEmpty())FeedbackMuted else FeedbackInk,modifier=Modifier.weight(1f));Icon(Icons.Outlined.UnfoldMore,null,tint=FeedbackMuted,modifier=Modifier.size(22.dp))}
  FeedbackLabel("反馈描述",required=true,trailing="${draft.description.length}/800")
  Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(24.dp)).padding(18.dp)){
   BasicTextField(value=draft.description,onValueChange={draft.description=it.take(800);draft.notice=""},textStyle=TextStyle(color=FeedbackInk,fontSize=15.sp,lineHeight=24.sp),cursorBrush=SolidColor(FeedbackInk),modifier=Modifier.fillMaxWidth().heightIn(min=106.dp),decorationBox={inner->if(draft.description.isEmpty())Text(if(draft.suggestion)"说说你的建议或期待的功能" else "说说遇到的情况，最好带上操作步骤和现象",fontSize=14.sp,color=FeedbackMuted);inner()})
   FlowRow(Modifier.padding(top=18.dp),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
    draft.images.forEach{uri->Box(Modifier.size(78.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xfff6f6f4))){FeedbackThumbnail(uri);IconButton(onClick={draft.images.remove(uri)},modifier=Modifier.align(Alignment.TopEnd).size(30.dp).background(Color.White.copy(alpha=.85f),RoundedCornerShape(bottomStart=10.dp))){Icon(Icons.Outlined.Close,"移除反馈图片",tint=FeedbackMuted,modifier=Modifier.size(16.dp))}}}
    if(draft.images.size<4)Box(Modifier.size(78.dp).background(Color(0xfff6f6f4),RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable{imagePicker.launch("image/*")},contentAlignment=Alignment.Center){Icon(Icons.Outlined.Add,"添加反馈图片",tint=FeedbackMuted,modifier=Modifier.size(30.dp))}
   }
  }
  if(!draft.suggestion){
   FeedbackLabel("问题发生时间")
   Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Row(Modifier.weight(1f).background(Color.White,RoundedCornerShape(23.dp)).clip(RoundedCornerShape(23.dp)).clickable{val cal=Calendar.getInstance().apply{draft.dateMillis?.let{timeInMillis=it}};DatePickerDialog(context,{_,y,m,d->cal.set(y,m,d);draft.dateMillis=cal.timeInMillis},cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()}.padding(horizontal=16.dp,vertical=22.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.CalendarMonth,null,tint=FeedbackMuted,modifier=Modifier.size(20.dp));Text(draft.dateMillis?.let{SimpleDateFormat("MM-dd",Locale.getDefault()).format(Date(it))}?:"日期",color=FeedbackMuted,fontSize=15.sp,modifier=Modifier.padding(start=7.dp).weight(1f));Icon(Icons.Outlined.Add,null,tint=FeedbackMuted,modifier=Modifier.size(21.dp))}
    Row(Modifier.weight(1f).background(Color.White,RoundedCornerShape(23.dp)).clip(RoundedCornerShape(23.dp)).clickable{val cal=Calendar.getInstance();val minutes=draft.timeMinutes;TimePickerDialog(context,{_,h,m->draft.timeMinutes=h*60+m},minutes?.div(60)?:cal.get(Calendar.HOUR_OF_DAY),minutes?.rem(60)?:cal.get(Calendar.MINUTE),true).show()}.padding(horizontal=16.dp,vertical=22.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.Schedule,null,tint=FeedbackMuted,modifier=Modifier.size(20.dp));Text(draft.timeMinutes?.let{String.format(Locale.getDefault(),"%02d:%02d",it/60,it%60)}?:"时间",color=FeedbackMuted,fontSize=15.sp,modifier=Modifier.padding(start=7.dp).weight(1f));Icon(Icons.Outlined.Add,null,tint=FeedbackMuted,modifier=Modifier.size(21.dp))}
   }
  }
  FeedbackLabel("联系邮箱")
  BasicTextField(value=draft.email,onValueChange={draft.email=it.take(254);draft.notice=""},singleLine=true,textStyle=TextStyle(color=FeedbackInk,fontSize=15.sp),cursorBrush=SolidColor(FeedbackInk),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email),modifier=Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(23.dp)).padding(horizontal=18.dp,vertical=23.dp),decorationBox={inner->if(draft.email.isEmpty())Text("用于接收客服回复",color=FeedbackMuted,fontSize=15.sp);inner()})
  Row(Modifier.fillMaxWidth().padding(top=24.dp).background(Color.White,RoundedCornerShape(23.dp)).padding(18.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("上传日志",fontSize=16.sp,color=FeedbackInk);Text("提交时附上与本次问题相关的技术信息，帮助诊断问题。",fontSize=12.sp,lineHeight=19.sp,color=FeedbackMuted,modifier=Modifier.padding(top=7.dp))};Switch(checked=draft.includeLogs,onCheckedChange={draft.includeLogs=it},colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xff53c677),uncheckedThumbColor=Color.White,uncheckedTrackColor=Color(0xfff2f3f0),uncheckedBorderColor=Color.Transparent),modifier=Modifier.padding(start=8.dp))}
  Row(Modifier.fillMaxWidth().padding(top=28.dp,bottom=18.dp),verticalAlignment=Alignment.CenterVertically){Text("客服电话",fontSize=15.sp,color=FeedbackInk,modifier=Modifier.weight(1f));Text("暂未配置",fontSize=14.sp,color=FeedbackMuted);Icon(Icons.Outlined.ChevronRight,null,tint=FeedbackMuted,modifier=Modifier.padding(start=5.dp).size(22.dp))}
 }
}
@Composable internal fun FeedbackSubmitButton(draft:FeedbackDraft){
 Column(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=16.dp)){
 if(draft.notice.isNotBlank())Text(draft.notice,fontSize=12.sp,color=FeedbackMuted,modifier=Modifier.padding(bottom=10.dp))
 Button(onClick={draft.notice=if(draft.email.isNotBlank()&&!Patterns.EMAIL_ADDRESS.matcher(draft.email.trim()).matches())"请输入有效的联系邮箱" else "反馈服务暂未开放，填写的内容仍保留在当前页面"},enabled=draft.canSubmit,modifier=Modifier.fillMaxWidth().height(50.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=FeedbackInk,contentColor=Color.White,disabledContainerColor=Color(0xffa9aca8),disabledContentColor=Color.White)){Text("提交反馈",fontSize=16.sp)}
 }
}
@Composable internal fun FeedbackHistoryPage(){
 Box(Modifier.fillMaxWidth().padding(top=50.dp).background(Color.White,RoundedCornerShape(26.dp)).padding(vertical=42.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Outlined.ChatBubbleOutline,null,tint=FeedbackMuted,modifier=Modifier.size(34.dp));Text("暂无反馈",color=FeedbackMuted,fontSize=15.sp,modifier=Modifier.padding(top=14.dp));Text("在线反馈服务尚未开放",color=FeedbackMuted,fontSize=12.sp,modifier=Modifier.padding(top=9.dp))}}
}
