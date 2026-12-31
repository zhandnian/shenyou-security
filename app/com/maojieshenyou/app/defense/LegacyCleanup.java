package com.maojieshenyou.app.defense;

import android.content.Context;
import android.util.Log;
import com.maojieshenyou.app.Shell;
import java.io.File;

/**
 * 旧版哨兵 / 旧版临时文件清理（v4.18）。
 *
 * <p>背景：v4.13 及更早的「旧版守护哨兵」有两条落地： 1) shell 级：/data/local/tmp/mk_sentinel.sh（+ .pid/.log/.lock），由旧
 * Sentinel 类拉起； 2) uid 级：应用私有 files/sentinel.sh（+ sentinel.lock/.pid/.log/.out/sentinel_alive）。
 * v4.14 起统一由 SentinelV3（files/sentinel/{a,b}.sh）接管，但旧文件/旧进程可能在
 * 覆盖安装后继续残留：旧脚本会自己复活、并且按旧写法抢写无障碍列表（造成重复组件）。
 *
 * <p>本类在 CounterBootstrap.init 里调用一次： - kill 命令行含 mk_sentinel.sh / files/sentinel.sh / mk_guard.sh
 * 的进程（不含 V3 的 a/b.sh）； - 删应用私有旧文件； - 删 /data/local/tmp
 * 旧文件（mk_sentinel.*、mk_master_off、mk_guard.sh、mk_self.apk、
 * mk_a11y_keep、mk_a11y_new、mk_our_new、mk_perm_a11y、mk_keepcount）； - 保留 /data/local/tmp 下 .lk3_
 * 开头的目录（V3 当前外部恢复副本，数据被清后靠它复活）， 绝对不能删；也保留 mk_adb.pub（无线 ADB 通道用）。
 *
 * <p>幂等：没有旧文件/旧进程时什么都不做，也不写证据日志。
 */
public final class LegacyCleanup {

  private static final String TAG = "LKKiller";

  /** 命令里带这个标记：su/sh 的 cmdline 会包含整条命令，ps 过滤时用它排除清理命令自身 */
  private static final String SELF_MARK = "lk-legacy-cleanup";

  private static final String TMP = "/data/local/tmp";

  /** 应用私有目录里的旧版文件（V3 在 files/sentinel/ 子目录，不在这里） */
  private static final String[] PRIVATE = {
    "sentinel.sh",
    "mk_sentinel.sh",
    "sentinel.lock",
    "sentinel.pid",
    "sentinel.log",
    "sentinel.out",
    "sentinel_alive",
    // 旧版「值通过临时文件传给 shell」的残留；v4.18 起 A11yList 直接写 settings
    "our_new.txt",
    "a11y_new.txt",
    "a11y_keep.txt",
    "perm_a11y.txt"
  };

  /** /data/local/tmp 下的旧文件（通配形式，相对 TMP）；不放 .lk3_* */
  private static final String[] TMP_FILES = {
    "mk_sentinel.*",
    "mk_master_off",
    "mk_guard.sh",
    "mk_self.apk",

    "mk_a11y_new",
    "mk_our_new",
    "mk_perm_a11y",
    "mk_keepcount"
  };

  private LegacyCleanup() {}

  public static void run(Context c) {
    if (c == null) {
      return;
    }
    try {
      int killed = killLegacyProcesses();
      int removed = deletePrivate(c);
      int tmpRemoved = deleteTmp();
      int oldLk3 = cleanupOldLk3(c);
      if (killed + removed + tmpRemoved + oldLk3 > 0) {
        Log.i(
            TAG, "LegacyCleanup: killed=" + killed + " private=" + removed + " tmp=" + tmpRemoved);
        EvidenceLog.action(
            c,
            c.getPackageName(),
            CounterStrike.L0,
            "旧版哨兵清理完成（保留 V3 与 .lk3_* 外部副本）",
            "killed=" + killed + ",private=" + removed + ",tmp=" + tmpRemoved
                + ",old_lk3=" + oldLk3,
            true);
      }
    } catch (Throwable t) {
      Log.w(TAG, "LegacyCleanup 失败: " + t);
    }
  }

  /** 清理历史 .lk3_* 外部副本：只保留当前 sentinel_token 对应目录，避免 20 份旧目录长期残留。 */
  private static int cleanupOldLk3(Context c) {
    if (!Shell.available()) {
      return 0;
    }
    try {
      String tok = null;
      try {
        tok = c.getSharedPreferences("lk_defense", 0).getString("sentinel_token", null);
      } catch (Throwable ignored) {
      }
      String cur = (tok != null && tok.length() >= 6) ? "/data/local/tmp/.lk3_" + tok : "";
      String cmd =
          "n=0; for d in /data/local/tmp/.lk3_*; do [ -d \"$d\" ] || continue; "
              + (cur.length() > 0 ? "[ \"$d\" = \"" + cur + "\" ] && continue; " : "")
              + "rm -rf \"$d\" 2>/dev/null && n=$((n+1)); done; echo $n";
      String out = Shell.run(cmd);
      if (out != null) {
        out = out.trim();
        int nl = out.lastIndexOf('\n');
        if (nl >= 0) out = out.substring(nl + 1).trim();
        return Integer.parseInt(out.replaceAll("[^0-9]", ""));
      }
    } catch (Throwable ignored) {
    }
    return 0;
  }

  // ===================== 旧进程 =====================

  private static int killLegacyProcesses() {
    if (!Shell.available()) {
      return 0;
    }
    try {
      // 注意：'files/sentinel.sh' 是旧 uid 哨兵；V3 的 files/sentinel/a.sh 不含这个子串，不会误杀。
      // SELF_MARK 出现在整条命令里，ps 里清理命令自身（su/sh -c）会被过滤掉。
      String cmd =
          "M="
              + SELF_MARK
              + "; n=0; "
              + "for pat in 'mk_sentinel.sh' 'files/sentinel.sh' 'mk_guard.sh'; do "
              + "  ps -A -o PID,ARGS 2>/dev/null | grep -F \"$pat\" | grep -v grep "
              + "  | grep -v \"$M\" | while read -r line; do "
              + "      p=${line%% *}; "
              + "      case \"$p\" in ''|*[!0-9]*) continue ;; esac; "
              + "      kill -9 \"$p\" 2>/dev/null && echo \"killed $p $pat\"; "
              + "  done; "
              + "done; echo end";
      String out = Shell.run(cmd);
      if (out == null || out.isEmpty()) {
        return 0;
      }
      int n = 0;
      for (String line : out.split("\n")) {
        if (line.trim().startsWith("killed ")) {
          n++;
          Log.i(TAG, "LegacyCleanup kill: " + line.trim());
        }
      }
      return n;
    } catch (Throwable t) {
      Log.w(TAG, "LegacyCleanup kill 失败: " + t);
      return 0;
    }
  }

  // ===================== 应用私有旧文件 =====================

  private static int deletePrivate(Context c) {
    int n = 0;
    try {
      File dir = c.getFilesDir();
      if (dir == null) {
        return 0;
      }
      for (String name : PRIVATE) {
        try {
          File f = new File(dir, name);
          if (!f.exists()) {
            continue;
          }
          if (deleteRecursive(f)) {
            n++;
            Log.i(TAG, "LegacyCleanup 删除私有旧文件: " + f);
          }
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable t) {
      Log.w(TAG, "LegacyCleanup 私有清理失败: " + t);
    }
    return n;
  }

  private static boolean deleteRecursive(File f) {
    try {
      if (f == null || !f.exists()) {
        return false;
      }
      if (f.isDirectory()) {
        File[] kids = f.listFiles();
        if (kids != null) {
          for (File k : kids) {
            deleteRecursive(k);
          }
        }
      }
      return f.delete();
    } catch (Throwable t) {
      return false;
    }
  }

  // ===================== /data/local/tmp 旧文件 =====================

  private static int deleteTmp() {
    if (!Shell.available()) {
      return 0;
    }
    try {
      StringBuilder sb = new StringBuilder("n=0; ");
      for (String name : TMP_FILES) {
        // 用 [ -e ] 判断后再 rm；mkdir 出来的 sentinel.lock 这类目录用 rm -rf
        sb.append("for f in ")
            .append(TMP)
            .append('/')
            .append(name)
            .append("; do ")
            .append("[ -e \"$f\" ] && { rm -rf \"$f\" 2>/dev/null; n=$((n+1)); }; done; ");
      }
      sb.append("echo \"removed=$n\"");
      String out = Shell.run(sb.toString());
      if (out == null) {
        return 0;
      }
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("removed=(\\d+)").matcher(out);
      if (m.find()) {
        return Integer.parseInt(m.group(1));
      }
      return 0;
    } catch (Throwable t) {
      Log.w(TAG, "LegacyCleanup tmp 清理失败: " + t);
      return 0;
    }
  }
}
