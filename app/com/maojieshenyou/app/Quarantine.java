package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

/** v17.8：隔离状态以包名+UID 持久化；卸载后仍能按 UID 清理规则。 */
public final class Quarantine {
  private static final String LIST = "/data/local/tmp/maopai_lite/quarantine.list";
  private static final String UID_PREF = "quarantine_uids";

  private Quarantine() {}

  public static boolean isQuarantined(Context c, String pkg) {
    if (c == null || pkg == null) return false;
    try {
      return c.getSharedPreferences("lk_prefs", 0)
          .getStringSet("quarantined", new java.util.HashSet<String>())
          .contains(pkg);
    } catch (Throwable t) {
      return false;
    }
  }

  private static int uidOf(Context c, String pkg) {
    try {
      ApplicationInfo ai =
          c.getPackageManager()
              .getApplicationInfo(
                  pkg,
                  PackageManager.MATCH_UNINSTALLED_PACKAGES
                      | PackageManager.MATCH_DISABLED_COMPONENTS);
      if (ai != null && ai.uid > 0) return ai.uid;
    } catch (Throwable ignored) {
    }
    return storedUid(c, pkg);
  }

  private static int storedUid(Context c, String pkg) {
    try {
      for (String e :
          c.getSharedPreferences("lk_prefs", 0)
              .getStringSet(UID_PREF, new java.util.HashSet<String>())) {
        int i = e.lastIndexOf('|');
        if (i > 0 && e.substring(0, i).equals(pkg)) {
          try {
            return Integer.parseInt(e.substring(i + 1));
          } catch (Throwable ignored) {
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return -1;
  }

  private static void saveUid(Context c, String pkg, int uid) {
    try {
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet(UID_PREF, new java.util.HashSet<String>()));
      for (String e : new java.util.ArrayList<>(set)) {
        if (e.startsWith(pkg + "|")) set.remove(e);
      }
      set.add(pkg + "|" + uid);
      c.getSharedPreferences("lk_prefs", 0).edit().putStringSet(UID_PREF, set).apply();
    } catch (Throwable ignored) {
    }
  }

  private static String deleteRules(int uid) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 16; i++) {
      sb.append("iptables -w -D OUTPUT -m owner --uid-owner ").append(uid).append(" -j DROP 2>/dev/null; ");
      sb.append("iptables -w -D INPUT -m owner --uid-owner ").append(uid).append(" -j DROP 2>/dev/null; ");
    }
    return sb.toString();
  }

  /** 隔离应用：挂起 + 断网 + 撤悬浮窗 + 断后台，并写入隔离清单。 */
  public static synchronized boolean apply(Context c, String pkg, String reason) {
    if (c == null || pkg == null || pkg.isEmpty()) return false;
    if (DefenseMode.get(c) == DefenseMode.A11Y) return false;
    if (Whitelist.isProtected(c, pkg)) return false;
    try {
      int uid = uidOf(c, pkg);
      if (uid <= 0) {
        LockKillerService.addLog("隔离失败，无法取得 UID: " + pkg);
        return false;
      }
      StringBuilder cmd = new StringBuilder();
      // 硬冻结：既 disable-user（系统不再启动）又 suspend（通知/后台全停），再叠 appops+断网
      cmd.append("pm disable-user " + Platform.userArg() + " ").append(pkg).append(" 2>/dev/null; ");
      cmd.append("pm suspend " + Platform.userArg() + " ").append(pkg).append(" 2>/dev/null; ");
      cmd.append("appops set ").append(pkg).append(" SYSTEM_ALERT_WINDOW deny 2>/dev/null; ");
      cmd.append("appops set ").append(pkg).append(" RUN_IN_BACKGROUND ignore 2>/dev/null; ");
      cmd.append("appops set ").append(pkg).append(" RUN_ANY_IN_BACKGROUND ignore 2>/dev/null; ");
      cmd.append("iptables -w -C OUTPUT -m owner --uid-owner ")
          .append(uid)
          .append(" -j DROP 2>/dev/null || iptables -w -I OUTPUT -m owner --uid-owner ")
          .append(uid)
          .append(" -j DROP 2>/dev/null; ");
      cmd.append("iptables -w -C INPUT -m owner --uid-owner ")
          .append(uid)
          .append(" -j DROP 2>/dev/null || iptables -w -I INPUT -m owner --uid-owner ")
          .append(uid)
          .append(" -j DROP 2>/dev/null; ");
      cmd.append("grep -qx '").append(pkg).append("' ").append(LIST)
          .append(" 2>/dev/null || echo '").append(pkg).append("' >> ").append(LIST).append(" 2>/dev/null; echo ok");
      String out = Shell.run(cmd.toString());
      if (out == null || !out.contains("ok")) {
        LockKillerService.addLog("隔离命令失败，未生效: " + pkg);
        return false;
      }
      String verify = Shell.run(
          "dumpsys package " + pkg + " 2>/dev/null | grep -q 'suspended=true' && echo susp; "
              + "pm list packages -d 2>/dev/null | grep -qx 'package:" + pkg + "' && echo disabled; "
              + "iptables -w -C OUTPUT -m owner --uid-owner " + uid + " -j DROP >/dev/null 2>&1 && echo net_out; "
              + "iptables -w -C INPUT -m owner --uid-owner " + uid + " -j DROP >/dev/null 2>&1 && echo net_in; "
              + "echo qdone");
      boolean suspended = verify != null && verify.contains("susp");
      boolean disabled = verify != null && verify.contains("disabled");
      boolean netOut = verify != null && verify.contains("net_out");
      boolean netIn = verify != null && verify.contains("net_in");
      // 至少 disable-user 或 suspend 成功，或两个方向网络规则都生效才记为隔离
      if (!disabled && !suspended && !(netOut && netIn)) {
        LockKillerService.addLog(
            "隔离校验失败，未真正生效: " + pkg + " disabled=" + disabled + " suspend=" + suspended
                + " netOut=" + netOut + " netIn=" + netIn);
        return false;
      }
      saveUid(c, pkg, uid);
      LockKillerService.addLog(
          "隔离校验: " + pkg + " disabled=" + disabled + " suspend=" + suspended + " netOut=" + netOut + " netIn=" + netIn);
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("quarantined", new java.util.HashSet<String>()));
      set.add(pkg);
      c.getSharedPreferences("lk_prefs", 0).edit().putStringSet("quarantined", set).apply();
      LockKillerService.addLog("已隔离: " + pkg + " uid=" + uid + " 原因=" + reason);
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 每天启动时把误隔离的日常应用放出来（微信/支付宝/抖音等） */
  public static void releaseDailyApps(Context c) {
    try {
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("quarantined", new java.util.HashSet<String>()));
      set.addAll(
          new java.util.HashSet<String>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("isolated", new java.util.HashSet<String>())));
      for (String p : set) {
        if (Risks.isDailyProtected(c, p)) release(c, p);
      }
    } catch (Throwable ignored) {
    }
  }

  /** 进程启动时：按 prefs 里的隔离集合重建 iptables 规则（清单被删也能恢复）。 */
  public static void restoreFromPrefs(Context c) {
    try {
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("quarantined", new java.util.HashSet<String>()));
      for (String p : set) {
        try {
          apply(c, p, "启动恢复隔离");
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
  }

  public static synchronized boolean releaseAll(Context c) {
    try {
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("quarantined", new java.util.HashSet<String>()));
      set.addAll(Shield.isolated(c));
      java.util.Set<Integer> uids = new java.util.HashSet<>();
      java.util.Set<String> unresolved = new java.util.HashSet<>();
      StringBuilder restore = new StringBuilder();
      for (String p : set) {
        int u = uidOf(c, p);
        if (u > 0) {
          uids.add(u);
          // 解除隔离：enable/unhide + unsuspend + 恢复 appops + 删网络规则
          restore.append("pm enable " + Platform.userArg() + " ").append(p).append(" 2>/dev/null; ");
          restore.append("pm unhide ").append(p).append(" 2>/dev/null; ");
          restore.append("pm unsuspend " + Platform.userArg() + " ").append(p).append(" 2>/dev/null; ");
          restore.append("appops set ").append(p).append(" RUN_IN_BACKGROUND allow 2>/dev/null; ");
          restore.append("appops set ").append(p).append(" RUN_ANY_IN_BACKGROUND allow 2>/dev/null; ");
          restore.append("appops set ").append(p).append(" SYSTEM_ALERT_WINDOW allow 2>/dev/null; ");
          restore.append("sed -i '/^").append(p).append("$/d' ").append(LIST).append(" 2>/dev/null; ");
        }
        if (u <= 0) {
          unresolved.add(p);
          LockKillerService.addLog("解除全部隔离跳过无 UID 的包: " + p);
        }
      }
      for (Integer u : uids) restore.append(deleteRules(u));
      String out = Shell.run(restore.toString() + "echo ok");
      if (out == null || !out.contains("ok")) {
        LockKillerService.addLog("解除全部隔离命令失败，保留隔离记录");
        return false;
      }
      if (!uids.isEmpty()) {
        StringBuilder verifyCmd = new StringBuilder();
        for (Integer u : uids) {
          verifyCmd.append("iptables -w -S 2>/dev/null | grep -q -- '--uid-owner ").append(u).append("' && echo left; ");
        }
        for (String p : set) {
          if (p != null && !p.isEmpty()) {
            verifyCmd.append("dumpsys package ").append(p)
                .append(" 2>/dev/null | grep -q 'suspended=true' && echo susp_left; ");
            verifyCmd.append("pm list packages -d 2>/dev/null | grep -qx 'package:").append(p).append("' && echo dis_left; ");
          }
        }
        String verify = Shell.run(verifyCmd.toString() + "echo checked");
        if (verify != null && (verify.contains("left") || verify.contains("susp_left") || verify.contains("dis_left"))) {
          LockKillerService.addLog("解除全部隔离不完整，仍有 iptables/suspend 残留，保留记录");
          return false;
        }
      }
      if (!unresolved.isEmpty()) {
        c.getSharedPreferences("lk_prefs", 0)
            .edit()
            .putStringSet("quarantined", unresolved)
            .putStringSet("isolated", unresolved)
            .apply();
        LockKillerService.addLog("解除全部隔离不完整，保留无 UID 记录: " + unresolved);
        return false;
      }
      c.getSharedPreferences("lk_prefs", 0)
          .edit()
          .remove("quarantined")
          .remove(UID_PREF)
          .putStringSet("isolated", new java.util.HashSet<String>())
          .apply();
      Shell.run("rm -f " + LIST + " 2>/dev/null");
      LockKillerService.addLog("已解除全部隔离");
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 解除隔离：按持久化 UID 删除 iptables，恢复 enable/unsuspend/appops。 */
  public static synchronized void release(Context c, String pkg) {
    if (c == null || pkg == null) return;
    try {
      int uid = uidOf(c, pkg);
      if (uid <= 0) {
        LockKillerService.addLog("解除隔离失败，无法确定 UID，保留记录: " + pkg);
        return;
      }
      String out = Shell.run(
          "pm enable " + Platform.userArg() + " " + pkg + " 2>/dev/null; "
              + "pm unhide " + pkg + " 2>/dev/null; "
              + "pm unsuspend " + Platform.userArg() + " " + pkg + " 2>/dev/null; "
              + "appops set " + pkg + " RUN_IN_BACKGROUND allow 2>/dev/null; "
              + "appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow 2>/dev/null; "
              + "appops set " + pkg + " SYSTEM_ALERT_WINDOW allow 2>/dev/null; "
              + deleteRules(uid)
              + "sed -i '/^" + pkg + "$/d' " + LIST + " 2>/dev/null; echo ok");
      if (out == null || !out.contains("ok")) {
        LockKillerService.addLog("解除隔离命令失败，仍保留隔离: " + pkg);
        return;
      }
      String verify = Shell.run(
          "iptables -w -S 2>/dev/null | grep -q -- '--uid-owner " + uid + "' && echo left; "
              + "dumpsys package " + pkg + " 2>/dev/null | grep -q 'suspended=true' && echo susp_left; "
              + "pm list packages -d 2>/dev/null | grep -qx 'package:" + pkg + "' && echo dis_left; "
              + "echo qdone");
      if (verify != null && (verify.contains("left") || verify.contains("susp_left") || verify.contains("dis_left"))) {
        LockKillerService.addLog("解除隔离不完整，状态仍残留: " + pkg + " uid=" + uid);
        return;
      }
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("quarantined", new java.util.HashSet<String>()));
      set.remove(pkg);
      java.util.Set<String> uidSet =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet(UID_PREF, new java.util.HashSet<String>()));
      for (String e : new java.util.ArrayList<>(uidSet)) {
        if (e.startsWith(pkg + "|")) uidSet.remove(e);
      }
      java.util.Set<String> iso =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("isolated", new java.util.HashSet<String>()));
      iso.remove(pkg);
      c.getSharedPreferences("lk_prefs", 0)
          .edit()
          .putStringSet("quarantined", set)
          .putStringSet(UID_PREF, uidSet)
          .putStringSet("isolated", iso)
          .apply();
      LockKillerService.addLog("已解除隔离: " + pkg);
    } catch (Throwable ignored) {
    }
  }
}
