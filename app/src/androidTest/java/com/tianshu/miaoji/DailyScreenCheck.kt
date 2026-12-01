package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import java.io.File
import java.time.LocalDate

internal object DailyScreenCheck {
 fun run(context:Context):Pair<Int,Bundle>{
  val result=Bundle()
  return try {
   val frame=BitmapFactory.decodeResource(context.resources,R.drawable.mic_frame,BitmapFactory.Options().apply{inScaled=false})
   fun checkLayout(reversed:Boolean){
   val image=DailyScreen.render(context,"示例",LocalDate.of(2026,11,10),5,3,reversed)
   val shift=if(reversed)26 else 0
   check(image.width==240&&image.height==240)
   val colors=setOf(Color.BLACK,Color.WHITE,Color.RED,Color.BLUE)
   var headerInk=0;var leftInk=0;var rightInk=0;var redNumbers=0;var blueNumbers=0
   for(y in 0 until 240)for(x in 0 until 240){
    val pixel=image.getPixel(x,y);check(pixel in colors){"Non-palette edge pixel"}
    if(!reversed&&y>=184||reversed&&y<56)check(pixel==Color.WHITE){"Hardware clearance on wrong side"}
    if(pixel==Color.BLACK){
     if(y<65+shift)headerInk++
     else if(x in 28..115&&y in 65+shift..183+shift)leftInk++
     else if(x in 125..212&&y in 65+shift..183+shift)rightInk++
     else error("Content outside the screen's safe columns")
    }
    if(pixel==Color.RED){check(x in 28..115&&y in 90+shift..158+shift){"Color outside todo number"};redNumbers++}
    if(pixel==Color.BLUE){check(x in 125..212&&y in 90+shift..158+shift){"Color outside meeting number"};blueNumbers++}
    if(pixel!=Color.WHITE){
     val faceX=if(reversed)239-x else x;val faceY=if(reversed)239-y else y
     val fx=(frame.width*(.25+.5*(faceX+.5)/240)).toInt()
     val fy=(frame.height*.24+frame.width*.5*(faceY+.5)/240).toInt()
     check(Color.alpha(frame.getPixel(fx,fy))<128){"Frame covers text at $x,$y, reversed=$reversed"}
    }
   }
   check(headerInk>50&&leftInk>100&&rightInk>100&&redNumbers>100&&blueNumbers>100)
   val converted=EInkPalette.convert(image)
   check(converted.sameAs(image)){"Device conversion changed solid template colors"}
   converted.recycle()
   val encoded=ScreenOrientation.apply(image,reversed)
   for(y in 208 until 240)for(x in 0 until 240)check(encoded.getPixel(x,y)==Color.WHITE){"Important content moved outside the transmitted 208 rows"}
   val displayed=ScreenOrientation.preview(encoded,reversed,true)
   check(displayed.sameAs(image)){"Readback does not match upright layout"}
   val upload=MicManager.prepareScreenUpload(encoded)
   check(upload!==encoded&&upload.sameAs(encoded)){"Native upload resampled template pixels"}
   upload.recycle()
   val whiteRow=(30..230).count{y->(0 until 240).all{x->image.getPixel(x,y)==Color.WHITE}}
   check(whiteRow>=12){"No separation between text rows"}
   val name=if(reversed)"daily-screen-reverse" else "daily-screen-preview"
   File(context.cacheDir,"$name.png").outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
   val framed=Bitmap.createBitmap(480,381,Bitmap.Config.ARGB_8888)
   val canvas=Canvas(framed);canvas.drawColor(Color.rgb(245,245,244))
   canvas.drawBitmap(image,null,RectF(120f,381*.24f,360f,381*.24f+240),Paint(Paint.FILTER_BITMAP_FLAG))
   canvas.save();if(reversed)canvas.rotate(180f,240f,381*.24f+120)
   canvas.drawBitmap(frame,null,Rect(0,0,480,381),Paint(Paint.FILTER_BITMAP_FLAG));canvas.restore()
   File(context.cacheDir,"$name-framed.png").outputStream().use{check(framed.compress(Bitmap.CompressFormat.PNG,100,it))};framed.recycle()
   listOf(image,encoded,displayed).distinct().forEach{it.recycle()}
   }
   checkLayout(false);checkLayout(true);frame.recycle()
   val logo=DailyScreen.logo(context,80)
   File(context.cacheDir,"daily-screen-logo.png").outputStream().use{check(logo.compress(Bitmap.CompressFormat.PNG,100,it))};logo.recycle()
   val stress=DailyScreen.render(context,"𠮷".repeat(64),LocalDate.of(2026,11,15),Int.MAX_VALUE,0)
   check(stress.width==240);stress.recycle()
   result.putString("stream","\nNormal bottom/reversed top hardware clearance, real frame alpha opening, full-face preview alignment, no text in untransmitted rows and exact upload pixels: PASS\n")
   Activity.RESULT_OK to result
  }catch(error:Throwable){result.putString("stream","\nDaily screen FAIL: ${error.message}\n");Activity.RESULT_CANCELED to result}
 }
}
