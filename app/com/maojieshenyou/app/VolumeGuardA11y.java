package com.maojieshenyou.app;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.maojieshenyou.app.defense.EvidenceLog;

/**
 * v4.49：纯无障碍音量守卫。 检测外部应用修改系统音量 → 立即还原 → 弹面板询问用户（允许/卸载）。 需要 MODIFY_AUDIO_SETTINGS（已通过 manifest
 * 补丁加入）。
 */
public final class VolumeGuardA11y {
  private static final int STREAM = AudioManager.STREAM_MUSIC;
  private static final Handler H = new Handler(Looper.getMainLooper());
  private static volatile boolean running;
  private static volatile int lastVol = -1;
  private static volatile long lastPromptAt;
  private static volatile String lastPromptPkg;
  private static volatile LockKillerService svc;

  private static final Runnable TICK =
      new Runnable() {
        @Override
        public void run() {
          try {
            tick();
          } catch (Throwable ignored) {
          } finally {
            if (running) {
              H.postDelayed(this, 3000L);
            }
          }
        }
      };

  private VolumeGuardA11y() {}

  public static void start(LockKillerService s) {
    if (s == null) {
      return;
    }
    svc = s;
    running = true;
    lastVol = -1;
    Log.i("LKKiller", "VolumeGuardA11y 启动");
    H.removeCallbacks(TICK);
    H.postDelayed(TICK, 2500L);
  }

  public static void stop() {
    running = false;
    H.removeCallbacks(TICK);
    svc = null;
  }

  /** 广播触发：立即检查一次（比轮询更及时，能抓住前台应用） */
  public static void onExternalChange(final LockKillerService s) {
    if (s == null) {
      return;
    }
    svc = s;
    if (!running) {
      running = true;
      lastVol = -1;
    }
    H.post(
        new Runnable() {
          @Override
          public void run() {
            try {
              tick();
            } catch (Throwable ignored) {
            }
          }
        });
  }

  private static void tick() {
    LockKillerService s = svc;
    if (s == null || !running) {
      return;
    }
    if (!s.isMasterOnPublic()) {
      return;
    }
    boolean on = s.getSharedPreferences("lk_prefs", 0).getBoolean("volume_guard", true);
    if (!on) {
      return;
    }
    AudioManager am = (AudioManager) s.getSystemService(Context.AUDIO_SERVICE);
    if (am == null) {
      return;
    }
    int vol = am.getStreamVolume(STREAM);
    int prev = lastVol;
    lastVol = vol;
    if (prev < 0 || vol == prev) {
      return;
    }
    Log.i(
        "LKKiller",
        "VolumeGuardA11y: 音量变化 " + prev + " -> " + vol + " 前台(最近应用)=" + s.lastForegroundPkg());
    // 用户刚按过音量键 → 不算外部修改
    if (s.isVolumeKeyRecent(2000L)) {
      return;
    }
    String fg = s.lastForegroundPkg();
    if (fg == null
        || fg.equals(s.getPackageName())
        || "com.dsharnessmobile.shell".equals(fg)
        || "com.local.deepseekshell.offline".equals(fg)) {
      return;
    }
    // 媒体场景（抖音/快手/音乐等）和系统/白名单不处理
    if (MediaGuard.shouldSkipTrigger(s, fg)) {
      Log.i("LKKiller", "VolumeGuardA11y: 媒体场景，跳过 " + fg);
      return;
    }
    if (s.isSafePackage(fg)) {
      Log.i("LKKiller", "VolumeGuardA11y: 白名单/系统，跳过 " + fg);
      return;
    }
    long now = System.currentTimeMillis();
    if (fg.equals(lastPromptPkg) && now - lastPromptAt < 60000L) {
      revert(am, prev);
      return;
    }
    lastPromptPkg = fg;
    lastPromptAt = now;
    boolean ok = revert(am, prev);
    try {
      EvidenceLog.action(
          s, fg, 1, "检测到应用修改系统音量" + (ok ? "，已还原" : "，还原失败"), "volume-guard-a11y", ok);
    } catch (Throwable ignored) {
    }
    try {
      s.showVolumeGuardPanel(fg, prev, vol, ok);
    } catch (Throwable ignored) {
    }
  }

  private static boolean revert(AudioManager am, int prev) {
    try {
      am.setStreamVolume(STREAM, prev, 0);
      int now = am.getStreamVolume(STREAM);
      lastVol = now;
      Log.i("LKKiller", "VolumeGuardA11y: 还原音量 -> " + prev + "，实际=" + now);
      return now == prev;
    } catch (Throwable t) {
      Log.w("LKKiller", "VolumeGuardA11y: 还原失败 " + t);
      return false;
    }
  }
}
