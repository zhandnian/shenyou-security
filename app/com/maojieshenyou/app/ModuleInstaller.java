package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * v3.9：状态感知的单模块安装/恢复器（maopai_guard）。
 * 流程：
 *  1) 先检查当前模块状态（存在/已开启/被关闭/文件残缺/被删除/未安装）；
 *  2) 已存在且已开启：不重刷，清残留 update，热启动；
 *  3) 被关闭/被删除/残缺：从内置 zip 恢复文件，清 disable/remove/update，启用并热启动；
 *  4) 未安装：按当前 Root 管理器正常刷入（KernelSU/KSU Next/SukiSU/Magisk/APatch），失败则按目录恢复兜底；
 *  5) 所有管理器统一：Root 通道（RootShell/mjsu）+ 目录校验 + 热启动验证，不依赖无线/Shizuku 引擎。
 */
public final class ModuleInstaller {
  private static final String TAG = "ModuleInstaller";
  private static final String GUARD = "maopai_guard.zip";
  private static final String ID = "maopai_guard";
  private static final String MOD = "/data/adb/modules/" + ID;
  private static final String UPD = "/data/adb/modules_update/" + ID;
  private static final String[] REQUIRED = {
    "module.prop", "service.sh", "cmd-wrapper", "shizuku_guard.sh",
    "shenyou-shizuku-launcher.sh", "frida/libgadget.so", "frida/guard-bundle.js",
    "frida/libgadget.config", "frida/frida-gadget.config"
  };

  private ModuleInstaller() {}

  private static String root(String cmd) {
    String r = RootEnv.runRoot(cmd);
    return r == null ? "" : r;
  }

  private static void markOp() {
    // wipe_watch 默认保护 /data/*；模块管理是 root 主动操作，用短时标记放行模块目录的 rm/mv。
    root("mkdir -p /data/adb/shenyou; date +%s > /data/adb/shenyou/.module_op 2>/dev/null; echo ok");
  }

  private static void clearOp() {
    root("rm -f /data/adb/shenyou/.module_op 2>/dev/null; echo ok");
  }

  private static String statusRaw() {
    String cmd =
        "M='" + MOD + "'; U='" + UPD + "'; "
            + "h=0; [ -f \"$M/module.prop\" ] && h=1; "
            + "ok=$h; for f in module.prop service.sh cmd-wrapper shizuku_guard.sh shenyou-shizuku-launcher.sh frida/libgadget.so frida/guard-bundle.js frida/libgadget.config frida/frida-gadget.config; do [ -f \"$M/$f\" ] || ok=0; done; "
            + "d=0; { [ -e \"$M/disable\" ] || [ -e \"$U/disable\" ]; } && d=1; "
            + "r=0; { [ -e \"$M/remove\" ] || [ -e \"$U/remove\" ]; } && r=1; "
            + "u=0; [ -f \"$U/module.prop\" ] && u=1; "
            + "s=0; [ -d \"$U\" ] && [ ! -f \"$U/module.prop\" ] && s=1; "
            + "v=''; [ -f \"$M/module.prop\" ] && v=$(sed -n 's/^version=//p' \"$M/module.prop\" 2>/dev/null | head -1); "
            + "echo \"HAS=$h HEALTHY=$ok DIS=$d REM=$r UPD=$u STALE=$s VER=$v\"";
    return root(cmd);
  }

  private static int num(String raw, String key) {
    try {
      for (String t : raw.split("\\s+")) {
        if (t.startsWith(key + "=")) {
          String v = t.substring(key.length() + 1).trim();
          if (v.equals("true")) return 1;
          if (v.equals("false") || v.isEmpty()) return 0;
          return Integer.parseInt(v);
        }
      }
    } catch (Throwable ignored) {
    }
    return 0;
  }

  private static String ver(String raw) {
    for (String t : raw.split("\\s+")) {
      if (t.startsWith("VER=")) return t.substring(4).trim();
    }
    return "";
  }

  private static boolean healthy() {
    return num(statusRaw(), "HEALTHY") == 1;
  }

  private static String managerName() {
    String m = RootEnv.manager();
    if (m == null || m.isEmpty() || "Unknown".equals(m)) return "";
    return m;
  }

  private static String copyZipToCache(Context c) throws Throwable {
    File out = new File(c.getCacheDir(), GUARD);
    InputStream in = c.getAssets().open(GUARD);
    OutputStream os = new FileOutputStream(out);
    byte[] b = new byte[8192];
    int n;
    while ((n = in.read(b)) > 0) os.write(b, 0, n);
    in.close();
    os.close();
    return out.getAbsolutePath();
  }

  private static File extractZip(Context c, String zipPath) throws Throwable {
    File dir = new File(c.getCacheDir(), "mguard_ex");
    deleteTree(dir);
    if (!dir.mkdirs() && !dir.isDirectory()) throw new IllegalStateException("cache mkdir failed");
    ZipInputStream zis = new ZipInputStream(new java.io.FileInputStream(zipPath));
    ZipEntry e;
    byte[] buf = new byte[8192];
    while ((e = zis.getNextEntry()) != null) {
      String name = e.getName();
      if (name == null || name.isEmpty() || name.contains("..")) continue;
      if (name.startsWith("/")) continue;
      File f = new File(dir, name);
      String cp = f.getCanonicalPath();
      if (!cp.startsWith(dir.getCanonicalPath() + File.separator) && !cp.equals(dir.getCanonicalPath())) continue;
      if (e.isDirectory()) {
        f.mkdirs();
      } else {
        File p = f.getParentFile();
        if (p != null) p.mkdirs();
        FileOutputStream fo = new FileOutputStream(f);
        int n;
        while ((n = zis.read(buf)) > 0) fo.write(buf, 0, n);
        fo.close();
      }
      zis.closeEntry();
    }
    zis.close();
    return dir;
  }

  private static void deleteTree(File f) {
    try {
      if (f == null || !f.exists()) return;
      if (f.isDirectory()) {
        File[] cs = f.listFiles();
        if (cs != null) for (File x : cs) deleteTree(x);
      }
      f.delete();
    } catch (Throwable ignored) {
    }
  }

  /** 从 App 内置 zip 直接恢复模块目录；不依赖 Root 管理器 CLI、不依赖 unzip 二进制。 */
  private static boolean restoreFromAsset(Context c) {
    try {
      String zip = copyZipToCache(c);
      File ex = extractZip(c, zip);
      String q = ex.getAbsolutePath();
      String cmd =
          "M='" + MOD + "'; U='" + UPD + "'; "
              + "mkdir -p \"$M\"; cp -a '" + q + "'/. \"$M\"/ 2>/dev/null; "
              + "rm -rf \"$M/webroot\" 2>/dev/null; "
              + "rm -f \"$M/disable\" \"$M/remove\" \"$M/update\" 2>/dev/null; "
              + "rm -rf \"$U\" 2>/dev/null; "
              + "chmod 755 \"$M\"/*.sh \"$M\"/cmd-wrapper \"$M\"/frida/libgadget.so 2>/dev/null; "
              + "chmod 644 \"$M\"/frida/guard-bundle.js \"$M\"/frida/*.config \"$M\"/module.prop 2>/dev/null; "
              + "echo RESTORED";
      String out = root(cmd);
      Log.i(TAG, "restoreFromAsset: " + out);
      return healthy();
    } catch (Throwable t) {
      Log.e(TAG, "restoreFromAsset err", t);
      return false;
    }
  }

  /** 从 Root 管理器正常安装 zip；安装后若落在 modules_update，则同步到当前模块。 */
  private static String managerInstall(String mgr, String zipPath) {
    String out = "";
    try {
      if (mgr == null || mgr.isEmpty()) return "";
      String cmd = RootEnv.installCommand(mgr, zipPath);
      if (cmd == null || cmd.trim().isEmpty()) return "";
      out = root(cmd);
      Log.i(TAG, "managerInstall(" + mgr + "): " + out);
      // KernelSU/Magisk/APatch 可能把新包放到 modules_update；同步到当前模块并清理 update 目录。
      root(
          "M='" + MOD + "'; U='" + UPD + "'; "
              + "if [ -d \"$U\" ]; then mkdir -p \"$M\"; cp -a \"$U\"/. \"$M\"/ 2>/dev/null; rm -rf \"$U\" 2>/dev/null; fi; "
              + "rm -f \"$M/disable\" \"$M/remove\" \"$M/update\" 2>/dev/null; echo synced");
    } catch (Throwable t) {
      Log.e(TAG, "managerInstall err", t);
    }
    return out == null ? "" : out;
  }

  private static int hotStart() {
    root("M='" + MOD + "'; if [ -f \"$M/service.sh\" ]; then (sh \"$M/service.sh\" </dev/null >/dev/null 2>&1 &); echo started; fi");
    try {
      Thread.sleep(1600L);
    } catch (Throwable ignored) {
    }
    int n = 0;
    try {
      // Android 7/老厂商 ps 可能不支持 -A/-o；逐级降级，避免热启动验证误报 0 个。
      String psCmd = "(ps -A -o ARGS 2>/dev/null || ps -A 2>/dev/null || ps 2>/dev/null) | grep -E '[m]aopai_guard/(gate_runner|guard_watch|shizuku_guard|uninstall_watch)\\.sh' | wc -l";
      String ps = root(psCmd);
      n = Integer.parseInt(ps.trim().replaceAll("[^0-9]", ""));
      if (n <= 0) {
        Thread.sleep(1200L);
        ps = root(psCmd);
        n = Integer.parseInt(ps.trim().replaceAll("[^0-9]", ""));
      }
    } catch (Throwable ignored) {
    }
    return n;
  }

  private static void copySelfApk(Context c) {
    try {
      String src = c.getApplicationInfo().sourceDir;
      root("M='" + MOD + "'; mkdir -p \"$M\"; cp -f '" + src + "' \"$M/self.apk\" 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
  }

  private static void markInstalled(Context c, boolean v) {
    try {
      SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
      sp.edit().putBoolean("module_installed_once", v).apply();
    } catch (Throwable ignored) {
    }
  }

  private static void cleanUpdate() {
    root("U='" + UPD + "'; rm -rf \"$U\" 2>/dev/null; echo ok");
  }

  public static String install(Context c) {
    if (c == null) return "上下文为空";
    if (!Cap.hasRoot() && !RootShell.isAvailable() && !MjSu.isAvailable()) {
      return "需要 Root（KernelSU / Magisk / APatch 任一）才能写入 maopai_guard 模块。";
    }
    boolean opMarked = false;
    try {
      markOp();
      opMarked = true;
      String mgr = managerName();
      String mgrText = mgr.isEmpty() ? "未识别（按目录方式）" : mgr;
      String st = statusRaw();
      int has = num(st, "HAS"), ok = num(st, "HEALTHY"), dis = num(st, "DIS"),
          rem = num(st, "REM"), upd = num(st, "UPD"), stale = num(st, "STALE");
      String v = ver(st);
      boolean once = c.getSharedPreferences("lk_prefs", 0).getBoolean("module_installed_once", false);
      Log.i(TAG, "state: " + st + " mgr=" + mgr + " once=" + once);
      StringBuilder sb = new StringBuilder();
      sb.append("管理器：").append(mgrText).append("\n");

      // 1) 已存在且开启：不重刷；应用待生效 update，清残留 update，确保启用并热启动。
      if (has == 1 && ok == 1 && dis == 0 && rem == 0) {
        RootEnv.enableModule(ID);
        if (upd == 1) {
          root("M='" + MOD + "'; U='" + UPD + "'; cp -a \"$U\"/. \"$M\"/ 2>/dev/null; rm -rf \"$U\" 2>/dev/null; rm -f \"$M/disable\" \"$M/remove\" \"$M/update\" 2>/dev/null; echo synced");
        } else if (stale == 1) {
          cleanUpdate();
        }
        copySelfApk(c);
        int procs = hotStart();
        boolean good = healthy();
        markInstalled(c, true);
        if (!good) return "安装失败：模块文件不完整，未能完成校验（管理器：" + mgrText + "）。";
        return sb.append("模块状态：已存在且已开启（版本 ").append(v.isEmpty() ? "?" : v)
            .append("），无需重刷。\n已执行热启动并验证：守护进程 ").append(procs)
            .append(" 个，模块文件正常。").toString();
      }

      // 2) 存在但被关闭/文件残缺，或曾被安装过但被删除：恢复文件 → 清除 disable/remove/update → 启用 → 热启动。
      if (has == 1 || upd == 1 || once) {
        String reason;
        if (has == 1 && dis == 1) reason = "被关闭/禁用";
        else if (has == 1) reason = "文件不完整或被标记移除";
        else if (upd == 1) reason = "当前目录缺失但存在待更新目录";
        else reason = "被删除";
        boolean restored = restoreFromAsset(c);
        if (!restored && !mgr.isEmpty()) {
          try {
            managerInstall(mgr, copyZipToCache(c));
          } catch (Throwable ignored) {
          }
        }
        RootEnv.enableModule(ID);
        root("M='" + MOD + "'; rm -f \"$M/disable\" \"$M/remove\" \"$M/update\" 2>/dev/null; echo ok");
        cleanUpdate();
        copySelfApk(c);
        int procs = hotStart();
        boolean good = healthy();
        if (!good) return "安装失败：恢复模块文件失败（管理器：" + mgrText + "）。";
        markInstalled(c, true);
        String v2 = ver(statusRaw());
        return sb.append("模块状态：原本").append(reason).append("，已从内置包恢复并重新开启")
            .append(v2.isEmpty() ? "" : "（版本 " + v2 + "）").append("。\n已执行热启动并验证：守护进程 ")
            .append(procs).append(" 个，模块文件正常。").toString();
      }

      // 3) 未检测到模块：正常刷入（管理器 CLI 优先；未知/失败则目录恢复兜底）。
      boolean installed = false;
      String zip = copyZipToCache(c);
      if (!mgr.isEmpty()) {
        managerInstall(mgr, zip);
        installed = healthy();
        if (!installed) {
          Log.i(TAG, "manager install not healthy, fallback to directory restore");
          installed = restoreFromAsset(c);
        }
      } else {
        installed = restoreFromAsset(c);
      }
      if (!installed) {
        // 再尝试一次直接目录恢复
        installed = restoreFromAsset(c);
      }
      RootEnv.enableModule(ID);
      root("M='" + MOD + "'; rm -f \"$M/disable\" \"$M/remove\" \"$M/update\" 2>/dev/null; echo ok");
      cleanUpdate();
      copySelfApk(c);
      int procs = hotStart();
      boolean good = healthy();
      if (!good) return "安装失败：模块文件未写入 /data/adb/modules/" + ID + "（管理器：" + mgrText + "）。";
      markInstalled(c, true);
      String v3 = ver(statusRaw());
      return sb.append("未检测到模块，已正常刷入并开启")
          .append(v3.isEmpty() ? "" : "（版本 " + v3 + "）").append("。\n已执行热启动并验证：守护进程 ")
          .append(procs).append(" 个，模块文件正常。").toString();
    } catch (Throwable t) {
      Log.e(TAG, "install err", t);
      return "安装失败：" + t;
    } finally {
      if (opMarked) clearOp();
    }
  }

  /** 一键停止并移除 maopai_guard；保留 App 数据与 /data/adb 下的运行数据。 */
  public static String removeAll() {
    if (!Cap.hasRoot() && !RootShell.isAvailable() && !MjSu.isAvailable()) return "需要 Root（KernelSU / Magisk / APatch 任一）。";
    boolean opMarked = false;
    try {
      markOp();
      opMarked = true;
      StringBuilder sb = new StringBuilder();
      String mgr = managerName();
      sb.append("管理器：").append(mgr.isEmpty() ? "未知（按目录移除）" : mgr).append("\n");
      String stop =
          "ps -A -o PID,ARGS 2>/dev/null | grep -E"
              + " '/data/adb/(maopai_gate|maopai_guard|maopai_full|maopai_watchdog|maopai_avenger|lk_guard)/"
              + "|/data/local/tmp/maopai_lite/' |"
              + " grep -v grep | awk '{print $1}' | while read p; do [ \"$p\" = \"$$\" ] &&"
              + " continue; [ \"$p\" = \"$PPID\" ] && continue; kill -9 \"$p\" 2>/dev/null; done;"
              + " echo stopped";
      sb.append(root(stop).trim()).append("\n");
      for (String id : new String[] {"maopai_gate", "maopai_guard", "maopai_watchdog", "maopai_avenger", "maopai_full"}) {
        RootEnv.uninstallModule(id);
        sb.append("removed ").append(id).append("\n");
      }
      root("rm -rf '" + MOD + "' '" + UPD + "' 2>/dev/null; rm -f /data/adb/service.d/maopai_guard.sh /data/adb/service.d/maopai_boot.sh 2>/dev/null; echo ok");
      markInstalledFalse();
      sb.append("\n已停止并移除模块。\n重启后 KernelSU/Magisk/APatch 的模块列表才会彻底刷新。\nApp 数据、prefs、Lite 备份保留。");
      return sb.toString();
    } catch (Throwable t) {
      return "删除失败：" + t;
    } finally {
      if (opMarked) clearOp();
    }
  }

  private static void markInstalledFalse() {
    try {
      Context c = Shell.appCtx();
      if (c != null) markInstalled(c, false);
    } catch (Throwable ignored) {
    }
  }

  public static boolean bundled(Context c) {
    try {
      String[] list = c.getAssets().list("");
      if (list == null) return false;
      for (String s : list) if (GUARD.equals(s)) return true;
      return false;
    } catch (Throwable t) {
      return false;
    }
  }
}
