package com.tianshu.miaoji

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import kotlin.math.max

internal data class CropTransform(val zoom:Float=1f,val x:Float=0f,val y:Float=0f)

internal object ImageCrop {
 fun load(context:Context,uri:Uri):Bitmap {
  val resolver=context.contentResolver
  val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
  resolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)}
  require(bounds.outWidth>0&&bounds.outHeight>0){"无法读取图片"}
  var sample=1
  while(bounds.outWidth/sample>1536||bounds.outHeight/sample>1536)sample*=2
  val bitmap=resolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}?:error("无法读取图片")
  val orientation=runCatching{resolver.openInputStream(uri)?.use{ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)}}.getOrNull()?:ExifInterface.ORIENTATION_NORMAL
  val matrix=Matrix()
  when(orientation){
   ExifInterface.ORIENTATION_FLIP_HORIZONTAL->matrix.setScale(-1f,1f)
   ExifInterface.ORIENTATION_ROTATE_180->matrix.setRotate(180f)
   ExifInterface.ORIENTATION_FLIP_VERTICAL->matrix.setScale(1f,-1f)
   ExifInterface.ORIENTATION_TRANSPOSE->{matrix.setRotate(90f);matrix.postScale(-1f,1f)}
   ExifInterface.ORIENTATION_ROTATE_90->matrix.setRotate(90f)
   ExifInterface.ORIENTATION_TRANSVERSE->{matrix.setRotate(-90f);matrix.postScale(-1f,1f)}
   ExifInterface.ORIENTATION_ROTATE_270->matrix.setRotate(-90f)
  }
  if(matrix.isIdentity)return bitmap
  return try{Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)}finally{bitmap.recycle()}
 }
 fun constrain(width:Int,height:Int,value:CropTransform):CropTransform {
  require(width>0&&height>0)
  val zoom=value.zoom.coerceIn(1f,6f)
  val scale=max(240f/width,240f/height)*zoom
  val limitX=max(0f,(width*scale-240f)/2)
  val limitY=max(0f,(height*scale-240f)/2)
  return CropTransform(zoom,value.x.coerceIn(-limitX,limitX),value.y.coerceIn(-limitY,limitY))
 }
 fun move(width:Int,height:Int,value:CropTransform,zoomFactor:Float,panX:Float,panY:Float,focusX:Float=0f,focusY:Float=0f):CropTransform {
  val zoom=(value.zoom*zoomFactor).coerceIn(1f,6f)
  val ratio=zoom/value.zoom
  return constrain(width,height,CropTransform(zoom,ratio*value.x+(1-ratio)*focusX+panX,ratio*value.y+(1-ratio)*focusY+panY))
 }
 fun render(source:Bitmap,value:CropTransform):Bitmap {
  val crop=constrain(source.width,source.height,value)
  val scale=max(240f/source.width,240f/source.height)*crop.zoom
  val width=source.width*scale;val height=source.height*scale
  return Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888).also{out->
   val canvas=Canvas(out);canvas.drawColor(Color.WHITE)
   val left=(240-width)/2+crop.x;val top=(240-height)/2+crop.y
   canvas.drawBitmap(source,null,RectF(left,top,left+width,top+height),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
  }
 }
}
