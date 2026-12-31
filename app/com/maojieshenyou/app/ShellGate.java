package com.maojieshenyou.app;

import android.content.Context;
import android.util.Base64;

/**
 * v11.3：新门禁——shell 级守护脚本（不再用 root 的 gate.sh）。 运行在
 * /data/local/tmp/maopai_lite/gate_shell.sh，责任只有"保命"： 无障碍被摘、自己被禁用/挂起、进程被杀、被强停/卸载 → 立刻补回。
 */
public final class ShellGate {
  private static final String BASE = "/data/local/tmp/maopai_lite";
  private static final String SCRIPT = BASE + "/gate_shell.sh";
  private static final String PID = BASE + "/gate_shell.pid";
  private static final String LOG = BASE + "/gate_shell.log";

  private ShellGate() {}

  /** 门禁恒定开启（不提供关闭开关） */
  public static boolean enabled(Context c) {
    return true;
  }

  public static boolean running() {
    try {
      String out =
          Shell.run(
              "ps -A -o PID,ARGS 2>/dev/null | grep gate_shell.sh | grep -v grep | awk '{print"
                  + " $1}'; cat "
                  + PID
                  + " 2>/dev/null");
      if (out == null || out.trim().isEmpty()) return false;
      for (String s : out.split("\n")) {
        s = s.trim();
        if (s.matches("[0-9]+") && Shell.run("[ -d /proc/" + s + " ] && echo y").contains("y"))
          return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** 门禁跟随当前引擎通道：Root/mjsu 用 Root 级，无线/Shizuku 用 Shell 级；不再使用旧的手选 gate_channel。 */
  private static String channel(Context c) {
    try {
      String p = PrivilegeEngineActivity.preferred(c);
      if ("root".equals(p) || "mjsu".equals(p)) return "root";
    } catch (Throwable ignored) {
    }
    return "shell";
  }

  private static volatile String cachedStatus = "检测中…";
  private static volatile long cachedAt = 0L;

  public static String statusFast() {
    if (System.currentTimeMillis() - cachedAt > 5000L) {
      cachedAt = System.currentTimeMillis();
      Bg.run(
              new Runnable() {
                public void run() {
                  cachedStatus = status();
                }
              });
    }
    return cachedStatus;
  }

  public static String status() {
    if (!Shell.available()) return "不可用（无 Root/Shizuku）";
    boolean r = running();
    String gm = "";
    try { gm = channel(Shell.appCtx()); } catch (Throwable ignored) {}
    String mode = "root".equals(gm)
        ? "Root(uid 0)"
        : (Shell.useShizuku() ? "Shell(Shizuku)" : "Shell(无线ADB)");
    return (r ? "运行中" : "已停止") + " · 级别 " + mode + " · 日志 " + LOG;
  }

    /** 确保门禁按当前引擎通道运行；未运行或通道变了就自动拉起。 */
public static void ensure(Context c) {
    if (c == null || !enabled(c)) return;
    if (!Shell.available()) return;
    try {
      if (c.getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall", false)) return;
    } catch (Throwable ignored) {
    }

    try {
      String desired = channel(c);
      if (running()) {
        String actual = "";
        try {
          actual = c.getSharedPreferences("lk_prefs", 0).getString("gate_run_mode", "");
        } catch (Throwable ignored) {
        }
        if (desired.equals(actual)) return; // 已按当前权限运行，避免每轮重写脚本
        stop(); // 权限通道变了：停止旧模式，按当前权限重启
      }
      writeAllow(c);
      writeWatcher(c);
      try { Shell.run("chattr -i " + SCRIPT + " 2>/dev/null"); } catch (Throwable ignored) {}
      writeScript();
      try {
        String h = Shell.run("sha256sum " + SCRIPT + " 2>/dev/null | cut -d' ' -f1").trim();
        if (h != null && h.length() == 64) {
          c.getSharedPreferences("lk_prefs", 0).edit().putString("gate_hash", h).apply();
        }
      } catch (Throwable ignored) {}
      if (!running()) start(c);
    } catch (Throwable ignored) {
    }
  }

    /** 写入门禁脚本并按当前引擎通道拉起（Shell.run 已严格按当前通道执行）。 */
public static synchronized void start(Context c) {
    try {
      String mode = channel(c);
      writeAllow(c);
      writeWatcher(c);
      try { Shell.run("chattr -i " + SCRIPT + " 2>/dev/null"); } catch (Throwable ignored) {}
      writeScript();
      String prep =
          "rm -f " + PID + "; chmod 755 " + BASE + "; touch " + LOG + "; chmod 644 " + LOG + "; ";
      Shell.run(
          prep
              + "setsid sh "
              + SCRIPT
              + " </dev/null >/dev/null 2>&1 & echo started");
      Shell.run(
          "sleep 1; ps -A -o PID,ARGS 2>/dev/null | grep gate_shell.sh | grep -v grep | awk '{print"
              + " $1}' | tail -1 > "
              + PID);
      try {
        c.getSharedPreferences("lk_prefs", 0).edit().putString("gate_run_mode", mode).apply();
      } catch (Throwable ignored) {
      }
      LockKillerService.addLog("门禁：已启动（" + ("root".equals(mode) ? "Root" : "Shell") + " 级）");
    } catch (Throwable ignored) {
    }
  }

  public static void stop() {
    try {
      Shell.run(
          "ps -A -o PID,ARGS 2>/dev/null | grep gate_shell.sh | grep -v grep | awk '{print $1}' |"
              + " xargs -r kill -9 2>/dev/null; rm -f "
              + PID);
      try {
        Context c = Shell.appCtx();
        if (c != null) c.getSharedPreferences("lk_prefs", 0).edit().remove("gate_run_mode").apply();
      } catch (Throwable ignored) {
      }
      LockKillerService.addLog("门禁(shell)：已停止");
    } catch (Throwable ignored) {
    }
  }

  /** 白名单变更/面板展开时立即同步到模块 gate_allow.list。 */
  public static void refreshAllow(Context c) {
    try { writeAllow(c); } catch (Throwable ignored) {}
  }

  /** 写入 shell 级门禁看门狗脚本（Shizuku/ADB 强停后快速自愈）。 */
  private static void writeWatcher(Context c) {
    writeAssetIfMissing(c, "shell_gate_watch.sh", BASE + "/shell_gate_watch.sh");
    writeAssetIfMissing(c, "disable_watch.sh", BASE + "/disable_watch.sh");
    writeAssetIfMissing(c, "process_watch.sh", BASE + "/process_watch.sh");
    writeAssetIfMissing(c, "wipe_watch.sh", BASE + "/wipe_watch.sh");
    writeAssetIfMissing(c, "storm_watch.sh", BASE + "/storm_watch.sh");
    try {
      if (RootShell.isAvailable()) {
        Shell.run(
            "chmod 755 "
                + BASE
                + "/disable_watch.sh 2>/dev/null; ps -A -o ARGS 2>/dev/null | grep -q"
                + " '[d]isable_watch.sh' || { setsid /system/bin/sh "
                + BASE
                + "/disable_watch.sh </dev/null >/dev/null 2>&1 & }; "
                + "ps -A -o ARGS 2>/dev/null | grep -q '[p]rocess_watch.sh' || { setsid /system/bin/sh "
                + BASE
                + "/process_watch.sh </dev/null >/dev/null 2>&1 & }; "
                + "ps -A -o ARGS 2>/dev/null | grep -q '[w]ipe_watch.sh' || { setsid /system/bin/sh "
                + BASE
                + "/wipe_watch.sh </dev/null >/dev/null 2>&1 & }; "
                + "ps -A -o ARGS 2>/dev/null | grep -q '[s]torm_watch.sh' || { setsid /system/bin/sh "
                + BASE
                + "/storm_watch.sh </dev/null >/dev/null 2>&1 & }");
      }
    } catch (Throwable ignored) {
    }
  }

  /** P0：已有模块/新版脚本时不覆盖；只补缺失。避免 App 旧 assets 把模块新版降级。 */
  private static void writeAssetIfMissing(Context c, String name, String dest) {
    try {
      String chk = Shell.run("[ -f " + dest + " ] && echo yes || echo no");
      if (chk != null && chk.contains("yes")) return;
    } catch (Throwable ignored) {}
    writeAsset(c, name, dest);
  }

  private static void writeAsset(Context c, String name, String dest) {
    try {
      java.io.InputStream in = c.getAssets().open(name);
      java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
      byte[] buf = new byte[4096];
      int n;
      while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
      in.close();
      String b64 = Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
      Shell.run(
          "mkdir -p " + BASE + "; echo '" + b64 + "' | base64 -d > " + dest
              + "; chmod 755 " + dest);
    } catch (Throwable ignored) {
    }
  }

  private static void writeAllow(Context c) {
    try {
      StringBuilder pre = new StringBuilder();
      pre.append(c.getPackageName());
      for (String e : Whitelist.ESSENTIALS) pre.append('|').append(e);
      for (String p : Whitelist.userWhitelist(c)) pre.append('|').append(p);
      int hash = pre.toString().hashCode();
      StringBuilder sb = new StringBuilder();
      sb.append(c.getPackageName()).append('\n');
      for (String e : Whitelist.ESSENTIALS) sb.append(e).append('\n');
      try {
        for (String e : CriticalApps.set(c)) if (e != null) sb.append(e).append('\n');
      } catch (Throwable ignored) {
      }
      for (String p : Whitelist.userWhitelist(c)) sb.append(p).append('\n');
      String b64 = Base64.encodeToString(sb.toString().getBytes(), Base64.NO_WRAP);
      String out =
          Shell.run(
              "mkdir -p "
                  + BASE
                  + "; echo '"
                  + b64
                  + "' | base64 -d > "
                  + BASE
                  + "/gate_allow.list.tmp; chmod 644 "
                  + BASE
                  + "/gate_allow.list.tmp; mv -f "
                  + BASE
                  + "/gate_allow.list.tmp "
                  + BASE
                  + "/gate_allow.list; echo ok");
      // 只有写入确认成功后才记 hash；失败下次会重试，不会永久留下缺失/过期 allowlist。
      if (out != null && out.contains("ok")) {
        c.getSharedPreferences("lk_prefs", 0).edit().putInt("gate_allow_hash", hash).apply();
      }
    } catch (Throwable ignored) {
    }
  }

  private static void writeScript() {
    String script =
        "#!/system/bin/sh\n"
            + "BASE="
            + BASE
            + "\n"
            + "SELF=${APP_ID:-com.maojieshenyou.app}\n"
            + "[ -f /data/adb/shenyou/platform.env ] && . /data/adb/shenyou/platform.env\n"
            + "USER_ARG=\"--user ${USER_ID:-0}\"\n"
            + "LOCK=$BASE/gate.link\n"
            + "if ! ln -s \"$$\" \"$LOCK\" 2>/dev/null; then old=$(readlink \"$LOCK\" 2>/dev/null);"
            + " if [ -n \"$old\" ] && [ -d \"/proc/$old\" ] && tr '\\0' ' ' < \"/proc/$old/cmdline\" 2>/dev/null | grep -q 'gate_shell.sh'; then exit 0; fi;"
            + " sleep 1; old=$(readlink \"$LOCK\" 2>/dev/null);"
            + " if [ -n \"$old\" ] && [ -d \"/proc/$old\" ] && tr '\\0' ' ' < \"/proc/$old/cmdline\" 2>/dev/null | grep -q 'gate_shell.sh'; then exit 0; fi;"
            + " rm -f \"$LOCK\"; ln -s \"$$\" \"$LOCK\" 2>/dev/null || exit 0; fi\n"
            + "trap 'if [ \"$(readlink \"$LOCK\" 2>/dev/null)\" = \"$$\" ]; then rm -f \"$LOCK\"; fi' EXIT INT TERM\n"
            + "[ \"$(readlink \"$LOCK\" 2>/dev/null)\" = \"$$\" ] || exit 0\n"
            + "OUR=$SELF/.LockKillerService\n"
            + "LOG=$BASE/gate_shell.log\n"
            + "ALLOW=$BASE/gate_allow.list\n"
            + "UIDN=$(id -u)\n"
            + "MJS=$BASE/mjsud.sh\n"
            + "if [ \"$UIDN\" = \"0\" ] && [ -x \"$MJS\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[m]jsud.sh\"; then setsid /system/bin/sh \"$MJS\" </dev/null >/dev/null 2>&1 & fi\n"
            + "log(){ echo \"$(date '+%F %T') $*\" >> $LOG 2>/dev/null; }\n"
            + "allow(){ grep -qx \"$1\" $ALLOW 2>/dev/null && return 0; case \"$1\" in"
            + " *dsh*|*deepseek*|*lockkiller*|com.android.*|com.google.*|com.miui.*|com.xiaomi.*|com.huawei.*|com.hihonor.*|com.coloros.*|com.oplus.*|com.oppo.*|com.heytap.*|com.realme.*|com.vivo.*|com.iqoo.*|com.samsung.*|com.sec.*|com.meizu.*|com.transsion.*|com.tecno.*|com.infinix.*|com.zte.*|com.nubia.*|com.motorola.*|com.lenovo.*|com.asus.*|com.sony.*|com.tcl.*|com.qualcomm.*|com.mediatek.*)"
            + " return 0;; esac; return 1; }\n"
            + "log \"start pid=$$ uid=$UIDN\"\n"
            + "log"
            + " \"script-sha $(sha256sum $BASE/gate_shell.sh 2>/dev/null | cut -c1-16)\"\n"
            + "if [ -s $BASE/quarantine.list ]; then while read p; do uid=$(pm list packages -U"
            + " 2>/dev/null | sed -n \"s/^package:$p uid:\\([0-9]*\\).*/\\1/p\" | head -1); [ -n"
            + " \"$uid\" ] && { iptables -C OUTPUT -m owner --uid-owner $uid -j DROP 2>/dev/null ||"
            + " iptables -I OUTPUT -m owner --uid-owner $uid -j DROP; iptables -C INPUT -m owner"
            + " --uid-owner $uid -j DROP 2>/dev/null || iptables -I INPUT -m owner --uid-owner $uid"
            + " -j DROP; }; done < $BASE/quarantine.list; log quarantine-restored; fi\n"
            + "TICK=0\n"
            + "while :; do\n"
            + "  [ \"$(readlink \"$LOCK\" 2>/dev/null)\" = \"$$\" ] || { log lock-lost; exit 0; }\n"
            + "  if [ \"$UIDN\" = \"0\" ] && [ -x \"$MJS\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[m]jsud.sh\"; then setsid /system/bin/sh \"$MJS\" </dev/null >/dev/null 2>&1 & fi\n"            + "  if [ \"$UIDN\" = \"0\" ] && [ -x \"$BASE/disable_watch.sh\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[d]isable_watch.sh\"; then setsid /system/bin/sh \"$BASE/disable_watch.sh\" </dev/null >/dev/null 2>&1 & fi\n"
            + "  if [ \"$UIDN\" = \"0\" ] && [ -x \"$BASE/process_watch.sh\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[p]rocess_watch.sh\"; then setsid /system/bin/sh \"$BASE/process_watch.sh\" </dev/null >/dev/null 2>&1 & fi\n"
            + "  if [ \"$UIDN\" = \"0\" ] && [ -x \"$BASE/wipe_watch.sh\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[w]ipe_watch.sh\"; then setsid /system/bin/sh \"$BASE/wipe_watch.sh\" </dev/null >/dev/null 2>&1 & fi\n"
            + "  if [ \"$UIDN\" = \"0\" ] && [ -x \"$BASE/storm_watch.sh\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[s]torm_watch.sh\"; then setsid /system/bin/sh \"$BASE/storm_watch.sh\" </dev/null >/dev/null 2>&1 & fi\n"
            + "  if [ \"$UIDN\" = \"0\" ] && [ -x \"$BASE/pkg_watch.sh\" ] && ! ps -A -o ARGS 2>/dev/null | grep -q \"[p]kg_watch.sh\"; then setsid /system/bin/sh \"$BASE/pkg_watch.sh\" </dev/null >/dev/null 2>&1 & fi\n"
            + "  if [ -f /data/adb/.mk_master_off ]; then sleep 5; continue; fi\n"
            + "  EV=0; if [ -f \"$BASE/pkgs.event\" ]; then rm -f \"$BASE/pkgs.event\"; EV=1; log pkg-event; fi\n"
            + "  [ -f $BASE/gate_off ] && { log off; exit 0; }\n"
            + "  if [ -f /data/adb/.mk_master_off ]; then sleep 5; continue; fi\n"
            + "  PMT=$(stat -c %Y /data/system/packages.xml 2>/dev/null); if [ \"$PMT\" !="
            + " \"$LASTPM\" ]; then LASTPM=$PMT; log packages-xml-changed; fi\n"
            + "  if [ -f ${APP_DATA:-/data/user/${USER_ID:-0}/$SELF}/files/self_uninstall.flag ]; then log"
            + " self-uninstall; exit 0; fi\n"
            + "  CUR=$(settings get secure enabled_accessibility_services 2>/dev/null)\n"
            + "  [ \"$CUR\" = \"null\" ] && CUR=\"\"\n"
            + "  case \"$CUR\" in *\"$SELF\"*) : ;; *) settings put secure"
            + " enabled_accessibility_services \"${CUR:+$CUR:}$OUR\" 2>/dev/null; settings put"
            + " secure accessibility_enabled 1; NF=$(date +%s); LF=$(cat $BASE/a11yfix.last"
            + " 2>/dev/null || echo 0); [ $((NF-LF)) -gt 30 ] && { echo $NF > $BASE/a11yfix.last;"
            + " log a11y-fix; } ;; esac\n"
            + "  if pm list packages -d 2>/dev/null | grep -qx \"package:$SELF\"; then pm enable"
            + " $USER_ARG $SELF 2>/dev/null; log enable-fix; fi\n"
            + "  if [ $((TICK % 3)) -eq 0 ]; then pm unsuspend $USER_ARG $SELF 2>/dev/null; pm"
            + " unhide $SELF 2>/dev/null; fi\n"            + "  if [ $((TICK % 5)) -eq 0 ] && [ -f $ALLOW ]; then\n"
            + "    pm unsuspend $USER_ARG $(tr '\\n' ' ' < $ALLOW) 2>/dev/null\n"
            + "    DIS=$(pm list packages -d 2>/dev/null | sed 's/^package://')\n"
            + "    for p in $(cat $ALLOW 2>/dev/null); do\n"
            + "      echo \"$DIS\" | grep -qx \"$p\" && { pm enable $USER_ARG \"$p\" 2>/dev/null; log whitelist-enable:$p; }\n"
            + "    done\n"
            + "  fi\n"
            + "  if [ $((TICK % 3)) -eq 0 ]; then\n"
            + "    dumpsys device_policy 2>/dev/null | grep -q \"$SELF/.AdminReceiver\" || { dpm set-active-admin $USER_ARG $SELF/.AdminReceiver 2>/dev/null; log admin-fix; logcat -d -t 200 2>/dev/null | grep -m1 'remove-active-admin' | sed 's/^/admin-remover:/' >> $LOG; }\n"
            + "    appops set $SELF SYSTEM_ALERT_WINDOW allow 2>/dev/null\n"
            + "  fi\n"
            + "  if [ $((TICK % 3)) -eq 0 ] && [ -f /data/local/tmp/mk_a11y_keep ]; then"
            + " C=$(settings get secure enabled_accessibility_services 2>/dev/null); N=\"$C\"; for"
            + " c in $(cat /data/local/tmp/mk_a11y_keep 2>/dev/null); do case \"$N\" in"
            + " *\"${c%%/*}\"*) : ;; *) N=\"${N:+$N:}$c\" ;; esac; done; [ \"$N\" != \"$C\" ] &&"
            + " settings put secure enabled_accessibility_services \"$N\" 2>/dev/null; fi\n"
            + "  if [ $((TICK % 5)) -eq 0 ] && dumpsys package $SELF 2>/dev/null | grep -q"
            + " 'suspended=true'; then pm unsuspend $USER_ARG $SELF 2>/dev/null; log suspend-heal;"
            + " fi\n"
            + "  ALIVE=1; if [ $((TICK % 15)) -eq 0 ]; then dumpsys activity processes 2>/dev/null"
            + " | grep -q \"$SELF\" || ALIVE=0; fi\n"
            + "  if [ \"$ALIVE\" = \"0\" ]; then am start-foreground-service -n $SELF/.GuardService || am start-service -n $SELF/.GuardService"
            + " 2>/dev/null; log start-app; fi\n"
            + "  if [ $((TICK % 8)) -eq 0 ] && logcat -d -t 20 2>/dev/null | grep -qE \"Force"
            + " stopping $SELF|Uninstall pkg: $SELF\"; then log tamper; am start-foreground-service"
            + " -n $SELF/.GuardService 2>/dev/null; fi\n"
            + "  if [ \"$UIDN\" = \"0\" ]; then\n"
            + "    if [ ! -s /data/local/tmp/mk_self.apk ]; then P=$(pm path $SELF 2>/dev/null |"
            + " head -1 | sed 's/package://'); [ -n \"$P\" ] && cp -f \"$P\""
            + " /data/local/tmp/mk_self.apk 2>/dev/null && log self-backup; fi\n"
            + "    for D in /storage/emulated/0/Android/.mk/self.apk; do [ -s \"$D\" ] || { P=$(pm path $SELF"
            + " 2>/dev/null | head -1 | sed 's/package://'); [ -n \"$P\" ] && mkdir -p \"$(dirname"
            + " $D)\" 2>/dev/null && cp -f \"$P\" \"$D\" 2>/dev/null && log backup:$D; }; done\n"
            + "    if ! pm list packages 2>/dev/null | grep -qx \"package:$SELF\"; then\n"
            + "      log \"reinstall delegated to uninstall_watch\"\n"
            + "    fi\n"
            + "    # 禁止批量移除其他应用/企业 MDM 的设备管理员；仅保活自己的 AdminReceiver。\n"
            + "  fi\n"
            + "  SZ=$(stat -c %s $LOG 2>/dev/null); [ -n \"$SZ\" ] && [ \"$SZ\" -gt 65536 ] && : >"
            + " $LOG\n"
            + "  TICK=$((TICK + 1))\n"
            + "  sleep 12\n"
            + "done\n";
    String b64 = Base64.encodeToString(script.getBytes(), Base64.NO_WRAP);
    Shell.run(
        "mkdir -p "
            + BASE
            + "; echo '"
            + b64
            + "' | base64 -d > "
            + SCRIPT
            + "; chmod 755 "
            + SCRIPT);
  }
}
