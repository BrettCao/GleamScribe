package com.tianshu.miaoji

import android.os.Bundle
import android.os.Build
import android.os.PowerManager
import android.content.Intent
import android.content.Context
import android.app.Service
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.provider.Settings
import android.view.View
import android.view.WindowInsetsController
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import java.util.Calendar
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Background=Color(0xfff5f5f4)
private val Muted=Color(0xff989e99)
private val Ink=Color(0xff1c201d)
private data class PermissionItem(val title:String,val reason:String,val permissions:List<String> = emptyList(),val keepAlive:Boolean=false)
private fun requiredPermissions():List<PermissionItem>{val bluetooth=if(Build.VERSION.SDK_INT>=31)listOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT) else listOf(Manifest.permission.ACCESS_FINE_LOCATION);return listOf(PermissionItem("蓝牙与附近设备权限","用于发现并连接麦克风",bluetooth),PermissionItem("日历权限","用于与手机日历双向同步日程",listOf(Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR)),PermissionItem("通知权限","用于接收录音同步及分析完成提醒",if(Build.VERSION.SDK_INT>=33)listOf(Manifest.permission.POST_NOTIFICATIONS)else emptyList()),PermissionItem("麦克风权限","用于使用手机录音功能",listOf(Manifest.permission.RECORD_AUDIO)))}
private data class Page(val name:String,val icon:ImageVector,val tint:Color)
private data class DeviceSetting(val title:String,val attr:Int,val index:Int,val choices:List<String>)
private val deviceSettings=listOf(
 DeviceSetting("降噪强度",0x1000,3,listOf("关闭","弱","强")), DeviceSetting("音色模式",0x1000,5,listOf("常规","饱满","明亮")),
 DeviceSetting("低切",0x1012,4,listOf("关闭","开启")), DeviceSetting("自动增益",0x1012,5,listOf("关闭","自动防爆音","动态控制")),
 DeviceSetting("32-bit 内录",0x1012,0,listOf("关闭","开启")), DeviceSetting("内录立体声",0x1012,1,listOf("关闭","开启")),
 DeviceSetting("循环内录",0x1012,2,listOf("关闭","开启")), DeviceSetting("内录文件类型",0x1012,3,listOf("源文件","算法处理")),
 DeviceSetting("震动提示",0x1012,9,listOf("关闭","开启")), DeviceSetting("指示灯",0x1012,10,listOf("关闭","开启")), DeviceSetting("自动关机",0x1012,11,listOf("关闭","开启")))
private val pages=listOf(Page("设备",Icons.Outlined.Bluetooth,Color(0xffb7dfc1)),Page("妙记",Icons.Outlined.GraphicEq,Color(0xfff4b1dd)),Page("闪念",Icons.Outlined.Lightbulb,Color(0xffffc7c7)),Page("日历",Icons.Outlined.CalendarMonth,Color(0xffffc6a5)),Page("Agent",Icons.Outlined.AutoAwesome,Color(0xffbed5ff)))
private class MicUi(private val context:Context):MicManager.Listener {
 private val notifications=AppNotifications(context.applicationContext)
 private val dayPrefs=context.getSharedPreferences("all_day_v1",0)
 var allDay by mutableStateOf(dayPrefs.getBoolean("enabled",false));private set
 private val scheduleStore=RecordingScheduleStore(context)
 var recordingWindow by mutableStateOf(scheduleStore.load());private set
 var splitMinutes by mutableIntStateOf(scheduleStore.loadSplitMinutes());private set
 var automationRevision by mutableIntStateOf(0);private set
 private val scheduleHandler=android.os.Handler(android.os.Looper.getMainLooper())
 private var automationTarget:Boolean?=null;private var lastAutomationCommand=0L
 private val scheduleTick=object:Runnable{override fun run(){reconcileSchedule();scheduleHandler.postDelayed(this,15000)}}
 private val speechStore=SpeechStore(context.applicationContext)
 val processing=RecordingProcessingRuntime.get(context)
 var syncRevision by mutableIntStateOf(0)
 var remainingSeconds by mutableLongStateOf(-1L);var batteryPercent by mutableIntStateOf(-1); var wallpaperTransfer by mutableStateOf(false); var wallpaperProgress by mutableIntStateOf(0); var wallpaper by mutableStateOf<Bitmap?>(null); var deviceName by mutableStateOf(""); var deviceAddress by mutableStateOf(ScreenOrientation.previewAddress(context)); var firmware by mutableStateOf(""); var serial by mutableStateOf(""); var busy by mutableStateOf(false); var notice by mutableStateOf(""); var status by mutableStateOf("未连接"); var connected by mutableStateOf(false); var recording by mutableStateOf(false); var error by mutableStateOf(""); val devices=mutableStateMapOf<String,String>(); val recordings=mutableStateListOf<MicManager.Recording>(); var syncStatus by mutableStateOf("连接设备后读取录音列表"); var syncing by mutableStateOf(false); var settings by mutableStateOf<IntArray?>(null);val acceptedSettings=mutableStateMapOf<Int,Int>()
 val manager=MicManager(context.applicationContext,this)
 var recordingSession by mutableStateOf(RecordingSession());private set
 private fun configureSegments(){manager.setRecordingSplit(splitMinutes){
  val address=manager.currentAddress()
  dayPrefs.getString("stop_address","").orEmpty()!=address&&(!allDay||recordingWindow.active(java.time.ZonedDateTime.now()))
 }}
 init{configureSegments();scheduleHandler.post(scheduleTick)}
 override fun onState(status:String,connected:Boolean,recording:Boolean){
  if(!connected)acceptedSettings.clear()
  recordingSession=recordingSession.observe(manager.currentAddress(),connected,recording,android.os.SystemClock.elapsedRealtime())
  val justConnected=connected&&!this.connected;this.status=status;this.connected=connected;this.recording=recording
  if(automationTarget==recording)automationTarget=null
  if(connected)reconcileSchedule(justConnected)
  else{automationTarget=null;remainingSeconds=-1L;batteryPercent=-1;if(wallpaperTransfer){wallpaperTransfer=false;error="设备连接已断开，图案设置未完成"};deviceName="";firmware="";serial="";RecordingAlarms.update(context)}
 }
 fun updateAllDay(enabled:Boolean){
  if(enabled!=allDay)updateAutomation(RecordingAutomation(enabled,recordingWindow,splitMinutes))
  else if(!enabled&&recording){
   val address=manager.currentAddress()
   if(address.isNotEmpty())check(dayPrefs.edit().putString("stop_address",address).commit()){"录音控制状态保存失败"}
   requestAutomation(false,true)
  }
 }
 fun updateRecordingWindow(window:RecordingWindow){if(window!=recordingWindow)updateAutomation(RecordingAutomation(allDay,window,splitMinutes))}
 fun updateSplitMinutes(minutes:Int){if(minutes!=splitMinutes)updateAutomation(RecordingAutomation(allDay,recordingWindow,minutes))}
 fun updateAutomation(value:RecordingAutomation,fromUser:Boolean=true){
  val previous=allDay;val windowChanged=value.window!=recordingWindow
  scheduleStore.save(value.window);scheduleStore.saveSplitMinutes(value.splitMinutes)
  val edit=dayPrefs.edit().putBoolean("enabled",value.allDay)
  if(value.allDay)edit.remove("stop_address")
  else if(previous){val target=manager.currentAddress().ifEmpty{activityAddress()};if(target.isNotEmpty())edit.putString("stop_address",target)}
  check(edit.commit()){"录音配置保存失败"}
  recordingWindow=value.window;allDay=value.allDay;splitMinutes=value.splitMinutes;configureSegments();if(fromUser)automationRevision++
  reconcileSchedule(value.allDay&&(!previous||windowChanged),fromUser)
  if(previous&&!allDay&&!connected&&dayPrefs.getString("stop_address","").orEmpty().isNotEmpty())notice="设备尚未连接，将在下次连接时停止内录。"
 }
 fun reconcileSchedule(startUnrestricted:Boolean=false,userRequest:Boolean=false){
  RecordingAlarms.update(context)
  manager.checkRecordingSplit()
  if(!connected)return
  val pending=dayPrefs.getString("stop_address","").orEmpty()
  if(pending.isNotEmpty()&&pending==manager.currentAddress()){
   if(!recording)dayPrefs.edit().remove("stop_address").apply() else requestAutomation(false,userRequest)
   return
  }
  if(allDay){
   if(recordingWindow.enabled){val desired=recordingWindow.active(java.time.ZonedDateTime.now());if(desired!=recording)requestAutomation(desired,userRequest)}
   else if(startUnrestricted&&!recording)requestAutomation(true,userRequest)
  }
 }
 private fun requestAutomation(start:Boolean,userRequest:Boolean=false){
  val now=android.os.SystemClock.elapsedRealtime()
  if(!userRequest&&((start&&(busy||wallpaperTransfer))||(automationTarget==start&&now-lastAutomationCommand<30000)))return
  automationTarget=start;lastAutomationCommand=now;busy=true;manager.record(start)
 }
 fun close(){scheduleHandler.removeCallbacks(scheduleTick);manager.close()}
 private fun activityAddress():String=dayPrefs.getString("last_address","").orEmpty()
 override fun onDevice(address:String,name:String){devices[address]=name}
 override fun onPreviewDevice(address:String){
  if(address.isEmpty()||address==deviceAddress)return
  androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot{wallpaper=null;deviceAddress=address}
 }
 override fun onDeviceInfo(name:String,address:String,firmware:String,serial:String){onPreviewDevice(address);deviceName=name;if(address.isNotEmpty())dayPrefs.edit().putString("last_address",address).apply();this.firmware=firmware;this.serial=serial}
 override fun onError(message:String){error=message}
 override fun onSettings(values:IntArray){settings=values;acceptedSettings.keys.toList().forEach{index->if(values.getOrNull(index)==acceptedSettings[index])acceptedSettings.remove(index)}}
 override fun onSettingAccepted(attr:Int,index:Int,value:Int){acceptedSettings[if(attr==0x1000)index else 6+index]=value}
 override fun onMessage(message:String){notice=message}
 override fun onBusy(busy:Boolean){this.busy=busy}
 override fun onRecordings(recordings:List<MicManager.Recording>){this.recordings.clear();this.recordings.addAll(recordings);processing.reconcile(recordings)}
 override fun onRecordingSlicesChanged(){processing.resumeWaiting()}
 override fun onRecordingTransfer(recording:MicManager.Recording,status:String){processing.transfer(recording,status)}
 override fun onSyncStatus(status:String){syncStatus=status;syncing=status.startsWith("正在同步")}
 override fun onRecordingRemoved(recording:MicManager.Recording){processing.forget(recording.storageKey);recordings.removeAll{it.storageKey==recording.storageKey};runCatching{speechStore.remove(recording.storageKey)}}
 override fun onRecordingSynced(recording:MicManager.Recording){notifications.show("sync");if(recording.localPath!=null){speechStore.pending(recording.storageKey);processing.enqueue(recording);syncRevision++}}
 override fun onRemainingTime(seconds:Long){remainingSeconds=seconds}
 override fun onBattery(percent:Int){batteryPercent=percent}
 override fun onWallpaper(image:Bitmap?){wallpaper=image}
 override fun onWallpaperProgress(progress:Int){wallpaperProgress=progress}
 override fun onWallpaperResult(error:String){wallpaperTransfer=false;if(error.isEmpty())notice="图案已发送，请查看麦克风屏幕" else this.error=error}
}
private object MicRuntime {
 private var shared:MicUi?=null
 @Synchronized fun get(context:Context):MicUi=shared?:MicUi(context.applicationContext).also{shared=it}
 @Synchronized fun close(){shared?.close();shared=null}
}
class MicForegroundService:Service(){
 private var foregroundStarted=false
 override fun onBind(intent:Intent?):IBinder?=null
 override fun onCreate(){super.onCreate();getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("mic_background","设备后台运行",NotificationManager.IMPORTANCE_LOW).apply{description="显示拾光随记正在后台管理麦克风连接"})}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  val mic=MicRuntime.get(this)
  try{val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   val notification=NotificationCompat.Builder(this,"mic_background").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle("拾光随记运行中").setContentText("正在后台管理麦克风连接").setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setPriority(NotificationCompat.PRIORITY_LOW).build()
   if(Build.VERSION.SDK_INT>=29)startForeground(1003,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(1003,notification)
   foregroundStarted=true;mic.reconcileSchedule();mic.manager.checkRecordingSplit();mic.manager.connectSaved()
  }catch(e:Exception){mic.notice="无法保持后台运行，请检查蓝牙权限和系统设置。";stopSelf();return START_NOT_STICKY}
  return START_STICKY
 }
 override fun onDestroy(){if(foregroundStarted)MicRuntime.close();super.onDestroy()}
}
class MainActivity:ComponentActivity(){ private lateinit var mic:MicUi; private var resumeEpoch by mutableIntStateOf(0)
 override fun onCreate(savedInstanceState:Bundle?){setTheme(R.style.AppTheme);super.onCreate(savedInstanceState);WindowCompat.setDecorFitsSystemWindows(window,false);window.statusBarColor=android.graphics.Color.rgb(250,250,250);window.navigationBarColor=android.graphics.Color.rgb(250,250,250);if(Build.VERSION.SDK_INT>=30){window.decorView.windowInsetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)}else { @Suppress("DEPRECATION") window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR };mic=MicRuntime.get(this);setContent { ShiguangTheme { var launching by remember { mutableStateOf(true) };val guidePrefs=remember { getSharedPreferences("intro_v1",0) };var showGuide by remember { mutableStateOf(!guidePrefs.getBoolean("complete",false)) };LaunchedEffect(Unit){delay(650);launching=false};AnimatedContent(targetState=if(launching) 0 else if(showGuide) 1 else 2,transitionSpec={fadeIn(tween(280)) togetherWith fadeOut(tween(220))},label="启动画面"){stage->when(stage){0->BrandSplash();1->WelcomeGuide { guidePrefs.edit().putBoolean("complete",true).apply();showGuide=false };else->App(mic,resumeEpoch)} } } } }
 override fun onResume(){super.onResume();resumeEpoch++}
 override fun onDestroy(){super.onDestroy()}
}

@Composable private fun BrandSplash(){
 Box(Modifier.fillMaxSize().background(Color(0xfffafafa)).statusBarsPadding().navigationBarsPadding()){
  Column(Modifier.align(Alignment.Center).offset(y=(-22).dp),horizontalAlignment=Alignment.CenterHorizontally){
   Text("拾光",fontSize=48.sp,fontWeight=FontWeight.Bold,color=Color.Black,letterSpacing=5.sp)
   Spacer(Modifier.height(10.dp));Text("拾光随记",fontSize=13.sp,color=Color(0xff777777),letterSpacing=3.sp)
  }
  Text("Design by Brett天枢",modifier=Modifier.align(Alignment.BottomCenter).padding(bottom=30.dp),fontSize=10.sp,color=Color(0xffaaaaaa))
 }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable private fun WelcomeGuide(onFinish:()->Unit){
 val pager=rememberPagerState(pageCount={3});val scope=rememberCoroutineScope()
 val headlines=listOf("拾光\n随记","日程\n智能提醒","全天智记")
 val descriptions=listOf("把值得记住的时刻，留在这里","让每一件重要的小事，都有回应","记录你每天的精彩瞬间")
 Box(Modifier.fillMaxSize().background(Color(0xfffafafa)).statusBarsPadding().navigationBarsPadding()){
  Column(Modifier.fillMaxSize().padding(horizontal=30.dp)){
   Row(Modifier.fillMaxWidth().padding(top=18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
    Text("拾光",fontSize=20.sp,fontWeight=FontWeight.Bold,color=Color.Black,letterSpacing=2.sp)
    TextButton(onClick=onFinish){Text("跳过",fontSize=14.sp,color=Color(0xff888888))}
   }
   HorizontalPager(state=pager,modifier=Modifier.weight(1f).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){page->
    Column(Modifier.fillMaxWidth().padding(bottom=22.dp),verticalArrangement=Arrangement.Center){
     Text("0${page+1}  /  03",fontSize=12.sp,letterSpacing=2.sp,color=Color(0xff999999))
     Spacer(Modifier.height(30.dp))
     Text(headlines[page],fontSize=if(page==2)44.sp else 48.sp,fontWeight=FontWeight.Bold,color=Color(0xff171717),lineHeight=62.sp,letterSpacing=1.sp)
     Spacer(Modifier.height(18.dp));Text(descriptions[page],fontSize=15.sp,color=Color(0xff888888),lineHeight=24.sp)
     Spacer(Modifier.height(48.dp))
     when(page){
      0->Column(Modifier.fillMaxWidth().height(165.dp).background(Color(0xfff0f0f0),RoundedCornerShape(22.dp)).padding(23.dp),verticalArrangement=Arrangement.SpaceBetween){Text("每一个此刻",color=Color(0xff999999),fontSize=13.sp);Text("都值得被记住。",color=Color(0xff303030),fontSize=22.sp,fontWeight=FontWeight.Medium)}
      1->Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(22.dp)).padding(22.dp)){Text("今天",fontSize=15.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(18.dp));Text("时间留给重要的事",fontSize=14.sp,color=Color(0xff999999));HorizontalDivider(Modifier.padding(vertical=16.dp),color=Color(0xffeeeeee));Text("让日程有序发生",fontSize=14.sp,color=Color(0xff999999))}
      else->Box(Modifier.fillMaxWidth().height(165.dp).background(Color(0xfff0f0f0),RoundedCornerShape(22.dp)),contentAlignment=Alignment.Center){Text("24 / 7",fontSize=48.sp,fontWeight=FontWeight.Light,letterSpacing=3.sp,color=Color(0xffb0b0b0))}
     }
    }
   }
   Row(Modifier.fillMaxWidth().padding(bottom=24.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){repeat(3){i->Box(Modifier.padding(horizontal=3.dp).size(if(pager.currentPage==i)8.dp else 6.dp).background(if(pager.currentPage==i)Color.Black else Color(0xffd5d5d5),CircleShape))}}
   Button(onClick={if(pager.currentPage==2)onFinish() else scope.launch{pager.animateScrollToPage(pager.currentPage+1)}},modifier=Modifier.fillMaxWidth().height(54.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=Color.Black)){Text(if(pager.currentPage==2)"开始使用" else "下一步",color=Color.White,fontSize=16.sp)}
   Spacer(Modifier.height(26.dp))
  }
 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun App(mic:MicUi,resumeEpoch:Int){
 val context=LocalContext.current
 val serviceStore=remember{ServiceSettingsStore(context.applicationContext)}
 var services by remember{mutableStateOf(serviceStore.load())}
 val account=remember(services.backendUrl){AccountClient(context.applicationContext,services.backendUrl)}
 val recordingCloudStatus=recordingCloudSync(account,RecordingAutomation(mic.allDay,mic.recordingWindow,mic.splitMinutes),mic.automationRevision,resumeEpoch){mic.updateAutomation(it,false)}
 LaunchedEffect(account,account.user?.id,resumeEpoch){if(account.user!=null)withContext(Dispatchers.IO){runCatching{account.reload()}}}
 var cloudAction by remember{mutableStateOf<Boolean?>(null)}
 val lightHaptic=rememberLightHaptic()
 val appNotifications=remember { AppNotifications(context.applicationContext) }; var notifyMaster by remember { mutableStateOf(appNotifications.enabled("master")) }; var notifySync by remember { mutableStateOf(appNotifications.enabled("sync")) }; var notifyAnalysis by remember { mutableStateOf(appNotifications.enabled("analysis")) }
 val prefs=remember { context.getSharedPreferences("quick_notes",0) }
 val notes=remember { mutableStateListOf<String>().apply { val raw=prefs.getString("items","[]")?:"[]"; runCatching { val data=JSONArray(raw); for(i in 0 until data.length()) add(data.getString(i)) } } }
 val noteTimes=remember { mutableStateListOf<Long>().apply { val raw=prefs.getString("times","[]")?:"[]";val times=runCatching{JSONArray(raw)}.getOrDefault(JSONArray());for(i in notes.indices)add(times.optLong(i,0L)) } }
 fun persistNotes(){prefs.edit().putString("items",JSONArray(notes.toList()).toString()).putString("times",JSONArray(noteTimes.toList()).toString()).apply()}
 var noteFeedbackVersion by remember { mutableIntStateOf(0) }; var showNoteFeedback by remember { mutableStateOf(false) }; var pendingNoteEntrance by remember { mutableStateOf(false) }
 LaunchedEffect(noteFeedbackVersion){if(noteFeedbackVersion>0){showNoteFeedback=true;delay(1800);showNoteFeedback=false}}
 var page by remember { mutableIntStateOf(0) }; var input by remember { mutableStateOf("") }; var detail by remember { mutableStateOf("") }; var message by remember { mutableStateOf("") }; var pair by remember { mutableStateOf(false) }; var drawerOpen by remember { mutableStateOf(false) }; var selectedNoteIndex by remember { mutableStateOf<Int?>(null) }; var deleteNoteIndex by remember { mutableStateOf<Int?>(null) }; var deleteRecording by remember { mutableStateOf<MicManager.Recording?>(null) }; var deleteCalendar by remember { mutableStateOf<CalendarEntry?>(null) }; var deleteAgent by remember { mutableStateOf<AgentConfig?>(null) }; var selectedSetting by remember { mutableStateOf<DeviceSetting?>(null) }
 var personalBack by remember { mutableStateOf("") }
 val feedbackDraft=remember { FeedbackDraft() }
 val chatAuth=remember { ChatGptAuth(context.applicationContext) };var authRevision by remember { mutableIntStateOf(0) };var authBusy by remember { mutableStateOf(false) }; val agentStore=remember { AgentStore(context) }; val initialAgentData=remember { runCatching { agentStore.load() } }; var agentData by remember { mutableStateOf(initialAgentData.getOrNull()?:AgentData(null,emptyList())) }; var agentDraft by remember { mutableStateOf<AgentEditorDraft?>(null) };var agentChoice by remember { mutableStateOf("") };var agentEditorError by remember { mutableStateOf("") }
 DisposableEffect(chatAuth){onDispose{chatAuth.cancel()}}
 val typeLabels=mapOf("codex" to "官方 Codex","glm" to "GLM","minimax" to "MiniMax","deepseek" to "DeepSeek","custom" to "自定义")
 fun persistAgent(data:AgentData):Boolean{if(initialAgentData.isFailure){message="无法读取已保存的 Agent 配置，未更改数据";return false};return runCatching{agentStore.save(data)}.fold(onSuccess={agentData=data;true},onFailure={message="保存配置失败";false})}
 fun openAgent(a:AgentConfig?){agentDraft=AgentEditorDraft(a);agentChoice="";agentEditorError="";detail=if(a==null)"新增配置" else "编辑配置"}
 val scope=rememberCoroutineScope();var backupMode by remember { mutableStateOf("") };var backupPassword by remember { mutableStateOf("") };var pendingPassword by remember { mutableStateOf<CharArray?>(null) };var importUri by remember { mutableStateOf<Uri?>(null) };var importCandidate by remember { mutableStateOf<AgentData?>(null) };var busy by remember { mutableStateOf(false) }
 var audioFilter by remember { mutableIntStateOf(0) };var autoExtract by remember { mutableStateOf(mic.manager.isAutoSyncEnabled()) }; var recordingSearchOpen by remember { mutableStateOf(false) }; var recordingQuery by remember { mutableStateOf("") }; var mergeMode by remember { mutableStateOf(false) }; val mergeSelected=remember { mutableStateListOf<String>() }
 LaunchedEffect(detail){if(detail!="妙记"){recordingSearchOpen=false;recordingQuery="";mergeMode=false;mergeSelected.clear()}}
 val speechStore=remember { SpeechStore(context) }
 val processingStates by mic.processing.states.collectAsState()
 val processingRevision by mic.processing.revision.collectAsState()
 var transcriptRevision by remember { mutableIntStateOf(0) }

 var selectedRecording by remember { mutableStateOf<MicManager.Recording?>(null) };var openRecordingSummary by remember { mutableStateOf(false) };var pendingRecording by remember { mutableStateOf<MicManager.Recording?>(null) };var player by remember { mutableStateOf<MediaPlayer?>(null) };var playingPath by remember { mutableStateOf<String?>(null) }
 DisposableEffect(Unit){onDispose{player?.release();player=null}}
 val recordingExport=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/ogg")){uri->val recording=pendingRecording;pendingRecording=null;if(uri!=null&&recording?.localPath!=null){scope.launch{val result=withContext(Dispatchers.IO){runCatching{val source=java.io.File(recording.localPath);context.contentResolver.openOutputStream(uri)?.use{out->source.inputStream().use{input->input.copyTo(out)}}?:error("无法写入文件")}};message=if(result.isSuccess)"录音已导出" else "录音导出失败"}}}
 fun openRecording(recording:MicManager.Recording){if(recording.localPath==null)mic.manager.syncRecording(recording) else {openRecordingSummary=false;selectedRecording=recording}}

 fun togglePlayback(recording:MicManager.Recording){val path=RecordingAudio.resolved(context,recording,speechStore.read(recording.storageKey)).localPath?:return;if(playingPath==path){player?.release();player=null;playingPath=null;return};player?.release();player=null;playingPath=null;runCatching{val next=MediaPlayer();player=next;next.setDataSource(path);next.setOnPreparedListener{it.start();playingPath=path};next.setOnCompletionListener{it.release();player=null;playingPath=null};next.setOnErrorListener{mp,_,_->mp.release();player=null;playingPath=null;message="录音播放失败";true};next.prepareAsync()}.onFailure{player?.release();player=null;playingPath=null;message="录音播放失败"}}
 var selectedImage by remember { mutableStateOf<Bitmap?>(null) };var naturalImage by remember { mutableStateOf<Bitmap?>(null) };var vividImage by remember { mutableStateOf<Bitmap?>(null) };var naturalMode by remember { mutableStateOf(true) };var imageConfirm by remember { mutableStateOf(false) };var patternChooser by remember{mutableStateOf(false)}
 var cropSource by remember{mutableStateOf<Bitmap?>(null)};var cropBusy by remember{mutableStateOf(false)};var cropError by remember{mutableStateOf("")}
 DisposableEffect(cropSource){val image=cropSource;onDispose{image?.recycle()}}
 val imagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null){scope.launch{
  val result=withContext(Dispatchers.IO){runCatching{ImageCrop.load(context,uri)}}
  result.onSuccess{cropError="";cropSource=it}.onFailure{message="图片读取失败"}
 }}}
 val exportLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri-> val password=pendingPassword;pendingPassword=null;if(uri!=null&&password!=null){val snapshot=agentData;busy=true;scope.launch { val result=withContext(Dispatchers.IO){runCatching { val bytes=agentStore.exportBackup(snapshot,password);context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:error("无法写入文件") }.also{password.fill('\u0000')} };busy=false;message=if(result.isSuccess) "配置备份已导出" else "导出失败" }} else password?.fill('\u0000') }
 val importLauncher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null){importUri=uri;backupPassword="";backupMode="import"}}
 val recordingTitles=remember(transcriptRevision,mic.recordings.toList()){mic.recordings.associate{it.storageKey to recordingTitle(it,speechStore)}}
 val completedRecordings=remember(transcriptRevision,mic.recordings.toList()){mic.recordings.filter{RecordingLibrary.ready(it.localPath!=null,speechStore.read(it.storageKey))}}
 var analysisContent by remember { mutableStateOf<String?>(null) };var analysisConfig by remember { mutableStateOf<AgentConfig?>(null) };var analyzing by remember { mutableStateOf(false) };val acceptedProposals=remember { mutableStateListOf<String>() }
 fun prepareAnalysis(text:String,recordingKey:String?=null){
  if(recordingKey!=null){mic.recordings.firstOrNull{it.storageKey==recordingKey}?.let{mic.processing.enqueue(it,summaryOnly=true,reanalyze=true)};return}
  if(analyzing||analysisContent!=null){message="正在总结，请稍候";return}
  val content=text
  if(content.isBlank()){message="没有可总结的原文";return}
  val config=agentData.configs.firstOrNull{it.id==agentData.selected};if(config==null){message="请先选择 Agent 配置";return};if(config.type=="claude"){message="Claude 账号授权不可用，请使用自定义 API 配置";return};if(config.type=="codex"&&!chatAuth.isConnected(config.id)){message="请先登录授权 ChatGPT";return};if(config.type!="codex"&&config.model.isBlank()){message="请先在 Agent 配置中填写模型名称";return};analysisConfig=config;analysisContent=content}
 var calendarDate by remember { mutableStateOf(java.time.LocalDate.now()) };var calendarMonth by remember { mutableStateOf(java.time.YearMonth.now()) }
 val calendarStore=remember { CalendarStore(context) }; val calendarEntries=remember { mutableStateListOf<CalendarEntry>().apply { addAll(calendarStore.list()) } }; var todoTab by remember { mutableStateOf(false) };var guessTab by remember { mutableStateOf(false) };val suggestionStore=remember { SuggestionStore(context) };val suggestions=remember { mutableStateListOf<Suggestion>().apply{addAll(suggestionStore.list())} };var selectedSuggestion by remember { mutableStateOf<Suggestion?>(null) }; var editCalendar by remember { mutableStateOf(false) }; var editId by remember { mutableStateOf<String?>(null) }; var editTitle by remember { mutableStateOf("") }; var editTime by remember { mutableLongStateOf(System.currentTimeMillis()) }; var editDone by remember { mutableStateOf(false) };var editIsTodo by remember { mutableStateOf(false) }
 fun reloadCalendar(){calendarEntries.clear();calendarEntries.addAll(calendarStore.list())}
 LaunchedEffect(drawerOpen,resumeEpoch){if(drawerOpen)reloadCalendar()}
 fun reloadSuggestions(){suggestions.clear();suggestions.addAll(suggestionStore.list())}
 val dailyScreenPrefs=remember{context.getSharedPreferences("daily_screen_v1",0)}
 val orientationPrefs=remember{context.getSharedPreferences("screen_orientation_v1",0)}
 var screenReversed by remember(mic.deviceAddress){mutableStateOf(orientationPrefs.getBoolean(mic.deviceAddress,false))}
 var transferReversed by remember{mutableStateOf(false)}
 val screenContentPrefs=remember{context.getSharedPreferences("screen_content_v1",0)}
 var screenContent by remember(mic.deviceAddress){mutableStateOf(screenContentPrefs.getString(mic.deviceAddress,"todo")?:"todo")}
 var screenDate by remember{mutableStateOf(java.time.LocalDate.now())}
 var dailySending by remember{mutableStateOf(false)}
 var dailyAttempt by remember{mutableStateOf("")}
 LaunchedEffect(mic.connected){dailyAttempt="";if(!mic.connected)dailySending=false;while(mic.connected){screenDate=java.time.LocalDate.now();delay(60_000)}}
 val dailyTodoCount=calendarEntries.count{it.isTodo&&!it.done}
 val dailyMeetingCount=remember(transcriptRevision,mic.recordings.toList()){mic.recordings.count{speechStore.read(it.storageKey)?.let{json->RecordingLibrary.ready(it.localPath!=null,json)&&json.optBoolean("analysis_unread",false)}==true}}
 val dailyUser=account.user?.username?:"未登录"
 val dailyBaseSignature="${DailyScreen.VERSION}|$screenDate|$dailyUser|$dailyTodoCount|$dailyMeetingCount"
 val dailySignature="$dailyBaseSignature|${if(screenReversed)"reverse" else "normal"}"
 LaunchedEffect(mic.connected,mic.deviceAddress,mic.syncing,mic.wallpaperTransfer,dailySending,dailySignature,screenContent){
  if(screenContent=="todo"&&mic.connected&&mic.deviceAddress.isNotEmpty()&&!mic.syncing&&!mic.wallpaperTransfer&&!dailySending){
   val address=mic.deviceAddress
   if(dailyScreenPrefs.getString(address,"")!=dailySignature&&dailyAttempt!=dailySignature){
    delay(2000)
    dailyAttempt=dailySignature;dailySending=true
    val image=ScreenOrientation.apply(DailyScreen.render(context,dailyUser,screenDate,dailyTodoCount,dailyMeetingCount,screenReversed),screenReversed)
    mic.manager.sendImage(image){success->if(success)dailyScreenPrefs.edit().putString(address,dailySignature).apply();dailySending=false}
   }
  }
 }
 fun sendPattern(image:Bitmap,content:String){
  if(!mic.connected||mic.deviceAddress.isEmpty()){message="请先连接设备";return}
  if(mic.wallpaperTransfer||dailySending||mic.syncing){message="设备正在传输，请稍后再试";return}
  val address=mic.deviceAddress;val signature=dailySignature
  val outgoing=ScreenOrientation.apply(image,screenReversed)
  selectedImage=outgoing;transferReversed=screenReversed;mic.wallpaperProgress=0;mic.wallpaperTransfer=true
  mic.manager.sendImage(outgoing){success->
   if(success){screenContentPrefs.edit().putString(address,content).apply();screenContent=content;if(content=="todo")dailyScreenPrefs.edit().putString(address,signature).apply()}
   mic.onWallpaperResult(if(success)"" else "图案发送失败，请重试")
  }
 }

 LaunchedEffect(processingRevision){transcriptRevision++;reloadSuggestions();runCatching{agentStore.load()}.onSuccess{agentData=it}}

 fun newEntry(entry:CalendarEntry?,at:Long?=null){editIsTodo=entry?.isTodo?:todoTab;editId=entry?.id;editTitle=entry?.title?:"";editTime=entry?.startMillis?.takeIf{it>0}?:at?:System.currentTimeMillis();editDone=entry?.done?:false;editCalendar=true}
 val calendarContent:@Composable (Boolean,Modifier)->Unit = {compact,modifier->
  CalendarOverview(entries=calendarEntries.toList(),suggestions=suggestions.toList(),month=calendarMonth,selected=calendarDate,
   tab=if(guessTab)2 else if(todoTab)1 else 0,onTab={todoTab=it==1;guessTab=it==2},
   onMonth={month->calendarMonth=month;calendarDate=ScheduleDates.moveSelection(calendarDate,month)},onSelect={calendarDate=it},
   onEdit={newEntry(it)},onDelete={deleteCalendar=it},
   onDone={entry,done->calendarStore.save(entry.id,entry.title,entry.startMillis,true,done);reloadCalendar()},
   onSuggestion={item->if(item.hasTime||item.time!=null){selectedSuggestion=item;todoTab=true;editIsTodo=true;editId=null;editTitle=item.title;editTime=item.time?:System.currentTimeMillis();editDone=false;editCalendar=true}else{calendarStore.save(null,item.title,0L,true);suggestionStore.remove(item.id);reloadCalendar();reloadSuggestions()}},
   onAddTodo={todoTab=true;newEntry(null)},compact=compact,onExpand={detail=if(compact)"日历" else ""},modifier=modifier)
 }

 val voiceCapture=remember { VoiceCapture(context.applicationContext) };var voiceCapturing by remember { mutableStateOf(false) };var voiceCancel by remember { mutableStateOf(false) };var voiceUploading by remember { mutableStateOf(false) };var retryVoice by remember { mutableStateOf<VoiceCapture.Captured?>(null) }
 val voiceLevels=remember { mutableStateListOf<Float>().apply{repeat(17){add(.08f)}} };LaunchedEffect(voiceCapturing){if(voiceCapturing){while(voiceCapturing){voiceLevels.removeAt(0);voiceLevels.add(voiceCapture.level);delay(90)}}else{voiceLevels.clear();repeat(17){voiceLevels.add(.08f)}}}
 DisposableEffect(Unit){onDispose{voiceCapture.cancel()}}
 fun submitVoice(captured:VoiceCapture.Captured){voiceUploading=true;scope.launch{val result=withContext(Dispatchers.IO){runCatching{val original=captured.file.readBytes();val trimmed=PcmSilenceTrimmer.trim(original);if(trimmed.isEmpty())error("没有检测到声音，请重试");val output=java.io.File.createTempFile("voice_trim_",".pcm",context.cacheDir);try{output.writeBytes(trimmed);val item=MicManager.Recording("voice-note",trimmed.size.toLong()*1000/32000,System.currentTimeMillis(),output.absolutePath,"");VolcSpeech.transcribe(context,account,item,"pcm") {}}finally{output.delete()}}};voiceUploading=false;result.onSuccess{json->val text=json.optJSONObject("result")?.optString("text")?.trim().orEmpty();if(text.isNotEmpty()){notes.add(0,text);noteTimes.add(0,System.currentTimeMillis());persistNotes();captured.file.delete();retryVoice=null;page=2;detail="";pendingNoteEntrance=true;noteFeedbackVersion++}else{captured.file.delete();retryVoice=null;message="未识别到语音，请重新录制"}}.onFailure{retryVoice=captured;message="语音识别失败："+(it.message?:"请重试")}}}
 val voicePermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->message=if(granted)"麦克风已授权，请再次长按说话" else "需要麦克风权限才能录制闪念"}
 fun beginVoice():Boolean{if(voiceUploading){message="语音识别进行中，请稍候";return false};if(retryVoice!=null){message="请先处理上一次未完成的语音";return false};if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){voicePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);return false};return runCatching{voiceCapture.start();voiceCapturing=true;voiceCancel=false;true}.getOrElse{message=it.message?:"无法开始录音";false}}
 fun finishVoice(cancel:Boolean){if(!voiceCapturing)return;voiceCapturing=false;voiceCancel=false;if(cancel){voiceCapture.cancel();return};runCatching{voiceCapture.stop()}.onSuccess{submitVoice(it)}.onFailure{message=it.message?:"录音失败"}}
 val focusRequester=remember { FocusRequester() };var inputFocused by remember { mutableStateOf(false) };val keyboard=LocalSoftwareKeyboardController.current
 fun focusInput(){focusRequester.requestFocus();keyboard?.show()}
 var permissionRevision by remember { mutableIntStateOf(0) };val permissionItems=remember { requiredPermissions() };fun missingPermission(item:PermissionItem):Boolean=item.permissions.any{context.checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
 val startupPromptPrefs=remember { context.getSharedPreferences("startup_prompts_v1",0) }
 val startupItems=remember { permissionItems.filter { missingPermission(it) } + if(startupPromptPrefs.getBoolean("keep_alive_shown",false)) emptyList() else listOf(PermissionItem("应用保活","检查电池优化和自启动设置，帮助应用在后台保持运行",keepAlive=true)) };var startupIndex by remember { mutableIntStateOf(0) };var showStartup by remember { mutableStateOf(startupItems.isNotEmpty()) };var startupRequest by remember { mutableStateOf(false) }
 LaunchedEffect(showStartup,startupIndex){if(showStartup&&startupItems.getOrNull(startupIndex)?.keepAlive==true)startupPromptPrefs.edit().putBoolean("keep_alive_shown",true).apply()}
 val startupLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ permissionRevision++;if(startupRequest){startupRequest=false;startupIndex++;if(startupIndex>=startupItems.size)showStartup=false} }
 val permissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ result -> permissionRevision++;if(result.values.all{it}){mic.devices.clear();pair=true;mic.manager.scan()}else message="需要蓝牙和附近设备权限才能搜索麦克风" }
 LaunchedEffect(permissionRevision,resumeEpoch){mic.reconcileSchedule();RecordingAlarms.update(context,true);val required=if(Build.VERSION.SDK_INT>=31) listOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT) else listOf(Manifest.permission.ACCESS_FINE_LOCATION);if(required.all{context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}){runCatching{ContextCompat.startForegroundService(context,Intent(context,MicForegroundService::class.java))}.onFailure{mic.notice="无法启动后台连接服务，请检查系统设置。"};mic.manager.connectSaved()}}
 fun startPair(){ val permissions=if(Build.VERSION.SDK_INT>=31) arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION); if(permissions.all{context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}){mic.devices.clear();pair=true;mic.manager.scan()} else permissionLauncher.launch(permissions) }
 fun saveNote(){ val value=input.trim(); if(value.isNotEmpty()){ notes.add(0,value);noteTimes.add(0,System.currentTimeMillis());persistNotes();input="";page=2;detail="";pendingNoteEntrance=true;noteFeedbackVersion++ } }
 fun goBack(){if(detail in listOf("编辑配置","新增配置")&&agentChoice.isNotEmpty()){agentChoice="";return};detail=when(detail){"音频"->"妙记";"反馈模块","我的反馈"->"反馈";"录音时间段","录音切割"->"设备设置";"登录 / 注册"->"个人中心";"个人中心"->personalBack;"通知","配置备份","权限管理","应用保活","设备信息","服务配置"->"设置";else->""}}
 BackHandler(enabled=detail.isNotEmpty()){goBack()}
 BackHandler(enabled=drawerOpen){drawerOpen=false}
 BackHandler(enabled=showStartup&&startupIndex<startupItems.size){startupIndex++;if(startupIndex>=startupItems.size)showStartup=false}
 Box(Modifier.fillMaxSize()) {
 Column(Modifier.fillMaxSize().background(Background).statusBarsPadding().navigationBarsPadding()) {
  Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal=18.dp)) {
   IconButton(onClick={if(detail=="妙记"&&mergeMode){mergeMode=false;mergeSelected.clear()}else if(detail.isNotEmpty()) goBack() else drawerOpen=true},modifier=Modifier.align(Alignment.CenterStart)){Icon(if(detail.isNotEmpty()) Icons.Outlined.ArrowBack else Icons.Outlined.Menu,contentDescription="返回或菜单",tint=Ink)}
   Text(if(detail in listOf("编辑配置","新增配置")&&agentChoice.isNotEmpty())agentChoice else if(detail=="反馈")"问题反馈" else if(detail.isEmpty()) "拾光随记" else if(detail=="妙记"&&mergeMode) "选择录音" else detail,modifier=Modifier.align(Alignment.Center),fontSize=22.sp,fontWeight=FontWeight.SemiBold,color=Ink)
   if(detail=="妙记") Row(Modifier.align(Alignment.CenterEnd),verticalAlignment=Alignment.CenterVertically){
    IconButton(onClick={mergeMode=!mergeMode;mergeSelected.clear()}){if(mergeMode)Icon(Icons.Outlined.Close,contentDescription="取消合并",tint=Ink) else MergeSummaryIcon()}
    IconButton(onClick={recordingSearchOpen=!recordingSearchOpen;if(!recordingSearchOpen)recordingQuery=""}){Icon(Icons.Outlined.Search,contentDescription="搜索录音",tint=Ink)}
   } else if(detail=="反馈") TextButton(onClick={detail="我的反馈"},modifier=Modifier.align(Alignment.CenterEnd)){Text("我的反馈",fontSize=14.sp,color=Ink)} else if(detail.isEmpty()||detail=="设备设置") IconButton(onClick={if(detail=="设备设置"){mic.manager.forgetAndDisconnect();detail=""}else detail="设置"},modifier=Modifier.align(Alignment.CenterEnd)){Icon(if(detail=="设备设置") Icons.Outlined.LinkOff else Icons.Outlined.Tune,contentDescription=if(detail=="设备设置")"断开连接" else "设置",tint=Ink)}
  }
  AnimatedContent(targetState=detail.isNotEmpty(),modifier=Modifier.weight(1f),transitionSpec={ (fadeIn(tween(220)) + slideInHorizontally(tween(240)){if(targetState) it/5 else -it/5}) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(200)){if(targetState) -it/5 else it/5}) },label="主页面和内页切换"){isDetail->
  Column(Modifier.fillMaxSize()) {
  if(isDetail){
   Column(Modifier.weight(1f).fillMaxWidth().padding(22.dp).verticalScroll(rememberScrollState())) {
    AnimatedContent(targetState=detail,transitionSpec={val forward=detailDepth(targetState)>detailDepth(initialState);(fadeIn(tween(220))+slideInHorizontally(tween(240)){if(forward) it/5 else -it/5}) togetherWith (fadeOut(tween(180))+slideOutHorizontally(tween(200)){if(forward) -it/5 else it/5})},label="内页导航"){activeDetail->
    Column(Modifier.fillMaxWidth()) { when(activeDetail){
     "登录 / 注册" -> if(services.backendUrl.isNotEmpty()) AccountPage(account=account,onSuccess={detail="个人中心"}) else {
      Text("登录或注册前，请先填写后端地址。",color=Muted)
      TextButton(onClick={detail="服务配置"}){Text("打开服务配置")}
     }
     "个人中心" -> PersonalCenterPage(account=account,onLogin={detail="登录 / 注册"},onCloud={if(!busy)cloudAction=it})
     "反馈" -> FeedbackPage(feedbackDraft,onModule={detail="反馈模块"})
     "反馈模块" -> AgentChoiceList(feedbackModules.associateWith{it},feedbackDraft.module){feedbackDraft.module=it;detail="反馈"}
     "我的反馈" -> FeedbackHistoryPage()
     "编辑配置","新增配置" -> agentDraft?.let{draft->
      if(agentChoice.isNotEmpty())AgentChoiceList(options=if(agentChoice=="配置类型")typeLabels else agentProtocols,selected=if(agentChoice=="配置类型")draft.type else draft.protocol,onSelect={value->if(agentChoice=="配置类型")draft.type=value else draft.protocol=value;agentChoice="";agentEditorError=""})
      else AgentEditorContent(draft=draft,typeLabels=typeLabels,selected=draft.id!=null&&agentData.selected==draft.id,connected=remember(draft.id,authRevision){draft.id?.let{chatAuth.isConnected(it)}==true},authBusy=authBusy,error=agentEditorError,onChoose={agentChoice=it},onAuth={
       draft.id?.let{id->if(authBusy){chatAuth.cancel()}else if(chatAuth.isConnected(id)){authBusy=true;scope.launch{val result=runCatching{chatAuth.disconnect(id)};authBusy=false;authRevision++;result.onSuccess{message=if(it)"已断开 ChatGPT 授权" else "本机授权已清除，远端撤销未确认，可在 ChatGPT 设置中断开此应用"}.onFailure{message="断开失败，请重试"}}}else{authBusy=true;scope.launch{val result=runCatching{chatAuth.signIn(id)};authBusy=false;authRevision++;result.onSuccess{message=it}.onFailure{message="授权未完成："+(it.message?:"请重试")}}}}
      },onSave={
       runCatching{draft.toConfig()}.onSuccess{cfg->val list=if(draft.id==null)agentData.configs+cfg else agentData.configs.map{if(it.id==cfg.id)cfg else it};if(persistAgent(AgentData(agentData.selected?:cfg.id,list))){detail="";agentDraft=null}}.onFailure{agentEditorError=it.message?:"请检查配置内容"}
      },onDelete={draft.original?.let{deleteAgent=it}},accountLabel=remember(draft.id,authRevision){draft.id?.let{chatAuth.accountLabel(it)}.orEmpty()})
     }
     "日历" -> calendarContent(false,Modifier.fillMaxWidth())
     "闪念" -> if(notes.isEmpty()) Text("还没有闪念",color=Muted) else notes.forEachIndexed{ index,note -> key(index,note){SwipeNote(note,noteTimes.getOrElse(index){0L},onClick={selectedNoteIndex=index},onDelete={deleteNoteIndex=index})} }
     "妙记" -> {
      Row(Modifier.fillMaxWidth().padding(top=3.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically){
       Column(Modifier.weight(1f)){
        Text("自动提取会议",fontSize=19.sp,color=Ink)
        Text("开启后自动同步新录音，并进行识别和会议内容分析。",fontSize=13.sp,color=Muted,lineHeight=19.sp,modifier=Modifier.padding(top=8.dp))
       }
       Spacer(Modifier.width(12.dp))
       Switch(checked=autoExtract,onCheckedChange={enabled->autoExtract=enabled;mic.manager.setAutoSyncEnabled(enabled)},colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xff53c677),uncheckedThumbColor=Color.White,uncheckedTrackColor=Color(0xffefefee),uncheckedBorderColor=Color.Transparent))
      }
      if(recordingSearchOpen) OutlinedTextField(value=recordingQuery,onValueChange={recordingQuery=it},singleLine=true,label={Text("搜索录音")},leadingIcon={Icon(Icons.Outlined.Search,contentDescription=null)},modifier=Modifier.fillMaxWidth().padding(top=12.dp,bottom=8.dp),shape=RoundedCornerShape(16.dp))
      if(mergeMode) Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("已选 ${mergeSelected.size} 条",fontSize=13.sp,color=Muted);TextButton(enabled=mergeSelected.size>=2,onClick={message="语音转文字暂未接入，暂不能合并总结"}){Text("合并总结")}}
      val filtered=completedRecordings.filter{(recordingTitles[it.storageKey]?:recordingTitle(it,speechStore)).contains(recordingQuery.trim(),ignoreCase=true)||recordingDate(it).contains(recordingQuery.trim(),ignoreCase=true)}
      if(filtered.isEmpty()) Text(if(recordingQuery.isNotBlank())"没有找到妙记" else "还没有生成妙记，音频处理进度可在右下角查看",fontSize=14.sp,color=Muted,modifier=Modifier.fillMaxWidth().padding(top=42.dp),textAlign=TextAlign.Center)
      else filtered.groupBy{recordingMonth(it)}.forEach{(month,items)->
       Text(month,fontSize=18.sp,color=Muted,fontWeight=FontWeight.Medium,modifier=Modifier.padding(top=24.dp,bottom=14.dp))
       items.forEach{r->key(r.storageKey){
        SwipeDelete(onDelete={if(mic.syncing)message="录音同步中，请稍后删除" else deleteRecording=r}){
         RecordingListCard(r,title=recordingTitles[r.storageKey]?:recordingTitle(r,speechStore),selected=r.storageKey in mergeSelected,selecting=mergeMode,onClick={if(mergeMode){if(r.storageKey in mergeSelected)mergeSelected.remove(r.storageKey) else mergeSelected.add(r.storageKey)}else {openRecordingSummary=true;selectedRecording=r}})
        }
       }}
      }
      Spacer(Modifier.height(88.dp))
     }
     "音频" -> {
      Text("同步、识别和总结会在后台继续",fontSize=13.sp,color=Muted,modifier=Modifier.padding(bottom=18.dp))
      Row(Modifier.fillMaxWidth().background(Color(0xffeceeec),RoundedCornerShape(30.dp)).padding(4.dp)){
       listOf("全部","待同步","已同步").forEachIndexed{index,label->
        Box(Modifier.weight(1f).background(if(audioFilter==index)Color.White else Color.Transparent,RoundedCornerShape(28.dp)).flatTab(audioFilter==index){audioFilter=index}.padding(vertical=10.dp),contentAlignment=Alignment.Center){Text(label,fontSize=14.sp,color=if(audioFilter==index)Ink else Muted)}
       }
      }
      val audioItems=mic.recordings.filter{RecordingLibrary.matchesAudioFilter(it.localPath!=null,audioFilter)}
      if(audioItems.isEmpty())Text(if(audioFilter==1)"没有待同步音频" else if(audioFilter==2)"还没有已同步音频" else "连接麦克风后读取音频列表",color=Muted,fontSize=14.sp,modifier=Modifier.fillMaxWidth().padding(top=42.dp),textAlign=TextAlign.Center)
      audioItems.groupBy{recordingMonth(it)}.forEach{(month,items)->
       Text(month,fontSize=18.sp,color=Muted,fontWeight=FontWeight.Medium,modifier=Modifier.padding(top=24.dp,bottom=14.dp))
       items.forEach{r->key(r.storageKey){SwipeDelete(onDelete={if(mic.syncing)message="音频同步中，请稍后删除" else deleteRecording=r}){
        RecordingListCard(r,title=r.id.substringAfterLast('/').removeSuffix(".ogg"),selected=false,selecting=false,audio=true,syncing=mic.syncing,work=processingStates[r.storageKey]?:RecordingWorkState(if(r.localPath==null)"unsynced" else "synced",if(r.localPath==null)"待同步" else "已同步"),onRetry={mic.processing.retry(r)},onClick={openRecording(r)},onSync={mic.manager.syncRecording(r)})
       }}}
      }
     }
     "设置" -> {
      SettingsSectionLabel("账号")
      SettingsGroup { SettingsMenuItem(Icons.Outlined.PersonOutline,"个人资料","性别、生日和地区"){personalBack="设置";detail="个人中心"} }
      Spacer(Modifier.height(24.dp)); SettingsSectionLabel("服务")
      SettingsGroup {
       SettingsMenuItem(Icons.Outlined.CloudUpload,"服务配置",if(services.backendUrl.isEmpty())"填写后端地址和火山语音 API Key" else "后端已配置",divider=true){detail="服务配置"}
       SettingsMenuItem(Icons.Outlined.AutoAwesome,"Agent 配置","模型、API 地址和密钥"){page=pages.indexOfFirst{it.name=="Agent"};detail=""}
      }
      Spacer(Modifier.height(24.dp)); SettingsSectionLabel("系统")
      SettingsGroup {
       SettingsMenuItem(Icons.Outlined.Notifications,"通知",divider=true){detail="通知"}
       SettingsMenuItem(Icons.Outlined.Security,"权限管理",divider=true){detail="权限管理"}
       SettingsMenuItem(Icons.Outlined.BatteryStd,"应用保活",divider=true){detail="应用保活"}
       SettingsMenuItem(Icons.Outlined.CloudUpload,"配置备份"){detail="配置备份"}
      }
      Spacer(Modifier.height(24.dp)); SettingsSectionLabel("设备")
      SettingsGroup { SettingsMenuItem(Icons.Outlined.Info,"设备信息"){detail="设备信息"} }
     }
     "服务配置" -> ServiceSettingsPage(serviceStore,services,scope){services=it}
     "通知" -> {
      SettingsSectionLabel("通知设置")
      SettingsGroup {
       NotificationSetting("通知","接收应用的处理结果提醒",notifyMaster,true){value->notifyMaster=value;appNotifications.setEnabled("master",value)}
      }
      Spacer(Modifier.height(24.dp));SettingsSectionLabel("通知筛选")
      SettingsGroup {
       NotificationSetting("AI 解析完成通知","解析完成后提醒你查看结果",notifyAnalysis,true,notifyMaster){value->notifyAnalysis=value;appNotifications.setEnabled("analysis",value)}
       NotificationSetting("录音文件同步通知","新录音同步完成后提醒",notifySync,false,notifyMaster){value->notifySync=value;appNotifications.setEnabled("sync",value)}
      }
      if(!appNotifications.systemAllowed()){Text("手机系统通知尚未开启，请在权限管理中授权。",fontSize=12.sp,color=Muted,modifier=Modifier.padding(start=14.dp,top=16.dp))}
     }
     "权限管理" -> {
      permissionRevision.let { _ ->
       SettingsGroup {
        permissionItems.forEachIndexed { index,item ->
         val missing=missingPermission(item)
         PermissionSetting(item.title.removeSuffix("权限"),item.reason,missing,index<permissionItems.lastIndex){
          if(missing&&item.permissions.isNotEmpty()){startupRequest=false;startupLauncher.launch(item.permissions.toTypedArray())}
          else runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.packageName)))}.onFailure{message="无法打开系统设置"}
         }
        }
       }
      }
      Text("照片与文件通过系统选择器按需访问",fontSize=12.sp,color=Muted,modifier=Modifier.padding(start=14.dp,top=16.dp))
     }
     "应用保活" -> {
      Text("让拾光随记在后台稳定运行",fontSize=21.sp,fontWeight=FontWeight.SemiBold,color=Ink,modifier=Modifier.padding(start=4.dp,top=6.dp))
      Text("请按照手机系统设置检查以下项目",fontSize=13.sp,color=Muted,modifier=Modifier.padding(start=4.dp,top=9.dp,bottom=22.dp))
      SettingsGroup {
       SettingsMenuItem(Icons.Outlined.BatteryStd,"电池优化","允许应用在后台运行",divider=true){runCatching{context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}.onFailure{message="请在手机系统设置中检查电池优化"}}
       SettingsMenuItem(Icons.Outlined.Refresh,"自启动管理","降低后台连接中断的概率"){runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.packageName)))}.onFailure{message="请在手机系统设置中检查自启动"}}
      }
      Text("不同手机的设置入口可能不同，自启动状态请在系统中确认。",fontSize=12.sp,color=Muted,modifier=Modifier.padding(start=14.dp,top=16.dp))
     }
     "设备信息" -> {
      SettingsSectionLabel("设备信息")
      SettingsGroup {
       SettingsInfoItem("设备名",if(mic.connected) mic.deviceName.ifBlank{"—"} else "—",true)
       SettingsInfoItem("产品型号","Insta360 Mic Pro",true)
       SettingsInfoItem("App 版本","0.1.0",true)
       SettingsInfoItem("固件版本",if(mic.connected) mic.firmware.ifBlank{"—"} else "—",true)
       SettingsInfoItem("序列号",if(mic.connected) mic.serial.ifBlank{"—"} else "—",true)
       SettingsInfoItem("蓝牙地址",if(mic.connected) mic.deviceAddress.ifBlank{"—"} else "—")
      }
      Text("连接后可查看设备支持的信息",fontSize=12.sp,color=Muted,modifier=Modifier.padding(start=14.dp,top=16.dp))
     }
     "配置备份" -> {
      SettingsSectionLabel("Agent 配置")
      SettingsGroup {
       SettingsMenuItem(Icons.Outlined.FileUpload,"导出配置","使用密码加密备份",divider=true){if(!busy){backupPassword="";backupMode="export"}}
       SettingsMenuItem(Icons.Outlined.FileDownload,"导入配置","从备份恢复配置"){if(!busy)importLauncher.launch(arrayOf("application/json","application/octet-stream"))}
      }
      Text("备份仅包含 Agent 配置和 API Key，使用密码加密。",fontSize=12.sp,color=Muted,modifier=Modifier.padding(start=14.dp,top=16.dp))
     }
     "录音切割" -> RecordingSplitPage(mic.splitMinutes,recordingCloudStatus,resumeEpoch){mic.updateSplitMinutes(it)}
     "录音时间段" -> RecordingSchedulePage(mic.recordingWindow,mic.allDay,recordingCloudStatus,resumeEpoch){mic.updateRecordingWindow(it)}
     "设备设置" -> { SettingsGroup{SettingsMenuItem(Icons.Outlined.Schedule,"录音时间段",mic.recordingWindow.summary(),divider=true){detail="录音时间段"};SettingsMenuItem(Icons.Outlined.ContentCut,"录音切割",if(mic.splitMinutes==0)"不拆分" else "${mic.splitMinutes} 分钟"){detail="录音切割"}};Spacer(Modifier.height(18.dp));listOf("录音设置" to deviceSettings.take(8),"设备提示" to deviceSettings.drop(8)).forEach { (section,settings) -> Text(section,fontSize=13.sp,color=Muted,modifier=Modifier.padding(start=14.dp,bottom=10.dp,top=8.dp));Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(24.dp)).padding(horizontal=18.dp)){settings.forEachIndexed { position,setting -> val index=if(setting.attr==0x1000) setting.index else 6+setting.index;val value=mic.settings?.getOrNull(index);val accepted=mic.acceptedSettings[index];val label=accepted?.let{setting.choices.getOrNull(it)?:"—"}?:setting.choices.getOrNull(value?:-1)?:"—";val locked=setting.title=="内录文件类型"&&mic.settings?.getOrNull(7)==1;Row(Modifier.fillMaxWidth().clickable { if(!mic.connected)message="请先连接设备" else if(locked)message="开启立体声时不可选择文件类型" else selectedSetting=setting }.padding(vertical=18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(setting.title,fontSize=16.sp,color=if(locked)Muted else Ink);if(locked)Text("开启立体声时不可选择",fontSize=11.sp,color=Muted)};Text(label,color=Muted,fontSize=14.sp);Text("  ›",color=Muted,fontSize=22.sp)};if(position<settings.lastIndex)HorizontalDivider(color=Color(0xfff4f5f3))} };Spacer(Modifier.height(18.dp)) } }
     else -> Text("功能尚未接入",color=Muted)
    } }
    }
   }
   if(detail=="反馈") FeedbackSubmitButton(feedbackDraft)
   if(detail=="个人中心") PersonalCenterAction(account=account,onLogin={detail="登录 / 注册"},onError={message=it})
   if(detail=="设置") SettingsFooter(onDisclaimer={message="拾光随记为独立开发的应用，与 Insta360 官方无关联。请妥善管理录音内容，AI 解析结果请结合原始内容核对。"})
  }else{
   Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal=22.dp, vertical=10.dp).pointerInput(page){ var dx=0f;detectHorizontalDragGestures(onDragStart={dx=0f},onHorizontalDrag={_,amount->dx+=amount},onDragEnd={if(kotlin.math.abs(dx)>80f)page=(page+if(dx<0)1 else -1).coerceIn(0,pages.lastIndex)}) }.background(Brush.verticalGradient(listOf(pages[page].tint.copy(alpha=0.22f),Color.White,Color.White)), RoundedCornerShape(30.dp))) {
    AnimatedContent(targetState=page,modifier=Modifier.fillMaxSize(),transitionSpec={ (fadeIn(tween(220)) + slideInHorizontally(tween(220)){ if(targetState>initialState) it/8 else -it/8 }) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(180)){ if(targetState>initialState) -it/8 else it/8 }) },label="首页卡片切换"){selectedPage->
    Column(Modifier.fillMaxSize().padding(start=27.dp,end=27.dp,top=27.dp,bottom=if(selectedPage==3)6.dp else 27.dp)){
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(if(selectedPage==0) "麦克风" else pages[selectedPage].name,fontSize=24.sp,fontWeight=FontWeight.Bold);Box(Modifier.size(48.dp).background(pages[selectedPage].tint, RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){if(selectedPage==0)MicDeviceIcon(tint=Ink) else Icon(pages[selectedPage].icon,null,tint=Ink)}}
     when(selectedPage){
      0 -> {Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(top=3.dp)){Text("全天智记",fontSize=13.sp,color=Muted);Spacer(Modifier.width(8.dp));Box(Modifier.width(40.dp).height(30.dp),contentAlignment=Alignment.Center){Switch(checked=mic.allDay||mic.recording,onCheckedChange={enabled->if(enabled&&!mic.allDay)lightHaptic();mic.updateAllDay(enabled)},modifier=Modifier.scale(.70f),colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xff53c677),uncheckedThumbColor=Color.White,uncheckedTrackColor=Color(0xffe5e6e4),uncheckedBorderColor=Color.Transparent))}};Spacer(Modifier.height(22.dp))
       BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
        val productWidth=minOf(245.dp,maxWidth,maxHeight*892f/709f)
        val productHeight=productWidth*709f/892f
        Box(Modifier.size(productWidth,productHeight).align(Alignment.Center)){
         val screen=mic.wallpaper
         DevicePatternPreview(screen,screenReversed,true,"设备屏幕当前图案",Modifier.fillMaxSize())
         IconButton(enabled=mic.connected&&!mic.wallpaperTransfer&&!dailySending&&!mic.syncing,onClick={patternChooser=true},modifier=Modifier.align(Alignment.TopStart).offset(x=productWidth*.155f,y=productHeight*.12f).size(48.dp)){Box(Modifier.size(24.dp).shadow(2.dp,CircleShape,clip=false).background(Color.White,CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Outlined.Edit,contentDescription="编辑墨水屏图案",modifier=Modifier.size(14.dp),tint=Ink)}}
         IconButton(enabled=mic.connected&&mic.deviceAddress.isNotEmpty()&&!mic.wallpaperTransfer&&!dailySending&&!mic.syncing,onClick={
          val current=mic.wallpaper
          if(current==null)message="图案读取中，请稍后再试"
          else {
           val address=mic.deviceAddress;val nextReversed=!screenReversed
           val rotated=if(screenContent=="todo")ScreenOrientation.apply(DailyScreen.render(context,dailyUser,screenDate,dailyTodoCount,dailyMeetingCount,nextReversed),nextReversed) else ScreenOrientation.apply(current,true)
           val nextSignature="$dailyBaseSignature|${if(nextReversed)"reverse" else "normal"}"
           selectedImage=rotated;transferReversed=nextReversed;mic.wallpaperProgress=0;mic.wallpaperTransfer=true
           mic.manager.sendImage(rotated){success->
            mic.wallpaperTransfer=false
            if(success){orientationPrefs.edit().putBoolean(address,nextReversed).apply();if(screenContent=="todo")dailyScreenPrefs.edit().putString(address,nextSignature).apply();screenReversed=nextReversed;mic.notice=if(nextReversed)"已切换为反向" else "已切换为正向"}
            else mic.error="方向切换失败，请重试"
           }
          }
         },modifier=Modifier.align(Alignment.TopEnd).offset(x=-productWidth*.155f,y=productHeight*.12f).size(48.dp)){
          Box(Modifier.size(24.dp).shadow(2.dp,CircleShape,clip=false).background(Color.White,CircleShape).semantics{contentDescription=if(screenReversed)"墨水屏反向，点击切换为正向" else "墨水屏正向，点击切换为反向"},contentAlignment=Alignment.Center){
           Icon(Icons.Outlined.RotateRight,contentDescription=null,modifier=Modifier.size(16.dp),tint=Ink)
           Text(if(screenReversed)"反向" else "正向",fontSize=9.sp,color=Muted,maxLines=1,modifier=Modifier.align(Alignment.BottomCenter).offset(y=15.dp).width(30.dp),textAlign=TextAlign.Center)
          }
         }
        }
       }
       Row(Modifier.align(Alignment.CenterHorizontally).height(24.dp),horizontalArrangement=Arrangement.spacedBy(18.dp),verticalAlignment=Alignment.CenterVertically){Text("电量  "+(if(mic.connected&&mic.batteryPercent>=0)"${mic.batteryPercent}%" else "—"),fontSize=12.sp,color=Muted);Text("剩余录制  "+(if(mic.connected&&mic.remainingSeconds>=0)"${mic.remainingSeconds/3600}h${mic.remainingSeconds%3600/60}m" else "—"),fontSize=12.sp,color=Muted)}
       Spacer(Modifier.height(24.dp))
       DeviceRecordingStatus(mic.connected,mic.recording,mic.status,mic.recordingSession)

       Spacer(Modifier.height(8.dp))
       Box(Modifier.fillMaxWidth().height(48.dp)){
        if(mic.connected)DeviceSettingsButton(modifier=Modifier.align(Alignment.TopEnd),onClick={detail="设备设置"})
        else OutlinedButton(onClick={startPair()},modifier=Modifier.align(Alignment.Center).height(48.dp)){Text("配对设备",color=Ink)}
       }
       Spacer(Modifier.height(8.dp))
      }
      1 -> {
       Spacer(Modifier.height(34.dp))
       if(completedRecordings.isEmpty())Text("还没有生成妙记",Modifier.fillMaxWidth(),color=Muted,textAlign=TextAlign.Center)
       else completedRecordings.take(2).forEach{r->key(r.storageKey){SwipeDelete(onDelete={deleteRecording=r}){RecordingHomeCard(r,title=recordingTitles[r.storageKey]?:recordingTitle(r,speechStore),onClick={openRecordingSummary=true;selectedRecording=r})}}}
       TextButton(onClick={detail="妙记"},modifier=Modifier.align(Alignment.CenterHorizontally)){Text("查看全部 ›",color=Muted)}
      }

      2 -> {Spacer(Modifier.height(34.dp));notes.take(2).forEachIndexed{ index,note -> key(noteFeedbackVersion,index,note){
       val animateNew=index==0&&pendingNoteEntrance
       var shown by remember { mutableStateOf(!animateNew) }
       LaunchedEffect(Unit){if(animateNew){shown=true;delay(320);pendingNoteEntrance=false}}
       AnimatedVisibility(visible=shown,enter=fadeIn(tween(300))+slideInHorizontally(tween(300)){ -it/5 },label="新闪念出现"){SwipeNote(note,noteTimes.getOrElse(index){0L},onClick={selectedNoteIndex=index},onDelete={deleteNoteIndex=index})}
      } };TextButton(onClick={detail="闪念"},modifier=Modifier.align(Alignment.CenterHorizontally)){Text("查看更多 ›",color=Muted)}}
      3 -> calendarContent(true,Modifier.weight(1f).fillMaxWidth())
      4 -> {Spacer(Modifier.height(24.dp));if(initialAgentData.isFailure)Text("读取配置失败",color=Color.Red) else if(agentData.configs.isEmpty())Text("暂无 Agent 配置",Modifier.fillMaxWidth(),color=Muted,textAlign=TextAlign.Center) else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())){agentData.configs.forEach { a -> key(a.id){SwipeDelete(onDelete={if(agentData.selected==a.id)message="当前使用中的配置不可删除" else deleteAgent=a}){Row(Modifier.fillMaxWidth().padding(bottom=8.dp).background(Color(0xffeef3f9),RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f).clickable{openAgent(a)}.padding(12.dp)){Text(a.name,fontWeight=FontWeight.Medium);Text("配置类型："+(typeLabels[a.type]?:if(a.type=="claude")"Claude（已停用）" else a.type),fontSize=12.sp,color=Muted);Text("上次使用："+agentLastUsed(a.lastUsed),fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=4.dp))};AgentSelectionControl(selected=agentData.selected==a.id,onClick={persistAgent(agentData.copy(selected=a.id))})}}} }};if(agentData.configs.isEmpty())Spacer(Modifier.weight(1f));OutlinedButton(onClick={openAgent(null)},modifier=Modifier.align(Alignment.CenterHorizontally)){Text("＋",fontSize=24.sp,color=Ink)}}
     }
    }
    }
   }
   Row(Modifier.fillMaxWidth().height(24.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){pages.forEachIndexed{ index,_->Box(Modifier.padding(3.dp).size(5.dp).background(if(index==page) Color.DarkGray else Color.LightGray,CircleShape))} }
   Row(Modifier.fillMaxWidth().height(70.dp),horizontalArrangement=Arrangement.SpaceEvenly){pages.forEachIndexed { i,item -> Column(Modifier.flatTab(selected=page==i,onClick={page=i}).padding(6.dp), horizontalAlignment=Alignment.CenterHorizontally){if(i==0)MicDeviceIcon(selected=page==i,tint=if(page==i)Ink else Muted,description=item.name) else Icon(item.icon,contentDescription=item.name,tint=if(page==i) Ink else Muted);Text(item.name,fontSize=12.sp,color=if(page==i) Ink else Muted)} } }
  }
  }
  }
  if(detail.isEmpty()) Spacer(Modifier.height(76.dp))
 }


 if(detail=="妙记"&&!mergeMode&&!drawerOpen){
  Surface(onClick={audioFilter=0;detail="音频"},modifier=Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end=22.dp,bottom=24.dp),shape=RoundedCornerShape(30.dp),color=Ink,shadowElevation=5.dp){
   Row(Modifier.padding(horizontal=19.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Icon(Icons.Outlined.LibraryMusic,contentDescription=null,tint=Color.White,modifier=Modifier.size(21.dp));Text("音频",fontSize=14.sp,color=Color.White)}
  }
 }
 if(detail.isEmpty()){Box(Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom=12.dp)){Row(Modifier.fillMaxWidth().padding(horizontal=22.dp).background(Color.White,RoundedCornerShape(30.dp)).padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.weight(1f)){TextField(value=input,onValueChange={input=it},placeholder={Text("点击输入文字，长按说话",fontSize=14.sp,color=Muted)},singleLine=true,modifier=Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged{inputFocused=it.isFocused},keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),keyboardActions=KeyboardActions(onSend={saveNote()}),colors=TextFieldDefaults.colors(unfocusedContainerColor=Color.Transparent,focusedContainerColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,focusedIndicatorColor=Color.Transparent));if(input.isEmpty())Box(Modifier.matchParentSize().holdToSpeak(onTap={focusInput()},onStart={beginVoice()},onMove={voiceCancel=it},onFinish={finishVoice(it)}))};AnimatedContent(targetState=input.isNotBlank(),transitionSpec={fadeIn(tween(160)) togetherWith fadeOut(tween(120))},label="发送按钮"){hasText->if(hasText) IconButton(onClick={saveNote()},modifier=Modifier.size(40.dp).background(Ink,CircleShape)){Icon(Icons.Outlined.ArrowUpward,contentDescription="发送",modifier=Modifier.size(20.dp),tint=Color.White)} else Box(Modifier.size(48.dp).holdToSpeak(onTap={focusInput()},onStart={beginVoice()},onMove={voiceCancel=it},onFinish={finishVoice(it)}),contentAlignment=Alignment.Center){Icon(Icons.Outlined.Mic,contentDescription="长按说话，点击输入文字",tint=Muted)}} }}}
 if(voiceCapturing) Box(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha=.82f),RoundedCornerShape(22.dp)).padding(horizontal=28.dp,vertical=24.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Canvas(Modifier.width(142.dp).height(42.dp)){val step=size.width/(voiceLevels.size-1);voiceLevels.forEachIndexed{index,level->val height=(4.dp.toPx()+level.coerceIn(0f,1f)*(size.height-4.dp.toPx()));drawLine(color=if(voiceCancel)Color.LightGray else Color.White,start=Offset(index*step,(size.height-height)/2),end=Offset(index*step,(size.height+height)/2),strokeWidth=3.dp.toPx(),cap=StrokeCap.Round)}};Spacer(Modifier.height(16.dp));Text(if(voiceCancel)"松开取消" else "松开发送，上滑取消",color=Color.White,fontSize=15.sp)}}

 AnimatedVisibility(visible=showNoteFeedback&&detail.isEmpty()&&!drawerOpen,modifier=Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom=86.dp),enter=fadeIn(tween(160))+slideInVertically(tween(200)){it/2},exit=fadeOut(tween(220)),label="闪念已保存") {Text("已记录到闪念",color=Color.White,fontSize=13.sp,modifier=Modifier.background(Ink.copy(alpha=0.92f),RoundedCornerShape(50)).padding(horizontal=18.dp,vertical=10.dp))}

 AnimatedVisibility(visible=drawerOpen,enter=fadeIn(tween(220)),exit=fadeOut(tween(180)),label="抽屉遮罩"){
  Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=0.36f)).clickable(interactionSource=remember { androidx.compose.foundation.interaction.MutableInteractionSource() },indication=null){drawerOpen=false}) {
   Column(Modifier.fillMaxHeight().fillMaxWidth(0.82f).animateEnterExit(enter=slideInHorizontally(tween(250)){ -it },exit=slideOutHorizontally(tween(200)){ -it }).background(Color.White,RoundedCornerShape(topEnd=30.dp,bottomEnd=30.dp)).clickable(interactionSource=remember { androidx.compose.foundation.interaction.MutableInteractionSource() },indication=null){}.statusBarsPadding().navigationBarsPadding().padding(horizontal=22.dp)) {
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.End){IconButton(onClick={drawerOpen=false},modifier=Modifier.size(36.dp)){Icon(Icons.Outlined.Close,contentDescription="关闭菜单",tint=Muted,modifier=Modifier.size(20.dp))}}
    DrawerUserHeader(user=account.user,onOpen={drawerOpen=false;personalBack="";detail="个人中心"})
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
     Text("待办事项",fontSize=14.sp,fontWeight=FontWeight.Medium,color=Muted,modifier=Modifier.padding(start=4.dp,bottom=12.dp))
     val pending=calendarEntries.filter{it.isTodo&&!it.done}
     if(pending.isEmpty()) DrawerEmpty("暂无待办事项") else pending.forEach{entry->
      Row(Modifier.fillMaxWidth().padding(bottom=9.dp).background(Color.White,RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable{drawerOpen=false;page=3;todoTab=true;newEntry(entry)}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.RadioButtonUnchecked,contentDescription=null,modifier=Modifier.size(19.dp),tint=Muted);Text(entry.title,modifier=Modifier.weight(1f).padding(start=12.dp),fontSize=15.sp,color=Ink);Text("›",fontSize=21.sp,color=Muted)}
     }
     Text("会议纪要",fontSize=14.sp,fontWeight=FontWeight.Medium,color=Muted,modifier=Modifier.padding(start=4.dp,top=26.dp,bottom=12.dp))
     val meetings=remember(transcriptRevision,mic.recordings.toList()){mic.recordings.mapNotNull{r->val data=speechStore.read(r.storageKey);val meeting=data?.optJSONObject("meeting_analysis");if(meeting==null||!RecordingLibrary.ready(r.localPath!=null,data))null else Triple(r,meeting.optString("title").trim().ifEmpty{recordingTitle(r,speechStore)},data.optBoolean("analysis_unread",false))}}
     if(meetings.isEmpty())DrawerEmpty("暂无会议纪要") else meetings.forEach{(recording,title,unread)->
      Row(Modifier.fillMaxWidth().padding(bottom=9.dp).background(Color.White,RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable{drawerOpen=false;openRecordingSummary=true;selectedRecording=recording}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.Description,contentDescription=null,modifier=Modifier.size(19.dp),tint=Muted);Column(Modifier.weight(1f).padding(start=12.dp)){Text(title,fontSize=15.sp,color=Ink,maxLines=2);Text(recordingDate(recording),fontSize=12.sp,color=Muted)};if(unread)Box(Modifier.padding(end=10.dp).size(8.dp).background(Color(0xff53c677),CircleShape).semantics{contentDescription="未读"});Text("›",fontSize=21.sp,color=Muted)}
     }
    }
    DrawerFooterActions(onSettings={drawerOpen=false;detail="设置"},onFeedback={drawerOpen=false;detail="反馈"})
   }
  }
 }

 AnimatedVisibility(visible=showStartup&&startupIndex<startupItems.size,enter=fadeIn(tween(200)),exit=fadeOut(tween(180)),label="权限提示"){val item=startupItems.getOrNull(startupIndex)?:startupItems.last();Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=0.40f)).clickable(interactionSource=remember { androidx.compose.foundation.interaction.MutableInteractionSource() },indication=null){}.navigationBarsPadding().padding(start=20.dp,end=20.dp,bottom=24.dp),contentAlignment=Alignment.BottomCenter){Column(Modifier.fillMaxWidth().animateEnterExit(enter=slideInVertically(tween(260)){it/2},exit=slideOutVertically(tween(180)){it/2}).background(Color.White,RoundedCornerShape(26.dp)).padding(24.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(item.title,fontWeight=FontWeight.SemiBold,fontSize=18.sp);Text("${startupIndex+1}/${startupItems.size}",fontSize=13.sp,color=Muted)};Text(item.reason,color=Muted,fontSize=13.sp,modifier=Modifier.padding(top=8.dp,bottom=18.dp));Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){OutlinedButton(onClick={startupIndex++;if(startupIndex>=startupItems.size)showStartup=false},modifier=Modifier.weight(1f)){Text("稍后再说",color=Ink)};Button(onClick={if(item.keepAlive){showStartup=false;detail="应用保活"}else{startupRequest=true;startupLauncher.launch(item.permissions.toTypedArray())}},modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Color.Black)){Text(if(item.keepAlive)"去设置" else "去授权",color=Color.White)}}}}}
 }
 selectedNoteIndex?.let{index->if(index in notes.indices)AlertDialog(onDismissRequest={selectedNoteIndex=null},title={Text("闪念")},text={Text(notes[index])},confirmButton={TextButton(onClick={val content=notes[index];selectedNoteIndex=null;prepareAnalysis(content)}){Text("分析")}},dismissButton={TextButton(onClick={selectedNoteIndex=null}){Text("关闭")}}) }
 deleteNoteIndex?.let{index->if(index in notes.indices)AlertDialog(onDismissRequest={deleteNoteIndex=null},title={Text("删除闪念？")},text={Text(notes[index])},confirmButton={TextButton(onClick={notes.removeAt(index);if(index<noteTimes.size)noteTimes.removeAt(index);persistNotes();deleteNoteIndex=null}){Text("删除",color=Color(0xffd65d58))}},dismissButton={TextButton(onClick={deleteNoteIndex=null}){Text("取消")}})}
 deleteRecording?.let{recording->AlertDialog(onDismissRequest={deleteRecording=null},title={Text("删除录音？")},text={Text("仅删除 App 内的录音；麦克风原文件保留，此录音以后不再自动同步或显示。")},confirmButton={TextButton(onClick={player?.release();player=null;playingPath=null;mic.manager.deleteRecording(recording);deleteRecording=null}){Text("删除",color=Color(0xffd65d58))}},dismissButton={TextButton(onClick={deleteRecording=null}){Text("取消")}})}
 deleteCalendar?.let{entry->AlertDialog(onDismissRequest={deleteCalendar=null},title={Text(if(entry.isTodo)"删除待办？" else "删除日程？")},text={Text(entry.title)},confirmButton={TextButton(onClick={calendarStore.delete(entry.id);reloadCalendar();deleteCalendar=null}){Text("删除",color=Color(0xffd65d58))}},dismissButton={TextButton(onClick={deleteCalendar=null}){Text("取消")}})}
 deleteAgent?.let{agent->AlertDialog(onDismissRequest={deleteAgent=null},title={Text("删除 Agent 配置？")},text={Text(agent.name)},confirmButton={TextButton(onClick={if(agentData.selected==agent.id)message="当前使用中的配置不可删除" else if(persistAgent(agentData.copy(configs=agentData.configs.filterNot{it.id==agent.id}))){scope.launch{val revoked=runCatching{chatAuth.disconnect(agent.id)}.getOrDefault(false);if(!revoked)message="配置已删除，本机授权已清除；远端撤销未确认，可在 ChatGPT 设置中断开此应用"};if(agentDraft?.id==agent.id){agentDraft=null;agentChoice="";detail=""}};deleteAgent=null}){Text("删除",color=Color(0xffd65d58))}},dismissButton={TextButton(onClick={deleteAgent=null}){Text("取消")}})}

 cloudAction?.let{upload->AlertDialog(onDismissRequest={if(!busy)cloudAction=null},title={Text(if(upload)"上传 Agent 配置" else "恢复 Agent 配置")},text={Text(if(upload)"将本机 Agent 配置和 API Key 保存至当前账号，并替换云端 Agent 配置。" else "从当前账号恢复 Agent 配置和 API Key，替换本机现有配置。录音和闪念不受影响。")},confirmButton={TextButton(enabled=!busy,onClick={
  val owner=account.user?.id
  if(owner==null){cloudAction=null;detail="登录 / 注册"}else if(initialAgentData.isFailure){message="本机配置读取失败，未修改数据";cloudAction=null}else{
   busy=true;val snapshot=agentData
   scope.launch{
    val result=withContext(Dispatchers.IO){runCatching{
     check(account.user?.id==owner){"账号已变更，请重新操作"}
     if(upload){account.uploadAgents(agentStore.cloudDocument(snapshot));null}else{val data=account.readConfig().getJSONObject("data");val agents=data.optJSONObject("agents")?:error("云端还没有 Agent 配置");agentStore.fromCloud(agents)}
    }}
    busy=false;cloudAction=null
    result.onSuccess{restored->if(account.user?.id!=owner)message="账号已变更，未应用配置" else if(upload)message="配置已保存至云端" else if(restored!=null&&persistAgent(restored))message="配置已恢复；官方账号需要在本机授权"}.onFailure{message=it.message?:"配置传输失败，请重试"}
   }
  }
 }){Text(if(busy)"请稍候…" else "确认",color=Ink)}},dismissButton={TextButton(enabled=!busy,onClick={cloudAction=null}){Text("取消",color=Muted)}})}

 selectedRecording?.let{recording->
  BackHandler { selectedRecording=null;player?.release();player=null;playingPath=null }
  val recordingWork=processingStates[recording.storageKey]
  val transcript=remember(recording.storageKey,transcriptRevision){speechStore.read(recording.storageKey)}
  RecordingDetail(recording,transcript,recordingWork?.stage in setOf("queued_transcript","checking_audio","merging","transcribing","waiting_slice"),recordingWork?.label.orEmpty(),playingPath==RecordingAudio.resolved(context,recording,transcript).localPath,agentData.configs.firstOrNull{it.id==agentData.selected}?.let{(it.type=="codex"&&chatAuth.isConnected(it.id)||it.type !in listOf("codex","claude")&&it.apiKey.isNotBlank()&&it.apiBase.isNotBlank()&&it.model.isNotBlank())}==true,onBack={selectedRecording=null;player?.release();player=null;playingPath=null},onPlay={togglePlayback(recording)},onExport={val audio=RecordingAudio.resolved(context,recording,transcript);pendingRecording=audio;recordingExport.launch(audio.id.substringAfterLast('/').ifBlank{"录音.ogg"})},onTranscribe={mic.processing.enqueue(recording,force=true)},onAnalyze={text->prepareAnalysis(text,recording.storageKey)},onDelete={selectedRecording=null;deleteRecording=recording},onSave={updated->runCatching{speechStore.update(recording.storageKey){saved->if(updated.optBoolean("analysis_text_edited")){saved.put("analysis_text",updated.optString("analysis_text")).put("analysis_transcript",updated.getJSONObject("analysis_transcript")).put("analysis_text_edited",true)}else{updated.optJSONObject("result")?.let{saved.put("result",it)};updated.optJSONObject("payload_msg")?.let{saved.put("payload_msg",it)}}}}.onSuccess{transcriptRevision++}.onFailure{message="保存原文失败"}},initialSummary=openRecordingSummary,analysisWorking=recordingWork?.stage in setOf("queued_summary","summarizing"),onSummaryViewed={runCatching{if(speechStore.read(recording.storageKey)?.optBoolean("analysis_unread")==true){speechStore.update(recording.storageKey){saved->saved.put("analysis_unread",false)};transcriptRevision++}}.onFailure{message="未读状态保存失败"}})
 }

 if(voiceUploading) AlertDialog(onDismissRequest={},title={Text("正在识别闪念")},text={Text("正在处理语音，请稍候")},confirmButton={})
 if(retryVoice!=null&&!voiceUploading&&message.isEmpty()) AlertDialog(onDismissRequest={retryVoice?.file?.delete();retryVoice=null},title={Text("语音未识别完成")},text={Text("可以重新发送本次语音，或放弃这段录音。")},confirmButton={TextButton(onClick={retryVoice?.let{submitVoice(it)}}){Text("重试")}},dismissButton={TextButton(onClick={retryVoice?.file?.delete();retryVoice=null}){Text("放弃")}})
 if(mic.wallpaperTransfer&&selectedImage!=null) PatternTransferDialog(selectedImage!!,mic.wallpaperProgress,transferReversed)
 if(patternChooser)PatternSourceDialog(screenContent,onDismiss={patternChooser=false},onSelect={content->patternChooser=false;if(content=="todo")sendPattern(DailyScreen.render(context,dailyUser,screenDate,dailyTodoCount,dailyMeetingCount,screenReversed),"todo") else imagePicker.launch("image/*")})
 cropSource?.let{source->PatternCropDialog(source,cropBusy,cropError,reversed=screenReversed,onDismiss={cropSource=null;cropError=""},onConfirm={crop->
  runCatching{ImageCrop.render(source,crop)}.onSuccess{cropped->
   cropBusy=true;cropError=""
   scope.launch{
    val result=withContext(Dispatchers.IO){try{runCatching{Pair(MicManager.prepareScreenImage(cropped,true),MicManager.prepareScreenImage(cropped,false))}}finally{cropped.recycle()}}
    cropBusy=false
    result.onSuccess{naturalImage=it.first;vividImage=it.second;naturalMode=true;selectedImage=it.first;cropSource=null;imageConfirm=true}.onFailure{cropError="裁切处理失败，请重试"}
   }
  }.onFailure{cropError="无法裁切图片，请重试"}
 })}
 if(imageConfirm&&selectedImage!=null) PatternPreviewDialog(selectedImage!!,naturalMode,screenReversed,onModeChange={naturalMode=it;selectedImage=if(it)naturalImage else vividImage},onDismiss={imageConfirm=false},onSend={imageConfirm=false;selectedImage?.let{sendPattern(it,"custom")}})
 if(mic.notice.isNotEmpty()) AlertDialog(onDismissRequest={mic.notice=""},title={Text("设备提示")},text={Text(mic.notice)},confirmButton={TextButton(onClick={mic.notice=""}){Text("知道了")}})
 LaunchedEffect(analysisContent,analysisConfig){if(analysisContent!=null&&analysisConfig!=null){
  val content=analysisContent!!;val config=analysisConfig!!;analysisContent=null;analysisConfig=null;analyzing=true
  scope.launch{
   val result=withContext(Dispatchers.IO){runCatching{AgentClient.analyze(config,content,System.currentTimeMillis(),if(config.type=="codex")chatAuth.accessToken(config.id) else null)}}
   analyzing=false
   result.onSuccess{analysis->runCatching{agentStore.touchUsed(config.id);agentData=agentStore.load()};acceptedProposals.clear();message=analysis.summary;appNotifications.show("analysis")}
    .onFailure{message=it.message?:"分析失败"}
  }
 }}



 if(backupMode.isNotEmpty()) AlertDialog(onDismissRequest={backupMode="";backupPassword="";importUri=null},title={Text(if(backupMode=="export")"设置备份密码" else "输入备份密码")},text={Column {Text(if(backupMode=="export")"请妥善保管密码，忘记后无法恢复备份。" else "解密后可预览并确认导入。",fontSize=13.sp,color=Muted);OutlinedTextField(value=backupPassword,onValueChange={backupPassword=it},label={Text("密码")},singleLine=true,visualTransformation=PasswordVisualTransformation())}},confirmButton={TextButton(onClick={if(backupPassword.isBlank())message="请输入密码" else if(backupMode=="export"){pendingPassword=backupPassword.toCharArray();backupPassword="";backupMode="";exportLauncher.launch("tianshu-agent-backup.json")}else{val uri=importUri;val password=backupPassword.toCharArray();backupPassword="";backupMode="";importUri=null;if(uri!=null){busy=true;scope.launch{val result=withContext(Dispatchers.IO){runCatching{val stream=context.contentResolver.openInputStream(uri)?:error("无法打开文件");val bytes=stream.use{input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);while(true){val n=input.read(buffer);if(n<0)break;if(out.size()+n>2_000_000)error("备份文件过大");out.write(buffer,0,n)};out.toByteArray()};agentStore.importBackup(bytes,password)}.also{password.fill('\u0000')}};busy=false;result.onSuccess{importCandidate=it}.onFailure{message="密码错误或备份文件无效"}}}}}){Text(if(backupMode=="export")"选择位置" else "解密")}},dismissButton={TextButton(onClick={backupMode="";backupPassword="";importUri=null}){Text("取消")}})
 importCandidate?.let{ candidate->AlertDialog(onDismissRequest={importCandidate=null},title={Text("确认导入配置")},text={Text("将用备份中的 ${candidate.configs.size} 项 Agent 配置替换当前配置，包含 API Key。")},confirmButton={TextButton(onClick={persistAgent(candidate);importCandidate=null}){Text("确认导入")}},dismissButton={TextButton(onClick={importCandidate=null}){Text("取消")}}) }
 if(editCalendar) AlertDialog(onDismissRequest={editCalendar=false;selectedSuggestion=null},title={Text(if(editId==null) if(editIsTodo) "新建待办" else "新建日程" else "编辑")},text={Column { OutlinedTextField(value=editTitle,onValueChange={editTitle=it},label={Text("内容")},singleLine=true);TextButton(onClick={val cal=Calendar.getInstance().apply{timeInMillis=editTime};DatePickerDialog(context,{_,year,month,day->cal.set(year,month,day);TimePickerDialog(context,{_,hour,minute->cal.set(Calendar.HOUR_OF_DAY,hour);cal.set(Calendar.MINUTE,minute);editTime=cal.timeInMillis},cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show()},cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()}){Text(SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(editTime)))}; }},confirmButton={TextButton(onClick={if(editTitle.isNotBlank()){calendarStore.save(editId,editTitle.trim(),editTime,editIsTodo,editDone);selectedSuggestion?.let{suggestionStore.remove(it.id);reloadSuggestions()};selectedSuggestion=null;reloadCalendar();editCalendar=false}}){Text("保存")}},dismissButton={TextButton(onClick={editCalendar=false;selectedSuggestion=null}){Text("取消")}})
 selectedSetting?.let { setting -> AlertDialog(onDismissRequest={selectedSetting=null},title={Text(setting.title)},text={Column { setting.choices.forEachIndexed { index,choice -> TextButton(onClick={selectedSetting=null;mic.manager.setSetting(setting.attr,setting.index,index)},modifier=Modifier.fillMaxWidth()){Text(choice,color=Ink)} } }},confirmButton={TextButton(onClick={selectedSetting=null}){Text("取消")}}) }
 if(pair) AlertDialog(onDismissRequest={pair=false;mic.manager.cancelScan()},title={Text("配对设备")},text={Column { Text("正在搜索附近的 Mic Pro",color=Muted);if(mic.devices.isEmpty())Text("请保持设备开启并靠近手机",fontSize=13.sp,color=Muted) else mic.devices.forEach{(address,name)->TextButton(onClick={pair=false;mic.manager.connect(address)}){Text(name)}} }},confirmButton={TextButton(onClick={pair=false;mic.manager.cancelScan()}){Text("关闭")}})
 if(mic.error.isNotEmpty()) AlertDialog(onDismissRequest={mic.error=""},title={Text("设备提示")},text={Text(mic.error)},confirmButton={TextButton(onClick={mic.error=""}){Text("知道了")}})
 if(message.isNotEmpty()) AlertDialog(onDismissRequest={message=""},title={Text("提示")},text={Text(message)},confirmButton={TextButton(onClick={message=""}){Text("知道了")}})
}
@Composable private fun PatternTransferDialog(image:Bitmap,progress:Int,reversed:Boolean){
 Dialog(onDismissRequest={},properties=DialogProperties(usePlatformDefaultWidth=false,dismissOnBackPress=false,dismissOnClickOutside=false)){
  Surface(modifier=Modifier.fillMaxWidth().padding(horizontal=24.dp),shape=RoundedCornerShape(28.dp),color=Color.White,shadowElevation=8.dp){
   Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally){
    Text("正在设置屏幕图案",fontSize=20.sp,fontWeight=FontWeight.SemiBold,color=Ink)
    Text("请保持麦克风连接",fontSize=13.sp,color=Muted,modifier=Modifier.padding(top=7.dp))
    Spacer(Modifier.height(18.dp))
    Box(Modifier.fillMaxWidth().height(210.dp).background(Color(0xfff6f6f4),RoundedCornerShape(22.dp)),contentAlignment=Alignment.Center){
     DevicePatternPreview(image,reversed,true,"正在设置的图案",Modifier.width(235.dp).height(187.dp))
    }
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(progress>=95)"正在应用图案…" else "正在发送…",fontSize=13.sp,color=Muted);Text("$progress%",fontSize=13.sp,color=Muted)}
    Spacer(Modifier.height(9.dp))
    LinearProgressIndicator(progress={progress.coerceIn(0,100)/100f},modifier=Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),color=Ink,trackColor=Color(0xffeceeeb))
   }
  }
 }
}
@Composable private fun PatternPreviewDialog(image:Bitmap,naturalMode:Boolean,reversed:Boolean,onModeChange:(Boolean)->Unit,onDismiss:()->Unit,onSend:()->Unit){
 Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
  Surface(modifier=Modifier.fillMaxWidth().padding(horizontal=24.dp),shape=RoundedCornerShape(28.dp),color=Color.White,shadowElevation=8.dp){
   Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp)){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("设置屏幕图案",fontSize=20.sp,fontWeight=FontWeight.SemiBold,color=Ink);Text("预览图案在麦克风上的效果",fontSize=13.sp,color=Muted,modifier=Modifier.padding(top=5.dp))};IconButton(onClick=onDismiss,modifier=Modifier.size(36.dp)){Icon(Icons.Outlined.Close,contentDescription="关闭",modifier=Modifier.size(20.dp),tint=Muted)}}
    Spacer(Modifier.height(20.dp))
    Box(Modifier.fillMaxWidth().height(210.dp).background(Color(0xfff6f6f4),RoundedCornerShape(22.dp)),contentAlignment=Alignment.Center){
     DevicePatternPreview(image,reversed,false,"所选图案预览",Modifier.width(235.dp).height(187.dp))
    }
    Text("转换效果",fontSize=14.sp,fontWeight=FontWeight.Medium,color=Ink,modifier=Modifier.fillMaxWidth().padding(top=16.dp,bottom=8.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
     listOf(true to "自然",false to "鲜明").forEach{(natural,label)->
      val active=naturalMode==natural
      Surface(onClick={onModeChange(natural)},modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp),color=if(active)Color(0xfff0f4f0) else Color(0xfff6f6f4),border=androidx.compose.foundation.BorderStroke(1.dp,if(active)Color(0xff94b89b) else Color.Transparent)){
       Column(Modifier.padding(horizontal=14.dp,vertical=10.dp)){Text(label,fontSize=14.sp,fontWeight=if(active)FontWeight.SemiBold else FontWeight.Normal,color=Ink);Text(if(natural)"保留渐变" else "色块清晰",fontSize=11.sp,color=Muted,modifier=Modifier.padding(top=3.dp))}
      }
     }
    }
    Text("已按所选范围裁切并转换为设备支持的六色",fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=13.dp,start=2.dp))
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
     OutlinedButton(onClick=onDismiss,modifier=Modifier.weight(1f).height(48.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.outlinedButtonColors(contentColor=Ink),border=androidx.compose.foundation.BorderStroke(1.dp,Color(0xffe7e9e7))){Text("取消",fontSize=15.sp)}
     Button(onClick=onSend,modifier=Modifier.weight(1f).height(48.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=Color.White)){Text("发送到设备",fontSize=15.sp,maxLines=1)}
    }
   }
  }
 }
}

private fun Modifier.holdToSpeak(onTap:()->Unit,onStart:()->Boolean,onMove:(Boolean)->Unit,onFinish:(Boolean)->Unit):Modifier = composed {
 val tap by rememberUpdatedState(onTap);val start by rememberUpdatedState(onStart);val move by rememberUpdatedState(onMove);val finish by rememberUpdatedState(onFinish)
 pointerInput(Unit){awaitEachGesture{val down=awaitFirstDown(requireUnconsumed=false);var end:androidx.compose.ui.input.pointer.PointerInputChange?=null;val released=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis){end=waitForUpOrCancellation();true}?:false;if(released){if(end!=null)tap()}else if(start()){var cancelled=false;var completed=false;try{while(true){val event=awaitPointerEvent();val change=event.changes.firstOrNull{it.id==down.id};if(change==null){cancelled=true;break};cancelled=change.position.y-down.position.y< -80.dp.toPx();move(cancelled);if(!change.pressed){completed=true;break};change.consume()}}finally{finish(cancelled||!completed)}}}}
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun SwipeDelete(onDelete:()->Unit,content:@Composable ()->Unit){val state=rememberSwipeToDismissBoxState(confirmValueChange={value->if(value==SwipeToDismissBoxValue.EndToStart){onDelete();false}else false});SwipeToDismissBox(state=state,enableDismissFromStartToEnd=false,backgroundContent={Box(Modifier.fillMaxSize().padding(bottom=9.dp).background(if(state.dismissDirection==SwipeToDismissBoxValue.EndToStart)Color(0xfffae7e6) else Color.Transparent,RoundedCornerShape(16.dp)).padding(end=20.dp),contentAlignment=Alignment.CenterEnd){if(state.dismissDirection==SwipeToDismissBoxValue.EndToStart)Icon(Icons.Outlined.Delete,contentDescription="左滑删除",tint=Color(0xffd65d58))}}){content()}}
@Composable private fun SwipeNote(text:String,time:Long,onClick:()->Unit,onDelete:()->Unit){SwipeDelete(onDelete){NoteCard(text,time,onClick)}}
@Composable private fun NoteCard(text:String,time:Long,onClick:()->Unit){Column(Modifier.fillMaxWidth().padding(bottom=9.dp).background(Color(0xfff7f0f0),RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(16.dp)){Text(text,fontSize=15.sp,color=Ink);Text(if(time>0)SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(time)) else "时间未知",fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=5.dp))}}
@Composable private fun SettingRow(text:String,onClick:()->Unit){Row(Modifier.fillMaxWidth().padding(bottom=2.dp).background(Color.White,RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(18.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(text);Text("›",color=Muted)}}

@Composable private fun SettingsSectionLabel(title:String){Text(title,fontSize=13.sp,color=Muted,modifier=Modifier.padding(start=14.dp,bottom=10.dp,top=8.dp))}
@Composable private fun SettingsGroup(content:@Composable ColumnScope.()->Unit){Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).padding(horizontal=18.dp),content=content)}
@Composable private fun SettingsMenuItem(icon:ImageVector,title:String,subtitle:String="",divider:Boolean=false,onClick:()->Unit){
 Row(Modifier.fillMaxWidth().clickable(onClick=onClick).padding(vertical=17.dp),verticalAlignment=Alignment.CenterVertically){
  Icon(icon,contentDescription=null,modifier=Modifier.size(21.dp),tint=Ink);Spacer(Modifier.width(15.dp))
  Column(Modifier.weight(1f)){Text(title,fontSize=16.sp,color=Ink);if(subtitle.isNotEmpty())Text(subtitle,fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=4.dp))}
  Text("›",fontSize=24.sp,color=Muted)
 }
 if(divider)HorizontalDivider(color=Color(0xfff4f5f3))
}
@Composable private fun SettingsInfoItem(title:String,value:String,divider:Boolean=false){Row(Modifier.fillMaxWidth().padding(vertical=18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Text(title,fontSize=16.sp,color=Ink);Text(value,fontSize=14.sp,color=Muted)};if(divider)HorizontalDivider(color=Color(0xfff4f5f3))}
@Composable private fun PermissionSetting(title:String,reason:String,missing:Boolean,divider:Boolean,onClick:()->Unit){
 Row(Modifier.fillMaxWidth().clickable(onClick=onClick).padding(vertical=17.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,fontSize=16.sp,color=Ink);Text(reason,fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=5.dp))};Spacer(Modifier.width(12.dp));Text(if(missing)"未授权" else "已授权",fontSize=12.sp,color=if(missing)Color.White else Muted,modifier=Modifier.background(if(missing)Ink else Color(0xfff2f3f1),RoundedCornerShape(50)).padding(horizontal=12.dp,vertical=7.dp))};if(divider)HorizontalDivider(color=Color(0xfff4f5f3))
}

@Composable private fun DrawerEmpty(text:String){Box(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(16.dp)).padding(horizontal=16.dp,vertical=20.dp)){Text(text,color=Muted,fontSize=13.sp)}}

private fun detailDepth(page:String):Int=when(page){""->0;"录音时间段","录音切割","音频"->2;"设置"->1;"通知","配置备份","权限管理","应用保活","设备信息","服务配置"->2;else->1}

@Composable private fun SettingsFooter(onDisclaimer:()->Unit){Column(Modifier.fillMaxWidth().padding(bottom=16.dp),horizontalAlignment=Alignment.CenterHorizontally){TextButton(onClick=onDisclaimer){Text("免责声明",fontSize=13.sp,color=Muted)};Text("Design by Brett天枢",fontSize=12.sp,color=Muted)}}

@Composable private fun NotificationSetting(title:String,subtitle:String,checked:Boolean,divider:Boolean,enabled:Boolean=true,onChange:(Boolean)->Unit){Row(Modifier.fillMaxWidth().padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,fontSize=16.sp,color=if(enabled)Ink else Muted);Text(subtitle,fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=5.dp))};Spacer(Modifier.width(12.dp));Switch(checked=checked,onCheckedChange=onChange,enabled=enabled,colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xff53c677)))};if(divider)HorizontalDivider(color=Color(0xfff4f5f3))}

private fun recordingEpoch(r:MicManager.Recording):Long=if(r.timestamp in 1 until 100_000_000_000L)r.timestamp*1000 else r.timestamp
private fun recordingTitle(r:MicManager.Recording,store:SpeechStore):String=store.read(r.storageKey)?.optJSONObject("meeting_analysis")?.optString("title")?.trim()?.takeIf{it.isNotEmpty()}?:r.id.substringAfterLast('/').removeSuffix(".ogg").ifBlank{"录音"}
private fun recordingDate(r:MicManager.Recording):String=recordingEpoch(r).takeIf{it>0}?.let{SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(it))}?:"时间未知"
private fun recordingMonth(r:MicManager.Recording):String=recordingEpoch(r).takeIf{it>0}?.let{val date=Calendar.getInstance().apply{timeInMillis=it};val format=if(date.get(Calendar.YEAR)==Calendar.getInstance().get(Calendar.YEAR))"M月" else "yyyy年 M月";SimpleDateFormat(format,Locale.CHINA).format(Date(it))}?:"日期未知"
@Composable private fun RecordingListCard(recording:MicManager.Recording,title:String,selected:Boolean,selecting:Boolean,onClick:()->Unit,audio:Boolean=false,syncing:Boolean=false,work:RecordingWorkState?=null,onRetry:()->Unit={},onSync:()->Unit={}){
 Row(Modifier.fillMaxWidth().padding(bottom=12.dp).background(Color.White,RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).clickable(onClick=onClick).padding(start=18.dp,top=17.dp,bottom=17.dp,end=10.dp),verticalAlignment=Alignment.CenterVertically){
  Column(Modifier.weight(1f)){Text(title,fontSize=16.sp,fontWeight=FontWeight.Medium,color=Ink,maxLines=2);Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(top=10.dp)){Text(recordingDate(recording),fontSize=13.sp,color=Muted)}}
  if(audio)RecordingRowStatus(recording,syncing,work,onSync,onRetry)
  if(selecting)Checkbox(checked=selected,onCheckedChange={onClick()})
 }
}

@Composable private fun MergeSummaryIcon(){Canvas(Modifier.size(24.dp).semantics{contentDescription="合并总结"}){val w=size.width;val h=size.height;val stroke=2.dp.toPx();drawLine(Ink,Offset(w*.2f,h*.42f),Offset(w*.8f,h*.42f),strokeWidth=stroke,cap=StrokeCap.Round);drawLine(Ink,Offset(w*.2f,h*.58f),Offset(w*.8f,h*.58f),strokeWidth=stroke,cap=StrokeCap.Round);drawLine(Ink,Offset(w*.38f,h*.19f),Offset(w*.5f,h*.30f),strokeWidth=stroke,cap=StrokeCap.Round);drawLine(Ink,Offset(w*.5f,h*.30f),Offset(w*.62f,h*.19f),strokeWidth=stroke,cap=StrokeCap.Round);drawLine(Ink,Offset(w*.38f,h*.81f),Offset(w*.5f,h*.70f),strokeWidth=stroke,cap=StrokeCap.Round);drawLine(Ink,Offset(w*.5f,h*.70f),Offset(w*.62f,h*.81f),strokeWidth=stroke,cap=StrokeCap.Round)}}

@Composable private fun RecordingSyncIndicator(recording:MicManager.Recording,syncing:Boolean,onSync:()->Unit){
 if(recording.localPath==null) IconButton(onClick=onSync,enabled=!syncing){Icon(Icons.Outlined.Sync,contentDescription="未同步，点击同步这条录音",tint=if(syncing)Muted else Ink,modifier=Modifier.size(22.dp))}
 else Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){Icon(Icons.Outlined.CheckCircle,contentDescription="已同步",tint=Color(0xff62b87c),modifier=Modifier.size(22.dp))}
}
@Composable private fun RecordingHomeCard(recording:MicManager.Recording,title:String,onClick:()->Unit){
 Row(Modifier.fillMaxWidth().padding(bottom=9.dp).background(Color(0xfff3f1f3),RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(start=16.dp,top=10.dp,bottom=10.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically){
  Column(Modifier.weight(1f)){Text(title,fontSize=15.sp,fontWeight=FontWeight.Medium,color=Ink,maxLines=2);Text(recordingDate(recording),fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=5.dp))}

 }
}

@Composable private fun RecordingRowStatus(recording:MicManager.Recording,syncing:Boolean,work:RecordingWorkState?,onSync:()->Unit,onRetry:()->Unit){
 Column(Modifier.widthIn(min=58.dp,max=108.dp),horizontalAlignment=Alignment.CenterHorizontally){
  if(work?.active==true)Box(Modifier.size(42.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=1.5.dp,color=Muted)}
  else RecordingSyncIndicator(recording,syncing,onSync)
  if(work!=null){
   val retry=work.canRetry||work.stage=="sync_failed"
   val label=work.label.replace("正在同步录音 · ","同步中 ").replace("正在"," ").trim()
   Text(label,color=if(retry)Color(0xffae7871) else Muted,fontSize=11.sp,maxLines=2,textAlign=TextAlign.Center,
    modifier=Modifier.semantics{contentDescription=work.label+if(work.error.isNotBlank())"："+work.error else ""}
     .then(if(retry)Modifier.clickable{if(recording.localPath==null)onSync() else onRetry()} else Modifier).padding(start=3.dp,end=3.dp,bottom=3.dp))
  }
 }
}
