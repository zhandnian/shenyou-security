package com.maojieshenyou.app;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * v6.2：无 Root 的 Gate Lite。 用 Shizuku / 无线 ADB 的 shell（uid 2000）跑一个外部自愈脚本： - 包被卸载 -> 从
 * /data/local/tmp/maopai_lite/self.apk 装回 - 包被禁用/挂起 -> enable / unsuspend - 无障碍被删 -> 只追加自己 - 进程消失
 * -> am start - Shizuku 授权/设备管理器/悬浮窗 -> 尽力恢复 拿不到 KSU sulog、不能 kill 任意 uid、不能做 root counter； 这是 80%
 * 的自愈/恢复能力，不是完整 Gate v2。
 */
public final class PortableGate {
  private static final String BASE = "/data/local/tmp/maopai_lite";
  private static volatile boolean started = false;

  private PortableGate() {}

  public static void restoreBackup(Context c) {
    try {
      File dir = c.getExternalFilesDir("gate");
      if (dir == null) return;
      File prefs = new File(c.getFilesDir().getParentFile(), "shared_prefs/lk_prefs.xml");
      String cur = read(prefs);
      if (cur != null && cur.contains("onboard_done\" value=\"true\"")) return;
      File bp = new File(dir, "lk_prefs.xml");
      if (bp.exists()) copy(bp, prefs);
      File bd = new File(dir, "lk_defense.xml");
      if (bd.exists())
        copy(bd, new File(c.getFilesDir().getParentFile(), "shared_prefs/lk_defense.xml"));
    } catch (Throwable ignored) {
    }
  }

  public static void forceEnsure(Context c) {
    started = false;
    ensure(c);
  }

  public static void ensure(Context c) {
    android.util.Log.i("LKKiller", "PortableGate.ensure entered started=" + started);
    if (Shell.a11yMode()) {
      started = false;
      return; // 神陨模式：不启动 shell 通道，也不空转重试
    }
    if (started) return;
    started = true;
    final Context app = c.getApplicationContext();
    Bg.run("lk-gate-lite", 
            new Runnable() {
              @Override
              public void run() {
                try {
                  if (Shell.a11yMode()) {
                    started = false;
                    return;
                  }
                  if (!Shell.availableFast()) {
                    started = false;
                    android.util.Log.w(
                        "LKKiller", "PortableGate: shell fast-check false, retry in 2s");
                    new Thread(
                            new Runnable() {
                              @Override
                              public void run() {
                                try {
                                  Thread.sleep(2000L);
                                } catch (Throwable ignored) {
                                }
                                ensure(app);
                              }
                            },
                            "lk-gate-lite-retry")
                        .start();
                    return;
                  }
                  String script = readAsset(app, "lite.sh");
                  if (script == null || script.length() < 100) {
                    started = false;
                    android.util.Log.w("LKKiller", "PortableGate: lite.sh asset missing");
                    return;
                  }
                  android.util.Log.i("LKKiller", "PortableGate: writing lite.sh");
                  saveBackup(app);
                  String src = app.getApplicationInfo().sourceDir;
                  String[] dsts = {
                    BASE + "/self.apk",
                    "/data/local/tmp/.mk/self.apk",
                    "/data/local/tmp/.maopai/self.apk",
                    "/data/misc/.mk/self.apk",
                    "/sdcard/Android/.mk/self.apk"
                  };
                  StringBuilder sb = new StringBuilder("mkdir -p " + BASE + " 2>/dev/null; ");
                  for (String dst : dsts) {
                    String dir = dst.substring(0, dst.lastIndexOf('/'));
                    sb.append("mkdir -p '").append(dir).append("' 2>/dev/null; ");
                    // 只有目标缺失或大小不同才复制：避免无障碍重连时反复拷 18MB APK
                    sb.append("[ -f '").append(dst)
                        .append("' ] && [ \"$(stat -c %s '").append(dst)
                        .append("' 2>/dev/null)\" = \"$(stat -c %s '").append(src)
                        .append("' 2>/dev/null)\" ] || cp -f '").append(src)
                        .append("' '").append(dst).append("' 2>/dev/null; ");
                  }
                  String b64 =
                      android.util.Base64.encodeToString(
                          script.getBytes(), android.util.Base64.NO_WRAP);
                  sb.append("echo '")
                      .append(b64)
                      .append("' | base64 -d > ")
                      .append(BASE)
                      .append("/gate_lite.sh 2>/dev/null; ")
                      .append("chmod 755 ")
                      .append(BASE)
                      .append("/gate_lite.sh 2>/dev/null; ");
                  for (int i = 1; i <= 1; i++) {
                    sb.append("setsid /system/bin/sh ")
                        .append(BASE)
                        .append("/gate_lite.sh </dev/null >/dev/null 2>&1 & ");
                  }
                  sb.append("echo ok");
                  String result = Shell.run(sb.toString());
                  android.util.Log.i("LKKiller", "PortableGate ensure: " + result);
                  if (result == null || !result.contains("ok")) started = false;
                } catch (Throwable t) {
                  started = false;
                  android.util.Log.w("LKKiller", "PortableGate ensure error: " + t);
                }
              }
            });
  }

  private static void stopLite() {
    try {
      Shell.run(
          "for f in "
              + BASE
              + "/lite.*.pid "
              + BASE
              + "/lite.pid; do p=$(cat \"$f\" 2>/dev/null); [ -n \"$p\" ] && kill -9 \"$p\""
              + " 2>/dev/null; done; rm -f "
              + BASE
              + "/lite.*.pid "
              + BASE
              + "/lite.pid 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
  }

  private static String readAsset(Context c, String name) {
    try {
      InputStream in = c.getAssets().open(name);
      java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) bo.write(b, 0, n);
      in.close();
      return new String(bo.toByteArray(), "UTF-8");
    } catch (Throwable t) {
      return null;
    }
  }

  public static void saveBackup(Context c) {
    try {
      File dir = c.getExternalFilesDir("gate");
      if (dir == null) return;
      dir.mkdirs();
      File sp = new File(c.getFilesDir().getParentFile(), "shared_prefs");
      copy(new File(sp, "lk_prefs.xml"), new File(dir, "lk_prefs.xml"));
      copy(new File(sp, "lk_defense.xml"), new File(dir, "lk_defense.xml"));
    } catch (Throwable ignored) {
    }
  }

  public static String status(Context c) {
    try {
      if (!Shell.available()) return "Shizuku/无线 ADB 未就绪";
      String mode = Shell.run("cat " + BASE + "/mode.flag 2>/dev/null").trim();
      String count =
          Shell.run(
                  "n=0; for f in "
                      + BASE
                      + "/lite.*.pid; do p=$(cat \"$f\" 2>/dev/null); [ -n \"$p\" ] && [ -d"
                      + " /proc/$p ] && n=$((n+1)); done; echo $n")
              .trim();
      String log = Shell.run("tail -6 " + BASE + "/lite.log 2>/dev/null").trim();
      return "mode="
          + (mode.length() == 0 ? "?" : mode)
          + " · Lite 实例="
          + (count.length() == 0 ? "0" : count)
          + "/3\n"
          + log;
    } catch (Throwable t) {
      return "Lite 状态读取失败";
    }
  }

  private static String read(File f) {
    try {
      if (!f.exists()) return null;
      byte[] b = new byte[(int) f.length()];
      FileInputStream in = new FileInputStream(f);
      int n = in.read(b);
      in.close();
      return new String(b, 0, n, "UTF-8");
    } catch (Throwable t) {
      return null;
    }
  }

  private static void copy(File s, File d) {
    if (s == null || d == null || !s.exists()) return;
    try {
      d.getParentFile().mkdirs();
      InputStream in = new FileInputStream(s);
      OutputStream out = new FileOutputStream(d);
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) out.write(b, 0, n);
      in.close();
      out.close();
    } catch (Throwable ignored) {
    }
  }
}
