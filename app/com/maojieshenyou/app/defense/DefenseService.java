package com.maojieshenyou.app.defense;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * 防御常驻服务：只做三件事—— 1) 起一个前台通知（让进程不容易被系统/对手干掉）； 2) 周期调用 DefenseRuntime.tick()（兜底巡检）； 3) 崩溃/被杀后由
 * START_STICKY + 保活链拉起来。
 *
 * <p>Manifest: <service android:name=".defense.DefenseService" android:exported="false"
 * android:foregroundServiceType="specialUse"/> （Android 14+ 需要 FOREGROUND_SERVICE_SPECIAL_USE 权限与
 * <property> 说明。）
 */
public final class DefenseService extends Service {

  private static final long TICK_MS = 20 * 1000L;
  private static final int NOTI_ID = 0x4C4B4446; // "LKDF"

  private Handler handler;
  private final Runnable ticker =
      new Runnable() {
        public void run() {
          try {
            DefenseRuntime.tick(DefenseService.this);
          } catch (Throwable ignored) {
          }
          handler.postDelayed(this, TICK_MS);
        }
      };

  /** 供 BootReceiver / KeepAliveReceiver 调用的幂等启动 */
  public static void start(Context c) {
    try {
      Intent i = new Intent(c, DefenseService.class);
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        c.startForegroundService(i);
      } else {
        c.startService(i);
      }
    } catch (Throwable ignored) {
    }
  }

  @Override
  public void onCreate() {
    super.onCreate();
    DefenseRuntime.createChannels(this);
    handler = new Handler(Looper.getMainLooper());
    // 前台通知（渠道在 DefenseRuntime.createChannels 里创建）
    try {
      Notification.Builder b;
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        b = new Notification.Builder(this, "lk_guard");
      } else {
        b = new Notification.Builder(this);
      }
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle("防护运行中")
          .setContentText("正在监控针对本应用的攻击")
          .setOngoing(true);
      startForeground(NOTI_ID, b.build());
    } catch (Throwable ignored) {
    }
    DefenseRuntime.attach(this);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    DefenseRuntime.attach(this);
    handler.removeCallbacks(ticker);
    handler.post(ticker);
    return START_STICKY;
  }

  @Override
  public void onDestroy() {
    if (handler != null) {
      handler.removeCallbacks(ticker);
    }
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }
}
