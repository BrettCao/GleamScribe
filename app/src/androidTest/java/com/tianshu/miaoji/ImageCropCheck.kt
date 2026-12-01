package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import java.io.File

internal object ImageCropCheck {
 fun run(context:Context):Pair<Int,Bundle>{
  val result=Bundle();var status=Activity.RESULT_OK
  val file=File.createTempFile("crop-check-",".jpg",context.cacheDir)
  val bitmaps=mutableListOf<Bitmap>()
  fun keep(image:Bitmap)=image.also{bitmaps.add(it)}
  try{
   val image=keep(Bitmap.createBitmap(480,240,Bitmap.Config.ARGB_8888))
   for(y in 0 until 240)for(x in 0 until 480)image.setPixel(x,y,when{ x<160->Color.RED;x<320->Color.GREEN;else->Color.BLUE })
   val center=keep(ImageCrop.render(image,CropTransform()))
   check(center.width==240&&center.height==240)
   check(center.getPixel(0,120)==Color.RED&&center.getPixel(120,120)==Color.GREEN&&center.getPixel(239,120)==Color.BLUE)
   val left=keep(ImageCrop.render(image,CropTransform(x=10000f)))
   val right=keep(ImageCrop.render(image,CropTransform(x=-10000f)))
   check(left.getPixel(120,120)==Color.RED&&right.getPixel(120,120)==Color.BLUE)
   val zoom=keep(ImageCrop.render(image,CropTransform(zoom=2f)))
   check(zoom.getPixel(0,120)==Color.GREEN&&zoom.getPixel(239,120)==Color.GREEN)
   val pinch=ImageCrop.move(480,240,CropTransform(),2f,0f,0f,60f,0f)
   val focused=keep(ImageCrop.render(image,pinch))
   check(focused.getPixel(180,120)==center.getPixel(180,120))
   val transparent=keep(Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888))
   val white=keep(ImageCrop.render(transparent,CropTransform()))
   check(white.getPixel(120,120)==Color.WHITE)
   file.outputStream().use{check(image.compress(Bitmap.CompressFormat.JPEG,100,it))}
   ExifInterface(file.absolutePath).apply{setAttribute(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_ROTATE_90.toString());saveAttributes()}
   val oriented=keep(ImageCrop.load(context,Uri.fromFile(file)))
   check(oriented.width==240&&oriented.height==480)
   result.putString("stream","\nCrop output, pan limits, zoom, pinch focus, transparency and EXIF orientation: PASS\n")
  }catch(t:Throwable){status=Activity.RESULT_CANCELED;result.putString("stream","\nCrop check FAIL: ${t.javaClass.simpleName}\n")}
  finally{bitmaps.forEach{it.recycle()};file.delete()}
  return status to result
 }
}
