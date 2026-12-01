package com.tianshu.miaoji;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Parser for the observed version field in a successful 0x1001 response. */
final class DeviceInfoProtocol {
 private static final Pattern VERSION=Pattern.compile("[0-9]+(?:\\.[0-9]+){1,4}(?:[-+][A-Za-z0-9._-]+)?");
 static String candidateFirmware(byte[] frame){
  if(frame==null||frame.length<60||(frame[0]&255)!=0xfe||(frame[1]&255)!=0xef||(frame[3]&255)!=1||(frame[4]&255)!=0x10||frame[11]!=0)return "";
  int body=(frame[7]&255)|((frame[8]&255)<<8);if(body!=frame.length-9)return "";
  int end=28;while(end<44&&frame[end]!=0){int c=frame[end]&255;if(c<32||c>126)return "";end++;}
  if(end==28)return "";String value=new String(frame,28,end-28,StandardCharsets.US_ASCII).trim();return VERSION.matcher(value).matches()?value:"";
 }
}
