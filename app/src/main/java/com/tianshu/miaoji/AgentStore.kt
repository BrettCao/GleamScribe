package com.tianshu.miaoji

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class AgentModel(val id:String,val capabilities:List<String> = listOf("文本模型"),val contextWindow:Long?=null,val maxOutput:Long?=null)
data class AgentConfig(val id:String=UUID.randomUUID().toString(),val name:String,val type:String,val apiKey:String="",val apiBase:String="",val protocol:String="responses",val model:String="",val models:List<AgentModel> = emptyList(),val lastUsed:Long=0L)
data class AgentData(val selected:String?,val configs:List<AgentConfig>)

class AgentStore(context:Context){
 companion object { private val storeLock=Any() }
 fun touchUsed(id:String)=synchronized(storeLock){val data=load();if(data.configs.any{it.id==id})save(data.copy(configs=data.configs.map{if(it.id==id)it.copy(lastUsed=System.currentTimeMillis()) else it}))}
 internal fun cloudDocument(data:AgentData)=JSONObject(encode(data))
 internal fun fromCloud(document:JSONObject)=decode(document.toString())
 private val prefs=context.getSharedPreferences("agent_v1",Context.MODE_PRIVATE)
 private val random=SecureRandom()
 private fun key():SecretKey{val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)};val existing=ks.getKey("tianshu.agent.v1",null) as? SecretKey;if(existing!=null)return existing;return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder("tianshu.agent.v1",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()}
 private fun b64(b:ByteArray)=Base64.encodeToString(b,Base64.NO_WRAP)
 private fun un64(s:String)=Base64.decode(s,Base64.NO_WRAP)
 private fun encode(data:AgentData):String {val arr=JSONArray();data.configs.forEach { c->arr.put(JSONObject().put("id",c.id).put("name",c.name).put("type",c.type).put("apiKey",c.apiKey).put("apiBase",c.apiBase).put("protocol",c.protocol).put("model",c.model).put("lastUsed",c.lastUsed).put("models",JSONArray().also{models->c.models.forEach{m->models.put(JSONObject().put("id",m.id).put("capabilities",JSONArray(m.capabilities)).put("contextWindow",m.contextWindow?:JSONObject.NULL).put("maxOutput",m.maxOutput?:JSONObject.NULL))}})) };return JSONObject().put("version",1).put("selected",data.selected?:JSONObject.NULL).put("configs",arr).toString()}
 private fun decode(text:String):AgentData{val root=JSONObject(text);require(root.getInt("version")==1);val arr=root.getJSONArray("configs");require(arr.length()<=100);val ids=HashSet<String>();val result=(0 until arr.length()).map { i->val o=arr.getJSONObject(i);val id=o.getString("id");val name=o.getString("name");val type=o.getString("type");require(id.length in 1..100&&ids.add(id)&&name.length in 1..100&&type in setOf("codex","claude","glm","minimax","deepseek","custom"));AgentConfig(id,name,type,o.optString("apiKey", ""),o.optString("apiBase", ""),o.optString("protocol","responses"),o.optString("model",""),decodeModels(o),o.optLong("lastUsed",0).coerceAtLeast(0)) };val selected=if(root.isNull("selected"))null else root.optString("selected").takeIf{it.isNotEmpty()};require(selected==null||ids.contains(selected));return AgentData(selected,result)}
 private fun decodeModels(o:JSONObject):List<AgentModel>{
  val arr=o.optJSONArray("models")?:return emptyList();require(arr.length()<=50)
  val ids=HashSet<String>()
  return (0 until arr.length()).map{index->val item=arr.getJSONObject(index);val id=item.getString("id");require(id.isNotBlank()&&id.length<=200&&ids.add(id));val caps=item.optJSONArray("capabilities")?:JSONArray();require(caps.length()<=7);val capabilities=(0 until caps.length()).map{caps.getString(it)};require(capabilities.all{it in agentCapabilities});fun number(key:String):Long?{if(item.isNull(key)||!item.has(key))return null;return item.getLong(key).also{require(it in 1..Int.MAX_VALUE.toLong())}};AgentModel(id,capabilities,number("contextWindow"),number("maxOutput"))}
 }
 fun load():AgentData=synchronized(storeLock){val raw=prefs.getString("encrypted",null)?:return@synchronized AgentData(null,emptyList());val obj=JSONObject(raw);val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,un64(obj.getString("iv"))));decode(String(cipher.doFinal(un64(obj.getString("data"))),Charsets.UTF_8))}
 fun save(data:AgentData)=synchronized(storeLock){val validated=decode(encode(data));val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());val encrypted=cipher.doFinal(encode(validated).toByteArray(Charsets.UTF_8));check(prefs.edit().putString("encrypted",JSONObject().put("iv",b64(cipher.iv)).put("data",b64(encrypted)).toString()).commit())}
 private fun derive(password:CharArray,salt:ByteArray,rounds:Int):SecretKeySpec{val spec=PBEKeySpec(password,salt,rounds,256);try{return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES")}finally{spec.clearPassword()}}
 fun exportBackup(data:AgentData,password:CharArray):ByteArray{require(password.isNotEmpty());val salt=ByteArray(16).also{random.nextBytes(it)};val iv=ByteArray(12).also{random.nextBytes(it)};val rounds=210000;val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,derive(password,salt,rounds),GCMParameterSpec(128,iv));cipher.updateAAD("TianShuAgentBackup:v1".toByteArray());val encrypted=cipher.doFinal(encode(data).toByteArray(Charsets.UTF_8));return JSONObject().put("format","tianshu-agent-backup").put("version",1).put("kdf","PBKDF2-HMAC-SHA256").put("rounds",rounds).put("salt",b64(salt)).put("iv",b64(iv)).put("ciphertext",b64(encrypted)).toString().toByteArray(Charsets.UTF_8)}
 fun importBackup(bytes:ByteArray,password:CharArray):AgentData{require(bytes.size in 1..2_000_000);val o=JSONObject(String(bytes,Charsets.UTF_8));require(o.getString("format")=="tianshu-agent-backup"&&o.getInt("version")==1&&o.getString("kdf")=="PBKDF2-HMAC-SHA256");val rounds=o.getInt("rounds");require(rounds in 100000..1000000);val salt=un64(o.getString("salt"));val iv=un64(o.getString("iv"));require(salt.size==16&&iv.size==12);val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,derive(password,salt,rounds),GCMParameterSpec(128,iv));cipher.updateAAD("TianShuAgentBackup:v1".toByteArray());return decode(String(cipher.doFinal(un64(o.getString("ciphertext"))),Charsets.UTF_8))}
}
