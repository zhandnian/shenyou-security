package com.maojieshenyou.app;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

/** 神游安全 · PermGuard。 */
public final class PermGuard {
  private static final String NOTI_PERM = "android.permission.POST_NOTIFICATIONS";
  private static final String SZ_PERM = "moe.shizuku.manager.permission.API_V23";
  private static final String TAG = "LKKiller";
  private static volatile List<String> cachedMissing;
  private static volatile long cachedAt = 0L;

  private PermGuard() {}

  public static boolean isOn(Context context) {
    return context.getSharedPreferences("lk_prefs", 0).getBoolean("perm_guard", true);
  }

  public static void invalidate() {
    cachedMissing = null;
    cachedAt = 0L;
  }

  public static List<String> missing(Context context) {
    long now = System.currentTimeMillis();
    List<String> hit = cachedMissing;
    if (hit != null && now - cachedAt < 5000L) return new ArrayList<String>(hit);
    ArrayList arrayList = new ArrayList();
    try {
      if (!KeepAlive.isOursEnabled(context)) {
        arrayList.add("无障碍服务");
      }
    } catch (Throwable unused) {
    }
    try {
      if (!Settings.canDrawOverlays(context)) {
        arrayList.add("悬浮窗");
      }
    } catch (Throwable unused2) {
    }
    try {
      if (context.checkSelfPermission("moe.shizuku.manager.permission.API_V23") != 0) {
        arrayList.add("Shizuku 授权");
      }
    } catch (Throwable unused3) {
    }
    try {
      if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(NOTI_PERM) != 0) {
        arrayList.add("通知权限");
      }
    } catch (Throwable unused4) {
    }
    try {
      PowerManager powerManager = (PowerManager) context.getSystemService("power");
      if (powerManager != null
          && !powerManager.isIgnoringBatteryOptimizations(context.getPackageName())) {
        arrayList.add("电池优化白名单");
      }
    } catch (Throwable unused5) {
    }
    cachedMissing = new ArrayList<String>(arrayList);
    cachedAt = now;
    return arrayList;
  }

  private static volatile long lastRestoreAt = 0L;

  public static int restore(Context context) {
    return restore(context, false);
  }

  /** force=true：用户点“立即修复”时绕过 10 分钟节流。 */
  public static int restore(Context context, boolean force) {
    int i = 0;
    long now = System.currentTimeMillis();
    if (!force && now - lastRestoreAt < 600000L) return 0;
    if (context == null || !isOn(context)) return 0;
    if (!Shell.available()) {
      if (force) LockKillerService.addLog("权限自愈：无 Shell 通道，已跳过界面跳转（静默）");
      lastRestoreAt = now;
      return 0;
    }
    lastRestoreAt = now;
    String packageName = context.getPackageName();
    try {
      String cur = com.maojieshenyou.app.defense.A11yList.read(context);
      boolean needA11y = !com.maojieshenyou.app.defense.A11yList.containsOurs(context, cur);
      String next = needA11y
          ? com.maojieshenyou.app.defense.A11yList.ensureOurs(context, cur) : cur;
      boolean needOverlay = !Settings.canDrawOverlays(context);
      boolean needShizuku = context.checkSelfPermission(SZ_PERM) != 0;
      boolean needNotif = Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(NOTI_PERM) != 0;
      PowerManager powerManager = (PowerManager) context.getSystemService("power");
      boolean needBattery = powerManager != null && !powerManager.isIgnoringBatteryOptimizations(packageName);
      if (!needA11y && !needOverlay && !needShizuku && !needNotif && !needBattery) return 0;

      // 一次 shell 进出完成所有写入，避免每条权限都等待一次 mjsu/su/Shizuku。
      StringBuilder cmd = new StringBuilder();
      if (needA11y) {
        cmd.append("settings put secure enabled_accessibility_services ")
            .append(com.maojieshenyou.app.defense.A11yList.esc(next))
            .append("; settings put secure accessibility_enabled 1; ");
      }
      if (needOverlay) cmd.append("appops set ").append(packageName).append(" SYSTEM_ALERT_WINDOW allow; ");
      if (needShizuku) cmd.append("pm grant ").append(packageName).append(" ").append(SZ_PERM).append("; ");
      if (needNotif) cmd.append("pm grant ").append(packageName).append(" ").append(NOTI_PERM).append("; ");
      if (needBattery) cmd.append("dumpsys deviceidle whitelist +").append(packageName).append("; ");
      Shell.run(cmd.toString());
      // 统一写入后只做一次轻量校验/计数，不在每条命令之间重复探测通道。
      try {
        if (needA11y && com.maojieshenyou.app.defense.A11yList.containsOurs(
            context, com.maojieshenyou.app.defense.A11yList.read(context))) {
          i++;
          context.getSharedPreferences("lk_defense", 0).edit().putString("base_a11y", next).apply();
          Log.i(TAG, "权限自愈：无障碍已写回");
        }
      } catch (Throwable ignored) {}
      try { if (needOverlay && Settings.canDrawOverlays(context)) { i++; Log.i(TAG, "权限自愈：悬浮窗已授予"); } } catch (Throwable ignored) {}
      try { if (needShizuku && context.checkSelfPermission(SZ_PERM) == 0) { i++; Log.i(TAG, "权限自愈：Shizuku 授权已补"); } } catch (Throwable ignored) {}
      try { if (needNotif && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(NOTI_PERM) == 0) { i++; Log.i(TAG, "权限自愈：通知权限已补"); } } catch (Throwable ignored) {}
      try { if (needBattery && powerManager != null && powerManager.isIgnoringBatteryOptimizations(packageName)) { i++; Log.i(TAG, "权限自愈：已加入电池优化白名单"); } } catch (Throwable ignored) {}
    } catch (Throwable th) {
      Log.w(TAG, "权限自愈异常: " + th);
    }
    if (i > 0) LockKillerService.addLog("权限自愈：已恢复 " + i + " 项权限");
    return i;
  }

  public static int restoreIfNeeded(Context context) {
    try {
      if (missing(context).isEmpty()) {
        return 0;
      }
    } catch (Throwable unused) {
    }
    return restore(context);
  }

  public static void setOn(Context context, boolean z) {
    context.getSharedPreferences("lk_prefs", 0).edit().putBoolean("perm_guard", z).apply();
  }
}
