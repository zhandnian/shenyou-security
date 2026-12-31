package com.maojieshenyou.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.UUID;
import android.system.Os;

/** mjsu：经模块 root 守护（mjsud）执行命令，不经过 su/ylsu 闸门。 */
public final class MjSu {
  private static volatile long offUntil = 0L;

  private static String base() {
    // App 私有目录：SELinux 下普通 App 不能直接写 shell_data_file(/data/local/tmp)。
    // root mjsud 可以读取 App 数据目录，信箱改到这里避免 lk-fast 线程反复被 EACCES。
    try {
      android.content.Context c = Shell.appCtx();
      if (c != null) return new File(c.getFilesDir(), "mj").getAbsolutePath();
    } catch (Throwable ignored) {}
    return "/data/local/tmp/maopai_lite/mj";
  }

  private MjSu() {}

  /** 特权引擎做真实检测时允许立即重试，避免旧超时冷却掩盖当前状态。 */
  public static void resetCooldown() { offUntil = 0L; }

  public static boolean youlongActive() {
    try {
      android.content.Context c = Shell.appCtx();
      return c != null && new File(c.getFilesDir(), "yl.flag").exists();
    } catch (Throwable t) { return false; }
  }

  /** 请求认证：App 生成随机 token，root mjsud 校验；同目录 600 权限。 */
  private static synchronized String ensureToken(File bs) {
    try {
      File dir = bs;
      dir.mkdirs();
      File f = new File(dir, ".token");
      if (f.exists() && f.length() >= 16) {
        try {
          byte[] b = new byte[128];
          FileInputStream in = new FileInputStream(f);
          int n = in.read(b); in.close();
          if (n >= 16) return new String(b, 0, n).trim();
        } catch (Throwable ignored) {}
      }
      // 换包名后 UID 变化，旧 token 可能归旧 UID/root 所有而读不到；
      // 先删掉旧文件再生成，避免 mjsud 一直 deny-auth。
      try { f.delete(); } catch (Throwable ignored) {}
      String t = UUID.randomUUID().toString().replace("-", "");
      FileOutputStream o = new FileOutputStream(f);
      o.write(t.getBytes("UTF-8")); o.close();
      try { Os.chmod(f.getAbsolutePath(), 0600); } catch (Throwable ignored) {}
      return t;
    } catch (Throwable ignored) { return ""; }
  }

  /** 守护心跳较新才认为 mjsu 可用；不依赖 su / Shizuku。 */
  public static boolean isAvailable() {
    try {
      long now = System.currentTimeMillis();
      android.content.Context c = Shell.appCtx();
      if (c == null) return false;
      // 先确认当前 App 自己的 mj 信箱可写，避免旧 UID 的旧心跳误报可用。
      File mb = new File(c.getFilesDir(), "mj");
      if (!mb.isDirectory() || !mb.canWrite()) return false;
      File hb = new File("/data/local/tmp/maopai_lite/hb.mjsud");
      if (hb.exists() && now - hb.lastModified() < 45000L) return true;
      File fixedHb = new File(Platform.appDataDir(c.getPackageName()) + "/files/hb.mjsud");
      if (fixedHb.exists() && now - fixedHb.lastModified() < 45000L) return true;
      File appHb = new File(c.getFilesDir(), "hb.mjsud");
      if (appHb.exists() && now - appHb.lastModified() < 45000L) return true;
      return false;
    } catch (Throwable t) {
      return false;
    }
  }

  public static ExecResult execResult(String cmd, String stdin) {
    return execResult(cmd, stdin, false);
  }

  public static ExecResult execResult(String cmd, String stdin, boolean urgent) {
    if (Shell.a11yMode() && !YunMode.active()) {
      return new ExecResult("mjsu", "", "", "神陨模式禁止 mjsu", 126, true, false, false);
    }
    if (cmd == null) return ExecResult.failure("mjsu", "null command");
    if (System.currentTimeMillis() < offUntil) return ExecResult.failure("mjsu", "cooldown");
    // 不能再因为某一条慢命令超时，就把整个 mjsu 通道冷却 30 秒；
    // 那样卸载会全部回退到 Shizuku，变成数秒级延迟。
    String bs = base();
    if (bs == null) return ExecResult.failure("mjsu", "no context");
    String id = "j" + System.currentTimeMillis() + "_" + (System.nanoTime() % 100000);
    File req = new File(bs + (urgent ? "/urgent" : "/req"));
    try {
      File wk = new File(bs + "/work");
      File rp = new File(bs + "/resp");
      req.mkdirs(); wk.mkdirs(); rp.mkdirs();
      String authToken = ensureToken(new File(bs));
      if (authToken != null && !authToken.isEmpty()) {
        try {
          FileOutputStream tok = new FileOutputStream(new File(bs + "/work/" + id + ".tok"));
          tok.write(authToken.getBytes("UTF-8")); tok.close();
          try { Os.chmod(new File(bs + "/work/" + id + ".tok").getAbsolutePath(), 0600); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
      }
      // mjsu 的 mj 目录已归 App UID 所有，不能再改成 world-writable。
      // 目录权限由守护端在启动时统一设为 0700。
      // 先写辅助文件，最后发布 .cmd，避免守护看到半成品请求。
      FileOutputStream ft = new FileOutputStream(new File(bs + "/work/" + id + ".tmo"));
      ft.write("2".getBytes());
      ft.close();
      if (stdin != null) {
        FileOutputStream fi = new FileOutputStream(new File(bs + "/work/" + id + ".in"));
        fi.write(stdin.getBytes("UTF-8"));
        fi.close();
      }
      FileOutputStream fo = new FileOutputStream(new File(req, id + ".cmd"));
      fo.write(cmd.getBytes("UTF-8"));
      fo.close();
      File resp = new File(bs + "/resp/" + id);
      long end = System.currentTimeMillis() + 6000L;
      while (System.currentTimeMillis() < end) {
        if (resp.exists() && resp.length() > 0) {
          BufferedReader r = new BufferedReader(new FileReader(resp));
          String rcLine = r.readLine();
          int rc = -1;
          try { rc = Integer.parseInt(rcLine == null ? "-1" : rcLine.trim()); } catch (Throwable ignored) {}
          StringBuilder b64 = new StringBuilder();
          String l;
          while ((l = r.readLine()) != null) b64.append(l);
          r.close();
          resp.delete();
          String out = "";
          try {
            out = new String(android.util.Base64.decode(b64.toString(), android.util.Base64.DEFAULT), "UTF-8");
          } catch (Throwable t) {
            out = "";
          }
          boolean timedOut = (rc == 124);
          return new ExecResult(
              "mjsu", out, "", timedOut ? "mjsu server timeout" : "", rc, !timedOut, timedOut, false);
        }
        Thread.sleep(5L);
      }
      // 客户端总 deadline 大于服务端 2s 超时；失败只短暂让出通道，不清空后续请求
      try { new File(req, id + ".cmd").delete(); } catch (Throwable ignored) {}
      try { new File(bs + "/work/" + id + ".tok").delete(); } catch (Throwable ignored) {}
      try { new File(bs + "/work/" + id + ".in").delete(); } catch (Throwable ignored) {}
      try { new File(bs + "/work/" + id + ".tmo").delete(); } catch (Throwable ignored) {}
      offUntil = System.currentTimeMillis() + 1200L;
      return new ExecResult("mjsu", "", "", "mjsu timeout", -1, false, true, false);
    } catch (Throwable t) {
      offUntil = System.currentTimeMillis() + 1200L;
      return ExecResult.failure("mjsu", String.valueOf(t));
    }
  }

  public static String exec(String cmd, String stdin) {
    ExecResult r = execResult(cmd, stdin);
    // 认证失败/rc126 的空输出不能作为成功字符串返回给 RootShell 回退链。
    return r.completed && (r.exitCode == 0 || r.exitCode == -1) ? r.stdout : null;
  }

  /* kept for compatibility; new callers should use execResult */
  private static String execLegacy(String cmd, String stdin) {
    if (cmd == null) return null;
    if (System.currentTimeMillis() < offUntil) return null;
    String bs = base();
    if (bs == null) return null;
    String id = "j" + System.currentTimeMillis() + "_" + (System.nanoTime() % 100000);
    File req = new File(bs + "/req");
    try {
      File wk = new File(bs + "/work");
      File rp = new File(bs + "/resp");
      req.mkdirs(); wk.mkdirs(); rp.mkdirs();
      try {
        new File(bs).setReadable(true, false); new File(bs).setWritable(true, false); new File(bs).setExecutable(true, false);
        req.setReadable(true, false); req.setWritable(true, false); req.setExecutable(true, false);
        wk.setReadable(true, false); wk.setWritable(true, false); wk.setExecutable(true, false);
        rp.setReadable(true, false); rp.setWritable(true, false); rp.setExecutable(true, false);
      } catch (Throwable ignored) {}
      FileOutputStream fo = new FileOutputStream(new File(req, id + ".cmd"));
      fo.write(cmd.getBytes("UTF-8"));
      fo.close();
      FileOutputStream ft = new FileOutputStream(new File(bs + "/work/" + id + ".tmo"));
      ft.write("8".getBytes());
      ft.close();
      if (stdin != null) {
        FileOutputStream fi = new FileOutputStream(new File(bs + "/work/" + id + ".in"));
        fi.write(stdin.getBytes("UTF-8"));
        fi.close();
      }
      File resp = new File(bs + "/resp/" + id);
      long end = System.currentTimeMillis() + 4000L;
      while (System.currentTimeMillis() < end) {
        if (resp.exists() && resp.length() > 0) {
          BufferedReader r = new BufferedReader(new FileReader(resp));
          String rc = r.readLine();
          StringBuilder b64 = new StringBuilder();
          String l;
          while ((l = r.readLine()) != null) b64.append(l);
          r.close();
          resp.delete();
          try {
            return new String(android.util.Base64.decode(b64.toString(), android.util.Base64.DEFAULT), "UTF-8");
          } catch (Throwable t) {
            return "";
          }
        }
        Thread.sleep(5L);
      }
      offUntil = System.currentTimeMillis() + 30000L;
      return null;
    } catch (Throwable t) {
      offUntil = System.currentTimeMillis() + 30000L;
      return null;
    }
  }
}
