package com.maojieshenyou.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** 模块日志卡片：格式与安全护盾的「完整操作日志」一致，按模块标签过滤，每秒刷新。 */
final class LogPanel {
  private LogPanel() {}

  static View build(final Activity a, final String tag, final int maxLines) {
    final float d = a.getResources().getDisplayMetrics().density;
    final int dp1 = (int) (d + 0.5f);

    LinearLayout card = new LinearLayout(a);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(dp1 * 16, dp1 * 14, dp1 * 16, dp1 * 14);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F9FFFFFF"));
    bg.setCornerRadius(dp1 * 18);
    bg.setStroke(dp1, Color.parseColor("#E2E8F0"));
    card.setBackground(bg);
    card.setElevation(dp1);
    card.setTag(UiFx.NO_FEEDBACK_TAG, Boolean.TRUE);

    LinearLayout head = new LinearLayout(a);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);
    TextView title = new TextView(a);
    title.setText("运行日志");
    title.setTextSize(14.5f);
    title.setTypeface(null, Typeface.BOLD);
    title.setTextColor(Color.parseColor("#0F172A"));
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    final TextView count = new TextView(a);
    count.setTextSize(11);
    count.setTextColor(Color.parseColor("#94A3B8"));
    count.setText("0 条");
    head.addView(count);
    card.addView(head);

    final TextView body = new TextView(a);
    body.setTextSize(11.5f);
    body.setTextColor(Color.parseColor("#475569"));
    body.setTypeface(Typeface.MONOSPACE);
    body.setTextIsSelectable(true);
    body.setLineSpacing(dp1 * 2, 1f);
    body.setPadding(0, dp1 * 8, 0, 0);
    body.setText("（暂无日志）");
    card.addView(body);

    final Handler ui = new Handler(Looper.getMainLooper());
    final int[] idle = new int[] {0};
    final long[] lastVer = new long[] {-1L};
    final Runnable ticker =
        new Runnable() {
          @Override
          public void run() {
            if (a.isFinishing() || a.isDestroyed()) return;
            if (card.getWindowToken() == null && body.getWindowToken() == null) {
              // 还没挂到窗口上（或页面被替换）：最多空转 60 秒就停
              if (++idle[0] > 60) return;
              ui.postDelayed(this, 1000L);
              return;
            }
            idle[0] = 0;
            long ver = ModuleLogs.version();
            if (ver == lastVer[0]) {
              ui.postDelayed(this, 1000L);
              return;
            }
            lastVer[0] = ver;
            java.util.List<String> list = ModuleLogs.recent(tag, maxLines);
            if (list.isEmpty()) {
              body.setText("（暂无日志）");
              count.setText("0 条");
            } else {
              StringBuilder sb = new StringBuilder();
              for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append('\n');
                sb.append(list.get(i));
              }
              body.setText(sb.toString());
              count.setText(String.format(Locale.US, "%d 条", list.size()));
            }
            ui.postDelayed(this, 1000L);
          }
        };
    ui.post(ticker);

    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, dp1 * 14, 0, 0);
    card.setLayoutParams(lp);
    return card;
  }
}
