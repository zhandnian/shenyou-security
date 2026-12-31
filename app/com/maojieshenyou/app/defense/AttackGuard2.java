package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Bg;

import android.content.Context;
import android.util.Log;
import com.maojieshenyou.app.LockKillerService;
import com.maojieshenyou.app.Shell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 攻击证据采集 + 立即反打（AttackGuard v2）。
 *
 * <p>和旧 AttackGuard 的区别： 旧版：只在用户点“反攻击”时扫一次 logcat，且直接调 Malware.neutralize（异步、慢）； 新版： 1) 周期轮询（由
 * CounterBootstrap.tick 驱动），发现证据只上报：logcat 可被任意 App 伪造， 不能据此自动反打；自动处置必须先有不可伪造来源或用户确认； 2) 证据统一走
 * EvidenceLog + Signal，可在 UI 展示“为什么打它”； 3) 顺带做“自己的无障碍是否被摘掉”的巡检，发现就交给 SelfHeal； 4)
 * 前置排除系统/自身（CounterStrike.isExempt）。
 *
 * <p>硬证据（来自 logcat）： - Force stopping <我们的包> - Killing <pid>:<我们的包> - pm disable ... <我们的包> /
 * disabled ... <我们的包>
 */
public final class AttackGuard2 {

  private static final String TAG = "LKKiller";
  private static final long THROTTLE = 15000L;

  private static volatile long lastTick = 0L;
  private static volatile boolean running = false;

  /** 每条证据独立去重（原单全局 lastEvidence 在多攻击者交替时会互相覆盖/重复反打）。 */
  private static final java.util.Map<String, Long> EVIDENCE_AT =
      new java.util.concurrent.ConcurrentHashMap<>();
  private static volatile long lastHitAt = 0L;

  private AttackGuard2() {}

  /** 周期巡检入口（后台线程内跑，调用方不要在主线程等待） */
  public static void tick(final Context c) {
    if (c == null) {
      return;
    }
    long now = System.currentTimeMillis();
    long gap = (now - lastHitAt < 120000L) ? 5000L : THROTTLE;
    if (now - lastTick < gap || running) {
      return;
    }
    lastTick = now;
    running = true;
    Bg.run("lk-attackguard", 
            new Runnable() {
              public void run() {
                try {
                  scanLogcat(c);
                  checkA11y(c);
                } catch (Throwable t) {
                  Log.w(TAG, "AttackGuard2 异常: " + t);
                } finally {
                  running = false;
                }
              }
            });
  }

  // ===================== logcat 硬证据 =====================

  private static final java.util.regex.Pattern LOG_LINE =
      java.util.regex.Pattern.compile(
          "^\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+(\\d+)\\s+\\d+\\s+[VDIWEF]\\s+(.+?)\\s*:");

  /** v4.20：只信任 system_server(ActivityManager) 写的日志；伪造日志只记录不处置 */
  private static void scanLogcat(Context c) {
    if (!Shell.available()) {
      return;
    }
    String me = c.getPackageName();
    String spid = "";
    try {
      String p = Shell.run("pidof system_server 2>/dev/null");
      if (p != null && !p.trim().isEmpty()) {
        spid = p.trim().split("\\s+")[0];
      }
    } catch (Throwable ignored) {
    }
    String logs;
    try {
      logs =
          Shell.run(
              "logcat -d -t 600 -v threadtime 2>/dev/null | grep -E "
                  + "'Force stopping "
                  + me
                  + "|Killing [0-9]+:"
                  + me
                  + "|pm disable.*"
                  + me
                  + "|disabled.*"
                  + me
                  + "' | tail -10");
    } catch (Throwable t) {
      return;
    }
    if (logs == null || logs.trim().isEmpty()) {
      return;
    }
    List<String> verified = new ArrayList<String>();
    List<String> unverified = new ArrayList<String>();
    for (String line : logs.split("\n")) {
      if (line.trim().isEmpty()) {
        continue;
      }
      // 过滤本机自动化/ADB ShellService 记录到的“扫描命令行”自噪声
      if (line.contains("in ShellService") || line.contains("logcat -d")) {
        continue;
      }
      boolean ok = false;
      try {
        java.util.regex.Matcher m = LOG_LINE.matcher(line.trim());
        if (m.find()) {
          String loggerPid = m.group(1);
          String tag = m.group(2).trim();
          if (!spid.isEmpty() && loggerPid.equals(spid) && tag.startsWith("ActivityManager")) {
            ok = true;
          }
        }
      } catch (Throwable ignored) {
      }
      if (ok) {
        verified.add(line);
      } else {
        unverified.add(clip(line));
      }
    }
    if (verified.isEmpty()) {
      if (!unverified.isEmpty()) {
        EvidenceLog.signal(
            c, new Signal(Signal.Type.LOG_FORCE_STOP_US, null, clip(unverified.get(0))));
      }
      return;
    }
    List<String> pids = new ArrayList<String>();
    for (String line : verified) {
      int idx = line.indexOf("from process:");
      if (idx > 0) {
        String num =
            line.substring(idx + "from process:".length()).replaceAll("[^0-9].*$", "").trim();
        if (!num.isEmpty() && !pids.contains(num)) {
          pids.add(num);
        }
      }
    }
    if (pids.isEmpty()) {
      EvidenceLog.signal(c, new Signal(Signal.Type.LOG_FORCE_STOP_US, null, clip(verified.get(0))));
      try {
        if (LockKillerService.instance != null) {
          LockKillerService.instance.showStopGuardPanel(
              "检测到有人正在停止神游安全", "系统日志已核验：本应用被 force-stop/disable，但未取到调用者。", null);
        }
      } catch (Throwable ignored) {
      }
      return;
    }
    String ps = Shell.run("ps -A -o PID,NAME");
    if (ps == null) {
      return;
    }
    Set<String> attackers = new HashSet<String>();
    for (String pid : pids) {
      String pkg = pidToPackage(ps, pid);
      if (pkg != null && !pkg.isEmpty() && !CounterStrike.isExempt(c, pkg)) {
        attackers.add(pkg);
      }
    }
    for (String pkg : attackers) {
      String evKey = pkg + "|" + (verified.isEmpty() ? "" : verified.get(0));
      long nowMs = System.currentTimeMillis();
      Long prevAt = EVIDENCE_AT.get(evKey);
      if (prevAt != null && nowMs - prevAt < 600000L) {
        continue;
      }
      if (EVIDENCE_AT.size() > 100) EVIDENCE_AT.clear();
      EVIDENCE_AT.put(evKey, nowMs);
      Log.i(TAG, "verified ActivityManager evidence -> counter: " + pkg);
      EvidenceLog.signal(
          c,
          new Signal(
              Signal.Type.LOG_FORCE_STOP_US, pkg, "ActivityManager 日志核验通过(logger=system_server)"));
      lastHitAt = System.currentTimeMillis();
      CounterStrike.escalate(c, pkg, "核验过的 ActivityManager 日志：其对 神游 执行 force-stop/disable");
      try {
        if (LockKillerService.instance != null) {
          LockKillerService.instance.showStopGuardPanel(
              "检测到有人正在停止神游安全", "已核验攻击者：" + pkg + "\n正在自动反击（撤权/强停）。", pkg);
        }
      } catch (Throwable ignored) {
      }
    }
  }

  private static String pidToPackage(String ps, String pid) {
    for (String line : ps.split("\n")) {
      String t = line.trim();
      if (t.startsWith(pid + " ") || t.startsWith(pid + "\t")) {
        String[] parts = t.split("\\s+");
        if (parts.length >= 2) {
          String name = parts[1];
          int c = name.indexOf(':');
          if (c > 0) {
            name = name.substring(0, c);
          }
          return CounterStrike.validPkg(name) ? name : null;
        }
      }
    }
    return null;
  }

  private static String clip(String s) {
    if (s == null) {
      return "";
    }
    s = s.trim();
    return s.length() > 180 ? s.substring(0, 180) : s;
  }

  // ===================== 自己的无障碍被摘 =====================

  private static void checkA11y(Context c) {
    try {
      String comp = A11yList.canonical(c);
      // v4.18：两种写法都认，避免规范写法被误判成“我们的无障碍被摘”
      String enabled = A11yList.read(c);
      boolean ours = A11yList.containsOurs(c, enabled);
      if (!ours && !SelfFlag.recentRepair(c)) {
        EvidenceLog.signal(
            c,
            new Signal(
                Signal.Type.A11Y_DISABLED_US, null, "enabled_accessibility_services 已不含 " + comp));
        SelfHeal.heal(c);
      }
    } catch (Throwable ignored) {
    }
  }
}
