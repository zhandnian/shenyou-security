package com.maojieshenyou.app;

import android.content.Context;

/** v8.2 响应策略：0=仅记录，1=防守，2=反制，3=自动卸载。 */
public final class ResponseMode {
  public static final int RECORD = 0;
  public static final int DEFEND = 1;
  public static final int COUNTER = 2;
  public static final int AUTO_UNINSTALL = 3;
  private static final String KEY = "response_mode";

  private ResponseMode() {}

  public static int mode(Context c) {
    if (c == null) {
      return DEFEND;
    }
    try {
      int v = c.getSharedPreferences("lk_prefs", 0).getInt(KEY, DEFEND);
      v = Math.max(RECORD, Math.min(AUTO_UNINSTALL, v));
      // 神游/神陨模式没有无人自动卸载：即使旧配置残留 response_mode=3，也降为反制。
      if (DefenseMode.get(c) != DefenseMode.DEATH && v >= AUTO_UNINSTALL) return COUNTER;
      return v;
    } catch (Throwable t) {
      return DEFEND;
    }
  }

  public static void set(Context c, int m) {
    if (c == null) {
      return;
    }
    try {
      c.getSharedPreferences("lk_prefs", 0)
          .edit()
          .putInt(KEY, Math.max(RECORD, Math.min(AUTO_UNINSTALL, m)))
          .apply();
    } catch (Throwable ignored) {
    }
  }

  public static String label(int m) {
    if (m == RECORD) return "仅记录（不处置）";
    if (m == AUTO_UNINSTALL) return "自动卸载（危险应用直接卸载）";
    if (m == COUNTER) return "反制（允许禁用/卸载确认）";
    return "防守（撤权/强停，不卸载）";
  }
}
