package com.maojieshenyou.app;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 统一 Root 管理器适配：KernelSU / KernelSU Next / SukiSU / Magisk / APatch（含 legacy su 回退）。
 *
 * <p>所有探测路径、CLI、模块启用/禁用/卸载/安装命令、allowlist 与日志来源都收敛到这里，
 * 探测结果缓存；未知管理器保留目录回退，不把“探测不到 CLI”误当成“没有 root”。
 */
public final class RootEnv {
  private static final long TTL = 300000L;
  private static volatile String cachedManager;
  private static volatile long managerAt;
  private static final ConcurrentHashMap<String, String> BIN_CACHE = new ConcurrentHashMap<>();
  private static final ConcurrentHashMap<String, Long> BIN_AT = new ConcurrentHashMap<>();
  private static volatile String cachedSu;
  private static volatile long suAt;

  // 各管理器 CLI 候选（探测 manager()/variant()/bin() 共用，避免两套清单打架）
  private static final String[] KSUD_PATHS = {
    "/data/adb/ksud", "/data/adb/ksu/bin/ksud",
    "/data/adb/ksu-next/ksud", "/data/adb/ksu-next/bin/ksud",
    "/data/adb/sukisu/ksud", "/data/adb/sukisu/bin/ksud"
  };
  private static final String[] MAGISK_PATHS = {
    "/data/adb/magisk/magisk", "/data/adb/magisk/magisk64",
    "/debug_ramdisk/magisk", "/sbin/magisk"
  };
  private static final String[] APD_PATHS = {
    "/data/adb/apd", "/data/adb/ap/bin/apd", "/data/adb/apatch/apd"
  };
  private static final String[] SU_PATHS = {
    "/data/adb/ksu/bin/su", "/data/adb/ksu-next/bin/su", "/data/adb/sukisu/bin/su",
    "/data/adb/ap/bin/su", "/data/adb/apatch/su", "/data/adb/ksu-next/su",
    "/data/adb/sukisu/su", "/data/adb/magisk/su", "/debug_ramdisk/su", "/sbin/su",
    "/su/bin/su", "/system/bin/su", "/system/xbin/su"
  };
  private static final String[] MANAGER_PACKAGES = {
    "me.weishu.kernelsu", "com.rifsxd.ksunext", "com.sukisu.ultra",
    "me.bmax.apatch", "com.topjohnwu.magisk", "io.github.huskydg.magisk",
    "io.github.vvb2060.magisk", "eu.chainfire.supersu",
    "com.noshufou.android.su", "com.koushikdutta.superuser", "com.kingroot.kinguser",
    "com.kingo.root", "com.qihoo.root"
  };

  private RootEnv() {}

  private static boolean validId(String id) {
    return id != null && id.matches("[A-Za-z0-9_.-]{1,64}");
  }

  private static String run(String cmd) {
    return runRoot(cmd);
  }

  /**
   * 模块管理专用：强制走本机 Root 通道（RootShell / mjsu），
   * 不跟随当前“无线 ADB / Shizuku / root”引擎选择。
   * 原因：无线 ADB 是 uid2000，进不了 /data/adb，也跑不了 ksud；
   * 否则一键写入会在无线引擎下误报“未检测到模块管理器/刷入失败”。
   */
  public static String runRoot(String cmd) {
    if (cmd == null) return "";
    // 模块管理强制 Root：不受当前引擎通道（无线 ADB / Shizuku / 神陨）限制，
    // 直接走 su/Magisk/KSU/APatch 或 mjsu；否则“无线引擎 + 有 root 无 mjsu”时一键写入会误报失败。
    try {
      ExecResult r = RootShell.execRootDirect(cmd, null);
      if (r != null && (r.completed || r.timedOut)) return r.stdout == null ? "" : r.stdout;
    } catch (Throwable ignored) {}
    try {
      if (MjSu.isAvailable()) {
        ExecResult r = MjSu.execResult(cmd, null, false);
        if (r != null && r.completed) return r.stdout == null ? "" : r.stdout;
      }
    } catch (Throwable ignored) {}
    try {
      ExecResult r = RootShell.execResult(cmd, null);
      if (r != null && r.completed) return r.stdout == null ? "" : r.stdout;
    } catch (Throwable ignored) {}
    return "";
  }

  public static boolean rootAvailable() {
    try {
      return RootShell.isAvailable() || RootShell.isDirectAvailable() || MjSu.isAvailable()
          || Cap.hasRoot();
    } catch (Throwable t) {
      return false;
    }
  }

  /** 临时 root（独立 su 进程，不占用持久会话）；用于清理/面板强杀等后台任务。 */
  public static String runRootTransient(String cmd) {
    if (cmd == null) return "";
    try {
      ExecResult r = RootShell.execRootTransient(cmd);
      if (r != null && (r.completed || r.timedOut)) return r.stdout == null ? "" : r.stdout;
    } catch (Throwable ignored) {
    }
    return "";
  }

  /** 本机可尝试的 su 候选路径（供 RootShell 逐条兜底，覆盖 Magisk/KSU/KSU Next/SukiSU/APatch/SuperSU）。 */
  public static String[] suCandidates() {
    return SU_PATHS.clone();
  }

  private static String firstExisting(String[] paths) {
    StringBuilder sb = new StringBuilder();
    for (String p : paths) {
      if (sb.length() > 0) sb.append(' ');
      sb.append('\'').append(p).append('\'');
    }
    String out = run("for p in " + sb + "; do [ -x \"$p\" ] && { echo \"$p\"; exit 0; }; done");
    for (String line : out.split("\n")) {
      String t = line.trim();
      if (!t.isEmpty() && t.startsWith("/")) return t;
    }
    return "";
  }

  /** KernelSU 家族 CLI 候选（覆盖 KernelSU / KSU Next / SukiSU 的不同安装路径）。 */
  public static String ksudBin() {
    return bin("ksud");
  }

  public static String apdBin() {
    return bin("apd");
  }

  public static String magiskBin() {
    return bin("magisk");
  }

  public static String manager() {
    long now = System.currentTimeMillis();
    String c = cachedManager;
    if (c != null && now - managerAt < TTL) return c;
    synchronized (RootEnv.class) {
      c = cachedManager;
      if (c != null && now - managerAt < TTL) return c;
      String out = run(
          "if [ -x /data/adb/ksud ] || [ -x /data/adb/ksu/bin/ksud ]"
              + " || [ -x /data/adb/ksu-next/ksud ] || [ -x /data/adb/ksu-next/bin/ksud ]"
              + " || [ -x /data/adb/sukisu/ksud ] || [ -x /data/adb/sukisu/bin/ksud ]"
              + " || command -v ksud >/dev/null 2>&1; then echo KernelSU;"
              + " elif [ -x /data/adb/magisk/magisk ] || [ -x /data/adb/magisk/magisk64 ]"
              + " || [ -x /debug_ramdisk/magisk ] || [ -x /sbin/magisk ]"
              + " || command -v magisk >/dev/null 2>&1; then echo Magisk;"
              + " elif [ -x /data/adb/apd ] || [ -x /data/adb/ap/bin/apd ]"
              + " || [ -x /data/adb/apatch/apd ] || command -v apd >/dev/null 2>&1; then"
              + " echo APatch;"
              + " else echo Unknown; fi");
      String r = "Unknown";
      if (out.contains("KernelSU")) r = "KernelSU";
      else if (out.contains("Magisk")) r = "Magisk";
      else if (out.contains("APatch")) r = "APatch";
      cachedManager = r;
      managerAt = now;
      return r;
    }
  }

  /** 管理器细分名称（KernelSU / KernelSU Next / SukiSU / Magisk / APatch / Unknown）。 */
  public static String managerVariant() {
    String m = manager();
    if ("KernelSU".equals(m)) {
      String k = firstExisting(new String[] {
        "/data/adb/ksu-next/ksud", "/data/adb/ksu-next/bin/ksud"
      });
      if (!k.isEmpty()) return "KernelSU Next";
      k = firstExisting(new String[] {"/data/adb/sukisu/ksud", "/data/adb/sukisu/bin/ksud"});
      if (!k.isEmpty()) return "SukiSU";
      return "KernelSU";
    }
    return m;
  }

  public static String managerDisplay() {
    String v = managerVariant();
    return "Unknown".equals(v) ? "Root（legacy su）" : v;
  }

  public static String[] managerPackages() {
    return MANAGER_PACKAGES.clone();
  }

  /** 当前管理器应打开的 App 包名（找不到时返回空串）。 */
  public static String managerPackage() {
    String v = managerVariant();
    if ("KernelSU Next".equals(v)) return "com.rifsxd.ksunext";
    if ("SukiSU".equals(v)) return "com.sukisu.ultra";
    if ("KernelSU".equals(v)) return "me.weishu.kernelsu";
    if ("Magisk".equals(v)) return "com.topjohnwu.magisk";
    if ("APatch".equals(v)) return "me.bmax.apatch";
    return "";
  }

  public static void invalidate() {
    cachedManager = null;
    managerAt = 0L;
    BIN_CACHE.clear();
    BIN_AT.clear();
    cachedSu = null;
    suAt = 0L;
  }

  /** 通用二进制查找：resetprop / magisk / ksud / apd / busybox。 */
  public static String bin(String name) {
    if (name == null || !name.matches("[A-Za-z0-9_.-]{1,32}")) return "";
    long now = System.currentTimeMillis();
    String hit = BIN_CACHE.get(name);
    Long hitAt = BIN_AT.get(name);
    if (hit != null && hitAt != null && now - hitAt < TTL) return hit;
    String[] paths;
    if ("ksud".equals(name)) {
      paths = KSUD_PATHS;
    } else if ("apd".equals(name)) {
      paths = APD_PATHS;
    } else if ("magisk".equals(name)) {
      paths = MAGISK_PATHS;
    } else {
      paths = new String[] {
        "/data/adb/ksu/bin/" + name, "/data/adb/ksu-next/bin/" + name,
        "/data/adb/sukisu/bin/" + name, "/data/adb/magisk/" + name, "/data/adb/ap/bin/" + name,
        "/data/adb/apatch/" + name, "/debug_ramdisk/" + name, "/sbin/" + name,
        "/system/bin/" + name, "/system/xbin/" + name, "/su/bin/" + name
      };
    }
    StringBuilder sb = new StringBuilder();
    for (String p : paths) {
      if (sb.length() > 0) sb.append(' ');
      sb.append('\'').append(p).append('\'');
    }
    String out = run("for p in " + sb + "; do [ -x \"$p\" ] && { echo \"$p\"; exit 0; }; done;"
        + " command -v " + name + " 2>/dev/null");
    String first = "";
    for (String line : out.split("\n")) {
      String t = line.trim();
      if (!t.isEmpty() && !t.startsWith("for ") && !t.startsWith("command -v")) {
        first = t;
        break;
      }
    }
    BIN_CACHE.put(name, first);
    BIN_AT.put(name, now);
    return first;
  }

  /** 通用 su 路径：只用无副作用文件探测 + 默认 "su"（避免在 RootShell 启动路径里递归调用 Shell）。 */
  public static String suBin() {
    long now = System.currentTimeMillis();
    String c = cachedSu;
    if (c != null && now - suAt < TTL) return c;
    String first = "";
    for (String p : SU_PATHS) {
      try {
        if (new java.io.File(p).exists()) {
          first = p;
          break;
        }
      } catch (Throwable ignored) {
      }
    }
    // App 通常无权 stat /data/adb 下的 su；此时退回 PATH 里的 su，由 RootShell 再逐条候选路径兜底。
    if (first.isEmpty()) first = "su";
    cachedSu = first;
    suAt = now;
    return first;
  }

  public static String resetprop() {
    String b = bin("resetprop");
    return b.isEmpty() ? "resetprop" : b;
  }

  public static String busybox() {
    String b = bin("busybox");
    return b.isEmpty() ? "" : b;
  }

  /** 模块目录（KSU/APatch/Magisk 同为 /data/adb/modules，供后续扩展）。 */
  public static String moduleDir(String id) {
    if (!validId(id)) return "/data/adb/modules";
    return "/data/adb/modules/" + id;
  }

  /** 以当前管理器语义启用模块；CLI 失败时保留 disable 文件回退。 */
  public static void enableModule(String id) {
    if (!validId(id)) return;
    try {
      String m = manager();
      String out = "";
      if ("KernelSU".equals(m)) {
        String k = ksudBin();
        if (!k.isEmpty()) out = run("'" + k + "' module enable '" + id + "' 2>/dev/null");
      } else if ("APatch".equals(m)) {
        String a = apdBin();
        if (!a.isEmpty()) out = run("'" + a + "' module enable '" + id + "' 2>/dev/null");
      }
      run("rm -f /data/adb/modules/" + id + "/disable /data/adb/modules_update/" + id
          + "/disable 2>/dev/null; echo ok");
      invalidate();
    } catch (Throwable ignored) {
    }
  }

  /** 禁用模块：CLI + disable 标记文件双保险（Magisk/KSU/APatch 均识别 disable 标记）。 */
  public static void disableModule(String id) {
    if (!validId(id)) return;
    try {
      String m = manager();
      if ("KernelSU".equals(m)) {
        String k = ksudBin();
        if (!k.isEmpty()) run("'" + k + "' module disable '" + id + "' 2>/dev/null");
      } else if ("APatch".equals(m)) {
        String a = apdBin();
        if (!a.isEmpty()) run("'" + a + "' module disable '" + id + "' 2>/dev/null");
      }
      run("touch /data/adb/modules/" + id + "/disable 2>/dev/null; echo ok");
      invalidate();
    } catch (Throwable ignored) {
    }
  }

  /** 卸载模块：按管理器 CLI 优先，目录删除 + remove 标记兜底。 */
  public static void uninstallModule(String id) {
    if (!validId(id)) return;
    try {
      String m = manager();
      if ("KernelSU".equals(m)) {
        String k = ksudBin();
        if (!k.isEmpty()) run("'" + k + "' module uninstall '" + id + "' 2>/dev/null");
      } else if ("APatch".equals(m)) {
        String a = apdBin();
        if (!a.isEmpty()) run("'" + a + "' module uninstall '" + id + "' 2>/dev/null");
      } else if ("Magisk".equals(m)) {
        // Magisk 无按 ID 卸载 CLI：remove 标记在下次开机清理，rm -rf 立即生效。
        run("touch /data/adb/modules/" + id + "/remove 2>/dev/null");
      }
      run("rm -rf /data/adb/modules/" + id + " /data/adb/modules_update/" + id + " 2>/dev/null");
      invalidate();
    } catch (Throwable ignored) {
    }
  }

  /** 生成各管理器的模块安装命令（安装结果由调用方校验 module.prop）。 */
  public static String installCommand(String mgr, String zipPath) {
    if (zipPath == null) return "";
    if ("Magisk".equals(mgr)) {
      String b = magiskBin();
      if (b.isEmpty()) b = "magisk";
      return "'" + b + "' --install-module '" + zipPath + "' 2>&1";
    }
    if ("APatch".equals(mgr)) {
      String b = apdBin();
      if (b.isEmpty()) b = "/data/adb/apd";
      return "'" + b + "' module install '" + zipPath + "' 2>&1";
    }
    String k = ksudBin();
    if (k.isEmpty()) k = "/data/adb/ksud";
    return "'" + k + "' module install '" + zipPath + "' 2>&1";
  }

  /** 各 root 管理器 App 的 allowlist 文件候选（KSU / KSU Next / SukiSU / APatch）。 */
  public static String allowlistGlobs() {
    return "/data/adb/ksu/.allowlist /data/adb/ksu-next/.allowlist /data/adb/sukisu/.allowlist"
        + " /data/adb/ap/.allowlist /data/adb/apatch/.allowlist";
  }

  /** 各 root 管理器目录（UI/日志展示用）。 */
  public static String[] frameworkDirs() {
    return new String[] {
      "/data/adb/ksu", "/data/adb/ksu-next", "/data/adb/sukisu", "/data/adb/ap",
      "/data/adb/apatch", "/data/adb/magisk"
    };
  }

  /** 用于黑匣子/哨兵取证：不同 Root 方案的 su 日志来源。 */
  public static String sulogGlob() {
    return "/data/adb/ksu/log/sulog-*.log /data/adb/ksu/log/sulog"
        + " /data/adb/ksu-next/log/sulog-*.log /data/adb/sukisu/log/sulog-*.log"
        + " /data/adb/ap/log/*.log /data/adb/apatch/log/*.log"
        + " /data/adb/magisk/*.log /data/magisk/*.log";
  }
}
