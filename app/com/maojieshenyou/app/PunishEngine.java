package com.maojieshenyou.app;

import android.content.Context;

/**
 * 神罚模式引擎（神罚引擎）：
 *  - 只有神罚模式 + 识别系统确认后才自动卸载；
 *  - 神游/神陨模式一律转为神游引擎，绝不自动卸载；
 *  - 自动卸载走统一 UninstallFlow（正门→L1→L2；管理员/第三方看护脚本清理/高速通道）。
 */
public final class PunishEngine {
  private PunishEngine() {}

  /** 返回 true 表示已接管处置（卸载或隔离）。 */
  public static boolean autoPunish(Context c, String pkg, String source) {
    if (c == null || !IsolationEngine.valid(pkg)) return false;
    // 顽固第三方应用（kx.m2.q7.v4.pz.t9 样本）：第一次识别就清其看护脚本/隐藏目录/shell 通知（不等到卸载确认），避免通知反复刷新
    if ("kx.m2.q7.v4.pz.t9".equals(pkg)) {
      try { LockKillerService.cleanupWatchdogsBounded(pkg, 700L); } catch (Throwable ignored) {}
    }
    if (!DefenseMode.canAutoUninstall(c)) {
      LockKillerService.addLog("神游引擎[" + source + "]: 非神罚模式，绝不自动卸载 → 隔离 " + pkg);
      IsolationEngine.isolate(c, pkg, source);
      return true;
    }
    PunishJudge.Decision d = PunishJudge.judge(c, pkg, source);
    if (d.allow) {
      LockKillerService.addLog("神罚引擎[" + source + "]: 识别通过(" + d.reason + ") → 通用卸载 " + pkg);
      LockKillerService.markHijack(pkg);
      UninstallFlow.run(c, pkg, pkg);
      return true;
    }
    if (d.isolate) {
      LockKillerService.addLog("神罚引擎[" + source + "]: 识别观察/防误伤(" + d.reason + ") → 先隔离（不卸载） " + pkg);
      IsolationEngine.isolate(c, pkg, "神罚识别未确认", true);
      return true;
    }
    // 系统/白名单/日常/默认角色等防误伤放行：不隔离也不卸载
    LockKillerService.addLog("神罚引擎[" + source + "]: 防误伤放行(" + d.reason + ")，不处置 " + pkg);
    return true;
  }
}
