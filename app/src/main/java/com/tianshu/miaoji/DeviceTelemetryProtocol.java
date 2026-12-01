package com.tianshu.miaoji;

import java.nio.charset.StandardCharsets;
/** Observed Mic Pro control responses, with length/status/type validation. Unknown values stay unknown. */
final class DeviceTelemetryProtocol {
 private static void validate(byte[] f,int type,int length){
  if(f==null||f.length!=length||(f[0]&255)!=254||(f[1]&255)!=239||f[2]!=1||((f[3]&255)|((f[4]&255)<<8))!=type||((f[7]&255)|((f[8]&255)<<8))!=f.length-9||f[11]!=0)throw new IllegalArgumentException("设备状态响应格式不符");
 }
 static int battery(byte[] f){validate(f,0x1005,48);int value=f[44]&255;if(value>100)throw new IllegalArgumentException("电量范围异常");return value;}
 static long remainingSeconds(byte[] f){validate(f,0x1007,65);long value=0;for(int i=0;i<4;i++)value|=(long)(f[52+i]&255)<<(8*i);if(value==0xffffffffL)throw new IllegalArgumentException("剩余时间未知");return value;}
 static String serial(byte[] f){validate(f,0x1009,62);int end=29;while(end<45&&f[end]!=0){int c=f[end]&255;if(c<33||c>126)throw new IllegalArgumentException("序列号格式异常");end++;}return new String(f,29,end-29,StandardCharsets.US_ASCII);}
}
