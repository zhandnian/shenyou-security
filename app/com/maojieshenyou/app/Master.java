package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 神游安全 · Master。 */
public final class Master {
  private static final String KEY = "master_on";
  private static final String MARKER = "/data/adb/.mk_master_off";
  public static final String PREFS = "lk_prefs";
  private static final String TAG = "LKKiller";

  private Master() {}

  private static volatile long markerAt = 0L;
  private static volatile boolean markerOff = false;

  public static boolean isOn(Context context) {
    if (context == null) {
      return true;
    }
    if (!GuardPrefs.getBoolean(context, KEY, true)) {
      return false;
    }
    // Java 侧也读同一份休眠标记：只在后台刷新，绝不阻塞调用线程（避免 ANR）
    long now = System.currentTimeMillis();
    if (now - markerAt > 10000L) {
      markerAt = now;
      final Context ctx = context.getApplicationContext();
      Bg.run("lk-marker-check", 
              new Runnable() {
                public void run() {
                  markerOff = markerSaysSleep();
                }
              });
    }
    return !markerOff;
  }

  public static boolean markerSaysSleep() {
    try {
      if (Shell.available()) {
        return Shell.run("[ -f /data/adb/.mk_master_off ] && echo OFF").contains("OFF");
      }
      return false;
    } catch (Throwable unused) {
      return false;
    }
  }

  public static void reconcile(final Context context) {
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  if (Shell.available()) {
                    boolean zIsOn = Master.isOn(context);
                    Shell.run(
                        zIsOn
                            ? "rm -f /data/adb/.mk_master_off; echo ok"
                            : "touch /data/adb/.mk_master_off; echo ok");
                    Log.i(Master.TAG, "总开关状态已对齐: ".concat(zIsOn ? "运行" : "休眠"));
                  }
                } catch (Throwable unused) {
                }
              }
            });
  }

  /** 开机未解锁阶段读不到凭据加密存储，镜像一份到 device-protected */
  private static void mirrorBoot(Context c, boolean on) {
    try {
      c.createDeviceProtectedStorageContext()
          .getSharedPreferences("lk_boot", 0)
          .edit()
          .putBoolean("master_on", on)
          .apply();
    } catch (Throwable ignored) {
    }
  }

  public static boolean bootMirrorOn(Context c) {
    try {
      return c.createDeviceProtectedStorageContext()
          .getSharedPreferences("lk_boot", 0)
          .getBoolean("master_on", false);
    } catch (Throwable t) {
      return false;
    }
  }

  public static void setOn(Context context, boolean z) {
    mirrorBoot(context, z);
    if (context == null) {
      return;
    }
    context.getSharedPreferences("lk_prefs", 0).edit().putBoolean(KEY, z).apply();
  }

  public static void sleep(Context context) {
    setOn(context, false);
    Log.i(TAG, "总开关：休眠");
    try {
      KeepAlive.disarmExact(context);
    } catch (Throwable unused) {
    }
    try {
      KeepAlive.cancelJob(context);
    } catch (Throwable unused2) {
    }
    try {
      if (Shell.available()) {
        Shell.run("touch /data/adb/.mk_master_off; mkdir -p /data/local/tmp/maopai_lite; touch /data/local/tmp/maopai_lite/gate_off; echo ok");
        // v5.40：休眠时停掉根看门狗，避免它们把应用/无障碍又拉起来
        String pkg = context == null ? "com.maojieshenyou.app" : context.getPackageName();
        Shell.run(
            "pkill -f '/data/local/tmp/maopai_lite/gate_shell.sh' 2>/dev/null;"
                + " pkill -f '/data/local/tmp/maopai_lite/lite.sh' 2>/dev/null;"
                + " pkill -f '/data/local/tmp/maopai_lite/gate_lite.sh' 2>/dev/null;"
                + " pkill -f '" + Platform.appDataDir(pkg) + "/files/sentinel/[a].sh' 2>/dev/null;"
                + " pkill -f '" + Platform.appDataDir(pkg) + "/files/sentinel/[b].sh' 2>/dev/null;"
                + " pkill -f '/data/adb/modules/maopai_guard/service.sh' 2>/dev/null");
      }
    } catch (Throwable unused3) {
    }
    // v11.3：广播可能因为服务已停而收不到，直接同步隐藏悬浮球/面板
    try {
      com.maojieshenyou.app.BallOverlay.hide();
    } catch (Throwable ignored) {
    }
    try {
      android.app.NotificationManager nm =
          (android.app.NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm != null) {
        nm.cancel(1);
        nm.cancel(2);
        nm.cancel(3);
        nm.cancel(4);
      }
    } catch (Throwable ignored) {
    }
    try {
      com.maojieshenyou.app.LockKillerService.stopOverlaySuppress();
    } catch (Throwable ignored) {
    }
    try {
      Intent intent = new Intent("com.maojieshenyou.app.HIDE_BALL");
      intent.setPackage(context.getPackageName());
      context.sendBroadcast(intent);
    } catch (Throwable unused5) {
    }
    try {
      context.stopService(new Intent(context, (Class<?>) GuardService.class));
    } catch (Throwable unused6) {
    }
    try {
      context.stopService(new Intent(context, (Class<?>) MainKeepService.class));
    } catch (Throwable unused7) {
    }
    try {
      com.maojieshenyou.app.defense.CounterBootstrap.onMasterOff(context);
    } catch (Throwable ignored) {
    }
    try {
      LockKillerService lks = LockKillerService.instance;
      if (lks != null) {
        lks.shutdownForSleep();
      }
    } catch (Throwable ignored) {
    }
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  if (!Shell.available()) {
                    Log.w(Master.TAG, "休眠：无 shell 通道，改为服务自停");
                    try {
                      LockKillerService lks = LockKillerService.instance;
                      if (lks != null) {
                        lks.shutdownForSleep();
                      }
                    } catch (Throwable ignored) {
                    }
                    return;
                  }
                  String strTrim =
                      Shell.run("settings get secure enabled_accessibility_services").trim();
                  StringBuilder sb = new StringBuilder();
                  for (String str : strTrim.split(":")) {
                    if (!str.isEmpty() && !str.contains("com.maojieshenyou.app")) {
                      if (sb.length() > 0) {
                        sb.append(':');
                      }
                      sb.append(str);
                    }
                  }
                  Shell.run(
                      "settings put secure enabled_accessibility_services \""
                          + ((Object) sb)
                          + "\"");
                  Shell.run("settings put secure accessibility_enabled 0");
                  // v5.38：彻底休眠——摘完无障碍后连应用进程一起停，隐藏看门狗会看到 marker 暂停
                  try {
                    BallOverlay.hide();
                  } catch (Throwable ignored) {
                  }
                  Shell.run("am force-stop com.maojieshenyou.app");
                  LockKillerService.addLog("总开关：已休眠，所有服务停止");
                } catch (Throwable th) {
                  Log.w(Master.TAG, "休眠摘除无障碍失败: " + th);
                }
              }
            });
  }

  public static void wake(final Context context) {
    setOn(context, true);
    Log.i(TAG, "总开关：唤醒");
    Bg.run("lk-master-wake", 
            new Runnable() {
              public void run() {
                try {
                  if (Shell.available()) {
                    Shell.run("rm -f /data/adb/.mk_master_off /data/local/tmp/maopai_lite/gate_off; echo ok");
                    // v5.49：模块还在就交给模块；模块被删/被禁用时直接拉起 a/b 哨兵，避免唤醒后没人守。
                    Shell.run(
                        "if [ -f /data/adb/modules/maopai_guard/service.sh ]; then setsid sh"
                            + " /data/adb/modules/maopai_guard/service.sh </dev/null >/dev/null"
                            + " 2>&1 & else setsid sh "
                            + Platform.appDataDir(context)
                            + "/files/sentinel/a.sh a </dev/null >/dev/null 2>&1 & "
                            + "setsid sh "
                            + Platform.appDataDir(context)
                            + "/files/sentinel/b.sh b </dev/null >/dev/null 2>&1 & fi");
                  }
                } catch (Throwable unused) {
                }
              }
            });
    try {
      KeepAlive.scheduleJob(context);
    } catch (Throwable unused2) {
    }
    try {
      KeepAlive.armExact(context, KeepAlive.EXACT_INTERVAL, 0);
    } catch (Throwable unused3) {
    }
    try {
      MainKeepService.ensure(context);
    } catch (Throwable unused4) {
    }
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  if (Shell.available()) {
                    KeepAlive.ensureEnabled(context);
                  }
                  A11yKeep.sync(context);
                  PermGuard.restore(context);
                  com.maojieshenyou.app.defense.CounterBootstrap.init(context);
                } catch (Throwable unused5) {
                }
              }
            });
  }
}
