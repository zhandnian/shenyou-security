package com.maojieshenyou.app;

import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/** 神游安全 · ShizukuHelper。 */
public final class ShizukuHelper {
  public static final int REQ_CODE = 4242;
  private static volatile boolean askedThisRun = false;
  private static volatile boolean runningCache = false;
  private static volatile long runningAt = 0L;
  private static volatile boolean permCache = false;
  private static volatile long permAt = 0L;

  public static void invalidate() {
    runningAt = 0L;
    permAt = 0L;
  }

  /** 短 TTL 缓存：避免主线程每次刷新都 ping binder / checkSelfPermission。 */
  public static boolean isRunning() {
    long now = System.currentTimeMillis();
    if (now - runningAt < 1000L) return runningCache;
    boolean v;
    try {
      v = Shizuku.pingBinder();
    } catch (Throwable unused) {
      v = false;
    }
    runningCache = v;
    runningAt = now;
    return v;
  }

  public static boolean hasPermission() {
    long now = System.currentTimeMillis();
    if (now - permAt < 1000L) return permCache;
    boolean v = false;
    try {
      v = isRunning() && Shizuku.checkSelfPermission() == 0;
    } catch (Throwable unused) {
      v = false;
    }
    permCache = v;
    permAt = now;
    return v;
  }

  public static boolean needsReauth() {
    try {
      if (askedThisRun) {
        return false;
      }
      if (!isRunning()) {
        askedThisRun = true;
        Log.i("LKKiller", "Shizuku binder 未收到，等待用户手动授权（后台不弹界面）");
        LockKillerService.addLog("Shizuku 未运行，等待用户手动授权（静默自愈）");
        return true;
      }
      if (!hasPermission()) {
        askedThisRun = true;
        Log.i("LKKiller", "Shizuku 无授权，等待用户手动授权（后台不弹界面）");
        LockKillerService.addLog("Shizuku 无授权，等待用户手动授权（静默自愈）");
        return true;
      }
      if (run("id").contains("uid=")) {
        return false;
      }
      askedThisRun = true;
      Log.i("LKKiller", "Shizuku 执行不通，等待用户手动授权（后台不弹界面）");
      LockKillerService.addLog("Shizuku 执行不通，等待用户手动授权（静默自愈）");
      return true;
    } catch (Throwable unused) {
      return false;
    }
  }

  public static void requestPermission() {
    invalidate();
    try {
      Shizuku.requestPermission(REQ_CODE);
    } catch (Throwable unused) {
    }
  }

  public static String run(String str) {
    return run(str, null);
  }

  public static String run(String str, String str2) {
    return execResult(str, str2).stdout;
  }

  public static ExecResult execResult(String str, String str2) {
    if (Shell.a11yMode() && !YunMode.active()) {
      return new ExecResult("shizuku", "", "", "神陨模式禁止 Shizuku", 126, true, false, false);
    }
    ShizukuRemoteProcess proc = null;
    StringBuilder sb = new StringBuilder();
    StringBuilder err = new StringBuilder();
    try {
      proc = Shizuku.newProcess(new String[] {"sh", "-c", str}, null, null);
      OutputStream outputStream = proc.getOutputStream();
      if (str2 != null) {
        outputStream.write(str2.getBytes("UTF-8"));
        outputStream.flush();
      }
      try {
        outputStream.close();
      } catch (Throwable ignored) {
      }
      final ShizukuRemoteProcess p = proc;
      Thread outReader =
          new Thread(
              new Runnable() {
                public void run() {
                  try {
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                    r.close();
                  } catch (Throwable ignored) {
                  }
                }
              },
              "shizuku-stdout");
      outReader.setDaemon(true);
      outReader.start();
      Thread errReader =
          new Thread(
              new Runnable() {
                public void run() {
                  try {
                    InputStream e = p.getErrorStream();
                    byte[] buf = new byte[1024];
                    int n;
                    while ((n = e.read(buf)) >= 0) err.append(new String(buf, 0, n, "UTF-8"));
                    e.close();
                  } catch (Throwable ignored) {
                  }
                }
              },
              "shizuku-stderr");
      errReader.setDaemon(true);
      errReader.start();
      boolean finished = false;
      try {
        finished = proc.waitForTimeout(12000L, TimeUnit.MILLISECONDS);
      } catch (Throwable ignored) {
      }
      int rc = -1;
      if (finished) {
        try {
          rc = proc.exitValue();
        } catch (Throwable ignored) {
        }
      } else {
        try {
          proc.destroy();
        } catch (Throwable ignored) {
        }
      }
      try {
        outReader.join(3000L);
        errReader.join(1000L);
      } catch (Throwable ignored) {
      }
      return new ExecResult("shizuku", sb.toString(), err.toString(), "", rc, finished, !finished, false);
    } catch (Throwable t) {
      return ExecResult.failure("shizuku", String.valueOf(t));
    }
  }

  public static int uid() {
    try {
      return Shizuku.getUid();
    } catch (Throwable unused) {
      return -1;
    }
  }
}
