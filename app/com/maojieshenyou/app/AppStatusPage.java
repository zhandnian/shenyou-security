package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 独立的应用状态界面：当前应用 / 已处置，两页。 */
public final class AppStatusPage {
  private final Activity a;
  private final LinearLayout root;
  private LinearLayout content;
  private int tab = 0;
  private final List<CheckBox> checks = new ArrayList<>();
  private final Handler ui = new Handler(Looper.getMainLooper());
  private Button tab0, tab1;

  public AppStatusPage(Activity activity) {
    a = activity;
    root = new LinearLayout(a);
  }

  private int dp(float v) {
    return (int) (v * a.getResources().getDisplayMetrics().density);
  }

  public View build() {
    root.setOrientation(LinearLayout.VERTICAL);
    UiBg.apply(a, root);
    LinearLayout top = new LinearLayout(a);
    top.setGravity(Gravity.CENTER_VERTICAL);
    top.setPadding(dp(12), dp(12), dp(12), dp(8));
    Button back = new Button(a);
    back.setText("‹");
    back.setTextSize(26);
    back.setAllCaps(false);
    back.setTextColor(Color.parseColor("#334155"));
    GradientDrawable backBg = new GradientDrawable();
    backBg.setShape(GradientDrawable.OVAL);
    backBg.setColor(Color.parseColor("#F8FAFC"));
    backBg.setStroke(dp(1), Color.parseColor("#DBEAFE"));
    back.setBackground(backBg);
    back.setStateListAnimator(null);
    back.setElevation(0f);
    back.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            a.finish();
          }
        });
    top.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
    LinearLayout titleBox = new LinearLayout(a);
    titleBox.setOrientation(LinearLayout.VERTICAL);
    titleBox.setPadding(dp(10), 0, 0, 0);
    TextView title = new TextView(a);
    title.setText("应用状态");
    title.setTextSize(21);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    titleBox.addView(title);
    TextView sub = new TextView(a);
    sub.setText("查看、恢复与管理本机应用和插件");
    sub.setTextSize(11);
    sub.setTextColor(Color.parseColor("#7B8794"));
    sub.setPadding(0, dp(1), 0, 0);
    titleBox.addView(sub);
    top.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
    root.addView(top);

    LinearLayout tabs = new LinearLayout(a);
    tabs.setPadding(dp(12), 0, dp(12), dp(10));
    tabs.setBackgroundColor(Color.TRANSPARENT);
    tab0 = tabButton("当前应用");
    tab1 = tabButton("已处置");
    tab0.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            tab = 0;
            ModuleLogs.add(ModuleLogs.APP, "切换到「当前应用」");
            refreshTabs();
            render();
          }
        });
    tab1.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            tab = 1;
            ModuleLogs.add(ModuleLogs.APP, "切换到「已处置」");
            refreshTabs();
            render();
          }
        });
    LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, dp(42), 1);
    tl.rightMargin = dp(4);
    tabs.addView(tab0, tl);
    LinearLayout.LayoutParams tl2 = new LinearLayout.LayoutParams(0, dp(42), 1);
    tl2.leftMargin = dp(4);
    tabs.addView(tab1, tl2);
    root.addView(tabs);
    refreshTabs();

    ScrollView sv = new ScrollView(a);
    content = new LinearLayout(a);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(dp(10), 0, dp(10), dp(18));
    sv.addView(content);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout logWrap = new LinearLayout(a);
    logWrap.setPadding(dp(12), 0, dp(12), dp(10));
    logWrap.addView(LogPanel.build(a, ModuleLogs.APP, 4));
    root.addView(logWrap);
    render();
    return root;
  }

  private Button tabButton(String s) {
    Button b = new Button(a);
    b.setText(s);
    b.setTextSize(13);
    b.setTextColor(Color.parseColor("#64748B"));
    b.setAllCaps(false);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F8FAFC"));
    bg.setCornerRadius(dp(14));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    b.setBackground(bg);
    b.setStateListAnimator(null);
    b.setElevation(0f);
    return b;
  }

  private void refreshTabs() {
    if (tab0 == null || tab1 == null) return;
    styleTab(tab0, tab == 0);
    styleTab(tab1, tab == 1);
  }

  private void styleTab(Button b, boolean selected) {
    b.setTextColor(selected ? Color.WHITE : Color.parseColor("#64748B"));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(selected ? Color.parseColor("#2563EB") : Color.parseColor("#F8FAFC"));
    bg.setCornerRadius(dp(14));
    bg.setStroke(dp(1), selected ? Color.parseColor("#2563EB") : Color.parseColor("#E2E8F0"));
    b.setBackground(bg);
  }

  private GradientDrawable cardBg() {
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F7FFFFFF"));
    bg.setCornerRadius(dp(18));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    return bg;
  }

  private void render() {
    renderGen++;
    content.removeAllViews();
    checks.clear();
    ModuleLogs.add(ModuleLogs.APP, tab == 0 ? "刷新当前应用列表" : "刷新已处置列表");
    if (tab == 0) renderCurrent();
    else renderHistory();
    try { UiFx.attachAll(root); } catch (Throwable ignored) {}
  }

  private volatile int renderGen = 0;

  /** 兼容 Android 14/15：ApplicationInfo.enabled 可能仍为 true，用公开 API enabledSetting 判定。 */
  public static boolean isDisabledForUser(
      android.content.Context c, android.content.pm.ApplicationInfo ai, String pkg) {
    if (ai == null) return false;
    if (!ai.enabled) return true;
    try {
      int v = c.getPackageManager().getApplicationEnabledSetting(pkg);
      // COMPONENT_ENABLED_STATE_DISABLED=2, DISABLED_USER=3, DISABLED_UNTIL_USED=4
      return v == 2 || v == 3 || v == 4;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private void renderCurrent() {
    final int gen = renderGen;
    TextView h = new TextView(a);
    h.setText("手机当前安装的应用（含插件，共 " + "…" + "）");
    h.setTextSize(11);
    h.setTextColor(Color.parseColor("#64748B"));
    h.setPadding(dp(4), dp(4), dp(4), dp(6));
    content.addView(h);
    Bg.runOrNewThread("app-status", new Runnable() {
              public void run() {
                final List<LockKillerService.Entry> raw =
                    LockKillerService.instance != null
                        ? LockKillerService.instance.collectEntries()
                        : LockKillerService.collectAll(a);
                // 去重并用 PackageManager 实时校正 system 标记，
                // 避免缓存/补全条目把系统应用混进用户应用组。
                final List<LockKillerService.Entry> list = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (LockKillerService.Entry en : raw) {
                  if (en == null || en.pkg == null || !seen.add(en.pkg)) continue;
                  try {
                    android.content.pm.ApplicationInfo ai =
                        a.getPackageManager().getApplicationInfo(en.pkg, 0);
                    en.system = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
                  } catch (Throwable ignored) {}
                  en.builtin = Whitelist.isEssential(en.pkg);
                  en.whitelist = Whitelist.userWhitelist(a).contains(en.pkg);
                  list.add(en);
                }
                // 标签缓存写盘移到后台，避免 UI 线程 O(n^2) SharedPreferences 读写
                try {
                  android.content.Context appCtx = a.getApplicationContext();
                  for (LockKillerService.Entry en : list) {
                    AppHistory.cacheLabel(appCtx, en.pkg, en.label);
                  }
                } catch (Throwable ignored) {
                }
                ui.post(
                    new Runnable() {
                      public void run() {
                        if (gen != renderGen) return;
                        content.removeAllViews();
                        TextView t = new TextView(a);
                        t.setText("手机当前安装的应用（含插件，共 " + list.size() + "）");
                        t.setTextSize(11);
                        t.setTextColor(Color.parseColor("#64748B"));
                        t.setPadding(dp(4), dp(4), dp(4), dp(6));
                        content.addView(t);
                        java.util.List<LockKillerService.Entry> users = new java.util.ArrayList<>();
                        java.util.List<LockKillerService.Entry> systems = new java.util.ArrayList<>();
                        java.util.List<LockKillerService.Entry> plugins = new java.util.ArrayList<>();
                        for (LockKillerService.Entry en : list) {
                          if (en == null || en.pkg == null) continue;
                          if (en.pkg.contains(":")) plugins.add(en);
                          else if (en.system) systems.add(en);
                          else users.add(en);
                        }
                        addGroup(content, "👤 用户应用（" + users.size() + "）", users);
                        addGroup(content, "⚙ 系统应用（" + systems.size() + "）", systems);
                        addGroup(content, "🧩 插件（" + plugins.size() + "）", plugins);
                        try { UiFx.attachAll(root); } catch (Throwable ignored) {}
                      }
                    });
              }
            });
  }

  private void addGroup(LinearLayout box, String title, java.util.List<LockKillerService.Entry> items) {
    if (items == null || items.isEmpty()) return;
    LinearLayout groupWrap = new LinearLayout(a);
    groupWrap.setOrientation(LinearLayout.VERTICAL);
    groupWrap.setBackground(cardBg());
    groupWrap.setPadding(dp(10), dp(10), dp(10), dp(8));
    LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
    glp.topMargin = dp(8);
    box.addView(groupWrap, glp);
    LinearLayout groupBox = new LinearLayout(a);
    groupBox.setOrientation(LinearLayout.VERTICAL);
    groupWrap.addView(groupBox);
    TextView h = new TextView(a);
    h.setText(title);
    h.setTextSize(13);
    h.setTypeface(null, 1);
    h.setTextColor(Color.parseColor("#2563EB"));
    h.setPadding(dp(6), dp(2), dp(6), dp(6));
    groupBox.addView(h);
    int limit = Math.min(items.size(), 40);
    for (int i = 0; i < limit; i++) addEntryRow(groupBox, items.get(i), i);
    if (items.size() > limit) {
      final java.util.List<LockKillerService.Entry> rest = items.subList(limit, items.size());
      android.widget.Button more = new android.widget.Button(a);
      more.setAllCaps(false);
      more.setTextColor(Color.parseColor("#2563EB"));
      more.setText("展开剩余 " + rest.size() + " 个");
      more.setBackgroundColor(Color.TRANSPARENT);
      more.setStateListAnimator(null);
      final LinearLayout target = groupBox;
      more.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          v.setVisibility(View.GONE);
          for (int i = 0; i < rest.size(); i++) addEntryRow(target, rest.get(i), i);
        }
      });
      groupBox.addView(more);
    }
  }

  private void addEntryRow(LinearLayout box, final LockKillerService.Entry e, int idx) {
    LinearLayout row = new LinearLayout(a);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(12), dp(10), dp(12), dp(10));
    GradientDrawable rowBg = new GradientDrawable();
    rowBg.setColor(Color.WHITE);
    rowBg.setCornerRadius(dp(14));
    rowBg.setStroke(dp(1), Color.parseColor("#EEF2F7"));
    row.setBackground(rowBg);
    ImageView ic = new ImageView(a);
    if (e.icon != null) ic.setImageDrawable(e.icon);
    else {
      ic.setImageDrawable(a.getPackageManager().getDefaultActivityIcon());
      Icons.loadAsync(a, e.pkg, ic);
    }
    row.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
    LinearLayout texts = new LinearLayout(a);
    texts.setOrientation(LinearLayout.VERTICAL);
    texts.setPadding(dp(12), 0, 0, 0);
    TextView name = new TextView(a);
    name.setText(e.label);
    name.setTextSize(15);
    name.setTypeface(null, 1);
    name.setTextColor(Color.parseColor("#1F2937"));
    texts.addView(name);
    TextView pk = new TextView(a);
    pk.setText(e.pkg);
    pk.setTextSize(10.5f);
    pk.setTextColor(Color.parseColor("#64748B"));
    texts.addView(pk);
    StringBuilder st = new StringBuilder();
    if (e.builtin) st.append("内置白名单 ");
    else if (e.whitelist) st.append("白名单 ");
    if (e.system) st.append("系统 ");
    if (e.accOn) st.append("无障碍运行 ");
    else if (e.accessibility) st.append("有无障碍 ");
    if (e.overlay) st.append("悬浮窗 ");
    if (e.root) st.append("ROOT ");
    if (e.shizuku) st.append("Shizuku ");
    if (st.length() == 0) st.append("普通应用");
    TextView stv = new TextView(a);
    stv.setText("状态：" + st);
    stv.setTextSize(10.5f);
    stv.setTextColor(
        (e.builtin || e.whitelist)
            ? Color.parseColor("#2E7D32")
            : (e.system ? Color.parseColor("#1A73E8") : Color.parseColor("#C62828")));
    texts.addView(stv);
    row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
    row.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            actions(e);
          }
        });
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
    rlp.topMargin = dp(6);
    box.addView(row, rlp);
  }

  private void actions(final LockKillerService.Entry e) {
    final String[] acts;
    if (e.builtin || e.system || CriticalApps.isCritical(a, e.pkg)) {
      // 系统设置/桌面/输入法/系统组件只允许恢复，禁止从这里误冻结/卸载。
      acts = new String[] {"恢复（enable/unsuspend/启动）"};
    } else if (e.whitelist) {
      acts = new String[] {"移出白名单", "卸载", "冻结（disable-user）", "恢复（enable/unsuspend/启动）"};
    } else {
      acts = new String[] {"卸载", "冻结（disable-user）", "恢复（enable/unsuspend/启动）"};
    }
    new AlertDialog.Builder(a)
        .setTitle(e.label + "\n" + e.pkg)
        .setItems(
            acts,
            new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int which) {
                if (e.builtin || e.system || CriticalApps.isCritical(a, e.pkg)) {
                  restore(e.pkg, e.label);
                  return;
                }
                if (e.whitelist) {
                  if (which == 0) removeWhitelist(e.pkg);
                  else if (which == 1) UninstallFlow.run(a, e.pkg, e.label);
                  else if (which == 2) freeze(e);
                  else restore(e.pkg, e.label);
                  return;
                }
                if (which == 0) UninstallFlow.run(a, e.pkg, e.label);
                else if (which == 1) freeze(e);
                else restore(e.pkg, e.label);
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void removeWhitelist(String pkg) {
    Whitelist.removeUser(a, pkg);
    LockKillerService.invalidateCollectCache();
    Toast.makeText(a, "已移出白名单", Toast.LENGTH_SHORT).show();
    render();
  }

  private void freeze(final LockKillerService.Entry e) {
    if (e == null || e.system || CriticalApps.isCritical(a, e.pkg)) {
      Toast.makeText(a, "系统/关键应用禁止冻结", Toast.LENGTH_SHORT).show();
      return;
    }
    if (!Shell.available()) {
      Toast.makeText(a, "冻结需要 Root/Shizuku", Toast.LENGTH_SHORT).show();
      return;
    }
    AppHistory.record(a, e.pkg, e.label, "冻结");
    SelfGuard.markFrozen(a, e.pkg);
    Bg.runOrNewThread(
            "freeze-app",
            new Runnable() {
              public void run() {
                Shell.run("pm disable-user " + Platform.userArg() + " " + e.pkg + " 2>/dev/null");
                ui.post(
                    new Runnable() {
                      public void run() {
                        Toast.makeText(a, "已冻结: " + e.label, Toast.LENGTH_SHORT).show();
                        render();
                      }
                    });
              }
            });
  }

  private String labelOf(String pkg) {
    try {
      android.content.pm.PackageManager pm = a.getPackageManager();
      return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
    } catch (Throwable t) {
      return pkg;
    }
  }

  private void restore(final String pkg, final String label) {
    Bg.runOrNewThread(
            "restore-app",
            new Runnable() {
              public void run() {
                if (!Shell.available()) {
                  ui.post(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, "恢复需要 Root/Shizuku", Toast.LENGTH_SHORT).show();
                        }
                      });
                  return;
                }
                String msg = Recover.restore(a, pkg);
                boolean ok = isRestoreSuccess(msg);
                if (ok) {
                  AppHistory.remove(a, pkg);
                  SelfGuard.unmarkFrozen(a, pkg);
                }
                final String m = msg;
                final boolean success = ok;
                ui.post(
                    new Runnable() {
                      public void run() {
                        Toast.makeText(
                                a,
                                (success ? "已恢复 " : "恢复未完成 ") + label + "：" + m,
                                Toast.LENGTH_LONG)
                            .show();
                        render();
                      }
                    });
              }
            });
  }

  private void renderHistory() {
    final int gen = renderGen;
    Bg.runOrNewThread(
            "app-history",
            new Runnable() {
              public void run() {
                final String d = disabledThirdParty();
                ui.post(
                    new Runnable() {
                      public void run() {
                        if (gen != renderGen) return;
                        renderHistoryWith(d);
                      }
                    });
              }
            });
  }

  /** 直接读 PackageManager，避免“已处置/已冻结”查询被 root shell 卡住。 */
  private String disabledThirdParty() {
    StringBuilder sb = new StringBuilder();
    try {
      for (android.content.pm.PackageInfo pi :
          a.getPackageManager()
              .getInstalledPackages(android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS)) {
        if (pi == null || pi.applicationInfo == null || pi.packageName == null) continue;
        if (isDisabledForUser(a, pi.applicationInfo, pi.packageName)
            && (pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0) {
          sb.append("package:").append(pi.packageName).append('\n');
        }
      }
    } catch (Throwable ignored) {}
    return sb.toString();
  }

  private void renderHistoryWith(String d) {
    try {
      if (d != null) {
        for (String line : d.split("\n")) {
          line = line.trim();
          if (line.startsWith("package:")) {
            String pkg = line.substring(8).trim();
            if (pkg.length() > 0 && !pkg.equals(a.getPackageName()))
              AppHistory.recordOnce(a, pkg, labelOf(pkg), "已冻结");
          }
        }
      }
    } catch (Throwable ignored) {
    }
    // 已恢复（enable/unsuspend）的冻结记录不再显示，并顺手从历史里删掉
    List<AppHistory.Item> list = new ArrayList<>();
    java.util.Set<String> disabledNow = new java.util.HashSet<>();
    try {
      if (d != null) {
        for (String line : d.split("\n")) {
          line = line.trim();
          if (line.startsWith("package:")) disabledNow.add(line.substring(8).trim());
        }
      }
    } catch (Throwable ignored) {
    }
    for (AppHistory.Item it : AppHistory.list(a)) {
      // 「系统/其他工具」处置的条目不是我们干的，也不会有应用名，直接不显示
      if (it.action != null && it.action.contains("系统/其他")) {
        AppHistory.remove(a, it.pkg);
        continue;
      }
      boolean frozen = it.action != null && it.action.contains("冻结");
      if (frozen && d != null && !disabledNow.contains(it.pkg)) {
        AppHistory.remove(a, it.pkg);
        continue;
      }
      list.add(it);
    }
    LinearLayout headCard = new LinearLayout(a);
    headCard.setOrientation(LinearLayout.VERTICAL);
    headCard.setBackground(cardBg());
    headCard.setPadding(dp(14), dp(12), dp(14), dp(12));
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
    hlp.topMargin = dp(8);
    content.addView(headCard, hlp);
    TextView t = new TextView(a);
    t.setText("自安装以来记录到的处置（" + list.size() + "）");
    t.setTextSize(13);
    t.setTypeface(null, 1);
    t.setTextColor(Color.parseColor("#334155"));
    headCard.addView(t);
    TextView th = new TextView(a);
    th.setText("勾选后可批量清数据/恢复");
    th.setTextSize(11);
    th.setTextColor(Color.parseColor("#64748B"));
    th.setPadding(0, dp(3), 0, 0);
    headCard.addView(th);
    if (list.isEmpty()) {
      TextView e = new TextView(a);
      e.setText("还没有处置记录。\n卸载/冻结/强制卸载后会在这里出现。");
      e.setTextSize(13);
      e.setTextColor(Color.parseColor("#64748B"));
      e.setBackground(cardBg());
      e.setPadding(dp(16), dp(20), dp(16), dp(20));
      LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
      elp.topMargin = dp(10);
      content.addView(e, elp);
    }
    for (AppHistory.Item it : list) {
      LinearLayout row = new LinearLayout(a);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(dp(10), dp(8), dp(10), dp(8));
      GradientDrawable rowBg = new GradientDrawable();
      rowBg.setColor(Color.WHITE);
      rowBg.setCornerRadius(dp(14));
      rowBg.setStroke(dp(1), Color.parseColor("#EEF2F7"));
      row.setBackground(rowBg);
      CheckBox cb = new CheckBox(a);
      cb.setTag(it.pkg);
      checks.add(cb);
      row.addView(cb, new LinearLayout.LayoutParams(dp(42), dp(42)));
      LinearLayout tx = new LinearLayout(a);
      tx.setOrientation(LinearLayout.VERTICAL);
      String showName = it.label;
      if (showName == null || showName.equals(it.pkg)) {
        String cached = AppHistory.cachedLabel(a, it.pkg);
        if (cached != null && !cached.isEmpty()) showName = cached;
      }
      TextView n = new TextView(a);
      n.setText(showName);
      n.setTextSize(14);
      n.setTypeface(null, 1);
      n.setTextColor(Color.parseColor("#1F2937"));
      tx.addView(n);
      TextView p = new TextView(a);
      p.setText(it.pkg + " · " + it.action);
      p.setTextSize(10.5f);
      p.setTextColor(Color.parseColor("#64748B"));
      tx.addView(p);
      row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
      rlp.topMargin = dp(6);
      content.addView(row, rlp);
    }
    LinearLayout ops = new LinearLayout(a);
    ops.setPadding(0, dp(8), 0, 0);
    Button clear = new Button(a);
    clear.setText("清空选中数据");
    clear.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            clearSelected();
          }
        });
    Button restore = new Button(a);
    restore.setText("一键恢复选中");
    restore.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            restoreSelected();
          }
        });
    ops.addView(clear, new LinearLayout.LayoutParams(0, -2, 1));
    ops.addView(restore, new LinearLayout.LayoutParams(0, -2, 1));
    content.addView(ops);
    try { UiFx.attachAll(root); } catch (Throwable ignored) {}
  }

  private List<String> selected() {
    List<String> out = new ArrayList<>();
    for (CheckBox c : checks)
      if (c.isChecked() && c.getTag() != null) out.add(c.getTag().toString());
    return out;
  }

  private void clearSelected() {
    final List<String> pkgs = selected();
    if (pkgs.isEmpty()) {
      Toast.makeText(a, "先勾选应用", Toast.LENGTH_SHORT).show();
      return;
    }
    new AlertDialog.Builder(a)
        .setTitle("清空应用数据")
        .setMessage("只清空所选应用的内部数据，不会卸载应用，也不会删除处置历史。继续？")
        .setPositiveButton(
            "清空数据",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                doClearSelected(pkgs);
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void doClearSelected(final List<String> pkgs) {
    Bg.runOrNewThread(
        "clear-data",
        new Runnable() {
          public void run() {
            int ok = 0;
            for (String p : pkgs) {
              try {
                a.getPackageManager().getPackageInfo(p, 0);
              } catch (Throwable t) {
                continue;
              }
              String out =
                  Shell.run(
                      "am force-stop " + p
                          + " 2>/dev/null; pm clear " + Platform.userArg() + " " + p + " 2>/dev/null");
              if (out != null && out.contains("Success")) ok++;
            }
            final int n = ok;
            ui.post(
                new Runnable() {
                  public void run() {
                    Toast.makeText(
                            a, "已清理 " + n + " 个应用的数据（仅数据，不卸载）", Toast.LENGTH_LONG)
                        .show();
                    render();
                  }
                });
          }
        });
  }

  private void restoreSelected() {
    final List<String> pkgs = selected();
    if (pkgs.isEmpty()) {
      Toast.makeText(a, "先勾选应用", Toast.LENGTH_SHORT).show();
      return;
    }
    Bg.runOrNewThread(
        "restore-selected",
        new Runnable() {
          public void run() {
            if (!Shell.available()) {
              ui.post(
                  new Runnable() {
                    public void run() {
                      Toast.makeText(a, "恢复需要 Root/Shizuku", Toast.LENGTH_SHORT).show();
                    }
                  });
              return;
            }
            int ok = 0;
            int fail = 0;
            for (String p : pkgs) {
              boolean installed;
              try {
                a.getPackageManager().getPackageInfo(p, 0);
                installed = true;
              } catch (Throwable t) {
                installed = false;
              }
              if (!installed) {
                fail++;
                continue;
              }
              String msg = Recover.restore(a, p);
              if (isRestoreSuccess(msg)) {
                AppHistory.remove(a, p);
                SelfGuard.unmarkFrozen(a, p);
                ok++;
              } else {
                fail++;
              }
            }
            final int n = ok, f = fail;
            ui.post(
                new Runnable() {
                  public void run() {
                    Toast.makeText(
                            a,
                            "已恢复 " + n + " 个" + (f > 0 ? "，失败/未装 " + f + " 个（已保留记录）" : ""),
                            Toast.LENGTH_LONG)
                        .show();
                    render();
                  }
                });
          }
        });
  }

  private boolean isRestoreSuccess(String msg) {
    if (msg == null) return false;
    return !msg.contains("未安装")
        && !msg.contains("仍在")
        && !msg.contains("需要")
        && !msg.contains("异常")
        && !msg.contains("错误")
        && !msg.contains("锁定");
  }
}
