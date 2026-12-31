package com.maojieshenyou.app;

import android.content.Context;
import android.util.Log;

/** v11.3：自愈——被别的"冻结/禁用/挂起/隐藏"工具处理过，自己把状态改回来。 运行在 :guard / 主进程 / lite 三条链上，任意一条活着就能救回来。 */
public final class SelfHeal {
  private static volatile long lastAt = 0L;

  private SelfHeal() {}

    /** 自愈：检测被禁用/挂起/隐藏，立即恢复；10 秒一次。 */
public static void tick(Context c) {
    if (c == null) return;
    try {
      Shell.init(c);
      if (GuardPrefs.getBoolean(c, "self_uninstall", false)) return;
    } catch (Throwable ignored) {
    }

    long now = System.currentTimeMillis();
    if (now - lastAt < 10000L) return;
    lastAt = now;
    try {
      if (DefenseMode.get(c) == DefenseMode.A11Y) {
        YunMode.tick(c);
        return;
      }
      if (!Shell.available()) return;
      RomTune.apply(c);
      String self = c.getPackageName();
      // v11.3：先查"被挂起"（每 10 秒一次，API24+ 直接问 PackageManager）
      try {
        if (android.os.Build.VERSION.SDK_INT >= 24
            && c.getPackageManager().isPackageSuspended(self)) {
          Shell.run(
              "pm unsuspend " + Platform.userArg() + " " + self + " 2>/dev/null; pm unhide " + self + " 2>/dev/null");
          LockKillerService.addLog("自愈：检测到挂起，已解除 " + self);
        }
      } catch (Throwable ignored) {
      }
      // 便宜检查：PackageManager 看启用状态；正常时每 3 次审计才跑 shell
      boolean maybeDisabled = false;
      try {
        android.content.pm.ApplicationInfo ai =
            c.getPackageManager()
                .getApplicationInfo(self, android.content.pm.PackageManager.GET_META_DATA);
        maybeDisabled = !ai.enabled;
      } catch (Throwable ignored) {
      }
      int tick = c.getSharedPreferences("lk_guard_prefs", 0).getInt("selfheal_tick", 0) + 1;
      c.getSharedPreferences("lk_guard_prefs", 0).edit().putInt("selfheal_tick", tick).apply();
      if (!maybeDisabled && (tick % 3) != 0) return;
      // 1) 被 disable-user
      String dis = Shell.run("pm list packages -d 2>/dev/null | grep -x 'package:" + self + "'");
      if (dis != null && dis.contains(self)) {
        Shell.run(
            "pm enable " + Platform.userArg() + " "
                + self
                + " 2>/dev/null; pm unsuspend " + Platform.userArg() + " "
                + self
                + " 2>/dev/null");
        Log.w("LKKiller", "SelfHeal: 检测到被禁用，已重新启用");
        LockKillerService.addLog("自愈：被禁用/挂起，已恢复 " + self);
      }

      // 2) 被 suspend / hide
      String st =
          Shell.run(
              "dumpsys package "
                  + self
                  + " 2>/dev/null | grep -m1 -E 'suspended=true|hidden=true'");
      if (st != null && st.contains("true")) {
        Shell.run(
            "pm unsuspend " + Platform.userArg() + " " + self + " 2>/dev/null; pm unhide " + self + " 2>/dev/null");
        Log.w("LKKiller", "SelfHeal: 检测到 suspended/hidden，已解除");
        LockKillerService.addLog("自愈：解除挂起/隐藏 " + self);
      }

      // 3) 进程没了 → 拉起（仅当总开关开着，休眠时不动）
      if (Master.isOn(c)) {
        String pid = Shell.run("pidof " + self + " 2>/dev/null");
        if (pid == null || pid.trim().isEmpty()) {
          Shell.run(
              "am start-foreground-service -n "
                  + self
                  + "/.GuardService 2>/dev/null; "
                  + "am start-foreground-service -n "
                  + self
                  + "/.MainKeepService 2>/dev/null");
          Log.w("LKKiller", "SelfHeal: 进程不在，已尝试拉起");
        }
      }
    } catch (Throwable ignored) {
    }
  }
}
