package com.maojieshenyou.app;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;

/* loaded from: classes.dex */
public final class RootShell {
  private static volatile Boolean cached;
  private static volatile long cachedAt;
  private static volatile Boolean directCached;
  private static volatile long directCachedAt;

  /** 纯 Shell 模式（use_root=false）下，所有自动 Root 执行一律拒绝；仅引擎页手动探测走 runDirectRoot。 */
  private static boolean rootAllowed() {
    try {
      return Shell.appCtx() == null || Shell.useRoot();
    } catch (Throwable ignored) {
      return true;
    }
  }

  public static boolean isAvailable() {
    if (!rootAllowed()) return false;
    if (Shell.a11yMode() && !YunMode.active()) return false;
    long now = System.currentTimeMillis();
    Boolean c = cached;
    if (c == null || now - cachedAt > (c.booleanValue() ? 20000L : 30000L)) {
      // 门禁的“Root 级别”可以由 mjsu 的 UID 0 守护提供；
      // 引擎页的 Root 行仍使用更严格的 runDirectRoot/isDirectAvailable。
      if (MjSu.isAvailable()) c = Boolean.TRUE;
      else c = Boolean.valueOf(isDirectAvailable());
      cached = c;
      cachedAt = now;
    }
    return c.booleanValue();
  }

  /** UI 线程专用：只读缓存；首次调用后台探测，绝不在主线程拉 su。 */
  public static boolean isAvailableCached() {
    if (!rootAllowed()) return false;
    Boolean c = cached;
    long now = System.currentTimeMillis();
    if (c == null || now - cachedAt > 20000L) {
      cachedAt = now;
      Bg.run("lk-root-probe", new Runnable() { public void run() {
        try { isAvailable(); } catch (Throwable ignored) {}
      }});
      return c != null && c.booleanValue();
    }
    return c.booleanValue();
  }

  public static void reset() {
    cached = null;
    cachedAt = 0L;
    directCached = null;
    directCachedAt = 0L;
  }

  private static long rootMainWarn = 0L;

  public static String run(String str) {
    if (!rootAllowed()) return "";
    try {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        long now = System.currentTimeMillis();
        if (now - rootMainWarn > 10000L) {
          rootMainWarn = now;
          LockKillerService.addLog("主线程 RootShell 已转后台: " + (str == null ? "" : str));
        }
        // 主线程绝不等待 su/会话；转后台执行一次，避免 ANR（与 Shell.run deferred 一致）
        final String c1 = str;
        Bg.run("lk-root-main", new Runnable() { public void run() { try { RootShell.run(c1, null); } catch (Throwable ignored) {} } });
        return "";
      }
    } catch (Throwable ignored) {}
    return run(str, null);
  }

  // v11.3：持久 root shell —— 一条 su 会话复用，避免每条命令都 fork 一次 su
  private static Process sess;
  private static java.io.Writer sessIn;
  private static java.io.BufferedReader sessOut;
  private static final java.util.concurrent.locks.ReentrantLock SESS_LOCK =
      new java.util.concurrent.locks.ReentrantLock();
  private static volatile long sessDegradedUntil = 0L;

  private static boolean startSession() {
    try {
      sess = new ProcessBuilder(RootEnv.suBin()).redirectErrorStream(true).start();
      sessIn = new java.io.OutputStreamWriter(sess.getOutputStream(), "UTF-8");
      sessOut =
          new java.io.BufferedReader(new java.io.InputStreamReader(sess.getInputStream(), "UTF-8"));
      return true;
    } catch (Throwable t) {
      sess = null;
      sessIn = null;
      sessOut = null;
      sessDegradedUntil = System.currentTimeMillis() + 15000L;
      return false;
    }
  }

  private static ExecResult trySessionResult(String cmd) {
    if (System.currentTimeMillis() < sessDegradedUntil) return null;
    boolean locked = false;
    try {
      locked = SESS_LOCK.tryLock(250L, java.util.concurrent.TimeUnit.MILLISECONDS);
    } catch (Throwable ignored) {
    }
    if (!locked) return null;
    try {
      if (sess == null && !startSession()) return null;
      final String marker = "__LK_END_" + System.nanoTime() + "__";
      // 换行包裹 marker：命令输出无换行时也不会把 marker 粘在最后一行导致超时
      sessIn.write(
          "(" + cmd + ") 2>&1; __lk_rc=$?; printf '\\n%s%s\\n' '" + marker + "' \"$__lk_rc\"\n");
      sessIn.flush();
      final StringBuilder sb = new StringBuilder();
      final int[] rc = {-1};
      final boolean[] done = new boolean[] {false};
      Thread reader =
          new Thread(
              new Runnable() {
                @Override
                public void run() {
                  try {
                    String line;
                    while ((line = sessOut.readLine()) != null) {
                      if (line.contains(marker)) {
                        try {
                          String tail = line.substring(line.indexOf(marker) + marker.length()).trim();
                          rc[0] = Integer.parseInt(tail);
                        } catch (Throwable ignored) {
                        }
                        done[0] = true;
                        break;
                      }
                      sb.append(line).append('\n');
                    }
                  } catch (Throwable ignored) {
                  }
                }
              });
      reader.setDaemon(true);
      reader.start();
      reader.join(4000L);
      if (!done[0]) {
        sessDegradedUntil = System.currentTimeMillis() + 15000L;
        resetSession();
        // 不返回 null：让调用方知道是“超时”，mutation 不再自动换通道重放
        return new ExecResult("root-session", sb.toString(), "", "session timeout", -1, false, true, false);
      }
      return new ExecResult(
          "root-session", sb.toString(), "", "", rc[0], true, false, false);
    } catch (Throwable t) {
      resetSession();
      return null;
    } finally {
      SESS_LOCK.unlock();
    }
  }

  private static void resetSession() {
    try {
      if (sess != null) sess.destroy();
    } catch (Throwable ignored) {
    }
    sess = null;
    sessIn = null;
    sessOut = null;
  }

  private static boolean looksMutating(String cmd) {
    if (cmd == null) return false;
    String c = cmd.toLowerCase();
    return c.contains("pm grant") || c.contains("pm revoke") || c.contains("pm enable")
        || c.contains("pm disable") || c.contains("pm suspend") || c.contains("pm unsuspend")
        || c.contains("pm clear") || c.contains("pm install") || c.contains("pm uninstall")
        || c.contains("appops set") || c.contains("settings put")
        || c.contains("settings delete") || c.contains("am force-stop")
        || c.contains("rm -") || c.contains("mv ") || c.contains("cp ")
        || c.contains("dpm set-active-admin") || c.contains("dpm remove-active-admin");
  }

  public static String run(String cmd, String stdin) {
    return execResult(cmd, stdin).stdout;
  }

  /**
   * 强制直接 Root 通道（模块管理/管理员移除/看护清理用）：不看当前引擎通道（无线/Shizuku/神陨）。
   * 只走本机 su 会话与 su 候选路径，不借用 mjsu/Shizuku。调用方负责在后台线程执行。
   */
  public static ExecResult execRootDirect(String cmd, String stdin) {
    if (cmd == null) return ExecResult.failure("root", "empty");
    if (stdin == null) {
      ExecResult fast = trySessionResult(cmd);
      if (fast != null) return fast;
    }
    return runOnceResult(cmd, stdin);
  }

  /**
   * 临时 root（独立 su 进程，不占用持久会话锁）：给清理看护脚本、面板批量强杀等后台任务用，
   * 避免长任务阻塞卸载/列表刷新等关键路径。
   */
  public static ExecResult execRootTransient(String cmd) {
    if (cmd == null) return ExecResult.failure("root", "empty");
    return runOnceResult(cmd, null);
  }

  /** 只验证 App 自身获得的直接 su 权限，不借用 mjsu/Shizuku 的结果。 */
  public static String runDirectRoot(String cmd) {
    if (Shell.a11yMode() && !YunMode.active()) return "";
    ExecResult r = runOnceResult(cmd, null);
    return r == null || r.stdout == null ? "" : r.stdout;
  }

  public static boolean isDirectAvailable() {
    long now = System.currentTimeMillis();
    Boolean dc = directCached;
    if (dc != null && now - directCachedAt < (dc.booleanValue() ? 30000L : 60000L)) {
      return dc.booleanValue();
    }
    boolean ok = false;
    try {
      ok = runDirectRoot("id").contains("uid=0");
    } catch (Throwable ignored) {
    }
    directCached = Boolean.valueOf(ok);
    directCachedAt = now;
    return ok;
  }

  public static ExecResult execResult(String cmd, String stdin) {
    if (!rootAllowed()) {
      return ExecResult.failure("shell-only", "当前引擎通道不是 Root/mjsu，已禁用 root 调用");
    }
    if (Shell.a11yMode() && !YunMode.active()) {
      return new ExecResult("a11y-blocked", "", "", "神陨模式禁止特权命令", 126, true, false, false);
    }
    String active = PrivilegeEngineActivity.preferred(Shell.appCtx());
    // mjsu 是独立通道：选中 mjsu 时只用 mjsu，不换 su。
    if ("mjsu".equals(active)) {
      try {
        if (!MjSu.isAvailable()) return ExecResult.failure("mjsu", "mjsud 心跳不存在");
        boolean urgent = cmd != null && cmd.contains("pm uninstall");
        ExecResult only = MjSu.execResult(cmd, stdin, urgent);
        return only != null ? only : ExecResult.failure("mjsu", "mjsud 无返回");
      } catch (Throwable t) {
        return ExecResult.failure("mjsu", String.valueOf(t));
      }
    }
    boolean allowMj = !"root".equals(active);
    // 统一先走 mjsu（不经过 su/ylsu）；RootShell 的 su 会话只作为兜底。
    if (allowMj && MjSu.isAvailable()) {
      ExecResult mj = MjSu.execResult(cmd, stdin);
      // mjsu 认证拒绝/失败时不能把空结果当成功，必须继续走 su 会话兜底。
      if (mj.completed && (mj.exitCode == 0 || mj.exitCode == -1)) return mj;
      // mjsu 超时：mutation 不换 su 重放；只读查询才继续走 su 会话
      if (mj.timedOut && looksMutating(cmd)) return mj;
    }
    if (allowMj && stdin != null) {
      String smj = MjSu.exec(cmd, stdin);
      if (smj != null) {
        return new ExecResult("mjsu", smj, "", "", -1, true, false, false);
      }
    }
    if (stdin == null) {
      if (allowMj && MjSu.youlongActive()) {
        String ym = MjSu.exec(cmd, null);
        if (ym != null) {
          return new ExecResult("mjsu", ym, "", "", -1, true, false, false);
        }
      }
      ExecResult fast = trySessionResult(cmd);
      if (fast != null) {
        if (fast.completed) return fast;
        // 会话超时：mutation 可能已执行了一部分/全部，禁止再换 mjsu/su 重放
        if (fast.timedOut && looksMutating(cmd)) return fast;
      }
      // 被游龙等闸门拦截/会话超时 → 走模块 root 守护 mjsu（仅非 Root 通道）
      if (allowMj) {
        ExecResult mj2 = MjSu.execResult(cmd, null);
        if (mj2 != null && mj2.completed && (mj2.exitCode == 0 || mj2.exitCode == -1)) {
          return mj2;
        }
        if (mj2 != null && mj2.timedOut && looksMutating(cmd)) return mj2;
      }
    }
    return runOnceResult(cmd, stdin);
  }

  private static ExecResult runOnceResult(String cmd, String stdin) {
    String su0 = RootEnv.suBin();
    java.util.LinkedHashSet<String> cand = new java.util.LinkedHashSet<>();
    if (su0 != null && !su0.isEmpty()) cand.add(su0);
    for (String p : RootEnv.suCandidates()) cand.add(p);
    cand.add("su");
    String[] binaries = cand.toArray(new String[0]);
    String lastErr = "";
    for (int i = 0; i <= binaries.length; i++) {
      Process process = null;
      try {
        ProcessBuilder pb;
        if (i == binaries.length) {
          String ks = null;
          for (String k : new String[] {"/data/adb/ksud", "/data/adb/ksu/bin/ksud",
              "/data/adb/ksu-next/ksud", "/data/adb/ksu-next/bin/ksud",
              "/data/adb/sukisu/ksud", "/data/adb/sukisu/bin/ksud"}) {
            if (new java.io.File(k).exists()) { ks = k; break; }
          }
          if (ks == null) continue;
          pb = new ProcessBuilder(ks, "su", "-c", cmd);
        } else {
          pb = new ProcessBuilder(binaries[i], "-c", cmd);
        }
        pb.redirectErrorStream(true);
        process = pb.start();
        if (stdin != null) {
          try {
            OutputStream os = process.getOutputStream();
            os.write(stdin.getBytes("UTF-8"));
            os.flush();
            os.close();
          } catch (Throwable ignored) {
          }
        }
        final Process proc = process;
        final StringBuilder sb = new StringBuilder();
        Thread reader =
            new Thread(
                new Runnable() {
                  @Override
                  public void run() {
                    try {
                      BufferedReader r =
                          new BufferedReader(new InputStreamReader(proc.getInputStream()));
                      String line;
                      while ((line = r.readLine()) != null) {
                        sb.append(line);
                        sb.append('\n');
                      }
                    } catch (Throwable ignored) {
                    }
                  }
                });
        reader.setDaemon(true);
        reader.start();
        try {
          reader.join(5000L);
        } catch (Throwable ignored) {
        }
        if (reader.isAlive()) {
          try {
            process.destroy();
          } catch (Throwable ignored) {
          }
          return new ExecResult("root", sb.toString(), "", "root timeout", -1, false, true, false);
        }
        try {
          process.waitFor();
        } catch (Throwable ignored) {
        }
        int exit;
        try {
          exit = process.exitValue();
        } catch (Throwable t) {
          exit = -1;
        }
        if (exit != 0) {
          String low = sb.toString().toLowerCase();
          boolean channelFailure =
              low.contains("permission denied")
                  || low.contains("not found")
                  || low.contains("su: inaccessible");
          if (channelFailure) {
            cached = null;
            cachedAt = 0L;
            lastErr = sb.toString();
            try {
              process.destroy();
            } catch (Throwable ignored) {
            }
            continue;
          }
          lastErr = sb.toString();
        }
        try {
          process.destroy();
        } catch (Throwable ignored) {
        }
        return new ExecResult("root", sb.toString(), "", "", exit, true, false, false);
      } catch (Throwable t) {
        lastErr = String.valueOf(t);
        if (process != null) {
          try {
            process.destroy();
          } catch (Throwable ignored) {
          }
        }
      }
    }
    return ExecResult.failure("root", lastErr);
  }
}
