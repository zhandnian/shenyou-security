package com.maojieshenyou.app;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/** 神游安全 · A11yKeepActivity。 */
public class A11yKeepActivity extends Activity {
  private LinearLayout listBox;
  private PackageManager pm;
  private TextView statusLine;
  private Set<String> kept = new HashSet();
  private Set<String> enabledPkgs = new HashSet();

  class OnEnforceNowClick implements View.OnClickListener {
    OnEnforceNowClick() {}

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
      Toast.makeText(A11yKeepActivity.this, "正在保活…", 0).show();
      Bg.run(
              new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                  final int iEnforce = A11yKeep.enforce(A11yKeepActivity.this);
                  A11yKeepActivity.this.runOnUiThread(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          String str;
                          A11yKeepActivity a11yKeepActivity = A11yKeepActivity.this;
                          if (!a11yKeepActivity
                              .getSharedPreferences("lk_prefs", 0)
                              .getBoolean("a11y_keep_on", true)) {
                            str = "保活开关已关闭，先打开上方开关";
                          } else if (!com.maojieshenyou.app.Master.isOn(a11yKeepActivity)) {
                            str = "总开关休眠中，先唤醒";
                          } else if (!com.maojieshenyou.app.Shell.available()
                              && !com.maojieshenyou.app.RootShell.isAvailableCached()) {
                            str = "无 Root/Shizuku 通道，无法补回";
                          } else if (iEnforce > 0) {
                            str = "已补回 " + iEnforce + " 个";
                          } else {
                            str = "已是最新（15 秒内只补一次）";
                          }
                          Toast.makeText(a11yKeepActivity, str, 0).show();
                        }
                      });
                }
              });
    }
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  public void fill() {
    String string;
    this.listBox.removeAllViews();
    this.enabledPkgs = Risks.accessibilityPackages(this);
    List<String> listCandidates = A11yKeep.candidates(this);
    // v11.3：已保活的置顶
    java.util.Collections.sort(
        listCandidates,
        new java.util.Comparator<String>() {
          @Override
          public int compare(String a, String b) {
            boolean ka = kept.contains(a), kb = kept.contains(b);
            if (ka != kb) return ka ? -1 : 1;
            return a.compareToIgnoreCase(b);
          }
        });
    Iterator<String> it = this.kept.iterator();
    int i = 0;
    int i2 = 0;
    while (it.hasNext()) {
      if (this.enabledPkgs.contains(it.next())) {
        i++;
      } else {
        i2++;
      }
    }
    TextView textView = this.statusLine;
    if (textView != null) {
      StringBuilder sb = new StringBuilder("保活中 ");
      sb.append(this.kept.size());
      sb.append(" 个：已启用 ");
      sb.append(i);
      sb.append(" 个");
      sb.append(i2 > 0 ? "，未启用 " + i2 + " 个（最多 6 秒内自动补回）" : "");
      sb.append("\n勾选后由 root 哨兵每 4 秒巡检、6 秒内补回");
      sb.append(i2 > 0 ? "\n若某个应用一直显示未启用，通常是它自己在关闭无障碍（不是保活失效）" : "");
      textView.setText(sb.toString());
    }
    if (listCandidates.isEmpty()) {
      TextView textView2 = new TextView(this);
      textView2.setText("（没有检测到声明无障碍能力的应用）");
      textView2.setTextSize(12.0f);
      textView2.setTextColor(-7829368);
      this.listBox.addView(textView2);
      return;
    }
    for (final String str : listCandidates) {
      LinearLayout linearLayout = new LinearLayout(this);
      linearLayout.setOrientation(0);
      linearLayout.setGravity(16);
      linearLayout.setPadding(dp(10), dp(9), dp(10), dp(9));
      GradientDrawable gradientDrawable = new GradientDrawable();
      gradientDrawable.setCornerRadius(dp(10));
      boolean zContains = this.kept.contains(str);
      gradientDrawable.setColor(zContains ? Color.parseColor("#E8F5E9") : -1);
      gradientDrawable.setStroke(dp(1), Color.parseColor(zContains ? "#2E7D32" : "#E0E0E0"));
      linearLayout.setBackground(gradientDrawable);
      ImageView imageView = new ImageView(this);
      try {
        imageView.setImageDrawable(this.pm.getApplicationIcon(str));
      } catch (Throwable unused) {
      }
      linearLayout.addView(imageView, new LinearLayout.LayoutParams(dp(36), dp(36)));
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(1);
      linearLayout2.setPadding(dp(10), 0, 0, 0);
      TextView textView3 = new TextView(this);
      try {
        PackageManager packageManager = this.pm;
        string =
            packageManager
                .getApplicationLabel(packageManager.getApplicationInfo(str, 0))
                .toString();
      } catch (Throwable unused2) {
        string = str;
      }
      textView3.setText(string);
      textView3.setTextSize(13.0f);
      textView3.setTextColor(Color.parseColor("#222222"));
      linearLayout2.addView(textView3);
      TextView textView4 = new TextView(this);
      String strServiceComponent = A11yKeep.serviceComponent(this, str);
      String str2 = this.enabledPkgs.contains(str) ? "✅ 已启用" : "⏳ 未启用";
      StringBuilder sb2 = new StringBuilder();
      sb2.append(str2);
      sb2.append("\u3000");
      sb2.append(str);
      sb2.append(
          strServiceComponent == null
              ? ""
              : "\n" + strServiceComponent.substring(strServiceComponent.indexOf(47) + 1));
      textView4.setText(sb2.toString());
      textView4.setTextSize(9.0f);
      textView4.setTextColor(Color.parseColor("#888888"));
      linearLayout2.addView(textView4);
      linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
      CheckBox checkBox = new CheckBox(this);
      checkBox.setChecked(zContains);
      checkBox.setClickable(false);
      checkBox.setFocusable(false);
      linearLayout.addView(checkBox);
      linearLayout.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              A11yKeep.toggle(A11yKeepActivity.this, str);
              A11yKeepActivity a11yKeepActivity = A11yKeepActivity.this;
              a11yKeepActivity.kept = A11yKeep.kept(a11yKeepActivity);
              A11yKeepActivity.this.fill();
              Bg.run(
                      new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                          A11yKeep.sync(A11yKeepActivity.this);
                          A11yKeep.enforce(A11yKeepActivity.this);
                        }
                      });
            }
          });
      this.listBox.addView(linearLayout);
    }
  }

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    this.pm = getPackageManager();
    this.kept = A11yKeep.kept(this);
    ScrollView scrollView = new ScrollView(this);
    scrollView.setBackgroundColor(Color.parseColor("#F5F6F8"));
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(12), dp(12), dp(12), dp(24));
    TextView textView = new TextView(this);
    textView.setText("♻ 无障碍保活");
    textView.setTextSize(19.0f);
    textView.setTypeface(null, 1);
    textView.setTextColor(Color.parseColor("#222222"));
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setText("勾选需要保护的应用：系统把它们无障碍关掉时，会自动写回去。\n只有「已安装且声明了无障碍服务」的应用会出现在这里。");
    textView2.setTextSize(11.0f);
    textView2.setTextColor(Color.parseColor("#777777"));
    textView2.setPadding(0, dp(6), 0, dp(10));
    linearLayout.addView(textView2);
    LinearLayout linearLayout2 = new LinearLayout(this);
    linearLayout2.setOrientation(0);
    linearLayout2.setGravity(16);
    linearLayout2.setPadding(0, 0, 0, dp(10));
    TextView textView3 = new TextView(this);
    textView3.setText("立即保活一次");
    textView3.setTextSize(13.0f);
    textView3.setTextColor(-1);
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(18));
    gradientDrawable.setColor(Color.parseColor("#1565C0"));
    textView3.setBackground(gradientDrawable);
    textView3.setPadding(dp(16), dp(8), dp(16), dp(8));
    textView3.setOnClickListener(new OnEnforceNowClick());
    linearLayout2.addView(textView3);
    // v11.3：总开关（橙色区域）
    android.view.View spacer = new android.view.View(this);
    linearLayout2.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
    final android.widget.Switch master = new android.widget.Switch(this);
    master.setText("保活开关");
    master.setTextSize(12f);
    master.setChecked(getSharedPreferences("lk_prefs", 0).getBoolean("a11y_keep_on", true));
    master.setOnCheckedChangeListener(
        new android.widget.CompoundButton.OnCheckedChangeListener() {
          @Override
          public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
            getSharedPreferences("lk_prefs", 0).edit().putBoolean("a11y_keep_on", on).apply();
            if (!on) {
              Bg.run(
                      new Runnable() {
                        public void run() {
                          try {
                            Shell.run("rm -f /data/local/tmp/mk_a11y_keep; echo ok");
                          } catch (Throwable ignored) {
                          }
                        }
                      });
              Toast.makeText(A11yKeepActivity.this, "已关闭：不再保活其他应用的无障碍", 0).show();
            } else {
              A11yKeep.sync(A11yKeepActivity.this);
              Toast.makeText(A11yKeepActivity.this, "已开启：门禁 6 秒 / 哨兵 4 秒巡检", 0).show();
            }
            fill();
          }
        });
    linearLayout2.addView(master);
    linearLayout.addView(linearLayout2);
    TextView textView4 = new TextView(this);
    this.statusLine = textView4;
    textView4.setTextSize(11.0f);
    this.statusLine.setTextColor(Color.parseColor("#1565C0"));
    this.statusLine.setPadding(0, 0, 0, dp(8));
    linearLayout.addView(this.statusLine);
    LinearLayout linearLayout3 = new LinearLayout(this);
    this.listBox = linearLayout3;
    linearLayout3.setOrientation(1);
    linearLayout.addView(this.listBox);
    scrollView.addView(linearLayout);
    setContentView(scrollView);
    fill();
    A11yKeep.sync(this);
  }
}
