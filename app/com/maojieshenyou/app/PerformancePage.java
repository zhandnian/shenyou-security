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
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 性能优化页：网络加速 / 流畅度优化 / AOT / 游戏模式。 */
public final class PerformancePage {
  private final Activity a;
  private final LinearLayout root;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView dnsStatus;
  private TextView gameStatus;

  public PerformancePage(Activity activity) {
    a = activity;
    root = new LinearLayout(a);
  }

  private int dp(float v) {
    return (int) (v * a.getResources().getDisplayMetrics().density);
  }

  public View build() {
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Color.parseColor("#F6F8FC"));
    LinearLayout top = new LinearLayout(a);
    top.setGravity(Gravity.CENTER_VERTICAL);
    top.setPadding(dp(16), dp(14), dp(16), dp(8));
    Button back = new Button(a);
    back.setText("‹");
    back.setTextSize(24);
    back.setTextColor(Color.parseColor("#2563EB"));
    back.setAllCaps(false);
    back.setPadding(0, 0, 0, 0);
    back.setMinWidth(dp(40));
    back.setMinimumWidth(dp(40));
    back.setMinHeight(dp(40));
    back.setMinimumHeight(dp(40));
    GradientDrawable backBg = new GradientDrawable();
    backBg.setColor(Color.parseColor("#F5FFFFFF"));
    backBg.setCornerRadius(dp(20));
    backBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    back.setBackground(backBg);
    back.setStateListAnimator(null);
    back.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            a.finish();
          }
        });
    top.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
    LinearLayout titleBox = new LinearLayout(a);
    titleBox.setOrientation(LinearLayout.VERTICAL);
    titleBox.setPadding(dp(12), 0, 0, 0);
    TextView title = new TextView(a);
    title.setText("性能优化");
    title.setTextSize(23);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    titleBox.addView(title);
    TextView titleSub = new TextView(a);
    titleSub.setText("调度、网络与内存的轻量调校");
    titleSub.setTextSize(11.5f);
    titleSub.setTextColor(Color.parseColor("#7B8794"));
    titleBox.addView(titleSub);
    top.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
    root.addView(top);

    ScrollView sv = new ScrollView(a);
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), 0, dp(16), dp(24));
    sv.addView(box);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

    // 网络
    box.addView(section("🌐 网络加速", "按 RAM 调整 TCP 缓冲区/队列/TIME_WAIT，自动备份，可回滚。"));
    final Switch netSw = new Switch(a);
    netSw.setText("网络加速");
    netSw.setTextSize(14);
    netSw.setPadding(dp(6), dp(2), dp(6), dp(2));
    netSw.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("nettune_applied", false));
    netSw.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean on = ((Switch) v).isChecked();
            a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("nettune_applied", on).apply();
            ModuleLogs.add(ModuleLogs.PERF, (on ? "开启" : "关闭") + "网络加速");
            runScript("net_tune.sh", on ? "apply" : "revert");
          }
        });
    styleSwitch(netSw);
    box.addView(netSw);
    box.addView(
        btn(
            "网络状态",
            new Runnable() {
              public void run() {
                showGrade(true);
              }
            }));

    // 流畅度
    box.addView(section("⚡ 流畅度优化", "按 RAM/存储分级调整 VM、I/O、动画与缓存；root 全量，shell 降级。"));
    final Switch perfSw = new Switch(a);
    perfSw.setText("流畅度优化");
    perfSw.setTextSize(14);
    perfSw.setPadding(dp(6), dp(2), dp(6), dp(2));
    perfSw.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("perftune_applied", false));
    perfSw.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean on = ((Switch) v).isChecked();
            a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("perftune_applied", on).apply();
            ModuleLogs.add(ModuleLogs.PERF, (on ? "开启" : "关闭") + "流畅度优化");
            runScript("perf_tune.sh", on ? "apply" : "revert");
          }
        });
    styleSwitch(perfSw);
    box.addView(perfSw);
    box.addView(
        btn(
            "流畅度状态",
            new Runnable() {
              public void run() {
                showGrade(false);
              }
            }));
    final Switch aot = new Switch(a);
    aot.setText("AOT 编译加速");
    aot.setTextSize(14);
    aot.setPadding(dp(6), dp(2), dp(6), dp(2));
    aot.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("aot_compiled", false));
    aot.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean on = ((Switch) v).isChecked();
            a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("aot_compiled", on).apply();
            if (on) {
              ModuleLogs.add(ModuleLogs.PERF, "开始 AOT 编译加速");
              Toast.makeText(a, "开始 AOT 编译，耗时较长…", Toast.LENGTH_LONG).show();
              runScript("perf_tune.sh", "compile");
            } else {
              Toast.makeText(a, "AOT 结果不可逆；已记录为关闭", Toast.LENGTH_SHORT).show();
            }
          }
        });
    styleSwitch(aot);
    box.addView(aot);

    // 游戏模式：有 Root 进独立页（五档套餐），没有 Root 就留内联开关
    box.addView(section("🎮 游戏模式", "CPU/GPU 动态下限、系统温控保留、进程优先；Root 下提供五档套餐。"));
    final Switch autoSw = new Switch(a);
    autoSw.setText("游戏自动模式（识别游戏自动套用）");
    autoSw.setTextSize(14);
    autoSw.setPadding(dp(6), dp(2), dp(6), dp(2));
    autoSw.setChecked(GameAuto.enabled(a));
    autoSw.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean on = ((Switch) v).isChecked();
            GameAuto.setEnabled(a, on);
            ModuleLogs.add(ModuleLogs.PERF, (on ? "开启" : "关闭") + "游戏自动模式");
            Toast.makeText(a, on ? "游戏自动模式已开启" : "游戏自动模式已关闭", Toast.LENGTH_SHORT).show();
            if (gameStatus != null) updateGameStatus();
          }
        });
    styleSwitch(autoSw);
    box.addView(autoSw);
    if (Cap.hasRoot()) {
      final String[] names = {"未设置", "省电", "均衡", "性能", "持续稳定", "自定义"};
      int prof = a.getSharedPreferences("lk_prefs", 0).getInt("game_profile", 0);
      LinearLayout entry = new LinearLayout(a);
      entry.setOrientation(LinearLayout.HORIZONTAL);
      entry.setGravity(Gravity.CENTER_VERTICAL);
      entry.setPadding(dp(16), dp(15), dp(16), dp(15));
      android.graphics.drawable.GradientDrawable bg =
          new android.graphics.drawable.GradientDrawable();
      bg.setColor(Color.parseColor("#F9FFFFFF"));
      bg.setCornerRadius(dp(18));
      bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
      entry.setBackground(bg);
      entry.setClickable(true);
      LinearLayout col = new LinearLayout(a);
      col.setOrientation(LinearLayout.VERTICAL);
      TextView t1 = new TextView(a);
      t1.setText("游戏模式设置");
      t1.setTextSize(15);
      t1.setTypeface(null, 1);
      t1.setTextColor(Color.parseColor("#0F172A"));
      col.addView(t1);
      TextView t2 = new TextView(a);
      t2.setText("当前套餐：" + names[Math.max(0, Math.min(5, prof))]);
      t2.setTextSize(11.5f);
      t2.setTextColor(Color.parseColor("#7B8794"));
      t2.setPadding(0, dp(3), 0, 0);
      col.addView(t2);
      entry.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
      TextView arrow = new TextView(a);
      arrow.setText("›");
      arrow.setTextSize(20);
      arrow.setTextColor(Color.parseColor("#94A3B8"));
      entry.addView(arrow);
      entry.setOnClickListener(
          new View.OnClickListener() {
            public void onClick(View v) {
              a.startActivity(
                  new android.content.Intent(a, WhitelistActivity.class)
                      .putExtra(WhitelistActivity.EXTRA_MODE, "game"));
            }
          });
      box.addView(entry);
    } else {
      final Switch gameSw = new Switch(a);
      gameSw.setText("游戏模式");
      gameSw.setTextSize(14);
      gameSw.setPadding(dp(6), dp(2), dp(6), dp(2));
      gameSw.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("game_mode_on", false));
      gameSw.setOnClickListener(
          new View.OnClickListener() {
            public void onClick(View v) {
              boolean on = ((Switch) v).isChecked();
              a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("game_mode_on", on).apply();
              ModuleLogs.add(ModuleLogs.PERF, (on ? "开启" : "关闭") + "游戏模式（无 Root，仅基础项）");
              runGame(on);
            }
          });
      styleSwitch(gameSw);
      box.addView(gameSw);

      TextView gameTip = new TextView(a);
      gameTip.setText("无 Root：只做动画关闭、后台清理、屏幕常亮；CPU/GPU 动态下限需要 Root。");
      gameTip.setTextSize(11);
      gameTip.setTextColor(Color.parseColor("#B45309"));
      gameTip.setPadding(dp(4), dp(10), dp(4), 0);
      box.addView(gameTip);
    }

    // 游戏状态栏：游戏模式页面之外也直接显示帧统计/自适应结果。
    gameStatus = new TextView(a);
    gameStatus.setTextSize(11.5f);
    gameStatus.setTextColor(Color.parseColor("#475569"));
    gameStatus.setPadding(dp(16), dp(12), dp(16), dp(12));
    GradientDrawable gsBg = new GradientDrawable();
    gsBg.setColor(Color.parseColor("#F8FAFC"));
    gsBg.setCornerRadius(dp(14));
    gsBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    gameStatus.setBackground(gsBg);
    updateGameStatus();
    box.addView(gameStatus, new LinearLayout.LayoutParams(-1, -2));
    final Runnable gameTick =
        new Runnable() {
          public void run() {
            if (a.isFinishing() || a.isDestroyed()) return;
            updateGameStatus();
            ui.postDelayed(this, 2000L);
          }
        };
    ui.postDelayed(gameTick, 1000L);

    // v11.3：运行日志放到页面最下面
    box.addView(LogPanel.build(a, ModuleLogs.PERF, 12));

    return root;
  }

  private void updateGameStatus() {
    if (gameStatus == null) return;
    String fs = GameFrameStats.last(a);
    String adapt =
        a.getSharedPreferences("lk_prefs", 0).getString("game_adaptive_text", "");
    long at = a.getSharedPreferences("lk_prefs", 0).getLong("game_frame_at", 0L);
    String time = "";
    if (at > 0L) {
      java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm");
      time = "（" + f.format(new java.util.Date(at)) + "）";
    }
    gameStatus.setText(
        "游戏状态栏\n帧统计："
            + (fs == null || fs.isEmpty() ? "未采样（进入游戏后自动采样）" : fs + time)
            + "\n自适应："
            + (adapt == null || adapt.isEmpty() ? "未运行" : adapt));
  }

  private LinearLayout section(String title, String desc) {
    LinearLayout l = new LinearLayout(a);
    l.setOrientation(LinearLayout.VERTICAL);
    l.setPadding(0, dp(18), 0, dp(8));
    TextView t = new TextView(a);
    t.setText(title);
    t.setTextSize(14);
    t.setTypeface(null, 1);
    t.setTextColor(Color.parseColor("#0F172A"));
    l.addView(t);
    TextView d = new TextView(a);
    d.setText(desc);
    d.setTextSize(11.5f);
    d.setTextColor(Color.parseColor("#7B8794"));
    d.setPadding(0, dp(3), 0, dp(6));
    l.addView(d);
    return l;
  }

  private LinearLayout row() {
    LinearLayout r = new LinearLayout(a);
    r.setOrientation(LinearLayout.HORIZONTAL);
    return r;
  }

  private LinearLayout.LayoutParams weight() {
    return new LinearLayout.LayoutParams(0, -2, 1);
  }

  private void styleSwitch(Switch sw) {
    sw.setTextSize(14);
    sw.setTextColor(Color.parseColor("#0F172A"));
    sw.setPadding(dp(16), dp(12), dp(12), dp(12));
    sw.setMinHeight(dp(54));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F9FFFFFF"));
    bg.setCornerRadius(dp(18));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    sw.setBackground(bg);
    try {
      sw.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#2563EB")));
      sw.setTrackTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#BFDBFE")));
    } catch (Throwable ignored) {}
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(8);
    sw.setLayoutParams(lp);
  }

  private Button btn(String text, final Runnable r) {
    Button b = new Button(a);
    b.setText(text);
    b.setAllCaps(false);
    b.setTextSize(13);
    b.setTypeface(null, 1);
    b.setTextColor(Color.parseColor("#2563EB"));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#EEF4FF"));
    bg.setCornerRadius(dp(14));
    b.setBackground(bg);
    b.setMinHeight(dp(44));
    b.setStateListAnimator(null);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(8);
    b.setLayoutParams(lp);
    b.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            r.run();
          }
        });
    return b;
  }

  private void refreshDns(final Switch b) {
    Bg.run("perf-dns", new Runnable() {
              public void run() {
                String mode = Shell.run("settings get global private_dns_mode 2>/dev/null").trim();
                String spec =
                    Shell.run("settings get global private_dns_specifier 2>/dev/null").trim();
                final boolean on =
                    "hostname".equals(mode) && spec != null && spec.contains("adguard");
                ui.post(
                    new Runnable() {
                      public void run() {
                        if (dnsStatus != null)
                          dnsStatus.setText(on ? "状态：已开启（" + spec + "）" : "状态：未开启");
                        b.setChecked(on);
                      }
                    });
              }
            });
  }

  private void toggleDns(final Switch b) {
    if (!Shell.available()) {
      Toast.makeText(a, "需要 Root/Shizuku/无线 ADB", Toast.LENGTH_SHORT).show();
      return;
    }
    Bg.run("perf-dns", new Runnable() {
              public void run() {
                String mode = Shell.run("settings get global private_dns_mode 2>/dev/null").trim();
                String spec =
                    Shell.run("settings get global private_dns_specifier 2>/dev/null").trim();
                boolean on = "hostname".equals(mode) && spec != null && spec.contains("adguard");
                if (on) {
                  Shell.runAsync("settings put global private_dns_mode off");
                } else {
                  Shell.runAsync("settings put global private_dns_mode hostname");
                  Shell.runAsync("settings put global private_dns_specifier dns.adguard.com");
                }
                ui.post(
                    new Runnable() {
                      public void run() {
                        Toast.makeText(
                                a, on ? "已关闭广告拦截" : "已开启广告拦截（Private DNS）", Toast.LENGTH_LONG)
                            .show();
                        refreshDns(b);
                      }
                    });
              }
            });
  }

  private static final java.util.concurrent.ExecutorService GRADE_EX =
      java.util.concurrent.Executors.newSingleThreadExecutor(
          new java.util.concurrent.ThreadFactory() {
            public Thread newThread(Runnable r) {
              Thread t = new Thread(r, "lk-grade");
              t.setDaemon(true);
              return t;
            }
          });

  private volatile boolean gradeBusy;
  private volatile long netAt, perfAt;
  private volatile String netDetail, perfDetail;
  private android.app.AlertDialog gradeDialog;

  private void showGradeDialog(String d) {
    if (a.isFinishing() || a.isDestroyed()) return;
    try { if (gradeDialog != null && gradeDialog.isShowing()) gradeDialog.dismiss(); } catch (Throwable ignored) {}
    ModuleLogs.add(ModuleLogs.PERF, "弹窗 " + d);
    gradeDialog = new android.app.AlertDialog.Builder(a)
        .setTitle(d)
        .setMessage("当前评级：" + extractGrade(d))
        .setPositiveButton("知道了", null)
        .show();
  }

  private static String extractGrade(String d) {
    try {
      int i = d.indexOf("：");
      if (i >= 0) {
        String s = d.substring(i + 1).trim();
        int p = s.indexOf("（");
        return p > 0 ? s.substring(0, p) : s;
      }
    } catch (Throwable ignored) {}
    return "已检测";
  }

  private void showGrade(final boolean network) {
    ModuleLogs.add(ModuleLogs.PERF, "点击" + (network ? "网络状态" : "流畅度状态"));
    Toast.makeText(a, network ? "正在检测网络状态…" : "正在检测流畅度…", Toast.LENGTH_SHORT).show();
    // 15 秒内直接复用上次结果，不重复 ping / 不重复弹窗
    long now = System.currentTimeMillis();
    String cached = network ? netDetail : perfDetail;
    if (cached != null && now - (network ? netAt : perfAt) < 15000L) {
      showGradeDialog(cached);
      return;
    }
    if (gradeBusy) return;
    gradeBusy = true;
    GRADE_EX.execute(
            new Runnable() {
              public void run() {
                String grade;
                String detail;
                try {
                  if (network) {
                    // 直接 TCP 连接测延迟：不走 shell / root，避免状态检测被命令通道拖慢
                    double ms = -1;
                    java.net.Socket sock = null;
                    try {
                      long t0 = System.nanoTime();
                      sock = new java.net.Socket();
                      sock.connect(new java.net.InetSocketAddress("223.5.5.5", 443), 1000);
                      ms = (System.nanoTime() - t0) / 1000000.0;
                    } catch (Throwable ignored) {
                      ms = -1;
                    } finally {
                      try { if (sock != null) sock.close(); } catch (Throwable ignored) {}
                    }
                    if (ms < 0) grade = "一般";
                    else if (ms < 80) grade = "优秀";
                    else if (ms < 150) grade = "良好";
                    else if (ms < 300) grade = "一般";
                    else grade = "差";
                    detail = ms < 0 ? "网络状态：" + grade : "网络状态：" + grade + "（延迟 " + (int) ms + "ms）";
                  } else {
                    String load = "";
                    try {
                      java.io.BufferedReader lr =
                          new java.io.BufferedReader(new java.io.FileReader("/proc/loadavg"));
                      load = lr.readLine();
                      lr.close();
                    } catch (Throwable ignored) {}
                    double l = 0;
                    try {
                      l = Double.parseDouble(load.trim().split(" ")[0]);
                    } catch (Throwable ignored) {
                    }
                    int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
                    double ratio = l / cores;
                    if (ratio < 0.5) grade = "优秀";
                    else if (ratio < 1.0) grade = "良好";
                    else if (ratio < 2.0) grade = "一般";
                    else grade = "差";
                    detail = "流畅度状态：" + grade;
                  }
                } catch (Throwable t) {
                  grade = "未知";
                  detail = "状态：未知";
                }
                final String g = grade;
                final String d = detail;
                if (network) { netAt = System.currentTimeMillis(); netDetail = d; }
                else { perfAt = System.currentTimeMillis(); perfDetail = d; }
                ModuleLogs.add(ModuleLogs.PERF, "结果 " + d);
                gradeBusy = false;
                ui.post(
                    new Runnable() {
                      public void run() {
                        if (a.isFinishing() || a.isDestroyed()) return;
                        showGradeDialog(d);
                      }
                    });
              }
            });
  }

  private void runScript(final String asset, final String cmd) {
    if (!Shell.available()) {
      Toast.makeText(a, "需要 Root/Shizuku/无线 ADB", Toast.LENGTH_SHORT).show();
      return;
    }
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  File dir = new File(a.getFilesDir(), "tune");
                  dir.mkdirs();
                  File f = new File(dir, asset);
                  if (!f.exists() || f.length() == 0) {
                    InputStream in = a.getAssets().open("tune/" + asset);
                    FileOutputStream out = new FileOutputStream(f);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.close();
                    in.close();
                  }
                  String out = Shell.run("sh " + f.getAbsolutePath() + " " + cmd + " 2>&1");
                  final String msg = out == null || out.trim().isEmpty() ? "完成" : out.trim();
                  ModuleLogs.add(
                      ModuleLogs.PERF, "执行 " + asset + " " + cmd + " → " + firstLine(msg));
                  ui.post(
                      new Runnable() {
                        public void run() {
                          if (a.isFinishing() || a.isDestroyed()) return;
                          new android.app.AlertDialog.Builder(a)
                              .setTitle("执行结果")
                              .setMessage(msg.length() > 3000 ? msg.substring(0, 3000) : msg)
                              .setPositiveButton("关闭", null)
                              .show();
                        }
                      });
                } catch (Throwable t) {
                  ModuleLogs.add(ModuleLogs.PERF, "执行失败 " + asset + " " + cmd + "：" + t);
                  ui.post(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, "执行失败: " + t, Toast.LENGTH_LONG).show();
                        }
                      });
                }
              }
            });
  }

  /** 游戏模式（原 GameModePage 的逻辑搬到这里）。 */
  private void runGame(final boolean on) {
    if (!Shell.available()) {
      Toast.makeText(a, "游戏模式需要 Root/Shizuku", Toast.LENGTH_SHORT).show();
      return;
    }
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  File dir = new File(a.getFilesDir(), "tune");
                  dir.mkdirs();
                  File f = new File(dir, "game_tune.sh");
                  if (!f.exists() || f.length() == 0) {
                    InputStream in = a.getAssets().open("tune/game_tune.sh");
                    FileOutputStream out = new FileOutputStream(f);
                    byte[] b = new byte[8192];
                    int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                    out.close();
                    in.close();
                  }
                  String out =
                      Shell.run("sh " + f.getAbsolutePath() + (on ? " on" : " off") + " 2>&1");
                  ModuleLogs.add(
                      ModuleLogs.PERF,
                      "游戏模式脚本："
                          + (out == null || out.trim().isEmpty() ? "无输出" : firstLine(out.trim())));
                  ui.post(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, on ? "游戏模式已开启" : "游戏模式已关闭", Toast.LENGTH_LONG).show();
                        }
                      });
                } catch (Throwable t) {
                  ModuleLogs.add(ModuleLogs.PERF, "游戏模式执行失败：" + t);
                  ui.post(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, "执行失败: " + t, Toast.LENGTH_LONG).show();
                        }
                      });
                }
              }
            });
  }

  private static String firstLine(String s) {
    if (s == null) return "";
    int i = s.indexOf('\n');
    String line = i >= 0 ? s.substring(0, i) : s;
    return line.length() > 90 ? line.substring(0, 90) + "…" : line;
  }
}
