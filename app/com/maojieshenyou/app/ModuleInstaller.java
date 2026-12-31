package com.maojieshenyou.app;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * v7.2：四模块版，支持 KernelSU / Magisk / APatch。 assets: maopai_gate.zip / maopai_guard.zip /
 * maopai_watchdog.zip / maopai_avenger.zip
 */
public final class ModuleInstaller {
  private static final String GUARD = "maopai_guard.zip";

  private ModuleInstaller() {}

  public static String install(Context c) {
    if (c == null) return "上下文为空";
    if (!Cap.hasRoot() && !RootShell.isAvailable()) return "需要 Root（KernelSU / Magisk / APatch 任一）；无 Root 请用 Gate Lite。";
    try {
      String mgr = manager();
      if (mgr == null) {
        return "未检测到可用的模块管理器 CLI。\n"
            + "请手动在 KernelSU / Magisk / APatch 里刷入：\n"
            + "maopai-guard-v2.zip\n刷入后重启。";
      }
      StringBuilder sb = new StringBuilder();
      sb.append("管理器：").append(mgr).append("\n");
      sb.append(installOne(c, GUARD, "maopai_guard", mgr, sb));
      // KernelSU 对已存在模块会把新包放进 modules_update 等待重启；
      // 直接同步到当前模块，service.sh 可以立即热启动。
      Shell.runRaw(
          "if [ -d /data/adb/modules_update/maopai_guard ]; then "
              + "mkdir -p /data/adb/modules/maopai_guard; "
              + "cp -a /data/adb/modules_update/maopai_guard/. /data/adb/modules/maopai_guard/ 2>/dev/null; "
              + "rm -f /data/adb/modules/maopai_guard/update /data/adb/modules/maopai_guard/disable 2>/dev/null; "
              + "rm -rf /data/adb/modules_update/maopai_guard 2>/dev/null; "
              + "echo synced; fi");
      // 所有管理器统一：启用当前模块 + 清理旧四模块（CLI/目录双路径，见 RootEnv）
      RootEnv.enableModule("maopai_guard");
      for (String id :
          new String[] {"maopai_gate", "maopai_watchdog", "maopai_avenger", "maopai_full"}) {
        RootEnv.uninstallModule(id);
      }
      String src = c.getApplicationInfo().sourceDir;
      Shell.runRaw(
          "for d in /data/adb/modules/maopai_guard /data/adb/modules_update/maopai_guard; do "
              + "mkdir -p \"$d\" 2>/dev/null; cp -f '"
              + src
              + "' \"$d/self.apk\" 2>/dev/null; done; echo ok");
      // v11.3：OTA/模块被清后的自恢复——备份模块包 + service.d 引导脚本
      try {
        java.io.File tmp = new java.io.File(c.getCacheDir(), GUARD);
        java.io.InputStream in = c.getAssets().open(GUARD);
        java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.close();
        in.close();
        String svc =
            "#!/system/bin/sh\n"
                + "M=/data/adb/modules/maopai_guard\n"
                + "[ -d \"$M\" ] && exit 0\n"
                + "for z in /data/local/tmp/maopai_guard.zip /sdcard/Android/.mk/maopai_guard.zip;"
                + " do\n"
                + "  [ -f \"$z\" ] || continue\n"
                + "  mkdir -p \"$M\"\n"
                + "  UNZ=$(command -v unzip 2>/dev/null)\n"
                + "  [ -z \"$UNZ\" ] && for b in /data/adb/ksu/bin/busybox /data/adb/ksu-next/bin/busybox /data/adb/sukisu/bin/busybox /data/adb/magisk/busybox /data/adb/ap/bin/busybox /system/bin/busybox; do [ -x \"$b\" ] && { UNZ=\"$b unzip\"; break; }; done\n"
                + "  [ -n \"$UNZ\" ] || { echo \"$(date) no unzip for restore\" >> /data/local/tmp/maopai_lite/restore.log; break; }\n"
                + "  cd \"$M\" && $UNZ -o -q \"$z\"\n"
                + "  chmod 755 \"$M\"/*.sh 2>/dev/null\n"
                + "  mkdir -p /data/local/tmp/maopai_lite\n"
                + "  echo \"$(date) module restored from $z\" >>"
                + " /data/local/tmp/maopai_lite/restore.log\n"
                + "  break\n"
                + "done\n";
        java.io.FileWriter fw =
            new java.io.FileWriter(new java.io.File(c.getCacheDir(), "maopai_restore.sh"));
        fw.write(svc);
        fw.close();
        Shell.runRaw(
            "mkdir -p /data/adb/service.d /sdcard/Android/.mk /data/local/tmp; "
                + "cp -f '"
                + tmp.getAbsolutePath()
                + "' /data/local/tmp/maopai_guard.zip; "
                + "cp -f '"
                + tmp.getAbsolutePath()
                + "' /sdcard/Android/.mk/maopai_guard.zip; "
                + "cp -f '"
                + new java.io.File(c.getCacheDir(), "maopai_restore.sh").getAbsolutePath()
                + "' /data/adb/service.d/maopai_guard.sh; "
                + "chmod 755 /data/adb/service.d/maopai_guard.sh; echo ok");
      } catch (Throwable ignored) {
      }
      // 热加载：直接跑 service.sh，不重启也能起保护
      try {
        Shell.runRaw("sh /data/adb/modules/maopai_guard/service.sh </dev/null >/dev/null 2>&1 &");
        sb.append("\n已即时启动模块（无需重启）。\n");
      } catch (Throwable ignored) {
      }
      sb.append("\n已同步 modules_update 到当前模块，并热启动 service.sh（无需重启）。");
      sb.append("\n已把当前 APK 写入 maopai_guard/self.apk，并部署 OTA 自恢复脚本。");
      return sb.toString();
    } catch (Throwable t) {
      return "安装失败：" + t;
    }
  }

  /** 一键停止并移除四个模块；保留 App 数据与 /data/adb 下的运行数据。 */
  public static String removeAll() {
    if (!Cap.hasRoot() && !RootShell.isAvailable()) return "需要 Root（KernelSU / Magisk / APatch 任一）。";
    try {
      StringBuilder sb = new StringBuilder();
      String mgr = manager();
      sb.append("管理器：").append(mgr == null ? "未知（按目录移除）" : mgr).append("\n");
      // 先停进程，避免 service 被 watchdog 拉起
      String stop =
          "ps -A -o PID,ARGS 2>/dev/null | grep -E"
              + " '/data/adb/(maopai_gate|maopai_guard|maopai_full|maopai_watchdog|maopai_avenger|lk_guard)/"
              + "|/data/local/tmp/maopai_lite/' |"
              + " grep -v grep | awk '{print $1}' | while read p; do [ \"$p\" = \"$$\" ] &&"
              + " continue; [ \"$p\" = \"$PPID\" ] && continue; kill -9 \"$p\" 2>/dev/null; done;"
              + " echo stopped";
      sb.append(Shell.runRaw(stop).trim()).append("\n");
      for (String id :
          new String[] {
            "maopai_gate", "maopai_guard", "maopai_watchdog", "maopai_avenger", "maopai_full"
          }) {
        RootEnv.uninstallModule(id);
        sb.append("removed ").append(id).append("\n");
      }
      sb.append("\n已停止并移除模块。\n重启后 KernelSU/Magisk/APatch 的模块列表才会彻底刷新。\nApp 数据、prefs、Lite 备份保留。");
      return sb.toString();
    } catch (Throwable t) {
      return "删除失败：" + t;
    }
  }

  private static String manager() {
    String r = RootEnv.manager();
    if ("KernelSU".equals(r) || "Magisk".equals(r) || "APatch".equals(r)) return r;
    // RootEnv 已聚合探测所有分支；仍未知时返回 null 让 UI 提示手动刷入。
    return null;
  }

  private static String installOne(
      Context c, String asset, String id, String mgr, StringBuilder sb) {
    try {
      File out = new File(c.getCacheDir(), asset);
      InputStream in = c.getAssets().open(asset);
      OutputStream os = new FileOutputStream(out);
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) os.write(b, 0, n);
      in.close();
      os.close();
      String path = out.getAbsolutePath();
      String cmd = RootEnv.installCommand(mgr, path);
      String r = Shell.runRaw(cmd).trim();
      RootEnv.enableModule(id);
      String chk = Shell.runRaw(
          "[ -f /data/adb/modules/" + id + "/module.prop ] || [ -f /data/adb/modules_update/" + id
              + "/module.prop ] ? echo OK : echo MISSING");
      boolean ok = chk.contains("OK");
      sb.append(id).append(": ")
          .append(ok ? "installed" : "install result unknown/missing")
          .append(r.length() == 0 ? "" : " " + r).append("\n");
    } catch (Throwable t) {
      sb.append(id).append(": ").append(t).append("\n");
    }
    return "";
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
