package com.tianshu.miaoji;

import java.util.ArrayDeque;

/** Bounded-memory PCM16 pause trimming; one instance spans all sources in a group. */
public final class StreamingSilenceTrimmer {
 public interface Sink { void write(byte[] pcm); }
 private static final int EDGE_FRAMES=10; // 200 ms protects quiet consonants at speech edges.
 private final int frameSamples;
 private final Sink sink;
 private final short[] frame;
 private final ArrayDeque<byte[]> first=new ArrayDeque<>(),last=new ArrayDeque<>();
 private int count,activeFrames;
 private boolean started,finished;
 private long outputSamples;
 public StreamingSilenceTrimmer(int rate,Sink sink){
  if(rate<8000||rate>96000||rate%50!=0)throw new IllegalArgumentException("Unsupported sample rate");
  this.frameSamples=rate/50;this.frame=new short[frameSamples];this.sink=sink;
 }
 public void accept(short value){if(finished)throw new IllegalStateException("Already finished");frame[count++]=value;if(count==frameSamples)flushFrame();}
 private void emit(byte[] pcm){sink.write(pcm);outputSamples+=pcm.length/2;}
 private void flushFrame(){
  if(count==0)return;
  double sum=0,square=0;int peak=0;
  for(int i=0;i<count;i++){int value=frame[i];sum+=value;square+=(double)value*value;peak=Math.max(peak,Math.abs(value));}
  double variance=Math.max(0,square/count-(sum/count)*(sum/count));
  boolean active=Math.sqrt(variance)>=150&&peak>=400;
  byte[] pcm=new byte[count*2];for(int i=0;i<count;i++){pcm[i*2]=(byte)frame[i];pcm[i*2+1]=(byte)(frame[i]>>8);}
  if(active){
   activeFrames++;started=true;
   while(!first.isEmpty())emit(first.removeFirst());while(!last.isEmpty())emit(last.removeFirst());emit(pcm);
  }else if(!started){
   if(first.size()==EDGE_FRAMES)first.removeFirst();first.addLast(pcm);
  }else if(first.size()<EDGE_FRAMES)first.addLast(pcm);
  else{if(last.size()==EDGE_FRAMES)last.removeFirst();last.addLast(pcm);}
  count=0;
 }
 public void finish(){
  if(finished)return;flushFrame();finished=true;
  // Only a short real-audio buffer at the word boundary survives at the end.
  if(started){int remaining=EDGE_FRAMES;while(remaining-->0&&!first.isEmpty())emit(first.removeFirst());}
  first.clear();last.clear();
 }
 public boolean hasSound(){if(!finished)throw new IllegalStateException("Not finished");return activeFrames>=2;}
 public long outputSamples(){return outputSamples;}
}
