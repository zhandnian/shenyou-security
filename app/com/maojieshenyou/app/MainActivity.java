package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.maojieshenyou.app.defense.DefenseUi;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuProvider;

/** 神游安全 · MainActivity。 */
public class MainActivity extends Activity {
  private static final String PREFS = "lk_prefs";
  private static volatile boolean adbStatusOk = false;
  private static volatile long lastAdbSetup;
  private static volatile String defenseSummaryCache = null;
  private static volatile long defenseSummaryAt = 0L;
  private String cachedVerName;
  private LinearLayout frozenList;
  private String lastStatusText;
  private TextView logView;
  private LinearLayout manageList;
  private LinearLayout statusCard;
  private LinearLayout suspList;
  private volatile java.util.Map<String, String> permAuditCombos = null;
  private LinearLayout tileGrid;
  private LinearLayout funcBox;
  private LinearLayout setBox;
  private LinearLayout moduleBox;
  private boolean openModuleRequested = false;
  private TextView subTabSet;
  private TextView subTabModule;
  private LinearLayout bottomBar;
  private TextView tabFunc;
  private TextView tabSet;
  private TextView tabVirus;
  private int currentTab = 0;
  private LinearLayout virusList;
  private static final ExecutorService BG = Executors.newSingleThreadExecutor();
  private static volatile boolean sentinelV3Running = false;
  private boolean virusPrompted = false;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final Shizuku.OnRequestPermissionResultListener permListener =
      new Shizuku.OnRequestPermissionResultListener() {
        @Override // rikka.shizuku.Shizuku.OnRequestPermissionResultListener
        public void onRequestPermissionResult(int i, int i2) {
          MainActivity.this.ui.post(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  MainActivity.this.refreshAll();
                  Toast.makeText(
                          MainActivity.this,
                          ShizukuHelper.hasPermission() ? "Shizuku 已授权" : "Shizuku 授权被拒绝",
                          1)
                      .show();
                }
              });
        }
      };
  private final Shizuku.OnBinderReceivedListener binderListener =
      new Shizuku.OnBinderReceivedListener() {
        @Override // rikka.shizuku.Shizuku.OnBinderReceivedListener
        public void onBinderReceived() {
          MainActivity.this.ui.post(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  MainActivity.this.refreshAll();
                }
              });
        }
      };
  private long lastLogsAt = 0;
  private Set<String> lastManageWl = null;
  private String lastTilesSig = null;
  private int cachedVerCode = -1;
  private long lastRefreshAt = 0;
  private final java.util.concurrent.atomic.AtomicBoolean bgRefreshBusy =
      new java.util.concurrent.atomic.AtomicBoolean(false);
  private TextView defenseStatusView;

  class OnVirusDbSourceClick implements DialogInterface.OnClickListener {
    OnVirusDbSourceClick() {}

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
      if (i == 0) {
        Bg.run("lk-self-uninstall", new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    final boolean zLoadFromFile =
                        VirusDb.loadFromFile(
                            MainActivity.this, new File("/sdcard/Download/DSHA/virusdb.json"));
                    MainActivity.this.ui.post(
                        new Runnable() {
                          @Override // java.lang.Runnable
                          public void run() {
                            String str;
                            MainActivity mainActivity = MainActivity.this;
                            if (zLoadFromFile) {
                              str = "病毒库导入成功：" + VirusDb.version();
                            } else {
                              str = "导入失败：请把 virusdb.json 放到 Download/DSHA/";
                            }
                            Toast.makeText(mainActivity, str, 1).show();
                            MainActivity.this.scanVirus();
                          }
                        });
                  }
                });
        return;
      }
      if (i == 1) {
        MainActivity.this.askUrl();
        return;
      }
      if (i == 2) {
        MainActivity.this.askMalwareBazaarKey();
        return;
      }
      new AlertDialog.Builder(MainActivity.this)
          .setTitle("病毒库信息")
          .setMessage(
              VirusDb.version()
                  + "\n\n"
                  + "支持 JSON 格式：\n"
                  + "{\"version\":\"2026.11\",\n"
                  + " \"packages\":[{\"pkg\":\"com.bad.app\",\"family\":\"XX\"}],\n"
                  + " \"prefixes\":[\"com.bad.\"],\n"
                  + " \"hashes\":[\"<APK SHA-256>\"],\n"
                  + " \"certs\":[{\"sha256\":\"<证书 SHA-256>\",\"family\":\"XX\"}]}")
          .setPositiveButton("知道了", (DialogInterface.OnClickListener) null)
          .show();
    }
  }

  class OnVirusDbUrlConfirm implements DialogInterface.OnClickListener {
    final /* synthetic */ EditText val$input;

    OnVirusDbUrlConfirm(EditText editText) {
      this.val$input = editText;
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
      final String strTrim = this.val$input.getText().toString().trim();
      if (strTrim.isEmpty()) {
        return;
      }
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  final boolean zLoadFromUrl = VirusDb.loadFromUrl(strTrim);
                  MainActivity.this.ui.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          String str;
                          MainActivity mainActivity = MainActivity.this;
                          if (zLoadFromUrl) {
                            str = "更新成功：" + VirusDb.version();
                          } else {
                            str = "更新失败（检查网址/网络）";
                          }
                          Toast.makeText(mainActivity, str, 1).show();
                          MainActivity.this.scanVirus();
                        }
                      });
                }
              });
    }
  }



  class OnPermSelfHealToggle implements Runnable {
    OnPermSelfHealToggle() {}

    @Override // java.lang.Runnable
    public void run() {
      boolean on = PermGuard.isOn(MainActivity.this);
      java.util.List<String> miss = PermGuard.missing(MainActivity.this);
      if (on && !miss.isEmpty()) {
        Bg.run(
                new Runnable() {
                  @Override
                  public void run() {
                    PermGuard.restore(MainActivity.this, true);
                    MainActivity.this.runOnUiThread(
                        new Runnable() {
                          @Override
                          public void run() {
                            MainActivity.this.refreshTiles();
                          }
                        });
                  }
                });
        Toast.makeText(MainActivity.this, "正在立即修复：" + miss, Toast.LENGTH_SHORT).show();
        return;
      }
      boolean z = !on;
      PermGuard.setOn(MainActivity.this, z);
      if (z) {
        Bg.run(
                new Runnable() {
                  @Override
                  public void run() {
                    PermGuard.restore(MainActivity.this, true);
                    MainActivity.this.runOnUiThread(
                        new Runnable() {
                          @Override
                          public void run() {
                            MainActivity.this.refreshTiles();
                          }
                        });
                  }
                });
        Toast.makeText(MainActivity.this, "已开启，正在修复权限…", Toast.LENGTH_SHORT).show();
      }
      MainActivity.this.refreshTiles();
    }
  }

  class OnSentinelToggle implements Runnable {
    final /* synthetic */ boolean val$running;

    OnSentinelToggle(boolean z) {
      this.val$running = z;
    }

    @Override // java.lang.Runnable
    public void run() {
      Toast.makeText(MainActivity.this, this.val$running ? "正在重启反打哨兵…" : "正在部署反打哨兵…", 0).show();
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  // 只重启 V3 反打哨兵：旧 pid 哨兵路径已停用，不能借用总开关语义
                  // （onMasterOff 是“休眠”，会写总开关休眠证据，且 init 因 started=true 不会重新拉起哨兵）
                  try {
                    com.maojieshenyou.app.defense.SentinelV3.redeploy(MainActivity.this);
                  } catch (Throwable ignored) {
                  }
                  try {
                    Thread.sleep(800L);
                  } catch (InterruptedException ignored2) {
                  }
                  try {
                    MainActivity.sentinelV3Running = DefenseUi.sentinelRunning(MainActivity.this);
                  } catch (Throwable ignored3) {
                  }
                  MainActivity.this.runOnUiThread(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          MainActivity.this.refreshTiles();
                        }
                      });
                }
              });
    }
  }

  class OnSelfGuardToggle implements Runnable {
    OnSelfGuardToggle() {}

    @Override // java.lang.Runnable
    public void run() {
      boolean z = !SelfGuard.isOn(MainActivity.this);
      SelfGuard.setOn(MainActivity.this, z);
      if (z) {
        MainActivity.this.startGuard();
        Bg.run(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    SelfGuard.runGuard(MainActivity.this);
                    final boolean zDeployRootDaemon = SelfGuard.deployRootDaemon(MainActivity.this);
                    MainActivity.this.ui.post(
                        new Runnable() {
                          @Override // java.lang.Runnable
                          public void run() {
                            MainActivity mainActivity = MainActivity.this;
                            StringBuilder sb = new StringBuilder("自保护已开启：");
                            sb.append(Cap.hasShell() ? "双进程互保运行中" : "需要 Shizuku/Root 才能真正恢复");
                            sb.append(zDeployRootDaemon ? " + root 守护进程已部署" : "");
                            Toast.makeText(mainActivity, sb.toString(), 1).show();
                          }
                        });
                  }
                });
      } else {
        try {
          MainActivity.this.stopService(
              new Intent(MainActivity.this, (Class<?>) GuardService.class));
        } catch (Throwable unused) {
        }
        SelfGuard.stopRootDaemon();
        Toast.makeText(MainActivity.this, "自保护已关闭", 0).show();
      }
      MainActivity.this.refreshTiles();
    }
  }

  class OnRefreshClick implements DialogInterface.OnClickListener {
    final /* synthetic */ String val$pkg;

    OnRefreshClick(String str) {
      this.val$pkg = str;
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  final String strRunPipeline =
                      Actions.runPipeline(MainActivity.this, OnRefreshClick.this.val$pkg);
                  MainActivity.this.ui.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          new AlertDialog.Builder(MainActivity.this)
                              .setTitle("执行结果")
                              .setMessage(strRunPipeline)
                              .setPositiveButton("知道了", (DialogInterface.OnClickListener) null)
                              .show();
                          MainActivity.this.refreshAll();
                        }
                      });
                }
              });
    }
  }

  class ScanFrozenTask implements Runnable {
    ScanFrozenTask() {}

    @Override // java.lang.Runnable
    public void run() {
      // 直接读 PackageManager，不走 su/root shell：MIUI 上 shell 可能卡十几秒甚至无返回。
      final ArrayList<String> arrayList = new ArrayList<String>();
      final Set<String> seen = new HashSet<>();
      try {
        for (android.content.pm.PackageInfo pi :
            MainActivity.this
                .getPackageManager()
                .getInstalledPackages(android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS)) {
          if (pi == null || pi.applicationInfo == null || pi.packageName == null) continue;
          if (AppStatusPage.isDisabledForUser(MainActivity.this, pi.applicationInfo, pi.packageName) && seen.add(pi.packageName)) {
            arrayList.add(pi.packageName);
          }
        }
      } catch (Throwable ignored) {}
      final Set<String> mine = SelfGuard.frozenByUs(MainActivity.this);
      try {
        mine.addAll(
            MainActivity.this
                .getSharedPreferences("lk_prefs", 0)
                .getStringSet("panel_disabled", new HashSet<String>()));
      } catch (Throwable ignored) {
      }
      for (String p : mine) {
        try {
          MainActivity.this.getPackageManager().getPackageInfo(p, 0);
        } catch (Throwable gone) {
          continue; // 已卸载的冻结标记不再当成本机当前冻结项
        }
        if (seen.add(p)) arrayList.add(p);
      }
      MainActivity.this.ui.post(
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              String string;
              MainActivity.this.frozenList.removeAllViews();
              TextView textView = new TextView(MainActivity.this);
              textView.setTextSize(11.0f);
              textView.setTextColor(Color.parseColor("#666666"));
              if (arrayList.isEmpty()) {
                textView.setText("（当前没有冻结/禁用的应用）");
              } else if (!Shell.available()) {
                textView.setText("共 " + arrayList.size() + " 个；启用需要 Root / Shizuku 权限");
              } else {
                int mineCount = 0;
                for (String p : arrayList) {
                  if (mine.contains(p)) {
                    mineCount++;
                  }
                }
                if (mineCount == 0) {
                  textView.setText("神游没有冻结应用；以下 " + arrayList.size() + " 个是系统/其他工具已禁用（点一下可启用）");
                } else {
                  textView.setText(
                      "神游冻结 "
                          + mineCount
                          + " 个；系统/其他工具已禁用 "
                          + (arrayList.size() - mineCount)
                          + " 个（点一下可启用）");
                }
              }
              textView.setPadding(MainActivity.this.dp(4), 0, 0, MainActivity.this.dp(4));
              MainActivity.this.frozenList.addView(textView);
              PackageManager packageManager = MainActivity.this.getPackageManager();
              for (final String str2 : arrayList) {
                try {
                  string =
                      packageManager
                          .getApplicationLabel(packageManager.getApplicationInfo(str2, 0))
                          .toString();
                } catch (Throwable unused) {
                  string = str2;
                }
                LinearLayout linearLayout = new LinearLayout(MainActivity.this);
                linearLayout.setOrientation(0);
                linearLayout.setGravity(16);
                linearLayout.setPadding(
                    MainActivity.this.dp(10),
                    MainActivity.this.dp(8),
                    MainActivity.this.dp(10),
                    MainActivity.this.dp(8));
                GradientDrawable gradientDrawable = new GradientDrawable();
                gradientDrawable.setCornerRadius(MainActivity.this.dp(10));
                gradientDrawable.setColor(Color.parseColor("#E3F2FD"));
                gradientDrawable.setStroke(MainActivity.this.dp(1), Color.parseColor("#90CAF9"));
                linearLayout.setBackground(gradientDrawable);
                TextView textView2 = new TextView(MainActivity.this);
                textView2.setText(
                    "🧊 "
                        + string
                        + "\n"
                        + str2
                        + (mine.contains(str2) ? " · 神游冻结" : " · 系统/其他工具禁用"));
                textView2.setTextSize(12.0f);
                textView2.setTextColor(Color.parseColor("#0D47A1"));
                linearLayout.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
                TextView textView3 = new TextView(MainActivity.this);
                textView3.setText("解冻 ›");
                textView3.setTextSize(12.0f);
                textView3.setTextColor(Color.parseColor("#1565C0"));
                linearLayout.addView(textView3);
                linearLayout.setOnClickListener(
                    new View.OnClickListener() {
                      @Override // android.view.View.OnClickListener
                      public void onClick(View view) {
                        MainActivity.this.unfreezeApp(str2);
                      }
                    });
                LinearLayout linearLayout2 = new LinearLayout(MainActivity.this);
                linearLayout2.setPadding(0, MainActivity.this.dp(2), 0, MainActivity.this.dp(2));
                linearLayout2.addView(linearLayout);
                MainActivity.this.frozenList.addView(linearLayout2);
              }
            }
          });
    }
  }

  private static class Tile {
    Runnable action;
    String icon;
    int state;
    String status;
    String title;

    private Tile() {}
  }

  private TextView addActionRow(
      LinearLayout linearLayout, String str, String str2, String str3, final Runnable runnable) {
    LinearLayout linearLayout2 = new LinearLayout(this);
    linearLayout2.setOrientation(1);
    LinearLayout linearLayout3 = new LinearLayout(this);
    linearLayout3.setOrientation(0);
    linearLayout3.setGravity(16);
    linearLayout3.setPadding(dp(16), dp(14), dp(16), dp(14));
    linearLayout3.setBackgroundColor(Color.TRANSPARENT);
    TextView textView = new TextView(this);
    textView.setText(str);
    textView.setTextSize(17.0f);
    textView.setPadding(0, 0, dp(10), 0);
    linearLayout3.addView(textView);
    LinearLayout linearLayout4 = new LinearLayout(this);
    linearLayout4.setOrientation(1);
    TextView textView2 = new TextView(this);
    textView2.setText(str2);
    textView2.setTextSize(15.0f);
    textView2.setTypeface(null, 1);
    textView2.setTextColor(Color.parseColor("#0F172A"));
    linearLayout4.addView(textView2);
    TextView textView3 = new TextView(this);
    textView3.setText(str3);
    textView3.setTag(str2);
    rowDescMap.put(str2, textView3);
    textView3.setTextSize(11.5f);
    textView3.setTextColor(Color.parseColor("#7B8794"));
    linearLayout4.addView(textView3);
    linearLayout3.addView(linearLayout4, new LinearLayout.LayoutParams(0, -2, 1.0f));
    TextView textView4 = new TextView(this);
    textView4.setText("›");
    textView4.setTextSize(20.0f);
    textView4.setTextColor(Color.parseColor("#BBBBBB"));
    linearLayout3.addView(textView4);
    linearLayout2.setBackground(cardBg());
    linearLayout2.setElevation(dp(1));
    linearLayout2.addView(linearLayout3);
    linearLayout3.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view2) {
            Runnable runnable2 = runnable;
            if (runnable2 != null) {
              runnable2.run();
            }
          }
        });
    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
    rowLp.topMargin = dp(8);
    linearLayout.addView(linearLayout2, rowLp);
    return textView3;
  }

  private void addGrid(LinearLayout linearLayout, List<LockKillerService.Entry> list, boolean z) {
    int i = 0;
    while (i < list.size()) {
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(0);
      linearLayout2.setPadding(0, dp(2), 0, dp(2));
      int i2 = i + 4;
      int iMin = Math.min(i2, list.size());
      while (i < iMin) {
        linearLayout2.addView(
            makeGridCell(list.get(i), z, list), new LinearLayout.LayoutParams(0, -2, 1.0f));
        i++;
      }
      while (iMin < i2) {
        linearLayout2.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1.0f));
        iMin++;
      }
      linearLayout.addView(linearLayout2);
      i = i2;
    }
  }

  private void addLabel(LinearLayout linearLayout, String str) {
    TextView textView = new TextView(this);
    textView.setText(str);
    textView.setTextSize(12.0f);
    textView.setTextColor(-7829368);
    textView.setPadding(0, dp(12), 0, dp(4));
    linearLayout.addView(textView);
  }

  /** v4.57：三种防护模式卡片 */
  private LinearLayout buildModeSection() {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(1);
    addSectionTitle(box, "🛡 防护模式");
    final int cur = DefenseMode.get(this);
    int[] modes = new int[] {DefenseMode.A11Y, DefenseMode.ABSOLUTE, DefenseMode.DEATH};
    for (int m : modes) {
      box.addView(makeModeCard(m, cur));
    }
    TextView status = new TextView(this);
    int curMode = DefenseMode.get(this);
    boolean a11yMode = curMode == DefenseMode.A11Y;
    boolean ready = !a11yMode && Cap.hasShell();
    if (a11yMode) {
      status.setText("神陨模式：仅无障碍（不使用 Root/Shizuku/无线ADB）");
      status.setTextColor(Color.parseColor("#1A73E8"));
    } else if (!ready) {
      status.setText("当前通道：通道掉线（特权模式暂时降级为无障碍兜底）· 点击授权");
      status.setTextColor(Color.parseColor("#C62828"));
    } else {
      status.setText("当前通道：" + Cap.channelName(this) + " · 已就绪");
      status.setTextColor(Color.parseColor("#1B8A3A"));
    }
    TextView engineLink = new TextView(this);
    engineLink.setText("⚡ 特权通道引擎  ›");
    engineLink.setTextSize(13.0f);
    engineLink.setTypeface(null, Typeface.BOLD);
    engineLink.setLetterSpacing(0.04f);
    engineLink.setTextColor(Color.parseColor("#1565C0"));
    engineLink.setPadding(dp(12), dp(7), dp(12), dp(7));
    GradientDrawable engineBg = new GradientDrawable();
    engineBg.setColor(Color.parseColor("#EAF2FF"));
    engineBg.setCornerRadius(dp(12));
    engineBg.setStroke(dp(1), Color.parseColor("#C3D8FF"));
    engineLink.setBackground(engineBg);
    LinearLayout.LayoutParams engineLp = new LinearLayout.LayoutParams(-2, -2);
    engineLp.setMargins(dp(6), dp(2), 0, dp(4));
    engineLink.setLayoutParams(engineLp);
    engineLink.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            startActivity(new Intent(MainActivity.this, PrivilegeEngineActivity.class));
          }
        });
    box.addView(engineLink);
    status.setTextSize(12.0f);
    status.setPadding(dp(8), dp(8), 0, dp(10));
    status.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            startActivity(new Intent(MainActivity.this, PrivilegeEngineActivity.class));
          }
        });
    box.addView(status);
    return box;
  }

  private View makeModeCard(final int mode, int cur) {
    final boolean selected = mode == cur;
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(0);
    card.setGravity(16);
    card.setPadding(dp(14), dp(14), dp(14), dp(14));
    GradientDrawable bg = new GradientDrawable();
    int accent =
        mode == DefenseMode.DEATH ? Color.parseColor("#D32F2F") : Color.parseColor("#1A73E8");
    bg.setColor(
        selected
            ? (mode == DefenseMode.DEATH
                ? Color.parseColor("#FFF1F1")
                : Color.parseColor("#EAF2FF"))
            : -1);
    bg.setCornerRadius(dp(14));
    bg.setStroke(dp(selected ? 2 : 1), selected ? accent : Color.parseColor("#E5EAF3"));
    card.setBackground(bg);
    TextView radio = new TextView(this);
    radio.setText(selected ? "●" : "○");
    radio.setTextSize(20.0f);
    radio.setTextColor(selected ? accent : Color.parseColor("#B0BAC9"));
    radio.setPadding(0, 0, dp(12), 0);
    card.addView(radio);
    LinearLayout texts = new LinearLayout(this);
    texts.setOrientation(1);
    TextView title = new TextView(this);
    title.setText(DefenseMode.label(mode) + (selected ? "（当前）" : ""));
    title.setTextSize(16.0f);
    title.setTypeface(null, Typeface.BOLD);
    title.setTextColor(
        mode == DefenseMode.DEATH ? Color.parseColor("#D32F2F") : Color.parseColor("#1F2937"));
    texts.addView(title);
    TextView desc = new TextView(this);
    desc.setText(DefenseMode.desc(mode));
    desc.setTextSize(12.0f);
    desc.setTextColor(Color.parseColor("#667085"));
    desc.setPadding(0, dp(4), 0, 0);
    texts.addView(desc);
    card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1.0f));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, 0, 0, dp(10));
    card.setLayoutParams(lp);
    card.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            if (DefenseMode.get(MainActivity.this) == mode) {
              return;
            }
            if (mode == DefenseMode.DEATH) {
              confirmDangerModeStep1();
            } else {
              applyMode(mode);
            }
          }
        });
    return card;
  }

  private void applyMode(int mode) {
    if (mode == DefenseMode.A11Y) {
      try { com.maojieshenyou.app.defense.SentinelV3.stop(this); } catch (Throwable ignored) {}
      try { Adb.forget(); } catch (Throwable ignored) {}
    }
    DefenseMode.apply(this, mode);
    // 模式切换立即生效；root/shizuku 探测放后台，避免主线程等 su 造成 2~3 秒卡顿
    Bg.run("lk-mode-apply", new Runnable() { public void run() {
      try {
        Shell.clearCache();
        Shell.init(MainActivity.this);
        Cap.refreshNow();
      } catch (Throwable ignored) {}
      runOnUiThread(new Runnable() { public void run() {
        try { refreshStatusLine(); } catch (Throwable ignored) {}
      }});
    }});
    Toast.makeText(this, "已切换到：" + DefenseMode.label(mode), 0).show();
    refreshModeSectionQuick();
    // 整页重排在空闲时再做，避免切模式卡顿
    this.ui.removeCallbacks(this.delayedFullRefresh);
    this.ui.postDelayed(this.delayedFullRefresh, 600L);
  }

  private final Runnable delayedFullRefresh =
      new Runnable() {
        @Override
        public void run() {
          try {
            refreshTiles();
          } catch (Throwable ignored) {
          }
        }
      };

  /** v4.72：只重建模式卡片与状态行，切换模式立即生效不卡顿 */
  private void refreshModeSectionQuick() {
    try {
      if (this.funcBox != null) {
        View old = this.funcBox.findViewWithTag("mode_section");
        if (old != null) {
          this.funcBox.removeView(old);
        }
        LinearLayout section = buildModeSection();
        section.setTag("mode_section");
        this.funcBox.addView(section, 0);
      }
      refreshStatusLine();
    } catch (Throwable ignored) {
    }
  }

  private void confirmDangerModeStep1() {
    new AlertDialog.Builder(this)
        .setTitle("开启「" + DefenseMode.label(DefenseMode.DEATH) + "」？")
        .setMessage(
            "这个模式会扩大防护范围：\n\n"
                + "• 危险应用自动卸载（pm uninstall）\n"
                + "• 全屏霸屏/无障碍悬浮层/高危特权应用直接处理\n"
                + "• 白名单/系统应用仍受保护\n"
                + "• 开启时已存在的无障碍服务也会逐个询问\n"
                + "• 只放行内置应用和白名单\n\n"
                + "要继续吗？")
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "继续",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface dialogInterface, int i) {
                confirmDangerModeStep2();
              }
            })
        .show();
  }

  private void confirmDangerModeStep2() {
    new AlertDialog.Builder(this)
        .setTitle("最后确认：后果自负")
        .setMessage(
            "开启「"
                + DefenseMode.label(DefenseMode.DEATH)
                + "」后：\n\n"
                + "• 危险应用会被自动卸载，不再逐次询问\n"
                + "• 全屏霸屏/无障碍悬浮层/高危特权应用优先处理\n"
                + "• 白名单/系统应用仍受保护\n"
                + "• 一切后果由你自行承担\n\n"
                + "确认开启？")
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "确认开启（后果自负）",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface dialogInterface, int i) {
                applyMode(DefenseMode.DEATH);
              }
            })
        .show();
  }

  private void startChannelSetup() {
    startActivity(new Intent(this, PrivilegeEngineActivity.class));
  }

  private void addSectionTitle(LinearLayout linearLayout, String str) {
    TextView textView = new TextView(this);
    textView.setText(str);
    textView.setTextSize(12.0f);
    textView.setTypeface(null, 1);
    textView.setTextColor(Color.parseColor("#64748B"));
    textView.setPadding(dp(4), dp(18), 0, dp(6));
    linearLayout.addView(textView);
  }

  private GradientDrawable cardBg() {
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setColor(Color.parseColor("#F9FFFFFF"));
    gradientDrawable.setCornerRadius(dp(20));
    gradientDrawable.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    return gradientDrawable;
  }

  private final java.util.HashMap<String, TextView> rowDescMap = new java.util.HashMap<>();

  private void addSwitchRow(
      LinearLayout linearLayout,
      String str,
      String str2,
      String str3,
      boolean z,
      final Runnable runnable) {
    LinearLayout linearLayout2 = new LinearLayout(this);
    linearLayout2.setOrientation(1);
    LinearLayout linearLayout3 = new LinearLayout(this);
    linearLayout3.setOrientation(0);
    linearLayout3.setGravity(16);
    linearLayout3.setPadding(dp(16), dp(14), dp(16), dp(14));
    linearLayout3.setBackgroundColor(Color.TRANSPARENT);
    TextView textView = new TextView(this);
    textView.setText(str);
    textView.setTextSize(17.0f);
    textView.setPadding(0, 0, dp(10), 0);
    linearLayout3.addView(textView);
    LinearLayout linearLayout4 = new LinearLayout(this);
    linearLayout4.setOrientation(1);
    TextView textView2 = new TextView(this);
    textView2.setText(str2);
    textView2.setTextSize(15.0f);
    textView2.setTypeface(null, 1);
    textView2.setTextColor(Color.parseColor("#0F172A"));
    linearLayout4.addView(textView2);
    TextView textView3 = new TextView(this);
    textView3.setText(str3);
    textView3.setTag(str2);
    rowDescMap.put(str2, textView3);
    textView3.setTextSize(11.5f);
    textView3.setTextColor(Color.parseColor("#7B8794"));
    linearLayout4.addView(textView3);
    linearLayout3.addView(linearLayout4, new LinearLayout.LayoutParams(0, -2, 1.0f));
    Switch r10 = new Switch(this);
    r10.setChecked(z);
    r10.setClickable(false);
    r10.setFocusable(false);
    linearLayout3.addView(r10);
    linearLayout2.setBackground(cardBg());
    linearLayout2.setElevation(dp(1));
    linearLayout2.addView(linearLayout3);
    linearLayout3.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view2) {
            r10.setChecked(!r10.isChecked());
            Runnable runnable2 = runnable;
            if (runnable2 != null) {
              runnable2.run();
            }
          }
        });
    LinearLayout.LayoutParams rowLp2 = new LinearLayout.LayoutParams(-1, -2);
    rowLp2.topMargin = dp(8);
    linearLayout.addView(linearLayout2, rowLp2);
  }

  private void addTileRows(LinearLayout linearLayout, List<Tile> list) {
    int i = 0;
    while (i < list.size()) {
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(0);
      linearLayout2.setPadding(0, dp(3), 0, dp(3));
      int i2 = i + 3;
      int iMin = Math.min(i2, list.size());
      while (i < iMin) {
        linearLayout2.addView(makeTile(list.get(i)), new LinearLayout.LayoutParams(0, -2, 1.0f));
        i++;
      }
      while (iMin < i2) {
        linearLayout2.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1.0f));
        iMin++;
      }
      linearLayout.addView(linearLayout2);
      i = i2;
    }
  }

  public void askDelete(final VirusDb.Hit hit) {
    new AlertDialog.Builder(this)
        .setTitle("⚠️ " + hit.label)
        .setMessage(
            "包名："
                + hit.pkg
                + "\n家族："
                + hit.family
                + "\n判定："
                + hit.levelText()
                + "（"
                + hit.reason
                + "）\n\n要如何处理？")
        .setPositiveButton(
            "🚀 按流程强杀",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.runPipelineAsync(hit.pkg, hit.label);
              }
            })
        .setNeutralButton(
            "禁用（更稳妥）",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                try {
                  SelfGuard.markFrozen(MainActivity.this, hit.pkg);
                } catch (Throwable ignored) {
                }
                MainActivity.this.confirmExec(
                    "确认禁用 " + hit.pkg + " ?", "pm disable-user " + Platform.userArg() + " " + hit.pkg);
              }
            })
        .setNegativeButton(
            "加入白名单",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                SharedPreferences sharedPreferences =
                    MainActivity.this.getSharedPreferences("lk_prefs", 0);
                HashSet hashSet =
                    new HashSet(sharedPreferences.getStringSet("whitelist", new HashSet()));
                hashSet.add(hit.pkg);
                sharedPreferences.edit().putStringSet("whitelist", hashSet).apply();
                MainActivity.this.refreshAll();
              }
            })
        .show();
  }

  public void askMalwareBazaarKey() {
    final EditText input = new EditText(this);
    input.setHint("abuse.ch Auth-Key");
    input.setText(getSharedPreferences("lk_prefs", 0).getString("mb_auth_key", ""));
    new AlertDialog.Builder(this)
        .setTitle("同步 MalwareBazaar 公开库")
        .setMessage("MalwareBazaar 需要免费 Auth-Key。\n申请：https://auth.abuse.ch/\n同步后会保存哈希到本机，之后离线可用。")
        .setView(input)
        .setPositiveButton(
            "开始同步",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                final String key = input.getText().toString().trim();
                if (key.isEmpty()) return;
                getSharedPreferences("lk_prefs", 0).edit().putString("mb_auth_key", key).apply();
                Toast.makeText(MainActivity.this, "正在同步公开库…", Toast.LENGTH_SHORT).show();
                Bg.run(
                        new Runnable() {
                          @Override
                          public void run() {
                            final String msg = VirusDb.syncMalwareBazaar(MainActivity.this, key);
                            MainActivity.this.ui.post(
                                new Runnable() {
                                  @Override
                                  public void run() {
                                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG)
                                        .show();
                                    MainActivity.this.scanVirus();
                                  }
                                });
                          }
                        });
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  public void askUrl() {
    EditText editText = new EditText(this);
    editText.setHint("https://.../virusdb.json");
    new AlertDialog.Builder(this)
        .setTitle("从网址更新病毒库")
        .setView(editText)
        .setPositiveButton("更新", new OnVirusDbUrlConfirm(editText))
        .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
        .show();
  }

  private String buildHitSummary(List<VirusDb.Hit> list) {
    StringBuilder sb = new StringBuilder();
    int i = 0;
    for (VirusDb.Hit hit : list) {
      int i2 = i + 1;
      if (i >= 5) {
        sb.append("…等共 ");
        sb.append(list.size());
        sb.append(" 个");
        break;
      }
      sb.append("· ");
      sb.append(hit.label);
      sb.append("（");
      sb.append(hit.family);
      sb.append("）\n");
      i = i2;
    }
    return sb.toString();
  }

  public List<LockKillerService.Entry> buildSuspicious() {
    ArrayList arrayList = new ArrayList();
    try {
      List<LockKillerService.Entry> listCollectAll = LockKillerService.collectAll(this);
      int iSysSkipped = 0;
      for (LockKillerService.Entry entry : listCollectAll) {
        if (entry.score > 0 || entry.accessibility) {
          // v4.18：系统应用（设置/应用商店等）默认不进首页“高风险应用”网格，
          // 避免把系统组件标红；病毒库明确命中的系统应用仍保留（可处置/加白）。
          if (entry.system && !VirusDb.isKnownVirus(entry.pkg)) {
            iSysSkipped++;
            continue;
          }
          // v5.50：系统/OEM 日常应用（com.android./com.google./com.miui. 等）
          // 即使申请了改设置/无障碍，也不放进“高权限应用”网格；病毒库明确命中的仍保留。
          if (Risks.isDailyProtected(this, entry.pkg) && !VirusDb.isKnownVirus(entry.pkg)) {
            iSysSkipped++;
            continue;
          }
          // v11.2：内置/自定义白名单里的应用不再进「高权限应用」网格
          if (Whitelist.isProtected(this, entry.pkg) && !VirusDb.isKnownVirus(entry.pkg)) {
            iSysSkipped++;
            continue;
          }
          arrayList.add(entry);
        }
      }
      Log.i(
          "LKKiller",
          "应用口径：collectAll="
              + listCollectAll.size()
              + " 高危="
              + arrayList.size()
              + " 系统应用过滤="
              + iSysSkipped);
    } catch (Throwable unused) {
    }
    return arrayList;
  }

  /** 把 HighPermAudit 的高权限组合合并进现有“高权限应用”网格：补充组合标签和审计独有的管理员/使用情况/通知等持有者。 */
  private java.util.Map<String, String> mergePermAudit(
      List<LockKillerService.Entry> list, HighPermAudit.Snapshot snap) {
    java.util.Map<String, String> combos = new java.util.HashMap<String, String>();
    if (list == null || snap == null) return combos;
    java.util.Map<String, LockKillerService.Entry> existing =
        new java.util.HashMap<String, LockKillerService.Entry>();
    for (LockKillerService.Entry e : list) {
      if (e != null && e.pkg != null) existing.put(e.pkg, e);
    }
    for (HighPermAudit.Item it : snap.items) {
      if (it == null || it.pkg == null || it.whitelisted) continue;
      try {
        if (Risks.isDailyProtected(this, it.pkg)) continue;
      } catch (Throwable ignored) {
      }
      if (it.combo != null && !it.combo.isEmpty()) combos.put(it.pkg, it.combo);
      LockKillerService.Entry e = existing.get(it.pkg);
      if (e == null) {
        e = new LockKillerService.Entry();
        e.pkg = it.pkg;
        e.label = it.label == null || it.label.isEmpty() ? it.pkg : it.label;
        e.system = false;
        e.whitelist = false;
        e.root = false;
        e.shizuku = false;
        e.accessibility = it.a11y;
        e.overlay = it.overlay;
        e.accOn = false;
        e.settingWriter = false;
        e.score = Math.max(1, it.score);
        list.add(e);
        existing.put(e.pkg, e);
      }
    }
    return combos;
  }

  /** v11.3：处置面板（应用界面版） */
  private View buildPanelPage() {
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(Color.parseColor("#EEF5FF"));
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(12), dp(16), dp(12), dp(16));
    scroll.addView(root);

    TextView title = new TextView(this);
    title.setTextSize(18);
    title.setTypeface(null, 1);
    title.setText("神游安全 · 处置面板");
    root.addView(title);

    TextView sub = new TextView(this);
    sub.setTextSize(11);
    sub.setTextColor(Color.parseColor("#64748B"));
    sub.setText("面板开启期间持续强杀：只处理非白名单应用");
    root.addView(sub);

    final LinearLayout list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    root.addView(list);

    Button refresh = new Button(this);
    refresh.setText("刷新");
    final View.OnClickListener reload =
        new View.OnClickListener() {
          @Override
          public void onClick(View v) {
            fillPanelList(list);
          }
        };
    refresh.setOnClickListener(reload);
    Button close = new Button(this);
    close.setText("关闭");
    close.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View v) {
            finish();
          }
        });
    LinearLayout ops = new LinearLayout(this);
    ops.addView(refresh, new LinearLayout.LayoutParams(0, -2, 1));
    ops.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
    root.addView(ops);

    fillPanelList(list);
    return scroll;
  }

  private void fillPanelList(final LinearLayout list) {
    Bg.run(
            new Runnable() {
              public void run() {
                final java.util.List<LockKillerService.Entry> all =
                    LockKillerService.collectAll(MainActivity.this);
                final java.util.ArrayList<LockKillerService.Entry> show =
                    new java.util.ArrayList<>();
                try {
                  for (LockKillerService.Entry e : all) {
                    if (e == null || e.pkg == null) continue;
                    if (Whitelist.isProtected(MainActivity.this, e.pkg)) continue;
                    show.add(e);
                  }
                } catch (Throwable ignored) {
                }
                ui.post(
                    new Runnable() {
                      public void run() {
                        list.removeAllViews();
                        for (final LockKillerService.Entry e : show) {
                          LinearLayout row = new LinearLayout(MainActivity.this);
                          row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                          row.setPadding(dp(8), dp(8), dp(8), dp(8));
                          ImageView ic = new ImageView(MainActivity.this);
                          if (e.icon != null) ic.setImageDrawable(e.icon);
                          else {
                            ic.setImageDrawable(getPackageManager().getDefaultActivityIcon());
                            Icons.loadAsync(MainActivity.this, e.pkg, ic);
                          }
                          row.addView(ic, new LinearLayout.LayoutParams(dp(36), dp(36)));
                          TextView tv = new TextView(MainActivity.this);
                          tv.setText(e.label + "\n" + e.pkg);
                          tv.setTextSize(13);
                          tv.setPadding(dp(10), 0, 0, 0);
                          row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
                          row.setOnClickListener(
                              new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                  new AlertDialog.Builder(MainActivity.this)
                                      .setTitle(e.label + "\n" + e.pkg)
                                      .setItems(
                                          new String[] {"强杀", "冻结", "卸载"},
                                          new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(DialogInterface d, int w) {
                                              if (w == 0) SelfGuard.panelStrike(MainActivity.this);
                                              else if (w == 1) {
                                                SelfGuard.freeze(MainActivity.this, e.pkg);
                                              } else UninstallFlow.run(
                                                  MainActivity.this, e.pkg, e.label);
                                            }
                                          })
                                      .setNegativeButton("取消", null)
                                      .show();
                                }
                              });
                          list.addView(row, new LinearLayout.LayoutParams(-1, -2));
                          View line = new View(MainActivity.this);
                          line.setBackgroundColor(Color.parseColor("#E5EAF3"));
                          list.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
                        }
                      }
                    });
              }
            });
  }

  /** v11.3：shell 级门禁控制 */
  /** v11.3：按键诊断 */
  private void showKeyDiag() {
    Bg.run(
            new Runnable() {
              public void run() {
                long last = getSharedPreferences("lk_prefs", 0).getLong("last_key_at", 0L);
                String ago =
                    last <= 0 ? "从未收到" : ((System.currentTimeMillis() - last) / 1000) + " 秒前";
                StringBuilder sb = new StringBuilder();
                sb.append("连按次数阈值：")
                    .append(getSharedPreferences("lk_prefs", 0).getInt("press_count", 3))
                    .append(" 次\n");
                sb.append("音量键开关：")
                    .append(getSharedPreferences("lk_prefs", 0).getBoolean("vol_trigger", true))
                    .append("\n");
                sb.append("摇一摇开关：")
                    .append(getSharedPreferences("lk_prefs", 0).getBoolean("shake_trigger", true))
                    .append(" · 灵敏度 ")
                    .append(getSharedPreferences("lk_prefs", 0).getInt("shake_level", LockKillerService.SHAKE_LEVEL_DEFAULT))
                    .append("/10\n");
                sb.append("最近按键：").append(ago).append("\n\n");
                String lite =
                    Shell.run("tail -12 /data/local/tmp/maopai_lite/input.log 2>/dev/null");
                sb.append("lite 收键日志：\n")
                    .append(lite == null || lite.trim().isEmpty() ? "（无）" : lite.trim());
                final String text = sb.toString();
                ui.post(
                    new Runnable() {
                      public void run() {
                        new AlertDialog.Builder(MainActivity.this)
                            .setTitle("🎛 按键诊断")
                            .setMessage(text)
                            .setPositiveButton("关闭", null)
                            .show();
                      }
                    });
              }
            });
  }

  private void showShellGateDialog() {
    final String[] items = {"启动 / 修复", "停止", "查看日志"};
    new AlertDialog.Builder(this)
        .setTitle("门禁（shell 级）\n" + ShellGate.statusFast())
        .setItems(
            items,
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                  Bg.run(
                          new Runnable() {
                            public void run() {
                              ShellGate.start(MainActivity.this);
                              ui.post(
                                  new Runnable() {
                                    public void run() {
                                      Toast.makeText(
                                              MainActivity.this,
                                              "门禁状态：" + ShellGate.statusFast(),
                                              Toast.LENGTH_SHORT)
                                          .show();
                                      refreshAll();
                                    }
                                  });
                            }
                          });
                } else if (which == 1) {
                  Bg.run(
                          new Runnable() {
                            public void run() {
                              ShellGate.stop();
                              ui.post(
                                  new Runnable() {
                                    public void run() {
                                      Toast.makeText(MainActivity.this, "门禁已停止", Toast.LENGTH_SHORT)
                                          .show();
                                      refreshAll();
                                    }
                                  });
                            }
                          });
                } else {
                  Bg.run(
                          new Runnable() {
                            public void run() {
                              String log =
                                  Shell.run(
                                      "tail -40 /data/local/tmp/maopai_lite/gate_shell.log"
                                          + " 2>/dev/null");
                              final String text =
                                  (log == null || log.trim().isEmpty()) ? "暂无日志" : log.trim();
                              ui.post(
                                  new Runnable() {
                                    public void run() {
                                      new AlertDialog.Builder(MainActivity.this)
                                          .setTitle("门禁日志")
                                          .setMessage(text)
                                          .setPositiveButton("关闭", null)
                                          .show();
                                    }
                                  });
                            }
                          });
                }
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private View buildUi() {
    ScrollView scrollView = new ScrollView(this);
    scrollView.setFillViewport(true);
    try { android.graphics.drawable.Drawable _bg = UiBg.drawable(this); if (_bg != null) scrollView.setBackground(_bg); } catch (Throwable ignored) {}
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(1);
    root.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {
              Color.parseColor("#DCECFF"), Color.parseColor("#EEF5FF"), Color.parseColor("#FFFFFF")
            }));
    root.setPadding(dp(16), dp(18), dp(16), dp(30));
    scrollView.addView(root);

    LinearLayout top = new LinearLayout(this);
    top.setOrientation(0);
    top.setGravity(16);
    ImageView iconView = new ImageView(this);
    try {
      iconView.setImageDrawable(getPackageManager().getApplicationIcon(getPackageName()));
    } catch (Throwable ignored) {
    }
    top.addView(iconView, new LinearLayout.LayoutParams(dp(36), dp(36)));
    LinearLayout brandBox = new LinearLayout(this);
    brandBox.setOrientation(LinearLayout.VERTICAL);
    brandBox.setPadding(dp(10), 0, 0, 0);
    TextView brand = new TextView(this);
    brand.setText("神游安全");
    brand.setTextSize(18.0f);
    brand.setTypeface(null, 1);
    brand.setTextColor(Color.parseColor("#0F172A"));
    brandBox.addView(brand);
    TextView brandSub = new TextView(this);
    brandSub.setText("防护 · 隔离 · 自愈 · 反打");
    brandSub.setTextSize(10.5f);
    brandSub.setTextColor(Color.parseColor("#7B8794"));
    brandSub.setPadding(0, dp(1), 0, 0);
    brandBox.addView(brandSub);
    top.addView(brandBox, new LinearLayout.LayoutParams(0, -2, 1.0f));
    TextView moon = new TextView(this);
    moon.setText("☾");
    moon.setGravity(17);
    moon.setTextSize(15.0f);
    moon.setTextColor(Color.parseColor("#64748B"));
    GradientDrawable moonBg = new GradientDrawable();
    moonBg.setColor(0xCCFFFFFF);
    moonBg.setCornerRadius(dp(18));
    moonBg.setStroke(dp(1), Color.parseColor("#E5EAF3"));
    moon.setBackground(moonBg);
    top.addView(moon, new LinearLayout.LayoutParams(dp(36), dp(36)));
    root.addView(top);

    LinearLayout tabBar = new LinearLayout(this);
    tabBar.setOrientation(0);
    GradientDrawable tabBg = new GradientDrawable();
    tabBg.setColor(0xCCFFFFFF);
    tabBg.setCornerRadius(dp(22));
    tabBg.setStroke(dp(1), Color.parseColor("#E5EAF3"));
    tabBar.setBackground(tabBg);
    tabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
    this.tabFunc = makeTabPill("功能");
    this.tabVirus = makeTabPill("病毒扫描");
    this.tabSet = makeTabPill("设置");
    tabBar.addView(this.tabFunc, new LinearLayout.LayoutParams(0, dp(40), 1.0f));
    tabBar.addView(this.tabVirus, new LinearLayout.LayoutParams(0, dp(40), 1.0f));
    tabBar.addView(this.tabSet, new LinearLayout.LayoutParams(0, dp(40), 1.0f));
    this.tabVirus.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        startActivity(new Intent(MainActivity.this, WhitelistActivity.class)
            .putExtra(WhitelistActivity.EXTRA_MODE, "av"));
      }
    });
    LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(-1, -2);
    tabLp.topMargin = dp(16);
    tabLp.bottomMargin = dp(12);
    root.addView(tabBar, tabLp);

    this.statusCard = new LinearLayout(this);
    this.statusCard.setOrientation(LinearLayout.VERTICAL);
    GradientDrawable statusBg = new GradientDrawable();
    statusBg.setColor(Color.parseColor("#F9FFFFFF"));
    statusBg.setCornerRadius(dp(24));
    statusBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    this.statusCard.setBackground(statusBg);
    this.statusCard.setPadding(dp(16), dp(14), dp(16), dp(14));
    this.statusCard.setElevation(dp(2));
    this.statusCard.setClickable(true);
    this.statusCard.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        pressFeedback(v);
      }
    });
    LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
    statusLp.bottomMargin = dp(6);
    root.addView(this.statusCard, statusLp);

    this.funcBox = new LinearLayout(this);
    this.funcBox.setOrientation(1);
    root.addView(this.funcBox);

    this.tileGrid = new LinearLayout(this);
    this.tileGrid.setOrientation(1);
    this.funcBox.addView(this.tileGrid);
    Button allAppsBtn = new Button(this);
    allAppsBtn.setText("📊  应用状态\n全部应用 · 插件 · 处置记录");
    allAppsBtn.setAllCaps(false);
    allAppsBtn.setTextSize(14.0f);
    allAppsBtn.setTextColor(Color.parseColor("#1D4ED8"));
    allAppsBtn.setGravity(android.view.Gravity.CENTER);
    allAppsBtn.setLineSpacing(dp(2), 1.05f);
    allAppsBtn.setMinHeight(dp(64));
    GradientDrawable appsBg = new GradientDrawable();
    appsBg.setColor(Color.parseColor("#EFF6FF"));
    appsBg.setCornerRadius(dp(20));
    appsBg.setStroke(dp(1), Color.parseColor("#BFDBFE"));
    allAppsBtn.setBackground(appsBg);
    allAppsBtn.setElevation(0f);
    allAppsBtn.setStateListAnimator(null);
    LinearLayout.LayoutParams allAppsLp = new LinearLayout.LayoutParams(-1, dp(68));
    allAppsLp.topMargin = dp(10);
    allAppsLp.bottomMargin = dp(2);
    allAppsBtn.setLayoutParams(allAppsLp);
    allAppsBtn.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View v) {
            startActivity(
                new Intent(MainActivity.this, WhitelistActivity.class)
                    .putExtra(WhitelistActivity.EXTRA_MODE, "appstatus"));
          }
        });
    this.funcBox.addView(allAppsBtn);

    // 病毒库检测已合并到“病毒扫描”页，主界面不再重复占用空间。
    this.virusList = null;

    addSectionTitle(this.funcBox, "🧊 已冻结应用（点一下解冻）");
    this.frozenList = new LinearLayout(this);
    this.frozenList.setOrientation(1);
    this.frozenList.setBackground(cardBg());
    this.frozenList.setPadding(dp(10), dp(8), dp(10), dp(8));
    LinearLayout.LayoutParams frozenLp = new LinearLayout.LayoutParams(-1, -2);
    frozenLp.topMargin = dp(2);
    frozenLp.bottomMargin = dp(6);
    this.funcBox.addView(this.frozenList, frozenLp);

    addSectionTitle(this.funcBox, "⚠️ 高权限应用（画像，不等于病毒）");
    this.suspList = new LinearLayout(this);
    this.suspList.setOrientation(1);
    this.suspList.setBackground(cardBg());
    this.suspList.setPadding(dp(10), dp(8), dp(10), dp(8));
    LinearLayout.LayoutParams suspLp = new LinearLayout.LayoutParams(-1, -2);
    suspLp.topMargin = dp(2);
    suspLp.bottomMargin = dp(6);
    this.funcBox.addView(this.suspList, suspLp);

    addSectionTitle(this.funcBox, "📋 操作日志");
    LinearLayout logCard = new LinearLayout(this);
    logCard.setOrientation(1);
    logCard.setBackground(cardBg());
    logCard.setPadding(dp(10), dp(8), dp(10), dp(8));
    LinearLayout.LayoutParams logCardLp = new LinearLayout.LayoutParams(-1, -2);
    logCardLp.topMargin = dp(2);
    logCardLp.bottomMargin = dp(4);
    this.logView = new TextView(this);
    this.logView.setTextSize(12.0f);
    this.logView.setTextColor(Color.parseColor("#64748B"));
    this.logView.setLineSpacing(dp(2), 1.1f);
    this.logView.setPadding(dp(2), dp(2), dp(2), dp(8));
    try {
      this.logView.setTag(UiFx.NO_FEEDBACK_TAG, Boolean.TRUE);
    } catch (Throwable ignored) {
    }
    this.logView.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View v) {
            showFullLogDialog();
          }
        });
    logCard.addView(this.logView, new LinearLayout.LayoutParams(-1, -2));
    this.funcBox.addView(logCard, logCardLp);
    Button logBtn = new Button(this);
    logBtn.setText("查看完整安全日志");
    logBtn.setAllCaps(false);
    logBtn.setTextSize(14.0f);
    logBtn.setTypeface(null, 1);
    logBtn.setTextColor(Color.WHITE);
    logBtn.setMinHeight(dp(48));
    GradientDrawable logBg = new GradientDrawable();
    logBg.setColor(Color.parseColor("#2563EB"));
    logBg.setCornerRadius(dp(16));
    logBtn.setBackground(logBg);
    logBtn.setElevation(0f);
    logBtn.setStateListAnimator(null);
    LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(-1, dp(48));
    logLp.topMargin = dp(6);
    logBtn.setLayoutParams(logLp);
    logBtn.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View v) {
            showShieldLogDialog();
          }
        });
    this.funcBox.addView(logBtn);

    addSectionTitle(this.funcBox, "📂 应用管理");
    this.manageList = new LinearLayout(this);
    this.manageList.setOrientation(1);
    this.funcBox.addView(this.manageList);

    this.bottomBar = new LinearLayout(this);
    this.bottomBar.setOrientation(0);
    this.bottomBar.setPadding(dp(10), dp(8), dp(10), dp(8));
    this.bottomBar.setBackgroundColor(Color.parseColor("#CCFFFFFF"));
    this.bottomBar.setVisibility(View.GONE);
    this.subTabSet = new TextView(this);
    this.subTabSet.setText("⚙ 设置");
    this.subTabSet.setGravity(17);
    this.subTabSet.setTextSize(15);
    this.subTabSet.setPadding(0, dp(12), 0, dp(12));
    this.subTabModule = new TextView(this);
    this.subTabModule.setText("🧩 模块");
    this.subTabModule.setGravity(17);
    this.subTabModule.setTextSize(15);
    this.subTabModule.setPadding(0, dp(12), 0, dp(12));
    this.bottomBar.addView(this.subTabSet, new LinearLayout.LayoutParams(0, -2, 1f));
    this.bottomBar.addView(this.subTabModule, new LinearLayout.LayoutParams(0, -2, 1f));

    this.setBox = new LinearLayout(this);
    this.setBox.setOrientation(1);
    this.setBox.setVisibility(View.GONE);
    root.addView(this.setBox);

    this.moduleBox = new LinearLayout(this);
    this.moduleBox.setOrientation(1);
    this.moduleBox.setVisibility(View.GONE);
    root.addView(this.moduleBox);
    if (this.bottomBar != null) root.addView(this.bottomBar);

    final Runnable showSet = new Runnable() { public void run() {
      moduleBox.animate().alpha(0f).setDuration(100).withEndAction(new Runnable() { public void run() {
        moduleBox.setVisibility(View.GONE); moduleBox.setAlpha(1f);
        setBox.setAlpha(0f); setBox.setVisibility(View.VISIBLE);
        setBox.animate().alpha(1f).setDuration(140).start();
      }}).start();
      styleSubTab(true);
    }};
    final Runnable showModule = new Runnable() { public void run() {
      setBox.animate().alpha(0f).setDuration(100).withEndAction(new Runnable() { public void run() {
        setBox.setVisibility(View.GONE); setBox.setAlpha(1f);
        moduleBox.setAlpha(0f); moduleBox.setVisibility(View.VISIBLE);
        moduleBox.animate().alpha(1f).setDuration(140).start();
      }}).start();
      styleSubTab(false);
    }};
    this.subTabSet.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      pressFeedback(v); showSet.run();
    }});
    this.subTabModule.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      pressFeedback(v); showModule.run();
    }});

    styleTab(this.tabFunc, !openModuleRequested);
    styleTab(this.tabSet, openModuleRequested);
    if (openModuleRequested) {
      if (funcBox != null) funcBox.setVisibility(View.GONE);
      if (setBox != null) setBox.setVisibility(View.GONE);
      if (moduleBox != null) { moduleBox.setVisibility(View.VISIBLE); moduleBox.setAlpha(1f); }
      if (bottomBar != null) bottomBar.setVisibility(View.VISIBLE);
      styleSubTab(false);
    }
    return scrollView;
  }

  private TextView makeTabPill(String str) {
    TextView textView = new TextView(this);
    textView.setText(str);
    textView.setGravity(17);
    textView.setTextSize(15.0f);
    textView.setTypeface(null, 1);
    textView.setTextColor(Color.parseColor("#64748B"));
    textView.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            setTab(tabFunc != null && view == tabFunc ? 0 : 1);
          }
        });
    return textView;
  }

  private void pressFeedback(View v) {
    try {
      v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80)
          .withEndAction(new Runnable() { public void run() {
            v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
          }}).start();
    } catch (Throwable ignored) {}
  }

  private void styleSubTab(boolean settings) {
    try {
      GradientDrawable on = new GradientDrawable();
      on.setCornerRadius(dp(10));
      on.setColor(Color.parseColor("#1A73E8"));
      GradientDrawable off = new GradientDrawable();
      off.setCornerRadius(dp(10));
      off.setColor(Color.parseColor("#E8EEF9"));
      subTabSet.setBackground(settings ? on : off);
      subTabSet.setTextColor(settings ? Color.WHITE : Color.parseColor("#334155"));
      subTabModule.setBackground(settings ? off : on);
      subTabModule.setTextColor(settings ? Color.parseColor("#334155") : Color.WHITE);
    } catch (Throwable ignored) {}
  }

  private void styleTab(TextView textView, boolean z) {
    if (textView == null) {
      return;
    }
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setColor(z ? Color.parseColor("#1A73E8") : 0);
    gradientDrawable.setCornerRadius(dp(18));
    textView.setBackground(gradientDrawable);
    textView.setTextColor(z ? -1 : Color.parseColor("#64748B"));
  }

  private void setTab(int i) {
    this.currentTab = i;
    styleTab(this.tabFunc, i == 0);
    styleTab(this.tabSet, i == 1);
    if (this.funcBox != null) {
      this.funcBox.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
    }
    if (this.setBox != null) {
      this.setBox.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
      try { if (this.bottomBar != null) this.bottomBar.setVisibility(View.GONE); } catch (Throwable ignored) {}
    }
  }

  /** 把 refreshTiles 生成的「系统权限」及之后的设置项搬到设置页 */
  private void splitTabs() {
    if (this.tileGrid == null || this.setBox == null || this.funcBox == null) {
      return;
    }
    int iStart = -1;
    for (int i = 0; i < this.tileGrid.getChildCount(); i++) {
      View childAt = this.tileGrid.getChildAt(i);
      if (childAt instanceof TextView) {
        CharSequence text = ((TextView) childAt).getText();
        if (text != null && text.toString().contains("🛡 防护")) {
          iStart = i;
          break;
        }
      }
    }
    if (iStart >= 0) {
      this.setBox.removeAllViews();
      ArrayList<View> arrayList = new ArrayList<>();
      for (int i = iStart; i < this.tileGrid.getChildCount(); i++) {
        arrayList.add(this.tileGrid.getChildAt(i));
      }
      for (View view : arrayList) {
        this.tileGrid.removeView(view);
        this.setBox.addView(view, new LinearLayout.LayoutParams(-1, -2));
      }
    }
    View oldMode = this.funcBox.findViewWithTag("mode_section");
    if (oldMode != null) {
      this.funcBox.removeView(oldMode);
    }
    LinearLayout modeSection = buildModeSection();
    modeSection.setTag("mode_section");
    this.funcBox.addView(modeSection, 0);
    if (iStart >= 0) {
      Whitelist.migrate(this);
      final int whiteCount = Whitelist.userWhitelist(this).size();
      final int builtinCount = Whitelist.installedEssentials(this).size();
      // v11.3：强杀/面板/隔离/账本/备份
      addActionRow(
          this.setBox,
          "🚧",
          "已隔离应用",
          "点按可解除（断网/挂起/撤权会一并恢复）",
          new Runnable() {
            @Override
            public void run() {
              final java.util.Set<String> q =
                  new java.util.LinkedHashSet<>(
                      getSharedPreferences("lk_prefs", 0)
                          .getStringSet("quarantined", new java.util.HashSet<String>()));
              if (q.isEmpty()) {
                Toast.makeText(MainActivity.this, "当前没有隔离的应用", 0).show();
                return;
              }
              final String[] arr = q.toArray(new String[0]);
              final String[] items = new String[arr.length];
              for (int i = 0; i < arr.length; i++) items[i] = arr[i];
              new AlertDialog.Builder(MainActivity.this)
                  .setTitle("已隔离 " + q.size() + " 个（点按解除）")
                  .setItems(
                      items,
                      new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                          final String pkg = items[w];
                          Bg.run(
                                  new Runnable() {
                                    public void run() {
                                      Quarantine.release(MainActivity.this, pkg);
                                      ui.post(
                                          new Runnable() {
                                            public void run() {
                                              Toast.makeText(MainActivity.this, "已解除隔离 " + pkg, 0)
                                                  .show();
                                              refreshAll();
                                            }
                                          });
                                    }
                                  });
                        }
                      })
                  .setNeutralButton(
                      "全部解除",
                      new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                          Bg.run(
                                  new Runnable() {
                                    public void run() {
                                      final boolean released = Quarantine.releaseAll(MainActivity.this);
                                      ui.post(
                                          new Runnable() {
                                            public void run() {
                                              Toast.makeText(MainActivity.this, released ? "已全部解除" : "部分隔离未能解除，记录已保留", 0).show();
                                              refreshAll();
                                            }
                                          });
                                    }
                                  });
                        }
                      })
                  .setNegativeButton("关闭", null)
                  .show();
            }
          });
      addActionRow(
          this.setBox,
          "💾",
          "配置备份",
          "加密导出 / 导入（白名单、流程、广告白名单等）",
          new Runnable() {
            @Override
            public void run() {
              new AlertDialog.Builder(MainActivity.this)
                  .setTitle("💾 配置备份")
                  .setItems(
                      new String[] {"导出配置", "导入配置"},
                      new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                          Bg.run(
                                  new Runnable() {
                                    public void run() {
                                      final String r =
                                          w == 0
                                              ? Backup.export(MainActivity.this)
                                              : Backup.importConfig(MainActivity.this);
                                      ui.post(
                                          new Runnable() {
                                            public void run() {
                                              Toast.makeText(
                                                      MainActivity.this, r, Toast.LENGTH_LONG)
                                                  .show();
                                              refreshAll();
                                            }
                                          });
                                    }
                                  });
                        }
                      })
                  .setNegativeButton("取消", null)
                  .show();
            }
          });
      addSectionTitle(this.moduleBox, "🧩 模块管理");
      addActionRow(
          this.moduleBox,
          "🧩",
          "一键装入模块",
          "安装 / 修复 maopai_guard，安装后即时生效，无需重启",
          new Runnable() {
            @Override
            public void run() {
              confirmInstallModules();
            }
          });
      addActionRow(
          this.moduleBox,
          "🧹",
          "一键卸载模块",
          "停止并移除 maopai_guard 模块；保留 App 数据，重启后列表刷新",
          new Runnable() {
            @Override
            public void run() {
              confirmRemoveModules();
            }
          });
      addSectionTitle(this.setBox, "📱 白名单");
      addActionRow(
          this.setBox,
          "📱",
          "白名单管理",
          whiteCount + " 个自定义 · 内置放行 " + builtinCount + " 个已安装 · 点击管理",
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              Intent intent = new Intent(MainActivity.this, (Class<?>) WhitelistActivity.class);
              intent.putExtra(WhitelistActivity.EXTRA_MODE, "normal");
              MainActivity.this.startActivity(intent);
            }
          });
    } else if (this.setBox.getChildCount() == 0) {
      addLabel(this.setBox, "设置项加载中…");
    }
    this.funcBox.setVisibility(this.currentTab == 0 ? View.VISIBLE : View.GONE);
    this.setBox.setVisibility(this.currentTab == 1 ? View.VISIBLE : View.GONE);
  }

  public void chooseBatchAction(final List<LockKillerService.Entry> list) {
    new AlertDialog.Builder(this)
        .setTitle("对选中的 " + list.size() + " 个应用")
        .setItems(
            new String[] {"🚀 批量强杀（按我的流程）", "🧊 批量冻结（禁用）", "📱 批量加入白名单", "卸载（自动升级）"},
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.runBatch(list, i);
              }
            })
        .show();
  }

  /** v5.50：启用被禁用的应用，并把它从“神游冻结”名单移除。 */
  private void unfreezeApp(final String pkg) {
    Bg.runOrNewThread(
            "unfreeze-app",
            new Runnable() {
              @Override
              public void run() {
                boolean ok = false;
                try {
                  if (Shell.available()) {
                    Recover.restore(MainActivity.this, pkg);
                    try {
                      android.content.pm.ApplicationInfo ai =
                          getPackageManager().getApplicationInfo(pkg, 0);
                      ok = !AppStatusPage.isDisabledForUser(MainActivity.this, ai, pkg);
                    } catch (Throwable ignored) {
                    }
                  }
                } catch (Throwable ignored) {
                }
                if (ok) {
                  try {
                    SelfGuard.unmarkFrozen(MainActivity.this, pkg);
                    java.util.Set<String> pd =
                        new java.util.HashSet<>(
                            getSharedPreferences("lk_prefs", 0)
                                .getStringSet("panel_disabled", new java.util.HashSet<String>()));
                    pd.remove(pkg);
                    getSharedPreferences("lk_prefs", 0).edit().putStringSet("panel_disabled", pd).apply();
                  } catch (Throwable ignored) {
                  }
                }
                final boolean success = ok;
                MainActivity.this.ui.post(
                    new Runnable() {
                      @Override
                      public void run() {
                        Toast.makeText(
                                MainActivity.this,
                                success ? "已解冻 " + pkg : "解冻未完成，已保留冻结记录：" + pkg,
                                Toast.LENGTH_SHORT)
                            .show();
                        MainActivity.this.refreshAll();
                      }
                    });
              }
            });
  }

  public void confirmExec(String str, final String str2) {
    if (!Cap.mustUseA11y(this)) {
      if (Shell.availableFast()) {
        new AlertDialog.Builder(this)
            .setMessage(str)
            .setPositiveButton(
                "执行",
                new DialogInterface.OnClickListener() {
                  @Override // android.content.DialogInterface.OnClickListener
                  public void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.execAsync(str2);
                  }
                })
            .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
            .show();
        return;
      } else {
        Toast.makeText(this, "需要 Shizuku 或 Root 权限", 1).show();
        return;
      }
    }
    String strTrim = str2.substring(str2.lastIndexOf(32) + 1).trim();
    if (str2.contains("uninstall")) {
      int strikes = 0;
      try {
        strikes = com.maojieshenyou.app.defense.CounterStrike.strikes(this, strTrim);
      } catch (Throwable ignored) {
      }
      if (strikes >= 3 || com.maojieshenyou.app.VirusDb.isKnownVirus(strTrim)) {
        com.maojieshenyou.app.UninstallQueue.uninstall(this, strTrim);
        Toast.makeText(this, "已知攻击者，免确认卸载：" + strTrim, Toast.LENGTH_SHORT).show();
        refreshAll();
        return;
      }
      Shield.requestUninstall(this, strTrim);
    } else {
      Shield.strike(this, LockKillerService.instance, strTrim);
      // A11Y 模式没有 suspend/iptables 能力，只做压制，不写隔离名单
      Toast.makeText(this, "已压制 " + strTrim + "（A11Y模式不做真隔离）", 1).show();
    }
    refreshAll();
  }

  public void doKill() {
    LockKillerService lockKillerService = LockKillerService.instance;
    if (lockKillerService == null) {
      if (Shell.availableFast()) {
        Toast.makeText(this, "Root/Shizuku 模式：直接清场", 0).show();
        Bg.run(
                new Runnable() {
                  public void run() {
                    try {
                      int a = SelfGuard.killRunningNow(MainActivity.this);
                      int b = SelfGuard.purgeOnce(MainActivity.this, false);
                      final int n = a + b;
                      runOnUiThread(
                          new Runnable() {
                            public void run() {
                              Toast.makeText(MainActivity.this, "已清场 " + n + " 个应用", 1).show();
                            }
                          });
                    } catch (Throwable ignored) {
                    }
                  }
                });
      } else {
        Toast.makeText(this, "请先开启无障碍服务", 0).show();
      }
      return;
    }
    if (Cap.mustUseA11y(this)) {
      Shield.engageAllAsync(
          this,
          lockKillerService,
          new Handler(Looper.getMainLooper()),
          new Shield.Callback() {
            @Override // com.maojieshenyou.app.Shield.Callback
            public void done(int i) {
              String str;
              MainActivity mainActivity = MainActivity.this;
              if (i > 0) {
                str = "已压制 " + i + " 个可疑应用";
              } else {
                str = "当前没有需要压制的应用";
              }
              Toast.makeText(mainActivity, str, 1).show();
            }
          });
    } else if (Shell.availableFast()) {
      lockKillerService.killCurrentForeground();
    } else {
      Toast.makeText(this, "请先授权 Shizuku（或 Root）", 1).show();
    }
  }

  public int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  public void execAsync(final String str) {
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                final String strRun = Shell.run(str);
                MainActivity.this.ui.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        Toast.makeText(
                                MainActivity.this,
                                strRun.trim().isEmpty() ? "已执行" : strRun.trim(),
                                1)
                            .show();
                        MainActivity.this.refreshAll();
                      }
                    });
              }
            });
  }

  private volatile long a11yCacheAt = 0L;
  private volatile boolean a11yCacheVal = false;
  private volatile long overlayCacheAt = 0L;
  private volatile boolean overlayCacheVal = false;

  private boolean isOverlayAllowedCached() {
    long now = System.currentTimeMillis();
    if (now - overlayCacheAt < 2000L) return overlayCacheVal;
    boolean v = false;
    try { v = Settings.canDrawOverlays(this); } catch (Throwable ignored) {}
    overlayCacheVal = v;
    overlayCacheAt = now;
    return v;
  }

  private boolean isAccessibilityEnabled() {
    long now = System.currentTimeMillis();
    if (now - a11yCacheAt < 2000L) return a11yCacheVal;
    String string =
        Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services");
    boolean v;
    if (string == null) {
      v = false;
    } else if (!string.contains(getPackageName() + "/" + LockKillerService.class.getName())
        && !string.contains(getPackageName() + "/.LockKillerService")) {
      v = false;
    } else {
      v = true;
    }
    a11yCacheVal = v;
    a11yCacheAt = now;
    return v;
  }

  private boolean isIgnoringBattery() {
    try {
      PowerManager powerManager = (PowerManager) getSystemService("power");
      return powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName());
    } catch (Throwable unused) {
      return false;
    }
  }

  private View makeGridCell(
      final LockKillerService.Entry entry,
      final boolean z,
      final List<LockKillerService.Entry> list) {
    boolean zContains =
        new HashSet(getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()))
            .contains(entry.pkg);
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setGravity(1);
    linearLayout.setPadding(dp(3), dp(6), dp(3), dp(6));
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(10));
    gradientDrawable.setColor(0xCCFFFFFF);
    if (zContains) {
      gradientDrawable.setStroke(dp(2), Color.parseColor("#2E7D32"));
    } else if (entry.settingWriter || entry.accessibility || (z && entry.score > 0)) {
      gradientDrawable.setStroke(dp(2), Color.parseColor("#C62828"));
    } else {
      gradientDrawable.setStroke(dp(1), Color.parseColor("#DDDDDD"));
    }
    linearLayout.setBackground(gradientDrawable);
    ImageView imageView = new ImageView(this);
    if (entry.icon != null) {
      imageView.setImageDrawable(entry.icon);
    } else {
      imageView.setImageDrawable(getPackageManager().getDefaultActivityIcon());
      Icons.loadAsync(this, entry.pkg, imageView);
    }
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(42), dp(42));
    layoutParams.gravity = 1;
    linearLayout.addView(imageView, layoutParams);
    TextView textView = new TextView(this);
    StringBuilder sb = new StringBuilder();
    sb.append(zContains ? "✓ " : "");
    sb.append(entry.label);
    textView.setText(sb.toString());
    textView.setTextSize(9.0f);
    textView.setMaxLines(1);
    textView.setEllipsize(TextUtils.TruncateAt.END);
    textView.setGravity(17);
    textView.setTextColor(
        (entry.accessibility || (z && entry.score > 0))
            ? Color.parseColor("#C62828")
            : Color.parseColor("#333333"));
    LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
    layoutParams2.topMargin = dp(2);
    linearLayout.addView(textView, layoutParams2);
    if (z && (entry.score > 0 || entry.accessibility)) {
      TextView textView2 = new TextView(this);
      textView2.setText(
          Risks.badges(
                  entry.root,
                  entry.shizuku,
                  entry.accessibility,
                  entry.overlay,
                  entry.accOn,
                  entry.settingWriter)
              .replace(" ", ""));
      textView2.setTextSize(8.0f);
      textView2.setTextColor(Color.parseColor("#C62828"));
      textView2.setGravity(17);
      linearLayout.addView(textView2);
    }
    try {
      String combo = permAuditCombos == null ? null : permAuditCombos.get(entry.pkg);
      if (combo != null && !combo.isEmpty()) {
        TextView tvCombo = new TextView(this);
        tvCombo.setText(combo);
        tvCombo.setTextSize(8.0f);
        tvCombo.setTextColor(Color.parseColor("#B91C1C"));
        tvCombo.setGravity(17);
        tvCombo.setMaxLines(2);
        tvCombo.setEllipsize(TextUtils.TruncateAt.END);
        linearLayout.addView(tvCombo);
      }
    } catch (Throwable ignored) {
    }
    linearLayout.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            if (z) {
              MainActivity.this.showActionDialog(entry);
            } else {
              MainActivity.this.showAppMenu(entry.pkg, entry.label);
            }
          }
        });
    linearLayout.setOnLongClickListener(
        new View.OnLongClickListener() {
          @Override // android.view.View.OnLongClickListener
          public boolean onLongClick(View view) {
            MainActivity.this.showBatchDialog(list, z ? "批量处置" : "批量加入白名单");
            return true;
          }
        });
    return linearLayout;
  }

  private View makeTile(final Tile tile) {
    int color;
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setGravity(17);
    linearLayout.setPadding(dp(4), dp(9), dp(4), dp(9));
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(12));
    if (tile.state == 1) {
      gradientDrawable.setColor(Color.parseColor("#E8F5E9"));
      gradientDrawable.setStroke(dp(2), Color.parseColor("#43A047"));
    } else if (tile.state == 2) {
      gradientDrawable.setColor(Color.parseColor("#FFF3E0"));
      gradientDrawable.setStroke(dp(2), Color.parseColor("#FB8C00"));
    } else {
      gradientDrawable.setColor(0xCCFFFFFF);
      gradientDrawable.setStroke(dp(2), Color.parseColor("#BDBDBD"));
    }
    linearLayout.setBackground(gradientDrawable);
    TextView textView = new TextView(this);
    textView.setText(tile.icon);
    textView.setTextSize(23.0f);
    textView.setGravity(17);
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setText(tile.title);
    textView2.setTextSize(11.0f);
    textView2.setTextColor(-16777216);
    textView2.setGravity(17);
    textView2.setMaxLines(2);
    linearLayout.addView(textView2);
    TextView textView3 = new TextView(this);
    textView3.setText(tile.status);
    textView3.setTextSize(9.0f);
    if (tile.state == 2) {
      color = Color.parseColor("#E65100");
    } else {
      color = Color.parseColor(tile.state == 1 ? "#2E7D32" : "#757575");
    }
    textView3.setTextColor(color);
    textView3.setGravity(17);
    linearLayout.addView(textView3);
    linearLayout.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            if (tile.action != null) {
              tile.action.run();
            }
          }
        });
    return linearLayout;
  }

  public void openAppInfo() {
    try {
      startActivity(
          new Intent(
              "android.settings.APPLICATION_DETAILS_SETTINGS",
              Uri.parse("package:" + getPackageName())));
    } catch (Throwable unused) {
    }
  }

  public void openAutoStart() {
    String[][] strArr = {
      new String[] {
        "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"
      },
      new String[] {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartActivity"},
      new String[] {
        "com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"
      }
    };
    for (int i = 0; i < 3; i++) {
      String[] strArr2 = strArr[i];
      try {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(strArr2[0], strArr2[1]));
        intent.addFlags(268435456);
        startActivity(intent);
        Toast.makeText(this, "找到自启动管理，请允许神游安全", 1).show();
        return;
      } catch (Throwable unused) {
      }
    }
    try {
      Intent intent2 = new Intent("miui.intent.action.OP_AUTO_START");
      intent2.addCategory("android.intent.category.DEFAULT");
      startActivity(intent2);
    } catch (Throwable unused2) {
      openAppInfo();
      Toast.makeText(this, "未找到自启动页，请在应用信息里手动允许自启动", 1).show();
    }
  }

  public void refreshAll() {
    try { UiFx.attachAll(getWindow().getDecorView()); } catch (Throwable ignored) {}
    long jCurrentTimeMillis = System.currentTimeMillis();
    if (jCurrentTimeMillis - this.lastRefreshAt < 800) {
      return;
    }
    this.lastRefreshAt = jCurrentTimeMillis;
    Crash.mark("refreshAll 开始");
    refreshStatusLine();
    Crash.mark("状态栏 OK");
    refreshTiles();
    Crash.mark("瓷砖 OK");
    refreshLogs();
    refreshManageRows();
    Crash.mark("refreshAll 完成");
    if (!this.bgRefreshBusy.compareAndSet(false, true)) {
      scanFrozen();
      return;
    }
    BG.execute(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
            final List<VirusDb.Hit> listScan = VirusDb.scan(MainActivity.this);
            final List listBuildSuspicious = MainActivity.this.buildSuspicious();
            HighPermAudit.Snapshot auditSnapshot = null;
            try {
              auditSnapshot = HighPermAudit.collectCached(MainActivity.this);
            } catch (Throwable ignored) {
            }
            final java.util.Map<String, String> auditCombos =
                MainActivity.this.mergePermAudit(listBuildSuspicious, auditSnapshot);
            boolean tmpRunning;
            try {
              tmpRunning = DefenseUi.sentinelRunning(MainActivity.this);
            } catch (Throwable unused) {
              tmpRunning = false;
            }
            final boolean zSentinelV3 = tmpRunning;
            try {
              Risks.accessibilityCapable(MainActivity.this);
            } catch (Throwable unused2) {
            }
            try {
              // v5.05：不再在刷新/进入主页时自动部署，避免 root/setprop 卡住 UI；部署只在 WirelessActivity 手动点
              MainActivity.adbStatusOk = Adb.isAvailable();
            } catch (Throwable unused5) {
            }
            MainActivity.this.runOnUiThread(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    if (MainActivity.this.isFinishing() || MainActivity.this.isDestroyed()) return;
                    MainActivity.sentinelV3Running = zSentinelV3;
                    MainActivity.this.permAuditCombos = auditCombos;
                    MainActivity.this.renderVirus(listScan);
                    MainActivity.this.renderSuspicious(listBuildSuspicious);
                  }
                });
            } finally {
              MainActivity.this.bgRefreshBusy.set(false);
            }
          }
        });
    scanFrozen();
  }

  private void showShieldLogDialog() {
    try {
      ShieldLogDialog.show(this);
    } catch (Throwable t) {
      Toast.makeText(this, "日志打开失败: " + t, Toast.LENGTH_SHORT).show();
    }
  }

  private void showFullLogDialog() {
    try {
      ShieldLogDialog.showAll(this);
    } catch (Throwable t) {
      Toast.makeText(this, "日志打开失败: " + t, Toast.LENGTH_SHORT).show();
    }
  }

  private void showAllAppsStatus() {
    try {
      LockKillerService.invalidateCollectCache();
      Bg.run("lk-all-apps", 
              new Runnable() {
                @Override
                public void run() {
                  final java.util.List<LockKillerService.Entry> list =
                      LockKillerService.collectAll(MainActivity.this);
                  runOnUiThread(
                      new Runnable() {
                        @Override
                        public void run() {
                          try {
                            if (list.isEmpty()) {
                              Toast.makeText(MainActivity.this, "没有可显示的应用", Toast.LENGTH_SHORT)
                                  .show();
                              return;
                            }
                            LinearLayout box = new LinearLayout(MainActivity.this);
                            box.setOrientation(LinearLayout.VERTICAL);
                            box.setPadding(dp(4), dp(2), dp(4), dp(6));
                            for (int i = 0; i < list.size(); i++) {
                              final LockKillerService.Entry e = list.get(i);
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

                              LinearLayout row = new LinearLayout(MainActivity.this);
                              row.setOrientation(LinearLayout.HORIZONTAL);
                              row.setGravity(16);
                              row.setPadding(dp(10), dp(9), dp(10), dp(9));
                              row.setBackgroundColor(
                                  i % 2 == 0 ? Color.WHITE : Color.parseColor("#F8FAFD"));
                              ImageView ic = new ImageView(MainActivity.this);
                              if (e.icon != null) ic.setImageDrawable(e.icon);
                              else {
                                ic.setImageDrawable(getPackageManager().getDefaultActivityIcon());
                                Icons.loadAsync(MainActivity.this, e.pkg, ic);
                              }
                              row.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));

                              LinearLayout texts = new LinearLayout(MainActivity.this);
                              texts.setOrientation(LinearLayout.VERTICAL);
                              texts.setPadding(dp(12), 0, 0, 0);
                              TextView name = new TextView(MainActivity.this);
                              name.setText(e.label);
                              name.setTextSize(15.0f);
                              name.setTypeface(null, Typeface.BOLD);
                              name.setTextColor(Color.parseColor("#1F2937"));
                              texts.addView(name);
                              TextView pk = new TextView(MainActivity.this);
                              pk.setText(e.pkg);
                              pk.setTextSize(10.5f);
                              pk.setTextColor(Color.parseColor("#64748B"));
                              texts.addView(pk);
                              TextView stv = new TextView(MainActivity.this);
                              stv.setText("状态：" + st);
                              stv.setTextSize(10.5f);
                              stv.setTextColor(
                                  Color.parseColor(
                                      (e.whitelist || e.builtin)
                                          ? "#2E7D32"
                                          : (e.system ? "#1A73E8" : "#C62828")));
                              texts.addView(stv);
                              row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1.0f));
                              row.setOnClickListener(
                                  new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                      showAllAppActions(e);
                                    }
                                  });
                              box.addView(row, new LinearLayout.LayoutParams(-1, -2));
                              View line = new View(MainActivity.this);
                              line.setBackgroundColor(Color.parseColor("#E5EAF3"));
                              box.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
                            }
                            ScrollView sv = new ScrollView(MainActivity.this);
                            sv.addView(box);
                            new AlertDialog.Builder(MainActivity.this)
                                .setTitle("应用状态 · " + list.size() + " 个（含插件）")
                                .setView(sv)
                                .setNegativeButton("关闭", null)
                                .show();
                          } catch (Throwable t) {
                            Toast.makeText(MainActivity.this, "应用状态失败: " + t, Toast.LENGTH_SHORT)
                                .show();
                          }
                        }
                      });
                }
              });
    } catch (Throwable t) {
      Toast.makeText(this, "应用状态失败: " + t, Toast.LENGTH_SHORT).show();
    }
  }

  private void showAllAppActions(final LockKillerService.Entry e) {
    final String[] acts =
        (e.builtin || e.system || CriticalApps.isCritical(this, e.pkg))
            ? new String[] {"恢复（enable/unsuspend/启动）"}
            : (e.whitelist
                ? new String[] {"移出白名单", "恢复（enable/unsuspend/启动）"}
                : new String[] {"卸载", "冻结（disable-user）", "恢复（enable/unsuspend/启动）"});
    new AlertDialog.Builder(this)
        .setTitle(e.label + "\n" + e.pkg)
        .setItems(
            acts,
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                runAllAppAction(e, which);
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void runAllAppAction(final LockKillerService.Entry e, final int which) {
    if (e.builtin || e.system || CriticalApps.isCritical(this, e.pkg)) {
      if (which == 0) runRestore(e);
      return;
    }
    if (e.whitelist) {
      if (which == 0) {
        java.util.Set<String> wl =
            new java.util.HashSet<>(
                getSharedPreferences("lk_prefs", 0)
                    .getStringSet("whitelist", new java.util.HashSet<String>()));
        wl.remove(e.pkg);
        getSharedPreferences("lk_prefs", 0).edit().putStringSet("whitelist", wl).apply();
        LockKillerService.invalidateCollectCache();
        Toast.makeText(this, "已移出白名单: " + e.pkg, Toast.LENGTH_SHORT).show();
        refreshAll();
        return;
      }
      if (which == 1) {
        runRestore(e);
        return;
      }
    }
    if (com.maojieshenyou.app.Risks.isDailyProtected(this, e.pkg)) {
      Toast.makeText(this, "系统/日常应用受保护", Toast.LENGTH_SHORT).show();
      return;
    }

    if (which == 0 && AdminRemover.isAdminActive(this, e.pkg)) {
      AdminRemover.request(this, e.pkg);
      Toast.makeText(this, "正在接管设备管理员: " + e.pkg, Toast.LENGTH_LONG).show();
      return;
    }
    if (which == 0 && !Shell.available()) {
      Shield.requestUninstall(this, e.pkg);
      Toast.makeText(this, "打开系统卸载框: " + e.pkg, Toast.LENGTH_SHORT).show();
      return;
    }
    if (!Shell.available()) {
      Toast.makeText(this, "冻结/恢复需要 Root 或 Shizuku", Toast.LENGTH_SHORT).show();
      return;
    }
    if (which == 0) {
      UninstallFlow.run(this, e.pkg, e.label);
      return;
    }
    if (which == 1) {
      AppHistory.record(this, e.pkg, e.label, "冻结");
      SelfGuard.markFrozen(this, e.pkg);
    }
    Bg.run(
            new Runnable() {
              @Override
              public void run() {
                try {
                  if (which == 0) {
                    // 统一流程：正门 → L1 → L2
                  } else if (which == 1) {
                    Shell.runAsync("pm disable-user " + Platform.userArg() + " " + e.pkg);
                  } else if (which == 2) {
                    Recover.restore(MainActivity.this, e.pkg);
                    try {
                      android.content.Intent i =
                          getPackageManager().getLaunchIntentForPackage(e.pkg);
                      if (i != null) {
                        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                      }
                    } catch (Throwable ignored) {
                    }
                  }
                  runOnUiThread(
                      new Runnable() {
                        @Override
                        public void run() {
                          Toast.makeText(
                                  MainActivity.this, "已执行: " + actsLabel(which), Toast.LENGTH_SHORT)
                              .show();
                          refreshAll();
                        }
                      });
                } catch (Throwable t) {
                  runOnUiThread(
                      new Runnable() {
                        @Override
                        public void run() {
                          Toast.makeText(MainActivity.this, "失败: " + t, Toast.LENGTH_SHORT).show();
                        }
                      });
                }
              }
            });
  }

  private void runRestore(final LockKillerService.Entry e) {
    if (!Shell.available()) {
      Toast.makeText(this, "恢复需要 Root 或 Shizuku", Toast.LENGTH_SHORT).show();
      return;
    }
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  Recover.restore(MainActivity.this, e.pkg);
                  try {
                    android.content.Intent i = getPackageManager().getLaunchIntentForPackage(e.pkg);
                    if (i != null) {
                      i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                      startActivity(i);
                    }
                  } catch (Throwable ignored) {
                  }
                  runOnUiThread(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(MainActivity.this, "已恢复: " + e.label, Toast.LENGTH_SHORT)
                              .show();
                          refreshAll();
                        }
                      });
                } catch (Throwable t) {
                  runOnUiThread(
                      new Runnable() {
                        public void run() {
                          Toast.makeText(MainActivity.this, "恢复失败: " + t, Toast.LENGTH_SHORT)
                              .show();
                        }
                      });
                }
              }
            });
  }

  private String actsLabel(int which) {
    if (which == 0) return "卸载";
    if (which == 1) return "冻结";
    if (which == 2) return "恢复";
    return "操作";
  }

  private void refreshLogs() {
    if (this.logView == null) {
      return;
    }
    long jCurrentTimeMillis = System.currentTimeMillis();
    if (jCurrentTimeMillis - this.lastLogsAt < 900) {
      return;
    }
    this.lastLogsAt = jCurrentTimeMillis;
    StringBuilder sb = new StringBuilder();
    List<String> logs = LockKillerService.readShieldLogs();
    if (logs.isEmpty()) {
      sb.append("（暂无安全护盾日志）");
    } else {
      Iterator<String> it = logs.iterator();
      int i = 0;
      while (it.hasNext()) {
        sb.append(it.next());
        sb.append('\n');
        i++;
        if (i >= 5) {
          break;
        }
      }
    }
    this.logView.setText(sb.toString());
  }

  private void refreshManageRows() {
    boolean z;
    if (this.manageList == null) {
      return;
    }
    HashSet hashSet =
        new HashSet(getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
    if (this.manageList.getChildCount() <= 0 || !hashSet.equals(this.lastManageWl)) {
      this.lastManageWl = hashSet;
      this.manageList.removeAllViews();
      HashSet<String> hashSet2 =
          new HashSet(getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
      PackageManager packageManager = getPackageManager();
      int i = 0;
      int i2 = 0;
      for (String str : hashSet2) {
        try {
          packageManager.getApplicationInfo(str, 0);
          z = true;
        } catch (Throwable unused) {
          z = false;
        }
        if (z) {
          if (VirusDb.isKnownVirus(str)) {
            i2++;
          } else {
            i++;
          }
        }
      }
    }
  }

  private void refreshStatusLine() {
    if (this.statusCard == null) return;
    boolean a11y = isAccessibilityEnabled();
    boolean overlay = isOverlayAllowedCached();
    boolean shizuku = Cap.hasShizuku();
    boolean root = Cap.hasRoot();
    int mode = DefenseMode.get(this);
    boolean a11yMode = mode == DefenseMode.A11Y;
    String channel = a11yMode ? "纯无障碍" : Cap.channelName(this);
    String ver = "v" + versionName() + "(" + versionCode() + ") · 反打版";
    String sig = a11y + "|" + overlay + "|" + shizuku + "|" + root + "|" + mode + "|" + channel + "|" + Master.isOn(this) + "|" + ver;
    if (sig.equals(this.lastStatusText)) return;
    this.lastStatusText = sig;

    this.statusCard.removeAllViews();
    boolean running = Master.isOn(this);
    boolean ok = a11y && overlay;
    int badgeColor = running ? (ok ? Color.parseColor("#16A34A") : Color.parseColor("#D97706")) : Color.parseColor("#94A3B8");
    String badgeText = !running ? "已休眠" : (ok ? "防护运行中" : "需要处理");
    int badgeBg = running ? (ok ? Color.parseColor("#ECFDF5") : Color.parseColor("#FFF7ED")) : Color.parseColor("#F1F5F9");

    LinearLayout head = new LinearLayout(this);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(android.view.Gravity.CENTER_VERTICAL);
    TextView shield = new TextView(this);
    shield.setText("🛡");
    shield.setTextSize(15.0f);
    head.addView(shield);
    TextView title = new TextView(this);
    title.setText("安全状态");
    title.setTextSize(13.0f);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#64748B"));
    title.setPadding(dp(6), 0, 0, 0);
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1.0f));
    TextView badge = new TextView(this);
    badge.setText(badgeText);
    badge.setTextSize(11.0f);
    badge.setTypeface(null, 1);
    badge.setTextColor(badgeColor);
    GradientDrawable badgeDrawable = new GradientDrawable();
    badgeDrawable.setColor(badgeBg);
    badgeDrawable.setCornerRadius(dp(14));
    badge.setBackground(badgeDrawable);
    badge.setPadding(dp(10), dp(5), dp(10), dp(5));
    head.addView(badge);
    this.statusCard.addView(head);

    LinearLayout chips = new LinearLayout(this);
    chips.setOrientation(LinearLayout.HORIZONTAL);
    chips.setPadding(0, dp(12), 0, 0);
    addStatusChip(chips, "无障碍", a11y ? "已开启" : "未开启", a11y, false);
    addStatusChip(chips, "悬浮窗", overlay ? "已开启" : "未开启", overlay, false);
    boolean shOn = Shell.useShizuku();
    boolean rootOn = Shell.useRoot();
    addStatusChip(chips, "Shizuku",
        a11yMode ? "未使用" : (!shOn ? "已关闭" : (shizuku ? "已连接" : "未连接")),
        shizuku && shOn && !a11yMode, a11yMode || !shOn);
    addStatusChip(chips, "Root",
        a11yMode ? "未使用" : (!rootOn ? "已关闭" : (root ? "已授权" : "未授权")),
        root && rootOn && !a11yMode, a11yMode || !rootOn);
    this.statusCard.addView(chips);

    TextView foot = new TextView(this);
    foot.setText("通道 " + channel + "  ·  " + ver);
    foot.setTextSize(10.5f);
    foot.setTypeface(Typeface.MONOSPACE);
    foot.setTextColor(Color.parseColor("#94A3B8"));
    foot.setPadding(0, dp(12), 0, 0);
    this.statusCard.addView(foot);
  }

  private void addStatusChip(LinearLayout parent, String label, String value, boolean ok, boolean muted) {
    LinearLayout chip = new LinearLayout(this);
    chip.setOrientation(LinearLayout.VERTICAL);
    chip.setGravity(android.view.Gravity.CENTER);
    chip.setPadding(dp(4), dp(9), dp(4), dp(9));
    int bg = muted ? Color.parseColor("#F8FAFC") : (ok ? Color.parseColor("#F0FDF4") : Color.parseColor("#FFF7ED"));
    int fg = muted ? Color.parseColor("#94A3B8") : (ok ? Color.parseColor("#15803D") : Color.parseColor("#B45309"));
    GradientDrawable gd = new GradientDrawable();
    gd.setColor(bg);
    gd.setCornerRadius(dp(14));
    chip.setBackground(gd);
    TextView l = new TextView(this);
    l.setText(label);
    l.setTextSize(10.5f);
    l.setTextColor(Color.parseColor("#64748B"));
    l.setGravity(android.view.Gravity.CENTER);
    chip.addView(l);
    TextView v = new TextView(this);
    v.setText(value);
    v.setTextSize(12.0f);
    v.setTypeface(null, 1);
    v.setTextColor(fg);
    v.setGravity(android.view.Gravity.CENTER);
    v.setPadding(0, dp(2), 0, 0);
    chip.addView(v);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1.0f);
    lp.setMargins(dp(3), 0, dp(3), 0);
    parent.addView(chip, lp);
  }

  /* 反打防御：后台汇总一行状态，回到 UI 线程刷新瓷砖副标题（节流 15 秒，避免频繁走 Shell） */
  private void refreshDefenseSummary() {
    long jCurrentTimeMillis = System.currentTimeMillis();
    if (jCurrentTimeMillis - defenseSummaryAt < 15000) {
      return;
    }
    defenseSummaryAt = jCurrentTimeMillis;
    BG.execute(
        new Runnable() { // 后台读反打状态（DefenseUi.summary 内部可能走 Shell，不能放主线程）
          @Override // java.lang.Runnable
          public void run() {
            String str;
            try {
              str = DefenseUi.summary(MainActivity.this);
            } catch (Throwable th) {
              str = null;
            }
            if (str == null || str.length() == 0) {
              return;
            }
            MainActivity.defenseSummaryCache = str;
            final String str2 = str;
            MainActivity.this.ui.post(
                new Runnable() { // 回 UI 线程只改 TextView 文本
                  @Override // java.lang.Runnable
                  public void run() {
                    TextView textView = MainActivity.this.defenseStatusView;
                    if (textView != null) {
                      textView.setText(str2);
                    }
                  }
                });
          }
        });
  }

  /* 反打防御：点击 → 后台取完整状态 + 最近处置 → 回 UI 线程弹出等宽文本对话框 */
  private void showDefenseStatus() {
    Toast.makeText(this, "正在读取反打防御状态…", 0).show();
    BG.execute(
        new Runnable() { // CounterBootstrap.status 内部 tail 哨兵日志，必须在后台线程
          @Override // java.lang.Runnable
          public void run() {
            String str;
            try {
              str = DefenseUi.fullStatus(MainActivity.this);
            } catch (Throwable th) {
              str = "读取失败：" + th;
            }
            if (str == null || str.length() == 0) {
              str = "（暂无反打防御状态）";
            }
            String tmpPkg = null;
            try {
              List<String> handled = DefenseUi.recentlyHandled(MainActivity.this);
              if (handled != null && !handled.isEmpty()) {
                tmpPkg = handled.get(0);
              }
            } catch (Throwable ignored) {
            }
            final String str2 = str;
            final String str3 = tmpPkg;
            MainActivity.this.ui.post(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    MainActivity.this.showDefenseStatusDialog(str2, str3);
                  }
                });
          }
        });
  }

  /* 反打防御状态弹窗：ScrollView 包 TextView，可选中、等宽、11sp；有最近处置时多一个“撤销”按钮 */
  private void showDefenseStatusDialog(String str, final String str2) {
    try {
      if (isFinishing()) {
        return;
      }
      TextView textView = new TextView(this);
      textView.setText(str);
      textView.setTextSize(11.0f);
      textView.setTypeface(Typeface.MONOSPACE);
      textView.setTextIsSelectable(true);
      textView.setTextColor(-16777216);
      textView.setPadding(dp(12), dp(8), dp(12), dp(8));
      ScrollView scrollView = new ScrollView(this);
      scrollView.addView(textView, new LinearLayout.LayoutParams(-1, -2));
      AlertDialog.Builder builder =
          new AlertDialog.Builder(this)
              .setTitle("反打防御状态")
              .setView(scrollView)
              .setPositiveButton("关闭", (DialogInterface.OnClickListener) null);
      if (str2 != null && str2.length() > 0) {
        builder.setNeutralButton(
            "撤销最近处置 " + str2,
            new DialogInterface.OnClickListener() { // 撤销最近一个被处置的应用
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.undoLastHandled(str2);
              }
            });
      }
      builder.show();
    } catch (Throwable th) {
      Toast.makeText(this, "打开反打防御状态失败：" + th, 1).show();
    }
  }

  /* 撤销最近一次处置：后台调 CounterBootstrap.undo，确认 strike 记录消失后 Toast 并刷新 */
  private void undoLastHandled(final String str) {
    Toast.makeText(this, "正在撤销 " + str + " 的处置…", 0).show();
    BG.execute(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            boolean ok = false;
            try {
              com.maojieshenyou.app.defense.CounterBootstrap.undo(MainActivity.this, str);
              // CounterStrike.undo 内部再起线程执行 Shell（pm enable/appops/stat/netpolicy），
              // 这里等 strike 键被清掉（最多 10 秒）作为“撤销完成”的判据
              for (int i = 0; i < 50; i++) {
                try {
                  Thread.sleep(200L);
                } catch (InterruptedException ignored) {
                }
                if (!MainActivity.this.hasStrike(str)) {
                  ok = true;
                  break;
                }
              }
            } catch (Throwable ignored) {
            }
            final boolean zOk = ok;
            MainActivity.this.ui.post(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    Toast.makeText(
                            MainActivity.this,
                            zOk ? ("已撤销 " + str + " 的处置") : ("已提交撤销 " + str + "（后台执行中）"),
                            zOk ? 0 : 1)
                        .show();
                    MainActivity.defenseSummaryAt = 0L;
                    MainActivity.this.refreshTiles();
                  }
                });
          }
        });
  }

  /* 该包名是否还有未撤销的 strike 记录（读 lk_defense prefs，很轻） */
  private boolean hasStrike(String str) {
    try {
      if (str == null || str.length() == 0) {
        return false;
      }
      return getSharedPreferences("lk_defense", 0).getInt("strike:" + str, 0) > 0;
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 供其他页面复用：支付宝/微信切换 + 收款码。 */
  public static void showDonate(android.app.Activity act) {
    try {
      int pad = (int) (18 * act.getResources().getDisplayMetrics().density);
      LinearLayout box = new LinearLayout(act);
      box.setOrientation(1);
      box.setPadding(pad, pad / 2, pad, pad / 2);
      final ImageView imageView = new ImageView(act);
      imageView.setAdjustViewBounds(true);
      LinearLayout row = new LinearLayout(act);
      row.setOrientation(0);
      row.setPadding(0, 0, 0, pad);
      Button alipay = new Button(act);
      alipay.setText("支付宝");
      Button wechat = new Button(act);
      wechat.setText("微信");
      alipay.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { imageView.setImageBitmap(DonateQr.get(0)); }
      });
      wechat.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { imageView.setImageBitmap(DonateQr.get(1)); }
      });
      row.addView(alipay, new LinearLayout.LayoutParams(0, -2, 1f));
      row.addView(wechat, new LinearLayout.LayoutParams(0, -2, 1f));
      box.addView(row);
      box.addView(imageView);
      imageView.setImageBitmap(DonateQr.get(0));
      new AlertDialog.Builder(act)
          .setTitle("🍚 请大肥鱼吃大白饭")
          .setView(box)
          .setPositiveButton("关闭", null)
          .show();
    } catch (Throwable t) {
      Toast.makeText(act, "收款码加载失败: " + t, 0).show();
    }
  }

  private void showDonateDialog() {
    try {
      LinearLayout box = new LinearLayout(this);
      box.setOrientation(1);
      box.setPadding(dp(18), dp(8), dp(18), dp(8));
      final ImageView imageView = new ImageView(this);
      imageView.setAdjustViewBounds(true);
      LinearLayout buttonRow = new LinearLayout(this);
      buttonRow.setOrientation(0);
      buttonRow.setPadding(0, 0, 0, dp(12));
      Button alipay = new Button(this);
      alipay.setText("支付宝");
      Button wechat = new Button(this);
      wechat.setText("微信");
      alipay.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              imageView.setImageBitmap(DonateQr.get(0));
            }
          });
      wechat.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              imageView.setImageBitmap(DonateQr.get(1));
            }
          });
      buttonRow.addView(alipay, new LinearLayout.LayoutParams(0, -2, 1.0f));
      buttonRow.addView(wechat, new LinearLayout.LayoutParams(0, -2, 1.0f));
      box.addView(buttonRow);
      box.addView(imageView);
      imageView.setImageBitmap(DonateQr.get(0));
      new AlertDialog.Builder(this)
          .setTitle("🍚 请大肥鱼吃大白饭")
          .setView(box)
          .setPositiveButton("关闭", (DialogInterface.OnClickListener) null)
          .show();
    } catch (Throwable t) {
      Toast.makeText(this, "收款码加载失败: " + t, 0).show();
    }
  }

  private void showModuleInstallChooser() {
    new AlertDialog.Builder(this)
        .setTitle("安装模块")
        .setMessage("门禁与防格机自动运行；选择模块操作：")
        .setPositiveButton(
            "一键写入模块",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                startModuleInstallAnimation();
              }
            })
        .setNeutralButton(
            "一键卸载模块",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                confirmRemoveModules();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void confirmInstallModules() {
    new AlertDialog.Builder(this)
        .setTitle("安装 / 修复防护模块")
        .setMessage(
            "APK 内置：\n"
                + "• maopai_guard 单模块\n"
                + "• 内含 pm/cmd/am 目标保护、卸载/清数据拦护、防格机看守、Shizuku 门禁看护\n\n"
                + "支持 KernelSU / Magisk / APatch。安装后会立即热启动 service.sh，门禁和守护马上生效，无需重启；只有模块管理器列表刷新或系统级挂载才需要重启。当前单模块不含系统应用载荷。继续？")
        .setPositiveButton(
            "安装",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                startModuleInstallAnimation();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  /** 模块写入：固定阶段进度清单（恢复旧版干净动画，不再用闪烁/循环省略号）。 */
  private void startModuleInstallAnimation() {
    final String[] stages = {
      "校验模块包", "停止旧守护", "写入 maopai_guard", "交给 Root 管理器", "热启动并验证"
    };
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(android.widget.LinearLayout.VERTICAL);
    box.setPadding(dp(22), dp(18), dp(22), dp(12));
    TextView title = new TextView(this);
    title.setText("正在刷入 Root 模块");
    title.setTextSize(20f);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setTextColor(android.graphics.Color.parseColor("#1565C0"));
    box.addView(title);
    final TextView sub = new TextView(this);
    sub.setText("阶段 1/5 · " + stages[0]);
    sub.setTextSize(13f);
    sub.setTextColor(android.graphics.Color.parseColor("#64748B"));
    sub.setPadding(0, dp(6), 0, dp(10));
    box.addView(sub);
    final android.widget.ProgressBar bar =
        new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setMax(100);
    box.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
    final TextView[] rows = new TextView[stages.length];
    for (int i = 0; i < stages.length; i++) {
      TextView row = new TextView(this);
      row.setTextSize(13f);
      row.setText("○ " + stages[i]);
      row.setTextColor(android.graphics.Color.parseColor("#94A3B8"));
      row.setPadding(dp(2), dp(7), 0, dp(1));
      rows[i] = row;
      box.addView(row);
    }
    final AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setView(box)
            .setCancelable(false)
            .show();
    final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    final boolean[] finished = {false};
    final Runnable[] advance = new Runnable[1];
    final int[] idx = {0};
    final Runnable timeout =
        new Runnable() {
          @Override
          public void run() {
            if (finished[0]) return;
            finished[0] = true;
            h.removeCallbacks(advance[0]);
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            showModuleInstallResult("刷入超时：Root 管理器长时间没有返回结果。请检查模块管理器/权限后重试。");
          }
        };
    h.postDelayed(timeout, 30000L);
    advance[0] =
        new Runnable() {
          @Override
          public void run() {
            if (finished[0] || dialog == null || !dialog.isShowing()) return;
            int cur = idx[0];
            for (int j = 0; j < rows.length; j++) {
              if (j < cur) {
                rows[j].setText("✓ " + stages[j]);
                rows[j].setTextColor(android.graphics.Color.parseColor("#1B8A3A"));
              } else if (j == cur) {
                rows[j].setText("● " + stages[j]);
                rows[j].setTextColor(android.graphics.Color.parseColor("#1565C0"));
              } else {
                rows[j].setText("○ " + stages[j]);
                rows[j].setTextColor(android.graphics.Color.parseColor("#94A3B8"));
              }
            }
            sub.setText("阶段 " + (cur + 1) + "/" + stages.length + " · " + stages[cur]);
            bar.setProgress((int) ((cur + 1) * 100f / stages.length));
            if (cur < stages.length - 1) {
              idx[0] = cur + 1;
              h.postDelayed(advance[0], 650L);
            }
          }
        };
    h.post(advance[0]);
    Bg.run(
        "lk-module-install",
        new Runnable() {
          @Override
          public void run() {
            final String r = ModuleInstaller.install(MainActivity.this);
            runOnUiThread(
                new Runnable() {
                  @Override
                  public void run() {
                    if (finished[0]) return;
                    finished[0] = true;
                    h.removeCallbacks(advance[0]);
                    h.removeCallbacks(timeout);
                    for (int j = 0; j < rows.length; j++) {
                      rows[j].setText("✓ " + stages[j]);
                      rows[j].setTextColor(android.graphics.Color.parseColor("#1B8A3A"));
                    }
                    bar.setProgress(100);
                    h.postDelayed(
                        new Runnable() {
                          @Override
                          public void run() {
                            if (dialog != null && dialog.isShowing()) dialog.dismiss();
                            showModuleInstallResult(r);
                          }
                        },
                        320L);
                  }
                });
          }
        });
  }

  private void showModuleInstallResult(String result) {
    boolean failed =
        result == null
            || result.contains("安装失败")
            || result.contains("需要 Root")
            || result.contains("未检测到可用的模块管理器");
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(android.widget.LinearLayout.VERTICAL);
    box.setGravity(android.view.Gravity.CENTER);
    box.setPadding(dp(24), dp(20), dp(24), dp(16));
    TextView mark = new TextView(this);
    mark.setText(failed ? "✕" : "✓");
    mark.setTextSize(52f);
    mark.setGravity(android.view.Gravity.CENTER);
    mark.setTextColor(android.graphics.Color.parseColor(failed ? "#C62828" : "#2E7D32"));
    box.addView(mark);
    TextView title = new TextView(this);
    title.setText(failed ? "Root 管理器刷入失败" : "Root 管理器刷入成功");
    title.setTextSize(20f);
    title.setGravity(android.view.Gravity.CENTER);
    title.setTypeface(null, 1);
    title.setPadding(0, dp(6), 0, dp(10));
    box.addView(title);
    TextView msg = new TextView(this);
    msg.setText(
        (result == null ? "模块没有返回结果" : result)
            + (failed ? "" : "\n\n已热启动守护，无需等待重启。\n模块管理器列表刷新才需要重启。"));
    msg.setTextSize(13f);
    msg.setGravity(android.view.Gravity.CENTER);
    msg.setTextColor(android.graphics.Color.parseColor("#334155"));
    box.addView(msg);
    new AlertDialog.Builder(this)
        .setView(box)
        .setPositiveButton("完成", null)
        .show();
  }

  private void confirmRemoveModules() {
    new AlertDialog.Builder(this)
        .setTitle("一键删除全部模块")
        .setMessage(
            "会停止门禁、外部守护、模块看护，并移除 maopai_guard 模块。\n\n"
                + "App 数据、prefs、Lite 备份保留。\n"
                + "重启后模块列表才会彻底刷新。\n\n"
                + "继续？")
        .setPositiveButton(
            "删除",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                Toast.makeText(MainActivity.this, "正在停止并删除模块…", Toast.LENGTH_SHORT).show();
                Bg.run("lk-module-remove", 
                        new Runnable() {
                          @Override
                          public void run() {
                            final String r = ModuleInstaller.removeAll();
                            runOnUiThread(
                                new Runnable() {
                                  @Override
                                  public void run() {
                                    new AlertDialog.Builder(MainActivity.this)
                                        .setTitle("删除结果")
                                        .setMessage(r)
                                        .setPositiveButton("知道了", null)
                                        .show();
                                  }
                                });
                          }
                        });
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private void confirmUninstallSelf() {
    new AlertDialog.Builder(this)
        .setTitle("卸载神游安全？")
        .setMessage("将先关闭设备管理员并打开系统卸载确认。\n\n普通设备管理员不阻止现代 Android 卸载；看门狗自保护需另行关闭。如只想暂停，请用「休眠」。")
        .setPositiveButton(
            "继续卸载",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface d, int which) {
                doUninstallSelf();
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  private boolean selfUninstallLostFocus = false;

  private void doUninstallSelf() {
    // 先标记，但不删除模块/备份，也不关闭保护；系统卸载确认取消时可完整回滚。
    try {
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("self_uninstall", true)
          .putBoolean("self_uninstall_pending", true)
          .apply();
      try { Shell.runAsync("mkdir -p /data/local/tmp/maopai_lite; touch /data/local/tmp/maopai_lite/self_uninstall.flag"); } catch (Throwable ignored) {}
      java.io.FileOutputStream f = new java.io.FileOutputStream(new java.io.File(getFilesDir(), "self_uninstall.flag"));
      f.write("1".getBytes());
      f.close();
    } catch (Throwable ignored) {}
    selfUninstallLostFocus = false;
    try {
      DevicePolicyManager dpm = (DevicePolicyManager) getSystemService("device_policy");
      if (dpm != null) dpm.removeActiveAdmin(new ComponentName(this, AdminReceiver.class));
    } catch (Throwable ignored) {
    }
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + getPackageName())),
          0x5E1F);
    } catch (Throwable t) {
      try {
        startActivityForResult(
            new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())),
            0x5E1F);
      } catch (Throwable t2) {
        restoreAfterSelfUninstallCancel();
      }
    }
  }

  private void restoreAfterSelfUninstallCancel() {
    try {
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("self_uninstall", false)
          .putBoolean("self_uninstall_pending", false)
          .apply();
      try { Shell.runAsync("rm -f /data/local/tmp/maopai_lite/self_uninstall.flag /data/local/tmp/maopai_lite/gate_off /data/adb/.mk_master_off"); } catch (Throwable ignored) {}
      try { new File(getFilesDir(), "self_uninstall.flag").delete(); } catch (Throwable ignored) {}
      Master.setOn(this, true);
      SelfGuard.setOn(this, true);
      try {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService("device_policy");
        if (dpm != null) {
          java.lang.reflect.Method m =
              DevicePolicyManager.class.getMethod(
                  "setActiveAdmin", ComponentName.class, boolean.class);
          m.invoke(dpm, new ComponentName(this, AdminReceiver.class), Boolean.TRUE);
        }
      } catch (Throwable ignored) {}
      Toast.makeText(this, "已取消卸载，保护已恢复", Toast.LENGTH_SHORT).show();
    } catch (Throwable ignored) {}
    selfUninstallLostFocus = false;
  }

  @Override
  public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (!hasFocus) selfUninstallLostFocus = true;
  }

  private void openUrl(String url) {
    try {
      startActivity(
          new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    } catch (Throwable t) {
      Toast.makeText(this, "没有可用的浏览器", 0).show();
    }
  }

  public void refreshTiles() {
    try {
      refreshTilesInner();
    } catch (Throwable t) {
      Log.w("LKKiller", "refreshTiles 构建失败: " + t);
    }
    try {
      splitTabs();
    } catch (Throwable ignored) {
    }
  }

  private void refreshTilesInner() {
    String str;
    String str2;
    String str3;
    String str4;
    String str5;
    String str6;
    if (this.tileGrid == null) {
      return;
    }
    refreshDefenseSummary();
    String strTilesSignature = tilesSignature();
    if (!strTilesSignature.equals(this.lastTilesSig) || this.tileGrid.getChildCount() <= 0) {
      this.lastTilesSig = strTilesSignature;
      this.tileGrid.removeAllViews();
      final SharedPreferences sharedPreferences = getSharedPreferences("lk_prefs", 0);
      boolean zIsRunning = ShizukuHelper.isRunning();
      boolean zHasPermission = ShizukuHelper.hasPermission();
      boolean zHasRoot = Cap.hasRoot();
      boolean zIsAccessibilityEnabled = isAccessibilityEnabled();
      LockKillerService lockKillerService = LockKillerService.instance;
      boolean z =
          (lockKillerService != null && lockKillerService.isBallShown()) || BallOverlay.isShown();
      boolean z2 = sharedPreferences.getBoolean("protect", false);
      boolean z3 = sharedPreferences.getBoolean("auto_heal", true);
      boolean z4 = sharedPreferences.getBoolean("shake_trigger", true);
      boolean z5 = sharedPreferences.getBoolean("vol_trigger", true);
      boolean zMustUseA11y = Cap.mustUseA11y(this);
      boolean zIsOn = Master.isOn(this);
      addSectionTitle(this.tileGrid, zIsOn ? "🟢 总开关 · 运行中" : "💤 总开关 · 已休眠");
      GradientDrawable gradientDrawable = new GradientDrawable();
      gradientDrawable.setCornerRadius(dp(14));
      gradientDrawable.setColor(Color.parseColor(zIsOn ? "#E8F5E9" : "#F5F5F5"));
      gradientDrawable.setStroke(
          dp(2), zIsOn ? Color.parseColor("#2E7D32") : Color.parseColor("#9E9E9E"));
      LinearLayout linearLayout = new LinearLayout(this);
      linearLayout.setOrientation(0);
      linearLayout.setGravity(16);
      linearLayout.setBackground(gradientDrawable);
      linearLayout.setPadding(dp(16), dp(16), dp(16), dp(16));
      TextView textView = new TextView(this);
      textView.setText(zIsOn ? "🟢" : "💤");
      textView.setTextSize(24.0f);
      linearLayout.addView(textView);
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(1);
      linearLayout2.setPadding(dp(14), 0, 0, 0);
      TextView textView2 = new TextView(this);
      textView2.setText(zIsOn ? "神游安全正在保护你" : "神游安全已休眠");
      textView2.setTextSize(16.0f);
      textView2.setTextColor(zIsOn ? Color.parseColor("#1B5E20") : Color.parseColor("#616161"));
      textView2.setTypeface(null, 1);
      linearLayout2.addView(textView2);
      TextView textView3 = new TextView(this);
      textView3.setText(
          (zIsOn
                  ? "点一下全面休眠：无障碍、悬浮球、守护进程、闹钟、原生哨兵全部停止"
                  : "所有服务已停止，不会再自行启动。点一下恢复保护")
              + "\n如果要卸载本应用，请在休眠模式下卸载。");
      textView3.setTextSize(11.0f);
      textView3.setTextColor(Color.parseColor("#757575"));
      linearLayout2.addView(textView3);
      linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
      TextView textView4 = new TextView(this);
      textView4.setText(zIsOn ? "休眠" : "唤醒");
      textView4.setTextSize(14.0f);
      textView4.setTypeface(null, 1);
      textView4.setTextColor(-1);
      GradientDrawable gradientDrawable2 = new GradientDrawable();
      gradientDrawable2.setCornerRadius(dp(20));
      gradientDrawable2.setColor(zIsOn ? Color.parseColor("#C62828") : Color.parseColor("#2E7D32"));
      textView4.setBackground(gradientDrawable2);
      textView4.setPadding(dp(20), dp(9), dp(20), dp(9));
      linearLayout.addView(textView4);
      linearLayout.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              if (Master.isOn(MainActivity.this)) {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("全面休眠？")
                    .setMessage(
                        "将立即停止所有服务：\n\n"
                            + "· 无障碍服务与悬浮球\n"
                            + "· 守护进程与前台服务（通知栏清空）\n"
                            + "· 精确唤醒闹钟与定时任务\n"
                            + "· 原生守护哨兵\n\n"
                            + "休眠后它不会再自行启动，直到你重新打开这个按钮。")
                    .setPositiveButton(
                        "确认休眠",
                        new DialogInterface.OnClickListener() {
                          @Override // android.content.DialogInterface.OnClickListener
                          public void onClick(DialogInterface dialogInterface, int i) {
                            Master.sleep(MainActivity.this);
                            MainActivity.this.refreshTiles();
                            Toast.makeText(MainActivity.this, "已休眠，所有服务停止", 1).show();
                          }
                        })
                    .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
                    .show();
                return;
              }
              Master.wake(MainActivity.this);
              MainActivity.this.refreshTiles();
              Toast.makeText(MainActivity.this, "正在恢复保护…（无障碍可能需要在系统设置里重新开启）", 1).show();
            }
          });
      this.tileGrid.addView(linearLayout);
      addSectionTitle(this.tileGrid, "🛡 防护");
      addSwitchRow(
          this.tileGrid,
          "⚡",
          "悬浮球",
          z ? "显示中" : "已隐藏",
          z,
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              MainActivity.this.toggleBall();
            }
          });
      addSwitchRow(
          this.tileGrid,
          "🛡",
          "自动防护",
          z2 ? "10 分钟内累计 5 次 → 自动卸载；否则弹窗询问" : "已关闭",
          z2,
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              sharedPreferences
                  .edit()
                  .putBoolean("protect", !sharedPreferences.getBoolean("protect", false))
                  .apply();
              MainActivity.this.refreshTiles();
            }
          });
      boolean z9 = sharedPreferences.getBoolean("volume_guard", true);
      boolean zIsOn2 = PermGuard.isOn(this);
      List<String> listMissing = PermGuard.missing(this);
      if (!Cap.hasShell() && !zMustUseA11y) {
        addActionRow(
            this.tileGrid,
            "🔓",
            "重新授权 root / Shizuku",
            "重装会换 uid，Root 管理器的授权会被清掉，需要手动点一次",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                java.util.ArrayList<String[]> mgrs = new java.util.ArrayList<>();
                String firstMgr = RootEnv.managerPackage();
                if (firstMgr != null && firstMgr.length() > 0)
                  mgrs.add(new String[] {firstMgr, null});
                for (String mp : RootEnv.managerPackages())
                  mgrs.add(new String[] {mp, null});
                mgrs.add(new String[] {ShizukuProvider.MANAGER_APPLICATION_ID, null});
                for (String[] strArr2 : mgrs) {
                  try {
                    Intent launchIntentForPackage =
                        strArr2[1] == null
                            ? MainActivity.this
                                .getPackageManager()
                                .getLaunchIntentForPackage(strArr2[0])
                            : new Intent().setClassName(strArr2[0], strArr2[1]);
                    if (launchIntentForPackage != null) {
                      launchIntentForPackage.addFlags(268435456);
                      MainActivity.this.startActivity(launchIntentForPackage);
                      return;
                    }
                    continue;
                  } catch (Throwable unused) {
                  }
                }
                Toast.makeText(MainActivity.this, "没找到 Root / Shizuku 管理器", 0).show();
              }
            });
      }
      final Set<String> setAttackers = AttackGuard.attackers(this);
      // A11Y 也保留物理触发/处置面板入口（底层已有 zMustUseA11y 分支）。
      if (true) {
        LinearLayout linearLayout5 = this.tileGrid;
        if (setAttackers.isEmpty()) {
          str = "还没有检测到攻击（攻击我们的应用会被立即反制，白名单也不例外）";
        } else {
          str = "已反制 " + setAttackers.size() + " 个应用：" + setAttackers;
        }
        addActionRow(
            linearLayout5,
            "⚔",
            "反攻击记录",
            str,
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                if (setAttackers.isEmpty()) {
                  Toast.makeText(MainActivity.this, "暂无攻击记录", 0).show();
                } else {
                  new AlertDialog.Builder(MainActivity.this)
                      .setTitle("已反制的攻击者")
                      .setMessage(
                          setAttackers
                              .toString()
                              .replace("[", "")
                              .replace("]", "")
                              .replace(",", "\n"))
                      .setPositiveButton("关闭", (DialogInterface.OnClickListener) null)
                      .setNeutralButton(
                          "清空记录",
                          new DialogInterface.OnClickListener() {
                            @Override // android.content.DialogInterface.OnClickListener
                            public void onClick(DialogInterface dialogInterface, int i) {
                              AttackGuard.clear(MainActivity.this);
                              MainActivity.this.refreshTiles();
                            }
                          })
                      .show();
                }
              }
            });
        this.defenseStatusView =
            addActionRow(
                this.tileGrid,
                "🛡",
                "反打防御",
                defenseSummaryCache == null ? "正在读取…" : defenseSummaryCache,
                new Runnable() { // 反打防御总览：后台取完整状态后弹窗
                  @Override // java.lang.Runnable
                  public void run() {
                    MainActivity.this.showDefenseStatus();
                  }
                });
        if (true) {
          LinearLayout linearLayout7 = this.tileGrid;
          if (zIsOn2) {
            if (!listMissing.isEmpty()) {
              str5 = "缺少：" + listMissing + "（点一下立即修复）";
            } else if (!Cap.hasShell()) {
              str5 = "神陨模式：权限正常（缺失时点一下打开系统授权页）";
            } else if (listMissing.isEmpty()) {
              str5 = "全部正常（丢权限会自动补回，重装后也自动恢复）";
            } else {
              str5 = "缺少：" + listMissing + "（点一下立即修复）";
            }
            str4 = str5;
          } else {
            str4 = "已关闭";
          }
          addSwitchRow(linearLayout7, "🛡", "权限自愈", str4, zIsOn2, new OnPermSelfHealToggle());
        }
        addSwitchRow(
            this.tileGrid,
            "🔊",
            "音量守护",
            z9 ? "有应用偷改系统音量 → 立刻停止所有非白名单应用并弹出列表" : "已关闭",
            z9,
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                sharedPreferences
                    .edit()
                    .putBoolean("volume_guard", !sharedPreferences.getBoolean("volume_guard", true))
                    .apply();
                MainActivity.this.refreshTiles();
              }
            });
        addSwitchRow(
            this.tileGrid,
            "♻",
            "无障碍自愈",
            z3 ? "被系统关闭时自动恢复" : "已关闭",
            z3,
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                boolean z10 = !sharedPreferences.getBoolean("auto_heal", true);
                sharedPreferences.edit().putBoolean("auto_heal", z10).apply();
                if (z10) {
                  KeepAlive.scheduleJob(MainActivity.this);
                  Bg.run(
                          new Runnable() {
                            @Override // java.lang.Runnable
                            public void run() {
                              KeepAlive.ensureEnabled(MainActivity.this);
                              // 打开自愈只跑一次自愈，不启动/重启反打防御
                              com.maojieshenyou.app.defense.SelfHeal.heal(MainActivity.this);
                            }
                          });
                } else {
                  // 只关“自动自愈”开关本身：不能停反打哨兵（那是总开关 onMasterOff 的语义）
                  KeepAlive.cancelJob(MainActivity.this);
                }
                MainActivity.this.refreshTiles();
              }
            });
        if (!zMustUseA11y) {
          boolean zV3 = sentinelV3Running;
          LinearLayout linearLayout8 = this.tileGrid;
          if (zV3) {
            str3 = "V3 哨兵运行中（点一下重启；旧 Sentinel pid 路径已停用）";
          } else {
            str3 = "V3 哨兵未运行（点一下部署；旧 Sentinel pid 路径已停用）";
          }
          addSwitchRow(linearLayout8, "👾", "原生哨兵", str3, zV3, new OnSentinelToggle(zV3));
          addSwitchRow(
              this.tileGrid,
              "🛡",
              "自保护模式",
              SelfGuard.isOn(this) ? "保护自己 + 白名单，防强杀/冻结/卸载（每 60 秒巡检）" : "已关闭",
              SelfGuard.isOn(this),
              new OnSelfGuardToggle());
        }
        addActionRow(
            this.tileGrid,
            "🧩",
            "安装模块",
            "一键写入 / 一键卸载 maopai_guard",
            new Runnable() {
              @Override
              public void run() {
                MainActivity.this.showModuleInstallChooser();
              }
            });
      addSwitchRow(
          this.tileGrid,
          "🖼",
          "壁纸守护",
          WallpaperGuard.isOn(this) ? "已开启：壁纸被改立刻开面板并询问" : "已关闭",
          WallpaperGuard.isOn(this),
          new Runnable() {
            @Override public void run() {
              boolean v = !WallpaperGuard.isOn(MainActivity.this);
              getSharedPreferences("lk_prefs", 0).edit().putBoolean("wp_guard", v).apply();
              Toast.makeText(MainActivity.this, v ? "壁纸守护已开启" : "壁纸守护已关闭", 0).show();
              try {
                android.widget.TextView d = rowDescMap.get("壁纸守护");
                if (d != null)
                  d.setText(v ? "已开启：壁纸被改立刻开面板并询问" : "已关闭");
              } catch (Throwable ignored) {}
            }
          });
      addActionRow(
          this.tileGrid,
          "🖼",
          "设为守护壁纸",
          "把当前壁纸记为基线，之后被改就触发面板",
          new Runnable() {
            @Override public void run() {
              Toast.makeText(MainActivity.this, WallpaperGuard.setCurrent(MainActivity.this), 0).show();
            }
          });
        addSectionTitle(this.tileGrid, "📳 物理触发");
        addSwitchRow(
            this.tileGrid,
            "📳",
            "摇一摇",
            z4 ? "晃一下就清场" : "已关闭",
            z4,
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                sharedPreferences
                    .edit()
                    .putBoolean(
                        "shake_trigger", !sharedPreferences.getBoolean("shake_trigger", true))
                    .apply();
                MainActivity.this.refreshTiles();
              }
            });
        addSwitchRow(
            this.tileGrid,
            "🔉",
            "音量键连按",
            z5 ? "连按触发" : "已关闭",
            z5,
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                sharedPreferences
                    .edit()
                    .putBoolean("vol_trigger", !sharedPreferences.getBoolean("vol_trigger", true))
                    .apply();
                MainActivity.this.refreshTiles();
              }
            });
        addSectionTitle(this.tileGrid, "⚙ 操作");
        addActionRow(
            this.tileGrid,
            "💥",
            zMustUseA11y ? "一键压制" : "一键杀毒",
            zMustUseA11y ? "踢出前台＋杀后台＋全屏遮蔽（免 root）" : "强制停止当前前台应用",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                MainActivity.this.doKill();
              }
            });
        addActionRow(
            this.tileGrid,
            "📂",
            "处置面板",
            "列出非白名单应用",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                LockKillerService lockKillerService2 = LockKillerService.instance;
                if (lockKillerService2 == null) {
                  if (Shell.availableFast()) {
                    // v5.11：无无障碍也能显示 Root/无线 ADB 处置面板
                    try {
                      Intent pi = new Intent(MainActivity.this, (Class<?>) MainKeepService.class);
                      pi.setAction("com.maojieshenyou.app.SHOW_PANEL");
                      MainActivity.this.startService(pi);
                    } catch (Throwable t) {
                      Toast.makeText(MainActivity.this, "启动面板失败: " + t, 1).show();
                    }
                  } else {
                    Toast.makeText(MainActivity.this, "请先开启无障碍服务", 0).show();
                  }
                } else {
                  lockKillerService2.showAppPicker();
                }
              }
            });
      }
      if (!zMustUseA11y) {
        addActionRow(
            this.tileGrid,
            "♻",
            "无障碍保活",
            "选择已安装的应用，系统关掉它们的无障碍时自动写回",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                MainActivity.this.startActivity(
                    new Intent(MainActivity.this, (Class<?>) A11yKeepActivity.class));
              }
            });
      }
      addActionRow(
          this.tileGrid,
          "⚙",
          "触发参数",
          sharedPreferences.getInt("press_count", 3)
              + " 次 / 灵敏度 "
              + sharedPreferences.getInt("shake_level", LockKillerService.SHAKE_LEVEL_DEFAULT),
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              MainActivity.this.showTriggerDialog();
            }
          });
      addSectionTitle(this.tileGrid, "🔧 系统权限（建议全部开启）");
      addSwitchRow(
          this.tileGrid,
          "♿",
          "无障碍服务",
          zIsAccessibilityEnabled ? "已开启" : "未开启（必需）",
          zIsAccessibilityEnabled,
          new Runnable() {
            @Override
            public void run() {
              MainActivity.this.startActivity(
                  new Intent("android.settings.ACCESSIBILITY_SETTINGS"));
            }
          });
      addActionRow(
          this.tileGrid,
          "🛥",
          "最近任务隐藏",
          "本应用不在最近任务显示；返回请用桌面图标或悬浮球",
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              Toast.makeText(
                      MainActivity.this,
                      "神游安全固定从最近任务隐藏（防划掉），这是设计行为，无需设置。\n返回请用桌面图标或悬浮球。",
                      0)
                  .show();
            }
          });
      if (RomCaps.hasAutoStart(this))
        addActionRow(
            this.tileGrid,
            "🚀",
            "自启动",
            "打开本机自启动管理，允许神游安全自启动",
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                MainActivity.this.openAutoStart();
              }
            });
      addActionRow(
          this.tileGrid,
          "🔋",
          "电池优化（无限制）",
          isIgnoringBattery() ? "已忽略电池优化 ✔" : "未忽略 · 点击申请「不优化」",
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              MainActivity.this.requestIgnoreBattery();
            }
          });
      addActionRow(
          this.tileGrid,
          "🔌",
          "省电策略 / 后台高耗电",
          "打开应用信息页 → 省电策略选「无限制」",
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              RomSettings.openPowerSave(MainActivity.this);
            }
          });
      addActionRow(
          this.tileGrid,
          "🔒",
          "后台弹出界面 / 锁屏显示",
          "应用信息页 → 权限管理 → 允许后台弹出界面",
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              RomSettings.openBackgroundPopup(MainActivity.this);
            }
          });
      addActionRow(
          this.tileGrid,
          "🛡",
          "设备管理员（旧版兼容）",
          SelfGuard.isAdminActive(this)
              ? "已激活 · 仅旧版 Android 有卸载摩擦；Android 10+ 仍可直接卸载"
              : "未激活 · 点击激活（仅旧版 Android 兼容）",
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              MainActivity.this.requestAdmin();
            }
          });
      if (zMustUseA11y) {
        return;
      }
      addActionRow(
          this.tileGrid,
          "⚙",
          "处置流程编排",
          Actions.preview(this),
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              MainActivity.this.startActivity(
                  new Intent(MainActivity.this, (Class<?>) PipelineActivity.class));
            }
          });
    }
  }

  public void renderSuspicious(List<LockKillerService.Entry> list) {
    LinearLayout linearLayout = this.suspList;
    if (linearLayout == null) {
      return;
    }
    linearLayout.removeAllViews();
    if (list != null && !list.isEmpty()) {
      addGrid(this.suspList, list, true);
      return;
    }
    TextView textView = new TextView(this);
    textView.setText("（未发现高权限应用）");
    textView.setTextSize(11.0f);
    textView.setTextColor(-7829368);
    this.suspList.addView(textView);
  }

  public void renderVirus(final List<VirusDb.Hit> list) {
    if (this.virusList == null || isFinishing() || isDestroyed()) {
      return;
    }
    this.virusList.removeAllViews();
    TextView textView = new TextView(this);
    textView.setTextSize(11.0f);
    textView.setTextColor(Color.parseColor("#666666"));
    textView.setText("病毒库：" + VirusDb.version() + "\u3000命中 " + list.size() + " 个");
    textView.setPadding(dp(4), 0, 0, dp(4));
    this.virusList.addView(textView);
    if (list.isEmpty()) {
      TextView textView2 = new TextView(this);
      textView2.setText("✅ 未发现病毒库匹配的应用");
      textView2.setTextSize(12.0f);
      textView2.setTextColor(Color.parseColor("#2E7D32"));
      textView2.setPadding(dp(4), dp(2), 0, dp(4));
      this.virusList.addView(textView2);
    } else {
      ArrayList arrayList = new ArrayList();
      for (VirusDb.Hit hit : list) {
        LockKillerService.Entry entry = new LockKillerService.Entry();
        entry.pkg = hit.pkg;
        entry.label = hit.label;
        entry.score = 4 - hit.level;
        try {
          entry.icon = getPackageManager().getApplicationIcon(hit.pkg);
        } catch (Throwable unused) {
        }
        arrayList.add(entry);
      }
      addGrid(this.virusList, arrayList, true);
      TextView textView3 = new TextView(this);
      textView3.setText("点击图标可处置（禁用/卸载/加白名单）");
      textView3.setTextSize(10.0f);
      textView3.setTextColor(Color.parseColor("#C62828"));
      textView3.setPadding(dp(4), dp(2), 0, dp(4));
      this.virusList.addView(textView3);
    }
    TextView textView4 = new TextView(this);
    textView4.setText("🔄 更新病毒库（本地文件 / 网址）");
    textView4.setTextSize(12.0f);
    textView4.setTextColor(Color.parseColor("#1565C0"));
    textView4.setPadding(dp(4), dp(6), 0, dp(6));
    textView4.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            MainActivity.this.showDbUpdateDialog();
          }
        });
    this.virusList.addView(textView4);
    if (list.isEmpty() || this.virusPrompted) {
      return;
    }
    this.virusPrompted = true;
    AlertDialog alertDialogCreate =
        new AlertDialog.Builder(this)
            .setTitle("🦠 检测到 " + list.size() + " 个病毒库匹配应用")
            .setMessage(buildHitSummary(list) + "\n\n是否立即处理？")
            .setPositiveButton(
                "立即处理",
                new DialogInterface.OnClickListener() {
                  @Override // android.content.DialogInterface.OnClickListener
                  public void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.showHitActions(list);
                  }
                })
            .setNeutralButton("稍后", (DialogInterface.OnClickListener) null)
            .create();
    if (isFinishing() || isDestroyed()) {
      return;
    }
    try {
      alertDialogCreate.show();
    } catch (Throwable th) {
      Log.w("LKKiller", "病毒提示弹窗失败: " + th);
    }
  }

  public void requestAdmin() {
    try {
      DevicePolicyManager devicePolicyManager =
          (DevicePolicyManager) getSystemService("device_policy");
      ComponentName componentName = new ComponentName(this, (Class<?>) AdminReceiver.class);
      if (devicePolicyManager == null || !devicePolicyManager.isAdminActive(componentName)) {
        Intent intent = new Intent("android.app.action.ADD_DEVICE_ADMIN");
        intent.putExtra("android.app.extra.DEVICE_ADMIN", componentName);
        intent.putExtra("android.app.extra.ADD_EXPLANATION", "仅用于旧版 Android 兼容；Android 10+ 不能阻止卸载「神游安全」。");
        startActivity(intent);
      } else {
        devicePolicyManager.removeActiveAdmin(componentName);
        Toast.makeText(this, "已取消设备管理器", 0).show();
      }
      this.ui.postDelayed(
          new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
              MainActivity.this.refreshTiles();
            }
          },
          1200L);
    } catch (Throwable th) {
      Toast.makeText(this, "设备管理器操作失败：" + th, 1).show();
    }
  }

  public void requestIgnoreBattery() {
    try {
      try {
        startActivity(
            new Intent(
                "android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                Uri.parse("package:" + getPackageName())));
      } catch (Throwable unused) {
        startActivity(new Intent("android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"));
      }
    } catch (Throwable unused2) {
      openAppInfo();
    }
  }

  private void requestNotifPerm() {
    try {
      if (Build.VERSION.SDK_INT < 33
          || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == 0) {
        return;
      }
      requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 100);
    } catch (Throwable unused) {
    }
  }

  public void requestRoot() {
    Toast.makeText(this, "正在请求 Root，请点「允许」", 1).show();
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                RootShell.reset();
                final boolean zIsAvailable = RootShell.isAvailableCached();
                MainActivity.this.ui.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        Toast.makeText(
                                MainActivity.this,
                                zIsAvailable ? "Root 已授权" : "未获得 Root（用 Shizuku 也可以）",
                                1)
                            .show();
                        MainActivity.this.refreshAll();
                      }
                    });
              }
            });
  }

  public void requestShizuku() {
    if (!ShizukuHelper.isRunning()) {
      Toast.makeText(this, "Shizuku 未运行：请打开 Shizuku App 启动服务", 1).show();
    } else if (ShizukuHelper.hasPermission()) {
      Toast.makeText(this, "Shizuku 已授权", 0).show();
    } else {
      ShizukuHelper.requestPermission();
      Toast.makeText(this, "请在 Shizuku 弹窗点「允许」", 1).show();
    }
  }

  public void runBatch(final List<LockKillerService.Entry> list, final int i) {
    if (Cap.mustUseA11y(this)) {
      if (i == 2) {
        for (LockKillerService.Entry entry : list) Whitelist.addUser(this, entry.pkg);
        Toast.makeText(this, "已加入白名单 " + list.size() + " 个应用", 0).show();
        refreshAll();
      } else if (i == 3) {
        runBatchUninstallSequential(list, 0);
      } else {
        runBatchA11y(list);
      }
      return;
    }
    if (i == 3) {
      int n = 0;
      for (LockKillerService.Entry entry : list) {
        if (entry.system || CriticalApps.isCritical(this, entry.pkg)) continue;
        UninstallFlow.run(this, entry.pkg, entry.label);
        n++;
      }
      Toast.makeText(this, "已开始卸载 " + n + " 个应用", 0).show();
      return;
    }
    if (i == 2) {
      for (LockKillerService.Entry entry : list) Whitelist.addUser(this, entry.pkg);
      Toast.makeText(this, "已加入白名单 " + list.size() + " 个应用", 0).show();
      refreshAll();
      return;
    }
    if (i != 2) {
      if (!Shell.available()) {
        Toast.makeText(this, "需要 Shizuku 或 Root 权限", 1).show();
        return;
      }
      Toast.makeText(this, "开始处理 " + list.size() + " 个应用…", 0).show();
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  String strRun;
                  StringBuilder sb = new StringBuilder();
                  if (i == 0) {
                    // 先批量强杀所有选中目标（一次 root/shell 往返，cmd.orig 直连），再执行各自流程里的撤权/冻结等步骤
                    java.util.List<String> sel = new java.util.ArrayList<>();
                    for (LockKillerService.Entry entry : list) {
                      if (entry == null || entry.system || CriticalApps.isCritical(MainActivity.this, entry.pkg)) continue;
                      sel.add(entry.pkg);
                    }
                    try { StrongKill.stopAll(MainActivity.this, sel, 2); } catch (Throwable ignored) {}
                  }
                  for (LockKillerService.Entry entry : list) {
                    if ((i == 1 || i == 3)
                        && (entry.system || CriticalApps.isCritical(MainActivity.this, entry.pkg))) {
                      continue;
                    }
                    int i2 = i;
                    if (i2 == 0) {
                      strRun = Actions.runPipeline(MainActivity.this, entry.pkg);
                    } else if (i2 == 1) {
                      strRun = Shell.run("pm disable-user " + Platform.userArg() + " " + entry.pkg);
                      SelfGuard.markFrozen(MainActivity.this, entry.pkg);
                    } else {
                      strRun = Shell.run("pm uninstall " + Platform.userArg() + " " + entry.pkg);
                    }
                    sb.append("【");
                    sb.append(entry.label);
                    sb.append("】");
                    sb.append(strRun.trim().isEmpty() ? "完成" : strRun.trim());
                    sb.append('\n');
                    try {
                      Thread.sleep(120L);
                    } catch (Throwable ignored) {
                    }
                  }
                  final String string = sb.toString();
                  MainActivity.this.ui.post(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          new AlertDialog.Builder(MainActivity.this)
                              .setTitle("批量处理结果（" + list.size() + " 个）")
                              .setMessage(string.trim().isEmpty() ? "已全部处理" : string)
                              .setPositiveButton("知道了", (DialogInterface.OnClickListener) null)
                              .show();
                          MainActivity.this.refreshAll();
                        }
                      });
                }
              });
      return;
    }
    SharedPreferences sharedPreferences = getSharedPreferences("lk_prefs", 0);
    HashSet hashSet = new HashSet(sharedPreferences.getStringSet("whitelist", new HashSet()));
    Iterator<LockKillerService.Entry> it = list.iterator();
    while (it.hasNext()) {
      hashSet.add(it.next().pkg);
    }
    sharedPreferences.edit().putStringSet("whitelist", hashSet).apply();
    Toast.makeText(this, "已加入白名单 " + list.size() + " 个", 1).show();
    refreshAll();
  }

  /** v11.3：神陨模式卸载框是单槽，必须串行 */
  private void runBatchUninstallSequential(
      final java.util.List<LockKillerService.Entry> list, final int idx) {
    if (idx >= list.size()) return;
    LockKillerService.Entry entry = list.get(idx);
    if (!entry.system && !CriticalApps.isCritical(this, entry.pkg)) {
      UninstallFlow.run(this, entry.pkg, entry.label);
    }
    ui.postDelayed(
        new Runnable() {
          public void run() {
            runBatchUninstallSequential(list, idx + 1);
          }
        },
        7000L);
  }

  private void runBatchA11yUninstall(List<LockKillerService.Entry> list) {
    int n = 0;
    for (LockKillerService.Entry entry : list) {
      A11yUninstaller.request(this, entry.pkg);
      LockKillerService.addLog("神陨模式：打开系统卸载框 " + entry.pkg);
      n++;
    }
    Toast.makeText(this, "已打开 " + n + " 个系统卸载框，请让无障碍代点", 1).show();
    refreshAll();
  }

  private void runBatchA11y(List<LockKillerService.Entry> list) {
    LockKillerService lockKillerService = LockKillerService.instance;
    int i = 0;
    for (LockKillerService.Entry entry : list) {
      if (i < 5) {
        // v11.3：批量只做踢出+隔离，避免互相顶掉遮蔽层
        try {
          if (lockKillerService != null) lockKillerService.shellKill(entry.pkg);
        } catch (Throwable ignored) {
        }
        Shield.strike(this, lockKillerService, entry.pkg);
      }
      i++;
    }
    Toast.makeText(this, "已压制 " + i + " 个应用（A11Y模式不做真隔离）", 1).show();
    refreshAll();
  }

  public void runPipelineAsync(String str, String str2) {
    if (Cap.mustUseA11y(this)) {
      Shield.strike(this, LockKillerService.instance, str);
      Toast.makeText(this, "已压制 " + str2 + "（A11Y模式不做真隔离）", 1).show();
      refreshAll();
      return;
    }
    if (!Shell.availableFast()) {
      Toast.makeText(this, "需要 Shizuku 或 Root 权限", 1).show();
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("🚀 强杀：" + str2)
        .setMessage("执行顺序：\n\n" + Actions.preview(this) + "\n\n目标：" + str + "\n\n确认执行？")
        .setPositiveButton("开始执行", new OnRefreshClick(str))
        .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
        .show();
  }

  private void scanFrozen() {
    LinearLayout linearLayout = this.frozenList;
    if (linearLayout == null) {
      return;
    }
    linearLayout.removeAllViews();
    TextView textView2 = new TextView(this);
    textView2.setTextSize(11.0f);
    textView2.setTextColor(Color.parseColor("#666666"));
    textView2.setText("查询中…");
    textView2.setPadding(dp(4), 0, 0, dp(4));
    this.frozenList.addView(textView2);
    Bg.runOrNewThread("scan-frozen", new ScanFrozenTask());
  }

  public void scanVirus() {
    LinearLayout linearLayout = this.virusList;
    if (linearLayout == null) {
      return;
    }
    linearLayout.removeAllViews();
    TextView textView = new TextView(this);
    textView.setTextSize(11.0f);
    textView.setTextColor(-7829368);
    textView.setText("⏳ 扫描中…");
    textView.setPadding(dp(4), 0, 0, dp(4));
    this.virusList.addView(textView);
    BG.execute(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            final List<VirusDb.Hit> listScan = VirusDb.scan(MainActivity.this);
            MainActivity.this.runOnUiThread(
                new Runnable() {
                  @Override // java.lang.Runnable
                  public void run() {
                    MainActivity.this.renderVirus(listScan);
                  }
                });
          }
        });
  }

  public String shakeText(int i) {
    int iMax = Math.max(1, Math.min(10, i));
    return "摇晃力度："
        + iMax
        + " / 10\u3000"
        + LockKillerService.levelDesc(iMax)
        + "\n数字越大越不容易误触发；连续摇动 3 下才会响应";
  }

  /** 轻量连点器：只设置间隔和次数，悬浮标靶交给 ClickerOverlay。 */
  private void showClickerDialog() {
    final SharedPreferences sp = getSharedPreferences(PREFS, 0);
    int savedMs = Math.max(1, Math.min(2000, sp.getInt("clicker_ms", 100)));
    int savedCount = Math.max(0, sp.getInt("clicker_count", 0));

    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(4), dp(20), dp(4));

    TextView tip = new TextView(this);
    tip.setText("单点连点：可自定义间隔（最低 1ms，实际速度受系统手势调度限制）和次数；启动后拖动蓝色标靶到目标位置，再点控制条 ▶。\n多点位/顺序/重复：点下方「自定义多点位序列」。");
    tip.setTextSize(12);
    tip.setTextColor(Color.parseColor("#64748B"));
    tip.setLineSpacing(dp(2), 1.05f);
    box.addView(tip);

    final TextView msLabel = new TextView(this);
    msLabel.setText("点击间隔：" + savedMs + " ms");
    msLabel.setTextSize(14);
    msLabel.setTypeface(null, 1);
    msLabel.setTextColor(Color.parseColor("#0F172A"));
    msLabel.setPadding(0, dp(16), 0, dp(4));
    box.addView(msLabel);

    final SeekBar seek = new SeekBar(this);
    seek.setMax(1999);
    seek.setProgress(Math.max(0, Math.min(1999, savedMs - 1)));
    box.addView(seek);

    final TextView countLabel = new TextView(this);
    countLabel.setText("点击次数（0 = 无限）");
    countLabel.setTextSize(12);
    countLabel.setTextColor(Color.parseColor("#64748B"));
    countLabel.setPadding(0, dp(8), 0, dp(2));
    box.addView(countLabel);

    final EditText countEdit = new EditText(this);
    countEdit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    countEdit.setText(String.valueOf(savedCount));
    countEdit.setTextSize(15);
    countEdit.setSelectAllOnFocus(true);
    box.addView(countEdit);

    final int[] currentMs = {savedMs};
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            currentMs[0] = 1 + progress;
            msLabel.setText("点击间隔：" + currentMs[0] + " ms");
          }

          public void onStartTrackingTouch(SeekBar bar) {}

          public void onStopTrackingTouch(SeekBar bar) {}
        });

    Button customSeq = new Button(this);
    customSeq.setText("⚙  自定义多点位序列（位置 / 顺序 / 间隔 / 重复）");
    customSeq.setAllCaps(false);
    customSeq.setTextSize(13);
    customSeq.setTypeface(null, 1);
    customSeq.setTextColor(Color.parseColor("#1D4ED8"));
    GradientDrawable csBg = new GradientDrawable();
    csBg.setColor(Color.parseColor("#EFF6FF"));
    csBg.setCornerRadius(dp(14));
    csBg.setStroke(dp(1), Color.parseColor("#BFDBFE"));
    customSeq.setBackground(csBg);
    customSeq.setStateListAnimator(null);
    customSeq.setElevation(0f);
    customSeq.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        try { ClickSchemeManager.show(MainActivity.this); } catch (Throwable t) { Toast.makeText(MainActivity.this, "打开自定义序列失败: " + t, Toast.LENGTH_SHORT).show(); }
      }
    });
    LinearLayout.LayoutParams cslp = new LinearLayout.LayoutParams(-1, dp(46));
    cslp.topMargin = dp(12);
    box.addView(customSeq, cslp);

    TextView note = new TextView(this);
    note.setText("标靶运行时会变成不可触摸，点击会穿透到下方应用；点控制条的 ■ 或 ✕ 可随时停止。");
    note.setTextSize(11);
    note.setTextColor(Color.parseColor("#94A3B8"));
    note.setLineSpacing(dp(2), 1.05f);
    note.setPadding(0, dp(12), 0, 0);
    box.addView(note);

    AlertDialog.Builder b =
        new AlertDialog.Builder(this)
            .setTitle("👆 连点器")
            .setView(box)
            .setNegativeButton("关闭", null)
            .setNeutralButton("停止", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int which) {
                ClickerOverlay.stop();
              }
            })
            .setPositiveButton("启动", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface d, int which) {
                int count = 0;
                try {
                  count = Math.max(0, Integer.parseInt(countEdit.getText().toString().trim()));
                } catch (Throwable ignored) {
                }
                sp.edit()
                    .putInt("clicker_ms", currentMs[0])
                    .putInt("clicker_count", count)
                    .apply();
                ClickerOverlay.start(MainActivity.this, currentMs[0], count);
              }
            });
    b.show();
  }

  public void showActionDialog(final LockKillerService.Entry entry) {
    final String[] acts = {"强杀", "冻结", "卸载"};
    new AlertDialog.Builder(this)
        .setTitle(entry.label + "\n" + entry.pkg)
        .setItems(
            acts,
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                if (i == 0) {
                  runPipelineAsync(entry.pkg, entry.label);
                  return;
                }
                if (i == 1) {
                  SelfGuard.freeze(MainActivity.this, entry.pkg);
                  return;
                }
                if (i == 2) {
                  UninstallFlow.run(MainActivity.this, entry.pkg, entry.label);
                  return;
                }
                if (!Shell.available()) {
                  Shield.requestUninstall(MainActivity.this, entry.pkg);
                  return;
                }
                AppHistory.record(MainActivity.this, entry.pkg, entry.label, "卸载");
                confirmExec("普通卸载 " + entry.pkg + " ?", "pm uninstall " + Platform.userArg() + " " + entry.pkg);
              }
            })
        .show();
  }

  public void showAppMenu(final String str, String str2) {
    final boolean zContains =
        new HashSet(getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()))
            .contains(str);
    String[] strArr = new String[2];
    strArr[0] = zContains ? "移出白名单" : "加入白名单";
    strArr[1] = "应用详情";
    new AlertDialog.Builder(this)
        .setTitle(str2 + "\n" + str)
        .setItems(
            strArr,
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                if (i != 0) {
                  MainActivity.this.startActivity(
                      new Intent(
                          "android.settings.APPLICATION_DETAILS_SETTINGS",
                          Uri.parse("package:" + str)));
                  return;
                }
                SharedPreferences sharedPreferences =
                    MainActivity.this.getSharedPreferences("lk_prefs", 0);
                HashSet hashSet =
                    new HashSet(sharedPreferences.getStringSet("whitelist", new HashSet()));
                if (zContains) {
                  hashSet.remove(str);
                } else {
                  hashSet.add(str);
                }
                sharedPreferences.edit().putStringSet("whitelist", hashSet).apply();
                MainActivity.this.refreshAll();
              }
            })
        .show();
  }

  public void showBatchDialog(final List<LockKillerService.Entry> list, String str) {
    if (list == null || list.isEmpty()) {
      Toast.makeText(this, "列表为空", 0).show();
      return;
    }
    String[] strArr = new String[list.size()];
    final boolean[] zArr = new boolean[list.size()];
    for (int i = 0; i < list.size(); i++) {
      LockKillerService.Entry entry = list.get(i);
      strArr[i] = entry.label + "  " + entry.pkg;
    }
    new AlertDialog.Builder(this)
        .setTitle(str + "（共 " + list.size() + " 个，可多选）")
        .setMultiChoiceItems(
            strArr,
            zArr,
            new DialogInterface.OnMultiChoiceClickListener() {
              @Override // android.content.DialogInterface.OnMultiChoiceClickListener
              public void onClick(DialogInterface dialogInterface, int i2, boolean z) {
                zArr[i2] = z;
              }
            })
        .setPositiveButton(
            "下一步",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i2) {
                ArrayList arrayList = new ArrayList();
                for (int i3 = 0; i3 < list.size(); i3++) {
                  if (zArr[i3]) {
                    arrayList.add((LockKillerService.Entry) list.get(i3));
                  }
                }
                if (arrayList.isEmpty()) {
                  Toast.makeText(MainActivity.this, "没有选择任何应用", 0).show();
                } else {
                  MainActivity.this.chooseBatchAction(arrayList);
                }
              }
            })
        .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
        .show();
  }

  public void showDbUpdateDialog() {
    new AlertDialog.Builder(this)
        .setTitle("🔄 更新病毒库")
        .setItems(
            new String[] {
              "从本地文件导入（Download/DSHA/virusdb.json）",
              "从网址更新",
              "同步公开库（MalwareBazaar，需 Auth-Key）",
              "查看当前库信息"
            },
            new OnVirusDbSourceClick())
        .show();
  }

  public void showHitActions(final List<VirusDb.Hit> list) {
    String[] strArr = new String[list.size()];
    for (int i = 0; i < list.size(); i++) {
      VirusDb.Hit hit = list.get(i);
      strArr[i] = hit.label + "  [" + hit.levelText() + "]\n" + hit.pkg;
    }
    new AlertDialog.Builder(this)
        .setTitle("选择要处置的病毒")
        .setItems(
            strArr,
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i2) {
                MainActivity.this.askDelete((VirusDb.Hit) list.get(i2));
              }
            })
        .show();
  }

  private void showPurgeDialog() {
    final SharedPreferences sharedPreferences = getSharedPreferences("lk_prefs", 0);
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(18), dp(8), dp(18), dp(8));
    final TextView textView = new TextView(this);
    textView.setTextSize(13.0f);
    textView.setTextColor(-16777216);
    linearLayout.addView(textView);
    final SeekBar seekBar = new SeekBar(this);
    seekBar.setMax(29);
    seekBar.setProgress(Math.max(0, Math.min(29, (SelfGuard.contInterval(this) - 10) / 10)));
    textView.setText("清场间隔：" + ((seekBar.getProgress() * 10) + 10) + " 秒");
    seekBar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onProgressChanged(SeekBar seekBar2, int i, boolean z) {
            textView.setText("清场间隔：" + ((i * 10) + 10) + " 秒");
          }

          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onStartTrackingTouch(SeekBar seekBar2) {}

          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onStopTrackingTouch(SeekBar seekBar2) {}
        });
    linearLayout.addView(seekBar);
    final CheckBox checkBox = new CheckBox(this);
    checkBox.setText("同时冻结（pm disable-user：更彻底，应用会被禁用）");
    checkBox.setTextColor(-16777216);
    checkBox.setTextSize(12.0f);
    checkBox.setChecked(SelfGuard.contFreeze(this));
    linearLayout.addView(checkBox);
    TextView textView2 = new TextView(this);
    textView2.setText("⚠️ 会强杀/冻结所有未加入白名单的第三方应用，请先把要用的 App 加白。");
    textView2.setTextSize(10.0f);
    textView2.setTextColor(Color.parseColor("#C62828"));
    textView2.setPadding(0, dp(6), 0, 0);
    linearLayout.addView(textView2);
    new AlertDialog.Builder(this)
        .setTitle("♻ 循环清场参数")
        .setView(linearLayout)
        .setPositiveButton(
            "保存",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                sharedPreferences
                    .edit()
                    .putInt("continuous_interval", (seekBar.getProgress() * 10) + 10)
                    .putBoolean("continuous_freeze", checkBox.isChecked())
                    .apply();
                MainActivity.this.refreshTiles();
                Toast.makeText(MainActivity.this, "已保存", 0).show();
              }
            })
        .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
        .show();
  }

  public void showTriggerDialog() {
    final SharedPreferences sharedPreferences = getSharedPreferences("lk_prefs", 0);
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(18), dp(8), dp(18), dp(8));
    final TextView textView = new TextView(this);
    textView.setTextSize(13.0f);
    textView.setTextColor(-16777216);
    linearLayout.addView(textView);
    final SeekBar seekBar = new SeekBar(this);
    seekBar.setMax(13);
    seekBar.setProgress(Math.max(0, Math.min(13, sharedPreferences.getInt("press_count", 3) - 2)));
    textView.setText("按键连按次数：" + (seekBar.getProgress() + 2) + " 次");
    seekBar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onProgressChanged(SeekBar seekBar2, int i, boolean z) {
            textView.setText("按键连按次数：" + (i + 2) + " 次");
          }

          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onStartTrackingTouch(SeekBar seekBar2) {}

          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onStopTrackingTouch(SeekBar seekBar2) {}
        });
    linearLayout.addView(seekBar);
    final TextView textView2 = new TextView(this);
    textView2.setTextSize(13.0f);
    textView2.setTextColor(-16777216);
    linearLayout.addView(textView2);
    final SeekBar seekBar2 = new SeekBar(this);
    seekBar2.setMax(9);
    seekBar2.setProgress(Math.max(0, Math.min(9, sharedPreferences.getInt("shake_level", LockKillerService.SHAKE_LEVEL_DEFAULT) - 1)));
    textView2.setText(shakeText(seekBar2.getProgress() + 1));
    seekBar2.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onProgressChanged(SeekBar seekBar3, int i, boolean z) {
            textView2.setText(MainActivity.this.shakeText(i + 1));
          }

          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onStartTrackingTouch(SeekBar seekBar3) {}

          @Override // android.widget.SeekBar.OnSeekBarChangeListener
          public void onStopTrackingTouch(SeekBar seekBar3) {}
        });
    linearLayout.addView(seekBar2);
    new AlertDialog.Builder(this)
        .setTitle("⚙ 触发参数")
        .setView(linearLayout)
        .setPositiveButton(
            "保存",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i) {
                sharedPreferences
                    .edit()
                    .putInt("press_count", seekBar.getProgress() + 2)
                    .putInt("shake_level", seekBar2.getProgress() + 1)
                    .apply();
                MainActivity.this.refreshTiles();
                Toast.makeText(MainActivity.this, "已保存", 0).show();
              }
            })
        .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
        .show();
  }

  public void startGuard() {
    try {
      Intent intent = new Intent(this, (Class<?>) GuardService.class);
      if (Build.VERSION.SDK_INT >= 26) {
        startForegroundService(intent);
      } else {
        startService(intent);
      }
    } catch (Throwable th) {
      Log.w("LKKiller", "startGuard failed: " + th);
    }
  }

  private String tilesSignature() {
    StringBuilder sb = new StringBuilder();
    boolean z = false;
    try {
      // v11.2：只取真正影响 UI 的 key，避免 heartbeat/av_* 等噪声导致每次全量重建
      String[] uiKeys = {
        "protect",
        "auto_heal",
        "master",
        "self_guard",
        "shake_trigger",
        "vol_trigger",
        "response_mode",
        "defense_mode",
        "channel_mode",
        "nettune_applied",
        "perftune_applied",
        "aot_compiled",
        "game_profile",
        "adblock_vpn_on",
        "av_enabled",
        "av_sms_monitor",
        "frozen_by_us",
        "press_count",
        "shake_level",
        "ball",
        "volume_guard",
        "shell_gate"
      };
      java.util.Map<String, ?> all = getSharedPreferences("lk_prefs", 0).getAll();
      for (String k : uiKeys) {
        sb.append(k).append('=').append(all.get(k)).append(';');
      }
    } catch (Throwable unused) {
    }
    sb.append('|');
    sb.append(Cap.hasShell());
    sb.append(Cap.hasShizuku());
    sb.append(Cap.hasRoot());
    sb.append('|');
    sb.append(Cap.hasWifiAdb());
    sb.append(Adb.port());
    sb.append('|');
    sb.append(sentinelV3Running);
    sb.append('|');
    sb.append(LockKillerService.isPanelOpen());
    try {
      sb.append('|');
      sb.append(PermGuard.missing(this).size());
    } catch (Throwable unused2) {
    }
    try {
      sb.append('|');
      sb.append(ShizukuHelper.hasPermission());
      sb.append('|');
      sb.append(ShizukuHelper.isRunning());
    } catch (Throwable unused3) {
    }
    try {
      sb.append('|');
      sb.append(KeepAlive.isOursEnabled(this));
      LockKillerService lockKillerService = LockKillerService.instance;
      sb.append('|');
      if ((lockKillerService != null && lockKillerService.isBallShown()) || BallOverlay.isShown()) {
        z = true;
      }
      sb.append(z);
    } catch (Throwable unused4) {
    }
    return sb.toString();
  }

  public void toggleBall() {
    LockKillerService lockKillerService = LockKillerService.instance;
    SharedPreferences sharedPreferences = getSharedPreferences("lk_prefs", 0);
    if (sharedPreferences.getBoolean("ball", true)) {
      sharedPreferences.edit().putBoolean("ball", false).apply();
      if (lockKillerService != null) {
        lockKillerService.hideFloatingBall();
      }
      BallOverlay.hide();
    } else {
      sharedPreferences.edit().putBoolean("ball", true).apply();
      if (!Settings.canDrawOverlays(this)) {
        startActivity(
            new Intent(
                "android.settings.action.MANAGE_OVERLAY_PERMISSION",
                Uri.parse("package:" + getPackageName())));
        Toast.makeText(this, "请先授予悬浮窗权限", 1).show();
      } else {
        BallOverlay.show(this);
        if (lockKillerService != null) {
          lockKillerService.showFloatingBall();
        }
        if (!BallOverlay.isShown()
            && (lockKillerService == null || !lockKillerService.isBallShown())) {
          Toast.makeText(this, "悬浮球正在重试，请确认悬浮窗权限", 0).show();
        }
      }
    }
    this.ui.postDelayed(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            MainActivity.this.refreshTiles();
          }
        },
        300L);
  }

  private int versionCode() {
    if (this.cachedVerCode < 0) {
      try {
        try {
          this.cachedVerCode =
              (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
        } catch (Throwable unused) {
          this.cachedVerCode = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        }
      } catch (Throwable unused2) {
        this.cachedVerCode = 0;
      }
    }
    return this.cachedVerCode;
  }

  private String versionName() {
    if (this.cachedVerName == null) {
      try {
        this.cachedVerName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
      } catch (Throwable unused) {
        this.cachedVerName = "?";
      }
    }
    return this.cachedVerName;
  }

  private boolean landingShown = false;
  private boolean mobileToolboxShown = false;
  private boolean securityArea = false;
  // v11.3：处置面板改为应用内界面
  private boolean panelMode = false;
  private final android.os.Handler panelHandler =
      new android.os.Handler(android.os.Looper.getMainLooper());
  private final Runnable panelTick =
      new Runnable() {
        @Override
        public void run() {
          Bg.run("lk-panel-tick", 
                  new Runnable() {
                    public void run() {
                      try {
                        SelfGuard.panelStrike(MainActivity.this);
                      } catch (Throwable ignored) {
                      }
                      try {
                        SelfGuard.enforceFrozen(MainActivity.this);
                      } catch (Throwable ignored) {
                      }
                    }
                  });
          panelHandler.postDelayed(this, 4000L);
        }
      };

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    final long uiStartAt = System.currentTimeMillis();
    final long phaseRestore = System.currentTimeMillis() - uiStartAt;
    try {
      DefenseMode.ensurePrefs(this);
      Whitelist.migrate(this);
    } catch (Throwable ignored) {
    }
    View viewBuildUi;
    Crash.init(this);
    Crash.mark("MainActivity.onCreate 进入");
    Cap.init(this);
    try {
      final android.content.Context envCtx = getApplicationContext();
      Bg.run("platform-env", new Runnable() { public void run() { Platform.exportEnv(envCtx); } });
    } catch (Throwable ignored) {
    }
    try { DonateQr.preload(); } catch (Throwable ignored) {}
    Bg.run("lk-ui-counter-init", 
            new Runnable() {
              public void run() {
                try {
                  com.maojieshenyou.app.defense.CounterBootstrap.init(MainActivity.this);
                } catch (Throwable ignored) {}
              }
            });
    super.onCreate(bundle);
    try {
      CrashHandler.install(this);
    } catch (Throwable ignored) {
    }
    try {
      AutoGrant.apply(this);
    } catch (Throwable ignored) {
    }
    try {
      Bg.run("lk-ui-deploy", 
              new Runnable() {
                public void run() {
                  try {
                    boolean sigOk = SignatureCheck.verify(MainActivity.this);
                    getSharedPreferences("lk_prefs", 0)
                        .edit()
                        .putBoolean("sig_ok", sigOk)
                        .apply();
                    if (!sigOk)
                      LockKillerService.addLog("⚠ 签名校验失败：安装包可能被替换/重打包");
                    Decoy.init(MainActivity.this);
                    Bootstrap.install(MainActivity.this);
                  } catch (Throwable ignored) {}
                }
              });
      Bg.run("lk-release-daily", 
              new Runnable() {
                public void run() {
                  try {
                    Quarantine.releaseDailyApps(MainActivity.this);
                  } catch (Throwable ignored) {
                  }
                }
              });
    } catch (Throwable ignored) {
    }
    Bg.run("lk-integrity", 
            new Runnable() {
              public void run() {
                try {
                  LogChain.verify(MainActivity.this);
                } catch (Throwable ignored) {
                }
                try {
                  Integrity.check(MainActivity.this);
                } catch (Throwable ignored) {
                }
              }
            });
    Bg.run("priv-scan", new Runnable() { public void run() {
      try { com.maojieshenyou.app.PrivilegeMonitor.scanNow(MainActivity.this); } catch (Throwable ignored) {}
    }});
    Crash.mark("super.onCreate 完成");
    // 预热应用列表缓存：面板/应用状态首次打开不再等全量枚举
    Bg.run("warm-apps", new Runnable() { public void run() {
      try { LockKillerService.collectAll(MainActivity.this); } catch (Throwable ignored) {}
    }});
    if (getIntent() != null && getIntent().getBooleanExtra("panel", false)) {
      panelMode = true;
      landingShown = false;
      securityArea = true;
      try {
        setContentView(buildPanelPage());
      } catch (Throwable th) {
        setContentView(new TextView(this));
      }
      return;
    }
    if (!getIntent().getBooleanExtra("area", false)) {
      landingShown = true;
      View landing = buildLanding();
      try {
        UiFx.attachAll(landing);
      } catch (Throwable ignored) {
      }
      setContentView(landing);
      try {
        LockKillerService.addLog("启动耗时(首页)：" + (System.currentTimeMillis() - uiStartAt) + "ms");
      } catch (Throwable ignored) {}
      return;
    }
    landingShown = false;
    securityArea = true;
    final long phasePre = System.currentTimeMillis();
    Whitelist.seedIfNeeded(this);
    KeepAlive.scheduleJob(this);
    Shell.init(this);
    final long phaseInit = System.currentTimeMillis() - phasePre;
    try {
      openModuleRequested =
          getIntent() != null && getIntent().getBooleanExtra("open_module", false);
    } catch (Throwable ignored) {
    }
    Crash.mark("开始 buildUi");
    try {
      viewBuildUi = buildUi();
      Crash.mark("buildUi 完成");
    } catch (Throwable th) {
      Crash.mark("buildUi 崩溃：" + th);
      LinearLayout linearLayout = new LinearLayout(this);
      linearLayout.setOrientation(1);
      linearLayout.setPadding(dp(16), dp(40), dp(16), dp(16));
      TextView textView = new TextView(this);
      textView.setText("界面构建失败，请把这段发给开发者：\n\n" + Log.getStackTraceString(th));
      textView.setTextSize(12.0f);
      textView.setTextIsSelectable(true);
      linearLayout.addView(textView);
      viewBuildUi = linearLayout;
    }
    try {
      UiFx.attachAll(viewBuildUi);
    } catch (Throwable ignored) {
    }
    setContentView(viewBuildUi);
    hideRecentTask();
    Crash.mark("setContentView 完成");
    try {
      LockKillerService.addLog(
          "启动耗时：" + (System.currentTimeMillis() - uiStartAt)
              + "ms（restore=" + phaseRestore + ", init=" + phaseInit + "）");
    } catch (Throwable ignored) {}
    try {
      if (getIntent() != null && !getIntent().getBooleanExtra("open_module", false)
          && getIntent().getIntExtra("tab", 0) == 1) {
        if (this.tabSet != null) this.tabSet.performClick();
      }
    } catch (Throwable ignored) {}
    try {
      // 调试/外部触发：am start ... --es uninstall_pkg <包名> → 无障碍代点卸载
      final String testPkg =
          getIntent() == null ? null : getIntent().getStringExtra("uninstall_pkg");
      if (testPkg != null && testPkg.length() > 0) {
        ui.postDelayed(
            new Runnable() {
              @Override
              public void run() {
                A11yUninstaller.request(MainActivity.this, testPkg);
              }
            },
            1500L);
      }
    } catch (Throwable ignored) {
    }
    Adb.init(this);
    Master.reconcile(this);
    ExecutorService executorService = BG;
    executorService.execute(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
              PermGuard.restoreIfNeeded(MainActivity.this);
            } catch (Throwable unused) {
            }
            try {
              ShizukuHelper.needsReauth();
            } catch (Throwable unused2) {
            }
          }
        });
    executorService.execute(
        new Runnable() {
          @Override // java.lang.Runnable
          public void run() {
            try {
              MainActivity.sentinelV3Running = DefenseUi.sentinelRunning(MainActivity.this);
            } catch (Throwable unused) {
            }
          }
        });
    try {
      Shizuku.addRequestPermissionResultListener(this.permListener);
      Shizuku.addBinderReceivedListenerSticky(this.binderListener);
    } catch (Throwable unused) {
    }
    requestNotifPerm();
    if (SelfGuard.isOn(this)) {
      startGuard();
    }
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                RootShell.isAvailableCached();
                MainActivity.this.ui.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        MainActivity.this.refreshAll();
                      }
                    });
              }
            });
  }

  @Override // android.app.Activity
  protected void onDestroy() {
    try {
      Shizuku.removeRequestPermissionResultListener(this.permListener);
    } catch (Throwable ignored) {
    }
    try {
      Shizuku.removeBinderReceivedListener(this.binderListener);
    } catch (Throwable ignored) {
    }
    try {
      this.ui.removeCallbacksAndMessages(null);
    } catch (Throwable ignored) {
    }
    super.onDestroy();
  }

  @Override
  public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
      try { UiBg.clear(); } catch (Throwable ignored) {}
      try { DonateQr.clear(); } catch (Throwable ignored) {}
    }
  }

  @Override // android.app.Activity
  protected void onResume() {
    // 模块安装结果持久化：如果 ModuleActivity 在安装期间被切走/重建，回到 App 也弹出结果页。
    try {
      if (ModuleActivity.peekPending(this) != null) {
        startActivity(new Intent(this, ModuleActivity.class));
        return;
      }
    } catch (Throwable ignored) {}
    super.onResume();
    // 自动更新：每次进入主页都检查并提示一次（不再 6 小时节流；有新版每次进页面都会提示）。
    try { UpdateCheck.check(MainActivity.this); } catch (Throwable ignored) {}
    try {
      if (selfUninstallLostFocus
          && getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall_pending", false)) {
        restoreAfterSelfUninstallCancel();
      }
    } catch (Throwable ignored) {}
    if (panelMode) {
      try {
        SelfGuard.tripleKill(this);
      } catch (Throwable ignored) {
      }
      panelHandler.removeCallbacks(panelTick);
      panelHandler.postDelayed(panelTick, 1500L);
    }
    hideRecentTask();
    Bg.run("priv-scan", new Runnable() { public void run() {
      try { com.maojieshenyou.app.PrivilegeMonitor.scanNow(MainActivity.this); } catch (Throwable ignored) {}
    }});
    if (!Cap.hasRoot()) {
      Cap.resetRootProbe();
    }
    if (landingShown) return;
    refreshAll();
  }

  @Override
  public void onBackPressed() {
    if (mobileToolboxShown) {
      mobileToolboxShown = false;
      setContentView(buildLanding());
      return;
    }
    if (securityArea && !landingShown) {
      Intent i = new Intent(this, MainActivity.class).putExtra("area", false);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
      startActivity(i);
      return;
    }
    super.onBackPressed();
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    recreate();
  }

  /** 立即把当前任务从最近任务列表排除；不依赖系统设置页的延迟生效。 */
  private void hideRecentTask() {
    try {
      android.app.ActivityManager am =
          (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
      if (am != null) {
        for (android.app.ActivityManager.AppTask task : am.getAppTasks()) {
          try { task.setExcludeFromRecents(true); } catch (Throwable ignored) {}
        }
      }
    } catch (Throwable ignored) {}
  }

  private void styleLandingCard(Button b) {
    b.setTextColor(Color.parseColor("#0F172A"));
    b.setGravity(android.view.Gravity.CENTER);
    b.setPadding(dp(16), dp(12), dp(16), dp(12));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#F7FFFFFF"));
    bg.setCornerRadius(dp(24));
    bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    b.setBackground(bg);
    b.setElevation(dp(1));
    b.setStateListAnimator(null);
  }

  private void showMobileToolbox() {
    mobileToolboxShown = true;
    setContentView(buildMobileToolbox());
  }

  private View buildMobileToolbox() {
    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(LinearLayout.VERTICAL);
    try { android.graphics.drawable.Drawable bg = UiBg.drawable(this); if (bg != null) outer.setBackground(bg); } catch (Throwable ignored) {}
    LinearLayout top = new LinearLayout(this);
    top.setGravity(android.view.Gravity.CENTER_VERTICAL);
    top.setPadding(dp(18), dp(20), dp(18), dp(8));
    Button back = new Button(this);
    back.setText("‹");
    back.setTextSize(26);
    back.setAllCaps(false);
    back.setTextColor(Color.parseColor("#334155"));
    GradientDrawable backBg = new GradientDrawable();
    backBg.setShape(GradientDrawable.OVAL);
    backBg.setColor(0xF7FFFFFF);
    backBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    back.setBackground(backBg);
    back.setStateListAnimator(null);
    back.setElevation(0f);
    back.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        mobileToolboxShown = false;
        setContentView(buildLanding());
      }
    });
    top.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
    LinearLayout tb = new LinearLayout(this);
    tb.setOrientation(LinearLayout.VERTICAL);
    tb.setPadding(dp(12), 0, 0, 0);
    TextView title = new TextView(this);
    title.setText("手机工具箱");
    title.setTextSize(24);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    tb.addView(title);
    TextView sub = new TextView(this);
    sub.setText("连点器 · Shell 工具箱");
    sub.setTextSize(12);
    sub.setTextColor(Color.parseColor("#7B8794"));
    sub.setPadding(0, dp(3), 0, 0);
    tb.addView(sub);
    top.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));
    outer.addView(top);

    Button clicker = new Button(this);
    clicker.setText("👆  连点器\n单点连点 · 多点位自定义 · 悬浮标靶");
    clicker.setTextSize(16);
    clicker.setAllCaps(false);
    styleLandingCard(clicker);
    clicker.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        pressFeedback(v);
        MainActivity.this.showClickerDialog();
      }
    });
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(100));
    clp.leftMargin = dp(20);
    clp.rightMargin = dp(20);
    clp.topMargin = dp(12);
    outer.addView(clicker, clp);

    Button shell = new Button(this);
    shell.setText("⌘  Shell 工具箱\n应用管理 · 权限隐私 · 游戏增压 · 自动化");
    shell.setTextSize(16);
    shell.setAllCaps(false);
    styleLandingCard(shell);
    shell.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        pressFeedback(v);
        startActivity(new Intent(MainActivity.this, WhitelistActivity.class)
            .putExtra(WhitelistActivity.EXTRA_MODE, "shell"));
      }
    });
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(100));
    slp.leftMargin = dp(20);
    slp.rightMargin = dp(20);
    slp.topMargin = dp(12);
    outer.addView(shell, slp);
    return outer;
  }

  private View buildLanding() {
    ScrollView sv = new ScrollView(this);
    sv.setFillViewport(true);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(20), dp(28), dp(20), dp(20));
    // 背景只由 outer 铺满，避免 root 高度不足时在内容底部出现一条背景接缝
    TextView title = new TextView(this);
    title.setText("神游安全");
    title.setTextSize(29);
    title.setTypeface(null, 1);
    title.setTextColor(Color.parseColor("#0F172A"));
    root.addView(title);
    TextView sub = new TextView(this);
    sub.setText("选择进入的模块");
    sub.setTextSize(12.5f);
    sub.setTextColor(Color.parseColor("#7B8794"));
    sub.setPadding(0, dp(5), 0, dp(22));
    root.addView(sub);

    Button sec = new Button(this);
    sec.setText("🛡  安全防护\n锁机拦截 · 应用状态 · 处置 · 防护设置");
    sec.setTextSize(16);
    sec.setAllCaps(false);
    styleLandingCard(sec);
    sec.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            pressFeedback(v);
            Intent i = new Intent(MainActivity.this, MainActivity.class).putExtra("area", true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
          }
        });
    LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(-1, dp(100));
    secLp.bottomMargin = dp(12);
    root.addView(sec, secLp);

    Button perf = new Button(this);
    perf.setText("⚡  性能优化\n网络加速 · 流畅度调优 · 游戏模式");
    perf.setTextSize(16);
    perf.setAllCaps(false);
    styleLandingCard(perf);
    perf.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            pressFeedback(v);
            startActivity(
                new Intent(MainActivity.this, WhitelistActivity.class)
                    .putExtra(WhitelistActivity.EXTRA_MODE, "performance"));
          }
        });
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(100));
    plp.bottomMargin = dp(12);
    root.addView(perf, plp);

    Button ad = new Button(this);
    ad.setText("🚫  广告拦截\n本地 DNS 拦截 · 随时可停");
    ad.setTextSize(16);
    ad.setAllCaps(false);
    styleLandingCard(ad);
    ad.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            pressFeedback(v);
            startActivity(
                new Intent(MainActivity.this, WhitelistActivity.class)
                    .putExtra(WhitelistActivity.EXTRA_MODE, "adblock"));
          }
        });
    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(92));
    alp.bottomMargin = dp(12);
    root.addView(ad, alp);

    Button mobileBox = new Button(this);
    mobileBox.setText("🧰  手机工具箱\n连点器 · Shell 工具箱");
    mobileBox.setTextSize(16);
    mobileBox.setAllCaps(false);
    styleLandingCard(mobileBox);
    mobileBox.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            pressFeedback(v);
            MainActivity.this.showMobileToolbox();
          }
        });
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, dp(92));
    mlp.bottomMargin = dp(24);
    root.addView(mobileBox, mlp);

    sv.addView(root);
    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(1);
    try { android.graphics.drawable.Drawable _bg2 = UiBg.drawable(this); if (_bg2 != null) outer.setBackground(_bg2); } catch (Throwable ignored) {}
    outer.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

    LinearLayout bar = new LinearLayout(this);
    bar.setGravity(17);
    bar.setPadding(dp(20), dp(10), dp(20), dp(16));
    LinearLayout pill = new LinearLayout(this);
    pill.setOrientation(0);
    GradientDrawable pillBg = new GradientDrawable();
    pillBg.setCornerRadius(dp(28));
    pillBg.setColor(0xCCFFFFFF);
    pillBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
    pill.setBackground(pillBg);
    pill.setPadding(dp(6), dp(6), dp(6), dp(6));

    TextView tabModule = new TextView(this);
    tabModule.setText("功能");
    tabModule.setTextSize(15);
    tabModule.setGravity(17);
    tabModule.setPadding(0, dp(12), 0, dp(12));
    GradientDrawable onBg = new GradientDrawable();
    onBg.setCornerRadius(dp(24));
    onBg.setColor(Color.parseColor("#1A73E8"));
    tabModule.setBackground(onBg);
    tabModule.setTextColor(Color.WHITE);

    TextView tabSet = new TextView(this);
    tabSet.setText("设置");
    tabSet.setTextSize(15);
    tabSet.setGravity(17);
    tabSet.setPadding(0, dp(12), 0, dp(12));
    tabSet.setTextColor(Color.parseColor("#334155"));

    pill.addView(tabModule, new LinearLayout.LayoutParams(0, -2, 1f));
    pill.addView(tabSet, new LinearLayout.LayoutParams(0, -2, 1f));
    bar.addView(pill, new LinearLayout.LayoutParams(-1, -2));
    outer.addView(bar);

    tabModule.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      pressFeedback(v);
      Toast.makeText(MainActivity.this, "当前就在功能页", 0).show();
    }});
    tabSet.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      pressFeedback(v);
      Intent it = new Intent(MainActivity.this, PermActivity.class);
      it.putExtra(WhitelistActivity.EXTRA_MODE, "settings");
      startActivity(it);
      overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }});
    return outer;
  }



  @Override
  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req == 0x5E1F) {
      if (getSharedPreferences("lk_prefs", 0).getBoolean("self_uninstall_pending", false)) {
        restoreAfterSelfUninstallCancel();
      }
      return;
    }
    if (req == 0x9B6 && res == RESULT_OK && data != null && data.getData() != null) {
      Bg.run("ui-bg-save", new Runnable() { public void run() {
        try {
          java.io.InputStream in = getContentResolver().openInputStream(data.getData());
          java.io.File out = new java.io.File(getFilesDir(), "ui_bg.jpg");
          java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
          byte[] buf = new byte[8192];
          int n;
          while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
          in.close();
          fo.close();
          UiBg.clear();
          runOnUiThread(new Runnable() { public void run() {
            Toast.makeText(MainActivity.this, "背景已更新", 0).show();
            recreate();
          }});
        } catch (Throwable t) {
          runOnUiThread(new Runnable() { public void run() {
            Toast.makeText(MainActivity.this, "设置失败: " + t, 0).show();
          }});
        }
      }});
    }
  }

  @Override // android.app.Activity
  protected void onPause() {
    panelHandler.removeCallbacks(panelTick);
    super.onPause();

  }
}
