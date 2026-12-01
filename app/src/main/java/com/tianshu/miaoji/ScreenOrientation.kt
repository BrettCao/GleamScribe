package com.tianshu.miaoji

import android.graphics.Bitmap
import android.content.Context
import android.bluetooth.BluetoothAdapter

/** Artwork lives on the full circular 240px face; hardware consumes rows 0..207. */
internal object ScreenOrientation {
 const val FACE_SIZE=240
 const val TRANSMITTED_HEIGHT=208
 // The frame/buttons cover more than the 32 preview-only rows. Measured from
 // the original frame opening: keep text above y=184, or below y=56 reversed.
 const val FRAME_INSET=56
 /** Display identity is available before BLE connects, even after manual disconnect. */
 fun previewAddress(context:Context):String {
  val paired=context.getSharedPreferences("device_v1",0).getString("address","").orEmpty()
  val last=context.getSharedPreferences("all_day_v1",0).getString("last_address","").orEmpty()
  return listOf(paired,last).firstOrNull{BluetoothAdapter.checkBluetoothAddress(it)}.orEmpty()
 }
 /** Keep artwork upright while the preview frame is turned upside down. */
 fun preview(image:Bitmap,reversed:Boolean,deviceOriented:Boolean):Bitmap {
  if(!reversed||!deviceOriented)return image
  require(image.width==240&&image.height==240)
  val source=IntArray(240*240);image.getPixels(source,0,240,0,0,240,240)
  val pixels=IntArray(source.size){i->source[source.lastIndex-i]}
  return Bitmap.createBitmap(pixels,240,240,Bitmap.Config.ARGB_8888)
 }
 fun apply(image:Bitmap,reversed:Boolean):Bitmap {
  if(!reversed)return image
  require(image.width==240&&image.height==240)
  val pixels=IntArray(240*240)
  image.getPixels(pixels,0,240,0,0,240,240)
  // Rotate around the face center, not the shorter transmitted rectangle.
  // Reversed layouts reserve the upper part of the upright artwork, so the
  // untransmitted 32 rows contain no important content after this rotation.
  val last=pixels.lastIndex
  for(i in 0 until (last+1)/2){val value=pixels[i];pixels[i]=pixels[last-i];pixels[last-i]=value}
  return Bitmap.createBitmap(pixels,240,240,Bitmap.Config.ARGB_8888)
 }
}
