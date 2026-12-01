package com.tianshu.miaoji;
public final class TailVoiceDetectorTest {
 static boolean signal(int kind){TailVoiceDetector d=new TailVoiceDetector(48000);for(int i=0;i<144000;i++)d.accept((short)(kind==0?0:kind==1?3000:kind==2?(i==2000?20000:0):6000*Math.sin(2*Math.PI*220*i/48000)));return d.voice();}
 public static void main(String[] args){if(signal(0)||signal(1)||signal(2)||!signal(3))throw new AssertionError("Local activity threshold");System.out.println("Silence, DC offset and isolated click rejection, voiced-like activity: PASS");}
}
