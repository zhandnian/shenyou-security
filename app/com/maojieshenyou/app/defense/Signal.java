package com.maojieshenyou.app.defense;

/**
 * 一条“攻击信号”。
 *
 * <p>设计要点： - hard=true 的信号 = 直接证据（logcat 点名我们、我们的无障碍被关、被 suspend 等）， 引擎见到就立刻执行 L1 止血，不参与累计排队。 -
 * soft 信号参与打分（分类型权重 + 时间衰减），多信号叠加到阈值才出手，降低误伤。 - evidence 里存“怎么发现的”，用于日志/取证/用户可见的原因说明。
 */
public final class Signal {

  public enum Type {
    // ---- A 类：硬证据（直接对着我们） ----
    LOG_FORCE_STOP_US(100, true),
    LOG_KILL_US(100, true),
    A11Y_DISABLED_US(100, true),
    OVERLAY_REVOKED_US(90, true),
    PROCESS_KILLED_US(80, true),
    SUSPENDED_OR_DISABLED_US(90, true),

    // ---- B 类：行为证据（攻击者画像） ----
    NEW_SUSPICIOUS_PKG(35, false),
    A11Y_SERVICE_ADDED_UNKNOWN(30, false),
    OVERLAY_ATTACK(35, false),
    FOREGROUND_HIJACK(30, false),
    DEVICE_ADMIN_ACTIVATED(30, false),

    // ---- C 类：环境证据 ----
    SETTINGS_TAMPER(20, false),
    LOCKSCREEN_HIJACK(25, false),
    ROOT_ENV_CHANGED(15, false),

    // ---- D 类：自身健康 ----
    HEARTBEAT_LOST(40, false),
    SELF_INTEGRITY_FAIL(60, false);

    public final int weight;
    public final boolean hard;

    Type(int weight, boolean hard) {
      this.weight = weight;
      this.hard = hard;
    }
  }

  public final Type type;

  /** 嫌疑包名；自身健康类信号可为 null */
  public final String pkg;

  /** 证据描述（会进日志，别写敏感内容） */
  public final String evidence;

  public final long ts;

  public Signal(Type type, String pkg, String evidence) {
    this.type = type;
    this.pkg = pkg;
    this.evidence = evidence;
    this.ts = System.currentTimeMillis();
  }

  public boolean isHard() {
    return type.hard;
  }

  /** 该信号是否指向某个具体应用 */
  public boolean targetsPackage() {
    return pkg != null && !pkg.isEmpty();
  }

  @Override
  public String toString() {
    return type.name() + (pkg == null ? "" : " @" + pkg) + " :: " + evidence;
  }
}
