package com.maojieshenyou.app;

import android.content.Context;
import android.widget.Toast;

/** 强制卸载：拆 admin 后连续 3 次普通卸载 + 1 次清数据，再走降级链。 */
public final class ForceUninstall {
  private ForceUninstall() {}

  public static void run(final Context c, final String pkg, final String label) {
    // v11.3：统一入口，避免双份卸载链
    UninstallFlow.run(c, pkg, label);
  }

  /** L2 深度卸载：只删实体（APK 目录 + 数据目录），重启后系统自动清理登记。系统应用拒绝执行。 */
  public static void deep(final Context c, final String pkg, final String label) {
    UninstallFlow.run(c, pkg, label);
    if (true) return;
    if (c == null || pkg == null || pkg.isEmpty()) return;
    if (pkg.equals(c.getPackageName()) || Whitelist.isProtected(c, pkg)) {
      Toast.makeText(c, "白名单/自身受保护", Toast.LENGTH_SHORT).show();
      return;
    }
    boolean isSystem = false;
    try {
      isSystem =
          (c.getPackageManager().getApplicationInfo(pkg, 0).flags
                  & android.content.pm.ApplicationInfo.FLAG_SYSTEM)
              != 0;
    } catch (Throwable ignored) {
    }
    if (isSystem) {
      Toast.makeText(c, "系统应用不做深度卸载（风险太高）", Toast.LENGTH_SHORT).show();
      return;
    }
    if (!Shell.available()) {
      Toast.makeText(c, "深度卸载需要 Root/Shizuku", Toast.LENGTH_SHORT).show();
      return;
    }
    AppHistory.record(c, pkg, label == null ? pkg : label, "深度卸载");
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  String pathOut = Shell.run("pm path " + pkg + " 2>/dev/null");
                  String apkDir = "";
                  if (pathOut != null) {
                    for (String line : pathOut.split("\n")) {
                      line = line.trim();
                      if (line.startsWith("package:")) {
                        String apk = line.substring(8).trim();
                        int idx = apk.lastIndexOf('/');
                        if (idx > 0) {
                          apkDir = apk.substring(0, idx);
                          break;
                        }
                      }
                    }
                  }
                  if (apkDir.isEmpty()) {
                    LockKillerService.addLog("深度卸载失败：找不到 APK 目录 " + pkg);
                    return;
                  }
                  if (!apkDir.startsWith("/data/app/") && !apkDir.startsWith("/data/priv-app/")) {
                    LockKillerService.addLog("深度卸载拒绝：非 /data/app 路径 " + apkDir);
                    Toast.makeText(c, "系统分区应用不做深度卸载", Toast.LENGTH_SHORT).show();
                    return;
                  }
                  Shell.run(
                      "am force-stop " + pkg + " 2>/dev/null; pkill -f " + pkg + " 2>/dev/null");
                  Shell.run(
                      "rm -rf '"
                          + apkDir
                          + "' "
                          + "/data/data/"
                          + pkg
                          + " "
                          + Platform.appDataDir(pkg)
                          + " /data/user_de/"
                          + Platform.userId()
                          + "/"
                          + pkg
                          + " /data/media/"
                          + Platform.userId()
                          + "/Android/data/"
                          + pkg
                          + " /data/media/"
                          + Platform.userId()
                          + "/Android/obb/"
                          + pkg
                          + " /data/misc/profiles/cur/"
                          + Platform.userId()
                          + "/"
                          + pkg
                          + " /data/misc/profiles/ref/"
                          + pkg
                          + " 2>/dev/null");
                  LockKillerService.addLog("深度卸载完成（需重启生效）: " + pkg + " → " + apkDir);
                  showRebootPrompt(c, pkg);
                } catch (Throwable t) {
                  LockKillerService.addLog("深度卸载异常: " + pkg + " " + t);
                }
              }
            });
  }

  /** 深度卸载后弹出「立即重启」，服务上下文则用 Toast 提示 */
  private static void showRebootPrompt(final Context c, final String pkg) {
    try {
      if (c instanceof android.app.Activity) {
        final android.app.Activity a = (android.app.Activity) c;
        a.runOnUiThread(
            new Runnable() {
              public void run() {
                try {
                  if (a.isFinishing() || a.isDestroyed()) return;
                  new android.app.AlertDialog.Builder(a)
                      .setTitle("深度卸载完成")
                      .setMessage("已删除 " + pkg + " 的应用实体。\n需要重启一次，系统才会清掉登记、彻底消失。")
                      .setPositiveButton(
                          "立即重启",
                          new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int w) {
                              doReboot(c);
                            }
                          })
                      .setNegativeButton("稍后", null)
                      .show();
                } catch (Throwable ignored) {
                }
              }
            });
      } else {
        Toast.makeText(c, "深度卸载完成，重启后生效: " + pkg, Toast.LENGTH_LONG).show();
      }
    } catch (Throwable ignored) {
    }
  }

  private static void doReboot(final Context c) {
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  String out = Shell.run("reboot 2>&1");
                  if (out == null || out.trim().isEmpty() || out.contains("not permitted")) {
                    Shell.run("svc power reboot 2>&1");
                  }
                } catch (Throwable ignored) {
                }
              }
            });
  }

  private static boolean installed(Context c, String pkg) {
    try {
      c.getPackageManager().getPackageInfo(pkg, 0);
      return true;
    } catch (Throwable t) {
      return false;
    }
  }
}
