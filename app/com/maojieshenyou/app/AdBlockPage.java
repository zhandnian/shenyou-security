package com.maojieshenyou.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/** 广告拦截：总开关、运行通道/拦截模式、拦截次数入口。开启前先做上游 DNS 预检。 */
public final class AdBlockPage {
  private final Activity a;
  private final LinearLayout root;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private TextView status;
  private Switch sw;
  private Spinner channelSpinner;
  private Spinner modeSpinner;
  private TextView stopBtn;
  private volatile boolean busy;

  public static final int VPN_REQ = 0xADB1;

  public static void onResult(Activity a, int resultCode) {
    if (resultCode == Activity.RESULT_OK) {
      a.getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("adblock_need_consent", false)
          .putBoolean("adblock_user_off", false)
          .putLong("adblock_auto_off_at", 0L)
          .apply();
      a.startService(new Intent(a, startClass(a)));
    } else {
      a.getSharedPreferences("lk_prefs", 0).edit().putBoolean("adblock_vpn_on", false).apply();
    }
  }

  /** 有 Root 走 iptables 重定向（真正能拦），否则退回 VpnService。 */
  private static Class<?> startClass(Activity a) {
    try {
      if (RootShell.isAvailableCached()) return AdBlockDnsService.class;
    } catch (Throwable ignored) {
    }
    return AdBlockVpnService.class;
  }

  private static final String[] CHANNELS = {"Root", "Shizuku / 无线ADB"};
  private static final String[] MODES_ROOT = {"极速（RST）（推荐）", "快速（NXDOMAIN）", "彻底（HTTP 204）"};
  private static final String[] MODES_SHELL = {"快速（NXDOMAIN）（推荐）", "彻底（HTTP 204）"};

  private final Runnable ticker =
      new Runnable() {
        @Override
        public void run() {
          if (a.isFinishing() || a.isDestroyed()) return;
          if (root.getWindowToken() == null) return;
          sync();
          ui.postDelayed(this, 1000);
        }
      };

  public AdBlockPage(Activity activity) {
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
    title.setText("广告拦截");
    title.setTextSize(23);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    titleBox.addView(title);
    TextView titleSub = new TextView(a);
    titleSub.setText("本地 DNS 拦截 · 随时可停");
    titleSub.setTextSize(11.5f);
    titleSub.setTextColor(Color.parseColor("#7B8794"));
    titleBox.addView(titleSub);
    top.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
    sw = new Switch(a);
    sw.setChecked(false);
    sw.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            toggle();
          }
        });
    top.addView(sw, new LinearLayout.LayoutParams(-2, -2));
    root.addView(top);

    ScrollView sv = new ScrollView(a);
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(8), dp(16), dp(24));
    sv.addView(box);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

    // 说明单独占满一行，避免和按钮挤在一起把文字截断
    TextView desc = new TextView(a);
    desc.setText("本地 DNS 拦截广告域名，不需要 Root。\n开启后会持续占用本地 VPN 或 DNS 通道。");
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

    // 右上角「停止拦截」：和通知栏的停止是同一套逻辑
    LinearLayout stopRow = new LinearLayout(a);
    stopRow.setOrientation(LinearLayout.HORIZONTAL);
    stopRow.setGravity(Gravity.END);
    stopRow.setPadding(0, dp(12), 0, dp(10));
    stopBtn = new TextView(a);
    stopBtn.setText("停止拦截");
    stopBtn.setTextSize(12);
    stopBtn.setTextColor(Color.parseColor("#B91C1C"));
    stopBtn.setGravity(Gravity.CENTER);
    stopBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
    GradientDrawable stopBg = new GradientDrawable();
    stopBg.setColor(Color.parseColor("#FEE2E2"));
    stopBg.setCornerRadius(dp(16));
    stopBtn.setBackground(stopBg);
    stopBtn.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            stopNow(false);
          }
        });
    TextView forceBtn = new TextView(a);
    forceBtn.setText("强制清理");
    forceBtn.setTextSize(12);
    forceBtn.setTextColor(Color.parseColor("#B45309"));
    forceBtn.setGravity(Gravity.CENTER);
    forceBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
    GradientDrawable forceBg = new GradientDrawable();
    forceBg.setColor(Color.parseColor("#FFF7ED"));
    forceBg.setCornerRadius(dp(16));
    forceBtn.setBackground(forceBg);
    forceBtn.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            forceClean();
          }
        });
    TextView whiteBtn = new TextView(a);
    whiteBtn.setText("域名白名单");
    whiteBtn.setTextSize(12);
    whiteBtn.setTextColor(Color.parseColor("#2563EB"));
    whiteBtn.setGravity(Gravity.CENTER);
    whiteBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
    GradientDrawable whiteBg = new GradientDrawable();
    whiteBg.setColor(Color.parseColor("#EEF4FF"));
    whiteBg.setCornerRadius(dp(16));
    whiteBtn.setBackground(whiteBg);
    whiteBtn.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            showDomainWhitelist();
          }
        });
    stopRow.addView(whiteBtn);
    stopRow.addView(forceBtn);
    stopRow.addView(stopBtn);
    box.addView(stopRow);

    TextView chLabel = new TextView(a);
    chLabel.setText("运行通道");
    chLabel.setTextSize(11.5f);
    chLabel.setTextColor(Color.parseColor("#7B8794"));
    box.addView(chLabel);
    channelSpinner = new Spinner(a);
    ArrayAdapter<String> ca =
        new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, CHANNELS);
    channelSpinner.setAdapter(ca);
    styleSpinner(channelSpinner);
    box.addView(channelSpinner);

    TextView modeLabel = new TextView(a);
    modeLabel.setText("拦截模式");
    modeLabel.setTextSize(11.5f);
    modeLabel.setTextColor(Color.parseColor("#7B8794"));
    modeLabel.setPadding(0, dp(8), 0, 0);
    box.addView(modeLabel);
    modeSpinner = new Spinner(a);
    styleSpinner(modeSpinner);
    box.addView(modeSpinner);

    status = new TextView(a);
    status.setTextSize(12.5f);
    status.setTextColor(Color.parseColor("#7B8794"));
    status.setPadding(dp(4), dp(14), dp(4), dp(8));
    box.addView(status);

    box.addView(buildStatsEntry());
    box.addView(LogPanel.build(a, ModuleLogs.AD, 12));

    String ch = a.getSharedPreferences("lk_prefs", 0).getString("adblock_channel", "root");
    int ci = "root".equals(ch) ? 0 : 1;
    channelSpinner.setSelection(ci);
    rebuildModes(ci == 0);
    channelSpinner.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          @Override
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            String c = pos == 0 ? "root" : "shell";
            String oldC = a.getSharedPreferences("lk_prefs", 0).getString("adblock_channel", "root");
            a.getSharedPreferences("lk_prefs", 0).edit().putString("adblock_channel", c).apply();
            if (!c.equals(oldC)) {
              ModuleLogs.add(ModuleLogs.AD, "运行通道切换为 " + (pos == 0 ? "Root" : "Shizuku / 无线ADB"));
            }
            rebuildModes(pos == 0);
          }

          @Override
          public void onNothingSelected(AdapterView<?> p) {}
        });
    sync();
    ui.postDelayed(ticker, 1000);
    return root;
  }

  /** 「拦截次数 ›」入口：点击进入独立的统计页。 */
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
      } else {
        sp.setBackground(bg);
      }
    } catch (Throwable ignored) {
      sp.setBackground(bg);
    }
    sp.setPadding(dp(14), dp(10), dp(38), dp(10));
    sp.setMinimumHeight(dp(48));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(6);
    sp.setLayoutParams(lp);
  }

  private View buildStatsEntry() {
    LinearLayout entry = new LinearLayout(a);
    entry.setOrientation(LinearLayout.HORIZONTAL);
    entry.setGravity(Gravity.CENTER_VERTICAL);
    entry.setPadding(dp(16), dp(15), dp(16), dp(15));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F9FFFFFF"));
    bg.setCornerRadius(dp(18));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    entry.setBackground(bg);
    entry.setElevation(dp(1));
    entry.setClickable(true);

    TextView label = new TextView(a);
    label.setText("拦截次数");
    label.setTextSize(15);
    label.setTypeface(null, 1);
    label.setTextColor(Color.parseColor("#0F172A"));
    entry.addView(label, new LinearLayout.LayoutParams(0, -2, 1));

    TextView arrow = new TextView(a);
    arrow.setText("›");
    arrow.setTextSize(20);
    arrow.setTextColor(Color.parseColor("#94A3B8"));
    entry.addView(arrow);

    entry.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            Intent it = new Intent(a, (Class<?>) WhitelistActivity.class);
            it.putExtra(WhitelistActivity.EXTRA_MODE, "adstats");
            a.startActivity(it);
          }
        });

    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, dp(6), 0, 0);
    entry.setLayoutParams(lp);
    return entry;
  }

  private void rebuildModes(boolean rootChannel) {
    String saved =
        a.getSharedPreferences("lk_prefs", 0)
            .getString("adblock_mode", rootChannel ? "rst" : "nxdomain");
    String[] modes = rootChannel ? MODES_ROOT : MODES_SHELL;
    ArrayAdapter<String> ma =
        new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, modes);
    modeSpinner.setAdapter(ma);
    int sel = 0;
    for (int i = 0; i < modes.length; i++) {
      if (rootChannel && saved.equals("rst") && i == 0) sel = i;
      if (saved.equals("nxdomain") && modes[i].startsWith("快速")) sel = i;
      if (saved.equals("http204") && modes[i].startsWith("彻底")) sel = i;
    }
    modeSpinner.setSelection(sel);
    modeSpinner.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          @Override
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            String m =
                (rootChannel
                    ? (pos == 0 ? "rst" : (pos == 1 ? "nxdomain" : "http204"))
                    : (pos == 0 ? "nxdomain" : "http204"));
            String oldM = a.getSharedPreferences("lk_prefs", 0).getString("adblock_mode", "rst");
            a.getSharedPreferences("lk_prefs", 0).edit().putString("adblock_mode", m).apply();
            if (!m.equals(oldM)) {
              ModuleLogs.add(ModuleLogs.AD, "拦截模式切换为 " + modes[pos]);
            }
          }

          @Override
          public void onNothingSelected(AdapterView<?> p) {}
        });
  }

  /** 每秒同步一次真实状态（服务自己会写 adblock_vpn_on / 心跳 / 自动关闭原因）。 */
  private void sync() {
    if (busy) return;
    android.content.SharedPreferences sp = a.getSharedPreferences("lk_prefs", 0);
    boolean on = sp.getBoolean("adblock_vpn_on", false);
    long autoOff = sp.getLong("adblock_auto_off_at", 0L);

    sw.setChecked(on);
    if (on) {
      status.setText("状态：运行中");
    } else if (sp.getBoolean("adblock_user_off", false)
        && autoOff > 0L
        && System.currentTimeMillis() - autoOff < 120000L) {
      status.setText("状态：已关闭（不会自动重开）");
    } else if (autoOff > 0L && System.currentTimeMillis() - autoOff < 120000L) {
      status.setText("状态：上游 DNS 异常，已自动关闭");
    } else {
      String err = sp.getString("adblock_last_error", "");
      if (err != null && err.length() > 0) {
        status.setText("状态：未开启（" + err + "）");
      } else {
        status.setText("状态：未开启");
      }
    }
    if (channelSpinner != null) channelSpinner.setEnabled(true);
    if (modeSpinner != null) modeSpinner.setEnabled(on);
    if (stopBtn != null) {
      stopBtn.setEnabled(on);
      stopBtn.setAlpha(on ? 1f : 0.45f);
    }
  }

  private void toggle() {
    if (busy) {
      sw.setChecked(a.getSharedPreferences("lk_prefs", 0).getBoolean("adblock_vpn_on", false));
      return;
    }
    final boolean want = sw.isChecked();
    if (!want) {
      stopNow(true);
      return;
    }

    busy = true;
    status.setText("状态：正在检查网络…");
    Bg.run(
            new Runnable() {
              public void run() {
                final boolean ok = preflight();
                ui.post(
                    new Runnable() {
                      public void run() {
                        busy = false;
                        if (!ok) {
                          sw.setChecked(false);
                          status.setText("状态：上游 DNS 不可达，已取消开启");
                          ModuleLogs.add(ModuleLogs.AD, "预检失败：当前网络无法解析域名，已取消开启");
                          Toast.makeText(a, "当前网络无法解析域名，已取消开启", Toast.LENGTH_LONG).show();
                          return;
                        }
                        startNow();
                      }
                    });
              }
            });
  }

  /** 关闭广告拦截：开关、右上角「停止拦截」、通知栏停止 走同一条路径。 */
  /** v11.3：域名白名单管理 */
  private void showDomainWhitelist() {
    final java.util.Set<String> set =
        new java.util.HashSet<>(
            a.getSharedPreferences("lk_prefs", 0)
                .getStringSet("adblock_white", new java.util.HashSet<String>()));
    String[] arr = set.toArray(new String[0]);
    final String[] items = new String[arr.length + 1];
    items[0] = "＋ 添加域名";
    for (int i = 0; i < arr.length; i++) items[i + 1] = arr[i] + "（点按删除）";
    new android.app.AlertDialog.Builder(a)
        .setTitle("广告拦截域名白名单\n当前 " + set.size() + " 条")
        .setItems(
            items,
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                if (w == 0) {
                  addDomainDialog();
                  return;
                }
                String dom = items[w].replace("（点按删除）", "");
                set.remove(dom);
                a.getSharedPreferences("lk_prefs", 0)
                    .edit()
                    .putStringSet("adblock_white", set)
                    .apply();
                Toast.makeText(a, "已移除 " + dom, Toast.LENGTH_SHORT).show();
              }
            })
        .setNegativeButton("关闭", null)
        .show();
  }

  private void addDomainDialog() {
    final android.widget.EditText et = new android.widget.EditText(a);
    et.setHint("example.com");
    new android.app.AlertDialog.Builder(a)
        .setTitle("添加白名单域名")
        .setView(et)
        .setPositiveButton(
            "保存",
            new android.content.DialogInterface.OnClickListener() {
              public void onClick(android.content.DialogInterface d, int w) {
                String dom =
                    et.getText() == null ? "" : et.getText().toString().trim().toLowerCase();
                if (dom.isEmpty()) return;
                java.util.Set<String> set =
                    new java.util.HashSet<>(
                        a.getSharedPreferences("lk_prefs", 0)
                            .getStringSet("adblock_white", new java.util.HashSet<String>()));
                set.add(dom);
                a.getSharedPreferences("lk_prefs", 0)
                    .edit()
                    .putStringSet("adblock_white", set)
                    .apply();
                Toast.makeText(a, "已加入白名单 " + dom, Toast.LENGTH_SHORT).show();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  /** v11.3：强制清理 iptables 链与 VPN，兜底"关不掉" */
  private void forceClean() {
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  StringBuilder cl = new StringBuilder();
                  for (String ch : new String[] {"lk_dns", "lk_dns6"}) {
                    for (String tb : new String[] {"filter", "nat"}) {
                      cl.append("iptables -t ").append(tb).append(" -D OUTPUT -j ").append(ch)
                          .append(" 2>/dev/null; iptables -t ").append(tb).append(" -F ").append(ch)
                          .append(" 2>/dev/null; iptables -t ").append(tb).append(" -X ").append(ch)
                          .append(" 2>/dev/null; ");
                      cl.append("ip6tables -t ").append(tb).append(" -D OUTPUT -j ").append(ch)
                          .append(" 2>/dev/null; ip6tables -t ").append(tb).append(" -F ").append(ch)
                          .append(" 2>/dev/null; ip6tables -t ").append(tb).append(" -X ").append(ch)
                          .append(" 2>/dev/null; ");
                    }
                  }
                  Shell.run(cl.toString());
                  try {
                    a.stopService(new android.content.Intent(a, AdBlockDnsService.class));
                  } catch (Throwable ignored) {
                  }
                  String left =
                      Shell.run(
                          "iptables -t filter -S 2>/dev/null | grep -c lk_dns6; "
                              + "iptables -t nat -S 2>/dev/null | grep -c lk_dns; "
                              + "ip6tables -t filter -S 2>/dev/null | grep -c lk_dns6; "
                              + "ip6tables -t nat -S 2>/dev/null | grep -c lk_dns");
                  final String msg = "已清理 iptables/VPN；残留链数：" + (left == null ? "0" : left.trim());
                  a.getSharedPreferences("lk_prefs", 0)
                      .edit()
                      .putBoolean("adblock_vpn_on", false)
                      .apply();
                  a.runOnUiThread(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                        }
                      });
                  ModuleLogs.add(ModuleLogs.AD, "强制清理：" + msg);
                } catch (Throwable t) {
                  a.runOnUiThread(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(a, "清理失败: " + t, Toast.LENGTH_LONG).show();
                        }
                      });
                }
              }
            });
  }

  private void stopNow(boolean fromSwitch) {
    final boolean wasOn = a.getSharedPreferences("lk_prefs", 0).getBoolean("adblock_vpn_on", false);
    a.getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean("adblock_vpn_on", false)
        .putBoolean("adblock_user_off", true)
        .putLong("adblock_auto_off_at", System.currentTimeMillis())
        .putLong("adblock_heartbeat", 0L)
        .apply();
    if (sw != null) sw.setChecked(false);
    status.setText("状态：正在停止…");
    ModuleLogs.add(ModuleLogs.AD, "关闭广告拦截（用户操作）");

    // 1) 先让服务自己优雅收尾（删 iptables 规则）
    try {
      a.startService(new Intent(a, AdBlockDnsService.class).setAction("stop"));
    } catch (Throwable ignored) {
    }
    try {
      a.stopService(new Intent(a, AdBlockVpnService.class));
    } catch (Throwable ignored) {
    }

    // 2) 后台硬清理 + 校验：服务被杀/收尾失败也要把规则删干净
    Bg.run(
            new Runnable() {
              public void run() {
                for (int i = 0; i < 4; i++) {
                  try {
                    RootShell.run(
                        "iptables -t nat -D OUTPUT -j lk_dns 2>/dev/null; iptables -t nat -F lk_dns"
                            + " 2>/dev/null; iptables -t nat -X lk_dns 2>/dev/null; ip6tables -D"
                            + " OUTPUT -j lk_dns6 2>/dev/null; ip6tables -F lk_dns6 2>/dev/null;"
                            + " ip6tables -X lk_dns6 2>/dev/null; ip6tables -D OUTPUT -p udp"
                            + " --dport 53 -j REJECT 2>/dev/null");
                    String left = RootShell.run("iptables -t nat -S OUTPUT | grep -c " + "lk_dns");
                    if (left != null && left.trim().equals("0")) break;
                  } catch (Throwable ignored) {
                  }
                  try {
                    Thread.sleep(400L);
                  } catch (Throwable ignored) {
                  }
                }
                try {
                  a.stopService(new Intent(a, AdBlockDnsService.class));
                } catch (Throwable ignored) {
                }
                ui.post(
                    new Runnable() {
                      public void run() {
                        if (status != null) status.setText("状态：未开启");
                      }
                    });
              }
            });

    if (!fromSwitch && !wasOn) {
      Toast.makeText(a, "广告拦截本来就是关的", Toast.LENGTH_SHORT).show();
    } else {
      Toast.makeText(a, "已关闭广告拦截（不会自动重开）", Toast.LENGTH_LONG).show();
    }
  }

  private void startNow() {
    a.getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean("adblock_user_off", false)
        .putLong("adblock_auto_off_at", 0L)
        .apply();
    try {
      if (Shell.available()) {
        // 迁移：先把旧的 Private DNS 关掉，避免两套拦截器打架
        Shell.run(
            "settings put global private_dns_mode off; settings delete global"
                + " private_dns_specifier");
      }
    } catch (Throwable ignored) {
    }
    Intent p = VpnService.prepare(a);
    if (p != null) {
      status.setText("状态：等待 VPN 授权…");
      a.startActivityForResult(p, VPN_REQ);
      return;
    }
    String engine = "VpnService";
    try {
      if (RootShell.isAvailableCached()) engine = "Root(iptables)";
    } catch (Throwable ignored) {
    }
    String channel = a.getSharedPreferences("lk_prefs", 0).getString("adblock_channel", "root");
    String mode = a.getSharedPreferences("lk_prefs", 0).getString("adblock_mode", "nxdomain");
    ModuleLogs.add(ModuleLogs.AD, "开启广告拦截 · 通道=" + channel + " · 模式=" + mode + " · 引擎=" + engine);
    a.startService(new Intent(a, startClass(a)));
    status.setText("状态：启动中…");
    ui.postDelayed(
        new Runnable() {
          public void run() {
            sync();
          }
        },
        1500L);
  }

  /** 开启前预检：当前网络能否正常解析域名。解析不了就决不开启，避免整机断网。 */
  private boolean preflight() {
    List<InetAddress> ups = new ArrayList<>();
    try {
      ConnectivityManager cm =
          (ConnectivityManager) a.getSystemService(Activity.CONNECTIVITY_SERVICE);
      if (cm != null) {
        for (Network n : cm.getAllNetworks()) {
          NetworkCapabilities nc = cm.getNetworkCapabilities(n);
          if (nc == null || nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
          if (!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
          LinkProperties lp = cm.getLinkProperties(n);
          if (lp == null) continue;
          for (InetAddress ip : lp.getDnsServers()) {
            if (ip == null || ip.isAnyLocalAddress() || ip.isLoopbackAddress()) continue;
            if (!ups.contains(ip)) ups.add(ip);
          }
        }
      }
    } catch (Throwable ignored) {
    }
    if (ups.isEmpty()) {
      try {
        ups.add(InetAddress.getByName("223.5.5.5"));
      } catch (Throwable ignored) {
      }
    }
    byte[] q = query("www.baidu.com");
    for (InetAddress up : ups) {
      DatagramSocket s = null;
      try {
        s = new DatagramSocket();
        s.setSoTimeout(1200);
        s.send(new DatagramPacket(q, q.length, up, 53));
        byte[] buf = new byte[512];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        s.receive(p);
        if (p.getLength() > 12) return true;
      } catch (Throwable ignored) {
      } finally {
        try {
          if (s != null) s.close();
        } catch (Throwable ignored) {
        }
      }
    }
    return false;
  }

  private static byte[] query(String domain) {
    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
    b.write(0x4d);
    b.write(0x50); // 任意 ID
    b.write(0x01);
    b.write(0x00); // RD
    b.write(0);
    b.write(1); // QDCOUNT=1
    for (int i = 0; i < 6; i++) b.write(0);
    for (String part : domain.split("\\.")) {
      b.write(part.length());
      for (int i = 0; i < part.length(); i++) b.write(part.charAt(i));
    }
    b.write(0);
    b.write(0);
    b.write(1); // A
    b.write(0);
    b.write(1); // IN
    return b.toByteArray();
  }
}
