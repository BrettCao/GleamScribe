package com.tianshu.miaoji

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import java.time.LocalDate
import kotlin.math.roundToInt

/** White paper, dark text/icons and colored counts. */
internal object DailyScreen {
 const val VERSION="columns-oriented-frame-v13"
 fun logo(context:Context,size:Int):Bitmap {
  val source=BitmapFactory.decodeResource(context.resources,R.drawable.daily_screen_mark)
  val out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
  Canvas(out).apply{drawColor(Color.WHITE);drawBitmap(source,null,Rect(0,0,size,size),Paint(Paint.FILTER_BITMAP_FLAG))}
  source.recycle()
  for(y in 0 until size)for(x in 0 until size){val pixel=out.getPixel(x,y);out.setPixel(x,y,if(Color.red(pixel)+Color.green(pixel)+Color.blue(pixel)<384)Color.BLACK else Color.WHITE)}
  return out
 }
 fun render(context:Context,username:String,date:LocalDate,todos:Int,meetings:Int,reversed:Boolean=false):Bitmap {
  val out=Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888)
  val canvas=Canvas(out);canvas.drawColor(Color.WHITE)
  // The lower frame obscures normal artwork. When the physical device is
  // reversed, that obstruction is above the upright text instead.
  if(reversed)canvas.translate(0f,26f)
  // Native bold glyphs without an extra outline, at the panel's pixel size.
  val paint=Paint().apply{
   typeface=Typeface.create("sans-serif",Typeface.BOLD)
   isAntiAlias=true;isSubpixelText=false;isDither=false
   hinting=Paint.HINTING_ON
   style=Paint.Style.FILL
   strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND
  }
  val week=listOf("一","二","三","四","五","六","日")[date.dayOfWeek.value-1]
  paint.color=Color.BLACK;paint.textSize=20f
  val weekday="星期$week"
  val logoSize=16;val gap=8f;val tracking=2f
  fun glyphs(text:String)=text.codePoints().toArray().map{String(Character.toChars(it))}
  fun textWidth(text:String):Float {val letters=glyphs(text);return letters.sumOf{paint.measureText(it).toDouble()}.toFloat()+tracking*(letters.size-1).coerceAtLeast(0)}
  fun spacedText(text:String,left:Float,baseline:Float){var x=left.roundToInt().toFloat();glyphs(text).forEach{letter->canvas.drawText(letter,x,baseline,paint);x+=(paint.measureText(letter)+tracking).roundToInt()}}
  val nameWidthLimit=164f-textWidth(weekday)-logoSize-gap*2
  val rawName=username.trim().ifEmpty{"未登录"}
  var name=rawName
  if(textWidth(name)>nameWidthLimit){
   while(name.isNotEmpty()&&textWidth("$name…")>nameWidthLimit)name=name.substring(0,name.offsetByCodePoints(name.length,-1))
   name+="…"
  }
  val nameWidth=textWidth(name)
  val titleWidth=nameWidth+logoSize+gap*2+textWidth(weekday)
  val titleX=((240-titleWidth)/2).roundToInt().toFloat()
  val baseline=52f
  spacedText(name,titleX,baseline)
  val logoLeft=(titleX+nameWidth+gap).roundToInt().toFloat()
  val logoTop=(baseline+(paint.fontMetrics.ascent+paint.fontMetrics.descent)/2-logoSize/2).roundToInt().toFloat()
  val mark=logo(context,logoSize)
  canvas.drawBitmap(mark,logoLeft,logoTop,null);mark.recycle()
  spacedText(weekday,logoLeft+logoSize+gap,baseline)
  fun metric(count:Int,label:String,center:Float,color:Int){
   paint.color=color
   paint.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
   val value=count.coerceAtLeast(0).toString()
   paint.textSize=when(value.length){1->64f;2->60f;3->48f;else->36f}
   val width=paint.measureText(value)
   paint.textScaleX=if(width>82f)82f/width else 1f
   canvas.drawText(value,(center-paint.measureText(value)/2).roundToInt().toFloat(),148f,paint)
   paint.textScaleX=1f;paint.textSize=18f;paint.color=Color.BLACK
   paint.typeface=Typeface.create("sans-serif",Typeface.BOLD)
   spacedText(label,center-textWidth(label)/2,178f)
  }
  // Icons share their count/label color and have no filled tile.
  paint.color=Color.BLACK;paint.style=Paint.Style.STROKE;paint.strokeWidth=2f
  canvas.drawRect(64f,74f,68f,78f,paint)
  canvas.drawLine(72f,75f,81f,75f,paint)
  canvas.drawLine(72f,82f,81f,82f,paint)
  canvas.drawLine(72f,89f,81f,89f,paint)
  canvas.drawPath(Path().apply{moveTo(63f,85f);lineTo(66f,88f);lineTo(69f,84f)},paint)
  paint.color=Color.BLACK
  canvas.drawPath(Path().apply{moveTo(161f,74f);lineTo(172f,74f);quadTo(175f,74f,175f,77f);lineTo(175f,83f);quadTo(175f,85f,172f,85f);lineTo(166f,85f);lineTo(162f,88f);lineTo(162f,85f);quadTo(159f,85f,159f,82f);lineTo(159f,77f);quadTo(159f,74f,161f,74f)},paint)
  canvas.drawPath(Path().apply{moveTo(177f,79f);lineTo(179f,79f);lineTo(179f,92f);lineTo(175f,89f);lineTo(169f,89f)},paint)
  paint.style=Paint.Style.FILL
  metric(todos,"待办",72f,Color.RED)
  metric(meetings,"会议",168f,Color.BLUE)
  // Text stays inside the frame opening: normal below y=184 is clear;
  // reversed above y=56 is clear. This is hardware clearance, not decoration.
  // Nearest-color conversion avoids gray edges and diffusion dots on the panel.
  return EInkPalette.convert(out,false).also{out.recycle()}
 }
}
