package com.tianshu.miaoji;

public final class CalendarReconcilerTest {
 private static CalendarReconciler.Snapshot s(String title,long time,boolean deleted,long modified){return new CalendarReconciler.Snapshot(title,time,deleted,modified);}
 private static void eq(CalendarReconciler.Decision expected,CalendarReconciler.Snapshot base,CalendarReconciler.Snapshot local,CalendarReconciler.Snapshot remote){if(CalendarReconciler.decide(base,local,remote)!=expected)throw new AssertionError(expected);}
 public static void main(String[] args){
  var base=s("原日程",10,false,0);var same=s("原日程",10,false,0);var local=s("本地修改",10,false,100);var remote=s("系统修改",10,false,0);
  eq(CalendarReconciler.Decision.NONE,base,same,same);
  eq(CalendarReconciler.Decision.UPDATE_SYSTEM,base,local,same);
  eq(CalendarReconciler.Decision.UPDATE_APP,base,same,remote);
  eq(CalendarReconciler.Decision.CONFLICT,base,local,remote);
  eq(CalendarReconciler.Decision.UPDATE_SYSTEM,base,local,s("系统修改",10,false,90));
  eq(CalendarReconciler.Decision.UPDATE_APP,base,local,s("系统修改",10,false,110));
  eq(CalendarReconciler.Decision.DELETE_SYSTEM,base,s("",0,true,100),same);
  eq(CalendarReconciler.Decision.DELETE_APP,base,same,s("",0,true,100));
  eq(CalendarReconciler.Decision.CONFLICT,base,s("",0,true,0),remote);
  System.out.println("Calendar conflict, update and deletion reconciliation passed.");
 }
}
