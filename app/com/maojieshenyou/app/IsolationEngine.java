package com.maojieshenyou.app;

import android.content.Context;

/**
 * 神游模式引擎（神游引擎）：只做撤权、强停、冻结、隔离；绝不自动卸载。
 * 卸载只能由用户在界面确认后走 UninstallFlow/按钮。
 */
public final class IsolationEngine {
  private IsolationEngine() {}

  public static boolean valid(String pkg) {
    return pkg != null && pkg.length() > 1 && pkg.length() <= 180
        && pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
  }

  public static boolean isolate(Context c, String pkg, String reason) {
    return isolate(c, pkg, reason, false);
  }

  public static boolean isolate(Context c, String pkg, String reason, boolean quiet) {
    if (c == null || !valid(pkg)) return false;
    String self = c.getPackageName();
    if (pkg.equals(self)) return false;
    if (Whitelist.isProtected(c, pkg) || Risks.isDailyProtected(c, pkg)) {
      LockKillerService.addLog("隔离跳过(受保护/日常): " + pkg);
      return false;
    }
    if (!quiet) {
      String eng = DefenseMode.canAutoUninstall(c) ? "神罚引擎[先隔离]" : "神游引擎";
      LockKillerService.addLog(eng + "[" + (reason == null ? "" : reason) + "]: 撤权+强杀+隔离 " + pkg);
    }
    try { Revoke.revoke(c, pkg); } catch (Throwable ignored) {}
    try {
      Shell.run(
          "am force-stop " + pkg + " 2>/dev/null; am kill " + pkg + " 2>/dev/null; "
              + "for p in $(pidof " + pkg + " 2>/dev/null); do kill -9 $p 2>/dev/null; done");
    } catch (Throwable ignored) {}
    try { Quarantine.apply(c, pkg, reason == null ? "隔离" : reason); } catch (Throwable ignored) {}
    return true;
  }
}
