package com.maojieshenyou.app;

import android.content.Context;
import android.provider.Settings;

/** v11.3：分级响应——先撤权，再隔离，最后才卸载。 */
public final class Revoke {
  public static final int L1_REVOKE = 1;
  public static final int L2_QUARANTINE = 2;
  public static final int L3_UNINSTALL = 3;

  private static volatile String lastRevokePkg;
  private static volatile long lastRevokeAt;

  private Revoke() {}

  /** 撤掉非白名单高危权限（可逆、低误伤） */
  public static void revoke(Context c, String pkg) {
    if (c == null || pkg == null || pkg.equals(c.getPackageName()) || Whitelist.isProtected(c, pkg))
      return;
    long nowRevoke = System.currentTimeMillis();
    if (pkg.equals(lastRevokePkg) && nowRevoke - lastRevokeAt < 5000L) return;
    lastRevokePkg = pkg;
    lastRevokeAt = nowRevoke;
    try {
      // 从无障碍列表里摘掉它（保留其它服务）
      String cur =
          Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services");
      if (cur != null && cur.contains(pkg)) {
        StringBuilder sb = new StringBuilder();
        for (String s : cur.split(":")) {
          if (s == null || s.isEmpty()) continue;
          if (s.startsWith(pkg + "/")) continue;
          if (sb.length() > 0) sb.append(':');
          sb.append(s);
        }
        String next = sb.toString();
        boolean ok = com.maojieshenyou.app.defense.A11yList.write(c, next);
        if (!ok) {
          // 无 shell 时至少尝试直接写（有 WRITE_SECURE_SETTINGS 才生效）
          try {
            Settings.Secure.putString(
                c.getContentResolver(), "enabled_accessibility_services", next);
          } catch (Throwable ignored) {}
        }
      }
    } catch (Throwable ignored) {
    }
    try {
      Shell.run(
          "appops set "
              + pkg
              + " SYSTEM_ALERT_WINDOW deny 2>/dev/null; "
              + "pm revoke "
              + pkg
              + " android.permission.REQUEST_INSTALL_PACKAGES 2>/dev/null; "
              + "appops set "
              + pkg
              + " RUN_IN_BACKGROUND ignore 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
    LockKillerService.addLog("已撤权(L1): " + pkg + "（无障碍/悬浮窗/装包/后台）");
  }

  public static void handle(Context c, String pkg, int level) {
    if (level >= L3_UNINSTALL) {
      UninstallFlow.run(c, pkg, pkg);
    } else if (level == L2_QUARANTINE) {
      Quarantine.apply(c, pkg, "分级响应 L2");
    } else {
      revoke(c, pkg);
    }
  }
}
