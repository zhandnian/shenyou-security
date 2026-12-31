package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;

/** v11.3：Shizuku / 无线 ADB 通道保活。 */
public final class ChannelKeepAlive {
  private static volatile long lastAdb = 0L;
  private static volatile long lastShizuku = 0L;

  private ChannelKeepAlive() {}

    /** Shizuku 与无线 ADB 保活：断开重连、拉起管理端。 */
public static void tick(final Context c) {
    if (c == null) return;
    try {
      if (!Master.isOn(c)) return;
    } catch (Throwable ignored) {
    }
    final long now = System.currentTimeMillis();

    // 无线 ADB：断开就重新探测（60s 一次，避免频繁 TLS 握手）；只在无线通道启用时运行
    if ("wireless".equals(PrivilegeEngineActivity.preferred(c)) && now - lastAdb > 60000L) {
      lastAdb = now;
      if (!Adb.isAvailable()) {
        try {
          if (Shell.available()) {
            Shell.run(
                "settings put global adb_enabled 1 2>/dev/null; "
                    + "settings put global adb_wifi_enabled 1 2>/dev/null");
          }
        } catch (Throwable ignored) {
        }
        Bg.run("lk-adb-keepalive", 
                new Runnable() {
                  public void run() {
                    try {
                      boolean ok = Adb.probe();
                      LockKillerService.addLog(ok ? "无线ADB 保活：已重连" : "无线ADB 保活：未连接（需要重新配对/开启无线调试）");
                    } catch (Throwable ignored) {
                    }
                  }
                });
      }
    }

    // Shizuku：binder 掉了就尝试拉起管理端（只在 Shizuku 通道启用时提示）
    if ("shizuku".equals(PrivilegeEngineActivity.preferred(c))
        && now - lastShizuku > 120000L) {
      lastShizuku = now;
      try {
        // 有 Root 时完全不需要 Shizuku；且只在 App 前台时才考虑拉起
        String fg = LockKillerService.currentAppForeground();
        if (!Cap.hasRoot() && !ShizukuHelper.isRunning() && c.getPackageName().equals(fg)) {
          LockKillerService.addLog("Shizuku 保活：binder 不在，已跳过界面拉起（等待用户手动授权）");
        }
      } catch (Throwable ignored) {
      }
    }
  }
}
