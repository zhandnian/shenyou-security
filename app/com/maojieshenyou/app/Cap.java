package com.maojieshenyou.app;

import android.content.Context;

/* loaded from: classes.dex */
public final class Cap {
  private static volatile boolean root = false;
  private static volatile int rootFails = 0;
  private static volatile boolean shell = false;
  private static volatile long shellAt = 0;
  private static volatile boolean shizuku = false;
  private static volatile boolean started = false;
  private static volatile boolean wifidebug = false;
  private static volatile long lastRootProbe = 0L;

  private Cap() {}

  public static boolean a11yOnly(Context context) {
    return modeIsA11y(context);
  }

  public static String channelName(Context context) {
    if (modeIsA11y(context)) {
      return "纯无障碍模式（已切断 Root/Shizuku/无线ADB）";
    }
    String pref = PrivilegeEngineActivity.preferred(context);
    // 通道隔离：只报当前引擎选中的通道，不用其它通道兜底。
    if ("root".equals(pref)) return root ? "Root（最高权限 · uid 0）" : "Root（未授权）";
    if ("shizuku".equals(pref)) return shizuku ? "Shizuku（shell）" : "Shizuku（未连接）";
    if ("wireless".equals(pref)) return wifidebug ? "无线ADB（shell · uid 2000）" : "无线ADB（未连接）";
    if ("mjsu".equals(pref)) return MjSu.isAvailable() ? "mjsu（UID 0 常驻）" : "mjsu（未连接）";
    return "未选择特权通道";
  }

  public static boolean hasRoot() {
    return root;
  }

  public static boolean hasShell() {
    return shell || (!Shell.a11yMode() && Shell.useRoot() && MjSu.isAvailable());
  }

  public static boolean hasShizuku() {
    return shizuku;
  }

  public static boolean hasWifiAdb() {
    return wifidebug;
  }

  public static void init(final Context context) {
    if (started) {
      return;
    }
    synchronized (Cap.class) {
      if (started) {
        return;
      }
      started = true;
      if (context != null) {
        try {
          Shell.init(context.getApplicationContext());
        } catch (Throwable unused) {
        }
      }
      Thread thread =
          new Thread(
              new Runnable() {
                @Override
                public void run() {
                  while (true) {
                    try {
                      if (modeIsA11y(context)) {
                        shizuku = false;
                        root = false;
                        wifidebug = false;
                        shell = false;
                        Thread.sleep(15000L);
                        continue;
                      }
                    } catch (Throwable ignored) {
                    }
                    final String pref = PrivilegeEngineActivity.preferred(context);
                    boolean shizukuOk = false;
                    boolean rootOk = false;
                    boolean wifiOk = false;
                    // 只探测当前通道；其它通道不在后台偷偷探测/执行。
                    if ("shizuku".equals(pref)) {
                      try {
                        shizukuOk = Shell.shizukuReady();
                      } catch (Throwable ignored) {
                      }
                    } else if ("root".equals(pref)) {
                      try {
                        long now = System.currentTimeMillis();
                        // 根权限检测必须持续自愈：拿不到 Root 时每 3 秒重试，
                        // 拿到后每 30 秒复检；不能因为连续失败就把 Root 状态锁死 60 秒。
                        if (!root || now - lastRootProbe > 30000L) {
                          lastRootProbe = now;
                          rootOk = Shell.rootDirectReady();
                          if (!rootOk) {
                            rootFails++;
                          } else {
                            rootFails = 0;
                          }
                        } else {
                          rootOk = root;
                        }
                      } catch (Throwable ignored) {
                        rootFails++;
                      }
                    } else if ("wireless".equals(pref)) {
                      try {
                        Adb.probeIfStale(30000L);
                      } catch (Throwable ignored) {
                      }
                      try {
                        wifiOk = Adb.isAvailable();
                      } catch (Throwable ignored) {
                      }
                    }
                    shizuku = shizukuOk;
                    root = rootOk;
                    wifidebug = wifiOk;
                    if (shizukuOk || rootOk || wifiOk
                        || ("mjsu".equals(pref) && Shell.useRoot() && MjSu.isAvailable())) {
                      shell = true;
                      shellAt = System.currentTimeMillis();
                    } else if (System.currentTimeMillis() - shellAt > 8000L) {
                      shell = false;
                    }
                    try {
                      Thread.sleep(15000L);
                    } catch (Throwable ignored) {
                      try {
                        Thread.sleep(5000L);
                      } catch (Throwable ignored2) {
                      }
                    }
                  }
                }
              });
      thread.setDaemon(true);
      thread.setName("cap-probe");
      thread.start();
    }
  }

  private static boolean modeIsA11y(Context context) {
    if (context == null) {
      return false;
    }
    try {
      return "a11y".equals(OnboardActivity.mode(context));
    } catch (Throwable unused) {
      return false;
    }
  }

  public static boolean mustUseA11y(Context context) {
    // v5.51：主线程不能再走 Shell.available()（会同步 su 探测）。
    // 只用 Cap 探测线程维护的 shell 缓存；最多 3 秒延迟，不会卡 UI。
    return modeIsA11y(context) || !hasShell();
  }

  /** v4.73：切换模式后立即刷新通道状态，避免状态栏显示"无执行通道" */
  public static synchronized void refreshNow() {
    try {
      if (Shell.a11yMode()) {
        root = false;
        shizuku = false;
        wifidebug = false;
        shell = false;
        return;
      }
      String pref = PrivilegeEngineActivity.preferred(Shell.appCtx());
      if ("root".equals(pref)) {
        root = Shell.rootDirectReady();
        if (root) rootFails = 0;
      } else {
        root = false;
      }
      shizuku = "shizuku".equals(pref) && Shell.shizukuReady();
      try {
        wifidebug = "wireless".equals(pref) && Adb.isAvailable();
      } catch (Throwable ignored) {
        wifidebug = false;
      }
      shell = root || shizuku || wifidebug
          || ("mjsu".equals(pref) && Shell.useRoot() && MjSu.isAvailable());
      if (shell) {
        shellAt = System.currentTimeMillis();
      }
    } catch (Throwable ignored) {
    }
  }

  public static void refresh() {
    try {
      if (Shell.available()) {
        shell = true;
        shellAt = System.currentTimeMillis();
      } else if (System.currentTimeMillis() - shellAt > 8000) {
        shell = false;
      }
    } catch (Throwable unused) {
    }
  }

  public static void resetRootProbe() {
    rootFails = 0;
    try {
      RootShell.reset();
    } catch (Throwable unused) {
    }
  }
}
