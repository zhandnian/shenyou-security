package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 神游安全 · AttackGuard。 */
public final class AttackGuard {
  private static final String[] IGNORE = {
    "com.android.shell",
    "com.maojieshenyou.app",
    "com.dsh.client",
    "android",
    "com.android.systemui",
    "com.miui.securitycenter",
    "root",
    "shell",
    "system_server",
    "sh",
    "su",
    "bash",
    "toybox",
    "init",
    "logd",
    "magisk",
    "ksud",
    "apd",
    "sukisu",
    "ksunext"
  };
  private static final String KEY_ATTACKERS = "attackers";
  private static final String PREFS = "lk_prefs";
  private static final String TAG = "LKKiller";
  private static volatile long lastTamperAt = 0L;

  private AttackGuard() {}

  public static Set<String> attackers(Context context) {
    return new HashSet(
        context.getSharedPreferences("lk_prefs", 0).getStringSet(KEY_ATTACKERS, new HashSet()));
  }

  public static void clear(Context context) {
    context.getSharedPreferences("lk_prefs", 0).edit().remove(KEY_ATTACKERS).apply();
  }

  private static boolean isIgnored(Context context, String str) {
    if (str == null
        || str.isEmpty()
        || MutualPeers.isPeer(str)
        || CriticalApps.isCritical(context, str)) {
      return true;
    }
    for (String str2 : IGNORE) {
      if (str2.equals(str)) {
        return true;
      }
    }
    try {
      ApplicationInfo applicationInfo = context.getPackageManager().getApplicationInfo(str, 0);
      return (applicationInfo == null
              || (applicationInfo.flags & 1) == 0
              || (applicationInfo.flags & 128) != 0)
          ? false
          : true;
    } catch (Throwable unused) {
    }
    return false;
  }

  private static void remember(Context context, String str) {
    Set<String> setAttackers = attackers(context);
    setAttackers.add(str);
    context
        .getSharedPreferences("lk_prefs", 0)
        .edit()
        .putStringSet(KEY_ATTACKERS, setAttackers)
        .apply();
  }

  public static List<String> scanAndStrike(Context context) {
    ArrayList arrayList = new ArrayList();
    if (!Shell.available() || !Master.isOn(context)) {
      return arrayList;
    }
    try {
      String strRun =
          Shell.run(
              "logcat -d -t 3000 2>/dev/null | grep -E 'Force stopping com.maojieshenyou.app|Killing"
                  + " [0-9]+:com.maojieshenyou.app|lockkiller.*disabled|pm disable.*lockkiller' | tail"
                  + " -20");
      if (strRun == null || strRun.trim().isEmpty()) {
        return arrayList;
      }
      HashSet<String> hashSet = new HashSet<String>();
      for (String line : strRun.split("\n")) {
        if (line.contains("in ShellService") || line.contains("logcat -d")) continue;
        int iIndexOf = line.indexOf("from process:");
        if (iIndexOf > 0) {
          String pid = line.substring(iIndexOf + 13).trim().replaceAll("[^0-9].*$", "");
          if (!pid.isEmpty()) {
            hashSet.add(pid);
          }
        }
      }
      if (hashSet.isEmpty()) {
        return arrayList;
      }
      String strPs = Shell.run("ps -A -o PID,NAME");
      for (String pid : hashSet) {
        for (String line : strPs.split("\n")) {
          String strTrim = line.trim();
          if (!strTrim.startsWith(pid + " ") && !strTrim.startsWith(pid + "\t")) {
            continue;
          }
          String[] parts = strTrim.split("\\s+");
          String name = parts.length >= 2 ? parts[1] : null;
          if (name != null
              && name.contains(".")
              && !name.startsWith("[")
              && !isIgnored(context, name)) {
            if (isWhitelisted(context, name)) {
              // 白名单是硬保护：只警告/记录，不自动强杀、不禁用、不卸载。
              LockKillerService.addLog("白名单应用 " + name + " 触发高风险事件 → 仅警告，不自动处置");
              warnOnly(context, name);
              remember(context, name);
              arrayList.add(name);
              continue;
            }
            remember(context, name);
            // P0：logcat 可被任意应用伪造，旧链不再自动 root 处置；仅上报，交由用户确认/高置信度链
            LockKillerService.addLog("检测到可疑攻击证据（仅上报，不自动处置）： " + name);
            try { com.maojieshenyou.app.defense.CounterStrike.report(context, name, "旧 AttackGuard logcat 证据（仅上报）"); } catch (Throwable ignored) {}
            arrayList.add(name);
          }
        }
      }
    } catch (Throwable th) {
      Log.w(TAG, "AttackGuard 异常: " + th);
    }
    return arrayList;
  }

  /**
   * v5.52：读取 guardian 在“包被删前”抓的 /data/adb/lk_guard/tamper.log， 只对带 uninstall/removing/pkg removed
   * 证据的第三方包反打。 没有可识别的第三方包时只通知，不猜、不误伤。
   */
  public static List<String> scanTamper(Context context) {
    ArrayList<String> out = new ArrayList<>();
    if (context == null || !Master.isOn(context)) {
      return out;
    }
    long now = System.currentTimeMillis();
    if (now - lastTamperAt < 15000L) {
      return out;
    }
    lastTamperAt = now;
    if (!Shell.available()) {
      return out;
    }
    try {
      String localTamper = readLocalTamper(context);
      String ext = "";
      try { ext = com.maojieshenyou.app.defense.SentinelV3.extPath(context); } catch (Throwable ignored) {}
      String tamper =
          localTamper
              + "\n"
              + Shell.run(
                  "cat /data/adb/lk_guard/tamper.log "
                      + (ext.length() > 0 ? ext + "/tamper.log " : "")
                      + "2>/dev/null | tail -200");
      if (tamper == null || tamper.trim().isEmpty()) {
        return out;
      }
      Set<String> pkgs = new HashSet<>();
      Pattern pat = Pattern.compile("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)");
      for (String line : tamper.split("\n")) {
        String low = line.toLowerCase();
        boolean ev =
            low.contains("removing package")
                || low.contains("pkg removed")
                || low.contains("was removed")
                || low.contains("uninstall")
                || low.contains("deletepackage")
                || low.contains("pm uninstall");
        if (!ev) {
          continue;
        }
        Matcher m = pat.matcher(line);
        while (m.find()) {
          String p = m.group(1);
          if (p == null || p.length() < 3 || p.equals(context.getPackageName())) {
            continue;
          }
          pkgs.add(p);
        }
      }
      for (String pkg : pkgs) {
        if (isIgnored(context, pkg)
            || !installed(context, pkg)
            || attackers(context).contains(pkg)) {
          continue;
        }
        if (isWhitelisted(context, pkg)) {
          warnOnly(context, pkg);
          remember(context, pkg);
          LockKillerService.addLog("卸载攻击（白名单）：" + pkg + " → 仅警告");
          out.add(pkg);
          continue;
        }
        remember(context, pkg);
        // P0：tamper.log 仍可能被日志污染，取消自动 root 反打，仅记录/通知
        LockKillerService.addLog("卸载/篡改证据（仅上报，需用户确认）： " + pkg);
        notifyTamper(context, pkg);
        try { com.maojieshenyou.app.defense.CounterStrike.report(context, pkg, "tamper.log 证据（仅上报）"); } catch (Throwable ignored) {}
        out.add(pkg);
      }
      if (out.isEmpty()) {
        notifyTamper(context, null);
      }
    } catch (Throwable t) {
      Log.w(TAG, "scanTamper 异常: " + t);
    }
    return out;
  }

  private static String readLocalTamper(Context c) {
    try {
      java.io.File f = new java.io.File(c.getFilesDir(), "tamper.log");
      if (!f.exists() || f.length() <= 0 || f.length() > 262144L) {
        return "";
      }
      byte[] b = new byte[(int) f.length()];
      java.io.FileInputStream in = new java.io.FileInputStream(f);
      int n = in.read(b);
      in.close();
      return n <= 0 ? "" : new String(b, 0, n, "UTF-8");
    } catch (Throwable t) {
      return "";
    }
  }

  private static boolean installed(Context c, String pkg) {
    try {
      c.getPackageManager().getApplicationInfo(pkg, 0);
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  private static void notifyTamper(Context c, String pkg) {
    try {
      long now = System.currentTimeMillis();
      long last = c.getSharedPreferences("lk_prefs", 0).getLong("tamper_notice_at", 0L);
      if (last > 0L && now - last < 6L * 3600L * 1000L) {
        return;
      }
      c.getSharedPreferences("lk_prefs", 0).edit().putLong("tamper_notice_at", now).apply();
      NotificationManager nm = (NotificationManager) c.getSystemService("notification");
      if (nm == null) {
        return;
      }
      String ch = "mk_warn";
      if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(
            new NotificationChannel(ch, "卸载攻击告警", NotificationManager.IMPORTANCE_HIGH));
      }
      Intent it = new Intent(c, MainActivity.class);
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      PendingIntent pi = PendingIntent.getActivity(c, 0, it, Compat.piFlags(0));
      Notification.Builder b =
          Build.VERSION.SDK_INT >= 26
              ? new Notification.Builder(c, ch)
              : new Notification.Builder(c);
      b.setContentTitle("检测到卸载/删除攻击")
          .setContentText(pkg == null ? "已重装并恢复防护；未识别到可反制的第三方包" : "已对 " + pkg + " 执行反制")
          .setSmallIcon(android.R.drawable.ic_dialog_alert)
          .setContentIntent(pi)
          .setAutoCancel(true);
      nm.notify(0x4D4B54, b.build());
    } catch (Throwable ignored) {
    }
  }

  private static boolean isWhitelisted(Context c, String pkg) {
    try {
      return Whitelist.isEssential(pkg)
          || Whitelist.userWhitelist(c).contains(pkg)
          || c.getPackageName().equals(pkg);
    } catch (Throwable t) {
      return false;
    }
  }

  private static void warnOnly(Context c, String pkg) {
    try {
      NotificationManager nm = (NotificationManager) c.getSystemService("notification");
      if (nm == null) return;
      String ch = "mk_warn";
      if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(
            new NotificationChannel(ch, "白名单攻击警告", NotificationManager.IMPORTANCE_HIGH));
      }
      Intent it = new Intent(c, MainActivity.class);
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      PendingIntent pi = PendingIntent.getActivity(c, 0, it, Compat.piFlags(0));
      Notification.Builder b =
          Build.VERSION.SDK_INT >= 26
              ? new Notification.Builder(c, ch)
              : new Notification.Builder(c);
      b.setContentTitle("白名单应用正在尝试攻击")
          .setContentText(pkg + "：仅警告，未停止/未撤权")
          .setSmallIcon(android.R.drawable.ic_dialog_alert)
          .setContentIntent(pi)
          .setAutoCancel(true);
      nm.notify(("warn:" + pkg).hashCode(), b.build());
    } catch (Throwable ignored) {
    }
  }

  public static void strike(final Context context, final String str) {
    if (isWhitelisted(context, str)) {
      warnOnly(context, str);
      LockKillerService.addLog("白名单硬保护，跳过自动反制: " + str);
      return;
    }
    try {
      if (VirusDb.isKnownVirus(str)) Quarantine.apply(context, str, "病毒库命中");
    } catch (Throwable ignored) {
    }
    try {
      if (context.getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall", false)) return;
    } catch (Throwable ignored) {
    }
    // 白名单应用如果只是持有权限，不会走到这里；只有主动攻击才会进入反制
    if (CriticalApps.isCritical(context, str)) {
      LockKillerService.addLog("反制跳过系统关键应用：" + str + "（避免桌面/输入法/安装器被停）");
      return;
    }

    try {
      Shell.run(
          "am force-stop "
              + str
              + "; for p in $(pidof "
              + str
              + "); do kill -9 $p 2>/dev/null; done; echo ok");
    } catch (Throwable unused2) {
    }
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  Log.i(AttackGuard.TAG, "反制完成 " + str + " : " + Malware.neutralize(context, str));
                } catch (Throwable th) {
                  Log.w(AttackGuard.TAG, "反制失败 " + str + " : " + th);
                }
              }
            });
  }
}
