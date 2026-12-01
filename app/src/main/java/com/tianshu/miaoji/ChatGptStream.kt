package com.tianshu.miaoji

import java.io.Reader
import org.json.JSONObject

internal object ChatGptStream {
 fun read(input:Reader):String {
  val output=StringBuilder();val data=StringBuilder();var read=0
  fun event():Boolean {
   if(data.isEmpty())return false
   val raw=data.toString().trim();data.setLength(0)
   if(raw=="[DONE]")return false
   val json=JSONObject(raw)
   when(json.optString("type")){
    "response.output_text.delta"->{output.append(json.optString("delta"));require(output.length<=1_000_000){"分析结果过长"}}
    "response.completed"->{
     if(output.isEmpty()){
      val items=json.optJSONObject("response")?.optJSONArray("output")
      for(i in 0 until (items?.length()?:0)){val content=items!!.optJSONObject(i)?.optJSONArray("content")?:continue;for(j in 0 until content.length()){val part=content.optJSONObject(j)?:continue;if(part.optString("type")=="output_text")output.append(part.optString("text"))}}
     }
     require(output.isNotBlank()&&output.length<=1_000_000){"ChatGPT 没有返回分析内容"};return true
    }
    "response.failed","response.incomplete","error"->{
     val failure=json.optJSONObject("response")?.optJSONObject("error")?:json.optJSONObject("error")
     error(when(failure?.optString("code")?:json.optString("code")){
      "subscription_sharing_usage_limit_exceeded"->"ChatGPT 计划用量已达上限，请稍后重试"
      "subscription_sharing_usage_unavailable"->"当前 ChatGPT 计划暂不能用于此应用，请检查授权和计划状态"
      else->"ChatGPT 分析未完成，请重试"
     })
    }
   }
   return false
  }
  // Bound each line while reading: an oversized unknown SSE event cannot exhaust memory.
  input.buffered().use{reader->val line=StringBuilder();while(true){val next=reader.read();if(next<0){if(line.startsWith("data:"))data.append(line.substring(5)).append('\n');if(event())return output.toString();break};if(++read>8_000_000)error("ChatGPT 响应过大");if(next==10){val value=line.toString().removeSuffix("\r");line.setLength(0);if(value.isEmpty()){if(event())return output.toString()}else if(value.startsWith("data:")){data.append(value.substring(5)).append('\n');require(data.length<=1_100_000){"ChatGPT 响应过大"}}}else{line.append(next.toChar());require(line.length<=1_100_000){"ChatGPT 响应过大"}}}}
  error("ChatGPT 响应中断，请重试")
 }
}
