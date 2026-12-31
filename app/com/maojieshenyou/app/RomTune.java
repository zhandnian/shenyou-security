package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：按 ROM 做后台保活/自启白名单，减少被系统冻结的概率。 */
public final class RomTune {
  private RomTune() {}

  public static String rom() {
    return RomCaps.rom();
  }

  /** 每次调用都幂等，失败不影响其它项。 */
  public static void apply(Context c) {
    try {
      if (!Shell.available()) return;
      String p = c.getPackageName();
      long now = System.currentTimeMillis();
      long last = c.getSharedPreferences("lk_prefs", 0).getLong("romtune_at", 0L);
      if (now - last < 6L * 3600L * 1000L) return;
      c.getSharedPreferences("lk_prefs", 0).edit().putLong("romtune_at", now).apply();

      StringBuilder done = new StringBuilder();
      // 通用：Doze 白名单 + 后台/唤醒 AppOps + 通知权限
      Shell.run("dumpsys deviceidle whitelist +" + p + " 2>/dev/null");
      Shell.run(
          "cmd appops set "
              + p
              + " RUN_IN_BACKGROUND allow 2>/dev/null; "
              + "cmd appops set "
              + p
              + " RUN_ANY_IN_BACKGROUND allow 2>/dev/null; "
              + "cmd appops set "
              + p
              + " WAKE_LOCK allow 2>/dev/null; "
              + "appops set "
              + p
              + " AUTO_START allow 2>/dev/null");
      Shell.run("pm grant " + p + " android.permission.POST_NOTIFICATIONS 2>/dev/null");
      done.append("doze+appops ");

      String rom = rom();
      if ("MIUI".equals(rom)) {
        Shell.run("settings put secure miui_optimization 1 2>/dev/null");
        Shell.run("am set-inactive " + p + " false 2>/dev/null");
        done.append("MIUI ");
      } else if ("ColorOS".equals(rom)
          || "OriginOS".equals(rom)
          || "EMUI".equals(rom)
          || "MagicOS".equals(rom)
          || "Flyme".equals(rom)
          || "MyOS".equals(rom)
          || "HiOS".equals(rom)
          || "ZUI".equals(rom)
          || "ZenUI".equals(rom)
          || "MyUX".equals(rom)
          || "OneUI".equals(rom)) {
        Shell.run("settings put global app_standby_enabled 0 2>/dev/null");
        done.append(rom).append(' ');
      } else {
        Shell.run("settings put global app_standby_enabled 0 2>/dev/null");
        done.append("AOSP ");
      }
      ModuleLogs.add(ModuleLogs.PERF, "ROM 适配(" + rom + ")：" + done + "已应用");
    } catch (Throwable ignored) {
    }
  }
}
