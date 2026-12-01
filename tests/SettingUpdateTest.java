package com.tianshu.miaoji;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SettingUpdateTest {
 static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
 static class Device implements SettingUpdate.Control {
  byte[] initial={1,7,8,0,9,2};
  byte[] written;
  long clock;
  int writes,reads,attribute=0x1000,confirmAfter=1,timeoutAt=-1,failAt=-1;
  final List<byte[]> observed=new ArrayList<>();
  public byte[] read(int attr,int timeout)throws Exception{
   check(attr==attribute,"never queries an unrelated attribute");
   check(timeout>0&&timeout<=6000,"bounded read timeout");
   reads++;
   if(reads==failAt)throw new Exception("设备连接已变化");
   if(reads==timeoutAt){clock+=timeout;throw new SettingUpdate.ReadTimeout("设备响应超时");}
   return Arrays.copyOf(written!=null&&reads>confirmAfter?written:initial,initial.length);
  }
  public void write(int attr,byte[] value){check(attr==attribute,"write attribute");writes++;written=Arrays.copyOf(value,value.length);}
  public void observed(byte[] value){observed.add(value);}
  public long now(){return clock;}
  public void sleep(long millis){check(millis>=0,"nonnegative wait");clock+=millis;}
 }
 public static void main(String[] args)throws Exception{
  for(int requested=1;requested<=2;requested++){
   Device d=new Device();byte[] before=d.initial.clone();
   SettingUpdate.Result result=SettingUpdate.apply(0x1000,3,requested,d);
   check(!result.confirmed&&result.actual==-1,"noise acknowledgement is distinct from readback confirmation");
   check(d.writes==1&&d.reads==1&&d.clock==0,"noise follows official app: one write, no stale readback polling");
   check(d.observed.get(d.observed.size()-1)[3]==requested,"publish acknowledged selection");
   for(int i=0;i<6;i++)check(d.written[i]==(i==3?(byte)requested:before[i]),"recording, tone and unknown fields preserved");
   check(Arrays.equals(d.initial,before),"does not mutate device snapshot");
  }
  Device off=new Device();off.initial[3]=2;
  SettingUpdate.apply(0x1000,3,0,off);
  check(off.written[3]==0&&off.writes==1,"strong to off sends zero");
  Device staleOff=new Device();SettingUpdate.apply(0x1000,3,0,staleOff);
  check(staleOff.writes==1,"explicit off is sent even when stale readback is zero");
  Device unchanged=new Device();
  check(SettingUpdate.apply(0x1000,5,2,unchanged).confirmed&&unchanged.writes==0,"same value does not rewrite recording state");
  Device delayed=new Device();delayed.confirmAfter=13;
  check(SettingUpdate.apply(0x1000,5,1,delayed).confirmed&&delayed.clock>4000,"late confirmation is checked, not discarded by final refresh");
  Device transientRead=new Device();transientRead.timeoutAt=2;
  check(SettingUpdate.apply(0x1000,5,1,transientRead).confirmed&&transientRead.writes==1,"transient timeout retries reads, never replays write");
  Device unchangedDevice=new Device();unchangedDevice.confirmAfter=Integer.MAX_VALUE;
  SettingUpdate.Result mismatch=SettingUpdate.apply(0x1000,3,1,unchangedDevice);
  check(!mismatch.confirmed&&mismatch.actual==-1&&unchangedDevice.writes==1,"stale noise field does not override selection");
  check(unchangedDevice.clock==0,"noise does not wait for an unreadable field");
  Device timedOut=new Device(){public byte[] read(int attr,int timeout)throws Exception{if(reads>0){reads++;clock+=timeout;throw new SettingUpdate.ReadTimeout("timeout");}return super.read(attr,timeout);}};
  SettingUpdate.Result noRead=SettingUpdate.apply(0x1000,5,1,timedOut);
  check(!noRead.confirmed&&noRead.actual==-1&&timedOut.clock==12000,"timeout distinguished from real old-value readback");
  Device disconnected=new Device();disconnected.failAt=2;boolean failed=false;
  try{SettingUpdate.apply(0x1000,5,1,disconnected);}catch(Exception e){failed=e.getMessage().equals("设备连接已变化");}
  check(failed&&disconnected.reads==2,"disconnect is not hidden by read retry");
  Device stereo=new Device();stereo.attribute=0x1012;stereo.initial=new byte[12];stereo.initial[1]=1;failed=false;
  try{SettingUpdate.apply(0x1012,3,1,stereo);}catch(IllegalStateException e){failed=true;}
  check(failed&&stereo.writes==0,"stereo prevents file type change");
  Device rejected=new Device(){public void write(int attr,byte[] value){throw new IllegalStateException("rejected");}};failed=false;
  try{SettingUpdate.apply(0x1000,3,2,rejected);}catch(IllegalStateException e){failed=true;}
  check(failed&&rejected.observed.size()==1,"failed acknowledgement never publishes the requested mode");
  NoiseSettingState noise=new NoiseSettingState();byte[] raw={0,0,0,0,0,2};
  for(int mode:new int[]{1,2,0}){
   noise.accepted(7,mode);byte[] merged=noise.merge(7,0x1000,raw);
   check(merged[3]==mode&&merged[5]==2&&raw[3]==0,"stale polls preserve acknowledged mode and other fields");
   check(noise.merge(8,0x1000,raw)[3]==0,"reconnect discards the previous connection selection");
  }
  noise.accepted(7,2);Device recording=new Device();recording.initial=noise.merge(7,0x1000,raw);
  SettingUpdate.apply(0x1000,0,1,recording);
  check(recording.written[3]==2&&recording.written[0]==1,"recording changes preserve the acknowledged noise mode");
  System.out.println("Noise off/weak/strong, preserved recording/tone, delayed and timed-out reads, no false success/replayed writes, session failure and stereo guard: PASS");
 }
}
