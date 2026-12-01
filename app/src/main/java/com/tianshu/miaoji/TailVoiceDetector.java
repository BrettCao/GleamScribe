package com.tianshu.miaoji;

/** Local PCM activity heuristic, not speaker identification. No cloud or neural model. */
public final class TailVoiceDetector {
 private final int sampleRate;
 private final int frameSamples;
 private int count,crossings,peak,activeFrames,totalFrames;
 private double square,mean;
 private short previous;
 public TailVoiceDetector(int sampleRate){if(sampleRate<8000||sampleRate>96000)throw new IllegalArgumentException();this.sampleRate=sampleRate;frameSamples=sampleRate/50;}
 public void accept(short value){
  if(count>0&&(value<0)!=(previous<0))crossings++;
  previous=value;peak=Math.max(peak,Math.abs((int)value));square+=(double)value*value;mean+=value;count++;
  if(count>=frameSamples)finishFrame();
 }
 private void finishFrame(){
  if(count==0)return;
  double variance=Math.max(0,square/count-(mean/count)*(mean/count));
  double zcr=crossings*(double)sampleRate/count;
  if(Math.sqrt(variance)>=150&&peak>=400&&zcr>=60&&zcr<=12000)activeFrames++;
  totalFrames++;count=0;crossings=0;peak=0;square=0;mean=0;
 }
 public boolean voice(){finishFrame();return activeFrames>=2;}
}
