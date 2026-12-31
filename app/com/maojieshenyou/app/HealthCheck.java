package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：定时健康自检 + 诊断报告。 */
public final class HealthCheck {
  private HealthCheck() {}

    /** 健康自检：门禁/无障碍/模块/签名/日志链，异常自动补门禁。 */
public static void tick(Context c) {
    try {
      if (Shell.a11yMode()) {
        boolean bound = false;
        try {
          String a =
              android.provider.Settings.Secure.getString(
                  c.getContentResolver(), "enabled_accessibility_services");
          bound = a != null && a.contains(c.getPackageName() + "/");
        } catch (Throwable ignored) {
        }
        boolean sig = SignatureCheck.verify(c);
        boolean chain = new java.io.File(c.getFilesDir(), "oplog.chain").exists();
        LockKillerService.addLog(
            "健康自检(神陨模式): 无障碍"
                + (bound ? "✓ " : "✗ ")
                + "签名"
                + (sig ? "✓ " : "✗ ")
                + " 日志链"
                + (chain ? "✓" : "✗")
                + "（特权通道已停用）");
        return;
      }
      StringBuilder sb = new StringBuilder("健康自检: ");
      boolean gate =
          Shell.run("ps -A -o ARGS 2>/dev/null | grep -c gate_shell").trim().matches("[1-9].*");
      sb.append(gate ? "门禁✓ " : "门禁✗ ");
      String a11y = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
      boolean bound = a11y != null && a11y.contains(c.getPackageName());
      sb.append(bound ? "无障碍✓ " : "无障碍✗ ");
      boolean mod =
          Shell.run("test -f /data/adb/modules/maopai_guard/module.prop && echo y 2>/dev/null")
              .contains("y");
      sb.append(mod ? "模块✓ " : "模块✗ ");
      boolean sig = SignatureCheck.verify(c);
      sb.append(sig ? "签名✓ " : "签名✗ ");
      boolean chain = new java.io.File(c.getFilesDir(), "oplog.chain").exists();
      sb.append(chain ? "日志链✓ " : "日志链✗ ");
      LockKillerService.addLog(sb.toString());
      if (!gate) {
        try {
          ShellGate.ensure(c);
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
  }
}
