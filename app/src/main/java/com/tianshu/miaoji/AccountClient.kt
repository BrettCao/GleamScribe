package com.tianshu.miaoji

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class AccountUser(val id:String,val username:String,val gender:String,val birthday:String="",val region:String="",val avatarSeed:String="")
internal class AccountClient(context:Context, internal val backendUrl:String=ServiceSettingsStore(context).load().backendUrl) {
 companion object {
  const val USERNAME_HINT="用户名需为 2–64 个字符，支持中文、字母、数字及 _.-，不能以点或短横线开头"
  private val usernamePattern=Regex("^[\\p{L}\\p{N}_][\\p{L}\\p{N}_.-]+$")
  fun validNewUsername(value:String):Boolean {val name=value.trim();return name.codePointCount(0,name.length) in 2..64&&usernamePattern.matches(name)}
  const val PASSWORD_HINT="密码需为 6–128 位，包含字母和数字"
  fun validNewPassword(value:String)=value.codePointCount(0,value.length) in 6..128&&value.toByteArray(Charsets.UTF_8).size<=1024&&value.any{it in 'a'..'z'||it in 'A'..'Z'}&&value.any{it in '0'..'9'}
 }
 private val prefs=context.getSharedPreferences("backend_session_v1",Context.MODE_PRIVATE)
 private val sessionKey="session_"+Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(backendUrl.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP or Base64.URL_SAFE)
 private val guestAvatarSeed=AvatarIdentity.encode(AvatarIdentity.guestSeed(context))
 private val http=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).callTimeout(40,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
 private var session:JSONObject?=runCatching{prefs.getString(sessionKey,null)?.let{raw->val saved=JSONObject(raw);val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,un64(saved.getString("iv"))));cipher.updateAAD(backendUrl.toByteArray(Charsets.UTF_8));JSONObject(String(cipher.doFinal(un64(saved.getString("data"))),Charsets.UTF_8))}}.getOrNull()
 var user by mutableStateOf(session?.optJSONObject("user")?.let(::parseUser)); private set
 private fun parseUser(o:JSONObject)=AccountUser(o.getString("id"),o.getString("username"),o.optString("gender"),o.optString("birthday"),o.optString("region"),o.optString("avatarSeed"))
 private fun key():SecretKey {val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)};return store.getKey("shiguang.backend.session",null) as? SecretKey?:KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder("shiguang.backend.session",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()}
 private fun b64(bytes:ByteArray)=Base64.encodeToString(bytes,Base64.NO_WRAP)
 private fun un64(value:String)=Base64.decode(value,Base64.NO_WRAP)
 private fun persist(value:JSONObject){val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());cipher.updateAAD(backendUrl.toByteArray(Charsets.UTF_8));val saved=JSONObject().put("iv",b64(cipher.iv)).put("data",b64(cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8))));check(prefs.edit().putString(sessionKey,saved.toString()).commit()){ "登录状态保存失败" };session=value;user=parseUser(value.getJSONObject("user"))}
 private fun clear(){prefs.edit().remove(sessionKey).commit();session=null;user=null}
 internal class ApiError(val status:Int,val code:String,message:String):IOException(message)
 private fun exchange(method:String,path:String,body:JSONObject?,token:String?=null,revision:Long?=null):JSONObject {
  check(backendUrl.isNotEmpty()){"请先在设置 → 服务配置中填写后端地址"}
  val builder=Request.Builder().url(backendUrl+"/api/v1"+path).header("Accept","application/json")
  if(token!=null)builder.header("Authorization","Bearer $token")
  if(revision!=null)builder.header("If-Match","\"$revision\"")
  builder.method(method,if(method=="GET")null else (body?:JSONObject()).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
  try {http.newCall(builder.build()).execute().use{response->val source=response.body?.source();source?.request(1_048_577);require((source?.buffer?.size?:0)<=1_048_576){"服务响应过大"};val bytes=source?.readByteArray()?:ByteArray(0);val text=String(bytes,Charsets.UTF_8);val json=if(text.isBlank())JSONObject() else runCatching{JSONObject(text)}.getOrElse{throw IOException("服务响应格式错误")};if(!response.isSuccessful){val error=json.optJSONObject("error");throw ApiError(response.code,error?.optString("code").orEmpty(),error?.optString("message")?.takeIf{it.isNotBlank()}?:"请求失败（${response.code}）")};return json}}
  catch(e:ApiError){throw e}catch(e:IOException){throw IOException("无法连接后端，请检查服务配置和网络后重试",e)}
 }
 private fun refresh(){val current=session?:error("请先登录");try{val value=exchange("POST","/auth/refresh",JSONObject().put("refreshToken",current.getString("refreshToken")));value.put("expiresAt",System.currentTimeMillis()+value.getLong("expiresIn")*1000);persist(value)}catch(e:ApiError){if(e.status==401)clear();throw e}}
 private fun authorized(method:String,path:String,body:JSONObject?=null,revision:Long?=null):JSONObject {
  if(session==null)error("请先登录")
  if(session!!.optLong("expiresAt")<=System.currentTimeMillis()+30_000)refresh()
  return try{exchange(method,path,body,session!!.getString("accessToken"),revision)}catch(e:ApiError){if(e.status!=401)throw e;refresh();try{exchange(method,path,body,session!!.getString("accessToken"),revision)}catch(last:ApiError){if(last.status==401)clear();throw last}}
 }
 @Synchronized fun authenticate(username:String,password:String,register:Boolean){if(register){require(validNewUsername(username)){USERNAME_HINT};require(validNewPassword(password)){PASSWORD_HINT}};val body=JSONObject().put("username",username.trim()).put("password",password);if(register)body.put("avatarSeed",guestAvatarSeed);val value=exchange("POST",if(register)"/auth/register" else "/auth/login",body);value.put("expiresAt",System.currentTimeMillis()+value.getLong("expiresIn")*1000);persist(value)}
 @Synchronized fun reload(){val profile=authorized("GET","/users/me");persist(session!!.put("user",profile))}
 @Synchronized fun setGender(gender:String){val profile=authorized("PATCH","/users/me",JSONObject().put("gender",gender));persist(session!!.put("user",profile))}
 @Synchronized fun setBirthday(birthday:String){val profile=authorized("PATCH","/users/me",JSONObject().put("birthday",birthday));persist(session!!.put("user",profile))}
 @Synchronized fun setRegion(region:String){val profile=authorized("PATCH","/users/me",JSONObject().put("region",region));persist(session!!.put("user",profile))}
 @Synchronized fun logout(){try{authorized("POST","/auth/logout")}catch(e:ApiError){if(e.status!=401)throw e};clear()}
 @Synchronized fun deleteAccount(password:String){authorized("DELETE","/users/me",JSONObject().put("password",password));clear()}
 @Synchronized fun readConfig():JSONObject=authorized("GET","/users/me/config")
 @Synchronized fun recordingConfig(owner:String):JSONObject {
  check(user?.id==owner){"账号已改变"}
  return authorized("GET","/users/me/config").getJSONObject("data")
 }
 @Synchronized fun uploadRecordingConfig(owner:String,value:RecordingAutomation){
  check(user?.id==owner){"账号已改变"}
  repeat(3){attempt->
   val current=authorized("GET","/users/me/config")
   val data=current.getJSONObject("data").put("recordingAutomation",value.json())
   try{authorized("PUT","/users/me/config",JSONObject().put("data",data),current.getLong("revision"));return}
   catch(error:ApiError){if(error.status!=409||attempt==2)throw error}
  }
 }
 @Synchronized fun saveConfig(data:JSONObject,revision:Long){authorized("PUT","/users/me/config",JSONObject().put("data",data),revision)}
 @Synchronized fun speechUpload(size:Long,format:String,md5:String,useCustomVolcKey:Boolean):JSONObject {
  val body=JSONObject().put("size",size).put("format",format).put("md5",md5)
  if(useCustomVolcKey)body.put("useCustomVolcKey",true)
  return exchange("POST","/speech/uploads",body)
 }
 @Synchronized fun startSpeechTask(id:String,token:String,channels:Int,duration:Long,volcApiKey:String){
  require(id.matches(Regex("[A-Za-z0-9_-]{32}")))
  val body=JSONObject().put("channels",channels).put("durationMs",duration)
  if(volcApiKey.isNotEmpty())body.put("volcApiKey",volcApiKey)
  exchange("POST","/speech/uploads/$id/recognize",body,token)
 }
 @Synchronized fun speechTask(id:String,token:String):JSONObject{require(id.matches(Regex("[A-Za-z0-9_-]{32}")));return exchange("GET","/speech/uploads/$id/task",null,token)}
 @Synchronized fun deleteSpeechUpload(id:String,token:String){require(id.matches(Regex("[A-Za-z0-9_-]{32}")));exchange("DELETE","/speech/uploads/$id",null,token)}
 @Synchronized fun uploadAgents(agents:JSONObject){val existing=readConfig();val data=existing.getJSONObject("data");data.put("agents",agents);saveConfig(data,existing.getLong("revision"))}
}
