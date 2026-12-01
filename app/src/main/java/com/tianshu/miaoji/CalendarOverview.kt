package com.tianshu.miaoji

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Date
import java.util.Locale

/** The home preview never scrolls. Its footer opens the complete calendar page. */
@Composable internal fun CalendarOverview(
 entries:List<CalendarEntry>,suggestions:List<Suggestion>,month:YearMonth,selected:LocalDate,
 tab:Int,onTab:(Int)->Unit,onMonth:(YearMonth)->Unit,onSelect:(LocalDate)->Unit,
 onEdit:(CalendarEntry)->Unit,onDelete:(CalendarEntry)->Unit,onDone:(CalendarEntry,Boolean)->Unit,
 onSuggestion:(Suggestion)->Unit,onAddTodo:()->Unit,compact:Boolean,onExpand:()->Unit,
 modifier:Modifier=Modifier
){
 val ink=Color(0xff1c201d);val muted=Color(0xff9a9f9b)
 val content:@Composable ()->Unit = {
  when(tab){
   0->ScheduleCalendar(entries,month,selected,onMonth,onSelect,onEdit,onDelete,onDone,if(compact)Modifier.fillMaxSize() else Modifier.fillMaxWidth(),compact)
   1->{val todos=entries.filter{it.isTodo}
    if(todos.isEmpty())Text("暂无待办",Modifier.fillMaxWidth().padding(top=40.dp,bottom=24.dp),color=muted,textAlign=TextAlign.Center)
    todos.forEach{entry->key(entry.id){SwipeDelete(onDelete={onDelete(entry)}){
     Row(Modifier.fillMaxWidth().padding(bottom=8.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xfffff5ef)).clickable{onEdit(entry)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
      Checkbox(entry.done,{onDone(entry,it)})
      Column(Modifier.weight(1f)){Text(entry.title,fontSize=15.sp);Text(if(entry.startMillis==0L)"未设置时间" else SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(entry.startMillis)),fontSize=12.sp,color=muted)}
     }
    }}}
   }
   else->{
    if(suggestions.isEmpty())Text("暂无建议",Modifier.fillMaxWidth().padding(top=40.dp,bottom=24.dp),color=muted,textAlign=TextAlign.Center)
    suggestions.forEach{item->Row(Modifier.fillMaxWidth().padding(bottom=8.dp).background(Color(0xfffff5ef),RoundedCornerShape(16.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically){
     Column(Modifier.weight(1f)){Text(item.title,fontSize=15.sp);item.time?.let{Text(SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(it)),fontSize=12.sp,color=muted)};if(item.hasTime&&item.time==null)Text("时间待确认",fontSize=12.sp,color=muted)}
     IconButton(onClick={onSuggestion(item)}){Icon(Icons.Outlined.Add,"添加为待办",tint=ink)}
    }}
   }
  }
 }
 Column(modifier){
  Row(Modifier.fillMaxWidth().padding(top=if(compact)16.dp else 24.dp),horizontalArrangement=Arrangement.SpaceEvenly){
   listOf("日程","待办","猜你想做").forEachIndexed{i,title->TextButton(onClick={onTab(i)}){Text(title,color=if(tab==i)ink else muted)}}
  }
  if(compact)Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()){
   if(tab==0)content() else Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top,unbounded=true)){content()}
  }else Column(Modifier.fillMaxWidth()){content()}
  if(tab==1)OutlinedButton(onClick=onAddTodo,modifier=Modifier.align(Alignment.CenterHorizontally)){Icon(Icons.Outlined.Add,"新增待办",tint=ink)}
  TextButton(onClick=onExpand,modifier=Modifier.align(Alignment.CenterHorizontally).height(40.dp),contentPadding=PaddingValues(horizontal=14.dp)){
   Text(if(compact)"展开" else "收起",fontSize=13.sp,color=muted);Icon(if(compact)Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,null,Modifier.size(18.dp),tint=muted)
  }
 }
}
