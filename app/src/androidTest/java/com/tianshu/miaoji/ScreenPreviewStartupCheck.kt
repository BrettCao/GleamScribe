package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import java.io.File
import java.lang.reflect.Proxy
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Real manager cache callbacks, isolated files/preferences, without connecting any hardware. */
internal object ScreenPreviewStartupCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val result=Bundle();val prefix="screen_boot_${UUID.randomUUID()}_"
  val dir=File(base.cacheDir,prefix).apply{mkdirs()};val prefs=mutableSetOf<String>();var manager:MicManager?=null
  val context=object:ContextWrapper(base){
   override fun getApplicationContext():Context=this
   override fun getFilesDir()=dir
   override fun getSharedPreferences(name:String,mode:Int):SharedPreferences{prefs.add(prefix+name);return base.getSharedPreferences(prefix+name,mode)}
  }
  val events=LinkedBlockingQueue<Pair<String,Any?>>()
  val listener=Proxy.newProxyInstance(MicManager.Listener::class.java.classLoader,arrayOf(MicManager.Listener::class.java)){_,method,args->
   if(method.name in listOf("onPreviewDevice","onWallpaper"))events.offer(method.name to args?.getOrNull(0));null
  } as MicManager.Listener
  val a="02:00:00:00:00:01";val b="02:00:00:00:00:02"
  fun cache(address:String,color:Int){
   val key=MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
   val file=File(File(dir,"wallpaper_cache").apply{mkdirs()},"$key.png")
   val bitmap=Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888).apply{eraseColor(color)}
   file.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
  }
  fun verify(address:String,reversed:Boolean,color:Int){
   events.clear();manager=MicManager(context,listener)
   check(manager!!.currentAddress()==address){"Display identity unavailable before connection"}
   check(context.getSharedPreferences("screen_orientation_v1",0).getBoolean(manager!!.currentAddress(),false)==reversed){"Initial frame has wrong direction"}
   val identity=events.poll(5,TimeUnit.SECONDS)?:error("No initial device identity")
   check(identity.first=="onPreviewDevice"&&identity.second==address){"Cache arrived before identity"}
   val image=events.poll(5,TimeUnit.SECONDS)?:error("No cached wallpaper")
   check(image.first=="onWallpaper"&&(image.second as Bitmap).getPixel(120,120)==color){"Cache belongs to another device"}
   check(context.getSharedPreferences("screen_orientation_v1",0).getBoolean(address,false)==reversed){"Cache changed saved direction"}
   manager!!.close();manager=null
  }
  try{
   cache(a,Color.BLUE);cache(b,Color.GREEN)
   context.getSharedPreferences("screen_orientation_v1",0).edit().putBoolean(a,true).putBoolean(b,false).commit()
   context.getSharedPreferences("device_v1",0).edit().putString("address",a).commit()
   context.getSharedPreferences("all_day_v1",0).edit().putString("last_address",b).commit()
   verify(a,true,Color.BLUE)
   // A manual disconnect disables automatic connection, but must keep the last display.
   context.getSharedPreferences("device_v1",0).edit().remove("address").commit()
   context.getSharedPreferences("all_day_v1",0).edit().putString("last_address",a).commit()
   verify(a,true,Color.BLUE)
   check(!context.getSharedPreferences("device_v1",0).contains("address")){"Preview silently re-enabled auto connection"}
   context.getSharedPreferences("device_v1",0).edit().putString("address",b).commit()
   verify(b,false,Color.GREEN)
   context.getSharedPreferences("device_v1",0).edit().putString("address","invalid").commit()
   check(ScreenOrientation.previewAddress(context)==a){"Invalid saved identity must use last confirmed device"}
   context.getSharedPreferences("all_day_v1",0).edit().remove("last_address").commit()
   check(ScreenOrientation.previewAddress(context).isEmpty())
   result.putString("stream","\nDirection available before BLE, identity before cached image, manual-disconnect offline preview, no auto-connect re-enable, device-specific direction/cache and invalid identity fallback: PASS\n")
   return Activity.RESULT_OK to result
  }catch(t:Throwable){result.putString("stream","\nScreen startup FAIL: ${t.javaClass.simpleName}: ${t.message}\n");return Activity.RESULT_CANCELED to result}
  finally{manager?.close();prefs.toList().forEach{base.getSharedPreferences(it,0).edit().clear().commit()};dir.walkBottomUp().forEach{it.delete()}}
 }
}
