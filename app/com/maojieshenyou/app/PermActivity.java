package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import rikka.shizuku.ShizukuProvider;

/** 神游安全 · PermActivity。 */
public class PermActivity extends Activity {
  private LinearLayout list;
  private String mode;

  private void addRow(String str, String str2, String str3, boolean z, final Runnable runnable) {
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(0);
    linearLayout.setGravity(16);
    linearLayout.setPadding(dp(16), dp(14), dp(16), dp(14));
    linearLayout.setMinimumHeight(dp(68));
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(18));
    gradientDrawable.setColor(Color.parseColor("#F9FFFFFF"));
    gradientDrawable.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    linearLayout.setBackground(gradientDrawable);
    linearLayout.setElevation(dp(1));
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
    layoutParams.bottomMargin = dp(10);
    linearLayout.setLayoutParams(layoutParams);
    linearLayout.addView(iconBox(str));
    LinearLayout linearLayout2 = new LinearLayout(this);
    linearLayout2.setOrientation(1);
    linearLayout2.setPadding(dp(12), 0, 0, 0);
    TextView textView2 = new TextView(this);
    textView2.setText(str2);
    textView2.setTextSize(15.0f);
    textView2.setTypeface(null, 1);
    textView2.setTextColor(Color.parseColor("#0F172A"));
    linearLayout2.addView(textView2);
    TextView textView3 = new TextView(this);
    textView3.setText(str3);
    textView3.setTextSize(11.5f);
    textView3.setTextColor(Color.parseColor("#7B8794"));
    linearLayout2.addView(textView3);
    linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
    android.widget.Switch sw = new android.widget.Switch(this);
    sw.setChecked(z);
    sw.setClickable(false);
    sw.setFocusable(false);
    try {
      android.content.res.ColorStateList thumb =
          android.content.res.ColorStateList.valueOf(Color.parseColor("#2563EB"));
      android.content.res.ColorStateList track =
          android.content.res.ColorStateList.valueOf(Color.parseColor("#BFDBFE"));
      sw.setThumbTintList(thumb);
      sw.setTrackTintList(track);
    } catch (Throwable ignored) {}
    linearLayout.addView(sw);
    linearLayout.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            runnable.run();
          }
        });
    this.list.addView(linearLayout);
  }

  /** 权限按重要度排序：Root > Shizuku > 无障碍 > 悬浮窗 > 通知 > 电池 */
  private void sortPermissionRows() {
    try {
      if (this.list == null) return;
      java.util.List<View> rows = new java.util.ArrayList<>();
      for (int i = 0; i < this.list.getChildCount(); i++) rows.add(this.list.getChildAt(i));
      java.util.Collections.sort(rows, new java.util.Comparator<View>() {
        private int rank(View v) {
          try {
            LinearLayout row = (LinearLayout) v;
            LinearLayout box = (LinearLayout) row.getChildAt(1);
            String t = ((TextView) box.getChildAt(0)).getText().toString();
            if (t.contains("Root")) return 0;
            if (t.contains("Shizuku")) return 1;
            if (t.contains("无障碍")) return 2;
            if (t.contains("悬浮窗")) return 3;
            if (t.contains("通知")) return 4;
            if (t.contains("电池")) return 5;
          } catch (Throwable ignored) {}
          return 9;
        }
        public int compare(View a, View b) { return Integer.compare(rank(a), rank(b)); }
      });
      this.list.removeAllViews();
      for (View v : rows) this.list.addView(v);
    } catch (Throwable ignored) {}
  }

  private void addAboutRow(String icon, String title, String desc, final Runnable r) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(0);
    row.setGravity(16);
    row.setPadding(dp(16), dp(14), dp(16), dp(14));
    GradientDrawable bg = new GradientDrawable();
    boolean donate = title.contains("大白饭");
    bg.setCornerRadius(dp(18));
    bg.setColor(Color.parseColor(donate ? "#FFF7ED" : "#F9FFFFFF"));
    bg.setStroke(dp(1), Color.parseColor(donate ? "#FDE68A" : "#E2E8F0"));
    row.setBackground(bg);
    row.setElevation(dp(1));
    row.addView(iconBox(icon));
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(1);
    box.setPadding(dp(16), 0, 0, 0);
    TextView t = new TextView(this);
    t.setText(title);
    t.setTextSize(15);
    t.setTypeface(null, 1);
    t.setTextColor(Color.parseColor("#0F172A"));
    box.addView(t);
    TextView d = new TextView(this);
    d.setText(desc);
    d.setTextSize(11.5f);
    d.setTextColor(Color.parseColor("#7B8794"));
    box.addView(d);
    row.addView(box, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView arrow = new TextView(this);
    arrow.setText("›");
    arrow.setTextSize(20);
    arrow.setTextColor(Color.parseColor("#9CA3AF"));
    row.addView(arrow);
    if (r != null) {
      row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); }});
    }
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = dp(10);
    this.list.addView(row, lp);
  }

  private TextView iconBox(String emoji) {
    TextView ic = new TextView(this);
    ic.setText(emoji);
    ic.setTextSize(19);
    ic.setGravity(17);
    ic.setMinWidth(dp(40));
    ic.setMinHeight(dp(40));
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(dp(14));
    bg.setColor(Color.parseColor("#EEF2FF"));
    ic.setBackground(bg);
    ic.setPadding(dp(8), dp(6), dp(8), dp(6));
    return ic;
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  private boolean isA11yOn() {
    try {
      String string =
          Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services");
      if (string == null) {
        return false;
      }
      StringBuilder sb = new StringBuilder();
      sb.append(getPackageName());
      sb.append("/");
      return string.contains(sb.toString());
    } catch (Throwable unused) {
      return false;
    }
  }

  public void openManager(String str) {
    try {
      Intent launchIntentForPackage = getPackageManager().getLaunchIntentForPackage(str);
      if (launchIntentForPackage != null) {
        startActivity(launchIntentForPackage);
        return;
      }
    } catch (Throwable unused) {
    }
    Toast.makeText(this, "没找到管理器：" + str, 0).show();
  }

  private void refresh() {
    String str;
    LinearLayout linearLayout = this.list;
    if (linearLayout == null) {
      return;
    }
    linearLayout.removeAllViews();
    boolean settingsMode = "settings".equals(this.mode);
    boolean zEquals = "privileged".equals(this.mode) || settingsMode;
    addRow(
        "♿",
        "无障碍服务",
        isA11yOn() ? "已开启" : "未开启（点的这里去系统设置打开）",
        isA11yOn(),
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
              PermActivity.this.startActivity(
                  new Intent("android.settings.ACCESSIBILITY_SETTINGS"));
            } catch (Throwable unused) {
            }
          }
        });
    addRow(
        "◫",
        "悬浮窗权限",
        Settings.canDrawOverlays(this) ? "已授予" : "未授予",
        Settings.canDrawOverlays(this),
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
              PermActivity.this.startActivity(
                  new Intent(
                      "android.settings.action.MANAGE_OVERLAY_PERMISSION",
                      Uri.parse("package:" + PermActivity.this.getPackageName())));
            } catch (Throwable unused) {
            }
          }
        });
    if (!zEquals) {
      TextView textView = new TextView(this);
      textView.setText("纯无障碍模式只需要上面两项。不需要 root、不需要 Shizuku、不需要额外授权。");
      textView.setTextSize(11.0f);
      textView.setTextColor(Color.parseColor("#2E7D32"));
      textView.setPadding(dp(4), dp(6), dp(4), dp(10));
      this.list.addView(textView);
      return;
    }
    addRow(
        "🔔",
        "通知权限（保活必需）",
        "用于显示常驻通知，防止被系统冻结",
        Build.VERSION.SDK_INT < 33
            || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED,
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            if (Build.VERSION.SDK_INT >= 33) {
              PermActivity.this.requestPermissions(
                  new String[] {"android.permission.POST_NOTIFICATIONS"}, 100);
            }
          }
        });
    addRow(
        "🔋",
        "电池优化：无限制",
        "不设限制容易被系统杀后台",
        ((android.os.PowerManager) getSystemService("power"))
            .isIgnoringBatteryOptimizations(getPackageName()),
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
              try {
                PermActivity.this.startActivity(
                    new Intent(
                        "android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                        Uri.parse("package:" + PermActivity.this.getPackageName())));
              } catch (Throwable unused) {
              }
            } catch (Throwable unused2) {
              PermActivity.this.startActivity(
                  new Intent("android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"));
            }
          }
        });
    if (zEquals) {
      addRow(
          "⚡",
          "Root（KernelSU / KSU Next / SukiSU / Magisk / APatch）",
          RootShell.isAvailableCached() ? "已获取 ✔" : "未获取（点这里打开 Root 管理器授权）",
          RootShell.isAvailableCached(),
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              if (!RootWatch.openManager(PermActivity.this)) {
                Toast.makeText(PermActivity.this, "未找到 Root 管理器", Toast.LENGTH_SHORT).show();
              }
            }
          });
      if (ShizukuHelper.hasPermission()) {
        str = "已授权 ✔";
      } else {
        str = ShizukuHelper.isRunning() ? "运行中，待授权" : "未运行（点这里打开 Shizuku）";
      }
      addRow(
          "🔁",
          "Shizuku",
          str,
          ShizukuHelper.hasPermission(),
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              PermActivity.this.openManager(ShizukuProvider.MANAGER_APPLICATION_ID);
            }
          });
      String adbDesc =
          Adb.isAvailable()
              ? "已接通 · 端口 " + Adb.port() + "（免 root 的 shell 通道）"
              : "未就绪：点开页面后手动部署（不自动卡住）";
      addAboutRow(
          "📶",
          "无线调试通道",
          adbDesc,
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              PermActivity.this.startActivity(
                  new Intent(PermActivity.this, (Class<?>) WirelessActivity.class));
            }
          });
    }
    TextView textView2 = new TextView(this);
    textView2.setText(
        zEquals
            ? "提示：Root 通道最稳，重装后需要到 Root 管理器重新点一次授权。"
            : "提示：此模式无需 root、无需 Shizuku，但只能“挡住/踢出”可疑应用，不能真正强杀。");
    textView2.setTextSize(11.0f);
    textView2.setTextColor(Color.parseColor("#94A3B8"));
    textView2.setPadding(dp(4), dp(14), dp(4), dp(4));
    this.list.addView(textView2);
  }

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    String stringExtra = getIntent().getStringExtra(WhitelistActivity.EXTRA_MODE);
    this.mode = stringExtra;
    if (stringExtra == null) {
      this.mode = OnboardActivity.mode(this);
    }
    boolean settingsMode = "settings".equals(this.mode);
    boolean zEquals = "privileged".equals(this.mode) || settingsMode;
    ScrollView scrollView = new ScrollView(this);
    try { android.graphics.drawable.Drawable _bg = UiBg.drawable(this); if (_bg != null) scrollView.setBackground(_bg); } catch (Throwable ignored) {}
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(16), dp(18), dp(16), dp(16));
    TextView textView = new TextView(this);
    textView.setText(
        settingsMode
            ? "设置"
            : (zEquals ? "获取权限" : "无 Root · 纯无障碍"));
    textView.setTextSize(settingsMode ? 26.0f : 21.0f);
    textView.setTypeface(null, 1);
    textView.setTextColor(Color.parseColor("#0F172A"));
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setText(
        settingsMode
            ? "权限授权 · 外观 · 高级选项"
            : (zEquals
                ? "逐项点开授权。全部打勾后即可获得强杀/冻结/卸载能力。"
                : "只需要系统权限，不需要 root 或任何其他应用。全部打勾即可开始防护。"));
    textView2.setTextSize(12.0f);
    textView2.setTextColor(Color.parseColor("#7B8794"));
    textView2.setPadding(0, dp(5), 0, dp(16));
    linearLayout.addView(textView2);
    LinearLayout linearLayout2 = new LinearLayout(this);
    this.list = linearLayout2;
    linearLayout2.setOrientation(1);
    linearLayout.addView(this.list);
    TextView textView3 = new TextView(this);
    textView3.setText("完成，开始保护");
    textView3.setTextSize(15.0f);
    textView3.setGravity(17);
    textView3.setTextColor(-1);
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(24));
    gradientDrawable.setColor(Color.parseColor("#2E7D32"));
    textView3.setBackground(gradientDrawable);
    textView3.setPadding(dp(16), dp(14), dp(16), dp(14));
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
    layoutParams.topMargin = dp(20);
    textView3.setLayoutParams(layoutParams);
    textView3.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            PermActivity.this
                .getSharedPreferences("lk_prefs", 0)
                .edit()
                .putString(OnboardActivity.KEY_MODE, PermActivity.this.mode)
                .putBoolean(OnboardActivity.KEY_ONBOARD, true)
                .apply();
            Toast.makeText(PermActivity.this, "已保存，开始保护", 0).show();
            PermActivity.this.startActivity(
                new Intent(PermActivity.this, (Class<?>) MainActivity.class).addFlags(67108864));
            PermActivity.this.finish();
          }
        });
    if (settingsMode) {
      textView3.setVisibility(View.GONE);
    } else {
      linearLayout.addView(textView3);
    }
    scrollView.addView(linearLayout);

    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(1);
    try { android.graphics.drawable.Drawable _bg2 = UiBg.drawable(this); if (_bg2 != null) outer.setBackground(_bg2); } catch (Throwable ignored) {}
    outer.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1f));

    LinearLayout bar = new LinearLayout(this);
    bar.setGravity(17);
    bar.setPadding(dp(20), dp(10), dp(20), dp(16));
    LinearLayout pill = new LinearLayout(this);
    pill.setOrientation(0);
    GradientDrawable pillBg = new GradientDrawable();
    pillBg.setCornerRadius(dp(28));
    pillBg.setColor(0xCCFFFFFF);
    pillBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    pill.setBackground(pillBg);
    pill.setPadding(dp(6), dp(6), dp(6), dp(6));

    TextView tabModule = new TextView(this);
    tabModule.setText("功能");
    tabModule.setTextSize(15);
    tabModule.setGravity(17);
    tabModule.setPadding(0, dp(12), 0, dp(12));
    tabModule.setTextColor(Color.parseColor("#334155"));
    TextView tabSet = new TextView(this);
    tabSet.setText("设置");
    tabSet.setTextSize(15);
    tabSet.setGravity(17);
    tabSet.setPadding(0, dp(12), 0, dp(12));
    GradientDrawable onBg = new GradientDrawable();
    onBg.setCornerRadius(dp(24));
    onBg.setColor(Color.parseColor("#2563EB"));
    tabSet.setBackground(onBg);
    tabSet.setTextColor(Color.WHITE);

    pill.addView(tabModule, new LinearLayout.LayoutParams(0, -2, 1f));
    pill.addView(tabSet, new LinearLayout.LayoutParams(0, -2, 1f));
    bar.addView(pill, new LinearLayout.LayoutParams(-1, -2));
    // 设置页保留“功能 / 设置”底栏，用户可以返回主功能页。
    outer.addView(bar);

    tabModule.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      try {
        startActivity(new Intent(PermActivity.this, MainActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
      } catch (Throwable ignored) {}
    }});
    tabSet.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      Toast.makeText(PermActivity.this, "当前就在设置页", 0).show();
    }});

    setContentView(outer);
    refresh();
  }

  private void startSelfUninstallFlow() {
    new AlertDialog.Builder(this)
        .setTitle("卸载神游安全？")
        .setMessage("确定要卸载神游安全吗？")
        .setPositiveButton("是", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { showSelfUninstallWarning(); }
        })
        .setNegativeButton("否", null)
        .show();
  }

  private void showSelfUninstallWarning() {
    new AlertDialog.Builder(this)
        .setTitle("卸载警告")
        .setMessage("继续后会先在应用内停止守护、关闭无障碍和设备管理员、恢复被冻结的应用和相关系统设置。\n\n此过程不打开系统卸载确认框，完成后还会再询问一次是否卸载。")
        .setPositiveButton("继续", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { runSelfUninstallRollback(); }
        })
        .setNegativeButton("取消", null)
        .show();
  }

  private void runSelfUninstallRollback() {
    final String[] stages = {"停止守护引擎", "撤销设备管理员", "关闭无障碍服务", "恢复被冻结应用", "回滚完成"};
    final LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(18), dp(20), dp(12));
    TextView title = new TextView(this);
    title.setText("正在停止并回滚"); title.setTextSize(18f); title.setTextColor(Color.parseColor("#1565C0"));
    title.setTypeface(null, android.graphics.Typeface.BOLD); box.addView(title);
    final TextView sub = new TextView(this);
    sub.setText("停止守护、回滚手机设置和安全护盾…"); sub.setTextSize(12f); sub.setTextColor(Color.parseColor("#64748B"));
    sub.setPadding(0, dp(5), 0, dp(10)); box.addView(sub);
    final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setMax(100); box.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
    final TextView[] rows = new TextView[stages.length];
    for (int i = 0; i < stages.length; i++) {
      rows[i] = new TextView(this); rows[i].setText("○ " + stages[i]); rows[i].setTextSize(13f);
      rows[i].setTextColor(Color.parseColor("#94A3B8")); rows[i].setPadding(dp(2), dp(7), 0, dp(1)); box.addView(rows[i]);
    }
    final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).setCancelable(false).show();
    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable showFinal = new Runnable() {
      public void run() {
        if (dialog.isShowing()) dialog.dismiss();
        showFinalSelfUninstallDialog();
      }
    };
    final Runnable rollback = new Runnable() {
      public void run() {
        try { SelfUninstall.rollback(PermActivity.this); } catch (Throwable ignored) {}
      }
    };
    final Runnable progress = new Runnable() {
      public void run() {
        for (int i = 0; i < stages.length - 1; i++) {
          final int idx = i;
          h.post(new Runnable() { public void run() {
            if (!dialog.isShowing()) return;
            for (int j = 0; j < rows.length; j++) {
              if (j < idx) { rows[j].setText("✓ " + stages[j]); rows[j].setTextColor(Color.parseColor("#1B8A3A")); }
              else if (j == idx) { rows[j].setText("● " + stages[j]); rows[j].setTextColor(Color.parseColor("#1565C0")); }
            }
            sub.setText("阶段 " + (idx + 1) + "/" + stages.length + " · " + stages[idx]);
            bar.setProgress((int) ((idx + 1) * 100f / stages.length));
          }});
          try { Thread.sleep(650L); } catch (Throwable ignored) {}
        }
        h.post(new Runnable() { public void run() {
          if (!dialog.isShowing()) return;
          for (int j = 0; j < rows.length; j++) {
            rows[j].setText("✓ " + stages[j]); rows[j].setTextColor(Color.parseColor("#1B8A3A"));
          }
          sub.setText("回滚完成");
          bar.setProgress(100);
        }});
        h.postDelayed(showFinal, 600L);
      }
    };
    new Thread(new Runnable() { public void run() {
      // 先真正回滚，再播放完成阶段；这样最终确认时保护已经停止。
      rollback.run();
      progress.run();
    }}, "self-uninstall-rollback").start();
  }

  private void showFinalSelfUninstallDialog() {
    new AlertDialog.Builder(this)
        .setTitle("是否卸载神游安全？")
        .setMessage("回滚已经完成。\n\n点击“卸载”会移除 root 模块、终止所有后台进程并卸载应用；点击“取消”会恢复刚才暂停的保护。")
        .setPositiveButton("卸载", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) {
            Toast.makeText(PermActivity.this, "正在移除模块并卸载…", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() { public void run() { SelfUninstall.finish(PermActivity.this); }}, "self-uninstall-finish").start();
          }
        })
        .setNegativeButton("取消", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) {
            new Thread(new Runnable() { public void run() { SelfUninstall.cancel(PermActivity.this); }}, "self-uninstall-cancel").start();
            Toast.makeText(PermActivity.this, "已取消卸载，保护已恢复", Toast.LENGTH_SHORT).show();
          }
        })
        .show();
  }

  private void decorateSettingsPage() {
    if (!"settings".equals(this.mode)) return;
    try {
      if (this.list == null) return;
      sortPermissionRows();
      addAboutRow("🖼", "选择背景图片", "从相册选图作为 App 背景（仅本地保存）",
          new Runnable() { public void run() {
            try {
              Intent it = new Intent(Intent.ACTION_GET_CONTENT);
              it.setType("image/*");
              it.addCategory(Intent.CATEGORY_OPENABLE);
              startActivityForResult(Intent.createChooser(it, "选择背景图片"), 0x9B6);
            } catch (Throwable t) {
              Toast.makeText(PermActivity.this, "打开相册失败: " + t, 0).show();
            }
          }});
      addAboutRow("♻️", "恢复默认背景", "删除自定义图片，回到内置模糊渐变",
          new Runnable() { public void run() {
            try {
              new java.io.File(getFilesDir(), "ui_bg.jpg").delete();
              UiBg.clear();
              recreate();
            } catch (Throwable ignored) {}
          }});
      addAboutRow("📜", "总日志", "记录全部模块事件（防护/广告/病毒/性能）",
          new Runnable() { public void run() { showTotalLogs(); }});
      addAboutRow("ℹ️", "当前版本", versionName(), null);
      addAboutRow("🗑", "卸载神游安全", "确认后停止守护、回滚设置，最后确认是否卸载",
          new Runnable() { public void run() { startSelfUninstallFlow(); }});
      addAboutRow("📜", "开源", "MIT 许可 · 源码 / 构建说明 / 许可证",
          new Runnable() { public void run() {
            try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://maopai.pages.dev/source.html"))); } catch (Throwable ignored) {}
          }});
      addAboutRow("🍚", "请大肥鱼吃大白饭", "开发不易，支持一下（自愿）· 支付宝 / 微信",
          new Runnable() { public void run() {
            try { MainActivity.showDonate(PermActivity.this); } catch (Throwable ignored) {}
          }});
    } catch (Throwable ignored) {}
  }

  private void showTotalLogs() {
    try {
      ShieldLogDialog.showAll(this);
    } catch (Throwable t) {
      Toast.makeText(this, "日志打开失败: " + t, 0).show();
    }
  }

  private String versionName() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (Throwable t) {
      return "—";
    }
  }

  @Override
  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req == 0x9B6 && res == RESULT_OK && data != null && data.getData() != null) {
      // 先预览，用户点“选择”才落盘，点“取消”不改当前背景。
      showBackgroundPreview(data.getData());
    }
  }

  private void showBackgroundPreview(final android.net.Uri uri) {
    try {
      android.graphics.Bitmap bm = null;
      // 两段式解码：先读尺寸，再按屏幕尺寸降采样，避免原图大图 OOM/主线程卡顿
      android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
      bounds.inJustDecodeBounds = true;
      java.io.InputStream in0 = getContentResolver().openInputStream(uri);
      try {
        android.graphics.BitmapFactory.decodeStream(in0, null, bounds);
      } finally {
        try { if (in0 != null) in0.close(); } catch (Throwable ignored) {}
      }
      int sample = 1;
      int maxW = 1080;
      int maxH = 2400;
      if (bounds.outWidth > maxW || bounds.outHeight > maxH) {
        int hw = bounds.outWidth / maxW;
        int hh = bounds.outHeight / maxH;
        sample = Math.max(1, Math.min(hw, hh));
      }
      android.graphics.BitmapFactory.Options opt = new android.graphics.BitmapFactory.Options();
      opt.inSampleSize = sample;
      opt.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
      java.io.InputStream in = getContentResolver().openInputStream(uri);
      try {
        bm = android.graphics.BitmapFactory.decodeStream(in, null, opt);
      } finally {
        try { if (in != null) in.close(); } catch (Throwable ignored) {}
      }
      if (bm == null) {
        Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show();
        return;
      }
      final android.app.Dialog dlg =
          new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
      LinearLayout root = new LinearLayout(this);
      root.setOrientation(LinearLayout.VERTICAL);
      root.setBackgroundColor(android.graphics.Color.BLACK);
      LinearLayout top = new LinearLayout(this);
      top.setOrientation(LinearLayout.HORIZONTAL);
      top.setGravity(android.view.Gravity.CENTER_VERTICAL);
      top.setPadding(dp(12), dp(12), dp(12), dp(12));
      top.setBackgroundColor(0xCC111827);
      Button cancel = new Button(this);
      cancel.setText("取消");
      cancel.setTextColor(android.graphics.Color.WHITE);
      cancel.setBackgroundColor(0x00000000);
      Button select = new Button(this);
      select.setText("选择");
      select.setTextColor(android.graphics.Color.WHITE);
      select.setBackgroundColor(0xFF1A73E8);
      TextView title = new TextView(this);
      title.setText("背景预览");
      title.setTextColor(android.graphics.Color.WHITE);
      title.setTextSize(16);
      title.setGravity(android.view.Gravity.CENTER);
      top.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1f));
      top.addView(title, new LinearLayout.LayoutParams(0, -2, 2f));
      top.addView(select, new LinearLayout.LayoutParams(0, -2, 1f));
      root.addView(top, new LinearLayout.LayoutParams(-1, -2));
      ImageView preview = new ImageView(this);
      preview.setImageBitmap(bm);
      preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
      preview.setBackgroundColor(android.graphics.Color.BLACK);
      root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1f));
      dlg.setContentView(root);
      dlg.setCancelable(false);
      dlg.show();
      android.view.Window win = dlg.getWindow();
      if (win != null) {
        win.setLayout(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT);
        win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK));
      }
      cancel.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { dlg.dismiss(); }
      });
      select.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          dlg.dismiss();
          saveBackground(uri);
        }
      });
    } catch (Throwable t) {
      Toast.makeText(this, "背景预览失败: " + t, Toast.LENGTH_SHORT).show();
    }
  }

  private void saveBackground(final android.net.Uri uri) {
    Bg.run("ui-bg-save", new Runnable() { public void run() {
      try {
        java.io.InputStream in = getContentResolver().openInputStream(uri);
        java.io.File out = new java.io.File(getFilesDir(), "ui_bg.jpg");
        java.io.File tmp = new java.io.File(getFilesDir(), "ui_bg.tmp");
        java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
        in.close(); fo.close();
        if (out.exists()) out.delete();
        tmp.renameTo(out);
        UiBg.clear();
        runOnUiThread(new Runnable() { public void run() {
          Toast.makeText(PermActivity.this, "背景已更新", 0).show();
          recreate();
        }});
      } catch (Throwable t) {
        runOnUiThread(new Runnable() { public void run() {
          Toast.makeText(PermActivity.this, "设置失败: " + t, 0).show();
        }});
      }
    }});
  }

  @Override // android.app.Activity
  protected void onResume() {
    super.onResume();
    refresh();
    decorateSettingsPage();
    try { refreshRootState(); } catch (Throwable ignored) {}
  }

  private void refreshRootState() {
    Bg.run("perm-root-refresh", new Runnable() { public void run() {
      try {
        boolean before = RootShell.isAvailableCached();
        boolean r = RootShell.isAvailable();
        if (r != before && !isFinishing()) runOnUiThread(new Runnable() { public void run() { recreate(); } });
      } catch (Throwable ignored) {}
    }});
  }
}
