package com.tianshu.miaoji;
public final class DeviceTelemetryProtocolTest {
 private static byte[] frame(int type,int size){byte[] f=new byte[size];f[0]=(byte)254;f[1]=(byte)239;f[2]=1;f[3]=(byte)type;f[4]=(byte)(type>>8);f[7]=(byte)(size-9);return f;}
 private static void rejects(Runnable action){try{action.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("malformed data accepted");}
 public static void main(String[] args){
  byte[] battery=frame(0x1005,48);battery[44]=95;if(DeviceTelemetryProtocol.battery(battery)!=95)throw new AssertionError();battery[44]=101;rejects(()->DeviceTelemetryProtocol.battery(battery));
  byte[] storage=frame(0x1007,65);long seconds=5778360;for(int i=0;i<4;i++)storage[52+i]=(byte)(seconds>>(8*i));if(DeviceTelemetryProtocol.remainingSeconds(storage)!=1605*3600+6*60)throw new AssertionError("observed time mismatch");storage[11]=1;rejects(()->DeviceTelemetryProtocol.remainingSeconds(storage));storage[11]=0;storage[7]=0;rejects(()->DeviceTelemetryProtocol.remainingSeconds(storage));
  byte[] serial=frame(0x1009,62);byte[] id="DEMO123456".getBytes(java.nio.charset.StandardCharsets.US_ASCII);System.arraycopy(id,0,serial,29,id.length);if(!DeviceTelemetryProtocol.serial(serial).equals("DEMO123456"))throw new AssertionError();rejects(()->DeviceTelemetryProtocol.battery(new byte[11]));
  System.out.println("Device telemetry: battery, remaining time, serial, malformed frames PASS");
 }
}
