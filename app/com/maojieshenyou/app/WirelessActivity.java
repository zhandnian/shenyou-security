package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 神游安全 · WirelessActivity。 */
public class WirelessActivity extends Activity {
  private WifiManagerHolder lock;
  private TextView log;
  private TextView status;
  private final Handler ui = new Handler(Looper.getMainLooper());

  private static final class WifiManagerHolder {
    WifiManager.MulticastLock l;

    private WifiManagerHolder() {}
  }

  private void addBtn(LinearLayout linearLayout, String str, View.OnClickListener onClickListener) {
    Button button = new Button(this);
    button.setText(str);
    button.setAllCaps(false);
    button.setTextSize(13.0f);
    button.setOnClickListener(onClickListener);
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
    layoutParams.setMargins(0, dp(6), 0, 0);
    linearLayout.addView(button, layoutParams);
  }

  public void append(String str) {
    TextView textView = this.log;
    if (textView == null) {
      return;
    }
    textView.append(str + "\n");
  }

  private View build() {
    ScrollView scrollView = new ScrollView(this);
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(16), dp(18), dp(16), dp(18));
    scrollView.addView(linearLayout);
    TextView textView = new TextView(this);
    textView.setText("📶 无线调试通道");
    textView.setTextSize(20.0f);
    textView.setTypeface(null, 1);
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setText(
        "不需要 root、不需要 Shizuku，也能拿到 shell 级权限。\n"
            + "原理：本应用自带一个 ADB 客户端 —— 自己发现端口、做 TLS 握手、用 ADB 密钥完成认证，然后执行 shell 命令。\n"
            + "因为密钥存在系统目录里，重装应用也不会失效。");
    textView2.setTextSize(11.0f);
    textView2.setTextColor(-10066330);
    textView2.setPadding(0, dp(6), 0, dp(10));
    linearLayout.addView(textView2);
    TextView textView3 = new TextView(this);
    this.status = textView3;
    textView3.setTextSize(13.0f);
    this.status.setPadding(dp(10), dp(10), dp(10), dp(10));
    this.status.setBackgroundColor(-854792);
    linearLayout.addView(this.status);
    addBtn(
        linearLayout,
        "🔍 扫描并连接",
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            WirelessActivity.this.startScan();
          }
        });
    addBtn(
        linearLayout,
        "📡 无线调试设置",
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            WirelessActivity.this.showSetupMenu();
          }
        });
    addBtn(
        linearLayout,
        "🔑 授权与高级",
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            WirelessActivity.this.showAuthMenu();
          }
        });
    TextView textView4 = new TextView(this);
    textView4.setText(
        "📌 三种让它通的姿势（任选一种）\n"
            + "① 有 root/Shizuku（最省事）：点上面「一键写入授权」，密钥就进了系统白名单，之后开「无线调试」即可。\n"
            + "② 有电脑：手机开「无线调试 → 使用配对码配对设备」，电脑跑 adb pair 配对，再把上面复制的公钥追加到"
            + " /data/misc/adb/adb_keys（需要电脑端 adb root 或 USB 调试）。\n"
            + "③ 什么都没有：点「扫描并连接」，手机上会弹「允许无线调试吗」，点允许即可 —— 这就是本应用自己把自己授权的过程。");
    textView4.setTextSize(11.0f);
    textView4.setTextColor(-12303292);
    textView4.setPadding(0, dp(12), 0, dp(8));
    linearLayout.addView(textView4);
    TextView textView5 = new TextView(this);
    this.log = textView5;
    textView5.setTextSize(10.0f);
    this.log.setTextColor(-13421773);
    this.log.setTextIsSelectable(true);
    this.log.setPadding(dp(8), dp(8), dp(8), dp(8));
    this.log.setBackgroundColor(-526345);
    linearLayout.addView(this.log);
    return scrollView;
  }

  private void showSetupMenu() {
    new AlertDialog.Builder(this)
        .setTitle("无线调试设置")
        .setItems(
            new String[] {"打开开发者选项（去开无线调试）", "一键无线调试配对（填配对码）"},
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                if (which == 0) Adb.openDevSettings(WirelessActivity.this);
                else showAutoPair();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void showAuthMenu() {
    new AlertDialog.Builder(this)
        .setTitle("授权与高级")
        .setItems(
            new String[] {
              "一键写入授权（Root/Shizuku，只需一次）",
              "复制本机公钥（电脑 ADB 手动授权用）",
              "手动填写端口（高级）"
            },
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                if (which == 0) writeKeys();
                else if (which == 1) copyPub();
                else showNativePair();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void showAutoPair() {
    PairNotify.show(this);

    final EditText code = new EditText(this);
    code.setHint("6 位配对码");
    code.setInputType(InputType.TYPE_CLASS_NUMBER);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(8), dp(20), 0);
    TextView tip = new TextView(this);
    tip.setText("先点通知或下面的「打开无线调试」；在「使用配对码配对设备」弹窗里看到 6 位码后填到这里，端口会自动发现。");
    tip.setTextSize(12);
    box.addView(tip);
    box.addView(code);
    new AlertDialog.Builder(this)
        .setTitle("一键无线调试配对")
        .setView(box)
        .setPositiveButton(
            "打开无线调试",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int i) {
                try {
                  startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                } catch (Throwable ignored) {
                }
              }
            })
        .setNeutralButton(
            "开始配对",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int i) {
                final String c = code.getText().toString().trim();
                if (c.length() < 4) {
                  Toast.makeText(WirelessActivity.this, "请填写配对码", 0).show();
                  return;
                }
                append("自动发现配对/调试端口…");
                PairDiscovery.discover(
                    WirelessActivity.this,
                    new PairDiscovery.Callback() {
                      @Override
                      public void onReady(
                          final String host, final int pairPort, final int debugPort) {
                        append("发现 host=" + host + " pair=" + pairPort + " debug=" + debugPort);
                        Bg.runOrNewThread("wireless",
                                new Runnable() {
                                  public void run() {
                                    final String out =
                                        NativeAdbBridge.pairAndConnect(
                                            host, pairPort, c, debugPort);
                                    runOnUiThread(
                                        new Runnable() {
                                          public void run() {
                                            if (out != null && out.contains("uid=")) {
                                              append("配对成功: " + out.trim());
                                              status.setText("原生 ADB 已配对并连接\n" + out.trim());
                                              NotificationManager nm2 =
                                                  (NotificationManager)
                                                      getSystemService("notification");
                                              if (nm2 != null) nm2.cancel(100);
                                              Toast.makeText(WirelessActivity.this, "配对成功", 1)
                                                  .show();
                                            } else {
                                              append("配对失败: " + NativeAdbBridge.lastError());
                                              Toast.makeText(
                                                      WirelessActivity.this,
                                                      "配对失败：" + NativeAdbBridge.lastError(),
                                                      1)
                                                  .show();
                                            }
                                          }
                                        });
                                  }
                                });
                      }

                      @Override
                      public void onError(String msg) {
                        append(msg);
                        Toast.makeText(WirelessActivity.this, msg, 1).show();
                      }
                    });
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void showNativePair() {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(10), dp(20), 0);
    final EditText host = new EditText(this);
    host.setHint("主机，一般 127.0.0.1");
    host.setText("127.0.0.1");
    final EditText pairPort = new EditText(this);
    pairPort.setHint("配对端口（配对弹窗里的 5 位端口）");
    pairPort.setInputType(InputType.TYPE_CLASS_NUMBER);
    final EditText code = new EditText(this);
    code.setHint("6 位配对码");
    code.setInputType(InputType.TYPE_CLASS_NUMBER);
    final EditText debugPort = new EditText(this);
    debugPort.setHint("调试端口（无线调试主页 IP:端口）");
    debugPort.setInputType(InputType.TYPE_CLASS_NUMBER);
    box.addView(host);
    box.addView(pairPort);
    box.addView(code);
    box.addView(debugPort);
    new AlertDialog.Builder(this)
        .setTitle("原生无线调试（直连 adbd）")
        .setMessage("打开「无线调试 → 使用配对码配对设备」，填配对端口、配对码；再填主页显示的调试端口。")
        .setView(box)
        .setPositiveButton(
            "配对并连接",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int i) {
                try {
                  final String h = host.getText().toString().trim();
                  String ps = pairPort.getText().toString().trim();
                  final String c = code.getText().toString().trim();
                  String ds = debugPort.getText().toString().trim();
                  if (h.isEmpty()) {
                    Toast.makeText(WirelessActivity.this, "请填写主机（一般 127.0.0.1）", 0).show();
                    return;
                  }
                  if (ps.isEmpty()) {
                    Toast.makeText(WirelessActivity.this, "请填写配对端口", 0).show();
                    return;
                  }
                  if (c.isEmpty()) {
                    Toast.makeText(WirelessActivity.this, "请填写 6 位配对码", 0).show();
                    return;
                  }
                  if (ds.isEmpty()) {
                    Toast.makeText(WirelessActivity.this, "请填写调试端口", 0).show();
                    return;
                  }
                  int pp;
                  int dp;
                  try {
                    pp = Integer.parseInt(ps);
                  } catch (Throwable t) {
                    Toast.makeText(WirelessActivity.this, "配对端口必须是数字", 0).show();
                    return;
                  }
                  try {
                    dp = Integer.parseInt(ds);
                  } catch (Throwable t) {
                    Toast.makeText(WirelessActivity.this, "调试端口必须是数字", 0).show();
                    return;
                  }
                  append("开始原生配对 " + h + ":" + pp + " -> " + dp);
                  Bg.runOrNewThread("wireless",
                          new Runnable() {
                            public void run() {
                              final String out = NativeAdbBridge.pairAndConnect(h, pp, c, dp);
                              runOnUiThread(
                                  new Runnable() {
                                    public void run() {
                                      if (out != null && out.contains("uid=")) {
                                        append("原生配对成功: " + out.trim());
                                        try {
                                          status.setText("原生 ADB 已配对并连接\n" + out.trim());
                                        } catch (Throwable ignored) {
                                        }
                                        Toast.makeText(WirelessActivity.this, "配对成功，旧无线通道也已授权", 1)
                                            .show();
                                      } else {
                                        append("原生配对失败: " + NativeAdbBridge.lastError());
                                        Toast.makeText(
                                                WirelessActivity.this,
                                                "配对失败：" + NativeAdbBridge.lastError(),
                                                1)
                                            .show();
                                      }
                                    }
                                  });
                            }
                          });
                } catch (Throwable t) {
                  Toast.makeText(WirelessActivity.this, "参数错误：" + t, 0).show();
                }
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  public void copyPub() {
    try {
      ((ClipboardManager) getSystemService("clipboard"))
          .setPrimaryClip(
              ClipData.newPlainText("adbkey", Adb.pubkeyBase64() + " lockkiller@maopai"));
      Toast.makeText(this, "公钥已复制到剪贴板", 0).show();
      append("公钥：" + Adb.pubkeyBase64() + " lockkiller@maopai");
    } catch (Throwable th) {
      Toast.makeText(this, "复制失败: " + th, 0).show();
    }
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  public void refresh() {
    if (this.status == null) {
      return;
    }
    String strStatusText = Adb.statusText();
    if (strStatusText != null) {
      strStatusText = strStatusText.replaceAll(" · 端口 [0-9]+", "").replaceAll("端口 [0-9]+", "").trim();
    }
    TextView textView = this.status;
    StringBuilder sb = new StringBuilder("当前状态：");
    sb.append(strStatusText);
    sb.append(Adb.isAvailable() ? "\n通道：可用（命令会优先走它）" : "");
    // 端口和公钥不再堆在状态区；需要时走“授权与高级”里的复制/手动入口。
    textView.setText(sb.toString());
    this.status.setTextColor(Adb.isAvailable() ? -14983648 : -12434878);
  }

  private static String shorten(String str) {
    if (str == null || str.isEmpty()) {
      return "（未生成）";
    }
    if (str.length() <= 28) {
      return str;
    }
    return str.substring(0, 28) + "…";
  }

  public void startScan() {
    TextView textView = this.status;
    if (textView != null) {
      textView.setText("正在扫描（优先复用端口、mDNS 发现）…");
    }
    append("开始扫描…");
    Bg.runOrNewThread("wireless",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                Crash.mark("无线调试：开始扫描");
                final boolean zScanNow = Adb.scanNow();
                WirelessActivity.this.ui.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        String str;
                        WirelessActivity wirelessActivity = WirelessActivity.this;
                        if (zScanNow) {
                          str = "扫描成功，通道可用";
                        } else {
                          str = "扫描失败：" + Adb.lastError();
                        }
                        wirelessActivity.append(str);
                        WirelessActivity.this.refresh();
                        Toast.makeText(
                                WirelessActivity.this, zScanNow ? "已连接无线调试通道" : "没连上，看下面的说明", 0)
                            .show();
                      }
                    });
              }
            });
  }

  public void testConnect() {
    append("连接测试…");
    TextView textView = this.status;
    if (textView != null) {
      textView.setText("正在测试…");
    }
    Bg.runOrNewThread("wireless",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                final boolean zProbe = Adb.probe();
                final String strRun = zProbe ? Adb.run("id") : "";
                WirelessActivity.this.ui.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        StringBuilder sb;
                        String strLastError;
                        WirelessActivity wirelessActivity = WirelessActivity.this;
                        if (zProbe) {
                          sb = new StringBuilder("测试通过：");
                          strLastError = strRun.trim();
                        } else {
                          sb = new StringBuilder("测试失败：");
                          strLastError = Adb.lastError();
                        }
                        sb.append(strLastError);
                        wirelessActivity.append(sb.toString());
                        WirelessActivity.this.refresh();
                      }
                    });
              }
            });
  }

  public void writeKeys() {
    if (!Cap.hasShell()) {
      Toast.makeText(this, "这一步需要 root 或 Shizuku 通道；没有的话用第 ③ 种方式（扫描并连接，手机上点允许）", 1).show();
    } else {
      append("正在写入系统授权…");
      Bg.runOrNewThread("wireless",
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  final String upVar = Adb.setup(WirelessActivity.this);
                  WirelessActivity.this.ui.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          WirelessActivity.this.append("写入结果：" + upVar);
                          Toast.makeText(WirelessActivity.this, upVar, 1).show();
                          WirelessActivity.this.refresh();
                        }
                      });
                }
              });
    }
  }

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    Crash.init(this);
    Crash.mark("WirelessActivity 进入");
    Adb.init(this);
    setContentView(build());
    refresh();
    Bg.runOrNewThread("wireless",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  WirelessActivity.this.lock = new WifiManagerHolder();
                  WirelessActivity.this.lock.l = Adb.multicastLock(WirelessActivity.this);
                  Adb.startNsdDiscovery();
                  Thread.sleep(2500L);
                  final int iNsdPort = Adb.nsdPort();
                  WirelessActivity.this.ui.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          if (iNsdPort != 0) {
                            WirelessActivity.this.append("mDNS 发现端口 " + iNsdPort);
                          }
                          WirelessActivity.this.refresh();
                        }
                      });
                } catch (Throwable unused) {
                }
              }
            });
  }

  @Override // android.app.Activity
  protected void onDestroy() {
    try {
      WifiManagerHolder wifiManagerHolder = this.lock;
      if (wifiManagerHolder != null && wifiManagerHolder.l != null) {
        this.lock.l.release();
      }
    } catch (Throwable unused) {
    }
    super.onDestroy();
  }
}
