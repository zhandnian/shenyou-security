package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Platform;
import android.content.Context;
import android.util.Log;
import com.maojieshenyou.app.Master;
import com.maojieshenyou.app.Shell;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.security.MessageDigest;

/**
 * 反打哨兵 v4 —— 在应用 uid 之外（root）常驻的“复活 + 反打 + 防格机 + 脚本自保”脚本。
 *
 * <p>v3 → v4 新增： 1) 脚本自校验：每轮启动时校验 sha256，被改/被删就从 master 副本恢复（外部还有一份）； 2)
 * 外部恢复副本：/data/local/tmp/.lk3_<随机 token>/ 存脚本 + APK 备份， 应用数据被“格机/pm clear”清空后，哨兵仍能重装 APK 并重新拉起； 3)
 * 防格机：logcat 扫 MASTER_CLEAR/pm clear/rm -rf /data/mkfs/dd of=/dev/block/reboot recovery → 杀执行进程 +
 * 通知 + 记日志；canary 文件丢失 = 我们被清数据过； 4) 恶意 sh 清理：每 45 秒扫 /data/local/tmp、/sdcard/Download、/data/adb
 * 下最近 3 天的 .sh， 命中格机/锁机特征 → 杀执行进程 + 隔离到 $BASE/quarantine； 5) 总开关仍读应用私有 prefs（不再使用公共目录自毁标记）。
 *
 * <p>无 root/Shizuku 时降级到旧 Sentinel（uid 级）。
 */
public final class SentinelV3 {

  private static final String TAG = "LKKiller";
  private static final String DIR = "sentinel";
  private static final String MASTER = "master.sh";
  private static final String A = "a.sh";
  private static final String B = "b.sh";
  private static final String LOG = "counter.log";
  private static final String SELF_APK = "sentinel_self.apk";
  private static final String EXT_ROOT = "/data/local/tmp/.lk3_";

  /** ensure() 全局节流，避免 Shell 命令偶发超时时重复部署造成实例堆积 */
  private static volatile long lastEnsureAt = 0L;

  private static volatile long lastBackupAt = 0L;

  private SentinelV3() {}

  // ===================== 对外 =====================

  public static String dirPath(Context c) {
    return c.getFilesDir().getAbsolutePath() + "/" + DIR;
  }

  private static String selfApkPath(Context c) {
    return c.getFilesDir().getAbsolutePath() + "/" + SELF_APK;
  }

  private static String token(Context c) {
    try {
      android.content.SharedPreferences sp =
          c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE);
      String t = sp.getString("sentinel_token", null);
      if (t == null || t.length() < 6) {
        t = Long.toHexString(System.currentTimeMillis() ^ (new java.util.Random().nextLong()));
        if (t.length() > 10) {
          t = t.substring(t.length() - 10);
        }
        sp.edit().putString("sentinel_token", t).apply();
      }
      return t;
    } catch (Throwable t) {
      return "lk3def";
    }
  }

  public static String extPath(Context c) {
    return EXT_ROOT + token(c);
  }

  public static void ensure(Context c) {
    if (c == null) {
      return;
    }
    if (!Master.isOn(c)) {
      return;
    }
    // v5.52：即使当前是 a11y 模式，也先刷新 app-private 备份，避免重装时用旧 APK。
    try {
      prepareBackup(c);
    } catch (Throwable ignored) {
    }
    try {
      if ("a11y".equals(com.maojieshenyou.app.OnboardActivity.mode(c))) {
        return; // 纯无障碍模式：不部署 root 哨兵
      }
    } catch (Throwable ignored) {
    }
    long now = System.currentTimeMillis();
    if (now - lastEnsureAt < 30000L) {
      return;
    }
    lastEnsureAt = now;
    try {
      if (!Shell.available()) {
        // 审计 P1：不再退回旧 uid 哨兵（避免无 shell 设备双哨兵/双份处置）。
        // 无 shell 时由 A11yKeep/PermGuard/MainKeepService+KeepAlive 闹钟负责保活自愈。
        // v4.18：日志按 ≥6h 限流（prefs lk_defense/last_no_shell_log），避免每 tick 刷证据。
        throttleNoShellLog(c, now);
        return;
      }
      // v5.49：boot_completed 之前不部署/不抢写，避免和系统启动阶段互相拖死。
      try {
        String boot = Shell.run("getprop sys.boot_completed").trim();
        if (!"1".equals(boot)) {
          Log.i(TAG, "boot not completed, defer sentinel");
          return;
        }
      } catch (Throwable ignored) {
      }
      // v5.52：每次 ensure 都刷新外部 self.apk + prefs 备份，避免哨兵用旧 APK 重装。
      refreshBackup(c);
      if (!isRunning(c)) {
        deploy(c);
        spawn(c);
      }
    } catch (Throwable t) {
      Log.w(TAG, "SentinelV3.ensure 失败: " + t);
    }
  }

  /** 无 shell 证据日志 ≥6 小时限流（v4.18） */
  private static void throttleNoShellLog(Context c, long now) {
    try {
      android.content.SharedPreferences sp =
          c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE);
      long last = sp.getLong("last_no_shell_log", 0L);
      if (last > 0L && now - last < 6L * 3600L * 1000L) {
        return;
      }
      sp.edit().putLong("last_no_shell_log", now).apply();
      Log.i(TAG, "无 shell 通道：反打哨兵不启动（6h 限流日志）");
      EvidenceLog.action(
          c,
          c.getPackageName(),
          CounterStrike.L0,
          "无 shell 通道：反打哨兵不启动（保留无障碍/保活自愈）",
          "no-shell",
          true);
    } catch (Throwable ignored) {
    }
  }

  /**
   * 启动时按脚本内容 sha256 判断磁盘上的 V3 脚本是否旧版本，是就重部署。 覆盖安装后旧脚本进程仍在跑（isRunning=true），ensure() 不会重部署，
   * 这里主动升级脚本，保证新逻辑（无障碍归一化等）生效。
   */
  public static void redeployIfOutdated(Context c) {
    if (c == null || !Shell.available()) {
      return;
    }
    try {
      String want = sha256(buildScript(c));
      String have = readSmall(new File(dirPath(c), MASTER + ".sha256"));
      if (want != null && want.length() > 0 && want.equals(have)) {
        return;
      }
      Log.i(TAG, "哨兵脚本版本变化，重新部署: have=" + have + " want=" + want);
      redeploy(c);
      EvidenceLog.action(
          c, c.getPackageName(), CounterStrike.L0, "反打哨兵脚本升级，已重新部署", "script-upgrade", true);
    } catch (Throwable t) {
      Log.w(TAG, "redeployIfOutdated 失败: " + t);
    }
  }

  private static String readSmall(File f) {
    try {
      if (f == null || !f.exists() || f.length() <= 0 || f.length() > 4096) {
        return "";
      }
      byte[] buf = new byte[(int) f.length()];
      FileInputStream in = new FileInputStream(f);
      int n = in.read(buf);
      in.close();
      return n <= 0 ? "" : new String(buf, 0, n, "UTF-8").trim();
    } catch (Throwable t) {
      return "";
    }
  }

  /** 脚本被篡改/删除后重建（ScriptGuard 调用） */
  public static void redeploy(Context c) {
    try {
      lastEnsureAt = System.currentTimeMillis(); // 防止紧随其后的 ensure() 重复部署
      stop(c);
      deploy(c);
      spawn(c);
    } catch (Throwable t) {
      Log.w(TAG, "redeploy 失败: " + t);
    }
  }

  public static void stop(Context c) {
    if (c == null) {
      return;
    }
    try {
      if (Shell.available()) {
        Shell.run(
            "for d in "
                + dirPath(c)
                + " "
                + extPath(c)
                + "; do for f in a b; do "
                + "p=$(cat $d/sentinel.$f.pid 2>/dev/null); "
                // pid 会被系统复用：必须确认这个 pid 的 cmdline 确实是我们的脚本再 kill
                + "if [ -n \"$p\" ] && [ -d /proc/$p ] && "
                + "grep -q \"/\" /proc/$p/cmdline 2>/dev/null; then kill -9 $p 2>/dev/null; fi; "
                + "done; rm -f $d/*.pid; done; echo ok");
      }
    } catch (Throwable ignored) {
    }
  }

  public static boolean isRunning(Context c) {
    if (c == null || !Shell.available()) {
      return false;
    }
    try {
      String d = dirPath(c);
      String e = extPath(c);
      String out =
          Shell.run(
              "for base in "
                  + d
                  + " "
                  + e
                  + "; do for f in a b; do "
                  + "p=$(cat $base/sentinel.$f.pid 2>/dev/null); "
                  + "[ -n \"$p\" ] && [ -d /proc/$p ] && echo \"$f:$p\"; done; done");
      if (out != null && out.contains(":")) {
        return true;
      }
      // 兜底：pid 文件丢失/尚未写入时，用 ps 检查脚本进程是否还在
      String ps =
          Shell.run("ps -A -o ARGS 2>/dev/null | grep -F " + d + "/ | grep -v grep | head -3");
      return ps != null && ps.contains(d);
    } catch (Throwable t) {
      return false;
    }
  }

  public static String status(Context c) {
    if (c == null || !Shell.available()) {
      return "";
    }
    try {
      String r = Shell.run("tail -60 " + dirPath(c) + "/" + LOG + " 2>/dev/null");
      if (r == null || r.trim().isEmpty()) {
        r = Shell.run("tail -60 " + extPath(c) + "/" + LOG + " 2>/dev/null");
      }
      return r == null ? "" : r;
    } catch (Throwable t) {
      return "";
    }
  }

  // ===================== 部署 =====================

  private static void deploy(Context c) {
    try {
      File d = new File(c.getFilesDir(), DIR);
      if (!d.exists() && !d.mkdirs()) {
        Log.w(TAG, "哨兵目录创建失败: " + d);
      }
      prepareBackup(c);
      if (Shell.rootReady()) {
        // 只有 root 才能可靠解除 ScriptGuard 的 chattr +i；Shizuku 下必须跳过，否则写文件 EPERM
        Shell.run("chattr -i " + d.getAbsolutePath() + "/*.sh 2>/dev/null; echo ok");
      }
      String script = buildScript(c);
      write(new File(d, MASTER), script);
      write(new File(d, A), script);
      write(new File(d, B), script);
      String sum = sha256(script);
      write(new File(d, MASTER + ".sha256"), sum);
      if (!Shell.rootReady() && Shell.available()) {
        // Shizuku/无线ADB: shell 读不到 App 私有目录，改用 stdin 写外部副本
        try {
          String ext = extPath(c);
          Shell.run(
              "mkdir -p "
                  + ext
                  + " 2>/dev/null; cat > "
                  + ext
                  + "/"
                  + MASTER
                  + " && cp -f "
                  + ext
                  + "/"
                  + MASTER
                  + " "
                  + ext
                  + "/"
                  + A
                  + " && cp -f "
                  + ext
                  + "/"
                  + MASTER
                  + " "
                  + ext
                  + "/"
                  + B
                  + " && printf '%s' '"
                  + sum
                  + "' > "
                  + ext
                  + "/"
                  + MASTER
                  + ".sha256"
                  + " && chmod 700 "
                  + ext
                  + "/*.sh 2>/dev/null; echo ok",
              script);
        } catch (Throwable ignored) {
        }
      }
      if (Shell.available()) {
        String app = d.getAbsolutePath();
        String ext = extPath(c);
        // 应用私有目录权限 + 外部恢复副本（root 可读）
        Shell.run(
            "chmod 700 "
                + app
                + "/*.sh "
                + app
                + "/*.sha256 2>/dev/null; "
                + "mkdir -p "
                + ext
                + " 2>/dev/null; "
                + "cp -f "
                + app
                + "/"
                + MASTER
                + " "
                + ext
                + "/"
                + MASTER
                + " 2>/dev/null; "
                + "cp -f "
                + app
                + "/"
                + A
                + " "
                + ext
                + "/"
                + A
                + " 2>/dev/null; "
                + "cp -f "
                + app
                + "/"
                + B
                + " "
                + ext
                + "/"
                + B
                + " 2>/dev/null; "
                + "cp -f "
                + app
                + "/"
                + MASTER
                + ".sha256 "
                + ext
                + "/"
                + MASTER
                + ".sha256 2>/dev/null; "
                + "cp -f "
                + selfApkPath(c)
                + " "
                + ext
                + "/self.apk 2>/dev/null; "
                + "chmod 700 "
                + ext
                + "/*.sh 2>/dev/null; "
                + "chmod 600 "
                + ext
                + "/self.apk 2>/dev/null; echo ok");
      }
    } catch (Throwable t) {
      Log.w(TAG, "deploy 失败: " + t);
    }
  }

  private static void spawn(Context c) {
    // v5.49：ensure()/redeploy() 可能并发调 spawn，不加锁会互相 kill 后各起一组 a/b。
    synchronized (SentinelV3.class) {
      spawnLocked(c);
    }
  }

  private static void spawnLocked(Context c) {
    try {
      String app = dirPath(c);
      String ext = extPath(c);
      // 先清理同路径的旧实例，保证最多一组 a/b 在跑
      Shell.run(
          "for p in $(ps -A -o PID,ARGS 2>/dev/null | awk '$2==\"sh\" && ($3 ~ /\\/a\\.sh$/ || $3 ~"
              + " /\\/b\\.sh$/) {print $1}'); do kill -9 $p 2>/dev/null; done; echo cleaned");
      // 应用数据被清空时从外部副本启动
      String base = (Shell.rootReady() && new File(app, A).exists()) ? app : ext;
      if (!new File(base, A).exists() && new File(app, A).exists()) {
        base = app;
      }
      String cmd =
          "setsid /system/bin/sh "
              + base
              + "/"
              + A
              + " a </dev/null >/dev/null 2>&1 & "
              + "setsid /system/bin/sh "
              + base
              + "/"
              + B
              + " b </dev/null >/dev/null 2>&1 & "
              + "sleep 1; "
              + "for f in a b; do p=$(cat "
              + base
              + "/sentinel.$f.pid 2>/dev/null); "
              + "[ -n \"$p\" ] && [ -d /proc/$p ] && echo \"$f:$p\"; done";
      String out = Shell.run(cmd);
      Log.i(TAG, "SentinelV3 spawned: " + (out == null ? "" : out.trim()));
      EvidenceLog.action(
          c, c.getPackageName(), CounterStrike.L0, "反打哨兵启动", out == null ? "" : out.trim(), true);
    } catch (Throwable t) {
      Log.w(TAG, "spawn 失败: " + t);
    }
  }

  private static void prepareBackup(Context c) {
    try {
      File src = new File(c.getApplicationInfo().sourceDir);
      File dst = new File(c.getFilesDir(), SELF_APK);
      File stamp = new File(c.getFilesDir(), SELF_APK + ".stamp");
      String want = src.length() + "|" + src.lastModified();
      String have = readSmall(stamp);
      if (src.exists() && (!dst.exists() || dst.length() != src.length() || !want.equals(have))) {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
          out.write(buf, 0, n);
        }
        in.close();
        out.close();
        try { Writer w = new OutputStreamWriter(new FileOutputStream(stamp), "UTF-8"); w.write(want); w.close(); } catch (Throwable ignored) {}
        Log.i(TAG, "哨兵备份 APK: " + dst.length());
      }
    } catch (Throwable t) {
      Log.w(TAG, "准备备份 APK 失败: " + t);
    }
  }

  /**
   * v5.52：刷新外部恢复副本（self.apk + prefs/adbkey）。 旧版只在 deploy 时复制，脚本 hash 没变时 App 升级不会刷新， 被卸载后哨兵就会用旧 APK
   * 装回一个“没有 Root/Shizuku/配置”的壳。
   */
  public static void refreshBackup(Context c) {
    if (c == null) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - lastBackupAt < 60000L) {
      return;
    }
    lastBackupAt = now;
    try {
      prepareBackup(c);
      if (!Shell.available()) {
        return;
      }
      String ext = extPath(c);
      String pkg = c.getPackageName();
      String self = selfApkPath(c);
      String appData = Platform.appDataDir(c);
      String prefs = appData + "/shared_prefs";
      String files = appData + "/files";
      Shell.run(
          "mkdir -p "
              + ext
              + "/prefs 2>/dev/null; "
              + "mkdir -p "
              + ext
              + " 2>/dev/null; "
              + "if [ ! -f "
              + ext
              + "/self.apk ] || ! cmp -s "
              + self
              + " "
              + ext
              + "/self.apk 2>/dev/null; then cp -f "
              + self
              + " "
              + ext
              + "/self.apk 2>/dev/null; fi; "
              + "cp -f "
              + prefs
              + "/lk_prefs.xml "
              + ext
              + "/prefs/ 2>/dev/null; "
              + "cp -f "
              + prefs
              + "/lk_defense.xml "
              + ext
              + "/prefs/ 2>/dev/null; "
              + "cp -f "
              + files
              + "/adbkey.pk8 "
              + ext
              + "/prefs/ 2>/dev/null; "
              + "cp -f "
              + files
              + "/adbkey.pub "
              + ext
              + "/prefs/ 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
  }

  private static void write(File f, String content) throws Exception {
    Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
    w.write(content);
    w.flush();
    w.close();
  }

  private static String sha256(String s) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] d = md.digest(s.getBytes("UTF-8"));
      StringBuilder sb = new StringBuilder();
      for (byte b : d) {
        sb.append(String.format("%02x", b));
      }
      return sb.toString();
    } catch (Throwable t) {
      return "";
    }
  }

  // ===================== 脚本模板 =====================

  private static String buildScript(Context c) {
    String pkg = c.getPackageName();
    String base = c.getFilesDir().getAbsolutePath();
    String ext = extPath(c);
    String[] L = {
      "#!/system/bin/sh",
      "PKG=@@PKG@@",
      "OUR=@@PKG@@/.LockKillerService",
      "RCV=@@PKG@@/.KeepAliveReceiver",
      "APPBASE=@@BASE@@/sentinel",
      "EXTBASE=@@EXT@@",
      "SELF=@@BASE@@/sentinel_self.apk",
      "EXTSELF=$EXTBASE/self.apk",
      "PREF=@@BASE@@/../shared_prefs/lk_prefs.xml",
      "CANARY=@@BASE@@/../.lk_canary",
      "[ -f /data/adb/shenyou/platform.env ] && . /data/adb/shenyou/platform.env",
      "USER_ARG=\"--user ${USER_ID:-0}\"",
      "DATA=${APP_DATA:-/data/user/${USER_ID:-0}/$PKG}",
      "BASE=$APPBASE",
      "[ -w \"$BASE\" ] || BASE=$EXTBASE",
      "MASTER=$BASE/master.sh",
      "LOG=$BASE/counter.log",
      "COUNTDIR=$BASE/strikes",
      "INST=${1:-a}",
      "case \"$INST\" in a) OTHER=b ;; *) OTHER=a ;; esac",
      "PIDF=$BASE/sentinel.$INST.pid",
      "SIBPID=$BASE/sentinel.$OTHER.pid",
      "SIB=$BASE/$OTHER.sh",
      "mkdir -p \"$COUNTDIR\" 2>/dev/null",
      "log(){ echo \"$(date '+%m-%d %H:%M:%S') [$INST] $*\" >> \"$LOG\" 2>/dev/null; }",
      "",
      "if [ -f \"$PIDF\" ]; then",
      "  OLD=$(cat \"$PIDF\" 2>/dev/null)",
      "  if [ -n \"$OLD\" ] && [ \"$OLD\" != \"$$\" ] && [ -d \"/proc/$OLD\" ] && tr '\\0' ' ' <"
          + " \"/proc/$OLD/cmdline\" 2>/dev/null | grep -q \"$0\"; then",
      "    exit 0",
      "  fi",
      "fi",
      "echo $$ > \"$PIDF\"",
      "trap 'rm -f \"$PIDF\" 2>/dev/null' EXIT INT TERM",
      "log \"start pid=$$ uid=$(id -u) base=$BASE v5\"",
      "",
      "WANT=$(cat \"$BASE/master.sh.sha256\" 2>/dev/null)",
      "MY=$(sha256sum \"$0\" 2>/dev/null | awk '{print $1}')",
      "if [ -n \"$WANT\" ] && [ -n \"$MY\" ] && [ \"$MY\" != \"$WANT\" ]; then",
      "  cp -f \"$MASTER\" \"$0\" 2>/dev/null; chmod 700 \"$0\" 2>/dev/null",
      "  log \"script tampered -> restored\"",
      "fi",
      "",
      "boot_ready() {",
      "  i=0",
      "  while [ \"$(getprop sys.boot_completed 2>/dev/null)\" != \"1\" ]; do",
      "    i=$((i+1)); [ \"$i\" -ge 90 ] && return 1; sleep 2",
      "  done",
      "  # Android 15 的 /data/data 是 per-app tmpfs，不一定有 android 目录；不再等它。",
      "  sleep 5",
      "  return 0",
      "}",
      "if ! boot_ready; then log \"boot not ready, defer\"; exit 0; fi",
      "",
      "sys_stable() {",
      "  N=$(find /data/system/dropbox -maxdepth 1 -name 'system_server_crash@*' -mmin -10"
          + " 2>/dev/null | wc -l)",
      "  [ \"$N\" -ge 5 ] && return 1",
      "  UP=$(cut -d. -f1 /proc/uptime 2>/dev/null)",
      "  [ -n \"$UP\" ] && [ \"$UP\" -lt 60 ] && return 1",
      "  return 0",
      "}",
      "",
      "lastscan=0; lastwipe=0; lastsh=0",
      "fail=0",
      "while :; do",
      "  if [ -f \"$PREF\" ] && grep -q 'name=\"master_on\" value=\"false\"' \"$PREF\" 2>/dev/null;"
          + " then",
      "    log \"master off, exit\"; exit 0",
      "  fi",
      "  if [ -f /data/adb/.mk_master_off ]; then log \"master marker, exit\"; exit 0; fi",
      "",
      "  if [ -f \"$SIB\" ]; then",
      "    s=$(cat \"$SIBPID\" 2>/dev/null)",
      "    if [ -z \"$s\" ] || [ ! -d \"/proc/$s\" ]; then",
      "      setsid /system/bin/sh \"$SIB\" \"$OTHER\" </dev/null >/dev/null 2>&1 &",
      "      log \"sibling $OTHER restarted\"",
      "    fi",
      "  elif [ -f \"$EXTBASE/$OTHER.sh\" ]; then",
      "    cp -f \"$EXTBASE/$OTHER.sh\" \"$SIB\" 2>/dev/null; chmod 700 \"$SIB\" 2>/dev/null",
      "  fi",
      "",
      "  if [ \"$(getprop sys.boot_completed 2>/dev/null)\" != \"1\" ]; then sleep 5; continue; fi",
      "  if ! sys_stable; then log \"system unstable, backoff 120s\"; sleep 120; continue; fi",
      "",
      "  if [ -z \"$(pm path $PKG 2>/dev/null)\" ]; then",
      "    mkdir -p /data/adb/lk_guard 2>/dev/null",
      "    logcat -d -t 2000 -v threadtime 2>/dev/null | grep -F \"$PKG\" | tail"
          + " -120 >> /data/adb/lk_guard/tamper.log 2>/dev/null",
      "    logcat -d -t 2000 -v threadtime 2>/dev/null | grep -F \"$PKG\" | tail"
          + " -120 >> \"$EXTBASE/tamper.log\" 2>/dev/null",
      "    S=\"\"; # reinstall delegated to uninstall_watch",
      "    if [ -f \"$S\" ]; then",
      "      log \"package missing -> reinstall\"",
      "      pm install -r \"$S\" >/dev/null 2>&1",
      "      n=0",
      "      while [ -z \"$(pm path $PKG 2>/dev/null)\" ] && [ \"$n\" -lt 15 ]; do sleep 1;"
          + " n=$((n+1)); done",
      "      if [ -z \"$(pm path $PKG 2>/dev/null)\" ]; then fail=$((fail+1)); log \"reinstall"
          + " failed fail=$fail\"; else",
      "        fail=0; log \"reinstalled self\"",
      "        if [ -d \"$EXTBASE/prefs\" ]; then",
      "          mkdir -p \"$DATA/shared_prefs\" \"$DATA/files\" 2>/dev/null",
      "          cp -f \"$EXTBASE/prefs/lk_prefs.xml\""
          + " \"$DATA/shared_prefs/lk_prefs.xml\" 2>/dev/null",
      "          cp -f \"$EXTBASE/prefs/lk_defense.xml\""
          + " \"$DATA/shared_prefs/lk_defense.xml\" 2>/dev/null",
      "          cp -f \"$EXTBASE/prefs/adbkey.pk8\" \"$DATA/files/adbkey.pk8\""
          + " 2>/dev/null",
      "          cp -f \"$EXTBASE/prefs/adbkey.pub\" \"$DATA/files/adbkey.pub\""
          + " 2>/dev/null",
      "          UID_NEW=$(pm list packages -U 2>/dev/null | sed -n \"s/^package:$PKG"
          + " uid:\\([0-9]*\\).*/\\1/p\" | head -1)",
      "          [ -n \"$UID_NEW\" ] && chown -R \"$UID_NEW\":\"$UID_NEW\" \"$DATA\""
          + " 2>/dev/null",
      "          log \"prefs restored uid=$UID_NEW\"",
      "        fi",
      "        cp -f /data/adb/lk_guard/tamper.log \"$DATA/files/tamper.log\""
          + " 2>/dev/null",
      "        cp -f \"$EXTBASE/tamper.log\" \"$DATA/files/tamper.log\" 2>/dev/null",
      "        [ -n \"$UID_NEW\" ] && chown \"$UID_NEW\":\"$UID_NEW\""
          + " \"$DATA/files/tamper.log\" 2>/dev/null",
      "        pm grant \"$PKG\" moe.shizuku.manager.permission.API_V23 2>/dev/null",
      "        dpm set-active-admin \"$PKG/$PKG.AdminReceiver\" 2>/dev/null",
      "        appops set \"$PKG\" SYSTEM_ALERT_WINDOW allow 2>/dev/null",
      "        am start-foreground-service -n \"$PKG/.GuardService\" >/dev/null 2>&1 || am start-service -n \"$PKG/.GuardService\" >/dev/null 2>&1",
      "      fi",
      "      sleep 3",
      "    else",
      "      log \"package missing and no self.apk\"",
      "      fail=$((fail+1))",
      "    fi",
      "  else",
      "    fail=0",
      "  fi",
      "",
      "  # vP0：tamper.log 只作告警证据，绝不自动 root 禁用/强停",
      "  if [ -f /data/adb/lk_guard/tamper.log ]; then",
      "    TS=$(stat -c %Y /data/adb/lk_guard/tamper.log 2>/dev/null)",
      "    DONE=/data/adb/lk_guard/tamper.done",
      "    if [ -n \"$TS\" ] && [ \"$(cat $DONE 2>/dev/null)\" != \"$TS\" ]; then",
      "      echo \"$TS\" > \"$DONE\" 2>/dev/null",
      "      log \"TAMPER-ALERT: evidence only; no auto disable/force-stop\"",
      "      cmd notification post -S bigtext -t \"神游安全：发现卸载/篡改证据\" \"已记录，请在 App 内确认处置\" >/dev/null 2>&1",
      "    fi",
      "  fi",
      "",
      "  if pm list packages -d 2>/dev/null | grep -qx \"package:$PKG\"; then",
      "    pm enable \"$PKG\" >/dev/null 2>&1; log \"re-enabled self\"",
      "  fi",
      "",
      "  if [ -n \"$(pm path $PKG 2>/dev/null)\" ] && ! pidof \"$PKG\" >/dev/null 2>&1; then",
      "    am broadcast -a \"$PKG.KEEPALIVE_ALARM\" -n \"$RCV\" >/dev/null 2>&1",
      "    am start-foreground-service -n \"$PKG/.GuardService\" >/dev/null 2>&1 || am start-service -n \"$PKG/.GuardService\" >/dev/null 2>&1",
      "    am start-foreground-service -n \"$PKG/.MainKeepService\" >/dev/null 2>&1 || am start-service -n \"$PKG/.MainKeepService\" >/dev/null 2>&1",
      "    log \"process gone -> restart\"",
      "  fi",
      "",
      "  CUR=$(settings get secure enabled_accessibility_services 2>/dev/null)",
      "  case \"$CUR\" in ''|'null'|'Null') CUR=\"\" ;; esac",
      "  NEW=\"\"",
      "  oIFS=\"$IFS\"; IFS=':'",
      "  for e in $CUR; do",
      "    [ -z \"$e\" ] && continue",
      "    case \"$e\" in */*) : ;; *) continue ;; esac",
      "    p=${e%%/*}; cl=${e#*/}",
      "    case \"$cl\" in",
      "      .*) sc=\"$cl\" ;;",
      "      \"$p\".*) sc=\".${cl#$p.}\" ;;",
      "      *) sc=\"$cl\" ;;",
      "    esac",
      "    nv=\"$p/$sc\"",
      "    case \":$NEW:\" in *\":$nv:\"*) continue ;; esac",
      "    if [ -z \"$NEW\" ]; then NEW=\"$nv\"; else NEW=\"$NEW:$nv\"; fi",
      "  done",
      "  IFS=\"$oIFS\"",
      "  case \":$NEW:\" in",
      "    *\":$OUR:\"*) : ;;",
      "    *) if [ -z \"$NEW\" ]; then NEW=\"$OUR\"; else NEW=\"$NEW:$OUR\"; fi ;;",
      "  esac",
      "  if [ \"$NEW\" != \"$CUR\" ]; then",
      "    settings put secure enabled_accessibility_services \"$NEW\" 2>/dev/null",
      "    settings put secure accessibility_enabled 1 2>/dev/null",
      "    log \"a11y append/normalize\"",
      "  fi",
      "",
      "  if [ -d \"$DATA\" ] && [ -f \"$CANARY\" ]; then",
      "    mkdir -p /data/local/tmp/maopai_lite /data/adb/shenyou 2>/dev/null; touch /data/local/tmp/maopai_lite/.canary_armed /data/adb/shenyou/.canary_armed 2>/dev/null",
      "  fi",
      "  if [ -d \"$DATA\" ] && [ ! -f \"$CANARY\" ]; then",
      "    log \"canary lost -> restart app\"",
      "    am broadcast -a \"$PKG.KEEPALIVE_ALARM\" -n \"$RCV\" >/dev/null 2>&1",
      "  fi",
      "",
      "  if [ \"$(id -u)\" = \"0\" ]; then",
      "    for FP in $(ps -A -o PID,ARGS 2>/dev/null | grep -F \"force-stop $PKG\" | grep -v grep |"
          + " awk '{print $1}' | head -5); do",
      "      AUID=$(awk '/^Uid:/{print $2; exit}' \"/proc/$FP/status\" 2>/dev/null)",
      "      [ -n \"$AUID\" ] && [ \"$AUID\" -ge 10000 ] || continue",
      "      # v5.49：只记录，不再杀调用者。杀 force-stop 的父 shell 会误伤用户/ADB/自动化工具，",
      "      # 而且 force-stop 已经执行，杀调用者并不能阻止卸载；真正的攻击由 App 侧按包名反制。",
      "      log \"BLOCK-ATTEMPT: force-stop caller pid=$FP uid=$AUID (logged only)\"",
      "    done",
      "  fi",
      "",
      "  NOW=$(date +%s)",
      "  PMODE=$(grep -o 'name=\"response_mode\" value=\"[0-9]*\"' \"$PREF\" 2>/dev/null | grep -o '[0-9]*' | head -1)",
      "  [ -z \"$PMODE\" ] && PMODE=1",
      "  if [ $((NOW - lastscan)) -ge 5 ]; then",
      "    lastscan=$NOW",
      "    LOCK=$BASE/counter.lock",
      "    if mkdir \"$LOCK\" 2>/dev/null; then",
      "      SPID=$(pidof system_server 2>/dev/null | awk '{print $1}')",
      "      EV=$(logcat -d -t 300 -v threadtime 2>/dev/null | grep -E \"Force stopping"
          + " $PKG|Killing [0-9]+:$PKG|pm disable.*$PKG\" | awk -v sp=\"$SPID\" '$3==sp &&"
          + " $6==\"ActivityManager\"' | tail -3)",
      "      if [ -n \"$EV\" ]; then",
      "        for PID in $(echo \"$EV\" | sed -n 's/.*from process:\\([0-9][0-9]*\\).*/\\1/p' |"
          + " sort -u); do",
      "          PN=$(ps -A -o PID,NAME 2>/dev/null | awk -v p=\"$PID\" '$1==p {print $2; exit}')",
      "          [ -z \"$PN\" ] && continue",
      "          case \"$PN\" in",
      "           android|$PKG) continue ;;",
      "          esac",
      "          # 不再按 com.android./com.google.android./com.miui. 等包名前缀放行（可冒充）；用真实系统包列表 + gate_allow 白名单",
      "          if pm list packages -s 2>/dev/null | grep -qx \"package:$PN\"; then log \"system-skip-attacker $PN\"; continue; fi",
      "          if grep -qx \"$PN\" /data/local/tmp/maopai_lite/gate_allow.list 2>/dev/null; then log \"whitelist-skip-attacker $PN\"; continue; fi",
      "          AUID=$(awk '/^Uid:/{print $2; exit}' \"/proc/$PID/status\" 2>/dev/null)",
      "          [ -n \"$AUID\" ] && [ \"$AUID\" -ge 10000 ] || continue",
      "          log \"COUNTER attacker=$PN pid=$PID uid=$AUID\"",
      "          CA=$(settings get secure enabled_accessibility_services 2>/dev/null)",
      "          NN=\"\"; OLDIFS=$IFS; IFS=:",
      "          for COMP in $CA; do case \"$COMP\" in \"$PN\"/*) : ;; *) NN=\"$NN:$COMP\" ;; esac;"
          + " done",
      "          IFS=$OLDIFS; NN=${NN#:}",
      "          NN=$(echo \"$NN\" | sed \"s#$PKG/$PKG.LockKillerService#$PKG/.LockKillerService#g\")",
      "          NN=$(echo \"$NN\" | tr ':' '\\n' | awk '!seen[$0]++' | paste -sd: -)",
      "          settings put secure enabled_accessibility_services \"$NN\" 2>/dev/null",
      "          appops set \"$PN\" SYSTEM_ALERT_WINDOW deny 2>/dev/null",
      "          am force-stop \"$PN\" >/dev/null 2>&1",
      "          CF=$BASE/strikes/$PN",
      "          N=1; [ -f \"$CF\" ] && N=$(( $(cat \"$CF\" 2>/dev/null) + 1 ))",
      "          echo \"$N\" > \"$CF\" 2>/dev/null",
      "          if [ \"$N\" -ge 2 ] && ! pm list packages -s 2>/dev/null | grep -qx"
          + " \"package:$PN\"; then",
      "            pm disable-user " + com.maojieshenyou.app.Platform.userArg() + " \"$PN\" >/dev/null 2>&1; log \"disabled attacker $PN"
          + " strike=$N\"",
      "          fi",
      "          cmd notification post -S bigtext -t \"神游安全：已反制攻击\" \"已对核验过的攻击进程 $PN 执行反制\""
          + " >/dev/null 2>&1",
      "        done",
      "        cmd notification post -S bigtext -t \"神游安全：检测到攻击证据\" \"检测到攻击本应用的进程，已记录证据\""
          + " >/dev/null 2>&1",
      "      fi",
      "      rmdir \"$LOCK\" 2>/dev/null",
      "    else",
      "      lk=$(stat -c %Y \"$LOCK\" 2>/dev/null); nw=$(date +%s)",
      "      [ -n \"$lk\" ] && [ $((nw - lk)) -gt 15 ] && rmdir \"$LOCK\" 2>/dev/null",
      "    fi",
      "  fi",
      "",
      "  if [ $((NOW - lastwipe)) -ge 5 ]; then",
      "    lastwipe=$NOW",
      "    WE=$(logcat -d -t 300 2>/dev/null | grep -Ei \"MASTER_CLEAR|pm clear|rm -rf /|mkfs|mke2fs|make_f2fs|wipefs|blkdiscard|blockdev --setrw|dd if=/dev/zero|dd of=/dev/block|reboot recovery|wipe_data|fastboot erase|fastboot format\" | grep -v -e"
          + " \"ShellService\" -e \"LKKiller\" -e \"lkkiller\" -e \"lk-wipeguard\" -e \"grep -E\""
          + " -e \"head -c\" -e \"lk3_\" -e \"lockkiller\" | tail -3)",
      "    if [ -n \"$WE\" ]; then",
      "      log \"WIPE-ALERT: $(echo \"$WE\" | head -1)\"",
      "      cmd notification post -S bigtext -t \"神游安全：检测到格机行为\" \"已记录，请勿重启，打开 App 查看\" >/dev/null"
          + " 2>&1",
      "    fi",
      "  fi",
      "",
      "  if [ $((NOW - lastsh)) -ge 60 ]; then",
      "    lastsh=$NOW",
      "    for D in /data/local/tmp /sdcard/Download; do",
      "      [ -d \"$D\" ] || continue",
      "      find \"$D\" -maxdepth 3 -type f -name \"*.sh\" 2>/dev/null | head -60 | while read f;"
          + " do",
      "        case \"$f\" in"
          + " *\"/.lk3_\"*|*\"$BASE\"*|*\"$EXTBASE\"*|*\"/.dsh\"*|*\"/maopai_lite/\"*)"
          + " continue ;; esac",
      "        t=$(stat -c %Y \"$f\" 2>/dev/null); [ -z \"$t\" ] && continue",
      "        [ $((NOW - t)) -gt 259200 ] && continue",
      "        if head -c 32768 \"$f\" 2>/dev/null | grep -Eiq \"rm -rf /|rm -rf /data|rm -rf /sdcard|find / -delete|mkfs|mke2fs|make_f2fs|wipefs|blkdiscard|blockdev --setrw|dd if=/dev/zero|dd of=/dev/block|cat .*>/dev/block|master_clear|pm clear|wipe_data|reboot recovery|--wipe|fastboot erase|fastboot format\"; then",
      "          log \"MAL-SH: $f\"",
      "          for MP in $(ps -A -o PID,ARGS 2>/dev/null | grep -F \"$f\" | awk '{print $1}');"
          + " do",
      "            MUID=$(awk '/^Uid:/{print $2; exit}' \"/proc/$MP/status\" 2>/dev/null)",
      "            [ -n \"$MUID\" ] && [ \"$MUID\" -ge 10000 ] || continue",
      "            kill -9 \"$MP\" 2>/dev/null",
      "          done",
      "          mkdir -p \"$BASE/quarantine\" 2>/dev/null",
      "          mv -f \"$f\" \"$BASE/quarantine/$(date +%s)_$(basename \"$f\")\" 2>/dev/null",
      "          cmd notification post -S bigtext -t \"神游安全：已隔离可疑脚本\" \"$f\" >/dev/null 2>&1",
      "        fi",
      "      done",
      "    done",
      "  fi",
      "",
      "  SZ=$(stat -c %s \"$LOG\" 2>/dev/null)",
      "  [ -n \"$SZ\" ] && [ \"$SZ\" -gt 262144 ] && : > \"$LOG\"",
      "  if [ \"$fail\" -ge 3 ]; then log \"3 failures, backoff 300s\"; sleep 300; fail=0; else"
          + " sleep 5; fi",
      "done",
    };
    StringBuilder sb = new StringBuilder();
    for (String line : L) {
      sb.append(line.replace("@@PKG@@", pkg).replace("@@BASE@@", base).replace("@@EXT@@", ext))
          .append('\n');
    }
    return sb.toString();
  }
}
