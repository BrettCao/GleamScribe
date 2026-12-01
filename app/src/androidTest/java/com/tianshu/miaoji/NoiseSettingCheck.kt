package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.os.Bundle
import java.lang.reflect.Proxy
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Opt-in hardware regression: requires the saved microphone to be powered on. */
object NoiseSettingCheck {
 fun run(context:Context):Pair<Int,Bundle> {
  val output=Bundle();var manager:MicManager?=null
  val events=LinkedBlockingQueue<Pair<String,Any?>>()
  val listener=Proxy.newProxyInstance(MicManager.Listener::class.java.classLoader,arrayOf(MicManager.Listener::class.java)){_,method,args->
   when(method.name){
    "onSettings"->events.offer("settings" to (args!![0] as IntArray).clone())
    "onSettingAccepted"->events.offer("accepted" to args!![2])
    "onError"->events.offer("error" to args!![0])
   };null
  } as MicManager.Listener
  fun await(kind:String,mode:Int?=null){
   val until=android.os.SystemClock.elapsedRealtime()+45000
   while(android.os.SystemClock.elapsedRealtime()<until){
    val event=events.poll(250,TimeUnit.MILLISECONDS)?:continue
    check(event.first!="error"){"Device operation failed: ${event.second}"}
    if(event.first==kind&&(mode==null||if(kind=="settings")(event.second as IntArray)[3]==mode else event.second==mode))return
   };error("Timed out waiting for $kind / $mode")
  }
  try {
   manager=MicManager(context,listener);manager.connectSaved();await("settings")
   for(mode in listOf(1,2,0,2)){
    events.clear();manager.setSetting(0x1000,3,mode);await("accepted",mode)
    events.clear();manager.refresh();await("settings",mode)
   }
   manager.close();manager=null;events.clear()
   // New manager exercises persisted selection, not just the in-memory shadow.
   manager=MicManager(context,listener);manager.connectSaved();await("settings",2)
   events.clear();manager.setSetting(0x1000,3,0);await("accepted",0)
   output.putString("stream","\nNoise weak/strong/off, stale refresh, persisted strong reconnect and final off: PASS\n")
   return Activity.RESULT_OK to output
  }catch(t:Throwable){output.putString("stream","\nNoise hardware check FAIL: ${t.message}\n");return Activity.RESULT_CANCELED to output}
  finally{manager?.close()}
 }
}
