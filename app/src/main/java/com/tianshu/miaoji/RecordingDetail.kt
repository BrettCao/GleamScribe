package com.tianshu.miaoji

import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable fun RecordingDetail(recording:MicManager.Recording,transcript:JSONObject?,working:Boolean,status:String,playing:Boolean,agentConfigured:Boolean,onBack:()->Unit,onPlay:()->Unit,onExport:()->Unit,onTranscribe:()->Unit,onAnalyze:(String)->Unit,onDelete:()->Unit,onSave:(JSONObject)->Unit,initialSummary:Boolean=false,onSummaryViewed:()->Unit={},analysisWorking:Boolean=false){
 val context=LocalContext.current;var replacing by remember { mutableStateOf(false) };var search by remember { mutableStateOf("") };var replacement by remember { mutableStateOf("") };
 var tab by remember(recording.storageKey){mutableIntStateOf(if(initialSummary)0 else 1)};var menu by remember { mutableStateOf(false) };var editing by remember { mutableStateOf(false) };var draft by remember { mutableStateOf("") }
 LaunchedEffect(tab,transcript?.optBoolean("analysis_unread")){if(tab==0&&transcript?.optBoolean("analysis_unread")==true)onSummaryViewed()}
 val merged=(transcript?.optJSONArray("analysis_source_keys")?.length()?:0)>1
 val body=if(merged)transcript?.optJSONObject("analysis_transcript") else TranscriptContent.result(transcript)
 val segments=body?.optJSONArray("utterances")?:JSONArray();val full=if(merged)transcript?.optString("analysis_text").orEmpty() else TranscriptContent.text(transcript)
 Column(Modifier.fillMaxSize().background(Color(0xfff5f5f4)).statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
   IconButton(onClick=onBack){Icon(Icons.Outlined.ArrowBack,contentDescription="返回")}
   Row(Modifier.weight(1f).padding(horizontal=10.dp).background(Color(0xffeaeaea),RoundedCornerShape(40.dp)).padding(4.dp),horizontalArrangement=Arrangement.SpaceEvenly){listOf("AI总结","原文").forEachIndexed{i,title->Box(Modifier.weight(1f).background(if(tab==i)Color.White else Color.Transparent,RoundedCornerShape(30.dp)).flatTab(selected=tab==i,onClick={tab=i}).padding(vertical=9.dp),contentAlignment=Alignment.Center){Text(title,fontSize=16.sp,color=if(tab==i)Color(0xff202321) else Color.Gray)}}}
   Box {IconButton(onClick={menu=true}){Icon(Icons.Outlined.MoreHoriz,contentDescription="更多")};DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
    DropdownMenuItem(text={Text("分享原文")},enabled=full.isNotBlank(),onClick={menu=false;val intent=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,full);context.startActivity(Intent.createChooser(intent,"分享原文"))})
    DropdownMenuItem(text={Text("查找和替换")},enabled=full.isNotBlank(),onClick={menu=false;search="";replacement="";replacing=true})
    DropdownMenuItem(text={Text("导出录音")},onClick={menu=false;onExport()})
    DropdownMenuItem(text={Text("编辑原文")},enabled=full.isNotBlank(),onClick={menu=false;draft=full;editing=true})
    DropdownMenuItem(text={Text("重新识别")},enabled=!working&&!analysisWorking,onClick={menu=false;onTranscribe()})
    DropdownMenuItem(text={Text("重新 AI 总结")},enabled=full.isNotBlank()&&agentConfigured&&!working&&!analysisWorking,onClick={menu=false;onAnalyze(full)})
    DropdownMenuItem(text={Text("删除",color=Color(0xffd65d58))},onClick={menu=false;onDelete()})
   }}
  }
  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=18.dp)){
   if(tab==0){
    val meeting=transcript?.optJSONObject("meeting_analysis")
    Text(meeting?.optString("title")?.takeIf{it.isNotBlank()}?:recording.id.substringAfterLast('/'),fontSize=21.sp,fontWeight=FontWeight.SemiBold)
    Text(SimpleDateFormat("yyyy年MM月dd日 HH:mm",Locale.getDefault()).format(Date(recording.timestamp)),color=Color.Gray,fontSize=13.sp,modifier=Modifier.padding(top=8.dp))
    val tags=meeting?.optJSONArray("tags");if(tags!=null&&tags.length()>0)Row(Modifier.fillMaxWidth().padding(top=14.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){for(i in 0 until minOf(tags.length(),8)){val tag=tags.optString(i).trim();if(tag.isNotEmpty())Text(tag,fontSize=12.sp,color=Color(0xff747a76),modifier=Modifier.border(1.dp,Color(0xffd6d9d6),RoundedCornerShape(30.dp)).padding(horizontal=11.dp,vertical=5.dp))}}
    if((transcript?.optJSONArray("analysis_source_keys")?.length()?:0)>1)Text("基于 ${transcript!!.getJSONArray("analysis_source_keys").length()} 段音频合并总结，原音频保留在音频列表",fontSize=12.sp,color=Color.Gray,modifier=Modifier.padding(top=12.dp))
    Spacer(Modifier.height(22.dp))
    if(meeting!=null)MeetingAnalysis(meeting) else Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(22.dp)).padding(22.dp)){Text("AI 总结",fontSize=20.sp,fontWeight=FontWeight.SemiBold);if(!agentConfigured)Text("Agent 未配置",color=Color.Gray,fontSize=13.sp,modifier=Modifier.padding(top=8.dp));Spacer(Modifier.height(14.dp));Text(transcript?.optString("summary")?.takeIf{it.isNotBlank()} ?: if(full.isBlank())"识别完成后可生成总结" else "根据原文生成会议纪要和待办建议。",color=Color.Gray,fontSize=14.sp)}
    if(full.isNotBlank()&&agentConfigured)TextButton(enabled=!working&&!analysisWorking,onClick={onAnalyze(full)}){Text(if(analysisWorking)"正在总结" else if(meeting==null)"生成总结" else "重新生成")}
   }
   else if(working&&body==null){Text(status,color=Color.Gray)} else if(body==null){Text("录音尚未识别",color=Color.Gray);TextButton(onClick=onTranscribe){Text("开始识别")}} else if(segments.length()==0&&full.isBlank()){Text("未识别到语音",color=Color.Gray)} else if(segments.length()==0){Text(full,fontSize=17.sp,lineHeight=28.sp)} else {
    for(i in 0 until segments.length()){val part=segments.optJSONObject(i)?:continue;val ms=part.optLong("start_time");val speaker=part.optJSONObject("additions")?.optString("speaker_id")?.takeIf{it.isNotBlank()};Column(Modifier.fillMaxWidth().padding(bottom=18.dp).background(if(i==0)Color.White else Color.Transparent,RoundedCornerShape(22.dp)).padding(16.dp)){Row(verticalAlignment=Alignment.CenterVertically){Text(String.format(Locale.getDefault(),"%02d:%02d",ms/60000,(ms/1000)%60),color=Color(0xffa1a5a2),fontSize=14.sp);if(speaker!=null)Text("发言人 ${speaker}",modifier=Modifier.padding(start=12.dp).background(Color(0xffedf6fc),RoundedCornerShape(20.dp)).padding(horizontal=10.dp,vertical=4.dp),color=Color(0xff258ec4),fontSize=13.sp)};Text(part.optString("text"),fontSize=17.sp,lineHeight=27.sp,modifier=Modifier.padding(top=12.dp))}}
   }
  }
  Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal=22.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){IconButton(onClick=onPlay){Icon(if(playing)Icons.Outlined.Stop else Icons.Outlined.PlayArrow,contentDescription=if(playing)"停止" else "播放")};Text(if(playing)"正在播放" else if(merged)"播放合并音频" else "播放录音",modifier=Modifier.weight(1f),fontSize=14.sp);TextButton(onClick=onExport){Text("导出")}}
 }
 if(replacing) AlertDialog(onDismissRequest={replacing=false},title={Text("查找和替换")},text={Column{OutlinedTextField(value=search,onValueChange={search=it},label={Text("查找")});OutlinedTextField(value=replacement,onValueChange={replacement=it},label={Text("替换为")})}},confirmButton={TextButton(enabled=search.isNotEmpty(),onClick={val copy=JSONObject(transcript.toString());val result=editableTranscript(copy,merged);if(result!=null){result.put("text",full.replace(search,replacement));val parts=result.optJSONArray("utterances");if(parts!=null)for(i in 0 until parts.length()){val part=parts.optJSONObject(i)?:continue;part.put("text",part.optString("text").replace(search,replacement))};if(merged)copy.put("analysis_text",result.optString("text")).put("analysis_text_edited",true);onSave(copy)};replacing=false}){Text("全部替换")}},dismissButton={TextButton(onClick={replacing=false}){Text("取消")}})
 if(editing) AlertDialog(onDismissRequest={editing=false},title={Text("编辑原文")},text={OutlinedTextField(value=draft,onValueChange={draft=it},modifier=Modifier.fillMaxWidth().heightIn(min=120.dp,max=350.dp))},confirmButton={TextButton(onClick={val copy=JSONObject(transcript.toString());val result=editableTranscript(copy,merged);result.put("text",draft);result.remove("utterances");if(merged)copy.put("analysis_text",draft).put("analysis_text_edited",true);onSave(copy);editing=false}){Text("保存")}},dismissButton={TextButton(onClick={editing=false}){Text("取消")}})
}

private fun editableTranscript(copy:JSONObject,merged:Boolean):JSONObject = if(merged)
 copy.optJSONObject("analysis_transcript")?:JSONObject().also{copy.put("analysis_transcript",it)}
else copy.optJSONObject("result")?:copy.optJSONObject("payload_msg")?.optJSONObject("result")?:JSONObject().also{copy.put("result",it)}
