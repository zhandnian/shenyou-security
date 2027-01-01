package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.CompoundButton;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** 模块区：一键安装/删除 maopai_guard，使用分阶段刷入进度。 */
public class ModuleActivity extends Activity {
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView state;
  private TextView statusText;
  private Switch masterSw;
  private Switch wipeSw;
  private Switch stormSw;
  private boolean busy = false;
  private boolean manageMode = false;
  private volatile boolean loadingStatus = false;
  private AlertDialog resultDialog;
  private static final String PENDING = "module_install_pending_result";

  private int dp(int n) { return (int) (n * getResources().getDisplayMetrics().density); }

  private TextView text(String s, int size, String color) {
    TextView t = new TextView(this);
    t.setText(s); t.setTextSize(size); t.setTextColor(Color.parseColor(color)); return t;
  }

  private GradientDrawable rounded(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color); d.setCornerRadius(dp(radius)); return d;
  }

  private LinearLayout actionCard(String icon, String title, String desc, String color,
                                  View.OnClickListener listener) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(16);
    row.setPadding(dp(16), dp(16), dp(16), dp(16));
    GradientDrawable bg = rounded(Color.parseColor("#1A2733"), 4);
    bg.setStroke(dp(1), Color.parseColor("#32475A"));
    row.setBackground(bg);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = dp(12);
    row.setLayoutParams(lp);
    TextView ic = text(icon, 24, "#FFFFFF");
    ic.setGravity(17);
    GradientDrawable circle = new GradientDrawable();
    circle.setShape(GradientDrawable.RECTANGLE); circle.setCornerRadius(dp(4)); circle.setColor(Color.parseColor(color));
    ic.setBackground(circle);
    row.addView(ic, new LinearLayout.LayoutParams(dp(48), dp(48)));
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(12), 0, 0, 0);
    TextView t = text(title, 17, "#F1F6FC"); t.setTypeface(null, Typeface.BOLD);
    body.addView(t);
    TextView d = text(desc, 12, "#9FB3C8"); d.setPadding(0, dp(4), 0, 0); body.addView(d);
    row.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
    row.setOnClickListener(listener);
    return row;
  }

  /** 结果持久化：安装期间用户离开页面或进程重建后，回来仍能看到成功界面。 */
  public static String peekPending(Context c) {
    if (c == null) return null;
    return c.getSharedPreferences("lk_prefs", 0).getString(PENDING, null);
  }

  public static void clearPending(Context c) {
    if (c == null) return;
    c.getSharedPreferences("lk_prefs", 0).edit().remove(PENDING).apply();
  }

  private void rememberPending(String r) {
    getSharedPreferences("lk_prefs", 0).edit().putString(PENDING, r == null ? "" : r).apply();
  }

  private void postResultNotification(String r, boolean failed) {
    try {
      NotificationManager nm = (NotificationManager) getSystemService("notification");
      if (nm == null) return;
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        NotificationChannel ch = new NotificationChannel("module_result", "模块写入结果",
            NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(ch);
      }
      Intent open = new Intent(this, ModuleActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
      PendingIntent pi = PendingIntent.getActivity(this, 0, open,
          PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
      Notification n = new Notification.Builder(this, "module_result")
          .setSmallIcon(android.R.drawable.stat_sys_download_done)
          .setContentTitle(failed ? "Root 管理器刷入失败" : "Root 管理器刷入成功")
          .setContentText(failed ? "点击查看失败原因" : "模块已写入并热启动，点击查看")
          .setAutoCancel(true).setContentIntent(pi).build();
      nm.notify(7781, n);
    } catch (Throwable ignored) {}
  }

  @Override protected void onResume() {
    super.onResume();
    if (!manageMode) loadStatus();
    if (!busy) {
      String pending = peekPending(this);
      if (pending != null && (resultDialog == null || !resultDialog.isShowing())) {
        showInstallResult(pending);
      }
    }
  }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    Crash.init(this);
    manageMode = getIntent() != null && getIntent().getBooleanExtra("manage", false);
    if (manageMode) {
      buildManageOnly();
      return;
    }
    ScrollView sv = new ScrollView(this);
    sv.setBackgroundColor(Color.parseColor("#111B24"));
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(16), dp(20), dp(16), dp(24));
    TextView title = text("模块控制台", 26, "#F5F9FF"); title.setTypeface(null, Typeface.BOLD);
    title.setLetterSpacing(0.05f);
    root.addView(title);
    TextView intro = text("SECURITY CONSOLE / 防护状态、开关与恢复", 12, "#9FB3C8");
    intro.setPadding(0, dp(7), 0, dp(14)); root.addView(intro);
    statusText = text("守护状态读取中…", 12, "#B6C6D8");
    statusText.setPadding(dp(2), dp(8), dp(2), dp(6));
    root.addView(statusText);
    root.addView(actionCard("↻", "刷新状态", "刷新模块、看守、防格机与风暴状态", "#FF7657",
        new View.OnClickListener() { public void onClick(View v) { loadStatus(); }}));
    root.addView(actionCard("⚙", "恢复软件与守护", "恢复权限、模块、无障碍与全部根看守", "#2E7D32",
        new View.OnClickListener() { public void onClick(View v) { recoverAll(); }}));

    TextView swTitle = text("守护开关", 14, "#F1F6FC");
    swTitle.setTypeface(null, Typeface.BOLD);
    swTitle.setPadding(0, dp(6), 0, dp(4));
    root.addView(swTitle);
    masterSw = addSwitch(root, "总防护开关", "控制整套防护的启停");
    masterSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      public void onCheckedChanged(CompoundButton v, boolean on) {
        if (loadingStatus) return;
        Master.setOn(ModuleActivity.this, on);
        updateSwitchText((Switch) v);
        Toast.makeText(ModuleActivity.this, on ? "总防护已开启" : "总防护已休眠", Toast.LENGTH_SHORT).show();
        loadStatus();
      }
    });
    wipeSw = addSwitch(root, "防格机 · 核心分区只读", "拦截 rm/mkfs/dd；不替代备份，无法阻止恢复出厂/Recovery/刷机");
    wipeSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      public void onCheckedChanged(CompoundButton v, boolean on) {
        if (loadingStatus) return;
        String cmd = on
            ? "unlink /data/adb/shenyou/wipe_unlock 2>/dev/null"
            : "mkdir -p /data/adb/shenyou; touch /data/adb/shenyou/wipe_unlock";
        runRoot(cmd);
        updateSwitchText((Switch) v);
        Toast.makeText(ModuleActivity.this, on ? "核心分区锁已开启" : "维护解锁已开启", Toast.LENGTH_SHORT).show();
        loadStatus();
      }
    });
    stormSw = addSwitch(root, "安装风暴防护", "检测到批量安装/卸载时临时熔断");
    stormSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      public void onCheckedChanged(CompoundButton v, boolean on) {
        if (loadingStatus) return;
        String cmd = on
            ? "unlink /data/adb/shenyou/storm.off 2>/dev/null"
            : "mkdir -p /data/adb/shenyou; touch /data/adb/shenyou/storm.off";
        runRoot(cmd);
        updateSwitchText((Switch) v);
        Toast.makeText(ModuleActivity.this, on ? "风暴防护已开启" : "风暴防护已关闭", Toast.LENGTH_SHORT).show();
        loadStatus();
      }
    });
    sv.addView(root); setContentView(sv);
  }

  private void buildManageOnly() {
    ScrollView sv = new ScrollView(this);
    sv.setBackgroundColor(Color.parseColor("#111B24"));
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(16), dp(20), dp(16), dp(24));
    TextView title = text("模块管理", 26, "#F5F9FF");
    title.setTypeface(null, Typeface.BOLD);
    title.setLetterSpacing(0.05f);
    root.addView(title);
    TextView intro = text("INSTALLER / 装入或卸载 maopai_guard 防护模块", 12, "#9FB3C8");
    intro.setPadding(0, dp(7), 0, dp(14));
    root.addView(intro);
    root.addView(actionCard("↓", "一键装入模块", "安装 / 修复 maopai_guard 单模块（门禁 + 自愈）", "#FF7657",
        new View.OnClickListener() { public void onClick(View v) { confirmInstall(); }}));
    root.addView(actionCard("×", "一键卸载模块", "停止并移除 maopai_guard 模块；保留 App 数据", "#C62828",
        new View.OnClickListener() { public void onClick(View v) { confirmRemove(); }}));
    sv.addView(root);
    setContentView(sv);
  }

  private void updateSwitchText(Switch sw) {
    if (sw == null) return;
    Object tag = sw.getTag();
    if (!(tag instanceof String[])) return;
    String[] p = (String[]) tag;
    if (p.length < 2) return;
    sw.setText(p[0] + "  [" + (sw.isChecked() ? "开" : "关") + "]\n" + p[1]);
  }

  private Switch addSwitch(LinearLayout root, String label, String desc) {
    Switch sw = new Switch(this);
    sw.setText(label + "\n" + desc);
    sw.setTextSize(13);
    sw.setPadding(dp(12), dp(10), dp(12), dp(10));
    GradientDrawable bg = rounded(Color.parseColor("#1A2733"), 4);
    bg.setStroke(dp(1), Color.parseColor("#32475A"));
    sw.setBackground(bg);
    sw.setTextColor(Color.parseColor("#F1F6FC"));
    sw.setThumbTintList(new android.content.res.ColorStateList(
        new int[][] { {android.R.attr.state_checked}, {} },
        new int[] { Color.parseColor("#FFFFFF"), Color.parseColor("#C7D2DE") }));
    sw.setTrackTintList(new android.content.res.ColorStateList(
        new int[][] { {android.R.attr.state_checked}, {} },
        new int[] { Color.parseColor("#2E9E5B"), Color.parseColor("#5A6B7D") }));
    sw.setTag(new String[] {label, desc});
    updateSwitchText(sw);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = dp(8);
    root.addView(sw, lp);
    return sw;
  }

  private void runRoot(String cmd) {
    try {
      if (RootShell.isAvailable()) RootShell.run(cmd);
      else Shell.run(cmd);
    } catch (Throwable ignored) {
    }
  }

  private void loadStatus() {
    new Thread(new Runnable() {
      public void run() {
        try {
          String cmd =
              "P=$(ps -A -o ARGS 2>/dev/null | grep -E '[d]isable_watch.sh|[p]rocess_watch.sh|[u]ninstall_watch.sh|[w]ipe_watch.sh|[s]torm_watch.sh' | tr '\\n' '|'); "
                  + "M=$(grep '^version=' /data/adb/modules/maopai_guard/module.prop 2>/dev/null); "
                  + "L=$(wc -l < /data/adb/shenyou/wipe_locked.list 2>/dev/null | tr -d ' '); "
                  + "U=$(test -f /data/adb/shenyou/wipe_unlock && echo 1 || echo 0); "
                  + "O=$(test -f /data/adb/shenyou/storm.off && echo 1 || echo 0); "
                  + "S=$(cat /data/adb/shenyou/storm.until 2>/dev/null); "
                  + "echo \"PS=$P\"; echo \"M=$M\"; echo \"L=$L\"; echo \"U=$U\"; echo \"O=$O\"; echo \"S=$S\"";
          String out = RootShell.isAvailable() ? RootShell.run(cmd) : Shell.run(cmd);
          String ps = "";
          String mod = "";
          String locked = "";
          String unlock = "";
          String stormOff = "";
          String stormUntil = "";
          if (out != null) {
            for (String line : out.split("\n")) {
              if (line.startsWith("PS=")) ps = line.substring(3);
              else if (line.startsWith("M=")) mod = line.substring(2);
              else if (line.startsWith("L=")) locked = line.substring(2);
              else if (line.startsWith("U=")) unlock = line.substring(2);
              else if (line.startsWith("O=")) stormOff = line.substring(2);
              else if (line.startsWith("S=")) stormUntil = line.substring(2);
            }
          }
          String tmpVer = "";
          try {
            tmpVer = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
          } catch (Throwable ignored) {
          }
          final String ver = tmpVer;
          final StringBuilder sb = new StringBuilder();
          sb.append("软件：").append(ver).append(" · Root：")
              .append(Cap.hasRoot() ? "可用" : "不可用").append(" · Shizuku：")
              .append(Shell.shizukuReady() ? "可用" : "不可用").append("\n");
          sb.append("模块：").append((mod == null || mod.trim().isEmpty()) ? "未安装" : mod.trim().replace("version=", "v")).append("\n");
          sb.append("看守：防禁用").append(yn(ps, "disable_watch.sh"))
              .append(" 防挂起").append(yn(ps, "process_watch.sh"))
              .append(" 防卸载").append(yn(ps, "uninstall_watch.sh"))
              .append(" 防格机").append(yn(ps, "wipe_watch.sh"))
              .append(" 风暴").append(yn(ps, "storm_watch.sh")).append("\n");
          String lk = locked == null ? "" : locked.trim();
          if (lk.isEmpty()) lk = "0";
          sb.append("防格机：").append(lk).append(" 分区只读 · ")
              .append("1".equals(unlock == null ? "" : unlock.trim()) ? "维护解锁中" : "命令拦截启用").append("（不替代备份）\n");
          boolean off = "1".equals(stormOff == null ? "" : stormOff.trim());
          String until = stormUntil == null ? "" : stormUntil.trim();
          sb.append("风暴：").append(off ? "已关闭" : "已开启").append(until.isEmpty() ? "" : " · 熔断至 " + until).append("\n");
          sb.append("总防护：").append(Master.isOn(ModuleActivity.this) ? "开启" : "休眠");
          final boolean unlockOn = "1".equals(unlock == null ? "" : unlock.trim());
          final boolean offFinal = off;
          final String text = sb.toString();
          ui.post(new Runnable() {
            public void run() {
              if (statusText != null) statusText.setText(text);
              loadingStatus = true;
              try {
                if (masterSw != null) masterSw.setChecked(Master.isOn(ModuleActivity.this));
                if (wipeSw != null) wipeSw.setChecked(!unlockOn);
                if (stormSw != null) stormSw.setChecked(!offFinal);
                updateSwitchText(masterSw);
                updateSwitchText(wipeSw);
                updateSwitchText(stormSw);
              } finally {
                loadingStatus = false;
              }
            }
          });
        } catch (Throwable ignored) {
        }
      }
    }, "module-status").start();
  }

  private static String yn(String ps, String name) {
    return ps != null && ps.contains(name) ? "✓" : "✗";
  }

  private void recoverAll() {
    Toast.makeText(this, "正在恢复权限与守护…", Toast.LENGTH_SHORT).show();
    new Thread(new Runnable() {
      public void run() {
        try { PermGuard.restore(ModuleActivity.this); } catch (Throwable ignored) {}
        try { SelfHeal.tick(ModuleActivity.this); } catch (Throwable ignored) {}
        try { ShellGate.ensure(ModuleActivity.this); } catch (Throwable ignored) {}
        try { UninstallLock.ensure(ModuleActivity.this); } catch (Throwable ignored) {}
        try {
          runRoot("am start-foreground-service -n com.maojieshenyou.app/.GuardService 2>/dev/null; "
              + "am start-foreground-service -n com.maojieshenyou.app/.MainKeepService 2>/dev/null");
        } catch (Throwable ignored) {}
        ui.post(new Runnable() {
          public void run() {
            Toast.makeText(ModuleActivity.this, "恢复流程已执行", Toast.LENGTH_SHORT).show();
            loadStatus();
          }
        });
      }
    }, "module-recover").start();
  }

  private void confirmInstall() {
    new AlertDialog.Builder(this).setTitle("一键安装模块")
        .setMessage("写入 maopai_guard 单模块，安装后会热启动 service.sh；模块管理器列表刷新可能需要重启。继续？")
        .setPositiveButton("安装", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { runInstall(); }
        }).setNegativeButton("取消", null).show();
  }

  private void runInstall() {
    if (busy) return;
    busy = true;
    final String[] stages = {"校验模块包", "停止旧守护", "写入 maopai_guard", "交给 Root 管理器", "热启动并验证"};
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(18), dp(20), dp(12));
    TextView title = text("正在刷入模块", 18, "#1565C0"); title.setTypeface(null, Typeface.BOLD); box.addView(title);
    final TextView sub = text("阶段 1/5 · " + stages[0], 12, "#64748B"); sub.setPadding(0, dp(5), 0, dp(10)); box.addView(sub);
    final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setMax(100); box.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
    final TextView[] rows = new TextView[stages.length];
    for (int i = 0; i < stages.length; i++) {
      rows[i] = text("○ " + stages[i], 13, "#94A3B8"); rows[i].setPadding(dp(2), dp(7), 0, dp(1)); box.addView(rows[i]);
    }
    final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).setCancelable(false).show();
    for (int i = 0; i < stages.length; i++) {
      final int idx = i;
      ui.postDelayed(new Runnable() { public void run() {
        for (int j = 0; j < rows.length; j++) {
          if (j < idx) { rows[j].setText("✓ " + stages[j]); rows[j].setTextColor(Color.parseColor("#1B8A3A")); }
          else if (j == idx) { rows[j].setText("● " + stages[j]); rows[j].setTextColor(Color.parseColor("#1565C0")); }
          else { rows[j].setText("○ " + stages[j]); rows[j].setTextColor(Color.parseColor("#94A3B8")); }
        }
        sub.setText("阶段 " + (idx + 1) + "/" + stages.length + " · " + stages[idx]);
        bar.setProgress((int) ((idx + 1) * 100f / stages.length));
      }}, i * 650L);
    }
    new Thread(new Runnable() { public void run() {
      final String r = ModuleInstaller.install(ModuleActivity.this);
      final boolean failed = r == null || r.contains("安装失败") || r.contains("需要 Root")
          || r.contains("未检测到可用的模块管理器");
      rememberPending(r);
      postResultNotification(r, failed);
      ui.postDelayed(new Runnable() { public void run() {
        busy = false;
        if (dialog.isShowing()) dialog.dismiss();
        showInstallResult(r);
      }}, stages.length * 650L + 300L);
    }}, "module-install").start();
  }

  private void showInstallResult(String r) {
    if (isFinishing() || isDestroyed()) return;
    rememberPending(r);
    boolean failed = r == null || r.contains("安装失败") || r.contains("需要 Root")
        || r.contains("未检测到可用的模块管理器");
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setGravity(17);
    box.setPadding(dp(22), dp(20), dp(22), dp(14));
    TextView mark = text(failed ? "✕" : "✓", 50, failed ? "#C62828" : "#2E7D32");
    mark.setGravity(17); box.addView(mark);
    TextView title = text(failed ? "Root 管理器刷入失败" : "Root 管理器刷入成功", 20,
        failed ? "#C62828" : "#2E7D32");
    title.setTypeface(null, Typeface.BOLD); title.setGravity(17); title.setPadding(0, dp(6), 0, dp(10)); box.addView(title);
    TextView msg = text((r == null ? "模块没有返回结果" : r)
        + (failed ? "" : "\n\n已热启动守护，无需等待重启。\n模块管理器列表刷新才需要重启。"), 13, "#334155");
    msg.setPadding(0, dp(2), 0, 0); box.addView(msg);
    resultDialog = new AlertDialog.Builder(this).setView(box).setPositiveButton("完成",
        new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { clearPending(ModuleActivity.this); }
        }).create();
    resultDialog.show();
  }

  private void confirmRemove() {
    new AlertDialog.Builder(this).setTitle("一键删除模块")
        .setMessage("会停止门禁、外部守护和模块看护，并移除 maopai_guard。App 数据和备份保留。继续？")
        .setPositiveButton("删除", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) {
            if (busy) return;
            busy = true;
            Toast.makeText(ModuleActivity.this, "正在停止并删除模块…", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() { public void run() {
              final String r = ModuleInstaller.removeAll();
              ui.post(new Runnable() { public void run() {
                busy = false;
                if (isFinishing() || isDestroyed()) return;
                new AlertDialog.Builder(ModuleActivity.this).setTitle("模块删除结果")
                    .setMessage(r == null ? "没有返回结果" : r)
                    .setPositiveButton("知道了", null).show();
              }});
            }}, "module-remove").start();
          }
        }).setNegativeButton("取消", null).show();
  }
}
