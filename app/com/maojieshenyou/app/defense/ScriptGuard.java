package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Bg;

import android.content.Context;
import android.util.Log;
import com.maojieshenyou.app.Master;
import com.maojieshenyou.app.Shell;
import java.util.ArrayList;
import java.util.List;

/**
 * sh 文件防护（ScriptGuard）。
 *
 * <p>分两块： A. 保护我们自己的哨兵脚本： - 记录 master.sh / a.sh / b.sh 的 SHA-256 基线； - 每次巡检比对，发现被改/被删 → 让
 * SentinelV3 重新部署（redeploy）+ 记证据； - 哨兵脚本内部也有自校验（见 SentinelV3 模板），双保险； - 部署时尽量加 chattr +i（有 busybox
 * 时），让 root 的 rm 也需要先解锁属性。 B. 清理敌方 sh 脚本： - 扫 /data/local/tmp、/sdcard/Download、/sdcard、/data/adb
 * 下最近 3 天的 .sh； - 内容命中格机/锁机特征（rm -rf /data、dd of=/dev/block、master_clear、pm clear、 reboot
 * recovery、wipe_data 等）→ 隔离到应用私有目录（chmod 000）+ kill 正在跑它的进程； - 记证据 + 通知；不删除（保留证据，用户可在 App 里导出）。
 *
 * <p>说明：没有 root/shizuku 时只做“能做的部分”（读不到系统目录就跳过）。
 */
public final class ScriptGuard {

  private static final String TAG = "LKKiller";
  private static final String PREFS = "lk_defense";
  private static final String SIG_KEY = "script_sig";
  private static final long THROTTLE = 45 * 1000L;
  private static final String AUTO_QUARANTINE_PREF = "script_quarantine";

  /** 恶意 sh 特征（不区分大小写） */
  private static final String[] BAD_KEYS = {
    "rm -rf /", "rm -rf /data", "rm -rf /sdcard", "rm -rf /system", "rm -rf /vendor",
    "find / -delete", "find /data -delete", "mkfs", "mke2fs", "make_f2fs", "wipefs",
    "blkdiscard", "blockdev --setrw", "dd if=/dev/zero", "dd of=/dev/block",
    "master_clear", "pm clear", "cmd package clear", "wipe_data", "--wipe", "reboot recovery",
    "shred ", "find . -delete",
    "recovery --wipe", "factory reset", "format data", "fastboot erase", "fastboot format",
    "setenforce 0"
  };

  private static volatile long lastTick = 0L;
  private static volatile boolean running = false;

  private ScriptGuard() {}

  /** 安装基线（SentinelV3 部署后调用） */
  public static void install(Context c) {
    if (c == null || !Shell.available()) {
      return;
    }
    try {
      SentinelV3.ensure(c);
      StringBuilder sig = new StringBuilder();
      for (String n : new String[] {"master.sh", "a.sh", "b.sh"}) {
        String p = SentinelV3.dirPath(c) + "/" + n;
        sig.append(n).append('=').append(sha256(c, p)).append(';');
      }
      c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
          .edit()
          .putString(SIG_KEY, sig.toString())
          .apply();
      // 只有 root 才加不可变属性：Shizuku/无线ADB 下加了之后 App 自己解不开，会导致哨兵永远部署失败
      if (Shell.rootReady()) {
        Shell.run(
            "BB=/data/adb/ksu/bin/busybox; [ -x $BB ] || BB=$(command -v busybox 2>/dev/null); "
                + "[ -n \"$BB\" ] && $BB chattr +i "
                + SentinelV3.dirPath(c)
                + "/*.sh 2>/dev/null; echo ok");
      }
      Log.i(TAG, "ScriptGuard 基线: " + sig);
    } catch (Throwable t) {
      Log.w(TAG, "install 失败: " + t);
    }
  }

  /** 周期巡检（CounterBootstrap.tick 驱动） */
  public static void tick(final Context c) {
    if (c == null) {
      return;
    }
    if (!Master.isOn(c)) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - lastTick < THROTTLE || running) {
      return;
    }
    lastTick = now;
    running = true;
    final Context app = c.getApplicationContext();
    Bg.run("lk-scriptguard", 
            new Runnable() {
              public void run() {
                try {
                  if (!Shell.available()) {
                    return;
                  }
                  checkOurs(app);
                  scanHostile(app);
                } catch (Throwable t) {
                  Log.w(TAG, "ScriptGuard 异常: " + t);
                } finally {
                  running = false;
                }
              }
            });
  }

  // ===================== A. 保护我们自己的脚本 =====================

  private static void checkOurs(Context c) {
    try {
      String stored = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SIG_KEY, "");
      if (stored == null || stored.isEmpty()) {
        install(c);
        return;
      }
      boolean bad = false;
      for (String pair : stored.split(";")) {
        if (pair.trim().isEmpty()) {
          continue;
        }
        String[] kv = pair.split("=", 2);
        if (kv.length < 2 || "null".equals(kv[1])) {
          bad = true;
          break;
        }
        String now = sha256(c, SentinelV3.dirPath(c) + "/" + kv[0]);
        if (!kv[1].equals(now)) {
          Log.w(TAG, "哨兵脚本被改动/删除: " + kv[0] + " " + kv[1] + " -> " + now);
          bad = true;
          break;
        }
      }
      if (bad) {
        EvidenceLog.action(
            c, c.getPackageName(), CounterStrike.L1, "哨兵脚本被篡改或删除，已重新部署", "script-integrity", false);
        SentinelV3.redeploy(c);
        install(c);
      }
    } catch (Throwable ignored) {
    }
  }

  // ===================== B. 清理敌方 sh =====================

  private static void scanHostile(Context c) {
    List<String> files = findRecentScripts(c);
    for (String f : files) {
      if (!looksMalicious(c, f)) {
        continue;
      }
      Log.w(TAG, "可疑 sh: " + f);
      // 默认只告警/记录，不自动移动或杀用户脚本；需显式开启 script_quarantine（偏好或 root marker）
      if (autoQuarantine(c)) {
        killRunners(c, f);
        quarantine(c, f);
      } else {
        reportOnly(c, f);
      }
    }
  }

  private static boolean autoQuarantine(Context c) {
    try {
      if (c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
          .getBoolean(AUTO_QUARANTINE_PREF, false)) return true;
    } catch (Throwable ignored) {
    }
    try {
      return new java.io.File("/data/adb/shenyou/script_quarantine").exists();
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static void reportOnly(Context c, String path) {
    try {
      com.maojieshenyou.app.LockKillerService.addLog("发现可疑 sh（仅记录，未移动文件）: " + path);
      EvidenceLog.action(
          c,
          null,
          CounterStrike.L1,
          "发现可疑 sh（仅记录，未移动文件）: " + path,
          "report-only",
          true);
    } catch (Throwable ignored) {
    }
  }

  /** 找最近 3 天新增/修改的 .sh（root 才能扫系统目录） */
  private static List<String> findRecentScripts(Context c) {
    List<String> out = new ArrayList<String>();
    try {
      String cmd =
          "timeout 10 sh -c 'now=$(date +%s); for d in /data/local/tmp /sdcard/Download; do   [ -d"
              + " \"$d\" ] || continue;   find \"$d\" -maxdepth 3 -type f -name \"*.sh\""
              + " 2>/dev/null | head -80 | while read f; do     t=$(stat -c %Y \"$f\" 2>/dev/null);"
              + " [ -z \"$t\" ] && continue;     [ $((now - t)) -le 259200 ] && echo \"$f\";  "
              + " done; done'";
      String r = Shell.run(cmd);
      if (r == null) {
        return out;
      }
      for (String line : r.split("\n")) {
        String t = line.trim();
        if (!t.isEmpty() && t.startsWith("/")) {
          out.add(t);
        }
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  private static boolean looksMalicious(Context c, String path) {
    try {
      // 只跳过确属本机防护/宿主自身的目录；不再按 maopai/lk_/lockkiller 等文件名片段放行
      String lp = path.toLowerCase();
      if (lp.startsWith("/data/adb/")
          || lp.contains("/data/local/tmp/maopai_lite/")
          || lp.contains("/data/local/tmp/.lk3_")
          || lp.contains("/data/local/tmp/mk_")
          || lp.contains("/.dsh/")) {
        return false;
      }
      // 不在 shell 命令行里放危险关键字（否则 wipe_watch 会把本扫描命令误判为格机命令）
      String r = Shell.run("head -c 32768 " + sqShell(path) + " 2>/dev/null");
      if (r == null || r.isEmpty()) return false;
      String lo = r.toLowerCase();
      for (String k : BAD_KEYS) {
        if (lo.contains(k.toLowerCase())) return true;
      }
      return false;
    } catch (Throwable t) {
      return false;
    }
  }

  /** 把文件名安全地包进 shell 单引号（文件名可能含 ' 或换行，拼进 root shell 前必须转义） */
  private static String sqShell(String s) {
    return "'" + (s == null ? "" : s.replace("'", "'\\''")) + "'";
  }

  /** 杀掉正在执行这个脚本的进程（root 才能看全；只杀普通 App uid，且必须“确实在执行该脚本”） */
  private static void killRunners(Context c, String path) {
    try {
      String ps = Shell.run("ps -A -o PID,ARGS 2>/dev/null");
      if (ps == null || !ps.contains("PID")) {
        return;
      }
      int myUid = c.getApplicationInfo().uid;
      int dshUid = -1;
      try {
        dshUid = c.getPackageManager().getApplicationInfo("com.dsharnessmobile.shell", 0).uid;
      } catch (Throwable ignored) {
      }
      for (String line : ps.split("\n")) {
        String t = line.trim();
        if (!t.contains(path)) {
          continue;
        }
        String[] parts = t.split("\\s+", 2);
        if (parts.length < 2 || !parts[0].matches("[0-9]+")) {
          continue;
        }
        int pid = Integer.parseInt(parts[0]);
        if (pid == android.os.Process.myPid()) {
          continue;
        }
        // 必须真的在执行该脚本（argv 里有 path 这个完整 token），避免“命令行提到脚本名”被误杀
        if (!executesScript(parts[1], path)) {
          continue;
        }
        int uid = uidOf(pid);
        // 只对普通 App(uid>=10000) 下手；排除自身与 AI shell 宿主，避免误杀
        if (uid < 10000 || uid == myUid || (dshUid > 0 && uid == dshUid)) {
          EvidenceLog.action(
              c,
              null,
              CounterStrike.L0,
              "疑似脚本执行者非普通App，仅记录不杀: " + path + "（pid=" + pid + " uid=" + uid + "）",
              "kill-script-skip",
              false);
          continue;
        }
        Shell.run("kill -9 " + pid + " 2>/dev/null");
        EvidenceLog.action(
            c,
            null,
            CounterStrike.L2,
            "已终止恶意脚本进程: " + path + "（pid=" + pid + "）",
            "kill-script",
            true);
      }
    } catch (Throwable ignored) {
    }
  }

  /** argv 里是否真的把 path 作为独立参数（如 `sh /sdcard/.../x.sh`），而不是仅在命令行文本里提到 */
  private static boolean executesScript(String args, String path) {
    if (args == null || path == null) {
      return false;
    }
    for (String tok : args.split("\\s+")) {
      String t = tok.trim();
      if (t.equals(path) || t.equals("'" + path + "'")) {
        return true;
      }
    }
    return false;
  }

  private static int uidOf(int pid) {
    try {
      String s = Shell.run("cat /proc/" + pid + "/status 2>/dev/null | grep -m1 ^Uid:");
      if (s == null) {
        return -1;
      }
      String[] p = s.trim().split("\\s+");
      return p.length >= 2 ? Integer.parseInt(p[1]) : -1;
    } catch (Throwable t) {
      return -1;
    }
  }

  /** 隔离：移动到应用私有目录并冻结（不删除，保留证据） */
  private static void quarantine(Context c, String path) {
    try {
      String q = c.getFilesDir().getAbsolutePath() + "/quarantine";
      Shell.run("mkdir -p " + sqShell(q) + " 2>/dev/null");
      String name = System.currentTimeMillis() + "_" + path.replaceAll("[^A-Za-z0-9._-]", "_");
      String dst = q + "/" + name;
      // path 来自 find 输出（攻击者可控制文件名），拼进 root shell 前必须转义
      String r =
          Shell.run(
              "mv -f "
                  + sqShell(path)
                  + " "
                  + sqShell(dst)
                  + " 2>/dev/null && chmod 000 "
                  + sqShell(dst)
                  + " 2>/dev/null && echo MOVED");
      boolean ok = r != null && r.contains("MOVED");
      EvidenceLog.action(
          c,
          null,
          CounterStrike.L2,
          "已隔离恶意 sh: " + path + (ok ? " -> " + dst : "（隔离失败）"),
          "quarantine",
          ok);
      if (ok) {
        try {
          android.app.NotificationManager nm =
              (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
          android.app.Notification.Builder b =
              android.os.Build.VERSION.SDK_INT >= 26
                  ? new android.app.Notification.Builder(c, "lk_defense")
                  : new android.app.Notification.Builder(c);
          b.setSmallIcon(android.R.drawable.stat_sys_warning)
              .setContentTitle("已隔离可疑脚本")
              .setContentText(path)
              .setAutoCancel(true);
          if (nm != null) {
            nm.notify(path.hashCode() & 0x7fffffff, b.build());
          }
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
  }

  // ===================== 工具 =====================

  private static String sha256(Context c, String path) {
    try {
      String r = Shell.run("sha256sum '" + path + "' 2>/dev/null | awk '{print $1}'");
      if (r == null) {
        return "null";
      }
      r = r.trim();
      return r.isEmpty() ? "null" : r;
    } catch (Throwable t) {
      return "null";
    }
  }
}
