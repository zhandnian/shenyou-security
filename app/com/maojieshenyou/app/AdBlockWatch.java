package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;

/** 广告拦截 VPN 掉线自愈：心跳超时就重新拉起 AdBlockVpnService。 */
final class AdBlockWatch {
  static final long STALE_MS = 30000L;
  private static long lastTryAt = 0L;

  static void check(Context c) {
    try {
      long now = System.currentTimeMillis();
      if (now - lastTryAt < STALE_MS) return;
      android.content.SharedPreferences gp = c.getSharedPreferences("lk_guard_prefs", 0);
      if (GuardPrefs.getBoolean(c, "adblock_user_off", false)) return; // 用户主动关的，绝不自动拉起
      if (!GuardPrefs.getBoolean(c, "adblock_vpn_on", false)) return;
      long hb = GuardPrefs.getLong(c, "adblock_heartbeat", 0L);
      if (hb > 0L && now - hb < STALE_MS) {
        if (gp.getInt("adblock_restart_tries", 0) != 0
            || gp.getBoolean("adblock_guard_failed", false)) {
          gp.edit()
              .putInt("adblock_restart_tries", 0)
              .putBoolean("adblock_guard_failed", false)
              .apply();
        }
        return;
      }
      // 连续拉起失败就别再试：清理 iptables 规则，避免规则还在但没人应答导致断网
      if (gp.getBoolean("adblock_guard_failed", false)
          || gp.getInt("adblock_restart_tries", 0) >= 3) {
        try {
          AdBlockDnsService.cleanupRulesExternal(c);
        } catch (Throwable ignored) {
        }
        // 只写守卫私有状态，避免 :guard 覆盖主进程的 lk_prefs。
        gp.edit()
            .putBoolean("adblock_guard_failed", true)
            .putInt("adblock_restart_tries", 0)
            .apply();
        return;
      }
      lastTryAt = now;
      gp.edit().putInt("adblock_restart_tries", gp.getInt("adblock_restart_tries", 0) + 1).apply();
      if (Shell.available()) {
        String svc = "/.AdBlockVpnService";
        try {
          if (RootShell.isAvailable()) svc = "/.AdBlockDnsService";
        } catch (Throwable ignored) {
        }
        Shell.run("am start-service -n " + c.getPackageName() + svc);
        return;
      }
    } catch (Throwable ignored) {
    }
    try {
      c.startForegroundService(new Intent(c, AdBlockVpnService.class));
    } catch (Throwable ignored) {
    }
  }
}
