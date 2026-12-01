package com.tianshu.miaoji;

import java.time.*;
import java.util.*;

public final class ScheduleDatesTest {
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
 public static void main(String[] args){
  for(int year:new int[]{2024,2025,2026})for(int month=1;month<=12;month++){
   YearMonth ym=YearMonth.of(year,month);List<LocalDate> days=ScheduleDates.INSTANCE.cells(ym);
   check(days.size()%7==0&&days.size()>=28&&days.size()<=42,"whole weeks");
   check(days.get(0).getDayOfWeek()==DayOfWeek.SUNDAY,"Sunday first");
   check(days.stream().filter(d->YearMonth.from(d).equals(ym)).count()==ym.lengthOfMonth(),"each date exactly once");
   for(int i=1;i<days.size();i++)check(days.get(i).equals(days.get(i-1).plusDays(1)),"continuous cells");
  }
  check(ScheduleDates.INSTANCE.cells(YearMonth.of(2020,8)).size()==42,"six week month");
  check(ScheduleDates.INSTANCE.cells(YearMonth.of(2026,2)).size()==28,"four week month");
  check(ScheduleDates.INSTANCE.moveSelection(LocalDate.of(2024,1,31),YearMonth.of(2024,2)).equals(LocalDate.of(2024,2,29)),"leap month navigation");
  ZoneId zone=ZoneId.of("Asia/Hong_Kong");LocalDate target=LocalDate.of(2026,11,12);
  long start=target.atStartOfDay(zone).toInstant().toEpochMilli();
  CalendarEntry prior=new CalendarEntry("prior","前一天",start-1,false,false,0);
  CalendarEntry early=new CalendarEntry("early","当天日程",start,false,false,0);
  CalendarEntry todo=new CalendarEntry("todo","当天待办",start+3600000,true,false,0);
  CalendarEntry later=new CalendarEntry("later","次日",start+86400000,true,false,0);
  CalendarEntry undated=new CalendarEntry("undated","无日期",0,true,false,0);
  List<CalendarEntry> found=ScheduleDates.INSTANCE.entriesOn(Arrays.asList(later,todo,undated,prior,early),target,zone);
  check(found.size()==2&&found.get(0).getId().equals("early")&&found.get(1).getId().equals("todo"),"day cells include appointments and todos only at their real date");
  check(ScheduleDates.INSTANCE.date(0,zone)==null,"undated does not become today or epoch date");
  System.out.println("Month grids, leap/month navigation, local midnight and dated/undated todo placement: PASS");
 }
}
