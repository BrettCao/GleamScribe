package com.tianshu.miaoji;

import org.json.JSONObject;

public final class RecordingLibraryTest {
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
 public static void main(String[] args){
  JSONObject recognition=new JSONObject().put("result",new JSONObject().put("text","会议原文"));
  check(!RecordingLibrary.INSTANCE.ready(false,null),"remote audio remains inventory only");
  check(!RecordingLibrary.INSTANCE.ready(true,null),"download alone is not a note");
  check(!RecordingLibrary.INSTANCE.ready(true,recognition),"recognition alone is not a note");
  JSONObject titleOnly=new JSONObject(recognition.toString()).put("meeting_analysis",new JSONObject().put("title","仅标题"));
  check(!RecordingLibrary.INSTANCE.ready(true,titleOnly),"partial summary must not enter notes");
  JSONObject complete=new JSONObject(titleOnly.toString()).put("summary","会议总结");
  check(RecordingLibrary.INSTANCE.ready(true,complete),"finished recognition and summary enters notes");
  check(!RecordingLibrary.INSTANCE.ready(false,complete),"missing local audio is not a finished note");
  JSONObject follower=new JSONObject(complete.toString()).put("analysis_group_owner","leader-key");
  check(!RecordingLibrary.INSTANCE.ready(true,follower),"merged follower stays in inventory instead of duplicating a note");
  JSONObject silent=new JSONObject(complete.toString()).put("result",new JSONObject().put("text",""));
  check(!RecordingLibrary.INSTANCE.ready(true,silent),"silence stays in inventory");
  JSONObject summaryOnly=new JSONObject().put("summary","旧总结").put("meeting_analysis",new JSONObject().put("title","旧标题"));
  check(!RecordingLibrary.INSTANCE.ready(true,summaryOnly),"summary without final recognition is incomplete");
  check(RecordingLibrary.INSTANCE.matchesAudioFilter(false,0)&&RecordingLibrary.INSTANCE.matchesAudioFilter(true,0),"all inventory");
  check(RecordingLibrary.INSTANCE.matchesAudioFilter(false,1)&&!RecordingLibrary.INSTANCE.matchesAudioFilter(true,1),"pending download inventory");
  check(!RecordingLibrary.INSTANCE.matchesAudioFilter(false,2)&&RecordingLibrary.INSTANCE.matchesAudioFilter(true,2),"downloaded inventory includes unfinished processing");
  System.out.println("Completed-note gating and independent all/pending/downloaded audio filters: PASS");
 }
}
