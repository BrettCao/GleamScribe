package com.tianshu.miaoji;

import org.json.JSONArray;
import org.json.JSONObject;

public final class TranscriptContentTest {
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
 public static void main(String[] args){
  JSONObject recognition=new JSONObject().put("text","已有转写原文").put("utterances",new JSONArray().put(new JSONObject().put("text","已有转写原文").put("start_time",0)));
  JSONObject saved=new JSONObject().put("result",recognition).put("meeting_analysis",new JSONObject().put("title","已有总结"));
  String before=saved.toString();
  for(int i=0;i<3;i++){
   check(TranscriptContent.INSTANCE.complete(saved),"persisted recognition available for repeated summary");
   check(TranscriptContent.INSTANCE.text(saved).equals("已有转写原文"),"summary reuses stored original");
  }
  check(saved.toString().equals(before),"summary input read preserves recognition, speaker segments and previous summary");
  recognition.put("text","用户修正后的原文");
  check(TranscriptContent.INSTANCE.text(saved).equals("用户修正后的原文"),"latest edited original wins over stale utterances");
  JSONObject nested=new JSONObject().put("payload_msg",new JSONObject().put("result",recognition));
  check(TranscriptContent.INSTANCE.complete(nested)&&TranscriptContent.INSTANCE.text(nested).equals("用户修正后的原文"),"nested provider response");
  JSONObject parts=new JSONObject().put("result",new JSONObject().put("utterances",new JSONArray().put(new JSONObject().put("text","第一句")).put(new JSONObject().put("text"," ")).put(new JSONObject().put("text","第二句"))));
  check(TranscriptContent.INSTANCE.text(parts).equals("第一句\n第二句"),"utterance-only response can be summarized without another recognition");
  JSONObject silent=new JSONObject().put("result",new JSONObject().put("text",""));
  check(TranscriptContent.INSTANCE.complete(silent)&&TranscriptContent.INSTANCE.text(silent).isEmpty(),"silent final response must not loop back to recognition");
  check(!TranscriptContent.INSTANCE.complete(new JSONObject().put("summary","summary only")),"summary alone is not a recognition result");
  check(!TranscriptContent.INSTANCE.complete(null)&&TranscriptContent.INSTANCE.text(null).isEmpty(),"missing cache does not invent a transcript");
  System.out.println("Repeated summary cache reads, immutable recognition/summary, edited text, nested/utterance-only responses, silent final and missing cache: PASS");
 }
}
