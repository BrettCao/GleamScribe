package com.tianshu.miaoji

import org.json.JSONObject

/** Only persisted final recognition responses are passed to this cache helper. */
internal object TranscriptContent {
 fun result(json:JSONObject?):JSONObject?=json?.optJSONObject("result")?:json?.optJSONObject("payload_msg")?.optJSONObject("result")
 fun complete(json:JSONObject?)=result(json)!=null
 fun text(json:JSONObject?):String {
  val result=result(json)?:return ""
  val full=result.optString("text").trim()
  if(full.isNotEmpty())return full
  val parts=result.optJSONArray("utterances")?:return ""
  return (0 until parts.length()).mapNotNull{parts.optJSONObject(it)?.optString("text")?.trim()?.takeIf(String::isNotEmpty)}.joinToString("\n")
 }
}
