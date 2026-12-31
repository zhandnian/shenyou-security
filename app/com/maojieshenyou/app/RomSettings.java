package com.maojieshenyou.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

/** v11.3：各厂商系统设置页跳转（自启动/后台弹出/省电/电池）。 */
public final class RomSettings {
  private RomSettings() {}

  private static boolean open(Activity a, String pkg, String cls) {
    try {
      Intent i = new Intent();
      i.setComponent(new ComponentName(pkg, cls));
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      a.startActivity(i);
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static void openAutoStart(Activity a) {
    for (String[] p : RomCaps.autostartActivities()) if (open(a, p[0], p[1])) return;
    openAppInfo(a);
  }

  public static void openBackgroundPopup(Activity a) {
    if (Platform.isMiuiFamily()) {
      try {
        Intent i = new Intent("miui.intent.action.APP_PERM_EDITOR");
        i.setClassName(
            "com.miui.securitycenter",
            "com.miui.permcenter.permissions.PermissionsEditorActivity");
        i.putExtra("extra_pkgname", a.getPackageName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i);
        return;
      } catch (Throwable ignored) {
      }
    }
    // 非 MIUI / HyperOS：没有统一入口时回退到应用详情，避免误跳缺失的组件。
    openAppInfo(a);
  }

  public static void openPowerSave(Activity a) {
    openAppInfo(a);
  }

  public static void openBattery(Activity a) {
    try {
      Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      a.startActivity(i);
      return;
    } catch (Throwable ignored) {
    }
    openAppInfo(a);
  }

  public static void openAppInfo(Activity a) {
    try {
      Intent i =
          new Intent(
              Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              Uri.parse("package:" + a.getPackageName()));
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      a.startActivity(i);
    } catch (Throwable ignored) {
    }
  }
}
