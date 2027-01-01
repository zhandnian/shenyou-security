package com.maojieshenyou.app;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.widget.Toast;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * v11.2：统一卸载流程（一个入口，内部三档自动升级） ① 正门：pm uninstall " + Platform.userArg() + " + 验证 ② L1：拆 admin / 多通道卸载 + 验证 ③
 * L2：删实体（备份，只删 /data/app）+ 标记待重启 白名单/自身不处理；系统应用只禁用不删。
 */
public final class UninstallFlow {
  public static final int UNINSTALLED = 0;
  public static final int PENDING_REBOOT = 1;
  public static final int ISOLATED = 2;
  public static final int BLOCKED = 3;
  public static final int ADMIN_WAIT = 4;
  public static final int RETRY = 5;
  public static final int A11Y_PENDING = 6;
  public static final int FROZEN = 7;

  private static final Set<String> RUNNING = Collections.synchronizedSet(new HashSet<String>());
  private static final java.util.Map<String, Long> RUNNING_AT =
      new java.util.concurrent.ConcurrentHashMap<>();

  private UninstallFlow() {}

  public static void run(final Context c, final String pkg, final String label) {
    if (c == null || pkg == null || pkg.isEmpty()) return;
    if (!installed(c, pkg)) {
      LockKillerService.addLog("卸载跳过(已不存在): " + pkg);
      return;
    }
    // 超过 120 秒的旧任务视为卡死，允许重入
    Long ts = RUNNING_AT.get(pkg);
    if (ts != null && System.currentTimeMillis() - ts > 120000L) {
      RUNNING.remove(pkg);
      RUNNING_AT.remove(pkg);
    }
    if (!RUNNING.add(pkg)) {
      LockKillerService.addLog("卸载重复点击忽略(进行中): " + pkg);
      return;
    }
    RUNNING_AT.put(pkg, System.currentTimeMillis());
    LockKillerService.addLog("卸载开始: " + pkg);
    final Context app = c.getApplicationContext();
    // 卸载是用户可见的关键路径：不能排在 Bg.POOL 的普通任务队列后面，
    // 否则日志先打印“卸载开始”，真正任务可能在队列里等十几秒。
    Bg.runOrNewThread("lk-uninstall-flow", 
            new Runnable() {
              public void run() {
                int result;
                try {
                  result = exec(app, pkg);
                } catch (Throwable t) {
                  LockKillerService.addLog("卸载异常: " + pkg + " " + t);
                  result = BLOCKED;
                } finally {
                  RUNNING.remove(pkg);
                  RUNNING_AT.remove(pkg);
                }
                final int r = result;
                LockKillerService.addLog("卸载结果[" + resultLabel(r) + "]: " + pkg);
                try {
                  LockKillerService.invalidateCollectCache();
                } catch (Throwable ignored) {
                }
                try {
                  AppHistory.record(app, pkg, label == null ? pkg : label, resultLabel(r));
                } catch (Throwable ignored) {
                }
                try {
                  ((android.os.Handler) new android.os.Handler(android.os.Looper.getMainLooper()))
                      .post(
                          new Runnable() {
                            public void run() {
                              toastAndPrompt(c, pkg, label, r);
                            }
                          });
                } catch (Throwable ignored) {
                }
              }
            });
  }

  /**
   * 同步执行卸载流程并返回真实结果；给反制链等需要“先拿到结果再记成功/通知”的调用方使用。
   * 内部仍在线程池调用方的后台线程里执行，不阻塞主线程。
   */
  public static int runSync(Context c, String pkg, String label) {
    if (c == null || pkg == null || pkg.isEmpty()) return BLOCKED;
    if (!installed(c, pkg)) return doneUninstalled(c, pkg);
    Long ts = RUNNING_AT.get(pkg);
    if (ts != null && System.currentTimeMillis() - ts > 120000L) {
      RUNNING.remove(pkg);
      RUNNING_AT.remove(pkg);
    }
    if (!RUNNING.add(pkg)) {
      LockKillerService.addLog("卸载同步重复忽略(进行中): " + pkg);
      return RETRY;
    }
    RUNNING_AT.put(pkg, System.currentTimeMillis());
    int result = BLOCKED;
    try {
      result = exec(c.getApplicationContext(), pkg);
    } catch (Throwable t) {
      LockKillerService.addLog("卸载同步异常: " + pkg + " " + t);
      result = BLOCKED;
    } finally {
      RUNNING.remove(pkg);
      RUNNING_AT.remove(pkg);
    }
    LockKillerService.addLog("卸载结果[" + resultLabel(result) + "]: " + pkg);
    try { LockKillerService.invalidateCollectCache(); } catch (Throwable ignored) {}
    try {
      AppHistory.record(c.getApplicationContext(), pkg, label == null ? pkg : label,
          resultLabel(result));
    } catch (Throwable ignored) {}
    return result;
  }

  private static int doneUninstalled(Context c, String pkg) {
    try {
      if (LockKillerService.instance != null) LockKillerService.instance.cleanupAfterUninstall(pkg);
    } catch (Throwable ignored) {
    }
    return UNINSTALLED;
  }

  private static int exec(Context c, String pkg) {
    // ① 守卫
    if (pkg.equals(c.getPackageName())) {
      LockKillerService.addLog("卸载跳过(自身): " + pkg);
      return BLOCKED;
    }
    if (Whitelist.isProtected(c, pkg)) {
      LockKillerService.addLog("卸载跳过(白名单/关键): " + pkg);
      return BLOCKED;
    }
    if (Risks.isDailyProtected(c, pkg)) {
      LockKillerService.addLog("卸载跳过(日常保护): " + pkg);
      return BLOCKED;
    }
    // 卸载前先拆掉目标留下的 root 看护脚本/通知，否则它可能在 pm uninstall 成功瞬间
    // force-stop 本应用，导致卸载后的清理与结果日志被中途打断。
    try {
      LockKillerService.cleanupWatchdogsBounded(pkg, 900L);
    } catch (Throwable ignored) {
    }

    boolean system = false;
    boolean appEnabled = true;
    try {
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
      appEnabled = ai.enabled;
    } catch (Throwable ignored) {
    }

    // 非 testOnly 的活跃设备管理员不能被 dpm 强制移除，pm uninstall 也会返回 -1000。
    // 必须先走系统的“停用设备管理员”界面，由 AdminRemover 代点，再重新执行卸载；
    // 不能直接 L2 删 APK 后显示“待重启”，否则用户看到的就是卸载失败。
    if (AdminRemover.isAdminActive(c, pkg)) {
      if (AdminRemover.isHandling(pkg)) return ADMIN_WAIT;
      // 通用卸载：先尝试高速拆管理员（root/mjsu 目标 UID 自移除 / dpm testOnly），成功则继续同一轮卸载
      if (AdminRemover.tryFastRemove(c, pkg)) {
        LockKillerService.addLog("设备管理员快速移除成功，继续卸载: " + pkg);
      } else {
        LockKillerService.addLog("卸载暂停：先接管设备管理员 " + pkg);
        AdminRemover.request(c, pkg, true);
        return ADMIN_WAIT;
      }
    }

    if (!Shell.available()) {
      LockKillerService.addLog("卸载跳过(无 Shell 通道): " + pkg);
      if (Cap.mustUseA11y(c)) {
        A11yUninstaller.request(c, pkg);
        return A11Y_PENDING;
      }
      return BLOCKED;
    }

    // ② 系统应用：先止血，只禁用/隐藏，不卸载不删；结果明确标 FROZEN，不再冒充“已隔离”
    if (system) {
      Shell.run("am force-stop " + pkg + " 2>/dev/null; am kill " + pkg + " 2>/dev/null");
      freezeFallback(c, pkg);
      return FROZEN;
    }

    // 游龙安全护盾有 phoenix 根看门狗，必须先拆掉它的复活/文件再走 pm uninstall。
    if ("com.youlong.hd".equals(pkg)) {
      Shell.run(
          "for p in $(ps -A -o PID,ARGS 2>/dev/null | grep -E '[y]oulong_phoenix|[y]lsupd|[b]roker.sh' | awk '{print $1}'); do kill -9 $p 2>/dev/null; done; "
              + "rm -f /data/local/tmp/.youlong_phoenix_wd* 2>/dev/null; "
              + "rm -rf /data/local/tmp/youlong /data/adb/youlong /data/adb/modules/youlong_gate 2>/dev/null; echo ok");
    }

    // ③ 正门：合并为一次 Root/Shizuku 往返，避免多次 1-2 秒等待。
    String out0 =
        Shell.run(
            "am force-stop "
                + pkg
                + " 2>/dev/null; am kill "
                + pkg
                + " 2>/dev/null; for x in $(pidof "
                + pkg
                + " 2>/dev/null); do kill -9 $x 2>/dev/null; done; "
                + "pm uninstall " + Platform.userArg() + " "
                + pkg
                + " 2>&1");
    LockKillerService.addLog("卸载正门: " + pkg + " → " + (out0 == null ? "" : out0.trim()));
    if (!installed(c, pkg)) return doneUninstalled(c, pkg);

    // ⑤ L1：拆 admin + 多通道
    revokeAdmin(c, pkg);
    String[] cmds = {
      "pm uninstall " + Platform.userArg() + " " + pkg,
      "cmd package uninstall " + Platform.userArg() + " " + pkg,
      "pm uninstall -k " + Platform.userArg() + " " + pkg,
      "pm uninstall-system-updates " + pkg,
      "pm uninstall " + Platform.userArg() + " --versionCode 0 " + pkg
    };
    for (String cmd : cmds) {
      Shell.run(cmd + " 2>&1");
      if (!installed(c, pkg)) return doneUninstalled(c, pkg);
    }

    // 刚停用过设备管理员的包，PackageManager 可能仍保留 protected 标记；
    // 此时绝不能再 L2 删 APK，否则会留下无法卸载的幽灵包，只能重启。
    if (AdminRemover.wasAdminRecently(pkg)) {
      LockKillerService.addLog("卸载等待：管理员状态尚未释放，跳过 L2: " + pkg);
      return RETRY; // 不能把保护窗口误报为“已清除，待重启”
    }

    // ⑥ L2：删实体（仅 /data/app）
    String dir = apkDir(pkg);
    if (dir == null || !dir.startsWith("/data/app/")) {
      freezeFallback(c, pkg);
      Quarantine.apply(c, pkg, "系统分区/无实体");
      return ISOLATED;
    }
    Shell.run(
        "mkdir -p /data/local/tmp/fu_backup/"
            + pkg
            + "; cp -a '"
            + dir
            + "' /data/local/tmp/fu_backup/"
            + pkg
            + "/ 2>/dev/null");
    Shell.run(
        "rm -rf '"
            + dir
            + "' /data/data/"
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
            + " 2>/dev/null");
    freezeFallback(c, pkg);
    // 补刀：能清登记就不用等重启
    Shell.run("pm uninstall " + Platform.userArg() + " " + pkg + " 2>&1");
    if (!installed(c, pkg)) return doneUninstalled(c, pkg);
    String remains = Shell.run("test -d '" + dir + "' && echo entity_left");
    if (remains != null && remains.contains("entity_left")) {
      LockKillerService.addLog("L2 删除未生效，应用实体仍存在: " + pkg);
      return RETRY;
    }
    Quarantine.apply(c, pkg, "L2 后仍在");
    return PENDING_REBOOT;
  }

  private static void revokeAdmin(Context c, String pkg) {
    try {
      String admin =
          Shell.run(
                  "dumpsys device_policy 2>/dev/null | grep -oE '"
                      + pkg
                      + "/[A-Za-z0-9_.$]+' | head -1")
              .trim();
      if (admin != null && !admin.isEmpty()) {
        Shell.run("dpm remove-active-admin " + Platform.userArg() + " " + admin + " 2>/dev/null");
        Shell.run("pm disable " + Platform.userArg() + " " + admin + " 2>/dev/null");
      }
      Shell.run(
          "for C in $(dumpsys package "
              + pkg
              + " 2>/dev/null | grep -oE '"
              + pkg
              + "/[A-Za-z0-9_.$]+' | sort -u); do pm disable " + Platform.userArg() + " $C 2>/dev/null; done");
    } catch (Throwable ignored) {
    }
  }

  /** 卸载失败降级：只做系统级隐藏/禁用；不写隔离名单，也不再按“神游冻结”记录。 */
  private static void freezeFallback(Context c, String pkg) {
    Shell.run(
        "pm disable-user " + Platform.userArg() + " "
            + pkg
            + " 2>/dev/null; pm hide "
            + pkg
            + " 2>/dev/null");
  }

  private static String apkDir(String pkg) {
    try {
      String out = Shell.run("pm path " + pkg + " 2>/dev/null");
      if (out == null) return null;
      for (String line : out.split("\n")) {
        line = line.trim();
        if (line.startsWith("package:")) {
          String apk = line.substring(8).trim();
          int idx = apk.lastIndexOf('/');
          if (idx > 0) return apk.substring(0, idx);
        }
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static boolean installed(Context c, String pkg) {
    try {
      // 必须包含隐藏/禁用包；仅用 flags=0 会把 pm hide 误判成已卸载。
      c.getPackageManager().getPackageInfo(
          pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS);
      return true;
    } catch (NameNotFoundException e) {
      return false;
    } catch (Throwable ignored) {
      // PackageManager 查询异常不是卸载成功的证据，保守返回仍安装。
      return true;
    }
  }

  public static String resultLabel(int r) {
    switch (r) {
      case UNINSTALLED:
        return "已卸载";
      case PENDING_REBOOT:
        return "已清除，待重启";
      case ISOLATED:
        return "已隔离（无法卸载）";
      case FROZEN:
        return "已冻结/停用（系统应用无法卸载）";
      case RETRY:
        return "卸载未完成，需重试";
      case A11Y_PENDING:
        return "等待系统卸载确认";
      case ADMIN_WAIT:
        return "等待停用设备管理员";
      default:
        return "未处理";
    }
  }

  private static void toastAndPrompt(final Context c, final String pkg, String label, int r) {
    String name = label == null ? pkg : label;
    try {
      switch (r) {
        case UNINSTALLED:
          Toast.makeText(c, "已卸载：" + name, Toast.LENGTH_SHORT).show();
          break;
        case ISOLATED:
          Toast.makeText(c, "已尝试隔离：" + name + "（结果以安全护盾日志为准）", Toast.LENGTH_LONG).show();
          break;
        case FROZEN:
          Toast.makeText(c, "系统应用无法卸载，已冻结/停用：" + name + "（可在恢复页恢复）", Toast.LENGTH_LONG).show();
          break;
        case RETRY:
          Toast.makeText(c, "卸载尚未完成，请重试：" + name, Toast.LENGTH_LONG).show();
          break;
        case A11Y_PENDING:
          Toast.makeText(c, "已打开系统卸载流程，请完成确认：" + name, Toast.LENGTH_LONG).show();
          break;
        case ADMIN_WAIT:
          Toast.makeText(c, "正在停用设备管理员：" + name, Toast.LENGTH_SHORT).show();
          break;
        case PENDING_REBOOT:
          if (c instanceof Activity) {
            final Activity a = (Activity) c;
            if (!a.isFinishing()) {
              new android.app.AlertDialog.Builder(a)
                  .setTitle("卸载完成")
                  .setMessage("已删除 " + name + " 的应用实体。\n需要重启一次才会从列表彻底消失。")
                  .setPositiveButton(
                      "立即重启",
                      new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                          reboot();
                        }
                      })
                  .setNegativeButton("稍后", null)
                  .show();
              return;
            }
          }
          Toast.makeText(c, "已清除 " + name + "，重启后彻底消失", Toast.LENGTH_LONG).show();
          break;
        default:
          Toast.makeText(c, "白名单/系统保护，未处理：" + name, Toast.LENGTH_SHORT).show();
      }
    } catch (Throwable ignored) {
    }
  }

  public static void reboot() {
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
}
