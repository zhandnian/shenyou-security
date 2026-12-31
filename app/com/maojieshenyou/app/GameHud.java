package com.maojieshenyou.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 游戏助手透明悬浮窗：主体不拦截触摸，只有右上角小拖柄可点。 */
public final class GameHud {
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static Context app;
  private static WindowManager wm;
  private static View hud;
  private static TextView text;
  private static TextView handle;
  private static WindowManager.LayoutParams hudLp;
  private static WindowManager.LayoutParams handleLp;
  private static boolean shown;
  private static boolean collapsed;
  private static int hudX;
  private static int hudY;
  private static int hudW;
  private static int handleSize;
  private static final Pattern JANK = Pattern.compile("Jank\\s+([0-9.]+)%");
  private static final Pattern P95 = Pattern.compile("p95\\s+([0-9.]+)ms");
  private static final List<String> cpuZones = new ArrayList<>();
  private static final List<String> gpuZones = new ArrayList<>();
  private static boolean zonesReady;

  private GameHud() {}

  private static int dp(int v) {
    return (int) (v * app.getResources().getDisplayMetrics().density);
  }

  private static String read(String path) {
    FileInputStream in = null;
    try {
      in = new FileInputStream(path);
      byte[] b = new byte[64];
      int n = in.read(b);
      if (n <= 0) return "";
      return new String(b, 0, n).trim();
    } catch (Throwable ignored) {
      return "";
    } finally {
      try { if (in != null) in.close(); } catch (Throwable ignored) {}
    }
  }

  private static String readAny(String path) {
    String v = read(path);
    if (!v.isEmpty()) return v;
    try {
      if (RootShell.isAvailable()) {
        String out = RootShell.run("cat \"" + path + "\" 2>/dev/null");
        if (out != null) return out.trim();
      }
    } catch (Throwable ignored) {
    }
    return "";
  }

  private static double number(String s) {
    try { return Double.parseDouble(s.trim()); } catch (Throwable ignored) { return -1; }
  }

  private static void initZones() {
    if (zonesReady) return;
    zonesReady = true;
    cpuZones.clear();
    gpuZones.clear();
    try {
      java.io.File dir = new java.io.File("/sys/class/thermal");
      java.io.File[] list = dir.listFiles();
      if (list == null) return;
      for (java.io.File f : list) {
        if (f == null || !f.getName().startsWith("thermal_zone")) continue;
        String type = read(f.getAbsolutePath() + "/type");
        if (type == null) continue;
        String t = type.toLowerCase(Locale.US);
        if (t.startsWith("cpu") || t.startsWith("cpuss")) cpuZones.add(f.getAbsolutePath());
        else if (t.startsWith("gpu")) gpuZones.add(f.getAbsolutePath());
      }
    } catch (Throwable ignored) {
    }
  }

  private static double zoneTempC(String zone) {
    double v = number(read(zone + "/temp"));
    if (v <= 0) return -1;
    if (v > 1000.0) v /= 1000.0;
    return v;
  }

  private static String thermalLine() {
    initZones();
    double cpu = -1;
    double gpu = -1;
    for (String z : cpuZones) cpu = Math.max(cpu, zoneTempC(z));
    for (String z : gpuZones) gpu = Math.max(gpu, zoneTempC(z));
    double batt = number(readAny("/sys/class/power_supply/battery/temp"));
    if (batt > 200) batt /= 10.0;
    double now = Math.max(cpu, Math.max(gpu, batt));
    StringBuilder sb = new StringBuilder();
    sb.append("CPU ").append(cpu > 0 ? String.format(Locale.US, "%.0f°C", cpu) : "—");
    sb.append(" · GPU ").append(gpu > 0 ? String.format(Locale.US, "%.0f°C", gpu) : "—");
    sb.append("\n电池 ").append(batt > 0 ? String.format(Locale.US, "%.1f°C", batt) : "—");
    sb.append(" · 最高 ").append(now > 0 ? String.format(Locale.US, "%.0f°C（CPU/GPU/电池）", now) : "—");
    return sb.toString();
  }

  private static String cpuLine() {
    String a = readAny("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq");
    String b = readAny("/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq");
    String c = readAny("/sys/devices/system/cpu/cpu7/cpufreq/scaling_cur_freq");
    String g = readAny("/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq");
    double av = number(a) / 1000000.0;
    double bv = number(b) / 1000000.0;
    double cv = number(c) / 1000000.0;
    double gv = number(g);
    if (gv > 10000000.0) gv /= 1000000.0;
    else if (gv > 0.0) gv /= 1000.0;
    return "CPU "
        + (av > 0 ? String.format(Locale.US, "%.2f", av) : "—")
        + "/"
        + (bv > 0 ? String.format(Locale.US, "%.2f", bv) : "—")
        + "/"
        + (cv > 0 ? String.format(Locale.US, "%.2f", cv) : "—")
        + " GHz · GPU "
        + (gv > 0 ? String.format(Locale.US, "%.0fMHz", gv) : "—");
  }

  private static String frameLine() {
    String fps = "";
    String fs = "";
    try {
      fps = app.getSharedPreferences("lk_prefs", 0).getString("game_frame_fps", "");
      fs = app.getSharedPreferences("lk_prefs", 0).getString("game_frame_text", "");
    } catch (Throwable ignored) {
    }
    String jank = "—";
    String p95 = "—";
    try {
      Matcher m = JANK.matcher(fs == null ? "" : fs);
      if (m.find()) jank = m.group(1) + "%";
      m = P95.matcher(fs == null ? "" : fs);
      if (m.find()) p95 = m.group(1) + "ms";
    } catch (Throwable ignored) {
    }
    String fpsText = "—";
    try {
      double v = Double.parseDouble(fps);
      if (v > 0.0) fpsText = String.format(Locale.US, "%.1f", v);
    } catch (Throwable ignored) {
    }
    return "FPS " + fpsText + " · Jank " + jank + " · p95 " + p95;
  }

  private static String adaptiveLine() {
    String s = "";
    try { s = app.getSharedPreferences("lk_prefs", 0).getString("game_adaptive_text", ""); } catch (Throwable ignored) {}
    if (s == null || s.isEmpty()) return "自适应 未运行";
    int p = s.indexOf(" · ");
    return "自适应 " + (p > 0 ? s.substring(0, p) : s);
  }

  private static void refresh() {
    if (text == null) return;
    try {
      text.setText(
          "⚡ 游戏助手\n"
              + cpuLine()
              + "\n"
              + thermalLine()
              + "\n"
              + frameLine()
              + "\n"
              + adaptiveLine());
    } catch (Throwable ignored) {
    }
  }

  private static int statusBarHeight() {
    try {
      int id = app.getResources().getIdentifier("status_bar_height", "dimen", "android");
      if (id > 0) return app.getResources().getDimensionPixelSize(id);
    } catch (Throwable ignored) {
    }
    return dp(28);
  }

  private static WindowManager.LayoutParams baseLp(int w, int h, int flags) {
    int type = Build.VERSION.SDK_INT >= 26
        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        : WindowManager.LayoutParams.TYPE_PHONE;
    WindowManager.LayoutParams lp =
        new WindowManager.LayoutParams(w, h, type, flags, PixelFormat.TRANSLUCENT);
    lp.gravity = Gravity.TOP | Gravity.START;
    lp.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    return lp;
  }

  private static void layout() {
    if (hudLp == null || handleLp == null) return;
    hudLp.x = hudX;
    hudLp.y = hudY;
    handleLp.x = hudX + hudW - handleSize + dp(2);
    handleLp.y = hudY - dp(4);
    try {
      if (shown) {
        wm.updateViewLayout(hud, hudLp);
        wm.updateViewLayout(handle, handleLp);
      }
    } catch (Throwable ignored) {
    }
  }

  private static final Runnable tick =
      new Runnable() {
        public void run() {
          if (!shown) return;
          refresh();
          MAIN.postDelayed(this, 1000L);
        }
      };

  public static void show(Context c, String pkg) {
    if (c == null) return;
    final Context ctx = c.getApplicationContext();
    MAIN.post(
        new Runnable() {
          public void run() {
            try {
              app = ctx;
              if (shown) return;
              if (!Settings.canDrawOverlays(app)) {
                try { LockKillerService.addLog("游戏悬浮窗：没有悬浮窗权限"); } catch (Throwable ignored) {}
                return;
              }
              wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
              if (wm == null) return;
              hudW = dp(232);
              handleSize = dp(30);
              hud = createHud();
              handle = createHandle();
              DisplayMetrics dm = new DisplayMetrics();
              wm.getDefaultDisplay().getRealMetrics(dm);
              hudX = dm.widthPixels - hudW - dp(8);
              hudY = statusBarHeight() + dp(8);
              hudLp = baseLp(
                  hudW,
                  WindowManager.LayoutParams.WRAP_CONTENT,
                  WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                      | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                      | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                      | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
              handleLp = baseLp(
                  handleSize,
                  handleSize,
                  WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                      | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                      | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
              wm.addView(hud, hudLp);
              wm.addView(handle, handleLp);
              shown = true;
              collapsed = false;
              if (handle != null) handle.setText("⋮");
              layout();
              refresh();
              MAIN.removeCallbacks(tick);
              MAIN.postDelayed(tick, 1000L);
              try { LockKillerService.addLog("游戏悬浮窗：已显示"); } catch (Throwable ignored) {}
            } catch (Throwable t) {
              try { LockKillerService.addLog("游戏悬浮窗失败: " + t); } catch (Throwable ignored) {}
            }
          }
        });
  }

  private static View createHud() {
    LinearLayout root = new LinearLayout(app);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(12), dp(10), dp(12), dp(10));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#CC0B1220"));
    bg.setCornerRadius(dp(16));
    bg.setStroke(dp(1), Color.parseColor("#556B8DFF"));
    root.setBackground(bg);
    TextView title = new TextView(app);
    title.setText("⚡ 游戏助手");
    title.setTextSize(13);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#93C5FD"));
    title.setPadding(0, 0, 0, dp(5));
    root.addView(title);
    text = new TextView(app);
    text.setTextSize(10.5f);
    text.setTextColor(Color.parseColor("#F1F5F9"));
    text.setLineSpacing(dp(1), 1.0f);
    root.addView(text);
    return root;
  }

  private static TextView createHandle() {
    TextView h = new TextView(app);
    h.setText("⋮");
    h.setTextSize(18);
    h.setTextColor(Color.WHITE);
    h.setGravity(Gravity.CENTER);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#CC2563EB"));
    bg.setShape(GradientDrawable.OVAL);
    bg.setStroke(dp(1), Color.parseColor("#88FFFFFF"));
    h.setBackground(bg);
    h.setOnTouchListener(
        new View.OnTouchListener() {
          float downX;
          float downY;
          int startX;
          int startY;
          boolean dragged;
          public boolean onTouch(View v, MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
              downX = e.getRawX();
              downY = e.getRawY();
              startX = hudX;
              startY = hudY;
              dragged = false;
              return true;
            }
            if (e.getAction() == MotionEvent.ACTION_MOVE) {
              if (Math.abs(e.getRawX() - downX) > dp(4) || Math.abs(e.getRawY() - downY) > dp(4)) dragged = true;
              DisplayMetrics dm = new DisplayMetrics();
              wm.getDefaultDisplay().getRealMetrics(dm);
              int nx = (int) (startX + e.getRawX() - downX);
              int ny = (int) (startY + e.getRawY() - downY);
              nx = Math.max(0, Math.min(nx, dm.widthPixels - hudW));
              ny = Math.max(0, Math.min(ny, dm.heightPixels - dp(120)));
              hudX = nx;
              hudY = ny;
              layout();
              return true;
            }
            if (e.getAction() == MotionEvent.ACTION_UP && !dragged) {
              toggleCollapsed();
            }
            return true;
          }
        });
    return h;
  }

  private static void toggleCollapsed() {
    if (!shown) return;
    collapsed = !collapsed;
    try {
      if (hud != null) hud.setVisibility(collapsed ? View.GONE : View.VISIBLE);
      if (handle != null) handle.setText(collapsed ? "" : "⋮");
      if (!collapsed) {
        layout();
        refresh();
      }
    } catch (Throwable ignored) {
    }
  }

  public static boolean isShown() {
    return shown;
  }

  public static void hide(Context c) {
    MAIN.post(
        new Runnable() {
          public void run() {
            if (!shown) return;
            shown = false;
            collapsed = false;
            MAIN.removeCallbacks(tick);
            try { wm.removeViewImmediate(hud); } catch (Throwable ignored) {}
            try { wm.removeViewImmediate(handle); } catch (Throwable ignored) {}
            hud = null;
            handle = null;
            text = null;
            try { LockKillerService.addLog("游戏悬浮窗：已隐藏"); } catch (Throwable ignored) {}
          }
        });
  }
}
