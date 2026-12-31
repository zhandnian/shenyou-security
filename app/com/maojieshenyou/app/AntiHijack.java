package com.maojieshenyou.app;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** v11.3：反劫持/反注入——发现 Frida/Xposed/调试器/无障碍克隆。 */
public final class AntiHijack {
  private AntiHijack() {}

  public static void scan(Context c) {
    try {
      StringBuilder sb = new StringBuilder();

      // 1) 调试器 attach
      String tracer = readTracerPid();
      if (tracer != null && !"0".equals(tracer))
        sb.append("调试器(TracerPid=").append(tracer).append(") ");

      // 2) frida / xposed 目录与进程
      String[] paths = {
        "/data/local/tmp/frida-server",
        "/data/local/tmp/re.frida.server",
        "/data/adb/modules/riru_lsposed",
        "/data/adb/modules/zygisk_lsposed",
        "/data/adb/lspd",
        "/data/adb/modules/xposed"
      };
      for (String p : paths) {
        if (new File(p).exists()) sb.append("命中:").append(p).append(' ');
      }
      File proc = new File("/proc");
      File[] pids = proc.listFiles();
      if (pids != null) {
        int n = 0;
        for (File d : pids) {
          if (!d.getName().matches("[0-9]+")) continue;
          String cmd = readCmdline(d.getName());
          if (cmd == null) continue;
          String low = cmd.toLowerCase();
          if (low.contains("frida-server")
              || low.contains("frida_server")
              || low.contains("xposed")
              || low.contains("lspd")) {
            sb.append("进程:").append(d.getName()).append('=').append(cmd.trim()).append(' ');
            if (++n >= 3) break;
          }
        }
      }

      // 3) Frida 默认端口 27042/27043
      if (portOpen(27042) || portOpen(27043)) sb.append("Frida端口开放 ");

      // 4) 无障碍克隆：非白名单应用声明了无障碍服务
      try {
        java.util.Set<String> a11y = Risks.accessibilityPackages(c);
        for (String pkg : a11y) {
          if (pkg.equals(c.getPackageName()) || Whitelist.isProtected(c, pkg)) continue;
          sb.append("无障碍:").append(pkg).append(' ');
        }
      } catch (Throwable ignored) {
      }

      if (sb.length() > 0) {
        LockKillerService.addLog("反劫持检查: " + sb.toString().trim());
      }
    } catch (Throwable ignored) {
    }
  }

  private static String readTracerPid() {
    try {
      BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"));
      String line;
      while ((line = r.readLine()) != null) {
        if (line.startsWith("TracerPid:")) {
          r.close();
          return line.substring(10).trim();
        }
      }
      r.close();
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static String readCmdline(String pid) {
    try {
      BufferedReader r = new BufferedReader(new FileReader("/proc/" + pid + "/cmdline"));
      StringBuilder sb = new StringBuilder();
      int ch;
      while ((ch = r.read()) > 0) sb.append((char) ch);
      r.close();
      return sb.toString();
    } catch (Throwable t) {
      return null;
    }
  }

  private static boolean portOpen(int port) {
    try {
      BufferedReader r = new BufferedReader(new FileReader("/proc/net/tcp"));
      String line;
      String hex = String.format("%04X", port);
      while ((line = r.readLine()) != null) {
        if (line.contains(":" + hex + " ")) {
          r.close();
          return true;
        }
      }
      r.close();
    } catch (Throwable ignored) {
    }
    return false;
  }
}
