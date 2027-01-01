package com.maojieshenyou.app;

import android.content.Context;
import java.util.HashSet;
import java.util.Set;
import rikka.shizuku.ShizukuProvider;

/** 神游安全 · Whitelist。 */
public final class Whitelist {
  public static final String[] ESSENTIALS = {
    ShizukuProvider.MANAGER_APPLICATION_ID,
    "me.weishu.kernelsu",
    "com.topjohnwu.magisk",
    "eu.chainfire.supersu",
    "me.bmax.apatch",
    "com.rifsxd.ksunext",
    "com.sukisu.ultra",
    "com.dsh.client",
    "com.dsharnessmobile.shell",
    "com.local.deepseekshell.offline",
    "com.deepseek.chat",
    "com.deepseek.app",
    "com.youlong.tool"
  };

  public static boolean isEssential(String pkg) {
    if (pkg == null) {
      return false;
    }
    for (String s : ESSENTIALS) {
      if (s.equals(pkg)) {
        return true;
      }
    }
    return false;
  }

  /** v4.89：内置白名单只存在代码里，不再塞进用户白名单；把历史残留清掉 */
  public static synchronized void migrate(Context c) {
    try {
      java.util.Set<String> wl =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("whitelist", new java.util.HashSet<String>()));
      boolean changed = false;
      for (String s : ESSENTIALS) {
        if (wl.remove(s)) {
          changed = true;
        }
      }
      if (changed) {
        c.getSharedPreferences("lk_prefs", 0).edit().putStringSet("whitelist", wl).apply();
      }
    } catch (Throwable ignored) {
    }
  }

  public static final String PREFS = "lk_prefs";
  private static final String SEED_FLAG = "seeded_v2";

  public static Set<String> essentialSet() {
    HashSet hashSet = new HashSet();
    for (String str : ESSENTIALS) {
      hashSet.add(str);
    }
    return hashSet;
  }

  /** v4.90：重置 = 清空用户自定义白名单；内置放行（ESSENTIALS）本来就不存 pref */
  public static synchronized void resetToEssentials(Context context) {
    context
        .getSharedPreferences("lk_prefs", 0)
        .edit()
        .putStringSet("whitelist", new HashSet<String>())
        .putBoolean(SEED_FLAG, true)
        .putBoolean("seeded_v1", true)
        .apply();
  }

  public static synchronized void seedIfNeeded(Context context) {
    migrate(context);
    context
        .getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean(SEED_FLAG, true)
        .putBoolean("seeded_v1", true)
        .apply();
  }

  /** v4.91：用户自定义白名单（排除内置放行） */
  public static synchronized java.util.Set<String> userWhitelist(Context c) {
    java.util.Set<String> set =
        new java.util.HashSet<>(GuardPrefs.getStringSet(c, "whitelist", new java.util.HashSet<String>()));
    java.util.Iterator<String> it = set.iterator();
    while (it.hasNext()) {
      if (isEssential(it.next())) {
        it.remove();
      }
    }
    return set;
  }

  /** v4.91：加入自定义白名单；内置放行直接返回 false，不写入 */
  public static synchronized boolean addUser(Context c, String pkg) {
    if (pkg == null || isEssential(pkg) || pkg.equals(c.getPackageName())) {
      return false;
    }
    java.util.Set<String> set = userWhitelist(c);
    set.add(pkg);
    c.getSharedPreferences("lk_prefs", 0).edit().putStringSet("whitelist", set).apply();
    try { ShellGate.refreshAllow(c); } catch (Throwable ignored) {}
    return true;
  }

  public static synchronized boolean removeUser(Context c, String pkg) {
    if (c == null || pkg == null) return false;
    java.util.Set<String> set = userWhitelist(c);
    if (!set.remove(pkg)) return false;
    c.getSharedPreferences("lk_prefs", 0).edit().putStringSet("whitelist", set).apply();
    try { ShellGate.refreshAllow(c); } catch (Throwable ignored) {}
    return true;
  }

  /**
   * 显式强杀/清场的专用保护边界：只保护自身、内置放行（桌面/输入法/DSH/游龙/Shizuku/Root 管理器）、
   * 系统关键应用、录屏、用户自己加入的白名单。
   * 日常/可信应用（微信/QQ/支付宝/抖音等）不再挡住用户手动触发的“强杀/清场”；自动处置仍走 isProtected。
   */
  public static boolean isStrongKillProtected(Context c, String pkg) {
    if (c == null || pkg == null || pkg.isEmpty()) return true;
    try {
      if (pkg.equals(c.getPackageName())) return true;
      if (isEssential(pkg)) return true;
      if (isScreenRecorder(pkg)) return true;
      if (CriticalApps.isCritical(c, pkg)) return true;
      // 历史版本/自动保护会把日常应用（微信/QQ/支付宝/抖音等）与病毒库可信应用写进 whitelist；
      // 显式强杀/清场时它们不再豁免（否则用户手动清场时这些应用永远杀不掉，强度很低）。
      // 用户自己加入的非日常/非可信白名单仍然保护。
      if (Risks.isDailyProtected(c, pkg) || VirusDb.isTrusted(pkg)) return false;
      if (userWhitelist(c).contains(pkg)) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** 统一保护判定：内置放行 / 自定义白名单 / 病毒白名单 / 关键系统应用 / 自身。 所有"处置/强停/压制"路径都应该先过这一关，避免两套白名单各写一套逻辑。 */
  /** 录屏/投屏类：系统工具，禁止被清场误杀 */
  public static boolean isScreenRecorder(String pkg) {
    if (pkg == null) return false;
    // 精确已知录屏包；不再按 "screenrecord"/"screencast" 子串放行（可被 com.evil.screenrecorder 绕过）
    switch (pkg) {
      case "com.miui.screenrecorder":
      case "com.sec.android.app.screenrecorder":
      case "com.oneplus.screenrecord":
      case "com.coloros.screenrecorder":
      case "com.oppo.screenrecorder":
      case "com.vivo.screenrecord":
      case "com.huawei.screenrecord":
      case "com.hihonor.screenrecord":
      case "com.android.screenrecord":
      case "com.google.android.screenrecord":
        return true;
      default:
        return false;
    }
  }

  public static boolean isProtected(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty()) return true;
    try {
      if (pkg.equals(c.getPackageName())) return true;
      if (isEssential(pkg)) return true;
      if (isScreenRecorder(pkg)) return true;
      if (VirusDb.isTrusted(pkg)) return true;
      if (CriticalApps.isCritical(c, pkg)) return true;
      if (userWhitelist(c).contains(pkg)) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** 本机已安装的内置放行应用（用于白名单页展示） */
  public static java.util.List<String> installedEssentials(Context c) {
    java.util.List<String> out = new java.util.ArrayList<>();
    try {
      android.content.pm.PackageManager pm = c.getPackageManager();
      for (String pkg : ESSENTIALS) {
        try {
          pm.getApplicationInfo(pkg, 0);
          out.add(pkg);
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
    return out;
  }
}
