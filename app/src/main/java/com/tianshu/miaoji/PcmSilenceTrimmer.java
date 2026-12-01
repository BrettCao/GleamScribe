package com.tianshu.miaoji;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Conservative energy-based pause compression for 16 kHz mono signed PCM16. */
public final class PcmSilenceTrimmer {
 private static final int FRAME=640, PAD=15, MAX_GAP=120;
 private PcmSilenceTrimmer(){}
 public static byte[] trim(byte[] input) {
  int length=input.length-(input.length%2); if(length==0)return new byte[0];
  int frames=(length+FRAME-1)/FRAME; boolean[] active=new boolean[frames]; int peakAll=0;
  for(int frame=0;frame<frames;frame++){int end=Math.min(length,(frame+1)*FRAME),start=frame*FRAME,count=0,peak=0;double sum=0;for(int i=start;i+1<end;i+=2){int v=(short)((input[i]&255)|(input[i+1]<<8));int a=Math.abs(v);peak=Math.max(peak,a);sum+=(double)v*v;count++;}peakAll=Math.max(peakAll,peak);active[frame]=count>0&&Math.sqrt(sum/count)>=150&&peak>=400;}
  int first=-1,last=-1;for(int i=0;i<frames;i++)if(active[i]){if(first<0)first=i;last=i;}
  if(first<0)return peakAll>=80?Arrays.copyOf(input,length):new byte[0];
  boolean[] keep=new boolean[frames];for(int i=0;i<frames;i++)if(active[i])Arrays.fill(keep,Math.max(0,i-PAD),Math.min(frames,i+PAD+1),true);
  first=0;while(first<frames&&!keep[first])first++;last=frames-1;while(last>=0&&!keep[last])last--;
  int i=first;while(i<=last){if(keep[i]){i++;continue;}int start=i;while(i<=last&&!keep[i])i++;int gap=i-start;if(gap<=MAX_GAP)Arrays.fill(keep,start,i,true);else{Arrays.fill(keep,start,start+MAX_GAP/2,true);Arrays.fill(keep,i-(MAX_GAP-MAX_GAP/2),i,true);}}
  ByteArrayOutputStream out=new ByteArrayOutputStream(length);for(i=first;i<=last;i++)if(keep[i]){int start=i*FRAME;out.write(input,start,Math.min(FRAME,length-start));}return out.toByteArray();
 }
}
