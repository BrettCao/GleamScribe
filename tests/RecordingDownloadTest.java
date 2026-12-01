package com.tianshu.miaoji;

import java.io.*;
import java.util.*;

public final class RecordingDownloadTest {
 private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
 private interface Action {void run()throws Exception;}
 private static void invalid(Action action)throws Exception{try{action.run();throw new AssertionError("invalid transfer accepted");}catch(IOException expected){}}
 private static int referenceCrc(int crc,byte[] bytes,int offset,int length){for(int i=offset;i<offset+length;i++){crc^=(bytes[i]&255)<<8;for(int j=0;j<8;j++)crc=((crc<<1)^((crc&0x8000)!=0?0x1021:0))&0xffff;}return crc;}
 private static byte[] packet(byte[] data,int start,int length,int sequence){
  byte[] frame=new byte[24+length];frame[0]=(byte)0xaa;frame[1]=0x10;frame[2]=6;frame[3]=0x66;
  int size=frame.length-10;frame[6]=(byte)size;frame[7]=(byte)(size>>8);
  for(int i=0;i<4;i++)frame[11+i]=(byte)(sequence>>>(8*i));
  System.arraycopy(data,start,frame,22,length);int crc=referenceCrc(0xffff,frame,0,frame.length-2);
  frame[frame.length-2]=(byte)crc;frame[frame.length-1]=(byte)(crc>>8);return frame;
 }
 private static final class Counter extends OutputStream {
  final ByteArrayOutputStream data=new ByteArrayOutputStream();int writes;
  @Override public void write(int b){writes++;data.write(b);}
  @Override public void write(byte[] b,int offset,int length){writes++;data.write(b,offset,length);}
 }
 public static void main(String[] args)throws Exception{
  Random random=new Random(731);byte[] audio=new byte[3*1024*1024+73];random.nextBytes(audio);
  audio[0]='O';audio[1]='g';audio[2]='g';audio[3]='S';int crc=referenceCrc(0xffff,audio,0,audio.length);
  check(SyncProtocol.crc16(audio,audio.length)==crc,"table CRC equals independent bitwise reference");
  int rolling=0xffff;for(int offset=0;offset<audio.length;offset+=479)rolling=SyncProtocol.crc16Update(rolling,audio,offset,Math.min(479,audio.length-offset));
  check(rolling==crc,"incremental CRC across arbitrary offsets");
  for(int chunk:new int[]{220,480,4096}){
   Counter sink=new Counter();BufferedOutputStream buffered=new BufferedOutputStream(sink,64*1024);
   long packets=(audio.length+chunk-1)/chunk;RecordingDownload download=new RecordingDownload(buffered,audio.length,chunk,packets,crc);
   for(int i=0,offset=0;offset<audio.length;i++,offset+=chunk){byte[] frame=packet(audio,offset,Math.min(chunk,audio.length-offset),i);SyncProtocol.validateResponse(frame,6,0x66);download.accept(frame);}
   download.verify();buffered.flush();check(Arrays.equals(audio,sink.data.toByteArray()),"exact reconstructed audio");
   check(download.percent()==100&&download.written()==audio.length,"completed counters");
   check(sink.writes<=audio.length/60000+2,"buffered disk writes");
   invalid(()->download.accept(packet(audio,0,chunk,0)));
   System.out.println("chunk="+chunk+" packets="+packets+" sink_writes="+sink.writes+" exact_audio_and_crc=PASS");
  }
  RecordingDownload missing=new RecordingDownload(new ByteArrayOutputStream(),audio.length,480,(audio.length+479)/480,crc);
  invalid(missing::verify);invalid(()->missing.accept(packet(audio,0,480,1)));
  invalid(()->missing.accept(packet(audio,0,479,0)));
  byte[] shortData=Arrays.copyOf(audio,97);
  RecordingDownload corrupt=new RecordingDownload(new ByteArrayOutputStream(),97,480,1,referenceCrc(0xffff,shortData,0,97)^1);
  corrupt.accept(packet(shortData,0,97,0));invalid(corrupt::verify);
  invalid(()->new RecordingDownload(new ByteArrayOutputStream(),97,480,2,crc));
  OutputStream failed=new OutputStream(){public void write(int b)throws IOException{throw new IOException("disk full");}};
  RecordingDownload diskFailure=new RecordingDownload(failed,97,480,1,crc);
  invalid(()->diskFailure.accept(packet(shortData,0,97,0)));check(diskFailure.written()==0,"failed disk write does not advance");
  System.out.println("Truncation, wrong order, duplicate, short packet, bad CRC, bad metadata and disk failure: PASS");
 }
}
