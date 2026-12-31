package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Process;
import android.util.LruCache;
import android.widget.ImageView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 统一图标加载：独立线程池；统一转成 96px 小位图缓存，防止大图标撑爆内存。 */
public final class Icons {
  private static final LruCache<String, Drawable> CACHE = new LruCache<>(64);
  private static final ExecutorService EX = Executors.newFixedThreadPool(2);

  private Icons() {}

  public static Drawable get(Context c, String pkg) {
    return pkg == null ? null : CACHE.get(pkg);
  }

  private static Drawable shrink(Context app, Drawable src) {
    if (src == null) return null;
    try {
      Bitmap bm = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
      Canvas cv = new Canvas(bm);
      src.setBounds(0, 0, 96, 96);
      src.draw(cv);
      return new BitmapDrawable(app.getResources(), bm);
    } catch (Throwable t) {
      return src;
    }
  }

  public static void loadAsync(final Context ctx, final String pkg, final ImageView view) {
    if (ctx == null || pkg == null || view == null) return;
    Drawable hit = CACHE.get(pkg);
    if (hit != null) {
      view.setImageDrawable(hit);
      return;
    }
    final Context app = ctx.getApplicationContext();
    EX.execute(new Runnable() {
      @Override public void run() {
        Drawable d = null;
        final int density = app.getResources().getDisplayMetrics().densityDpi;
        try {
          android.content.pm.ApplicationInfo ai = app.getPackageManager().getApplicationInfo(pkg, 0);
          if (ai != null) d = ai.loadIcon(app.getPackageManager());
        } catch (Throwable ignored) {}
        if (d == null) {
          try {
            LauncherApps la = (LauncherApps) app.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la != null) {
              java.util.List<LauncherActivityInfo> list = la.getActivityList(pkg, Process.myUserHandle());
              if (list != null && !list.isEmpty()) {
                LauncherActivityInfo info = list.get(0);
                // density=0 在部分 MIUI/HyperOS 上会退回默认机器人图标，必须用真实 densityDpi
                d = info.getIcon(density > 0 ? density : 96);
                if (d == null) d = info.getIcon(96);
              }
            }
          } catch (Throwable ignored) {}
        }
        if (d == null) {
          try {
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            it.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
            it.setPackage(pkg);
            java.util.List<android.content.pm.ResolveInfo> rs =
                app.getPackageManager().queryIntentActivities(it, 0);
            if (rs != null && !rs.isEmpty() && rs.get(0).activityInfo != null) {
              d = rs.get(0).activityInfo.loadIcon(app.getPackageManager());
            }
          } catch (Throwable ignored) {}
        }
        if (d == null) {
          try { d = app.getPackageManager().getDefaultActivityIcon(); } catch (Throwable ignored) {}
        }
        if (d == null) {
          android.util.Log.w("LKKiller", "图标获取失败: " + pkg + " density=" + density);
        }
        if (d == null) return;
        d = shrink(app, d);
        if (d == null) return;
        CACHE.put(pkg, d);
        final Drawable f = d;
        view.post(new Runnable() { @Override public void run() { view.setImageDrawable(f); } });
      }
    });
  }
}
