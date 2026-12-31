package com.maojieshenyou.app;

import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.security.MessageDigest;

/** v11.3：壁纸守护——壁纸被改就开面板持续强杀，并询问是否本人操作（5 秒倒计时）。 */
public final class WallpaperGuard {
  private static final String P = "lk_prefs";
  private static final String K_ON = "wp_guard";
  private static final String K_HASH = "wp_hash";
  private static final String K_PROMPT_TIMES = "wp_prompt_times";

  private static BroadcastReceiver receiver;
  private static View askView;
  private static long lastAskAt = 0L;
  private static String suspect;
  private static volatile long lastPoll = 0L;
  private static volatile boolean asking = false;
  private static final Handler UI = new Handler(Looper.getMainLooper());
  private static volatile long lastEnsureAt = 0L;
  private static final long ENSURE_INTERVAL = 5 * 60 * 1000L;

  private WallpaperGuard() {}

  public static boolean isOn(Context c) {
    return c != null && c.getSharedPreferences(P, 0).getBoolean(K_ON, false);
  }

  /** 把当前壁纸记为守护基线。 */
  public static String setCurrent(Context c) {
    int id = wallpaperId(c);
    String h = hash(c);
    if (id < 0 && h == null) return "读取壁纸失败（动态壁纸不支持）";
    Bg.run("wp-save", new Runnable() { public void run() {
      try {
        java.io.File out = new java.io.File(c.getFilesDir(), "wp_base.png");
        boolean ok = false;
        try {
          // MIUI 主题壁纸：系统实际显示的是 /data/system/theme/wallpaper
          if (RootShell.isAvailable()) {
            RootShell.run("cp -f /data/system/theme/wallpaper " + out.getAbsolutePath()
                + " 2>/dev/null; chmod 644 " + out.getAbsolutePath());
            ok = out.exists() && out.length() > 100000;
          }
        } catch (Throwable ignored) {}
        if (!ok) {
          Bitmap bm = drawableToBitmap(WallpaperManager.getInstance(c));
          if (bm != null) {
            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
            bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
          }
        }
        try {
          java.io.File ext = new java.io.File(c.getExternalFilesDir(null), "wp_base.png");
          java.io.FileInputStream in = new java.io.FileInputStream(out);
          java.io.FileOutputStream eo = new java.io.FileOutputStream(ext);
          byte[] buf = new byte[8192];
          int n;
          while ((n = in.read(buf)) > 0) eo.write(buf, 0, n);
          in.close(); eo.close();
        } catch (Throwable ignored) {}
        LockKillerService.addLog("壁纸守护：基线图片已保存 " + out.length() + " 字节");
      } catch (Throwable ignored) {}
    }});
    c.getSharedPreferences(P, 0)
        .edit()
        .putInt("wp_id", id)
        .putString(K_HASH, h == null ? "" : h)
        .putBoolean(K_ON, true)
        .apply();
    return "已守护当前壁纸：id=" + id + (h == null ? "" : " / " + h.substring(0, 8));
  }

  /**
   * 重启或运行中定期检查：壁纸守护开启但基线图片/哈希/id 丢失时，
   * 自动把当前壁纸重新登记为守护壁纸。已有基线时不会覆盖。
   */
  public static void ensureBaseline(Context c) {
    if (c == null || !isOn(c)) return;
    long now = System.currentTimeMillis();
    if (now - lastEnsureAt < ENSURE_INTERVAL) return;
    lastEnsureAt = now;
    try {
      java.io.File f = new java.io.File(c.getFilesDir(), "wp_base.png");
      String h = c.getSharedPreferences(P, 0).getString(K_HASH, "");
      int id = c.getSharedPreferences(P, 0).getInt("wp_id", -1);
      boolean missing = !f.exists() || f.length() < 100000L
          || h == null || h.isEmpty() || id < 0;
      if (missing) {
        java.io.File ext = new java.io.File(c.getExternalFilesDir(null), "wp_base.png");
        if (ext.exists() && ext.length() >= 100000L) {
          try {
            java.io.FileInputStream in = new java.io.FileInputStream(ext);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close(); out.close();
            LockKillerService.addLog("壁纸守护：已从外部备份恢复守护壁纸基线");
            return;
          } catch (Throwable ignored) {}
        }
        LockKillerService.addLog("壁纸守护：未找到守护壁纸基线，自动添加当前壁纸");
        setCurrent(c);
      }
    } catch (Throwable ignored) {}
  }

  /** 轮询兜底：不依赖系统广播（部分 ROM 不投递 WALLPAPER_CHANGED）。 */
  public static void tick(Context c) {
    ensureBaseline(c);
    if (!isOn(c)) return;
    int id = wallpaperId(c);
    if (id < 0) return;
    int base = c.getSharedPreferences(P, 0).getInt("wp_id", -1);
    if (base < 0) {
      c.getSharedPreferences(P, 0).edit().putInt("wp_id", id).apply();
      return;
    }
    if (id != base) {
      markObservedBaseline(c);
      LockKillerService.addLog("壁纸守护：轮询发现壁纸变化 id=" + base + "->" + id);
      if (!isOn(c)) return;
      try { suspect = LockKillerService.currentAppForeground(); } catch (Throwable ignored) {}
      try {
        LockKillerService svc0 = LockKillerService.instance;
        if (svc0 != null && svc0.compoundTakedown(suspect)) {
          LockKillerService.addLog("壁纸守护：复合证据成立，已直接处置 " + suspect);
          return;
        }
      } catch (Throwable ignored) {}
      LockKillerService.addLog(
          "壁纸守护：准备弹出询问窗，疑似操作者="
              + suspect
              + "，最近前台="
              + LockKillerService.recentForeground()
              + "，最近后台="
              + LockKillerService.recentBackground(c));
      UI.post(new Runnable() { public void run() { ask(c); } });
    }
  }

  private static int wallpaperId(Context c) {
    try {
      return WallpaperManager.getInstance(c).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
    } catch (Throwable t) {
      return -1;
    }
  }

  private static String hash(Context c) {
    try {
      WallpaperManager wm = WallpaperManager.getInstance(c);
      if (wm == null || wm.getWallpaperInfo() != null) return null; // 动态壁纸跳过
      // 优先直接读系统壁纸文件（不同壁纸必然不同哈希）
      if (android.os.Build.VERSION.SDK_INT >= 24) {
        try {
          android.os.ParcelFileDescriptor pfd = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM);
          if (pfd != null) {
            java.io.FileInputStream in =
                new java.io.FileInputStream(pfd.getFileDescriptor());
            MessageDigest md0 = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md0.update(buf, 0, n);
            in.close();
            byte[] dd = md0.digest();
            StringBuilder ss = new StringBuilder();
            for (int i = 0; i < 8; i++) ss.append(String.format("%02x", dd[i]));
            return ss.toString();
          }
        } catch (Throwable ignored) {}
      }
      Bitmap src = wm.getDrawable() == null ? null : drawableToBitmap(wm);
      if (src == null) return null;
      Bitmap b = Bitmap.createScaledBitmap(src, 16, 16, true);
      int[] px = new int[16 * 16];
      b.getPixels(px, 0, 16, 0, 0, 16, 16);
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      for (int p : px) {
        md.update((byte) (p >> 16));
        md.update((byte) (p >> 8));
        md.update((byte) p);
      }
      byte[] d = md.digest();
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
      return sb.toString();
    } catch (Throwable t) {
      return null;
    }
  }

  private static Bitmap drawableToBitmap(WallpaperManager wm) {
    try {
      android.graphics.drawable.Drawable d = wm.getDrawable();
      if (d == null) return null;
      Bitmap b = Bitmap.createBitmap(d.getIntrinsicWidth() <= 0 ? 64 : d.getIntrinsicWidth(),
          d.getIntrinsicHeight() <= 0 ? 64 : d.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
      android.graphics.Canvas cv = new android.graphics.Canvas(b);
      d.setBounds(0, 0, b.getWidth(), b.getHeight());
      d.draw(cv);
      return b;
    } catch (Throwable t) {
      return null;
    }
  }

  /** 轮询兜底：部分 ROM 不向应用发 WALLPAPER_CHANGED。 */
  public static void poll(Context c) {
    if (!isOn(c) || asking) return;
    long now = System.currentTimeMillis();
    if (now - lastPoll < 8000L) return;
    lastPoll = now;
    int id = wallpaperId(c);
    int base = c.getSharedPreferences(P, 0).getInt("wp_id", -1);
    if (id < 0) return;
    if (base < 0) { markObservedBaseline(c); return; }
    if (id == base) return;
    markObservedBaseline(c);
    try { suspect = LockKillerService.currentAppForeground(); } catch (Throwable ignored) {}
    LockKillerService.addLog("壁纸守护：轮询发现壁纸变化 id=" + base + "->" + id + " 疑似=" + suspect);
    UI.post(new Runnable() { public void run() { ask(c); } });
  }

  public static void start(final Context c) {
    ensureBaseline(c);
    if (receiver != null) return;
    try {
      receiver =
          new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
              onWallpaperChanged(c.getApplicationContext());
            }
          };
      c.registerReceiver(receiver, new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED));
    } catch (Throwable ignored) {}
  }

  private static boolean isTrustedSuspect(Context c, String p) {
    if (p == null || p.isEmpty() || p.equals(c.getPackageName())) return true;
    try {
      // 不再按 com.android./com.miui./com.google./com.xiaomi. 前缀放行（可被第三方冒充）
      if (Whitelist.isProtected(c, p)) return true;
      if (Risks.isDailyProtected(c, p)) return true;
      android.content.pm.ApplicationInfo ai = c.getPackageManager().getApplicationInfo(p, 0);
      return (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
    } catch (Throwable ignored) { return false; }
  }

  private static void markObservedBaseline(Context c) {
    try {
      int id = wallpaperId(c);
      String h = hash(c);
      c.getSharedPreferences(P, 0).edit()
          .putInt("wp_id", id)
          .putString(K_HASH, h == null ? "" : h).apply();
    } catch (Throwable ignored) {}
  }

  private static void onWallpaperChanged(final Context c) {
    if (!isOn(c)) return;
    final String now = hash(c);
    String old = c.getSharedPreferences(P, 0).getString(K_HASH, null);
    // 广播路径：hash 相同才忽略；轮询路径已由 wallpaperId 判定，直接进入询问
    if (now != null && old != null && now.equals(old) && askView == null) {
      // 仍继续，交给 tick 的 id 判定；这里不 return，避免漏报
    }
    try {
      suspect = LockKillerService.currentAppForeground();
    } catch (Throwable ignored) {}
    markObservedBaseline(c);
    LockKillerService.addLog("壁纸守护：检测到壁纸被修改，疑似操作者=" + suspect);
    // 先只弹询问窗；确认“不是”或超时后才开面板+强杀
    UI.post(new Runnable() { public void run() { ask(c); } });
  }

  /** 壁纸修改提示：全局最多 2 次 / 60 秒，时间戳持久化避免重启后绕过节流。 */
  private static boolean allowPrompt(Context c) {
    try {
      long now = System.currentTimeMillis();
      java.util.ArrayList<Long> times = new java.util.ArrayList<>();
      String raw = c.getSharedPreferences(P, 0).getString(K_PROMPT_TIMES, "");
      if (raw != null && !raw.isEmpty()) {
        for (String x : raw.split(",")) {
          try {
            long t = Long.parseLong(x.trim());
            if (now - t < 60000L) times.add(t);
          } catch (Throwable ignored) {}
        }
      }
      if (times.size() >= 2) return false;
      times.add(now);
      StringBuilder sb = new StringBuilder();
      for (Long t : times) {
        if (sb.length() > 0) sb.append(',');
        sb.append(t);
      }
      c.getSharedPreferences(P, 0).edit().putString(K_PROMPT_TIMES, sb.toString()).apply();
      return true;
    } catch (Throwable ignored) { return false; }
  }

  private static void ask(final Context c) {
    long now = System.currentTimeMillis();
    if (askView != null) return;
    if (now - lastAskAt < 1200L) return;
    if (!allowPrompt(c)) {
      LockKillerService.addLog("壁纸守护：提示频率限制，1 分钟最多 2 次");
      return;
    }
    lastAskAt = now;
    asking = true;
    try {
      final WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
      LinearLayout box = new LinearLayout(c);
      box.setOrientation(LinearLayout.VERTICAL);
      box.setBackgroundColor(0xFF111827);
      box.setPadding(48, 40, 48, 32);
      TextView title = new TextView(c);
      title.setText("壁纸被修改");
      title.setTextSize(20);
      title.setTextColor(0xFFFFFFFF);
      box.addView(title);
      final TextView cd = new TextView(c);
      cd.setText("是你自己修改的壁纸吗？\n5 秒内不选择，将按“不是”持续处置");
      cd.setTextSize(14);
      cd.setTextColor(0xFFE5E7EB);
      cd.setPadding(0, 16, 0, 24);
      box.addView(cd);
      LinearLayout row = new LinearLayout(c);
      row.setOrientation(LinearLayout.HORIZONTAL);
      Button yes = new Button(c);
      yes.setText("是，我改的");
      Button no = new Button(c);
      no.setText("不是");
      row.addView(yes, new LinearLayout.LayoutParams(0, -2, 1f));
      row.addView(no, new LinearLayout.LayoutParams(0, -2, 1f));
      box.addView(row);
      WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
          -1, -2,
          android.os.Build.VERSION.SDK_INT >= 26
              ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
              : WindowManager.LayoutParams.TYPE_PHONE,
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, -3);
      lp.gravity = Gravity.CENTER;
      wm.addView(box, lp);
      askView = box;
      LockKillerService.addLog("壁纸守护：询问窗已弹出（5 秒倒计时）");
      final android.os.CountDownTimer timer = new android.os.CountDownTimer(5000, 1000) {
        @Override public void onTick(long ms) {
          cd.setText("是你自己修改的壁纸吗？\n" + (ms / 1000 + 1) + " 秒内不选择，将按“不是”持续处置");
        }
        @Override public void onFinish() {
          dismiss();
          LockKillerService.addLog("壁纸守护：5 秒未选择，按“不是用户”处置");
          strikeSuspect(c);
        }
      }.start();
      yes.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          timer.cancel();
          dismiss();
          setCurrent(c); // 同步更新 wp_base.png / wp_hash / wp_id，不能只改 hash
          try { PanelOverlay.close(c); } catch (Throwable ignored) {}
          LockKillerService.addLog("壁纸守护：用户确认本人修改，已更新基线并关闭面板");
        }
      });
      no.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          timer.cancel();
          dismiss();
          LockKillerService.addLog("壁纸守护：用户确认非本人修改，立即处置操作者");
          strikeSuspect(c);
        }
      });
    } catch (Throwable t) {
      asking = false;
      askView = null;
      LockKillerService.addLog("壁纸守护：询问窗弹出失败: " + t);
    }
  }

  private static void restoreWallpaper(Context c) {
    try {
      java.io.File f = new java.io.File(c.getFilesDir(), "wp_base.png");
      if (!f.exists()) {
        LockKillerService.addLog("壁纸守护：没有基线图片，无法恢复（请重新点“设为守护壁纸”）");
        return;
      }
      Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
      if (bm != null) {
        WallpaperManager wm = WallpaperManager.getInstance(c);
        if (android.os.Build.VERSION.SDK_INT >= 24) {
          try {
            wm.setBitmap(
                bm, null, true,
                WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
          } catch (Throwable t) {
            // 某些 ROM 不允许同时设置锁屏；退回家/桌面壁纸。
            wm.setBitmap(bm, null, true, WallpaperManager.FLAG_SYSTEM);
          }
        } else {
          wm.setBitmap(bm);
        }
        markObservedBaseline(c);
        LockKillerService.addLog("壁纸守护：已恢复守护壁纸");
      }
    } catch (Throwable t) {
      LockKillerService.addLog("壁纸守护：恢复壁纸失败 " + t);
    }
  }

  private static void strikeSuspect(Context c) {
    final String p = suspect;
    if (isTrustedSuspect(c, p)) {
      markObservedBaseline(c);
      LockKillerService.addLog("壁纸守护：疑似操作者是系统/白名单应用，不强杀、不恢复: " + p);
      try { PanelOverlay.close(c); } catch (Throwable ignored) {}
      return;
    }
    restoreWallpaper(c);
    markObservedBaseline(c);
    try { PanelOverlay.show(c); } catch (Throwable ignored) {}
    if (p == null || p.isEmpty() || p.equals(c.getPackageName())) return;
    Bg.run("lk-wallpaper-strike", new Runnable() { public void run() {
      try {
        LockKillerService.addLog("壁纸守护：强杀疑似改壁纸的应用 " + p);
        SelfGuard.killForegroundHard(c, p, 4);
        LockKillerService.noteAction(p, "壁纸篡改");
      } catch (Throwable ignored) {}
    }});
  }

  private static void dismiss() {
    asking = false;
    try {
      if (askView != null) {
        WindowManager wm = (WindowManager) askView.getContext().getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) wm.removeViewImmediate(askView);
      }
    } catch (Throwable ignored) {}
    askView = null;
  }
}
