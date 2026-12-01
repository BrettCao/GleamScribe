package com.tianshu.miaoji

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Finished group playback/export uses the same continuous audio that was recognized. */
internal object RecordingAudio {
 fun resolved(context:Context,source:MicManager.Recording,json:JSONObject?):MicManager.Recording {
  val path=json?.optString("analysis_audio_path")?.takeIf{it.isNotBlank()}?:return source
  val file=File(path);val root=File(context.filesDir,"merged_audio").canonicalFile
  if(!file.isFile||file.canonicalFile.parentFile!=root)return source
  val key=json.optString("analysis_audio_key")
  if(!key.matches(Regex("[0-9a-f]{64}"))||file.name!="$key.ogg")return source
  return MicManager.Recording("合并录音.ogg",json.optLong("analysis_audio_duration",source.durationMs),source.timestamp,file.absolutePath,key)
 }
}
