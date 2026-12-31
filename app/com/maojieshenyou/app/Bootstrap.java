package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：无模块引导——模块被删后，仍由 /data/adb 开机脚本拉一次守护（包名/用户跟随 platform.env）。 */
public final class Bootstrap {
  private static String script(String pkg, String userArg, int userId) {
    return "#!/system/bin/sh\n"
        + "[ -f /data/adb/shenyou/platform.env ] && . /data/adb/shenyou/platform.env\n"
        + "SELF=${APP_ID:-"
        + pkg
        + "}\n"
        + "USER_ID=${USER_ID:-"
        + userId
        + "}\n"
        + "USER_ARG=\"--user ${USER_ID}\"\n"
        + "BASE=${LITE_DIR:-/data/local/tmp/maopai_lite}\n"
        + "APP_DATA=${APP_DATA:-/data/user/${USER_ID}/$SELF}\n"
        + "mkdir -p $BASE\n"
        + "# 1) 应用不在：用任意备份装回\n"
        + "if ! pm path $SELF >/dev/null 2>&1; then\n"
        + "  for z in /data/local/tmp/mk_self.apk /data/adb/modules/maopai_guard/self.apk"
        + " /sdcard/Android/.mk/self.apk; do\n"
        + "    [ -s \"$z\" ] || continue\n"
        + "    pm install -r \"$z\" >/dev/null 2>&1 && break\n"
        + "  done\n"
        + "fi\n"
        + "# 2) 补授权（跟随 platform.env 的用户）\n"
        + "pm grant $USER_ARG $SELF moe.shizuku.manager.permission.API_V23 2>/dev/null\n"
        + "pm grant $USER_ARG $SELF android.permission.POST_NOTIFICATIONS 2>/dev/null\n"
        + "appops set $USER_ARG $SELF SYSTEM_ALERT_WINDOW allow 2>/dev/null\n"
        + "# 合并既有无障碍服务，绝不覆盖 TalkBack/其它辅助功能；关闭/休眠/自卸载时不复活\n"
        + "if [ -f /data/adb/.mk_master_off ] || [ -f $BASE/self_uninstall.flag ]"
        + " || [ -f $APP_DATA/files/self_uninstall.flag ]; then exit 0; fi\n"
        + "CUR=$(settings $USER_ARG get secure enabled_accessibility_services 2>/dev/null)\n"
        + "[ \"$CUR\" = \"null\" ] && CUR=\"\"\n"
        + "OUR=$SELF/$SELF.LockKillerService\n"
        + "case \":$CUR:\" in *\":$OUR:\"*) : ;; *) "
        + "[ -n \"$CUR\" ] && CUR=\"$CUR:\"; "
        + "settings $USER_ARG put secure enabled_accessibility_services \"$CUR$OUR\" 2>/dev/null ;; esac\n"
        + "settings $USER_ARG put secure accessibility_enabled 1 2>/dev/null\n"
        + "# 3) 拉起门禁与 lite\n"
        + "[ -f $BASE/gate_shell.sh ] && setsid /system/bin/sh $BASE/gate_shell.sh </dev/null"
        + " >/dev/null 2>&1 &\n"
        + "[ -f $BASE/lite.sh ] && setsid /system/bin/sh $BASE/lite.sh </dev/null >/dev/null 2>&1"
        + " &\n"
        + "# gate_lite 由 lite 按槽位自行补位，开机不再重复起 3 份\n"
        + "echo \"$(date) bootstrap ok\" >> $BASE/bootstrap.log\n";
  }

  private Bootstrap() {}

  public static void install(Context c) {
    try {
      if (!Shell.availableFast()) return;
      java.io.File f = new java.io.File(c.getCacheDir(), "maopai_boot.sh");
      java.io.FileWriter w = new java.io.FileWriter(f);
      w.write(script(Platform.appId(c), Platform.userArg(), Platform.userId()));
      w.close();
      Shell.run(
          "mkdir -p /data/adb/service.d /data/local/tmp 2>/dev/null; "
              + "cp -f '"
              + f.getAbsolutePath()
              + "' /data/adb/service.d/maopai_boot.sh; "
              + "cp -f '"
              + f.getAbsolutePath()
              + "' /data/local/tmp/maopai_boot.sh; chmod 755 /data/adb/service.d/maopai_boot.sh"
              + " /data/local/tmp/maopai_boot.sh; "
              + "rm -f /data/adb/post-fs-data.d/maopai_boot.sh 2>/dev/null; echo ok");
      LockKillerService.addLog("已部署无模块开机引导脚本");
    } catch (Throwable ignored) {
    }
  }
}
