package com.maojieshenyou.app;

import android.content.Context;

/**
 * 清理旧版门禁遗留：Gate Lite（lite.sh / gate_lite.sh / gate_input.sh）以及旧模块 v2 的运行脚本/备份。
 * 新版只保留 ShellGate 的 gate_shell.sh 与防格机 watcher；此清理仅在启动时执行一次，不再启动任何旧进程。
 */
public final class LegacyGateCleanup {
  private LegacyGateCleanup() {}

  public static void run(Context c) {
    try {
      if (c == null || !Shell.available()) return;
      // 只匹配旧 lite 进程（$2=="sh" 且 $3 为对应脚本），避免误杀当前 gate_shell 或本清理 shell。
      Shell.run(
          "ps -A -o PID,ARGS 2>/dev/null | awk '$2==\"sh\" && $3 ~ /maopai_lite\\/(lite|gate_lite|gate_input)\\.sh$/ {print $1}' | xargs -r kill -9 2>/dev/null; "
              // v3.10：只清真正的旧 Gate Lite 遗留；cmd-wrapper/cmd.orig/pm/am 原始文件、guard_watch/uninstall_watch/gate_runner、
              // hb.*（mjsu/门禁心跳）、mk_key（mjsu 认证）、a11yfix.last、self.apk、frida/guard-bin/名单 都是新守卫运行必需，禁止再删。
              + "rm -f /data/local/tmp/maopai_lite/lite.sh /data/local/tmp/maopai_lite/gate_lite.sh /data/local/tmp/maopai_lite/gate_input.sh "
              + "/data/local/tmp/maopai_lite/lite.*.pid /data/local/tmp/maopai_lite/lite.log /data/local/tmp/maopai_lite/gate_lite.* "
              + "/data/local/tmp/maopai_lite/battle.flag /data/local/tmp/maopai_lite/mode.flag /data/local/tmp/maopai_lite/ev.last "
              + "/data/local/tmp/maopai_lite/gate.sh /data/local/tmp/maopai_lite/healer.sh "
              + "/data/local/tmp/maopai_lite/job_worker.sh /data/local/tmp/maopai_lite/counter.sh "
              + "/data/local/tmp/maopai_lite/shell_gate_watch.sh /data/local/tmp/maopai_lite/pkg_watch.sh "
              + "/data/local/tmp/maopai_lite/pkg_watch_handler.sh /data/local/tmp/maopai_lite/preempt.sh "
              + "/data/local/tmp/maopai_lite/bootstrap.log /data/local/tmp/maopai_lite/virus.list; "
              + "rm -rf /data/local/tmp/maopai_lite/jobs /data/local/tmp/maopai_lite/blackbox /data/local/tmp/maopai_lite/strikes "
              + "/data/local/tmp/.mk /data/local/tmp/.maopai 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
  }
}
