package com.tianshu.miaoji;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class SyncProtocolTest {
 private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
 private static void invalid(byte[] input){try{SyncProtocol.validateResponse(input,6,0x66);throw new AssertionError("bad packet accepted");}catch(IllegalArgumentException expected){}}
 public static void main(String[] args){
  byte[] standard="123456789".getBytes(StandardCharsets.US_ASCII);check(SyncProtocol.crc16(standard,standard.length)==0x29b1,"CRC-16/CCITT-FALSE vector");
  byte[] expected=new byte[]{(byte)0xaa,0x10,0x05,0x60,0,0,0x0e,0,0x07,(byte)0xff,0x7b,0x22,0x6f,0x66,0x66,0x73,0x65,0x74,0x22,0x3a,0x30,0x7d,0,0};check(Arrays.equals(expected,SyncProtocol.listRequest(0)),"observed list request");
  byte[] sample=new byte[]{(byte)0xaa,0x10,0x06,0x66,0,0,0x12,0,0x02,0x04,0x04,0,0,0,0,0x02,0x01,0,0x05,0x01,0,(byte)0xff,0x4f,0x67,0x67,0x53,0,0};int crc=SyncProtocol.crc16(sample,sample.length-2);sample[sample.length-2]=(byte)crc;sample[sample.length-1]=(byte)(crc>>8);SyncProtocol.validateResponse(sample,6,0x66);
  byte[] corrupt=sample.clone();corrupt[22]^=1;invalid(corrupt);invalid(Arrays.copyOf(sample,sample.length-1));byte[] wrong=sample.clone();wrong[3]=0x65;invalid(wrong);
  System.out.println("Sync CRC, list request, packet validation and corruption checks passed.");
 }
}
