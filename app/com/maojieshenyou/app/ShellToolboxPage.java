package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Shell 工具箱：全部走 Shizuku/ADB shell/root 通道的命令级能力，不做内核与防格机。 */
public final class ShellToolboxPage {
  private static final String BG = "#111B24";
  private static final String CARD = "#1A2733";
  private static final String BORDER = "#32475A";
  private static final String TEXT = "#F1F6FC";
  private static final String MUTED = "#9FB3C8";
  private static final String ACCENT = "#FF7657";
  private static final String GREEN = "#3DDC97";
  private static final String RED = "#FF6B6B";

  private final Activity a;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final PackageManager pm;
  private List<AppEntry> apps;
  private String gamePkg;
  private boolean showingMenu = true;

  public ShellToolboxPage(Activity activity) {
    a = activity;
    pm = a.getPackageManager();
    gamePkg = a.getSharedPreferences("lk_prefs", 0).getString("shell_game_pkg", "com.tencent.tmgp.sgame");
  }

  private int dp(int n) { return (int) (n * a.getResources().getDisplayMetrics().density); }

  private TextView text(String s, float size, String color) {
    TextView t = new TextView(a);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(Color.parseColor(color));
    t.setLineSpacing(0, 1.15f);
    return t;
  }

  private GradientDrawable bg(String color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(Color.parseColor(color));
    d.setCornerRadius(dp(radius));
    return d;
  }

  private LinearLayout card() {
    LinearLayout v = new LinearLayout(a);
    v.setOrientation(LinearLayout.VERTICAL);
    v.setPadding(dp(14), dp(12), dp(14), dp(12));
    GradientDrawable g = bg(CARD, 4);
    g.setStroke(dp(1), Color.parseColor(BORDER));
    v.setBackground(g);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = dp(8);
    v.setLayoutParams(lp);
    return v;
  }

  private Button button(String label, String color, String fg) {
    Button b = new Button(a);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextSize(12.5f);
    b.setTypeface(null, 1);
    b.setTextColor(Color.parseColor(fg));
    b.setBackground(bg(color, 4));
    b.setMinHeight(dp(42));
    b.setPadding(dp(10), dp(8), dp(10), dp(8));
    b.setStateListAnimator(null);
    b.setElevation(0f);
    return b;
  }

  private LinearLayout actionRow(String title, String desc, String tag, final Runnable click) {
    LinearLayout row = card();
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout body = new LinearLayout(a);
    body.setOrientation(LinearLayout.VERTICAL);
    TextView t = text(title, 15, TEXT);
    t.setTypeface(null, 1);
    body.addView(t);
    TextView d = text(desc, 11, MUTED);
    d.setPadding(0, dp(3), 0, 0);
    body.addView(d);
    row.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
    if (tag != null && tag.length() > 0) {
      TextView tg = text(tag, 10, ACCENT);
      tg.setPadding(dp(62), 0, dp(4), 0);
      row.addView(tg);
    }
    row.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { click.run(); }
    });
    return row;
  }

  private LinearLayout newPage(String title, String sub, final boolean backToMenu) {
    showingMenu = false;
    ScrollView sv = new ScrollView(a);
    sv.setBackgroundColor(Color.parseColor(BG));
    LinearLayout root = new LinearLayout(a);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(14), dp(16), dp(14), dp(26));
    LinearLayout top = new LinearLayout(a);
    top.setGravity(Gravity.CENTER_VERTICAL);
    Button back = button("‹", "#1A2733", TEXT);
    back.setTextSize(24);
    back.setPadding(0, 0, 0, 0);
    back.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (backToMenu) showMenu();
        else a.finish();
      }
    });
    top.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
    LinearLayout tb = new LinearLayout(a);
    tb.setOrientation(LinearLayout.VERTICAL);
    tb.setPadding(dp(10), 0, 0, 0);
    TextView t = text(title, 22, TEXT);
    t.setTypeface(null, 1);
    tb.addView(t);
    TextView s = text(sub, 11, MUTED);
    s.setPadding(0, dp(3), 0, 0);
    tb.addView(s);
    top.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));
    root.addView(top);
    LinearLayout spacer = new LinearLayout(a);
    root.addView(spacer, new LinearLayout.LayoutParams(-1, dp(10)));
    sv.addView(root);
    a.setContentView(sv);
    return root;
  }

  private void toast(final String s) {
    try { Toast.makeText(a, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {}
  }

  private void exec(final String cmd, final String okMsg) {
    new Thread(new Runnable() {
      public void run() {
        String out = "";
        try { out = Shell.run(cmd); } catch (Throwable t) { out = String.valueOf(t); }
        final String fout = out == null ? "" : out.trim();
        ui.post(new Runnable() {
          public void run() {
            if (okMsg != null && okMsg.length() > 0) toast(okMsg);
            else if (fout.length() > 0) toast(fout.length() > 90 ? fout.substring(0, 90) : fout);
          }
        });
      }
    }, "shell-tool").start();
  }

  private void execShow(final String title, final String cmd) {
    new Thread(new Runnable() {
      public void run() {
        String tmp;
        try { tmp = Shell.run(cmd); } catch (Throwable t) { tmp = String.valueOf(t); }
        final String out = tmp;
        ui.post(new Runnable() {
          public void run() {
            showText(title, out == null || out.trim().length() == 0 ? "（无输出）" : out.trim());
          }
        });
      }
    }, "shell-show").start();
  }

  private void showText(String title, String body) {
    TextView tv = text(body, 12, TEXT);
    tv.setTextIsSelectable(true);
    tv.setPadding(dp(16), dp(10), dp(16), dp(8));
    ScrollView sv = new ScrollView(a);
    sv.addView(tv);
    new AlertDialog.Builder(a).setTitle(title).setView(sv).setPositiveButton("关闭", null).show();
  }

  public View build() {
    showingMenu = true;
    ensureApps(null);
    return menu();
  }

  private void showMenu() {
    showingMenu = true;
    a.setContentView(menu());
  }

  /** true=已处理（回到 Shell 工具箱菜单）；false=当前已在菜单，交由 Activity 结束。 */
  public boolean handleBack() {
    if (!showingMenu) {
      showMenu();
      return true;
    }
    return false;
  }

  private View menu() {
    ScrollView sv = new ScrollView(a);
    sv.setBackgroundColor(Color.parseColor(BG));
    LinearLayout root = new LinearLayout(a);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(14), dp(18), dp(14), dp(26));
    TextView title = text("Shell 工具箱", 24, TEXT);
    title.setTypeface(null, 1);
    root.addView(title);
    TextView sub = text("Shizuku / ADB shell 能力 · 应用管理 · 隐私 · 游戏 · 自动化\n不承诺内核防格机；Root 专属能力不在此页伪装", 11, MUTED);
    sub.setPadding(0, dp(5), 0, dp(12));
    root.addView(sub);
    root.addView(actionRow("应用管理台", "禁用/启用 · 强停 · 清数据 · 权限 · AppOps · 电池优化 · 卸载", "ACL", new Runnable() { public void run() { showApps(); } }));
    root.addView(actionRow("权限与隐私体检", "危险权限 · 无障碍 · 通知监听 · 设备管理员 · 悬浮窗", "AUDIT", new Runnable() { public void run() { showPrivacy(); } }));
    root.addView(actionRow("游戏 Shell 增压", "cmd game · 刷新率 · 亮度 · 清后台 · DND · 动画 · 无线", "GAME", new Runnable() { public void run() { showGame(); } }));
    root.addView(actionRow("设备体检", "电池 · 温度 · 存储 · 内存 · 网络 · 安全状态 · 导出报告", "DIAG", new Runnable() { public void run() { showDevice(); } }));
    root.addView(actionRow("自动化", "场景预设 · 每日定时任务 · 自动权限/应用管理", "AUTO", new Runnable() { public void run() { showAutomation(); } }));
    root.addView(actionRow("网络与 VPN 断网", "按应用断网 · Private DNS", "NET", new Runnable() { public void run() { showNetwork(); } }));
    root.addView(actionRow("APK 静态画像", "权限 · 导出组件 · 调试/备份标记 · 风险评分", "APK", new Runnable() { public void run() { showApk(); } }));
    root.addView(actionRow("应用/权限快照", "导出当前应用与权限快照 JSON", "SNAP", new Runnable() { public void run() { showSnapshot(); } }));
    root.addView(actionRow("脚本快捷", "保存并执行自定义 shell 命令", "SH", new Runnable() { public void run() { showScripts(); } }));
    Button exit = button("返回主界面", "#1A2733", MUTED);
    exit.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.finish(); } });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
    lp.topMargin = dp(10);
    root.addView(exit, lp);
    sv.addView(root);
    return sv;
  }

  // ===================== 应用列表 =====================
  private static final class AppEntry {
    String pkg;
    String label;
    boolean system;
    boolean enabled;
    boolean launchable;
  }

  private void ensureApps(final Runnable after) {
    if (apps != null) { if (after != null) after.run(); return; }
    new Thread(new Runnable() {
      public void run() {
        final List<AppEntry> list = new ArrayList<AppEntry>();
        Throwable firstErr = null;
        Map<String, AppEntry> map = new LinkedHashMap<String, AppEntry>();
        // 1) 启动器可见应用：标签最完整
        try {
          Intent launcher = new Intent(Intent.ACTION_MAIN);
          launcher.addCategory(Intent.CATEGORY_LAUNCHER);
          List<ResolveInfo> ris = pm.queryIntentActivities(launcher, 0);
          for (ResolveInfo ri : ris) {
            if (ri == null || ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.length() == 0 || map.containsKey(pkg)) continue;
            AppEntry e = new AppEntry();
            e.pkg = pkg;
            try { e.label = String.valueOf(ri.loadLabel(pm)); } catch (Throwable t) { e.label = pkg; }
            if (e.label == null || e.label.trim().length() == 0) e.label = pkg;
            e.system = ri.activityInfo.applicationInfo != null
                && (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            e.enabled = ri.activityInfo.applicationInfo == null || ri.activityInfo.applicationInfo.enabled;
            e.launchable = true;
            map.put(pkg, e);
          }
        } catch (Throwable t) { firstErr = t; }
        // 2) 旧应用缓存提供标签兜底
        try {
          for (LockKillerService.Entry en : LockKillerService.readEntryCache(a)) {
            if (en == null || en.pkg == null || en.pkg.length() == 0 || map.containsKey(en.pkg)) continue;
            AppEntry e = new AppEntry();
            e.pkg = en.pkg;
            e.label = en.label == null || en.label.trim().length() == 0 ? en.pkg : en.label;
            e.system = en.system;
            e.enabled = true;
            e.launchable = true;
            map.put(e.pkg, e);
          }
        } catch (Throwable ignored) {}
        // 3) shell 包列表：不依赖 PackageManager 的包可见性
        try {
          String userOut = Shell.run("pm list packages -3 2>/dev/null");
          String sysOut = Shell.run("pm list packages -s 2>/dev/null");
          addPkgs(map, userOut, false);
          addPkgs(map, sysOut, true);
        } catch (Throwable t) { firstErr = t; }
        // 4) 最后再用 PackageManager 合并（能拿到就合并；拿不到不影响）
        try {
          for (PackageInfo pi : pm.getInstalledPackages(0)) {
            if (pi == null || pi.packageName == null || pi.packageName.length() == 0) continue;
            AppEntry e = map.get(pi.packageName);
            if (e == null) {
              e = new AppEntry();
              e.pkg = pi.packageName;
              e.label = pi.packageName;
              e.system = false;
              e.enabled = true;
              map.put(e.pkg, e);
            }
            try {
              ApplicationInfo ai = pi.applicationInfo;
              if (ai != null) {
                if (e.label == null || e.label.equals(e.pkg)) {
                  try { e.label = String.valueOf(ai.loadLabel(pm)); } catch (Throwable ignored) {}
                }
                e.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                e.enabled = ai.enabled;
              }
              try { e.launchable = pm.getLaunchIntentForPackage(pi.packageName) != null; } catch (Throwable ignored) {}
            } catch (Throwable ignored) {}
          }
        } catch (Throwable t) { if (firstErr == null) firstErr = t; }
        list.addAll(map.values());
        Collections.sort(list, new Comparator<AppEntry>() {
          public int compare(AppEntry x, AppEntry y) {
            int c = x.label.compareToIgnoreCase(y.label);
            return c != 0 ? c : x.pkg.compareTo(y.pkg);
          }
        });
        final int count = list.size();
        final Throwable err = firstErr;
        try { LockKillerService.addLog("Shell工具箱应用列表: " + count + (err == null ? "" : " err=" + err)); } catch (Throwable ignored) {}
        try { android.util.Log.i("LKKiller", "ShellToolbox apps=" + count + " err=" + err); } catch (Throwable ignored) {}
        ui.post(new Runnable() {
          public void run() {
            apps = list;
            if (after != null) after.run();
            if (count == 0) {
              try { Toast.makeText(a, "应用列表为空：" + (err == null ? "无可读包" : String.valueOf(err)), Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {}
            }
          }
        });
      }
    }, "shell-apps").start();
  }

  private void addPkgs(Map<String, AppEntry> map, String out, boolean system) {
    if (out == null) return;
    for (String line : out.split("\n")) {
      line = line.trim();
      if (!line.startsWith("package:")) continue;
      String pkg = line.substring("package:".length()).trim();
      if (pkg.length() == 0) continue;
      AppEntry e = map.get(pkg);
      if (e == null) {
        e = new AppEntry();
        e.pkg = pkg;
        e.label = pkg;
        e.enabled = true;
        map.put(pkg, e);
      }
      if (system) e.system = true;
      if (e.label == null || e.label.equals(pkg)) {
        try {
          ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
          e.label = String.valueOf(ai.loadLabel(pm));
          e.enabled = ai.enabled;
          e.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable ignored) {}
      }
    }
  }

  private String appLabel(String pkg) {
    if (apps != null) for (AppEntry e : apps) if (pkg.equals(e.pkg)) return e.label;
    try { return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))); } catch (Throwable ignored) { return pkg; }
  }

  private List<AppEntry> userApps() {
    List<AppEntry> out = new ArrayList<AppEntry>();
    if (apps != null) for (AppEntry e : apps) if (!e.system) out.add(e);
    return out;
  }

  private boolean isSkipApp(String pkg) {
    return pkg == null || pkg.equals(a.getPackageName()) || pkg.equals("com.dsharnessmobile.shell")
        || pkg.equals("com.android.systemui");
  }

  private void reloadApps() {
    apps = null;
    ensureApps(null);
  }

  private void showApps() {
    final LinearLayout root = newPage("应用管理台", "用户级应用管理；命令走 Shizuku/root shell", true);
    final EditText search = new EditText(a);
    search.setHint("搜索应用名 / 包名");
    search.setTextColor(Color.parseColor(TEXT));
    search.setHintTextColor(Color.parseColor(MUTED));
    search.setBackground(bg("#0E1722", 4));
    search.setPadding(dp(10), dp(8), dp(10), dp(8));
    root.addView(search, new LinearLayout.LayoutParams(-1, dp(44)));
    final CheckBox sys = new CheckBox(a);
    sys.setText("显示系统应用");
    sys.setTextColor(Color.parseColor(MUTED));
    root.addView(sys);
    LinearLayout tools = new LinearLayout(a);
    tools.setOrientation(LinearLayout.HORIZONTAL);
    Button clearCache = button("清缓存（整机）", "#1A2733", TEXT);
    clearCache.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        new AlertDialog.Builder(a).setTitle("清理整机缓存？").setMessage("执行 pm trim-caches，仅清理系统允许的缓存，不删除应用数据。")
            .setPositiveButton("清理", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int w) { exec("pm trim-caches 999999999999", "已请求清理缓存"); }
            }).setNegativeButton("取消", null).show();
      }
    });
    Button refresh = button("刷新", ACCENT, "#111B24");
    refresh.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { reloadApps(); showApps(); }
    });
    tools.addView(clearCache, new LinearLayout.LayoutParams(0, dp(42), 1f));
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, dp(42), 1f);
    rlp.leftMargin = dp(8);
    tools.addView(refresh, rlp);
    root.addView(tools);
    final TextView info = text("正在读取应用列表…", 11, MUTED);
    info.setPadding(0, dp(6), 0, dp(6));
    root.addView(info);
    final ListView lv = new ListView(a);
    lv.setBackgroundColor(Color.parseColor(BG));
    lv.setDivider(null);
    lv.setDividerHeight(0);
    lv.setPadding(0, 0, 0, dp(10));
    final AppAdapter adapter = new AppAdapter();
    lv.setAdapter(adapter);
    root.addView(lv, new LinearLayout.LayoutParams(-1, dp(420)));
    final Runnable refreshList = new Runnable() {
      public void run() {
        adapter.setQuery(search.getText().toString(), sys.isChecked());
        info.setText("显示 " + adapter.getCount() + " 个应用 · 点应用进入管理");
      }
    };
    search.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int st, int c, int a2) {}
      public void onTextChanged(CharSequence s, int st, int b, int c) {}
      public void afterTextChanged(Editable s) { refreshList.run(); }
    });
    sys.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { refreshList.run(); } });
    lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
      public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
        AppEntry e = adapter.getItem(pos);
        if (e != null) showAppDetail(e);
      }
    });
    ensureApps(new Runnable() {
      public void run() {
        refreshList.run();
      }
    });
  }

  private final class AppAdapter extends BaseAdapter {
    private final List<AppEntry> items = new ArrayList<AppEntry>();
    private String q = "";
    private boolean showSystem = false;

    void setQuery(String query, boolean sys) {
      q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
      showSystem = sys;
      items.clear();
      if (apps != null) {
        for (AppEntry e : apps) {
          if (isSkipApp(e.pkg)) continue;
          if (!showSystem && e.system) continue;
          if (q.length() > 0 && !e.label.toLowerCase(Locale.ROOT).contains(q) && !e.pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
          items.add(e);
        }
      }
      notifyDataSetChanged();
    }

    public int getCount() { return items.size(); }
    public AppEntry getItem(int i) { return i >= 0 && i < items.size() ? items.get(i) : null; }
    public long getItemId(int i) { return i; }

    public View getView(int i, View v, ViewGroup parent) {
      LinearLayout row = new LinearLayout(a);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(dp(12), dp(10), dp(12), dp(10));
      GradientDrawable g = bg(CARD, 4);
      g.setStroke(dp(1), Color.parseColor(BORDER));
      row.setBackground(g);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.bottomMargin = dp(6);
      row.setLayoutParams(lp);
      AppEntry e = getItem(i);
      if (e == null) return row;
      ImageView icon = new ImageView(a);
      try { icon.setImageDrawable(pm.getApplicationIcon(e.pkg)); } catch (Throwable t) { icon.setImageResource(android.R.drawable.sym_def_app_icon); }
      row.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
      LinearLayout body = new LinearLayout(a);
      body.setOrientation(LinearLayout.VERTICAL);
      body.setPadding(dp(10), 0, 0, 0);
      TextView t = text(e.label, 14, TEXT);
      t.setTypeface(null, 1);
      body.addView(t);
      TextView p = text(e.pkg + (e.system ? "  · 系统" : "") + (e.enabled ? "" : "  · 已停用"), 10.5f, MUTED);
      p.setPadding(0, dp(2), 0, 0);
      body.addView(p);
      row.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
      return row;
    }
  }

  private void showAppDetail(final AppEntry e) {
    final LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(18), dp(8), dp(18), dp(8));
    box.addView(text(e.label, 18, TEXT));
    TextView pk = text(e.pkg + "\n" + (e.system ? "系统应用" : "用户应用") + (e.enabled ? " · 已启用" : " · 已停用"), 11, MUTED);
    pk.setPadding(0, dp(4), 0, dp(10));
    box.addView(pk);
    final AlertDialog dlg = new AlertDialog.Builder(a).setView(new ScrollView(a)).create();
    ScrollView sv = new ScrollView(a);
    sv.addView(box);

    box.addView(dialogButton("打开系统应用信息", new Runnable() {
      public void run() {
        dlg.dismiss();
        try {
          Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
          i.setData(Uri.parse("package:" + e.pkg));
          a.startActivity(i);
        } catch (Throwable t) { toast("无法打开系统应用信息"); }
      }
    }));
    box.addView(dialogButton(e.enabled ? "冻结应用（disable-user）" : "启用应用（enable）", new Runnable() {
      public void run() {
        dlg.dismiss();
        if (e.enabled) exec("pm disable-user " + Platform.userArg() + " " + e.pkg, "已冻结：" + e.label);
        else exec("pm enable " + e.pkg, "已启用：" + e.label);
        ui.postDelayed(new Runnable() { public void run() { reloadApps(); showApps(); } }, 900);
      }
    }));
    box.addView(dialogButton("强制停止", new Runnable() {
      public void run() { dlg.dismiss(); exec("am force-stop " + e.pkg, "已强制停止"); }
    }));
    box.addView(dialogButton("清数据（pm clear）", new Runnable() {
      public void run() {
        dlg.dismiss();
        new AlertDialog.Builder(a).setTitle("清数据？").setMessage("将清空 " + e.label + " 的全部私有数据，不可恢复。")
            .setPositiveButton("清空", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int w) { exec("pm clear " + e.pkg, "已清空数据"); }
            }).setNegativeButton("取消", null).show();
      }
    }));
    box.addView(dialogButton("权限管理", new Runnable() { public void run() { dlg.dismiss(); showPermissions(e); } }));
    box.addView(dialogButton("AppOps / 后台与悬浮窗", new Runnable() { public void run() { dlg.dismiss(); showAppOps(e); } }));
    box.addView(dialogButton("加入电池优化白名单", new Runnable() { public void run() { dlg.dismiss(); exec("cmd deviceidle whitelist +" + e.pkg, "已加入电池白名单"); } }));
    box.addView(dialogButton("移出电池优化白名单", new Runnable() { public void run() { dlg.dismiss(); exec("cmd deviceidle whitelist -" + e.pkg, "已移出电池白名单"); } }));
    box.addView(dialogButton("卸载（当前用户）", new Runnable() {
      public void run() {
        dlg.dismiss();
        new AlertDialog.Builder(a).setTitle("卸载当前用户应用？").setMessage("执行 pm uninstall " + Platform.userArg() + " " + e.pkg + "。\n系统应用可再用“恢复系统应用”。")
            .setPositiveButton("卸载", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int w) {
                exec("pm uninstall " + Platform.userArg() + " " + e.pkg, "已请求卸载当前用户");
                ui.postDelayed(new Runnable() { public void run() { reloadApps(); showApps(); } }, 1600);
              }
            }).setNegativeButton("取消", null).show();
      }
    }));
    if (e.system) {
      box.addView(dialogButton("恢复系统应用（install-existing）", new Runnable() {
        public void run() { dlg.dismiss(); exec("cmd package install-existing " + Platform.userArg() + " " + e.pkg, "已恢复系统应用"); }
      }));
    }
    box.addView(dialogButton("APK 静态画像", new Runnable() { public void run() { dlg.dismiss(); analyzeAndShow(e.pkg); } }));
    dlg.setView(sv);
    dlg.show();
  }

  private Button dialogButton(String label, final Runnable r) {
    Button b = button(label, "#223749", TEXT);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(42));
    lp.topMargin = dp(6);
    b.setLayoutParams(lp);
    b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
    return b;
  }

  // ===================== 权限 =====================
  private List<String> dangerousRequested(String pkg) {
    List<String> out = new ArrayList<String>();
    try {
      PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
      if (pi.requestedPermissions == null) return out;
      int[] flags = pi.requestedPermissionsFlags;
      for (int i = 0; i < pi.requestedPermissions.length; i++) {
        String p = pi.requestedPermissions[i];
        try {
          PermissionInfo info = pm.getPermissionInfo(p, 0);
          if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS) out.add(p);
        } catch (Throwable ignored) {}
      }
    } catch (Throwable ignored) {}
    return out;
  }

  private List<String> dangerousGranted(String pkg) {
    List<String> out = new ArrayList<String>();
    try {
      PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
      if (pi.requestedPermissions == null || pi.requestedPermissionsFlags == null) return out;
      for (int i = 0; i < pi.requestedPermissions.length; i++) {
        String p = pi.requestedPermissions[i];
        try {
          PermissionInfo info = pm.getPermissionInfo(p, 0);
          if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS) continue;
          if ((pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) out.add(p);
        } catch (Throwable ignored) {}
      }
    } catch (Throwable ignored) {}
    return out;
  }

  private void showPermissions(final AppEntry e) {
    try {
      final List<String> perms = dangerousRequested(e.pkg);
      if (perms.isEmpty()) { toast("该应用没有可管理的危险权限"); return; }
      PackageInfo pi = pm.getPackageInfo(e.pkg, PackageManager.GET_PERMISSIONS);
      final List<CheckBox> boxes = new ArrayList<CheckBox>();
      LinearLayout box = new LinearLayout(a);
      box.setOrientation(LinearLayout.VERTICAL);
      box.setPadding(dp(18), dp(8), dp(18), dp(8));
      for (int i = 0; i < perms.size(); i++) {
        String p = perms.get(i);
        CheckBox cb = new CheckBox(a);
        cb.setText(p.substring(p.lastIndexOf('.') + 1));
        cb.setTextColor(Color.parseColor(TEXT));
        cb.setTag(p);
        boolean granted = false;
        if (pi.requestedPermissionsFlags != null) for (int j = 0; j < pi.requestedPermissions.length; j++) if (p.equals(pi.requestedPermissions[j]) && (pi.requestedPermissionsFlags[j] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) granted = true;
        cb.setChecked(granted);
        boxes.add(cb);
        box.addView(cb);
      }
      ScrollView sv = new ScrollView(a);
      sv.addView(box);
      new AlertDialog.Builder(a).setTitle("危险权限 · " + e.label).setView(sv)
          .setPositiveButton("应用修改", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
              StringBuilder cmd = new StringBuilder();
              for (CheckBox cb : boxes) {
                String p = String.valueOf(cb.getTag());
                cmd.append(cb.isChecked() ? "pm grant " : "pm revoke ").append(e.pkg).append(' ').append(p).append(" 2>/dev/null; ");
              }
              exec(cmd.toString(), "权限修改已执行");
            }
          }).setNegativeButton("取消", null).show();
    } catch (Throwable t) { toast("读取权限失败: " + t); }
  }

  private void showAppOps(final AppEntry e) {
    new AlertDialog.Builder(a).setTitle("AppOps 快捷控制 · " + e.label).setItems(new String[] {
        "限制后台（RUN_IN_BACKGROUND ignore）", "允许后台", "禁止悬浮窗", "允许悬浮窗",
        "禁止通知", "允许通知", "限制定位", "允许定位", "重置该应用 AppOps"
      }, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int which) {
          String p = e.pkg;
          String cmd;
          if (which == 0) cmd = "appops set " + p + " RUN_IN_BACKGROUND ignore; appops set " + p + " RUN_ANY_IN_BACKGROUND ignore; am force-stop " + p;
          else if (which == 1) cmd = "appops set " + p + " RUN_IN_BACKGROUND allow; appops set " + p + " RUN_ANY_IN_BACKGROUND allow";
          else if (which == 2) cmd = "appops set " + p + " SYSTEM_ALERT_WINDOW ignore";
          else if (which == 3) cmd = "appops set " + p + " SYSTEM_ALERT_WINDOW allow";
          else if (which == 4) cmd = "appops set " + p + " POST_NOTIFICATION ignore";
          else if (which == 5) cmd = "appops set " + p + " POST_NOTIFICATION allow";
          else if (which == 6) cmd = "appops set " + p + " COARSE_LOCATION ignore; appops set " + p + " FINE_LOCATION ignore";
          else if (which == 7) cmd = "appops set " + p + " COARSE_LOCATION allow; appops set " + p + " FINE_LOCATION allow";
          else cmd = "appops reset " + p;
          exec(cmd, "AppOps 已执行");
        }
      }).show();
  }

  // ===================== 隐私体检 =====================
  private void showPrivacy() {
    final LinearLayout root = newPage("权限与隐私体检", "检查高风险权限、无障碍、通知监听、设备管理员、悬浮窗", true);
    final TextView tv = text("扫描中…", 12, TEXT);
    tv.setTextIsSelectable(true);
    tv.setPadding(dp(2), dp(4), dp(2), dp(8));
    root.addView(tv);
    final Button limitBg = button("限制风险应用后台（AppOps + 强停）", ACCENT, "#111B24");
    final Button revoke = button("撤销风险应用危险权限", "#C62828", "#FFFFFF");
    final Button refresh = button("重新扫描", "#1A2733", TEXT);
    root.addView(limitBg, new LinearLayout.LayoutParams(-1, dp(44)));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44)); lp.topMargin = dp(6);
    root.addView(revoke, lp);
    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-1, dp(44)); lp2.topMargin = dp(6);
    root.addView(refresh, lp2);
    root.addView(actionRow("无障碍服务设置", "打开系统无障碍页面", "↗", new Runnable() {
      public void run() { try { a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Throwable ignored) {} }
    }));
    root.addView(actionRow("通知使用权设置", "打开通知监听器页面", "↗", new Runnable() {
      public void run() { try { a.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (Throwable ignored) {} }
    }));
    root.addView(actionRow("设备管理员设置", "查看/取消设备管理员", "↗", new Runnable() {
      public void run() { try { a.startActivity(new Intent("android.settings.DEVICE_ADMIN_SETTINGS")); } catch (Throwable ignored) {} }
    }));
    final List<AppEntry> risky = new ArrayList<AppEntry>();
    ensureApps(new Runnable() {
      public void run() {
        new Thread(new Runnable() {
          public void run() {
            final StringBuilder sb = new StringBuilder();
            final Set<String> skip = new HashSet<String>();
            skip.add(a.getPackageName());
            skip.add("com.dsharnessmobile.shell");
            try {
              android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
              for (android.view.inputmethod.InputMethodInfo im : imm.getEnabledInputMethodList()) skip.add(im.getPackageName());
            } catch (Throwable ignored) {}
            risky.clear();
            List<AppEntry> ua = userApps();
            int riskyCount = 0;
            for (AppEntry e : ua) {
              if (skip.contains(e.pkg)) continue;
              List<String> g = dangerousGranted(e.pkg);
              if (!g.isEmpty()) {
                risky.add(e);
                riskyCount++;
                if (risky.size() <= 12) sb.append("• ").append(e.label).append(" (").append(e.pkg).append(") · ").append(g.size()).append(" 项\n");
              }
            }
            sb.insert(0, "已授权危险权限的用户应用：" + riskyCount + " 个\n");
            String a11y = "";
            String nl = "";
            String admins = "";
            String overlay = "";
            try { a11y = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null"); } catch (Throwable ignored) {}
            try { nl = Shell.run("settings get secure enabled_notification_listeners 2>/dev/null"); } catch (Throwable ignored) {}
            try { admins = Shell.run("dumpsys device_policy 2>/dev/null | grep -E 'Admin|ComponentInfo' | head -12"); } catch (Throwable ignored) {}
            try { overlay = Shell.run("cmd appops query-op SYSTEM_ALERT_WINDOW allow 2>/dev/null | head -20"); } catch (Throwable ignored) {}
            sb.append("\n无障碍服务：\n").append(trimOr(a11y, "（无）")).append("\n");
            sb.append("\n通知监听：\n").append(trimOr(nl, "（无）")).append("\n");
            sb.append("\n设备管理员：\n").append(trimOr(admins, "（无）")).append("\n");
            sb.append("\n悬浮窗允许：\n").append(trimOr(overlay, "（无）")).append("\n");
            final String report = sb.toString();
            ui.post(new Runnable() { public void run() { tv.setText(report); } });
          }
        }, "privacy-scan").start();
      }
    });
    limitBg.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        new AlertDialog.Builder(a).setTitle("限制风险应用后台？").setMessage("将对 " + risky.size() + " 个已授权危险权限的用户应用限制后台并强停；可能影响消息接收。")
            .setPositiveButton("执行", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int w) {
                StringBuilder cmd = new StringBuilder();
                for (AppEntry e : risky) {
                  cmd.append("appops set ").append(e.pkg).append(" RUN_IN_BACKGROUND ignore 2>/dev/null; appops set ").append(e.pkg).append(" RUN_ANY_IN_BACKGROUND ignore 2>/dev/null; am force-stop ").append(e.pkg).append(" 2>/dev/null; ");
                }
                exec(cmd.toString(), "已限制 " + risky.size() + " 个应用后台");
              }
            }).setNegativeButton("取消", null).show();
      }
    });
    revoke.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        new AlertDialog.Builder(a).setTitle("撤销危险权限？").setMessage("将撤销 " + risky.size() + " 个风险应用的已授权危险权限；可能影响应用功能。")
            .setPositiveButton("执行", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int w) {
                StringBuilder cmd = new StringBuilder();
                for (AppEntry e : risky) {
                  for (String p : dangerousGranted(e.pkg)) cmd.append("pm revoke ").append(e.pkg).append(' ').append(p).append(" 2>/dev/null; ");
                }
                exec(cmd.toString(), "已撤销风险应用危险权限");
              }
            }).setNegativeButton("取消", null).show();
      }
    });
    refresh.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showPrivacy(); } });
  }

  private String trimOr(String s, String def) {
    if (s == null || s.trim().length() == 0) return def;
    s = s.trim();
    return s.length() > 900 ? s.substring(0, 900) + "…" : s;
  }

  // ===================== 游戏 =====================
  private void pickApp(final String title, final boolean allowSystem, final AppPick cb) {
    ensureApps(new Runnable() {
      public void run() {
        final List<AppEntry> list = new ArrayList<AppEntry>();
        for (AppEntry e : apps) {
          if (isSkipApp(e.pkg)) continue;
          if (!allowSystem && e.system) continue;
          if (!allowSystem && !e.launchable) continue;
          list.add(e);
        }
        if (list.isEmpty()) {
          // 没有启动器标记时回退到用户应用，避免空选择器
          for (AppEntry e : apps) {
            if (isSkipApp(e.pkg) || (!allowSystem && e.system)) continue;
            list.add(e);
          }
        }
        if (list.isEmpty()) { toast("没有可选应用"); return; }
        AppPickerAdapter ad = new AppPickerAdapter(list);
        new AlertDialog.Builder(a).setTitle(title).setAdapter(ad, new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { cb.onPick(list.get(w)); }
        }).setNegativeButton("取消", null).show();
      }
    });
  }

  private final class AppPickerAdapter extends BaseAdapter {
    private final List<AppEntry> data;
    AppPickerAdapter(List<AppEntry> list) { data = list; }
    public int getCount() { return data.size(); }
    public AppEntry getItem(int i) { return data.get(i); }
    public long getItemId(int i) { return i; }
    public View getView(int i, View convertView, ViewGroup parent) {
      LinearLayout row = new LinearLayout(a);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(dp(18), dp(10), dp(18), dp(10));
      row.setBackgroundColor(Color.WHITE);
      AppEntry e = getItem(i);
      ImageView icon = new ImageView(a);
      try { icon.setImageDrawable(pm.getApplicationIcon(e.pkg)); } catch (Throwable t) { icon.setImageResource(android.R.drawable.sym_def_app_icon); }
      row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
      LinearLayout body = new LinearLayout(a);
      body.setOrientation(LinearLayout.VERTICAL);
      body.setPadding(dp(12), 0, 0, 0);
      TextView name = text(e.label, 15, "#0F172A");
      name.setTypeface(null, 1);
      body.addView(name);
      row.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
      return row;
    }
  }

  private interface AppPick { void onPick(AppEntry e); }

  private String targetPkg() {
    if (gamePkg == null || gamePkg.trim().length() == 0) return "";
    return gamePkg.trim();
  }

  private void showGame() {
    final LinearLayout root = newPage("游戏 Shell 增压", "依赖系统 cmd game / display / notification；不改 CPU/GPU 频率", true);
    final EditText pkg = new EditText(a);
    pkg.setText(targetPkg());
    pkg.setHint("游戏包名，例如 com.tencent.tmgp.sgame");
    pkg.setTextColor(Color.parseColor(TEXT));
    pkg.setHintTextColor(Color.parseColor(MUTED));
    pkg.setBackground(bg("#0E1722", 4));
    pkg.setPadding(dp(10), dp(8), dp(10), dp(8));
    root.addView(pkg, new LinearLayout.LayoutParams(-1, dp(44)));
    LinearLayout tr = new LinearLayout(a);
    tr.setOrientation(LinearLayout.HORIZONTAL);
    Button choose = button("选择游戏", ACCENT, "#111B24");
    choose.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        pickApp("选择目标游戏", false, new AppPick() {
          public void onPick(AppEntry e) {
            gamePkg = e.pkg;
            a.getSharedPreferences("lk_prefs", 0).edit().putString("shell_game_pkg", gamePkg).apply();
            pkg.setText(gamePkg);
            toast("目标：" + e.label);
          }
        });
      }
    });
    Button save = button("保存包名", "#1A2733", TEXT);
    save.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        gamePkg = pkg.getText().toString().trim();
        a.getSharedPreferences("lk_prefs", 0).edit().putString("shell_game_pkg", gamePkg).apply();
        toast("已保存目标包名");
      }
    });
    tr.addView(choose, new LinearLayout.LayoutParams(0, dp(42), 1f));
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(42), 1f); slp.leftMargin = dp(8);
    tr.addView(save, slp);
    root.addView(tr);
    root.addView(gameRow("游戏模式：performance", "cmd game mode performance <目标>", "game:performance"));
    root.addView(gameRow("游戏模式：standard", "恢复标准模式", "game:standard"));
    root.addView(gameRow("刷新率 60Hz", "cmd display set-user-preferred-display-mode", "display:60"));
    root.addView(gameRow("刷新率 120Hz", "若机型支持", "display:120"));
    root.addView(gameRow("恢复自动刷新率", "清除用户偏好显示模式", "display:auto"));
    root.addView(gameRow("亮度 70%", "cmd display set-brightness", "bright:0.7"));
    root.addView(gameRow("亮度 100%", "cmd display set-brightness", "bright:1.0"));
    root.addView(gameRow("清理后台", "am kill-all（会清理后台进程）", "am kill-all"));
    root.addView(gameRow("清理整机缓存", "pm trim-caches", "pm trim-caches 999999999999"));
    root.addView(gameRow("DND 开启", "cmd notification set_dnd on", "cmd notification set_dnd on"));
    root.addView(gameRow("DND 关闭", "cmd notification set_dnd off", "cmd notification set_dnd off"));
    root.addView(gameRow("关闭动画", "窗口/过渡/Animator 缩放置 0", "anim:0"));
    root.addView(gameRow("恢复动画", "三项动画缩放恢复 1", "anim:1"));
    root.addView(gameRow("关闭 Wi-Fi", "cmd wifi set-wifi-enabled disabled", "cmd wifi set-wifi-enabled disabled"));
    root.addView(gameRow("开启 Wi-Fi", "cmd wifi set-wifi-enabled enabled", "cmd wifi set-wifi-enabled enabled"));
    root.addView(gameRow("关闭蓝牙", "cmd bluetooth_manager disable", "cmd bluetooth_manager disable"));
    root.addView(gameRow("开启蓝牙", "cmd bluetooth_manager enable", "cmd bluetooth_manager enable"));
    root.addView(actionRow("一键恢复游戏默认", "动画=1 · DND关 · 游戏standard · 刷新率自动 · 亮度重置", "RESET", new Runnable() {
      public void run() {
        String cmd = "settings put global window_animation_scale 1; settings put global transition_animation_scale 1; settings put global animator_duration_scale 1; cmd notification set_dnd off; cmd display clear-user-preferred-display-mode; cmd display reset-brightness-configuration; " + (targetPkg().length() > 0 ? "cmd game mode standard " + targetPkg() : "true");
        exec(cmd, "已恢复游戏默认");
      }
    }));
  }

  private LinearLayout gameRow(String title, String desc, final String action) {
    LinearLayout row = card();
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout body = new LinearLayout(a);
    body.setOrientation(LinearLayout.VERTICAL);
    TextView t = text(title, 13.5f, TEXT);
    body.addView(t);
    TextView d = text(desc, 10.5f, MUTED);
    body.addView(d);
    row.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
    Button go = button("执行", "#223749", TEXT);
    go.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (action.startsWith("game:")) {
          if (targetPkg().length() == 0) { toast("先选择或填写游戏包名"); return; }
          exec("cmd game mode " + action.substring(5) + " " + targetPkg(), "游戏模式命令已执行");
        } else if (action.startsWith("display:")) {
          String hz = action.substring(8);
          if ("auto".equals(hz)) { exec("cmd display clear-user-preferred-display-mode", "已恢复自动刷新率"); return; }
          DisplayMetrics dm = new DisplayMetrics();
          a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
          exec("cmd display set-user-preferred-display-mode " + dm.widthPixels + " " + dm.heightPixels + " " + hz, "已请求 " + hz + "Hz");
        } else if (action.startsWith("bright:")) {
          exec("cmd display set-brightness " + action.substring(7), "亮度已调整");
        } else if (action.startsWith("anim:")) {
          String av = action.substring(5);
          exec("settings put global window_animation_scale " + av + "; settings put global transition_animation_scale " + av + "; settings put global animator_duration_scale " + av, "动画缩放=" + av);
        } else if (action.startsWith("cmd game ")) {
          if (targetPkg().length() == 0) { toast("先选择或填写游戏包名"); return; }
          exec(action, "游戏模式命令已执行");
        } else if (action.startsWith("am kill-all")) {
          new AlertDialog.Builder(a).setTitle("清理后台？").setMessage("执行 am kill-all，会终止所有后台进程（当前 App 可能短暂重启）。")
              .setPositiveButton("清理", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { exec("am kill-all", "已清理后台"); }
              }).setNegativeButton("取消", null).show();
        } else {
          exec(action, "命令已执行");
        }
      }
    });
    row.addView(go, new LinearLayout.LayoutParams(dp(64), dp(38)));
    return row;
  }

  // ===================== 设备体检 =====================
  private void showDevice() {
    final LinearLayout root = newPage("设备体检", "电池 / 温度 / 存储 / 内存 / 网络 / 安全状态", true);
    final TextView report = text("读取中…", 11.5f, TEXT);
    report.setTextIsSelectable(true);
    report.setPadding(dp(2), dp(4), dp(2), dp(10));
    root.addView(report);
    Button export = button("导出体检报告", ACCENT, "#111B24");
    root.addView(export, new LinearLayout.LayoutParams(-1, dp(44)));
    new Thread(new Runnable() {
      public void run() {
        final StringBuilder sb = new StringBuilder();
        try {
          sb.append("神游 Shell 工具箱 · 设备体检\n");
          sb.append("时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date())).append("\n");
          sb.append("App：").append(getVersion()).append("  Root=").append(Cap.hasRoot()).append("  Shizuku=").append(Shell.shizukuReady()).append("\n\n");
          String cmd = "echo '== 设备'; getprop ro.product.model; getprop ro.build.version.release; getprop ro.build.display.id; getprop ro.build.version.security_patch; echo '== 安全'; getenforce; getprop ro.boot.verifiedbootstate; getprop ro.boot.flash.locked; echo '== 电池'; dumpsys battery 2>/dev/null | grep -E 'level:|status:|health:|temperature:|voltage:'; echo '== 热'; dumpsys thermalservice 2>/dev/null | grep -E 'Thermal Status|mStatus|Current temperatures' | head -6; echo '== 存储'; df -h /data /storage/emulated 2>/dev/null; echo '== 内存'; head -4 /proc/meminfo; echo '== 应用'; echo total=$(pm list packages 2>/dev/null | wc -l); echo user=$(pm list packages -3 2>/dev/null | wc -l); echo '== 网络'; dumpsys connectivity 2>/dev/null | grep -m4 -E 'Active default network|NetworkAgentInfo|VALIDATED'";
          String out = Shell.run(cmd);
          sb.append(out == null ? "" : out.trim());
        } catch (Throwable t) {
          sb.append("\n读取失败：").append(t);
        }
        ui.post(new Runnable() {
          public void run() { report.setText(sb.toString()); }
        });
      }
    }, "device-check").start();
    export.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        String body = report.getText().toString();
        if (body.trim().length() == 0 || "读取中…".equals(body)) { toast("报告还在读取"); return; }
        String path = writeReport("device", body);
        if (path != null) showText("报告已导出", "路径：\n" + path + "\n\n" + body);
        else toast("导出失败");
      }
    });
  }

  private String getVersion() {
    try { return pm.getPackageInfo(a.getPackageName(), 0).versionName; } catch (Throwable ignored) { return "?"; }
  }

  private String writeReport(String prefix, String body) {
    String name = "maopai_" + prefix + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".txt";
    return saveDownload(name, "text/plain", body.getBytes(java.nio.charset.Charset.forName("UTF-8")));
  }

  /** 优先写入系统 Download，便于文件管理器直接看到；失败回退到 App 外部文件目录。 */
  private String saveDownload(String name, String mime, byte[] data) {
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        Uri uri = a.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri != null) {
          OutputStream os = a.getContentResolver().openOutputStream(uri);
          if (os != null) {
            os.write(data);
            os.close();
            return "/sdcard/Download/" + name;
          }
        }
      }
    } catch (Throwable ignored) {}
    try {
      File dir = a.getExternalFilesDir("reports");
      if (dir == null) dir = new File(a.getFilesDir(), "reports");
      if (!dir.exists()) dir.mkdirs();
      File f = new File(dir, name);
      FileOutputStream out = new FileOutputStream(f);
      out.write(data);
      out.close();
      return f.getAbsolutePath();
    } catch (Throwable ignored) { return null; }
  }

  // ===================== 自动化 =====================
  private String presetGame() {
    return "cmd game mode performance " + targetPkg() + "; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; cmd notification set_dnd on";
  }
  private String presetNight() {
    return "cmd notification set_dnd on; cmd display set-brightness 0.3";
  }
  private String presetClean() {
    return "am kill-all; pm trim-caches 999999999999";
  }
  private String presetPrivacy() {
    return "for p in $(pm list packages -3 2>/dev/null | cut -d: -f2); do case \"$p\" in com.maojieshenyou.app|com.dsharnessmobile.shell) continue;; esac; appops set $p RUN_IN_BACKGROUND ignore 2>/dev/null; appops set $p RUN_ANY_IN_BACKGROUND ignore 2>/dev/null; done";
  }

  private String presetRestore() {
    return "settings put global window_animation_scale 1; settings put global transition_animation_scale 1; settings put global animator_duration_scale 1; cmd notification set_dnd off; cmd display clear-user-preferred-display-mode; cmd display reset-brightness-configuration; " + (targetPkg().length() > 0 ? "cmd game mode standard " + targetPkg() : "true");
  }

  private void showAutomation() {
    final LinearLayout root = newPage("自动化", "场景预设 + 每日定时任务（应用进程/闹钟触发）", true);
    root.addView(actionRow("游戏场景", "performance · 关动画 · DND开", "RUN", new Runnable() { public void run() { exec(presetGame(), "游戏场景已执行"); } }));
    root.addView(actionRow("夜间场景", "DND开 · 亮度30%", "RUN", new Runnable() { public void run() { exec(presetNight(), "夜间场景已执行"); } }));
    root.addView(actionRow("清理场景", "清理后台 + 整机缓存", "RUN", new Runnable() { public void run() { exec(presetClean(), "清理场景已执行"); } }));
    root.addView(actionRow("后台收敛场景", "限制所有用户应用的后台运行（不强制停止）", "RUN", new Runnable() { public void run() { exec(presetPrivacy(), "已限制用户应用后台"); } }));
    root.addView(actionRow("恢复默认", "动画/刷新率/亮度/DND/游戏模式恢复", "RUN", new Runnable() { public void run() { exec(presetRestore(), "已恢复默认"); } }));
    Button add = button("＋ 新增每日定时任务", ACCENT, "#111B24");
    add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { addTaskDialog(); } });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
    lp.topMargin = dp(4);
    root.addView(add, lp);
    final List<ShellAutomation.Task> tasks = ShellAutomation.list(a);
    TextView sec = text("已保存的定时任务（" + tasks.size() + "）", 12, MUTED);
    sec.setPadding(dp(2), dp(10), 0, dp(4));
    root.addView(sec);
    if (tasks.isEmpty()) {
      TextView empty = text("暂无定时任务。可新增每日执行；需保持系统闹钟/应用未被强停。", 11, MUTED);
      root.addView(empty);
    }
    for (final ShellAutomation.Task t : tasks) {
      LinearLayout row = card();
      row.setOrientation(LinearLayout.VERTICAL);
      LinearLayout top = new LinearLayout(a);
      top.setGravity(Gravity.CENTER_VERTICAL);
      TextView title = text(String.format(Locale.CHINA, "%02d:%02d  %s", t.hour, t.minute, t.name), 14, TEXT);
      top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
      Switch sw = new Switch(a);
      sw.setChecked(t.enabled);
      sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
        public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
          ShellAutomation.setEnabled(a, t.id, on);
          toast(on ? "已启用" : "已停用");
        }
      });
      top.addView(sw);
      row.addView(top);
      TextView cmd = text(t.cmd, 10.5f, MUTED);
      cmd.setPadding(0, dp(4), 0, dp(4));
      row.addView(cmd);
      LinearLayout btns = new LinearLayout(a);
      Button run = button("立即执行", "#223749", TEXT);
      run.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { exec(t.cmd, "已执行：" + t.name); } });
      Button del = button("删除", "#3A2026", "#FFB4B4");
      del.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          ShellAutomation.remove(a, t.id);
          showAutomation();
        }
      });
      btns.addView(run, new LinearLayout.LayoutParams(0, dp(38), 1f));
      LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(38), 1f); dlp.leftMargin = dp(8);
      btns.addView(del, dlp);
      row.addView(btns);
      root.addView(row);
    }
  }

  private void addTaskDialog() {
    final LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(18), dp(8), dp(18), dp(8));
    final EditText name = new EditText(a);
    name.setHint("任务名称");
    final EditText hour = new EditText(a);
    hour.setHint("时 0-23");
    hour.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    final EditText minute = new EditText(a);
    minute.setHint("分 0-59");
    minute.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    final EditText cmd = new EditText(a);
    cmd.setHint("shell 命令");
    cmd.setText(presetGame());
    cmd.setMinLines(3);
    for (EditText e : new EditText[] { name, hour, minute, cmd }) {
      e.setTextColor(Color.parseColor(TEXT));
      e.setHintTextColor(Color.parseColor(MUTED));
      e.setBackground(bg("#0E1722", 4));
      e.setPadding(dp(8), dp(6), dp(8), dp(6));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.bottomMargin = dp(6);
      box.addView(e, lp);
    }
    TextView hint = text("快捷命令：游戏/夜间/清理/恢复可直接复制下方示例，或输入自定义命令。", 10.5f, MUTED);
    box.addView(hint);
    final AlertDialog dlg = new AlertDialog.Builder(a).setTitle("新增每日定时任务").setView(box)
        .setPositiveButton("保存", null).setNegativeButton("取消", null).create();
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        String n = name.getText().toString().trim();
        int h = parseInt(hour.getText().toString(), -1);
        int m = parseInt(minute.getText().toString(), -1);
        String c = cmd.getText().toString().trim();
        if (n.length() == 0 || h < 0 || h > 23 || m < 0 || m > 59 || c.length() == 0) {
          toast("请填写名称、正确时间与命令");
          return;
        }
        ShellAutomation.add(a, n, h, m, c);
        dlg.dismiss();
        showAutomation();
      }
    });
  }

  private int parseInt(String s, int def) {
    try { return Integer.parseInt(s.trim()); } catch (Throwable ignored) { return def; }
  }

  // ===================== 网络 =====================
  private void showNetwork() {
    final LinearLayout root = newPage("网络与 VPN 断网", "按应用断网使用 VpnService 丢弃选中应用流量；Private DNS 走系统设置", true);
    TextView dnsTitle = text("Private DNS", 14, TEXT);
    dnsTitle.setTypeface(null, 1);
    dnsTitle.setPadding(0, dp(2), 0, dp(4));
    root.addView(dnsTitle);
    final TextView dnsState = text("Private DNS 读取中…", 11.5f, MUTED);
    root.addView(dnsState);
    refreshDns(dnsState);
    final EditText host = new EditText(a);
    host.setHint("指定 DoT 主机名，例如 dns.alidns.com");
    host.setTextColor(Color.parseColor(TEXT));
    host.setHintTextColor(Color.parseColor(MUTED));
    host.setBackground(bg("#0E1722", 4));
    host.setPadding(dp(8), dp(6), dp(8), dp(6));
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, dp(42)); hlp.topMargin = dp(6);
    root.addView(host, hlp);
    LinearLayout dnsRow = new LinearLayout(a);
    dnsRow.setOrientation(LinearLayout.HORIZONTAL);
    Button off = button("关闭", "#1A2733", TEXT);
    off.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { exec("settings put global private_dns_mode off", "Private DNS：关闭"); ui.postDelayed(new Runnable() { public void run() { refreshDns(dnsState); } }, 500); }
    });
    Button auto = button("自动", "#1A2733", TEXT);
    auto.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { exec("settings put global private_dns_mode opportunistic", "Private DNS：自动"); ui.postDelayed(new Runnable() { public void run() { refreshDns(dnsState); } }, 500); }
    });
    Button apply = button("指定", ACCENT, "#111B24");
    apply.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        String h = host.getText().toString().trim();
        if (h.length() == 0) { toast("填写 DoT 主机名"); return; }
        exec("settings put global private_dns_mode hostname; settings put global private_dns_specifier " + h, "Private DNS：指定 " + h);
        ui.postDelayed(new Runnable() { public void run() { refreshDns(dnsState); } }, 500);
      }
    });
    dnsRow.addView(off, new LinearLayout.LayoutParams(0, dp(40), 1f));
    LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(0, dp(40), 1f); al.leftMargin = dp(6);
    dnsRow.addView(auto, al);
    LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(0, dp(40), 1f); pl.leftMargin = dp(6);
    dnsRow.addView(apply, pl);
    root.addView(dnsRow);
    TextView fwTitle = text("按应用断网（VPN 防火墙）", 14, TEXT);
    fwTitle.setTypeface(null, 1);
    fwTitle.setPadding(0, dp(16), 0, dp(4));
    root.addView(fwTitle);
    final TextView fwState = text(firewallText(), 11.5f, MUTED);
    root.addView(fwState);
    final TextView fwHint = text("选择用户应用后开启；仅选中应用流量进入 VPN 并被丢弃，其他应用不受影响。\n不会拦截系统级/内核级流量，且与广告拦截 VPN 互斥；当前 App 和宿主强制排除。", 10.5f, MUTED);
    fwHint.setPadding(0, dp(4), 0, dp(8));
    root.addView(fwHint);
    final ArrayList<String> selected = new ArrayList<String>();
    Button pick = button("选择要断网的应用", "#223749", TEXT);
    pick.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        ensureApps(new Runnable() {
          public void run() {
            final List<AppEntry> list = new ArrayList<AppEntry>();
            for (AppEntry e : apps) {
              if (e.system || isSkipApp(e.pkg)) continue;
              list.add(e);
            }
            String[] labels = new String[list.size()];
            final boolean[] checked = new boolean[list.size()];
            for (int i = 0; i < list.size(); i++) {
              labels[i] = list.get(i).label;
              checked[i] = selected.contains(list.get(i).pkg);
            }
            new AlertDialog.Builder(a).setTitle("选择要断网的应用").setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
              public void onClick(DialogInterface d, int w, boolean isChecked) { checked[w] = isChecked; }
            }).setPositiveButton("确定", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int w) {
                selected.clear();
                for (int i = 0; i < checked.length; i++) if (checked[i]) selected.add(list.get(i).pkg);
                fwHint.setText("已选 " + selected.size() + " 个应用；点下方开启。");
              }
            }).setNegativeButton("取消", null).show();
          }
        });
      }
    });
    root.addView(pick, new LinearLayout.LayoutParams(-1, dp(42)));
    LinearLayout fwBtns = new LinearLayout(a);
    fwBtns.setOrientation(LinearLayout.HORIZONTAL);
    Button start = button("开启按应用断网", ACCENT, "#111B24");
    start.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        ArrayList<String> use = selected.isEmpty() ? FirewallManager.selected(a) : selected;
        if (use.isEmpty()) { toast("先选择应用"); return; }
        FirewallManager.requestStart(a, use);
        ui.postDelayed(new Runnable() { public void run() { fwState.setText(firewallText()); } }, 1800);
      }
    });
    Button stop = button("关闭断网", "#1A2733", TEXT);
    stop.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        FirewallManager.stop(a);
        selected.clear();
        ui.postDelayed(new Runnable() { public void run() { fwState.setText(firewallText()); } }, 1000);
      }
    });
    fwBtns.addView(start, new LinearLayout.LayoutParams(0, dp(42), 1f));
    LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, dp(42), 1f); flp.leftMargin = dp(8);
    fwBtns.addView(stop, flp);
    root.addView(fwBtns);
  }

  private void refreshDns(final TextView v) {
    new Thread(new Runnable() {
      public void run() {
        String mode = "";
        String spec = "";
        try { mode = Shell.run("settings get global private_dns_mode 2>/dev/null"); } catch (Throwable ignored) {}
        try { spec = Shell.run("settings get global private_dns_specifier 2>/dev/null"); } catch (Throwable ignored) {}
        final String text = "当前：mode=" + (mode == null ? "" : mode.trim()) + " · specifier=" + (spec == null ? "" : spec.trim());
        ui.post(new Runnable() { public void run() { v.setText(text); } });
      }
    }, "dns-read").start();
  }

  private String readDns() {
    try {
      String mode = Shell.run("settings get global private_dns_mode 2>/dev/null");
      String spec = Shell.run("settings get global private_dns_specifier 2>/dev/null");
      return "当前：mode=" + (mode == null ? "" : mode.trim()) + " · specifier=" + (spec == null ? "" : spec.trim());
    } catch (Throwable ignored) { return "当前：读取失败"; }
  }

  private String firewallText() {
    if (!FirewallManager.isOn(a)) return "状态：未开启";
    ArrayList<String> p = FirewallManager.selected(a);
    return "状态：开启 · 断网 " + p.size() + " 个应用\n" + p;
  }

  // ===================== APK =====================
  private void showApk() {
    final LinearLayout root = newPage("APK 静态画像", "读取已安装应用的权限、导出组件与风险标记；不执行应用代码", true);
    Button pick = button("选择应用并分析", ACCENT, "#111B24");
    pick.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        pickApp("选择要分析的应用", false, new AppPick() {
          public void onPick(AppEntry e) { analyzeAndShow(e.pkg); }
        });
      }
    });
    root.addView(pick, new LinearLayout.LayoutParams(-1, dp(44)));
    TextView note = text("提示：静态画像只作为风险参考，不能代替动态行为分析；APK 文件本体不在此页解包。", 10.5f, MUTED);
    note.setPadding(dp(2), dp(8), 0, 0);
    root.addView(note);
  }

  private void analyzeAndShow(final String pkg) {
    new Thread(new Runnable() {
      public void run() {
        final String report = analyzeApp(pkg);
        ui.post(new Runnable() { public void run() { showText("APK 静态画像 · " + appLabel(pkg), report); } });
      }
    }, "apk-audit").start();
  }

  private String analyzeApp(String pkg) {
    StringBuilder sb = new StringBuilder();
    try {
      int flags = PackageManager.GET_PERMISSIONS | PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
          | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS | PackageManager.GET_SIGNATURES;
      PackageInfo pi = pm.getPackageInfo(pkg, flags);
      ApplicationInfo ai = pi.applicationInfo;
      sb.append("包名：").append(pkg).append("\n");
      sb.append("名称：").append(appLabel(pkg)).append("\n");
      sb.append("版本：").append(pi.versionName).append(" (").append(pi.versionCode).append(")\n");
      sb.append("targetSdk=").append(pi.applicationInfo.targetSdkVersion).append(" / minSdk=").append(pi.applicationInfo.minSdkVersion).append("\n");
      sb.append("系统应用：").append((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? "是" : "否").append("\n");
      sb.append("debuggable：").append((ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 ? "是" : "否").append("\n");
      sb.append("testOnly：").append((ai.flags & ApplicationInfo.FLAG_TEST_ONLY) != 0 ? "是" : "否").append("\n");
      sb.append("allowBackup：").append((ai.flags & ApplicationInfo.FLAG_ALLOW_BACKUP) != 0 ? "是" : "否").append("\n");
      int exported = 0;
      if (pi.activities != null) for (ActivityInfo x : pi.activities) if (x.exported) exported++;
      if (pi.services != null) for (ServiceInfo x : pi.services) if (x.exported) exported++;
      if (pi.receivers != null) for (ActivityInfo x : pi.receivers) if (x.exported) exported++;
      if (pi.providers != null) for (ProviderInfo x : pi.providers) if (x.exported) exported++;
      sb.append("导出组件：").append(exported).append("\n");
      List<String> danger = dangerousGranted(pkg);
      List<String> requested = dangerousRequested(pkg);
      sb.append("危险权限：已授权 ").append(danger.size()).append(" / 声明 ").append(requested.size()).append("\n");
      if (!requested.isEmpty()) {
        sb.append("  声明：").append(requested).append("\n");
      }
      String sig = "";
      if (pi.signatures != null && pi.signatures.length > 0) {
        try {
          MessageDigest md = MessageDigest.getInstance("SHA-256");
          byte[] d = md.digest(pi.signatures[0].toByteArray());
          StringBuilder hx = new StringBuilder();
          for (int i = 0; i < Math.min(d.length, 16); i++) hx.append(String.format("%02x", d[i]));
          sig = hx.toString();
        } catch (Throwable ignored) {}
      }
      if (sig.length() > 0) sb.append("签名 SHA-256 前 16 字节：").append(sig).append("\n");
      int score = 0;
      score += Math.min(40, danger.size() * 3);
      score += Math.min(20, exported);
      if ((ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) score += 15;
      if ((ai.flags & ApplicationInfo.FLAG_ALLOW_BACKUP) != 0) score += 5;
      if ((ai.flags & ApplicationInfo.FLAG_TEST_ONLY) != 0) score += 10;
      sb.append("\n风险评分（启发式，仅供参考）：").append(score).append("/100\n");
      sb.append("建议：导出组件多且危险权限多时，注意检查是否确实需要这些权限。\n");
    } catch (Throwable t) {
      sb.append("分析失败：").append(t);
    }
    return sb.toString();
  }

  // ===================== 快照 =====================
  private void showSnapshot() {
    final LinearLayout root = newPage("应用/权限快照", "导出当前应用列表、危险权限与隐私入口快照，便于后续对比", true);
    final TextView state = text("准备生成…", 11.5f, MUTED);
    root.addView(state);
    Button snap = button("生成并导出快照 JSON", ACCENT, "#111B24");
    root.addView(snap, new LinearLayout.LayoutParams(-1, dp(44)));
    snap.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        state.setText("正在生成…");
        ensureApps(new Runnable() {
          public void run() {
            new Thread(new Runnable() {
              public void run() {
                final String msg = makeSnapshot();
                ui.post(new Runnable() { public void run() { state.setText(msg); } });
              }
            }, "snapshot").start();
          }
        });
      }
    });
  }

  private String makeSnapshot() {
    try {
      JSONObject root = new JSONObject();
      root.put("time", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date()));
      root.put("app", getVersion());
      root.put("device", Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE);
      JSONArray arr = new JSONArray();
      int userCount = 0;
      for (AppEntry e : apps) {
        if (e.system) continue;
        userCount++;
        JSONObject o = new JSONObject();
        o.put("pkg", e.pkg);
        o.put("label", e.label);
        o.put("enabled", e.enabled);
        try {
          PackageInfo pi = pm.getPackageInfo(e.pkg, 0);
          o.put("version", pi.versionName);
          o.put("versionCode", pi.versionCode);
        } catch (Throwable ignored) {}
        o.put("dangerRequested", new JSONArray(dangerousRequested(e.pkg)));
        o.put("dangerGranted", new JSONArray(dangerousGranted(e.pkg)));
        arr.put(o);
      }
      root.put("userApps", userCount);
      root.put("apps", arr);
      String name = "maopai_snapshot_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".json";
      byte[] data = root.toString(2).getBytes("UTF-8");
      String path = saveDownload(name, "application/json", data);
      return "快照已导出：\n" + path + "\n\n用户应用：" + userCount + " 个\n大小：" + data.length + " bytes";
    } catch (Throwable t) { return "生成失败：" + t; }
  }

  // ===================== 脚本 =====================
  private List<String[]> loadScripts() {
    List<String[]> out = new ArrayList<String[]>();
    try {
      String raw = a.getSharedPreferences("lk_prefs", 0).getString("shell_scripts", "");
      if (raw == null || raw.length() == 0) return out;
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.optJSONObject(i);
        if (o != null) out.add(new String[] { o.optString("name", "脚本"), o.optString("cmd", "") });
      }
    } catch (Throwable ignored) {}
    return out;
  }

  private void saveScripts(List<String[]> list) {
    try {
      JSONArray arr = new JSONArray();
      for (String[] s : list) {
        JSONObject o = new JSONObject();
        o.put("name", s[0]);
        o.put("cmd", s[1]);
        arr.put(o);
      }
      a.getSharedPreferences("lk_prefs", 0).edit().putString("shell_scripts", arr.toString()).apply();
    } catch (Throwable ignored) {}
  }

  private void showScripts() {
    final LinearLayout root = newPage("脚本快捷", "保存常用 shell 命令并一键执行；输出会以弹窗显示", true);
    Button add = button("＋ 新增脚本", ACCENT, "#111B24");
    add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { addScriptDialog(); } });
    root.addView(add, new LinearLayout.LayoutParams(-1, dp(44)));
    List<String[]> list = loadScripts();
    if (list.isEmpty()) {
      TextView empty = text("暂无脚本。示例：\ncmd notification set_dnd on\nam force-stop com.example.app\npm trim-caches 999999999", 11, MUTED);
      empty.setPadding(dp(2), dp(8), 0, 0);
      root.addView(empty);
    }
    for (final String[] s : list) {
      LinearLayout row = card();
      row.setOrientation(LinearLayout.VERTICAL);
      TextView t = text(s[0], 14, TEXT);
      t.setTypeface(null, 1);
      row.addView(t);
      TextView c = text(s[1], 10.5f, MUTED);
      c.setPadding(0, dp(4), 0, dp(4));
      row.addView(c);
      LinearLayout btns = new LinearLayout(a);
      Button run = button("执行", "#223749", TEXT);
      run.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { execShow("执行脚本 · " + s[0], s[1]); } });
      Button del = button("删除", "#3A2026", "#FFB4B4");
      del.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          List<String[]> l = loadScripts();
          for (int i = 0; i < l.size(); i++) if (l.get(i)[0].equals(s[0]) && l.get(i)[1].equals(s[1])) { l.remove(i); break; }
          saveScripts(l);
          showScripts();
        }
      });
      btns.addView(run, new LinearLayout.LayoutParams(0, dp(38), 1f));
      LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(38), 1f); dlp.leftMargin = dp(8);
      btns.addView(del, dlp);
      row.addView(btns);
      root.addView(row);
    }
  }

  private void addScriptDialog() {
    final LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(18), dp(8), dp(18), dp(8));
    final EditText name = new EditText(a);
    name.setHint("脚本名称");
    final EditText cmd = new EditText(a);
    cmd.setHint("shell 命令");
    cmd.setMinLines(3);
    for (EditText e : new EditText[] { name, cmd }) {
      e.setTextColor(Color.parseColor(TEXT));
      e.setHintTextColor(Color.parseColor(MUTED));
      e.setBackground(bg("#0E1722", 4));
      e.setPadding(dp(8), dp(6), dp(8), dp(6));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(6);
      box.addView(e, lp);
    }
    final AlertDialog dlg = new AlertDialog.Builder(a).setTitle("新增脚本").setView(box)
        .setPositiveButton("保存", null).setNegativeButton("取消", null).create();
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        String n = name.getText().toString().trim();
        String c = cmd.getText().toString().trim();
        if (n.length() == 0 || c.length() == 0) { toast("填写名称和命令"); return; }
        List<String[]> l = loadScripts();
        l.add(new String[] { n, c });
        saveScripts(l);
        dlg.dismiss();
        showScripts();
      }
    });
  }
}
