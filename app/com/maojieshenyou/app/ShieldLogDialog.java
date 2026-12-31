package com.maojieshenyou.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** 安全日志弹窗：时间线 + 分类筛选，替代原来的 10sp 纯文本 AlertDialog。 */
public final class ShieldLogDialog {
  private ShieldLogDialog() {}

  private static int dp(Context c, float v) {
    return Math.round(v * c.getResources().getDisplayMetrics().density);
  }

  public static void show(final Activity a) {
    show(a, "安全护盾日志", LockKillerService.readShieldLogs(), false);
  }

  public static void showAll(final Activity a) {
    show(a, "总日志", LockKillerService.readLogs(), true);
  }

  private static void show(final Activity a, final String titleText, final List<String> source, final boolean allMode) {
    if (a == null || a.isFinishing()) return;
    final Dialog dialog = new Dialog(a);
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

    final LinearLayout root = new LinearLayout(a);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(a, 20), dp(a, 18), dp(a, 20), dp(a, 16));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.WHITE);
    bg.setCornerRadius(dp(a, 26));
    root.setBackground(bg);
    root.setElevation(dp(a, 12));

    // 日志行容器先创建，筛选 chip 的点击回调会刷新这里
    final LinearLayout rows = new LinearLayout(a);
    rows.setOrientation(LinearLayout.VERTICAL);
    rows.setPadding(0, dp(a, 2), 0, dp(a, 2));
    final ScrollView scroll = new ScrollView(a);
    scroll.setFillViewport(false);
    final int screenHeight = a.getResources().getDisplayMetrics().heightPixels;
    final int maxScroll = Math.max(dp(a, 160), Math.min(dp(a, 420), screenHeight - dp(a, 260)));

    // 标题栏
    LinearLayout head = new LinearLayout(a);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout titleBox = new LinearLayout(a);
    titleBox.setOrientation(LinearLayout.VERTICAL);
    TextView title = new TextView(a);
    title.setText(titleText);
    title.setTextSize(20f);
    title.setTypeface(null, Typeface.BOLD);
    title.setTextColor(Color.parseColor("#0F172A"));
    titleBox.addView(title);
    final TextView subtitle = new TextView(a);
    subtitle.setText("共 " + source.size() + " 条 · 最新优先");
    subtitle.setTextSize(11.5f);
    subtitle.setTextColor(Color.parseColor("#7B8794"));
    subtitle.setPadding(0, dp(a, 2), 0, 0);
    titleBox.addView(subtitle);
    head.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView close = new TextView(a);
    close.setText("✕");
    close.setTextSize(16f);
    close.setTextColor(Color.parseColor("#64748B"));
    close.setGravity(Gravity.CENTER);
    GradientDrawable closeBg = new GradientDrawable();
    closeBg.setColor(Color.parseColor("#F1F5F9"));
    closeBg.setCornerRadius(dp(a, 18));
    close.setBackground(closeBg);
    close.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { dialog.dismiss(); }
    });
    head.addView(close, new LinearLayout.LayoutParams(dp(a, 36), dp(a, 36)));
    root.addView(head, new LinearLayout.LayoutParams(-1, -2));

    // 筛选 chips
    final String[] filterNames = allMode
        ? new String[]{"全部", "防护", "权限", "广告", "病毒", "性能"}
        : new String[]{"全部", "防护", "权限", "壁纸", "隔离"};
    final int[] selected = {0};
    final TextView[] chips = new TextView[filterNames.length];
    HorizontalScrollView filterScroll = new HorizontalScrollView(a);
    filterScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout filterRow = new LinearLayout(a);
    filterRow.setOrientation(LinearLayout.HORIZONTAL);
    filterRow.setPadding(0, dp(a, 12), 0, dp(a, 4));
    for (int i = 0; i < filterNames.length; i++) {
      final int idx = i;
      TextView chip = new TextView(a);
      chip.setText(filterNames[i]);
      chip.setTextSize(12f);
      chip.setPadding(dp(a, 13), dp(a, 7), dp(a, 13), dp(a, 7));
      chip.setGravity(Gravity.CENTER);
      chips[i] = chip;
      filterRow.addView(chip, new LinearLayout.LayoutParams(-2, -2));
      ((LinearLayout.LayoutParams) chip.getLayoutParams()).setMargins(dp(a, 0), 0, dp(a, 7), 0);
      chip.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          selected[0] = idx;
          updateFilterChips(chips, selected[0]);
          refreshRows(a, dialog, source, rows, scroll, selected[0], subtitle, maxScroll, allMode);
        }
      });
    }
    filterScroll.addView(filterRow);
    root.addView(filterScroll, new LinearLayout.LayoutParams(-1, -2));

    // 日志滚动区
    scroll.addView(rows);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, maxScroll));

    // 底部操作
    LinearLayout actions = new LinearLayout(a);
    actions.setOrientation(LinearLayout.HORIZONTAL);
    actions.setPadding(0, dp(a, 10), 0, 0);
    TextView copy = new TextView(a);
    copy.setText("复制全部");
    copy.setTextSize(13f);
    copy.setTypeface(null, Typeface.BOLD);
    copy.setTextColor(Color.WHITE);
    copy.setGravity(Gravity.CENTER);
    GradientDrawable copyBg = new GradientDrawable();
    copyBg.setColor(Color.parseColor("#2563EB"));
    copyBg.setCornerRadius(dp(a, 14));
    copy.setBackground(copyBg);
    copy.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
    copy.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        try {
          StringBuilder all = new StringBuilder();
          for (String line : source) {
            if (all.length() > 0) all.append('\n');
            all.append(line);
          }
          ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
          if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(titleText, all.toString()));
          Toast.makeText(a, "已复制全部日志", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
      }
    });
    actions.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView dismiss = new TextView(a);
    dismiss.setText("关闭");
    dismiss.setTextSize(13f);
    dismiss.setTypeface(null, Typeface.BOLD);
    dismiss.setTextColor(Color.parseColor("#475569"));
    dismiss.setGravity(Gravity.CENTER);
    GradientDrawable dismissBg = new GradientDrawable();
    dismissBg.setColor(Color.parseColor("#F1F5F9"));
    dismissBg.setCornerRadius(dp(a, 14));
    dismiss.setBackground(dismissBg);
    dismiss.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
    dismiss.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { dialog.dismiss(); }
    });
    LinearLayout.LayoutParams dismissLp = new LinearLayout.LayoutParams(0, -2, 1f);
    dismissLp.leftMargin = dp(a, 10);
    actions.addView(dismiss, dismissLp);
    root.addView(actions, new LinearLayout.LayoutParams(-1, -2));

    updateFilterChips(chips, selected[0]);
    refreshRows(a, dialog, source, rows, scroll, selected[0], subtitle, maxScroll, allMode);

    dialog.setContentView(root);
    dialog.setCanceledOnTouchOutside(true);
    dialog.show();
    Window w = dialog.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setLayout((int) (a.getResources().getDisplayMetrics().widthPixels * 0.92f),
          WindowManager.LayoutParams.WRAP_CONTENT);
    }
  }

  private static void updateFilterChips(TextView[] chips, int selected) {
    for (int i = 0; i < chips.length; i++) {
      if (chips[i] == null) continue;
      GradientDrawable gd = new GradientDrawable();
      gd.setCornerRadius(chips[i].getResources().getDisplayMetrics().density * 16f);
      if (i == selected) {
        gd.setColor(Color.parseColor("#2563EB"));
        chips[i].setTextColor(Color.WHITE);
        chips[i].setTypeface(null, Typeface.BOLD);
      } else {
        gd.setColor(Color.parseColor("#F1F5F9"));
        chips[i].setTextColor(Color.parseColor("#64748B"));
        chips[i].setTypeface(null, Typeface.NORMAL);
      }
      chips[i].setBackground(gd);
    }
  }

  private static void refreshRows(
      Activity a, Dialog dialog, List<String> source, LinearLayout rows, ScrollView scroll,
      int filter, TextView subtitle, int maxScroll, boolean allMode) {
    rows.removeAllViews();
    int shown = 0;
    int total = 0;
    int limit = Math.min(source.size(), 120);
    for (int i = 0; i < limit; i++) {
      String raw = source.get(i);
      if (raw == null) continue;
      int cat = category(raw, allMode);
      if (!matches(filter, cat)) continue;
      total++;
      rows.addView(makeRow(a, raw, cat, allMode));
      shown++;
    }
    if (shown == 0) {
      TextView empty = new TextView(a);
      empty.setText(source.isEmpty() ? "暂时没有安全护盾日志" : "这个分类下暂时没有日志");
      empty.setTextSize(13f);
      empty.setTextColor(Color.parseColor("#94A3B8"));
      empty.setGravity(Gravity.CENTER);
      empty.setPadding(0, dp(a, 32), 0, dp(a, 32));
      rows.addView(empty, new LinearLayout.LayoutParams(-1, -2));
    }
    int desired = shown == 0 ? dp(a, 140) : dp(a, 56) * shown + dp(a, 14);
    int h = Math.min(maxScroll, Math.max(dp(a, 150), desired));
    android.view.ViewGroup.LayoutParams slp = scroll.getLayoutParams();
    if (slp != null) {
      slp.height = h;
      scroll.requestLayout();
    }
    if (subtitle != null) {
      String suffix = filter == 0 ? "" : " · " + filterName(filter, allMode) + " " + total + " 条";
      subtitle.setText("共 " + source.size() + " 条 · 最新优先" + suffix);
    }
  }

  private static View makeRow(Activity a, String raw, int cat, boolean allMode) {
    LinearLayout row = new LinearLayout(a);
    row.setOrientation(LinearLayout.VERTICAL);
    row.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(catColor(cat, true));
    bg.setCornerRadius(dp(a, 14));
    row.setBackground(bg);
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
    rlp.topMargin = dp(a, 7);
    row.setLayoutParams(rlp);

    String time = "";
    String msg = raw.trim();
    if (msg.startsWith("[")) {
      int end = msg.indexOf(']');
      if (end > 1) {
        time = msg.substring(1, end);
        msg = msg.substring(end + 1).trim();
      }
    }
    String[] parts = msg.split("：", 2);
    String head = parts.length > 1 && parts[0].length() <= 18 ? parts[0] : categoryName(cat, allMode);
    String body = parts.length > 1 && parts[0].length() <= 18 ? parts[1] : msg;

    LinearLayout metaRow = new LinearLayout(a);
    metaRow.setOrientation(LinearLayout.HORIZONTAL);
    metaRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView dot = new TextView(a);
    dot.setText("●");
    dot.setTextSize(9f);
    dot.setTextColor(catColor(cat, false));
    metaRow.addView(dot);
    TextView meta = new TextView(a);
    meta.setText((time.isEmpty() ? "" : time + "  ·  ") + head);
    meta.setTextSize(10.5f);
    meta.setTextColor(Color.parseColor("#7B8794"));
    meta.setPadding(dp(a, 5), 0, 0, 0);
    metaRow.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView tag = new TextView(a);
    tag.setText(categoryName(cat, allMode));
    tag.setTextSize(9.5f);
    tag.setTextColor(catColor(cat, false));
    tag.setPadding(0, 0, 0, 0);
    metaRow.addView(tag);
    row.addView(metaRow, new LinearLayout.LayoutParams(-1, -2));

    TextView content = new TextView(a);
    content.setText(body);
    content.setTextSize(12.5f);
    content.setTextColor(Color.parseColor("#334155"));
    content.setLineSpacing(dp(a, 2), 1.12f);
    content.setPadding(0, dp(a, 5), 0, 0);
    row.addView(content, new LinearLayout.LayoutParams(-1, -2));
    return row;
  }

  private static int category(String raw, boolean allMode) {
    String s = raw == null ? "" : raw;
    if (!allMode) {
      if (s.contains("壁纸")) return 3;
      if (s.contains("隔离") || s.contains("quarantine") || s.contains("Quarantine")) return 4;
      if (s.contains("权限") || s.contains("无障碍") || s.contains("悬浮窗")
          || s.contains("Shizuku") || s.contains("Root") || s.contains("授权")
          || s.contains("设备管理员")) return 2;
      return 1;
    }
    if (s.contains("广告")) return 3;
    if (s.contains("病毒") || s.contains("扫描")) return 4;
    if (s.contains("性能") || s.contains("网络加速") || s.contains("流畅度")
        || s.contains("AOT") || s.contains("游戏")) return 5;
    if (s.contains("权限") || s.contains("无障碍") || s.contains("悬浮窗")
        || s.contains("Shizuku") || s.contains("Root") || s.contains("授权")
        || s.contains("设备管理员")) return 2;
    return 1;
  }

  private static boolean matches(int filter, int cat) {
    return filter == 0 || filter == cat;
  }

  private static String filterName(int filter, boolean allMode) {
    switch (filter) {
      case 1: return "防护";
      case 2: return "权限";
      case 3: return allMode ? "广告" : "壁纸";
      case 4: return allMode ? "病毒" : "隔离";
      case 5: return "性能";
      default: return "全部";
    }
  }

  private static String categoryName(int cat, boolean allMode) {
    switch (cat) {
      case 2: return "权限";
      case 3: return allMode ? "广告" : "壁纸";
      case 4: return allMode ? "病毒" : "隔离";
      case 5: return "性能";
      default: return "防护";
    }
  }

  private static int catColor(int cat, boolean bg) {
    if (bg) {
      switch (cat) {
        case 2: return Color.parseColor("#FFF7ED");
        case 3: return Color.parseColor("#EFF6FF");
        case 4: return Color.parseColor("#F5F3FF");
        case 5: return Color.parseColor("#ECFEFF");
        default: return Color.parseColor("#F8FAFC");
      }
    }
    switch (cat) {
      case 2: return Color.parseColor("#D97706");
      case 3: return Color.parseColor("#2563EB");
      case 4: return Color.parseColor("#7C3AED");
      case 5: return Color.parseColor("#0891B2");
      default: return Color.parseColor("#16A34A");
    }
  }
}
