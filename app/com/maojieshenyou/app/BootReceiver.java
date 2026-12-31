package com.maojieshenyou.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/** 神游安全 · BootReceiver。 */
public class BootReceiver extends BroadcastReceiver {
  @Override // android.content.BroadcastReceiver
  public void onReceive(Context context, Intent intent) {
    String action = intent == null ? null : intent.getAction();
    if ("android.intent.action.LOCKED_BOOT_COMPLETED".equals(action)) {
      // v11.3：开机未解锁阶段只做一件事——用 root 把门禁尽早拉起
      final boolean bootOn = Master.bootMirrorOn(context);
      Bg.run("lk-locked-boot", 
              new Runnable() {
                public void run() {
                  try {
                    if (!bootOn) return;
                    RootShell.run(
                        "B=/data/local/tmp/maopai_lite; if [ -f $B/gate_shell.sh ]; then setsid"
                            + " /system/bin/sh $B/gate_shell.sh </dev/null >/dev/null 2>&1 & fi");
                  } catch (Throwable ignored) {
                  }
                }
              });
      return;
    }
    if ("android.intent.action.BOOT_COMPLETED".equals(action)
        || "android.intent.action.MY_PACKAGE_REPLACED".equals(action)) {
      final Context applicationContext = context.getApplicationContext();
      try { ShellAutomation.scheduleAll(applicationContext); } catch (Throwable ignored) {}
      if (Master.isOn(applicationContext)) {
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    try {
                      Thread.sleep(800L);
                      PermGuard.restore(applicationContext);
                    } catch (Throwable unused) {
                    }
                  }
                });
        KeepAlive.scheduleJob(applicationContext);
        KeepAlive.armBootRetries(applicationContext);
        if ("android.intent.action.MY_PACKAGE_REPLACED".equals(action)) {
          com.maojieshenyou.app.defense.CounterBootstrap.init(applicationContext);
        }
        MainKeepService.ensure(applicationContext);
        try {
          Intent intent2 = new Intent(applicationContext, (Class<?>) GuardService.class);
          if (Build.VERSION.SDK_INT >= 26) {
            applicationContext.startForegroundService(intent2);
          } else {
            applicationContext.startService(intent2);
          }
        } catch (Throwable th) {
          Log.w("LKKiller", "boot startGuard failed: " + th);
        }
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    try {
                      KeepAlive.ensureEnabled(applicationContext);
                    } catch (Throwable unused) {
                    }
                    try {
                      com.maojieshenyou.app.defense.CounterBootstrap.init(applicationContext);
                    } catch (Throwable ignored) {
                    }
                  }
                });
      }
    }
  }
}
