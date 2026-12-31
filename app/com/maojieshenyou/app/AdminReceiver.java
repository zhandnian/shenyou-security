package com.maojieshenyou.app;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/** 神游安全 · AdminReceiver。 */
public class AdminReceiver extends DeviceAdminReceiver {
  @Override
  public CharSequence onDisableRequested(Context context, Intent intent) {
    return "神游安全的设备管理员用于卸载锁与自保护；停用后的恢复遵循主防护开关，关闭主防护/休眠/自卸载时不会自动恢复。";
  }

  @Override
  public void onDisabled(Context context, Intent intent) {
    super.onDisabled(context, intent);
    try {
      // 自卸载回滚期间由应用自己决定是否恢复，避免 onDisabled 立刻把管理员设回来。
      boolean paused =
          context.getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall", false)
              || new java.io.File("/data/local/tmp/maopai_lite/self_uninstall.flag").exists()
              || new java.io.File("/data/adb/.mk_master_off").exists()
              || "1".equals(Platform.prop("persist.shenyou.sleep", "0").trim());
      if (paused || !Master.isOn(context)) {
        LockKillerService.addLog("主防护关闭/休眠/自卸载中：不自动恢复设备管理员");
        return;
      }
      LockKillerService.addLog("⚠ 设备管理员被停用（onDisabled），立即恢复并归因");
      try {
        LockKillerService.addLog("停用归因：" + Shell.run("logcat -d -t 80 2>/dev/null | grep -iE 'remove-active-admin|DevicePolicyManager' | tail -5"));
      } catch (Throwable ignored) {}
      final String pkg = context.getPackageName();
      Shell.runAsync("dpm set-active-admin " + Platform.userArg() + " " + pkg + "/.AdminReceiver 2>/dev/null");
    } catch (Throwable ignored) {}
  }
}
