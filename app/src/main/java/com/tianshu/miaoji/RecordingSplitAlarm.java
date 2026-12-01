package com.tianshu.miaoji;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

/** Wakes the existing foreground device service; this receiver never records audio itself. */
final class RecordingSplitAlarm {
 static final String ACTION="com.tianshu.miaoji.RECORDING_SPLIT";
 private static long lastAt=-1;private static boolean lastExact;
 static synchronized void update(Context context,long deadline){
  AlarmManager alarm=context.getSystemService(AlarmManager.class);
  Intent intent=new Intent(ACTION).setClassName(context,context.getPackageName()+".RecordingScheduleReceiver");
  PendingIntent pending=PendingIntent.getBroadcast(context,7402,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  if(deadline<0){alarm.cancel(pending);lastAt=-1;return;}
  boolean exact=Build.VERSION.SDK_INT<31||alarm.canScheduleExactAlarms();
  if(deadline==lastAt&&exact==lastExact)return;
  long at=Math.max(SystemClock.elapsedRealtime()+1000,deadline);
  if(exact){try{alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,at,pending);}catch(SecurityException e){alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,at,pending);}}
  else alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,at,pending);
  lastAt=deadline;lastExact=exact;
 }
}
