package com.maojieshenyou.app;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;

/** v8.4：把卸载目标写入 Lite 队列，由 shell 以 50ms 周期消费。 */
public final class UninstallQueue {
  private static final String BASE = "/data/local/tmp/maopai_lite";
  private static final String DIR = BASE + "/unqueue";

  private UninstallQueue() {}

  public static boolean enqueue(Context c, String pkg) {
    if (pkg == null || pkg.length() == 0 || pkg.length() > 200) return false;
    if (!pkg.matches("[A-Za-z0-9_.]+")) return false;
    try {
      // v11.3：写入 token 子目录，队列不再接受任意 shell 进程投递
      String tok = Shell.availableFast() ? Shell.run("cat " + BASE + "/token 2>/dev/null").trim() : "";
      if (tok == null || tok.length() < 8) return false;
      String dir = DIR + "/" + tok;
      if (Shell.availableFast()) {
        int uid = android.os.Process.myUid();
        Shell.run("mkdir -p " + dir + " 2>/dev/null; chown " + uid + ":" + uid + " " + dir + " 2>/dev/null; chmod 700 " + dir + " 2>/dev/null");
      }
      File d = new File(dir);
      if (!d.exists() || !d.canWrite()) return false;
      File f = new File(d, System.currentTimeMillis() + "-" + pkg);
      FileOutputStream out = new FileOutputStream(f);
      out.write(pkg.getBytes("UTF-8"));
      out.close();
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  public static String uninstall(Context c, String pkg) {
    if (pkg == null
        || pkg.equals(c.getPackageName())
        || Whitelist.isProtected(c, pkg)
        || Risks.isDailyProtected(c, pkg)) {
      LockKillerService.addLog("卸载队列跳过(受保护): " + pkg);
      return "blocked";
    }
    // 神陨模式即使仍有 Root/Shizuku，也必须走无障碍代点，不用命令卸载。
    if (Cap.mustUseA11y(c)) {
      A11yUninstaller.request(c, pkg);
      LockKillerService.addLog("神陨模式：打开系统卸载框（无障碍代点）: " + pkg);
      return "a11y-request";
    }
    // v11.3：有 shell 就统一走 UninstallFlow（正门→L1→L2）
    if (Shell.available()) {
      UninstallFlow.run(c, pkg, pkg);
      return "flow";
    }
    if (enqueue(c, pkg)) {
      AppHistory.record(c, pkg, pkg, "卸载");
      LockKillerService.addLog("卸载已入队: " + pkg);
      verifyLater(c, pkg);
      return "queued";
    }
    if (!Shell.available()) {
      LockKillerService.addLog("卸载失败（无 Shell）: " + pkg);
      return "no-shell";
    }
    String r = Shell.run("pm uninstall " + Platform.userArg() + " " + pkg);
    String out = r == null ? "executed" : r.trim();
    LockKillerService.addLog("卸载执行: " + pkg + " → " + out);
    verifyLater(c, pkg);
    return out;
  }

  private static void verifyLater(final Context c, final String pkg) {
    Bg.run("lk-uninstall-verify", 
            new Runnable() {
              public void run() {
                try {
                  Thread.sleep(3000L);
                  boolean exists = true;
                  try {
                    c.getPackageManager()
                        .getPackageInfo(
                            pkg,
                            android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES
                                | android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
                  } catch (android.content.pm.PackageManager.NameNotFoundException t) {
                    exists = false;
                  } catch (Throwable t) {
                    exists = true; // 查询异常不能当成卸载成功
                  }
                  LockKillerService.addLog(exists ? "卸载未完成（仍存在）: " + pkg : "卸载完成: " + pkg);
                  if (exists
                      && DefenseMode.canAutoUninstall(c)
                      && !Risks.isDailyProtected(c, pkg)) {
                    com.maojieshenyou.app.defense.CounterStrike.degrade(c, pkg);
                    Shield.strike(c, LockKillerService.instance, pkg);
                    LockKillerService.addLog("卸载未完成，已遮蔽锁机应用: " + pkg);
                  }
                } catch (Throwable ignored) {
                }
              }
            });
  }
}
