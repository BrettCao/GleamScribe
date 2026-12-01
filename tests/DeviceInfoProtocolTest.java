package com.tianshu.miaoji;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
public final class DeviceInfoProtocolTest {
 public static void main(String[] args){byte[] f=new byte[60];f[0]=(byte)0xfe;f[1]=(byte)0xef;f[2]=1;f[3]=1;f[4]=0x10;f[7]=51;byte[] v="2.0.2.4".getBytes(StandardCharsets.US_ASCII);System.arraycopy(v,0,f,28,v.length);
  if(!DeviceInfoProtocol.candidateFirmware(f).equals("2.0.2.4"))throw new AssertionError("valid version");
  f[11]=1;if(!DeviceInfoProtocol.candidateFirmware(f).isEmpty())throw new AssertionError("error response");f[11]=0;
  f[7]=50;if(!DeviceInfoProtocol.candidateFirmware(f).isEmpty())throw new AssertionError("bad length");f[7]=51;
  Arrays.fill(f,28,44,(byte)0);f[28]='x';if(!DeviceInfoProtocol.candidateFirmware(f).isEmpty())throw new AssertionError("non-version");
  if(!DeviceInfoProtocol.candidateFirmware(new byte[10]).isEmpty())throw new AssertionError("truncated");
  System.out.println("Device info version parser passed"); }
}
