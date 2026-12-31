package com.maojieshenyou.app;

import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 高危权限清单：无障碍 / 悬浮窗 / Shizuku / Root / 设备管理 / 通知读取。
 *
 * <p>判定原则：看「有没有这个能力」（manifest 声明），而不是「现在有没有开着」—— 病毒完全可以在被扫描时先关掉开关躲过去，声明是躲不掉的。 「当前已开启」只作为附加标记显示。
 */
public final class AvPerms {
  public static final String A11Y = "无障碍";
  public static final String OVERLAY = "悬浮窗";
  public static final String SHIZUKU = "Shizuku";
  public static final String ROOT = "Root";
  public static final String ADMIN = "设备管理";
  public static final String NOTIFY = "通知读取";

  public static final class Entry {
    public final String pkg;
    public final String label;
    public final boolean system;
    public boolean fakeSystem;
    public boolean trusted;
    public boolean blacklisted;
    public final List<String> caps = new ArrayList<>();
    public final Set<String> active = new HashSet<>();

    Entry(String pkg, String label, boolean system) {
      this.pkg = pkg;
      this.label = label;
      this.system = system;
    }

    public int score() {
      if (blacklisted) return 100;
      if (trusted) return 0;
      int s = caps.size() + active.size();
      if (fakeSystem) s += 3;
      if (caps.contains(ROOT)) s += 3;
      if (caps.contains(SHIZUKU)) s += 2;
      if (caps.contains(ADMIN)) s += 2;
      if (caps.contains(A11Y)) s += 2;
      return s;
    }
  }

  private AvPerms() {}

  // ---------------------------------------------------------------- 名单

  static Set<String> trusted(Context c) {
    android.content.SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
    if (!sp.contains("av_trusted")) {
      // 默认把当前使用的 AI 客户端（DSH）当可信，避免一进来就红一片；可手动取消
      Set<String> seed = new HashSet<>();
      seed.add("com.dsharnessmobile.shell");
      sp.edit().putStringSet("av_trusted", seed).apply();
      return seed;
    }
    return new HashSet<>(sp.getStringSet("av_trusted", new HashSet<String>()));
  }

  static void setTrusted(Context c, String pkg, boolean on) {
    Set<String> set = trusted(c);
    if (on) set.add(pkg);
    else set.remove(pkg);
    c.getSharedPreferences("lk_prefs", 0).edit().putStringSet("av_trusted", set).apply();
  }

  static Set<String> blacklisted(Context c) {
    return new HashSet<>(
        c.getSharedPreferences("lk_prefs", 0).getStringSet("av_blacklist", new HashSet<String>()));
  }

  static void setBlacklisted(Context c, String pkg, boolean on) {
    Set<String> set = blacklisted(c);
    if (on) set.add(pkg);
    else set.remove(pkg);
    c.getSharedPreferences("lk_prefs", 0).edit().putStringSet("av_blacklist", set).apply();
  }

  // ---------------------------------------------------------------- 采集

  public static List<Entry> collect(Context c) {
    Map<String, Entry> map = new LinkedHashMap<>();
    PackageManager pm = c.getPackageManager();

    // 当前已开启的无障碍
    Set<String> a11yOn = new HashSet<>();
    try {
      String s =
          Settings.Secure.getString(
              c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
      if (s != null) {
        for (String part : s.split(":")) {
          int i = part.indexOf('/');
          if (i > 0) a11yOn.add(part.substring(0, i));
        }
      }
    } catch (Throwable ignored) {
    }

    // 当前已激活的设备管理员
    Set<String> adminOn = new HashSet<>();
    try {
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm != null) {
        List<ComponentName> list = dpm.getActiveAdmins();
        if (list != null)
          for (ComponentName cn : list) {
            if (cn != null) adminOn.add(cn.getPackageName());
          }
      }
    } catch (Throwable ignored) {
    }

    // 当前已开启的通知读取
    Set<String> notifyOn = new HashSet<>();
    try {
      String s =
          Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
      if (s != null) {
        for (String part : s.split(":")) {
          int i = part.indexOf('/');
          if (i > 0) notifyOn.add(part.substring(0, i));
        }
      }
    } catch (Throwable ignored) {
    }

    // Root：当前以 uid 0 在跑的应用进程（能力本身无法从 manifest 推断）
    Set<String> rootPkgs = new HashSet<>();
    try {
      if (RootShell.isAvailable()) {
        String out =
            RootShell.run(
                "ps -A -o UID,NAME 2>/dev/null | awk '$1==0 && $2 ~ /^(com|org)\\./ {print $2}'");
        if (out != null) {
          for (String line : out.split("\n")) {
            String cmd = line.trim();
            if (!cmd.isEmpty()) rootPkgs.add(cmd.split(":")[0]);
          }
        }
      }
    } catch (Throwable ignored) {
    }

    AppOpsManager ops = null;
    try {
      ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
    } catch (Throwable ignored) {
    }

    Set<String> trustedPkgs = trusted(c);
    Set<String> blackPkgs = blacklisted(c);

    List<PackageInfo> all;
    try {
      all = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
    } catch (Throwable t) {
      return new ArrayList<>();
    }

    for (PackageInfo pi : all) {
      if (pi.applicationInfo == null) continue;
      String pkg = pi.packageName;
      if (pkg == null || pkg.equals(c.getPackageName())) continue; // 自己不上榜

      boolean declaredA11y =
          hasServicePermission(pi, "android.permission.BIND_ACCESSIBILITY_SERVICE");
      boolean declaredAdmin =
          hasServicePermission(pi, "android.permission.BIND_DEVICE_ADMIN")
              || hasPerm(pi, "android.permission.BIND_DEVICE_ADMIN");
      boolean declaredNotify =
          hasServicePermission(pi, "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE");
      boolean declaredOverlay = hasPerm(pi, "android.permission.SYSTEM_ALERT_WINDOW");
      boolean declaredShizuku =
          hasPerm(pi, "moe.shizuku.manager.permission.API_V23")
              || hasPerm(pi, "moe.shizuku.manager.permission.API")
              || hasPerm(pi, "moe.shizuku.manager.permission.API_V11");

      boolean overlayOn = false;
      try {
        if (ops != null) {
          overlayOn =
              ops.checkOpNoThrow(
                      AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, pi.applicationInfo.uid, pkg)
                  == AppOpsManager.MODE_ALLOWED;
        }
      } catch (Throwable ignored) {
      }

      boolean shizukuOn = false;
      try {
        shizukuOn =
            pm.checkPermission("moe.shizuku.manager.permission.API_V23", pkg)
                == PackageManager.PERMISSION_GRANTED;
      } catch (Throwable ignored) {
      }

      List<String> caps = new ArrayList<>();
      Set<String> active = new HashSet<>();
      if (declaredA11y) {
        caps.add(A11Y);
        if (a11yOn.contains(pkg)) active.add(A11Y);
      }
      if (declaredOverlay) {
        caps.add(OVERLAY);
        if (overlayOn) active.add(OVERLAY);
      }
      if (declaredShizuku) {
        caps.add(SHIZUKU);
        if (shizukuOn) active.add(SHIZUKU);
      }
      if (declaredAdmin) {
        caps.add(ADMIN);
        if (adminOn.contains(pkg)) active.add(ADMIN);
      }
      if (declaredNotify) {
        caps.add(NOTIFY);
        if (notifyOn.contains(pkg)) active.add(NOTIFY);
      }
      if (rootPkgs.contains(pkg)) {
        caps.add(ROOT);
        active.add(ROOT);
      }

      if (caps.isEmpty()) continue;

      boolean sys = isRealSystemApp(c, pi);
      String label;
      try {
        label = pm.getApplicationLabel(pi.applicationInfo).toString();
      } catch (Throwable t) {
        label = pkg;
      }
      Entry e = new Entry(pkg, label, sys);
      e.caps.addAll(caps);
      e.active.addAll(active);
      e.blacklisted = blackPkgs.contains(pkg);
      // 系统应用默认信任（真系统的能力是系统自身需要的，不该被判高危）；用户手动拉黑除外
      e.trusted = trustedPkgs.contains(pkg) || (sys && !e.blacklisted);
      e.fakeSystem = !sys && looksSystemLabel(label);
      map.put(pkg, e);
    }

    List<Entry> out = new ArrayList<>(map.values());
    java.util.Collections.sort(
        out,
        new java.util.Comparator<Entry>() {
          @Override
          public int compare(Entry a, Entry b) {
            int d = b.score() - a.score();
            if (d != 0) return d;
            return a.label.compareToIgnoreCase(b.label);
          }
        });
    return out;
  }

  // ---------------------------------------------------------------- 工具

  private static boolean hasPerm(PackageInfo pi, String perm) {
    try {
      if (pi.requestedPermissions == null) return false;
      for (String p : pi.requestedPermissions) if (perm.equals(p)) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static boolean hasServicePermission(PackageInfo pi, String perm) {
    try {
      if (pi.services == null) return false;
      for (ServiceInfo si : pi.services) {
        if (si != null && perm.equals(si.permission)) return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  /**
   * 真系统应用判定（多厂商通用）： ① PackageManager 的 FLAG_SYSTEM / FLAG_UPDATED_SYSTEM_APP —— 由扫描分区决定， 第三方 APK 装到
   * /data 拿不到这个标记，所以它本身就是硬证据； ② 系统 uid（< FIRST_APPLICATION_UID）； ③ sharedUserId =
   * android.uid.system； ④ APK 位于任一系统/厂商分区（含 /oem、/mi_ext、/my_product、/cust、/preload 等）。
   * 满足任一条即视为系统应用。
   */
  static boolean isRealSystemApp(Context c, PackageInfo pi) {
    try {
      if (pi == null || pi.applicationInfo == null) return false;
      int flags = pi.applicationInfo.flags;
      if ((flags
              & (android.content.pm.ApplicationInfo.FLAG_SYSTEM
                  | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
          != 0) return true;
      if (pi.applicationInfo.uid < android.os.Process.FIRST_APPLICATION_UID) return true;
      try {
        if ("android.uid.system".equals(pi.sharedUserId)) return true;
      } catch (Throwable ignored) {
      }
      String[] paths = {pi.applicationInfo.sourceDir, pi.applicationInfo.publicSourceDir};
      for (String p : paths) {
        if (p == null) continue;
        if (p.startsWith("/system/")
            || p.startsWith("/system_ext/")
            || p.startsWith("/vendor/")
            || p.startsWith("/product/")
            || p.startsWith("/odm/")
            || p.startsWith("/apex/")
            || p.startsWith("/oem/")
            || p.startsWith("/mi_ext/")
            || p.startsWith("/my_product/")
            || p.startsWith("/my_heytap/")
            || p.startsWith("/cust/")
            || p.startsWith("/preload/")
            || p.startsWith("/special_preload/")
            || p.startsWith("/vendor_dlkm/")) {
          return true;
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** 名字像系统应用（用于识别“伪装系统服务”的第三方）。 */
  static boolean looksSystemLabel(String label) {
    if (label == null) return false;
    String n = label.toLowerCase();
    return n.contains("系统")
        || n.contains("服务")
        || n.contains("安全")
        || n.contains("更新")
        || n.contains("设置")
        || n.contains("设备")
        || n.contains("system")
        || n.contains("service")
        || n.contains("update")
        || n.contains("security")
        || n.contains("settings")
        || n.contains("device")
        || n.contains("manager")
        || n.contains("guard")
        || n.contains("protect");
  }
}
