package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 游戏模式：五档套餐（省电/均衡/性能/持续稳定/自定义）+ 当前状态 + 恢复默认，需要 Root。 */
public final class GameModePage {
  private final Activity a;
  private final LinearLayout root;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView stateView;
  private Button hudBtn;
  private final List<TextView> checks = new ArrayList<>();
  private final List<LinearLayout> rows = new ArrayList<>();
  private volatile String gpuNode = "";
  private volatile List<String> govOptions = new ArrayList<>();
  private volatile List<Long> gpuFreqs = new ArrayList<>();

  private static final String[] NAMES = {"省电", "均衡", "性能", "持续稳定", "自定义"};
  private static final String[] DESCS = {
    "降低 CPU/GPU 上限，控制耗电和温度。",
    "日常游戏：CPU 中等下限，GPU 中档。",
    "高负载游戏：提高 CPU/GPU 下限，保留系统温控。",
    "长局优先：中高下限、较低上限，减少热降频波动。",
    "自己选：CPU governor、GPU 上下限。"
  };

  public GameModePage(Activity activity) {
    a = activity;
    root = new LinearLayout(a);
    gpuNode = detectGpuNode();
  }

  /** v11.3：通用 GPU 节点探测（kgsl / mali / devfreq），不再写死高通路径 */
  private static String detectGpuNode() {
    String[] fixed = {"/sys/class/kgsl/kgsl-3d0/devfreq", "/sys/class/misc/mali0/device/devfreq"};
    for (String p : fixed) {
      if (new java.io.File(p, "min_freq").exists()) return p;
    }
    try {
      java.io.File[] dirs = new java.io.File("/sys/class/devfreq").listFiles();
      if (dirs != null) {
        for (java.io.File d : dirs) {
          String n = readFile(d.getAbsolutePath() + "/name");
          if (n != null
              && (n.contains("gpu") || n.contains("mali") || n.contains("kgsl"))
              && new java.io.File(d, "min_freq").exists()) return d.getAbsolutePath();
        }
        for (java.io.File d : dirs) {
          if (!new java.io.File(d, "min_freq").exists()
              || !new java.io.File(d, "max_freq").exists()) continue;
          String n = d.getName().toLowerCase();
          if (n.contains("ufs")
              || n.contains("storage")
              || n.contains("ddr")
              || n.contains("bus")
              || n.contains("llcc")) continue;
          return d.getAbsolutePath();
        }
      }
    } catch (Throwable ignored) {
    }
    return "";
  }

  private static String readFile(String p) {
    try {
      java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(p));
      String s = r.readLine();
      r.close();
      return s == null ? "" : s.trim();
    } catch (Throwable t) {
      return "";
    }
  }

  private int dp(float v) {
    return (int) (v * a.getResources().getDisplayMetrics().density);
  }

  private String prefs() {
    return "lk_prefs";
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
    title.setText("游戏模式");
    title.setTextSize(23);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    titleBox.addView(title);
    TextView titleSub = new TextView(a);
    titleSub.setText("CPU / GPU 频率、温控与刷新率");
    titleSub.setTextSize(11.5f);
    titleSub.setTextColor(Color.parseColor("#7B8794"));
    titleBox.addView(titleSub);
    top.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
    root.addView(top);

    ScrollView sv = new ScrollView(a);
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(8), dp(16), dp(24));
    sv.addView(box);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

    TextView desc = new TextView(a);
    desc.setText("五档性能套餐：按本机实际 CPU 集群/GPU 档位动态适配。\n温控保持系统默认；耗电和发热是代价，退出游戏请恢复默认。");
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

    stateView = new TextView(a);
    stateView.setTextSize(12.5f);
    stateView.setTextColor(Color.parseColor("#334155"));
    stateView.setLineSpacing(dp(2), 1.1f);
    stateView.setPadding(dp(16), dp(14), dp(16), dp(14));
    GradientDrawable sbg = new GradientDrawable();
    sbg.setColor(Color.parseColor("#F9FFFFFF"));
    sbg.setCornerRadius(dp(18));
    sbg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    stateView.setBackground(sbg);
    stateView.setElevation(dp(1));
    box.addView(stateView);

    // v11.3：屏幕刷新率（按硬件上限收敛）
    boolean refreshOk = RomCaps.hasRefreshRange(a);
    TextView rrTitle = new TextView(a);
    rrTitle.setText(
        "屏幕刷新率 · 硬件上限 " + RefreshRate.maxHz(a) + " Hz · 当前 " + RefreshRate.currentHz(a) + " Hz");
    rrTitle.setTextSize(12.5f);
    rrTitle.setTextColor(Color.parseColor("#475569"));
    rrTitle.setPadding(dp(4), dp(14), 0, dp(6));
    box.addView(rrTitle);
    Button rrBtn = new Button(a);
    rrBtn.setText("设置刷新率（60 / 90 / 120 / 最高 / 跟随系统）");
    styleActionButton(rrBtn, "#EEF4FF", "#2563EB");
    rrBtn.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            showRefreshDialog();
          }
        });
    if (refreshOk) box.addView(rrBtn);
    else rrTitle.setVisibility(View.GONE);

    Button autoBtn = new Button(a);
    autoBtn.setText("✨ 一键优化（自动适配本机）");
    styleActionButton(autoBtn, "#EFF6FF", "#1D4ED8");
    autoBtn.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            run("auto", "一键优化");
          }
        });
    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(46));
    alp.topMargin = dp(12);
    alp.bottomMargin = dp(4);
    box.addView(autoBtn, alp);

    hudBtn = new Button(a);
    hudBtn.setText(GameHud.isShown() ? "悬浮窗：隐藏" : "悬浮窗：显示");
    styleActionButton(hudBtn, "#F0F9FF", "#0369A1");
    hudBtn.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            boolean show = !GameHud.isShown();
            GameAuto.setHudEnabled(a, show);
            hudBtn.setText(show ? "悬浮窗：隐藏" : "悬浮窗：显示");
          }
        });
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, dp(46));
    hlp.topMargin = dp(4);
    hlp.bottomMargin = dp(8);
    box.addView(hudBtn, hlp);

    int current = a.getSharedPreferences(prefs(), 0).getInt("game_profile", 0);
    for (int i = 0; i < NAMES.length; i++) {
      box.addView(profileRow(i, current == i + 1));
    }

    Button reset = new Button(a);
    reset.setText("恢复默认");
    reset.setAllCaps(false);
    styleActionButton(reset, "#F8FAFC", "#475569");
    reset.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            run("reset", "恢复默认");
          }
        });
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, dp(46));
    rlp.topMargin = dp(16);
    box.addView(reset, rlp);

    box.addView(LogPanel.build(a, ModuleLogs.GAME, 12));

    ui.post(ticker);
    detectAsync();
    refreshState();
    // 外部可触发恢复默认：am start ... --es mode game --ez reset true
    try {
      if (a.getIntent() != null && a.getIntent().getBooleanExtra("reset", false)) {
        ui.post(
            new Runnable() {
              public void run() {
                GameModePage.this.run("reset", "恢复默认");
              }
            });
      }
    } catch (Throwable ignored) {
    }
    return root;
  }

  private void styleActionButton(Button b, String bgColor, String textColor) {
    b.setTextSize(13);
    b.setTypeface(null, 1);
    b.setTextColor(Color.parseColor(textColor));
    b.setAllCaps(false);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor(bgColor));
    bg.setCornerRadius(dp(16));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    b.setBackground(bg);
    b.setMinHeight(dp(46));
    b.setStateListAnimator(null);
    b.setPadding(dp(14), dp(10), dp(14), dp(10));
  }

  private LinearLayout profileRow(final int idx, boolean selected) {
    LinearLayout row = new LinearLayout(a);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(16), dp(14), dp(16), dp(14));
    row.setBackground(profileBackground(selected));
    rows.add(row);
    row.setElevation(dp(1));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, dp(10), 0, 0);
    row.setLayoutParams(lp);

    LinearLayout col = new LinearLayout(a);
    col.setOrientation(LinearLayout.VERTICAL);
    TextView name = new TextView(a);
    name.setText(NAMES[idx]);
    name.setTextSize(15);
    name.setTypeface(null, 1);
    name.setTextColor(Color.parseColor("#1F2937"));
    col.addView(name);
    TextView d = new TextView(a);
    d.setText(DESCS[idx]);
    d.setTextSize(11.5f);
    d.setTextColor(Color.parseColor("#7B8794"));
    d.setPadding(0, dp(3), 0, 0);
    col.addView(d);
    row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

    final TextView check = new TextView(a);
    check.setText(selected ? "✓" : "");
    check.setTextSize(18);
    check.setTextColor(Color.parseColor("#2563EB"));
    row.addView(check);
    checks.add(check);

    row.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            if (idx == 4) {
              customDialog();
              return;
            }
            if (idx == 3) {
              new AlertDialog.Builder(a)
                  .setTitle("持续稳定")
                  .setMessage("提高 CPU/GPU 下限但保留系统温控，约 55%~90% / 60%~85%。\n适合长局游戏，减少温度升高后的突然掉帧；峰值性能低于「性能」档。确定？")
                  .setPositiveButton(
                      "确定",
                      new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d2, int w) {
                          run("4", "持续稳定");
                        }
                      })
                  .setNegativeButton("取消", null)
                  .show();
              return;
            }
            run(String.valueOf(idx + 1), NAMES[idx]);
          }
        });
    return row;
  }

  private GradientDrawable profileBackground(boolean selected) {
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(selected ? Color.parseColor("#EEF4FF") : Color.parseColor("#F9FFFFFF"));
    bg.setCornerRadius(dp(18));
    bg.setStroke(dp(1), Color.parseColor(selected ? "#93C5FD" : "#E2E8F0"));
    return bg;
  }

  private void markSelected(int profile) {
    for (int i = 0; i < checks.size(); i++) {
      checks.get(i).setText(profile == i + 1 ? "✓" : "");
    }
    for (int i = 0; i < rows.size(); i++) {
      rows.get(i).setBackground(profileBackground(profile == i + 1));
    }
  }

  // ------------------------------------------------------------------ 自定义

  private void customDialog() {
    final List<String> govs =
        govOptions.isEmpty()
            ? java.util.Arrays.asList("schedutil", "performance", "powersave")
            : govOptions;
    List<Long> freqs = gpuFreqs;
    if (freqs.isEmpty()) {
      freqs = new ArrayList<>();
      freqs.add(220000000L);
      freqs.add(515000000L);
      freqs.add(710000000L);
      freqs.add(900000000L);
    }

    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(8), dp(20), dp(8));

    final Spinner gov = new Spinner(a);
    gov.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, govs));
    styleSpinner(gov);
    addLabeled(box, "CPU governor（本机可用）", gov);

    final List<Long> freqList = freqs;
    final Spinner gmin = new Spinner(a);
    final Spinner gmax = new Spinner(a);
    List<String> labels = new ArrayList<>();
    for (Long f : freqList) labels.add((f / 1000000) + " MHz");
    ArrayAdapter<String> fa =
        new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, labels);
    gmin.setAdapter(fa);
    gmax.setAdapter(fa);
    gmin.setSelection(0);
    gmax.setSelection(freqList.size() - 1);
    styleSpinner(gmin);
    styleSpinner(gmax);
    addLabeled(box, "GPU 最低", gmin);
    addLabeled(box, "GPU 最高", gmax);


    new AlertDialog.Builder(a)
        .setTitle("自定义")
        .setView(box)
        .setPositiveButton(
            "应用",
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                String g = (String) gov.getSelectedItem();
                int li = Math.max(0, Math.min(freqList.size() - 1, gmin.getSelectedItemPosition()));
                int hi2 =
                    Math.max(0, Math.min(freqList.size() - 1, gmax.getSelectedItemPosition()));
                long lo = freqList.get(li);
                long hi = freqList.get(hi2);
                if (lo > hi) {
                  long t = lo;
                  lo = hi;
                  hi = t;
                }
                run("custom " + g + " " + lo + " " + hi, "自定义");
                a.getSharedPreferences(prefs(), 0).edit().putInt("game_profile", 5).apply();
                markSelected(5);
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  /** 刷新率选择：超过硬件上限自动回退 */
  private void addGameDialog() {
    final android.widget.EditText et = new android.widget.EditText(a);
    et.setHint("com.tencent.tmgp.sgame");
    new android.app.AlertDialog.Builder(a)
        .setTitle("添加游戏包名")
        .setView(et)
        .setPositiveButton(
            "保存",
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                String pkg = et.getText() == null ? "" : et.getText().toString().trim();
                if (pkg.isEmpty()) return;
                java.util.Set<String> set =
                    new java.util.HashSet<>(
                        a.getSharedPreferences(prefs(), 0)
                            .getStringSet("game_pkgs", new java.util.HashSet<String>()));
                set.add(pkg);
                a.getSharedPreferences(prefs(), 0).edit().putStringSet("game_pkgs", set).apply();
                Toast.makeText(a, "已加入游戏列表", Toast.LENGTH_SHORT).show();
                a.recreate();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void buildGameList(LinearLayout box, final TextView tip) {
    Bg.run("lk-game-list", 
            new Runnable() {
              public void run() {
                final java.util.List<String[]> games = new java.util.ArrayList<>();
                try {
                  android.content.pm.PackageManager pm = a.getPackageManager();
                  java.util.List<android.content.pm.ApplicationInfo> apps =
                      pm.getInstalledApplications(android.content.pm.PackageManager.GET_META_DATA);
                  for (android.content.pm.ApplicationInfo ai : apps) {
                    boolean game =
                        ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME
                            || GameAuto.knownBigGame(ai.packageName);
                    if (!game) continue;
                    if (ai.packageName.equals(a.getPackageName())) continue;
                    String label = String.valueOf(pm.getApplicationLabel(ai));
                    games.add(new String[] {ai.packageName, label});
                  }
                  java.util.Collections.sort(
                      games,
                      new java.util.Comparator<String[]>() {
                        public int compare(String[] x, String[] y) {
                          return x[1].compareTo(y[1]);
                        }
                      });
                } catch (Throwable ignored) {
                }
                ui.post(
                    new Runnable() {
                      public void run() {
                        tip.setText(
                            games.isEmpty()
                                ? "未发现游戏（可在下方手动添加包名）"
                                : ("已识别 " + games.size() + " 个游戏，点名字单独设置"));
                        if (games.isEmpty()) return;
                        for (final String[] g : games) {
                          LinearLayout row = new LinearLayout(a);
                          row.setGravity(Gravity.CENTER_VERTICAL);
                          row.setPadding(dp(14), dp(12), dp(14), dp(12));
                          android.graphics.drawable.GradientDrawable bg =
                              new android.graphics.drawable.GradientDrawable();
                          bg.setColor(Color.WHITE);
                          bg.setCornerRadius(dp(12));
                          row.setBackground(bg);
                          TextView tv = new TextView(a);
                          int prof =
                              a.getSharedPreferences(prefs(), 0).getInt("game_prof_" + g[0], 0);
                          int hz = a.getSharedPreferences(prefs(), 0).getInt("game_hz_" + g[0], 0);
                          String ps = prof <= 0 ? "默认" : NAMES[Math.min(4, prof - 1)];
                          String hs = hz <= 0 ? "跟随系统" : hz + "Hz";
                          tv.setText(g[1] + "\n" + ps + " · " + hs);
                          tv.setTextSize(13);
                          tv.setTextColor(Color.parseColor("#1F2937"));
                          row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
                          TextView arrow = new TextView(a);
                          arrow.setText("›");
                          arrow.setTextSize(20);
                          arrow.setTextColor(Color.parseColor("#94A3B8"));
                          row.addView(arrow);
                          row.setOnClickListener(
                              new View.OnClickListener() {
                                public void onClick(View v) {
                                  gameDialog(g[0], g[1]);
                                }
                              });
                          LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                          lp.topMargin = dp(6);
                          box.addView(row, lp);
                        }
                      }
                    });
              }
            });
  }

  private void gameDialog(final String pkg, final String label) {
    final String[] profs = {"跟随全局", "省电", "均衡", "性能", "持续稳定"};
    new android.app.AlertDialog.Builder(a)
        .setTitle(label + "\n选择套餐")
        .setItems(
            profs,
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                a.getSharedPreferences(prefs(), 0)
                    .edit()
                    .putInt("game_prof_" + pkg, w == 0 ? 0 : w)
                    .apply();
                hzDialog(pkg, label);
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void hzDialog(final String pkg, final String label) {
    final int max = RefreshRate.maxHz(a);
    final String[] items = {"跟随系统", "60 Hz", "90 Hz", "120 Hz", "最高（" + max + " Hz）"};
    new android.app.AlertDialog.Builder(a)
        .setTitle(label + "\n选择刷新率")
        .setItems(
            items,
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                int hz = w == 0 ? 0 : (w == 4 ? max : 60 + (w - 1) * 30);
                a.getSharedPreferences(prefs(), 0).edit().putInt("game_hz_" + pkg, hz).apply();
                Toast.makeText(a, "已保存 " + label, Toast.LENGTH_SHORT).show();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void showRefreshDialog() {
    final int max = RefreshRate.maxHz(a);
    final String[] items = {"跟随系统", "60 Hz", "90 Hz", "120 Hz", "最高（" + max + " Hz）"};
    new android.app.AlertDialog.Builder(a)
        .setTitle("屏幕刷新率\n硬件最高 " + max + " Hz")
        .setItems(
            items,
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                if (w == 0) {
                  RefreshRate.followSystem();
                  a.getSharedPreferences(prefs(), 0).edit().putInt("game_refresh_rate", 0).apply();
                  return;
                }
                int want = w == 4 ? max : 60 + (w - 1) * 30;
                int got = RefreshRate.apply(a, want);
                a.getSharedPreferences(prefs(), 0).edit().putInt("game_refresh_rate", got).apply();
                android.widget.Toast.makeText(
                        a,
                        want > max
                            ? ("硬件最高 " + max + "Hz，已回退到 " + got + "Hz")
                            : ("已设置 " + got + "Hz"),
                        android.widget.Toast.LENGTH_SHORT)
                    .show();
                refreshState();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void styleSpinner(Spinner sp) {
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F9FFFFFF"));
    bg.setCornerRadius(dp(16));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    try {
      android.graphics.drawable.Drawable arrow = a.getDrawable(android.R.drawable.arrow_down_float);
      if (arrow != null) {
        arrow = arrow.mutate();
        arrow.setTint(Color.parseColor("#94A3B8"));
        android.graphics.drawable.LayerDrawable layers =
            new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[] {bg, arrow});
        layers.setLayerGravity(1, Gravity.END | Gravity.CENTER_VERTICAL);
        layers.setLayerInset(1, 0, 0, dp(14), 0);
        sp.setBackground(layers);
      } else sp.setBackground(bg);
    } catch (Throwable ignored) { sp.setBackground(bg); }
    sp.setPadding(dp(14), dp(10), dp(38), dp(10));
    sp.setMinimumHeight(dp(48));
  }

  private void addLabeled(LinearLayout parent, String label, View v) {
    TextView t = new TextView(a);
    t.setText(label);
    t.setTextSize(11);
    t.setTextColor(Color.parseColor("#64748B"));
    t.setPadding(0, dp(8), 0, 0);
    parent.addView(t);
    parent.addView(v);
  }

  /** 确保脚本已释放到 files/tune 下。 */
  private File ensureScript() {
    try {
      File dir = new File(a.getFilesDir(), "tune");
      dir.mkdirs();
      File f = new File(dir, "game_profile.sh");
      // 每次进入页面都从 APK assets 覆盖，避免旧版写死频率脚本继续生效。
      InputStream in = a.getAssets().open("tune/game_profile.sh");
      FileOutputStream out = new FileOutputStream(f);
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) out.write(b, 0, n);
      out.close();
      in.close();
      return f;
    } catch (Throwable t) {
      return null;
    }
  }

  /** 探测本机 GPU 节点 / governor 列表 / GPU 频率档位。 */
  private void detectAsync() {
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  File f = ensureScript();
                  if (f == null) return;
                  String out = Shell.run("sh " + f.getAbsolutePath() + " detect 2>&1");
                  if (out == null) return;
                  List<String> govs = new ArrayList<>();
                  List<Long> freqs = new ArrayList<>();
                  String node = null;
                  for (String line : out.split("\n")) {
                    line = line.trim();
                    if (line.startsWith("GPU=")) {
                      node = line.substring(4).trim();
                    } else if (line.startsWith("GOVS=")) {
                      for (String g : line.substring(5).trim().split("\\s+")) {
                        if (!g.isEmpty()) govs.add(g);
                      }
                    } else if (line.startsWith("GFREQS=")) {
                      for (String p : line.substring(7).trim().split("\\s+")) {
                        try {
                          long v = Long.parseLong(p.trim());
                          if (v > 0) freqs.add(v);
                        } catch (Throwable ignored) {
                        }
                      }
                    }
                  }
                  if (node != null && !node.isEmpty() && !"none".equals(node)) gpuNode = node;
                  if (!govs.isEmpty()) govOptions = govs;
                  if (!freqs.isEmpty()) {
                    java.util.Collections.sort(freqs);
                    gpuFreqs = freqs;
                  }
                  StringBuilder sb = new StringBuilder();
                  sb.append("探测：GPU=")
                      .append(gpuNode.contains("none") ? "未找到" : gpuNode)
                      .append(" · governor ")
                      .append(govOptions.size())
                      .append(" 个")
                      .append(" · GPU 档位 ")
                      .append(gpuFreqs.size())
                      .append(" 个");
                  ModuleLogs.add(ModuleLogs.GAME, sb.toString());
                } catch (Throwable ignored) {
                }
              }
            });
  }

  // ------------------------------------------------------------------ 执行

  private void run(final String args, final String label) {
    if (!Shell.available()) {
      Toast.makeText(a, "游戏模式需要 Root/Shizuku", Toast.LENGTH_SHORT).show();
      return;
    }
    ModuleLogs.add(ModuleLogs.GAME, "应用套餐：" + label);
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  File f = ensureScript();
                  if (f == null) throw new RuntimeException("脚本释放失败");
                  String cmd = "sh " + f.getAbsolutePath() + " " + args + " 2>&1";
                  final String out = RootShell.isAvailable() ? RootShell.run(cmd) : Shell.run(cmd);
                  ModuleLogs.add(ModuleLogs.GAME, "结果：" + firstLine(out));
                  if (!args.startsWith("reset")) {
                    int p = 5;
                    if ("auto".equals(args.split(" ")[0])) p = 2;
                    try {
                      if (!"auto".equals(args.split(" ")[0])) {
                        p = Integer.parseInt(args.split(" ")[0]);
                      }
                    } catch (Throwable ignored) {
                    }
                    if (out != null) {
                      for (String ln : out.split("\n")) {
                        if (ln.trim().startsWith("AUTO_PROFILE=")) {
                          try {
                            p = Integer.parseInt(ln.trim().substring("AUTO_PROFILE=".length()).trim());
                          } catch (Throwable ignored2) {
                          }
                        }
                      }
                    }
                    final int prof = p;
                    a.getSharedPreferences(prefs(), 0)
                        .edit()
                        .putInt("game_profile", prof)
                        .putInt("game_auto_profile", prof)
                        .apply();
                    ui.post(
                        new Runnable() {
                          public void run() {
                            markSelected(prof);
                          }
                        });
                  } else {
                    a.getSharedPreferences(prefs(), 0).edit().putInt("game_profile", 0).apply();
                    ui.post(
                        new Runnable() {
                          public void run() {
                            markSelected(0);
                          }
                        });
                  }
                  ui.post(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, label + " · 已应用", Toast.LENGTH_SHORT).show();
                          refreshState();
                        }
                      });
                } catch (Throwable t) {
                  ModuleLogs.add(ModuleLogs.GAME, "执行失败：" + t);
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
    String[] lines = s.trim().split("\n");
    String out = lines.length > 0 ? lines[0] : "";
    return out.length() > 80 ? out.substring(0, 80) + "…" : out;
  }

  // ------------------------------------------------------------------ 状态

  private final Runnable ticker =
      new Runnable() {
        @Override
        public void run() {
          if (a.isFinishing() || a.isDestroyed()) return;
          if (stateView.getWindowToken() == null) {
            ui.postDelayed(this, 2000L);
            return;
          }
          refreshState();
          ui.postDelayed(this, 2000L);
        }
      };

  private void refreshState() {
    if (hudBtn != null) {
      hudBtn.setText(GameHud.isShown() ? "悬浮窗：隐藏" : "悬浮窗：显示");
    }
    Bg.run(
            new Runnable() {
              public void run() {
                String gov = read("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor");
                String s0 = read("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq");
                String s4 = read("/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq");
                String s7 = read("/sys/devices/system/cpu/cpu7/cpufreq/scaling_cur_freq");
                String gpuPath =
                    (gpuNode == null || gpuNode.isEmpty())
                        ? "/sys/class/kgsl/kgsl-3d0/devfreq"
                        : gpuNode;
                String g = read(gpuPath + "/cur_freq");
                if (g.isEmpty()) {
                  try {
                    String out = Shell.run("cat " + gpuPath + "/cur_freq 2>/dev/null");
                    if (out != null) g = out.trim();
                  } catch (Throwable ignored) {
                  }
                }
                final String text =
                    "CPU governor："
                        + (gov.isEmpty() ? "—" : gov)
                        + "\nCPU0 "
                        + mhz(s0)
                        + " · CPU4 "
                        + mhz(s4)
                        + " · CPU7 "
                        + mhz(s7)
                        + " · GPU "
                        + gpuMhz(g)
                        + "\n帧统计："
                        + (GameFrameStats.last(a).isEmpty()
                            ? "未采样（进入游戏后自动采样）"
                            : GameFrameStats.last(a))
                        + "\n自适应："
                        + (a.getSharedPreferences(prefs(), 0)
                                .getString("game_adaptive_text", "")
                                .isEmpty()
                            ? "未运行"
                            : a.getSharedPreferences(prefs(), 0)
                                .getString("game_adaptive_text", ""));
                ui.post(
                    new Runnable() {
                      public void run() {
                        if (stateView != null) stateView.setText(text);
                      }
                    });
              }
            });
  }

  /** v11.2：sysfs 世界可读，直接读文件，不再每 2 秒起 4 个 su。 */
  private String read(String path) {
    java.io.FileInputStream in = null;
    try {
      in = new java.io.FileInputStream(path);
      byte[] b = new byte[128];
      int n = in.read(b);
      if (n <= 0) return "";
      return new String(b, 0, n).trim();
    } catch (Throwable ignored) {
      return "";
    } finally {
      try {
        if (in != null) in.close();
      } catch (Throwable ignored) {
      }
    }
  }

  private String gpuMhz(String raw) {
    try {
      long v = Long.parseLong(raw.trim());
      // SurfaceFlinger/KGSL devfreq is Hz; Mali/sysfs may be kHz.
      if (v >= 10000000L) return (v / 1000000L) + "MHz";
      return (v / 1000L) + "MHz";
    } catch (Throwable ignored) {
      return "—";
    }
  }

  private String mhz(String raw) {
    try {
      long v = Long.parseLong(raw.trim());
      return (v / 1000) + "MHz";
    } catch (Throwable ignored) {
      return "—";
    }
  }
}
