package com.tianshu.miaoji;

import java.io.*;
import java.util.Base64;

/** Encodes a complete file directly into the HTTP body with bounded memory. */
public final class AudioUploadStream {
 private AudioUploadStream(){}
 public interface Progress {void uploaded(long bytes);}
 public static long contentLength(byte[] prefix,byte[] suffix,long audioBytes){
  if(audioBytes<=0||audioBytes>100L*1024*1024)throw new IllegalArgumentException("音频大小超出极速识别范围");
  return prefix.length+((audioBytes+2)/3)*4+suffix.length;
 }
 public static void write(InputStream input,OutputStream output,byte[] prefix,byte[] suffix,long expected,Progress progress)throws IOException{
  contentLength(prefix,suffix,expected);output.write(prefix);
  OutputStream leaveOpen=new FilterOutputStream(output){
   @Override public void write(byte[] b,int offset,int length)throws IOException{out.write(b,offset,length);}
   @Override public void close()throws IOException{flush();}
  };
  long copied=0;
  try(OutputStream encoded=Base64.getEncoder().wrap(leaveOpen)){
   byte[] buffer=new byte[64*1024];int count;
   while((count=input.read(buffer))!=-1){
    if(count==0)continue;
    if(copied+count>expected)throw new IOException("上传期间音频文件发生变化");
    encoded.write(buffer,0,count);copied+=count;progress.uploaded(copied);
   }
   if(copied!=expected)throw new IOException("音频文件不完整");
  }
  output.write(suffix);output.flush();
 }
 public static byte[] pcmWavHeader(long pcmBytes){
  if(pcmBytes<=0||pcmBytes>100L*1024*1024-44||(pcmBytes&1)!=0)throw new IllegalArgumentException("PCM 音频长度无效");
  byte[] h=new byte[44];putAscii(h,0,"RIFF");le32(h,4,pcmBytes+36);putAscii(h,8,"WAVEfmt ");le32(h,16,16);
  h[20]=1;h[22]=1;le32(h,24,16000);le32(h,28,32000);h[32]=2;h[34]=16;putAscii(h,36,"data");le32(h,40,pcmBytes);return h;
 }
 private static void le32(byte[] data,int offset,long value){for(int i=0;i<4;i++)data[offset+i]=(byte)(value>>>(i*8));}
 private static void putAscii(byte[] data,int offset,String value){for(int i=0;i<value.length();i++)data[offset+i]=(byte)value.charAt(i);}
}
