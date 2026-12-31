package com.maojieshenyou.app;

import android.content.Context;

/** 通过 Android GameManager 的系统命令给支持的游戏发送性能/省电模式提示。 */
public final class GameModeHint {
  private GameModeHint() {}

  public static void apply(Context c, String pkg, int profile) {
    if (pkg == null || pkg.isEmpty() || !Shell.available()) return;
    try {
      String modes = Shell.run("cmd game list-modes " + pkg + " 2>&1");
      if (modes == null) return;
      String want = profile == 1 ? "battery" : (profile == 2 ? "standard" : "performance");
      if (!modes.contains(want)) {
        ModuleLogs.add(ModuleLogs.GAME, "Game Mode 未支持 " + want + "：" + pkg);
        return;
      }
      String out = Shell.run("cmd game mode " + want + " " + pkg + " 2>&1");
      ModuleLogs.add(ModuleLogs.GAME, "Game Mode " + want + " " + pkg + "：" + first(out));
    } catch (Throwable ignored) {
    }
  }

  public static void reset(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty() || !Shell.available()) return;
    try {
      Shell.run("cmd game reset " + pkg + " 2>/dev/null");
    } catch (Throwable ignored) {
    }
  }

  private static String first(String s) {
    if (s == null) return "";
    String t = s.trim();
    int p = t.indexOf('\n');
    if (p >= 0) t = t.substring(0, p);
    return t.length() > 80 ? t.substring(0, 80) + "…" : t;
  }
}
