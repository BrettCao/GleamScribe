package com.tianshu.miaoji;

/** Last acknowledged noise selection, valid only for its BLE connection. */
final class NoiseSettingState {
 private long epoch=-1;
 private int mode=-1;
 void accepted(long connection,int value){
  if(value<0||value>2)throw new IllegalArgumentException("降噪参数无效");
  epoch=connection;mode=value;
 }
 byte[] merge(long connection,int attribute,byte[] raw){
  byte[] value=raw.clone();
  if(attribute==0x1000&&value.length==6&&epoch==connection&&mode>=0)value[3]=(byte)mode;
  return value;
 }
}
