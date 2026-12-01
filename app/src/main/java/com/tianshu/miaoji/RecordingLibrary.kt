package com.tianshu.miaoji

import org.json.JSONObject

/** Audio inventory and finished meeting notes are deliberately different collections. */
internal object RecordingLibrary {
 fun ready(local:Boolean,transcript:JSONObject?):Boolean {
  if(!transcript?.optString("analysis_group_owner").isNullOrBlank())return false
  if(!local||!TranscriptContent.complete(transcript)||TranscriptContent.text(transcript).isBlank())return false
  val meeting=transcript?.optJSONObject("meeting_analysis")?:return false
  return meeting.optString("title").isNotBlank()&&
   (transcript.optString("summary").isNotBlank()||meeting.optString("summary").isNotBlank())
 }
 fun matchesAudioFilter(local:Boolean,filter:Int)=when(filter){1->!local;2->local;else->true}
}
