package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 门禁区：运行方式 Shell/Root、启动修复、停止。 */
public class GateActivity extends Activity {
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView status;
  private LinearLayout shellMode;
  private LinearLayout rootMode;
  private String mode;

  private int dp(int n) { return (int) (n * getResources().getDisplayMetrics().density); }

  private TextView text(String s, int size, String color) {
    TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(Color.parseColor(color)); return t;
  }

  private GradientDrawable rounded(int color, int radius) {
    GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
  }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    Crash.init(this);
    android.content.SharedPreferences sp0 = getSharedPreferences("lk_prefs", 0);
    mode = sp0.getString("gate_channel", "");
    if (!"shell".equals(mode) && !"root".equals(mode)) {
      String legacy = sp0.getString("gate_mode", "");
      mode = ("shell".equals(legacy) || "root".equals(legacy)) ? legacy : "root";
      sp0.edit().putString("gate_channel", mode).apply();
    }
    ScrollView sv = new ScrollView(this); sv.setBackgroundColor(Color.parseColor("#111B24"));
    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(16), dp(20), dp(16), dp(24));
    TextView title = text("门禁控制", 26, "#F5F9FF"); title.setTypeface(null, Typeface.BOLD); title.setLetterSpacing(0.05f);
    root.addView(title);
    TextView intro = text("GATE CONTROL / 选择运行方式，启动或停止门禁", 12, "#9FB3C8");
    intro.setPadding(0, dp(7), 0, dp(14)); root.addView(intro);

    root.addView(text("运行方式", 14, "#B6C6D8"));
    shellMode = modeCard("Shell", "通过 Shell / Shizuku 以 shell 级别运行门禁", "shell");
    root.addView(shellMode);
    rootMode = modeCard("Root", "以 Root 级别运行门禁（需要可用 root 通道）", "root");
    root.addView(rootMode);
    styleModes();

    status = text("门禁状态：检测中…", 13, "#B6C6D8");
    status.setPadding(dp(4), dp(12), 0, dp(12)); root.addView(status);

    TextView start = button("启动修复", "#FF7657");
    start.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startGate(); }});
    root.addView(start);
    View spacer = new View(this); root.addView(spacer, new LinearLayout.LayoutParams(-1, dp(14)));
    TextView stop = button("停止", "#C62828");
    stop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stopGate(); }});
    root.addView(stop);
    sv.addView(root); setContentView(sv);
  }

  @Override protected void onResume() {
    super.onResume();
    if (status == null) return;
    refreshStatus();
    if (getSharedPreferences("lk_prefs", 0).getBoolean("gate_auto", true)) autoResume();
  }

  private void autoResume() {
    new Thread(new Runnable() {
      public void run() {
        try {
          if (!ShellGate.running()) ShellGate.start(GateActivity.this);
        } catch (Throwable ignored) {
        }
        ui.post(new Runnable() { public void run() { refreshStatus(); } });
      }
    }, "gate-resume").start();
  }

  private void refreshStatus() {
    if (status == null) return;
    status.setText("门禁状态：检测中…");
    new Thread(new Runnable() {
      public void run() {
        final String s = ShellGate.status();
        ui.post(new Runnable() { public void run() {
          if (status != null) status.setText("门禁状态：" + s);
        }});
      }
    }, "gate-status").start();
  }

  private LinearLayout modeCard(String title, String desc, final String value) {
    LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(16);
    row.setPadding(dp(14), dp(14), dp(14), dp(14));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10);
    row.setLayoutParams(lp);
    TextView radio = text("", 20, "#FF7657");
    row.addView(radio, new LinearLayout.LayoutParams(dp(28), -2));
    LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
    TextView t = text(title, 17, "#F1F6FC"); t.setTypeface(null, Typeface.BOLD); body.addView(t);
    TextView d = text(desc, 12, "#9FB3C8"); d.setPadding(0, dp(3), 0, 0); body.addView(d);
    row.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
    final TextView radioRef = radio;
    row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      mode = value;
      boolean auto = getSharedPreferences("lk_prefs", 0).getBoolean("gate_auto", true);
      getSharedPreferences("lk_prefs", 0).edit().putString("gate_channel", value).apply();
      styleModes();
      Toast.makeText(GateActivity.this, "运行方式：" + title, Toast.LENGTH_SHORT).show();
      if (auto) startGate("已切换运行方式并重启门禁");
      else refreshStatus();
    }});
    return row;
  }

  private void styleModes() {
    // modeCard returns the row as TextView to keep the API small; update children.
    styleModeRow(shellMode, "shell");
    styleModeRow(rootMode, "root");
  }

  private void styleModeRow(LinearLayout row, String value) {
    boolean on = value.equals(mode);
    GradientDrawable bg = rounded(on ? Color.parseColor("#223749") : Color.parseColor("#1A2733"), 4);
    bg.setStroke(dp(on ? 2 : 1), Color.parseColor(on ? "#FF7657" : "#32475A"));
    row.setBackground(bg);
    if (row.getChildCount() > 0 && row.getChildAt(0) instanceof TextView)
      ((TextView) row.getChildAt(0)).setText(on ? "●" : "○");
  }

  private TextView button(String text, String color) {
    TextView b = text(text, 16, "#FFFFFF"); b.setGravity(17); b.setTypeface(null, Typeface.BOLD);
    b.setPadding(dp(14), dp(14), dp(14), dp(14)); b.setBackground(rounded(Color.parseColor(color), 4)); return b;
  }

  private void startGate() {
    startGate("启动修复已执行");
  }

  private void startGate(final String doneMsg) {
    getSharedPreferences("lk_prefs", 0).edit().putBoolean("gate_auto", true).apply();
    Toast.makeText(this, "正在启动修复…", Toast.LENGTH_SHORT).show();
    new Thread(new Runnable() {
      public void run() {
        ShellGate.start(GateActivity.this);
        ui.post(new Runnable() { public void run() {
          refreshStatus();
          Toast.makeText(GateActivity.this, doneMsg, Toast.LENGTH_SHORT).show();
        }});
      }
    }, "gate-start").start();
  }

  private void stopGate() {
    getSharedPreferences("lk_prefs", 0).edit().putBoolean("gate_auto", false).apply();
    new Thread(new Runnable() {
      public void run() {
        ShellGate.stop();
        ui.post(new Runnable() { public void run() {
          refreshStatus();
          Toast.makeText(GateActivity.this, "门禁已停止", Toast.LENGTH_SHORT).show();
        }});
      }
    }, "gate-stop").start();
  }

}
