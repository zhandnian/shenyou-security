package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Bg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;
import com.maojieshenyou.app.A11yKeep;
import com.maojieshenyou.app.Adb;
import com.maojieshenyou.app.Master;
import com.maojieshenyou.app.Shell;
import com.maojieshenyou.app.ShizukuHelper;
import com.maojieshenyou.app.WirelessActivity;

/**
 * 自愈模块：保证“我们在挨打之后还能站起来”。
 *
 * <p>检查并修复五件事： 1) 反打哨兵（SentinelV3）活着 —— 没有就重新部署； 2) 我们的无障碍还在启用列表里 —— 不在就写回（shell 优先，其次 A11yKeep
 * 的定时保活）； 3) 悬浮窗权限 —— 被撤就弹通知引导恢复（遮蔽/悬浮球依赖它）； 4) 设备管理器 —— 没激活就引导激活（增加对手卸载我们的摩擦）； 5) 高能力对手名单 ——
 * 定时重扫，用户开启 preempt_muzzle 时对极高危目标预防性缴械。
 *
 * <p>总开关关闭时不做任何“复活”，尊重用户。
 */
public final class SelfHeal {

  private static final String TAG = "LKKiller";
  private static final String CHANNEL = "lk_guard";
  private static final long SCAN_INTERVAL = 10 * 60 * 1000L;
  private static volatile long lastScan = 0L;
  private static volatile long lastChannelGuideAt = 0L;
  private static volatile long lastNoShellA11yLog = 0L;

  private SelfHeal() {}

  public static void heal(final Context c) {
    if (c == null) {
      return;
    }
    final Context app = c.getApplicationContext();
    Bg.run("lk-selfheal", 
            new Runnable() {
              public void run() {
                try {
                  if (!Master.isOn(app)) {
                    SentinelV3.stop(app);
                    return;
                  }
                  ensureA11y(app);
                  ensureOverlay(app);
                  ensureAdmin(app);
                  ensureChannelGuide(app);
                  SentinelV3.ensure(app);
                  scanThreats(app);
                } catch (Throwable t) {
                  Log.w(TAG, "SelfHeal 异常: " + t);
                }
              }
            });
  }

  // ===================== 无障碍 =====================

  private static void ensureA11y(Context c) {
    try {
      String me = c.getPackageName();
      String cur = A11yList.read(c);
      // v4.18：按「包名+类名」判断，两种写法都认，不会把系统规范化后的简称当成“被摘”
      boolean ours = A11yList.containsOurs(c, cur);
      if (ours || SelfFlag.recentRepair(c)) {
        return;
      }
      SelfFlag.markRepair(c);
      if (Shell.available()) {
        // 写回前先归一：去重 + canonical 写法，避免把全限定/简称两种形式同时写进列表
        String next = A11yList.ensureOurs(c, cur);
        A11yList.write(c, next);
        EvidenceLog.action(c, me, CounterStrike.L1, "自愈：无障碍被摘，已写回", "settings-put", true);
      } else {
        A11yKeep.enforce(c); // 无 shell 时走旧保活路径（能做的有限）
        long now = System.currentTimeMillis();
        if (now - lastNoShellA11yLog > 6L * 3600L * 1000L) {
          lastNoShellA11yLog = now;
          Log.i(TAG, "自愈：无 shell 通道，无障碍无法自动写回（等待重新授权 root/Shizuku）");
        }
      }
    } catch (Throwable ignored) {
    }
  }

  // ===================== 悬浮窗 =====================

  private static long lastOverlayNoticeAt = 0L;

  private static void ensureOverlay(Context c) {
    try {
      if (android.os.Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(c)) {
        long now = System.currentTimeMillis();
        if (now - lastOverlayNoticeAt < 3600000L) {
          return; // 通知限流：1 小时最多一次，避免刷通知
        }
        lastOverlayNoticeAt = now;
        Intent i =
            new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + c.getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        notifyAction(c, "悬浮窗权限被撤销", "遮蔽/悬浮球失效，点此恢复", i);
      }
    } catch (Throwable ignored) {
    }
  }

  // ===================== 设备管理器 =====================

  private static long lastAdminTryAt = 0L;
  private static long lastAdminNoticeAt = 0L;

  private static void ensureAdmin(Context c) {
    try {
      String pkg = c.getPackageName();
      ComponentName admin = new ComponentName(pkg, pkg + ".AdminReceiver");
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm == null || dpm.isAdminActive(admin)) {
        return;
      }
      long now = System.currentTimeMillis();
      // 关键修复：后台 heal 绝不能 startActivity(ADD_DEVICE_ADMIN)，
      // 否则每一轮都拉起 Settings 白屏 Activity → 整屏一闪一闪。
      // 有 shell 时用 root 静默激活；否则只发限流通知，由用户点开 App 自行激活。
      if (now - lastAdminTryAt > 3600000L) {
        lastAdminTryAt = now;
        if (Shell.available()) {
          try {
            String r = Shell.run("dpm set-active-admin " + pkg + "/" + pkg + ".AdminReceiver 2>&1");
            boolean ok = r != null && (r.contains("Success") || r.contains("success"));
            EvidenceLog.action(
                c,
                pkg,
                CounterStrike.L1,
                "自愈：设备管理器激活" + (ok ? "成功" : "失败（root 不支持）"),
                "dpm-admin",
                ok);
            if (ok) {
              return;
            }
          } catch (Throwable ignored) {
          }
        }
      }
      if (now - lastAdminNoticeAt > 86400000L) {
        lastAdminNoticeAt = now;
        Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
        i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin);
        i.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "仅用于旧版 Android 兼容；现代 Android 不能靠设备管理员阻止卸载。");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        notifyAction(c, "请激活设备管理员（旧版兼容）", "仅旧版 Android 可增加卸载摩擦，现代 Android 不能阻止卸载", i);
      }
    } catch (Throwable ignored) {
    }
  }

  /** v4.27：三条特权通道都没有时，给用户一次授权引导（限流 6h）。 */
  private static void ensureChannelGuide(Context c) {
    try {
      if (Shell.available()
          || (Shell.useShizuku() && ShizukuHelper.hasPermission())
          || Adb.isAvailable()) {
        return;
      }
      if (ShizukuHelper.isRunning() && ShizukuHelper.needsReauth()) {
        return; // needsReauth 内部会拉起 Shizuku 授权弹窗
      }
      long now = System.currentTimeMillis();
      if (now - lastChannelGuideAt < 6L * 3600L * 1000L) {
        return;
      }
      lastChannelGuideAt = now;
      Intent i = new Intent(c, WirelessActivity.class);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      notifyAction(c, "权限通道需要一次授权", "Root/Shizuku/无线调试都不可用，点此打开授权引导（重装后需重新授权一次）", i);
    } catch (Throwable ignored) {
    }
  }

  // ===================== 对手重扫 =====================

  private static void scanThreats(Context c) {
    long now = System.currentTimeMillis();
    if (now - lastScan < SCAN_INTERVAL) {
      return;
    }
    lastScan = now;
    try {
      java.util.List<ThreatIntel.Threat> list = ThreatIntel.scan(c);
      ThreatIntel.preemptivelyMuzzle(c, list);
      for (ThreatIntel.Threat t : list) {
        if (t.score >= ThreatIntel.MUZZLE_RISK) {
          Log.w(TAG, "高能力对手: " + t.pkg + " 分数=" + t.score);
        }
      }
    } catch (Throwable ignored) {
    }
  }

  // ===================== 通知 =====================

  private static void notifyAction(Context c, String title, String text, Intent action) {
    try {
      NotificationManager nm =
          (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) {
        return;
      }
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(
            new NotificationChannel(CHANNEL, "自保护", NotificationManager.IMPORTANCE_DEFAULT));
      }
      PendingIntent pi =
          PendingIntent.getActivity(c, title.hashCode(), action, PendingIntent.FLAG_IMMUTABLE);
      Notification.Builder b;
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        b = new Notification.Builder(c, CHANNEL);
      } else {
        b = new Notification.Builder(c);
      }
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle(title)
          .setContentText(text)
          .setContentIntent(pi)
          .setAutoCancel(true);
      nm.notify(title.hashCode() & 0x7fffffff, b.build());
    } catch (Throwable ignored) {
    }
  }
}
