package com.tianshu.miaoji

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest

internal interface AudioPreparation {
 fun inspect(recording:MicManager.Recording):AudioSliceInfo
 fun merge(recordings:List<MicManager.Recording>,progress:(String)->Unit):MicManager.Recording?
}

/** Decode locally, then encode one continuous Ogg/Opus stream. Never concatenate Ogg bytes. */
internal class AudioMedia(private val context:Context):AudioPreparation {
 private val tailPrefs=context.getSharedPreferences("audio_tail_v2",0)
 private inline fun <T> normalized(file:File,block:(File)->T):T {
  if(file.extension!="ogg")return block(file)
  val temp=File.createTempFile("decode_",".ogg",context.cacheDir)
  try{OggOpusInputStream(file.inputStream()).use{input->temp.outputStream().use{input.copyTo(it,65536)}};return block(temp)}finally{temp.delete()}
 }
 private fun duration(file:File):Long {val extractor=MediaExtractor();try{extractor.setDataSource(file.absolutePath)
  for(i in 0 until extractor.trackCount){val format=extractor.getTrackFormat(i);if(format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true)return format.getLong(MediaFormat.KEY_DURATION)/1000}
  error("音频没有可解码的声音轨道")
 }finally{extractor.release()}}

 /** PCM buffers are consumed before release; the whole recording is never held in memory. */
 private fun decode(file:File,fromUs:Long=0,onPcm:(java.nio.ByteBuffer,Int,Int,Long)->Unit){
  val extractor=MediaExtractor();var codec:MediaCodec?=null
  try{
   extractor.setDataSource(file.absolutePath)
   val track=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}?:error("音频轨道不存在")
   val format=extractor.getTrackFormat(track);extractor.selectTrack(track)
   if(fromUs>0)extractor.seekTo((fromUs-100000).coerceAtLeast(0),MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
   format.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
   val decoder=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!);codec=decoder;decoder.configure(format,null,null,0);decoder.start()
   var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
   var inputEnd=false;var outputEnd=false;var lastProgress=System.nanoTime();val info=MediaCodec.BufferInfo()
   while(!outputEnd){
    check(!Thread.currentThread().isInterrupted){"音频处理已取消"}
    if(!inputEnd){val index=decoder.dequeueInputBuffer(10000);if(index>=0){val buffer=decoder.getInputBuffer(index)!!;buffer.clear();val n=extractor.readSampleData(buffer,0)
     if(n<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true}
     else{decoder.queueInputBuffer(index,0,n,extractor.sampleTime,0);extractor.advance()};lastProgress=System.nanoTime()
    }}
    val index=decoder.dequeueOutputBuffer(info,10000)
    if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){val output=decoder.outputFormat;rate=output.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
     check(!output.containsKey(MediaFormat.KEY_PCM_ENCODING)||output.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT){"解码器未返回 PCM16"}
    }else if(index>=0){try{
     if(info.size>0&&(info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){val pcm=decoder.getOutputBuffer(index)!!;pcm.position(info.offset);pcm.limit(info.offset+info.size);onPcm(pcm.slice().order(ByteOrder.LITTLE_ENDIAN),rate,channels,info.presentationTimeUs)}
     outputEnd=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;lastProgress=System.nanoTime()
    }finally{decoder.releaseOutputBuffer(index,false)}}
    check(System.nanoTime()-lastProgress<60_000_000_000L){"本地音频解码超时"}
   }
  }finally{runCatching{codec?.stop()};codec?.release();extractor.release()}
 }

 override fun inspect(recording:MicManager.Recording):AudioSliceInfo {
  val file=File(recording.localPath?:error("音频尚未同步"));check(file.isFile){"音频文件不存在"}
  val signature="${file.length()}:${file.lastModified()}"
  tailPrefs.getString(recording.storageKey,null)?.let{runCatching{JSONObject(it)}.getOrNull()}?.takeIf{it.optString("signature")==signature}?.let{
   return AudioSliceInfo(file.length(),it.getLong("duration"),it.getBoolean("voice"))
  }
  val result=normalized(file){source->
   val ms=duration(source);check(ms>0){"无法读取音频时长"};val from=(ms*1000-3_000_000).coerceAtLeast(0);var detector:TailVoiceDetector?=null
   decode(source,from){pcm,rate,channels,pts->
    if(detector==null)detector=TailVoiceDetector(rate)
    var frame=0L
    while(pcm.remaining()>=channels*2){var sum=0;repeat(channels){sum+=pcm.short.toInt()}
     if(pts+frame*1_000_000/rate>=from)detector!!.accept((sum/channels).toShort());frame++
    }
   }
   AudioSliceInfo(file.length(),ms,detector?.voice()?:false)
  }
  tailPrefs.edit().putString(recording.storageKey,JSONObject().put("signature",signature).put("duration",result.durationMs).put("voice",result.tailVoice).toString()).apply()
  return result
 }

 override fun merge(recordings:List<MicManager.Recording>,progress:(String)->Unit):MicManager.Recording? {
  require(recordings.isNotEmpty())
  val infos=recordings.map(::inspect)
  require(infos.all{AudioContinuation.valid(it)}&&infos.sumOf{it.bytes}<=AudioContinuation.MAX_BYTES&&infos.sumOf{it.durationMs}<=AudioContinuation.MAX_DURATION_MS){"合并音频超过 100MB 或 2 小时"}
  check(Build.VERSION.SDK_INT>=29){"当前系统不支持本地 Ogg 音频剪辑"}
  val signature="audio-trim-v4-edge200|"+recordings.joinToString("|"){val file=File(it.localPath!!);"${it.storageKey}:${file.length()}:${file.lastModified()}"}
  val key=MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
  val dir=File(context.filesDir,"merged_audio");check(dir.isDirectory||dir.mkdirs());val target=File(dir,"$key.ogg")
  if(!target.isFile){
   val temp=File(dir,"$key.part");var valid=false;var codec:MediaCodec?=null;var muxer:MediaMuxer?=null
   try{
    val encoder=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS);codec=encoder
    val format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS,48000,1).apply{setInteger(MediaFormat.KEY_BIT_RATE,48000);setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,65536)}
    encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);encoder.start()
    val output=MediaMuxer(temp.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG);muxer=output
    var track=-1;var started=false;var ended=false;var frames=0L;val info=MediaCodec.BufferInfo()
    fun drain(wait:Long=0){
     while(true){val index=encoder.dequeueOutputBuffer(info,wait)
      if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){check(!started);track=output.addTrack(encoder.outputFormat);output.start();started=true}
      else if(index>=0){try{if(info.size>0&&(info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){check(started);val data=encoder.getOutputBuffer(index)!!;data.position(info.offset);data.limit(info.offset+info.size);output.writeSampleData(track,data,info)};if((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)ended=true}finally{encoder.releaseOutputBuffer(index,false)}}
      else break
     }
    }
    fun feed(pcm:java.nio.ByteBuffer?,eos:Boolean=false){
     var idle=System.nanoTime()
     do{check(!Thread.currentThread().isInterrupted){"音频处理已取消"};val index=encoder.dequeueInputBuffer(10000)
      if(index<0){drain(10000);check(System.nanoTime()-idle<60_000_000_000L){"音频编码超时"};continue}
      val buffer=encoder.getInputBuffer(index)!!;buffer.clear();val n=if(pcm==null)0 else minOf(buffer.remaining()/2,pcm.remaining()/2)*2
      if(pcm!=null){val limit=pcm.limit();pcm.limit(pcm.position()+n);buffer.put(pcm);pcm.limit(limit)}
      encoder.queueInputBuffer(index,0,n,frames*1_000_000/48000,if(eos)MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0);frames+=n/2;idle=System.nanoTime();drain()
      if(eos)break
     }while(pcm?.hasRemaining()==true)
    }
    val trimmer=StreamingSilenceTrimmer(48000){pcm->feed(java.nio.ByteBuffer.wrap(pcm))}
    recordings.forEachIndexed{index,recording->progress("剪辑空白 ${index+1}/${recordings.size}")
     normalized(File(recording.localPath!!)){source->decode(source){pcm,rate,channels,_->
      check(rate==48000&&channels in 1..2){"切片解码格式不支持合并"}
      while(pcm.remaining()>=channels*2){var sum=0;repeat(channels){sum+=pcm.short.toInt()};trimmer.accept((sum/channels).toShort())}
     }}
    }
    trimmer.finish()
    if(!trimmer.hasSound())return null // No cloud upload, ASR or Agent call for blank audio.
    feed(null,true);val until=System.nanoTime()+60_000_000_000L;while(!ended){drain(10000);check(System.nanoTime()<until){"合并音频结束超时"}}
    check(started);output.stop();output.release();muxer=null
    check(temp.length() in 1..AudioContinuation.MAX_BYTES){"合并文件超过 100MB"}
    OggOpusInputStream(temp.inputStream()).use{input->val buffer=ByteArray(65536);while(input.read(buffer)>=0){}}
    check(duration(temp) in 1..AudioContinuation.MAX_DURATION_MS){"合并音频超过 2 小时"}
    check(temp.renameTo(target)){"合并音频保存失败"};valid=true
   }finally{runCatching{codec?.stop()};codec?.release();runCatching{muxer?.release()};if(!valid)temp.delete()}
  }
  val actualDuration=duration(target)
  check(actualDuration in 1..AudioContinuation.MAX_DURATION_MS&&target.length() in 1..AudioContinuation.MAX_BYTES){"合并音频超过 100MB 或 2 小时"}
  return MicManager.Recording("合并录音.ogg",actualDuration,recordings.first().timestamp,target.absolutePath,key)
 }
}
