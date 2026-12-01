package com.tianshu.miaoji

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource

/** Frame and screen are separate layers. Only the frame changes direction. */
@Composable internal fun DevicePatternPreview(image:Bitmap?,reversed:Boolean,deviceOriented:Boolean,description:String,modifier:Modifier=Modifier){
 val context=LocalContext.current
 val fallback=remember{lazy{
  val original=BitmapFactory.decodeResource(context.resources,R.drawable.mic_pro)
  val out=Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888)
  val left=(original.width*.25f).toInt();val top=(original.height*.24f).toInt();val side=(original.width*.5f).toInt()
  val canvas=Canvas(out)
  canvas.drawBitmap(original,Rect(left,top,left+side,top+side),RectF(0f,0f,240f,240f),Paint(Paint.FILTER_BITMAP_FLAG))
  canvas.drawRect(0f,184f,240f,240f,Paint().apply{color=out.getPixel(120,25)})
  original.recycle();out
 }}
 val source=image?:fallback.value
 val artwork=remember(source,reversed,deviceOriented){ScreenOrientation.preview(source,reversed,deviceOriented&&image!=null)}
 DisposableEffect(artwork){onDispose{if(artwork!==source)artwork.recycle()}}
 DisposableEffect(Unit){onDispose{if(fallback.isInitialized())fallback.value.recycle()}}
 BoxWithConstraints(modifier){
  val width=maxWidth;val height=width*709f/892f
  Image(artwork.asImageBitmap(),contentDescription=description,modifier=Modifier.offset(x=width*.25f,y=height*.24f).size(width*.5f).clip(CircleShape),contentScale=ContentScale.Crop)
  Image(painterResource(R.drawable.mic_frame),contentDescription=null,modifier=Modifier.fillMaxSize().graphicsLayer{
   // The screen center differs slightly from the padded source image center.
   transformOrigin=TransformOrigin(.5f,.24f+.25f*892f/709f)
   rotationZ=if(reversed)180f else 0f
  },contentScale=ContentScale.FillBounds)
 }
}
