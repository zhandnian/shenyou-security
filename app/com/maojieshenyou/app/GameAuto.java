package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** v11.3：识别到游戏自动套用套餐 / 刷新率，退出后恢复。 */
public final class GameAuto {
  private GameAuto() {}

  public static boolean enabled(Context c) {
    try {
      return c.getSharedPreferences("lk_prefs", 0).getBoolean("game_auto", true);
    } catch (Throwable t) {
      return false;
    }
  }

  public static void setEnabled(Context c, boolean on) {
    if (c == null) return;
    try {
      c.getSharedPreferences("lk_prefs", 0).edit().putBoolean("game_auto", on).apply();
      if (!on) {
        reset(c);
        GameAdaptive.stop();
        GameFrameStats.stop();
        GameHud.hide(c);
        c.getSharedPreferences("lk_prefs", 0)
            .edit()
            .putBoolean("game_auto_active", false)
            .remove("game_auto_pkg")
            .apply();
      }
    } catch (Throwable ignored) {
    }
  }

  public static boolean hudEnabled(Context c) {
    try {
      return c.getSharedPreferences("lk_prefs", 0).getBoolean("game_hud_enabled", false);
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static void setHudEnabled(Context c, boolean on) {
    if (c == null) return;
    try {
      c.getSharedPreferences("lk_prefs", 0).edit().putBoolean("game_hud_enabled", on).apply();
      if (on) GameHud.show(c, c.getPackageName());
      else GameHud.hide(c);
    } catch (Throwable ignored) {
    }
  }

  public static boolean isGame(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty()) return false;
    try {
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      if (ai.category == ApplicationInfo.CATEGORY_GAME) return true;
    } catch (Throwable ignored) {
    }
    try {
      return c.getSharedPreferences("lk_prefs", 0)
          .getStringSet("game_pkgs", new java.util.HashSet<String>())
          .contains(pkg);
    } catch (Throwable t) {
      return false;
    }
  }

  /** 已知大厂游戏 → 默认优化档（腾讯/网易等） */
  public static boolean knownBigGame(String pkg) {
    if (pkg == null) return false;
    String p = pkg.toLowerCase();
    return p.startsWith("com.tencent.tmgp.") // 腾讯手游（王者/和平/火影…）
        || p.startsWith("com.tencent.mf.") // 腾讯 MF 引擎游戏
        || p.startsWith("com.netease.") // 网易全家桶
        || p.startsWith("com.miHoYo.") // 米哈游
        || p.startsWith("com.hypergryph.") // 鹰角
        || p.startsWith("com.kurogame.") // 库洛
        || p.startsWith("com.papegames.") // 叠纸
        || p.startsWith("com.hermes.") // 莉莉丝
        || p.startsWith("com.tencent.gamematrix");
  }

  /** 单游戏配置：优先用户设置，其次大厂默认（性能=3 / 120Hz） */
  public static int profileFor(Context c, String pkg) {
    try {
      int p = c.getSharedPreferences("lk_prefs", 0).getInt("game_prof_" + pkg, 0);
      if (p > 0) return p;
    } catch (Throwable ignored) {
    }
    return knownBigGame(pkg) ? 3 : 0;
  }

  public static int hzFor(Context c, String pkg) {
    try {
      int hz = c.getSharedPreferences("lk_prefs", 0).getInt("game_hz_" + pkg, 0);
      if (hz > 0) return hz;
    } catch (Throwable ignored) {
    }
    return knownBigGame(pkg) ? RefreshRate.maxHz(c) : 0;
  }

  private static boolean systemOverlay(String pkg) {
    if (pkg == null) return true;
    return pkg.equals("com.android.systemui")
        || pkg.startsWith("com.dsh")
        || pkg.startsWith("com.deepseek")
        || pkg.startsWith("com.miui.security")
        || pkg.equals("com.xiaomi.joyose")
        || pkg.equals("com.xiaomi.migameservice")
        || pkg.startsWith("com.xiaomi.gamecenter")
        || pkg.startsWith("com.miui.whetstone")
        || pkg.equals("com.miui.securityinputmethod")
        || pkg.equals("android");
  }

  public static void onForeground(Context c, String pkg) {
    try {
      if (c == null || pkg == null || pkg.trim().isEmpty()) return;
      // 打开神游自己的页面/悬浮窗时不结束正在运行的游戏优化。
      if (pkg.equals(c.getPackageName()) || systemOverlay(pkg)) return;
      boolean game = isGame(c, pkg) || knownBigGame(pkg);
      boolean active = c.getSharedPreferences("lk_prefs", 0).getBoolean("game_auto_active", false);
      if (game && !active) {
        int prof = profileFor(c, pkg);
        if (prof <= 0) prof = c.getSharedPreferences("lk_prefs", 0).getInt("game_auto_profile", 2);
        apply(c, prof);
        GameModeHint.apply(c, pkg, prof);
        GameAdaptive.begin(c, pkg, prof);
        GameFrameStats.start(c, pkg);
        if (hudEnabled(c)) GameHud.show(c, pkg);
        int hz = hzFor(c, pkg);
        if (hz <= 0) hz = c.getSharedPreferences("lk_prefs", 0).getInt("game_auto_hz", 0);
        if (hz > 0) RefreshRate.apply(c, hz);
        c.getSharedPreferences("lk_prefs", 0)
            .edit()
            .putBoolean("game_auto_active", true)
            .putString("game_auto_pkg", pkg)
            .apply();
        LockKillerService.addLog(
            "游戏模式：检测到 " + pkg + "，套用套餐 " + prof + (hz > 0 ? " · " + hz + "Hz" : ""));
      } else if (!game && active) {
        String oldPkg = c.getSharedPreferences("lk_prefs", 0).getString("game_auto_pkg", "");
        reset(c);
        GameModeHint.reset(c, oldPkg);
        GameAdaptive.stop();
        GameFrameStats.stop();
        GameHud.hide(c);
        RefreshRate.followSystem();
        c.getSharedPreferences("lk_prefs", 0)
            .edit()
            .putBoolean("game_auto_active", false)
            .remove("game_auto_pkg")
            .apply();
        LockKillerService.addLog("游戏模式：退出游戏（前台=" + pkg + "），已恢复默认");
      }
    } catch (Throwable ignored) {
    }
  }

  public static void apply(Context c, int profile) {
    run(c, String.valueOf(profile));
  }

  public static void reset(Context c) {
    run(c, "reset");
  }

  private static void run(final Context c, final String args) {
    Bg.run("lk-game-auto", 
            new Runnable() {
              public void run() {
                try {
                  if (!Shell.available()) return;
                  File f = ensureScript(c);
                  if (f == null) return;
                  String cmd = "sh " + f.getAbsolutePath() + " " + args + " 2>&1";
                  String out = RootShell.isAvailable() ? RootShell.run(cmd) : Shell.run(cmd);
                  ModuleLogs.add(
                      ModuleLogs.GAME, "自动 " + args + "：" + (out == null ? "" : out.trim()));
                } catch (Throwable ignored) {
                }
              }
            });
  }

  private static File ensureScript(Context c) {
    try {
      File f = new File(c.getFilesDir(), "game_profile.sh");
      // 始终覆盖为当前 APK 内脚本，避免旧版本脚本留在应用目录里。
      InputStream in = c.getAssets().open("tune/game_profile.sh");
      FileOutputStream out = new FileOutputStream(f);
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) out.write(b, 0, n);
      in.close();
      out.close();
      try {
        f.setExecutable(true);
      } catch (Throwable ignored) {
      }
      return f;
    } catch (Throwable t) {
      return null;
    }
  }
}
