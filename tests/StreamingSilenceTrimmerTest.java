package com.tianshu.miaoji;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

public final class StreamingSilenceTrimmerTest {
 static final int RATE=48000;
 static void segment(StreamingSilenceTrimmer t,int ms,int amplitude){for(int i=0;i<(long)RATE*ms/1000;i++)t.accept((short)(amplitude*Math.sin(2*Math.PI*220*i/RATE)));}
 static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
 public static void main(String[] args){
  ByteArrayOutputStream out=new ByteArrayOutputStream();StreamingSilenceTrimmer t=new StreamingSilenceTrimmer(RATE,out::writeBytes);
  segment(t,2000,0);segment(t,1000,6000);segment(t,10000,0);segment(t,1000,6000);segment(t,4000,0);t.finish();
  check(t.hasSound(),"normal speech-like audio retained");
  check(t.outputSamples()==(long)RATE*2800/1000,"only 200ms word-edge buffers, not a fixed 3s pause");
  byte[] result=out.toByteArray();int voiceBytes=RATE*2;
  check(Arrays.equals(Arrays.copyOfRange(result,RATE*2/5,RATE*2/5+voiceBytes),Arrays.copyOfRange(result,result.length-RATE*2/5-voiceBytes,result.length-RATE*2/5)),"all active samples unchanged and in order");
  for(int amplitude:new int[]{0,20,100}){StreamingSilenceTrimmer blank=new StreamingSilenceTrimmer(RATE,pcm->{});segment(blank,10000,amplitude);blank.finish();check(!blank.hasSound()&&blank.outputSamples()==0,"blank/low-volume invalid audio skips upload");}
  StreamingSilenceTrimmer dc=new StreamingSilenceTrimmer(RATE,pcm->{});for(int i=0;i<RATE;i++)dc.accept((short)2000);dc.finish();check(!dc.hasSound(),"DC offset is not sound");
  StreamingSilenceTrimmer continuous=new StreamingSilenceTrimmer(RATE,pcm->{});segment(continuous,2000,6000);continuous.finish();check(continuous.outputSamples()==RATE*2L,"continuous voice not shortened");
  StreamingSilenceTrimmer shortGap=new StreamingSilenceTrimmer(RATE,pcm->{});segment(shortGap,1000,6000);segment(shortGap,100,0);segment(shortGap,1000,6000);shortGap.finish();check(shortGap.outputSamples()==RATE*2100L/1000,"short natural pause retained");
  System.out.println("Low-volume/silence cleanup, no fixed 3s retention, word edges, active samples, continuous audio, natural pauses and pure-blank skip: PASS");
 }
}
