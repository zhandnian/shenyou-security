package com.maojieshenyou.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

/** 拦截次数：广告总数 / 已拦截 / 拦截率（数据来自本地 DNS 拦截服务）。 */
public final class AdStatsPage {
  private final Activity a;
  private final LinearLayout root;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView totalValue;
  private TextView blockedValue;
  private TextView rateValue;
  private TextView stateLine;

  private final Runnable ticker =
      new Runnable() {
        @Override
        public void run() {
          if (a.isFinishing() || a.isDestroyed()) return;
          if (root.getWindowToken() == null) return; // 页面已被替换，停止轮询
          read();
          ui.postDelayed(this, 1200);
        }
      };

  public AdStatsPage(Activity activity) {
    a = activity;
    root = new LinearLayout(a);
  }

  private int dp(float v) {
    return (int) (v * a.getResources().getDisplayMetrics().density);
  }

  public View build() {
    AdBlockVpnService.migrateStats(a);
    root.setOrientation(LinearLayout.VERTICAL);
    UiBg.apply(a, root);

    LinearLayout top = new LinearLayout(a);
    top.setGravity(Gravity.CENTER_VERTICAL);
    top.setPadding(dp(10), dp(10), dp(10), dp(6));
    Button back = new Button(a);
    back.setText("←");
    back.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            a.finish();
          }
        });
    top.addView(back, new LinearLayout.LayoutParams(dp(52), dp(42)));
    TextView title = new TextView(a);
    title.setText("拦截次数");
    title.setTextSize(20);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#1F2937"));
    top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    root.addView(top);

    ScrollView sv = new ScrollView(a);
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(4), dp(16), dp(20));
    sv.addView(box);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

    TextView desc = new TextView(a);
    desc.setText("统计本机所有应用的域名解析请求； \"命中规则\" 才是被广告规则拦截的域名，不是广告条数。");
    desc.setTextSize(12);
    desc.setTextColor(Color.parseColor("#64748B"));
    desc.setPadding(0, 0, 0, dp(12));
    box.addView(desc);

    totalValue = addCard(box, "DNS 请求总数", "--");
    blockedValue = addCard(box, "命中广告规则", "--");
    rateValue = addCard(box, "拦截率", "--");

    stateLine = new TextView(a);
    stateLine.setTextSize(11);
    stateLine.setTextColor(Color.parseColor("#94A3B8"));
    stateLine.setPadding(dp(4), dp(14), dp(4), 0);
    box.addView(stateLine);

    read();
    ui.postDelayed(ticker, 1200);
    return root;
  }

  private TextView addCard(LinearLayout parent, String name, String init) {
    LinearLayout card = new LinearLayout(a);
    card.setOrientation(LinearLayout.HORIZONTAL);
    card.setGravity(Gravity.CENTER_VERTICAL);
    card.setPadding(dp(14), dp(16), dp(14), dp(16));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(0xCCFFFFFF);
    bg.setCornerRadius(dp(12));
    card.setBackground(bg);

    TextView label = new TextView(a);
    label.setText(name);
    label.setTextSize(14);
    label.setTextColor(Color.parseColor("#64748B"));
    card.addView(label, new LinearLayout.LayoutParams(0, -2, 1));

    TextView value = new TextView(a);
    value.setText(init);
    value.setTextSize(19);
    value.setTypeface(null, 1);
    value.setTextColor(Color.parseColor("#1F2937"));
    value.setGravity(Gravity.END);
    card.addView(value);

    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, 0, 0, dp(10));
    card.setLayoutParams(lp);
    parent.addView(card);
    return value;
  }

  private void read() {
    int total = a.getSharedPreferences("lk_prefs", 0).getInt("adblock_total", 0);
    int blocked = a.getSharedPreferences("lk_prefs", 0).getInt("adblock_blocked", 0);
    if (blocked > total) total = blocked;
    boolean on = a.getSharedPreferences("lk_prefs", 0).getBoolean("adblock_vpn_on", false);

    totalValue.setText(String.format(Locale.US, "%,d", total));
    blockedValue.setText(String.format(Locale.US, "%,d", blocked));
    rateValue.setText(
        total > 0 ? String.format(Locale.US, "%.1f%%", blocked * 100f / total) : "--");
    stateLine.setText(on ? "服务运行中，数据每秒刷新。" : "服务未开启，暂无新增计数。");
  }
}
