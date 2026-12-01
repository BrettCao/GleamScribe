package com.tianshu.miaoji;

/** Monotonic segment clock. A reconnect starts from detection, never an invented device time. */
final class RecordingSegments {
 private int minutes;
 private boolean recording,pending;
 private long started=-1,retryAfter;
 synchronized void configure(int value,long now){
  if(value!=0&&value!=10&&value!=15&&value!=20)throw new IllegalArgumentException("不支持的录音切割时长");
  if(value!=minutes){minutes=value;started=recording?now:-1;retryAfter=0;}
 }
 synchronized void observe(boolean active,long now){
  if(active&&!recording)started=now;
  if(!active)started=-1;
  recording=active;
 }
 synchronized long deadline(){return minutes==0||!recording||pending||started<0?-1:Math.max(started+minutes*60_000L,retryAfter);}
 synchronized boolean begin(long now){long deadline=deadline();if(deadline<0||now<deadline)return false;pending=true;return true;}
 synchronized void finish(long now){pending=false;retryAfter=now+30_000;}
 synchronized void disconnect(){recording=false;started=-1;pending=false;retryAfter=0;}
 synchronized int minutes(){return minutes;}
}
