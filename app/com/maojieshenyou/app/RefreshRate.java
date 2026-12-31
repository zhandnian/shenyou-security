package com.maojieshenyou.app;

import android.content.Context;
import android.view.Display;
import android.view.WindowManager;

/** v11.3：屏幕刷新率控制（游戏模式用），按硬件上限自动收敛。 */
public final class RefreshRate {
  private RefreshRate() {}

  public static int maxHz(Context c) {
    try {
      WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
      Display d = wm == null ? null : wm.getDefaultDisplay();
      if (d == null) return 60;
      float max = 60f;
      for (Display.Mode m : d.getSupportedModes()) {
        if (m.getRefreshRate() > max) max = m.getRefreshRate();
      }
      return Math.round(max);
    } catch (Throwable t) {
      return 60;
    }
  }

  public static int currentHz(Context c) {
    try {
      WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
      Display d = wm == null ? null : wm.getDefaultDisplay();
      return d == null ? 60 : Math.round(d.getRefreshRate());
    } catch (Throwable t) {
      return 60;
    }
  }

  /** 返回实际生效的 Hz（可能被硬件上限截断）。 */
  public static int apply(Context c, int wantHz) {
    int max = maxHz(c);
    int hz = wantHz <= 0 ? max : Math.min(wantHz, max);
    if (hz < 30) hz = 30;
    try {
      Shell.runAsync(
          "settings put system peak_refresh_rate "
              + hz
              + "; settings put system min_refresh_rate "
              + hz
              + "; settings put system user_refresh_rate "
              + hz);
      LockKillerService.addLog("游戏模式：刷新率 → " + hz + "Hz（硬件上限 " + max + "Hz）");
    } catch (Throwable ignored) {
    }
    return hz;
  }

  public static void followSystem() {
    try {
      Shell.runAsync(
          "settings delete system peak_refresh_rate 2>/dev/null; "
              + "settings delete system min_refresh_rate 2>/dev/null; "
              + "settings delete system user_refresh_rate 2>/dev/null");
      LockKillerService.addLog("游戏模式：刷新率 → 跟随系统");
    } catch (Throwable ignored) {
    }
  }
}
