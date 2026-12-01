package com.tianshu.miaoji;

public final class MicProDiscoveryTest {
  private static void check(String expected, String advertised, String system) {
    String actual=MicProDiscovery.displayName(advertised,system);
    if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError("Discovery name selection failed");
  }
  public static void main(String[] args) {
    check("Insta360 Mic Pro NEW123","AYNEW1","Insta360 Mic Pro NEW123");
    check("Insta360 Mic Pro NEW456","Insta360 Mic Pro NEW456",null);
    check("INSTA360 MIC PRO 02","  INSTA360 MIC PRO 02  ","AYOTHER");
    check("Insta360 Mic Pro 03","","Insta360 Mic Pro 03");
    check("Insta360 Mic Pro 04",null,"Insta360 Mic Pro 04");
    check(null,"DEMO01",null);
    check(null,"AYNEW1","AYNEW1");
    check(null,null,null);
    check(null,"Headphones","");
    check(null,"Other Insta360 Mic Pro",null);
    byte[] oldData={0x02,0x00,0x54,0x45,0x41,0x10,0x01};
    byte[] newData={0x02,0x00,0x54,0x45,0x41,0x10,0x01,0x01};
    if(!"Insta360 Mic Pro · DEMO02".equals(MicProDiscovery.displayName("DEMO02","DEMO02",true,newData)))throw new AssertionError("New Mic Pro advertisement not recognized");
    if(!"Insta360 Mic Pro · DEMO01".equals(MicProDiscovery.displayName("DEMO01",null,true,oldData)))throw new AssertionError("Original Mic Pro advertisement not recognized");
    if(MicProDiscovery.displayName("DEMO02",null,false,newData)!=null)throw new AssertionError("Both advertisement signatures are required");
    if(MicProDiscovery.displayName("DEMO02",null,true,new byte[]{2,0,0,0,0,0,0})!=null)throw new AssertionError("Unrelated manufacturer data matched");
    if(MicProDiscovery.displayName("DEMO02",null,true,new byte[]{2,0})!=null)throw new AssertionError("Truncated manufacturer data matched");
    System.out.println("PASS: new-device name fallback, independent names, prefix casing/whitespace, unrelated and nameless advertisements.");
  }
}
