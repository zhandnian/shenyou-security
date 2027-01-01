package com.maojieshenyou.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.maojieshenyou.app.defense.CounterStrike;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.RandomAccessFile;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 神游安全 · LockKillerService。 */
public class LockKillerService extends AccessibilityService {
  private static final String PREFS = "lk_prefs";
  private static final long PROTECT_TIMEOUT_MS = 2500;
  public static final int SHAKE_LEVEL_DEFAULT = 8;
  public static final int SHAKE_HITS_REQUIRED = 4;
  public static final long SHAKE_WINDOW_MS = 1600L;
  public static final long SHAKE_PEAK_GAP_MS = 180L;
  public static final long SHAKE_COOLDOWN_MS = 2200L;
  public static final int SHAKE_LEVEL_MAX = 10;
  private static final String TAG = "LKKiller";
  public static volatile LockKillerService instance;
  private Entry actionEntry;
  private LinearLayout askOverlay;
  private String askShownPkg;
  private WindowManager.LayoutParams ballParams;
  private int ballStartX;
  private int ballStartY;
  private float ballTouchX;
  private float ballTouchY;
  private ImageView ballView;
  private BroadcastReceiver hideBallReceiver;
  private String lastShieldPkg;
  private float lastX;
  private float lastY;
  private float lastZ;
  private LinearLayout panelOverlay;
  private final java.util.List<View> panelViews = new java.util.ArrayList<>();
  private WindowManager.LayoutParams panelParams;
  private SensorManager sensorManager;
  private volatile boolean shakeRegistered = false;
  private volatile boolean volPolling = false;
  private Thread volPollThread;
  private LinearLayout shieldOverlay;
  private final java.util.List<View> shieldViews =
      new java.util.concurrent.CopyOnWriteArrayList<>();
  private volatile long lastShieldShowAt = 0L;
  private volatile long shieldSuppressUntil = 0L;
  private volatile boolean selfResetScheduled = false;
  private BroadcastReceiver debugGuardReceiver;
  private BroadcastReceiver pkgChangeReceiver;
  private String shieldPkg;
  private Runnable shieldProbe;
  private BroadcastReceiver tickReceiver;
  private BroadcastReceiver volReceiver;
  private volatile boolean destroyed = false;
  private WindowManager windowManager;
  private static final ArrayDeque<String> LOGS = new ArrayDeque<>();
  private static final ThreadLocal<SimpleDateFormat> LOG_TIME =
      new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
          return new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
        }
      };
  private static final float[] SHAKE_LEVELS = {
    1200.0f, 1500.0f, 1800.0f, 2200.0f, 2600.0f, 3100.0f, 3600.0f, 4200.0f, 5000.0f, 6000.0f
  };
  private static boolean sleepLogged = false;
  private static volatile List<Entry> cacheEntries = null;
  private static volatile long cacheEntriesAt = 0;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private String lastForeground = null;
  private volatile String lastAppForeground = null;
  private boolean ballShown = false;
  private static final List<View> BALL_VIEWS = new ArrayList<>();
  private boolean ballMoved = false;
  private boolean panelShown = false;
  private volatile boolean panelSuppress = false;

  /** v11.3：悬浮层面板（PanelOverlay）也纳入持续强杀 */
  public static volatile boolean overlayPanelShown = false;

  public static void startOverlaySuppress() {
    overlayPanelShown = true;
    try {
      LockKillerService s = instance;
      if (s != null) {
        s.panelSuppress = true;
        s.handler.removeCallbacks(s.panelPurge);
        if (DefenseMode.get(s) == DefenseMode.A11Y) {
          // 神陨面板由 PanelOverlay 自己执行 HOME；不再启动带循环 HOME 的 panelPurge，
          // 避免面板收起后残留循环把用户反复送回首页。
          addLog("悬浮面板已开启：持续切后台启动");
        } else {
          s.handler.post(s.panelPurge);
          addLog("悬浮面板已开启：持续强杀启动");
        }
      }
    } catch (Throwable ignored) {
    }
  }

  public static void stopOverlaySuppress() {
    overlayPanelShown = false;
    try {
      LockKillerService s = instance;
      if (s != null) {
        s.panelSuppress = false;
        s.handler.removeCallbacks(s.panelPurge);
        addLog("悬浮面板已关闭：" + (DefenseMode.get(s) == DefenseMode.A11Y ? "持续切后台停止" : "持续强杀停止"));
      }
    } catch (Throwable ignored) {
    }
  }

  private int suppressCount = 0;
  private int pendingAction = -1;
  private String suppressAskPkg;
  private long suppressAskAt = 0L;
  private static final long SECURITY_HIT_WINDOW_MS = 10 * 60 * 1000L;
  private static final int SECURITY_UNINSTALL_HITS = 5;
  private final HashMap<String, ArrayList<Long>> securityHitTimes = new HashMap<>();
  private final HashMap<String, ArrayList<Long>> securityHalfTimes = new HashMap<>();
  private final Set<String> securityUninstallPending =
      Collections.synchronizedSet(new HashSet<String>());
  private final Runnable askAutoClose = new Runnable() { // 询问层防锁死：90 秒自动关闭
        @Override // java.lang.Runnable
        public void run() {
          if (LockKillerService.this.askOverlay != null) {
            LockKillerService.this.declineSuspectAsk(LockKillerService.this.askShownPkg);
            LockKillerService.addLog("询问层超时自动关闭（防锁死）");
          }
        }
      };
  private long lastShakeTime = 0;
  private long lastShakePeakAt = 0;
  private static volatile long lastShakeHandledAt = 0;
  private long lastUpdate = 0;
  private long lastKeyTime = 0;
  private int shakeHits = 0;
  private long lastVolDownAt = 0;
  private int volDownCount = 0;
  private long lastLayoutAt = 0;
  private long shakeWindowStart = 0;
  private int keyCount = 0;
  private final SensorEventListener shakeListener =
      new SensorEventListener() {
        @Override // android.hardware.SensorEventListener
        public void onAccuracyChanged(Sensor sensor, int i) {}

        @Override // android.hardware.SensorEventListener
        public void onSensorChanged(SensorEvent sensorEvent) {
          try {
            // v11.3：恢复无障碍侧摇一摇（常驻服务可能未运行）
            if (!LockKillerService.this.masterOn()) {
              return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - LockKillerService.this.lastUpdate < 50) {
              return;
            }
            float f = sensorEvent.values[0];
            float f2 = sensorEvent.values[1];
            float f3 = sensorEvent.values[2];
            // 长时间停顿（锁屏/传感器被回收）后先重建基线，避免把重力跳变当摇动。
            if (LockKillerService.this.lastUpdate == 0
                || now - LockKillerService.this.lastUpdate > 1000) {
              LockKillerService.this.lastUpdate = now;
              LockKillerService.this.lastX = f;
              LockKillerService.this.lastY = f2;
              LockKillerService.this.lastZ = f3;
              LockKillerService.this.shakeHits = 0;
              LockKillerService.this.lastShakePeakAt = 0;
              return;
            }
            LockKillerService.this.lastUpdate = now;
            // 向量差模长，避免三轴正负抵消；阈值单位为 m/s²。
            float dx = f - LockKillerService.this.lastX;
            float dy = f2 - LockKillerService.this.lastY;
            float dz = f3 - LockKillerService.this.lastZ;
            float fAbs = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (LockKillerService.this.shakeOn()
                && fAbs > LockKillerService.this.shakeThreshold()) {
              if (now - LockKillerService.this.shakeWindowStart > SHAKE_WINDOW_MS) {
                LockKillerService.this.shakeWindowStart = now;
                LockKillerService.this.shakeHits = 0;
                LockKillerService.this.lastShakePeakAt = 0;
              }
              // 连续摇动时加速度峰值之间有间隔；不能因峰值之间的一帧回落就清零。
              if (now - LockKillerService.this.lastShakePeakAt >= SHAKE_PEAK_GAP_MS) {
                LockKillerService.this.lastShakePeakAt = now;
                LockKillerService.this.shakeHits++;
                Log.i(TAG, "摇一摇命中 " + LockKillerService.this.shakeHits + "/" + SHAKE_HITS_REQUIRED + " Δ="
                    + (int) fAbs);
                if (LockKillerService.this.shakeHits >= SHAKE_HITS_REQUIRED
                    && now - LockKillerService.this.lastShakeTime > SHAKE_COOLDOWN_MS) {
                  LockKillerService.this.lastShakeTime = now;
                  LockKillerService.this.shakeHits = 0;
                  LockKillerService.this.lastShakePeakAt = 0;
                  if (claimShake(now)) {
                    handleShake(LockKillerService.this);
                  }
                }
              }
            } else if (LockKillerService.this.shakeHits > 0
                && now - LockKillerService.this.shakeWindowStart > SHAKE_WINDOW_MS) {
              // 只在时间窗真正过期时清空，不因单个低幅采样打断一次摇动。
              LockKillerService.this.shakeHits = 0;
              LockKillerService.this.lastShakePeakAt = 0;
            }
            // v11.2：基线无论开关都更新，避免"开一次就误触发/长期偏移"
            LockKillerService.this.lastX = f;
            LockKillerService.this.lastY = f2;
            LockKillerService.this.lastZ = f3;
          } catch (Throwable unused) {
          }
        }
      };
  private volatile long lastFgChangeAt = 0;
  private final Runnable heartbeat =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          if (LockKillerService.this.destroyed) return;
          if (LockKillerService.this.inert || !LockKillerService.this.masterOn()) {
            LockKillerService.this.handler.postDelayed(this, 30000L);
            return;
          }
          try {
            try {
              new java.io.FileOutputStream(
                      new File(LockKillerService.this.getFilesDir(), "main_hb"))
                  .close();
            } catch (Throwable ignored) {
            }
            FileWriter fileWriter =
                new FileWriter(new File(LockKillerService.this.getFilesDir(), "a11y_hb"), false);
            fileWriter.write(String.valueOf(System.currentTimeMillis()));
            fileWriter.close();
          } catch (Throwable unused) {
          }
          LockKillerService.this.virusPrivilegedPurge();
          LockKillerService.this.dedupeBalls();
          // 音量实体键由 volwatch 处理，不再每 2 秒轮询 AudioManager。
          try {
            if (!LockKillerService.this.ballShown
                && LockKillerService.this.isBallEnabled()
                && LockKillerService.this.canDrawOverlay()
                && System.currentTimeMillis() > LockKillerService.this.ballHiddenUntil
                && System.currentTimeMillis() > LockKillerService.this.ballRetryAt
                && LockKillerService.this.windowManager != null) {
              if (BallOverlay.isEnabled()) {
                // v11.2：球归 BallOverlay（主进程）管；这里只负责"没显示就补一个"
                BallOverlay.ensure(LockKillerService.this);
              } else {
                LockKillerService.this.showFloatingBall();
              }
            }
          } catch (Throwable unused2) {
          }
          try {
            com.maojieshenyou.app.defense.CounterBootstrap.tick(LockKillerService.this);
          } catch (Throwable ignored) {
          }
          LockKillerService.this.handler.postDelayed(this, 5000L);
        }
      };
  private final Runnable ballRefresh =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          if (LockKillerService.this.destroyed) return;
          boolean z;
          if (!Master.isOn(LockKillerService.this)) {
            LockKillerService.this.removeBallWindow();
            return;
          }
          LockKillerService.this.virusPrivilegedPurge();
          LockKillerService.this.dedupeBalls();
          if (LockKillerService.this.ballShown
              && LockKillerService.this.ballView != null
              && LockKillerService.this.windowManager != null) {
            try {
              // 关键：只更新布局，不再 remove+add（remove/add 会让悬浮球一闪一闪）
              if (LockKillerService.this.ballView.isAttachedToWindow()) {
                LockKillerService.this.windowManager.updateViewLayout(
                    LockKillerService.this.ballView, LockKillerService.this.ballParams);
              } else {
                LockKillerService.this.ballShown = false;
              }
            } catch (Throwable unused) {
              LockKillerService.this.ballShown = false;
            }
          }
          LockKillerService.this.handler.postDelayed(this, 5000L);
        }
      };
  private int guardRounds = 0;
  private final Runnable guardTick =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          if (LockKillerService.this.destroyed) return;
          if (LockKillerService.this.inert || !LockKillerService.this.masterOn()) {
            LockKillerService.this.handler.postDelayed(this, 30000L);
          } else {
            Bg.run("lk-log-writer", new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        try {
                          SelfGuard.maybePurge(LockKillerService.this);
                          com.maojieshenyou.app.defense.CounterBootstrap.init(LockKillerService.this);
                          LockKillerService.access$2208(LockKillerService.this);
                          if (LockKillerService.this.guardRounds % 30 == 0) {
                            RootShell.reset();
                          }
                          if (LockKillerService.this.guardRounds % 60 == 0) {
                            AttackGuard.scanAndStrike(LockKillerService.this);
                          }
                          if (LockKillerService.this.guardRounds % 5 == 0) {
                            final LockKillerService svc = LockKillerService.this;
                            svc.handler.post(new Runnable() { public void run() {
                              try { svc.checkForeignAccessibilityOverlay(); } catch (Throwable ignored) {}
                            }});
                          }
                          PermGuard.restoreIfNeeded(LockKillerService.this);
                          A11yKeep.enforce(LockKillerService.this);
                          LockKillerService.this.ensureInputs();
                          if (LockKillerService.this.guardRounds % 3 == 0) {
                            A11yKeep.sync(LockKillerService.this);
                          }
                          // v11.3：双进程互保不依赖"自保护模式"开关，始终 9 秒互拉
                          LockKillerService.this.ensureGuardAlive();
                          try { WallpaperGuard.poll(LockKillerService.this); } catch (Throwable ignored) {}
                          if (LockKillerService.this.guardRounds % 3 == 0) {
                            LockKillerService.this.syncGuardNotification();
                          }
                          if (SelfGuard.isOn(LockKillerService.this)
                              && LockKillerService.this.guardRounds % 4 == 0) {
                            SelfGuard.runGuard(LockKillerService.this);
                          }
                        } catch (Throwable unused) {
                        }
                        LockKillerService.this.handler.postDelayed(
                            LockKillerService.this.guardTick,
                            LockKillerService.this.nextGuardDelay());
                      }
                    });
          }
        }
      };
  private final Runnable panelPurge =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          if (LockKillerService.this.panelSuppress) {
            if (DefenseMode.get(LockKillerService.this) == DefenseMode.A11Y) {
              // 神陨：面板已关闭就彻底停掉，绝不继续重复 HOME；
              // 面板仍显示时由 PanelOverlay.FAST_RUN 独立负责。
              if (!PanelOverlay.isOpen()) {
                LockKillerService.this.panelSuppress = false;
                LockKillerService.overlayPanelShown = false;
              }
              LockKillerService.this.purgeRunning = false;
              return;
            }
            boolean overlayMode = LockKillerService.overlayPanelShown;
            boolean windowGone =
                !overlayMode
                    && (!LockKillerService.this.panelShown
                        || LockKillerService.this.panelOverlay == null
                        || !LockKillerService.this.panelOverlay.isAttachedToWindow());
            if (windowGone) {
              Log.w(LockKillerService.TAG, "面板窗口已不在，停止持续强杀");
              LockKillerService.this.hidePanel();
            } else {
              if (LockKillerService.this.purgeRunning) {
                LockKillerService.this.handler.postDelayed(this, 2000L);
                return;
              }
              LockKillerService.this.purgeRunning = true;
              Log.i(LockKillerService.TAG, "panelPurge tick");
              Bg.run(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          try {
                            if (Shell.available()) {
                              Shell.run(
                                  "cmd statusbar collapse 2>/dev/null; am broadcast -a"
                                      + " android.intent.action.CLOSE_SYSTEM_DIALOGS 2>/dev/null");
                            }
                            if (Cap.mustUseA11y(LockKillerService.this)) {
                              String str = LockKillerService.this.lastAppForeground;
                              if (str != null
                                  && Shield.shouldShield(
                                      LockKillerService.this, LockKillerService.this, str)) {
                                Shield.strike(LockKillerService.this, LockKillerService.this, str);
                                LockKillerService.access$3008(LockKillerService.this);
                              }
                              LockKillerService.this.purgeRunning = false;
                              return;
                            }
                            // v11.2：先连续强杀最上方应用，再清其余非白名单（含后台服务）
                            SelfGuard.killForegroundHard(
                                LockKillerService.this,
                                LockKillerService.this.lastAppForeground,
                                4);
                            int iKillRunningNow = SelfGuard.killRunningNow(LockKillerService.this);
                            if (iKillRunningNow > 0) {
                              LockKillerService.access$3012(
                                  LockKillerService.this, iKillRunningNow);
                              LockKillerService.addLog("面板压制：已停止 " + iKillRunningNow + " 个正在运行的应用");
                            }
                            int iPurgeOnce = SelfGuard.purgeOnce(LockKillerService.this, false);
                            if (iPurgeOnce > 0) {
                              LockKillerService.access$3012(LockKillerService.this, iPurgeOnce);
                            }
                          } catch (Throwable th) {
                            Log.e(LockKillerService.TAG, "purge error", th);
                          } finally {
                            // v11.2：成功路径也必须复位，否则压制只跑一轮就永远空转
                            LockKillerService.this.purgeRunning = false;
                          }
                        }
                      });
              LockKillerService.this.handler.postDelayed(this, 2000L);
            }
          }
        }
      };

  /** v4.52：覆盖层看门狗，清理孤儿窗口/失效标记 */
  private final Runnable overlayWatchdog =
      new Runnable() {
        @Override
        public void run() {
          if (LockKillerService.this.destroyed) return;
          try {
            java.util.List<View> alive = new java.util.ArrayList<>();
            for (View v : new java.util.ArrayList<View>(shieldViews)) {
              if (v != null && v.isAttachedToWindow()) {
                alive.add(v);
              }
            }
            shieldViews.clear();
            shieldViews.addAll(alive);
            if (shieldOverlay != null && !shieldOverlay.isAttachedToWindow()) {
              shieldOverlay = null;
            }
            java.util.List<View> pav = new java.util.ArrayList<>();
            for (View v : new java.util.ArrayList<View>(panelViews)) {
              if (v != null && v.isAttachedToWindow()) {
                pav.add(v);
              }
            }
            panelViews.clear();
            panelViews.addAll(pav);
            if (panelShown && (panelOverlay == null || !panelOverlay.isAttachedToWindow())) {
              panelShown = false;
            }
            closeShieldIfTargetGone();
            if (!shieldViews.isEmpty()
                && lastShieldShowAt > 0
                && System.currentTimeMillis() - lastShieldShowAt > 30000L) {
              closeShield();
            }
          } catch (Throwable ignored) {
          }
          if (!inert) {
            handler.postDelayed(this, 5000L);
          }
        }
      };

  private final Runnable panelAutoClose = new Runnable() { // 面板防锁死：超时自动关闭
        @Override // java.lang.Runnable
        public void run() {
          if (LockKillerService.this.panelShown) {
            LockKillerService.this.hidePanel();
            LockKillerService.addLog("面板超时自动关闭（防锁死）");
          }
        }
      };
  private final Runnable longPressHide =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          LockKillerService.this.ballMoved = true;
          LockKillerService.this.hideFloatingBall();
          LockKillerService.this.ballHiddenUntil =
              System.currentTimeMillis() + KeepAlive.EXACT_INTERVAL;
          Toast.makeText(LockKillerService.this, "悬浮球隐藏 60 秒", 0).show();
          LockKillerService.addLog("悬浮球临时隐藏 60 秒");
          LockKillerService.this.handler.postDelayed(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  LockKillerService.this.ballHiddenUntil = 0L;
                  if (LockKillerService.this.isBallEnabled()
                      && LockKillerService.this.canDrawOverlay()) {
                    LockKillerService.this.showFloatingBall();
                  }
                }
              },
              KeepAlive.EXACT_INTERVAL);
        }
      };
  private int tickCount = 0;

  /** 悬浮球创建失败退避（避免每 5s 失败重试导致窗口一闪一闪 + Toast 刷屏） */
  private int ballFailCount = 0;

  private long ballRetryAt = 0L;
  private volatile boolean a11yConnected = false;
  private long ballToastAt = 0L;
  private long masterAt = 0;
  private boolean masterCached = true;
  private volatile boolean inert = false;
  private long lastVolumeKeyAt = 0;
  private long lastVolGuardAt = 0;
  private int lastMusicVol = -1;
  private volatile boolean purgeRunning = false;
  private volatile long ballHiddenUntil = 0;
  private long lastShieldAt = 0;
  private long shieldAt = 0;
  private final Runnable shieldAutoClose =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          LockKillerService.this.closeShield();
        }
      };
  private long revokeLastAt = 0;
  private int revokeTries = 0;
  private final Runnable autoKill =
      new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
          if (!LockKillerService.this.masterOn()) {
            return;
          }
          String str = LockKillerService.this.lastForeground;
          if (str != null
              && str.equals(LockKillerService.this.suppressAskPkg)
              && System.currentTimeMillis() - LockKillerService.this.suppressAskAt < 30000L) {
            return; // v4.22：用户选了“稍后再说”，10 分钟内不再拿同一个应用反复弹层锁屏
          }
          if (str == null
              || !LockKillerService.this.isProtectOn()
              || LockKillerService.this.isSafe(str)
              || !LockKillerService.this.isAutoProtectTarget(str)) {
            return;
          }
          if (LockKillerService.this.securityUninstallPending.contains(str)) {
            return;
          }
          LockKillerService.this.markRisk(str);
          if (DefenseMode.canAutoUninstall(LockKillerService.this)) {
            LockKillerService.addLog("神罚模式：直接卸载危险应用 " + str);
            LockKillerService.this.uninstallSecurityTarget(str);
            return;
          }
          LockKillerService.addLog("命中可疑规则，等待用户确认: " + str);
          LockKillerService.this.showSuspectAsk(str);
        }
      };

  class OnSuspectDisposeClick implements View.OnClickListener {
    final /* synthetic */ String val$label;
    final /* synthetic */ String val$pkg;

    OnSuspectDisposeClick(String str, String str2) {
      this.val$pkg = str;
      this.val$label = str2;
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
      LockKillerService.this.closeSuspectAsk();
      LockKillerService.addLog("用户选择处置: " + this.val$pkg);
      if (!Cap.mustUseA11y(LockKillerService.this)) {
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    final String strNeutralize =
                        Malware.neutralize(LockKillerService.this, OnSuspectDisposeClick.this.val$pkg);
                    LockKillerService.this.handler.post(
                        new Runnable() {
                          @Override // java.lang.Runnable
                          public void run() {
                            Toast.makeText(
                                    LockKillerService.this,
                                    "已处置 "
                                        + OnSuspectDisposeClick.this.val$label
                                        + "\n"
                                        + strNeutralize,
                                    1)
                                .show();
                            StringBuilder sb = new StringBuilder("处置完成: ");
                            sb.append(OnSuspectDisposeClick.this.val$pkg);
                            LockKillerService.addLog(sb.toString());
                          }
                        });
                  }
                });
        return;
      }
      LockKillerService lockKillerService = LockKillerService.this;
      Shield.strike(lockKillerService, lockKillerService, this.val$pkg);
      Bg.run("lk-isolate-suspect", new Runnable() {
        public void run() {
          final boolean ok = Quarantine.apply(LockKillerService.this, OnSuspectDisposeClick.this.val$pkg, "可疑处置");
          LockKillerService.this.handler.post(new Runnable() {
            public void run() {
              Toast.makeText(
                      LockKillerService.this,
                      ok ? "已隔离 " + OnSuspectDisposeClick.this.val$label
                         : "已压制 " + OnSuspectDisposeClick.this.val$label + "；隔离未生效（检查 Root/Shizuku）",
                      1)
                  .show();
            }
          });
        }
      });
    }
  }

  public static class Entry {
    public boolean accOn;
    public boolean accessibility;
    public Drawable icon;
    public String label;
    public boolean overlay;
    public String pkg;
    public boolean root;
    public int score;
    public boolean settingWriter;
    public boolean shizuku;
    public boolean system;
    public boolean whitelist;
    public boolean builtin;
  }

  static /* synthetic */ int access$2208(LockKillerService lockKillerService) {
    int i = lockKillerService.guardRounds;
    lockKillerService.guardRounds = i + 1;
    return i;
  }

  static /* synthetic */ int access$3008(LockKillerService lockKillerService) {
    int i = lockKillerService.suppressCount;
    lockKillerService.suppressCount = i + 1;
    return i;
  }

  static /* synthetic */ int access$3012(LockKillerService lockKillerService, int i) {
    int i2 = lockKillerService.suppressCount + i;
    lockKillerService.suppressCount = i2;
    return i2;
  }

  static /* synthetic */ int access$3208(LockKillerService lockKillerService) {
    int i = lockKillerService.tickCount;
    lockKillerService.tickCount = i + 1;
    return i;
  }

  private static java.io.File opLogFile() {
    try {
      android.content.Context c = Shell.appCtx();
      if (c == null) c = instance;
      return c == null ? null : new java.io.File(c.getFilesDir(), "oplog.txt");
    } catch (Throwable t) {
      return null;
    }
  }

  private static volatile String logChainPrev = null;

  /** 链文件按进程分开，避免主进程与 :guard 各自从 GENESIS 写同一文件导致断链。 */
  private static String procSuffix() {
    try {
      byte[] b = new byte[128];
      java.io.FileInputStream in =
          new java.io.FileInputStream(new java.io.File("/proc/self/cmdline"));
      int n = in.read(b);
      in.close();
      String cmd = new String(b, 0, Math.max(n, 0), "UTF-8");
      return cmd.contains(":guard") ? ".guard" : "";
    } catch (Throwable ignored) {
      return "";
    }
  }
  private static final java.util.Map<String, Long> HIJACKS =
      new java.util.concurrent.ConcurrentHashMap<>();

  public static void markHijack(String pkg) {
    if (pkg != null) HIJACKS.put(pkg, System.currentTimeMillis());
  }

  public static boolean recentHijack(String pkg) {
    Long t = HIJACKS.get(pkg);
    return t != null && System.currentTimeMillis() - t < 10 * 60 * 1000L;
  }

  /**
   * 复合证据：霸屏 + 多次命中 + 壁纸被改 → 神罚模式卸载，神游模式隔离。
   * 返回 true 表示已经处置，不再走普通询问流程。
   */
  public boolean compoundTakedown(String pkg) {
    if (pkg == null || pkg.isEmpty() || Whitelist.isProtected(this, pkg)) return false;
    try {
      boolean hijack = recentHijack(pkg);
      double score = securityScore(pkg);
      if (!hijack || score < 2.0) return false;
      if (DefenseMode.canAutoUninstall(this)) {
        addLog("复合证据(霸屏+多次命中+改壁纸) → 神罚引擎自动卸载: " + pkg);
        uninstallSecurityTarget(pkg, "compound");
      } else {
        addLog("复合证据(霸屏+多次命中+改壁纸) → 隔离: " + pkg);
        Quarantine.apply(this, pkg, "复合证据");
      }
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 最近 10 分钟用过的后台应用（UsageStats），用于壁纸/设置归因。 */
  public static String recentBackground(Context c) {
    try {
      android.app.usage.UsageStatsManager usm =
          (android.app.usage.UsageStatsManager)
              c.getSystemService(Context.USAGE_STATS_SERVICE);
      if (usm == null) return "";
      long now = System.currentTimeMillis();
      java.util.List<android.app.usage.UsageStats> list =
          usm.queryUsageStats(
              android.app.usage.UsageStatsManager.INTERVAL_DAILY, now - 600000L, now);
      if (list == null) return "";
      java.util.LinkedHashMap<String, Long> m = new java.util.LinkedHashMap<>();
      for (android.app.usage.UsageStats u : list) {
        if (u == null || u.getPackageName() == null) continue;
        if (u.getPackageName().equals(c.getPackageName())) continue;
        Long last = m.get(u.getPackageName());
        if (last == null || u.getLastTimeUsed() > last) m.put(u.getPackageName(), u.getLastTimeUsed());
      }
      java.util.List<java.util.Map.Entry<String, Long>> es =
          new java.util.ArrayList<>(m.entrySet());
      java.util.Collections.sort(
          es, new java.util.Comparator<java.util.Map.Entry<String, Long>>() {
            public int compare(
                java.util.Map.Entry<String, Long> a, java.util.Map.Entry<String, Long> b) {
              return Long.compare(b.getValue(), a.getValue());
            }
          });
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < es.size() && i < 5; i++) {
        if (sb.length() > 0) sb.append(" > ");
        sb.append(es.get(i).getKey());
      }
      return sb.toString();
    } catch (Throwable ignored) {
      return "";
    }
  }

  private static final java.util.ArrayDeque<String> RECENT_FG = new java.util.ArrayDeque<>();
  private static final Object LOG_CHAIN_LOCK = new Object();

  /** 最近 5 个前台应用，用于壁纸/设置被改时的人肉定位。 */
  public static String recentForeground() {
    synchronized (RECENT_FG) {
      StringBuilder sb = new StringBuilder();
      for (String p : RECENT_FG) {
        if (sb.length() > 0) sb.append(" > ");
        sb.append(p);
      }
      return sb.toString();
    }
  }

  /** v11.3：日志哈希链——每条日志带前一条哈希，删改会断链。 */
  private static void updateLogChain(String line) {
    try {
      synchronized (LOG_CHAIN_LOCK) {
        java.io.File cf =
            new java.io.File(Shell.appCtx().getFilesDir(), "oplog.chain" + procSuffix());
        if (!cf.exists()) {
          logChainPrev = "GENESIS";
        } else if (logChainPrev == null) {
          // 进程重启后从文件末行恢复链值，避免每次重启都误报断链
          logChainPrev = "GENESIS";
          try {
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(cf, "r");
            long len = raf.length();
            long start = Math.max(0, len - 512);
            raf.seek(start);
            byte[] buf = new byte[(int) (len - start)];
            raf.readFully(buf);
            raf.close();
            String tail = new String(buf, "UTF-8").trim();
            int nl = tail.lastIndexOf('\n');
            String last = nl >= 0 ? tail.substring(nl + 1) : tail;
            String[] f = last.trim().split(" ");
            if (f.length >= 3 && f[0].length() == 16) {
              logChainPrev = f[0];
            }
          } catch (Throwable ignored) {}
        }
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        md.update(line.getBytes("UTF-8"));
        byte[] dm = md.digest();
        StringBuilder msb = new StringBuilder();
        for (int i = 0; i < 8; i++) msb.append(String.format("%02x", dm[i]));
        String msgHash = msb.toString();

        java.security.MessageDigest md2 = java.security.MessageDigest.getInstance("SHA-256");
        md2.update(logChainPrev.getBytes("UTF-8"));
        md2.update(msgHash.getBytes("UTF-8"));
        byte[] d = md2.digest();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
        logChainPrev = sb.toString();
        java.io.File f =
            new java.io.File(Shell.appCtx().getFilesDir(), "oplog.chain" + procSuffix());
        java.io.FileWriter w = new java.io.FileWriter(f, true);
        w.write(logChainPrev + " " + msgHash + " " + System.currentTimeMillis() + "\n");
        w.close();
      }
    } catch (Throwable ignored) {
    }
  }

  private static final Object LOG_FILE_LOCK = new Object();
  private static final java.util.concurrent.LinkedBlockingQueue<String> LOG_Q =
      new java.util.concurrent.LinkedBlockingQueue<>(4000);
  private static volatile boolean logWriterStarted = false;

  private static void startLogWriter() {
    if (logWriterStarted) return;
    logWriterStarted = true;
    Thread t =
        new Thread(
            new Runnable() {
              public void run() {
                while (true) {
                  String line;
                  try {
                    line = LOG_Q.take();
                  } catch (Throwable t) {
                    continue;
                  }
                  appendLogLine(line);
                }
              }
            });
    t.setDaemon(true);
    t.start();
  }

  private static void trimChainFile(File chain, int keepLines) {
    try {
      if (chain == null || !chain.exists() || keepLines < 0) return;
      java.util.ArrayList<String> keep = new java.util.ArrayList<>();
      BufferedReader cr = new BufferedReader(new FileReader(chain));
      String cl;
      while ((cl = cr.readLine()) != null) keep.add(cl);
      cr.close();
      if (keep.size() <= keepLines) return;
      java.util.List<String> tail = keep.subList(keep.size() - keepLines, keep.size());
      FileWriter cw = new FileWriter(chain, false);
      for (String x : tail) cw.write(x + "\n");
      cw.close();
    } catch (Throwable ignored) {}
  }

  private static void rotateLogLocked(File f) {
    try {
      if (f == null || f.length() <= 262144L) return;
      RandomAccessFile raf = new RandomAccessFile(f, "rw");
      long start = Math.max(0, f.length() - 131072L);
      raf.seek(start);
      byte[] buf = new byte[(int) (f.length() - start)];
      raf.readFully(buf);
      raf.close();
      int cut = 0;
      while (cut < buf.length && buf[cut] != '\n') cut++;
      if (cut < buf.length) cut++;
      byte[] tail = new byte[buf.length - cut];
      System.arraycopy(buf, cut, tail, 0, tail.length);
      FileOutputStream fos = new FileOutputStream(f, false);
      fos.write(tail);
      fos.close();
      int lines = 0;
      BufferedReader br = new BufferedReader(new FileReader(f));
      while (br.readLine() != null) lines++;
      br.close();
      trimChainFile(new File(f.getParentFile(), "oplog.chain"), lines);
      trimChainFile(new File(f.getParentFile(), "oplog.chain.guard"), lines);
    } catch (Throwable ignored) {}
  }

  /** 主/守进程统一入口：进程内锁 + 文件锁，避免两边同时裁剪/写链。 */
  private static void appendLogLine(String line) {
    if (line == null) return;
    try {
      synchronized (LOG_FILE_LOCK) {
        File f = opLogFile();
        if (f == null) return;
        File lockFile = new File(f.getParentFile(), "oplog.lock");
        RandomAccessFile lockRaf = new RandomAccessFile(lockFile, "rw");
        java.nio.channels.FileLock flock = lockRaf.getChannel().lock();
        try {
          updateLogChain(line);
          rotateLogLocked(f);
          FileOutputStream fos = new FileOutputStream(f, true);
          fos.write((line + "\n").getBytes("UTF-8"));
          fos.flush();
          try { fos.getFD().sync(); } catch (Throwable ignored) {}
          fos.close();
        } finally {
          try { flock.release(); } catch (Throwable ignored) {}
          try { lockRaf.close(); } catch (Throwable ignored) {}
        }
      }
    } catch (Throwable ignored) {}
  }

  /** 重要护盾日志同步落盘，进程被强杀/冻结后重启仍能读回。 */
  private static void writeShieldLineNow(String line) {
    appendLogLine(line);
  }

  // v11.3：日志降噪——60 秒内同键合并，失败类永不合并
  private static final java.util.concurrent.ConcurrentHashMap<String, long[]> LOG_DEDUPE =
      new java.util.concurrent.ConcurrentHashMap<>();
  private static final String[] ALWAYS = {"失败", "异常", "错误", "⚠", "拦截", "卸载", "隔离", "崩溃", "被改"};

  private static String dedupeKey(String str) {
    String k = str.replaceAll("\\d+", "#");
    return k.length() > 80 ? k.substring(0, 80) : k;
  }

  private static boolean alwaysLog(String str) {
    for (String w : ALWAYS) if (str.contains(w)) return true;
    return false;
  }

  /** 跳过 60 秒去重，用于扫描这类需要每次留痕的事件。 */
  private static long LOG_RATE_AT = 0L;
  private static int LOG_RATE_N = 0;
  private static boolean LOG_RATE_WARNED = false;

  /** 每秒最多 300 条，超出直接丢弃并提示一次，防止异常刷屏拖慢写盘线程。 */
  private static boolean logRateOk() {
    long now = System.currentTimeMillis();
    if (now - LOG_RATE_AT > 1000L) {
      LOG_RATE_AT = now;
      LOG_RATE_N = 0;
      LOG_RATE_WARNED = false;
    }
    if (++LOG_RATE_N > 300) {
      if (!LOG_RATE_WARNED) {
        LOG_RATE_WARNED = true;
        try {
          String line = "[" + LOG_TIME.get().format(new Date()) + "] ⚠ 日志刷屏，已限流（>300 条/秒）";
          LOGS.addFirst(line);
          while (LOGS.size() > 600) LOGS.removeLast();
          startLogWriter();
          LOG_Q.offer(line);
        } catch (Throwable ignored) {}
      }
      return false;
    }
    return true;
  }

  public static void addLogForce(String str) {
    if (str == null || isDeletedLog(str)) return;
    if (!logRateOk()) return;
    try {
      String line = "[" + LOG_TIME.get().format(new Date()) + "] " + str;
      ArrayDeque<String> q = LOGS;
      synchronized (q) {
        q.addFirst(line);
        while (q.size() > 600) q.removeLast();
      }
      try {
        if (isShieldLog(str)) {
          synchronized (SHIELD_LOGS) {
            SHIELD_LOGS.addFirst(line);
            while (SHIELD_LOGS.size() > 400) SHIELD_LOGS.removeLast();
          }
        }
      } catch (Throwable ignored) {}
      if (isShieldLog(str) || alwaysLog(str)) {
        writeShieldLineNow(line);
      } else {
        startLogWriter();
        LOG_Q.offer(line);
      }
    } catch (Throwable ignored) {}
  }

  public static void addLog(String str) {
    if (str == null || isDeletedLog(str)) return;
    if (!logRateOk()) return;
    if (!alwaysLog(str)) {
      String key = dedupeKey(str);
      long now = System.currentTimeMillis();
      long[] e = LOG_DEDUPE.get(key);
      if (e == null) {
        LOG_DEDUPE.put(key, new long[] {now, 1});
      } else if (now - e[0] < 60000L) {
        e[0] = now;
        e[1]++;
        return; // 60 秒内重复：吞掉
      } else {
        long n = e[1];
        e[0] = now;
        e[1] = 1;
        if (n > 1) str = str + "（上一窗口重复 " + n + " 次）";
      }
      if (LOG_DEDUPE.size() > 300) LOG_DEDUPE.clear();
    }
    String line = "[" + LOG_TIME.get().format(new Date()) + "] " + str;
    ArrayDeque<String> arrayDeque = LOGS;
    synchronized (arrayDeque) {
      arrayDeque.addFirst(line);
      while (arrayDeque.size() > 600) {
        arrayDeque.removeLast();
      }
    }
    try {
      if (isShieldLog(str)) {
        synchronized (SHIELD_LOGS) {
          SHIELD_LOGS.addFirst(line);
          while (SHIELD_LOGS.size() > 400) SHIELD_LOGS.removeLast();
        }
      }
    } catch (Throwable ignored) {}
    // 护盾/失败类同步落盘；其余仍走后台队列。
    try {
      if (isShieldLog(str) || alwaysLog(str)) {
        writeShieldLineNow(line);
      } else {
        startLogWriter();
        LOG_Q.offer(line);
      }
    } catch (Throwable ignored) {
    }
  }

  public void addToWhitelist(String str) {
    SharedPreferences sharedPreferences = getSharedPreferences("lk_prefs", 0);
    HashSet hashSet = new HashSet(sharedPreferences.getStringSet("whitelist", new HashSet()));
    hashSet.add(str);
    sharedPreferences.edit().putStringSet("whitelist", hashSet).apply();
  }

  private void autoRevokeTick() {
    if (!Shield.revokeActive()) {
      this.revokeTries = 0;
      return;
    }
    if (System.currentTimeMillis() - this.revokeLastAt < 1000) {
      return;
    }
    int i = this.revokeTries + 1;
    this.revokeTries = i;
    if (i > 40) {
      addLog("自动关闭无障碍超时，放弃");
      Shield.clearRevoke();
      this.revokeTries = 0;
      return;
    }
    try {
      AccessibilityNodeInfo rootInActiveWindow = getRootInActiveWindow();
      if (rootInActiveWindow == null) {
        return;
      }
      CharSequence packageName = rootInActiveWindow.getPackageName();
      String string = packageName == null ? "" : packageName.toString();
      if (string.contains("settings") || string.contains("SecurityCenter")) {
        String str = Shield.pendingRevokeLabel;
        String str2 = Shield.pendingRevokePkg;
        ArrayList<AccessibilityNodeInfo> arrayList = new ArrayList<AccessibilityNodeInfo>();
        collectAllNodes(rootInActiveWindow, arrayList, 0);
        for (AccessibilityNodeInfo accessibilityNodeInfo : arrayList) {
          if (accessibilityNodeInfo.isCheckable() && accessibilityNodeInfo.isChecked()) {
            if (nodeText(accessibilityNodeInfo).contains(str == null ? str2 : str)) {
              accessibilityNodeInfo.performAction(16);
              this.revokeLastAt = System.currentTimeMillis();
              addLog("已自动关闭 " + str2 + " 的无障碍开关");
              Toast.makeText(this, "已关闭 " + str + " 的无障碍", 0).show();
              Bg.run("lk-isolate-a11y", new Runnable() {
                public void run() {
                  Quarantine.apply(LockKillerService.this, str2, "关闭无障碍后隔离");
                }
              });
              Shield.clearRevoke();
              return;
            }
            continue;
          }
        }
        for (AccessibilityNodeInfo accessibilityNodeInfo2 : arrayList) {
          String strNodeText = nodeText(accessibilityNodeInfo2);
          if (accessibilityNodeInfo2.isClickable() && accessibilityNodeInfo2.isEnabled()) {
            if (strNodeText.contains(str == null ? str2 : str)) {
              accessibilityNodeInfo2.performAction(16);
              this.revokeLastAt = System.currentTimeMillis();
              addLog("自动点击无障碍设置项：" + str);
              return;
            }
            continue;
          }
        }
        for (AccessibilityNodeInfo accessibilityNodeInfo3 : arrayList) {
          CharSequence text = accessibilityNodeInfo3.getText();
          if (text != null && accessibilityNodeInfo3.isClickable()) {
            String strTrim = text.toString().trim();
            if (strTrim.equals("确定")
                || strTrim.equals("允许")
                || strTrim.equals("确认")
                || strTrim.equals("停止")
                || strTrim.equals("OK")) {
              accessibilityNodeInfo3.performAction(16);
              this.revokeLastAt = System.currentTimeMillis();
              addLog("自动点了确认框：" + strTrim);
              return;
            }
          }
        }
      }
    } catch (Throwable th) {
      Log.w(TAG, "autoRevokeTick 异常: " + th);
    }
  }

  public LinearLayout buildPanelCard(List<Entry> list, boolean z) {
    String str;
    StringBuilder sb = new StringBuilder();
    if (z) {
      str = "正在读取应用列表…";
    } else {
      str = "选择要处理的应用（非白名单，共 " + list.size() + " 个）";
    }
    sb.append(str);
    sb.append("\n♻ 面板开启期间持续强杀中：非白名单应用（含后台服务）无法存活");
    LinearLayout linearLayoutMakeCard = makeCard(sb.toString());
    ScrollView scrollView = new ScrollView(this);
    if (list.isEmpty()) {
      TextView textView = new TextView(this);
      textView.setText(z ? "加载中…" : "（没有非白名单应用）");
      textView.setTextColor(-7829368);
      textView.setTextSize(13.0f);
      scrollView.addView(textView);
    } else {
      scrollView.addView(makeGrid(list));
    }
    linearLayoutMakeCard.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
    TextView textView2 = new TextView(this);
    textView2.setText("红字＝拥有高危权限（♨ROOT ⚡Shizuku ♿无障碍 ◫悬浮窗）。点击应用进行处置。DSHA 已排除。");
    textView2.setTextSize(10.0f);
    textView2.setTextColor(-7829368);
    textView2.setPadding(0, dp(8), 0, dp(6));
    linearLayoutMakeCard.addView(textView2);
    Button buttonMode = new Button(this);
    buttonMode.setText("响应策略：" + ResponseMode.label(ResponseMode.mode(this)) + "（点击切换）");
    buttonMode.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            int m = (ResponseMode.mode(LockKillerService.this) + 1) % 4;
            ResponseMode.set(LockKillerService.this, m);
            addLog("响应策略已切换：" + ResponseMode.label(m));
            Toast.makeText(LockKillerService.this, "响应策略：" + ResponseMode.label(m), 0).show();
            showAppPicker();
          }
        });
    linearLayoutMakeCard.addView(buttonMode);
    Button buttonRoot = new Button(this);
    buttonRoot.setText("对手 root 检查 / 撤权引导");
    buttonRoot.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.showRootWatchPanel();
          }
        });
    linearLayoutMakeCard.addView(buttonRoot);
    Button button = new Button(this);
    button.setText("关闭");
    button.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.hidePanel();
          }
        });
    linearLayoutMakeCard.addView(button);
    return linearLayoutMakeCard;
  }

  /** v4.53：统一登记/挂载面板，便于 hidePanel 清理所有历史面板窗口 */
  private void attachPanelOverlay() {
    try {
      if (panelOverlay == null) {
        return;
      }
      if (!panelOverlay.isAttachedToWindow()) {
        windowManager.addView(panelOverlay, panelParams);
      }
      if (!panelViews.contains(panelOverlay)) {
        panelViews.add(panelOverlay);
      }
    } catch (Throwable t) {
      Log.w(TAG, "attachPanelOverlay: " + t);
    }
  }

  private void buildPanelOverlay() {
    if (this.panelOverlay != null) {
      return;
    }
    LinearLayout linearLayout = new LinearLayout(this);
    this.panelOverlay = linearLayout;
    linearLayout.setOrientation(1);
    this.panelOverlay.setGravity(17);
    this.panelOverlay.setBackgroundColor(Color.parseColor("#F2000000"));
    try {
      this.panelOverlay.setSystemUiVisibility(
          View.SYSTEM_UI_FLAG_LAYOUT_STABLE
              | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
              | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
              | View.SYSTEM_UI_FLAG_FULLSCREEN
              | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
              | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    } catch (Throwable ignored) {
    }
    this.panelOverlay.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.hidePanel();
          }
        });
    WindowManager.LayoutParams layoutParams =
        new WindowManager.LayoutParams(
            -1,
            -1,
            Build.VERSION.SDK_INT >= 26 ? 2032 : 2002,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            -3);
    this.panelParams = layoutParams;
    layoutParams.gravity = 17;
  }

  public void buzz(int i) {
    try {
      Vibrator vibrator = (Vibrator) getSystemService("vibrator");
      if (vibrator == null) {
        return;
      }
      if (Build.VERSION.SDK_INT >= 26) {
        vibrator.vibrate(VibrationEffect.createOneShot(i, -1));
      } else {
        vibrator.vibrate(i);
      }
    } catch (Throwable unused) {
    }
  }

  // v11.3：AppOps binder 可能卡住几十秒（实测 32s），绝不能在主线程同步查
  private volatile boolean overlayCached = true;
  private volatile long overlayCachedAt = 0L;

  public boolean canDrawOverlay() {
    long now = System.currentTimeMillis();
    if (now - overlayCachedAt < 30000L) return overlayCached;
    overlayCachedAt = now;
    Bg.run("lk-overlay-check", 
            new Runnable() {
              public void run() {
                try {
                  overlayCached = Settings.canDrawOverlays(LockKillerService.this);
                } catch (Throwable t) {
                  overlayCached = true; // 查询失败时按"有权限"处理，避免误关悬浮球
                }
              }
            });
    return overlayCached;
  }

  /** 供其它组件用的无阻塞判断（读缓存，不查 binder） */
  public static boolean overlayAllowed(Context c) {
    try {
      LockKillerService s = instance;
      if (s != null) return s.overlayCached;
      return c.getSharedPreferences("lk_prefs", 0).getBoolean("overlay_ok", true);
    } catch (Throwable t) {
      return true;
    }
  }

  public LinearLayout.LayoutParams cardParams() {
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -1);
    layoutParams.setMargins(dp(6), dp(6), dp(6), dp(6));
    return layoutParams;
  }

  private void checkForeignAccessibilityOverlay() {
    try {
      List<AccessibilityWindowInfo> windows = getWindows();
      if (windows == null) {
        return;
      }
      for (AccessibilityWindowInfo accessibilityWindowInfo : windows) {
        if (accessibilityWindowInfo != null
            && (accessibilityWindowInfo.getType() == 4 || accessibilityWindowInfo.getType() == 3)) {
          AccessibilityNodeInfo root = null;
          try {
            root = accessibilityWindowInfo.getRoot();
            if (root != null && root.getPackageName() != null) {
              String string = root.getPackageName().toString();
              if (!string.equals(getPackageName())
                  && !isSafe(string)
                  && !Whitelist.isScreenRecorder(string)) {
                addLog("检测到外部全屏/无障碍悬浮层: " + string);
                if (isProtectOn()) {
                  final String ovPkg = string;
                  Bg.run("lk-overlay-kill", new Runnable() { public void run() {
                    try {
                      if (DefenseMode.get(LockKillerService.this) == DefenseMode.DEATH) {
                        markHijack(ovPkg);
                        PunishEngine.autoPunish(LockKillerService.this, ovPkg, "overlay");
                      } else {
                        shellKill(ovPkg);
                      }
                    } catch (Throwable ignored) {}
                  }});
                }
              }
            }
          } catch (Exception unused) {
          } finally {
            try { if (root != null) root.recycle(); } catch (Throwable ignored) {}
            try { accessibilityWindowInfo.recycle(); } catch (Throwable ignored) {}
          }
        }
      }
    } catch (Exception unused2) {
    }
  }

  public void checkVolumeChange(String str) {
    if (Cap.mustUseA11y(this)) {
      return; // v4.49：纯无障碍交给 VolumeGuardA11y（轮询+还原+询问）
    }
    if (!volumeGuardOn() || this.inert || !masterOn()) {
      Log.i(TAG, "音量守护(" + str + ")：开关关闭/休眠，跳过");
      return;
    }
    long jCurrentTimeMillis = System.currentTimeMillis();
    if (isVolumeKeyRecent(1500L)) {
      Log.i(TAG, "音量守护(" + str + ")：用户按键引起，跳过");
      return;
    }
    String str2 = this.lastAppForeground != null ? this.lastAppForeground : this.lastForeground;
    if (str2 == null
        || str2.equals(getPackageName())
        || "com.dsh.client".equals(str2)
        || "com.dsharnessmobile.shell".equals(str2)
        || "com.local.deepseekshell.offline".equals(str2)) {
      Log.i(TAG, "音量守护(" + str + ")：前台是自身/宿主，跳过 fg=" + str2);
      return;
    }
    if (isSafe(str2)) {
      Log.i(TAG, "音量守护(" + str + ")：前台在白名单/系统，跳过 fg=" + str2);
      return;
    }
    if (MediaGuard.shouldSkipTrigger(this, str2)) {
      Log.i(TAG, "音量守护(" + str + ")：媒体播放/媒体应用，跳过 fg=" + str2);
      return;
    }
    // v11.3：恢复“任何非白名单应用改音量都处置”，不再只盯高危应用
    if (jCurrentTimeMillis - this.lastVolGuardAt < 20000) {
      Log.i(TAG, "音量守护(" + str + ")：冷却中");
      return;
    }
    this.lastVolGuardAt = jCurrentTimeMillis;
    addLog("音量守护(" + str + ")：检测到 " + str2 + " 修改系统音量");
    triggerVolumeGuard(str2);
  }

  private void cleanupWindows() {
    // v4.67：这里只清理防御面板/遮蔽层，不摘悬浮球（悬浮球只在休眠/进程退出时移除）
    try {
      hidePanel();
    } catch (Throwable unused2) {
    }
    try {
      closeSuspectAsk();
    } catch (Throwable unused3) {
    }
    try {
      closeShield();
    } catch (Throwable unused4) {
    }
  }

  private synchronized int recordSecurityHit(String pkg) {
    long now = System.currentTimeMillis();
    ArrayList<Long> list = this.securityHitTimes.get(pkg);
    if (list == null) {
      list = new ArrayList<>();
      this.securityHitTimes.put(pkg, list);
    }
    Iterator<Long> it = list.iterator();
    while (it.hasNext()) {
      Long t = it.next();
      if (t == null || now - t.longValue() > SECURITY_HIT_WINDOW_MS) {
        it.remove();
      }
    }
    list.add(Long.valueOf(now));
    if (this.securityHitTimes.size() > 300) {
      Iterator<java.util.Map.Entry<String, ArrayList<Long>>> mi =
          this.securityHitTimes.entrySet().iterator();
      while (mi.hasNext() && this.securityHitTimes.size() > 250) {
        ArrayList<Long> v = mi.next().getValue();
        if (v == null || v.isEmpty()) mi.remove();
      }
    }
    return list.size();
  }

  private synchronized double securityScore(String pkg) {
    long now = System.currentTimeMillis();
    ArrayList<Long> full = this.securityHitTimes.get(pkg);
    ArrayList<Long> half = this.securityHalfTimes.get(pkg);
    int nf = 0, nh = 0;
    if (full != null) {
      Iterator<Long> it = full.iterator();
      while (it.hasNext()) {
        Long t = it.next();
        if (t == null || now - t.longValue() > SECURITY_HIT_WINDOW_MS) it.remove();
        else nf++;
      }
    }
    if (half != null) {
      Iterator<Long> it = half.iterator();
      while (it.hasNext()) {
        Long t = it.next();
        if (t == null || now - t.longValue() > SECURITY_HIT_WINDOW_MS) it.remove();
        else nh++;
      }
    }
    return nf + (nh * 0.5d);
  }

  private volatile long lastVirusPurgeAt = 0L;

  /** v11.2：病毒库命中 + 已持有高危权限（无障碍/设备管理/悬浮窗）→ 直接卸载，不等新事件。 每 60 秒扫一次，白名单/系统应用跳过。 */
  private void virusPrivilegedPurge() {
    if (System.currentTimeMillis() - lastVirusPurgeAt < 60000L) return;
    lastVirusPurgeAt = System.currentTimeMillis();
    Bg.run("lk-virus-purge", 
            new Runnable() {
              public void run() {
                try {
                  java.util.List<VirusDb.Hit> hits = VirusDb.scan(LockKillerService.this);
                  for (VirusDb.Hit h : hits) {
                    if (h.level != 1) continue; // 只对"精确命中/哈希命中"自动处置；高危组合只展示
                    String pkg = h.pkg;
                    if (pkg == null || Whitelist.isProtected(LockKillerService.this, pkg)) continue;
                    if (!hasHighPrivilege(pkg)) continue;
                    Revoke.revoke(LockKillerService.this, pkg);
                    Quarantine.apply(LockKillerService.this, pkg, "病毒库+高危权限");
                    // 隔离由 Quarantine 统一做 suspend+断网，不再重复 pm suspend
                    LockKillerService.addLog("隔离可疑应用: " + pkg);
                    recordSecurityStrike(pkg, "病毒库命中+高危权限");
                  }
                } catch (Throwable ignored) {
                }
              }
            });
  }

  private boolean hasHighPrivilege(String pkg) {
    try {
      // 1) 无障碍
      String a11y =
          android.provider.Settings.Secure.getString(
              getContentResolver(),
              android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
      if (a11y != null && a11y.contains(pkg)) return true;
      // 2) 设备管理员
      android.app.admin.DevicePolicyManager dpm =
          (android.app.admin.DevicePolicyManager)
              getSystemService(android.content.Context.DEVICE_POLICY_SERVICE);
      if (dpm != null) {
        java.util.List<android.content.ComponentName> admins = dpm.getActiveAdmins();
        if (admins != null)
          for (android.content.ComponentName cn : admins) {
            if (pkg.equals(cn.getPackageName())) return true;
          }
      }
      // 3) 悬浮窗
      android.content.pm.PackageManager pm = getPackageManager();
      android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
      android.app.AppOpsManager ops =
          (android.app.AppOpsManager) getSystemService(android.content.Context.APP_OPS_SERVICE);
      if (ops != null) {
        int mode =
            ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, ai.uid, pkg);
        if (mode == android.app.AppOpsManager.MODE_ALLOWED) return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  public static void recordSecurityObserve(String pkg, String source) {
    LockKillerService s = instance;
    if (s == null || pkg == null) return;
    String self = s.getPackageName();
    if (pkg.equals(self) || pkg.startsWith(self + ":")) return;
    s.recordObserveInternal(pkg, source);
  }

  private synchronized void recordObserveInternal(String pkg, String source) {
    try {
      ArrayList<Long> list = this.securityHalfTimes.get(pkg);
      if (list == null) {
        list = new ArrayList<>();
        this.securityHalfTimes.put(pkg, list);
      }
      list.add(Long.valueOf(System.currentTimeMillis()));
      double score = securityScore(pkg);
      addLog(source + " +0.5: " + pkg + " (累计 " + score + ")");
      // v11.2：病毒库命中的高危应用，任何特权动作（哪怕 0.5）→ 直接卸载
      boolean autoUninstall =
          DefenseMode.canAutoUninstall(this);
      if (VirusDb.isKnownVirus(pkg) && !isSafe(pkg) && !Risks.isDailyProtected(this, pkg)) {
        if (autoUninstall) {
          addLog("病毒库命中 + 特权动作(0.5) → 神罚模式，直接卸载: " + pkg);
          uninstallSecurityTarget(pkg);
        } else {
          addLog("病毒库命中 + 特权动作(0.5) → 非自动模式，仅隔离: " + pkg);
          Quarantine.apply(this, pkg, "病毒库命中+特权动作");
        }
        return;
      }
      if (score >= SECURITY_UNINSTALL_HITS) {
        if (autoUninstall) {
          addLog("同一软件 10 分钟内累计 " + score + " 次（含" + source + "），自动卸载: " + pkg);
          uninstallSecurityTarget(pkg);
        } else {
          addLog("同一软件累计 " + score + " 次 → 非自动模式，仅隔离: " + pkg);
          Quarantine.apply(this, pkg, "累计命中");
        }
      }
    } catch (Throwable t) {
      addLog("观察计数异常：" + t);
    }
  }

  private static final java.util.Map<String, java.util.List<Long>> ACTIONS =
      new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * 记录一次实际处置（强杀/冻结/隔离/挂起）。5 分钟内达到 5 次，即使是"神游模式"也直接卸载。
   */
  public static void noteAction(String pkg, String kind) {
    if (pkg == null || pkg.isEmpty()) return;
    LockKillerService s = instance;
    if (s == null) return;
    try {
      if (pkg.equals(s.getPackageName()) || Whitelist.isProtected(s, pkg)) return;
      long now = System.currentTimeMillis();
      java.util.List<Long> list = ACTIONS.get(pkg);
      if (list == null) {
        list = new java.util.ArrayList<>();
        ACTIONS.put(pkg, list);
      }
      synchronized (list) {
        java.util.Iterator<Long> it = list.iterator();
        boolean recent = false;
        while (it.hasNext()) {
          long t = it.next();
          if (now - t > 300000L) it.remove();
          else if (now - t < 30000L) recent = true;
        }
        if (recent) return; // 30 秒内重复处置不重复计数
        list.add(now);
        int n = list.size();
        addLog("处置计数(" + kind + "): " + pkg + " " + n + "/5（5 分钟）");
        boolean autoMode =
            DefenseMode.canAutoUninstall(s);
        boolean lockLike =
            VirusDb.isKnownVirus(pkg) || pkg.toLowerCase().contains(".lock");
        if (n >= 5 && (autoMode || lockLike || s.hasHighPrivilege(pkg))) {
          if (DefenseMode.canAutoUninstall(s)) {
            addLog("5 分钟内处置达 5 次 → 神罚自动卸载: " + pkg);
            s.uninstallSecurityTarget(pkg);
          } else {
            addLog("5 分钟内处置达 5 次 → 神游/非神罚仅隔离: " + pkg);
            Quarantine.apply(s, pkg, "连续处置5次");
          }
        }
      }
    } catch (Throwable ignored) {}
  }

  /** 供 PrivilegeMonitor / Gate 模块计数调用。 */
  public static void recordSecurityStrike(String pkg, String source) {
    LockKillerService s = instance;
    if (s == null || pkg == null) return;
    String self = s.getPackageName();
    if (pkg.equals(self) || pkg.startsWith(self + ":")) return;
    s.recordExternalStrike(pkg, source);
  }

  private void recordExternalStrike(String pkg, String source) {
    try {
      if (isSafe(pkg) || Whitelist.isProtected(this, pkg)) {
        addLog("白名单硬保护，跳过自动反制计数: " + pkg + " (" + source + ")");
        return;
      }
      int n = recordSecurityHit(pkg);
      double score = securityScore(pkg);
      addLog(source + " +1: " + pkg + " (累计 " + score + ")");
      if (VirusDb.isKnownVirus(pkg) && !isSafe(pkg) && !Risks.isDailyProtected(this, pkg)) {
        if (DefenseMode.canAutoUninstall(this)) {
          addLog("病毒库命中 + 特权动作(≥1) → 神罚自动卸载: " + pkg);
          uninstallSecurityTarget(pkg);
        } else {
          addLog("病毒库命中 + 特权动作(≥1) → 神游/非神罚仅隔离: " + pkg);
          Quarantine.apply(this, pkg, "病毒库命中+特权动作");
        }
        return;
      }
      if (score >= SECURITY_UNINSTALL_HITS) {
        if (DefenseMode.canAutoUninstall(this)) {
          addLog("同一软件 10 分钟内累计 " + score + " 次（含" + source + "），自动卸载: " + pkg);
          uninstallSecurityTarget(pkg);
        } else if (VirusDb.isKnownVirus(pkg) || pkg.toLowerCase().contains(".lock")
            || hasHighPrivilege(pkg) || isAutoProtectTarget(pkg)) {
          addLog("累计 " + score + " 次（高危权限/霸屏特征）→ 隔离: " + pkg);
          Quarantine.apply(this, pkg, "累计命中");
        } else {
          addLog("累计 " + score + " 次 → 仅观察: " + pkg);
        }
      }
    } catch (Throwable t) {
      addLog("安全计数异常：" + t);
    }
  }

  private void uninstallSecurityTarget(final String pkg) {
    uninstallSecurityTarget(pkg, "auto");
  }

  /**
   * 自动卸载唯一入口：神游/神陨绝不自动卸载（硬闸门 → 神游引擎）；
   * 神罚模式必须经 PunishJudge 识别确认（防误伤），通过后走统一通用卸载。
   */
  private void uninstallSecurityTarget(final String pkg, final String source) {
    if (isSafe(pkg) || Risks.isDailyProtected(this, pkg)) {
      addLog("达到阈值，但目标是白名单/系统/日常，拒绝卸载: " + pkg);
      return;
    }
    if (!DefenseMode.canAutoUninstall(this)) {
      addLog("神游/非神罚模式：拒绝自动卸载，转入神游引擎: " + pkg);
      IsolationEngine.isolate(this, pkg, "神游模式隔离");
      return;
    }
    if (!Shell.available()) {
      if (Cap.mustUseA11y(this)) {
        addLog("无 Shell 通道：打开系统卸载框（无障碍代点）: " + pkg);
        A11yUninstaller.request(this, pkg);
        return;
      }
      addLog("没有 Shell 通道，无法卸载: " + pkg);
      return;
    }
    PunishJudge.Decision d = PunishJudge.judge(this, pkg, source);
    if (!d.allow) {
      addLog("神罚识别[" + source + "]：" + d.reason + " → 先隔离/观察: " + pkg);
      IsolationEngine.isolate(this, pkg, "神罚识别未确认");
      return;
    }
    addLog("神罚引擎[" + source + "]：识别通过(" + d.reason + ") → 通用卸载 " + pkg);
    UninstallFlow.run(this, pkg, pkg);
  }

  private void declineSuspectAsk(String pkg) {
    try {
      this.suppressAskPkg = pkg;
      this.suppressAskAt = System.currentTimeMillis();
      addLog("用户选择稍后再说，30 秒内不再提示: " + pkg);
    } catch (Throwable ignored) {
    }
    closeSuspectAsk();
  }

  public void closeSuspectAsk() {
    try {
      this.handler.removeCallbacks(this.askAutoClose);
    } catch (Throwable ignored) {
    }
    try {
      LinearLayout linearLayout = this.askOverlay;
      if (linearLayout != null && this.windowManager != null && linearLayout.isAttachedToWindow()) {
        this.windowManager.removeView(this.askOverlay);
      }
    } catch (Throwable unused) {
    }
    this.askOverlay = null;
    this.askShownPkg = null;
  }

  private static volatile List<Entry> collectCache;
  private static volatile long collectCacheAt;

  private static final java.util.concurrent.atomic.AtomicBoolean collectRefreshing =
      new java.util.concurrent.atomic.AtomicBoolean(false);
  private static final Object ENTRY_REFRESH_LOCK = new Object();
  private static volatile long refreshSeq = 0L;

  public static List<Entry> collectAll(Context context) {
    long now = System.currentTimeMillis();
    List<Entry> cached = collectCache;
    if (cached != null && now - collectCacheAt < 60000L) {
      return new ArrayList<Entry>(cached);
    }
    List<Entry> disk = readEntryCache(context);
    if (!disk.isEmpty()) {
      collectCache = disk;
      collectCacheAt = now;
      addLog("应用列表磁盘缓存命中：" + disk.size() + " 个");
      triggerEntryRefresh(context.getApplicationContext());
      return new ArrayList<Entry>(disk);
    }
    if (collectRefreshing.compareAndSet(false, true)) {
      try {
        return refreshEntriesBlocking(context);
      } catch (Throwable ignored) {
      } finally {
        collectRefreshing.set(false);
      }
    }
    List<Entry> stale = collectCache;
    return stale != null ? new ArrayList<Entry>(stale) : new ArrayList<Entry>();
  }

  /** 面板强制刷新使用：忽略缓存，等一次真实扫描完成（并发刷新时等待已有刷新）。 */
  public static List<Entry> collectAllFresh(Context context) {
    if (context == null) return new ArrayList<Entry>();
    long seq = refreshSeq;
    try {
      if (collectRefreshing.compareAndSet(false, true)) {
        try {
          return refreshEntriesBlocking(context);
        } finally {
          collectRefreshing.set(false);
        }
      }
      long deadline = System.currentTimeMillis() + 8000L;
      while (collectRefreshing.get() && System.currentTimeMillis() < deadline) {
        try {
          Thread.sleep(25L);
        } catch (Throwable ignored) {
        }
      }
      if (refreshSeq != seq && collectCache != null) {
        return new ArrayList<Entry>(collectCache);
      }
      if (collectRefreshing.compareAndSet(false, true)) {
        try {
          return refreshEntriesBlocking(context);
        } finally {
          collectRefreshing.set(false);
        }
      }
    } catch (Throwable ignored) {
    }
    List<Entry> cached = collectCache;
    return cached != null ? new ArrayList<Entry>(cached) : new ArrayList<Entry>();
  }

  private static List<Entry> refreshEntriesBlocking(Context context) {
    synchronized (ENTRY_REFRESH_LOCK) {
      long t0 = System.currentTimeMillis();
      List<Entry> fresh = collectAllSlow(context);
      long now = System.currentTimeMillis();
      collectCache = fresh;
      collectCacheAt = now;
      cacheEntries = fresh;
      cacheEntriesAt = now;
      refreshSeq++;
      writeEntryCache(context, fresh);
      android.util.Log.i(
          "LKKiller", "entries refresh ms=" + (now - t0) + " n=" + fresh.size());
      return fresh;
    }
  }

  private static void triggerEntryRefresh(final Context app) {
    if (!collectRefreshing.compareAndSet(false, true)) return;
    Bg.run(
        "entry-cache-refresh",
        new Runnable() {
          public void run() {
            try {
              refreshEntriesBlocking(app);
            } catch (Throwable ignored) {
            } finally {
              collectRefreshing.set(false);
            }
          }
        });
  }

  /** 安装/卸载/替换/变更广播：清掉两套缓存、后台预热，并让打开中的面板立即重载。 */
  public static void onPackageChanged(Context context) {
    if (context == null) return;
    invalidateEntries();
    invalidateCollectCache();
    try {
      triggerEntryRefresh(context.getApplicationContext());
    } catch (Throwable ignored) {
    }
    try {
      PanelOverlay.refreshIfOpen();
    } catch (Throwable ignored) {
    }
    try {
      HighPermAudit.invalidate();
    } catch (Throwable ignored) {
    }
  }

  private static java.io.File entryCacheFile(Context c) {
    return new java.io.File(c.getFilesDir(), "entries.cache");
  }

  public static List<Entry> readEntryCache(Context c) {
    ArrayList<Entry> out = new ArrayList<>();
    try {
      java.io.File f = entryCacheFile(c);
      if (!f.exists() || f.length() > 262144L) return out;
      java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
      String line;
      while ((line = r.readLine()) != null) {
        String[] p = line.split("\t", -1);
        if (p.length < 3 || p[0].isEmpty()) continue;
        // 不在面板加载线程做 PackageManager 校验（MIUI 上可能阻塞几十秒）；缓存刷新会移除幽灵条目
        Entry e = new Entry();
        e.pkg = p[0];
        e.label = p[1];
        e.system = "1".equals(p[2]);
        if (p.length >= 10) {
          e.root = "1".equals(p[3]);
          e.shizuku = "1".equals(p[4]);
          e.accessibility = "1".equals(p[5]);
          e.overlay = "1".equals(p[6]);
          e.accOn = "1".equals(p[7]);
          try { e.score = Integer.parseInt(p[8]); } catch (Throwable ignored) {}
          e.whitelist = "1".equals(p[9]);
        }
        out.add(e);
      }
      r.close();
    } catch (Throwable ignored) {}
    return out;
  }

  private static void writeEntryCache(Context c, List<Entry> list) {
    try {
      java.io.File f = entryCacheFile(c);
      java.io.FileWriter w = new java.io.FileWriter(f, false);
      for (Entry e : list) {
        if (e == null || e.pkg == null) continue;
        w.write(e.pkg + "\t" + (e.label == null ? e.pkg : e.label.replace("\t", " ")) + "\t"
            + (e.system ? "1" : "0") + "\t" + (e.root ? "1" : "0") + "\t"
            + (e.shizuku ? "1" : "0") + "\t" + (e.accessibility ? "1" : "0") + "\t"
            + (e.overlay ? "1" : "0") + "\t" + (e.accOn ? "1" : "0") + "\t"
            + e.score + "\t" + (e.whitelist ? "1" : "0") + "\n");
      }
      w.close();
    } catch (Throwable ignored) {}
  }

  public static synchronized void invalidateCollectCache() {
    collectCache = null;
    collectCacheAt = 0L;
    cacheEntries = null;
    cacheEntriesAt = 0L;
  }

  private static List<Entry> collectAllSlow(Context context) {
    List<ResolveInfo> arrayList;
    Iterator<ResolveInfo> it;
    PackageManager packageManager = context.getPackageManager();
    // 全量 getInstalledPackages 在 HyperOS 上很慢，只查一次复用（旧代码查了两次）
    java.util.List<android.content.pm.PackageInfo> installedPkgs = null;
    try {
      installedPkgs = packageManager.getInstalledPackages(0);
    } catch (Throwable ignored) {
      installedPkgs = new java.util.ArrayList<>();
    }
    if (installedPkgs == null) installedPkgs = new java.util.ArrayList<>();
    HashSet userWl =
        new HashSet(
            context.getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
    HashSet builtinWl = new HashSet();
    for (String e : Whitelist.ESSENTIALS) builtinWl.add(e);
    HashSet hashSet = new HashSet(userWl);
    for (String e : Whitelist.ESSENTIALS) hashSet.add(e);
    hashSet.add(context.getPackageName());
    Set<String> setAccessibilityCapable = Risks.accessibilityCapable(context);
    Set<String> setAccessibilityPackages = Risks.accessibilityPackages(context);
    ArrayList arrayList2 = new ArrayList();
    Intent intent = new Intent("android.intent.action.MAIN");
    intent.addCategory("android.intent.category.LAUNCHER");
    try {
      arrayList = packageManager.queryIntentActivities(intent, 0);
      it = arrayList.iterator();
      while (true) {
        if (!it.hasNext()) {
          break;
        }
        ResolveInfo next = it.next();
        String str = next.activityInfo.packageName;
        if (!str.equals(context.getPackageName())
            && (!hashSet.contains(str) || userWl.contains(str) || builtinWl.contains(str))) {
          Entry entry = new Entry();
          entry.pkg = str;
          try {
            entry.label = next.loadLabel(packageManager).toString();
          } catch (Exception unused) {
            entry.label = str;
          }
          // 图标懒加载：枚举阶段不取 Drawable，面板/应用状态各自按需加载
          ApplicationInfo applicationInfo =
              next.activityInfo != null ? next.activityInfo.applicationInfo : null;
          entry.system =
              (applicationInfo == null || (applicationInfo.flags & 1) == 0) ? false : true;
          entry.whitelist = userWl.contains(str);
          entry.builtin = builtinWl.contains(str) && !userWl.contains(str);
          int i = applicationInfo != null ? applicationInfo.uid : -1;
          entry.accessibility = setAccessibilityCapable.contains(str);
          entry.accOn = setAccessibilityPackages.contains(str);
          entry.overlay = Risks.hasOverlay(context, str, i);
          entry.shizuku = Risks.usesShizuku(packageManager, str);
          entry.root = Risks.looksRoot(str);
          entry.settingWriter = Risks.canWriteSecureSettings(packageManager, str);
          entry.score =
              Risks.score(entry.root, entry.shizuku, entry.accessibility, entry.overlay)
                  + (entry.settingWriter ? 5 : 0);
          arrayList2.add(entry);
        }
      }
    } catch (Exception unused3) {
      arrayList = new ArrayList<>();
    }
    it = arrayList.iterator();
    HashSet hashSet2 = new HashSet();
    Iterator it2 = arrayList2.iterator();
    while (it2.hasNext()) {
      hashSet2.add(((Entry) it2.next()).pkg);
    }
    for (String str2 : setAccessibilityCapable) {
      if (!hashSet2.contains(str2)
          && !str2.equals(context.getPackageName())
          && (!hashSet.contains(str2) || userWl.contains(str2) || builtinWl.contains(str2))) {
        try {
          ApplicationInfo applicationInfo2 = packageManager.getApplicationInfo(str2, 0);
          if (applicationInfo2 != null && (applicationInfo2.flags & 129) == 0) {
            Entry entry2 = new Entry();
            entry2.pkg = str2;
            try {
              entry2.label = packageManager.getApplicationLabel(applicationInfo2).toString();
            } catch (Throwable unused4) {
              entry2.label = str2;
            }

            entry2.accessibility = true;
            entry2.whitelist = userWl.contains(str2);
            entry2.builtin = builtinWl.contains(str2) && !userWl.contains(str2);
            entry2.accOn = setAccessibilityPackages.contains(str2);
            entry2.shizuku = Risks.usesShizuku(packageManager, str2);
            entry2.root = Risks.looksRoot(str2);
            entry2.overlay = Risks.hasOverlay(context, str2, applicationInfo2.uid);
            entry2.settingWriter = Risks.canWriteSecureSettings(packageManager, str2);
            entry2.score =
                Risks.score(entry2.root, entry2.shizuku, entry2.accessibility, entry2.overlay)
                    + (entry2.settingWriter ? 5 : 0);
            arrayList2.add(entry2);
          }
        } catch (Throwable unused6) {
        }
      }
    }
    // Android 11 包可见性可能挡住无启动图标插件；直接读 PackageManager 补全第三方应用，
    // 不再用 root shell 的 pm list packages -3（MIUI 上可能阻塞 20~30 秒）。
    try {
      for (android.content.pm.PackageInfo pi : installedPkgs) {
        if (pi == null || pi.applicationInfo == null || pi.packageName == null) continue;
        ApplicationInfo ai = pi.applicationInfo;
        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
        String p = pi.packageName;
        if (p.length() == 0
            || hashSet2.contains(p)
            || p.equals(context.getPackageName())
            || (hashSet.contains(p) && !userWl.contains(p) && !builtinWl.contains(p))) continue;
        Entry e = new Entry();
        e.pkg = p;
        try {
          e.label = packageManager.getApplicationLabel(ai).toString();
        } catch (Throwable t) {
          e.label = p;
        }
        e.whitelist = userWl.contains(p);
        e.builtin = builtinWl.contains(p) && !userWl.contains(p);
        e.accessibility = setAccessibilityCapable.contains(p);
        e.accOn = setAccessibilityPackages.contains(p);
        e.overlay = Risks.hasOverlay(context, p, ai.uid);
        e.shizuku = Risks.usesShizuku(packageManager, p);
        e.root = Risks.looksRoot(p);
        e.settingWriter = Risks.canWriteSecureSettings(packageManager, p);
        e.score =
            Risks.score(e.root, e.shizuku, e.accessibility, e.overlay)
                + (e.settingWriter ? 5 : 0);
        arrayList2.add(e);
        hashSet2.add(p);
      }
    } catch (Throwable ignored) {
    }

    // 无启动图标的应用也可能是有设备管理员/锁机能力的插件，补进处置列表
    try {
      for (android.content.pm.PackageInfo pi : installedPkgs) {
        if (pi == null || pi.applicationInfo == null) continue;
        String p = pi.packageName;
        if (p == null || hashSet2.contains(p) || p.equals(context.getPackageName())) continue;
        if ((pi.applicationInfo.flags & 129) != 0) continue;
        if (hashSet.contains(p) && !userWl.contains(p) && !builtinWl.contains(p)) continue;
        if (!AdminRemover.isAdminActive(context, p) && !PrivilegeMonitor.isLockApp(context, p))
          continue;
        Entry e = new Entry();
        e.pkg = p;
        try {
          e.label = packageManager.getApplicationLabel(pi.applicationInfo).toString();
        } catch (Throwable t) {
          e.label = p;
        }
        try {
        } catch (Throwable ignored) {
        }
        e.whitelist = userWl.contains(p);
        e.builtin = builtinWl.contains(p) && !userWl.contains(p);
        e.accessibility = setAccessibilityCapable.contains(p);
        e.accOn = setAccessibilityPackages.contains(p);
        e.overlay = Risks.hasOverlay(context, p, pi.applicationInfo.uid);
        e.shizuku = Risks.usesShizuku(packageManager, p);
        e.root = Risks.looksRoot(p);
        e.settingWriter = Risks.canWriteSecureSettings(packageManager, p);
        e.score =
            Risks.score(e.root, e.shizuku, e.accessibility, e.overlay) + (e.settingWriter ? 5 : 0);
        arrayList2.add(e);
        hashSet2.add(p);
      }
    } catch (Throwable ignored) {
    }

    Collections.sort(
        arrayList2,
        new Comparator<Entry>() {
          @Override // java.util.Comparator
          public int compare(Entry entry3, Entry entry4) {
            int i2;
            int i3 = 0;
            if (entry3.accessibility) {
              i2 = entry3.system ? 1 : 0;
            } else {
              i2 = 2;
            }
            if (!entry4.accessibility) {
              i3 = 2;
            } else if (entry4.system) {
              i3 = 1;
            }
            if (i2 != i3) {
              return i2 - i3;
            }
            if (entry3.score != entry4.score) {
              return entry4.score - entry3.score;
            }
            if (entry3.system != entry4.system) {
              return entry3.system ? 1 : -1;
            }
            return entry3.label.compareToIgnoreCase(entry4.label);
          }
        });
    // v11.3：补充没有 launcher 图标的第三方应用（含被禁用/隐藏的），避免"扫不出来"
    try {
      java.util.HashSet<String> have = new java.util.HashSet<>();
      for (Object o : arrayList2) {
        Entry e = (Entry) o;
        have.add(e.pkg);
      }
      String out = null;
      if (false) {
        out = "";
      } else {
        // v11.3：直接用 PackageManager 枚举，避免主线程跑 shell 导致 ANR
        StringBuilder sb2 = new StringBuilder();
        try {
          for (android.content.pm.PackageInfo pi : installedPkgs) {
            sb2.append("package:").append(pi.packageName).append('\n');
          }
        } catch (Throwable ignored) {
        }
        out = sb2.toString();
      }
      if (out != null) {
        for (String line : out.split("\n")) {
          String t = line.trim();
          if (!t.startsWith("package:")) continue;
          String pkg = t.substring(8).trim();
          if (pkg.isEmpty() || have.contains(pkg)) continue;
          if (pkg.equals(context.getPackageName())) continue;
          if (pkg.startsWith("com.dsh.") || pkg.contains("dsharness") || pkg.contains("deepseek"))
            continue;
          try {
            ApplicationInfo ai = packageManager.getApplicationInfo(pkg, 0);
            Entry e = new Entry();
            e.pkg = pkg;
            try {
              e.label = ai.loadLabel(packageManager).toString();
            } catch (Throwable t2) {
              e.label = pkg;
            }
            try {
            } catch (Throwable t2) {
            }
            e.system = (ai.flags & 1) != 0;
            e.whitelist = userWl.contains(pkg);
            e.builtin = builtinWl.contains(pkg) && !userWl.contains(pkg);
            e.accessibility = setAccessibilityCapable.contains(pkg);
            e.accOn = setAccessibilityPackages.contains(pkg);
            e.overlay = Risks.hasOverlay(context, pkg, ai.uid);
            arrayList2.add(e);
            have.add(pkg);
          } catch (Throwable ignored) {
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return arrayList2;
  }

  private void collectAllNodes(
      AccessibilityNodeInfo accessibilityNodeInfo, List<AccessibilityNodeInfo> list, int i) {
    if (accessibilityNodeInfo == null || i > 24 || list.size() > 800) {
      return;
    }
    list.add(accessibilityNodeInfo);
    for (int i2 = 0; i2 < accessibilityNodeInfo.getChildCount(); i2++) {
      try {
        collectAllNodes(accessibilityNodeInfo.getChild(i2), list, i + 1);
      } catch (Throwable unused) {
      }
    }
  }

  public List<Entry> collectEntries() {
    List<Entry> list = cacheEntries;
    return (list == null || System.currentTimeMillis() - cacheEntriesAt >= 45000)
        ? collectEntriesFresh()
        : list;
  }

  /** 面板首屏专用：只读内存/磁盘缓存，绝不同步触发 PackageManager 全量扫描。 */
  public List<Entry> peekEntries() {
    List<Entry> list = cacheEntries;
    if (list != null && System.currentTimeMillis() - cacheEntriesAt < 45000) return list;
    try {
      List<Entry> disk = readEntryCache(this);
      if (!disk.isEmpty()) {
        cacheEntries = disk;
        cacheEntriesAt = System.currentTimeMillis();
        return disk;
      }
    } catch (Throwable ignored) {
    }
    return list != null ? list : new ArrayList<>();
  }

  public List<Entry> collectEntriesFresh() {
    List<Entry> listCollectAll = collectAll(this);
    cacheEntries = listCollectAll;
    cacheEntriesAt = System.currentTimeMillis();
    Log.i(TAG, "面板候选=" + listCollectAll.size());
    return listCollectAll;
  }

  /** 面板刷新/打开时的第二阶段：强制真实扫描并同步两套缓存。 */
  public List<Entry> collectEntriesFreshForced() {
    List<Entry> fresh = collectAllFresh(this);
    cacheEntries = fresh;
    cacheEntriesAt = System.currentTimeMillis();
    Log.i(TAG, "面板强制刷新候选=" + fresh.size());
    return fresh;
  }

  public static String currentAppForeground() {
    LockKillerService lockKillerService = instance;
    if (lockKillerService == null) {
      return null;
    }
    return lockKillerService.lastAppForeground != null
        ? lockKillerService.lastAppForeground
        : lockKillerService.lastForeground;
  }

  public void doAction(final Entry entry, int i) {
    final String str;
    String str2;
    if (i == 2) {
      hidePanel();
      UninstallFlow.run(this, entry.pkg, entry.label);
      return;
    }
    if (i == 9) {
      hidePanel();
      if (com.maojieshenyou.app.AdminRemover.isAdminActive(this, entry.pkg)) {
        com.maojieshenyou.app.AdminRemover.request(this, entry.pkg);
        return;
      }
      if (Cap.mustUseA11y(this) || !Shell.available()) {
        A11yUninstaller.request(this, entry.pkg);
        return;
      }
      ForceUninstall.run(this, entry.pkg, entry.label);
      return;
    }
    if (!Shell.available()) {
      Toast.makeText(this, "需要 Shizuku 或 Root 权限，请先到 App 内授权", 1).show();
      addLog("处置失败：无执行通道");
      return;
    }
    if (isSafe(entry.pkg) || Risks.isDailyProtected(this, entry.pkg)) {
      addLog("拒绝处置：白名单/系统保护目标 " + entry.pkg);
      Toast.makeText(this, "白名单/系统应用不处置：" + entry.pkg, Toast.LENGTH_SHORT).show();
      return;
    }
    if (i == 4) {
      int n = recordSecurityHit(entry.pkg);
      double score = securityScore(entry.pkg);
      addLog("强杀流程 +1: " + entry.pkg + " (累计 " + score + ")");
      if (score >= SECURITY_UNINSTALL_HITS
          && DefenseMode.canAutoUninstall(this)) {
        addLog("同一软件 10 分钟内累计 " + score + " 次（含强杀），自动卸载: " + entry.pkg);
        uninstallSecurityTarget(entry.pkg);
        hidePanel();
        return;
      }
      Bg.run("lk-vol-poll", new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  LockKillerService.addLog("强杀流程开始: " + entry.pkg);
                  final String strRunPipeline =
                      Actions.runPipeline(LockKillerService.this, entry.pkg);
                  LockKillerService.this.handler.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          Toast.makeText(LockKillerService.this, strRunPipeline, 1).show();
                          LockKillerService.addLog("强杀完成: " + entry.pkg);
                        }
                      });
                }
              });
      hidePanel();
      return;
    }
    if (i == 0) {
      str = "am force-stop " + entry.pkg;
      str2 = "强制停止";
    } else if (i == 1) {
      str = "pm disable-user " + Platform.userArg() + " " + entry.pkg;
      SelfGuard.markFrozen(this, entry.pkg);
      str2 = "禁用";
    } else if (i == 2) {
      str = "pm uninstall " + Platform.userArg() + " " + entry.pkg;
      str2 = "卸载";
    } else {
      if (i != 5) {
        return;
      }
      str = "pm enable " + Platform.userArg() + " " + entry.pkg;
      SelfGuard.unmarkFrozen(this, entry.pkg);
      str2 = "解冻";
    }
    addLog("执行[" + str2 + "] " + entry.pkg);
    hidePanel();
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                String strRun = Shell.run(str);
                final String strTrim = strRun.trim().isEmpty() ? "已执行完成" : strRun.trim();
                LockKillerService.this.handler.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        Toast.makeText(LockKillerService.this, strTrim, 1).show();
                      }
                    });
              }
            });
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  /** v11.3：由常驻的无障碍服务代发"守护进程"通知，保证通知栏能看到第二条。 */
  private void syncGuardNotification() {
    try {
      boolean alive = false;
      java.io.File[] ps = new java.io.File("/proc").listFiles();
      if (ps != null) {
        for (java.io.File d : ps) {
          String n = d.getName();
          if (n.isEmpty() || !Character.isDigit(n.charAt(0))) continue;
          try {
            java.io.FileInputStream in = new java.io.FileInputStream(new java.io.File(d, "cmdline"));
            byte[] b = new byte[128];
            int k = in.read(b);
            in.close();
            if (k <= 0) continue;
            String cmd = new String(b, 0, k, "UTF-8").replace("\u0000", "").trim();
            if (cmd.equals("com.maojieshenyou.app:guard")) { alive = true; break; }
          } catch (Throwable ignored) {}
        }
      }
      android.app.NotificationManager nm =
          (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
      if (nm == null) return;
      if (alive) {
        android.app.NotificationChannel ch =
            new android.app.NotificationChannel("mk_guard", "神游安全 · 守护进程", 2);
        nm.createNotificationChannel(ch);
        android.app.Notification n =
            new android.app.Notification.Builder(this, "mk_guard")
                .setContentTitle("神游安全 · 守护进程运行中")
                .setContentText("9 秒互拉主进程 · 防强杀")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setOngoing(true)
                .build();
        nm.notify(3, n);
      } else {
        nm.cancel(3);
      }
    } catch (Throwable ignored) {}
  }

  /** v11.3：以 root 身份监听实体音量键（解决 shell 读不到 /dev/input 的问题）。 */
  private static volatile boolean volStarted = false;

  private void startRootVolumeWatcher() {
    try {
      if (volStarted) return;
      // 有 root 就更新/启动 root 音量监听；不再要求当前引擎必须是 Root 通道，
      // 否则切到 Shizuku/无线后旧 volwatch 进程一直跑旧脚本，物理按键时间戳不会更新。
      if (!RootEnv.rootAvailable()) return;
      volStarted = true;
      final String sh =
          "BASE=/data/local/tmp/maopai_lite\n"
              + "VFILE=" + Platform.appDataDir(getPackageName()) + "/files/vol_last\n"
              + "PIDF=$BASE/volwatch.pid\n"
              + "LOCK=$BASE/volwatch.lock\n"
              + "if ! mkdir $LOCK 2>/dev/null; then P=$(cat $PIDF 2>/dev/null); "
              + "[ -n \"$P\" ] && kill -0 $P 2>/dev/null && "
              + "grep -q volwatch /proc/$P/cmdline 2>/dev/null && exit 0; "
              + "rm -rf $LOCK 2>/dev/null; mkdir $LOCK 2>/dev/null || exit 0; fi\n"
              + "echo $$ > $PIDF\n"
              + "trap 'rm -rf $LOCK' EXIT\n"
              + "CNT=0; LAST=0\n"
              + "while :; do\n"
              + "/system/bin/getevent -l 2>>$BASE/volwatch.err | while read -r l; do\n"
              + "  case \"$l\" in\n"
              + "    *KEY_VOLUMEUP*DOWN*|*KEY_VOLUMEDOWN*DOWN*|*0073*00000001*|*0072*00000001*)\n"
              + "      date +%s > \"$VFILE\" 2>/dev/null; chmod 644 \"$VFILE\" 2>/dev/null\n"
              + "      N=$(date +%s); [ $((N-LAST)) -gt 2 ] && CNT=0; CNT=$((CNT+1)); LAST=$N\n"
              + "      if [ $CNT -ge 3 ]; then CNT=0; T=$(cat /proc/1/root" + Platform.appDataDir(getPackageName()) + "/files/lite_token 2>/dev/null); [ -z \"$T\" ] && T=$(cat $BASE/token 2>/dev/null);\n"
              + "        /system/bin/am broadcast -a com.maojieshenyou.app.LITE_TRIGGER --es token \"$T\" --es src volume >/dev/null 2>&1;\n"
              + "      fi ;;\n"
              + "  esac\n"
              + "done\n"
              + "sleep 2\n"
              + "done\n";
      java.io.File f = new java.io.File(getFilesDir(), "volwatch.sh");
      java.io.FileWriter w = new java.io.FileWriter(f, false);
      w.write(sh);
      w.close();
      RootEnv.runRoot(
          "chmod 755 '" + f.getAbsolutePath() + "'; cp -f '" + f.getAbsolutePath()
              + "' /data/local/tmp/maopai_lite/volwatch.sh 2>/dev/null; "
              + "chmod 755 /data/local/tmp/maopai_lite/volwatch.sh 2>/dev/null; "
              + "for p in $(ps -A -o PID,ARGS 2>/dev/null | awk '$2==\"sh\" && ($3==\"/data/local/tmp/maopai_lite/volwatch.sh\" || $3 ~ /\\/files\\/volwatch\\.sh$/) {print $1}'); do kill -9 $p 2>/dev/null; done; "
              + "rm -rf /data/local/tmp/maopai_lite/volwatch.lock /data/local/tmp/maopai_lite/volwatch.pid 2>/dev/null; "
              + "setsid sh '" + f.getAbsolutePath() + "' >/dev/null 2>&1 &");
      addLog("音量键监听：已启动");
    } catch (Throwable ignored) {}
  }

  private final Runnable wpFastTick = new Runnable() {
    public void run() {
      if (destroyed) return;
      try { WallpaperGuard.tick(LockKillerService.this); } catch (Throwable ignored) {}
      if (!destroyed) try { handler.postDelayed(this, 10000L); } catch (Throwable ignored) {}
    }
  };

  private void startWallpaperWatch() {
    try {
      handler.removeCallbacks(wpFastTick);
      handler.postDelayed(wpFastTick, 1500L);
    } catch (Throwable ignored) {}
  }

  private boolean guardProcessAlive() {
    try {
      java.io.File[] ps = new java.io.File("/proc").listFiles();
      if (ps == null) return false;
      for (java.io.File d : ps) {
        String n = d.getName();
        if (n.isEmpty() || !Character.isDigit(n.charAt(0))) continue;
        try {
          java.io.FileInputStream in = new java.io.FileInputStream(new java.io.File(d, "cmdline"));
          byte[] b = new byte[128];
          int k = in.read(b);
          in.close();
          if (k <= 0) continue;
          String cmd = new String(b, 0, k, "UTF-8").replace("\u0000", "").trim();
          if (cmd.equals("com.maojieshenyou.app:guard")) return true;
        } catch (Throwable ignored) {}
      }
    } catch (Throwable ignored) {}
    return false;
  }

  public void ensureGuardAlive() {
    if (guardProcessAlive()) return; // 进程已在时不再重复 startForegroundService/onStartCommand
    try {
      Intent intent = new Intent(this, (Class<?>) GuardService.class);
      if (Build.VERSION.SDK_INT >= 26) {
        startForegroundService(intent);
      } else {
        startService(intent);
      }
    } catch (Throwable unused) {
    }
  }

  public static void invalidateEntries() {
    cacheEntries = null;
    cacheEntriesAt = 0L;
    collectCache = null;
    collectCacheAt = 0L;
  }

  public boolean isAutoProtectTarget(String str) {
    try {
      if (VirusDb.isTrusted(str)) {
        return false;
      }
      if (VirusDb.isKnownVirus(str)) {
        return true;
      }
      PackageManager pm = getPackageManager();
      int score = 0;
      boolean a11y = Risks.accessibilityPackages(this).contains(str);
      boolean overlay = Risks.hasOverlay(this, str, Risks.uid(pm, str));
      boolean install = Risks.hasPermission(pm, str, "android.permission.REQUEST_INSTALL_PACKAGES");
      boolean shizuku = Risks.usesShizuku(pm, str);
      if (a11y) score += 1;
      if (overlay) score += 1;
      if (install) score += 1;
      if (shizuku) score += 2;

      // v11.3：自动防护只盯真正能劫持的应用（无障碍/病毒/锁机特征）；
      // 普通商店应用即使有"安装应用/悬浮窗"权限也不自动处置，交给面板手动处理
      String lowPkg = str.toLowerCase();
      if (!a11y
          && !VirusDb.isKnownVirus(str)
          && !lowPkg.contains(".lock")
          && !lowPkg.contains("locks")) {
        return false;
      }

      // v11.3 评分 2.0：近期重复命中加权 + 新装应用加权 + 时间衰减
      long nowS = System.currentTimeMillis();
      long lastHit = getSharedPreferences("lk_prefs", 0).getLong("risk_" + str, 0L);
      if (lastHit > 0) {
        long age = nowS - lastHit;
        if (age < 10 * 60 * 1000L) score += 2;
        else if (age < 60 * 60 * 1000L) score += 1;
      }
      try {
        long first = pm.getPackageInfo(str, 0).firstInstallTime;
        if (nowS - first < 24 * 3600 * 1000L) score += 1;
      } catch (Throwable ignored) {
      }

      String installer = null;
      try {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
          installer = pm.getInstallSourceInfo(str).getInstallingPackageName();
        } else {
          installer = pm.getInstallerPackageName(str);
        }
      } catch (Throwable ignored) {
      }
      boolean sideload =
          installer == null
              || installer.isEmpty()
              || "com.android.packageinstaller".equals(installer)
              || "com.google.android.packageinstaller".equals(installer)
              || "com.miui.packageinstaller".equals(installer);
      if (sideload) score += 2;

      boolean fromStore =
          installer != null
              && (installer.contains("vending")
                  || installer.contains("xiaomi.market")
                  || installer.contains("appmarket")
                  || installer.contains("appstore")
                  || installer.contains("qqdownloader")
                  || installer.contains("market"));

      // v11.3 降误伤：商店安装的正常应用，除非拿到 4 分，否则不自动处置
      if (fromStore) return score >= 4;
      return score >= 3;
    } catch (Throwable unused) {
    }
    return false;
  }

  private static volatile boolean selfForeground = false;

  public boolean isBallEnabled() {
    return getSharedPreferences("lk_prefs", 0).getBoolean("ball", true);
  }

  public static String getPanelTargetFallback() {
    try {
      LockKillerService s = instance;
      if (s == null) return null;
      String fg = s.lastAppForeground;
      if (fg == null || fg.equals(s.getPackageName())) fg = s.lastForeground;
      return fg;
    } catch (Throwable t) {
      return null;
    }
  }

  public static boolean isPanelOpen() {
    LockKillerService lockKillerService = instance;
    return lockKillerService != null
        && (lockKillerService.panelSuppress || lockKillerService.panelShown);
  }

  public boolean isProtectOn() {
    return getSharedPreferences("lk_prefs", 0).getBoolean("protect", false);
  }

  public boolean isSafe(String str) {
    if (str != null
        && !str.equals(getPackageName())
        && !VirusDb.isTrusted(str)
        && !str.equals("com.dsh.client")
        && !str.equals("com.dsharnessmobile.shell")
        && !str.equals("com.local.deepseekshell.offline")
        && !str.equals("com.android.systemui")
        && !str.equals("com.android.settings")
        && !str.equals("android")) {
      try {
        if ((getPackageManager().getApplicationInfo(str, 0).flags & 1) != 0) {
          return true;
        }
        return whitelist().contains(str);
      } catch (PackageManager.NameNotFoundException unused) {
      }
    }
    return true;
  }

  public static String levelDesc(int i) {
    int iMax = Math.max(1, Math.min(10, i));
    if (iMax <= 2) {
      return "很轻，容易误触";
    }
    if (iMax <= 4) {
      return "偏灵敏";
    }
    if (iMax <= 6) {
      return "适中（推荐）";
    }
    return iMax <= 8 ? "偏重，需要明显摇" : "很重，要用力甩";
  }

  private LinearLayout makeCard(String str) {
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setColor(-1);
    gradientDrawable.setCornerRadius(dp(8));
    linearLayout.setBackground(gradientDrawable);
    linearLayout.setPadding(dp(14), dp(14), dp(14), dp(14));
    linearLayout.setClickable(true);
    TextView textView = new TextView(this);
    textView.setText(str);
    textView.setTextSize(15.0f);
    textView.setTextColor(-16777216);
    textView.setPadding(0, 0, 0, dp(8));
    linearLayout.addView(textView);
    return linearLayout;
  }

  private View makeCell(final Entry entry) {
    int color;
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setGravity(1);
    linearLayout.setPadding(dp(3), dp(6), dp(3), dp(6));
    boolean z = entry.accessibility || entry.score > 0;
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(10));
    gradientDrawable.setColor(Color.parseColor(z ? "#FFEBEE" : "#F7F7F7"));
    int iDp = entry.accessibility ? dp(2) : dp(1);
    if (z) {
      color = Color.parseColor(entry.accessibility ? "#C62828" : "#EF9A9A");
    } else {
      color = Color.parseColor("#E0E0E0");
    }
    gradientDrawable.setStroke(iDp, color);
    linearLayout.setBackground(gradientDrawable);
    ImageView imageView = new ImageView(this);
    if (entry.icon != null) {
      imageView.setImageDrawable(entry.icon);
    } else {
      imageView.setImageResource(R.mipmap.ic_launcher);
    }
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(44), dp(44));
    layoutParams.gravity = 1;
    linearLayout.addView(imageView, layoutParams);
    TextView textView = new TextView(this);
    textView.setText(entry.label);
    textView.setTextSize(9.0f);
    textView.setMaxLines(1);
    textView.setEllipsize(TextUtils.TruncateAt.END);
    textView.setGravity(17);
    textView.setTextColor(z ? Color.parseColor("#C62828") : Color.parseColor("#333333"));
    LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
    layoutParams2.topMargin = dp(2);
    linearLayout.addView(textView, layoutParams2);
    String strBadges =
        Risks.badges(
            entry.root,
            entry.shizuku,
            entry.accessibility,
            entry.overlay,
            entry.accOn,
            entry.settingWriter);
    if (!strBadges.isEmpty() && (entry.accessibility || entry.score > 0)) {
      TextView textView2 = new TextView(this);
      textView2.setText(strBadges.replace(" ", ""));
      textView2.setTextSize(8.0f);
      textView2.setTextColor(Color.parseColor("#C62828"));
      textView2.setGravity(17);
      linearLayout.addView(textView2);
    }
    linearLayout.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.buzz(12);
            LockKillerService.this.showActionPanel(entry);
          }
        });
    return linearLayout;
  }

  private LinearLayout makeGrid(List<Entry> list) {
    int i;
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    int i2 =
        ((int)
                    (((float) getResources().getDisplayMetrics().widthPixels)
                        / getResources().getDisplayMetrics().density))
                >= 420
            ? 5
            : 4;
    int i3 = 0;
    while (i3 < list.size()) {
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(0);
      int i4 = i3;
      i = Math.min(i3 + i2, list.size());
      for (; i4 < i; i4++) {
        linearLayout2.addView(makeCell(list.get(i4)), new LinearLayout.LayoutParams(0, -2, 1.0f));
      }
      linearLayout.addView(linearLayout2);
      i3 = i;
    }
    return linearLayout;
  }

  private LinearLayout makeRow(final Entry entry) {
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(0);
    linearLayout.setGravity(16);
    linearLayout.setPadding(0, dp(8), 0, dp(8));
    TextView textView = new TextView(this);
    String strBadges =
        Risks.badges(
            entry.root,
            entry.shizuku,
            entry.accessibility,
            entry.overlay,
            entry.accOn,
            entry.settingWriter);
    String str = "";
    String str2 = entry.system ? "[系统] " : "";
    StringBuilder sb = new StringBuilder();
    sb.append(str2);
    sb.append(entry.label);
    sb.append("\n");
    sb.append(entry.pkg);
    if (!strBadges.isEmpty()) {
      str = "  " + strBadges;
    }
    sb.append(str);
    textView.setText(sb.toString());
    textView.setTextSize(12.0f);
    textView.setTextColor(
        Color.parseColor((entry.accessibility || entry.score > 0) ? "#C62828" : "#333333"));
    linearLayout.addView(textView, new LinearLayout.LayoutParams(0, -2, 1.0f));
    TextView textView2 = new TextView(this);
    textView2.setText("处置 ›");
    textView2.setTextSize(12.0f);
    textView2.setTextColor(Color.parseColor("#1565C0"));
    textView2.setPadding(dp(8), 0, 0, 0);
    linearLayout.addView(textView2);
    linearLayout.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.showActionPanel(entry);
          }
        });
    return linearLayout;
  }

  public boolean masterOn() {
    long jCurrentTimeMillis = System.currentTimeMillis();
    if (jCurrentTimeMillis - this.masterAt > 5000) {
      this.masterAt = jCurrentTimeMillis;
      this.masterCached = Master.isOn(this);
    }
    return this.masterCached;
  }

  public long nextGuardDelay() {
    try {
      PowerManager powerManager = (PowerManager) getSystemService("power");
      boolean z = powerManager == null || powerManager.isInteractive();
      long jCurrentTimeMillis = System.currentTimeMillis() - this.lastFgChangeAt;
      if (z) {
        return (jCurrentTimeMillis < KeepAlive.EXACT_INTERVAL || this.panelSuppress)
            ? 8000L
            : 15000L;
      }
      return 45000L;
    } catch (Throwable unused) {
      return 12000L;
    }
  }

  private static String nodeText(AccessibilityNodeInfo accessibilityNodeInfo) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 4 && accessibilityNodeInfo != null; i++) {
      if (accessibilityNodeInfo.getText() != null) {
        sb.append(accessibilityNodeInfo.getText());
        sb.append(' ');
      }
      if (accessibilityNodeInfo.getContentDescription() != null) {
        sb.append(accessibilityNodeInfo.getContentDescription());
        sb.append(' ');
      }
      try {
        accessibilityNodeInfo = accessibilityNodeInfo.getParent();
      } catch (Throwable unused) {
      }
    }
    return sb.toString();
  }

  private volatile boolean volPollBusy = false;

  public void pollVolume() {
    if (volPollBusy) return;
    volPollBusy = true;
    Bg.run("lk-vol-poll-hb", 
            new Runnable() {
              public void run() {
                try {
                  pollVolumeBg();
                } catch (Throwable ignored) {
                } finally {
                  volPollBusy = false;
                }
              }
            });
  }

  private void pollVolumeBg() {
    try {
      AudioManager audioManager = (AudioManager) getSystemService("audio");
      if (audioManager == null) {
        return;
      }
      int streamVolume = audioManager.getStreamVolume(3);
      int i = this.lastMusicVol;
      if (i >= 0 && streamVolume != i) {
        Log.i(TAG, "轮询发现音量变化 " + this.lastMusicVol + " -> " + streamVolume);
        checkVolumeChange("轮询");
      }
      this.lastMusicVol = streamVolume;
    } catch (Throwable unused) {
    }
  }

  private boolean powerOn() {
    return getSharedPreferences("lk_prefs", 0).getBoolean("power_trigger", true);
  }

  /** 安全护盾日志：只留守护/门禁/哨兵/强杀/隔离等自身相关事件。 */
  private static final java.util.ArrayDeque<String> SHIELD_LOGS = new java.util.ArrayDeque<>();

  private static boolean isShieldLog(String m) {
    if (m == null) return false;
    String[] keys = {
      "守护", "门禁", "哨兵", "自愈", "面板", "强杀", "冻结", "卸载", "隔离",
      "壁纸", "日志链", "健康自检", "执行通道", "音量", "主进程", "guard", "gate", "lite",
      "无障碍", "签名", "自保护", "休眠", "唤醒", "处置",
      "病毒", "病毒库", "扫描", "查杀", "威胁"
    };
    for (String k : keys) if (m.contains(k)) return true;
    return false;
  }

  private static boolean isDeletedLog(String m) {
    return m != null && m.contains("游龙安全护盾已移出黑名单");
  }

  public static List<String> readShieldLogs() {
    ArrayList out;
    synchronized (SHIELD_LOGS) {
      out = new ArrayList();
      for (Object o : SHIELD_LOGS) {
        if (!isDeletedLog(String.valueOf(o))) out.add(o);
      }
    }
    if (out.isEmpty()) {
      mergeLogsFromFile();
      synchronized (SHIELD_LOGS) {
        out = new ArrayList();
        for (Object o : SHIELD_LOGS) {
          if (!isDeletedLog(String.valueOf(o))) out.add(o);
        }
      }
    }
    return out;
  }

  public static List<String> readLogs() {
    // v11.3：只读内存，绝不在 UI 线程碰磁盘（之前每秒读 256KB 文件会卡出 ANR）
    ArrayList out;
    ArrayDeque<String> arrayDeque = LOGS;
    synchronized (arrayDeque) {
      out = new ArrayList();
      for (Object o : arrayDeque) {
        if (!isDeletedLog(String.valueOf(o))) out.add(o);
      }
    }
    if (out.isEmpty()) {
      mergeLogsFromFile();
      synchronized (arrayDeque) {
        out = new ArrayList();
        for (Object o : arrayDeque) {
          if (!isDeletedLog(String.valueOf(o))) out.add(o);
        }
      }
    }
    return out;
  }

  /** 后台线程调用：把文件里别的进程写的日志并回内存，避免 UI 线程做磁盘 IO */
  public static void mergeLogsFromFile() {
    try {
      java.io.File f = opLogFile();
      if (f == null || !f.exists()) return;
      ArrayList<String> tail = new ArrayList<>();
      java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
      String l;
      while ((l = r.readLine()) != null) {
        if (l.trim().length() > 0) {
          if (isDeletedLog(l)) continue;
          tail.add(l);
          if (isShieldLog(l)) {
            synchronized (SHIELD_LOGS) {
              if (!SHIELD_LOGS.contains(l)) {
                SHIELD_LOGS.addLast(l);
                while (SHIELD_LOGS.size() > 400) SHIELD_LOGS.removeFirst();
              }
            }
          }
        }
      }
      r.close();
      int from = Math.max(0, tail.size() - 400);
      ArrayDeque<String> arrayDeque = LOGS;
      java.util.HashSet<String> have = new java.util.HashSet<>(arrayDeque);
      synchronized (arrayDeque) {
        for (int i = from; i < tail.size(); i++) {
          String line = tail.get(i);
          if (have.add(line)) arrayDeque.addFirst(line);
        }
        while (arrayDeque.size() > 600) arrayDeque.removeLast();
      }
    } catch (Throwable ignored) {
    }
  }

  private void registerHideBall() {
    try {
      if (this.hideBallReceiver != null) {
        return;
      }
      BroadcastReceiver broadcastReceiver =
          new BroadcastReceiver() {
            @Override // android.content.BroadcastReceiver
            public void onReceive(Context context, Intent intent) {
              LockKillerService.this.removeBallWindow();
              Log.i(LockKillerService.TAG, "收到休眠广播，已收球");
            }
          };
      this.hideBallReceiver = broadcastReceiver;
      Compat.registerInternal(
          this, broadcastReceiver, new IntentFilter("com.maojieshenyou.app.HIDE_BALL"));
    } catch (Throwable unused) {
    }
  }

  private void registerTimeTick() {
    try {
      if (this.tickReceiver != null) {
        return;
      }
      BroadcastReceiver broadcastReceiver =
          new BroadcastReceiver() {
            @Override // android.content.BroadcastReceiver
            public void onReceive(Context context, Intent intent) {
              LockKillerService.access$3208(LockKillerService.this);
              if (LockKillerService.this.tickCount <= 3
                  || LockKillerService.this.tickCount % 10 == 0) {
                Log.i(
                    LockKillerService.TAG,
                    "TIME_TICK #" + LockKillerService.this.tickCount + "（心跳正常）");
              }
              KeepAlive.armExact(LockKillerService.this, KeepAlive.EXACT_INTERVAL, 0);
              LockKillerService.this.ensureGuardAlive();
              try {
                LockKillerService.this.closeShieldIfTargetGone();
              } catch (Throwable ignored) {
              }
              final Context appCtx =
                  context == null ? LockKillerService.this : context.getApplicationContext();
              Bg.run("lk-defense-tick", 
                      new Runnable() {
                        public void run() {
                          try {
                            com.maojieshenyou.app.defense.CounterBootstrap.tick(appCtx);
                          } catch (Throwable ignored) {
                          }
                        }
                      });
            }
          };
      this.tickReceiver = broadcastReceiver;
      Compat.registerSystem(
          this, broadcastReceiver, new IntentFilter("android.intent.action.TIME_TICK"));
      Log.i(TAG, "TIME_TICK 已注册（每分钟续命）");
    } catch (Throwable th) {
      Log.w(TAG, "TIME_TICK 注册失败: " + th);
    }
  }

  /** v11.2：音量键兜底——有些 ROM 的 a11y filterKeyEvents 收不到音量键， 直接轮询系统音量变化（250ms），2.5 秒内变化 N 次即视为连按触发。 */
  private void startVolumePoll() {
    if (volPolling && volPollThread != null && volPollThread.isAlive()) return;
    volPolling = true;
    volPollThread =
        new Thread(
            new Runnable() {
              public void run() {
                android.media.AudioManager am =
                    (android.media.AudioManager)
                        getSystemService(android.content.Context.AUDIO_SERVICE);
                if (am == null) return;
                int lastMusic = -1, lastRing = -1, hits = 0;
                long windowStart = 0;
                while (volPolling) {
                  try {
                    int m = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
                    int r = am.getStreamVolume(android.media.AudioManager.STREAM_RING);
                    boolean changed =
                        (lastMusic >= 0 && m != lastMusic) || (lastRing >= 0 && r != lastRing);
                    lastMusic = m;
                    lastRing = r;
                    if (changed) {
                      long now = System.currentTimeMillis();
                      if (now - windowStart > 2500L) {
                        windowStart = now;
                        hits = 0;
                      }
                      hits++;
                      if (hits >= requiredPresses()) {
                        hits = 0;
                        // 轮询无法区分"按键"与"拖动音量条"，不再据此触发面板；
                        // 实体音量键由 lite 的 getevent 监听负责。
                        Log.i(TAG, "轮询音量变化达到阈值，已忽略（防误触）");
                      }
                    }
                    Thread.sleep(250L);
                  } catch (Throwable ignored) {
                    try {
                      Thread.sleep(1000L);
                    } catch (Throwable ignored2) {
                    }
                  }
                }
              }
            });
    volPollThread.setDaemon(true);
    volPollThread.start();
  }

  /** v11.2：传感器一次注册，失败可重试；开关只在事件回调里判断。 */
  private void registerSensorOnce() {
    try {
      SensorManager sm = (SensorManager) getSystemService("sensor");
      android.hardware.Sensor acc = sm == null ? null : sm.getDefaultSensor(1);
      if (sm == null || acc == null) {
        shakeRegistered = false;
        return;
      }
      try {
        sm.unregisterListener(this.shakeListener);
      } catch (Throwable ignored) {
      }
      this.sensorManager = sm;
      this.shakeRegistered =
          sm.registerListener(this.shakeListener, acc, SensorManager.SENSOR_DELAY_GAME);
      Log.i(TAG, "摇一摇传感器注册=" + this.shakeRegistered);
    } catch (Throwable t) {
      this.shakeRegistered = false;
      Log.w(TAG, "传感器注册失败: " + t);
    }
  }

  /** 自愈：音量广播 / 摇一摇传感器掉了就补注册（服务被重建、系统回收、a11y 重连后常见）。 */
  public void ensureInputs() {
    try {
      Bg.runOrNewThread(
          "volwatch-ensure",
          new Runnable() {
            public void run() {
              try {
                startRootVolumeWatcher();
              } catch (Throwable ignored) {
              }
            }
          });
    } catch (Throwable ignored) {
    }
    try {
      if (this.volReceiver == null) {
        registerVolumeGuard();
        addLog("输入自愈：音量守护已重新注册");
      }
    } catch (Throwable ignored) {
    }
    try {
      if (shakeOn() && !this.shakeRegistered) {
        SensorManager sm = (SensorManager) getSystemService("sensor");
        android.hardware.Sensor acc = sm == null ? null : sm.getDefaultSensor(1);
        if (acc != null) {
          sm.registerListener(this.shakeListener, acc, SensorManager.SENSOR_DELAY_GAME);
          this.shakeRegistered = true;
          this.sensorManager = sm;
          addLog("输入自愈：摇一摇传感器已重新注册");
        }
      }
    } catch (Throwable ignored) {
    }
  }

  private void registerVolumeGuard() {
    try {
      if (this.volReceiver != null) {
        return;
      }
      BroadcastReceiver broadcastReceiver =
          new BroadcastReceiver() {
            @Override // android.content.BroadcastReceiver
            public void onReceive(Context context, Intent intent) {
              Log.i(LockKillerService.TAG, "收到音量变化广播");
              if (Cap.mustUseA11y(LockKillerService.this)) {
                VolumeGuardA11y.onExternalChange(LockKillerService.this);
              } else {
                LockKillerService.this.checkVolumeChange("广播");
              }
            }
          };
      this.volReceiver = broadcastReceiver;
      Compat.registerSystem(
          this, broadcastReceiver, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"));
      Log.i(TAG, "音量守护已注册");
    } catch (Throwable th) {
      Log.w(TAG, "音量守护注册失败: " + th);
    }
  }

  public void removeBallWindow() {
    for (View view : new ArrayList<View>(BALL_VIEWS)) {
      if (view != null) {
        try {
          WindowManager wm = this.windowManager;
          if (wm == null) {
            wm = (WindowManager) view.getContext().getSystemService("window");
          }
          if (wm != null && view.isAttachedToWindow()) {
            wm.removeViewImmediate(view);
          }
        } catch (Throwable ignored) {
        }
      }
    }
    BALL_VIEWS.clear();
    this.ballView = null;
    this.ballShown = false;
    this.handler.removeCallbacks(this.ballRefresh);
  }

  /** v4.83：静态去重，防止 a11y 重连/切换层级时出现两个球 */
  private void dedupeBalls() {
    try {
      int attached = 0;
      for (View v : new ArrayList<View>(BALL_VIEWS)) {
        if (v != null && v.isAttachedToWindow()) {
          attached++;
        }
      }
      if (attached > 1) {
        removeBallWindow();
        if (isBallEnabled() && masterOn()) {
          showFloatingBall();
        }
        Log.w(TAG, "悬浮球去重：发现 " + attached + " 个，已重建为 1 个");
      }
    } catch (Throwable ignored) {
    }
  }

  private int requiredPresses() {
    int i = getSharedPreferences("lk_prefs", 0).getInt("press_count", 3);
    if (i < 2) {
      i = 2;
    }
    if (i > 15) {
      return 15;
    }
    return i;
  }

  public boolean shakeOn() {
    return getSharedPreferences("lk_prefs", 0).getBoolean("shake_trigger", true);
  }

  /** 连点器：无障碍服务是否可用于派发点击手势。 */
  public static boolean tapReady() {
    return instance != null;
  }

  /** 连点器：以屏幕绝对坐标派发一次短点击。 */
  public static boolean tapAt(float x, float y) {
    LockKillerService service = instance;
    if (service == null || Build.VERSION.SDK_INT < 24) {
      return false;
    }
    try {
      android.graphics.Path path = new android.graphics.Path();
      path.moveTo(x, y);
      android.accessibilityservice.GestureDescription gesture =
          new android.accessibilityservice.GestureDescription.Builder()
              .addStroke(
                  new android.accessibilityservice.GestureDescription.StrokeDescription(
                      path, 0L, 1L))
              .build();
      return service.dispatchGesture(gesture, null, null);
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 两个服务都可能收到传感器回调，1500ms 内只允许一个真正触发。 */
  public static boolean claimShake(long now) {
    synchronized (LockKillerService.class) {
      if (lastShakeHandledAt > 0 && now - lastShakeHandledAt < SHAKE_COOLDOWN_MS) {
        return false;
      }
      lastShakeHandledAt = now;
      return true;
    }
  }

  /** 统一摇一摇动作；无障碍服务不在时由 MainKeepService 兜底。 */
  public static void handleShake(Context context) {
    LockKillerService service = instance;
    if (service != null) {
      if (service.panelShown || PanelOverlay.isOpen()) {
        service.forceKillAllOnce();
      } else {
        try {
          PanelOverlay.openInApp(service);
        } catch (Throwable t) {
          service.triggerAll("摇一摇");
        }
      }
      return;
    }
    if (context != null) {
      try {
        PanelOverlay.openInApp(context);
        return;
      } catch (Throwable ignored) {
      }
    }
    fireFromOutside("摇一摇");
  }

  /** v11.3：外部（MainKeepService / lite）触发；无障碍服务不在时退化为"回桌面+强停前台"。 */
  public static void fireFromOutside(String reason) {
    LockKillerService s = instance;
    if (s != null) {
      try {
        s.triggerAll(reason);
        return;
      } catch (Throwable ignored) {
      }
    }
    Bg.run("lk-outside-trigger", 
            new Runnable() {
              public void run() {
                try {
                  String fg =
                      Shell.run(
                          "dumpsys activity activities 2>/dev/null | grep -m1 topResumedActivity |"
                              + " grep -oE '[a-z][a-zA-Z0-9_.]+/' | head -1 | tr -d '/'");
                  if (fg != null) {
                    fg = fg.trim();
                    if (fg.length() > 0) {
                      Shell.run(
                          "am force-stop "
                              + fg
                              + " 2>/dev/null; for x in $(pidof "
                              + fg
                              + " 2>/dev/null); do kill -9 $x 2>/dev/null; done");
                    }
                  }
                  Shell.run("input keyevent KEYCODE_HOME 2>/dev/null");
                } catch (Throwable ignored) {
                }
              }
            });
  }

  public float shakeThreshold() {
    return thresholdForLevel(getSharedPreferences("lk_prefs", 0).getInt("shake_level", SHAKE_LEVEL_DEFAULT));
  }

  public void showActionPanel(final Entry entry) {
    String[][] strArr;
    this.actionEntry = entry;
    this.pendingAction = -1;
    String strBadges = Risks.badges(entry.root, entry.shizuku, entry.accessibility, entry.overlay);
    LinearLayout linearLayoutMakeCard = makeCard("处置：" + entry.label + "\n" + entry.pkg);
    if (!strBadges.isEmpty()) {
      TextView textView = new TextView(this);
      textView.setText("风险：" + strBadges);
      textView.setTextColor(Color.parseColor("#C62828"));
      textView.setTextSize(12.0f);
      textView.setPadding(0, 0, 0, dp(8));
      linearLayoutMakeCard.addView(textView);
    }
    if (Cap.mustUseA11y(this)) {
      boolean zIsIsolated = Shield.isIsolated(this, entry.pkg);
      String[][] strArr2 = new String[5][];
      strArr2[0] = new String[] {"⛨ 压制（踢出＋杀后台＋遮蔽）", "6"};
      strArr2[1] = new String[] {"遮盖它（全屏挡住）", "7"};
      String[] strArr3 = new String[2];
      strArr3[0] = zIsIsolated ? "♻ 取消隔离" : "♻ 隔离（永久压制，不卸载）";
      strArr3[1] = "8";
      strArr2[2] = strArr3;
      strArr2[3] = new String[] {"加入白名单（不再提示）", "3"};
      strArr2[4] = new String[] {"卸载（走系统确认框）", "2"};
      strArr = strArr2;
    } else {
      strArr =
          new String[][] {
            new String[] {"🚀 强杀", "4"}, new String[] {"🧊 冻结", "1"}, new String[] {"卸载", "2"}
          };
    }
    for (final String[] strArr4 : strArr) {
      Button button = new Button(this);
      button.setText(strArr4[0]);
      if (strArr4[1].equals("2")) {
        button.setTextColor(Color.parseColor("#C62828"));
      }
      button.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              int i = Integer.parseInt(strArr4[1]);
              if (i == 3) {
                LockKillerService.this.addToWhitelist(entry.pkg);
                LockKillerService.this.hidePanel();
                Toast.makeText(LockKillerService.this, "已加入白名单", 0).show();
                return;
              }
              if (i == 2) {
                if (Cap.mustUseA11y(LockKillerService.this)) {
                  LockKillerService.this.hidePanel();
                  Shield.requestUninstall(LockKillerService.this, entry.pkg);
                  return;
                }
                LockKillerService.this.showConfirm(entry, i, "确认卸载 " + entry.label + " ?\n（不可恢复）");
                return;
              }
              if (i == 9) {
                LockKillerService.this.hidePanel();
                if (com.maojieshenyou.app.Shell.available()) {
                  // v11.2：有 root/shizuku 就直接走 shell 强制卸载，不再弹 admin 对话框
                  ForceUninstall.run(LockKillerService.this, entry.pkg, entry.label);
                  Toast.makeText(
                          LockKillerService.this, "强制卸载执行中: " + entry.label, Toast.LENGTH_SHORT)
                      .show();
                  return;
                }
                if (com.maojieshenyou.app.AdminRemover.isAdminActive(
                    LockKillerService.this, entry.pkg)) {
                  com.maojieshenyou.app.AdminRemover.request(LockKillerService.this, entry.pkg);
                  Toast.makeText(
                          LockKillerService.this, "正在接管设备管理员: " + entry.pkg, Toast.LENGTH_LONG)
                      .show();
                } else if (Cap.mustUseA11y(LockKillerService.this)) {
                  A11yUninstaller.request(LockKillerService.this, entry.pkg);
                  Toast.makeText(LockKillerService.this, "神陨模式：打开系统卸载框", Toast.LENGTH_SHORT).show();
                } else {
                  LockKillerService.this.showConfirm(
                      entry, 9, "强制卸载 " + entry.label + "？\n将拆 admin 并执行降级链");
                }
                return;
              }
              if (i == 6) {
                LockKillerService.this.hidePanel();
                LockKillerService lockKillerService = LockKillerService.this;
                Shield.strike(lockKillerService, lockKillerService, entry.pkg);
                return;
              }
              if (i == 7) {
                LockKillerService.this.hidePanel();
                LockKillerService.this.showShieldOverlay(entry.pkg);
                return;
              }
              if (i != 8) {
                LockKillerService.this.doAction(entry, i);
                return;
              }
              final boolean z = !Quarantine.isQuarantined(LockKillerService.this, entry.pkg);
              final String pkg2 = entry.pkg;
              final String label2 = entry.label;
              Bg.run("lk-toggle-isolate", new Runnable() {
                public void run() {
                  boolean ok;
                  if (z) ok = Quarantine.apply(LockKillerService.this, pkg2, "面板隔离");
                  else { Quarantine.release(LockKillerService.this, pkg2); ok = !Quarantine.isQuarantined(LockKillerService.this, pkg2); }
                  final boolean fok = ok;
                  LockKillerService.this.handler.post(new Runnable() {
                    public void run() {
                      Toast.makeText(
                              LockKillerService.this,
                              z ? (fok ? "已隔离：" + label2 : "隔离未生效：" + label2)
                                : (fok ? "已解除隔离：" + label2 : "解除隔离失败：" + label2),
                              0)
                          .show();
                    }
                  });
                }
              });
              LockKillerService.this.hidePanel();
            }
          });
      linearLayoutMakeCard.addView(button);
    }
    Button button2 = new Button(this);
    button2.setText("← 返回列表");
    button2.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.showAppPicker();
          }
        });
    linearLayoutMakeCard.addView(button2);
    this.panelOverlay.removeAllViews();
    this.panelOverlay.addView(linearLayoutMakeCard, cardParams());
  }

  /** v4.27：对手 root 监测页（KernelSU/APatch 白名单 + CommandInterceptor 日志）。 */
  public void showRootWatchPanel() {
    try {
      java.util.List<String> granted = RootWatch.granted(this);
      StringBuilder sb = new StringBuilder("有 root 授权的应用（对手 root 监测）\n\n");
      if (granted.isEmpty()) {
        sb.append("· 读取不到（无 root 通道或白名单不存在）\n");
      } else {
        for (String g : granted) {
          sb.append("· ").append(g).append("\n");
        }
      }
      sb.append("\n撤 root：在 root 管理器里关闭对应应用的超级用户权限（本页只做引导，不改数据库）。");
      LinearLayout card = makeCard(sb.toString());
      Button open = new Button(this);
      open.setText("打开 root 管理器撤权");
      open.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              boolean ok = RootWatch.openManager(LockKillerService.this);
              Toast.makeText(LockKillerService.this, ok ? "已尝试打开 root 管理器" : "无 root 通道，无法操作", 0)
                  .show();
            }
          });
      card.addView(open);
      Button back = new Button(this);
      back.setText("← 返回列表");
      back.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              showAppPicker();
            }
          });
      card.addView(back);
      this.panelOverlay.removeAllViews();
      this.panelOverlay.addView(card, cardParams());
    } catch (Throwable ignored) {
    }
  }

  public void showConfirm(final Entry entry, final int i, String str) {
    LinearLayout linearLayoutMakeCard = makeCard(str);
    Button button = new Button(this);
    button.setText("确认执行");
    button.setTextColor(Color.parseColor("#C62828"));
    button.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.doAction(entry, i);
          }
        });
    linearLayoutMakeCard.addView(button);
    Button button2 = new Button(this);
    button2.setText("取消");
    button2.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            LockKillerService.this.hidePanel();
          }
        });
    linearLayoutMakeCard.addView(button2);
    this.panelOverlay.removeAllViews();
    this.panelOverlay.addView(linearLayoutMakeCard, cardParams());
  }

  public void markRisk(String pkg) {
    try {
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putLong("risk_" + pkg, System.currentTimeMillis())
          .apply();
    } catch (Throwable ignored) {
    }
  }

  public void showSuspectAsk(final String str) {
    markRisk(str);
    String string;
    String str2 = "";
    try {
      String str3 = this.askShownPkg;
      if (str3 == null || !str3.equals(str)) {
        this.askShownPkg = str;
        buzz(45);
        try {
          final String string2 =
              getPackageManager()
                  .getApplicationLabel(getPackageManager().getApplicationInfo(str, 0))
                  .toString();
          LinearLayout linearLayout = new LinearLayout(this);
          linearLayout.setOrientation(1);
          linearLayout.setGravity(17);
          linearLayout.setBackgroundColor(Color.parseColor("#B3000000"));
          linearLayout.setOnClickListener(
              new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                  LockKillerService.this.declineSuspectAsk(str);
                }
              });
          LinearLayout linearLayout2 = new LinearLayout(this);
          linearLayout2.setOrientation(1);
          GradientDrawable gradientDrawable = new GradientDrawable();
          gradientDrawable.setColor(-1);
          gradientDrawable.setCornerRadius(dp(16));
          linearLayout2.setBackground(gradientDrawable);
          linearLayout2.setPadding(dp(18), dp(18), dp(18), dp(14));
          linearLayout2.setClickable(true);
          TextView textView = new TextView(this);
          textView.setText("⚠ 检测到可疑应用");
          textView.setTextSize(17.0f);
          textView.setTextColor(Color.parseColor("#C62828"));
          textView.setTypeface(null, 1);
          linearLayout2.addView(textView);
          TextView textView2 = new TextView(this);
          try {
            PackageManager packageManager = getPackageManager();
            boolean zContains = Risks.accessibilityPackages(this).contains(str);
            boolean zHasOverlay = Risks.hasOverlay(this, str, Risks.uid(packageManager, str));
            boolean zUsesShizuku = Risks.usesShizuku(packageManager, str);
            boolean zHasPermission =
                Risks.hasPermission(
                    packageManager, str, "android.permission.REQUEST_INSTALL_PACKAGES");
            StringBuilder sb = new StringBuilder();
            sb.append(Risks.badges(false, zUsesShizuku, zContains, zHasOverlay));
            sb.append(zHasPermission ? " 安装应用" : "");
            string = sb.toString();
          } catch (Throwable unused) {
            string = "";
          }
          StringBuilder sb2 = new StringBuilder("应用：");
          sb2.append(string2);
          sb2.append("\n包名：");
          sb2.append(str);
          if (!string.trim().isEmpty()) {
            str2 = "\n命中：" + string.trim();
          }
          sb2.append(str2);
          sb2.append("\n\n要如何处理？");
          textView2.setText(sb2.toString());
          textView2.setTextSize(13.0f);
          textView2.setTextColor(Color.parseColor("#333333"));
          textView2.setPadding(0, dp(10), 0, dp(14));
          linearLayout2.addView(textView2);
          Button button = new Button(this);
          button.setText("忽略，并加入白名单");
          button.setOnClickListener(
              new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                  HashSet hashSet =
                      new HashSet(
                          LockKillerService.this
                              .getSharedPreferences("lk_prefs", 0)
                              .getStringSet("whitelist", new HashSet()));
                  hashSet.add(str);
                  LockKillerService.this
                      .getSharedPreferences("lk_prefs", 0)
                      .edit()
                      .putStringSet("whitelist", hashSet)
                      .apply();
                  LockKillerService.addLog("用户选择忽略并加白: " + str);
                  Toast.makeText(LockKillerService.this, "已加入白名单：" + string2, 0).show();
                  LockKillerService.this.closeSuspectAsk();
                }
              });
          linearLayout2.addView(button);
          Button button2 = new Button(this);
          button2.setText("处置（停止＋撤权限＋禁用）");
          button2.setTextColor(Color.parseColor("#C62828"));
          button2.setOnClickListener(new OnSuspectDisposeClick(str, string2));
          linearLayout2.addView(button2);
          Button button3 = new Button(this);
          button3.setText("稍后再说");
          button3.setOnClickListener(
              new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                  LockKillerService.this.declineSuspectAsk(str);
                }
              });
          linearLayout2.addView(button3);
          LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
          layoutParams.setMargins(dp(20), 0, dp(20), 0);
          linearLayout.addView(linearLayout2, layoutParams);
          WindowManager.LayoutParams layoutParams2 =
              new WindowManager.LayoutParams(
                  -1, -1, Build.VERSION.SDK_INT >= 26 ? 2032 : 2002, 8, -3);
          layoutParams2.gravity = 17;
          this.askOverlay = linearLayout;
          this.windowManager.addView(linearLayout, layoutParams2);
          this.handler.removeCallbacks(this.askAutoClose);
          this.handler.postDelayed(this.askAutoClose, 90000L);
        } catch (Throwable unused2) {
        }
      }
    } catch (Throwable th) {
      Log.w(TAG, "询问弹窗失败: " + th);
    }
  }

  private void stopForegroundAppNow() {
    final String str =
        this.lastAppForeground != null ? this.lastAppForeground : this.lastForeground;
    if (str == null
        || str.equals(getPackageName())
        || "com.dsh.client".equals(str)
        || "com.dsharnessmobile.shell".equals(str)
        || "com.local.deepseekshell.offline".equals(str)
        || str.equals("com.android.systemui")
        || isSafe(str)) {
      return;
    }
    if (!Cap.mustUseA11y(this)) {
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  try {
                    Shell.run("am force-stop " + str + "; echo ok");
                    Shell.run(
                        "for p in $(pidof " + str + "); do kill -9 $p 2>/dev/null; done; echo ok");
                    StringBuilder sb = new StringBuilder("已停止正在使用的应用: ");
                    sb.append(str);
                    LockKillerService.addLog(sb.toString());
                    Log.i(LockKillerService.TAG, "秒停前台应用: " + str);
                  } catch (Throwable unused) {
                  }
                }
              });
      return;
    }
    try {
      performGlobalAction(2);
    } catch (Throwable unused) {
    }
    try {
      ActivityManager activityManager = (ActivityManager) getSystemService("activity");
      if (activityManager != null) {
        activityManager.killBackgroundProcesses(str);
      }
      addLog("纯无障碍：已踢出并清理 " + str);
    } catch (Throwable th) {
      Log.w(TAG, "纯无障碍踢出失败: " + th);
    }
  }

  public static float thresholdForLevel(int i) {
    if (i < 1) {
      i = 1;
    }
    if (i > 10) {
      i = 10;
    }
    // 新公式使用向量差模长（m/s²）；默认 8 级约 17.6，减少走路/递手机时的误触发。
    return SHAKE_LEVELS[i - 1] * 0.0042f;
  }

  public void triggerAll(String str) {
    // v11.3：只有"真的显示着"才算覆盖层；标记残留时自动复位
    boolean realOverlay =
        this.panelShown
            || this.shieldOverlay != null
            || this.askOverlay != null
            || !this.shieldViews.isEmpty()
            || !this.panelViews.isEmpty()
            || PanelOverlay.isOpen();
    if (!realOverlay && overlayPanelShown) {
      stopOverlaySuppress();
    }
    if (realOverlay) {
      long nowE = System.currentTimeMillis();
      if (nowE - lastTriggerAt < 1500L) return;
      lastTriggerAt = nowE;
      emergencyRelease();
      return;
    }
    if (!masterOn()) {
      addLog("总开关休眠中：忽略物理触发 " + str);
      return;
    }
    // 不做误触拦截：物理触发始终有效（前台是不是白名单都一样）。
    // 白名单只决定“清谁”——强杀/清场会跳过白名单应用，其余非白名单应用一律清场。
    // v11.2：3 秒冷却，避免连按/重复事件把「一键清场」刷爆
    long now = System.currentTimeMillis();
    if (now - lastTriggerAt < 3000L) return;
    lastTriggerAt = now;
    // v11.3：物理触发始终走"打开面板+反制"这条链；即使通道探测缓存为 false 也不能吞掉触发
    if (true) {
      addLog("物理触发（" + str + "）→ 打开面板");
      this.handler.post(
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              try {
                PanelOverlay.openInApp(LockKillerService.this);
              } catch (Throwable t) {
                LockKillerService.this.counterStrike();
              }
            }
          });
      return;
    }
    addLog("物理触发（" + str + "）→ 纯无障碍压制");
    buzz(60);
    Shield.engageAllAsync(
        this,
        this,
        this.handler,
        new Shield.Callback() {
          @Override // com.maojieshenyou.app.Shield.Callback
          public void done(int i) {
            if (i == 0) {
              Toast.makeText(LockKillerService.this, "没有发现需要压制的应用", 0).show();
              return;
            }
            LockKillerService.addLog("纯无障碍压制完成：" + i + " 个");
          }
        });
  }

  private void triggerVolumeGuard(final String str) {
    this.handler.post(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
              LockKillerService.this.buzz(90);
              Toast.makeText(LockKillerService.this, "检测到 " + str + " 修改系统音量，已停止非白名单应用", 1).show();
              LockKillerService.this.killAllAndShow();
            } catch (Throwable th) {
              Log.w(LockKillerService.TAG, "音量守护触发失败: " + th);
            }
          }
        });
  }

  private boolean volOn() {
    return getSharedPreferences("lk_prefs", 0).getBoolean("vol_trigger", true);
  }

  private boolean volumeGuardOn() {
    return getSharedPreferences("lk_prefs", 0).getBoolean("volume_guard", true);
  }

  private Set<String> whitelist() {
    return new HashSet(
        getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
  }

  public void closeShield() {
    this.shieldSuppressUntil = System.currentTimeMillis() + 60000L;
    this.handler.removeCallbacks(this.shieldAutoClose);
    for (View v : new java.util.ArrayList<View>(this.shieldViews)) {
      try {
        if (v != null && v.isAttachedToWindow() && this.windowManager != null) {
          this.windowManager.removeView(v);
        }
      } catch (Throwable ignored) {
      }
    }
    java.util.List<View> stuckShield = new java.util.ArrayList<>();
    for (View v : new java.util.ArrayList<View>(this.shieldViews)) {
      try {
        if (v != null && v.isAttachedToWindow()) {
          stuckShield.add(v);
        }
      } catch (Throwable ignored) {
        stuckShield.add(v);
      }
    }
    this.shieldViews.clear();
    this.shieldViews.addAll(stuckShield);
    try {
      if (this.shieldOverlay != null
          && this.windowManager != null
          && this.shieldOverlay.isAttachedToWindow()) {
        this.windowManager.removeView(this.shieldOverlay);
        if (this.shieldOverlay.isAttachedToWindow()) {
          this.shieldViews.add(this.shieldOverlay);
        }
      }
    } catch (Throwable ignored) {
    }
    this.shieldOverlay = null;
    this.shieldPkg = null;
    verifyOverlaysGone("closeShield");
  }

  /** v4.55：removeView 后 isAttachedToWindow 可能延迟更新，800ms 后再判定是否真卡住 */
  private void verifyOverlaysGone(final String where) {
    try {
      this.handler.postDelayed(
          new Runnable() {
            @Override
            public void run() {
              try {
                int stuck = 0;
                for (View v : new java.util.ArrayList<View>(shieldViews)) {
                  if (v != null && v.isAttachedToWindow()) {
                    stuck++;
                  }
                }
                for (View v : new java.util.ArrayList<View>(panelViews)) {
                  if (v != null && v.isAttachedToWindow()) {
                    stuck++;
                  }
                }
                if (shieldOverlay != null && shieldOverlay.isAttachedToWindow()) {
                  stuck++;
                }
                if (panelOverlay != null && panelShown && panelOverlay.isAttachedToWindow()) {
                  stuck++;
                }
                if (stuck > 0) {
                  hardResetSelf(where + " 后仍有 " + stuck + " 个覆盖层");
                } else {
                  shieldViews.clear();
                  panelViews.clear();
                  if (panelOverlay != null && !panelOverlay.isAttachedToWindow()) {
                    panelShown = false;
                  }
                }
              } catch (Throwable ignored) {
              }
            }
          },
          800L);
    } catch (Throwable ignored) {
    }
  }

  /** v4.54：覆盖层关不掉时，硬重启自身让系统回收所有 overlay 窗口（最后手段） */
  private void hardResetSelf(final String reason) {
    if (this.selfResetScheduled) {
      return;
    }
    this.selfResetScheduled = true;
    Log.w(TAG, "hardResetSelf: " + reason);
    addLog("覆盖层无法关闭，硬重启自身：" + reason);
    try {
      this.handler.postDelayed(
          new Runnable() {
            @Override
            public void run() {
              try {
                cleanupWindows();
              } catch (Throwable ignored) {
              }
              try {
                android.os.Process.killProcess(android.os.Process.myPid());
              } catch (Throwable ignored) {
              }
            }
          },
          500L);
    } catch (Throwable ignored) {
    }
  }

  /** v4.44：卸载成功后清理该应用的遮蔽层/隔离状态/面板，避免残影 */
  /** 清理第三方锁机/测试工具留在 /data/local/tmp 的 root 看护脚本与 shell 通知（只动引用目标包名的小文件）。 */
  private static volatile String lastWatchdogPkg = "";
  private static volatile long lastWatchdogAt = 0L;

  private static final Object WATCHDOG_LOCK = new Object();
  private static volatile boolean watchdogBusy = false;

  public static void cleanupWatchdogs(final String pkg) {
    if (pkg == null || !pkg.matches("[A-Za-z0-9_.]+")) return;
    long now = System.currentTimeMillis();
    if (pkg.equals(lastWatchdogPkg) && now - lastWatchdogAt < 8000L) return;
    synchronized (WATCHDOG_LOCK) {
      if (watchdogBusy) return;
      if (pkg.equals(lastWatchdogPkg) && System.currentTimeMillis() - lastWatchdogAt < 8000L) return;
      watchdogBusy = true;
      lastWatchdogPkg = pkg;
    }
    String extra = "";
    if ("kx.m2.q7.v4.pz.t9".equals(pkg)) {
      // 顽固第三方根看护脚本样本（kx.m2.q7.v4.pz.t9）：除按包名匹配外，清掉隐藏目录/多世代脚本与 shell 通知
      extra =
          "for p in $(ps -A -o PID,ARGS 2>/dev/null | grep -E '[.]sys/|/s1_|/s3_|/hb1_|/hb3_|/ultra' | grep -v grep | awk '{print $1}'); do kill -9 $p 2>/dev/null; done; "
              + "rm -rf /data/local/tmp/.sys /data/local/tmp/bin/s1_* /data/local/tmp/bin/s3_* /data/local/tmp/s1_* /data/local/tmp/s3_* /data/local/tmp/hb1_* /data/local/tmp/hb3_* /data/local/tmp/ultra_* 2>/dev/null; "
              // 注意：不能走 am 包装器——com.android.shell 是受保护系统包，会被自家目标保护拒掉；用 cmd.orig 绕开包装器清 Mio 通知
              + "if [ -x /data/local/tmp/maopai_lite/cmd.orig ]; then /data/local/tmp/maopai_lite/cmd.orig activity force-stop com.android.shell 2>/dev/null; fi; ";
    }
    String cmd =
        extra
            + "UID=$(id -u 2>/dev/null); N=0; NOTIF="
            + ("kx.m2.q7.v4.pz.t9".equals(pkg) ? "1" : "0")
            + "; LIST=''; "
            + "for f in $(find /data/local/tmp -maxdepth 2 "
            + "\\( -path '/data/local/tmp/maopai_lite' -o -path '/data/local/tmp/fu_backup' \\) -prune -o "
            + "-type f -size -262144c ! -name '*.apk' ! -name '*.log' ! -name '*.list' ! -name '.canary_armed' ! -name 'mk_*' ! -path '/data/local/tmp/maopai*' -print0 2>/dev/null "
            + "| xargs -0 -r grep -lF -- '"
            + pkg
            + "' 2>/dev/null); do "
            + "[ -f \"$f\" ] || continue; "
            + "case \"$f\" in */maopai_lite/*|*/maopai*|*/mk_*|*/.canary_armed|*/.lk3_*|*/fu_backup/*|*.apk|*.log|*.list) continue ;; esac; "
            + "grep -q 'cmd notification post' \"$f\" 2>/dev/null && NOTIF=1; "
            + "if mv -f \"$f\" \"$f.lkrm\" 2>/dev/null; then LIST=\"$LIST $f\"; N=$((N+1)); fi; "
            + "done; "
            + "if [ -n \"$LIST\" ]; then "
            + "for f in $LIST; do for pid in $(ps -A -o PID,ARGS | awk -v ff=\"$f\" '$2==\"sh\" && $3==ff {print $1}'); do "
            + "[ \"$pid\" = \"$$\" ] || [ \"$pid\" = \"$PPID\" ] || kill -9 \"$pid\" 2>/dev/null; done; done; "
            + "sleep 0.2; "
            + "for f in $LIST; do for pid in $(ps -A -o PID,ARGS | awk -v ff=\"$f\" '$2==\"sh\" && $3==ff {print $1}'); do "
            + "[ \"$pid\" = \"$$\" ] || [ \"$pid\" = \"$PPID\" ] || kill -9 \"$pid\" 2>/dev/null; done; done; "
            + "for f in $LIST; do rm -f \"$f.lkrm\" 2>/dev/null; done; "
            + "fi; "
            + "LEFT=0; PROC=0; for f in $LIST; do [ -f \"$f\" ] && LEFT=$((LEFT+1)); [ -f \"$f.lkrm\" ] && LEFT=$((LEFT+1)); "
            + "n=$(ps -A -o PID,ARGS 2>/dev/null | awk -v ff=\"$f\" '$2==\"sh\" && $3==ff' | wc -l); PROC=$((PROC+n)); done; "
            + "echo uid=$UID count=$N left=$LEFT proc=$PROC notif=$NOTIF";
    long t0 = System.currentTimeMillis();
    try {
      String out = "";
      String via = "channel";
      // 先走 root 通道（MjSu/RootShell/root 引擎）：看护脚本常为 root 所有（.sys/s1_/s3_/ultra 等），
      // 只有 root 才能既杀进程又删脚本；无 root 的纯 shell 再走普通 shell/Shizuku。
      try {
        if (RootEnv.rootAvailable()) {
          // 清理用临时 root（独立 su 进程）：不占用持久 root 会话，避免阻塞卸载/面板刷新
          String r = RootEnv.runRootTransient(cmd);
          if (r != null && r.trim().length() > 0) {
            out = r;
            via = "rootchan";
          }
        }
      } catch (Throwable ignored) {
      }
      long t1 = System.currentTimeMillis();
      long tFb = t1;
      if (out == null || out.trim().length() == 0 || !out.contains("proc=0")) {
        try {
          String r = Shell.run(cmd);
          if (r != null && r.trim().length() > 0) {
            out = r;
            via = "channel";
          }
        } catch (Throwable ignored) {
        }
        tFb = System.currentTimeMillis();
        if (out == null || out.trim().length() == 0 || !out.contains("proc=0")) {
          try {
            if (RootShell.isAvailableCached()) {
              String r = RootShell.run(cmd);
              if (r != null && r.trim().length() > 0) {
                out = r;
                via = "root";
              }
            }
          } catch (Throwable ignored) {
          }
        }
        if (out == null || out.trim().length() == 0) {
          try {
            if (ShizukuHelper.isRunning() && ShizukuHelper.hasPermission()) {
              String r = ShizukuHelper.run(cmd);
              if (r != null && r.trim().length() > 0) {
                out = r;
                via = "shizuku";
              }
            }
          } catch (Throwable ignored) {
          }
        }
      }
      long t2 = System.currentTimeMillis();
      android.util.Log.i("LKKiller",
          "cleanup-watchdog via=" + via + " channelMs=" + (t1 - t0) + " fbMs=" + (tFb - t1)
              + " fb2Ms=" + (t2 - tFb) + " totalMs=" + (t2 - t0) + " out="
              + (out == null ? "" : out.trim()));
      lastWatchdogAt = System.currentTimeMillis();
      LockKillerService.addLog(
          "清理目标看护脚本(" + via + "): " + pkg + " " + (out == null ? "" : out.trim()));
      // 清 shell 通知独立异步执行，绝不占用卸载关键路径
      if (out != null && out.contains("notif=1")) {
        Bg.run(
            "lk-clear-shell-notif",
            new Runnable() {
              public void run() {
                try {
                  if (RootEnv.rootAvailable()) {
                    RootEnv.runRoot(
                        "if [ -x /data/local/tmp/maopai_lite/cmd.orig ]; then /data/local/tmp/maopai_lite/cmd.orig activity force-stop com.android.shell 2>/dev/null; else am force-stop com.android.shell 2>/dev/null; fi");
                  } else {
                    Shell.run(
                        "if [ -x /data/local/tmp/maopai_lite/cmd.orig ]; then /data/local/tmp/maopai_lite/cmd.orig activity force-stop com.android.shell 2>/dev/null; else am force-stop com.android.shell 2>/dev/null; fi");
                  }
                } catch (Throwable ignored) {
                }
              }
            });
      }
    } catch (Throwable ignored) {
      lastWatchdogAt = System.currentTimeMillis();
    } finally {
      watchdogBusy = false;
    }
  }

  /** 卸载关键路径最多等 maxMs；清理不完成就放后台继续，避免通道抖动拖垮卸载速度。 */
  public static void cleanupWatchdogsBounded(final String pkg, long maxMs) {
    try {
      Thread t =
          new Thread(
              new Runnable() {
                public void run() {
                  try {
                    cleanupWatchdogs(pkg);
                  } catch (Throwable ignored) {
                  }
                }
              },
              "lk-watchdog-pre");
      t.setDaemon(true);
      t.start();
      t.join(Math.max(100L, maxMs));
      if (t.isAlive()) addLog("看护清理后台继续: " + pkg);
    } catch (Throwable ignored) {
    }
  }

  public void cleanupAfterUninstall(final String pkg) {
    if (pkg == null) return;
    try {
      Runnable ui =
          new Runnable() {
            public void run() {
              try {
                if (shieldPkg != null && shieldPkg.equals(pkg)) closeShield();
              } catch (Throwable ignored) {
              }
              try {
                closeSuspectAsk();
              } catch (Throwable ignored) {
              }
              try {
                if (panelShown) hidePanel();
              } catch (Throwable ignored) {
              }
              addLog("已清理卸载残留覆盖层: " + pkg);
            }
          };
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) ui.run();
      else new android.os.Handler(android.os.Looper.getMainLooper()).post(ui);
    } catch (Throwable ignored) {
    }
    try {
      Bg.run(
          "lk-post-uninstall-" + pkg,
          new Runnable() {
            public void run() {
              try {
                if (Quarantine.isQuarantined(LockKillerService.this, pkg))
                  Quarantine.release(LockKillerService.this, pkg);
              } catch (Throwable ignored) {
              }
              try {
                Shield.setIsolated(LockKillerService.this, pkg, false);
              } catch (Throwable ignored) {
              }
              try {
                cleanupWatchdogs(pkg);
              } catch (Throwable ignored) {
              }
            }
          });
    } catch (Throwable ignored) {
    }
  }

  /** v4.44：遮蔽目标已被卸载（例如用户在系统里手动卸载）→ 自动关闭残留遮蔽层 */
  public void closeShieldIfTargetGone() {
    final String p = this.shieldPkg;
    if (p == null || p.isEmpty()) {
      return;
    }
    try {
      getPackageManager().getPackageInfo(p, 0);
    } catch (Throwable t) {
      closeShield();
      try {
        if (Quarantine.isQuarantined(this, p)) Quarantine.release(this, p);
        Shield.setIsolated(this, p, false);
      } catch (Throwable ignored) {
      }
      addLog("遮蔽目标已卸载，自动关闭遮蔽层: " + p);
    }
  }

  /** 紧急解除：关闭所有覆盖层（BACK / 音量减×5 / 通知按钮共用） */
  public void emergencyRelease() {
    try {
      cleanupWindows();
    } catch (Throwable ignored) {
    }
    verifyOverlaysGone("emergencyRelease");
    try {
      Toast.makeText(this, "已紧急解除全部覆盖层", 0).show();
    } catch (Throwable ignored) {
    }
    addLog("紧急解除：已关闭全部覆盖层（面板/遮蔽/询问）");
  }

  /** 总开关休眠：关闭覆盖层 + 停止所有 handler 任务 + 无障碍服务自停（不需要 shell） */
  public void shutdownForSleep() {
    try {
      cleanupWindows();
    } catch (Throwable ignored) {
    }
    try {
      if (this.handler != null) {
        this.handler.removeCallbacksAndMessages(null);
      }
    } catch (Throwable ignored) {
    }
    try {
      removeBallWindow();
    } catch (Throwable ignored) {
    }
    try {
      disableSelf();
    } catch (Throwable ignored) {
    }
    addLog("总开关休眠：无障碍服务已自停、覆盖层已清理");
  }

  public void counterStrike() {
    KeepAlive.wake(this, 30000L, "counter");
    final String str = this.lastForeground;
    boolean z = (str == null || isSafe(str) || !isAutoProtectTarget(str)) ? false : true;
    if (z && Cap.mustUseA11y(this)) {
      addLog("反制（纯无障碍）：锁定可疑前台 " + str);
      Shield.engageAllAsync(
          this,
          this,
          this.handler,
          new Shield.Callback() {
            @Override // com.maojieshenyou.app.Shield.Callback
            public void done(int i) {
              String str2;
              LockKillerService lockKillerService = LockKillerService.this;
              StringBuilder sb = new StringBuilder("已压制 ");
              sb.append(str);
              if (i > 1) {
                str2 = " 等 " + i + " 个应用";
              } else {
                str2 = "";
              }
              sb.append(str2);
              Toast.makeText(lockKillerService, sb.toString(), 1).show();
              LockKillerService.addLog("反制完成（纯无障碍）: " + str);
            }
          });
      return;
    }
    if (z && Shell.available()) {
      addLog("反制：锁定可疑前台 " + str);
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  final String strNeutralize = Malware.neutralize(LockKillerService.this, str);
                  LockKillerService.this.handler.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          Toast.makeText(
                                  LockKillerService.this, "反制完成 " + str + "\n" + strNeutralize, 1)
                              .show();
                          StringBuilder sb = new StringBuilder("反制完成: ");
                          sb.append(str);
                          LockKillerService.addLog(sb.toString());
                        }
                      });
                }
              });
    } else {
      addLog("反制：前台无可疑目标，改为全场清场");
    }
    killAllAndShow();
  }

  public void escapeLock(final String str) {
    performGlobalAction(1);
    performGlobalAction(2);
    this.handler.postDelayed(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            String str2 = str;
            if (str2 == null || str2.equals(LockKillerService.this.getPackageName())) {
              return;
            }
            Intent intent =
                new Intent(
                    "android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + str));
            intent.addFlags(268435456);
            try {
              LockKillerService.this.startActivity(intent);
            } catch (Exception unused) {
            }
          }
        },
        450L);
  }

  public void hideFloatingBall() {
    WindowManager windowManager;
    this.handler.removeCallbacks(this.longPressHide);
    this.handler.removeCallbacks(this.ballRefresh);
    ImageView imageView = this.ballView;
    if (imageView != null && (windowManager = this.windowManager) != null) {
      try {
        windowManager.removeView(imageView);
      } catch (Exception unused) {
      }
    }
    if (imageView != null) {
      try { BALL_VIEWS.remove(imageView); } catch (Throwable ignored) {}
    }
    this.ballView = null;
    this.ballShown = false;
  }

  /** v4.40：最近前台包（供 StopGuard 归因可疑操作者） */
  public String lastForegroundPkg() {
    return this.lastAppForeground != null ? this.lastAppForeground : this.lastForeground;
  }

  /** v4.49：纯无障碍音量守卫用 */
  public boolean isMasterOnPublic() {
    return masterOn();
  }

  public boolean isVolumeKeyRecent(long ms) {
    long now = System.currentTimeMillis();
    if (now - this.lastVolumeKeyAt < ms) return true;
    // 兼容旧版/系统直接派发路径：onKeyEvent 里写入的 last_key_at
    try {
      long prefAt = getSharedPreferences("lk_prefs", 0).getLong("last_key_at", 0L);
      if (prefAt > 0 && now - prefAt < ms) return true;
    } catch (Throwable ignored) {
    }
    // 无障碍不再申请按键过滤后，物理音量键可能到不了 onKeyEvent；
    // root volwatch 会在每次物理音量键按下时写 files/vol_last（epoch 秒），这里兜底识别为用户按键。
    try {
      java.io.File f = new java.io.File(getFilesDir(), "vol_last");
      if (f.exists()) {
        java.io.BufferedReader br =
            new java.io.BufferedReader(new java.io.FileReader(f));
        String line = br.readLine();
        br.close();
        if (line != null) {
          long sec = Long.parseLong(line.trim());
          if (sec > 0) {
            long ts = sec * 1000L;
            if (now - ts < ms + 1000L) return true;
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** v4.58：特殊权限申请面板（默认 15 秒后拒绝） */
  public void showPermissionAsk(
      final String pkg, final String kind, final Runnable onAllow, final Runnable onDeny) {
    try {
      this.handler.post(
          new Runnable() {
            @Override
            public void run() {
              try {
                final boolean[] done = new boolean[] {false};
                String label = pkg;
                try {
                  label =
                      getPackageManager()
                          .getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))
                          .toString();
                } catch (Throwable ignored) {
                }
                buildPanelOverlay();
                LinearLayout card =
                    makeCard(
                        "🔐 特殊权限申请\n\n应用："
                            + label
                            + "\n包名："
                            + pkg
                            + "\n权限："
                            + kind
                            + "\n\n注意：允许只代表放行这一项权限，\n该应用仍可被拦截、强停或卸载。");
                TextView countdown = new TextView(LockKillerService.this);
                countdown.setTextSize(14.0f);
                countdown.setTextColor(Color.parseColor("#C62828"));
                countdown.setPadding(0, dp(6), 0, dp(6));
                countdown.setText("⏳ 15 秒后自动拒绝");
                card.addView(countdown);
                final int[] remain = new int[] {15};
                final Runnable countdownTick =
                    new Runnable() {
                      @Override
                      public void run() {
                        if (done[0]) {
                          return;
                        }
                        remain[0]--;
                        if (remain[0] <= 0) {
                          done[0] = true;
                          hidePanel();
                          if (onDeny != null) {
                            onDeny.run();
                          }
                          return;
                        }
                        try {
                          countdown.setText("⏳ " + remain[0] + " 秒后自动拒绝");
                        } catch (Throwable ignored) {
                        }
                        handler.postDelayed(this, 1000L);
                      }
                    };
                Button allowBtn = new Button(LockKillerService.this);
                allowBtn.setText("只允许这一项权限（仍可被处置）");
                allowBtn.setOnClickListener(
                    new View.OnClickListener() {
                      @Override
                      public void onClick(View view) {
                        if (done[0]) {
                          return;
                        }
                        done[0] = true;
                        handler.removeCallbacks(countdownTick);
                        hidePanel();
                        if (onAllow != null) {
                          onAllow.run();
                        }
                      }
                    });
                card.addView(allowBtn);
                Button denyBtn = new Button(LockKillerService.this);
                denyBtn.setText("拒绝并撤销");
                denyBtn.setOnClickListener(
                    new View.OnClickListener() {
                      @Override
                      public void onClick(View view) {
                        if (done[0]) {
                          return;
                        }
                        done[0] = true;
                        handler.removeCallbacks(countdownTick);
                        hidePanel();
                        if (onDeny != null) {
                          onDeny.run();
                        }
                      }
                    });
                card.addView(denyBtn);
                panelOverlay.removeAllViews();
                panelOverlay.addView(card, cardParams());
                attachPanelOverlay();
                panelShown = true;
                buzz(50);
                handler.postDelayed(countdownTick, 1000L);
              } catch (Throwable t) {
                Log.w(TAG, "showPermissionAsk: " + t);
              }
            }
          });
    } catch (Throwable ignored) {
    }
  }

  /** v4.49：检测到外部应用修改音量 → 弹面板询问（已尝试还原） */
  public void showVolumeGuardPanel(
      final String pkg, final int prevVol, final int newVol, final boolean reverted) {
    try {
      this.handler.post(
          new Runnable() {
            @Override
            public void run() {
              try {
                String label = pkg;
                try {
                  label =
                      getPackageManager()
                          .getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))
                          .toString();
                } catch (Throwable ignored) {
                }
                StringBuilder sb = new StringBuilder();
                sb.append("应用：").append(label).append("\n包名：").append(pkg);
                sb.append("\n音量：").append(prevVol).append(" → ").append(newVol);
                sb.append("\n\n").append(reverted ? "已立即还原音量。" : "还原失败（可能缺少音频权限）。");
                sb.append("\n\n要如何处理？");
                buildPanelOverlay();
                LinearLayout card = makeCard("🔊 检测到应用修改系统音量\n\n" + sb);
                Button allowBtn = new Button(LockKillerService.this);
                allowBtn.setText("允许（加入白名单）");
                allowBtn.setOnClickListener(
                    new View.OnClickListener() {
                      @Override
                      public void onClick(View view) {
                        try {
                          Set<String> wl =
                              new HashSet<String>(
                                  getSharedPreferences("lk_prefs", 0)
                                      .getStringSet("whitelist", new HashSet<String>()));
                          wl.add(pkg);
                          getSharedPreferences("lk_prefs", 0)
                              .edit()
                              .putStringSet("whitelist", wl)
                              .apply();
                          Toast.makeText(LockKillerService.this, "已加入白名单", 0).show();
                        } catch (Throwable ignored) {
                        }
                        hidePanel();
                      }
                    });
                card.addView(allowBtn);
                Button killBtn = new Button(LockKillerService.this);
                killBtn.setText("卸载它（推荐）");
                killBtn.setOnClickListener(
                    new View.OnClickListener() {
                      @Override
                      public void onClick(View view) {
                        A11yUninstaller.request(LockKillerService.this, pkg);
                        hidePanel();
                      }
                    });
                card.addView(killBtn);
                Button closeBtn = new Button(LockKillerService.this);
                closeBtn.setText("关闭");
                closeBtn.setOnClickListener(
                    new View.OnClickListener() {
                      @Override
                      public void onClick(View view) {
                        hidePanel();
                      }
                    });
                card.addView(closeBtn);
                panelOverlay.removeAllViews();
                panelOverlay.addView(card, cardParams());
                if (!panelShown) {
                  attachPanelOverlay();
                  panelShown = true;
                }
                buzz(40);
                handler.removeCallbacks(panelAutoClose);
                handler.postDelayed(panelAutoClose, 30000L);
              } catch (Throwable t) {
                Log.w(TAG, "showVolumeGuardPanel: " + t);
              }
            }
          });
    } catch (Throwable ignored) {
    }
  }

  /** v4.40：被停止/卸载/强停时立即弹出的自保面板 */
  public void showStopGuardPanel(final String title, final String body, final String suspectPkg) {
    // 不再弹全屏遮罩：只提示 + 通知，避免挡住音量/悬浮球/触摸
    try {
      addLog(title + "：" + body);
      Toast.makeText(this, title + "（已记录，可在通知栏查看）", Toast.LENGTH_LONG).show();
      android.app.NotificationManager nm =
          (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
      if (nm != null) {
        String ch = "mk_core";
        if (Build.VERSION.SDK_INT >= 26) {
          android.app.NotificationChannel c =
              new android.app.NotificationChannel(ch, "神游安全", android.app.NotificationManager.IMPORTANCE_DEFAULT);
          nm.createNotificationChannel(c);
        }
        android.app.PendingIntent pi =
            android.app.PendingIntent.getActivity(
                this,
                91,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0));
        android.app.Notification.Builder b =
            Build.VERSION.SDK_INT >= 26
                ? new android.app.Notification.Builder(this, ch)
                : new android.app.Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(new android.app.Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi);
        nm.notify(91, b.build());
      }
    } catch (Throwable t) {
      Log.w(TAG, "showStopGuardPanel: " + t);
    }
  }

  public void hidePanel() {
    try {
      if (immersiveSet) {
        immersiveSet = false;
        Bg.run("lk-hide-immersive", 
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    Shell.run("settings put global policy_control null");
                  }
                });
      }
    } catch (Throwable ignored) {
    }
    try {
      this.handler.removeCallbacks(this.panelAutoClose);
    } catch (Throwable ignored) {
    }
    this.panelSuppress = false;
    this.handler.removeCallbacks(this.panelPurge);
    if (this.suppressCount > 0) {
      addLog("面板关闭：压制期间共清理 " + this.suppressCount + " 次");
      this.suppressCount = 0;
    }
    for (View v : new java.util.ArrayList<View>(this.panelViews)) {
      try {
        if (v != null && v.isAttachedToWindow() && this.windowManager != null) {
          this.windowManager.removeView(v);
        }
      } catch (Throwable ignored) {
      }
    }
    java.util.List<View> stuckPanel = new java.util.ArrayList<>();
    for (View v : new java.util.ArrayList<View>(this.panelViews)) {
      try {
        if (v != null && v.isAttachedToWindow()) {
          stuckPanel.add(v);
        }
      } catch (Throwable ignored) {
        stuckPanel.add(v);
      }
    }
    this.panelViews.clear();
    this.panelViews.addAll(stuckPanel);
    LinearLayout linearLayout = this.panelOverlay;
    if (linearLayout != null && this.windowManager != null) {
      try {
        if (linearLayout.isAttachedToWindow()) {
          this.windowManager.removeView(this.panelOverlay);
        }
      } catch (Exception unused) {
      }
    }
    this.panelShown = false;
    verifyOverlaysGone("hidePanel");
  }

  public boolean isBallShown() {
    return this.ballShown;
  }

  public boolean isSafePackage(String str) {
    return isSafe(str);
  }

  public void killAllAndShow() {
    KeepAlive.wake(this, 30000L, "killall");
    if (cacheEntries == null) {
      // v4.85：只打开一次面板，后台收集缓存；不再回调 killAllAndShow（否则第二次会把它关掉）
      showAppPicker();
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  LockKillerService.this.collectEntriesFresh();
                }
              });
      return;
    }
    List<Entry> listCollectEntries = collectEntries();
    if (Cap.mustUseA11y(this)) {
      KeepAlive.wake(this, 20000L, "shieldall");
      buzz(45);
      Shield.engageAllAsync(
          this,
          this,
          this.handler,
          new Shield.Callback() {
            @Override // com.maojieshenyou.app.Shield.Callback
            public void done(int i) {
              String str;
              LockKillerService.addLog("一键压制（纯无障碍）：处理 " + i + " 个应用");
              LockKillerService lockKillerService = LockKillerService.this;
              if (i > 0) {
                str = "已压制 " + i + " 个可疑应用";
              } else {
                str = "没有发现需要压制的应用";
              }
              Toast.makeText(lockKillerService, str, 1).show();
            }
          });
      showAppPicker();
      return;
    }
    if (listCollectEntries.isEmpty()) {
      Toast.makeText(this, "没有需要停止的应用", 0).show();
      showAppPicker();
      return;
    }
    final ArrayList<String> arrayList = new ArrayList<>(StrongKill.allTargets(this));
    final int size = arrayList.size();
    if (size == 0) {
      Toast.makeText(this, "没有可停止的非白名单应用", 0).show();
      showAppPicker();
      return;
    }
    addLog("一键清场：正在强杀 " + size + " 个非白名单应用（白名单/系统保留）");
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                final int n = StrongKill.stopAll(LockKillerService.this, arrayList, 2);
                try { SelfGuard.noteKilled(LockKillerService.this, arrayList); } catch (Throwable ignored) {}
                LockKillerService.this.handler.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        Toast.makeText(LockKillerService.this, "已强杀 " + n + " 个非白名单应用", 1)
                            .show();
                        LockKillerService.addLog("一键清场完成：已强杀 " + n + " 个应用");
                      }
                    });
              }
            });
    showAppPicker();
  }

  public void killCurrentForeground() {
    String str = this.lastForeground;
    if (str == null || isSafe(str)) {
      Toast.makeText(this, "当前无异常应用", 0).show();
    } else {
      shellKill(str);
    }
  }

  private long lastContentEventAt = 0L;

  // 抢屏行为检测：同一第三方应用 8 秒内 5 次切到前台，且 8 秒内没有任何用户输入。
  private static final long BURST_WINDOW_MS = 8000L;
  private static final int BURST_COUNT = 5;
  private static final long BURST_COOLDOWN_MS = 30000L;
  private final Object burstLock = new Object();
  private final java.util.HashMap<String, java.util.ArrayDeque<Long>> burstHits =
      new java.util.HashMap<String, java.util.ArrayDeque<Long>>();
  private volatile long lastUserInputAt = 0L;
  private String lastBurstPkg = null;
  private long lastBurstHandledAt = 0L;
  private String lastBurstHandledPkg = null;
  private String homePkgCache = null;
  private long homePkgCachedAt = 0L;
  private String imePkgCache = null;
  private long imePkgCachedAt = 0L;

  private void rememberForeground(String pkg) {
    try {
      if (pkg == null || pkg.length() == 0) {
        return;
      }
      this.getSharedPreferences("lk_prefs", 0).edit().putString("last_fg", pkg).apply();
    } catch (Throwable ignored) {
    }
  }

  private void markUserInput() {
    lastUserInputAt = android.os.SystemClock.uptimeMillis();
    synchronized (burstLock) {
      burstHits.clear();
      lastBurstPkg = null;
    }
  }

  private String resolveHomePkg() {
    long now = android.os.SystemClock.uptimeMillis();
    if (now - homePkgCachedAt < 30000L) return homePkgCache;
    homePkgCachedAt = now;
    try {
      android.content.Intent home =
          new android.content.Intent(android.content.Intent.ACTION_MAIN);
      home.addCategory(android.content.Intent.CATEGORY_HOME);
      android.content.pm.ResolveInfo ri =
          getPackageManager().resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
      homePkgCache = ri != null && ri.activityInfo != null ? ri.activityInfo.packageName : null;
    } catch (Throwable ignored) {
      homePkgCache = null;
    }
    return homePkgCache;
  }

  private String resolveImePkg() {
    long now = android.os.SystemClock.uptimeMillis();
    if (now - imePkgCachedAt < 30000L) return imePkgCache;
    imePkgCachedAt = now;
    try {
      String ime = android.provider.Settings.Secure.getString(
          getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
      int slash = ime == null ? -1 : ime.indexOf('/');
      imePkgCache = slash > 0 ? ime.substring(0, slash) : null;
    } catch (Throwable ignored) {
      imePkgCache = null;
    }
    return imePkgCache;
  }

  private boolean isBurstExcluded(String pkg) {
    if (pkg == null || pkg.isEmpty()) return true;
    if (isSafe(pkg)) return true;
    if (Whitelist.isProtected(this, pkg)) return true;
    String home = resolveHomePkg();
    if (home != null && home.equals(pkg)) return true;
    String ime = resolveImePkg();
    return ime != null && ime.equals(pkg);
  }

  private void trackForegroundBurst(final String pkg) {
    if (pkg == null || pkg.isEmpty()) return;
    long now = android.os.SystemClock.uptimeMillis();
    synchronized (burstLock) {
      if (pkg.equals(lastBurstPkg)) return;
      lastBurstPkg = pkg;
    }
    if (isBurstExcluded(pkg)) {
      synchronized (burstLock) {
        burstHits.remove(pkg);
      }
      return;
    }
    int count = 0;
    boolean trigger = false;
    synchronized (burstLock) {
      if (now - lastUserInputAt < BURST_WINDOW_MS) {
        burstHits.remove(pkg);
        return;
      }
      java.util.ArrayDeque<Long> q = burstHits.get(pkg);
      if (q == null) {
        q = new java.util.ArrayDeque<Long>();
        burstHits.put(pkg, q);
      }
      q.addLast(Long.valueOf(now));
      while (!q.isEmpty() && now - q.peekFirst().longValue() > BURST_WINDOW_MS) q.removeFirst();
      if (q.size() >= BURST_COUNT) {
        if (pkg.equals(lastBurstHandledPkg) && now - lastBurstHandledAt < BURST_COOLDOWN_MS) {
          q.clear();
          return;
        }
        count = q.size();
        q.clear();
        lastBurstHandledAt = now;
        lastBurstHandledPkg = pkg;
        trigger = true;
      }
      if (burstHits.size() > 32) {
        java.util.Iterator<java.util.Map.Entry<String, java.util.ArrayDeque<Long>>> it =
            burstHits.entrySet().iterator();
        while (it.hasNext()) {
          java.util.ArrayDeque<Long> dq = it.next().getValue();
          if (dq == null || dq.isEmpty()) it.remove();
        }
      }
    }
    if (trigger) handleForegroundBurst(pkg, count);
  }

  private void handleForegroundBurst(String pkg, int count) {
    try {
      addLog("抢屏行为检测: " + pkg + " 8秒内 " + count + " 次（无用户输入），进入锁机处置");
      if (AdminRemover.isAdminActive(this, pkg)) {
        AdminRemover.request(this, pkg);
        return;
      }
      Shield.lockdownAndShield(this, pkg, "抢屏行为");
    } catch (Throwable ignored) {
    }
  }

  private void onAccessibilityEventInner(AccessibilityEvent accessibilityEvent) {
    try {
      CharSequence ep = accessibilityEvent == null ? null : accessibilityEvent.getPackageName();
      if (ep != null
          && PrivilegeMonitor.isBlocked(ep.toString())
          && !Whitelist.isProtected(this, ep.toString())) {
        performGlobalAction(GLOBAL_ACTION_BACK);
        Shell.run("am force-stop " + ep);
        return;
      }
    } catch (Throwable ignored) {
    }

    if (accessibilityEvent == null) {
      return;
    }
    int et0 = accessibilityEvent.getEventType();
    // 用户输入只用于抢屏判据，快速更新后立刻返回，不进入后面的处理链。
    if (et0 == AccessibilityEvent.TYPE_VIEW_CLICKED
        || et0 == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        || et0 == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
      markUserInput();
      return;
    }
    // v4.66：只处理窗口状态/窗口列表，内容变化节流，减少事件风暴
    if (et0 != 32 && et0 != 2048 && et0 != 4194304) {
      return;
    }
    if (et0 == 2048) {
      long nowEv = android.os.SystemClock.uptimeMillis();
      if (nowEv - this.lastContentEventAt < 600L) {
        return;
      }
      this.lastContentEventAt = nowEv;
    }
    try {
      StopGuard.onA11yEvent(this, accessibilityEvent);
    } catch (Throwable ignored) {
    }
    try {
      AdminRemover.handleEvent(this, accessibilityEvent);
      A11yUninstaller.handleEvent(this, accessibilityEvent);
    } catch (Throwable ignored) {
    }
    try {
      if (!this.inert && masterOn()) {
        int eventType = accessibilityEvent.getEventType();
        if (eventType == 32 || eventType == 4194304 || eventType == 2048) {
          CharSequence packageName = accessibilityEvent.getPackageName();
          if (packageName != null) {
            final String string = packageName.toString();
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && ResponseMode.mode(this) >= ResponseMode.DEFEND) {
              trackForegroundBurst(string);
            }
            // 前台锁机/设备管理员/无障碍应用：不等 3 秒观察，直接进入反制
            // v11.3：锁机/霸屏应用在「神游模式」下也要立即反制，不再只限神罚模式
            if (!isSafe(string)
                && !string.equals(getPackageName())
                && ResponseMode.mode(this) >= ResponseMode.DEFEND
                && com.maojieshenyou.app.PrivilegeMonitor.isLockApp(this, string)) {
              addLog("锁机应用前台拦截: " + string);
              if (AdminRemover.isAdminActive(this, string)) {
                AdminRemover.request(this, string);
                return;
              }
              Shield.lockdownAndShield(this, string, "前台锁机");
              Shield.strike(this, this, string);
              com.maojieshenyou.app.defense.CounterStrike.strike(
                  this, string, com.maojieshenyou.app.defense.CounterStrike.L4, "锁机应用前台");
            }
            // 悬浮球统一由 BallOverlay 单实例管理，这里不再随前台切换隐藏/重建
            try {
              if (!isSafe(string)
                  && !string.equals(getPackageName())
                  && ResponseMode.mode(this) >= ResponseMode.DEFEND) {
                final String fgCheck = string;
                Bg.run("lk-hijack-check", new Runnable() { public void run() {
                  try { HijackGuard.check(LockKillerService.this, fgCheck); } catch (Throwable ignored) {}
                }});
              }
            } catch (Throwable ignored) {
            }
            if (this.panelSuppress
                && !isSafe(string)
                && !string.equals(getPackageName())
                && !Whitelist.isProtected(this, string)
                && !Whitelist.isScreenRecorder(string)) {
              addLog("面板压制：拦截启动 " + string);
              shellKill(string);
            }
            boolean z =
                string.equals(this.lastShieldPkg)
                    && System.currentTimeMillis() - this.lastShieldAt < 3000;
            if (eventType == 32
                && !z
                && !string.equals(getPackageName())
                && !string.equals("com.dsh.client")
                && Cap.mustUseA11y(this)) {
              if (Shield.isIsolated(this, string)) {
                addLog("隔离名单拦下：" + string);
                this.lastShieldPkg = string;
                this.lastShieldAt = System.currentTimeMillis();
                Shield.strike(this, this, string);
              } else if (Shield.shouldShield(this, this, string) && !this.panelSuppress) {
                this.handler.removeCallbacks(this.shieldProbe);
                Runnable runnable =
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        LockKillerService lockKillerService = LockKillerService.this;
                        if (Shield.shouldShield(lockKillerService, lockKillerService, string)) {
                          LockKillerService.this.lastShieldPkg = string;
                          LockKillerService.this.lastShieldAt = System.currentTimeMillis();
                          LockKillerService lockKillerService2 = LockKillerService.this;
                          Shield.strike(lockKillerService2, lockKillerService2, string);
                        }
                      }
                    };
                this.shieldProbe = runnable;
                this.handler.postDelayed(runnable, 600L);
              }
            }
            if (Shield.revokeActive()) {
              autoRevokeTick();
            }
            if (!string.equals(this.lastForeground)) {
              this.lastForeground = string;
              try {
                if (GameAuto.enabled(LockKillerService.this)) {
                  GameAuto.onForeground(LockKillerService.this, string);
                }
              } catch (Throwable ignored) {
              }
              synchronized (RECENT_FG) {
                if (!string.equals(getPackageName())
                    && !string.equals(RECENT_FG.peekFirst())) {
                  RECENT_FG.addFirst(string);
                  while (RECENT_FG.size() > 5) RECENT_FG.removeLast();
                }
              }
              rememberForeground(string);
              this.lastFgChangeAt = System.currentTimeMillis();
              if (string != null
                  && !string.equals("com.android.systemui")
                  && !string.equals("com.miui.securitycenter")
                  && !string.contains("launcher")
                  && !string.contains("Launcher")
                  && !string.equals("android")
                  && !string.equals(getPackageName())
                  && !string.equals("com.dsh.client")) {
                this.lastAppForeground = string;
              }
              this.handler.removeCallbacks(this.autoKill);
              if (DefenseMode.get(LockKillerService.this) != DefenseMode.A11Y
                  && isProtectOn() && !isSafe(string) && isAutoProtectTarget(string)) {
                int hits = recordSecurityHit(string);
                double score = securityScore(string);
                if (score >= SECURITY_UNINSTALL_HITS
                    && DefenseMode.canAutoUninstall(LockKillerService.this)) {
                  addLog("自动防护 10 分钟内累计 " + score + " 次，自动卸载: " + string);
                  uninstallSecurityTarget(string);
                } else if (score >= SECURITY_UNINSTALL_HITS) {
                  boolean danger =
                      VirusDb.isKnownVirus(string) || string.toLowerCase().contains(".lock") || hasHighPrivilege(string) || isAutoProtectTarget(string);
                  if (danger) {
                    addLog("自动防护累计 " + score + " 次（病毒/锁机特征）→ 隔离: " + string);
                    Quarantine.apply(LockKillerService.this, string, "自动防护累计");
                  } else {
                    addLog("自动防护累计 " + score + " 次 → 仅观察，不隔离: " + string);
                  }
                } else {
                  addLog("自动防护命中目标（累计 " + score + " 次）: " + string);
                  this.handler.postDelayed(this.autoKill, PROTECT_TIMEOUT_MS);
                }
              }
            }
          }
          if (eventType == 4194304) {
            checkForeignAccessibilityOverlay();
          }
        }
      }
    } catch (Throwable th) {
      Log.w(TAG, "onAccessibilityEvent 异常: " + th);
    }
  }

  @Override // android.app.Service
  public void onDestroy() {
    try {
      A11yGuard.onUnbound();
    } catch (Throwable ignored) {
    }
    cleanupWindows();
    try {
      new File(getFilesDir(), "a11y_hb").delete();
    } catch (Throwable unused) {
    }
    try {
      sendBroadcast(new Intent("com.maojieshenyou.app.A11Y_OFF"));
    } catch (Throwable unused2) {
    }
    destroyed = true;
    volStarted = false;
    this.handler.removeCallbacksAndMessages(null);
    try {
      if (this.tickReceiver != null) unregisterReceiver(this.tickReceiver);
    } catch (Throwable ignored) {}
    try {
      if (this.hideBallReceiver != null) unregisterReceiver(this.hideBallReceiver);
    } catch (Throwable ignored) {}
    try {
      if (this.debugGuardReceiver != null) unregisterReceiver(this.debugGuardReceiver);
    } catch (Throwable ignored) {}
    try {
      if (this.pkgChangeReceiver != null) unregisterReceiver(this.pkgChangeReceiver);
    } catch (Throwable ignored) {}
    this.tickReceiver = null;
    this.hideBallReceiver = null;
    this.debugGuardReceiver = null;
    this.pkgChangeReceiver = null;
    try {
      SensorManager sensorManager = this.sensorManager;
      if (sensorManager != null) {
        sensorManager.unregisterListener(this.shakeListener);
      }
    } catch (Throwable unused3) {
    }
    try {
      if (this.volReceiver != null) unregisterReceiver(this.volReceiver);
    } catch (Throwable ignored) {
    }
    this.volReceiver = null;
    this.sensorManager = null;
    this.volPolling = false;
    try {
      if (keyThread != null) keyThread.quitSafely();
    } catch (Throwable ignored) {
    }
    try {
      if (evThread != null) evThread.quitSafely();
    } catch (Throwable ignored) {
    }
    keyHandler = null;
    keyThread = null;
    hideFloatingBall();
    hidePanel();
    if (instance == this) {
      instance = null;
    }
    addLog("无障碍服务已停止");
    super.onDestroy();
  }

  // v11.3：无障碍事件离开主线程，避免 strike/Shell 把 UI 卡死
  private android.os.HandlerThread evThread;
  private volatile android.os.Handler evHandler;
  private volatile int evPending = 0;

  private void ensureEventThread() {
    if (evHandler != null) return;
    synchronized (this) {
      if (evHandler != null) return;
      evThread = new android.os.HandlerThread("lk-a11y-events");
      evThread.start();
      evHandler = new android.os.Handler(evThread.getLooper());
    }
  }

  @Override // android.accessibilityservice.AccessibilityService
  public void onAccessibilityEvent(final AccessibilityEvent e) {
    if (e == null) return;
    final int type = e.getEventType();
    if (type != 32 && type != 2048 && type != 4194304) {
      // 内容变化等低频事件仍走原逻辑（内部已有节流）
      onAccessibilityEventInner(e);
      return;
    }
    if (evPending > 24) {
      Log.w(TAG, "无障碍事件积压，丢弃本次 type=" + type);
      return;
    }
    ensureEventThread();
    final android.os.Handler h = evHandler;
    if (h == null) {
      onAccessibilityEventInner(e);
      return;
    }
    AccessibilityEvent copy = null;
    try {
      copy = AccessibilityEvent.obtain(e);
    } catch (Throwable ignored) {
    }
    if (copy == null) {
      onAccessibilityEventInner(e);
      return;
    }
    final AccessibilityEvent ev = copy;
    evPending++;
    h.post(
        new Runnable() {
          public void run() {
            try {
              onAccessibilityEventInner(ev);
            } catch (Throwable ignored) {
            } finally {
              try {
                ev.recycle();
              } catch (Throwable ignored) {
              }
              evPending--;
            }
          }
        });
  }

  @Override // android.accessibilityservice.AccessibilityService
  public void onInterrupt() {}

  // v11.3：按键处理搬到独立线程，避免主线程被强杀/面板工作阻塞导致丢按键
  private android.os.HandlerThread keyThread;
  private volatile android.os.Handler keyHandler;

  private void ensureKeyHandler() {
    if (keyHandler != null) return;
    synchronized (this) {
      if (keyHandler != null) return;
      keyThread = new android.os.HandlerThread("lk-keys");
      keyThread.start();
      keyHandler = new android.os.Handler(keyThread.getLooper());
    }
  }

  @Override // android.accessibilityservice.AccessibilityService
  protected boolean onKeyEvent(final KeyEvent keyEvent) {
    try {
      if (keyEvent == null) return false;
      final int code = keyEvent.getKeyCode();
      final int action = keyEvent.getAction();
      final int repeat = keyEvent.getRepeatCount();
      if (code != 24 && code != 25 && code != 26 && code != 4) {
        return onKeyEventInner(keyEvent); // 其它键不接管，直接走原逻辑
      }
      ensureKeyHandler();
      final android.os.Handler h = keyHandler;
      if (h == null) return onKeyEventInner(keyEvent);
      if (h.hasMessages(0)) {
        Log.w(TAG, "按键队列积压，跳过本次 code=" + code);
      }
      final long t = SystemClock.uptimeMillis();
      h.post(
          new Runnable() {
            public void run() {
              try {
                KeyEvent k = new KeyEvent(t, t, action, code, repeat);
                onKeyEventInner(k);
              } catch (Throwable ignored) {
              }
            }
          });
      // 关键：音量/电源键不消费。历史无障碍 XML 仍带 canRequestFilterKeyEvents，
      // MIUI 会把物理音量键派发到本服务；若 onKeyEvent 返回 true，系统会认为无障碍已处理，
      // 于是既不调音量也不弹音量条（实测 MiuiInputKey: application accessibility handled this event）。
      // 返回 false 让事件继续交给系统/前台应用；三连按计数仍由 root volwatch 负责。
      return false;
    } catch (Throwable t) {
      Log.w(TAG, "onKeyEvent 异常（已兜底）: " + t);
      return false;
    }
  }

  private volatile long lastTriggerAt = 0L;
  private volatile long lastPanelKeyKillAt = 0L;
  private volatile long lastKeyPrefAt = 0L;

  private boolean onKeyEventInner(KeyEvent keyEvent) {
    // v11.2：长按产生的重复事件不算次数，否则按住音量键会疯狂触发/刷屏
    try {
      if (keyEvent != null && keyEvent.getRepeatCount() > 0) return false;
    } catch (Throwable ignored) {
    }
    if (keyEvent == null) {
      return false;
    }
    int emergencyKey = keyEvent.getKeyCode();
    try {
      Log.i(
          TAG,
          "key event code="
              + emergencyKey
              + " action="
              + keyEvent.getAction()
              + " repeat="
              + keyEvent.getRepeatCount());
    } catch (Throwable ignored) {
    }
    if (com.maojieshenyou.app.PanelOverlay.isOpen()
        && keyEvent.getAction() == 0
        && (emergencyKey == 24 || emergencyKey == 25)) {
      long nowK = SystemClock.uptimeMillis();
      if (nowK - this.lastPanelKeyKillAt > 800) {
        this.lastPanelKeyKillAt = nowK;
        final String fg = currentAppForeground();
        Bg.run(
                new Runnable() {
                  public void run() {
                    try {
                      if (fg != null
                          && !fg.equals(getPackageName())
                          && !Whitelist.isProtected(LockKillerService.this, fg)) {
                        Shell.run(
                            "am force-stop "
                                + fg
                                + " 2>/dev/null; for x in $(pidof "
                                + fg
                                + "); do kill -9 $x 2>/dev/null; done");
                        addLog("面板音量键：强停 " + fg);
                      }
                    } catch (Throwable ignored) {
                    }
                  }
                });
      }
      return true;
    }
    boolean overlayActive =
        this.panelShown
            || this.shieldOverlay != null
            || this.askOverlay != null
            || !this.shieldViews.isEmpty()
            || !this.panelViews.isEmpty();
    // v4.85：覆盖层在场时，只允许 BACK/电源 关闭；音量键保留给“音量×5 紧急解除”，
    // 避免打开处置面板后按音量键立刻触发 emergencyRelease，把面板关掉。
    if (overlayActive && keyEvent.getAction() == 0 && (emergencyKey == 4 || emergencyKey == 26)) {
      emergencyRelease();
      return true;
    }
    // 音量减连按：紧急解除全部覆盖层（兜底逃生）
    // v11.2：只在真的有覆盖层时介入，且阈值必须大于“触发连按”次数，否则音量减永远到不了 triggerAll
    boolean hasOverlay =
        this.panelShown
            || this.shieldOverlay != null
            || this.askOverlay != null
            || !this.shieldViews.isEmpty()
            || !this.panelViews.isEmpty();
    if (emergencyKey == 25 && keyEvent.getAction() == 0 && hasOverlay) {
      long now = SystemClock.uptimeMillis();
      if (now - this.lastVolDownAt > 4000) {
        this.lastVolDownAt = now;
        this.volDownCount = 0;
      }
      this.volDownCount++;
      if (this.volDownCount >= Math.max(5, requiredPresses() + 1)) {
        this.volDownCount = 0;
        emergencyRelease();
        return true;
      }
    }
    if (!masterOn()) {
      return false;
    }
    if (keyEvent.getKeyCode() == 24 || keyEvent.getKeyCode() == 25) {
      long nowK = System.currentTimeMillis();
      this.lastVolumeKeyAt = nowK;
      if (nowK - this.lastKeyPrefAt > 5000L) {
        this.lastKeyPrefAt = nowK;
        try {
          getSharedPreferences("lk_prefs", 0).edit().putLong("last_key_at", nowK).apply();
        } catch (Throwable ignored) {
        }
      }
    }
    if (keyEvent != null) {
      try {
        if (keyEvent.getAction() == 0) {
          int keyCode = keyEvent.getKeyCode();
          boolean z = keyCode == 24 || keyCode == 25;
          boolean z2 = false; // v11.3：电源键连按已移除
          if (!z && !z2) {
            return false;
          }
          if (z && !volOn()) {
            return false;
          }
          // v4.31：手动连按触发保留（媒体场景也要能自救），不再跳过
          long jUptimeMillis = SystemClock.uptimeMillis();
          if (jUptimeMillis - this.lastKeyTime > 2500) {
            this.keyCount = 0;
          }
          this.lastKeyTime = jUptimeMillis;
          int i = this.keyCount + 1;
          this.keyCount = i;
          Log.i(TAG, "按键计数 " + i + "/" + requiredPresses() + " code=" + keyCode);
          if (i >= requiredPresses()) {
            this.keyCount = 0;
            triggerAll(z ? ("音量键×" + requiredPresses()) : ("电源键×" + requiredPresses()));
            return true;
          }
        }
      } catch (Throwable unused) {
      }
    }
    return false;
  }

  @Override // android.accessibilityservice.AccessibilityService
  protected void onServiceConnected() {
    try {
      A11yGuard.onRebound(this);
    } catch (Throwable ignored) {
    }
    try {
      onServiceConnectedInner();
    } catch (Throwable t) {
      Log.e(TAG, "onServiceConnected 异常（已兜底，服务不再崩溃）: " + t, t);
      addLog("无障碍初始化异常，已兜底: " + t);
    }
  }

  private void onServiceConnectedInner() {
    Sensor defaultSensor;
    super.onServiceConnected();
    try {
      DefenseMode.ensurePrefs(this);
      Whitelist.migrate(this);
    } catch (Throwable ignored) {
    }
    Crash.init(this);
    // v11.3：恢复沉浸策略放到后台，别在主线程跑 su
    Bg.run("lk-policy-reset", 
            new Runnable() {
              public void run() {
                try {
                  Shell.run("settings put global policy_control null");
                } catch (Throwable ignored) {
                }
              }
            });
    try {
      java.io.FileWriter hbw =
          new java.io.FileWriter(new java.io.File(getFilesDir(), "a11y_hb"), false);
      hbw.write(String.valueOf(System.currentTimeMillis()));
      hbw.close();
    } catch (Throwable ignored) {
    }
    Crash.mark("无障碍服务已连接");
    // v11.3：不再调用 setServiceInfo 申请任何按键过滤能力（部分 ROM 会因此吞掉音量键、
    // 并隐藏系统音量条）。音量键三连由 lite 的 getevent 物理监听负责。
    Cap.init(this);
    try { WallpaperGuard.start(this); } catch (Throwable ignored) {}
    startWallpaperWatch();
    Bg.run("lk-volwatch-start", 
            new Runnable() {
              public void run() {
                try {
                  startRootVolumeWatcher();
                } catch (Throwable ignored) {}
              }
            });
    try {
      A11yGuard.watch(this);
    } catch (Throwable ignored) {
    }
    try {
      PrivilegeMonitor.start(this);
    } catch (Throwable ignored) {
    }
    try {
      PrivilegeMonitor.scanNow(this);
    } catch (Throwable ignored) {
    }
    if (!Master.isOn(this)) {
      if (!sleepLogged) {
        sleepLogged = true;
        Log.i(TAG, "总开关休眠中：无障碍服务保持惰性，不执行任何动作");
      }
      this.inert = true;
      return;
    }
    this.inert = false;
    instance = this;
    this.a11yConnected = true;
    this.ballFailCount = 0;
    this.ballRetryAt = 0L;
    AccessibilityServiceInfo serviceInfo = getServiceInfo();
    if (serviceInfo == null) {
      serviceInfo = new AccessibilityServiceInfo();
    }
    serviceInfo.eventTypes =
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            | AccessibilityEvent.TYPE_WINDOWS_CHANGED
            | AccessibilityEvent.TYPE_VIEW_CLICKED
            | AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
            | AccessibilityEvent.TYPE_VIEW_SCROLLED;
    serviceInfo.feedbackType = 16;
    // v11.2 修复：FLAG_REQUEST_FILTER_KEY_EVENTS 是 32，不是 4（4 是触摸探索）。
    // 之前写成 1|4|8|16 导致 onKeyEvent 一次都不会回调 → 音量键/电源键/BACK 全失效。
    serviceInfo.flags =
        1 // DEFAULT
            | 2 // INCLUDE_NOT_IMPORTANT_VIEWS
            | 16 // REPORT_VIEW_IDS
            | 64; // RETRIEVE_INTERACTIVE_WINDOWS → getWindows() 需要
    // 不再申请 FLAG_REQUEST_FILTER_KEY_EVENTS：HyperOS 上申请后系统音量条会被吞掉，
    // 用户按音量键看不到音量条。音量键触发改由 root volwatch/其他通道负责；onKeyEvent 保留兜底。
    // 若系统仍主动回调（例如覆盖层场景），onKeyEvent 照常处理。
    Log.i(TAG, "a11y flags=0x" + Integer.toHexString(serviceInfo.flags));
    serviceInfo.notificationTimeout = 50L;
    setServiceInfo(serviceInfo);
    this.windowManager = (WindowManager) getSystemService("window");
    Whitelist.seedIfNeeded(this);
    KeepAlive.scheduleJob(this);
    KeepAlive.armExact(this, KeepAlive.EXACT_INTERVAL, 0);
    registerTimeTick();
    registerHideBall();
    registerVolumeGuard();
    MainKeepService.ensure(this);
    // 哨兵统一由 CounterBootstrap/SentinelV3 管理（v4.18：无 shell 时不再降级旧版哨兵）
    Shell.init(this);
    try {
      if (debugGuardReceiver == null) {
        debugGuardReceiver =
            new BroadcastReceiver() {
              @Override
              public void onReceive(Context context, Intent intent) {
                try {
                  // API 33 以下动态注册的广播接收器默认导出；DEBUG_GUARD 带特权操作，
                  // 旧系统直接不提供这些调试入口，避免被第三方应用借刀。
                  if (Build.VERSION.SDK_INT < 33) return;
                  String op = intent.getStringExtra("op");
                  String pkg = intent.getStringExtra("pkg");
                  if ("shield".equals(op)) {
                    showShieldOverlay(pkg);
                  } else if ("uninstall".equals(op)) {
                    A11yUninstaller.request(LockKillerService.this, pkg);
                  } else if ("cleanup".equals(op)) {
                    cleanupAfterUninstall(pkg);
                  } else if ("clear".equals(op)) {
                    closeShield();
                    hidePanel();
                    closeSuspectAsk();
                  } else if ("refreshapps".equals(op)) {
                    LockKillerService.onPackageChanged(getApplicationContext());
                  } else if ("admin".equals(op)) {
                    AdminRemover.request(LockKillerService.this, pkg);
                  }
                } catch (Throwable ignored) {
                }
              }
            };
        Compat.registerInternal(
            this, debugGuardReceiver, new IntentFilter("com.maojieshenyou.app.DEBUG_GUARD"));
      }
    } catch (Throwable ignored) {
    }
    try {
      if (pkgChangeReceiver == null) {
        pkgChangeReceiver =
            new BroadcastReceiver() {
              @Override
              public void onReceive(Context context, Intent intent) {
                try {
                  String action = intent == null ? null : intent.getAction();
                  if (Intent.ACTION_PACKAGE_ADDED.equals(action)
                      || Intent.ACTION_PACKAGE_REMOVED.equals(action)
                      || Intent.ACTION_PACKAGE_REPLACED.equals(action)
                      || Intent.ACTION_PACKAGE_CHANGED.equals(action)) {
                    LockKillerService.onPackageChanged(getApplicationContext());
                  }
                } catch (Throwable ignored) {
                }
              }
            };
        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
          registerReceiver(pkgChangeReceiver, pkgFilter, Context.RECEIVER_EXPORTED);
        } else {
          registerReceiver(pkgChangeReceiver, pkgFilter);
        }
      }
    } catch (Throwable ignored) {
    }
    try {
      VolumeGuardA11y.start(this);
    } catch (Throwable ignored) {
    }
    try {
      // v11.3：门禁已下线
    } catch (Throwable ignored) {
    }
    // v11.3：启动不再逐条记录，由 A11yGuard.onRebound 按规则记录
    try {
      StopGuard.checkExitReasons(this);
      final String pendingStop = StopGuard.consumePendingExitAlert(this);
      if (pendingStop != null) {
        this.handler.postDelayed(
            new Runnable() {
              @Override
              public void run() {
                showStopGuardPanel("检测到本应用被外部停止", pendingStop, null);
              }
            },
            1500L);
      }
    } catch (Throwable ignored) {
    }
    // 部署类工作（service.d 脚本、模块引导）放后台，避免主线程等 shell 造成 ANR
    Bg.run("lk-boot-deploy", 
            new Runnable() {
              public void run() {
                try {
                  com.maojieshenyou.app.defense.CounterBootstrap.init(LockKillerService.this);
                } catch (Throwable ignored) {}
              }
            });
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                String tmpTrim;
                final boolean zHasPermission = Shell.shizukuReady();
                final boolean zIsAvailable = RootShell.isAvailable();
                try {
                  tmpTrim = Shell.run("id").trim();
                } catch (Throwable unused) {
                  tmpTrim = "";
                }
                final String strTrim = tmpTrim;
                LockKillerService.this.handler.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        String str;
                        if (zHasPermission) {
                          str = "Shizuku（" + strTrim + "）";
                        } else if (zIsAvailable) {
                          str = "Root（" + strTrim + "）";
                        } else if (Shell.availableFast()) {
                          str = "Shell（" + strTrim + "）";
                        } else {
                          str = "无（请授权）";
                        }
                        LockKillerService.addLog("执行通道: ".concat(str));
                        Log.i(LockKillerService.TAG, "shell id = " + strTrim);
                      }
                    });
              }
            });
    // v11.2：传感器无条件注册，开关在事件里判断；避免"关一次再开就永久不触发"
    registerSensorOnce();
    try {
      ensureInputs();
    } catch (Throwable ignored) {
    }
    try {
      sendBroadcast(new Intent("com.maojieshenyou.app.A11Y_ON"));
    } catch (Throwable unused2) {
    }
    this.handler.removeCallbacks(this.heartbeat);
    this.handler.postDelayed(this.heartbeat, 100L);
    this.handler.removeCallbacks(this.overlayWatchdog);
    this.handler.postDelayed(this.overlayWatchdog, 10000L);
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  AttackGuard.scanAndStrike(LockKillerService.this);
                } catch (Throwable unused3) {
                }
              }
            });
    this.handler.removeCallbacks(this.guardTick);
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  PermGuard.restoreIfNeeded(LockKillerService.this);
                } catch (Throwable unused3) {
                }
              }
            });
    this.handler.postDelayed(this.guardTick, 5000L);
    StringBuilder sb = new StringBuilder("建球条件: ball开关=");
    sb.append(isBallEnabled());
    sb.append(" 悬浮窗权限=");
    sb.append(canDrawOverlay());
    sb.append(" wm=");
    sb.append(this.windowManager != null);
    sb.append(" 临时隐藏到=");
    sb.append(this.ballHiddenUntil);
    Log.i(TAG, sb.toString());
    if (isBallEnabled()) {
      showFloatingBall();
    }
  }

  @Override // android.app.Service
  public boolean onUnbind(Intent intent) {
    try {
      A11yGuard.onUnbound();
    } catch (Throwable ignored) {
    }
    this.a11yConnected = false;
    try {
      this.handler.removeCallbacks(this.overlayWatchdog);
    } catch (Throwable ignored) {
    }
    try {
      VolumeGuardA11y.stop();
    } catch (Throwable ignored) {
    }
    try {
      PermissionGate.stop();
    } catch (Throwable ignored) {
    }
    final boolean awake = Master.isOn(this);
    addLog(awake ? "无障碍服务被解绑（可能被系统关闭），尝试自愈" : "总开关休眠：无障碍已停止（不再自愈）");
    if (awake) {
      try {
        StopGuard.onA11yUnbind(this);
      } catch (Throwable ignored) {
      }
    }
    try {
      new File(getFilesDir(), "a11y_hb").delete();
    } catch (Throwable unused) {
    }
    // v4.66：无障碍断开时保留悬浮球（悬浮窗权限即可），只清理防御面板
    try {
      hidePanel();
      closeSuspectAsk();
      closeShield();
    } catch (Throwable ignored) {
    }
    // v4.82：a11y 断开后把球从 2032 换成 2038 重新挂上
    try {
      this.handler.postDelayed(
          new Runnable() {
            public void run() {
              showFloatingBall();
            }
          },
          800L);
    } catch (Throwable ignored) {
    }
    final Context applicationContext = getApplicationContext();
    if (awake) {
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  try {
                    KeepAlive.forceEnable(applicationContext);
                    Thread.sleep(1500L);
                    KeepAlive.ensureEnabled(applicationContext);
                  } catch (Throwable unused2) {
                  }
                }
              });
    }
    return super.onUnbind(intent);
  }

  public boolean performGlobalActionHome() {
    try {
      return performGlobalAction(2);
    } catch (Throwable unused) {
      return false;
    }
  }

  public void shellKill(final String str) {
    Log.i(TAG, "shellKill " + str + " shell=" + Shell.mode());
    if (str == null) {
      return;
    }
    if (Cap.mustUseA11y(this)) {
      Shield.strike(this, this, str);
      return;
    }
    if (Shell.available()) {
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  Shell.run("am force-stop " + str);
                  LockKillerService.this.handler.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          Toast.makeText(LockKillerService.this, "已强制停止 " + str, 0).show();
                        }
                      });
                }
              });
      return;
    }
    addLog("无执行通道，无法强制停止 " + str);
    escapeLock(str);
  }

  private volatile long lastPanelToggleAt = 0L;
  private volatile boolean immersiveSet = false;

  private void forceKillAllOnce() {
    buzz(80);
    addLog("面板强杀：音量/摇晃触发全面清场");
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  if (Shell.available()) {
                    Shell.run(
                        "cmd statusbar collapse 2>/dev/null; am broadcast -a"
                            + " android.intent.action.CLOSE_SYSTEM_DIALOGS 2>/dev/null");
                    SelfGuard.killRunningNow(LockKillerService.this);
                    SelfGuard.purgeOnce(LockKillerService.this, false);
                  } else {
                    Shield.engageAllAsync(
                        LockKillerService.this,
                        LockKillerService.this,
                        handler,
                        new Shield.Callback() {
                          public void done(int i) {
                            LockKillerService.addLog("纯无障碍面板强杀：" + i + " 个");
                          }
                        });
                  }
                } catch (Throwable ignored) {
                }
              }
            });
  }

  public void showAppPicker() {
    if (!masterOn()) {
      return;
    }
    // v5.18：无障碍实例存在时也统一走新版旧风格多选面板，不再使用旧 UI
    try {
      PanelOverlay.openInApp(this);
      return;
    } catch (Throwable ignored) {
    }
    long panelNow = System.currentTimeMillis();
    if (panelNow - this.lastPanelToggleAt < 900L) {
      return; // v4.88：防止连续触发导致面板反复开关/ANR
    }
    this.lastPanelToggleAt = panelNow;
    try {
      Log.i(TAG, "showAppPicker called, panelShown=" + this.panelShown);
      if (this.panelShown) {
        if (this.panelOverlay != null && this.panelOverlay.isAttachedToWindow()) {
          hidePanel();
          return;
        }
        // 标记还在但窗口已经没了：重置，继续打开
        this.panelShown = false;
        this.panelViews.clear();
      }
      buildPanelOverlay();
      final List<Entry> list = cacheEntries;
      int size = 0;
      LinearLayout linearLayoutBuildPanelCard =
          buildPanelCard(list == null ? new ArrayList<>() : list, list == null);
      this.panelOverlay.removeAllViews();
      this.panelOverlay.addView(linearLayoutBuildPanelCard, cardParams());
      try {
        attachPanelOverlay();
        this.panelShown = true;
        buzz(38);
        stopForegroundAppNow();
        this.panelSuppress = true;
        this.suppressCount = 0;
        this.handler.removeCallbacks(this.panelPurge);
        this.handler.postDelayed(this.panelPurge, 800L);
        this.handler.removeCallbacks(this.panelAutoClose);
        this.handler.postDelayed(this.panelAutoClose, 60000L);
        Log.i(TAG, "panel shown + 持续强杀开启");
        try {
          if (Shell.rootReady()) {
            immersiveSet = true;
            Bg.run("lk-set-immersive", 
                    new Runnable() {
                      public void run() {
                        try {
                          Shell.run("settings put global policy_control immersive.full=*");
                        } catch (Throwable ignored) {
                        }
                      }
                    });
          }
        } catch (Throwable ignored) {
        }
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    final List listCollectEntriesFresh =
                        LockKillerService.this.collectEntriesFresh();
                    LockKillerService.this.handler.post(
                        new Runnable() {
                          @Override // java.lang.Runnable
                          public void run() {
                            try {
                              if (LockKillerService.this.panelShown
                                  && LockKillerService.this.panelOverlay != null
                                  && LockKillerService.this.panelOverlay.isAttachedToWindow()) {
                                if ((list == null ? -1 : list.size())
                                    == listCollectEntriesFresh.size()) {
                                  return;
                                }
                                LockKillerService.this.panelOverlay.removeAllViews();
                                LockKillerService.this.panelOverlay.addView(
                                    LockKillerService.this.buildPanelCard(
                                        listCollectEntriesFresh, false),
                                    LockKillerService.this.cardParams());
                              }
                            } catch (Throwable th) {
                              Log.w(LockKillerService.TAG, "面板刷新失败: " + th);
                            }
                          }
                        });
                  }
                });
        StringBuilder sb = new StringBuilder("打开处置面板，候选 ");
        if (list != null) {
          size = list.size();
        }
        sb.append(size);
        sb.append(" 个");
        addLog(sb.toString());
      } catch (Throwable th) {
        Log.e(TAG, "addView panel failed", th);
        Toast.makeText(this, "面板创建失败: " + th, 1).show();
      }
    } catch (Throwable th2) {
      Log.e(TAG, "showAppPicker 异常", th2);
    }
  }

  public synchronized void showFloatingBall() {
    // v5.28：悬浮球改由 MainKeepService 的普通悬浮窗提供，不再等无障碍
    if (BallOverlay.isEnabled()) return;
    if (BallOverlay.isShown()) return; // v11.2：避免出现两个球
    // v4.82：有 a11y 时用最高层 ACCESSIBILITY_OVERLAY(2032)；a11y 断开退回 APPLICATION_OVERLAY(2038)
    if (this.windowManager == null || LockKillerService.instance == null) {
      return;
    }
    boolean overlayPerm = canDrawOverlay();
    int desiredType;
    if (Build.VERSION.SDK_INT < 26) {
      desiredType = 2002;
    } else if (this.a11yConnected) {
      // 无障碍连接时用最高的 ACCESSIBILITY_OVERLAY，抗普通应用悬浮层覆盖
      desiredType = 2032;
    } else if (overlayPerm) {
      desiredType = 2038;
    } else {
      Toast.makeText(this, "未授予悬浮窗权限", 0).show();
      return;
    }
    if (System.currentTimeMillis() < this.ballRetryAt) {
      return;
    }
    int attachedNow = 0;
    for (View view : new ArrayList<View>(BALL_VIEWS)) {
      if (view != null && view.isAttachedToWindow()) {
        attachedNow++;
        if (this.ballParams != null && this.ballParams.type != desiredType) {
          removeBallWindow();
          break;
        }
        this.ballView = (ImageView) view;
        this.ballShown = true;
      }
    }
    if (attachedNow == 1 && this.ballShown) {
      return;
    }
    if (attachedNow > 1) {
      removeBallWindow();
    }
    removeBallWindow();
    Log.i(TAG, "创建悬浮球（先清残留）");
    // 权限判断已在上方完成
    ImageView imageView = new ImageView(this);
    this.ballView = imageView;
    imageView.setImageResource(R.drawable.ic_ball);
    this.ballView.setScaleType(ImageView.ScaleType.FIT_CENTER);
    WindowManager.LayoutParams layoutParams =
        new WindowManager.LayoutParams(
            dp(58),
            dp(58),
            desiredType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            -3);
    this.ballParams = layoutParams;
    layoutParams.gravity = 8388659;
    this.ballParams.x = 40;
    this.ballParams.y = dp(400);
    this.ballView.setOnTouchListener(
        new View.OnTouchListener() {
          @Override // android.view.View.OnTouchListener
          public boolean onTouch(View view2, MotionEvent motionEvent) {
            try {
              if (LockKillerService.this.ballView != null
                  && LockKillerService.this.windowManager != null
                  && motionEvent != null) {
                int action = motionEvent.getAction();
                if (action == 0) {
                  LockKillerService lockKillerService = LockKillerService.this;
                  lockKillerService.ballStartX = lockKillerService.ballParams.x;
                  LockKillerService lockKillerService2 = LockKillerService.this;
                  lockKillerService2.ballStartY = lockKillerService2.ballParams.y;
                  LockKillerService.this.ballTouchX = motionEvent.getRawX();
                  LockKillerService.this.ballTouchY = motionEvent.getRawY();
                  LockKillerService.this.ballMoved = false;
                  LockKillerService.this.handler.postDelayed(
                      LockKillerService.this.longPressHide, 800L);
                  return true;
                }
                if (action == 1) {
                  LockKillerService.this.handler.removeCallbacks(
                      LockKillerService.this.longPressHide);
                  if (!LockKillerService.this.ballMoved) {
                    LockKillerService.this.killAllAndShow();
                  }
                  return true;
                }
                if (action != 2) {
                  return false;
                }
                int rawX =
                    LockKillerService.this.ballStartX
                        + ((int) (motionEvent.getRawX() - LockKillerService.this.ballTouchX));
                int rawY =
                    LockKillerService.this.ballStartY
                        + ((int) (motionEvent.getRawY() - LockKillerService.this.ballTouchY));
                if (Math.abs(rawX - LockKillerService.this.ballStartX) > 20
                    || Math.abs(rawY - LockKillerService.this.ballStartY) > 20) {
                  LockKillerService.this.ballMoved = true;
                  LockKillerService.this.handler.removeCallbacks(
                      LockKillerService.this.longPressHide);
                }
                long jUptimeMillis = SystemClock.uptimeMillis();
                if (jUptimeMillis - LockKillerService.this.lastLayoutAt >= 16
                    && (rawX != LockKillerService.this.ballParams.x
                        || rawY != LockKillerService.this.ballParams.y)) {
                  LockKillerService.this.ballParams.x = rawX;
                  LockKillerService.this.ballParams.y = rawY;
                  LockKillerService.this.lastLayoutAt = jUptimeMillis;
                  try {
                    LockKillerService.this.windowManager.updateViewLayout(
                        LockKillerService.this.ballView, LockKillerService.this.ballParams);
                  } catch (Throwable unused) {
                  }
                }
                return true;
              }
              return false;
            } catch (Throwable th) {
              Log.w(LockKillerService.TAG, "ball onTouch 异常: " + th);
              return false;
            }
          }
        });
    if (!Master.isOn(this)) {
      addLog("总开关休眠中，不显示悬浮球");
      return;
    }
    try {
      if (this.windowManager == null || LockKillerService.instance == null) {
        this.ballView = null;
        this.ballShown = false;
        return;
      }
      android.os.PowerManager pm = (android.os.PowerManager) getSystemService("power");
      if (pm != null && !pm.isInteractive()) {
        addLog("屏幕关闭，暂不创建悬浮球");
        this.ballView = null;
        this.ballShown = false;
        this.ballRetryAt = System.currentTimeMillis() + 30000L;
        return;
      }
      this.windowManager.addView(this.ballView, this.ballParams);
      BALL_VIEWS.add(this.ballView);
      this.ballShown = true;
      this.ballFailCount = 0;
      this.ballRetryAt = 0L;
      Log.i(TAG, "悬浮球已挂上窗口 type=" + this.ballParams.type + " 累计=" + BALL_VIEWS.size());
      this.handler.removeCallbacks(this.ballRefresh);
      this.handler.postDelayed(this.ballRefresh, 2000L);
      addLog("悬浮球已显示（悬浮窗层级，不依赖无障碍，30 秒置顶刷新）");
    } catch (Exception e) {
      this.ballView = null;
      this.ballShown = false;
      this.ballFailCount++;
      // 失败退避：连续失败越多，重试越慢；避免窗口反复 add/remove 造成屏幕闪烁
      long now = System.currentTimeMillis();
      if (this.ballFailCount >= 3) {
        this.ballFailCount = 3;
      }
      this.ballRetryAt = now + (this.ballFailCount >= 3 ? 300000L : 30000L);
      boolean quiet = now - this.ballToastAt < 120000L;
      if (!quiet) {
        this.ballToastAt = now;
        Log.w(
            TAG,
            "悬浮球创建失败（第 "
                + this.ballFailCount
                + " 次，退避 "
                + (this.ballFailCount >= 3 ? 300 : 30)
                + "s）: "
                + e);
        Toast.makeText(this, "悬浮球暂不可用，已暂停自动重试", 0).show();
        addLog("悬浮球创建失败，已暂停自动重试（可关闭再打开悬浮球重试）");
      }
    }
  }

  public void showShieldOverlay(final String str) {
    showShieldOverlay(str, null);
  }

  /** v4.82：供 Shield 在后台线程请求主线程霸屏 */
  public void postShieldOverlay(final String pkg, final String note) {
    try {
      this.handler.post(
          new Runnable() {
            public void run() {
              showShieldOverlay(pkg, note);
            }
          });
    } catch (Throwable ignored) {
    }
  }

  public void showShieldOverlay(final String str, final String note) {
    try {
      if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
        postShieldOverlay(str, note);
        return;
      }
    } catch (Throwable ignored) {
    }
    if (!masterOn()) {
      return;
    }
    if (System.currentTimeMillis() < shieldSuppressUntil) {
      Log.i(TAG, "shield suppressed after user close");
      return;
    }
    if (str != null && this.shieldOverlay != null && this.shieldOverlay.isAttachedToWindow()
        && str.equals(this.shieldPkg)) {
      return;
    }
    LinearLayout linearLayout;
    try {
      if (str == null) {
        this.handler.post(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                Toast.makeText(LockKillerService.this, "已压制可疑应用", 0).show();
              }
            });
        return;
      }
      if (this.panelShown
          && (linearLayout = this.panelOverlay) != null
          && linearLayout.isAttachedToWindow()) {
        return;
      }
      String tmpString;
      try {
        tmpString =
            getPackageManager()
                .getApplicationLabel(getPackageManager().getApplicationInfo(str, 0))
                .toString();
      } catch (Throwable unused) {
        tmpString = str;
      }
      final String string = tmpString;
      // v4.52：清扫所有历史遮蔽层（可能因 remove 失败变成孤儿窗口）
      for (View v : new java.util.ArrayList<View>(this.shieldViews)) {
        try {
          if (v != null && v.isAttachedToWindow() && this.windowManager != null) {
            this.windowManager.removeView(v);
          }
        } catch (Throwable ignored) {
        }
      }
      this.shieldViews.clear();
      this.shieldOverlay = null;
      this.shieldPkg = null;
      buzz(50);
      LinearLayout linearLayout3 = new LinearLayout(this);
      linearLayout3.setOrientation(1);
      linearLayout3.setGravity(17);
      linearLayout3.setBackgroundColor(Color.parseColor("#E6000000"));
      linearLayout3.setOnClickListener(
          new View.OnClickListener() {
            @Override
            public void onClick(View v) {
              LockKillerService.this.closeShield();
            }
          });
      LinearLayout linearLayout4 = new LinearLayout(this);
      linearLayout4.setOrientation(1);
      GradientDrawable gradientDrawable = new GradientDrawable();
      gradientDrawable.setColor(-1);
      gradientDrawable.setCornerRadius(dp(16));
      linearLayout4.setBackground(gradientDrawable);
      linearLayout4.setPadding(dp(18), dp(18), dp(18), dp(14));
      linearLayout4.setClickable(true);
      TextView textView = new TextView(this);
      textView.setText(note == null ? "⛨ 已压制，屏幕已遮蔽" : "⛨ 已撤销权限，屏幕已霸屏");
      textView.setTextSize(18.0f);
      textView.setTextColor(Color.parseColor("#C62828"));
      textView.setTypeface(null, 1);
      linearLayout4.addView(textView);
      TextView textView2 = new TextView(this);
      textView2.setText(
          "应用："
              + string
              + "\n包名："
              + str
              + (note == null ? "" : "\n\n" + note)
              + "\n\n它已经被踢回桌面、后台进程被清理，\n并且被这层界面盖住——它既进不了前台，\n你也点不到它。\n\n⚠ 当前拦截率约 50%，受系统权限/厂商限制，可能无法阻止或卸载成功。\n\n要彻底解决，请选一个：");
      textView2.setTextSize(13.0f);
      textView2.setTextColor(Color.parseColor("#333333"));
      textView2.setPadding(0, dp(10), 0, dp(14));
      linearLayout4.addView(textView2);
      Button button = new Button(this);
      button.setText("这是正常应用，加入白名单");
      button.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              Shield.addWhitelist(LockKillerService.this, str);
              Toast.makeText(LockKillerService.this, "已加入白名单：" + string, 0).show();
              LockKillerService.addLog("遮蔽层：忽略并加白 " + str);
              LockKillerService.this.closeShield();
            }
          });
      linearLayout4.addView(button);
      Button button2 = new Button(this);
      button2.setText("卸载它（推荐）");
      button2.setTextColor(Color.parseColor("#C62828"));
      button2.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              LockKillerService.addLog("遮蔽层：引导卸载 " + str);
              LockKillerService.this.closeShield();
              new Handler(android.os.Looper.getMainLooper())
                  .postDelayed(
                      new Runnable() {
                        public void run() {
                          Shield.requestUninstall(LockKillerService.this, str);
                        }
                      },
                      250L);
            }
          });
      linearLayout4.addView(button2);
      Button button3 = new Button(this);
      button3.setText("隔离它（永久压制，不卸载）");
      button3.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              Bg.run("lk-isolate-user", new Runnable() {
                public void run() {
                  final boolean ok = Quarantine.apply(LockKillerService.this, str, "用户隔离");
                  LockKillerService.this.handler.post(new Runnable() {
                    public void run() {
                      Toast.makeText(
                              LockKillerService.this,
                              ok ? "已隔离：" + string + "（挂起+断网）"
                                 : "隔离未生效：" + string + "（检查 Root/Shizuku）",
                              1)
                          .show();
                    }
                  });
                }
              });
              StringBuilder sb = new StringBuilder("隔离申请：");
              sb.append(str);
              LockKillerService.addLog(sb.toString());
              LockKillerService.this.closeShield();
            }
          });
      linearLayout4.addView(button3);
      Button button4 = new Button(this);
      button4.setText("顺手关掉它的无障碍权限");
      button4.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              LockKillerService.this.closeShield();
              Shield.startRevoke(LockKillerService.this, str, string);
            }
          });
      linearLayout4.addView(button4);
      Button button5 = new Button(this);
      button5.setText("关闭");
      button5.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              LockKillerService.this.closeShield();
            }
          });
      linearLayout4.addView(button5);
      LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
      layoutParams.setMargins(dp(18), 0, dp(18), 0);
      linearLayout3.addView(linearLayout4, layoutParams);
      int overlayFlags =
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
              | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
              | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
              | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
              | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
      WindowManager.LayoutParams layoutParams2 =
          new WindowManager.LayoutParams(
              -1, -1, Build.VERSION.SDK_INT >= 26 ? 2032 : 2002, overlayFlags, -3);
      layoutParams2.gravity = 17;
      this.shieldOverlay = linearLayout3;
      this.shieldPkg = str;
      this.shieldAt = System.currentTimeMillis();
      this.windowManager.addView(this.shieldOverlay, layoutParams2);
      this.shieldViews.add(this.shieldOverlay);
      this.lastShieldShowAt = System.currentTimeMillis();
      this.handler.removeCallbacks(this.shieldAutoClose);
      this.handler.postDelayed(this.shieldAutoClose, 20000L);
    } catch (Throwable th) {
      Log.w(TAG, "遮蔽层失败: " + th);
    }
  }
}
