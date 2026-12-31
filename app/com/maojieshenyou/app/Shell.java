package com.maojieshenyou.app;

import android.content.Context;
import android.util.Log;
import java.util.List;

/** 神游安全 · Shell。 */
public final class Shell {
  public static final String KILL_LOOP =
      "while read -r p; do [ -z \"$p\" ] && continue; am force-stop \"$p\" 2>/dev/null; for x in"
          + " $(pidof \"$p\" 2>/dev/null); do kill -9 $x 2>/dev/null; done; am stop-service \"$p\" 2>/dev/null; cmd activity force-stop \"$p\" 2>/dev/null; done";
  private static Context ctx = null;

  /** 供日志等跨进程组件取上下文 */
  public static android.content.Context appCtx() {
    return ctx;
  }

  private static volatile boolean loggedMode = false;

  public static boolean a11yMode() {
    Context c = ctx;
    return c != null
        && "a11y".equals(c.getSharedPreferences("lk_prefs", 0).getString("channel_mode", ""));
  }

  private static String activeChannel() {
    try {
      return PrivilegeEngineActivity.preferred(ctx);
    } catch (Throwable ignored) {
      return "wireless";
    }
  }

  /** 只按当前引擎选中的通道判断可用性，绝不用其它通道填坑。 */
  public static boolean available() {
    if (a11yMode()) return false;
    final String ch = activeChannel();
    try {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        boolean fast = availableFast();
        if (!fast) {
          Bg.run("lk-shell-probe", new Runnable() {
            public void run() {
              try {
                if ("root".equals(ch)) RootShell.isDirectAvailable();
                else if ("mjsu".equals(ch)) MjSu.isAvailable();
                else if ("shizuku".equals(ch)) shizukuReady();
                else if ("wireless".equals(ch)) Adb.isAvailable();
              } catch (Throwable ignored) {
              }
            }
          });
        }
        return fast;
      }
    } catch (Throwable ignored) {
    }
    if ("wireless".equals(ch)) return Adb.isAvailable();
    if ("shizuku".equals(ch)) return shizukuReady();
    if ("root".equals(ch)) return rootDirectReady();
    if ("mjsu".equals(ch)) return useRoot() && MjSu.isAvailable();
    return false;
  }

  /** 主线程只读缓存；只反映当前选中通道，不借用其它权限。 */
  public static boolean availableFast() {
    if (a11yMode()) return false;
    String ch = activeChannel();
    if ("wireless".equals(ch)) return Cap.hasWifiAdb() || Adb.isAvailable();
    if ("shizuku".equals(ch)) return Cap.hasShizuku() || shizukuReady();
    if ("root".equals(ch)) return Cap.hasRoot() || (useRoot() && RootShell.isAvailableCached());
    if ("mjsu".equals(ch)) return useRoot() && MjSu.isAvailable();
    return false;
  }

  public static String forceStopAll(List<String> list) {
    if (list == null || list.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    for (String str : list) {
      if (str != null && str.length() > 0) {
        sb.append(str);
        sb.append('\n');
      }
    }
    return run(KILL_LOOP, sb.toString());
  }

  /** 把命令写入模块共享队列（job_worker 会在主通道卡死时接管执行）。 */
  public static void enqueueJob(String cmd, int timeoutSec) {
    try {
      if (timeoutSec <= 0) timeoutSec = 8;
      if (timeoutSec > 10) timeoutSec = 10;
      String body = timeoutSec + "\n" + cmd;
      String b64 = android.util.Base64.encodeToString(
          body.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
      String id = "j" + System.currentTimeMillis() + "_" + (System.nanoTime() % 1000);
      RootShell.run("mkdir -p /data/local/tmp/maopai_lite/jobs; chmod 700 /data/local/tmp/maopai_lite/jobs; echo '" + b64
          + "' | base64 -d > /data/local/tmp/maopai_lite/jobs/" + id + ".job; chmod 600 /data/local/tmp/maopai_lite/jobs/"
          + id + ".job 2>/dev/null");
    } catch (Throwable ignored) {}
  }

  /** Root 与 shell 通道并行强杀，任何一路可用即可生效。 */
  public static void forceStopDual(final java.util.List<String> list) {
    if (list == null || list.isEmpty()) return;
    final StringBuilder sb = new StringBuilder();
    final StringBuilder flat = new StringBuilder();
    for (String str : list) {
      if (str != null && str.length() > 0) {
        sb.append(str).append('\n');
        flat.append(str).append(' ');
      }
    }
    final String input = sb.toString();
    final String pkgs = flat.toString().trim();
    Bg.runOrNewThread("kill-root", new Runnable() { public void run() {
      try { Shell.run(KILL_LOOP, input); } catch (Throwable ignored) {}
    }});
    try { enqueueJob(KILL_LOOP, 10); } catch (Throwable ignored) {}
    if (availableFast()) Bg.runOrNewThread("kill-shell", new Runnable() { public void run() {
      try {
        final String ch = activeChannel();
        if ("wireless".equals(ch)) {
          Shell.run("for p in " + pkgs + "; do am force-stop $p 2>/dev/null; for x in $(pidof $p 2>/dev/null); do kill -9 $x 2>/dev/null; done; done");
        } else {
          Shell.run(KILL_LOOP, input);
        }
      } catch (Throwable ignored) {}
    }});
  }

  public static void init(Context context) {
    if (context == null) {
      return;
    }
    ctx = context.getApplicationContext();
    Adb.init(ctx);
  }

  /** v4.73：短 TTL 缓存，减少频繁 su 进程开销 */
  private static final java.util.HashMap<String, Object[]> CACHE = new java.util.HashMap<>();

  /** 读命令短 TTL 缓存：多 watcher 同时查 settings/ps/pm 时只起一次 root 命令。 */
  private static final java.util.concurrent.ConcurrentHashMap<String, Object[]> READ_CACHE =
      new java.util.concurrent.ConcurrentHashMap<>();

  private static long readCacheTtl(String cmd) {
    if (cmd == null || cmd.indexOf(';') >= 0 || cmd.indexOf('|') >= 0
        || cmd.indexOf('&') >= 0 || cmd.indexOf('>') >= 0 || cmd.indexOf('<') >= 0
        || cmd.indexOf('\n') >= 0 || cmd.indexOf('\r') >= 0) return 0;
    String c = cmd.trim();
    if (c.equals("id") || c.equals("id -u")) return 5000L;
    if (c.startsWith("settings get ")) return 1000L;
    if (c.startsWith("pm list packages")) return 1000L;
    if (c.startsWith("getprop ")) return 2000L;
    if (c.startsWith("pidof ")) return 500L;
    if (c.startsWith("ps -A ")) return 500L;
    if (c.startsWith("ls -t /data/adb/maopai_gate/audit")) return 1000L;
    if (c.startsWith("stat -c %s '/data/adb/maopai_gate/audit")) return 1000L;
    if (c.startsWith("sha256sum ")) return 2000L;
    return 0;
  }

  private static String readCache(String cmd) {
    long ttl = readCacheTtl(cmd);
    if (ttl <= 0) return null;
    Object[] e = READ_CACHE.get(cmd);
    if (e != null && System.currentTimeMillis() - (Long) e[1] < ttl) return (String) e[0];
    return null;
  }

  private static void putReadCache(String cmd, String out) {
    if (readCacheTtl(cmd) > 0 && out != null) {
      if (READ_CACHE.size() > 128) READ_CACHE.clear();
      READ_CACHE.put(cmd, new Object[] {out, Long.valueOf(System.currentTimeMillis())});
    }
  }


  public static String runCached(String key, long ttlMs, String cmd) {
    long now = System.currentTimeMillis();
    synchronized (CACHE) {
      Object[] e = CACHE.get(key);
      if (e != null && now - ((Long) e[1]) < ttlMs) return (String) e[0];
    }
    // 不在锁内执行 root 命令，避免所有缓存调用被一条慢命令串行阻塞
    String out = run(cmd);
    synchronized (CACHE) {
      if (CACHE.size() > 24) CACHE.clear();
      CACHE.put(key, new Object[] {out, now});
    }
    return out;
  }

  public static synchronized void clearCache() {
    CACHE.clear();
    READ_CACHE.clear();
  }

  public static String mode() {
    if (a11yMode()) {
      return "纯无障碍";
    }
    if (MjSu.isAvailable()) {
      return "Root(mjsu)";
    }
    if (rootReady()) {
      return "Root";
    }
    if (Adb.isAvailable()) {
      return "无线ADB";
    }
    if (shizukuReady()) {
      return "Shizuku";
    }
    return "无";
  }

  private static boolean pref(String str, boolean z) {
    Context context = ctx;
    return context == null ? z : context.getSharedPreferences("lk_prefs", 0).getBoolean(str, z);
  }

  public static boolean rootReady() {
    return !a11yMode() && useRoot() && (MjSu.isAvailable() || RootShell.isAvailable());
  }

  /** 只看 App 自己的 su 授权；mjsu 的 root 不等于 Root 权限。 */
  public static boolean rootDirectReady() {
    return !a11yMode() && useRoot() && RootShell.isDirectAvailable();
  }

  private static volatile long lastMainWarn = 0L;

  /** 异步执行：UI 点击类命令不再阻塞主线程。 */
  public static void runAsync(final String str) {
    Bg.runOrNewThread("shell-async", new Runnable() {
      public void run() {
        try { Shell.run(str); } catch (Throwable ignored) {}
      }
    });
  }

  public static String run(String str) {
    try {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        try {
          UiWatchdog.mark(
              "Shell: " + (str == null ? "" : (str.length() > 40 ? str.substring(0, 40) : str)));
        } catch (Throwable ignored) {
        }
        long now = System.currentTimeMillis();
        if (now - lastMainWarn > 30000L) {
          lastMainWarn = now;
          StringBuilder sb = new StringBuilder("主线程调用 Shell: ").append(str);
          StackTraceElement[] st = Thread.currentThread().getStackTrace();
          for (int i = 0; i < st.length && i < 4; i++) sb.append("\n  at ").append(st[i]);
          Log.w("LKKiller", sb.toString());
          LockKillerService.addLog("卡顿风险：" + sb);
        }
      }
    } catch (Throwable ignored) {
    }
    return runInner(str);
  }

  private static long lastWarnShell = 0L;

  private static void warnMainThread(String cmd) {
    try {
      if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return;
      long now = System.currentTimeMillis();
      if (now - lastWarnShell < 10000L) return;
      lastWarnShell = now;
      String c = cmd == null ? "" : cmd;
      if (c.length() > 80) c = c.substring(0, 80);
      LockKillerService.addLog("⚠ 主线程 Shell: " + c);
    } catch (Throwable ignored) {}
  }

  private static String runInner(String str) {
    return run(str, null);
  }

  /** 成功时通常无输出的写操作；不应把空结果当成通道失败而重复执行。 */
  private static boolean mutation(String cmd) {
    if (cmd == null) return false;
    String c = cmd.toLowerCase();
    return c.contains("pm grant") || c.contains("pm revoke") || c.contains("pm enable")
        || c.contains("pm disable") || c.contains("pm suspend") || c.contains("pm unsuspend")
        || c.contains("pm clear") || c.contains("pm install") || c.contains("pm uninstall")
        || c.contains("appops set") || c.contains("settings put")
        || c.contains("settings delete") || c.contains("am force-stop")
        || c.contains("am start") || c.contains("rm -") || c.contains("mv ")
        || c.contains("cp ") || c.contains("dpm set-active-admin")
        || c.contains("dpm remove-active-admin");
  }

  private static boolean heavy(String cmd) {
    if (cmd == null) return false;
    String c = cmd.toLowerCase();
    return c.startsWith("dumpsys")
        || c.startsWith("pm list")
        || c.startsWith("ps -a")
        || c.startsWith("appops")
        || c.startsWith("cmd appops")
        || c.contains("dumpsys ")
        || c.contains("pm list packages");
  }

  private static boolean quickAllowed(String cmd) {
    if (cmd == null) return false;
    String c = cmd.trim();
    // 任何可执行替换、管道、分号、重定向都不得留在主线程同步执行。
    if (c.indexOf('$') >= 0 || c.indexOf('`') >= 0 || c.indexOf(';') >= 0
        || c.indexOf('|') >= 0 || c.indexOf('&') >= 0 || c.indexOf('>') >= 0
        || c.indexOf('<') >= 0 || c.indexOf('\n') >= 0 || c.indexOf('\r') >= 0) {
      return false;
    }
    return c.startsWith("getprop") || c.equals("id") || c.startsWith("echo ")
        || c.startsWith("[ -f") || c.startsWith("command -v");
  }

  public static String run(String str, String str2) {
    // v11.3：主线程只允许极轻命令；其余一律后台执行并返回空，杜绝 ANR
    try {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
          && !quickAllowed(str)) {
        final String c1 = str, c2 = str2;
        Bg.runOrNewThread("shell-main-defer", new Runnable() {
          public void run() {
            try { runChecked(c1, c2); } catch (Throwable ignored) {}
          }
        });
        LockKillerService.addLog("主线程 Shell 已转后台: " + (str == null ? "" : str));
        return "";
      }
    } catch (Throwable ignored) {}
    // v11.3：主线程不允许跑重命令，直接转后台，避免 ANR/冻结
    try {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper() && heavy(str)) {
        final String c1 = str, c2 = str2;
        Bg.runOrNewThread("lk-shell-bg", 
                new Runnable() {
                  public void run() {
                    try {
                      runChecked(c1, c2);
                    } catch (Throwable ignored) {
                    }
                  }
                });
        LockKillerService.addLog("主线程重命令已转后台: " + (str == null ? "" : str));
        return "";
      }
    } catch (Throwable ignored) {
    }
    String r = runChecked(str, str2);
    try {
      if (Exclusive.looksBlocked(r) && appCtx() != null) {
        Exclusive.trigger(appCtx(), (str == null ? "" : str) + " → " + (r == null ? "" : r.trim()));
      }
    } catch (Throwable ignored) {
    }
    return r == null ? "" : r;
  }

  private static String runChecked(String str, String str2) {
    String hit = str2 == null ? readCache(str) : null;
    if (hit != null) return hit;
    String r = GateBroker.run(str, str2);
    if (str2 == null) {
      if (mutation(str)) {
        READ_CACHE.clear();
      } else if (r != null && !Exclusive.looksBlocked(r)) {
        putReadCache(str, r);
      }
    }
    return r;
  }

  /** v6.4：真正执行；只有 GateBroker 和少数硬编码探针调用。 */
  public static String runRaw(String str) {
    return runRaw(str, null);
  }

  public static String runRaw(String str, String str2) {
    warnMainThread(str);
    if (a11yMode()) {
      return ""; // 纯无障碍模式：不执行任何 shell 命令
    }
    try {
      String pref = PrivilegeEngineActivity.preferred(ctx);
      // 通道隔离：只执行当前选中的引擎通道，任何失败都不换用其它权限重放。
      if ("root".equals(pref)) {
        if (!useRoot() || !rootDirectReady()) return "";
        ExecResult pr = RootShell.execResult(str, str2);
        return pr != null && pr.completed ? (pr.stdout == null ? "" : pr.stdout) : "";
      }
      if ("shizuku".equals(pref)) {
        if (!shizukuReady()) return "";
        ExecResult sr = ShizukuHelper.execResult(str, str2);
        return sr != null && sr.completed ? (sr.stdout == null ? "" : sr.stdout) : "";
      }
      if ("wireless".equals(pref)) {
        if (str2 != null || !Adb.isAvailable()) return "";
        String pw = Adb.run(str);
        return pw == null ? "" : pw;
      }
      if ("mjsu".equals(pref)) {
        if (!useRoot() || !MjSu.isAvailable()) return "";
        boolean urgent = str != null && str.contains("pm uninstall");
        ExecResult mr = MjSu.execResult(str, str2, urgent);
        return mr != null && mr.completed ? (mr.stdout == null ? "" : mr.stdout) : "";
      }
      return "";
    } catch (Throwable ignored) {
      return "";
    }
  }

  public static boolean shizukuReady() {
    return !a11yMode() && useShizuku() && ShizukuHelper.hasPermission();
  }

  /** 权限开关完全由特权引擎当前选中的通道推导，避免一个通道偷偷借用另一个通道。 */
  public static boolean useRoot() {
    try {
      String p = PrivilegeEngineActivity.preferred(ctx);
      return "root".equals(p) || "mjsu".equals(p);
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static boolean useShizuku() {
    try {
      return "shizuku".equals(PrivilegeEngineActivity.preferred(ctx));
    } catch (Throwable ignored) {
      return false;
    }
  }
}
