package com.maojieshenyou.app;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** 特权通道引擎：真实探测通道，允许切换并为每个通道提供独立动画（与防护模式区分）。 */
public class PrivilegeEngineActivity extends Activity {
  private static final String PREF_CHANNEL = "engine_channel";
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final Map<String, Boolean> available = new HashMap<>();
  private final Map<String, String> labels = new HashMap<>();
  private final Map<String, Animator> iconAnimations = new HashMap<>();
  private ObjectAnimator rowPulse;
  private ObjectAnimator barAnimator;
  private final AtomicBoolean probing = new AtomicBoolean(false);
  private volatile boolean probeAgain = false;
  private volatile boolean resumed = false;
  private AlertDialog currentDialog;
  private TextView topChannel;
  private TextView topDetail;
  private LinearLayout privilegeContainer;
  private TextView wirelessStatus;
  private TextView rootStatus;
  private TextView wiredStatus;
  private TextView shizukuStatus;
  private TextView mjsuStatus;
  private volatile int generation = 0;
  private volatile boolean probeDone = false;
  private volatile long lastProbeAt = 0L;
  private String currentId = "";
  private String pendingAuthChannel = null;
  private boolean pendingRefreshOnly = false;

  public static String preferred(Context c) {
    if (c == null) return Build.VERSION.SDK_INT >= 30 ? "wireless" : "root";
    String p = c.getSharedPreferences("lk_prefs", 0).getString(PREF_CHANNEL, "");
    if (p == null || p.isEmpty() || "wired".equals(p)) {
      return Build.VERSION.SDK_INT >= 30 ? "wireless" : "root";
    }
    return p;
  }

  /** 切换引擎通道：只改这一个来源，use_root/use_shizuku 也由它同步推导。 */
  public static void setPreferred(Context c, String id) {
    if (c == null) return;
    String ch = id == null ? "" : id;
    c.getSharedPreferences("lk_prefs", 0)
        .edit()
        .putString(PREF_CHANNEL, ch)
        .putBoolean("use_root", "root".equals(ch) || "mjsu".equals(ch))
        .putBoolean("use_shizuku", "shizuku".equals(ch))
        .apply();
  }

  private int dp(int n) { return (int) (n * getResources().getDisplayMetrics().density); }

  private TextView text(String s, int size, String color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(Color.parseColor(color));
    t.setLineSpacing(0, 1.18f);
    return t;
  }

  private LinearLayout card() {
    LinearLayout v = new LinearLayout(this);
    v.setOrientation(LinearLayout.VERTICAL);
    v.setPadding(dp(16), dp(14), dp(16), dp(14));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#1A2733"));
    bg.setCornerRadius(dp(4));
    bg.setStroke(dp(1), Color.parseColor("#32475A"));
    v.setBackground(bg);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = dp(10);
    v.setLayoutParams(lp);
    return v;
  }

  private GradientDrawable circle(int color) {
    GradientDrawable d = new GradientDrawable();
    d.setShape(GradientDrawable.RECTANGLE);
    d.setCornerRadius(dp(4));
    d.setColors(new int[] {color, blend(color, 0xFF000000, 0.15f)});
    d.setOrientation(GradientDrawable.Orientation.TL_BR);
    return d;
  }

  private static int blend(int a, int b, float t) {
    int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
    int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
    return 0xFF000000
        | (Math.round(ar + (br - ar) * t) << 16)
        | (Math.round(ag + (bg - ag) * t) << 8)
        | Math.round(ab + (bb - ab) * t);
  }

  private void addRow(LinearLayout parent, String id, String icon, String title, String desc,
                      final TextView status, final Runnable onClick) {
    LinearLayout row = card();
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(16);
    final TextView ic = text(icon, 22, "#FFFFFF");
    ic.setGravity(17);
    ic.setTypeface(null, Typeface.BOLD);
    ic.setBackground(circle(colorFor(id)));
    row.addView(ic, new LinearLayout.LayoutParams(dp(48), dp(48)));
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(12), 0, 0, 0);
    TextView t = text(title, 17, "#F1F6FC");
    t.setTypeface(null, Typeface.BOLD);
    body.addView(t);
    TextView d = text(desc, 12, "#9FB3C8");
    d.setPadding(0, dp(3), 0, 0);
    body.addView(d);
    status.setText("检测中…");
    status.setTextSize(12);
    status.setTextColor(Color.parseColor("#9FB3C8"));
    status.setPadding(0, dp(5), 0, 0);
    body.addView(status);
    row.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
    row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onClick.run(); } });
    parent.addView(row);
    addAnimation(ic, id);
  }

  private int colorFor(String id) {
    if ("wireless".equals(id)) return Color.parseColor("#16A3D8");
    if ("root".equals(id)) return Color.parseColor("#D99A20");
    if ("wired".equals(id)) return Color.parseColor("#64748B");
    if ("shizuku".equals(id)) return Color.parseColor("#7B61FF");
    return Color.parseColor("#F59E0B");
  }

  /**
   * 每个通道一个图标动画；只在页面可见时运行，且只运行当前通道的动画。
   * Android 7（API 25 及以下）关闭持续循环动画：旧机硬件加速下多次无限动画容易闪烁/掉帧。
   */
  private void addAnimation(final TextView icon, final String id) {
    final Animator a;
    if ("wireless".equals(id)) {
      ObjectAnimator x = ObjectAnimator.ofFloat(icon, "translationX", -dp(3), dp(3));
      x.setDuration(720);
      x.setRepeatCount(ValueAnimator.INFINITE);
      x.setRepeatMode(ValueAnimator.REVERSE);
      a = x;
    } else if ("root".equals(id)) {
      ObjectAnimator r = ObjectAnimator.ofPropertyValuesHolder(
          icon,
          PropertyValuesHolder.ofFloat("scaleX", 1f, 1.13f),
          PropertyValuesHolder.ofFloat("scaleY", 1f, 1.13f));
      r.setDuration(850);
      r.setRepeatCount(ValueAnimator.INFINITE);
      r.setRepeatMode(ValueAnimator.REVERSE);
      a = r;
    } else if ("wired".equals(id)) {
      ObjectAnimator r = ObjectAnimator.ofFloat(icon, "rotation", -12f, 12f);
      r.setDuration(1150);
      r.setRepeatCount(ValueAnimator.INFINITE);
      r.setRepeatMode(ValueAnimator.REVERSE);
      a = r;
    } else if ("shizuku".equals(id)) {
      ObjectAnimator r = ObjectAnimator.ofFloat(icon, "rotation", 0f, 360f);
      r.setDuration(4200);
      r.setRepeatCount(ValueAnimator.INFINITE);
      r.setInterpolator(new LinearInterpolator());
      a = r;
    } else {
      ObjectAnimator alpha = ObjectAnimator.ofFloat(icon, "alpha", 0.55f, 1f);
      alpha.setDuration(520);
      alpha.setRepeatCount(ValueAnimator.INFINITE);
      alpha.setRepeatMode(ValueAnimator.REVERSE);
      a = alpha;
    }
    iconAnimations.put(id, a);
  }

  private void startAnimations() {
    if (!resumed || Build.VERSION.SDK_INT < 26) return;
    if (currentDialog != null && currentDialog.isShowing()) return;
    String active = (currentId == null || currentId.isEmpty()) ? preferred(this) : currentId;
    for (Map.Entry<String, Animator> e : iconAnimations.entrySet()) {
      Animator a = e.getValue();
      boolean on = e.getKey().equals(active);
      try {
        if (on) {
          if (!a.isStarted()) a.start();
        } else if (a.isStarted()) {
          a.cancel();
        }
      } catch (Throwable ignored) {}
    }
  }

  private void stopRowPulse() {
    if (rowPulse != null) {
      try { rowPulse.cancel(); } catch (Throwable ignored) {}
      rowPulse = null;
    }
  }

  private void stopAnimations() {
    for (Animator a : iconAnimations.values()) {
      try {
        if (a.isStarted()) a.cancel();
      } catch (Throwable ignored) {}
    }
    stopRowPulse();
    if (barAnimator != null) {
      try { barAnimator.cancel(); } catch (Throwable ignored) {}
      barAnimator = null;
    }
  }

  private void updateIconAnimation() {
    if (!resumed) return;
    if (Build.VERSION.SDK_INT < 26 || (currentDialog != null && currentDialog.isShowing())) {
      for (Animator a : iconAnimations.values()) {
        try { if (a.isStarted()) a.cancel(); } catch (Throwable ignored) {}
      }
      return;
    }
    String active = (currentId == null || currentId.isEmpty()) ? preferred(this) : currentId;
    for (Map.Entry<String, Animator> e : iconAnimations.entrySet()) {
      Animator a = e.getValue();
      try {
        if (e.getKey().equals(active)) {
          if (!a.isStarted()) a.start();
        } else if (a.isStarted()) {
          a.cancel();
        }
      } catch (Throwable ignored) {}
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    startAnimations();
    if (pendingRefreshOnly) {
      pendingRefreshOnly = false;
      probeAll();
      return;
    }
    String pending = pendingAuthChannel;
    if (pending != null) {
      pendingAuthChannel = null;
      if ("wired".equals(pending)) {
        probeAll();
      } else {
        final String target = pending;
        // 用户去授权/开启后回到本页，才自动重试一次，不后台轮询。
        ui.postDelayed(
            new Runnable() {
              public void run() {
                if (!isFinishing()) showConnectionProgress(target, true);
              }
            },
            450L);
      }
      return;
    }
    if (!probeDone || System.currentTimeMillis() - lastProbeAt > 60000L) probeAll();
  }

  @Override
  protected void onPause() {
    resumed = false;
    stopAnimations();
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    stopAnimations();
    try {
      if (currentDialog != null && currentDialog.isShowing()) currentDialog.dismiss();
    } catch (Throwable ignored) {}
    super.onDestroy();
  }

  @Override
  protected void onCreate(Bundle b) {
    // 保留 Light 主题（系统 AlertDialog 是浅色，避免深色底配深色字看不清）；
    // 窗口底色在首帧前改成与页面一致的深色，减少 Android 7 开页白屏闪烁。
    super.onCreate(b);
    setTitle("特权通道引擎");
    Crash.init(this);
    try {
      getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#111B24")));
    } catch (Throwable ignored) {}
    if (Build.VERSION.SDK_INT >= 21) {
      try {
        getWindow().setStatusBarColor(Color.parseColor("#111B24"));
        getWindow().setNavigationBarColor(Color.parseColor("#111B24"));
      } catch (Throwable ignored) {}
    }
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(Color.parseColor("#111B24"));
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(16), dp(20), dp(16), dp(28));

    SpannableStringBuilder hero = new SpannableStringBuilder("特权通道引擎");
    hero.setSpan(new ForegroundColorSpan(Color.parseColor("#F5F9FF")), 0, hero.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    hero.setSpan(new StyleSpan(Typeface.BOLD), 0, hero.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    TextView title = new TextView(this);
    title.setText(hero);
    title.setTextSize(28);
    title.setLetterSpacing(0.06f);
    if (Build.VERSION.SDK_INT >= 26) {
      // Android 7 上 TextView 阴影 + 无限动画容易重绘闪烁；旧系统直接用纯色字。
      title.setShadowLayer(dp(6), 0, dp(2), 0x22000000);
    }
    root.addView(title);

    privilegeContainer = new LinearLayout(this); privilegeContainer.setOrientation(LinearLayout.VERTICAL);
    root.addView(privilegeContainer);

    LinearLayout top = card();
    GradientDrawable tb = new GradientDrawable();
    tb.setColors(new int[] {Color.parseColor("#1A2733"), Color.parseColor("#1D2D3C")});
    tb.setOrientation(GradientDrawable.Orientation.TL_BR);
    tb.setCornerRadius(dp(4));
    tb.setStroke(dp(1), Color.parseColor("#FF7657"));
    top.setBackground(tb);
    topChannel = text("运行通道：检测中…", 20, "#F1F6FC");
    topChannel.setTypeface(null, Typeface.BOLD);
    top.addView(topChannel);
    topDetail = text("通道隔离：只使用当前选中的引擎通道，绝不回退到其它权限。", 12, "#9FB3C8");
    topDetail.setPadding(0, dp(7), 0, 0);
    top.addView(topDetail);
    privilegeContainer.addView(top);

    TextView redetect = text("⟳ 重新检测全部通道", 13, "#FF7657");
    redetect.setTypeface(null, Typeface.BOLD);
    redetect.setGravity(17);
    redetect.setPadding(0, dp(10), 0, dp(12));
    redetect.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { probeAll(); } });
    privilegeContainer.addView(redetect);
    privilegeContainer.addView(text("通道选择 · 各通道完全独立；失败只提示去授权/去开启，回来后自动重试一次", 13, "#B6C6D8"));

    wirelessStatus = new TextView(this);
    addRow(privilegeContainer, "wireless", "W", "无线 ADB", "只用无线 ADB；未开启点去开启，未连接点去授权", wirelessStatus,
        new Runnable() { public void run() { selectChannel("wireless"); }});
    rootStatus = new TextView(this);
    addRow(privilegeContainer, "root", "R", "Root", "只用 Root（su/uid 0）；未授权点此去授权，回来才重试", rootStatus,
        new Runnable() { public void run() { selectChannel("root"); }});
    wiredStatus = new TextView(this);
    addRow(privilegeContainer, "wired", "U", "有线 ADB", "需电脑端使用；本机不作为执行通道，仅检测并引导", wiredStatus,
        new Runnable() { public void run() { selectChannel("wired"); }});
    shizukuStatus = new TextView(this);
    addRow(privilegeContainer, "shizuku", "S", "Shizuku", "只用 Shizuku；未运行/未授权点此去授权，回来才重试", shizukuStatus,
        new Runnable() { public void run() { selectChannel("shizuku"); }});
    mjsuStatus = new TextView(this);
    addRow(privilegeContainer, "mjsu", "M", "mjsu 特权", "只用 mjsu；mjsud 心跳不可用时点此重试", mjsuStatus,
        new Runnable() { public void run() { selectChannel("mjsu"); }});

    TextView note = text("通道隔离：选哪个就只用哪个，不回退其它权限；Root/Shizuku 失败出现「去授权」，无线未开启出现「去开启无线调试」，未连接出现「去授权」，等你回来后才重试。", 11, "#9FB3C8");
    note.setPadding(dp(4), dp(12), dp(4), 0);
    privilegeContainer.addView(note);
    scroll.addView(root);
    setContentView(scroll);
  }

  private String currentChannelId() {
    if (Cap.a11yOnly(this)) return "";
    return preferred(this);
  }

  private String channelLabel(String id) {
    if ("wireless".equals(id)) return "无线 ADB";
    if ("root".equals(id)) return "Root";
    if ("wired".equals(id)) return "有线 ADB";
    if ("shizuku".equals(id)) return "Shizuku";
    if ("mjsu".equals(id)) return "mjsu 特权";
    return "无可用特权通道";
  }

  private String[] stepsFor(String id) {
    if ("wireless".equals(id)) return new String[] {"检查无线 ADB 配置", "发现调试端口", "TLS 握手", "执行 shell 探针", "连接成功"};
    if ("root".equals(id)) return new String[] {"检查 Root 授权", "建立 su 会话", "执行 id", "验证 uid=0", "连接成功"};
    if ("wired".equals(id)) return new String[] {"检查 USB 调试开关", "检查 USB 配置", "等待主机授权", "执行 shell 探针", "连接成功"};
    if ("shizuku".equals(id)) return new String[] {"检查 Binder", "检查授权", "请求授权", "执行 id", "连接成功"};
    return new String[] {"检查 mjsud 心跳", "检查请求信箱", "写入请求", "执行 id -u", "连接成功"};
  }

  private void startPulse(final TextView v) {
    stopRowPulse();
    if (v == null) return;
    if (Build.VERSION.SDK_INT < 26) {
      // 旧系统关掉文字 alpha 循环，避免 SELinux/GPU 较弱的机器上闪字
      v.setAlpha(1f);
      return;
    }
    ObjectAnimator a = ObjectAnimator.ofFloat(v, "alpha", 0.45f, 1f);
    a.setDuration(700);
    a.setRepeatCount(ValueAnimator.INFINITE);
    a.setRepeatMode(ValueAnimator.REVERSE);
    a.start();
    rowPulse = a;
  }

  private void showConnectionProgress(final String id, final boolean switchAfter) {
    final String previousChannel = preferred(this);
    final String[] steps = stepsFor(id);
    final LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(22), dp(18), dp(22), dp(10));
    final TextView title = text("正在连接 " + channelLabel(id), 19, "#1565C0");
    title.setTypeface(null, Typeface.BOLD);
    box.addView(title);
    final TextView sub = text("只走当前通道的真实探针；失败不会偷偷换用其它权限。", 12, "#64748B");
    sub.setPadding(0, dp(5), 0, dp(10));
    box.addView(sub);
    final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setMax(100);
    bar.setProgress(0);
    try { bar.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#1565C0"))); } catch (Throwable ignored) {}
    box.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
    final TextView[] rows = new TextView[steps.length];
    for (int i = 0; i < steps.length; i++) {
      TextView row = text("○ " + steps[i], 13, "#94A3B8");
      row.setPadding(dp(2), dp(7), 0, dp(1));
      rows[i] = row;
      box.addView(row);
    }
    final AtomicBoolean cancelled = new AtomicBoolean(false);
    final boolean[] finished = new boolean[] {false};
    final AlertDialog dialog = new AlertDialog.Builder(this)
        .setView(box)
        .setNegativeButton("取消", null)
        .setPositiveButton("", null)
        .create();
    dialog.setCanceledOnTouchOutside(false);
    stopAnimations();
    currentDialog = dialog;
    dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
      public void onDismiss(DialogInterface d) {
        if (currentDialog == dialog) currentDialog = null;
        stopRowPulse();
        startAnimations();
      }
    });
    dialog.show();
    final Button retry = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
    retry.setVisibility(View.GONE);
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        cancelled.set(true);
        stopRowPulse();
        dialog.dismiss();
      }
    });
    new Thread(new Runnable() { public void run() {
      try {
        if ("wireless".equals(id)) {
          stage(id, 0, steps, rows, bar, title, sub);
          boolean on = wifiDebuggingEnabled();
          if (!on) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0,
                "无线调试未开启");
            return;
          }
          Adb.init(PrivilegeEngineActivity.this);
          boolean ok = Adb.probe();
          if (!ok) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0,
                "无线调试已开启但未连接：" + Adb.statusText());
            return;
          }
          stage(id, 1, steps, rows, bar, title, sub);
          stage(id, 2, steps, rows, bar, title, sub);
          stage(id, 3, steps, rows, bar, title, sub);
        } else if ("root".equals(id)) {
          stage(id, 0, steps, rows, bar, title, sub);
          String out = RootShell.runDirectRoot("id");
          boolean ok = out != null && out.contains("uid=0");
          if (!ok) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0,
                "Root 未授权或未取得 uid=0");
            return;
          }
          stage(id, 1, steps, rows, bar, title, sub);
          stage(id, 2, steps, rows, bar, title, sub);
          stage(id, 3, steps, rows, bar, title, sub);
        } else if ("shizuku".equals(id)) {
          stage(id, 0, steps, rows, bar, title, sub);
          if (!ShizukuHelper.isRunning()) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0,
                "Shizuku 服务未运行");
            return;
          }
          stage(id, 1, steps, rows, bar, title, sub);
          if (!ShizukuHelper.hasPermission()) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 1,
                "Shizuku 未授权");
            return;
          }
          stage(id, 2, steps, rows, bar, title, sub);
          String out = ShizukuHelper.run("id");
          if (out == null || !out.contains("uid=")) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 3,
                "Shizuku 执行失败");
            return;
          }
          stage(id, 3, steps, rows, bar, title, sub);
        } else if ("mjsu".equals(id)) {
          stage(id, 0, steps, rows, bar, title, sub);
          if (!MjSu.isAvailable()) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0,
                "mjsud 心跳不存在或信箱不可写");
            return;
          }
          stage(id, 1, steps, rows, bar, title, sub);
          MjSu.resetCooldown();
          stage(id, 2, steps, rows, bar, title, sub);
          stage(id, 3, steps, rows, bar, title, sub);
          ExecResult er = MjSu.execResult("id -u", null, true);
          if (er == null || !er.completed || er.timedOut || !"0".equals(er.stdout.trim())) {
            failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 3,
                "实际执行失败/超时");
            return;
          }
        } else {
          failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0,
              "该通道不支持直接连接");
          return;
        }
        ui.post(new Runnable() { public void run() {
          if (cancelled.get()) return;
          finished[0] = true;
          stopRowPulse();
          title.setText("连接成功");
          title.setTextColor(Color.parseColor("#1B8A3A"));
          sub.setText(channelLabel(id) + " 已通过真实探针验证；通道隔离已生效");
          for (int i = 0; i < rows.length; i++) {
            rows[i].setText("✓ " + steps[i]);
            rows[i].setTextColor(Color.parseColor("#1B8A3A"));
          }
          animateBar(bar, 100);
          retry.setVisibility(View.GONE);
          Button neg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
          neg.setText("完成");
          neg.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { dialog.dismiss(); }});
          final boolean leavingRoot =
              ("root".equals(previousChannel) || "mjsu".equals(previousChannel))
                  && !("root".equals(id) || "mjsu".equals(id));
          if (leavingRoot) {
            // 离开 Root/mjsu 通道：先借当前 root 权限停掉 root 门禁/哨兵/volwatch，避免切到
            // 无线或 Shizuku 后 root 守护仍在后台跑，造成通道混用。
            try {
              RootShell.run(
                  "for p in $(ps -A -o PID,ARGS 2>/dev/null | awk -v self=\"$$\" '$1 != self && ($0 ~ /\\/data\\/local\\/tmp\\/maopai_lite\\// || $0 ~ /\\/com\\.maojieshenyou\\.app\\/files\\/(sentinel\\/|volwatch\\.sh)/) {print $1}'); do kill -9 $p 2>/dev/null; done; "
                      + "rm -f /data/adb/service.d/maopai_boot.sh /data/adb/post-fs-data.d/maopai_boot.sh; "
                      + "rm -rf /data/adb/modules/maopai_guard /data/adb/modules_update/maopai_guard; echo root-cleanup");
            } catch (Throwable ignored) {
            }
          }
          setPreferred(PrivilegeEngineActivity.this, id);
          currentId = id;
          lastProbeAt = System.currentTimeMillis();
          // 切完通道后在后台用新通道重新拉起门禁（若是无线/Shizuku，此时已按新通道执行）
          try {
            new Thread(new Runnable() {
              public void run() {
                try { Thread.sleep(350L); } catch (Throwable ignored) {}
                try { ShellGate.ensure(PrivilegeEngineActivity.this); } catch (Throwable ignored) {}
              }
            }, "lk-engine-regate").start();
          } catch (Throwable ignored) {
          }
          try {
            new Thread(new Runnable() {
              public void run() {
                try { Cap.refreshNow(); } catch (Throwable ignored) {}
              }
            }).start();
          } catch (Throwable ignored) {
          }
          available.put(id, true);
          topChannel.setText("运行通道：" + channelLabel(id));
          topDetail.setText("已切换到 " + channelLabel(id) + "；只使用该通道，不会回退其它权限。");
          if ("wireless".equals(id)) { wirelessStatus.setText("可用 · 已通过连接验证"); wirelessStatus.setTextColor(Color.parseColor("#1B8A3A")); }
          else if ("root".equals(id)) { rootStatus.setText("可用 · 已通过连接验证"); rootStatus.setTextColor(Color.parseColor("#1B8A3A")); }
          else if ("shizuku".equals(id)) { shizukuStatus.setText("可用 · 已通过连接验证"); shizukuStatus.setTextColor(Color.parseColor("#1B8A3A")); }
          else if ("mjsu".equals(id)) { mjsuStatus.setText("可用 · 已通过连接验证"); mjsuStatus.setTextColor(Color.parseColor("#1B8A3A")); }
          ui.postDelayed(new Runnable() { public void run() {
            if (dialog.isShowing()) dialog.dismiss();
            probeAll();
          }}, 1500L);
        }});
      } catch (Throwable t) {
        if (!cancelled.get()) failDialog(id, steps, rows, bar, title, sub, dialog, retry, cancelled, finished, 0, String.valueOf(t));
      }
    }}).start();
  }

  private void stage(final String id, final int stage, final String[] steps, final TextView[] rows,
                     final ProgressBar bar, final TextView title, final TextView sub) {
    if (stage < 0 || stage >= rows.length) return;
    ui.post(new Runnable() { public void run() {
      title.setText("正在连接 " + channelLabel(id));
      title.setTextColor(Color.parseColor("#1565C0"));
      sub.setText("阶段 " + (stage + 1) + "/" + steps.length + " · " + steps[stage]);
      for (int i = 0; i < rows.length; i++) {
        if (i < stage) { rows[i].setText("✓ " + steps[i]); rows[i].setTextColor(Color.parseColor("#1B8A3A")); }
        else if (i == stage) { rows[i].setText("● " + steps[i]); rows[i].setTextColor(Color.parseColor("#1565C0")); startPulse(rows[i]); }
        else { rows[i].setText("○ " + steps[i]); rows[i].setTextColor(Color.parseColor("#94A3B8")); }
      }
      animateBar(bar, stage * 20);
    }});
    // 让每个阶段至少可见约 0.7 秒；真实探针仍可让当前阶段停留更久。
    try { Thread.sleep(350L); } catch (Throwable ignored) {}
  }

  private void animateBar(ProgressBar bar, int target) {
    if (barAnimator != null) {
      try { barAnimator.cancel(); } catch (Throwable ignored) {}
      barAnimator = null;
    }
    if (bar == null) return;
    if (Build.VERSION.SDK_INT < 26) {
      bar.setProgress(target);
      return;
    }
    ObjectAnimator a = ObjectAnimator.ofInt(bar, "progress", bar.getProgress(), target);
    a.setDuration(300);
    a.start();
    barAnimator = a;
  }

  private void failDialog(final String id, final String[] steps, final TextView[] rows, final ProgressBar bar,
                          final TextView title, final TextView sub, final AlertDialog dialog,
                          final Button retry, final AtomicBoolean cancelled, final boolean[] finished,
                          final int stage, final String msg) {
    ui.post(new Runnable() { public void run() {
      if (cancelled.get() || finished[0]) return;
      finished[0] = true;
      stopRowPulse();
      title.setText("连接未完成");
      title.setTextColor(Color.parseColor("#C62828"));
      sub.setText(msg);
      for (int i = 0; i < rows.length; i++) {
        if (i < stage) { rows[i].setText("✓ " + steps[i]); rows[i].setTextColor(Color.parseColor("#1B8A3A")); }
        else if (i == stage) { rows[i].setText("✕ " + steps[i]); rows[i].setTextColor(Color.parseColor("#C62828")); }
        else { rows[i].setText("○ " + steps[i]); rows[i].setTextColor(Color.parseColor("#94A3B8")); }
      }
      animateBar(bar, stage * 20);
      String action;
      if ("wireless".equals(id)) {
        action = wifiDebuggingEnabled() ? "去授权" : "去开启无线调试";
      } else if ("root".equals(id) || "shizuku".equals(id)) {
        action = "去授权";
      } else {
        action = "重新检测";
      }
      retry.setVisibility(View.VISIBLE);
      retry.setText(action);
      retry.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          dialog.dismiss();
          if ("root".equals(id) || "shizuku".equals(id) || "wireless".equals(id)) {
            beginAuthFlow(id);
          } else {
            showConnectionProgress(id, true);
          }
        }
      });
      dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("关闭");
    }});
  }

  private void selectChannel(final String id) {
    if ("wired".equals(id)) {
      showWiredGuide();
      return;
    }
    if ("wireless".equals(id) && Build.VERSION.SDK_INT < 30) {
      new AlertDialog.Builder(this)
          .setTitle("无线调试不可用")
          .setMessage("无线 ADB / 无线调试需要 Android 11 及以上；当前系统是 Android "
              + Build.VERSION.RELEASE + "。请改用 Root、Shizuku 或 mjsu 通道。")
          .setPositiveButton("知道了", null)
          .show();
      return;
    }
    if (!probeDone) {
      Toast.makeText(this, "正在检测所有通道，请稍候…", Toast.LENGTH_SHORT).show();
      probeAll();
      return;
    }
    final String current = currentChannelId();
    if (id.equals(current) && Boolean.TRUE.equals(available.get(id))) {
      Toast.makeText(this, "当前已经是 " + channelLabel(id), Toast.LENGTH_SHORT).show();
      probeAll();
      return;
    }
    if (current != null && !current.isEmpty() && !id.equals(current)) {
      new AlertDialog.Builder(this)
          .setTitle("切换通道")
          .setMessage("当前通道：" + channelLabel(current) + "\n要切换到「" + channelLabel(id)
              + "」吗？\n切换后只使用该通道，不会自动回退到其它权限。")
          .setPositiveButton("切换", new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
              showConnectionProgress(id, true);
            }
          })
          .setNegativeButton("取消", null)
          .show();
      return;
    }
    showConnectionProgress(id, true);
  }

  private void switchTo(String id) {
    try {
      android.content.SharedPreferences.Editor ed = getSharedPreferences("lk_prefs", 0).edit();
      if ("root".equals(id) || "mjsu".equals(id)) ed.putBoolean("use_root", true);
      if ("shizuku".equals(id)) ed.putBoolean("use_shizuku", true);
      ed.apply();
    } catch (Throwable ignored) {
    }
    setPreferred(this, id);
    currentId = id;
    Toast.makeText(this, "已切换到 " + channelLabel(id), Toast.LENGTH_SHORT).show();
    probeAll();
  }

  /** 用户点“去授权/去开启”时打开的下一步；用户返回本页后才重试。 */
  private void beginAuthFlow(final String id) {
    if ("root".equals(id)) {
      pendingAuthChannel = "root";
      if (openRootManager()) {
        Toast.makeText(this, "请在 Root 管理器中允许授权，返回后自动重试", Toast.LENGTH_LONG).show();
      } else {
        pendingAuthChannel = null;
        Toast.makeText(this, "未找到 Root 管理器；请手动授权后再点 Root", Toast.LENGTH_LONG).show();
      }
    } else if ("shizuku".equals(id)) {
      pendingAuthChannel = "shizuku";
      if (!ShizukuHelper.isRunning()) {
        if (!openShizukuApp()) {
          pendingAuthChannel = null;
          Toast.makeText(this, "Shizuku 未安装或无法打开；请先启动 Shizuku", Toast.LENGTH_LONG).show();
        } else {
          Toast.makeText(this, "请先启动 Shizuku 服务，返回后自动重试", Toast.LENGTH_LONG).show();
        }
      } else {
        ShizukuHelper.requestPermission();
        Toast.makeText(this, "请在 Shizuku 中允许授权，返回后自动重试", Toast.LENGTH_LONG).show();
      }
    } else if ("wireless".equals(id)) {
      if (Build.VERSION.SDK_INT < 30) {
        pendingAuthChannel = null;
        Toast.makeText(this, "当前 Android 版本不支持无线调试，请选择 Root / Shizuku / mjsu", Toast.LENGTH_LONG).show();
        return;
      }
      pendingAuthChannel = "wireless";
      if (!wifiDebuggingEnabled()) {
        try {
          startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (Throwable t) {
          Adb.openDevSettings(this);
        }
        Toast.makeText(this, "请开启无线调试，返回后自动重试", Toast.LENGTH_LONG).show();
      } else {
        try {
          startActivity(new Intent(this, WirelessActivity.class));
        } catch (Throwable t) {
          pendingAuthChannel = null;
          Toast.makeText(this, "无法打开无线调试页", Toast.LENGTH_SHORT).show();
        }
      }
    } else {
      pendingAuthChannel = null;
    }
  }

  /** 有线 ADB 只能由电脑端启动/授权；手机端 App 不能直接作为执行通道。 */
  private void showWiredGuide() {
    boolean usbDebug = false;
    try {
      usbDebug = Settings.Global.getInt(getContentResolver(), "adb_enabled", 0) == 1;
    } catch (Throwable ignored) {
    }
    String usb = getprop("sys.usb.state") + " " + getprop("sys.usb.config");
    boolean hasAdb = usb.contains("adb");
    String msg;
    if (!usbDebug) {
      msg = "USB 调试未开启。\n\n说明：手机 App 无法直接使用“有线 ADB”——有线 ADB 需要连接电脑，并在电脑端执行 adb 完成 RSA 授权（Shizuku 官方也采用电脑端启动，手机 App 本身不能直接占用有线 ADB）。\n\n本应用不会把有线 ADB 当作本机执行通道。想在本机使用，请选择 Root、Shizuku 或无线调试。";
    } else if (hasAdb) {
      msg = "已检测到 USB ADB 配置，但主机授权只能在电脑端确认。\n\nShizuku / LADB 等开源方案在手机端也都是通过 Root 或“无线调试”获得 shell；有线 ADB 只能由电脑执行 adb 或按 Shizuku 官方方式由电脑启动。\n\n本应用不会占用有线 ADB 通道。建议改用无线调试（无需电脑）或 Shizuku。";
    } else {
      msg = "USB 调试已开启，但目前未检测到 USB ADB 连接。\n\n有线 ADB 需要数据线连接电脑，并在手机弹窗里允许电脑的 RSA 指纹；授权对象是电脑，不是本 App。\n\n本应用不会占用有线 ADB。建议连接电脑确认授权，或改用无线调试。";
    }
    AlertDialog.Builder b = new AlertDialog.Builder(this)
        .setTitle("有线 ADB 说明")
        .setMessage(msg)
        .setNegativeButton("知道了", null);
    if (!usbDebug) {
      b.setPositiveButton("去开启 USB 调试", new android.content.DialogInterface.OnClickListener() {
        public void onClick(android.content.DialogInterface d, int w) {
          pendingRefreshOnly = true;
          try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
          } catch (Throwable t) {
            pendingRefreshOnly = false;
            Adb.openDevSettings(PrivilegeEngineActivity.this);
          }
        }
      });
    } else {
      b.setPositiveButton("打开无线调试页", new android.content.DialogInterface.OnClickListener() {
        public void onClick(android.content.DialogInterface d, int w) {
          pendingRefreshOnly = true;
          try {
            startActivity(new Intent(PrivilegeEngineActivity.this, WirelessActivity.class));
          } catch (Throwable t) {
            pendingRefreshOnly = false;
          }
        }
      });
    }
    b.show();
  }

  private boolean wifiDebuggingEnabled() {
    if (Build.VERSION.SDK_INT < 30) return false;
    try {
      return Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0) == 1;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private boolean openShizukuApp() {
    try {
      Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
      if (i != null) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private boolean openRootManager() {
    java.util.ArrayList<String> list = new java.util.ArrayList<>();
    String first = RootEnv.managerPackage();
    if (first != null && first.length() > 0) list.add(first);
    for (String mp : RootEnv.managerPackages()) if (!list.contains(mp)) list.add(mp);
    for (String p : list) {
      try {
        Intent i = getPackageManager().getLaunchIntentForPackage(p);
        if (i != null) {
          startActivity(i);
          return true;
        }
      } catch (Throwable ignored) {
      }
    }
    return false;
  }

  private static String getprop(String name) {
    try {
      Process p = Runtime.getRuntime().exec(new String[] {"/system/bin/getprop", name});
      BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
      String s = r.readLine(); r.close();
      try { p.waitFor(); } catch (Throwable ignored) {}
      return s == null ? "" : s.trim();
    } catch (Throwable t) { return ""; }
  }

  private String wiredStatusText() {
    try {
      int enabled = Settings.Global.getInt(getContentResolver(), "adb_enabled", 0);
      String usb = getprop("sys.usb.state") + " " + getprop("sys.usb.config");
      boolean hasAdb = usb.contains("adb");
      if (enabled == 0) return "USB 调试未开启 · 点击去开启（需电脑端使用）";
      if (hasAdb) return "已检测到 USB ADB 配置（需电脑端授权；本机不作为执行通道）";
      return "USB 调试已开，未检测到电脑 ADB 连接 · 点击查看说明";
    } catch (Throwable t) {
      return "检测失败：" + t;
    }
  }

  private void probeAll() {
    if (!probing.compareAndSet(false, true)) {
      probeAgain = true;
      return;
    }
    probeDone = false;
    final int me = ++generation;
    final String active = preferred(this);
    ui.post(new Runnable() { public void run() {
      topChannel.setText("运行通道：检测中…");
      topDetail.setText("通道隔离：只探测当前通道，其它权限不会被借用。");
      wirelessStatus.setText("检测中…"); rootStatus.setText("检测中…"); wiredStatus.setText("检测中…");
      shizukuStatus.setText("检测中…"); mjsuStatus.setText("检测中…");
    }});
    new Thread(new Runnable() { public void run() {
      try {
      final String[] r = new String[6];
      final boolean wifiSupported = Build.VERSION.SDK_INT >= 30;
      boolean mjOk = false;
      boolean rootOk = false;
      boolean wifiOk = false;
      boolean shOk = false;
      boolean wifiOn = wifiDebuggingEnabled();
      // mjsu
      if ("mjsu".equals(active)) {
        try {
          MjSu.resetCooldown();
          if (MjSu.isAvailable()) {
            ExecResult er = MjSu.execResult("id -u", null, true);
            mjOk = er != null && er.completed && !er.timedOut && "0".equals(er.stdout.trim());
            r[1] = mjOk ? "可用 · UID 0（已实际执行）" : "不可用 · 执行失败/超时 · 点击重试";
          } else r[1] = "不可用 · 未检测到 mjsud 心跳 · 点击重试";
        } catch (Throwable t) { r[1] = "不可用 · 点击重试"; }
      } else {
        r[1] = "未启用 · 点击切换";
      }
      // root
      if ("root".equals(active)) {
        try {
          String id = RootShell.runDirectRoot("id");
          rootOk = id != null && id.contains("uid=0");
          r[2] = rootOk ? "可用 · " + id.trim() : "Root 未授权 · 点击去授权";
        } catch (Throwable t) { r[2] = "Root 未授权 · 点击去授权"; }
      } else {
        r[2] = "未启用 · 点击切换/授权";
      }
      // wireless
      if ("wireless".equals(active)) {
        if (!wifiSupported) {
          r[3] = "不支持 · 本机 Android " + Build.VERSION.RELEASE + " 无无线调试（需 Android 11+）· 点击切换";
        } else if (!wifiOn) {
          r[3] = "无线调试未开启 · 点击去开启";
        } else {
          try {
            Adb.init(PrivilegeEngineActivity.this);
            wifiOk = Adb.probe();
            r[3] = wifiOk ? "可用 · " + Adb.statusText() : "无线调试已开启但未连接 · 点击去授权";
          } catch (Throwable t) {
            r[3] = "无线调试已开启但未连接 · 点击去授权";
          }
        }
      } else {
        boolean cached = false;
        try { cached = Adb.isAvailable(); } catch (Throwable ignored) {}
        r[3] = !wifiSupported
            ? "未启用（本机 Android 不支持无线调试）· 点击切换"
            : "未启用（" + (!wifiOn ? "无线调试未开启" : (cached ? "无线调试已连接" : "无线调试已开启未连接")) + "）· 点击切换";
      }
      // shizuku
      if ("shizuku".equals(active)) {
        try {
          if (!ShizukuHelper.isRunning()) r[4] = "未运行 · 点击去授权";
          else if (!ShizukuHelper.hasPermission()) r[4] = "未授权 · 点击去授权";
          else {
            String id = ShizukuHelper.run("id");
            shOk = id != null && id.contains("uid=");
            r[4] = shOk ? "可用 · " + (id.contains("uid=0") ? "root 模式" : "shell 模式") + " · " + id.trim() : "执行失败 · 点击去授权";
          }
        } catch (Throwable t) { r[4] = "执行失败 · 点击去授权"; }
      } else {
        boolean run = false, perm = false;
        try { run = ShizukuHelper.isRunning(); perm = run && ShizukuHelper.hasPermission(); } catch (Throwable ignored) {}
        r[4] = "未启用（" + (!run ? "Shizuku 未运行" : (perm ? "已授权" : "未授权")) + "）· 点击切换";
      }
      r[5] = wiredStatusText();
      final String[] out = r;
      final boolean fMj = mjOk, fRoot = rootOk, fWifi = wifiOk, fSh = shOk;
      final String act = active;
      final boolean wifiEnabledNow = wifiOn;
      ui.post(new Runnable() { public void run() {
        if (me != generation) return;
        available.clear();
        available.put("mjsu", "mjsu".equals(act) && fMj);
        available.put("root", "root".equals(act) && fRoot);
        available.put("wireless", "wireless".equals(act) && fWifi);
        available.put("shizuku", "shizuku".equals(act) && fSh);
        available.put("wired", false);
        currentId = act;
        updateIconAnimation();
        probeDone = true;
        lastProbeAt = System.currentTimeMillis();
        boolean curOk = "mjsu".equals(act) ? fMj
            : ("root".equals(act) ? fRoot : ("wireless".equals(act) ? fWifi : fSh));
        topChannel.setText("运行通道：" + channelLabel(act) + (curOk ? "" : "（未连接）"));
        String hint;
        if (curOk) {
          hint = "通道隔离已开启：只使用「" + channelLabel(act) + "」，不会回退到其它权限。";
        } else if ("wireless".equals(act)) {
          hint = Build.VERSION.SDK_INT < 30
              ? "本机 Android " + Build.VERSION.RELEASE + " 不支持无线调试（需要 Android 11+）：请切换 Root / Shizuku / mjsu。"
              : (wifiEnabledNow
                  ? "无线调试已开启但未连接：点无线 ADB 去授权/配对，回来自动重试。"
                  : "无线调试未开启：点无线 ADB 去开启，回来自动重试。");
        } else if ("root".equals(act)) {
          hint = "Root 未授权：点 Root 去授权，回来自动重试。";
        } else if ("shizuku".equals(act)) {
          hint = "Shizuku 未运行/未授权：点 Shizuku 去授权，回来自动重试。";
        } else {
          hint = "mjsu 不可用。";
        }
        topDetail.setText("检测完成：Root=" + fRoot + " · 无线ADB=" + fWifi + " · Shizuku=" + fSh
            + " · mjsu=" + fMj + "；" + hint);
        mjsuStatus.setText(out[1]);
        mjsuStatus.setTextColor(Color.parseColor("mjsu".equals(act) ? (fMj ? "#1B8A3A" : "#C62828") : "#B26A00"));
        rootStatus.setText(out[2]);
        rootStatus.setTextColor(Color.parseColor("root".equals(act) ? (fRoot ? "#1B8A3A" : "#C62828") : "#B26A00"));
        wirelessStatus.setText(out[3]);
        wirelessStatus.setTextColor(Color.parseColor("wireless".equals(act) ? (fWifi ? "#1B8A3A" : "#C62828") : "#B26A00"));
        shizukuStatus.setText(out[4]);
        shizukuStatus.setTextColor(Color.parseColor("shizuku".equals(act) ? (fSh ? "#1B8A3A" : "#C62828") : "#B26A00"));
        wiredStatus.setText(out[5]);
        wiredStatus.setTextColor(Color.parseColor(out[5].startsWith("已检测到") ? "#B26A00" : "#C62828"));
      }});
      } finally {
        probing.set(false);
        if (probeAgain) {
          probeAgain = false;
          ui.post(new Runnable() { public void run() {
            if (!isFinishing()) probeAll();
          }});
        }
      }
    }}, "privilege-engine-probe").start();
  }
}
