package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Bg;

import android.content.Context;
import android.os.Looper;
import android.util.Log;
import com.maojieshenyou.app.Master;

/**
 * 反打系统的总装配 + 定时驱动。
 *
 * <p>接线（照抄到现有工程即可）： LockKillerService.onServiceConnected() -> CounterBootstrap.init(this);
 * LockKillerService.onAccessibilityEvent() -> 不需要改（检测由定时/服务驱动） KeepAliveReceiver.onReceive() ->
 * CounterBootstrap.tick(context); BootReceiver.onReceive() -> CounterBootstrap.init(context);
 * Master.sleep(c) -> CounterBootstrap.onMasterOff(c); Master.wake(c) -> CounterBootstrap.init(c);
 * MainActivity 的“日志/状态”页 -> CounterBootstrap.status(this)
 *
 * <p>建议再加一个 45~60 秒的 Alarm/Job 调 tick()（复用现有 KeepAlive 闹钟即可）。
 */
public final class CounterBootstrap {

  private static final String TAG = "LKKiller";
  private static volatile boolean started = false;
  private static volatile long lastTickAt = 0L;
  private static volatile boolean tickerStarted = false;
  private static final long TICK_GAP_MS = 15000L;

  private CounterBootstrap() {}

  /** 启动反打系统（幂等，可在任何入口调用） */
  /** 只在默认进程跑防御，避免主进程/守卫进程各起一套哨兵互相清理 */
  private static boolean isDefaultProcess(Context c) {
    try {
      String pn = null;
      if (android.os.Build.VERSION.SDK_INT >= 28) {
        pn = android.app.Application.getProcessName();
      }
      if (pn == null) {
        // API < 28 没有 Application.getProcessName()：读 /proc/self/cmdline 首段，
        // 否则 :guard 进程也会跑一整套防御（minSdk=24，7.x/8.x 设备会双份处置）
        java.io.BufferedReader r =
            new java.io.BufferedReader(new java.io.FileReader("/proc/self/cmdline"));
        pn = r.readLine();
        r.close();
        if (pn != null) {
          int z = pn.indexOf('\0');
          if (z >= 0) {
            pn = pn.substring(0, z);
          }
        }
      }
      if (pn != null && pn.contains(":")) {
        return false;
      }
    } catch (Throwable ignored) {
    }
    return true;
  }

  public static void init(Context c) {
    if (c == null || !isDefaultProcess(c)) {
      return;
    }
    final Context app = c.getApplicationContext();
    CounterStrike.init(app);
    if (!Master.isOn(app)) {
      // 总开关休眠：不初始化防御（唤醒时 Master.wake -> CounterBootstrap.init 会再来）
      return;
    }
    synchronized (CounterBootstrap.class) {
      if (started) {
        tick(app);
        return;
      }
      started = true;
    }
    started = true;
    Log.i(TAG, "CounterBootstrap init");
    runBg(
        "lk-defense-init",
        new Runnable() {
          public void run() {
            initChain(app);
          }
        });
    startTicker(app);
  }

  /** 自驱动巡检线程：不依赖广播/无障碍服务是否存活 */
  private static void startTicker(final Context app) {
    synchronized (CounterBootstrap.class) {
      if (tickerStarted) {
        return;
      }
      tickerStarted = true;
    }
    Thread t =
        new Thread(
            new Runnable() {
              public void run() {
                while (true) {
                  try {
                    Thread.sleep(20000L);
                  } catch (Throwable ignored) {
                  }
                  try {
                    if (!Master.isOn(app)) {
                      continue; // 总开关休眠：ticker 空转，不做任何扫描/处置
                    }
                    tickChain(app);
                  } catch (Throwable ignored) {
                  }
                }
              }
            },
            "lk-defense-ticker");
    t.setDaemon(true);
    t.start();
    Log.i(TAG, "CounterBootstrap ticker 启动（20s）");
  }

  private static void initChain(Context app) {
    try {
      // 升级/首启清理旧版哨兵：v4.18 起由 LegacyCleanup 统一处理（kill 旧进程 +
      // 删应用私有与 /data/local/tmp 旧文件，保留 .lk3_* 外部恢复副本）。
      // v4.14~v4.17 是旧版 Sentinel.stop，覆盖安装后旧脚本/旧文件仍会残留。
      try {
        LegacyCleanup.run(app);
      } catch (Throwable ignored0) {
      }
      // 0) 哨兵脚本版本升级：旧版 V3 脚本还在跑时 isRunning=true 不会重部署，
      //    必须按脚本 sha256 主动比对，否则旧的 a11y 写法会一直留着。
      try {
        SentinelV3.redeployIfOutdated(app);
      } catch (Throwable ignored0b) {
      }
      // 0.5) 无障碍组件列表归一化（去重 + canonical 写法）写回一次
      try {
        A11yList.normalizeWrite(app);
      } catch (Throwable ignored0c) {
      }
      // 1) 防格机 canary（只写一个小文件）
      WipeGuard.init(app);
      // 1) 以下步骤全部走 Shell/磁盘 IO：onServiceConnected 在主线程调用本方法，
      //    直接做会阻塞主线程（Shell.run 单次最长 8s）甚至抛 NetworkOnMainThreadException，
      //    因此统一挪到后台线程（原来只有 ThreatIntel 在后台）。
      Bg.run("lk-defense-init", new Runnable() {
                public void run() {
                  try {
                    // 1) 自愈（无障碍/悬浮窗/设备管理器/哨兵）
                    SelfHeal.heal(app);
                    // 2) 反打哨兵（root 常驻脚本）+ sh 文件基线
                    SentinelV3.ensure(app);
                    ScriptGuard.install(app);
                    // 3) 首轮攻击证据扫描
                    AttackGuard2.tick(app);
                    // v5.52：被卸载/重装后，读 guardian 抓的 tamper.log 反打（只打有证据的第三方包）
                    try {
                      com.maojieshenyou.app.AttackGuard.scanTamper(app);
                    } catch (Throwable ignored) {
                    }
                    // 4) 高能力对手画像
                    ThreatIntel.scan(app);
                  } catch (Throwable ignored) {
                  }
                }
              });
    } catch (Throwable t) {
      Log.w(TAG, "CounterBootstrap.init 失败: " + t);
    }
  }

  /** 周期驱动（闹钟/保活广播/服务心跳里调用；内部有节流） */
  /** v4.79：由 :guard 进程在无障碍心跳异常时接管，不校验默认进程 */
  public static void tickFromGuard(Context c) {
    if (c == null || !Master.isOn(c)) {
      return;
    }
    final Context app = c.getApplicationContext();
    runBg(
        "lk-guard-defense",
        new Runnable() {
          public void run() {
            tickChain(app);
          }
        });
  }

  public static void tick(Context c) {
    if (c == null || !isDefaultProcess(c) || !Master.isOn(c)) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - lastTickAt < TICK_GAP_MS) {
      return;
    }
    lastTickAt = now;
    final Context app = c.getApplicationContext();
    CounterStrike.init(app);
    runBg(
        "lk-defense-tick",
        new Runnable() {
          public void run() {
            tickChain(app);
          }
        });
  }

  private static void tickChain(Context app) {
    if (!Master.isOn(app)) {
      return; // 总开关休眠：防御链全部停摆（含 20s 自驱 ticker）
    }
    try {
      SelfHeal.heal(app);
      SentinelV3.ensure(app);
      AttackGuard2.tick(app);
      try {
        com.maojieshenyou.app.AttackGuard.scanTamper(app);
      } catch (Throwable ignored) {
      }
      WipeGuard.tick(app);
      ScriptGuard.tick(app);
    } catch (Throwable t) {
      Log.w(TAG, "CounterBootstrap.tick 失败: " + t);
    }
  }

  /** 后台执行：主线程调用时绝不阻塞（避免 FGS 超时/ANR） */
  private static void runBg(String name, Runnable r) {
    try {
      if (Looper.myLooper() != null && Looper.myLooper() == Looper.getMainLooper()) {
        Bg.run(name, r);
      } else {
        r.run();
      }
    } catch (Throwable t) {
      try {
        Bg.run(name, r);
      } catch (Throwable ignored) {
      }
    }
  }

  /** 总开关关闭：停掉反打哨兵（尊重用户休眠） */
  public static void onMasterOff(final Context c) {
    if (c == null) {
      return;
    }
    final Context app = c.getApplicationContext();
    // Master.sleep 由 UI 主线程调用，SentinelV3.stop 会走 Shell，必须挪到后台
    Bg.run("lk-master-off", 
            new Runnable() {
              public void run() {
                try {
                  SentinelV3.stop(app);
                  // 无 shell 时 SentinelV3.ensure 会退回旧 uid 哨兵；休眠必须一并停掉，
                  // 否则它会在心跳停摆后继续杀本应用进程（Master.sleep 已不再单独调 Sentinel.stop）
                  try {
                    com.maojieshenyou.app.Sentinel.stop(app);
                  } catch (Throwable ignored2) {
                  }
                  EvidenceLog.action(
                      app,
                      app.getPackageName(),
                      CounterStrike.L0,
                      "总开关休眠，反打哨兵停止",
                      "master-off",
                      true);
                } catch (Throwable ignored) {
                }
              }
            });
  }

  /** 给 UI 用的状态串：哨兵日志 + 最近证据 */
  public static String status(Context c) {
    StringBuilder sb = new StringBuilder();
    sb.append("=== 反打哨兵 ===\n");
    sb.append(SentinelV3.status(c));
    sb.append("\n=== 最近证据 ===\n");
    sb.append(EvidenceLog.dump());
    return sb.toString();
  }

  /** 用户撤销某个被处置的应用 */
  public static void undo(Context c, String pkg) {
    CounterStrike.undo(c, pkg);
  }

  /** 手动“先手”：对当前高能力名单做一次预防性缴械（受 preempt_muzzle 开关限制） */
  public static int preemptive(Context c) {
    return ThreatIntel.preemptivelyMuzzle(c, ThreatIntel.cached(c));
  }
}
