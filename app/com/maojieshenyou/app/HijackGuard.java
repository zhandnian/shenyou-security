package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：通用霸屏检测——不依赖病毒库，前台全屏 + 高危权限即视为疑似劫持。 */
public final class HijackGuard {
  private HijackGuard() {}

    /** 疑似霸屏判定：锁机特征/持无障碍/病毒库命中才处置；日常应用与录屏类豁免。 */
public static boolean check(Context c, String pkg) {
    if (c == null || pkg == null || pkg.isEmpty()) return false;
    if (pkg.equals(c.getPackageName())) return false;
    if (Whitelist.isProtected(c, pkg)) return false;
    if (Whitelist.isScreenRecorder(pkg)) return false;
    if (Risks.isDailyProtected(c, pkg)) return false; // 微信/支付宝/抖音等日常应用一律不动
    try {
      boolean overlay = Risks.hasOverlay(c, pkg, Risks.uid(c.getPackageManager(), pkg));
      boolean lock = PrivilegeMonitor.isLockApp(c, pkg);
      boolean a11y = Risks.accessibilityPackages(c).contains(pkg);
      // 只持悬浮窗不算霸屏（微信语音悬浮窗就是这种），必须有锁机特征/无障碍/病毒库命中
      boolean virus = VirusDb.isKnownVirus(pkg);
      if (!lock && !a11y && !virus) return false;
      LockKillerService.addLog(
          "疑似霸屏: " + pkg + " overlay=" + overlay + " lock=" + lock + " a11y=" + a11y);
      if (DefenseMode.get(c) == DefenseMode.A11Y) {
        // 神陨：只切后台，不做撤权/强杀/隔离/卸载。
        try {
          LockKillerService svc = LockKillerService.instance;
          if (svc != null) svc.performGlobalActionHome();
        } catch (Throwable ignored) {}
        LockKillerService.addLog("霸屏处置(神陨): " + pkg + " 仅切后台");
        return true;
      }
      LockKillerService.markHijack(pkg);
      Revoke.revoke(c, pkg);
      Shell.run(
          "am force-stop "
              + pkg
              + " 2>/dev/null; for p in $(pidof "
              + pkg
              + " 2>/dev/null); do kill -9 $p 2>/dev/null; done");
      Quarantine.apply(c, pkg, "疑似霸屏");
      LockKillerService.addLog("霸屏处置完成: " + pkg + "（撤权+强杀+隔离）");
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }
}
