package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;
import com.maojieshenyou.app.defense.WipeGuard;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 防格机维护放行窗口 + 规则自测。放行只暂停 WipeGuard；Root 通道还会在 /data/adb 下写带过期时间的放行标记。 */
public final class WipeCare {
  private static final String PREF_ALLOW_UNTIL = "wipe_allow_until";
  private static final String ROOT_UNLOCK = "/data/adb/shenyou/wipe_unlock";

  private WipeCare() {}

  public static long allowUntil(Context c) {
    if (c == null) return 0L;
    try {
      return c.getSharedPreferences("lk_prefs", 0).getLong(PREF_ALLOW_UNTIL, 0L);
    } catch (Throwable ignored) {
      return 0L;
    }
  }

  public static long remainingMs(Context c) {
    return Math.max(0L, allowUntil(c) - System.currentTimeMillis());
  }

  public static boolean active(Context c) {
    return remainingMs(c) > 0L;
  }

  /** 开启维护放行窗口（建议 60 秒；由后台线程调用，Root 通道会尝试写根脚本放行文件）。 */
  public static void allow(Context c, long ms) {
    if (c == null) return;
    long clamped = Math.max(1000L, Math.min(ms, 300000L));
    long until = System.currentTimeMillis() + clamped;
    try {
      SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
      sp.edit().putLong(PREF_ALLOW_UNTIL, until).apply();
    } catch (Throwable ignored) {
    }
    try {
      LockKillerService.addLog(
          "防格机维护：已放行 " + (clamped / 1000L) + " 秒（WipeGuard 暂停"
              + (Shell.useRoot() ? "，Root 脚本同步放行" : "") + "）");
    } catch (Throwable ignored) {
    }
    applyRootUnlock(until, true);
  }

  public static void stop(Context c) {
    if (c == null) return;
    try {
      c.getSharedPreferences("lk_prefs", 0).edit().putLong(PREF_ALLOW_UNTIL, 0L).apply();
    } catch (Throwable ignored) {
    }
    try {
      LockKillerService.addLog("防格机维护：已结束放行");
    } catch (Throwable ignored) {
    }
    applyRootUnlock(0L, false);
  }

  private static void applyRootUnlock(long until, boolean on) {
    try {
      if (!Shell.useRoot() || !Shell.available()) return;
      if (on) {
        int sec = (int) Math.max(1L, (until - System.currentTimeMillis()) / 1000L);
        String cmd =
            "mkdir -p /data/adb/shenyou 2>/dev/null; echo '"
                + until
                + "' > "
                + ROOT_UNLOCK
                + " 2>/dev/null; (sleep "
                + (sec + 2)
                + "; rm -f "
                + ROOT_UNLOCK
                + ") </dev/null >/dev/null 2>&1 & echo wipe-allow";
        Shell.run(cmd);
      } else {
        Shell.run("rm -f " + ROOT_UNLOCK + " 2>/dev/null");
      }
    } catch (Throwable ignored) {
    }
  }

  /** 仅做规则匹配和状态读取，不执行任何删除/格式化命令。 */
  public static List<String> selfTest(Context c) {
    List<String> out = new ArrayList<String>();
    boolean shell = false;
    try {
      shell = Shell.available();
    } catch (Throwable ignored) {
    }
    out.add((shell ? "✓" : "✗") + " 执行通道：" + (shell ? "可用" : "不可用（无线/Shizuku/Root 未连接）"));

    boolean hit = false;
    boolean clean = false;
    try {
      hit = WipeGuard.matchesForSelfTest("pm clear com.example.demo");
      clean = !WipeGuard.matchesForSelfTest("普通天气日志 22 度 晴");
    } catch (Throwable ignored) {
    }
    out.add((hit ? "✓" : "✗") + " 防格机危险命令规则：合成样本" + (hit ? "命中" : "未命中"));
    out.add((clean ? "✓" : "✗") + " 防格机白名单：普通文本" + (clean ? "不误报" : "误报"));

    String log = "";
    if (shell) {
      try {
        log = Shell.run("logcat -d -t 4 2>/dev/null");
      } catch (Throwable ignored) {
      }
    }
    out.add((log != null && !log.trim().isEmpty() ? "✓" : "！") + " logcat 读取");

    long rem = remainingMs(c);
    out.add(
        (rem > 0 ? "•" : "✓")
            + " 维护放行窗口："
            + (rem > 0 ? "剩余 " + ((rem + 999L) / 1000L) + " 秒" : "未开启"));

    String watchers = "";
    if (shell) {
      try {
        watchers = Shell.run("ps -A -o ARGS 2>/dev/null | grep -c '[w]ipe_watch.sh'");
      } catch (Throwable ignored) {
      }
    }
    String w = watchers == null ? "" : watchers.trim();
    out.add(
        "• 根通道防格机脚本："
            + (w.isEmpty() || "0".equals(w)
                ? "未运行（纯 Shell/无 root 时属正常）"
                : "运行 " + w + " 个")
            + (Shell.useRoot() ? "" : "（当前引擎非 Root）"));

    boolean canary = false;
    boolean armed = false;
    try {
      canary = new File(c.getFilesDir(), ".lk_canary").exists();
      armed =
          new File("/data/local/tmp/maopai_lite/.canary_armed").exists()
              || new File("/data/adb/shenyou/.canary_armed").exists();
    } catch (Throwable ignored) {
    }
    out.add(
        (canary ? "✓" : "！")
            + " 自数据 Canary："
            + (canary ? "存在" : "缺失")
            + (armed ? "（外部布防标记存在）" : ""));
    out.add("• 说明：自测只做规则匹配和状态读取，不执行删除/格式化/重启命令。");
    return out;
  }
}
