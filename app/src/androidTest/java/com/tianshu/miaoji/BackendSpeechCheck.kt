package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import java.io.File
import kotlin.math.sin

/** Synthetic tone only. Exercises private COS upload, Go queue and ASR 2.0 end to end. */
internal object BackendSpeechCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val out=Bundle();val root=File(base.cacheDir,"backend-speech-test").apply{mkdirs()}
  val isolated=object:ContextWrapper(base){override fun getFilesDir()=root}
  val audio=File(root,"synthetic.pcm")
  try{
   val samples=19200;val pcm=ByteArray(samples*2)
   for(i in 0 until samples){val value=(sin(i*2.0*Math.PI*440/16000)*1200).toInt();pcm[i*2]=value.toByte();pcm[i*2+1]=(value shr 8).toByte()}
   audio.writeBytes(pcm)
   val item=MicManager.Recording("synthetic-tone",1200,System.currentTimeMillis(),audio.absolutePath,"")
   val result=VolcSpeech.transcribe(isolated,AccountClient(base),item,"pcm",force=true){}
   check(TranscriptContent.complete(result))
   out.putString("stream","\nSynthetic PCM → WAV → private COS signed PUT → Go durable submit/query queue → ASR 2.0 result: PASS\n")
   return Activity.RESULT_OK to out
  }catch(e:Throwable){out.putString("stream","\nBackend speech integration failed: ${e.javaClass.simpleName}: ${e.message}\n");return Activity.RESULT_CANCELED to out}
  finally{audio.delete()}
 }
}
