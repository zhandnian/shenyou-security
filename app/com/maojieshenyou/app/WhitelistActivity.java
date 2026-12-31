package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/** 神游安全 · WhitelistActivity。 */
public class WhitelistActivity extends Activity {
  private final java.util.Map<String, String> labelCache = new java.util.HashMap<>();
  private final java.util.Map<String, android.graphics.drawable.Drawable> iconCache =
      new java.util.HashMap<>();
  private volatile int fillGen = 0;

  private boolean skipFirstResume = false;

  public static final String EXTRA_MODE = "mode";
  private static final String PREFS = "lk_prefs";
  private LinearLayout list;
  private String mode = "normal";
  private ShellToolboxPage shellPage;

  private View buildUi() {
    ScrollView scrollView = new ScrollView(this);
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(14), dp(14), dp(14), dp(20));
    TextView textView = new TextView(this);
    textView.setTextSize(20.0f);
    textView.setTextColor(-16777216);
    if ("add".equals(this.mode)) {
      textView.setText("➕ 添加应用到白名单");
    } else if ("special".equals(this.mode)) {
      textView.setText("⚠️ 特殊白名单");
    } else {
      textView.setText("📱 白名单管理");
    }
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setTextSize(11.0f);
    textView2.setPadding(0, dp(6), 0, dp(10));
    if ("add".equals(this.mode)) {
      textView2.setTextColor(Color.parseColor("#666666"));
      textView2.setText("点任意应用即可加入白名单；长按任意一行可多选批量加入。\n加入后不会被一键清场，也不出现在处置面板。");
    } else if ("special".equals(this.mode)) {
      textView2.setTextColor(Color.parseColor("#C62828"));
      textView2.setText("这些是病毒库里【已知的病毒】，但被加进了白名单：不会出现在病毒库检测，也不会被一键清场。除非你确信它无害，否则建议移出。");
    } else {
      textView2.setTextColor(Color.parseColor("#666666"));
      textView2.setText(
          "内置放行（Shizuku/KernelSU/Magisk/宿主等）不占自定义名额，下面会列出本机已安装的内置项。\n"
              + "自定义白名单才是你手动添加的应用；病毒类请到页面底部「特殊白名单」管理。");
    }
    linearLayout.addView(textView2);
    LinearLayout linearLayout2 = new LinearLayout(this);
    this.list = linearLayout2;
    linearLayout2.setOrientation(1);
    linearLayout.addView(this.list);
    LinearLayout linearLayout3 = new LinearLayout(this);
    linearLayout3.setOrientation(1);
    linearLayout3.setPadding(0, dp(16), 0, 0);
    if ("normal".equals(this.mode)) {
      Button button = new Button(this);
      button.setText("➕ 添加应用到白名单");
      button.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              WhitelistActivity.this.go("add");
            }
          });
      linearLayout3.addView(button);
      Button button2 = new Button(this);
      button2.setText("🔄 重置白名单（清空自定义，内置放行保留）");
      button2.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              new AlertDialog.Builder(WhitelistActivity.this)
                  .setTitle("重置白名单？")
                  .setMessage(
                      "会清空你手动添加的自定义白名单。\n\n"
                          + "内置放行（Shizuku、KernelSU、Magisk、SuperSU、APatch、宿主）不占名额，始终生效，不会被清掉。")
                  .setPositiveButton(
                      "重置",
                      new DialogInterface.OnClickListener() {
                        @Override // android.content.DialogInterface.OnClickListener
                        public void onClick(DialogInterface dialogInterface, int i) {
                          Whitelist.resetToEssentials(WhitelistActivity.this);
                          Toast.makeText(WhitelistActivity.this, "已重置：白名单只剩必装工具", 1).show();
                          WhitelistActivity.this.fill();
                        }
                      })
                  .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
                  .show();
            }
          });
      linearLayout3.addView(button2);
      Button button3 = new Button(this);
      button3.setText("⚠️ 特殊白名单（" + countSpecial() + " 个已加白的病毒）›");
      button3.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              WhitelistActivity.this.go("special");
            }
          });
      linearLayout3.addView(button3);
    } else if ("special".equals(this.mode)) {
      Button button4 = new Button(this);
      button4.setText("🧹 全部移出特殊白名单（恢复病毒库检测）");
      button4.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              Set<String> setWhitelist = WhitelistActivity.this.whitelist();
              final ArrayList arrayList = new ArrayList();
              for (String str : setWhitelist) {
                if (VirusDb.isKnownVirus(str)) {
                  arrayList.add(str);
                }
              }
              if (arrayList.isEmpty()) {
                Toast.makeText(WhitelistActivity.this, "特殊白名单已经是空的", 0).show();
                return;
              }
              new AlertDialog.Builder(WhitelistActivity.this)
                  .setTitle("确认移出 " + arrayList.size() + " 个？")
                  .setMessage("移出后会重新出现在病毒库检测和处置面板里。")
                  .setPositiveButton(
                      "全部移出",
                      new DialogInterface.OnClickListener() {
                        @Override // android.content.DialogInterface.OnClickListener
                        public void onClick(DialogInterface dialogInterface, int i) {
                          Set<String> setWhitelist2 = WhitelistActivity.this.whitelist();
                          setWhitelist2.removeAll(arrayList);
                          WhitelistActivity.this
                              .getSharedPreferences("lk_prefs", 0)
                              .edit()
                              .putStringSet("whitelist", setWhitelist2)
                              .apply();
                          Toast.makeText(
                                  WhitelistActivity.this,
                                  "已移出 " + arrayList.size() + " 个，病毒库已恢复检测",
                                  1)
                              .show();
                          WhitelistActivity.this.fill();
                        }
                      })
                  .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
                  .show();
            }
          });
      linearLayout3.addView(button4);
      Button button5 = new Button(this);
      button5.setText("← 返回白名单");
      button5.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              WhitelistActivity.this.finish();
            }
          });
      linearLayout3.addView(button5);
    } else {
      Button button6 = new Button(this);
      button6.setText("← 返回白名单");
      button6.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              WhitelistActivity.this.finish();
            }
          });
      linearLayout3.addView(button6);
    }
    linearLayout.addView(linearLayout3);
    scrollView.addView(linearLayout);
    return scrollView;
  }

  private int countSpecial() {
    Iterator<String> it = whitelist().iterator();
    int i = 0;
    while (it.hasNext()) {
      if (VirusDb.isKnownVirus(it.next())) {
        i++;
      }
    }
    return i;
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  private View buildBuiltinRow(PackageManager pm, String pkg) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(0);
    row.setGravity(16);
    row.setPadding(dp(12), dp(10), dp(12), dp(10));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(-1);
    bg.setCornerRadius(dp(12));
    row.setBackground(bg);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, 0, 0, dp(6));
    row.setLayoutParams(lp);
    ImageView icon = new ImageView(this);
    try {
      icon.setImageDrawable(iconOf(pm, pkg));
    } catch (Throwable ignored) {
    }
    row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
    LinearLayout texts = new LinearLayout(this);
    texts.setOrientation(1);
    texts.setPadding(dp(10), 0, 0, 0);
    TextView name = new TextView(this);
    name.setText(labelOf(pm, pkg));
    name.setTextSize(14.0f);
    name.setTextColor(-16777216);
    texts.addView(name);
    TextView sub = new TextView(this);
    sub.setText(pkg + " · 内置放行 · 已安装");
    sub.setTextSize(10.0f);
    sub.setTextColor(Color.parseColor("#888888"));
    texts.addView(sub);
    row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1.0f));
    return row;
  }

  /** 先后台预加载标签/图标/无障碍能力/应用列表，再回主线程构建视图，避免白名单页首开卡顿。 */
  public void fill() {
    final int gen = ++fillGen;
    final android.content.Context app = getApplicationContext();
    final String m = this.mode;
    Bg.runOrNewThread(
        "wl-fill",
        new Runnable() {
          public void run() {
            try {
              labelCache.clear();
              iconCache.clear();
              final PackageManager pm = app.getPackageManager();
              java.util.LinkedHashSet<String> pkgs = new java.util.LinkedHashSet<>();
              try { pkgs.addAll(Whitelist.installedEssentials(app)); } catch (Throwable ignored) {}
              try { pkgs.addAll(Whitelist.userWhitelist(app)); } catch (Throwable ignored) {}
              try {
                if ("add".equals(m)) {
                  for (LockKillerService.Entry e : LockKillerService.collectAll(app)) {
                    if (e != null && e.pkg != null) pkgs.add(e.pkg);
                  }
                }
              } catch (Throwable ignored) {}
              for (String p : pkgs) {
                try {
                  labelCache.put(p, WhitelistActivity.this.labelOf(pm, p));
                  iconCache.put(p, pm.getApplicationIcon(p));
                } catch (Throwable ignored) {
                }
              }
              try { Risks.accessibilityCapable(app); } catch (Throwable ignored) {}
              try { LockKillerService.collectAll(app); } catch (Throwable ignored) {}
            } catch (Throwable ignored) {
            }
            runOnUiThread(
                new Runnable() {
                  public void run() {
                    if (gen != fillGen || isFinishing() || isDestroyed()) return;
                    fillSync();
                  }
                });
          }
        });
  }

  private void fillSync() {
    List<ResolveInfo> arrayList;
    this.list.removeAllViews();
    final PackageManager packageManager = getPackageManager();
    Set<String> setWhitelist = whitelist();
    if ("normal".equals(this.mode)) {
      TextView biTitle = new TextView(this);
      biTitle.setText("🔒 内置白名单（不可移除）");
      biTitle.setTextSize(13.0f);
      biTitle.setTextColor(Color.parseColor("#1A73E8"));
      biTitle.setPadding(dp(4), dp(6), 0, dp(4));
      this.list.addView(biTitle);
      List<String> builtins = Whitelist.installedEssentials(this);
      if (builtins.isEmpty()) {
        TextView empty = new TextView(this);
        empty.setText("（本机未安装内置放行应用）");
        empty.setTextSize(12.0f);
        empty.setTextColor(-7829368);
        empty.setPadding(dp(8), dp(2), 0, dp(8));
        this.list.addView(empty);
      } else {
        for (String pkg : builtins) {
          this.list.addView(buildBuiltinRow(packageManager, pkg));
        }
      }
      // v11.2：自动清掉已卸载的残留项，标题只显示真实条数，不再出现"另有 N 个已卸载"
      int userCount = 0;
      java.util.ArrayList<String> stale = new java.util.ArrayList<>();
      for (String wp : new java.util.ArrayList<>(setWhitelist)) {
        if (VirusDb.isKnownVirus(wp)) continue; // 病毒条目走「特殊白名单」页
        if (isInstalled(packageManager, wp)) userCount++;
        else stale.add(wp);
      }
      if (!stale.isEmpty()) {
        setWhitelist.removeAll(stale);
        getSharedPreferences("lk_prefs", 0)
            .edit()
            .putStringSet("whitelist", new java.util.HashSet<>(setWhitelist))
            .apply();
        LockKillerService.addLog("白名单：清理 " + stale.size() + " 个已卸载的应用");
      }
      TextView userTitle = new TextView(this);
      userTitle.setText("📱 自定义白名单（" + userCount + " 个）");
      userTitle.setTextSize(13.0f);
      userTitle.setTextColor(Color.parseColor("#1A73E8"));
      userTitle.setPadding(dp(4), dp(14), 0, dp(4));
      this.list.addView(userTitle);
    }
    final ArrayList<String> arrayList2 = new ArrayList();
    int i = 0;
    if ("add".equals(this.mode)) {
      // v11.3：与面板/应用状态共用 collectAll，无桌面图标的也能加白
      try {
        for (LockKillerService.Entry e : LockKillerService.collectAll(this)) {
          if (e == null || e.pkg == null) continue;
          String str = e.pkg;
          if (!str.equals(getPackageName())
              && !Whitelist.isEssential(str)
              && !str.equals("com.dsh.client")
              && !setWhitelist.contains(str)) {
            arrayList2.add(str);
          }
        }
      } catch (Throwable ignored) {
      }
    } else if ("special".equals(this.mode)) {
      for (String str2 : setWhitelist) {
        if (VirusDb.isKnownVirus(str2) && isInstalled(packageManager, str2)) {
          arrayList2.add(str2);
        }
      }
    } else {
      for (String str3 : setWhitelist) {
        if (!VirusDb.isKnownVirus(str3) && isInstalled(packageManager, str3)) {
          arrayList2.add(str3);
        }
      }
    }
    if (arrayList2.isEmpty()) {
      TextView textView = new TextView(this);
      textView.setTextSize(12.0f);
      textView.setTextColor(-7829368);
      textView.setPadding(dp(4), dp(6), 0, dp(6));
      if ("add".equals(this.mode)) {
        textView.setText("（所有应用都已在白名单里）");
      } else if ("special".equals(this.mode)) {
        textView.setText("（没有已加白的病毒，很好 👍）");
      } else {
        textView.setText("（暂无自定义白名单，点下面「添加应用」加入）");
      }
      this.list.addView(textView);
      return;
    }
    final Set setAccessibilityCapable =
        "add".equals(this.mode) ? Risks.accessibilityCapable(this) : new HashSet();
    Collections.sort(
        arrayList2,
        new Comparator<String>() {
          @Override // java.util.Comparator
          public int compare(String str4, String str5) {
            boolean zContains = setAccessibilityCapable.contains(str4);
            if (zContains != setAccessibilityCapable.contains(str5)) {
              return zContains ? -1 : 1;
            }
            return WhitelistActivity.this
                .labelOf(packageManager, str4)
                .compareToIgnoreCase(WhitelistActivity.this.labelOf(packageManager, str5));
          }
        });
    for (final String str4 : arrayList2) {
      LinearLayout linearLayout = new LinearLayout(this);
      linearLayout.setOrientation(i);
      linearLayout.setGravity(16);
      linearLayout.setPadding(dp(10), dp(8), dp(10), dp(8));
      boolean zContains = setAccessibilityCapable.contains(str4);
      GradientDrawable gradientDrawable = new GradientDrawable();
      gradientDrawable.setCornerRadius(dp(10));
      gradientDrawable.setColor(zContains ? Color.parseColor("#FFEBEE") : -1);
      int color = Color.parseColor("#DDDDDD");
      if ("special".equals(this.mode)) {
        color = Color.parseColor("#EF9A9A");
      } else if ("normal".equals(this.mode)) {
        color = Color.parseColor("#A5D6A7");
      }
      if (zContains) {
        color = Color.parseColor("#C62828");
      }
      gradientDrawable.setStroke(zContains ? dp(2) : dp(1), color);
      linearLayout.setBackground(gradientDrawable);
      ImageView imageView = new ImageView(this);
      try {
        imageView.setImageDrawable(iconOf(packageManager, str4));
      } catch (Throwable unused2) {
      }
      linearLayout.addView(imageView, new LinearLayout.LayoutParams(dp(38), dp(38)));
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(1);
      linearLayout2.setPadding(dp(10), 0, 0, 0);
      TextView textView2 = new TextView(this);
      textView2.setText(labelOf(packageManager, str4));
      textView2.setTextSize(13.0f);
      textView2.setTextColor(
          ("special".equals(this.mode) || zContains) ? Color.parseColor("#C62828") : -16777216);
      linearLayout2.addView(textView2);
      TextView textView3 = new TextView(this);
      String strFamilyOf = VirusDb.familyOf(str4);
      StringBuilder sb = new StringBuilder();
      sb.append(str4);
      sb.append(strFamilyOf != null ? "\u3000【" + strFamilyOf + "】" : "");
      sb.append(zContains ? "\u3000♿可用无障碍" : "");
      textView3.setText(sb.toString());
      textView3.setTextSize(10.0f);
      textView3.setTextColor(Color.parseColor("#888888"));
      linearLayout2.addView(textView3);
      linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
      if ("add".equals(this.mode)) {
        linearLayout.setOnLongClickListener(
            new View.OnLongClickListener() {
              @Override // android.view.View.OnLongClickListener
              public boolean onLongClick(View view) {
                WhitelistActivity.this.showBatchAdd(arrayList2, packageManager);
                return true;
              }
            });
        TextView textView4 = new TextView(this);
        textView4.setText("加入 ›");
        textView4.setTextSize(12.0f);
        textView4.setTextColor(Color.parseColor("#2E7D32"));
        linearLayout.addView(textView4);
        linearLayout.setOnClickListener(
            new View.OnClickListener() {
              @Override // android.view.View.OnClickListener
              public void onClick(View view) {
                if (Whitelist.isEssential(str4)) {
                  Toast.makeText(
                          WhitelistActivity.this,
                          "内置放行，无需添加：" + WhitelistActivity.this.labelOf(packageManager, str4),
                          0)
                      .show();
                } else {
                  Whitelist.addUser(WhitelistActivity.this, str4);
                  Toast.makeText(
                          WhitelistActivity.this,
                          "已加入白名单：" + WhitelistActivity.this.labelOf(packageManager, str4),
                          0)
                      .show();
                }
                WhitelistActivity.this.fill();
              }
            });
      } else {
        Button button = new Button(this);
        button.setText("移出");
        button.setTextSize(11.0f);
        button.setOnClickListener(
            new View.OnClickListener() {
              @Override // android.view.View.OnClickListener
              public void onClick(View view) {
                new AlertDialog.Builder(WhitelistActivity.this)
                    .setMessage(
                        "把「"
                            + WhitelistActivity.this.labelOf(packageManager, str4)
                            + "」移出白名单？\n移出后它会重新进入病毒库/处置面板。")
                    .setPositiveButton(
                        "移出",
                        new DialogInterface.OnClickListener() {
                          @Override // android.content.DialogInterface.OnClickListener
                          public void onClick(DialogInterface dialogInterface, int i2) {
                            Set<String> setWhitelist2 = WhitelistActivity.this.whitelist();
                            setWhitelist2.remove(str4);
                            WhitelistActivity.this
                                .getSharedPreferences("lk_prefs", 0)
                                .edit()
                                .putStringSet("whitelist", setWhitelist2)
                                .apply();
                            Toast.makeText(WhitelistActivity.this, "已移出白名单", 0).show();
                            WhitelistActivity.this.fill();
                          }
                        })
                    .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
                    .show();
              }
            });
        linearLayout.addView(button);
      }
      LinearLayout linearLayout3 = new LinearLayout(this);
      linearLayout3.setPadding(0, dp(2), 0, dp(2));
      linearLayout3.addView(linearLayout);
      this.list.addView(linearLayout3);
      i = 0;
    }
  }

  public void go(String str) {
    Intent intent = new Intent(this, (Class<?>) WhitelistActivity.class);
    intent.putExtra(EXTRA_MODE, str);
    startActivity(intent);
  }

  private boolean isInstalled(PackageManager packageManager, String str) {
    try {
      packageManager.getApplicationInfo(str, 0);
      return true;
    } catch (Throwable unused) {
      return false;
    }
  }

  public android.graphics.drawable.Drawable iconOf(PackageManager pm, String pkg) {
    if (pkg == null) return null;
    android.graphics.drawable.Drawable hit = iconCache.get(pkg);
    if (hit != null) return hit;
    try {
      hit = pm.getApplicationIcon(pkg);
      iconCache.put(pkg, hit);
    } catch (Throwable ignored) {
    }
    return hit;
  }

  public String labelOf(PackageManager packageManager, String str) {
    if (str == null) return "";
    String hit = labelCache.get(str);
    if (hit != null) return hit;
    String out;
    try {
      out =
          packageManager
              .getApplicationLabel(packageManager.getApplicationInfo(str, 0))
              .toString();
    } catch (Throwable unused) {
      out = str;
    }
    labelCache.put(str, out);
    return out;
  }

  public void showBatchAdd(final List<String> list, PackageManager packageManager) {
    String[] strArr = new String[list.size()];
    final boolean[] zArr = new boolean[list.size()];
    for (int i = 0; i < list.size(); i++) {
      strArr[i] = labelOf(packageManager, list.get(i)) + "  " + list.get(i);
    }
    new AlertDialog.Builder(this)
        .setTitle("批量加入白名单（共 " + list.size() + " 个，可多选）")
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
            "加入选中的",
            new DialogInterface.OnClickListener() {
              @Override // android.content.DialogInterface.OnClickListener
              public void onClick(DialogInterface dialogInterface, int i2) {
                Set<String> setWhitelist = WhitelistActivity.this.whitelist();
                int i3 = 0;
                for (int i4 = 0; i4 < list.size(); i4++) {
                  if (zArr[i4]) {
                    setWhitelist.add((String) list.get(i4));
                    i3++;
                  }
                }
                if (i3 == 0) {
                  Toast.makeText(WhitelistActivity.this, "没有选择任何应用", 0).show();
                  return;
                }
                WhitelistActivity.this
                    .getSharedPreferences("lk_prefs", 0)
                    .edit()
                    .putStringSet("whitelist", setWhitelist)
                    .apply();
                Toast.makeText(WhitelistActivity.this, "已批量加入白名单 " + i3 + " 个", 1).show();
                WhitelistActivity.this.fill();
              }
            })
        .setNegativeButton("取消", (DialogInterface.OnClickListener) null)
        .show();
  }

  public Set<String> whitelist() {
    Whitelist.migrate(this);
    Set<String> set =
        new HashSet(getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
    java.util.Iterator<String> it = set.iterator();
    while (it.hasNext()) {
      String p = it.next();
      if (Whitelist.isEssential(p)) {
        it.remove();
      }
    }
    return set;
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode == AdBlockPage.VPN_REQ) AdBlockPage.onResult(this, resultCode);
    if (requestCode == FirewallManager.REQ_VPN) FirewallManager.onActivityResult(this, resultCode);
  }

  private void showPage(View v) {
    try {
      android.view.ViewParent p = v.getParent();
      if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(v);
    } catch (Throwable ignored) {
    }
    try {
      UiFx.attachAll(v);
    } catch (Throwable ignored) {
    }
    setContentView(v);
  }

  @Override // android.app.Activity
  public void onBackPressed() {
    if ("shell".equals(this.mode) && shellPage != null && shellPage.handleBack()) {
      return;
    }
    super.onBackPressed();
  }

  @Override // android.app.Activity
  protected void onResume() {
    super.onResume();
    if (skipFirstResume) {
      skipFirstResume = false;
      return;
    }
    try {
      if (this.list != null) fill();
    } catch (Throwable ignored) {
    }
  }

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    try {
    } catch (Throwable ignored) {
    }
    String stringExtra = getIntent().getStringExtra(EXTRA_MODE);
    if (stringExtra != null) {
      this.mode = stringExtra;
    }
    if ("appstatus".equals(this.mode)) {
      showPage(new AppStatusPage(this).build());
      return;
    }
    if ("performance".equals(this.mode)) {
      showPage(new PerformancePage(this).build());
      return;
    }
    if ("adblock".equals(this.mode)) {
      showPage(new AdBlockPage(this).build());
      return;
    }
    if ("game".equals(this.mode)) {
      showPage(new GameModePage(this).build());
      return;
    }
    if ("av".equals(this.mode)) {
      showPage(new AvPage(this).build());
      return;
    }
    if ("adstats".equals(this.mode)) {
      showPage(new AdStatsPage(this).build());
      return;
    }
    if ("shell".equals(this.mode)) {
      shellPage = new ShellToolboxPage(this);
      showPage(shellPage.build());
      return;
    }
    setContentView(buildUi());
    skipFirstResume = true;
    fill();
  }
}
