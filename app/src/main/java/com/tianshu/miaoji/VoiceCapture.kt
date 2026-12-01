package com.tianshu.miaoji

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.FileOutputStream

/** A short local PCM capture. Audio stays on device until the user approves upload. */
class VoiceCapture(private val context:Context) {
 data class Captured(val file:File,val durationMs:Long)
 private var recorder:AudioRecord?=null
 private var thread:Thread?=null
 @Volatile private var running=false
 @Volatile private var error:Throwable?=null
 @Volatile private var bytesWritten=0L
 @Volatile var level:Float=0f
  private set
 private var output:File?=null
 @SuppressLint("MissingPermission") fun start(){
  check(recorder==null)
  val minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
  check(minimum>0){"手机不支持录音"}
  val file=File.createTempFile("voice_note_",".pcm",context.cacheDir);output=file;bytesWritten=0;level=0f;error=null
  try{val audio=AudioRecord(MediaRecorder.AudioSource.MIC,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum,6400));check(audio.state==AudioRecord.STATE_INITIALIZED){"无法打开手机麦克风"};recorder=audio;audio.startRecording();check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING){"无法开始录音"};running=true
   thread=Thread({try{FileOutputStream(file).use{out->val buffer=ByteArray(6400);while(running&&bytesWritten<16000L*2*120){val n=audio.read(buffer,0,buffer.size);if(n>0){var sum=0.0;var count=0;var i=0;while(i+1<n){val sample=((buffer[i].toInt() and 255) or (buffer[i+1].toInt() shl 8)).toShort().toInt();sum+=sample.toDouble()*sample;count++;i+=2};level=if(count>0)(kotlin.math.sqrt(sum/count)/4500.0).toFloat().coerceIn(0f,1f) else 0f;out.write(buffer,0,n);bytesWritten+=n}else if(n<0&&running)throw IllegalStateException("手机录音中断")}}}catch(e:Throwable){error=e}finally{running=false;level=0f;runCatching{audio.stop()}}},"voice-note-capture").apply{start()}
  }catch(e:Throwable){recorder?.release();recorder=null;file.delete();output=null;throw e}
 }
 fun stop():Captured {val audio=recorder?:error("没有正在录制的语音");running=false;runCatching{audio.stop()};thread?.join(3000);check(thread?.isAlive!=true){"录音尚未停止"};audio.release();recorder=null;thread=null;val f=output?:error("录音文件不存在");output=null;error?.let{f.delete();throw it};if(bytesWritten<3200){f.delete();throw IllegalStateException("录音太短，请再试一次")};return Captured(f,bytesWritten*1000/32000)}
 fun cancel(){running=false;runCatching{recorder?.stop()};runCatching{thread?.join(3000)};runCatching{recorder?.release()};recorder=null;thread=null;output?.delete();output=null}
}
