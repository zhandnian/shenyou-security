package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import java.util.HashSet;
import java.util.Set;

/**
 * 系统关键应用保护名单（v5.49）。
 *
 * <p>目的：清场/反制只针对"普通第三方应用"，绝不把桌面、输入法、安装器、权限控制器、 系统设置、SystemUI 这类一停就影响用户操作的应用一起冻结。否则一次误判就会让
 * 手机看起来"变砖"（没有桌面/没有输入法/无法卸载），这和防护能力无关，只是自伤。
 *
 * <p>同时把"当前默认桌面"和"当前默认输入法"动态加入，覆盖用户装的第三方桌面/输入法。
 */
public final class CriticalApps {

  private static final String[] STATIC = {
    // 系统框架/界面/设置
    "android",
    "com.android.systemui",
    "com.android.settings",
    "com.android.shell",
    "com.android.phone",
    "com.android.incallui",
    "com.android.server.telecom",
    "com.android.bluetooth",
    "com.android.nfc",
    "com.android.providers.settings",
    "com.android.providers.media",
    "com.android.providers.contacts",
    // 安装/权限/卸载确认
    "com.android.packageinstaller",
    "com.google.android.packageinstaller",
    "com.miui.packageinstaller",
    "com.android.permissioncontroller",
    "com.google.android.permissioncontroller",
    "com.android.permissioncontroller.miui",
    // 小米系统
    "com.miui.home",
    "com.miui.securitycenter",
    "com.miui.securityadd",
    "com.lbe.security.miui",
    "com.miui.contentcatcher",
    "com.miui.powerkeeper",
    "com.miui.bugreport",
    "com.miui.cloudservice",
    "com.xiaomi.xmsf",
    "com.xiaomi.market",
    "com.xiaomi.account",
    // 桌面
    "com.android.launcher3",
    "com.google.android.apps.nexuslauncher",
    "com.teslacoilsw.launcher",
    "com.microsoft.launcher",
    // 输入法
    "com.sohu.inputmethod.sogou",
    "com.sohu.inputmethod.sogou.xiaomi",
    "com.baidu.input",
    "com.baidu.input_mi",
    "com.iflytek.inputmethod",
    "com.iflytek.inputmethod.miui",
    "com.google.android.inputmethod.latin",
    "com.android.inputmethod.latin",
    "com.touchtype.swiftkey",
    // 权限/调试/本机依赖
    "com.google.android.gms",
    "com.android.vending",
    "com.google.android.gsf",
    "com.google.android.printservice.recommendation",
    "com.google.android.ext.shared",
    "com.google.android.onetimeinitializer",
    "com.google.android.configupdater",
    "com.android.deskclock",
    "moe.shizuku.privileged.api",
    "me.weishu.kernelsu",
    "com.topjohnwu.magisk",
    "me.bmax.apatch",
    "com.rifsxd.ksunext",
    "com.sukisu.ultra",
    "com.dsharnessmobile.shell",
    "com.local.deepseekshell.offline",
    "com.deepseek.chat",
    "com.deepseek.app",
    "com.dsh.client"
  };

  private static volatile Set<String> cached;
  private static volatile long cachedAt;

  private CriticalApps() {}

  public static Set<String> set(Context c) {
    long now = System.currentTimeMillis();
    Set<String> s = cached;
    if (s != null && now - cachedAt < 10000L) {
      return s;
    }
    HashSet<String> out = new HashSet<String>();
    for (String p : STATIC) {
      out.add(p);
    }
    for (String p : RootEnv.managerPackages()) out.add(p);
    try {
      Intent home = new Intent(Intent.ACTION_MAIN);
      home.addCategory(Intent.CATEGORY_HOME);
      ResolveInfo ri =
          c.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
      if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
        out.add(ri.activityInfo.packageName);
      }
    } catch (Throwable ignored) {
    }
    try {
      String ime =
          Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
      if (ime != null && ime.length() > 0) {
        int slash = ime.indexOf('/');
        out.add(slash > 0 ? ime.substring(0, slash) : ime);
      }
    } catch (Throwable ignored) {
    }
    cached = out;
    cachedAt = now;
    return out;
  }

  /** true = 不允许自动冻结/强杀/撤权；手动面板仍然可以操作 */
  public static boolean isCritical(Context c, String pkg) {
    if (pkg == null || pkg.length() == 0) {
      return false;
    }
    if (set(c).contains(pkg)) {
      return true;
    }
    try {
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      // 不再按 com.google./com.android. 等包名前缀放行（第三方可冒充）；
      // 以 PackageManager 的真实系统标记为准（含预装更新包）。
      return ai != null
          && (ai.flags
                  & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
              != 0;
    } catch (Throwable ignored) {
      return false;
    }
  }
}
