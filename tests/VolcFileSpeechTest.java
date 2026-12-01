package com.tianshu.miaoji;

import kotlin.Unit;
import org.json.JSONObject;
import java.io.IOException;
import java.util.*;

public final class VolcFileSpeechTest {
 static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
 static class Backend implements SpeechTaskAPI {
  int starts,queries;String mode="normal";final Set<String> jobs=new HashSet<>();
  public void start(JSONObject ticket,int channels,long duration){starts++;jobs.add(ticket.getString("id"));check(channels==1&&duration==1000,"audio metadata preserved");}
  public JSONObject query(JSONObject ticket){
   queries++;
   if(mode.equals("failed"))return new JSONObject().put("status","failed").put("code","45000151");
   if(mode.equals("pending"))return new JSONObject().put("status","processing");
   if(queries==1)return new JSONObject().put("status","queued");
   if(queries==2)return new JSONObject().put("status","processing").put("code","20000002");
   return new JSONObject().put("status","done").put("response",new JSONObject().put("result",new JSONObject().put("text","cached transcript").put("utterances",new org.json.JSONArray())));
  }
 }
 public static void main(String[] args)throws Exception{
  Backend backend=new Backend();JSONObject ticket=new JSONObject().put("id","same-persisted-ticket");List<String> status=new ArrayList<>();
  JSONObject result=VolcFileSpeech.INSTANCE.transcribe(backend,ticket,1000,1,s->{status.add(s);return Unit.INSTANCE;},ms->Unit.INSTANCE,20000);
  check(result.getJSONObject("result").getString("text").equals("cached transcript")&&backend.starts==1&&backend.queries==3,"client reads backend result instead of calling Volcengine");
  check(status.contains("识别任务排队中"),"server queue state displayed");
  backend.mode="pending";
  try{VolcFileSpeech.INSTANCE.transcribe(backend,ticket,1000,1,s->Unit.INSTANCE,ms->Unit.INSTANCE,5000);throw new AssertionError("pending request incorrectly completed");}catch(Exception e){check(e instanceof IOException,"bounded wait surfaces resumable timeout");}
  backend.mode="normal";
  VolcFileSpeech.INSTANCE.transcribe(backend,ticket,1000,1,s->Unit.INSTANCE,ms->Unit.INSTANCE,20000);
  check(backend.jobs.size()==1,"client resume reuses persisted backend job");
  backend.mode="failed";
  try{VolcFileSpeech.INSTANCE.transcribe(backend,ticket,1000,1,s->Unit.INSTANCE,ms->Unit.INSTANCE,20000);throw new AssertionError("terminal failure hidden");}catch(Exception e){check(e instanceof VolcFileSpeech.TaskFailed&&e.getMessage().contains("45000151"),"terminal service error preserved");}
  check(VolcFileSpeech.INSTANCE.eligible(100L*1024*1024,7_200_000,"ogg")&&!VolcFileSpeech.INSTANCE.eligible(100L*1024*1024+1,1000,"ogg")&&!VolcFileSpeech.INSTANCE.eligible(1000,7_200_001,"ogg"),"standard 2.0 file eligibility");
  System.out.println("Backend task polling, queue/progress, resumable timeout, stable ticket, terminal error and file limits: PASS");
 }
}
