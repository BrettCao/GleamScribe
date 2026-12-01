package com.tianshu.miaoji;
import java.util.*;

public final class AudioContinuationTest {
 static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
 public static void main(String[] args){
  AudioContinuation rules=AudioContinuation.INSTANCE;
  RecordingSlice a=new RecordingSlice("a","s",0,true),b=new RecordingSlice("b","s",1,true),c=new RecordingSlice("c","s",2,true);
  Map<String,AudioSliceInfo> info=new HashMap<>();info.put("a",new AudioSliceInfo(1000,600000,true));
  check(rules.group(a,Arrays.asList(a),info::get)==null,"voiced tail waits without cloud ASR");
  info.put("b",new AudioSliceInfo(1000,600000,false));
  check(rules.group(a,Arrays.asList(a,b),info::get).equals(Arrays.asList("a","b")),"speech earlier in next slice but silent tail must close");
  info.put("b",new AudioSliceInfo(1000,600000,true));info.put("c",new AudioSliceInfo(1000,600000,true));
  check(rules.group(c,Arrays.asList(a,b,c),info::get)==null,"only consecutive voiced tails keep waiting");
  RecordingSlice stopped=new RecordingSlice("c","s",2,false);
  check(rules.group(stopped,Arrays.asList(a,b,stopped),info::get).equals(Arrays.asList("a","b","c")),"manual stop flushes voiced final slice");
  info.put("a",new AudioSliceInfo(1000,600000,false));
  check(rules.group(a,Arrays.asList(a,b,stopped),info::get).equals(Arrays.asList("a")),"prior finished group independent");
  check(rules.group(stopped,Arrays.asList(a,b,stopped),info::get).equals(Arrays.asList("b","c")),"next group starts after silent tail");
  long max=100L*1024*1024, time=7200000;
  info.put("a",new AudioSliceInfo(max,1000,true));
  check(rules.group(a,Arrays.asList(a),info::get).equals(Arrays.asList("a")),"exact size limit flushes");
  info.put("a",new AudioSliceInfo(1000,time,true));
  check(rules.group(a,Arrays.asList(a),info::get).equals(Arrays.asList("a")),"exact duration limit flushes");
  info.put("a",new AudioSliceInfo(max-100,1000,true));info.put("b",new AudioSliceInfo(101,1000,false));
  check(rules.group(a,Arrays.asList(a,b),info::get).equals(Arrays.asList("a")),"close before exceeding size");
  check(rules.group(b,Arrays.asList(a,b),info::get).equals(Arrays.asList("b")),"overflow source starts new group");
  info.put("a",new AudioSliceInfo(1000,time-1000,true));info.put("b",new AudioSliceInfo(1000,1001,false));
  check(rules.group(a,Arrays.asList(a,b),info::get).equals(Arrays.asList("a")),"close before exceeding duration");
  info.remove("a");check(rules.group(b,Arrays.asList(a,b),info::get)==null,"out of order sync waits for previous boundary");
  check(!rules.valid(new AudioSliceInfo(max+1,1000,false))&&!rules.valid(new AudioSliceInfo(1000,time+1,false)),"reject oversized individual audio");
  System.out.println("Local tail-only grouping, continuation, manual stop, independent groups, 100 MB/2-hour boundaries and reverse sync: PASS");
 }
}
