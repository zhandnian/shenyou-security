package com.maojieshenyou.app;

/**
 * v6.4：自家特权命令网关。
 *
 * <p>所有 App 内部的 Shell.run 都先过这里： - 拒绝“卸载/禁用/清空自己”“删除全局无障碍配置”等自我破坏命令； - 记录拒绝/放行到
 * /data/local/tmp/maopai_gateway.log； - 只约束本 App 自己的命令，不假装能拦外部 su/Shizuku/ADB。
 *
 * <p>这不是系统级网关；外部 App 不经过本类。
 */
public final class GateBroker {
  private static final String LOG = "/data/local/tmp/maopai_gateway.log";

  private GateBroker() {}

  public static boolean allow(String cmd) {
    if (cmd == null) return true;
    try {
      android.content.Context c = Shell.appCtx();
      if (c != null && c.getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall", false))
        return true;
    } catch (Throwable ignored) {
    }
    String s = cmd.trim().toLowerCase();
    if (s.length() == 0) return true;

    // 自我破坏：点名本应用（必须在部署语法放行前检查，防止用 base64/cat/tee 夹带）
    if (s.contains("com.maojieshenyou.app")) {
      if (s.contains("pm uninstall")) return false;
      if (s.contains("pm disable-user") || s.contains("pm disable ")) return false;
      if (s.contains("pm clear")) return false;
      if (s.contains("pm suspend")) return false;
    }
    // 脚本写入/部署（base64 解出 lite.sh）不是直接执行卸载，放行
    if (s.contains("base64 -d") || s.contains("cat >") || s.contains("tee ")) return true;
    // 全局无障碍删除 / 清空
    if (s.contains("settings delete secure enabled_accessibility_services")) return false;
    return true;
  }

  /** 所有 App 内部 Shell.run 的入口。 */
  public static String run(String cmd, String stdin) {
    boolean ok = allow(cmd);
    if (!ok || sensitive(cmd)) audit(ok, cmd);
    if (!ok) return "";
    return Shell.runRaw(cmd, stdin);
  }

  private static boolean sensitive(String cmd) {
    if (cmd == null) return false;
    String s = cmd.toLowerCase();
    return s.contains("pm uninstall")
        || s.contains("pm disable")
        || s.contains("pm clear")
        || s.contains("pm suspend")
        || s.contains("am force-stop")
        || s.contains("settings put")
        || s.contains("settings delete")
        || s.contains("pm grant")
        || s.contains("rm -rf /data")
        || s.contains("reboot");
  }

  private static final java.util.concurrent.ConcurrentLinkedQueue<String> AUDIT_BUF =
      new java.util.concurrent.ConcurrentLinkedQueue<>();
  private static volatile boolean auditThreadStarted = false;

  private static void audit(boolean ok, String cmd) {
    try {
      String c = cmd == null ? "" : cmd.replace("'", "'\\''");
      AUDIT_BUF.add((ok ? "ALLOW " : "DENY  ") + c);
      if (!auditThreadStarted) {
        auditThreadStarted = true;
        Thread t =
            new Thread(
                new Runnable() {
                  public void run() {
                    while (true) {
                      try {
                        Thread.sleep(3000L);
                      } catch (Throwable ignored) {
                      }
                      flushAudit();
                    }
                  }
                },
                "lk-gate-audit-flush");
        t.setDaemon(true);
        t.start();
      }
      if (AUDIT_BUF.size() >= 40) flushAudit();
    } catch (Throwable ignored) {
    }
  }

  private static synchronized void flushAudit() {
    try {
      if (AUDIT_BUF.isEmpty()) return;
      StringBuilder sb = new StringBuilder();
      sb.append("[ -f ")
          .append(LOG)
          .append(" ] && [ $(stat -c %s ")
          .append(LOG)
          .append(" 2>/dev/null || echo 0) -gt 2097152 ] && mv -f ")
          .append(LOG)
          .append(' ')
          .append(LOG)
          .append(".1 2>/dev/null; for l in ");
      int n = 0;
      String line;
      while ((line = AUDIT_BUF.poll()) != null && n < 60) {
        // 审计内容整体 base64，绝不让命令替换/反引号在 root shell 中被二次求值。
        String b64 =
            android.util.Base64.encodeToString(
                line.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
        sb.append('\'').append(b64).append("' ");
        n++;
      }
      sb.append("; do echo \"$(date '+%F %T') $(echo \"$l\" | base64 -d)\" >> ")
          .append(LOG).append("; done 2>/dev/null");
      Shell.runRaw(sb.toString());
    } catch (Throwable ignored) {
    }
  }

  public static String status() {
    try {
      String out = Shell.runRaw("tail -6 " + LOG + " 2>/dev/null").trim();
      String n = Shell.runRaw("grep -c '^.*DENY' " + LOG + " 2>/dev/null").trim();
      return "拒绝 " + (n.length() == 0 ? "0" : n) + " 次\n" + (out.length() == 0 ? "（暂无记录）" : out);
    } catch (Throwable t) {
      return "网关状态读取失败";
    }
  }
}
