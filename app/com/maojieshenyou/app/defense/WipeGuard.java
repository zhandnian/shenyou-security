package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Platform;
import com.maojieshenyou.app.Bg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.util.Log;
import com.maojieshenyou.app.Master;
import com.maojieshenyou.app.Shell;
import com.maojieshenyou.app.WipeCare;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 防格机（Anti-Wipe）。
 *
 * <p>“格机”的常见打法（都不需要在系统里弹窗，普通人根本看不见）： - root/ADB 脚本：`rm -rf /data`、`dd if=/dev/zero
 * of=/dev/block/...`、`mkfs`、 `pm clear <包>`、批量 `pm uninstall " + com.maojieshenyou.app.Platform.userArg() + "`； - recovery：`reboot
 * recovery` + `--wipe_data`； - 设备管理器/DeviceOwner：`wipeData()`； - 利用锁机脚本：把格机命令塞进 .sh，诱导用户点“修复”时用
 * root 执行。
 *
 * <p>现实约束：root 级攻击者要格机，系统层面拦不住。所以本模块的策略是 “早发现、打断正在执行的格机进程、保住自己的恢复能力、留证据、叫醒用户”： 1) logcat
 * 实时扫格机特征（MASTER_CLEAR / pm clear / rm -rf /data / mkfs / dd of=/dev/block / reboot recovery …）； 2)
 * 扫进程表，发现正在跑格机命令/脚本的进程 → 直接 kill -9； 3) 用 canary 文件判断“我们自己的数据是不是已经被清空”； 4) 一旦命中 → 全屏/高优先级通知 +
 * EvidenceLog + 通知 CounterStrike 反打执行者（能定位到包时）。
 *
 * <p>所有检测都在后台线程，节流 6 秒。
 */
public final class WipeGuard {

  private static final String TAG = "LKKiller";
  private static final String CHANNEL = "lk_defense";
  private static final long THROTTLE = 6000L;

  /** 我们自己的数据 canary；丢了说明被 pm clear / 格机过 */
  private static final String CANARY = ".lk_canary";
  /** 外部布防标记：证明上一轮曾经存在 canary；pm clear 后应用数据被清，但该标记仍在 */
  private static final String ARMED_1 = "/data/local/tmp/maopai_lite/.canary_armed";
  private static final String ARMED_2 = "/data/adb/shenyou/.canary_armed";

  /** logcat 里出现就算“格机行为”的特征（大小写不敏感） */
  private static final String[] WIPE_PATTERNS = {
    "MASTER_CLEAR",
    "master_clear",
    "FACTORY_RESET",
    "factory reset",
    "wipe_data",
    "--wipe",
    "pm clear",
    "rm -rf /",
    "rm -rf /data",
    "rm -rf /sdcard",
    "rm -rf /storage",
    "rm -rf /system",
    "rm -rf /vendor",
    "find / -delete",
    "find /data -delete",
    "mkfs.",
    "mkfs /",
    "mke2fs",
    "make_f2fs",
    "wipefs",
    "blkdiscard",
    "blockdev --setrw",
    "dd if=/dev/zero",
    "dd of=/dev/block",
    "reboot recovery",
    "recovery --wipe",
    "fastboot erase",
    "fastboot format",
    "format data"
  };

  /** 自测用：只匹配规则，不执行、不记录、不触发告警。 */
  public static boolean matchesForSelfTest(String text) {
    if (text == null) return false;
    String lo = text.toLowerCase();
    for (String p : WIPE_PATTERNS) {
      if (p != null && lo.contains(p.toLowerCase())) return true;
    }
    return false;
  }

  private static volatile long lastTick = 0L;
  private static volatile boolean running = false;

  /** 最近处理过的证据（同一批 logcat 证据不重复告警/重复 kill，防自触发与 pid 复用误杀） */
  private static final java.util.Map<String, Long> HANDLED = new java.util.HashMap<String, Long>();

  private static final long HANDLED_TTL = 10 * 60 * 1000L;

  private WipeGuard() {}

  /**
   * vP0：不再在进程启动时重写 canary。
   * 启动时先由 checkCanary() 判定“外部布防标记存在但 canary 丢失”才认定被清数据；
   * 否则 pm clear 杀进程后，下次启动第一件事就是重写 canary，永远看不到丢失。
   */
  public static void init(Context c) {
    // 仅保留接口；canary 的创建/布防统一交给 checkCanary()
  }

  /** 周期巡检（CounterBootstrap.tick 驱动） */
  public static void tick(final Context c) {
    if (c == null) {
      return;
    }
    appCtx = c.getApplicationContext();
    if (!Master.isOn(c)) {
      return;
    }
    // 用户主动开启的防格机维护窗口：仅暂停本看守的告警/处置，窗口到期自动恢复。
    try {
      if (WipeCare.active(c)) {
        return;
      }
    } catch (Throwable ignored) {
    }
    long now = System.currentTimeMillis();
    if (now - lastTick < THROTTLE || running) {
      return;
    }
    lastTick = now;
    running = true;
    final Context app = c.getApplicationContext();
    Bg.run("lk-wipeguard", 
            new Runnable() {
              public void run() {
                try {
                  if (!Shell.available()) {
                    return;
                  }
                  scanLogcat(app);
                  scanProcesses(app);
                  checkCanary(app);
                } catch (Throwable t) {
                  Log.w(TAG, "WipeGuard 异常: " + t);
                } finally {
                  running = false;
                }
              }
            });
  }

  // ===================== 1) logcat 格机特征 =====================

  private static void scanLogcat(Context c) {
    String out;
    try {
      // 不在 shell 命令行里拼 grep 危险关键字：否则 wipe_watch 会把本扫描命令当成格机命令杀掉。
      out = Shell.run("logcat -d -t 600 2>/dev/null");
    } catch (Throwable t) {
      return;
    }
    if (out == null || out.trim().isEmpty()) {
      return;
    }
    List<String> samples = new ArrayList<String>();
    for (String line : out.split("\n")) {
      if (line.trim().isEmpty() || isSelfNoise(line)) continue;
      String lo = line.toLowerCase();
      boolean hit = false;
      for (String p : WIPE_PATTERNS) {
        if (lo.contains(p.toLowerCase())) { hit = true; break; }
      }
      if (!hit) continue;
      samples.add(clip(line));
      if (samples.size() >= 4) break;
    }
    if (samples.isEmpty()) {
      return;
    }
    if (seenRecently("wipe:" + samples.get(0))) {
      return; // 同一批证据已处理过：不重复告警
    }
    String reason = "检测到格机行为: " + samples.get(0);
    EvidenceLog.action(c, null, CounterStrike.L2, reason, "wipe-alert", false);
    alert(c);
    // logcat 可被任意应用伪造，不能据此直接 root kill；
    // 真实“正在执行”的格机进程由 scanProcesses 用真实进程命令行判定、处置。
    scanProcesses(c);
  }

  /** 过滤掉“我们自己扫描命令被 logcat 记下来”造成的自触发噪声 */
  private static boolean isSelfNoise(String line) {
    // 只保留本模块固定 tag；不再用攻击者可写入的包名/工具名/关键词做“自噪声”过滤
    String l = line.toLowerCase();
    return l.contains("lk-wipeguard") || l.contains("lk-scriptguard") || l.contains("lkkiller")
        || l.contains("in shellservice") || l.contains("logcat -d");
  }

  /** 同一批证据 20 秒内只处理一次（防自触发死循环 + pid 复用误杀） */
  private static boolean seenRecently(String key) {
    long now = System.currentTimeMillis();
    synchronized (HANDLED) {
      java.util.Iterator<java.util.Map.Entry<String, Long>> it = HANDLED.entrySet().iterator();
      while (it.hasNext()) {
        if (now - it.next().getValue() > HANDLED_TTL) {
          it.remove();
        }
      }
      Long last = HANDLED.get(key);
      if (last != null && now - last < 20000L) {
        return true;
      }
      HANDLED.put(key, now);
      return false;
    }
  }

  /**
   * 只允许对“普通应用进程”动 kill -9： pid >= 100（保护 init/低 pid 系统守护）；/proc/<pid>/status 的 Uid >= 10000 （排除
   * root/system_server/各系统守护）；不是自己。 root shell 的 kill -9 没有权限边界，这里必须自己收敛目标。
   */
  private static volatile int selfUid = -1;

  private static volatile int dshUid = -1;

  private static boolean killablePid(int pid) {
    if (pid < 100 || pid == android.os.Process.myPid()) {
      return false;
    }
    try {
      String status = Shell.run("cat /proc/" + pid + "/status 2>/dev/null | grep -m1 ^Uid:");
      if (status == null) {
        return false;
      }
      String[] p = status.trim().split("\\s+");
      if (p.length < 2) {
        return false;
      }
      int uid = Integer.parseInt(p[1]);
      if (uid < 10000) {
        return false; // 系统/root：只告警不杀
      }
      // 排除自身与 AI shell 宿主 uid，避免把本机自动化/终端当成格机进程误杀
      initKnownUids();
      return uid != selfUid && uid != dshUid;
    } catch (Throwable t) {
      return false;
    }
  }

  private static void initKnownUids() {
    if (selfUid > 0) {
      return;
    }
    try {
      Context c = appCtx;
      if (c != null) {
        selfUid = c.getApplicationInfo().uid;
        try {
          dshUid = c.getPackageManager().getApplicationInfo("com.dsharnessmobile.shell", 0).uid;
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
  }

  private static volatile Context appCtx = null;

  private static String buildGrep() {
    StringBuilder sb = new StringBuilder();
    for (String p : WIPE_PATTERNS) {
      if (sb.length() > 0) {
        sb.append('|');
      }
      sb.append(p.replace("'", ""));
    }
    return sb.toString();
  }

  // ===================== 2) 进程表：正在跑的格机命令 =====================

  private static void scanProcesses(Context c) {
    String ps = "";
    try {
      ps = Shell.run("ps -A -o PID,ARGS 2>/dev/null");
      if (ps == null || ps.trim().isEmpty() || !ps.contains("PID")) {
        ps = Shell.run("ps -A -o PID,NAME 2>/dev/null");
      }
    } catch (Throwable t) {
      return;
    }
    if (ps == null) {
      return;
    }
    for (String line : ps.split("\n")) {
      String t = line.trim();
      if (t.isEmpty()) {
        continue;
      }
      String[] parts = t.split("\\s+", 2);
      if (parts.length < 2 || !parts[0].matches("[0-9]+")) {
        continue;
      }
      int pid = Integer.parseInt(parts[0]);
      String args = parts[1];
      if (pid == android.os.Process.myPid()) {
        continue;
      }
      String low = args.toLowerCase();
      if (!looksLikeWipeCommand(c, low)) {
        continue;
      }
      if (!killablePid(pid) || seenRecently("ps:" + pid + ":" + clip(args))) {
        continue;
      }
      Log.w(TAG, "干掉格机进程 pid=" + pid + " args=" + clip(args));
      try {
        Shell.run("kill -9 " + pid + " 2>/dev/null");
      } catch (Throwable ignored) {
      }
      EvidenceLog.action(
          c, null, CounterStrike.L2, "已终止格机进程: " + clip(args), "kill-uninstaller", true);
      alert(c);
      attributeAndCounter(c, pid, "正在执行格机命令");
    }
  }

  /** 判断命令行是否真的在擦除受保护目标；对 /data/local/tmp 与本 App 私有数据的普通清理放行。 */
  private static boolean looksLikeWipeCommand(Context c, String low) {
    if (low.contains("mkfs") || low.contains("mke2fs") || low.contains("make_f2fs")
        || low.contains("wipefs") || low.contains("blkdiscard")
        || low.contains("blockdev --setrw") || low.contains("master_clear")
        || low.contains("wipe_data") || low.contains("reboot recovery")
        || low.contains("recovery --wipe") || low.contains("fastboot erase")
        || low.contains("fastboot format") || low.contains("--wipe")
        || low.contains("dd if=/dev/zero") || low.contains("dd of=/dev/block")
        || low.contains("pm clear") || low.contains("cmd package clear")
        || low.contains("factory reset") || low.contains("format data")) {
      return true;
    }
    boolean wipeTool = low.contains("rm -rf /") || low.contains("rm -fr /")
        || low.contains("rm -r -f /") || low.contains("shred ")
        || (low.contains("find ") && (low.contains("-delete") || low.contains("-exec rm")))
        || low.contains("mv /data") || low.contains("mv /sdcard") || low.contains("mv /system")
        || low.contains("> /dev/block") || low.contains(">/dev/block")
        || low.contains("cp ") && low.contains("/dev/block")
        || low.contains("cat ") && low.contains(">/dev/block");
    if (!wipeTool) {
      return false;
    }
    // 绝对路径目标必须在受保护范围；允许 /data/local/tmp 与自身 App 数据清理
    for (String tok : low.split("\\s+")) {
      String a = tok.trim();
      if (a.startsWith("of=")) a = a.substring(3);
      while (a.startsWith("'") || a.startsWith("\"")) a = a.substring(1);
      while (a.endsWith("'") || a.endsWith("\"")) a = a.substring(0, a.length() - 1);
      if (!a.startsWith("/")) continue;
      if (a.equals("/") || a.startsWith("/data") || a.startsWith("/sdcard")
          || a.startsWith("/storage") || a.startsWith("/system") || a.startsWith("/vendor")
          || a.startsWith("/product") || a.startsWith("/dev/block")) {
        String selfPkg = c.getPackageName();
        if (a.startsWith("/data/local/tmp") || a.equals("/data/local/tmp")
            || a.startsWith(Platform.appDataDir(selfPkg)) || a.startsWith("/data/user/" + Platform.userId() + "/" + selfPkg)
            || a.startsWith("/data/user/0/" + selfPkg) || a.startsWith("/data/data/" + selfPkg)) {
          continue;
        }
        return true;
      }
    }
    // 相对删除/通配符：无法在这里可靠解析 cwd，保守交给 wipe_watch；不误杀普通 App 清理
    return low.contains("rm -rf *") || low.contains("rm -rf .") || low.contains("find . -delete");
  }

  // ===================== 3) 自身数据 canary =====================

  private static void checkCanary(Context c) {
    try {
      File f = new File(c.getFilesDir(), CANARY);
      boolean exists = f.exists() && f.length() > 0;
      boolean armed = false;
      try {
        String a = Shell.run("test -f " + ARMED_1 + " -o -f " + ARMED_2 + " && echo 1 || echo 0");
        armed = a != null && a.contains("1");
      } catch (Throwable ignored) {
      }
      if (!exists) {
        if (armed) {
          EvidenceLog.action(
              c, c.getPackageName(), CounterStrike.L1,
              "检测到本应用数据被清空（外部布防标记存在，canary 丢失）", "data-wiped", false);
          alert(c);
          try { SentinelV3.ensure(c); } catch (Throwable ignored) {}
        }
        writeCanary(c);
        armCanary();
        return;
      }
      if (!armed) {
        // 旧版本升级/首次运行：已有 canary，补上外部布防标记
        armCanary();
      }
    } catch (Throwable ignored) {
    }
  }

  private static void writeCanary(Context c) {
    try {
      File f = new File(c.getFilesDir(), CANARY);
      FileOutputStream out = new FileOutputStream(f, false);
      out.write(("alive:" + System.currentTimeMillis()).getBytes("UTF-8"));
      out.close();
    } catch (Throwable ignored) {
    }
  }

  private static void armCanary() {
    try {
      Shell.run("mkdir -p /data/local/tmp/maopai_lite /data/adb/shenyou 2>/dev/null; "
          + "touch " + ARMED_1 + " " + ARMED_2 + " 2>/dev/null; chmod 644 " + ARMED_1 + " " + ARMED_2 + " 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
  }

  // ===================== 工具 =====================

  private static List<Integer> extractPids(String text) {
    List<Integer> out = new ArrayList<Integer>();
    for (String line : text.split("\n")) {
      if (isSelfNoise(line)) {
        continue;
      }
      int i = line.indexOf("from process:");
      if (i < 0) {
        i = line.toLowerCase().indexOf(" pid=");
      }
      if (i < 0) {
        continue;
      }
      String tail = line.substring(i);
      String num = tail.replaceAll("[^0-9]", " ").trim();
      String first = num.isEmpty() ? "" : num.split("\\s+")[0];
      if (!first.isEmpty()) {
        try {
          int pid = Integer.parseInt(first);
          if (!out.contains(pid)) {
            out.add(pid);
          }
        } catch (Throwable ignored) {
        }
      }
    }
    return out;
  }

  private static void killPids(Context c, List<Integer> pids, String reason) {
    for (Integer pid : pids) {
      if (pid == null || !killablePid(pid.intValue())) {
        continue; // 只杀普通应用 uid；保护 init/系统守护/root 进程
      }
      try {
        Shell.run("kill -9 " + pid + " 2>/dev/null");
        EvidenceLog.action(
            c, null, CounterStrike.L2, reason + "（kill pid=" + pid + "）", "kill-uninstaller", true);
      } catch (Throwable ignored) {
      }
      attributeAndCounter(c, pid, reason);
    }
  }

  private static void attributeAndCounter(Context c, int pid, String reason) {
    try {
      String ps = Shell.run("ps -A -o PID,NAME 2>/dev/null");
      if (ps == null) {
        return;
      }
      String pkg = null;
      for (String line : ps.split("\n")) {
        String t = line.trim();
        if (t.startsWith(pid + " ") || t.startsWith(pid + "\t")) {
          String[] parts = t.split("\\s+");
          if (parts.length >= 2) {
            pkg = parts[1];
          }
          break;
        }
      }
      if (pkg == null
          || pkg.isEmpty()
          || pkg.equals(c.getPackageName())
          || CounterStrike.isExempt(c, pkg)) {
        return;
      }
      CounterStrike.escalate(c, pkg, reason + "（pid=" + pid + "）");
    } catch (Throwable ignored) {
    }
  }

  private static void alert(Context c) {
    try {
      NotificationManager nm =
          (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) {
        return;
      }
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        NotificationChannel ch =
            new NotificationChannel(CHANNEL, "攻击拦截", NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
      }
      Notification.Builder b;
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        b = new Notification.Builder(c, CHANNEL);
      } else {
        b = new Notification.Builder(c);
      }
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle("检测到格机/清数据行为")
          .setContentText("已尝试中断并记录证据，请勿重启，打开 App 查看详情")
          .setAutoCancel(true);
      nm.notify(0x5749, b.build()); // "WI"
    } catch (Throwable ignored) {
    }
  }

  private static String clip(String s) {
    if (s == null) {
      return "";
    }
    s = s.trim();
    return s.length() > 160 ? s.substring(0, 160) : s;
  }
}
