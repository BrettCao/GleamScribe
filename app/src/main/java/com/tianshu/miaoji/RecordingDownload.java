package com.tianshu.miaoji;

import java.io.IOException;
import java.io.OutputStream;

/** Consumes validated recording frames in order without allocating a payload copy. */
final class RecordingDownload {
 private final OutputStream output;
 private final long size,packets;
 private final int chunk,expectedCrc;
 private long written,sequence;
 private int crc=0xffff;

 RecordingDownload(OutputStream output,long size,int chunk,long packets,int expectedCrc)throws IOException{
  if(size<=0||size>200L*1024*1024||chunk<=0||chunk>4096||packets<=0||packets>1_000_000||packets!=(size+chunk-1)/chunk||expectedCrc<0||expectedCrc>65535)
   throw new IOException("录音下载参数不匹配");
  this.output=output;this.size=size;this.chunk=chunk;this.packets=packets;this.expectedCrc=expectedCrc;
 }
 void accept(byte[] frame)throws IOException{
  if(frame.length<24||sequence>=packets||u32(frame,11)!=sequence)throw new IOException("录音分包缺失或乱序");
  int length=frame.length-24;
  if(length!=Math.min((long)chunk,size-written))throw new IOException("录音分包长度异常");
  output.write(frame,22,length);
  crc=SyncProtocol.crc16Update(crc,frame,22,length);
  written+=length;sequence++;
 }
 long written(){return written;}
 int percent(){return (int)(written*100/size);}
 boolean complete(){return sequence==packets;}
 void verify()throws IOException{
  if(!complete()||written!=size||crc!=expectedCrc)throw new IOException("录音文件完整性校验失败");
 }
 private static long u32(byte[] b,int p){return ((long)b[p]&255)|(((long)b[p+1]&255)<<8)|(((long)b[p+2]&255)<<16)|(((long)b[p+3]&255)<<24);}
}
