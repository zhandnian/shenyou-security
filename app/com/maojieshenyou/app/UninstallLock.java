package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;

/** 系统级防卸载：setBlockUninstallForUser + 设备管理员 setUninstallBlocked 兜底。 */
public final class UninstallLock {
  private UninstallLock() {}

  private static final String HELPER_APK = "/data/local/tmp/lk_uninstall_lock.apk";
  private static volatile long lastEnsureAt = 0L;
  private static final java.util.concurrent.atomic.AtomicBoolean ensuring =
      new java.util.concurrent.atomic.AtomicBoolean(false);

  /** 组装 app_process 命令；纯 Shell（无线 ADB/Shizuku）和 Root/mjsu 都走当前引擎通道。 */
  private static String helperCommand(Context c, String args) {
    String pkg = c.getPackageName();
    String src = c.getApplicationInfo().sourceDir;
    return "cp -f '"
        + src
        + "' "
        + HELPER_APK
        + " 2>/dev/null; chmod 644 "
        + HELPER_APK
        + " 2>/dev/null; CLASSPATH="
        + HELPER_APK
        + " app_process /system/bin com.maojieshenyou.app.UninstallLockHelper "
        + args
        + " 2>&1";
  }

  private static String runHelper(Context c, String args) {
    if (c == null) return "";
    try {
      if (!Shell.available()) return "";
      String out = Shell.run(helperCommand(c, args));
      return out == null ? "" : out;
    } catch (Throwable ignored) {
      return "";
    }
  }

  /** 查询系统卸载锁当前状态（后台线程调用）。 */
  public static boolean isBlocked(Context c) {
    if (c == null) return false;
    try {
      String pkg = c.getPackageName();
      String out = runHelper(c, "--query '" + pkg + "' " + Platform.userId());
      return out.contains("BLOCKED=true");
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 设置系统级防卸载（setBlockUninstallForUser），无线 Shell / Shizuku / Root 均可。 */
  public static boolean set(Context c, boolean blocked) {
    if (c == null) return false;
    String pkg = c.getPackageName();
    boolean ok = false;
    String out = "";
    try {
      if (Shell.available()) {
        out = Shell.run(
            helperCommand(c, "'" + pkg + "' " + (blocked ? "1" : "0") + " " + Platform.userId()));
        ok = out != null && out.contains(blocked ? "OK_BLOCK" : "OK_UNBLOCK");
      }
    } catch (Throwable t) {
      out = String.valueOf(t);
    }
    if (out == null) out = "";
    if (!ok) {
      try {
        android.content.SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
        if (!sp.getBoolean("uninstall_lock_fail_logged", false)) {
          sp.edit().putBoolean("uninstall_lock_fail_logged", true).apply();
          LockKillerService.addLog(
              "系统卸载锁: 设置失败 " + pkg + (blocked ? " 启用" : " 解除")
                  + "（当前通道不可用/无返回） " + out.trim());
        }
      } catch (Throwable ignored) {
      }
      return false;
    }
    try {
      c.getSharedPreferences("lk_prefs", 0).edit().putBoolean("uninstall_lock_fail_logged", false).apply();
      LockKillerService.addLog(
          "系统卸载锁: " + (blocked ? "启用" : "解除") + " " + pkg + " ok=" + ok
              + (out.trim().length() == 0 ? "" : " " + out.trim()));
    } catch (Throwable ignored) {
    }
    return ok;
  }

  /** 周期健康检查：先用 Shell 查询，确实没锁上才补设，避免每轮都起 app_process。 */
  public static void ensure(final Context c) {
    if (c == null) return;
    try {
      if (GuardPrefs.getBoolean(c, "self_uninstall", false)) return;
      if (!Master.isOn(c)) return;
    } catch (Throwable ignored) {
    }
    long now = System.currentTimeMillis();
    if (now - lastEnsureAt < 60000L) return;
    if (!ensuring.compareAndSet(false, true)) return;
    Bg.runOrNewThread(
        "uninstall-lock-ensure",
        new Runnable() {
          public void run() {
            try {
              // 通道还没连上（例如刚开机/刚重启 App）时不消耗 60 秒冷却，下一轮巡检立即再查。
              if (!Shell.available()) {
                lastEnsureAt = 0L;
                return;
              }
              if (isBlocked(c)) {
                lastEnsureAt = System.currentTimeMillis();
                return;
              }
              boolean ok = set(c, true);
              lastEnsureAt = ok ? System.currentTimeMillis() : (System.currentTimeMillis() - 45000L);
            } catch (Throwable t) {
              lastEnsureAt = 0L;
            } finally {
              ensuring.set(false);
            }
          }
        });
  }
}
