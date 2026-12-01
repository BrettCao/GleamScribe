package com.tianshu.miaoji

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal object ScheduleDates {
 /** Sunday first, containing only the necessary complete weeks (4, 5 or 6). */
 fun cells(month:YearMonth):List<LocalDate>{
  val first=month.atDay(1);val offset=first.dayOfWeek.value%7
  val count=((offset+month.lengthOfMonth()+6)/7)*7
  return (0 until count).map{first.minusDays(offset.toLong()).plusDays(it.toLong())}
 }
 fun date(millis:Long,zone:ZoneId=ZoneId.systemDefault()):LocalDate?=
  if(millis<=0)null else Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
 fun entriesOn(entries:List<CalendarEntry>,date:LocalDate,zone:ZoneId=ZoneId.systemDefault())=
  entries.filter{date(it.startMillis,zone)==date}.sortedWith(compareBy<CalendarEntry>{it.startMillis}.thenBy{it.id})
 fun moveSelection(selected:LocalDate,month:YearMonth)=month.atDay(minOf(selected.dayOfMonth,month.lengthOfMonth()))
}

private val ScheduleInk=Color(0xff1c201d)
private val ScheduleMuted=Color(0xff9a9f9b)

@Composable internal fun ScheduleCalendar(
 entries:List<CalendarEntry>,month:YearMonth,selected:LocalDate,onMonth:(YearMonth)->Unit,onSelect:(LocalDate)->Unit,
 onEdit:(CalendarEntry)->Unit,onDelete:(CalendarEntry)->Unit,onDone:(CalendarEntry,Boolean)->Unit,
 modifier:Modifier=Modifier,compact:Boolean=false
){
 val today=LocalDate.now()
 val byDate=remember(entries.toList()){entries.filter{it.startMillis>0}.groupBy{ScheduleDates.date(it.startMillis)}}
 val cells=remember(month){ScheduleDates.cells(month)}
 val selectedEntries=remember(entries.toList(),selected){ScheduleDates.entriesOn(entries,selected)}
 val unscheduled=entries.filter{it.isTodo&&it.startMillis<=0&&!it.done}
 Column(modifier){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   IconButton(onClick={onMonth(month.minusMonths(1))},modifier=Modifier.size(36.dp)){Icon(Icons.Outlined.ChevronLeft,"上个月",Modifier.size(21.dp),tint=ScheduleInk)}
   Text("${month.year}年${month.monthValue}月",fontSize=16.sp,fontWeight=FontWeight.SemiBold,color=ScheduleInk,modifier=Modifier.weight(1f))
   TextButton(onClick={onMonth(YearMonth.from(today));onSelect(today)},contentPadding=PaddingValues(horizontal=8.dp)){Text("今天",fontSize=12.sp,color=ScheduleMuted)}
   IconButton(onClick={onMonth(month.plusMonths(1))},modifier=Modifier.size(36.dp)){Icon(Icons.Outlined.ChevronRight,"下个月",Modifier.size(21.dp),tint=ScheduleInk)}
  }
  Row(Modifier.fillMaxWidth().padding(top=7.dp,bottom=9.dp)){
   listOf("日","一","二","三","四","五","六").forEach{day->Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(day,fontSize=11.sp,color=ScheduleMuted)}}
  }
  val gridModifier=if(compact)Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth()
  val gridShape=RoundedCornerShape(12.dp)
  BoxWithConstraints(gridModifier.clip(gridShape).border(.7.dp,Color(0xffe0e4e0),gridShape)){
   val badgeSize=if(compact)minOf(24.dp,((maxHeight/(cells.size/7).toFloat())-4.dp).coerceAtLeast(10.dp)) else 26.dp
   Column(if(compact)Modifier.fillMaxSize() else Modifier.fillMaxWidth()){
   cells.chunked(7).forEach{week->Row(if(compact)Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth()){
    week.forEach{date->
     val items=byDate[date].orEmpty().sortedBy{it.startMillis};val active=date==selected;val inMonth=YearMonth.from(date)==month
     Column(Modifier.weight(1f).then(if(compact)Modifier.fillMaxHeight() else Modifier.height(68.dp)).clipToBounds().background(if(active)Color(0xfffff1e7) else Color.White.copy(alpha=.66f))
      .border(.5.dp,Color(0xffe9ece9)).clickable{if(!inMonth)onMonth(YearMonth.from(date));onSelect(date)}
      .semantics(mergeDescendants=true){contentDescription="${date}，${items.size}项"+(if(items.isEmpty())"" else "，"+items.joinToString("，"){it.title})}
      .padding(horizontal=2.dp,vertical=if(compact)2.dp else 4.dp),horizontalAlignment=Alignment.CenterHorizontally){
      CalendarDayBadge(date.dayOfMonth.toString(),active,date==today,inMonth,Modifier.size(badgeSize))
      items.take(if(compact)1 else 2).forEach{item->
       val ink=if(item.done)ScheduleMuted else if(item.isTodo)Color(0xffb56c3c) else Color(0xff5589a0)
       Text((if(item.done)"✓" else "")+item.title,fontSize=if(compact)8.sp else 9.sp,lineHeight=if(compact)10.sp else 11.sp,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis,
        modifier=Modifier.fillMaxWidth().padding(top=2.dp).background(ink.copy(alpha=.07f),RoundedCornerShape(2.dp)).padding(horizontal=2.dp))
      }
      val shown=if(compact)1 else 2
      if(items.size>shown&&!compact)Text("+${items.size-shown}",fontSize=8.sp,lineHeight=9.sp,color=ScheduleMuted)
     }
    }
   }}
   }
  }
  if(!compact){
  Row(Modifier.fillMaxWidth().padding(top=18.dp,bottom=9.dp),verticalAlignment=Alignment.CenterVertically){
   Text("${selected.monthValue}月${selected.dayOfMonth}日",fontSize=15.sp,fontWeight=FontWeight.Medium,color=ScheduleInk,modifier=Modifier.weight(1f))
  }
  if(selectedEntries.isEmpty())Text("当天暂无日程或待办",fontSize=12.sp,color=ScheduleMuted,modifier=Modifier.padding(bottom=12.dp))
  selectedEntries.forEach{entry->key(entry.id){SwipeDelete(onDelete={onDelete(entry)}){
   Row(Modifier.fillMaxWidth().padding(bottom=8.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xfffff5ef)).clickable{onEdit(entry)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
    if(entry.isTodo)Checkbox(entry.done,onCheckedChange={onDone(entry,it)},modifier=Modifier.size(28.dp))
    Column(Modifier.weight(1f).padding(start=if(entry.isTodo)8.dp else 0.dp)){
     Text(entry.title,fontSize=14.sp,color=ScheduleInk)
     Text((if(entry.isTodo)"待办 · " else "日程 · ")+Instant.ofEpochMilli(entry.startMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm")),fontSize=11.sp,color=ScheduleMuted,modifier=Modifier.padding(top=3.dp))
    }
   }
  }}}
  if(unscheduled.isNotEmpty()){
   Text("未设置日期的待办",fontSize=12.sp,color=ScheduleMuted,modifier=Modifier.padding(top=12.dp,bottom=8.dp))
   unscheduled.forEach{entry->Text(entry.title,fontSize=13.sp,color=ScheduleInk,modifier=Modifier.fillMaxWidth().clickable{onEdit(entry)}.padding(vertical=8.dp))}
  }
  Spacer(Modifier.height(12.dp))
  }
 }
}

/** Optical glyph bounds keep both one- and two-digit days centered in a true circle. */
@Composable private fun CalendarDayBadge(day:String,selected:Boolean,today:Boolean,inMonth:Boolean,modifier:Modifier){
 val paint=remember{android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)}
 val bounds=remember{android.graphics.Rect()}
 Canvas(modifier){
  val diameter=minOf(size.width,size.height)
  if(selected)drawCircle(ScheduleInk,radius=diameter/2)
  paint.color=(if(selected)Color.White else if(!inMonth)Color(0xffc7ccc8) else if(today)Color(0xffd38352) else ScheduleInk).toArgb()
  paint.typeface=android.graphics.Typeface.create("sans-serif",if(today||selected)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
  paint.textSize=minOf(12.sp.toPx(),diameter*.57f)
  paint.textAlign=android.graphics.Paint.Align.LEFT
  paint.getTextBounds(day,0,day.length,bounds)
  drawContext.canvas.nativeCanvas.drawText(day,center.x-bounds.exactCenterX(),center.y-bounds.exactCenterY(),paint)
 }
}
