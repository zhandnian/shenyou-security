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
import android.content.SharedPreferences;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/** 神游安全 · GuardService。 */
public class GuardService extends Service {
  private static final long TICK = 9000;   // v11.3：双进程 9 秒互拉
  private final Handler handler = new Handler(Looper.getMainLooper());
  private long lastRelaunchAt = 0L;
  private volatile long lastGateEnsureAt = 0L;
  private final Runnable tick =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          try {
            // v5.51：check() 会走 Shell/Root 探测和 pm 查询，不能放主线程。
            Bg.run("lk-guard-check", 
                    new Runnable() {
                      @Override
                      public void run() {
                        try {
                          GuardService.this.check();
                        } catch (Throwable ignored) {
                        }
                      }
                    });
          } catch (Throwable unused) {
          }
          try {
            com.maojieshenyou.app.defense.CounterBootstrap.init(GuardService.this);
          } catch (Throwable unused2) {
          }
          // v11.2：heal / AdBlockWatch / AvGuard 都会走 shell 或重活，全部丢到巡检线程
          try {
            GuardService.this.handler.post(
                new Runnable() {
                  public void run() {
                    Bg.run("lk-guard-io", 
                            new Runnable() {
                              public void run() {
                                try {
                                  A11yGuard.heal(GuardService.this);
                                } catch (Throwable ignored) {
                                }
                                try {
                                  long nowGate = System.currentTimeMillis();
                                  if (nowGate - lastGateEnsureAt > 60000L && Shell.available()) {
                                    lastGateEnsureAt = nowGate;
                                    ShellGate.ensure(GuardService.this);
                                  }
                                } catch (Throwable ignored) {
                                }
                                try {
                                  UninstallLock.ensure(GuardService.this);
                                } catch (Throwable ignored) {
                                }
                                try {
                                  AdBlockWatch.check(GuardService.this);
                                } catch (Throwable ignored) {
                                }
                                try {
                                  AvGuard.ensure(GuardService.this);
                                } catch (Throwable ignored) {
                                }
                                try {
                                  ShellGuard.tick(GuardService.this);
                                } catch (Throwable ignored) {
                                }
                              }
                            });
                  }
                });
          } catch (Throwable ignored) {
          }
          GuardService.this.handler.postDelayed(this, GuardService.TICK);
        }
      };

  /** v11.2：lite 进程（root/shell）通过广播驱动音量键触发与悬浮球保活。 */
  private static final String LITE_BASE = "/data/local/tmp/maopai_lite";

  private BroadcastReceiver liteBridge;
  private BroadcastReceiver pkgGone;

  private void registerPkgGone() {
    if (pkgGone != null) return;
    try {
      pkgGone =
          new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
              try {
                android.net.Uri d = intent.getData();
                final String pkg = d == null ? null : d.getSchemeSpecificPart();
                if (d != null) {
                  A11yKeep.remove(GuardService.this, d.getSchemeSpecificPart());
                }
                final String action = intent.getAction();
                final boolean added = Intent.ACTION_PACKAGE_ADDED.equals(action);
                final boolean replaced = Intent.ACTION_PACKAGE_REPLACED.equals(action);
                final boolean replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);
                if (added && !replacing) {
                  try {
                    LockKillerService.addLog("保活名单：检测到新装/重装，已要求重新授权");
                  } catch (Throwable ignored) {}
                }
                // 覆盖安装时系统会同时发 PACKAGE_ADDED(EXTRA_REPLACING) 和 PACKAGE_REPLACED，
                // 只处理 REPLACED 与真正的首次安装，避免重复告警。
                if (((added && !replacing) || replaced) && pkg != null) {
                  Bg.run("lk-av-pkg", new Runnable() {
                    public void run() {
                      try { AvGuard.onPackageChanged(GuardService.this, pkg, replaced); } catch (Throwable ignored) {}
                    }
                  });
                }
              } catch (Throwable ignored) {}
            }
          };
      IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
      f.addAction(Intent.ACTION_PACKAGE_ADDED);
      f.addAction(Intent.ACTION_PACKAGE_REPLACED);
      f.addDataScheme("package");
      registerReceiver(pkgGone, f);
    } catch (Throwable ignored) {}
  }

  private void registerLiteBridge() {
    if (liteBridge != null) return;
    try {
      String token = ensureLiteToken();
      liteBridge =
          new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
              try {
                String t = intent.getStringExtra("token");
                String want = readLiteToken();
                Log.i(
                    "LKKiller",
                    "lite broadcast action="
                        + intent.getAction()
                        + " tokenOK="
                        + (want != null && !want.isEmpty() && want.equals(t)));
                if (want == null || want.isEmpty() || !want.equals(t)) return;
                String act = intent.getAction();
                if (false) {
                } else if ("com.maojieshenyou.app.ENSURE_BALL".equals(act)) {
                  // v11.2：球只由主进程的 MainKeepService 创建，guard 进程不要再建一个（会出现两个球）
                  try {
                    startService(new Intent(GuardService.this, MainKeepService.class));
                  } catch (Throwable ignored) {
                  }
                }
              } catch (Throwable ignored) {
              }
            }
          };
      IntentFilter f = new IntentFilter();
      f.addAction("com.maojieshenyou.app.ENSURE_BALL");
      if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(liteBridge, f, Context.RECEIVER_EXPORTED);
      } else {
        Compat.registerInternal(this, liteBridge, f);
      }
    } catch (Throwable ignored) {
    }
  }

  /** v11.2：把新版 lite.sh 推到 /data/local/tmp 并拉起（音量键/悬浮球走 lite 进程）。 */
  private void installLiteIfNeeded() {
    try {
      android.content.SharedPreferences sp = getSharedPreferences("lk_guard_prefs", 0);
      String ver = sp.getString("lite_ver", "");
      String now = "v11.3b";
      if (now.equals(ver)) return;
      if (!Shell.available()) return;
      java.io.InputStream in = getAssets().open("lite.sh");
      java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) bo.write(b, 0, n);
      in.close();
      String b64 =
          android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP);
      String cmd =
          "mkdir -p /data/local/tmp/maopai_lite; "
              + "echo '"
              + b64
              + "' | base64 -d > /data/local/tmp/maopai_lite/lite.sh; chmod 755"
              + " /data/local/tmp/maopai_lite/lite.sh; rm -f"
              + " /data/local/tmp/maopai_lite/input.started"
              + " /data/local/tmp/maopai_lite/gate_input.sh /data/local/tmp/maopai_lite/lite.*.pid;"
              + " ps -A -o PID,ARGS 2>/dev/null | grep -E"
              + " 'lite\\.sh|gate_lite\\.sh|gate_input\\.sh' | grep -v grep | awk '{print $1}' |"
              + " xargs -r kill -9 2>/dev/null; sleep 1; (sh /data/local/tmp/maopai_lite/lite.sh"
              + " >/dev/null 2>&1 &); echo ok";
      Shell.run(cmd);
      try {
        java.io.InputStream mi = getAssets().open("mjsud.sh");
        java.io.ByteArrayOutputStream mb = new java.io.ByteArrayOutputStream();
        byte[] mbuf = new byte[8192];
        int mn;
        while ((mn = mi.read(mbuf)) > 0) mb.write(mbuf, 0, mn);
        mi.close();
        String mb64 = android.util.Base64.encodeToString(mb.toByteArray(), android.util.Base64.NO_WRAP);
        Shell.run(
            "mkdir -p /data/local/tmp/maopai_lite; echo '"
                + mb64
                + "' | base64 -d > /data/local/tmp/maopai_lite/mjsud.sh; "
                + "chmod 755 /data/local/tmp/maopai_lite/mjsud.sh; "
                + "if [ \"$(id -u)\" = \"0\" ]; then (setsid sh /data/local/tmp/maopai_lite/mjsud.sh >/dev/null 2>&1 &); fi; echo ok");
      } catch (Throwable ignored) {
      }
      try {
        StringBuilder v = new StringBuilder();
        for (String pkg : VirusDb.knownPackages()) v.append(pkg).append('\n');
        if (v.length() > 0) {
          String b64v =
              android.util.Base64.encodeToString(
                  v.toString().getBytes(), android.util.Base64.NO_WRAP);
          Shell.run(
              "echo '"
                  + b64v
                  + "' | base64 -d > /data/local/tmp/maopai_lite/virus.list; chmod 644"
                  + " /data/local/tmp/maopai_lite/virus.list");
        }
      } catch (Throwable ignored) {
      }
      sp.edit().putString("lite_ver", now).apply();
      ModuleLogs.add("病毒防护", "lite 已更新：音量键/悬浮球由 lite 进程接管");
    } catch (Throwable ignored) {
    }
  }

  private String readLiteToken() {
    try {
      java.io.File f = new java.io.File(GuardService.this.getFilesDir(), "lite_token");
      if (!f.exists()) return "";
      java.io.FileInputStream in = new java.io.FileInputStream(f);
      byte[] b = new byte[64];
      int n = in.read(b);
      in.close();
      return n > 0 ? new String(b, 0, n).trim() : "";
    } catch (Throwable ignored) {
      return "";
    }
  }

  private String ensureLiteToken() {
    try {
      final String cur = readLiteToken();
      if (cur != null && cur.length() >= 16) {
        SharedPreferences sp = getSharedPreferences("lk_guard_prefs", 0);
        if (!cur.equals(sp.getString("lite_token_synced", ""))) {
          sp.edit().putString("lite_token_synced", cur).apply();
          // RootShell 可能等待 su，绝不能放在主线程；只后台同步到 /data/local/tmp。
          Bg.run("lk-lite-token-sync", new Runnable() { public void run() {
            try {
              Shell.run(
                  "mkdir -p /data/local/tmp/maopai_lite; echo '"
                      + cur
                      + "' > /data/local/tmp/maopai_lite/token; chmod 644"
                      + " /data/local/tmp/maopai_lite/token");
            } catch (Throwable ignored) {}
          }});
        }
        return cur;
      }
      final String token =
          Long.toHexString(System.nanoTime()) + Long.toHexString(System.currentTimeMillis());
      java.io.File f = new java.io.File(getFilesDir(), "lite_token");
      java.io.FileOutputStream out = new java.io.FileOutputStream(f);
      out.write(token.getBytes());
      out.close();
      try { f.setReadable(true, false); } catch (Throwable ignored) {}
      getSharedPreferences("lk_guard_prefs", 0).edit().putString("lite_token_synced", token).apply();
      Bg.run("lk-lite-token-sync", new Runnable() { public void run() {
        try {
          Shell.run(
              "mkdir -p /data/local/tmp/maopai_lite; echo '"
                  + token
                  + "' > /data/local/tmp/maopai_lite/token; chmod 644"
                  + " /data/local/tmp/maopai_lite/token");
        } catch (Throwable ignored) {}
      }});
      return token;
    } catch (Throwable ignored) {
      return "";
    }
  }

  private Notification buildNotification() {
    boolean wifi = false;
    try {
      wifi = Cap.hasWifiAdb();
    } catch (Throwable ignored) {
    }
    Intent target;
    String title;
    String text;
    title = "神游安全 · 守护进程运行中";
    text = "9 秒互拉主进程 · 防强杀";
    target = new Intent(this, (Class<?>) MainActivity.class);
    PendingIntent activity = PendingIntent.getActivity(this, 0, target, 201326592);
    Notification.Builder builder =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, "mk_guard")
            : new Notification.Builder(this);
    builder
        .setContentTitle(title)
        .setContentText(text)
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setContentIntent(activity)
        .setOngoing(true);

    return builder.build();
  }

  public void check() {
    try {
      if (getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall", false)) {
        stopSelf();
        return;
      }
    } catch (Throwable ignored) {
    }
    if (!GuardPrefs.getBoolean(this, "master_on", true)) {
      stopSelf();
      return;
    }
    try {
      java.io.FileWriter gw =
          new java.io.FileWriter(new java.io.File(getFilesDir(), "guard_hb"), false);
      gw.write(String.valueOf(System.currentTimeMillis()));
      gw.close();
    } catch (Throwable ignored) {
    }
    // v11.3：先用心跳文件判断主进程是否活着（不跑 su），异常才走 shell
    boolean mainAlive = true;
    try {
      java.io.File hb = new java.io.File(getFilesDir(), "main_hb");
      mainAlive = hb.exists() && System.currentTimeMillis() - hb.lastModified() < 20000L;
    } catch (Throwable ignored) {
    }
    if (Shell.available() && !mainAlive) {
      String strRun = Shell.run("pidof " + getPackageName());
      if (strRun == null || strRun.trim().isEmpty()) {
        long now = System.currentTimeMillis();
        if (now - this.lastRelaunchAt > 9000L) {
          this.lastRelaunchAt = now;
          LockKillerService.addLog("守护进程：主进程已死，后台重启（不抢前台）");
          try {
            Intent gi = new Intent(this, MainKeepService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(gi);
            else startService(gi);
          } catch (Throwable ignored) {
          }
        }
      }
    }
    // v11.3：以下全部是 shell/扫描类重活，统一丢后台线程，避免 ANR
    Bg.run("guard-heavy", 
            new Runnable() {
              public void run() {
        // v11.3：按真实间隔调度重活，避免每个 5 秒 tick 都跑
        long t = System.currentTimeMillis();
        boolean interactive = true;
        try {
          android.os.PowerManager pm =
              (android.os.PowerManager) getSystemService(POWER_SERVICE);
          interactive = pm == null || pm.isInteractive();
        } catch (Throwable ignored) {}
        if (t - lastDecoy > 60000L) {
          lastDecoy = t;
          try {
            Decoy.check(GuardService.this);
          } catch (Throwable ignored) {
          }
        }
        if (interactive && t - lastRole > 60000L) {
          lastRole = t;
          try {
            RoleWatch.tick(GuardService.this);
          } catch (Throwable ignored) {
          }
        }
        if (interactive && t - lastHealth > 600000L) {
          lastHealth = t;
          try {
            HealthCheck.tick(GuardService.this);
          } catch (Throwable ignored) {
          }
        }
        if (t - lastKeep > 300000L) {
          lastKeep = t;
          try {
            A11yKeep.sync(GuardService.this);
          } catch (Throwable ignored) {
          }
        }
        if (interactive && t - lastAnti > 300000L) {
          lastAnti = t;
          try {
            AntiHijack.scan(GuardService.this);
          } catch (Throwable ignored) {
          }
        }
        try {
          ChannelKeepAlive.tick(GuardService.this);
        } catch (Throwable ignored) {
        }
        try { Shell.runAsync("touch /data/local/tmp/maopai_lite/hb.app 2>/dev/null"); } catch (Throwable ignored) {}
        ShellGate.refreshAllow(GuardService.this);
        SelfGuard.runGuard(GuardService.this);
        // 循环清场/冻结由主进程 LockKillerService 负责，:guard 不再写 frozen_by_us/last_purge 到 lk_prefs
              }
            });
  }

  private static volatile long lastDecoy, lastRole, lastHealth, lastKeep, lastAnti;

  private void createChannel() {
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel notificationChannel = new NotificationChannel("mk_guard", "神游安全 · 守护进程", 2);
      notificationChannel.setShowBadge(false);
      NotificationManager notificationManager =
          (NotificationManager) getSystemService(NotificationManager.class);
      if (notificationManager != null) {
        notificationManager.createNotificationChannel(notificationChannel);
      }
    }
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  @Override // android.app.Service
  public IBinder onBind(Intent intent) {
    return null;
  }

  private void startForegroundCompat(Notification n) {
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      } else {
        startForeground(3, n);
      }
    } catch (Throwable t) {
      Log.e("LKKiller", "GuardService startForegroundCompat failed: " + t);
    }
  }

  @Override // android.app.Service
  public void onCreate() {
    super.onCreate();
    // 第一行升前台；后面任何 Shell/文件/传感器工作都不能拖过 5 秒 FGS 启动窗口。
    try {
      createChannel();
      startForegroundCompat(buildNotification());
    } catch (Throwable t) {
      // 后台启动时 FGS 会被拒；退化为普通常驻通知，服务继续跑
      try {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(3, buildNotification());
        Log.w("LKKiller", "GuardService 前台失败，已降级为普通通知: " + t);
      } catch (Throwable ignored) {}
    }
    try { Shell.init(this); Cap.init(this); } catch (Throwable ignored) {}
    try { Crash.init(this); CrashHandler.install(this); } catch (Throwable ignored) {}
    try {
      UiWatchdog.start(this);
    } catch (Throwable ignored) {
    }
    try {
      ensureLiteToken();
      registerLiteBridge();
      registerPkgGone();
    } catch (Throwable ignored) {
    }
    try {
      try {
        Bg.run("guard-install-lite", new Runnable() { public void run() { installLiteIfNeeded(); } });
      } catch (Throwable ignored) {
        installLiteIfNeeded();
      }
    } catch (Throwable ignored) {
    }
    try {
      SelfHeal.tick(this);
    } catch (Throwable ignored) {
    }
    try {
      UninstallLock.ensure(this);
    } catch (Throwable ignored) {
    }
    Bg.run(
            new Runnable() {
              public void run() {
                LockKillerService.mergeLogsFromFile();
              }
            });
    createChannel();
    boolean z = true;
    if (!GuardPrefs.getBoolean(this, "master_on", true)) {
      Log.i("LKKiller", "总开关休眠中，守护进程不启动");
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
      Log.w("LKKiller", "GuardService startForeground failed: " + th);
      z = false;
    }
    if (!z) {
      // v11.3：不再退出；用普通通知保活，9 秒互拉继续工作
      try {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(3, buildNotification());
      } catch (Throwable ignored) {}
      Crash.mark("GuardService 前台身份失败，降级保活");
    }
    Log.i("LKKiller", "GuardService onCreate, foreground=" + z);
    try {
      Shell.init(this);
      Cap.init(this);
    } catch (Throwable ignored) {
    }
    try {
      KeepAlive.armExact(this, KeepAlive.EXACT_INTERVAL, 0);
    } catch (Throwable unused2) {
    }
    try {
      com.maojieshenyou.app.defense.CounterBootstrap.init(this);
    } catch (Throwable unused3) {
    }
    try {
      MainKeepService.ensure(this);
    } catch (Throwable unused4) {
    }
    this.handler.postDelayed(this.tick, TICK);
  }

  @Override // android.app.Service
  public void onDestroy() {
    try { if (liteBridge != null) unregisterReceiver(liteBridge); } catch (Throwable ignored) {}
    try { if (pkgGone != null) unregisterReceiver(pkgGone); } catch (Throwable ignored) {}
    this.handler.removeCallbacks(this.tick);
    super.onDestroy();
  }

  @Override // android.app.Service
  public int onStartCommand(Intent intent, int i, int i2) {
    // v4.66：任何启动路径都先补前台身份，避免 FGS 5 秒超时崩溃
    try {
      createChannel();
      startForegroundCompat(buildNotification());
    } catch (Throwable ignored) {
    }
    if (GuardPrefs.getBoolean(this, "master_on", true)) {
      this.handler.removeCallbacks(this.tick);
      this.handler.postDelayed(this.tick, 3000L);
      return 1;
    }
    try {
      createChannel();
      startForegroundCompat(buildNotification());
      stopForeground(true);
    } catch (Throwable unused) {
    }
    stopSelf();
    return 2;
  }
}
