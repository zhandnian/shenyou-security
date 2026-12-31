package com.maojieshenyou.app;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.provider.Settings;
import android.util.Log;
import java.util.HashSet;
import java.util.Set;
import rikka.shizuku.ShizukuProvider;

/** 神游安全 · Risks。 */
public final class Risks {
  private static final Set<String> CAPABLE = new HashSet();
  private static long capableAt = 0;

  public static Set<String> accessibilityCapable(Context context) {
    return accessibilityCapable(context, false);
  }

  public static Set<String> accessibilityCapable(Context context, boolean z) {
    Set<String> set = CAPABLE;
    synchronized (set) {
      long jCurrentTimeMillis = System.currentTimeMillis();
      if (!z) {
        long j = capableAt;
        if (j != 0 && jCurrentTimeMillis - j < KeepAlive.EXACT_INTERVAL) {
          return new HashSet(set);
        }
      }
      HashSet hashSet = new HashSet();
      PackageManager packageManager = context.getPackageManager();
      try {
        for (ResolveInfo resolveInfo :
            packageManager.queryIntentServices(
                new Intent("android.accessibilityservice.AccessibilityService"), 0)) {
          if (resolveInfo.serviceInfo != null && resolveInfo.serviceInfo.packageName != null) {
            hashSet.add(resolveInfo.serviceInfo.packageName);
          }
        }
      } catch (Throwable unused) {
      }
      // 只在 queryIntentServices 没有结果时才做全量包扫描兜底。
      // 全量 getInstalledPackages(4) 在高负载/HyperOS 上会阻塞十几秒，是面板展开慢的主因。
      if (hashSet.isEmpty()) {
        try {
          for (PackageInfo packageInfo : packageManager.getInstalledPackages(4)) {
            if (packageInfo.services != null) {
              for (ServiceInfo serviceInfo : packageInfo.services) {
                if (serviceInfo.permission != null
                    && serviceInfo.permission.contains("BIND_ACCESSIBILITY_SERVICE")) {
                  hashSet.add(packageInfo.packageName);
                  break;
                }
              }
            }
          }
        } catch (Throwable unused2) {
        }
      }
      hashSet.addAll(accessibilityPackages(context));
      Set<String> set2 = CAPABLE;
      set2.clear();
      set2.addAll(hashSet);
      capableAt = jCurrentTimeMillis;
      Log.i("LKKiller", "accessibilityCapable n=" + hashSet.size() + " [" + hashSet + "]");
      return hashSet;
    }
  }

  public static Set<String> accessibilityPackages(Context context) {
    HashSet hashSet = new HashSet();
    try {
      String string =
          Settings.Secure.getString(context.getContentResolver(), "enabled_accessibility_services");
      StringBuilder sb = new StringBuilder("accSettingRaw=[");
      sb.append(string == null ? "NULL" : string);
      sb.append("]");
      Log.i("LKKiller", sb.toString());
      if (string == null) {
        return hashSet;
      }
      for (String strSubstring : string.split(":")) {
        if (!strSubstring.isEmpty()) {
          int iIndexOf = strSubstring.indexOf(47);
          if (iIndexOf > 0) {
            strSubstring = strSubstring.substring(0, iIndexOf);
          }
          hashSet.add(strSubstring);
        }
      }
    } catch (Throwable unused) {
    }
    return hashSet;
  }

  public static String badges(boolean z, boolean z2, boolean z3, boolean z4) {
    return badges(z, z2, z3, z4, true);
  }

  public static String badges(boolean z, boolean z2, boolean z3, boolean z4, boolean z5) {
    StringBuilder sb = new StringBuilder();
    if (z) {
      sb.append("♨ROOT ");
    }
    if (z2) {
      sb.append("⚡Shizuku ");
    }
    if (z3) {
      sb.append(z5 ? "♿无障碍 " : "⚙可无障碍 ");
    }
    if (z4) {
      sb.append("◫悬浮窗");
    }
    return sb.toString().trim();
  }

  public static String badges(
      boolean z, boolean z2, boolean z3, boolean z4, boolean z5, boolean z6) {
    String strBadges = badges(z, z2, z3, z4, z5);
    if (!z6) {
      return strBadges;
    }
    if (strBadges.isEmpty()) {
      return "⚙改设置";
    }
    return strBadges + " ⚙改设置";
  }

  public static boolean canWriteSecureSettings(PackageManager packageManager, String str) {
    try {
      return packageManager.checkPermission("android.permission.WRITE_SECURE_SETTINGS", str) == 0;
    } catch (Throwable unused) {
      return false;
    }
  }

  public static boolean hasOverlay(Context context, String str, int i) {
    try {
      return ((AppOpsManager) context.getSystemService("appops"))
              .checkOpNoThrow("android:system_alert_window", i, str)
          == 0;
    } catch (Throwable unused) {
      return false;
    }
  }

  public static boolean hasPermission(PackageManager packageManager, String str, String str2) {
    try {
      PackageInfo packageInfo = packageManager.getPackageInfo(str, 4096);
      if (packageInfo.requestedPermissions != null) {
        for (String str3 : packageInfo.requestedPermissions) {
          if (str2.equals(str3)) {
            return true;
          }
        }
      }
    } catch (Throwable unused) {
    }
    return false;
  }

  public static boolean isSystem(PackageManager packageManager, String str) {
    try {
      return (packageManager.getApplicationInfo(str, 0).flags & 1) != 0;
    } catch (Throwable unused) {
      return true;
    }
  }

  /** v4.28：日常/系统应用保护（自动处置与手动冻结都必须跳过） */
  /** 常见日常应用精确包名（不再按 com.google./com.android. 等前缀放行，防止包名冒充）。 */
  private static final java.util.Set<String> DAILY_EXACT = new java.util.HashSet<>(java.util.Arrays.asList(
      "com.ss.android.ugc.aweme", "com.ss.android.yumme.video",
      "com.tencent.mm", "com.eg.android.AlipayGphone", "com.taobao.taobao",
      "com.tencent.mobileqq", "com.xingin.xhs", "com.sina.weibo", "com.zhihu.android",
      "com.smile.gifmaker", "com.kuaishou.nebula", "com.jingdong.app.mall",
      "com.achievo.vipshop", "com.autonavi.minimap", "com.baidu.BaiduMap",
      "com.sankuai.meituan", "me.ele", "com.dianping.v1", "com.ctrip.ctrip",
      "com.qiyi.video", "com.tencent.qqlive", "com.youku.phone", "com.bilibili.app.in",
      "com.netease.cloudmusic", "com.tencent.qqmusic", "com.alibaba.android.rimet",
      "com.tencent.wework", "com.tencent.tim", "com.tencent.qzone", "com.tencent.weibo",
      "com.unionpay", "com.chinamworld.main", "com.icbc", "com.ccb.mobilebank",
      "com.bankcomm.Bankcomm", "com.cmbchina.ccd.pluto.cmbActivity"
  ));

  /** 无 Context 兼容入口：仅精确日常应用，不做任何包名前缀豁免。 */
  public static boolean isDailyProtected(String pkg) {
    return pkg != null && DAILY_EXACT.contains(pkg);
  }

  /**
   * 带 Context 的日常保护：
   * 1) 精确日常应用；2) PackageManager 真实系统/预装更新标记。
   * 不再按 com.google.* / com.android.* / com.miui.* 等前缀直接放行，避免 com.google.evil 冒充。
   */
  public static boolean isDailyProtected(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty()) return false;
    if (DAILY_EXACT.contains(pkg)) return true;
    if (c != null) {
      try {
        ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
        if (ai != null
            && (ai.flags
                    & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
                != 0) {
          return true;
        }
      } catch (Throwable ignored) {
      }
    }
    return false;
  }

  public static boolean looksRoot(String str) {
    String lowerCase = str.toLowerCase();
    return lowerCase.contains("magisk")
        || lowerCase.contains("kernelsu")
        || lowerCase.contains("supersu")
        || lowerCase.contains("apatch")
        || lowerCase.contains("sukisu")
        || lowerCase.contains("ksunext")
        || lowerCase.contains("kernelsu-next")
        || lowerCase.contains(".root")
        || lowerCase.startsWith("root.")
        || lowerCase.contains("superuser");
  }

  public static int score(boolean z, boolean z2, boolean z3, boolean z4) {
    int i = z ? 8 : 0;
    if (z2) {
      i += 4;
    }
    if (z3) {
      i += 2;
    }
    return z4 ? i + 1 : i;
  }

  public static int uid(PackageManager packageManager, String str) {
    try {
      return packageManager.getApplicationInfo(str, 0).uid;
    } catch (Throwable unused) {
      return -1;
    }
  }

  public static boolean usesShizuku(PackageManager packageManager, String str) {
    try {
      PackageInfo packageInfo = packageManager.getPackageInfo(str, 4096);
      if (packageInfo.requestedPermissions != null) {
        for (String str2 : packageInfo.requestedPermissions) {
          if (ShizukuProvider.PERMISSION.equals(str2)) {
            return true;
          }
        }
      }
    } catch (Throwable unused) {
    }
    return false;
  }
}
