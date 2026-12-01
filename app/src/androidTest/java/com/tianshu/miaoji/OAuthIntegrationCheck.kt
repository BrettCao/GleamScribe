package com.tianshu.miaoji

import android.app.Activity
import android.os.Bundle
import java.net.Socket
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.io.StringReader

/** Synthetic loopback traffic only. Never starts a browser or reads real OAuth tokens. */
internal object OAuthIntegrationCheck {
 fun run():Pair<Int,Bundle>{
  val output=Bundle();val pool=Executors.newSingleThreadExecutor()
  try {
   OAuthLoopback("test-state").use{server->
    val port=URI(server.redirect).port
    val received=pool.submit<Map<String,String>>{server.await(10_000).use{callback->callback.respond(true);callback.values}}
    fun request(path:String,host:String="127.0.0.1:$port",method:String="GET"):String=Socket("127.0.0.1",port).use{socket->socket.soTimeout=5000;socket.getOutputStream().write("$method $path HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray());socket.getInputStream().bufferedReader().readText()}
    check(request("/favicon.ico").startsWith("HTTP/1.1 404"))
    check(request("/auth/callback?state=wrong&code=fake").startsWith("HTTP/1.1 400"))
    check(request("/auth/callback?state=test-state&state=other&code=fake").startsWith("HTTP/1.1 400"))
    check(request("/auth/callback?state=test-state&code=fake","evil.example").startsWith("HTTP/1.1 400"))
    check(request("/auth/callback?state=test-state&code=fake&error=denied").startsWith("HTTP/1.1 400"))
    check(!received.isDone)
    val response=request("/auth/callback?state=test-state&code=fake+code&client_id=oaiapp_test")
    check(response.startsWith("HTTP/1.1 200")&&response.contains("返回拾光随记")&&!response.contains("fake code"))
    check(received.get(5,TimeUnit.SECONDS)["code"]=="fake code")
   }
   OAuthLoopback("deny").use{server->val received=pool.submit<String>{server.await(5000).use{callback->callback.respond(false);callback.values.getValue("error")}};val port=URI(server.redirect).port;Socket("127.0.0.1",port).use{socket->socket.soTimeout=5000;socket.getOutputStream().write("GET /auth/callback?state=deny&error=access_denied HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n".toByteArray());socket.getInputStream().readBytes()};check(received.get(5,TimeUnit.SECONDS)=="access_denied")}
   val canceled=OAuthLoopback("cancel");val closed=pool.submit<Boolean>{runCatching{canceled.await(5000)}.isFailure};canceled.close();check(closed.get(5,TimeUnit.SECONDS))
   val delta="data: {\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}\n\n"
   val completed="data: {\"type\":\"response.completed\"}\n\n"
   check(ChatGptStream.read(StringReader(": keep-alive\n\n"+delta+completed))=="hello")
   check(ChatGptStream.read(StringReader("data: {\"type\":\"response.completed\",\n"+"data: \"response\":{\"output\":[{\"content\":[{\"type\":\"output_text\",\"text\":\"full text\"}]}]}}\n\n"))=="full text")
   check(runCatching{ChatGptStream.read(StringReader(delta))}.isFailure)
   check(runCatching{ChatGptStream.read(StringReader(delta+"data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"subscription_sharing_usage_limit_exceeded\"}}}\n\n"))}.exceptionOrNull()?.message?.contains("用量")==true)
   check(runCatching{ChatGptStream.read(StringReader("data: "+"x".repeat(1_100_002)))}.isFailure)
   output.putString("stream","\nOAuth loopback: invalid/duplicate state, host, favicon, code/error exclusivity, valid callback, return link, denial, cancellation; SSE completion/multiline/limit/interruption: PASS\n")
   return Activity.RESULT_OK to output
  }catch(e:Throwable){output.putString("stream","\nOAuth checks FAIL: ${e.javaClass.simpleName}: ${e.message}\n");return Activity.RESULT_CANCELED to output}
  finally{pool.shutdownNow()}
 }
}
