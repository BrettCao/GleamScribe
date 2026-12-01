package com.tianshu.miaoji;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Six-color conversion shared by the preview and the device upload. */
public final class EInkPalette {
 private EInkPalette(){}
 private static final int[] COLORS={Color.BLACK,Color.WHITE,Color.YELLOW,Color.RED,Color.BLUE,Color.GREEN};
 public static int nearestIndex(int pixel){
  int a=Color.alpha(pixel),r=(Color.red(pixel)*a+255*(255-a))/255,g=(Color.green(pixel)*a+255*(255-a))/255,b=(Color.blue(pixel)*a+255*(255-a))/255;
  long best=Long.MAX_VALUE;int index=0;
  for(int i=0;i<COLORS.length;i++){int c=COLORS[i];long dr=r-Color.red(c),dg=g-Color.green(c),db=b-Color.blue(c),distance=dr*dr+dg*dg+db*db;if(distance<best){best=distance;index=i;}}
  return index;
 }
 public static Bitmap convert(Bitmap source,boolean natural){
  if(natural)return convert(source);
  int width=source.getWidth(),height=source.getHeight();Bitmap out=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);int[] row=new int[width];
  for(int y=0;y<height;y++){source.getPixels(row,0,width,0,y,width,1);for(int x=0;x<width;x++)row[x]=COLORS[nearestIndex(row[x])];out.setPixels(row,0,width,0,y,width,1);}
  return out;
 }
 public static Bitmap convert(Bitmap source){
  Bitmap out=Bitmap.createBitmap(source.getWidth(),source.getHeight(),Bitmap.Config.ARGB_8888);int width=source.getWidth(),height=source.getHeight();int[] row=new int[width];float[] current=new float[(width+2)*3],next=new float[(width+2)*3];
  for(int y=0;y<height;y++){
   source.getPixels(row,0,width,0,y,width,1);
   for(int x=0;x<width;x++){
    int pixel=row[x],a=Color.alpha(pixel),p=(x+1)*3;
    int r=clamp((Color.red(pixel)*a+255*(255-a))/255f+current[p]),g=clamp((Color.green(pixel)*a+255*(255-a))/255f+current[p+1]),b=clamp((Color.blue(pixel)*a+255*(255-a))/255f+current[p+2]);
    int chosen=COLORS[nearestIndex(Color.rgb(r,g,b))];row[x]=chosen;
    float er=r-Color.red(chosen),eg=g-Color.green(chosen),eb=b-Color.blue(chosen);
    spread(current,p+3,er,eg,eb,7f/16);spread(next,p-3,er,eg,eb,3f/16);spread(next,p,er,eg,eb,5f/16);spread(next,p+3,er,eg,eb,1f/16);
   }
   out.setPixels(row,0,width,0,y,width,1);float[] old=current;current=next;next=old;java.util.Arrays.fill(next,0f);
  }
  return out;
 }
 private static int clamp(float value){return Math.max(0,Math.min(255,Math.round(value)));}
 private static void spread(float[] errors,int i,float r,float g,float b,float weight){errors[i]+=r*weight;errors[i+1]+=g*weight;errors[i+2]+=b*weight;}
 public static int deviceCode(int pixel,int blueCode,int greenCode){int index=nearestIndex(pixel);if(index==4){if(blueCode<0)throw new IllegalStateException("蓝色编码尚未完成校准，请先使用官方应用设置蓝色图案");return blueCode;}if(index==5){if(greenCode<0)throw new IllegalStateException("绿色编码尚未完成校准，请先使用官方应用设置绿色图案");return greenCode;}return index;}
}
