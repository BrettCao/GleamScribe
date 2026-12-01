package com.tianshu.miaoji

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

/** The App receives object-scoped URLs; COS account credentials remain on the backend. */
internal class CosAudioStorage(private val account:AccountClient,private val client:OkHttpClient) {
 companion object {
  private val bucketHost=Regex("""[a-z0-9-]+-[0-9]+\.cos\.[a-z0-9-]+\.myqcloud\.com""")
  fun source(file:File,format:String):InputStream=if(format=="pcm")SequenceInputStream(ByteArrayInputStream(AudioUploadStream.pcmWavHeader(file.length())),file.inputStream()) else OggOpusInputStream(file.inputStream())
  fun md5(file:File,format:String):String {
   val hash=MessageDigest.getInstance("MD5");val bytes=ByteArray(65536)
   source(file,format).use{input->while(true){val count=input.read(bytes);if(count<0)break;if(count>0)hash.update(bytes,0,count)}}
   return Base64.getEncoder().encodeToString(hash.digest())
  }
  fun ticketHost(raw:String,objectPath:String):String?=runCatching{
   val url=java.net.URI(raw)
   url.host?.takeIf{bucketHost.matches(it)&&url.scheme=="https"&&url.userInfo==null&&url.port==-1&&
    url.rawFragment==null&&url.rawPath==objectPath&&!url.rawQuery.isNullOrEmpty()}
  }.getOrNull()
 }
 fun upload(file:File,format:String,md5:String,useCustomVolcKey:Boolean,status:(String)->Unit):JSONObject {
  val size=file.length()+if(format=="pcm")44 else 0
  val storageFormat=if(format=="pcm")"wav" else "ogg"
  val ticket=account.speechUpload(size,storageFormat,md5,useCustomVolcKey)
  try{
   val id=ticket.getString("id")
   check(id.matches(Regex("[A-Za-z0-9_-]{32}"))){"音频存储凭证无效"}
   val objectPath="/shiguang-asr-temp/$id.$storageFormat"
   val host=ticketHost(ticket.getString("uploadUrl"),objectPath)
   check(host!=null&&host==ticketHost(ticket.getString("downloadUrl"),objectPath)){"音频存储地址无效"}
   val media=if(format=="pcm")"audio/wav" else "audio/ogg"
   val body=object:RequestBody(){
    override fun contentType()=media.toMediaType()
    override fun contentLength()=size
    override fun isOneShot()=true
    override fun writeTo(sink:BufferedSink){
     var sent=0L;var last=0L;val bytes=ByteArray(65536)
     source(file,format).use{input->while(true){val count=input.read(bytes);if(count<0)break;if(count==0)continue;check(sent+count<=size){"上传期间音频发生变化"};sink.write(bytes,0,count);sent+=count
      val now=System.nanoTime();if(now-last>200_000_000||sent==size){status("正在上传音频 · ${sent*100/size}%");last=now}
     }}
     check(sent==size){"音频文件不完整"}
    }
   }
   status("正在上传音频 · 0%")
   val request=Request.Builder().url(ticket.getString("uploadUrl")).header("Content-MD5",md5).put(body).build()
   client.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(15,TimeUnit.MINUTES).writeTimeout(60,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).build().newCall(request).execute().use{response->
    if(!response.isSuccessful)throw IOException("音频上传失败（HTTP ${response.code}）")
   }
   return ticket
  }catch(e:Exception){runCatching{remove(ticket)};throw e}
 }
 fun remove(ticket:JSONObject){account.deleteSpeechUpload(ticket.getString("id"),ticket.getString("deleteToken"))}
}
