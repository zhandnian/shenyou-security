package com.maojieshenyou.app;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.drawable.Drawable;
import android.os.Process;
import android.util.LruCache;
import android.widget.ImageView;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** 统一图标加载：独立线程池 + 内存缓存 + LauncherApps 兜底，不走通用 Bg 队列。 */
public final class IconLoader {
  private static final LruCache<String, Drawable> CACHE = new LruCache<>(256);
  private static final ExecutorService EX =
      Executors.newFixedThreadPool(
          2,
          new ThreadFactory() {
            private int n = 0;
            @Override public Thread newThread(Runnable r) {
              Thread t = new Thread(r, "lk-icon-" + (++n));
              t.setDaemon(true);
              return t;
            }
          });

  private IconLoader() {}

  public static Drawable cached(String pkg) {
    return pkg == null ? null : CACHE.get(pkg);
  }

  public static void put(String pkg, Drawable d) {
    if (pkg != null && d != null) CACHE.put(pkg, d);
  }

  public static void load(final Context ctx, final String pkg, final ImageView view) {
    if (pkg == null || view == null) return;
    Drawable d = CACHE.get(pkg);
    if (d != null) {
      view.setImageDrawable(d);
      return;
    }
    final Context app = ctx.getApplicationContext();
    EX.execute(new Runnable() {
      @Override public void run() {
        Drawable dd = null;
        try {
          dd = app.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable ignored) {}
        if (dd == null) {
          try {
            LauncherApps la =
                (LauncherApps) app.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la != null) {
              List<LauncherActivityInfo> infos = la.getActivityList(pkg, Process.myUserHandle());
              if (infos != null && !infos.isEmpty()) dd = infos.get(0).getIcon(0);
            }
          } catch (Throwable ignored) {}
        }
        if (dd == null) {
          try { dd = app.getPackageManager().getDefaultActivityIcon(); } catch (Throwable ignored) {}
        }
        if (dd != null) {
          CACHE.put(pkg, dd);
          final Drawable f = dd;
          view.post(new Runnable() { @Override public void run() { view.setImageDrawable(f); } });
        }
      }
    });
  }
}
