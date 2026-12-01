package com.tianshu.miaoji

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** App-specific notification preferences. Android system permission remains authoritative. */
class AppNotifications(private val context:Context) {
 private val prefs=context.getSharedPreferences("notification_settings_v1",Context.MODE_PRIVATE)
 fun enabled(key:String)=prefs.getBoolean(key,true)
 fun setEnabled(key:String,value:Boolean){prefs.edit().putBoolean(key,value).apply()}
 fun systemAllowed():Boolean=(Build.VERSION.SDK_INT<33||context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)&&NotificationManagerCompat.from(context).areNotificationsEnabled()
 fun show(key:String){
  if(!enabled("master")||!enabled(key)||!systemAllowed())return
  val manager=context.getSystemService(NotificationManager::class.java)?:return
  val channel=if(key=="sync")"recording_sync" else "analysis_complete"
  if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel(channel,if(key=="sync")"录音同步" else "AI 解析",NotificationManager.IMPORTANCE_DEFAULT))
  val intent=Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
  val open=PendingIntent.getActivity(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val notification=NotificationCompat.Builder(context,channel).setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle(if(key=="sync")"录音同步完成" else "AI 解析完成").setContentText(if(key=="sync")"新录音已同步到拾光随记" else "你的内容已完成解析").setContentIntent(open).setAutoCancel(true).build()
  try{manager.notify(if(key=="sync")1001 else 1002,notification)}catch(_:SecurityException){}
 }
}
