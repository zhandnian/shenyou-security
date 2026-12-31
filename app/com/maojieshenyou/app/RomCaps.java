package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** v11.3：按系统能力决定功能是否显示（不同 ROM 的自启动页/刷新率/root 能力不同）。 */
public final class RomCaps {
  private RomCaps() {}

  /** 各厂商自启动管理页组件表：RomCaps 能力探测与 RomSettings 跳转共用同一份，避免漂移。 */
  public static String[][] autostartActivities() {
    return new String[][] {
      {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
      {
        "com.coloros.safecenter",
        "com.coloros.safecenter.permission.startup.StartupAppListActivity"
      },
      {"com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"},
      {"com.oplus.battery", "com.oplus.battery.ui.BatteryActivity"},
      {
        "com.vivo.permissionmanager",
        "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
      },
      {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
      {
        "com.huawei.systemmanager",
        "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
      },
      {
        "com.hihonor.systemmanager",
        "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
      },
      {"com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"},
      {"com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"},
      {"com.zte.heartyservice", "com.zte.heartyservice.setting.ClearMemoryActivity"},
      {"com.lenovo.security", "com.lenovo.security.purebackground.PureBackgroundActivity"},
      {"com.motorola.motocare", "com.motorola.motocare.battery.BatteryActivity"},
      {"com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"},
      {"com.transsion.phonemaster", "com.transsion.phonemaster.ui.powerboot.AutoStartActivity"},
      {"com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"},
      {"com.sonymobile.settings", "com.sonymobile.settings.StatUpActivity"},
      {"com.tcl.security", "com.tcl.security.autostart.AutoStartActivity"},
      {"com.blackshark.settings", "com.blackshark.settings.autostart.AutoStartActivity"},
      {"com.redmagic.settings", "com.redmagic.settings.autostart.AutoStartActivity"},
      {"com.lava.security", "com.lava.security.autostart.AutoStartActivity"},
      {"com.micromax.security", "com.micromax.security.autostart.AutoStartActivity"}
    };
  }

  /** 能否打开厂商自启动管理页 */
  public static boolean hasAutoStart(Context c) {
    PackageManager pm = c.getPackageManager();
    for (String[] p : autostartActivities()) {
      try {
        Intent i = new Intent();
        i.setClassName(p[0], p[1]);
        if (pm.resolveActivity(i, 0) != null) return true;
      } catch (Throwable ignored) {
      }
    }
    return false;
  }

  /** 设备是否支持多档刷新率 */
  public static boolean hasRefreshRange(Context c) {
    try {
      android.view.WindowManager wm =
          (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
      android.view.Display d = wm == null ? null : wm.getDefaultDisplay();
      if (d == null) return false;
      float min = 1000f, max = 0f;
      for (android.view.Display.Mode m : d.getSupportedModes()) {
        min = Math.min(min, m.getRefreshRate());
        max = Math.max(max, m.getRefreshRate());
      }
      return max - min > 1f;
    } catch (Throwable t) {
      return false;
    }
  }

  /** 能否做属性伪装（需要 resetprop / root） */
  public static boolean hasResetprop(Context c) {
    try {
      return Cap.hasRoot();
    } catch (Throwable t) {
      return false;
    }
  }

  /** HyperOS / 厂商显示名（不改变 rom() 兼容值）。 */
  public static String displayName() {
    return Platform.vendorDisplayName();
  }

  public static boolean isHyperOs() {
    return Platform.isHyperOs();
  }

  /** 统一 ROM 名（用于日志与分支）；小米系/HyperOS 仍返回 "MIUI" 兼容旧分支。 */
  public static String rom() {
    return Platform.vendorFamily();
  }

  public static String romLegacy() {
    return Platform.vendorFamily();
  }

  public static boolean hasShell() {
    try {
      return Shell.availableFast() || Shell.available();
    } catch (Throwable t) {
      return false;
    }
  }
}
