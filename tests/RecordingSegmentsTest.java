package com.tianshu.miaoji;

public final class RecordingSegmentsTest {
 private static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
 public static void main(String[] args){
  RecordingSegments timer=new RecordingSegments();
  timer.observe(true,100);check(timer.deadline()==-1&&!timer.begin(Long.MAX_VALUE),"default unsplit");
  for(int minutes:new int[]{10,15,20}){
   timer.disconnect();timer.configure(minutes,100);timer.observe(true,200);
   long due=200+minutes*60_000L;
   check(timer.deadline()==due,"chosen segment length");
   timer.observe(true,400);check(timer.deadline()==due,"poll preserves start");
   timer.configure(minutes,500);check(timer.deadline()==due,"unchanged/cloud config preserves start");
   check(!timer.begin(due-1)&&timer.begin(due),"only rotate at boundary");
   check(!timer.begin(due+1)&&timer.deadline()==-1,"no duplicate rotation while pending");
   timer.observe(false,due+50);timer.observe(true,due+100);timer.finish(due+200);
   check(timer.deadline()==due+100+minutes*60_000L,"new segment begins from confirmed restart");
  }
  timer.disconnect();timer.configure(10,100);timer.observe(true,100);
  check(timer.begin(600100),"rotation ready");timer.finish(600200);
  check(!timer.begin(600201)&&timer.deadline()==630200,"failed rotation has retry backoff");
  timer.observe(false,630201);check(timer.deadline()==-1&&!timer.begin(900000),"manual stop cancels countdown");
  timer.observe(true,1000000);timer.configure(15,1000200);
  check(timer.deadline()==1900200,"changing option resets countdown");
  timer.configure(0,1000300);check(timer.deadline()==-1&&!timer.begin(Long.MAX_VALUE),"disable cancels countdown");
  timer.configure(10,2000000);timer.disconnect();check(timer.deadline()==-1,"disconnect cancels countdown");
  timer.observe(true,3000000);check(timer.deadline()==3600000,"reconnect counts from detection");
  try{timer.configure(5,0);throw new AssertionError("invalid option accepted");}catch(IllegalArgumentException expected){}
  System.out.println("10/15/20/no split, exact monotonic boundaries, stable polling/config, no double rotation, restart, retry, manual stop, change and reconnect: PASS");
 }
}
