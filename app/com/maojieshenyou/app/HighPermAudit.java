package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 高权限组合只读审计：只读展示第三方应用当前持有的高权限组合，不执行任何系统配置修改。 */
public final class HighPermAudit {
  private HighPermAudit() {}

  public static final class Item {
    public String pkg;
    public String label;
    public String caps;
    public String combo;
    public String risk;
    public int score;
    public boolean whitelisted;
    public boolean owner;
    public boolean admin;
    public boolean a11y;
    public boolean usage;
    public boolean overlay;
    public boolean notify;
  }

  public static final class Snapshot {
    public final List<Item> items = new ArrayList<Item>();
    public int thirdPartyCount;
    public String note = "";
    public boolean shellOk;
  }

  private static volatile Snapshot cachedSnapshot;
  private static volatile long cachedAt = 0L;

  /** 给首页高危区使用：20 秒短缓存，避免每次 refreshAll 都跑三条 Shell 查询。 */
  public static synchronized Snapshot collectCached(Context c) {
    long now = System.currentTimeMillis();
    if (cachedSnapshot != null && now - cachedAt < 20000L) return cachedSnapshot;
    Snapshot s = collect(c);
    cachedSnapshot = s;
    cachedAt = now;
    return s;
  }

  public static synchronized void invalidate() {
    cachedSnapshot = null;
    cachedAt = 0L;
  }

  private static final class Facts {
    final Set<String> third = new LinkedHashSet<String>();
    final Set<String> overlay = new HashSet<String>();
    final Set<String> usage = new HashSet<String>();
  }

  /** 性能：把 pm 列表和两条 appops 查询合并成一次 Shell 调用。 */
  private static Facts collectFacts(Context c) {
    Facts f = new Facts();
    try {
      String out =
          Shell.run(
              "pm list packages -3 2>/dev/null; echo __HPA1__; "
                  + "cmd appops query-op SYSTEM_ALERT_WINDOW allow 2>/dev/null; echo __HPA2__; "
                  + "cmd appops query-op GET_USAGE_STATS allow 2>/dev/null");
      if (out == null) return f;
      String[] sections = out.split("__HPA1__|__HPA2__", -1);
      parseLines(sections.length > 0 ? sections[0] : "", f.third, true);
      parseLines(sections.length > 1 ? sections[1] : "", f.overlay, false);
      parseLines(sections.length > 2 ? sections[2] : "", f.usage, false);
    } catch (Throwable ignored) {
    }
    return f;
  }

  private static void parseLines(String text, Set<String> out, boolean packagePrefix) {
    if (text == null) return;
    for (String line : text.split("\n")) {
      line = line.trim();
      if (line.isEmpty()) continue;
      if (packagePrefix) {
        if (!line.startsWith("package:")) continue;
        line = line.substring("package:".length());
      } else {
        int sp = line.indexOf(' ');
        if (sp > 0) line = line.substring(0, sp);
        if (line.startsWith("package:")) line = line.substring("package:".length());
      }
      if (!line.isEmpty()) out.add(line);
    }
  }

  public static Snapshot collect(Context c) {
    Snapshot s = new Snapshot();
    if (c == null) return s;
    Facts facts = collectFacts(c);
    Set<String> third = facts.third;
    s.thirdPartyCount = third.size();
    s.shellOk = Shell.available();
    if (third.isEmpty()) {
      s.note = "无法读取第三方应用列表（需要当前引擎通道可用）";
      return s;
    }

    Set<String> admins = new HashSet<String>();
    Set<String> owners = new HashSet<String>();
    try {
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm != null) {
        List<ComponentName> list = dpm.getActiveAdmins();
        if (list != null) {
          for (ComponentName cn : list) {
            if (cn != null && cn.getPackageName() != null) admins.add(cn.getPackageName());
          }
        }
        owners.addAll(ownerPackages(dpm));
      }
    } catch (Throwable ignored) {
    }

    Set<String> a11y =
        components(
            Settings.Secure.getString(
                c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES));
    Set<String> notify =
        components(
            Settings.Secure.getString(
                c.getContentResolver(), "enabled_notification_listeners"));
    Set<String> overlay = facts.overlay;
    Set<String> usage = facts.usage;

    Set<String> all = new HashSet<String>();
    all.addAll(admins);
    all.addAll(owners);
    all.addAll(a11y);
    all.addAll(notify);
    all.addAll(overlay);
    all.addAll(usage);
    all.retainAll(third);
    all.remove(c.getPackageName());

    PackageManager pm = c.getPackageManager();
    for (String pkg : all) {
      boolean owner = owners.contains(pkg);
      boolean admin = admins.contains(pkg);
      boolean ax = a11y.contains(pkg);
      boolean nt = notify.contains(pkg);
      boolean ov = overlay.contains(pkg);
      boolean us = usage.contains(pkg);
      if (!owner && !admin && !ax && !nt && !ov && !us) continue;

      Item it = new Item();
      it.pkg = pkg;
      it.label = labelOf(pm, pkg);
      it.whitelisted = Whitelist.isProtected(c, pkg);
      it.owner = owner;
      it.admin = admin;
      it.a11y = ax;
      it.usage = us;
      it.overlay = ov;
      it.notify = nt;

      List<String> caps = new ArrayList<String>();
      if (owner) caps.add("设备所有者");
      if (admin) caps.add("设备管理员");
      if (ax) caps.add("无障碍");
      if (us) caps.add("使用情况访问");
      if (ov) caps.add("悬浮窗");
      if (nt) caps.add("通知读取");
      StringBuilder cb = new StringBuilder();
      for (String cap : caps) {
        if (cb.length() > 0) cb.append(" · ");
        cb.append(cap);
      }
      it.caps = cb.toString();

      StringBuilder combo = new StringBuilder();
      addCombo(combo, owner, "设备所有者");
      addCombo(combo, admin && ax, "管理员+无障碍");
      addCombo(combo, ax && us, "无障碍+使用情况");
      addCombo(combo, ax && ov, "无障碍+悬浮窗");
      addCombo(combo, ax && nt, "无障碍+通知读取");
      addCombo(combo, admin && ov, "管理员+悬浮窗");
      it.combo = combo.toString();

      int score = caps.size();
      if (owner) score += 10;
      if (admin) score += 3;
      if (ax) score += 3;
      if (us) score += 2;
      if (ov) score += 2;
      if (nt) score += 2;
      if (it.combo.length() > 0) score += 3;
      if (it.whitelisted) score -= 2;
      it.score = score;
      it.risk =
          it.whitelisted
              ? "白名单"
              : (owner || (admin && ax) || (ax && us) || (ax && ov) || (ax && nt)
                  ? "极高"
                  : (score >= 7 ? "高" : (score >= 4 ? "中" : "关注")));
      s.items.add(it);
    }

    Collections.sort(
        s.items,
        new Comparator<Item>() {
          public int compare(Item a, Item b) {
            if (a.score != b.score) return b.score - a.score;
            return a.label.compareToIgnoreCase(b.label);
          }
        });
    return s;
  }

  private static void addCombo(StringBuilder sb, boolean on, String text) {
    if (!on) return;
    if (sb.length() > 0) sb.append(" · ");
    sb.append(text);
  }

  private static Set<String> thirdParty(Context c) {
    Set<String> out = new LinkedHashSet<String>();
    try {
      String s = Shell.run("pm list packages -3 2>/dev/null");
      if (s == null) return out;
      for (String line : s.split("\n")) {
        line = line.trim();
        if (!line.startsWith("package:")) continue;
        String pkg = line.substring("package:".length()).trim();
        if (!pkg.isEmpty()) out.add(pkg);
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  private static Set<String> ownerPackages(DevicePolicyManager dpm) {
    Set<String> out = new HashSet<String>();
    String[] methods = {
      "getDeviceOwnerComponentOnAnyUser",
      "getDeviceOwnerComponentOnCurrentProfile",
      "getDeviceOwnerComponent"
    };
    for (String m : methods) {
      try {
        Object r = dpm.getClass().getMethod(m).invoke(dpm);
        if (r instanceof ComponentName) {
          String p = ((ComponentName) r).getPackageName();
          if (p != null && !p.isEmpty()) out.add(p);
        } else if (r instanceof String && !((String) r).isEmpty()) {
          out.add((String) r);
        }
      } catch (Throwable ignored) {
      }
      if (!out.isEmpty()) break;
    }
    return out;
  }

  private static Set<String> components(String raw) {
    Set<String> out = new HashSet<String>();
    if (raw == null) return out;
    for (String part : raw.split(":")) {
      if (part == null || part.trim().isEmpty()) continue;
      int slash = part.indexOf('/');
      String pkg = slash > 0 ? part.substring(0, slash) : part;
      pkg = pkg.trim();
      if (!pkg.isEmpty()) out.add(pkg);
    }
    return out;
  }

  private static Set<String> opPackages(Context c, String op) {
    Set<String> out = new HashSet<String>();
    try {
      String s = Shell.run("cmd appops query-op " + op + " allow 2>/dev/null");
      if (s == null) return out;
      for (String line : s.split("\n")) {
        line = line.trim();
        if (line.isEmpty()) continue;
        int sp = line.indexOf(' ');
        if (sp > 0) line = line.substring(0, sp);
        if (line.startsWith("package:")) line = line.substring("package:".length());
        if (!line.isEmpty()) out.add(line);
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  private static String labelOf(PackageManager pm, String pkg) {
    try {
      ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
      return pm.getApplicationLabel(ai).toString();
    } catch (Throwable ignored) {
      return pkg;
    }
  }

}
