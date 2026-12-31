package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shell 权限防护引擎：只使用 Shizuku/ADB shell 可做的系统级能力。
 * 不触碰内核、分区、其他应用私有数据；不伪装 Root 能力。
 *
 * 能力上限：AppOps 收敛、危险权限撤销、无障碍/通知监听/悬浮窗清理、
 * 新装/新授权实时处置、白名单断网（复用 VPN 防火墙）、一键锁定。
 */
public final class ShellGuard {
  private ShellGuard() {}

  public interface Done { void done(String report); }

  private static final String PREF = "lk_shellguard";
  private static final long TICK_MS = 20000L;
  private static long lastTickAt = 0L;

  // 实时防护对“新装/新增授权”自动应用的 AppOps（不直接动危险权限，避免误伤）
  private static final String[] AUTO_OPS = new String[] {
      "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND", "AUTO_START", "BACKGROUND_START",
      "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "READ_CLIPBOARD"
  };
  // 一键加固的完整收敛列表
  private static final String[] CLEAN_OPS = new String[] {
      "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "READ_CLIPBOARD", "WRITE_CLIPBOARD"
  };
  private static final String[] FULL_OPS = new String[] {
      "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND", "AUTO_START", "BACKGROUND_START",
      "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "READ_CLIPBOARD", "WRITE_CLIPBOARD",
      "COARSE_LOCATION", "FINE_LOCATION", "CAMERA", "RECORD_AUDIO",
      "READ_CONTACTS", "WRITE_CONTACTS", "READ_CALL_LOG", "WRITE_CALL_LOG",
      "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "READ_PHONE_STATE", "GET_ACCOUNTS"
  };

  public static boolean enabled(Context c) {
    return c != null && c.getSharedPreferences(PREF, 0).getBoolean("shell_guard_enabled", true);
  }

  public static void setEnabled(Context c, boolean on) {
    if (c != null) c.getSharedPreferences(PREF, 0).edit().putBoolean("shell_guard_enabled", on).apply();
  }

  public static boolean auto(Context c) {
    return c != null && c.getSharedPreferences(PREF, 0).getBoolean("shell_guard_auto", true);
  }

  public static void setAuto(Context c, boolean on) {
    if (c != null) c.getSharedPreferences(PREF, 0).edit().putBoolean("shell_guard_auto", on).apply();
  }

  private static void log(Context c, String s) {
    try { LockKillerService.addLog("Shell防护: " + s); } catch (Throwable ignored) {}
  }

  private static Handler main() { return new Handler(Looper.getMainLooper()); }

  // ===================== 白名单与包列表 =====================
  public static Set<String> allowedSet(Context c) {
    HashSet<String> a = new HashSet<String>();
    if (c == null) return a;
    a.add(c.getPackageName());
    a.add("com.dsharnessmobile.shell");
    try { a.addAll(CriticalApps.set(c)); } catch (Throwable ignored) {}
    try {
      android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN);
      home.addCategory(android.content.Intent.CATEGORY_HOME);
      android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(home, 0);
      if (ri != null && ri.activityInfo != null) a.add(ri.activityInfo.packageName);
    } catch (Throwable ignored) {}
    try {
      String ime = android.provider.Settings.Secure.getString(
          c.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
      if (ime != null && ime.indexOf('/') > 0) a.add(ime.substring(0, ime.indexOf('/')));
    } catch (Throwable ignored) {}
    // 绝不能把 Shell 通道/输入法/启动器/root 管理器一起收敛，否则防护会自断
    for (String keep : new String[] {
        "moe.shizuku.privileged.api", "moe.shizuku.manager",
        "com.termux", "com.termux.api", "com.termux.boot",
        "me.bmax.apatch", "com.sukisu.ultra"
    }) a.add(keep);
    for (String keep : RootEnv.managerPackages()) a.add(keep);
    try {
      Set<String> w = GuardPrefs.getStringSet(c, "whitelist", null);
      if (w != null) a.addAll(w);
    } catch (Throwable ignored) {}
    try { for (String p : Whitelist.ESSENTIALS) if (p != null) a.add(p); } catch (Throwable ignored) {}
    try {
      InputMethodManager imm = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
      if (imm != null) for (InputMethodInfo im : imm.getEnabledInputMethodList()) a.add(im.getPackageName());
    } catch (Throwable ignored) {}
    try {
      String def = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
      if (def != null && def.contains("/")) a.add(def.substring(0, def.indexOf('/')));
    } catch (Throwable ignored) {}
    return a;
  }

  private static Set<String> parsePkgs(String out) {
    HashSet<String> s = new HashSet<String>();
    if (out == null) return s;
    for (String line : out.split("\n")) {
      line = line.trim();
      if (!line.startsWith("package:")) continue;
      String p = line.substring("package:".length()).trim();
      if (p.length() > 0) s.add(p);
    }
    return s;
  }

  private static List<String> userPkgs() {
    List<String> l = new ArrayList<String>();
    try { l.addAll(parsePkgs(Shell.run("pm list packages -3 2>/dev/null"))); } catch (Throwable ignored) {}
    Collections.sort(l);
    return l;
  }

  private static Set<String> sysPkgs() {
    try { return parsePkgs(Shell.run("pm list packages -s 2>/dev/null")); } catch (Throwable ignored) { return new HashSet<String>(); }
  }

  private static List<String> protectable(Context c) {
    Set<String> allowed = allowedSet(c);
    List<String> out = new ArrayList<String>();
    for (String p : userPkgs())
      if (!allowed.contains(p) && !Risks.isDailyProtected(c, p)) out.add(p);
    return out;
  }

  /** 给“仅允许白名单联网”用：所有非白名单用户应用。 */
  public static ArrayList<String> networkBlockList(Context c) {
    ArrayList<String> out = new ArrayList<String>(protectable(c));
    Collections.sort(out);
    return out;
  }

  // ===================== 系统入口读取 =====================
  private static Set<String> a11ySet() {
    HashSet<String> s = new HashSet<String>();
    try {
      String v = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
      if (v != null) {
        v = v.trim();
        if (!v.equals("null") && v.length() > 0) for (String x : v.split(":")) if (x.trim().length() > 0) s.add(x.trim());
      }
    } catch (Throwable ignored) {}
    return s;
  }

  private static Set<String> notifSet() {
    HashSet<String> s = new HashSet<String>();
    try {
      String v = Shell.run("settings get secure enabled_notification_listeners 2>/dev/null");
      if (v != null) {
        v = v.trim();
        if (!v.equals("null") && v.length() > 0) for (String x : v.split(":")) if (x.trim().length() > 0) s.add(x.trim());
      }
    } catch (Throwable ignored) {}
    return s;
  }

  private static Set<String> overlaySet() {
    HashSet<String> s = new HashSet<String>();
    try {
      String v = Shell.run("cmd appops query-op SYSTEM_ALERT_WINDOW allow 2>/dev/null");
      if (v != null) {
        for (String line : v.split("\n")) {
          line = line.trim();
          if (line.length() > 0 && line.indexOf('.') > 0 && line.indexOf(' ') < 0) s.add(line);
        }
      }
    } catch (Throwable ignored) {}
    return s;
  }

  private static String admins() {
    try {
      String v = Shell.run("dumpsys device_policy 2>/dev/null | grep -E '^    [a-zA-Z0-9_.]+/' | head -20");
      return v == null ? "" : v.trim();
    } catch (Throwable ignored) { return ""; }
  }

  private static String compPkg(String comp) {
    if (comp == null) return "";
    int i = comp.indexOf('/');
    return i > 0 ? comp.substring(0, i) : comp;
  }

  private static String join(Set<String> s) {
    List<String> l = new ArrayList<String>(s);
    Collections.sort(l);
    StringBuilder sb = new StringBuilder();
    for (String x : l) { if (sb.length() > 0) sb.append(':'); sb.append(x); }
    return sb.toString();
  }

  private static void putCompSetting(String key, Set<String> s) {
    String v = join(s);
    try {
      if (v.length() == 0) Shell.run("settings delete secure " + key + " 2>/dev/null");
      else Shell.run("settings put secure " + key + " '" + v.replace("'", "") + "' 2>/dev/null");
    } catch (Throwable ignored) {}
  }

  // ===================== AppOps =====================
  private static String appOpsCmd(List<String> pkgs, String[] ops) {
    StringBuilder sb = new StringBuilder();
    for (String p : pkgs) {
      for (String op : ops) sb.append("appops set ").append(p).append(' ').append(op).append(" ignore 2>/dev/null; ");
      // 同时强停，确保已运行进程不再持有旧能力
      sb.append("am force-stop ").append(p).append(" 2>/dev/null; ");
    }
    return sb.toString();
  }

  private static String appOpsCmdNoKill(List<String> pkgs, String[] ops) {
    StringBuilder sb = new StringBuilder();
    for (String p : pkgs) for (String op : ops) sb.append("appops set ").append(p).append(' ').append(op).append(" ignore 2>/dev/null; ");
    return sb.toString();
  }

  // ===================== 危险权限撤销 =====================
  private static int revokeDangerous(Context c, List<String> pkgs) {
    int n = 0;
    PackageManager pm = c.getPackageManager();
    StringBuilder sb = new StringBuilder();
    for (String pkg : pkgs) {
      try {
        PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        if (pi.requestedPermissions == null || pi.requestedPermissionsFlags == null) continue;
        for (int i = 0; i < pi.requestedPermissions.length; i++) {
          if ((pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) == 0) continue;
          String p = pi.requestedPermissions[i];
          try {
            PermissionInfo info = pm.getPermissionInfo(p, 0);
            if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS) continue;
          } catch (Throwable ignored) { continue; }
          sb.append("pm revoke ").append(pkg).append(' ').append(p).append(" 2>/dev/null; ");
          n++;
        }
      } catch (Throwable ignored) {}
    }
    if (sb.length() > 0) { try { Shell.run(sb.toString()); } catch (Throwable ignored) {} }
    return n;
  }

  private static Set<String> dangerousGrantSet(Context c, List<String> pkgs) {
    HashSet<String> out = new HashSet<String>();
    try {
      PackageManager pm = c.getPackageManager();
      for (String pkg : pkgs) {
        try {
          PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
          if (pi.requestedPermissions == null || pi.requestedPermissionsFlags == null) continue;
          for (int i = 0; i < pi.requestedPermissions.length; i++) {
            if ((pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) == 0) continue;
            String p = pi.requestedPermissions[i];
            try {
              PermissionInfo info = pm.getPermissionInfo(p, 0);
              if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS) out.add(pkg + "|" + p);
            } catch (Throwable ignored) {}
          }
        } catch (Throwable ignored) {}
      }
    } catch (Throwable ignored) {}
    return out;
  }

  // ===================== 实时防护 tick =====================
  public static void tick(final Context ctx) {
    if (ctx == null) return;
    final Context c = ctx.getApplicationContext();
    if (!enabled(c) || !Shell.available()) return;
    // Shell 防护属于安全护盾的一部分：护盾休眠时暂停实时巡检
    try { if (!Master.isOn(c)) return; } catch (Throwable ignored) {}
    long now = System.currentTimeMillis();
    if (now - lastTickAt < TICK_MS) return;
    lastTickAt = now;
    if (Looper.myLooper() == Looper.getMainLooper()) {
      try { Bg.run("shell-guard-tick", new Runnable() { public void run() { doTick(c); } }); } catch (Throwable ignored) {}
      return;
    }
    doTick(c);
  }

  private static void doTick(Context c) {
    try {
      long now = System.currentTimeMillis();
      SharedPreferences sp = c.getSharedPreferences(PREF, 0);
      List<String> users = userPkgs();
      if (users.isEmpty()) return;
      Set<String> allowed = allowedSet(c);
      Set<String> sys = sysPkgs();
      Set<String> a11y = a11ySet();
      Set<String> notif = notifSet();
      Set<String> overlay = overlaySet();
      Set<String> grants = dangerousGrantSet(c, users);
      String adminNow = admins();
      Set<String> seenPkgs = sp.getStringSet("sg_seen_pkgs", null);
      // 首次升级后，作为安全护盾的一部分自动清理已有非白名单高风险入口；
      // 只处理无障碍/通知监听/悬浮窗/未知安装/剪贴板，不撤销普通应用的运行时权限，避免误伤。
      // P1：首次自动清理由“点击一键加固”显式授权；不因升级/开启护盾而默默清掉用户的无障碍/通知监听
      if (auto(c) && !sp.getBoolean("sg_auto_clean_v2", false)
          && sp.getBoolean("sg_auto_clean_optin", false)) {
        List<String> protect = new ArrayList<String>();
        for (String p : users)
          if (!allowed.contains(p) && !sys.contains(p) && !Risks.isDailyProtected(c, p)) protect.add(p);
        Set<String> keepA11y = new HashSet<String>();
        for (String x : a11y) { String p = compPkg(x); if (allowed.contains(p) || sys.contains(p)) keepA11y.add(x); }
        Set<String> keepNotif = new HashSet<String>();
        for (String x : notif) { String p = compPkg(x); if (allowed.contains(p) || sys.contains(p)) keepNotif.add(x); }
        int overlayDenied = 0;
        StringBuilder ov = new StringBuilder();
        for (String p : overlay) if (!allowed.contains(p) && !sys.contains(p)) { ov.append("appops set ").append(p).append(" SYSTEM_ALERT_WINDOW ignore 2>/dev/null; "); overlayDenied++; }
        if (ov.length() > 0) { try { Shell.run(ov.toString()); } catch (Throwable ignored) {} }
        if (!protect.isEmpty()) { try { Shell.run(appOpsCmdNoKill(protect, CLEAN_OPS)); } catch (Throwable ignored) {} }
        int removedA11y = a11y.size() - keepA11y.size();
        int removedNotif = notif.size() - keepNotif.size();
        putCompSetting("enabled_accessibility_services", keepA11y);
        putCompSetting("enabled_notification_listeners", keepNotif);
        a11y = keepA11y;
        notif = keepNotif;
        // overlay 本地同步为清理后的集合
        Set<String> keepOverlay = new HashSet<String>();
        for (String p : overlay) if (allowed.contains(p) || sys.contains(p)) keepOverlay.add(p);
        overlay = keepOverlay;
        sp.edit().putBoolean("sg_auto_clean_v2", true).apply();
        String clean = "已自动清理非白名单用户应用：无障碍 " + removedA11y + " 项、通知监听 " + removedNotif
            + " 项、悬浮窗 " + overlayDenied + " 项；已拒绝未知安装/剪贴板/悬浮窗；新装应用将继续自动限制后台/自启动";
        log(c, clean);
        notify(c, "Shell 防护已并入安全护盾", clean);
      }
      if (seenPkgs == null) {
        sp.edit()
            .putStringSet("sg_seen_pkgs", new HashSet<String>(users))
            .putStringSet("sg_seen_a11y", new HashSet<String>(a11y))
            .putStringSet("sg_seen_notif", new HashSet<String>(notif))
            .putStringSet("sg_seen_overlay", new HashSet<String>(overlay))
            .putStringSet("sg_seen_grants", new HashSet<String>(grants))
            .putString("sg_seen_admins", adminNow)
            .putLong("sg_last_tick", now)
            .apply();
        log(c, "实时防护基线已建立（用户应用 " + users.size() + " 个）");
        return;
      }
      Set<String> seenA11y = sp.getStringSet("sg_seen_a11y", new HashSet<String>());
      Set<String> seenNotif = sp.getStringSet("sg_seen_notif", new HashSet<String>());
      Set<String> seenOverlay = sp.getStringSet("sg_seen_overlay", new HashSet<String>());
      Set<String> seenGrants = sp.getStringSet("sg_seen_grants", new HashSet<String>());
      String seenAdmins = sp.getString("sg_seen_admins", "");
      boolean auto = auto(c);
      List<String> newPkgs = new ArrayList<String>();
      for (String p : users) if (!seenPkgs.contains(p) && !allowed.contains(p) && !sys.contains(p)) newPkgs.add(p);
      Set<String> newA11y = new HashSet<String>();
      for (String x : a11y) if (!seenA11y.contains(x) && !allowed.contains(compPkg(x)) && !sys.contains(compPkg(x))) newA11y.add(x);
      Set<String> newNotif = new HashSet<String>();
      for (String x : notif) if (!seenNotif.contains(x) && !allowed.contains(compPkg(x)) && !sys.contains(compPkg(x))) newNotif.add(x);
      Set<String> newOverlay = new HashSet<String>();
      for (String x : overlay) if (!seenOverlay.contains(x) && !allowed.contains(x) && !sys.contains(x)) newOverlay.add(x);
      Set<String> newGrants = new HashSet<String>();
      for (String g : grants) {
        if (seenGrants.contains(g)) continue;
        int i = g.indexOf('|');
        if (i <= 0) continue;
        String p = g.substring(0, i);
        if (!allowed.contains(p) && !sys.contains(p)) newGrants.add(g);
      }

      int acts = 0;
      if (auto) {
        if (!newPkgs.isEmpty()) {
          try { Shell.run(appOpsCmdNoKill(newPkgs, AUTO_OPS)); } catch (Throwable ignored) {}
          acts++;
        }
        if (!newA11y.isEmpty()) {
          Set<String> keep = new HashSet<String>(a11y); keep.removeAll(newA11y);
          putCompSetting("enabled_accessibility_services", keep); acts++;
        }
        if (!newNotif.isEmpty()) {
          Set<String> keep = new HashSet<String>(notif); keep.removeAll(newNotif);
          putCompSetting("enabled_notification_listeners", keep); acts++;
        }
        if (!newOverlay.isEmpty()) {
          StringBuilder sb = new StringBuilder();
          for (String p : newOverlay) sb.append("appops set ").append(p).append(" SYSTEM_ALERT_WINDOW ignore 2>/dev/null; ");
          try { Shell.run(sb.toString()); } catch (Throwable ignored) {}
          acts++;
        }
        if (!newGrants.isEmpty()) {
          StringBuilder sb = new StringBuilder();
          for (String g : newGrants) {
            int i = g.indexOf('|');
            if (i > 0) sb.append("pm revoke ").append(g.substring(0, i)).append(' ').append(g.substring(i + 1)).append(" 2>/dev/null; ");
          }
          try { Shell.run(sb.toString()); } catch (Throwable ignored) {}
          acts++;
        }
      }
      boolean adminChanged = adminNow != null && !adminNow.equals(seenAdmins);
      if (!newPkgs.isEmpty() || !newA11y.isEmpty() || !newNotif.isEmpty() || !newOverlay.isEmpty() || !newGrants.isEmpty() || adminChanged) {
        StringBuilder msg = new StringBuilder();
        if (!newPkgs.isEmpty()) msg.append("发现新装应用 ").append(newPkgs.size()).append(" 个").append(auto ? "，已收敛后台/悬浮窗/安装未知/剪贴板" : "").append("；");
        if (!newA11y.isEmpty()) msg.append("新增无障碍 ").append(newA11y.size()).append(" 项").append(auto ? "，已移除" : "").append("；");
        if (!newNotif.isEmpty()) msg.append("新增通知监听 ").append(newNotif.size()).append(" 项").append(auto ? "，已移除" : "").append("；");
        if (!newOverlay.isEmpty()) msg.append("新增悬浮窗 ").append(newOverlay.size()).append(" 项").append(auto ? "，已拒绝" : "").append("；");
        if (!newGrants.isEmpty()) msg.append("新增危险权限授权 ").append(newGrants.size()).append(" 项").append(auto ? "，已撤销" : "").append("；");
        if (adminChanged) msg.append("设备管理员发生变化；");
        String s = msg.toString();
        log(c, s);
        notify(c, "Shell 防护处置", s);
      }
      // 更新基线
      sp.edit()
          .putStringSet("sg_seen_pkgs", new HashSet<String>(users))
          .putStringSet("sg_seen_a11y", new HashSet<String>(a11y))
          .putStringSet("sg_seen_notif", new HashSet<String>(notif))
          .putStringSet("sg_seen_overlay", new HashSet<String>(overlay))
          .putStringSet("sg_seen_grants", new HashSet<String>(grants))
          .putString("sg_seen_admins", adminNow)
          .putLong("sg_last_tick", now)
          .apply();
    } catch (Throwable t) {
      log(c, "tick 异常: " + t);
    }
  }

  // ===================== 一键加固 / 一键锁定 =====================
  public static void harden(final Context ctx, final boolean lockdown, final Done done) {
    if (ctx == null) { if (done != null) done.done("上下文为空"); return; }
    final Context c = ctx.getApplicationContext();
    new Thread(new Runnable() {
      public void run() {
        final String report = doHarden(c, lockdown);
        if (done != null) main().post(new Runnable() { public void run() { done.done(report); } });
      }
    }, "shell-guard-harden").start();
  }

  private static String doHarden(Context c, boolean lockdown) {
    StringBuilder sb = new StringBuilder();
    if (!Shell.available()) return "Shell（Shizuku/ADB）不可用，无法执行防护加固。";
    List<String> users = userPkgs();
    Set<String> allowed = allowedSet(c);
    Set<String> sys = sysPkgs();
    List<String> target = new ArrayList<String>();
    for (String p : users) if (!allowed.contains(p) && !sys.contains(p)) target.add(p);
    sb.append("Shell 防护加固\n用户应用：").append(users.size()).append(" 个\n白名单/系统保护：").append(allowed.size()).append(" 个\n待收敛：").append(target.size()).append(" 个\n\n");
    if (target.isEmpty()) { sb.append("没有需要收敛的非白名单用户应用。\n"); return sb.toString(); }
    int revoked = revokeDangerous(c, target);
    try { Shell.run(appOpsCmd(target, FULL_OPS)); } catch (Throwable ignored) {}
    Set<String> a11y = a11ySet();
    Set<String> keepA11y = new HashSet<String>();
    for (String x : a11y) { String p = compPkg(x); if (allowed.contains(p) || sys.contains(p)) keepA11y.add(x); }
    putCompSetting("enabled_accessibility_services", keepA11y);
    Set<String> notif = notifSet();
    Set<String> keepNotif = new HashSet<String>();
    for (String x : notif) { String p = compPkg(x); if (allowed.contains(p) || sys.contains(p)) keepNotif.add(x); }
    putCompSetting("enabled_notification_listeners", keepNotif);
    Set<String> overlay = overlaySet();
    StringBuilder ov = new StringBuilder();
    int overlayDenied = 0;
    for (String p : overlay) if (!allowed.contains(p) && !sys.contains(p)) { ov.append("appops set ").append(p).append(" SYSTEM_ALERT_WINDOW ignore 2>/dev/null; "); overlayDenied++; }
    if (ov.length() > 0) { try { Shell.run(ov.toString()); } catch (Throwable ignored) {} }
    if (lockdown) {
      StringBuilder fs = new StringBuilder();
      List<String> safeTarget = new ArrayList<String>();
      for (String p : target) {
        if (!Risks.isDailyProtected(c, p) && !CriticalApps.isCritical(c, p)) safeTarget.add(p);
      }
      target = safeTarget;
      for (String p : target) fs.append("am force-stop ").append(p).append(" 2>/dev/null; ");
      try { Shell.run(fs.toString()); } catch (Throwable ignored) {}
    }
    SharedPreferences sp = c.getSharedPreferences(PREF, 0);
    sp.edit()
        .putBoolean("shell_guard_enabled", true)
        .putBoolean("shell_guard_auto", true)
        .putBoolean("sg_auto_clean_v2", true)
        .putBoolean("sg_auto_clean_optin", true)
        .putStringSet("sg_seen_pkgs", new HashSet<String>(users))
        .putStringSet("sg_seen_a11y", new HashSet<String>(a11y))
        .putStringSet("sg_seen_notif", new HashSet<String>(notif))
        .putStringSet("sg_seen_overlay", new HashSet<String>(overlay))
        .putStringSet("sg_seen_grants", dangerousGrantSet(c, users))
        .putString("sg_seen_admins", admins())
        .putLong("sg_last_tick", System.currentTimeMillis())
        .apply();
    String summary = "已收敛 " + target.size() + " 个非白名单用户应用\n"
        + "AppOps 限制：" + FULL_OPS.length + " 项/应用\n"
        + "危险权限撤销：" + revoked + " 项\n"
        + "无障碍已清理：" + (a11y.size() - keepA11y.size()) + " 项\n"
        + "通知监听已清理：" + (notif.size() - keepNotif.size()) + " 项\n"
        + "悬浮窗已拒绝：" + overlayDenied + " 项\n"
        + (lockdown ? "已强停非白名单应用\n" : "")
        + "实时防护/自动处置已开启";
    sb.append(summary).append("\n");
    log(c, summary.replace("\n", " · "));
    notify(c, "Shell 防护加固完成", "已收敛 " + target.size() + " 个非白名单用户应用（" + (lockdown ? "锁定" : "加固") + "）");
    return sb.toString();
  }

  // ===================== 巡检报告 =====================
  public static void scan(final Context ctx, final Done done) {
    if (ctx == null) { if (done != null) done.done("上下文为空"); return; }
    final Context c = ctx.getApplicationContext();
    new Thread(new Runnable() {
      public void run() {
        final String r = doScan(c);
        if (done != null) main().post(new Runnable() { public void run() { done.done(r); } });
      }
    }, "shell-guard-scan").start();
  }

  private static String doScan(Context c) {
    StringBuilder sb = new StringBuilder();
    sb.append("Shell 防护巡检\n");
    sb.append("Shell 通道：").append(Shell.available() ? "可用" : "不可用").append("\n");
    SharedPreferences sp = c.getSharedPreferences(PREF, 0);
    sb.append("实时防护：").append(enabled(c) ? "开" : "关").append(" · 自动处置：").append(auto(c) ? "开" : "关").append("\n");
    long lt = sp.getLong("sg_last_tick", 0L);
    sb.append("上次巡检：").append(lt > 0 ? new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA).format(new java.util.Date(lt)) : "尚未").append("\n\n");
    if (!Shell.available()) return sb.append("请先启用 Shizuku/ADB shell 通道。").toString();
    List<String> users = userPkgs();
    Set<String> allowed = allowedSet(c);
    Set<String> sys = sysPkgs();
    List<String> target = new ArrayList<String>();
    for (String p : users) if (!allowed.contains(p) && !sys.contains(p)) target.add(p);
    Set<String> a11y = a11ySet();
    Set<String> notif = notifSet();
    Set<String> overlay = overlaySet();
    int badA11y = 0, badNotif = 0, badOverlay = 0;
    List<String> a11yBad = new ArrayList<String>(), notifBad = new ArrayList<String>(), overlayBad = new ArrayList<String>();
    for (String x : a11y) { String p = compPkg(x); if (!allowed.contains(p) && !sys.contains(p)) { badA11y++; a11yBad.add(x); } }
    for (String x : notif) { String p = compPkg(x); if (!allowed.contains(p) && !sys.contains(p)) { badNotif++; notifBad.add(x); } }
    for (String x : overlay) if (!allowed.contains(x) && !sys.contains(x)) { badOverlay++; overlayBad.add(x); }
    String admins = admins();
    int riskApps = 0;
    List<String> risky = new ArrayList<String>();
    PackageManager pm = c.getPackageManager();
    for (String pkg : target) {
      try {
        PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        if (pi.requestedPermissions == null || pi.requestedPermissionsFlags == null) continue;
        int g = 0;
        for (int i = 0; i < pi.requestedPermissions.length; i++) {
          if ((pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) == 0) continue;
          try {
            PermissionInfo info = pm.getPermissionInfo(pi.requestedPermissions[i], 0);
            if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS) g++;
          } catch (Throwable ignored) {}
        }
        if (g > 0) { riskApps++; if (risky.size() < 12) risky.add(pkg + " (" + g + ")"); }
      } catch (Throwable ignored) {}
    }
    sb.append("用户应用：").append(users.size()).append(" · 非白名单：").append(target.size()).append(" · 已授权危险权限：").append(riskApps).append("\n\n");
    sb.append("非白名单无障碍：").append(badA11y).append(" 项\n");
    for (int i = 0; i < Math.min(5, a11yBad.size()); i++) sb.append("  · ").append(a11yBad.get(i)).append("\n");
    sb.append("非白名单通知监听：").append(badNotif).append(" 项\n");
    for (int i = 0; i < Math.min(5, notifBad.size()); i++) sb.append("  · ").append(notifBad.get(i)).append("\n");
    sb.append("非白名单悬浮窗：").append(badOverlay).append(" 项\n");
    for (int i = 0; i < Math.min(5, overlayBad.size()); i++) sb.append("  · ").append(overlayBad.get(i)).append("\n");
    sb.append("\n设备管理员：\n").append(admins.length() == 0 ? "（无）" : admins).append("\n");
    if (!risky.isEmpty()) { sb.append("\n已授权危险权限的非白名单应用（前 12 个）：\n"); for (String x : risky) sb.append("  · ").append(x).append("\n"); }
    int issues = badA11y + badNotif + badOverlay + riskApps;
    sb.append("\n待处置项：").append(issues).append("\n");
    sb.append(issues > 0 ? "可点「一键加固」收敛全部非白名单用户应用；" : "当前基线较干净；");
    sb.append("实时防护会继续拦截新增权限/新装应用。\n");
    return sb.toString();
  }

  // ===================== 通知 =====================
  private static void notify(Context c, String title, String text) {
    try {
      NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) return;
      String ch = "maopai_shell_guard";
      if (Build.VERSION.SDK_INT >= 26) {
        NotificationChannel channel = new NotificationChannel(ch, "Shell 防护", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("Shizuku/ADB shell 防护告警");
        nm.createNotificationChannel(channel);
      }
      Intent it = new Intent(c, WhitelistActivity.class).putExtra(WhitelistActivity.EXTRA_MODE, "shell");
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      PendingIntent pi = PendingIntent.getActivity(c, 0x5f01, it,
          PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
      Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, ch) : new Notification.Builder(c);
      b.setSmallIcon(c.getApplicationInfo().icon);
      b.setContentTitle(title);
      b.setContentText(text == null ? "" : (text.length() > 120 ? text.substring(0, 120) + "…" : text));
      b.setContentIntent(pi);
      b.setAutoCancel(true);
      nm.notify(0x5f02, b.build());
    } catch (Throwable ignored) {}
  }
}
