package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import java.util.Set;

/**
 * 陨：神陨模式（纯无障碍）下的特权恢复边界。
 *
 * 只有两类操作允许走 Root/Shizuku/ADB：
 *   1. 神游自己恢复（enable/unsuspend/unhide/电池白名单/管理员）；
 *   2. 用户白名单应用恢复（enable/unsuspend/unhide/电池白名单）。
 * 不提供卸载、强杀、禁用、改设置、改权限等入口；这些命令即使被其他代码调用，
 * RootShell/MjSu/ShizukuHelper/Adb 在神陨模式下没有本类 active 标记也会被拒绝。
 */
public final class YunMode {
  private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();
  private static volatile long lastTick = 0L;

  private YunMode() {}

  public static boolean is(Context c) {
    return c != null && DefenseMode.get(c) == DefenseMode.A11Y;
  }

  /** 同步模块/root 脚本的模式标记；这是模式配置，不是业务特权动作。 */
  public static void setModeFlag(Context c, int mode) {
    if (c == null) return;
    String value = mode == DefenseMode.A11Y ? "a11y"
        : (mode == DefenseMode.DEATH ? "death" : "absolute");
    if (!privilegeAvailable()) return;
    begin();
    try {
      RootShell.execResult(
          "mkdir -p /data/adb; echo '" + value
              + "' > /data/adb/.shenyou_mode 2>/dev/null; chmod 600 /data/adb/.shenyou_mode 2>/dev/null",
          null);
    } catch (Throwable ignored) {
    } finally {
      end();
    }
  }

  public static boolean active() {
    return Boolean.TRUE.equals(ACTIVE.get());
  }

  public static void begin() {
    ACTIVE.set(Boolean.TRUE);
  }

  public static void end() {
    ACTIVE.remove();
  }

  public static void tick(Context c) {
    if (!is(c)) return;
    long now = System.currentTimeMillis();
    if (now - lastTick < 15000L) return;
    lastTick = now;
    try {
      if (!privilegeAvailable()) return;
      try {
        java.io.File mf = new java.io.File("/data/adb/.shenyou_mode");
        String mv = "";
        if (mf.exists()) {
          java.io.FileInputStream in = new java.io.FileInputStream(mf);
          byte[] b = new byte[32];
          int n = in.read(b); in.close();
          mv = n > 0 ? new String(b, 0, n).trim() : "";
        }
        if (!"a11y".equals(mv)) setModeFlag(c, DefenseMode.A11Y);
      } catch (Throwable ignored) {}
      recoverPackage(c, c.getPackageName(), true);
      recoverSelfAccessibility(c);
      Set<String> wl = Whitelist.userWhitelist(c);
      for (String p : wl) {
        if (p == null || p.isEmpty() || p.equals(c.getPackageName())) continue;
        if (installed(c, p)) recoverPackage(c, p, false);
      }
      LockKillerService.invalidateEntries();
    } catch (Throwable ignored) {
    }
  }

  private static boolean privilegeAvailable() {
    try {
      if (MjSu.isAvailable()) return true;
      if (RootShell.isAvailableCached()) return true;
      if (ShizukuHelper.isRunning() && ShizukuHelper.hasPermission()) return true;
      if (Adb.isAvailable()) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static boolean installed(Context c, String pkg) {
    try {
      return c.getPackageManager().getApplicationInfo(pkg, 0) != null;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static void recoverPackage(Context c, String pkg, boolean self) {
    if (pkg == null || pkg.isEmpty()) return;
    if (!self && !Whitelist.userWhitelist(c).contains(pkg)) return;
    if (self && !(c.getPackageName().equals(pkg))) return;
    String cmd =
        "pm enable " + Platform.userArg() + " " + pkg + " 2>/dev/null; "
            + "pm unsuspend " + Platform.userArg() + " " + pkg + " 2>/dev/null; "
            + "pm unhide " + pkg + " 2>/dev/null; "
            + "dumpsys deviceidle whitelist +" + pkg + " 2>/dev/null; ";
    if (self) {
      cmd += "dpm set-active-admin " + Platform.userArg() + " " + pkg + "/.AdminReceiver 2>/dev/null; ";
    }
    runRecovery(c, cmd);
  }

  /** 神陨下只允许恢复神游自己的无障碍组件，不碰其他应用的无障碍配置。 */
  private static void recoverSelfAccessibility(Context c) {
    try {
      String comp = c.getPackageName() + "/.LockKillerService";
      String cur = android.provider.Settings.Secure.getString(
          c.getContentResolver(), "enabled_accessibility_services");
      if (cur != null && cur.contains(comp)) return;
      String next = (cur == null || cur.trim().isEmpty())
          ? comp : cur + ":" + comp;
      String safe = next.replace("'", "'\\''");
      runRecovery(c,
          "settings put secure enabled_accessibility_services '" + safe + "'; "
              + "settings put secure accessibility_enabled 1; ");
    } catch (Throwable ignored) {}
  }

  private static boolean allowed(String cmd) {
    if (cmd == null || cmd.isEmpty()) return false;
    String low = cmd.toLowerCase();
    if (low.contains("uninstall") || low.contains("force-stop") || low.contains("disable")
        || low.contains("kill") || low.contains("pm hide ") || low.contains("clear")
        || low.contains("grant") || low.contains("revoke") || low.contains("appops")
        || (low.contains("settings put")
            && !low.contains("enabled_accessibility_services")
            && !low.contains("accessibility_enabled"))
        || low.contains("settings delete")
        || low.contains("rm ")) return false;
    return low.contains("pm enable " + Platform.userArg() + " ")
        || low.contains("pm unsuspend " + Platform.userArg() + " ")
        || low.contains("pm unhide ")
        || low.contains("dumpsys deviceidle whitelist +")
        || low.contains("dpm set-active-admin " + Platform.userArg() + " ")
        || low.contains("settings put secure enabled_accessibility_services ")
        || low.contains("settings put secure accessibility_enabled ");
  }

  private static String runRecovery(Context c, String cmd) {
    if (!is(c) || !allowed(cmd)) return null;
    begin();
    try {
      ExecResult r = RootShell.execResult(cmd, null);
      if (r != null && r.stdout != null && !r.stdout.isEmpty()) return r.stdout;
      if (Shell.useShizuku()) {
        String sr = ShizukuHelper.run(cmd, null);
        if (sr != null && !sr.isEmpty()) return sr;
      }
      String ar = Adb.run(cmd);
      if (ar != null && !ar.isEmpty()) return ar;
      return "";
    } catch (Throwable ignored) {
    } finally {
      end();
    }
    return null;
  }
}
