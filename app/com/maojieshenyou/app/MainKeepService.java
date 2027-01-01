package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/** 神游安全 · MainKeepService。 */
public class MainKeepService extends Service {
  static final String CHANNEL = "mk_core";
  static final int NOTI_ID = 2;
  private BroadcastReceiver pairReceiver;
  private BroadcastReceiver pkgReceiver;

  private Notification buildNotification() {
    boolean wifi = false;
    try {
      wifi = Cap.hasWifiAdb();
    } catch (Throwable ignored) {
    }
    Intent target;
    String title;
    String text;
    title = "神游安全 · 主进程守护中";
    text = "双进程互保 · 每 9 秒巡检";
    target = new Intent(this, (Class<?>) MainActivity.class);
    PendingIntent activity = PendingIntent.getActivity(this, 0, target, 201326592);
    Notification.Builder builder =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL)
            : new Notification.Builder(this);
    builder
        .setContentTitle(title)
        .setContentText(text)
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setContentIntent(activity)
        .setOngoing(true);

    return builder.build();
  }

  static void ensure(Context context) {
    if (Master.isOn(context)) {
      try {
        Intent intent = new Intent(context, (Class<?>) MainKeepService.class);
        if (Build.VERSION.SDK_INT >= 26) {
          context.startForegroundService(intent);
        } else {
          context.startService(intent);
        }
      } catch (Throwable th) {
        Log.w("LKKiller", "MainKeepService.ensure 失败: " + th);
      }
    }
  }

  void createChannel() {
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel notificationChannel = new NotificationChannel(CHANNEL, "神游安全 · 主进程", 2);
      notificationChannel.setShowBadge(false);
      NotificationManager notificationManager =
          (NotificationManager) getSystemService(NotificationManager.class);
      if (notificationManager != null) {
        notificationManager.createNotificationChannel(notificationChannel);
      }
    }
  }

  @Override // android.app.Service
  public void onDestroy() {
    alive = false;
    try {
      pullHandler.removeCallbacks(guardPull);
    } catch (Throwable ignored) {
    }
    try {
      if (sm != null) sm.unregisterListener(shakeListener);
    } catch (Throwable ignored) {
    }
    try {
      if (pairReceiver != null) unregisterReceiver(pairReceiver);
    } catch (Throwable ignored) {
    }
    try {
      if (liteReceiver != null) unregisterReceiver(liteReceiver);
    } catch (Throwable ignored) {
    }
    try {
      if (pkgReceiver != null) unregisterReceiver(pkgReceiver);
    } catch (Throwable ignored) {
    }
    pairReceiver = null;
    liteReceiver = null;
    pkgReceiver = null;
    // 服务被系统重建/重启时不要摘球；否则 AMS 重建进程会让悬浮球一闪一闪。
    // 用户关闭悬浮球或总开关休眠时，Master/toggleBall 会显式调用 BallOverlay.hide()。
    super.onDestroy();
  }

  /** v5.04：通知里回复配对码后，自动发现端口并配对 */
  static void pairWithCode(final Context c, final String code) {
    PairNotify.progress(c, "正在发现配对/调试端口…");
    PairDiscovery.discover(
        c,
        new PairDiscovery.Callback() {
          @Override
          public void onReady(final String host, final int pairPort, final int debugPort) {
            Bg.run(
                    new Runnable() {
                      public void run() {
                        final String out =
                            NativeAdbBridge.pairAndConnect(host, pairPort, code, debugPort);
                        if (out != null && (out.contains("uid=") || out.contains("pair-ok"))) {
                          PairNotify.result(c, "配对成功\n" + out.trim(), true);
                        } else {
                          PairNotify.result(
                              c,
                              "失败["
                                  + NativeAdbBridge.lastStage()
                                  + "]："
                                  + NativeAdbBridge.lastError(),
                              false);
                        }
                      }
                    });
          }

          @Override
          public void onError(String msg) {
            PairNotify.result(c, msg, false);
          }
        });
  }

  @Override // android.app.Service
  public IBinder onBind(Intent intent) {
    return null;
  }

  // v11.3：摇一摇搬到常驻服务，不再依赖无障碍服务
  public static volatile boolean alive = false;
  private android.hardware.SensorManager sm;
  private android.hardware.Sensor acc;
  private float lastX, lastY, lastZ;
  private long lastUpdate = 0L;
  private int shakeHits = 0;
  private long shakeWindow = 0L, lastShakeAt = 0L, lastShakePeakAt = 0L;

  private final android.hardware.SensorEventListener shakeListener =
      new android.hardware.SensorEventListener() {
        @Override
        public void onAccuracyChanged(android.hardware.Sensor sensor, int i) {}

        @Override
        public void onSensorChanged(android.hardware.SensorEvent e) {
          try {
            // 不再因为无障碍服务存在就直接放弃：无障碍传感器可能掉线/未注册。
            // 两个监听器共用 claimShake()，避免重复触发。
            if (!Master.isOn(MainKeepService.this)) return;
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastUpdate < 50) return;
            float x = e.values[0], y = e.values[1], z = e.values[2];
            if (lastUpdate == 0L || now - lastUpdate > 1000L) {
              lastUpdate = now;
              lastX = x;
              lastY = y;
              lastZ = z;
              shakeHits = 0;
              lastShakePeakAt = 0L;
              return;
            }
            lastUpdate = now;
            float ddx = x - lastX, ddy = y - lastY, ddz = z - lastZ;
            float speed = (float) Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
            boolean on = getSharedPreferences("lk_prefs", 0).getBoolean("shake_trigger", true);
            int lv = getSharedPreferences("lk_prefs", 0).getInt("shake_level", LockKillerService.SHAKE_LEVEL_DEFAULT);
            if (on && speed > LockKillerService.thresholdForLevel(lv)) {
              if (now - shakeWindow > LockKillerService.SHAKE_WINDOW_MS) {
                shakeWindow = now;
                shakeHits = 0;
                lastShakePeakAt = 0L;
              }
              // 按峰值计数；峰值之间的低幅采样不再清零整个窗口。
              if (now - lastShakePeakAt >= LockKillerService.SHAKE_PEAK_GAP_MS) {
                lastShakePeakAt = now;
                shakeHits++;
                android.util.Log.i("LKKiller", "摇一摇(Keep) 命中 " + shakeHits + "/" + LockKillerService.SHAKE_HITS_REQUIRED + " Δ="
                    + (int) speed);
                if (shakeHits >= LockKillerService.SHAKE_HITS_REQUIRED && now - lastShakeAt > LockKillerService.SHAKE_COOLDOWN_MS) {
                  lastShakeAt = now;
                  shakeHits = 0;
                  lastShakePeakAt = 0L;
                  if (LockKillerService.claimShake(now)) {
                    LockKillerService.handleShake(MainKeepService.this);
                  }
                }
              }
            } else if (shakeHits > 0 && now - shakeWindow > LockKillerService.SHAKE_WINDOW_MS) {
              shakeHits = 0;
              lastShakePeakAt = 0L;
            }
            lastX = x;
            lastY = y;
            lastZ = z;
          } catch (Throwable ignored) {
          }
        }
      };

  private android.content.BroadcastReceiver liteReceiver;

  private void registerLiteReceiver() {
    if (liteReceiver != null) return;
    try {
      liteReceiver =
          new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context context, Intent intent) {
              try {
                String t = intent.getStringExtra("token");
                String want = "";
                try {
                  java.io.File f = new java.io.File(getFilesDir(), "lite_token");
                  if (f.exists()) {
                    java.io.FileInputStream in = new java.io.FileInputStream(f);
                    byte[] b = new byte[64];
                    int n = in.read(b);
                    in.close();
                    want = n > 0 ? new String(b, 0, n).trim() : "";
                  }
                } catch (Throwable ignored) {
                }
                android.util.Log.i(
                    "LKKiller",
                    "main lite broadcast action="
                        + intent.getAction()
                        + " tokenOK="
                        + (want.length() > 0 && want.equals(t)));
                if (want.isEmpty() || !want.equals(t)) return;
                LockKillerService s = LockKillerService.instance;
                if (s != null) s.triggerAll("lite 音量键");
              } catch (Throwable ignored) {
              }
            }
          };
      android.content.IntentFilter f =
          new android.content.IntentFilter("com.maojieshenyou.app.LITE_TRIGGER");
      if (android.os.Build.VERSION.SDK_INT >= 33) {
        registerReceiver(liteReceiver, f, android.content.Context.RECEIVER_EXPORTED);
      } else {
        registerReceiver(liteReceiver, f);
      }
    } catch (Throwable ignored) {
    }
  }

  private void registerPkgReceiver() {
    if (pkgReceiver != null) return;
    try {
      pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
          try {
            if (!Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())) return;
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            android.net.Uri d = intent.getData();
            String pkg = d == null ? null : d.getSchemeSpecificPart();
            if (pkg == null || pkg.isEmpty()) return;
            boolean removed = Whitelist.removeUser(MainKeepService.this, pkg);
            LockKillerService.invalidateEntries();
            if (removed) LockKillerService.addLog("白名单：已移除已卸载应用 " + pkg);
          } catch (Throwable ignored) {}
        }
      };
      IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
      f.addDataScheme("package");
      if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED);
      } else {
        registerReceiver(pkgReceiver, f);
      }
    } catch (Throwable ignored) {}
  }

  private void startForegroundCompat(Notification n) {
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      } else {
        startForeground(NOTI_ID, n);
      }
    } catch (Throwable t) {
      Log.e("LKKiller", "MainKeepService startForegroundCompat failed: " + t);
    }
  }

  public void onCreate() {
    super.onCreate();
    try { createChannel(); startForegroundCompat(buildNotification()); } catch (Throwable ignored) {}
    try { WallpaperGuard.ensureBaseline(this); } catch (Throwable ignored) {}
    try { UninstallLock.ensure(this); } catch (Throwable ignored) {}
    try { Shell.init(this); } catch (Throwable ignored) {}
    Cap.init(this);
    try {
      Shell.init(this);
    } catch (Throwable ignored) {
    }
    try {
      UiWatchdog.start(this);
    } catch (Throwable ignored) {
    }
    try {
      Bg.run("lk-counter-init", new Runnable() { public void run() {
      try { com.maojieshenyou.app.defense.CounterBootstrap.init(MainKeepService.this); } catch (Throwable ignored) {}
    }});
    } catch (Throwable ignored) {
    }
    alive = true;
    try {
      CrashHandler.install(this);
    } catch (Throwable ignored) {
    }
    try {
      Bg.run(
          "restore-panel-disabled",
          new Runnable() {
            public void run() {
              try {
                SelfGuard.restorePanelDisabled(MainKeepService.this);
              } catch (Throwable ignored) {
              }
            }
          });
    } catch (Throwable ignored) {
    }
    try {
      if (getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall", false)) {
        stopSelf();
        return;
      }
    } catch (Throwable ignored) {
    }
    if (!Master.isOn(this)) {
      Log.i("LKKiller", "总开关休眠中，MainKeepService 直接退出（不注册任何监听）");
      stopSelf();
      return;
    }
    try {
      registerLiteReceiver();
    } catch (Throwable ignored) {
    }
    try {
      registerPkgReceiver();
    } catch (Throwable ignored) {
    }
    Bg.run("lk-selfheal", 
            new Runnable() {
              public void run() {
                try {
                  SelfHeal.tick(MainKeepService.this);
                } catch (Throwable ignored) {
                }
              }
            });
    Bg.run("lk-gate-ensure", 
            new Runnable() {
              public void run() {
                try {
                  ShellGate.ensure(MainKeepService.this);
                } catch (Throwable ignored) {
                }
              }
            });
    try {
      sm =
          (android.hardware.SensorManager) getSystemService(android.content.Context.SENSOR_SERVICE);
      if (sm != null) {
        acc = sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER);
        if (acc != null)
          sm.registerListener(shakeListener, acc, android.hardware.SensorManager.SENSOR_DELAY_GAME);
        android.util.Log.i("LKKiller", "摇一摇(Keep) 传感器=" + (acc != null));
      }
    } catch (Throwable ignored) {
    }
    createChannel();
    try {
      pairReceiver = new PairReplyReceiver();
      IntentFilter f = new IntentFilter(PairReplyReceiver.ACTION);
      if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(pairReceiver, f, Context.RECEIVER_NOT_EXPORTED);
      } else {
        registerReceiver(pairReceiver, f);
      }
    } catch (Throwable t) {
      Log.w("LKKiller", "register pair receiver failed: " + t);
    }
    boolean z = true;
    if (!Master.isOn(this)) {
      Log.i("LKKiller", "总开关休眠中，MainKeepService 不启动");
      try {
        startForegroundCompat(buildNotification());
        stopForeground(true);
      } catch (Throwable unused) {
      }
      stopSelf();
      return;
    }
    try {
      startForegroundCompat(buildNotification());
    } catch (Throwable th) {
      Log.w("LKKiller", "MainKeepService startForeground failed: " + th);
      z = false;
    }
    try {
      if (z && getSharedPreferences("lk_prefs", 0).getBoolean("ball", true)) {
        BallOverlay.show(this);
      }
    } catch (Throwable ignored) {
    }
    if (!z) {
      // v11.3：后台启动时 FGS 会被拒，降级为普通常驻通知，服务继续跑
      Crash.mark("MainKeepService 前台身份失败，降级保活");
      try {
        android.app.NotificationManager nm =
            (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTI_ID, buildNotification());
      } catch (Throwable ignored) {}
    } else {
      Log.i("LKKiller", "MainKeepService onCreate, foreground=" + z + "（主进程升为 fg-service）");
    }
  }

  /** 同 uid 进程，直接读 /proc 判断守护进程是否活着（不依赖 shell）。 */
  private boolean guardProcAlive() {
    try {
      java.io.File[] ps = new java.io.File("/proc").listFiles();
      if (ps == null) return false;
      for (java.io.File d : ps) {
        String n = d.getName();
        if (n.isEmpty() || !Character.isDigit(n.charAt(0))) continue;
        try {
          java.io.FileInputStream in = new java.io.FileInputStream(new java.io.File(d, "cmdline"));
          byte[] b = new byte[128];
          int k = in.read(b);
          in.close();
          if (k <= 0) continue;
          String cmd = new String(b, 0, k, "UTF-8").replace("\u0000", "").trim();
          if (cmd.equals("com.maojieshenyou.app:guard")) return true;
        } catch (Throwable ignored) {}
      }
    } catch (Throwable ignored) {}
    return false;
  }

  private final android.os.Handler pullHandler = new android.os.Handler(android.os.Looper.getMainLooper());
  private final Runnable guardPull = new Runnable() {
    @Override public void run() {
      Bg.run("lk-guard-pull", new Runnable() { public void run() {
      try {
        if (Master.isOn(MainKeepService.this) && !guardProcAlive()) {
          if (Shell.availableFast() || RootShell.isAvailable()) {
            Shell.run("am start-foreground-service -n " + getPackageName() + "/.GuardService || am start-service -n " + getPackageName() + "/.GuardService");
          } else {
            Intent gi = new Intent(MainKeepService.this, GuardService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(gi); else startService(gi);
          }
        }
      } catch (Throwable ignored) {}
      // v11.3：守护进程通知由主进程代发，保证通知栏能看到第二条
      try {
        boolean alive = guardProcAlive();
        android.app.NotificationManager nm =
            (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
          if (alive) {
            android.app.Notification n =
                new android.app.Notification.Builder(MainKeepService.this, "mk_guard")
                    .setContentTitle("神游安全 · 守护进程运行中")
                    .setContentText("9 秒互拉主进程 · 防强杀")
                    .setSmallIcon(android.R.drawable.ic_lock_lock)
                    .setOngoing(true)
                    .build();
            nm.notify(3, n);
          } else {
            nm.cancel(3);
          }
        }
      } catch (Throwable ignored) {}
      }});
      if (alive) pullHandler.postDelayed(guardPull, 15000L);
    }
  };

  @Override
  public int onStartCommand(Intent intent, int i, int i2) {
    if (intent != null && "com.maojieshenyou.app.SHOW_PANEL".equals(intent.getAction())) {
      try {
        PanelOverlay.openInApp(this);
      } catch (Throwable ignored) {
      }
    }
    if (Master.isOn(this)) {
      // 关键：每次 startForegroundService 后都必须在 5s 内 startForeground，
      // 否则系统抛 ForegroundServiceDidNotStartInTimeException 崩溃（v4.0 遗留 bug）
      try {
        createChannel();
        startForegroundCompat(buildNotification());
        if (getSharedPreferences("lk_prefs", 0).getBoolean("ball", true)) {
          BallOverlay.show(this);
        }
      } catch (Throwable th) {
        Log.w("LKKiller", "onStartCommand startForeground failed: " + th);
      }
      pullHandler.removeCallbacks(guardPull);
      pullHandler.postDelayed(guardPull, 1000L);
      return 1;
    }
    try {
      createChannel();
      startForegroundCompat(buildNotification());
      stopForeground(true);
    } catch (Throwable unused) {
    }
    stopSelf();
    pullHandler.removeCallbacks(guardPull);
    return START_STICKY;
  }
}
