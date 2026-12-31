package com.maojieshenyou.app;

import android.content.Context;
import java.io.File;

/** v4.79：无障碍服务独立看护。 运行在 :guard 进程，即使无障碍服务崩溃/被系统标记 Crashed， 也能用 Root/Shizuku 通道重写无障碍列表并恢复防御链。 */
public final class A11yGuard {
  private static volatile long lastHealAt = 0L;

  private A11yGuard() {}

  private static android.database.ContentObserver observer;
  private static volatile long lastWatchAt = 0L;

  /** v11.3：无障碍列表被外部改写（锁机类常用这招）→ 立即恢复并记录 */
  public static void watch(Context c) {
    if (observer != null || c == null) return;
    try {
      observer =
          new android.database.ContentObserver(
              new android.os.Handler(android.os.Looper.getMainLooper())) {
            @Override
            public void onChange(boolean self) {
              try {
                final Context ctx = Shell.appCtx();
                if (ctx == null) return;
                // v11.3：dumpsys 很重，绝不跑在主线程，且 3 秒内只处理一次
                long now = System.currentTimeMillis();
                if (now - lastWatchAt < 3000L) return;
                lastWatchAt = now;
                Bg.run("lk-a11y-heal", 
                        new Runnable() {
                          public void run() {
                            try {
                              String cur = KeepAlive.current(ctx);
                              if (cur != null && cur.contains(ctx.getPackageName()))
                                return; // 我们在列表里，不动
                              heal(ctx);
                            } catch (Throwable ignored) {
                            }
                          }
                        });
              } catch (Throwable ignored) {
              }
            }
          };
      c.getContentResolver()
          .registerContentObserver(
              android.provider.Settings.Secure.getUriFor("enabled_accessibility_services"),
              false,
              observer);
    } catch (Throwable ignored) {
    }
  }

  // v11.3：不规避、不退避——始终立即重绑；只有"10 秒内被反复解绑"才记录，且 10 秒冷却
  private static volatile long lastUnbindAt = 0L;
  private static volatile long lastLogAt = 0L;
  private static volatile int unbindCount = 0;

  public static void onUnbound() {
    long now = System.currentTimeMillis();
    if (now - lastUnbindAt < 10000L) unbindCount++;
    else unbindCount = 1;
    lastUnbindAt = now;
  }

  /** 服务连上时调用：10 秒内被拉回才算异常，并做 10 秒日志冷却 */
  public static void onRebound(Context c) {
    try {
      long now = System.currentTimeMillis();
      if (now - lastUnbindAt < 10000L && now - lastLogAt > 10000L) {
        lastLogAt = now;
        LockKillerService.addLog("无障碍 10 秒内被反复解绑 ×" + unbindCount + "，已立即恢复");
      }
    } catch (Throwable ignored) {
    }
  }

  public static void heal(Context c) {
    if (c == null || !Master.isOn(c)) {
      return;
    }
    try {
      if (GuardPrefs.getBoolean(c, "self_uninstall", false)) return;
    } catch (Throwable ignored) {
    }

    long now = System.currentTimeMillis();
    if (now - lastHealAt < 15000L) {
      return;
    }
    try {
      File hb = new File(c.getFilesDir(), "a11y_hb");
      long age = hb.exists() ? now - hb.lastModified() : Long.MAX_VALUE;
      boolean enabled = KeepAlive.isOursEnabled(c);
      // 健康快路径：设置里已启用且心跳新鲜，不跑 dumpsys / Shell，避免 9 秒巡检里反复起命令。
      if (enabled && age < 20000L) {
        return;
      }
      lastHealAt = now;
      if (!Shell.available()) {
        return;
      }
      if (!enabled) {
        // 列表被改写/清掉：立即按归一化写回，保留其他应用的无障碍服务。
        String cur = KeepAlive.current(c);
        String full = com.maojieshenyou.app.defense.A11yList.ensureOurs(c, cur == null ? "" : cur);
        com.maojieshenyou.app.defense.A11yList.write(c, full);
        LockKillerService.addLog("守护进程：无障碍列表被移除，已写回");
        Log.w("LKKiller", "A11yGuard: enabled=false -> writeback");
        return;
      }
      // 设置显示已启用但心跳不新鲜：用一次 dumpsys 判断“真实绑定/Crashed”，不再两次 Shell。
      String dump = Shell.run("dumpsys accessibility 2>/dev/null");
      String crashedSection = section(dump, "Crashed services", "Binding services");
      String boundSection = section(dump, "Bound services", "Enabled services");
      boolean crashed = crashedSection.contains(c.getPackageName());
      boolean boundOk = boundSection.contains(c.getPackageName());
      // v11.3：只要“已绑定”就不重绑；Crashed 标记在部分 ROM 会长期残留，不能当依据
      if (!boundOk) {
        String cur = KeepAlive.current(c);
        String full =
            (cur == null || cur.trim().length() == 0)
                ? com.maojieshenyou.app.defense.A11yList.ensureOurs(c, "")
                : com.maojieshenyou.app.defense.A11yList.ensureOurs(c, cur);
        com.maojieshenyou.app.defense.A11yList.write(c, full);
        LockKillerService.addLog(
            "守护进程：无障碍" + (crashed ? "处于 Crashed" : "已启用但未绑定") + "，已强制重绑");
        Log.w("LKKiller", "A11yGuard: crashed -> rebind");
        if (age >= 30000L) staleRecovery(c);
        return;
      }
      if (age >= 30000L) staleRecovery(c);
    } catch (Throwable ignored) {
    }
  }

  private static String section(String dump, String start, String end) {
    if (dump == null) return "";
    int i = dump.indexOf(start);
    if (i < 0) return "";
    int j = dump.indexOf(end, i + start.length());
    return j < 0 ? dump.substring(i) : dump.substring(i, j);
  }

  private static void staleRecovery(Context c) {
    try {
      punishForeground(c);
      com.maojieshenyou.app.defense.CounterBootstrap.tickFromGuard(c);
    } catch (Throwable ignored) {
    }
  }

  private static void punishForeground(Context c) {
    try {
      String fg = c.getSharedPreferences("lk_prefs", 0).getString("last_fg", null);
      if (fg == null || fg.length() == 0) {
        return;
      }
      if (fg.equals(c.getPackageName())
          || fg.equals("com.dsharnessmobile.shell")
          || fg.equals("com.local.deepseekshell.offline")
          || fg.equals("com.ds.dspet")
          || fg.equals("com.android.systemui")
          || fg.equals("com.android.settings")
          || fg.equals("android")) {
        return;
      }
      // 只惩罚“确实持有无障碍权限”的可疑前台，避免误杀普通应用
      try {
        if (!com.maojieshenyou.app.Risks.accessibilityPackages(c).contains(fg)) {
          return;
        }
      } catch (Throwable ignored) {
        return;
      }
      java.util.Set<String> wl =
          GuardPrefs.getStringSet(c, "whitelist", new java.util.HashSet<String>());
      if (wl != null && wl.contains(fg)) {
        return;
      }
      boolean knownVirus = false;
      boolean optin = false;
      try {
        knownVirus = com.maojieshenyou.app.VirusDb.isKnownVirus(fg);
        optin =
            c.getSharedPreferences("lk_prefs", 0).getBoolean("a11y_punish_optin", false);
      } catch (Throwable ignored) {
      }
      if (!knownVirus && !optin) {
        // 默认仅记录，避免把用户自己的合法无障碍工具当成攻击者强停；opt-in/病毒库才自动强停
        LockKillerService.addLog("守护进程：无障碍异常，前台 " + fg + " 持有无障碍（仅记录，未强停）");
        return;
      }
      if (!Shell.available()) {
        return;
      }
      Shell.run("am force-stop " + fg + " 2>/dev/null");
      LockKillerService.addLog("守护进程：无障碍异常，强停可疑前台 " + fg);
    } catch (Throwable ignored) {
    }
  }

  private static final class Log {
    static void w(String tag, String msg) {
      android.util.Log.w(tag, msg);
    }
  }
}
