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
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** 病毒防护：本机应用扫描（正常 / 疑似 / 病毒），结果接入 VirusDb。 */
public final class AvPage {
  private final Activity a;
  private final LinearLayout root;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView status;
  private TextView resultSummary;
  private LinearLayout resultBox;
  private boolean scanning = false;
  private Button scanBtn;
  public AvPage(Activity activity) {
    a = activity;
    root = new LinearLayout(a);
  }

  private int dp(float v) {
    return (int) (v * a.getResources().getDisplayMetrics().density);
  }

  private void stylePill(TextView t, boolean on) {
    if (t == null) return;
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(dp(20));
    bg.setColor(Color.parseColor(on ? "#2563EB" : "#00000000"));
    t.setBackground(bg);
    t.setTextColor(Color.parseColor(on ? "#FFFFFF" : "#334155"));
    t.setTypeface(null, on ? 1 : 0);
  }

  private TextView tabPill(String text, boolean on) {
    TextView t = new TextView(a);
    t.setText(text);
    t.setTextSize(13f);
    t.setGravity(Gravity.CENTER);
    stylePill(t, on);
    return t;
  }

  private GradientDrawable card() {
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(dp(18));
    bg.setColor(Color.parseColor("#F9FFFFFF"));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    return bg;
  }

  public View build() {
    root.setOrientation(LinearLayout.VERTICAL);
    UiBg.apply(a, root);

    LinearLayout top = new LinearLayout(a);
    top.setGravity(Gravity.CENTER_VERTICAL);
    top.setPadding(dp(20), dp(16), dp(20), dp(4));
    LinearLayout titleBox = new LinearLayout(a);
    titleBox.setOrientation(LinearLayout.VERTICAL);
    TextView title = new TextView(a);
    title.setText("病毒防护");
    title.setTextSize(26);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    titleBox.addView(title);
    TextView titleSub = new TextView(a);
    titleSub.setText("病毒库 · 权限画像 · 只读扫描");
    titleSub.setTextSize(11.5f);
    titleSub.setTextColor(Color.parseColor("#7B8794"));
    titleSub.setPadding(0, dp(3), 0, 0);
    titleBox.addView(titleSub);
    top.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
    root.addView(top);

    // 四段式 tab：功能 / 病毒扫描 / 应急 / 设置
    LinearLayout tabs = new LinearLayout(a);
    tabs.setOrientation(LinearLayout.HORIZONTAL);
    GradientDrawable tbg = new GradientDrawable();
    tbg.setColor(Color.parseColor("#F9FFFFFF"));
    tbg.setCornerRadius(dp(24));
    tbg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    tabs.setBackground(tbg);
    tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
    TextView tf = tabPill("功能", false);
    TextView tv = tabPill("病毒扫描", true);
    TextView ts = tabPill("设置", false);
    tabs.addView(tf, new LinearLayout.LayoutParams(0, dp(40), 1f));
    tabs.addView(tv, new LinearLayout.LayoutParams(0, dp(40), 1f));
    tabs.addView(ts, new LinearLayout.LayoutParams(0, dp(40), 1f));
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
    tlp.setMargins(dp(16), 0, dp(16), dp(8));
    root.addView(tabs, tlp);
    tf.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      android.content.Intent it = new android.content.Intent(a, MainActivity.class);
      it.putExtra("area", true);
      a.startActivity(it);
      a.finish();
    }});
    ts.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      android.content.Intent it = new android.content.Intent(a, MainActivity.class);
      it.putExtra("area", true);
      it.putExtra("tab", 1);
      a.startActivity(it);
      a.finish();
    }});

    ScrollView sv = new ScrollView(a);
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(8), dp(16), dp(24));
    sv.addView(box);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

    TextView desc = new TextView(a);
    desc.setText("扫描本机应用：病毒库命中判为「病毒」，高危权限组合/伪装系统/黑名单判为「疑似」，其余为正常。只读不自动卸载。");
    desc.setTextSize(12.5f);
    desc.setTextColor(Color.parseColor("#64748B"));
    desc.setLineSpacing(dp(2), 1.1f);
    desc.setPadding(dp(16), dp(14), dp(16), dp(14));
    GradientDrawable descBg = new GradientDrawable();
    descBg.setColor(Color.parseColor("#F9FFFFFF"));
    descBg.setCornerRadius(dp(18));
    descBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    desc.setBackground(descBg);
    box.addView(desc);

    status = new TextView(a);
    status.setTextSize(12.5f);
    status.setTextColor(Color.parseColor("#334155"));
    status.setLineSpacing(dp(2), 1.1f);
    status.setPadding(dp(16), dp(14), dp(16), dp(14));
    status.setBackground(card());
    box.addView(status);

    LinearLayout switchCard = new LinearLayout(a);
    switchCard.setOrientation(LinearLayout.VERTICAL);
    switchCard.setBackground(card());
    switchCard.setPadding(dp(16), dp(6), dp(16), dp(6));
    switchCard.setElevation(dp(1));
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
    clp.topMargin = dp(10);
    box.addView(switchCard, clp);

    final Switch on = new Switch(a);
    on.setText("病毒防护总开关");
    on.setTextSize(14.5f);
    on.setTextColor(Color.parseColor("#0F172A"));
    on.setPadding(dp(2), dp(12), dp(2), dp(12));
    on.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("av_enabled", true));
    on.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean b = ((Switch) v).isChecked();
            a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("av_enabled", b).apply();
            ModuleLogs.add(ModuleLogs.AV, b ? "开启病毒防护监控" : "关闭病毒防护监控");
            if (b) AvGuard.ensure(a.getApplicationContext());
            refreshStatus();
          }
        });
    switchCard.addView(on);

    final Switch sms = new Switch(a);
    sms.setText("监控短信库读取（需 Root）");
    sms.setTextSize(14.5f);
    sms.setTextColor(Color.parseColor("#0F172A"));
    sms.setPadding(dp(2), dp(12), dp(2), dp(12));
    sms.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("av_sms_monitor", true));
    sms.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean b = ((Switch) v).isChecked();
            a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("av_sms_monitor", b).apply();
            ModuleLogs.add(ModuleLogs.AV, b ? "开启短信库监控" : "关闭短信库监控");
          }
        });
    switchCard.addView(sms);

    Button scan = new Button(a);
    this.scanBtn = scan;
    scan.setText("立即扫描");
    scan.setAllCaps(false);
    scan.setTextSize(14);
    scan.setTypeface(null, 1);
    scan.setTextColor(Color.WHITE);
    GradientDrawable scanBg = new GradientDrawable();
    scanBg.setColor(Color.parseColor("#2563EB"));
    scanBg.setCornerRadius(dp(16));
    scan.setBackground(scanBg);
    scan.setStateListAnimator(null);
    scan.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { scan(); }
    });
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(48));
    slp.topMargin = dp(14);
    box.addView(scan, slp);

    TextView resTitle = new TextView(a);
    resTitle.setText("扫描结果");
    resTitle.setTextSize(14);
    resTitle.setTypeface(null, 1);
    resTitle.setTextColor(Color.parseColor("#0F172A"));
    resTitle.setPadding(dp(2), dp(18), dp(2), dp(6));
    box.addView(resTitle);

    resultSummary = new TextView(a);
    resultSummary.setTextSize(12.5f);
    resultSummary.setTextColor(Color.parseColor("#334155"));
    resultSummary.setPadding(dp(16), dp(14), dp(16), dp(14));
    resultSummary.setBackground(card());
    resultSummary.setText("尚未扫描，点上方「立即扫描」");
    box.addView(resultSummary);

    resultBox = new LinearLayout(a);
    resultBox.setOrientation(LinearLayout.VERTICAL);
    resultBox.setPadding(0, dp(8), 0, 0);
    box.addView(resultBox);

    TextView how = new TextView(a);
    how.setText("监控内容：新装应用、提权（无障碍/设备管理员）、短信库读取；只写日志和通知，不自动卸载。");
    how.setTextSize(11.5f);
    how.setTextColor(Color.parseColor("#94A3B8"));
    how.setPadding(dp(4), dp(16), dp(4), 0);
    box.addView(how);

    box.addView(LogPanel.build(a, ModuleLogs.AV, 20));

    refreshStatus();
    return root;
  }

  private void scan() {
    if (scanning) return;
    scanning = true;
    try {
      if (scanBtn != null) {
        scanBtn.setText("扫描中…");
        scanBtn.setEnabled(false);
      }
    } catch (Throwable ignored) {}
    ModuleLogs.add(ModuleLogs.AV, "手动扫描开始");
    ui.postDelayed(new Runnable() { public void run() {
      if (scanning) {
        scanning = false;
        try {
          if (scanBtn != null) {
            scanBtn.setText("立即扫描");
            scanBtn.setEnabled(true);
          }
        } catch (Throwable ignored) {}
        ModuleLogs.add(ModuleLogs.AV, "扫描超时，已复位按钮");
      }
    }}, 45000L);
    resultSummary.setText("正在扫描…");
    resultBox.removeAllViews();
    Bg.runOrNewThread("av-scan", new Runnable() {
      public void run() {
        final StringBuilder log = new StringBuilder();
        int normal = 0, suspect = 0, virus = 0;
        final java.util.List<String[]> suspects = new java.util.ArrayList<>();
        final java.util.List<String[]> viruses = new java.util.ArrayList<>();
        try {
          android.content.pm.PackageManager pm = a.getPackageManager();
          java.util.Map<String, VirusDb.Hit> hits = new java.util.HashMap<>();
          try {
            for (VirusDb.Hit h : VirusDb.scan(a.getApplicationContext())) {
              if (h != null && h.pkg != null) hits.put(h.pkg, h);
            }
          } catch (Throwable ignored) {}
          ModuleLogs.add(ModuleLogs.AV, "病毒库命中：" + hits.size() + " 个");
          java.util.Set<String> ignoredPkgs = new java.util.HashSet<>(
              a.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("av_ignored", new java.util.HashSet<String>()));
          try {
            ignoredPkgs.addAll(
                a.getSharedPreferences("lk_prefs", 0)
                    .getStringSet("whitelist", new java.util.HashSet<String>()));
          } catch (Throwable ignored) {}
          java.util.Map<String, AvPerms.Entry> flags = new java.util.HashMap<>();
          try {
            for (AvPerms.Entry e : AvPerms.collect(a.getApplicationContext())) {
              if (e != null && e.pkg != null) flags.put(e.pkg, e);
            }
          } catch (Throwable ignored) {}
          java.util.List<android.content.pm.ApplicationInfo> apps =
              new java.util.ArrayList<>();
          // 部分 ROM 的 PackageManager 可见性会漏掉应用，优先用 root 的 pm 列表
          try {
            String out = Shell.run("pm list packages -3 2>/dev/null");
            if (out != null) {
              for (String line : out.split("\n")) {
                line = line.trim();
                if (!line.startsWith("package:")) continue;
                String pkg = line.substring(8).trim();
                try {
                  apps.add(pm.getApplicationInfo(pkg, 0));
                } catch (Throwable ignored) {}
              }
            }
          } catch (Throwable ignored) {}
          if (apps.isEmpty()) apps = pm.getInstalledApplications(0);
          ModuleLogs.add(ModuleLogs.AV, "扫描范围：第三方 " + apps.size() + " 个");
          final int total = apps.size();
          int idx = 0;
          for (android.content.pm.ApplicationInfo ai : apps) {
            idx++;
            if (idx % 8 == 0) {
              final int done = idx;
              ui.post(new Runnable() { public void run() {
                if (resultSummary != null)
                  resultSummary.setText("正在扫描 " + done + "/" + total + "…");
              }});
            }
            if (ai == null || ai.packageName == null) continue;
            if ((ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (ai.packageName.equals(a.getPackageName())) {
              normal++;
              continue;
            }
            String label = String.valueOf(ai.loadLabel(pm));
            AvPerms.Entry e = flags.get(ai.packageName);
            VirusDb.Hit hit = hits.get(ai.packageName);
            if (ignoredPkgs.contains(ai.packageName)) {
              normal++;
            } else if (hit != null || VirusDb.isKnownVirus(ai.packageName)) {
              virus++;
              viruses.add(new String[] {label, ai.packageName,
                  hit != null ? (hit.levelText() + " · " + (hit.reason == null ? "" : hit.reason))
                      : "病毒库命中"});
            } else if (e != null && !e.trusted
                && (e.score() >= 4 || e.fakeSystem || e.blacklisted)
                && !(fromStore(pm, ai.packageName) && e.score() < 6 && !e.fakeSystem && !e.blacklisted)) {
              suspect++;
              suspects.add(new String[] {label, ai.packageName, "评分 " + e.score()});
            } else {
              normal++;
            }
          }
          java.util.Collections.sort(suspects, new java.util.Comparator<String[]>() {
            public int compare(String[] x, String[] y) { return x[2].compareTo(y[2]); }
          });
          log.append("扫描完成：正常 ").append(normal).append("，疑似 ").append(suspect)
              .append("，病毒 ").append(virus);
          Bg.runOrNewThread("av-guard-scan", new Runnable() { public void run() {
            try { AvGuard.scanNow(a.getApplicationContext()); } catch (Throwable ignored) {}
            ui.post(new Runnable() { public void run() {
              scanning = false;
              try {
                if (scanBtn != null) {
                  scanBtn.setText("立即扫描");
                  scanBtn.setEnabled(true);
                }
              } catch (Throwable ignored) {}
            }});
          }});
        } catch (Throwable t) {
          log.append("扫描失败: ").append(t);
        }
        final int fNormal = normal, fSuspect = suspect, fVirus = virus;
        ui.post(new Runnable() {
          public void run() {
            resultSummary.setText(log.toString());
            resultBox.removeAllViews();
            addSection("🦠 病毒（" + fVirus + "）", viruses, "#DC2626");
            addSection("⚠ 疑似病毒（" + fSuspect + "）", suspects, "#D97706");
            TextView ok = new TextView(a);
            ok.setText("✅ 正常应用：" + fNormal + " 个");
            ok.setTextSize(12);
            ok.setTextColor(Color.parseColor("#15803D"));
            ok.setPadding(dp(4), dp(12), dp(4), 0);
            resultBox.addView(ok);
            ModuleLogs.add(ModuleLogs.AV, log.toString());
          }
        });
      }
    });
  }

  private void addSection(String title, java.util.List<String[]> rows, String color) {
    if (rows == null || rows.isEmpty()) return;
    TextView h = new TextView(a);
    h.setText(title);
    h.setTextSize(13);
    h.setTypeface(null, 1);
    h.setTextColor(Color.parseColor(color));
    h.setPadding(dp(4), dp(12), dp(4), dp(6));
    resultBox.addView(h);
    for (String[] r : rows) {
      LinearLayout row = new LinearLayout(a);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setBackground(card());
      row.setPadding(dp(16), dp(12), dp(16), dp(12));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.bottomMargin = dp(6);
      final android.widget.ImageView icon = new android.widget.ImageView(a);
      row.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
      LinearLayout textCol = new LinearLayout(a);
      textCol.setOrientation(LinearLayout.VERTICAL);
      textCol.setPadding(dp(12), 0, 0, 0);
      row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));
      final String iconPkg = r[1];
      Bg.run("av-icon", new Runnable() { public void run() {
        try {
          final android.graphics.drawable.Drawable d =
              a.getPackageManager().getApplicationIcon(iconPkg);
          ui.post(new Runnable() { public void run() { if (d != null) icon.setImageDrawable(d); }});
        } catch (Throwable ignored) {}
      }});
      TextView t = new TextView(a);
      t.setText(r[0] + "  " + r[2]);
      t.setTextSize(13.5f);
      t.setTypeface(null, 1);
      t.setTextColor(Color.parseColor("#0F172A"));
      textCol.addView(t);
      TextView p = new TextView(a);
      p.setText(r[1]);
      p.setTextSize(10);
      p.setTextColor(Color.parseColor("#94A3B8"));
      textCol.addView(p);
      final String pkg = r[1];
      row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
        showActions(pkg, r[0]);
      }});
      resultBox.addView(row, lp);
    }
  }

  private boolean fromStore(android.content.pm.PackageManager pm, String pkg) {
    try {
      String inst = null;
      if (android.os.Build.VERSION.SDK_INT >= 30) {
        inst = pm.getInstallSourceInfo(pkg).getInstallingPackageName();
      } else {
        inst = pm.getInstallerPackageName(pkg);
      }
      if (inst == null) return false;
      inst = inst.toLowerCase();
      return inst.contains("vending") || inst.contains("market") || inst.contains("appstore")
          || inst.contains("appmarket") || inst.contains("qqdownloader");
    } catch (Throwable t) {
      return false;
    }
  }

  private void showActions(final String pkg, String label) {
    final String[] items = {"隔离（断网+挂起）", "卸载", "加入白名单", "忽略（不再提示）"};
    new android.app.AlertDialog.Builder(a)
        .setTitle(label + "\n" + pkg)
        .setItems(items, new android.content.DialogInterface.OnClickListener() {
          public void onClick(android.content.DialogInterface d, int which) {
            if (which == 0) {
              try { Quarantine.apply(a.getApplicationContext(), pkg, "病毒扫描"); } catch (Throwable ignored) {}
              Toast.makeText(a, "已隔离", Toast.LENGTH_SHORT).show();
            } else if (which == 1) {
              try {
                a.startActivity(new android.content.Intent(android.content.Intent.ACTION_DELETE,
                    android.net.Uri.parse("package:" + pkg)));
              } catch (Throwable ignored) {}
            } else if (which == 3) {
              try {
                java.util.HashSet<String> ig = new java.util.HashSet<>(
                    a.getSharedPreferences("lk_prefs", 0)
                        .getStringSet("av_ignored", new java.util.HashSet<String>()));
                ig.add(pkg);
                a.getSharedPreferences("lk_prefs", 0).edit().putStringSet("av_ignored", ig).apply();
                Toast.makeText(a, "已忽略，下次扫描不再提示", Toast.LENGTH_SHORT).show();
              } catch (Throwable ignored2) {}
            } else {
              try {
                LockKillerService svc = LockKillerService.instance;
                if (svc != null) svc.addToWhitelist(pkg);
                else {
                  java.util.HashSet<String> wl = new java.util.HashSet<>(
                      a.getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new java.util.HashSet<String>()));
                  wl.add(pkg);
                  a.getSharedPreferences("lk_prefs", 0).edit().putStringSet("whitelist", wl).apply();
                }
                Toast.makeText(a, "已加入白名单", Toast.LENGTH_SHORT).show();
              } catch (Throwable ignored) {}
            }
          }
        })
        .setNegativeButton("取消", null)
        .show();
  }

  private void refreshStatus() {
    try {
      final boolean on = a.getSharedPreferences("lk_prefs", 0).getBoolean("av_enabled", true);
      boolean root = RootShell.isAvailableCached();
      status.setText(statusText(on, root));
      if (!root) {
        Bg.run("av-root", new Runnable() { public void run() {
          final boolean r = RootShell.isAvailable();
          ui.post(new Runnable() { public void run() {
            if (status != null) status.setText(statusText(on, r));
          }});
        }});
      }
    } catch (Throwable ignored) {}
  }

  private String statusText(boolean on, boolean root) {
    return "状态：" + (on ? "监控运行中" : "监控已关闭")
        + "\nRoot：" + (root ? "可用（短信库监控生效）" : "不可用（仅应用扫描）")
        + "\n病毒库：" + VirusDb.knownPackages().size() + " 条";
  }
}
