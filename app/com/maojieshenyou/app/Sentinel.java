package com.maojieshenyou.app;

import android.content.Context;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.OutputStreamWriter;

/** 神游安全 · Sentinel。 */
public final class Sentinel {
  private static final int KILL_COOLDOWN = 600;
  private static final String SCRIPT_NAME = "sentinel.sh";
  private static final int SHELL_INTERVAL = 4;
  private static final String SH_PATH = "/data/local/tmp/mk_sentinel.sh";
  private static final String SH_PID = "/data/local/tmp/mk_sentinel.pid";
  private static final int STALE_SEC = 150;
  private static final String STATUS_CMD =
      "for d in /proc/[0-9]*; do p=${d#/proc/}; case \"$(cat $d/cmdline 2>/dev/null)\" in"
          + " *mk_sent\"\"inel.sh*) echo \"$p\"; break ;; esac; done";
  private static final String TAG = "LKKiller";
  private static volatile boolean checking = false;
  private static volatile boolean deploying = false;
  private static volatile long lastCheck = 0;
  private static volatile boolean running = false;

  private Sentinel() {}

  public static String buildShellScript() {
    return "#!/system/bin/sh\n"
               + "# 神游安全 · shell 级守护哨兵 v2\n"
               + "# 由 Shizuku/Root 通道拉起，运行在应用 uid 之外：\n"
               + "# ROM 清理应用全部进程时扫不到它，且它有 shell 权限能直接把应用叫回来。\n"
               + "PIDF=/data/local/tmp/mk_sentinel.pid\n"
               + "LOG=/data/local/tmp/mk_sentinel.log\n"
               + "PKG=com.maojieshenyou.app\n"
               + "OUR=com.maojieshenyou.app/com.maojieshenyou.app.LockKillerService\n"
               + "RCV=com.maojieshenyou.app/.KeepAliveReceiver\n"
               + "LOCK=/data/local/tmp/mk_sentinel.lock\n"
               + "# 原子去重：主进程和 :guard 进程可能同时来拉起，用 mkdir 抢锁\n"
               + "if ! mkdir \"$LOCK\" 2>/dev/null; then\n"
               + "  oldp=$(cat \"$LOCK/pid\" 2>/dev/null)\n"
               + "  # 必须确认锁的主人是哨兵本人：pid 会被系统复用，\n"
               + "  # 光看 /proc/$oldp 存在会把别人当成哨兵，导致新哨兵一启动就自杀。\n"
               + "  if [ -n \"$oldp\" ] && [ -d \"/proc/$oldp\" ] && \\\n"
               + "     cat /proc/$oldp/cmdline 2>/dev/null | grep -q mk_sentinel; then\n"
               + "    exit 0\n"
               + "  fi\n"
               + "  rm -rf \"$LOCK\" 2>/dev/null\n"
               + "  mkdir \"$LOCK\" 2>/dev/null || exit 0\n"
               + "fi\n"
               + "echo $$ > \"$LOCK/pid\"\n"
               + "trap 'rm -rf \"$LOCK\"' EXIT INT TERM\n"
               + "echo $$ > \"$PIDF\"\n"
               + "log() { echo \"$(date '+%m-%d %H:%M:%S') $*\" >> \"$LOG\"; }\n"
               + "log \"sentinel(shell) start pid=$$ uid=$(id -u)\"\n"
               + "tick=0\n"
               + "ptick=0\n"
               + "lasta11ywrite=0\n"
               + "while true; do\n"
               + "  echo $$ > \"$PIDF\"\n"
               + "  # 总开关休眠标记：看到就退，绝不复活任何东西\n"
               + "  if [ -f /data/local/tmp/mk_master_off ]; then log \"总开关休眠，哨兵退出\"; rm -rf"
               + " \"$LOCK\"; exit 0; fi\n"
               + "  # 注意：这里曾经有个\"锁主人不是我就退出\"的自去重逻辑，\n"
               + "  # 但重部署时锁会被删掉重建，导致正常运行中的哨兵误判自己是多余的而自杀。已移除。\n"
               + "  # 需要一直保持的无障碍组件 = 我们自己的 + 用户指定保活的应用\n"
               + "  want=\"$OUR\"\n"
               + "  KEEPF=/data/local/tmp/mk_a11y_keep\n"
               + "  if [ -f \"$KEEPF\" ]; then\n"
               + "    while read -r kc; do\n"
               + "      [ -n \"$kc\" ] && want=\"$want:$kc\"\n"
               + "    done < \"$KEEPF\"\n"
               + "  fi\n"
               + "  cur=$(settings get secure enabled_accessibility_services 2>/dev/null)\n"
               + "  case \"$cur\" in ''|'null'|'Null') cur=\"\" ;; esac\n"
               + "  add=\"\"\n"
               + "  oIFS=\"$IFS\"; IFS=':'\n"
               + "  for w in $want; do\n"
               + "    [ -z \"$w\" ] && continue\n"
               + "    # 补回太多次说明是它自己在关（或系统不让开），放弃它，别再白烧电\n"
               + "    gcnt=$(grep -c \"$w\" /data/local/tmp/mk_keepcount 2>/dev/null)\n"
               + "    [ -z \"$gcnt\" ] && gcnt=0\n"
               + "    if [ \"$gcnt\" -gt 10 ]; then continue; fi\n"
               + "    # 关键：按包名比较。小米安全中心会把组件名规范化成简称\n"
               + "    # (com.x/.Class)，写全名(com.x/com.x.Class)再比较就永远对不上，\n"
               + "    # 结果每 4 秒补一次、安全中心再规范一次，无限打架。\n"
               + "    pkg=\"${w%%/*}\"\n"
               + "    case \"$cur\" in\n"
               + "      *\"$pkg\"/*) : ;;\n"
               + "      *) if [ -z \"$add\" ]; then add=\"$w\"; else add=\"$add:$w\"; fi ;;\n"
               + "    esac\n"
               + "  done\n"
               + "  IFS=\"$oIFS\"\n"
               + "  if [ -n \"$add\" ]; then\n"
               + "    now3=$(date +%s)\n"
               + "    # 冷却 15 秒：够快能补回，又不会把系统写爆（实测 4 秒一写会造成卡顿）\n"
               + "    if [ $((now3 - lasta11ywrite)) -gt 15 ]; then\n"
               + "      if [ -z \"$cur\" ]; then new=\"$add\"; else new=\"$cur:$add\"; fi\n"
               + "      # 值通过文件传，命令行里不留组件名（躲开命令扫描类拦截）\n"
               + "      printf '%s' \"$new\" > /data/local/tmp/mk_a11y_new 2>/dev/null\n"
               + "      NV=$(cat /data/local/tmp/mk_a11y_new 2>/dev/null)\n"
               + "      settings put secure enabled_accessibility_services \"$NV\" 2>/dev/null\n"
               + "      settings put secure accessibility_enabled 1 2>/dev/null\n"
               + "      log \"无障碍保活：补回 [$add]\"\n"
               + "      lasta11ywrite=$now3\n"
               + "      # 同一组件被反复补回时，说明是它自己在关，不是我们没保活\n"
               + "      for a in $(printf '%s' \"$add\" | tr ':' ' '); do\n"
               + "        cnt=$(grep -c \"$a\" /data/local/tmp/mk_keepcount 2>/dev/null)\n"
               + "        [ -z \"$cnt\" ] && cnt=0\n"
               + "        echo \"$a\" >> /data/local/tmp/mk_keepcount\n"
               + "        if [ \"$cnt\" -gt 5 ]; then\n"
               + "          log \"$a 已补回 $cnt 次：该应用自己在关闭无障碍（不是保活失效）\"\n"
               + "        fi\n"
               + "      done\n"
               + "    fi\n"
               + "  fi\n"
               + "  # 2) 被卸载 -> 用本地备份装回来（这是被 root 级同类软件\"秒杀\"的那一刀）\n"
               + "  if ! pm list packages 2>/dev/null | grep -q 'com.maojieshenyou.app'; then\n"
               + "    if [ -f /data/local/tmp/mk_self.apk ]; then\n"
               + "      pm install -r /data/local/tmp/mk_self.apk >/dev/null 2>&1\n"
               + "      # 重装会清掉 Shizuku 授权，必须一并补回来，否则装回来也没通道\n"
               + "      pm grant com.maojieshenyou.app moe.shizuku.manager.permission.API_V23"
               + " 2>/dev/null\n"
               + "      # 重装后把关键授权一并补回来（否则装回来也是残废）\n"
               + "      pm grant com.maojieshenyou.app android.permission.POST_NOTIFICATIONS"
               + " 2>/dev/null\n"
               + "      appops set com.maojieshenyou.app SYSTEM_ALERT_WINDOW allow 2>/dev/null\n"
               + "      dumpsys deviceidle whitelist +com.maojieshenyou.app >/dev/null 2>&1\n"
               + "      cn=$(settings get secure enabled_accessibility_services 2>/dev/null)\n"
               + "      case \"$cn\" in\n"
               + "        *\"$OUR\"*) : ;;\n"
               + "        ''|'null'|'Null') settings put secure enabled_accessibility_services"
               + " \"$OUR\" 2>/dev/null ;;\n"
               + "        *) settings put secure enabled_accessibility_services \"$OUR:$cn\""
               + " 2>/dev/null ;;\n"
               + "      esac\n"
               + "      settings put secure accessibility_enabled 1 2>/dev/null\n"
               + "      log \"检测到被卸载，已用本地备份重新安装\"\n"
               + "    else\n"
               + "      log \"检测到被卸载，但本地没有备份 APK\"\n"
               + "    fi\n"
               + "  elif pm list packages -d 2>/dev/null | grep -q 'com.maojieshenyou.app'; then\n"
               + "    # 3) 被禁用 -> 启用\n"
               + "    pm enable com.maojieshenyou.app >/dev/null 2>&1\n"
               + "    log \"检测到被禁用，已重新启用\"\n"
               + "  fi\n"
               + "  # 3.5) suspend/hide recovery\n"
               + "  if [ $((ptick % 3)) -eq 0 ]; then\n"
               + "    pm unsuspend " + Platform.userArg() + " $PKG >/dev/null 2>&1\n"
               + "    pm unhide $PKG >/dev/null 2>&1\n"
               + "    if pm list packages -d 2>/dev/null | grep -q \"package:$PKG\"; then\n"
               + "      pm enable " + Platform.userArg() + " $PKG >/dev/null 2>&1\n"
               + "      log \"re-enabled(suspend/hide)\"\n"
               + "    fi\n"
               + "  fi\n"
               + "  # 4) 我们的进程全没了 -> 叫醒\n"
               + "  if ! pidof $PKG >/dev/null 2>&1; then\n"
               + "    am broadcast -a com.maojieshenyou.app.KEEPALIVE_ALARM -n $RCV >/dev/null 2>&1\n"
               + "    am start-foreground-service -n $PKG/.GuardService >/dev/null 2>&1\n"
               + "    log \"进程全部消失，已尝试拉起\"\n"
               + "  fi\n"
               + "  # 权限自愈兜底：即使 App 自己没在跑，也定期把关键授权补回来\n"
               + "  ptick=$((ptick+1))\n"
               + "  if [ $((ptick % 5)) -eq 0 ] && pm list packages 2>/dev/null | grep -q \"$PKG\";"
               + " then\n"
               + "    appops set $PKG SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1\n"
               + "    pm grant $PKG moe.shizuku.manager.permission.API_V23 >/dev/null 2>&1\n"
               + "    pm grant $PKG android.permission.POST_NOTIFICATIONS >/dev/null 2>&1\n"
               + "    if [ $((ptick % 150)) -eq 0 ]; then\n"
               + "      dumpsys deviceidle whitelist +$PKG >/dev/null 2>&1\n"
               + "    fi\n"
               + "  fi\n"
               + "  sz=$(stat -c %s \"$LOG\" 2>/dev/null)\n"
               + "  [ -n \"$sz\" ] && [ \"$sz\" -gt 65536 ] && : > \"$LOG\"\n"
               + "  sleep 4\n"
               + "done\n";
  }

  private static String buildUidScript(String str) {
    return "#!/system/bin/sh\n# 神游安全 · uid 级哨兵（兜底，双重 fork + setsid）\nDIR='"
        + str
        + "'\n"
        + "if [ \"$2\" != \"--daemon\" ]; then\n"
        + "  setsid /system/bin/sh \"$0\" \"$DIR\" --daemon </dev/null >/dev/null 2>&1 &\n"
        + "  exit 0\n"
        + "fi\n"
        + "LOCK=\"$DIR/sentinel.lock\"\n"
        + "if ! mkdir \"$LOCK\" 2>/dev/null; then\n"
        + "  oldp=$(cat \"$LOCK/pid\" 2>/dev/null)\n"
        + "  # 必须确认锁的主人是哨兵本人：pid 会被系统复用，\n"
        + "  # 光看 /proc/$oldp 存在会把别人当成哨兵，导致新哨兵一启动就自杀。\n"
        + "  if [ -n \"$oldp\" ] && [ -d \"/proc/$oldp\" ] && \\\n"
        + "     cat /proc/$oldp/cmdline 2>/dev/null | grep -q mk_sentinel; then\n"
        + "    exit 0\n"
        + "  fi\n"
        + "  rm -rf \"$LOCK\" 2>/dev/null\n"
        + "  mkdir \"$LOCK\" 2>/dev/null || exit 0\n"
        + "fi\n"
        + "echo $$ > \"$LOCK/pid\"\n"
        + "trap 'rm -rf \"$LOCK\"' EXIT INT TERM\n"
        + "HB=\"$DIR/a11y_hb\"\n"
        + "ALIVE=\"$DIR/sentinel_alive\"\n"
        + "PIDF=\"$DIR/sentinel.pid\"\n"
        + "LOG=\"$DIR/sentinel.log\"\n"
        + "ME=$$\n"
        + "echo $ME > \"$PIDF\"\n"
        + "log() { echo \"$(date '+%m-%d %H:%M:%S') $*\" >> \"$LOG\"; }\n"
        + "log \"sentinel(uid) start pid=$ME ppid=$PPID\"\n"
        + "lastkill=0\n"
        + "while true; do\n"
        + "  date +%s > \"$ALIVE\"\n"
        + "  now=$(date +%s)\n"
        + "  if [ -f \"$HB\" ]; then\n"
        + "    m=$(stat -c %Y \"$HB\" 2>/dev/null)\n"
        + "    [ -z \"$m\" ] && m=$now\n"
        + "    age=$((now - m))\n"
        + "    if [ \"$age\" -gt 150 ]; then\n"
        + "      if [ $((now - lastkill)) -gt 600 ]; then\n"
        + "        log \"无障碍心跳停摆 ${age}s，清理僵死进程\"\n"
        + "        for p in $(pidof com.maojieshenyou.app 2>/dev/null); do\n"
        + "          kill -9 \"$p\" 2>/dev/null\n"
        + "        done\n"
        + "        lastkill=$now\n"
        + "      fi\n"
        + "    fi\n"
        + "  fi\n"
        + "  sz=$(stat -c %s \"$LOG\" 2>/dev/null)\n"
        + "  [ -n \"$sz\" ] && [ \"$sz\" -gt 65536 ] && : > \"$LOG\"\n"
        + "  sleep 5\n"
        + "done\n";
  }

  private static File filesDir(Context context) {
    return context.getFilesDir();
  }

  public static boolean isRunning(Context context) {
    boolean z;
    final Context applicationContext = context.getApplicationContext();
    synchronized (Sentinel.class) {
      long jCurrentTimeMillis = System.currentTimeMillis();
      if (!checking && jCurrentTimeMillis - lastCheck > 20000) {
        lastCheck = jCurrentTimeMillis;
        checking = true;
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    try {
                      boolean unused = Sentinel.running = Sentinel.probe(applicationContext);
                    } catch (Throwable unused2) {
                    }
                    boolean unused3 = Sentinel.checking = false;
                  }
                });
      }
      z = running;
    }
    return z;
  }

  public static boolean isUidAlive(Context context) {
    try {
      long jLastModified = new File(filesDir(context), "sentinel_alive").lastModified();
      return jLastModified > 0 && System.currentTimeMillis() - jLastModified < 30000;
    } catch (Throwable unused) {
      return false;
    }
  }

  private static void killPid(int i) {
    try {
      new ProcessBuilder("/system/bin/kill", "-9", String.valueOf(i)).start();
    } catch (Throwable unused) {
    }
  }

  public static void killSentinel() {
    try {
      Shell.run(
          "for d in /proc/[0-9]*; do p=${d#/proc/}; case \"$(cat $d/cmdline 2>/dev/null)\" in"
              + " *mk_sent\"\"inel.sh*) kill -9 \"$p\" 2>/dev/null ;; esac; done; rm -rf"
              + " /data/local/tmp/mk_sentinel.lock /data/local/tmp/mk_sentinel.pid; echo ok");
    } catch (Throwable unused) {
    }
  }

  public static String oneLine(String str) {
    if (str == null) {
      return "null";
    }
    String strReplace = str.trim().replace("\n", " | ");
    if (strReplace.length() <= 200) {
      return strReplace;
    }
    return strReplace.substring(0, 200) + "…";
  }

  public static int pid(Context context) {
    int iShellPid = shellPid();
    if (iShellPid > 0 && pidAlive(iShellPid)) {
      return iShellPid;
    }
    if (context == null) {
      return -1;
    }
    return readUidPid(context);
  }

  private static boolean pidAlive(int i) {
    if (i <= 0) {
      return false;
    }
    try {
      return new File("/proc/" + i).exists();
    } catch (Throwable unused) {
      return false;
    }
  }

  public static boolean probe(Context context) {
    int iShellPid = shellPid();
    if (iShellPid <= 0 || !pidAlive(iShellPid)) {
      if (Shell.available() || context == null) {
        return false;
      }
      try {
        long jLastModified = new File(filesDir(context), "sentinel_alive").lastModified();
        return jLastModified > 0 && System.currentTimeMillis() - jLastModified < 30000;
      } catch (Throwable unused) {
        return false;
      }
    }
    try {
      long jMax =
          Math.max(
              new File(SH_PID).lastModified(),
              new File("/data/local/tmp/mk_sentinel.lock/pid").lastModified());
      if (jMax > 0 && System.currentTimeMillis() - jMax > KeepAlive.EXACT_INTERVAL) {
        Log.w(TAG, "哨兵疑似卡死（pid 文件 60 秒未更新），杀掉重来");
        killSentinel();
        return false;
      }
    } catch (Throwable unused2) {
    }
    return true;
  }

  private static String readFile(File file) {
    try {
      byte[] bArr = new byte[(int) file.length()];
      FileInputStream fileInputStream = new FileInputStream(file);
      int i = fileInputStream.read(bArr);
      fileInputStream.close();
      return i <= 0 ? "" : new String(bArr, 0, i, "UTF-8");
    } catch (Throwable unused) {
      return "";
    }
  }

  private static int readUidPid(Context context) {
    try {
      File file = new File(filesDir(context), "sentinel.pid");
      if (!file.exists()) {
        return -1;
      }
      BufferedReader bufferedReader = new BufferedReader(new FileReader(file));
      String line = bufferedReader.readLine();
      bufferedReader.close();
      if (line == null) {
        return -1;
      }
      return Integer.parseInt(line.trim());
    } catch (Throwable unused) {
      return -1;
    }
  }

  /** v4.18：旧版哨兵不再重部署（统一由 SentinelV3.redeploy 接管），只清理残留 */
  public static void redeploy(final Context context) {
    Log.i(TAG, "旧版 Sentinel.redeploy 已停用（统一由 SentinelV3 接管），仅执行清理");
    stop(context);
  }

  public static boolean scriptOutdated() {
    try {
      String strTrim = Shell.run("wc -c < /data/local/tmp/mk_sentinel.sh 2>/dev/null").trim();
      if (strTrim.isEmpty()) {
        return false;
      }
      int i = Integer.parseInt(strTrim.replaceAll("[^0-9].*$", ""));
      return i > 0 && i != buildShellScript().getBytes("UTF-8").length;
    } catch (Throwable unused) {
      return false;
    }
  }

  private static int shellPid() {
    try {
      if (!Shell.available()) {
        return -1;
      }
      String strTrim = Shell.run(STATUS_CMD).trim();
      if (strTrim.isEmpty()) {
        return -1;
      }
      String strTrim2 = strTrim.replaceAll("[^0-9].*$", "").trim();
      if (strTrim2.isEmpty()) {
        return -1;
      }
      return Integer.parseInt(strTrim2);
    } catch (Throwable unused) {
      return -1;
    }
  }

  /**
   * v4.18：旧 shell 级哨兵已停用（统一由 SentinelV3 接管）。 保留方法签名兼容历史调用点，但只做 legacy 清理，绝不再拉起旧哨兵； 旧进程/旧文件由
   * defense/LegacyCleanup 在 CounterBootstrap.init 里清理。
   */
  public static void start(final Context context) {
    Log.i(TAG, "旧版 Sentinel.start 已停用（统一由 SentinelV3 接管），仅执行清理");
    stop(context);
  }

  public static void startShellSentinel(final Context context) {
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  String strTrim = Shell.run(Sentinel.STATUS_CMD).trim();
                  boolean z = true;
                  if (!strTrim.isEmpty()) {
                    Log.i(Sentinel.TAG, "Sentinel(shell) 已在运行 pid=" + strTrim);
                    boolean unused = Sentinel.running = true;
                    return;
                  }
                  Log.i(Sentinel.TAG, "Sentinel(shell) 未在运行，分步部署");
                  File file = new File(context.getFilesDir(), "mk_sentinel.sh");
                  Sentinel.writeScript(file, Sentinel.buildShellScript());
                  String strRun =
                      Shell.run(
                          "cp -f '"
                              + file.getAbsolutePath()
                              + "' /data/local/tmp/mk_sentinel.sh 2>&1; chmod 700"
                              + " /data/local/tmp/mk_sentinel.sh 2>&1; wc -c <"
                              + " /data/local/tmp/mk_sentinel.sh 2>&1");
                  StringBuilder sb = new StringBuilder("① 写脚本+copy: ");
                  sb.append(Sentinel.oneLine(strRun));
                  Log.i(Sentinel.TAG, sb.toString());
                  try {
                    String strRun2 =
                        Shell.run(
                            "cp -f '"
                                + context.getApplicationInfo().sourceDir
                                + "' /data/local/tmp/mk_self.apk 2>&1; chmod 644"
                                + " /data/local/tmp/mk_self.apk 2>&1; ls -l"
                                + " /data/local/tmp/mk_self.apk 2>&1");
                    StringBuilder sb2 = new StringBuilder("③ 备份APK: ");
                    sb2.append(Sentinel.oneLine(strRun2));
                    Log.i(Sentinel.TAG, sb2.toString());
                  } catch (Throwable th) {
                    Log.w(Sentinel.TAG, "③ 备份APK失败: " + th);
                  }
                  String strRun3 =
                      Shell.run(
                          "setsid /system/bin/sh /data/local/tmp/mk_sentinel.sh </dev/null"
                              + " >/dev/null 2>&1 & sleep 2; for d in /proc/[0-9]*; do"
                              + " p=${d#/proc/}; case \"$(cat $d/cmdline 2>/dev/null)\" in"
                              + " *mk_sent\"\"inel.sh*) echo \"$p\"; break ;; esac; done 2>&1");
                  Log.i(Sentinel.TAG, "④ 拉起: pid=[" + strRun3.trim() + "]");
                  if (strRun3.trim().isEmpty()) {
                    z = false;
                  }
                  boolean unused2 = Sentinel.running = z;
                  if (Sentinel.running) {
                    return;
                  }
                  Log.w(Sentinel.TAG, "拉起后仍探测不到，下一轮巡检重试");
                } catch (Throwable th2) {
                  Log.w(Sentinel.TAG, "Sentinel(shell) 部署失败: " + th2);
                }
              }
            });
  }

  public static void startUidSentinel(Context context) {
    if (context == null) {
      return;
    }
    try {
      final File fileFilesDir = filesDir(context);
      final File file = new File(fileFilesDir, SCRIPT_NAME);
      String strBuildUidScript = buildUidScript(fileFilesDir.getAbsolutePath());
      int uidPid = readUidPid(context);
      boolean z = !strBuildUidScript.equals(readFile(file));
      if (!z && pidAlive(uidPid) && isUidAlive(context)) {
        Log.i(TAG, "Sentinel(uid) 已在运行 pid=" + uidPid);
        return;
      }
      if (z && pidAlive(uidPid)) {
        Log.i(TAG, "Sentinel(uid) 脚本已更新，先结束旧哨兵 pid=" + uidPid);
        killPid(uidPid);
        try {
          Thread.sleep(300L);
        } catch (Throwable unused) {
        }
      }
      writeScript(file, strBuildUidScript);
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  try {
                    ProcessBuilder processBuilder =
                        new ProcessBuilder(
                            "/system/bin/sh",
                            file.getAbsolutePath(),
                            fileFilesDir.getAbsolutePath());
                    processBuilder.directory(fileFilesDir);
                    processBuilder.redirectErrorStream(true);
                    processBuilder.redirectOutput(
                        ProcessBuilder.Redirect.appendTo(new File(fileFilesDir, "sentinel.out")));
                    Log.i(Sentinel.TAG, "Sentinel(uid) 已拉起: " + processBuilder.start());
                  } catch (Throwable th) {
                    Log.w(Sentinel.TAG, "Sentinel(uid) 启动失败: " + th);
                  }
                }
              });
    } catch (Throwable th) {
      Log.w(TAG, "Sentinel.startUidSentinel 异常: " + th);
    }
  }

  public static void stop(Context context) {
    try {
      if (Shell.available()) {
        Shell.run(
            "for d in /proc/[0-9]*; do p=${d#/proc/}; case \"$(cat $d/cmdline 2>/dev/null)\" in"
                + " *mk_sent\"\"inel.sh*) kill -9 \"$p\" 2>/dev/null ;; esac; done; rm -rf"
                + " /data/local/tmp/mk_sentinel.lock /data/local/tmp/mk_sentinel.pid"
                + " /data/local/tmp/mk_sentinel.sh; echo ok");
        Log.i(TAG, "Sentinel(shell) 已停止");
      }
      if (context != null) {
        int uidPid = readUidPid(context);
        if (pidAlive(uidPid)) {
          killPid(uidPid);
        }
      }
      running = false;
      lastCheck = 0L;
    } catch (Throwable th) {
      Log.w(TAG, "Sentinel.stop 异常: " + th);
    }
  }

  public static void writeScript(File file, String str) {
    OutputStreamWriter outputStreamWriter = null;
    try {
      try {
        OutputStreamWriter outputStreamWriter2 =
            new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
        try {
          outputStreamWriter2.write(str);
          outputStreamWriter2.flush();
          outputStreamWriter2.close();
        } catch (Throwable unused) {
          outputStreamWriter = outputStreamWriter2;
          if (outputStreamWriter != null) {
            outputStreamWriter.close();
          }
          file.setExecutable(true, false);
        }
      } catch (Throwable unused2) {
      }
    } catch (Throwable unused3) {
    }
    try {
      file.setExecutable(true, false);
    } catch (Throwable unused4) {
    }
  }
}
