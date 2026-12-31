package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：互斥自保——检测到命令被拦截时，暂时停掉除我们之外的模块/进程。 */
public final class Exclusive {
  private static volatile long lastRun = 0L;

  private Exclusive() {}

  /** 被拦截的特征串 */
  public static boolean looksBlocked(String out) {
    if (out == null) return false;
    return out.contains("DENY_BLOCKED")
        || out.contains("已阻止")
        || out.contains("危险指令")
        || out.contains("未执行") && out.contains("属主");
  }

    /** 命令被拦截时，停用“文件里提到我们包名”的其他模块并杀其进程。 */
public static void trigger(final Context c, final String evidence) {
    long now = System.currentTimeMillis();
    if (now - lastRun < 10 * 60 * 1000L) return;
    lastRun = now;
    LockKillerService.addLog("互斥自保：检测到命令被拦截 → " + evidence);
    Bg.run("lk-exclusive", new Runnable() {
              public void run() {
                try {
                  // 1) 记录现场
                  String snap =
                      Shell.run(
                          "echo '--- modules ---'; ls /data/adb/modules 2>/dev/null; echo '---"
                              + " suspects ---'; ps -A -o PID,ARGS 2>/dev/null | grep -E"
                              + " 'gate|guard|shield|block' | grep -v grep | head -20");
                  if (snap != null) LockKillerService.addLog("互斥快照: " + snap.trim());
                  // 2) 逐个模块：跳过自身与救援类；含我们包名或明显拦截逻辑的停用
                  String script =
                      "KEEP='maopai_guard|brick|rescue|magisk|ksu|zygisk|shamiko|sui'; for d in"
                          + " /data/adb/modules/*; do [ -d \"$d\" ] || continue; id=$(basename"
                          + " \"$d\"); echo \"$id\" | grep -Eq \"$KEEP\" && continue; if grep -rqs"
                          + " 'com.maojieshenyou.app' \"$d\" 2>/dev/null; then   touch \"$d/disable\""
                          + " 2>/dev/null; echo \"disabled:$id\";   for p in $(ps -A -o PID,ARGS"
                          + " 2>/dev/null | grep \"$id\" | grep -v grep | awk '{print $1}'); do"
                          + " kill -9 $p 2>/dev/null; done; fi; done";
                  String out = Shell.run(script);
                  LockKillerService.addLog("互斥结果: " + (out == null ? "" : out.trim()));
                  c.getSharedPreferences("lk_prefs", 0)
                      .edit()
                      .putBoolean("exclusive_on", true)
                      .putLong("exclusive_at", System.currentTimeMillis())
                      .apply();
                } catch (Throwable t) {
                  LockKillerService.addLog("互斥执行失败: " + t);
                }
              }
            });
  }
}
