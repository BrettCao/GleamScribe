package com.tianshu.miaoji

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private val heading=Color(0xff212421)
private val secondary=Color(0xff747a76)
@Composable private fun Section(title:String,content:@Composable ColumnScope.()->Unit){Column(Modifier.fillMaxWidth().padding(bottom=14.dp).background(Color.White,RoundedCornerShape(22.dp)).padding(20.dp)){Text(title,fontSize=19.sp,fontWeight=FontWeight.SemiBold,color=heading);Spacer(Modifier.height(12.dp));content()}}
@Composable private fun Lines(title:String,items:JSONArray?){if(items==null||items.length()==0)return;Text(title,fontWeight=FontWeight.Medium,fontSize=14.sp,color=heading,modifier=Modifier.padding(top=10.dp,bottom=5.dp));for(i in 0 until minOf(items.length(),30)){val value=items.optString(i).trim();if(value.isNotEmpty())Text("• $value",fontSize=14.sp,lineHeight=23.sp,color=secondary)}}
@Composable private fun Field(label:String,value:String){if(value.isNotBlank())Text("$label：$value",fontSize=14.sp,lineHeight=23.sp,color=secondary,modifier=Modifier.padding(top=5.dp))}
@Composable fun MeetingAnalysis(meeting:JSONObject){
 Section("总结") {Text(meeting.optString("summary"),fontSize=14.sp,lineHeight=23.sp,color=secondary);Lines("核心结论",meeting.optJSONArray("conclusions"));Lines("进展、里程碑与分工",meeting.optJSONArray("progress"))}
 val todos=meeting.optJSONArray("confirmed_todos");if(todos!=null&&todos.length()>0)Section("已确认待办"){for(i in 0 until minOf(todos.length(),30)){val item=todos.optJSONObject(i)?:continue;Text(item.optString("title"),fontSize=15.sp,fontWeight=FontWeight.Medium,modifier=Modifier.padding(top=9.dp));Field("负责人",item.optString("owner"));Field("时间",item.optString("time"))}}
 val agenda=meeting.optJSONArray("agenda");if(agenda!=null&&agenda.length()>0)Section("议题纪要"){for(i in 0 until minOf(agenda.length(),30)){val item=agenda.optJSONObject(i)?:continue;Text("${(i+1).toString().padStart(2,'0')}  ${item.optString("title")}",fontWeight=FontWeight.Medium,fontSize=15.sp,modifier=Modifier.padding(top=10.dp));Field("背景",item.optString("background"));Lines("核心讨论",item.optJSONArray("discussion"));Lines("结论",item.optJSONArray("conclusions"));Lines("未决点",item.optJSONArray("open_questions"))}}
 val risks=meeting.optJSONArray("risks");val questions=meeting.optJSONArray("open_questions");if((risks?.length()?:0)>0||(questions?.length()?:0)>0)Section("风险与未决问题"){if(risks!=null)for(i in 0 until minOf(risks.length(),30)){val item=risks.optJSONObject(i)?:continue;Text(item.optString("description"),fontSize=14.sp,lineHeight=23.sp,modifier=Modifier.padding(top=9.dp));Field("风险等级",item.optString("level"));Field("影响",item.optString("impact"));Field("应对",item.optString("response"))};Lines("未回答问题",questions)}
 val speakers=meeting.optJSONArray("speakers");if(speakers!=null&&speakers.length()>0)Section("发言人观点"){for(i in 0 until minOf(speakers.length(),30)){val item=speakers.optJSONObject(i)?:continue;val speaker=item.optString("speaker").ifBlank{"发言人未确认"};Text(speaker,fontSize=14.sp,fontWeight=FontWeight.Medium,modifier=Modifier.padding(top=9.dp));Text(item.optString("viewpoint"),fontSize=14.sp,lineHeight=23.sp,color=secondary);Field("立场",item.optString("stance"))}}
 Text("内容由 AI 生成，请核对原文",fontSize=12.sp,color=secondary,modifier=Modifier.padding(start=8.dp,bottom=10.dp))
}
