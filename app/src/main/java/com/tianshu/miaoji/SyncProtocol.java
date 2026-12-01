package com.tianshu.miaoji;

import java.nio.charset.StandardCharsets;

/** Pure framing helpers for the observed AA 10 recording channel. */
final class SyncProtocol {
 private SyncProtocol(){}
 private static final int[] CRC_TABLE=new int[256];
 static {for(int i=0;i<256;i++){int c=i<<8;for(int bit=0;bit<8;bit++)c=((c<<1)^((c&0x8000)!=0?0x1021:0))&0xffff;CRC_TABLE[i]=c;}}
 static int crc16(byte[] bytes,int length){return crc16Update(0xffff,bytes,0,length);}
 static int crc16Update(int crc,byte[] bytes,int offset,int length){
  if(offset<0||length<0||offset>bytes.length-length)throw new IllegalArgumentException("invalid range");
  int c=crc&0xffff;
  for(int i=offset,end=offset+length;i<end;i++)c=((c<<8)^CRC_TABLE[((c>>>8)^(bytes[i]&255))&255])&0xffff;
  return c;
 }
 static byte[] request(int type,int format,byte[] payload){if(payload.length>65533)throw new IllegalArgumentException("payload too large");byte[] out=new byte[12+payload.length];out[0]=(byte)0xaa;out[1]=0x10;out[2]=5;out[3]=(byte)type;int size=payload.length+2;out[6]=(byte)size;out[7]=(byte)(size>>8);out[8]=(byte)format;out[9]=(byte)0xff;System.arraycopy(payload,0,out,10,payload.length);return out;}
 static byte[] listRequest(int offset){if(offset<0)throw new IllegalArgumentException("invalid offset");return request(0x60,7,("{\"offset\":"+offset+"}").getBytes(StandardCharsets.UTF_8));}
 static void validateResponse(byte[] frame,int group,int type){if(frame==null||frame.length<12||(frame[0]&255)!=0xaa||(frame[1]&255)!=0x10||(frame[2]&255)!=group||(frame[3]&255)!=type)throw new IllegalArgumentException("invalid frame");int size=(frame[6]&255)|((frame[7]&255)<<8);if(size<2||frame.length!=10+size)throw new IllegalArgumentException("invalid length");int expected=(frame[frame.length-2]&255)|((frame[frame.length-1]&255)<<8);if(crc16(frame,frame.length-2)!=expected)throw new IllegalArgumentException("CRC mismatch");}
}
