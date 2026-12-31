package com.maojieshenyou.app.defense;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.maojieshenyou.app.LockKillerService;
import com.maojieshenyou.app.Whitelist;

/**
 * 防御广播接收器：把系统事件转成检测信号。
 *
 * <p>Manifest 注册（不导出，避免被第三方唤醒）： <receiver android:name=".defense.DefenseReceiver"
 * android:exported="false"> <intent-filter> <action
 * android:name="android.intent.action.BOOT_COMPLETED"/> <action
 * android:name="android.intent.action.MY_PACKAGE_REPLACED"/> <action
 * android:name="android.intent.action.PACKAGE_ADDED"/> <action
 * android:name="android.intent.action.PACKAGE_REPLACED"/> <action
 * android:name="android.intent.action.PACKAGE_REMOVED"/> <action
 * android:name="android.app.action.DEVICE_ADMIN_ENABLED"/> <action
 * android:name="android.intent.action.SCREEN_ON"/> <data android:scheme="package"/>
 * </intent-filter> </receiver>
 */
public final class DefenseReceiver extends BroadcastReceiver {

  @Override
  public void onReceive(Context context, Intent intent) {
    if (intent == null || intent.getAction() == null) {
      return;
    }
    String action = intent.getAction();
    Context app = context.getApplicationContext();
    try {
      if (Intent.ACTION_BOOT_COMPLETED.equals(action)
          || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
          || Intent.ACTION_SCREEN_ON.equals(action)) {
        DefenseRuntime.onWake(app);
        return;
      }
      if (Intent.ACTION_PACKAGE_ADDED.equals(action)
          || Intent.ACTION_PACKAGE_REPLACED.equals(action)
          || Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
        String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
        if (pkg == null) {
          return;
        }
        try {
          // 安装/卸载/替换后立即失效两套应用列表缓存并后台预热，面板无需等 45~60 秒缓存过期。
          LockKillerService.onPackageChanged(app);
        } catch (Throwable ignored) {}
        if (Intent.ACTION_PACKAGE_REMOVED.equals(action)
            && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
          try {
            if (Whitelist.removeUser(app, pkg)) {
              LockKillerService.addLog("白名单：已移除已卸载应用 " + pkg);
            }
          } catch (Throwable ignored) {}
        }
        Detectors.PkgKind kind =
            Intent.ACTION_PACKAGE_ADDED.equals(action)
                ? Detectors.PkgKind.ADDED
                : (Intent.ACTION_PACKAGE_REMOVED.equals(action)
                    ? Detectors.PkgKind.REMOVED
                    : Detectors.PkgKind.REPLACED);
        DefenseRuntime.onPackageChanged(app, pkg, kind);
        return;
      }
      if ("android.app.action.DEVICE_ADMIN_ENABLED".equals(action)) {
        String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
        DefenseRuntime.onPackageChanged(app, pkg, Detectors.PkgKind.REPLACED);
        return;
      }
      // 其它（如自定义的保活拉起广播）：兜底巡检
      DefenseRuntime.onWake(app);
    } catch (Throwable ignored) {
    }
  }
}
