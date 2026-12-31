package com.maojieshenyou.app;

import android.content.Context;

/** 恢复被禁用、挂起或隐藏的应用；顺序必须是 unhide -> unsuspend -> enable。 */
public final class Recover {
  private Recover() {}

  private static boolean disabled(String out) {
    return out != null && out.contains("package:");
  }

  private static String userLine(String pkg) {
    String out =
        Shell.run(
            "dumpsys package " + pkg + " 2>/dev/null | grep -m1 'User " + Platform.userId() + ":'");
    return out == null ? "" : out.trim();
  }

  private static boolean hidden(String pkg) {
    return userLine(pkg).contains("hidden=true");
  }

  private static boolean suspended(String pkg) {
    return userLine(pkg).contains("suspended=true");
  }

  private static boolean disabledPkg(String pkg) {
    String out = Shell.run(
        "pm list packages -d " + Platform.userArg() + " 2>/dev/null | grep -x 'package:" + pkg + "'");
    return disabled(out);
  }

  private static String applyRecovery(String pkg) {
    // 顺序很重要：hidden 的包 pm enable 会被系统拒绝；
    // suspended 时先 enable 也可能留下禁用状态；install-existing 还可能恢复系统包占位。
    Shell.run("pm install-existing " + Platform.userArg() + " " + pkg + " 2>&1");
    Shell.run("pm unhide " + Platform.userArg() + " " + pkg + " 2>&1");
    Shell.run("pm unsuspend " + Platform.userArg() + " " + pkg + " 2>&1");
    Shell.run("pm enable " + Platform.userArg() + " " + pkg + " 2>&1");
    // 某些包在 install-existing / unhide 后需要再 enable 一次
    if (disabledPkg(pkg) || hidden(pkg) || suspended(pkg)) {
      Shell.run("pm install-existing " + Platform.userArg() + " " + pkg + " 2>&1");
      Shell.run("pm unhide " + Platform.userArg() + " " + pkg + " 2>&1");
      Shell.run("pm unsuspend " + Platform.userArg() + " " + pkg + " 2>&1");
      Shell.run("pm enable " + Platform.userArg() + " " + pkg + " 2>&1");
    }
    return userLine(pkg);
  }

  /** 返回给用户看的结果说明。 */
  public static String restore(Context c, String pkg) {
    if (c == null || pkg == null) return "参数错误";
    StringBuilder sb = new StringBuilder();
    try {
      if (!Shell.available()) return "需要 Root/Shizuku";
      // 先不清理 frozen/quarantine 记录：恢复失败时保留可重试线索
      applyRecovery(pkg);

      try {
        if (SelfGuard.restoreMiuiRunningBlockList(c) > 0) {
          sb.append("已清理 MIUI 禁止运行名单；");
        }
      } catch (Throwable ignored) {
      }

      boolean installed = true;
      try {
        c.getPackageManager().getPackageInfo(pkg, 0);
      } catch (Throwable t) {
        installed = false;
      }
      if (!installed) {
        sb.append("应用未安装，只有 APK 备份才能装回；");
      }

      // 还有 admin / DO 锁着？
      String admins =
          Shell.run(
              "dumpsys device_policy 2>/dev/null | grep -oE '"
                  + pkg
                  + "/[A-Za-z0-9_.$]+' | sort -u");
      boolean hasAdmin = admins != null && admins.trim().length() > 0;
      if (hasAdmin && !pkg.equals(c.getPackageName())) {
        boolean uidRemoved = AdminRemover.removeByTargetUid(c, pkg);
        if (uidRemoved) {
          sb.append("已通过目标 UID 拆除管理员；");
        } else {
          for (String comp : admins.split("\n")) {
            comp = comp.trim();
            if (comp.isEmpty()) continue;
            Shell.run("dpm remove-active-admin " + Platform.userArg() + " " + comp + " 2>&1");
            Shell.run("pm disable " + Platform.userArg() + " " + comp + " 2>&1");
          }
        }
        String again =
            Shell.run(
                "dumpsys device_policy 2>/dev/null | grep -oE '"
                    + pkg
                    + "/[A-Za-z0-9_.$]+' | sort -u");
        if (again != null && again.trim().length() > 0) {
          sb.append("仍被设备所有者/管理员锁定（DO 需先解除设备所有者）；");
        } else {
          sb.append("已拆除管理组件；");
          applyRecovery(pkg);
        }
      }

      String line = userLine(pkg);
      boolean stillHidden = line.contains("hidden=true");
      boolean stillSuspended = line.contains("suspended=true");
      boolean stillDisabled = disabledPkg(pkg);
      if (stillHidden) sb.append("仍在隐藏（可能被 DO 策略强制）；");
      if (stillSuspended) sb.append("仍在挂起（可能被 DO 策略强制）；");
      if (stillDisabled) sb.append("仍在禁用（可能被 DO/系统策略强制）；");
      if (!stillHidden && !stillSuspended && !stillDisabled) {
        try { SelfGuard.unmarkFrozen(c, pkg); } catch (Throwable ignored) {}
        try {
          if (Quarantine.isQuarantined(c, pkg) || Shield.isIsolated(c, pkg)) {
            Quarantine.release(c, pkg);
          }
        } catch (Throwable ignored) {}
        sb.append("已恢复；");
      }
      return sb.length() == 0 ? "已恢复；" : sb.toString();
    } catch (Throwable t) {
      return "恢复异常: " + t;
    }
  }
}
