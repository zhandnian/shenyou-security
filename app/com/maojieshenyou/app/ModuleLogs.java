package com.maojieshenyou.app;

import java.util.ArrayList;
import java.util.List;

/** 模块级日志：所有模块统一写进操作日志（和安全护盾同一份）， 再按 [模块名] 前缀过滤给各自页面展示。 */
public final class ModuleLogs {
  public static final String AD = "广告拦截";
  public static final String PERF = "流畅度";
  public static final String GAME = "游戏模式";
  public static final String APP = "应用状态";
  public static final String AV = "病毒防护";

  private static final java.util.concurrent.atomic.AtomicLong VER =
      new java.util.concurrent.atomic.AtomicLong();

  /** 日志版本号：面板据此判断要不要重绘，避免每秒全量重建。 */
  public static long version() {
    return VER.get();
  }

  private ModuleLogs() {}

  public static void add(String tag, String msg) {
    if (tag == null || msg == null) return;
    try {
      if (AV.equals(tag)) LockKillerService.addLogForce("[" + tag + "] " + msg);
      else LockKillerService.addLog("[" + tag + "] " + msg);
      VER.incrementAndGet();
    } catch (Throwable ignored) {
    }
  }

  /** 最新的在前，最多 max 条。 */
  public static List<String> recent(String tag, int max) {
    List<String> out = new ArrayList<>();
    String mark = "[" + tag + "] ";
    try {
      for (String line : LockKillerService.readLogs()) {
        if (line != null && line.contains(mark)) {
          out.add(line);
          if (out.size() >= max) break;
        }
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  public static String render(String tag, int max) {
    List<String> list = recent(tag, max);
    if (list.isEmpty()) return "（暂无日志）";
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < list.size(); i++) {
      if (i > 0) sb.append('\n');
      sb.append(list.get(i));
    }
    return sb.toString();
  }
}
