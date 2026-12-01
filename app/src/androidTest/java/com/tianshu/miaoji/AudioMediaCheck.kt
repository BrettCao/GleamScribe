package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

/** Real native decoder/encoder/muxer, synthetic audio only; no network or user files. */
internal object AudioMediaCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val output=Bundle();val prefix="media_check_${UUID.randomUUID()}_"
  val dir=File(base.cacheDir,prefix).apply{mkdirs()};val prefs=mutableSetOf<String>()
  val context=object:ContextWrapper(base){
   override fun getFilesDir()=dir
   override fun getSharedPreferences(name:String,mode:Int):SharedPreferences{prefs.add(prefix+name);return base.getSharedPreferences(prefix+name,mode)}
  }
  fun wav(name:String,tail:Boolean,silent:Boolean=false):MicManager.Recording {
   val rate=48000;val count=rate*5;val pcm=ByteBuffer.allocate(count*2).order(ByteOrder.LITTLE_ENDIAN)
   repeat(count){i->val voiced=!silent&&(if(tail)i>=rate*4 else i<rate)
    pcm.putShort(if(voiced)(6000*sin(2*PI*220*i/rate)+2500*sin(2*PI*440*i/rate)).toInt().toShort() else 0.toShort())}
   val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply{
    put("RIFF".toByteArray());putInt(36+pcm.capacity());put("WAVEfmt ".toByteArray());putInt(16);putShort(1);putShort(1)
    putInt(rate);putInt(rate*2);putShort(2);putShort(16);put("data".toByteArray());putInt(pcm.capacity())
   }
   val file=File(dir,"$name.wav");file.outputStream().use{it.write(header.array());it.write(pcm.array())}
   return MicManager.Recording(name,5000,1,file.absolutePath,name.repeat(64))
  }
  fun hash(file:File)=MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toList()
  try{
   val a=wav("a",false);val b=wav("b",true);val media=AudioMedia(context)
   val hashes=listOf(a,b).map{hash(File(it.localPath!!))}
   val first=media.inspect(a);val second=media.inspect(b)
   check(first.durationMs in 4950..5050&&!first.tailVoice){"Earlier voice must not count as tail voice: $first"}
   check(second.durationMs in 4950..5050&&second.tailVoice){"Last-second voice must count: $second"}
   val merged=media.merge(listOf(a,b)){}!!
   val file=File(merged.localPath!!);check(file.isFile&&file.length()>100&&file.length()<100000)
   check(merged.durationMs in 2350..2450){"Wrong merged duration: ${merged.durationMs}"}
   val info=media.inspect(merged)
   check(info.tailVoice&&info.durationMs in 2350..2450){"Merged Ogg must decode including last source: $info"}
   OggOpusInputStream(file.inputStream()).use{input->check(input.channels==1);check(input.readBytes().size==file.length().toInt())}
   check(media.merge(listOf(a,b)){}!!.localPath==file.absolutePath){"Merge cache not reused"}
   check(listOf(a,b).map{hash(File(it.localPath!!))}==hashes){"Source files modified"}
   val single=media.merge(listOf(a)){}!!
   check(single.durationMs in 1150..1250&&single.localPath!=a.localPath){"Single source was not trimmed: ${single.durationMs}"}
   check(!media.inspect(a).tailVoice&&media.inspect(single).tailVoice){"Continuation must use the original tail, not the trimmed tail"}
   val blank=wav("c",false,true);val blankHash=hash(File(blank.localPath!!))
   check(media.merge(listOf(blank)){}==null){"Pure blank must skip"}
   check(hash(File(blank.localPath!!))==blankHash){"Blank source changed"}
   check(File(context.filesDir,"merged_audio").listFiles()?.none{it.extension=="part"}==true){"Blank preparation leaked partial file"}
   val json=org.json.JSONObject().put("analysis_audio_path",file.absolutePath).put("analysis_audio_key",merged.storageKey).put("analysis_audio_duration",merged.durationMs)
   check(RecordingAudio.resolved(context,a,json).localPath==file.absolutePath)
   json.put("analysis_audio_path",a.localPath);check(RecordingAudio.resolved(context,a,json)===a){"Non-merged path accepted"}
   output.putString("stream","\nNative tail detection before trimming, single/multi-source silence cleanup, pure-blank skip, continuous Ogg/Opus, CRC/decode, cache, original preservation and playback: PASS (${file.length()} bytes, ${merged.durationMs} ms)\n")
   return Activity.RESULT_OK to output
  }catch(t:Throwable){output.putString("stream","\nNative audio FAIL: ${t.javaClass.simpleName}: ${t.message}\n${t.stackTrace.take(6).joinToString("\n")}\n");return Activity.RESULT_CANCELED to output}
  finally{prefs.toList().forEach{base.getSharedPreferences(it,0).edit().clear().commit()};dir.walkBottomUp().forEach{it.delete()}}
 }
}
