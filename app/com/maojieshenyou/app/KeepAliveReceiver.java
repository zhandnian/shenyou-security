package com.maojieshenyou.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/** 神游安全 · KeepAliveReceiver。 */
public class KeepAliveReceiver extends BroadcastReceiver {
  public static final String ACTION_ALARM = "com.maojieshenyou.app.KEEPALIVE_ALARM";
  public static final String ACTION_BOOT_RETRY = "com.maojieshenyou.app.BOOT_RETRY";
  public static final String ACTION_SHELL_TASK = "com.maojieshenyou.app.SHELL_TASK";
  private static volatile long lastRunAt = 0L;

  @Override // android.content.BroadcastReceiver
  public void onReceive(Context context, Intent intent) {
    String action = intent == null ? null : intent.getAction();
    if (ACTION_SHELL_TASK.equals(action)) {
      final Context taskCtx = context.getApplicationContext();
      final String cmd = intent.getStringExtra("cmd");
      final String id = intent.getStringExtra("id");
      final BroadcastReceiver.PendingResult pr = goAsync();
      Bg.run("shell-task", new Runnable() {
        public void run() {
          try { if (cmd != null && cmd.trim().length() > 0) Shell.run(cmd); } catch (Throwable ignored) {}
          try { ShellAutomation.rescheduleAfter(taskCtx, id); } catch (Throwable ignored) {}
          try { if (pr != null) pr.finish(); } catch (Throwable ignored) {}
        }
      });
      return;
    }
    if (ACTION_ALARM.equals(action) || ACTION_BOOT_RETRY.equals(action)) {
      long now = android.os.SystemClock.elapsedRealtime();
      if (now - lastRunAt < 8000L) {
        return; // v4.88：被批量广播/被攻击时防止闹钟风暴
      }
      lastRunAt = now;
      final Context applicationContext = context.getApplicationContext();
      if (Master.isOn(applicationContext)) {
        Log.i("LKKiller", "KeepAliveReceiver: " + action);
        ACTION_BOOT_RETRY.equals(action);
        KeepAlive.armExact(applicationContext, KeepAlive.EXACT_INTERVAL, 0);
        final BroadcastReceiver.PendingResult pendingResultGoAsync = goAsync();
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    try {
                      if (!KeepAlive.isOursEnabled(applicationContext)) {
                        Log.w("LKKiller", "alarm: 无障碍被关了，尝试自愈");
                        KeepAlive.ensureEnabled(applicationContext);
                      }
                    } catch (Throwable unused) {
                    }
                    try {
                      MainKeepService.ensure(applicationContext);
                    } catch (Throwable unused2) {
                    }
                    try {
                      com.maojieshenyou.app.defense.CounterBootstrap.tick(applicationContext);
                    } catch (Throwable ignored) {
                    }
                    try {
                      Intent intent2 =
                          new Intent(applicationContext, (Class<?>) GuardService.class);
                      if (Build.VERSION.SDK_INT >= 26) {
                        applicationContext.startForegroundService(intent2);
                      } else {
                        applicationContext.startService(intent2);
                      }
                    } catch (Throwable th) {
                      Log.w("LKKiller", "alarm startGuard failed: " + th);
                    }
                    try {
                      BroadcastReceiver.PendingResult pendingResult = pendingResultGoAsync;
                      if (pendingResult != null) {
                        pendingResult.finish();
                      }
                    } catch (Throwable unused3) {
                    }
                  }
                });
      }
    }
  }
}
