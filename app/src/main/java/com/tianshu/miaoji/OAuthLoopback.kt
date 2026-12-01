package com.tianshu.miaoji

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest

/** A single attempt, bound exclusively to IPv4 loopback. Never logs request URLs. */
internal class OAuthLoopback(private val state:String):Closeable {
 private val server=ServerSocket(0,8,InetAddress.getByName("127.0.0.1")).apply{soTimeout=1000}
 val redirect="http://127.0.0.1:${server.localPort}/auth/callback"
 @Volatile var closed=false; private set
 @Volatile private var peer:Socket?=null
 override fun close(){closed=true;runCatching{server.close()};runCatching{peer?.close()}}
 class Callback(private val socket:Socket,val values:Map<String,String>):Closeable {
  fun respond(success:Boolean){
   val title=if(success)"登录完成" else "授权未完成"
   val text=if(success)"请返回拾光随记查看授权状态。" else "请返回拾光随记重试。"
   reply(socket,200,"""<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>$title</title><style>body{font:16px system-ui;background:#f6f6f6;color:#1c201d;padding:20vh 28px;text-align:center}h1{font-size:26px}p{color:#8c938d;line-height:1.8}a{display:inline-block;padding:14px 28px;margin-top:24px;border-radius:28px;background:#111;color:white;text-decoration:none}</style><h1>$title</h1><p>$text</p><a href="intent://oauth/complete#Intent;scheme=shiguang;package=com.tianshu.miaoji;launchFlags=0x24000000;end">返回拾光随记</a></html>""")
  }
  override fun close(){runCatching{socket.close()}}
 }
 fun await(timeoutMillis:Long=300_000,checkActive:()->Unit={}):Callback {
  val deadline=System.nanoTime()+timeoutMillis*1_000_000
  while(!closed&&System.nanoTime()<deadline){
   checkActive()
   val socket=try{server.accept()}catch(_:SocketTimeoutException){continue}catch(e:IOException){if(closed)error("已取消授权");throw e}
   peer=socket;socket.soTimeout=2000
   try{
    val input=socket.getInputStream();var total=0
    fun line():String {val out=StringBuilder();while(true){val b=input.read();if(b<0)throw IOException("Incomplete HTTP request");if(++total>16384||out.length>=8192)throw IOException("Oversized HTTP request");if(b==10)return out.toString().removeSuffix("\r");require(b in 1..127);out.append(b.toChar())}}
    val request=line().split(' ')
    if(request.size!=3||request[0]!="GET"||request[2]!in listOf("HTTP/1.1","HTTP/1.0")){reply(socket,405,"Method not allowed");socket.close();continue}
    val headers=mutableMapOf<String,String>();while(true){val h=line();if(h.isEmpty())break;val split=h.indexOf(':');require(split>0);val name=h.substring(0,split).lowercase();require(!headers.containsKey(name));headers[name]=h.substring(split+1).trim()}
    if(headers["host"]!="127.0.0.1:${server.localPort}"){reply(socket,400,"Invalid host");socket.close();continue}
    val uri=URI(request[1]);if(uri.isAbsolute||uri.rawAuthority!=null||uri.rawPath!="/auth/callback"||uri.rawFragment!=null){reply(socket,404,"Not found");socket.close();continue}
    val params=mutableMapOf<String,String>()
    for(pair in uri.rawQuery.orEmpty().split('&')){if(pair.isEmpty())continue;val parts=pair.split('=',limit=2);val key=URLDecoder.decode(parts[0],"UTF-8");require(!params.containsKey(key));params[key]=URLDecoder.decode(parts.getOrElse(1){""},"UTF-8")}
    if(!MessageDigest.isEqual(params["state"].orEmpty().toByteArray(),state.toByteArray())||((params["code"].isNullOrBlank())==(params["error"].isNullOrBlank()))){reply(socket,400,"Invalid callback");socket.close();continue}
    return Callback(socket,params)
   }catch(_:Exception){runCatching{reply(socket,400,"Invalid request")};socket.close()}
  }
  if(closed)error("已取消授权") else error("等待登录超时，请重新授权")
 }
 companion object {
  private fun reply(socket:Socket,status:Int,html:String){val bytes=html.toByteArray(Charsets.UTF_8);socket.getOutputStream().apply{write("HTTP/1.1 $status Response\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII));write(bytes);flush()}}
 }
}
