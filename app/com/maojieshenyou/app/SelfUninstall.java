package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;

/** 自卸载流程：先回滚系统/守护，再在最终确认后移除模块、进程和 APK。 */
public final class SelfUninstall {
  private SelfUninstall() {}

  private static void setFlags(Context c, boolean on) {
    try {
      c.getSharedPreferences("lk_prefs", 0).edit()
          .putBoolean("self_uninstall", on)
          .putBoolean("self_uninstall_pending", on).apply();
    } catch (Throwable ignored) {}
    try {
      String flag = "/data/local/tmp/maopai_lite/self_uninstall.flag";
      if (on) {
        Shell.run("mkdir -p /data/local/tmp/maopai_lite; touch " + flag + "; chmod 644 " + flag);
      } else {
        Shell.run("rm -f " + flag + " /data/adb/.mk_master_off");
      }
    } catch (Throwable ignored) {}
    try {
      java.io.File f = new java.io.File(c.getFilesDir(), "self_uninstall.flag");
      if (on) {
        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
        o.write("1".getBytes()); o.close();
      } else if (f.exists()) f.delete();
    } catch (Throwable ignored) {}
  }

  private static void removeAdmin(Context c) {
    try {
      DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService("device_policy");
      if (dpm != null) dpm.removeActiveAdmin(new ComponentName(c, AdminReceiver.class));
    } catch (Throwable ignored) {}
  }

  private static void restoreAdmin(Context c) {
    try {
      DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService("device_policy");
      if (dpm != null) {
        java.lang.reflect.Method m =
            DevicePolicyManager.class.getMethod("setActiveAdmin", ComponentName.class, boolean.class);
        m.invoke(dpm, new ComponentName(c, AdminReceiver.class), Boolean.TRUE);
      }
    } catch (Throwable ignored) {}
  }

  private static void removeA11y(Context c) {
    try {
      String pkg = c.getPackageName();
      String cur = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
      if (cur == null) cur = "";
      cur = cur.trim();
      StringBuilder next = new StringBuilder();
      if (!cur.isEmpty() && !"null".equals(cur)) {
        for (String s : cur.split(":")) {
          if (s == null || s.isEmpty()) continue;
          if (s.startsWith(pkg + "/") || s.startsWith(pkg + "/.")) continue;
          if (next.length() > 0) next.append(':');
          next.append(s);
        }
      }
      Shell.run("settings put secure enabled_accessibility_services '" + next + "' 2>/dev/null; "
          + "settings put secure accessibility_enabled " + (next.length() > 0 ? "1" : "0") + " 2>/dev/null");
    } catch (Throwable ignored) {}
  }

  private static void restoreA11y(Context c) {
    try {
      String pkg = c.getPackageName();
      String comp = pkg + "/" + LockKillerService.class.getName();
      String cur = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
      if (cur == null) cur = "";
      cur = cur.trim();
      boolean has = cur.contains(pkg + "/");
      if (!has) {
        String val = cur.isEmpty() || "null".equals(cur) ? comp : cur + ":" + comp;
        Shell.run("settings put secure enabled_accessibility_services '" + val + "' 2>/dev/null; "
            + "settings put secure accessibility_enabled 1 2>/dev/null");
      }
    } catch (Throwable ignored) {}
  }

  /** 回滚：停止守护/门禁，撤销管理员/无障碍，恢复被我们冻结的应用；尚不删除模块。 */
  public static void rollback(Context c) {
    // 保持当前引擎通道，确保 UninstallLock.set(false) 能通过同一通道解锁（不再重置成默认无线）。
    setFlags(c, true);
    try { UninstallLock.set(c, false); } catch (Throwable ignored) {}
    try { Master.setOn(c, false); Master.reconcile(c); } catch (Throwable ignored) {}
    try { ShellGate.stop(); } catch (Throwable ignored) {}
    try { SelfGuard.restoreFrozenByUs(c); } catch (Throwable ignored) {}
    try { SelfGuard.restorePanelDisabled(c); } catch (Throwable ignored) {}
    try { SelfGuard.setOn(c, false); } catch (Throwable ignored) {}
    removeAdmin(c);
    removeA11y(c);
  }

  /** 最终卸载时的实际清理，不依赖系统卸载确认框。 */
  public static void finish(Context c) {
    setFlags(c, true);
    try { UninstallLock.set(c, false); } catch (Throwable ignored) {}
    removeAdmin(c);
    removeA11y(c);
    try { Master.setOn(c, false); Master.reconcile(c); } catch (Throwable ignored) {}
    try { ShellGate.stop(); } catch (Throwable ignored) {}
    try { SelfGuard.setOn(c, false); } catch (Throwable ignored) {}
    // 模块必须先留给 root 脚本处理；先 removeAll 会杀掉 mjsu/写入通道，导致后续脚本起不来。
    try {
      String script =
          "#!/system/bin/sh\n"
              + "SELF=" + c.getPackageName() + "\n"
              + "CLASSPATH=/data/local/tmp/lk_uninstall_lock.apk app_process /system/bin com.maojieshenyou.app.UninstallLockHelper \"$SELF\" 0 " + Platform.userId() + " >/dev/null 2>&1\n"
              + "dpm remove-active-admin " + Platform.userArg() + " \"$SELF/.AdminReceiver\" >/dev/null 2>&1\n"
              + "rm -f /data/local/tmp/.maopai_self_cmd /data/local/tmp/maopai_lite/cmd.orig 2>/dev/null\n"
              + "CMD=/system/bin/cmd\n"
              + "mkdir -p /data/local/tmp/maopai_lite 2>/dev/null; touch /data/local/tmp/maopai_lite/self_uninstall.flag 2>/dev/null\n"
              + "sleep 1\n"
              + "for p in $(pgrep -f '/data/adb/modules/maopai_guard/|/data/local/tmp/maopai_lite/|"
              + Platform.appDataDir(c)
              + "/files/sentinel|"
              + Platform.appDataDir(c)
              + "/files/volwatch' 2>/dev/null); do "
              + "[ \"$p\" = \"$$\" ] && continue; [ \"$p\" = \"$PPID\" ] && continue; kill -9 \"$p\" 2>/dev/null; done\n"
              + "if [ -x \"$CMD\" ]; then \"$CMD\" package uninstall " + Platform.userArg() + " \"$SELF\" >/dev/null 2>&1; "
              + "else pm uninstall " + Platform.userArg() + " \"$SELF\" >/dev/null 2>&1; fi\n"
              + "umount /system/bin/cmd 2>/dev/null; umount -l /system/bin/cmd 2>/dev/null; "
              + "umount /system/bin/pm 2>/dev/null; umount -l /system/bin/pm 2>/dev/null; "
              + "rm -f /system/bin/cmd.orig 2>/dev/null; "
              + "rm -rf /data/adb/modules/maopai_guard /data/adb/modules_update/maopai_guard "
              + "/data/adb/service.d/maopai_guard.sh /data/adb/shenyou /data/local/tmp/maopai_lite 2>/dev/null\n";
      String b64 = android.util.Base64.encodeToString(script.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
      Shell.run("echo '" + b64 + "' | base64 -d > /data/local/tmp/maopai_self_uninstall.sh; "
          + "chmod 755 /data/local/tmp/maopai_self_uninstall.sh; "
          + "setsid sh /data/local/tmp/maopai_self_uninstall.sh </dev/null >/dev/null 2>&1 & echo started");
    } catch (Throwable ignored) {}
  }

  /** 最终确认框点取消时，恢复刚才暂停的保护。 */
  public static void cancel(Context c) {
    setFlags(c, false);
    try { UninstallLock.set(c, true); } catch (Throwable ignored) {}
    try { Master.setOn(c, true); Master.reconcile(c); } catch (Throwable ignored) {}
    try { SelfGuard.setOn(c, true); } catch (Throwable ignored) {}
    try { ShellGate.ensure(c); } catch (Throwable ignored) {}
    restoreAdmin(c);
    restoreA11y(c);
  }
}
