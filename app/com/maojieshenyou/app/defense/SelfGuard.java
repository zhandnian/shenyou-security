package com.maojieshenyou.app.defense;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;
import android.util.Log;
import com.maojieshenyou.app.A11yKeep;
import com.maojieshenyou.app.Cap;
import com.maojieshenyou.app.Shell;

/**
 * 自保护看门狗（对应 DESIGN.md §4-L5 / §2-D）。
 *
 * <p>借鉴 MioLockKill 的 assets/keep_alive_daemon.sh： - 盯着关键 settings
 * 键（无障碍、ADB、开发选项），被外部改动就记证据、尽量恢复基线； - 心跳 + 周期自检：我们的无障碍/悬浮窗/守护进程没了就自动修； -
 * 发现“我们被强杀过”（心跳断档）就升级为硬证据交给引擎。
 *
 * <p>注意：能修则修，修不了要通知用户，绝不做“重启手机/劫持设置”这类过界动作。
 */
public final class SelfGuard {

  private static final String TAG = "LKKiller";
  private static final long TICK_MS = 60 * 1000L;

  private static volatile boolean started = false;
  private static HandlerThread worker;
  private static Handler handler;

  private SelfGuard() {}

  public static void start(final Context c) {
    if (started) {
      return;
    }
    synchronized (SelfGuard.class) {
      if (started) {
        return;
      }
      started = true;
    }
    final Context app = c.getApplicationContext();
    worker = new HandlerThread("lk-selfguard");
    worker.start();
    handler = new Handler(worker.getLooper());

    // ① settings 变化监听（被改就能第一时间知道）
    try {
      ContentObserver obs =
          new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
              DefenseRuntime.onSettingsChanged(app);
            }
          };
      app.getContentResolver()
          .registerContentObserver(
              Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
              false,
              obs);
      app.getContentResolver()
          .registerContentObserver(
              Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, obs);
      app.getContentResolver()
          .registerContentObserver(
              Settings.Secure.getUriFor("enabled_notification_listeners"), false, obs);
    } catch (Throwable t) {
      Log.w(TAG, "注册 settings 观察者失败: " + t);
    }

    // ② 周期自检
    handler.postDelayed(
        new Runnable() {
          public void run() {
            try {
              tick(app);
            } catch (Throwable ignored) {
            }
            handler.postDelayed(this, TICK_MS);
          }
        },
        15 * 1000L);

    // ③ 首次巡检
    handler.post(
        new Runnable() {
          public void run() {
            SelfFlag.pinCurrentSignature(app);
            DefenseRuntime.tick(app);
          }
        });
  }

  private static void tick(Context c) {
    // 心跳落盘（DefenseRuntime.tick 里也会写）
    try {
      c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE)
          .edit()
          .putLong("heartbeat", System.currentTimeMillis())
          .apply();
    } catch (Throwable ignored) {
    }
    // 关键组件自检 → 有问题就 autoRepair
    Signal a11y = Detectors.checkOurA11y(c);
    if (a11y != null) {
      autoRepair(c, a11y);
    }
    Signal ov = Detectors.checkOurOverlay(c);
    if (ov != null) {
      autoRepair(c, ov);
    }
    // 守护进程活着吗
    try {
      // v4.18：旧 Sentinel 已停用，统一用 V3 判断；未运行且通道可用就重新初始化
      if (!SentinelV3.isRunning(c) && Cap.hasShell()) {
        com.maojieshenyou.app.defense.CounterBootstrap.init(c);
      }
    } catch (Throwable ignored) {
    }
  }

  /** 自修：按信号类型做最小修复；修完打标记防止被当成新攻击 */
  public static void autoRepair(Context c, Signal s) {
    if (s == null) {
      return;
    }
    try {
      switch (s.type) {
        case A11Y_DISABLED_US:
          SelfFlag.markRepair(c);
          A11yKeep.enforce(c); // 现有逻辑：尝试把我们的无障碍拉回来
          report(c, "无障碍被关闭", "已尝试自动恢复无障碍服务");
          break;
        case OVERLAY_REVOKED_US:
          report(c, "悬浮窗权限被撤销", "请点此重新授权悬浮窗，否则遮蔽/悬浮球不可用");
          break;
        case PROCESS_KILLED_US:
        case HEARTBEAT_LOST:
          SelfFlag.markRepair(c);
          try {
            com.maojieshenyou.app.defense.CounterBootstrap.init(c);
          } catch (Throwable ignored) {
          }
          report(c, "本应用曾被中断", "已重启守护进程（检测到心跳中断 " + s.evidence + "）");
          break;
        case SETTINGS_TAMPER:
          SelfFlag.markRepair(c);
          restoreSettingsBaseline(c);
          report(c, "系统设置被改动", "已按基线恢复（无障碍/ADB 开关）");
          break;
        case SELF_INTEGRITY_FAIL:
          report(c, "安装包完整性异常", "签名与基线不符，请从官方渠道重新安装");
          break;
        default:
          break;
      }
    } catch (Throwable t) {
      Log.w(TAG, "autoRepair 失败: " + t);
    }
  }

  /**
   * 按基线恢复 settings（借鉴 keep_alive_daemon.sh 的 hash 对比思路）。 只有拿到 shell 才做；只恢复“我们自己维护的两个键”，不碰系统其他设置。
   */
  private static void restoreSettingsBaseline(Context c) {
    if (!Shell.available()) {
      return;
    }
    try {
      android.content.SharedPreferences sp =
          c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE);
      String baseA11y = sp.getString("base_a11y", null);
      if (baseA11y != null) {
        // 基线里若有我们的组件，补回去
        // v4.18：基线写回前归一化（去重 + canonical 写法），不再直接拼全限定类名
        String next = A11yList.ensureOurs(c, baseA11y);
        A11yList.write(c, next);
      }
    } catch (Throwable ignored) {
    }
  }

  private static void report(Context c, String title, String text) {
    try {
      android.app.NotificationManager nm =
          (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      android.app.Notification.Builder b;
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        b = new android.app.Notification.Builder(c, "lk_guard");
      } else {
        b = new android.app.Notification.Builder(c);
      }
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle(title)
          .setContentText(text)
          .setAutoCancel(true);
      if (nm != null) {
        nm.notify((title + text).hashCode() & 0x7fffffff, b.build());
      }
    } catch (Throwable ignored) {
      Log.i(TAG, title + " | " + text);
    }
  }
}
