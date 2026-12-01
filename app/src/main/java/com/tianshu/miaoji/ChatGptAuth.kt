package com.tianshu.miaoji

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class ChatGptAuth(private val context:Context){
 private val prefs=context.getSharedPreferences("chatgpt_oauth_v1",Context.MODE_PRIVATE)
 private val http=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(60,TimeUnit.SECONDS).callTimeout(80,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
 @Volatile private var pending:OAuthLoopback?=null
 @Volatile private var authCall:Call?=null
 private val tokenLock=Any()
 private fun encode(v:ByteArray)=Base64.encodeToString(v,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
 private fun decode(v:String)=Base64.decode(v,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
 private fun random()=encode(ByteArray(32).also{SecureRandom().nextBytes(it)})
 private fun key():SecretKey{val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)};return store.getKey("shiguang.chatgpt.oauth",null) as? SecretKey?:KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder("shiguang.chatgpt.oauth",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()}
 @Synchronized private fun load(id:String):JSONObject?=prefs.getString("account_"+id,null)?.let{raw->val v=JSONObject(raw);val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,decode(v.getString("iv"))));JSONObject(String(cipher.doFinal(decode(v.getString("data"))),Charsets.UTF_8))}
 @Synchronized private fun save(id:String,v:JSONObject){val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());val out=JSONObject().put("iv",encode(cipher.iv)).put("data",encode(cipher.doFinal(v.toString().toByteArray(Charsets.UTF_8))));check(prefs.edit().putString("account_"+id,out.toString()).commit()){ "授权保存失败" }}
 private fun mapping(v:JSONObject)=JSONObject().apply{for(name in listOf("client_id","sub","email"))if(v.has(name))put(name,v.get(name))}
 fun isConnected(id:String)=runCatching{load(id)?.let{it.optString("access_token").isNotBlank()&&hasPlan(it)}==true}.getOrDefault(false)
 fun accountLabel(id:String):String=runCatching{load(id)?.let{v->v.optString("email").ifEmpty{if(v.optString("sub").isNotEmpty())"已登录 ChatGPT" else ""}}}.getOrNull().orEmpty()
 private fun hasPlan(v:JSONObject)=v.optString("scope").split(' ').contains("chatgpt.tokens.use.direct")
 fun cancel(){synchronized(tokenLock){pending?.close();authCall?.cancel()}}
 private class OAuthError(val code:String,message:String):IllegalStateException(message)
 private fun read(response:Response):JSONObject{val source=response.body?.source()?:error("授权服务响应为空");source.request(1_048_577);require(source.buffer.size<=1_048_576){"授权服务响应过大"};return JSONObject(source.readUtf8())}
 private fun get(url:String,attempt:Boolean=false):JSONObject{val call=http.newCall(Request.Builder().url(url).build());if(attempt)authCall=call;return try{call.execute().use{r->check(r.isSuccessful){"授权服务暂不可用（HTTP ${r.code}）"};read(r)}}finally{if(attempt)authCall=null}}
 private fun post(body:FormBody,attempt:Boolean=false):JSONObject{
  val call=http.newCall(Request.Builder().url("https://auth.openai.com/api/accounts/oauth/token").post(body).build());if(attempt)authCall=call
  return try{call.execute().use{r->val json=runCatching{read(r)}.getOrElse{throw IllegalStateException("授权服务响应无效（HTTP ${r.code}）")};if(!r.isSuccessful){val code=json.optString("error");throw OAuthError(code,when(code){"invalid_grant"->"授权码或登录会话已失效，请重新登录";"invalid_client"->"授权注册已失效，请新增一个官方 Codex 配置重试";else->"授权请求失败（HTTP ${r.code}），请重试"})};json}}finally{if(attempt)authCall=null}
 }
 private fun verify(token:String,client:String,nonce:String?,attempt:Boolean=false):JSONObject{
  val parts=token.split('.');require(parts.size==3){"身份令牌无效"};val header=JSONObject(String(decode(parts[0]),Charsets.UTF_8));require(header.optString("alg")=="RS256"){"不支持的身份签名"};val kid=header.getString("kid")
  val keys=get("https://auth.openai.com/.well-known/jwks.json",attempt).getJSONArray("keys");val jwk=(0 until keys.length()).map{keys.getJSONObject(it)}.firstOrNull{it.optString("kid")==kid&&it.optString("kty")=="RSA"&&it.optString("use","sig")=="sig"}?:error("无法验证登录身份")
  val pub=KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1,decode(jwk.getString("n"))),BigInteger(1,decode(jwk.getString("e")))))
  val sig=Signature.getInstance("SHA256withRSA");sig.initVerify(pub);sig.update((parts[0]+"."+parts[1]).toByteArray(Charsets.US_ASCII));require(sig.verify(decode(parts[2]))){"身份签名验证失败"}
  val claims=JSONObject(String(decode(parts[1]),Charsets.UTF_8));val audience=claims.opt("aud");require(claims.optString("iss")=="https://auth.openai.com"&&(audience==client||(audience is org.json.JSONArray&&(0 until audience.length()).any{audience.optString(it)==client}))&&claims.optLong("exp")>System.currentTimeMillis()/1000&&(nonce==null||claims.optString("nonce")==nonce)&&claims.optString("sub").isNotBlank()){ "登录身份验证失败" };return claims
 }
 suspend fun signIn(id:String):String=withContext(Dispatchers.IO){
  val saved=load(id);val host=synchronized(this@ChatGptAuth){prefs.getString("host",null)?:"urn:uuid:${UUID.randomUUID()}".also{check(prefs.edit().putString("host",it).commit())}}
  val state=random();val nonce=random();val verifier=random();val challenge=encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
  val server=synchronized(this@ChatGptAuth){check(pending==null){"已有授权正在进行"};OAuthLoopback(state).also{pending=it}}
  try{server.use{
   val existing=saved?.optString("client_id").orEmpty()
   val url=Uri.parse("https://auth.openai.com/api/accounts/authorize").buildUpon().appendQueryParameter("client_id",existing.ifEmpty{"dynamic_agent_client"}).apply{
    if(existing.isEmpty())appendQueryParameter("agent_name_hint","拾光随记")
    else {saved?.optString("id_token")?.takeIf{it.isNotBlank()}?.let{appendQueryParameter("id_token_hint",it)};saved?.optString("email")?.takeIf{it.isNotBlank()}?.let{appendQueryParameter("login_hint",it)}}
   }.appendQueryParameter("ext_agent_host_id",host).appendQueryParameter("response_type","code").appendQueryParameter("redirect_uri",server.redirect).appendQueryParameter("scope","openid profile email offline_access resource.invoke chatgpt.tokens.use.direct").appendQueryParameter("resource","https://api.openai.com/v1").appendQueryParameter("state",state).appendQueryParameter("nonce",nonce).appendQueryParameter("code_challenge_method","S256").appendQueryParameter("code_challenge",challenge).build()
   withContext(Dispatchers.Main){context.startActivity(Intent(Intent.ACTION_VIEW,url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
   val coroutine=currentCoroutineContext()
   server.await(checkActive={coroutine.ensureActive()}).use{callback->try{
    val values=callback.values
    require(values["error"]==null){if(values["error"]=="access_denied")"未同意授权，可重新登录后开启计划使用权限" else "登录服务未完成授权，请重试"}
    val client=values["client_id"]?:existing
    require(client.isNotBlank()&&client!="dynamic_agent_client"&&(existing.isEmpty()||client==existing)){"授权客户端不匹配，请重试"}
    // Retain registration even if a one-time code expires before exchange.
    if(existing.isEmpty())save(id,JSONObject().put("client_id",client))
    val token=post(FormBody.Builder().add("grant_type","authorization_code").add("client_id",client).add("code",values.getValue("code")).add("code_verifier",verifier).add("redirect_uri",server.redirect).add("resource","https://api.openai.com/v1").build(),true)
    val claims=verify(token.getString("id_token"),client,nonce,true)
    if(!saved?.optString("sub").isNullOrBlank())require(saved!!.getString("sub")==claims.getString("sub")){"登录账号与该配置原账号不一致，请另建配置"}
    require(token.optString("access_token").isNotBlank()&&token.optString("token_type").equals("Bearer",true)){"没有收到有效的访问令牌"};require(token.optLong("expires_in")>0){"授权有效期无效"}
    token.put("client_id",client).put("sub",claims.getString("sub")).put("email",claims.optString("email")).put("expires_at",System.currentTimeMillis()+token.getLong("expires_in")*1000)
    coroutine.ensureActive();synchronized(tokenLock){check(!server.closed){"已取消授权"};save(id,token)};runCatching{callback.respond(true)}
    if(hasPlan(token))"ChatGPT 授权成功" else "已登录 ChatGPT，尚未开启计划使用权限，请重新授权"
   }catch(e:Exception){runCatching{callback.respond(false)};throw e}}
  }}finally{server.close();pending=null;authCall=null}
 }
 /** Retains account/client mapping, removes all access/refresh/ID tokens. */
 suspend fun disconnect(id:String):Boolean=withContext(Dispatchers.IO){
  val v=synchronized(tokenLock){load(id)?.also{save(id,mapping(it))}}?:return@withContext true;var revoked=v.optString("refresh_token").isEmpty()
  if(!revoked)runCatching{
   val endpoint=get("https://auth.openai.com/.well-known/openid-configuration").getString("revocation_endpoint")
   val uri=java.net.URI(endpoint);require(uri.scheme=="https"&&uri.host=="auth.openai.com"&&uri.userInfo==null&&uri.fragment==null)
   val form=FormBody.Builder().add("token",v.getString("refresh_token")).add("token_type_hint","refresh_token").add("client_id",v.getString("client_id")).build()
   repeat(2){if(!revoked){runCatching{http.newCall(Request.Builder().url(endpoint).post(form).build()).execute().use{r->revoked=r.code==200}};if(!revoked&&it==0)kotlinx.coroutines.delay(300)}}
  }
  revoked
 }
 fun accessToken(id:String):String=synchronized(tokenLock){
  val v=load(id)?:error("请先登录授权");require(hasPlan(v)&&v.optString("access_token").isNotBlank()){ "请先登录并开启 ChatGPT 计划使用权限" }
  if(v.optLong("expires_at")>System.currentTimeMillis()+60000)return@synchronized v.getString("access_token")
  require(v.optString("refresh_token").isNotBlank()){ "登录已过期，请重新授权" }
  val token=try{post(FormBody.Builder().add("grant_type","refresh_token").add("client_id",v.getString("client_id")).add("refresh_token",v.getString("refresh_token")).add("resource","https://api.openai.com/v1").build())}catch(e:OAuthError){if(e.code in listOf("invalid_grant","invalid_client"))save(id,mapping(v));throw e}
  if(token.has("id_token")){val claims=verify(token.getString("id_token"),v.getString("client_id"),null);require(claims.getString("sub")==v.getString("sub")){"登录身份发生变化，请重新授权"}}
  for(name in listOf("client_id","sub","email","id_token","refresh_token","scope"))if(!token.has(name)&&v.has(name))token.put(name,v.get(name))
  require(token.optString("access_token").isNotBlank()&&token.optLong("expires_in")>0){"授权刷新失败"};token.put("expires_at",System.currentTimeMillis()+token.getLong("expires_in")*1000);save(id,token)
  require(hasPlan(token)){"计划使用权限已失效，请重新授权"};token.getString("access_token")
 }
}
