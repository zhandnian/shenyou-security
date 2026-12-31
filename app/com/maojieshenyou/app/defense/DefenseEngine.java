package com.maojieshenyou.app.defense;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import com.maojieshenyou.app.Shield;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 决策引擎：把一串 Signal 变成“要不要动手、动到哪一级”。
 *
 * <p>规则（对应 DESIGN.md §3）： 1. 硬证据 → 立即 ENGAGE（同步止血由 CounterStrike 的 L1 完成），异步升级到 L2； 2. 软信号 →
 * 按类型权重累加、2 分钟半衰，累计 ≥ 60 才动手（先 L1，重复犯 → L2/L3）； 3. 白名单只豁免软信号；白名单应用如果打出硬证据，先移出白名单再处置（沿用 AttackGuard
 * 原则）； 4. 节流：单包 5s 冷却；全局 6 次动作/分钟，防止 a11y 事件风暴把手机刷死； 5. 所有动作写 EvidenceLog，并保留 undo 信息。
 */
public final class DefenseEngine {

  private static final String TAG = "LKKiller";
  private static final String PREFS = "lk_defense";

  /** 软信号出手阈值 */
  private static final double THRESHOLD = 60.0;

  private static final long DECAY_HALF_MS = 2 * 60 * 1000L;
  private static final long PKG_COOLDOWN_MS = 5 * 1000L;
  private static final int GLOBAL_LIMIT_PER_MIN = 6;

  private final Context app;
  private final Map<String, Double> score = new HashMap<String, Double>();
  private final Map<String, Long> lastSeen = new HashMap<String, Long>();
  private final Map<String, Long> lastAction = new HashMap<String, Long>();
  private long windowStart = 0L;
  private int windowCount = 0;
  private final Object lock = new Object();

  public DefenseEngine(Context c) {
    this.app = c.getApplicationContext();
  }

  /** 入口：所有信号走这里 */
  public void onSignal(final Signal s) {
    if (s == null) {
      return;
    }
    EvidenceLog.signal(app, s);
    // v4.82：锁屏劫持立即先撤权+霸屏+询问卸载，不等评分
    if (s.type == Signal.Type.LOCKSCREEN_HIJACK && s.targetsPackage()) {
      Shield.lockdownAndShield(app, s.pkg, "锁屏劫持");
      return;
    }
    if (s.isHard()) {
      if (s.targetsPackage()) {
        engage(s.pkg, s, true);
      } else {
        // 指向“自己健康/设置”的硬信号：先自修，再通知
        SelfGuard.autoRepair(app, s);
        notifyUser("检测到针对本应用的攻击", s.evidence);
      }
      return;
    }
    if (!s.targetsPackage()) {
      // 软的环境信号只记录/自修，不算到某个包头上
      SelfGuard.autoRepair(app, s);
      return;
    }
    double v;
    synchronized (lock) {
      double old = decayed(s.pkg);
      v = old + s.type.weight;
      score.put(s.pkg, v);
      lastSeen.put(s.pkg, s.ts);
    }
    Log.d(TAG, "signal " + s.type + " @ " + s.pkg + " score=" + v);
    if (v >= THRESHOLD) {
      engage(s.pkg, s, false);
    }
  }

  private double decayed(String pkg) {
    Long ts = lastSeen.get(pkg);
    Double old = score.get(pkg);
    if (ts == null || old == null) {
      return 0;
    }
    long dt = System.currentTimeMillis() - ts;
    if (dt <= 0) {
      return old;
    }
    return old * Math.pow(0.5, (double) dt / DECAY_HALF_MS);
  }

  /**
   * 决定并执行处置。
   *
   * @param hard 是否硬证据（决定是否立即升级、是否无视白名单）
   */
  private void engage(String pkg, Signal s, boolean hard) {
    if (Detectors.isExempt(app, pkg)) {
      return;
    }
    int level;
    boolean whitelisted = isWhitelisted(pkg);

    synchronized (lock) {
      long now = System.currentTimeMillis();
      Long last = lastAction.get(pkg);
      if (last != null && now - last < PKG_COOLDOWN_MS) {
        return; // 冷却中
      }
      if (now - windowStart > 60 * 1000L) {
        windowStart = now;
        windowCount = 0;
      }
      if (windowCount >= GLOBAL_LIMIT_PER_MIN) {
        Log.w(TAG, "动作速率超限，丢弃一次处置: " + pkg);
        return;
      }
      windowCount++;
      lastAction.put(pkg, now);

      // 级别：硬证据 → L2；软信号先 L1；重复攻击者 → L3
      Set<String> attackers = attackers();
      if (hard) {
        level = attackers.contains(pkg) ? CounterStrike.L3 : CounterStrike.L2;
      } else {
        level = attackers.contains(pkg) ? CounterStrike.L2 : CounterStrike.L1;
      }
      if (hard) {
        attackers.add(pkg);
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet("attackers", attackers)
            .apply();
        if (whitelisted) {
          // 白名单不豁免硬证据：先移出
          removeFromWhitelist(pkg);
          EvidenceLog.action(app, pkg, level, "白名单应用攻击我们，先移出白名单", "whitelist-remove", true);
        }
      }
    }
    CounterStrike.respond(app, pkg, level, s == null ? "" : s.evidence);
  }

  // ===================== 名单/状态 =====================

  public Set<String> attackers() {
    return new HashSet<String>(
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("attackers", new HashSet<String>()));
  }

  public void clearAttackers() {
    app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("attackers").apply();
  }

  private boolean isWhitelisted(String pkg) {
    try {
      SharedPreferences sp = app.getSharedPreferences("lk_prefs", Context.MODE_PRIVATE);
      Set<String> wl = sp.getStringSet("whitelist", new HashSet<String>());
      return wl != null && wl.contains(pkg);
    } catch (Throwable ignored) {
    }
    return false;
  }

  private void removeFromWhitelist(String pkg) {
    try {
      SharedPreferences sp = app.getSharedPreferences("lk_prefs", Context.MODE_PRIVATE);
      Set<String> wl = new HashSet<String>(sp.getStringSet("whitelist", new HashSet<String>()));
      if (wl.remove(pkg)) {
        sp.edit().putStringSet("whitelist", wl).apply();
      }
    } catch (Throwable ignored) {
    }
  }

  private void notifyUser(String title, String text) {
    try {
      android.app.NotificationManager nm =
          (android.app.NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
      android.app.Notification n =
          new android.app.Notification.Builder(app, "lk_defense")
              .setSmallIcon(android.R.drawable.stat_sys_warning)
              .setContentTitle(title)
              .setContentText(text)
              .setAutoCancel(true)
              .build();
      if (nm != null) {
        nm.notify((int) (System.currentTimeMillis() & 0x7fffffff), n);
      }
    } catch (Throwable ignored) {
    }
  }
}
