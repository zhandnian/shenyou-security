package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;

/** v4.57：三种防护模式（死亡守护=彻底守护/拒绝入侵，是同一个模式）。 */
public final class DefenseMode {
  public static final int A11Y = 0; // 神陨模式
  public static final int ABSOLUTE = 1; // 神游模式
  public static final int DEATH = 2; // 死亡守护（彻底守护/拒绝入侵）

  private static final String KEY = "defense_mode";

  private DefenseMode() {}

  /** 只有神罚模式允许无人确认的自动卸载；神游/神陨必须隔离或交给面板。 */
  public static boolean canAutoUninstall(Context c) {
    try {
      return c != null && get(c) == DEATH
          && ResponseMode.mode(c) >= ResponseMode.AUTO_UNINSTALL;
    } catch (Throwable t) {
      return false;
    }
  }

  public static int get(Context c) {
    try {
      int v = c.getSharedPreferences("lk_prefs", 0).getInt(KEY, ABSOLUTE);
      return v >= 3 ? DEATH : v; // 旧版 3/4 迁移到死亡守护
    } catch (Throwable t) {
      return ABSOLUTE;
    }
  }

  public static String label(int m) {
    if (m == A11Y) {
      return "神陨模式 · 纯无障碍";
    }
    if (m == DEATH) {
      return "神罚模式 · 神罚引擎";
    }
    return "神游模式 · 神游引擎";
  }

  public static String desc(int m) {
    if (m == A11Y) {
      return "只用无障碍：不需要 Root/Shizuku/无线ADB，兼容性最好；拦截率约 50%，只能告警、逃生、代点卸载，不能强杀";
    }
    if (m == DEATH) {
      return "神罚引擎：识别到霸屏/锁机/高危特征后直接通用卸载（含设备管理员、顽固应用及第三方看护脚本）；带防误伤识别，系统/白名单/日常应用/普通全屏不会误伤。";
    }
    return "神游引擎：只撤权、强停、冻结、隔离；不会自动卸载任何应用，只有你手动点确认卸载才会卸载。";
  }

  /** v4.67：启动时对齐 defense_mode 与 channel_mode，避免「显示神游模式、实际走无障碍」 */
  public static void ensurePrefs(Context c) {
    if (c == null) {
      return;
    }
    try {
      android.content.SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
      if (!sp.contains(KEY)) {
        int m = "a11y".equals(sp.getString("channel_mode", "a11y")) ? A11Y : ABSOLUTE;
        sp.edit().putInt(KEY, m).apply();
      }
      // 老版本 onboarding 只写 channel_mode；用户明确选过 a11y 时以它为准修复 defense_mode。
      if (sp.getBoolean("channel_mode_user_set", false)
          && "a11y".equals(sp.getString("channel_mode", ""))) {
        sp.edit().putInt(KEY, A11Y).apply();
      }
      // v17.95：旧版默认 6 级过于灵敏；迁移一次到新默认 8 级（用户可在设置里手动调回）。
      if (!sp.getBoolean("shake_tuned_v2", false)) {
        int oldLv = sp.getInt("shake_level", LockKillerService.SHAKE_LEVEL_DEFAULT);
        if (oldLv < LockKillerService.SHAKE_LEVEL_DEFAULT) oldLv = LockKillerService.SHAKE_LEVEL_DEFAULT;
        sp.edit().putInt("shake_level", oldLv).putBoolean("shake_tuned_v2", true).apply();
      }
      int m = get(c);
      sp.edit().putString("channel_mode", m == A11Y ? "a11y" : "privileged").apply();
    } catch (Throwable ignored) {
    }
  }

  public static void apply(Context c, int m) {
    if (c == null) {
      return;
    }
    if (m != A11Y && m != ABSOLUTE && m != DEATH) {
      m = ABSOLUTE;
    }
    SharedPreferences.Editor ed = c.getSharedPreferences("lk_prefs", 0).edit().putInt(KEY, m);
    if (m == A11Y) {
      ed.putString("channel_mode", "a11y");
      // 神陨模式保留用户已选的响应策略；卸载走 A11yUninstaller，不再强制降为 DEFEND
      ed.putBoolean("permission_gate", false);
      ed.putBoolean("strict_lockdown", false);
    } else {
      ed.putString("channel_mode", "privileged");
      if (m == DEATH) {
        ed.putInt("response_mode", ResponseMode.AUTO_UNINSTALL);
        ed.putBoolean("permission_gate", true);
        ed.putBoolean("strict_lockdown", true);
        // v4.64：每次开启都重新评估（已存在的无障碍也要询问），只保留特殊放行
        ed.putBoolean("pg_reinit", true);
        ed.remove("pg_handled");
        ed.remove("special_allow"); // v4.87：旧版一把梭的放行作废，按权限类型重新询问
      } else {
        ed.putInt("response_mode", ResponseMode.DEFEND);
        // v4.80：神游模式也询问新获得的特殊权限（存量不重扫）
        ed.putBoolean("permission_gate", true);
        ed.putBoolean("strict_lockdown", false);
      }
    }
    ed.apply();
    try { YunMode.setModeFlag(c, m); } catch (Throwable ignored) {}
  }
}
