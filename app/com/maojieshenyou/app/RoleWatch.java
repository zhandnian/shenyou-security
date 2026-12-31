package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;

/** v11.3：输入法/默认桌面/默认浏览器劫持监控。 */
public final class RoleWatch {
  private RoleWatch() {}

  private static String get(Context c, String key, String def) {
    try {
      return c.getSharedPreferences("lk_prefs", 0).getString(key, def);
    } catch (Throwable t) {
      return def;
    }
  }

  private static void set(Context c, String key, String v) {
    try {
      c.getSharedPreferences("lk_prefs", 0).edit().putString(key, v).apply();
    } catch (Throwable ignored) {
    }
  }

  public static void tick(Context c) {
    try {
      // 输入法
      String ime =
          Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
      String oldIme = get(c, "watch_ime", null);
      if (oldIme == null) set(c, "watch_ime", ime);
      else if (ime != null && !ime.equals(oldIme)) {
        LockKillerService.addLog("⚠ 默认输入法被改: " + oldIme + " → " + ime);
        set(c, "watch_ime", ime);
      }
      // 默认桌面
      Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
      android.content.pm.ResolveInfo ri =
          c.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
      String homePkg = ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
      String oldHome = get(c, "watch_home", null);
      if (oldHome == null) set(c, "watch_home", homePkg);
      else if (homePkg != null && !homePkg.equals(oldHome)) {
        LockKillerService.addLog("⚠ 默认桌面被改: " + oldHome + " → " + homePkg);
        set(c, "watch_home", homePkg);
      }
    } catch (Throwable ignored) {
    }
  }
}
