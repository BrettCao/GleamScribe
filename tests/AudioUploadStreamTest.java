package com.tianshu.miaoji;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

public final class AudioUploadStreamTest {
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
 private interface Action{void run()throws Exception;}
 private static void invalid(Action action)throws Exception{try{action.run();throw new AssertionError("invalid input accepted");}catch(IOException|IllegalArgumentException expected){}}
 private static final class Sink extends ByteArrayOutputStream {boolean closed;public void close(){closed=true;}}
 public static void main(String[] args)throws Exception{
  Random random=new Random(404);byte[] prefix="{\"user\":{\"uid\":\"test\"},\"audio\":{\"format\":\"ogg\",\"data\":\"".getBytes(StandardCharsets.UTF_8);
  byte[] suffix="\"},\"request\":{\"model_name\":\"bigmodel\"}}".getBytes(StandardCharsets.UTF_8);
  for(int size:new int[]{1,2,3,65535,65536,65537,3*1024*1024+73}){
   byte[] audio=new byte[size];random.nextBytes(audio);Sink sink=new Sink();long[] progress={0};
   // Deliberately return very short reads, as the Ogg normalizer returns one page at a time.
   InputStream input=new ByteArrayInputStream(audio){public synchronized int read(byte[] b,int offset,int length){return super.read(b,offset,Math.min(length,479));}};
   AudioUploadStream.write(input,sink,prefix,suffix,size,sent->{check(sent>=progress[0]&&sent<=size,"monotonic byte progress");progress[0]=sent;});
   check(!sink.closed,"base64 finalization must leave the HTTP sink open for JSON suffix");
   check(sink.size()==AudioUploadStream.contentLength(prefix,suffix,size),"exact HTTP content length including base64 padding");
   JSONObject json=new JSONObject(sink.toString("UTF-8"));
   check(Arrays.equals(audio,Base64.getDecoder().decode(json.getJSONObject("audio").getString("data"))),"server receives original bytes exactly");
   check(json.getJSONObject("request").getString("model_name").equals("bigmodel")&&progress[0]==size,"valid JSON suffix and completed progress");
  }
  invalid(()->AudioUploadStream.write(new ByteArrayInputStream(new byte[1]),new Sink(),prefix,suffix,2,sent->{}));
  invalid(()->AudioUploadStream.write(new ByteArrayInputStream(new byte[3]),new Sink(),prefix,suffix,2,sent->{}));
  invalid(()->AudioUploadStream.contentLength(prefix,suffix,101L*1024*1024));
  byte[] header=AudioUploadStream.pcmWavHeader(32000);ByteBuffer b=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
  check(header.length==44&&new String(header,0,4,StandardCharsets.US_ASCII).equals("RIFF"),"WAV header");
  check(b.getInt(4)==32036&&b.getShort(20)==1&&b.getShort(22)==1&&b.getInt(24)==16000&&b.getInt(28)==32000&&b.getShort(34)==16&&b.getInt(40)==32000,"PCM converted to mono 16-bit/16kHz WAV without re-encoding");
  invalid(()->AudioUploadStream.pcmWavHeader(3));
  System.out.println("Streaming Base64 JSON, short reads, padding/content length, exact bytes, progress, file mutation and PCM WAV header: PASS");
 }
}
