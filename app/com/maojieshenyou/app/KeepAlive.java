package com.maojieshenyou.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

/** 神游安全 · KeepAlive。 */
public final class KeepAlive {
  public static final long EXACT_INTERVAL = 60000;
  private static final int JOB_ID = 1001;
  private static final String OUR = "com.maojieshenyou.app/com.maojieshenyou.app.LockKillerService";
  private static final String OUR_PKG = "com.maojieshenyou.app/";
  public static final String PREFS = "lk_prefs";

  private static PendingIntent alarmIntent(Context context, int i) {
    Intent intent = new Intent(context, (Class<?>) KeepAliveReceiver.class);
    intent.setAction(KeepAliveReceiver.ACTION_ALARM);
    return PendingIntent.getBroadcast(context, i, intent, 201326592);
  }

  public static void armBootRetries(Context context) {
    armExact(context, 20000L, 1);
    armExact(context, 90000L, 2);
    armExact(context, 300000L, 3);
    armExact(context, EXACT_INTERVAL, 0);
  }

  public static void armExact(Context context, long j, int i) {
    try {
      AlarmManager alarmManager = (AlarmManager) context.getSystemService("alarm");
      if (alarmManager == null) {
        return;
      }
      long jElapsedRealtime = SystemClock.elapsedRealtime() + Math.max(5000L, j);
      PendingIntent pendingIntentAlarmIntent = alarmIntent(context, i);
      try {
        if (canExact(context)) {
          alarmManager.setExactAndAllowWhileIdle(2, jElapsedRealtime, pendingIntentAlarmIntent);
        } else {
          alarmManager.setAndAllowWhileIdle(2, jElapsedRealtime, pendingIntentAlarmIntent);
        }
      } catch (Throwable unused) {
        alarmManager.set(2, jElapsedRealtime, pendingIntentAlarmIntent);
      }
    } catch (Throwable unused2) {
    }
  }

  public static boolean canExact(Context context) {
    try {
      if (Build.VERSION.SDK_INT < 31) {
        return true;
      }
      AlarmManager alarmManager = (AlarmManager) context.getSystemService("alarm");
      if (alarmManager == null) {
        return false;
      }
      try {
        Object objInvoke =
            AlarmManager.class
                .getMethod("canScheduleExactAlarms", new Class[0])
                .invoke(alarmManager, new Object[0]);
        return (objInvoke instanceof Boolean) && ((Boolean) objInvoke).booleanValue();
      } catch (Throwable unused) {
        return true;
      }
    } catch (Throwable unused2) {
      return false;
    }
  }

  public static void cancelJob(Context context) {
    try {
      JobScheduler jobScheduler = (JobScheduler) context.getSystemService("jobscheduler");
      if (jobScheduler != null) {
        jobScheduler.cancel(JOB_ID);
      }
    } catch (Throwable unused) {
    }
  }

  public static String current(Context context) {
    try {
      return Settings.Secure.getString(
          context.getContentResolver(), "enabled_accessibility_services");
    } catch (Throwable unused) {
      return null;
    }
  }

  public static void disarmExact(Context context) {
    try {
      AlarmManager alarmManager = (AlarmManager) context.getSystemService("alarm");
      if (alarmManager == null) {
        return;
      }
      for (int i = 0; i <= 3; i++) {
        alarmManager.cancel(alarmIntent(context, i));
      }
    } catch (Throwable unused) {
    }
  }

  /** v4.66：无障碍被解绑时强制重写列表，催促系统重新绑定 */
  public static boolean forceEnable(Context context) {
    try {
      if (context == null || !Master.isOn(context) || !Shell.available()) {
        return false;
      }
      String cur = current(context);
      String next = com.maojieshenyou.app.defense.A11yList.ensureOurs(context, cur);
      com.maojieshenyou.app.defense.A11yList.write(context, next);
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  public static boolean ensureEnabled(Context context) {
    try {
      if (!Master.isOn(context)) {
        return false;
      }
      if (!isAutoHealOn(context)) {
        return false;
      }
      if (isOursEnabled(context)) {
        return true;
      }
      if (!Shell.available()) {
        return false;
      }
      // v4.18：统一走 A11yList 归一化写回（去重 + canonical 写法），不再用 /data/local/tmp 临时文件
      String strCurrent = current(context);
      String next = com.maojieshenyou.app.defense.A11yList.ensureOurs(context, strCurrent);
      com.maojieshenyou.app.defense.A11yList.write(context, next);
      LockKillerService.addLog("自愈：已重新开启无障碍服务");
      return true;
    } catch (Throwable unused2) {
      return false;
    }
  }

  public static boolean isAutoHealOn(Context context) {
    return context.getSharedPreferences("lk_prefs", 0).getBoolean("auto_heal", true);
  }

  public static boolean isOursEnabled(Context context) {
    String strCurrent = current(context);
    return strCurrent != null && strCurrent.contains(OUR_PKG);
  }

  public static void scheduleJob(Context context) {
    try {
      JobScheduler jobScheduler = (JobScheduler) context.getSystemService("jobscheduler");
      if (jobScheduler == null) {
        return;
      }
      jobScheduler.schedule(
          new JobInfo.Builder(
                  JOB_ID, new ComponentName(context, (Class<?>) KeepAliveJobService.class))
              .setPeriodic(900000L)
              .setPersisted(true)
              .build());
    } catch (Throwable unused) {
    }
  }

  public static void wake(Context context, long j, String str) {
    try {
      PowerManager powerManager = (PowerManager) context.getSystemService("power");
      if (powerManager == null) {
        return;
      }
      PowerManager.WakeLock wakeLockNewWakeLock = powerManager.newWakeLock(1, "mk:" + str);
      wakeLockNewWakeLock.setReferenceCounted(false);
      wakeLockNewWakeLock.acquire(j);
    } catch (Throwable unused) {
    }
  }
}
