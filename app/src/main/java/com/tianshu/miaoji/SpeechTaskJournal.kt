package com.tianshu.miaoji

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONObject

/** Survives process death between COS upload and retrieval of a completed backend job. */
internal class SpeechTaskJournal(context:Context,owner:String) {
 private val file:AtomicFile
 init {
  require(owner.matches(Regex("(?:voice-)?[0-9a-f]{64}")))
  val dir=File(context.filesDir,"speech_tasks");check(dir.exists()||dir.mkdirs())
  file=AtomicFile(File(dir,"$owner.json"))
 }
 fun read():JSONObject?=runCatching{file.openRead().use{JSONObject(it.bufferedReader().readText())}}.getOrNull()
 fun write(value:JSONObject){val out=file.startWrite();try{out.write(value.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}}
 fun remove(){file.delete()}
}
