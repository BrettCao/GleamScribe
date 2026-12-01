package com.tianshu.miaoji

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable internal fun recordingCloudSync(account:AccountClient,value:RecordingAutomation,revision:Int,resumeEpoch:Int,onRestore:(RecordingAutomation)->Unit):String {
 val context=LocalContext.current
 val prefs=remember{context.getSharedPreferences("recording_cloud_v1",0)}
 val latest by rememberUpdatedState(value);val latestRevision by rememberUpdatedState(revision)
 val restore by rememberUpdatedState(onRestore)
 var status by remember{mutableStateOf("")};var networkEpoch by remember{mutableIntStateOf(0)}
 DisposableEffect(Unit){
  val manager=context.getSystemService(ConnectivityManager::class.java)
  val handler=android.os.Handler(android.os.Looper.getMainLooper())
  val callback=object:ConnectivityManager.NetworkCallback(){override fun onAvailable(network:Network){handler.post{networkEpoch++}}}
  val registered=runCatching{manager.registerDefaultNetworkCallback(callback)}.isSuccess
  onDispose{if(registered)runCatching{manager.unregisterNetworkCallback(callback)}}
 }
 val owner=account.user?.id
 LaunchedEffect(account,owner,resumeEpoch,networkEpoch){
  if(owner==null){status="未登录，仅保存在本机";return@LaunchedEffect}
  val pendingKey="${account.backendUrl}|$owner"
  val baseline=latestRevision
  fun queue(config:RecordingAutomation){check(prefs.edit().putString(pendingKey,config.json().toString()).commit())}
  fun clear(config:RecordingAutomation){if(prefs.getString(pendingKey,null)==config.json().toString())prefs.edit().remove(pendingKey).apply()}
  status="正在同步录音配置…"
  try{
   val pending=prefs.getString(pendingKey,null)?.let{RecordingAutomation.parse(JSONObject(it))}
   if(pending!=null){
    val outgoing=if(latestRevision!=baseline)latest else pending
    queue(outgoing);withContext(Dispatchers.IO){account.uploadRecordingConfig(owner,outgoing)}
    if(latestRevision==baseline)restore(outgoing)
    clear(outgoing)
   }else{
    val remote=withContext(Dispatchers.IO){account.recordingConfig(owner)}.optJSONObject("recordingAutomation")
    if(remote!=null&&latestRevision==baseline)restore(RecordingAutomation.parse(remote))
    else{val outgoing=latest;queue(outgoing);withContext(Dispatchers.IO){account.uploadRecordingConfig(owner,outgoing)};clear(outgoing)}
   }
   status="录音配置已同步到云端"
  }catch(cancelled:CancellationException){throw cancelled}
  catch(_:Exception){status="录音配置暂未同步，恢复网络后重试"}
  var observed=baseline
  snapshotFlow{latest to latestRevision}.collectLatest{(config,version)->
   if(version==observed)return@collectLatest
   observed=version
   try{
    queue(config);status="正在保存到云端…";delay(700)
    withContext(Dispatchers.IO){account.uploadRecordingConfig(owner,config)}
    clear(config);status="录音配置已同步到云端"
   }catch(cancelled:CancellationException){throw cancelled}
   catch(_:Exception){status="已保存在本机，恢复网络后同步"}
  }
 }
 return status
}
