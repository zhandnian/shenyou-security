package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Bg;

import android.app.KeyguardManager;
import android.content.Context;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import com.maojieshenyou.app.Cap;
import com.maojieshenyou.app.LockKillerService;

/**
 * 防御总线：唯一的对外入口。
 *
 * <p>接线方式（照抄到现有代码即可）： LockKillerService.onServiceConnected() → DefenseRuntime.attach(this);
 * LockKillerService.onAccessibilityEvent()→ DefenseRuntime.onA11yEvent(this, event); BootReceiver /
 * KeepAliveReceiver → DefenseRuntime.onWake(context); DefenseService 的周期任务 →
 * DefenseRuntime.tick(context); 新增 DefenseReceiver → onPackageChanged / onSettingsChanged
 *
 * <p>原则：这里只做“分发”，检测在 Detectors、决策在 DefenseEngine、动手在 CounterStrike。
 */
public final class DefenseRuntime {

  private static final String TAG = "LKKiller";

  private static volatile DefenseRuntime sInstance;

  private final Context app;
  private final DefenseEngine engine;
  private final DetectionScheduler scheduler;

  private DefenseRuntime(Context c) {
    this.app = c.getApplicationContext();
    this.engine = new DefenseEngine(app);
    this.scheduler = new DetectionScheduler(app);
  }

  public static synchronized void attach(Context c) {
    if (sInstance != null) {
      return;
    }
    sInstance = new DefenseRuntime(c);
    Context app = c.getApplicationContext();
    try {
      Cap.init(app);
      A11yKeepInit(app);
      createChannels(app);
      SelfGuard.start(app);
      sInstance.scheduler.start();
      Log.i(TAG, "防御系统已启动，通道=" + Cap.channelName(app));
    } catch (Throwable t) {
      Log.w(TAG, "防御系统启动失败: " + t);
    }
  }

  private static void A11yKeepInit(Context c) {
    // 现有 A11yKeep 无需 init；这里留一个挂点，方便以后接“无障碍保活”状态
  }

  public static DefenseRuntime get() {
    return sInstance;
  }

  public static DefenseEngine engine() {
    return sInstance == null ? null : sInstance.engine;
  }

  // ===================== 事件入口 =====================

  /** 无障碍事件：检测前台/悬浮窗/锁屏异常（每个事件都要极快返回） */
  public static void onA11yEvent(LockKillerService svc, AccessibilityEvent event) {
    DefenseRuntime rt = sInstance;
    if (rt == null || event == null) {
      return;
    }
    try {
      int type = event.getEventType();
      if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
          && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
        return;
      }
      String fg = event.getPackageName() == null ? null : event.getPackageName().toString();
      KeyguardManager km = (KeyguardManager) rt.app.getSystemService(Context.KEYGUARD_SERVICE);
      boolean locked = km != null && km.isKeyguardLocked();
      Signal s = Detectors.probeLockscreenHijack(rt.app, fg, locked);
      if (s != null) {
        rt.engine.onSignal(s);
      }
      Signal ov = Detectors.probeOverlayAttack(svc);
      if (ov != null) {
        rt.engine.onSignal(ov);
      }
    } catch (Throwable ignored) {
    }
  }

  /** 包变化：新装/更新/卸载（锁机病毒最常从“诱导安装”开始） */
  public static void onPackageChanged(Context c, String pkg, Detectors.PkgKind kind) {
    DefenseRuntime rt = sInstance;
    if (rt == null) {
      attach(c);
      rt = sInstance;
    }
    if (rt == null || pkg == null) {
      return;
    }
    Signal s = Detectors.onPackageChanged(rt.app, pkg, kind);
    if (s != null) {
      rt.engine.onSignal(s);
      try {
        if (LockKillerService.instance != null) {
          LockKillerService.instance.showSuspectAsk(pkg);
        }
      } catch (Throwable ignored) {
      }
    }
  }

  /** settings 变化：我们的无障碍被关、ADB 被开等 */
  public static void onSettingsChanged(Context c) {
    DefenseRuntime rt = sInstance;
    if (rt == null) {
      attach(c);
      rt = sInstance;
    }
    if (rt == null) {
      return;
    }
    try {
      Signal a = Detectors.checkOurA11y(rt.app);
      if (a != null) {
        rt.engine.onSignal(a);
      }
      for (Signal s : Detectors.checkSettingsTamper(rt.app)) {
        rt.engine.onSignal(s);
      }
    } catch (Throwable ignored) {
    }
  }

  /** 开机/保活拉起：恢复防御 + 巡检一次 */
  public static void onWake(Context c) {
    attach(c);
    tick(c);
  }

  /** 周期巡检（由 DefenseService 的 handler 每 15~30s 调一次） */
  public static void tick(Context c) {
    DefenseRuntime rt = sInstance;
    if (rt == null) {
      attach(c);
      rt = sInstance;
    }
    if (rt == null) {
      return;
    }
    final DefenseRuntime f = rt;
    Bg.run("lk-detect-tick", 
            new Runnable() {
              public void run() {
                try {
                  // 心跳
                  app(f)
                      .getSharedPreferences("lk_defense", Context.MODE_PRIVATE)
                      .edit()
                      .putLong("heartbeat", System.currentTimeMillis())
                      .apply();
                  // A 类：logcat 取证
                  for (Signal s : Detectors.fromLogcat(app(f))) {
                    f.engine.onSignal(s);
                  }
                  // B 类：新启用的无障碍
                  for (Signal s : Detectors.scanEnabledA11y(app(f))) {
                    f.engine.onSignal(s);
                  }
                  // C 类：settings / 锁屏
                  for (Signal s : Detectors.checkSettingsTamper(app(f))) {
                    f.engine.onSignal(s);
                  }
                  // D 类：自身状态/完整性
                  for (Signal s : Detectors.checkSelfState(app(f))) {
                    f.engine.onSignal(s);
                  }
                  Signal integ = Detectors.checkIntegrity(app(f));
                  if (integ != null) {
                    f.engine.onSignal(integ);
                  }
                } catch (Throwable t) {
                  Log.w(TAG, "tick 异常: " + t);
                }
              }
            });
  }

  private static Context app(DefenseRuntime rt) {
    return rt.app;
  }

  /** 通知渠道（防御/自保护各一个，避免和 App 其它通知混在一起） */
  public static void createChannels(Context c) {
    if (android.os.Build.VERSION.SDK_INT < 26) {
      return;
    }
    try {
      android.app.NotificationManager nm =
          (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) {
        return;
      }
      android.app.NotificationChannel def =
          new android.app.NotificationChannel(
              "lk_defense", "攻击拦截", android.app.NotificationManager.IMPORTANCE_HIGH);
      def.setDescription("检测到针对本应用的攻击并处置时提醒");
      nm.createNotificationChannel(def);
      android.app.NotificationChannel guard =
          new android.app.NotificationChannel(
              "lk_guard", "自保护", android.app.NotificationManager.IMPORTANCE_DEFAULT);
      guard.setDescription("无障碍/悬浮窗/守护进程异常与自动修复提醒");
      nm.createNotificationChannel(guard);
    } catch (Throwable ignored) {
    }
  }

  // ===================== 用户操作 =====================

  public static void undo(Context c, String pkg) {
    CounterStrike.undo(c, pkg);
  }

  public static String evidenceDump() {
    return EvidenceLog.dump();
  }

  /** 后台检测调度器：把“每 30~60 秒该跑的检测”集中管理，避免各处乱开线程。 注意：真正的高频触发来自 a11y 事件与广播；这里只做兜底巡检。 */
  private static final class DetectionScheduler {
    private final Context app;
    private final android.os.Handler handler;
    private volatile boolean running = false;

    DetectionScheduler(Context c) {
      this.app = c.getApplicationContext();
      this.handler = new android.os.Handler(android.os.Looper.getMainLooper());
    }

    void start() {
      if (running) {
        return;
      }
      running = true;
      handler.postDelayed(
          new Runnable() {
            public void run() {
              if (!running) {
                return;
              }
              DefenseRuntime.tick(app);
              handler.postDelayed(this, 45 * 1000L);
            }
          },
          20 * 1000L);
    }
  }
}
