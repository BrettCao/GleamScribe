package com.tianshu.miaoji;

import java.util.Arrays;

/** Confirms readable settings; noise uses the acknowledgement because readback is stale. */
final class SettingUpdate {
 static final class ReadTimeout extends Exception {
  ReadTimeout(String message){super(message);}
 }
 interface Control {
  byte[] read(int attribute,int timeoutMs)throws Exception;
  void write(int attribute,byte[] value)throws Exception;
  void observed(byte[] value)throws Exception;
  long now();
  void sleep(long millis)throws Exception;
 }
 static final class Result {
  final boolean confirmed;
  final int actual;
  Result(boolean confirmed,int actual){this.confirmed=confirmed;this.actual=actual;}
 }
 static Result apply(int attribute,int index,int requested,Control control)throws Exception {
  if(attribute!=0x1000&&attribute!=0x1012)throw new IllegalArgumentException("配置参数无效");
  int count=attribute==0x1000?6:12;
  if(index<0||index>=count||requested<0||requested>255)throw new IllegalArgumentException("配置参数无效");
  if(attribute==0x1000&&index==3&&requested>2)throw new IllegalArgumentException("降噪参数无效");
  byte[] current=control.read(attribute,6000);
  validate(current,count);control.observed(Arrays.copyOf(current,count));
  if(attribute==0x1012&&index==3&&(current[1]&255)!=0)throw new IllegalStateException("立体声开启时不可选择文件类型");
  boolean noise=attribute==0x1000&&index==3;
  // Some firmware always reports zero for noise, even after the official app writes it.
  // Never skip an explicit noise-off command based on that stale zero.
  if(!noise&&(current[index]&255)==requested)return new Result(true,requested);
  byte[] changed=Arrays.copyOf(current,count);
  changed[index]=(byte)requested;
  control.write(attribute,changed);
  // Official-app HCI capture: 0x1000 byte 3 is 0/1/2 (off/weak/strong),
  // but 0x1014 keeps reporting zero after all three acknowledged writes.
  if(noise){control.observed(changed);return new Result(false,-1);}
  long deadline=control.now()+12000;
  int actual=-1,attempt=0;
  while(control.now()<deadline){
   long wait=deadline-control.now();
   if(wait<=0)break;
   control.sleep(Math.min(attempt++<4?500:1000,wait));
   long remaining=deadline-control.now();
   if(remaining<=0)break;
   byte[] latest;
   try{latest=control.read(attribute,(int)Math.min(6000,remaining));}
   catch(ReadTimeout transientTimeout){continue;}
   validate(latest,count);control.observed(Arrays.copyOf(latest,count));
   actual=latest[index]&255;
   if(actual==requested)return new Result(true,actual);
  }
  return new Result(false,actual);
 }
 private static void validate(byte[] value,int count){
  if(value==null||value.length!=count)throw new IllegalArgumentException("设备配置响应格式不符");
 }
}
