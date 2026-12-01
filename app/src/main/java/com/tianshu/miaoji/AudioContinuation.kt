package com.tianshu.miaoji

internal data class AudioSliceInfo(val bytes:Long,val durationMs:Long,val tailVoice:Boolean)

/** Boundaries depend only on the final three seconds of each local audio file. */
internal object AudioContinuation {
 const val MAX_BYTES=100L*1024*1024
 const val MAX_DURATION_MS=2L*60*60*1000
 fun valid(info:AudioSliceInfo)=info.bytes in 1..MAX_BYTES&&info.durationMs in 1..MAX_DURATION_MS
 fun group(current:RecordingSlice,members:List<RecordingSlice>,info:(String)->AudioSliceInfo?):List<String>? {
  val ordered=members.sortedBy{it.index};val group=mutableListOf<String>();var bytes=0L;var duration=0L;var expected=0
  for(slice in ordered){
   if(slice.index!=expected++)return null
   val audio=info(slice.key)?:return null
   require(valid(audio)){"单段音频超过 100MB 或 2 小时，请先切割"}
   if(group.isNotEmpty()&&(audio.bytes>MAX_BYTES-bytes||audio.durationMs>MAX_DURATION_MS-duration)){
    if(current.key in group)return group.toList()
    group.clear();bytes=0;duration=0
   }
   group.add(slice.key);bytes+=audio.bytes;duration+=audio.durationMs
   if(!slice.hasNext||!audio.tailVoice||bytes==MAX_BYTES||duration==MAX_DURATION_MS){
    if(current.key in group)return group.toList()
    group.clear();bytes=0;duration=0
   }
  }
  return null // The last known slice has tail speech and an expected successor.
 }
}
