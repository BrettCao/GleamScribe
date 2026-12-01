package com.tianshu.miaoji

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ProposedEvent(val title:String,val startMillis:Long?,val hasTime:Boolean=false)
data class AnalysisResult(val summary:String,val todos:List<String>,val events:List<ProposedEvent>,val topics:List<String> = emptyList(),val information:List<String> = emptyList(),val agreements:List<String> = emptyList(),val viewpoints:List<String> = emptyList(),val meeting:JSONObject?=null)

object AgentClient {
 private const val LIMIT=1000000
 fun analyze(config:AgentConfig,text:String,referenceMillis:Long=System.currentTimeMillis(),chatToken:String?=null):AnalysisResult {
  if(config.type=="codex")return analyzeChatGpt(text,referenceMillis,chatToken?:error("请先登录授权"))
  require(config.type !in setOf("codex","claude")){"官方账号授权尚未接入"}
  require(config.apiKey.isNotBlank()&&config.model.isNotBlank()){ "请先填写 API Key 和模型名称" }
  require(text.isNotBlank()&&text.length<=100000){"分析内容无效或过长"}
  val base=URL(config.apiBase.trim());require(base.protocol.equals("https",true)&&base.host.isNotBlank()&&base.userInfo==null&&base.query==null&&base.ref==null){"请使用有效的 HTTPS API Base"}
  val protocol=if(config.type=="custom")config.protocol else "chat_completions"
  val suffix=when(protocol){"chat_completions"->"/chat/completions";"responses"->"/responses";"anthropic_messages"->"/messages";else->throw IllegalArgumentException("不支持的协议")}
  val url=URL(config.apiBase.trim().trimEnd('/')+suffix)
  val instruction=MeetingAnalysisPrompt.build(referenceMillis)
  val payload=JSONObject().put("model",config.model)
  when(protocol){
   "responses"->payload.put("instructions",instruction).put("input",text)
   "anthropic_messages"->payload.put("system",instruction).put("max_tokens",2048).put("messages",JSONArray().put(JSONObject().put("role","user").put("content",text)))
   else->payload.put("messages",JSONArray().put(JSONObject().put("role","system").put("content",instruction)).put(JSONObject().put("role","user").put("content",text)))
  }
  config.models.firstOrNull{it.id==config.model}?.maxOutput?.let{limit->payload.put(if(protocol=="responses")"max_output_tokens" else "max_tokens",limit)}
  val conn=url.openConnection() as HttpURLConnection
  try {conn.instanceFollowRedirects=false;conn.connectTimeout=15000;conn.readTimeout=60000;conn.requestMethod="POST";conn.doOutput=true;conn.setRequestProperty("Content-Type","application/json; charset=utf-8");conn.setRequestProperty("Accept","application/json");if(protocol=="anthropic_messages"){conn.setRequestProperty("x-api-key",config.apiKey);conn.setRequestProperty("anthropic-version","2023-06-01")}else conn.setRequestProperty("Authorization","Bearer "+config.apiKey)
   conn.outputStream.use{it.write(payload.toString().toByteArray(Charsets.UTF_8))};val status=conn.responseCode;if(status !in 200..299)throw IllegalStateException("服务请求失败（HTTP $status）")
   val bytes=conn.inputStream.use{input->val output=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;require(output.size()+n<=LIMIT){"服务返回内容过大"};output.write(buf,0,n)};output.toByteArray()};val response=JSONObject(String(bytes,Charsets.UTF_8))
   val content=when(protocol){"chat_completions"->response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");"anthropic_messages"->{val a=response.getJSONArray("content");(0 until a.length()).mapNotNull{a.optJSONObject(it)}.filter{it.optString("type")=="text"}.joinToString("\n"){it.optString("text")}};else->{val a=response.getJSONArray("output");val parts=mutableListOf<String>();for(i in 0 until a.length()){val items=a.optJSONObject(i)?.optJSONArray("content")?:continue;for(j in 0 until items.length()){val item=items.optJSONObject(j)?:continue;if(item.optString("type")=="output_text")parts.add(item.optString("text"))}};parts.joinToString("\n")}}
   return parse(content)
  } finally {conn.disconnect()}
 }
 private fun analyzeChatGpt(text:String,referenceMillis:Long,token:String):AnalysisResult {
  require(text.isNotBlank()&&text.length<=100000)
  val http=okhttp3.OkHttpClient.Builder().readTimeout(90,java.util.concurrent.TimeUnit.SECONDS).followRedirects(false).build()
  val model=http.newCall(okhttp3.Request.Builder().url("https://api.openai.com/v1/models").header("Authorization","Bearer $token").build()).execute().use{r->check(r.isSuccessful){"模型列表获取失败（HTTP ${r.code}）"};val a=JSONObject(r.body!!.string()).getJSONArray("models");(0 until a.length()).map{a.getJSONObject(it)}.firstOrNull{it.optString("visibility")=="list"}?.optString("slug")?.takeIf{it.isNotBlank()}?:error("当前账号没有可用模型")}
  val instructions=MeetingAnalysisPrompt.build(referenceMillis)
  val body=JSONObject().put("model",model).put("instructions",instructions).put("input",JSONArray().put(JSONObject().put("role","user").put("content",text))).put("store",false).put("stream",true)
  val req=okhttp3.Request.Builder().url("https://api.openai.com/v1/responses").header("Authorization","Bearer $token").post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
  val output=http.newCall(req).execute().use{r->check(r.isSuccessful){when(r.code){401->"ChatGPT 登录已失效，请重新授权";403->"ChatGPT 计划未授权或当前账号不可用";429->"ChatGPT 请求过于频繁或计划用量已达上限";else->"ChatGPT 请求失败（HTTP ${r.code}）"}};ChatGptStream.read(r.body?.charStream()?:error("响应为空"))}
  return parse(output)
 }
 fun parse(content:String):AnalysisResult {val clean=content.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim();val obj=JSONObject(clean);val summary=obj.getString("summary").trim();require(summary.isNotEmpty()&&summary.length<=20000){"分析结果格式不完整"};val todoArray=obj.optJSONArray("todos")?:JSONArray();val eventArray=obj.optJSONArray("suggestions")?:obj.optJSONArray("events")?:JSONArray();require(todoArray.length()<=50&&eventArray.length()<=50){"分析结果过多"};val todos=(0 until todoArray.length()).map{todoArray.getString(it).trim()}.filter{it.isNotEmpty()&&it.length<=500};val events=(0 until eventArray.length()).mapNotNull{i->val e=eventArray.optJSONObject(i)?:return@mapNotNull null;val title=e.optString("title").trim();if(title.isEmpty()||title.length>500)return@mapNotNull null;val date=e.optString("time").trim();val millis=runCatching{LocalDateTime.parse(date,DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(java.time.format.ResolverStyle.STRICT)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()}.getOrNull();ProposedEvent(title,millis,e.optBoolean("has_time",date.isNotEmpty()))};fun strings(key:String):List<String>{val a=obj.optJSONArray(key)?:JSONArray();return (0 until minOf(a.length(),50)).map{a.optString(it).trim()}.filter{it.isNotEmpty()&&it.length<=500}};return AnalysisResult(summary,todos,events,strings("topics"),strings("information"),strings("agreements"),strings("viewpoints"),obj)}
}
