package com.maojieshenyou.app;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** v11.3：统一后台线程池（有界队列），替代散落的 new Thread。 */
public final class Bg {
  /**
   * 统一快通道：不排队，最多 32 条并发；满了就开独立线程，绝不让业务/命令等待 64 长度队列。
   * 长期循环必须用 runDaemon，不能用这里。
   */
  private static final ThreadPoolExecutor FAST =
      new ThreadPoolExecutor(
          4,
          32,
          10L,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<Runnable>(256),
          new ThreadFactory() {
            private int n = 0;

            @Override
            public Thread newThread(Runnable r) {
              Thread t = new Thread(r, "lk-fast-" + (++n));
              t.setDaemon(true);
              return t;
            }
          },
          new java.util.concurrent.RejectedExecutionHandler() {
            @Override
            public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
              dropped.incrementAndGet();
              // 有界队列满：丢弃而不是无限新建 overflow 线程；记录计数便于诊断
              try { android.util.Log.w("LKKiller", "Bg.FAST 队列满，丢弃任务 dropped=" + dropped.get()); } catch (Throwable ignored) {}
            }
          });
  private static final java.util.concurrent.atomic.AtomicLong dropped =
      new java.util.concurrent.atomic.AtomicLong();

  public static long dropped() {
    return dropped.get();
  }

  private Bg() {}

  public static void run(Runnable r) {
    submit(r);
  }

  public static void run(String name, Runnable r) {
    submit(r);
  }

  /**
   * 关键任务通道：独立于普通 POOL，不能排在高耗时 root/Shizuku 命令后面。
   * 普通 POOL 使用有界队列 + DiscardPolicy，队列满时 execute() 不会抛异常，
   * 旧实现因此既可能排队几十秒，也可能任务被静默丢弃。
   */
  private static final ThreadPoolExecutor CRITICAL =
      new ThreadPoolExecutor(
          0,
          32,
          30L,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<Runnable>(128),
          new ThreadFactory() {
            private int n = 0;
            @Override
            public Thread newThread(Runnable r) {
              Thread t = new Thread(r, "lk-critical-" + (++n));
              t.setDaemon(true);
              return t;
            }
          },
          new ThreadPoolExecutor.AbortPolicy());
  private static final Semaphore FALLBACK_PERMITS = new Semaphore(8);

  /** 关键任务：独立线程池，队列满时才退回独立线程。 */
  public static void runOrNewThread(String name, final Runnable r) {
    if (r == null) return;
    try {
      CRITICAL.execute(new Runnable() {
        public void run() {
          try { r.run(); } catch (Throwable ignored) {}
        }
      });
    } catch (Throwable rejected) {
      // 关键任务也不能无限开线程：最多 8 条 fallback，超出记录丢弃
      if (FALLBACK_PERMITS.tryAcquire()) {
        try {
          Thread t = new Thread(new Runnable() {
            public void run() {
              try { r.run(); } catch (Throwable t) {
                try { android.util.Log.w("LKKiller", "Bg critical fallback failed", t); } catch (Throwable ignored) {}
              } finally { FALLBACK_PERMITS.release(); }
            }
          }, name == null ? "lk-fallback" : name);
          t.setDaemon(true);
          t.start();
        } catch (Throwable ignored) {
          FALLBACK_PERMITS.release();
        }
      } else {
        dropped.incrementAndGet();
        try { android.util.Log.w("LKKiller", "Bg.CRITICAL 过载，丢弃 " + name); } catch (Throwable ignored) {}
      }
    }
  }

  /** 长期循环 watcher 专用：不占用业务线程池，也不被业务队列阻塞。 */
  public static void runDaemon(String name, Runnable r) {
    if (r == null) return;
    try {
      Thread t = new Thread(r, name == null ? "lk-daemon" : name);
      t.setDaemon(true);
      t.start();
    } catch (Throwable ignored) {}
  }

  private static void submit(final Runnable r) {
    if (r == null) return;
    try {
      FAST.execute(
          new Runnable() {
            @Override
            public void run() {
              try {
                r.run();
              } catch (Throwable t) {
                try { android.util.Log.w("LKKiller", "Bg task failed", t); } catch (Throwable ignored) {}
              }
            }
          });
    } catch (Throwable t) {
      dropped.incrementAndGet();
      try { android.util.Log.w("LKKiller", "Bg.submit rejected", t); } catch (Throwable ignored) {}
    }
  }
}
