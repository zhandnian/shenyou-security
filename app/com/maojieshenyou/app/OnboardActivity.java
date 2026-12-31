package com.maojieshenyou.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.maojieshenyou.app.defense.SentinelV3;

/** 神游安全 · OnboardActivity。 */
public class OnboardActivity extends Activity {
  public static final String KEY_MODE = "channel_mode";
  public static final String KEY_ONBOARD = "onboard_done";
  public static final String PREFS = "lk_prefs";

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  public static boolean isDone(Context context) {
    return context.getSharedPreferences("lk_prefs", 0).getBoolean(KEY_ONBOARD, false);
  }

  public static String mode(Context context) {
    return context.getSharedPreferences("lk_prefs", 0).getString(KEY_MODE, "privileged");
  }

  private LinearLayout modeCard(
      String str, String str2, String str3, boolean z, final String str4) {
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    GradientDrawable gradientDrawable = new GradientDrawable();
    gradientDrawable.setCornerRadius(dp(14));
    gradientDrawable.setColor(z ? Color.parseColor("#E8F5E9") : -1);
    gradientDrawable.setStroke(z ? dp(3) : dp(1), Color.parseColor(z ? "#2E7D32" : "#DDDDDD"));
    linearLayout.setBackground(gradientDrawable);
    linearLayout.setPadding(dp(16), dp(16), dp(16), dp(16));
    LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
    layoutParams.bottomMargin = dp(12);
    linearLayout.setLayoutParams(layoutParams);
    TextView textView = new TextView(this);
    StringBuilder sb = new StringBuilder();
    sb.append(str);
    sb.append("  ");
    sb.append(str2);
    sb.append(z ? "\u3000✔ 当前" : "");
    textView.setText(sb.toString());
    textView.setTextSize(17.0f);
    textView.setTypeface(null, 1);
    textView.setTextColor(Color.parseColor(z ? "#1B5E20" : "#222222"));
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setText(str3);
    textView2.setTextSize(11.0f);
    textView2.setTextColor(Color.parseColor("#757575"));
    textView2.setPadding(0, dp(6), 0, 0);
    linearLayout.addView(textView2);
    linearLayout.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            OnboardActivity.this.setMode(str4);
            OnboardActivity.this.startActivity(
                new Intent(OnboardActivity.this, (Class<?>) PermActivity.class)
                    .putExtra(WhitelistActivity.EXTRA_MODE, str4));
          }
        });
    return linearLayout;
  }

  public void setMode(String str) {
    try {
      getSharedPreferences("lk_prefs", 0).edit().putBoolean("channel_mode_user_set", true).apply();
      if ("a11y".equals(str)) {
        // 切纯无障碍前先停掉特权通道（此刻还有权限，切完就切断了）
        try {
          SentinelV3.stop(this);
        } catch (Throwable ignored) {
        }
        try {
          Adb.forget();
        } catch (Throwable ignored) {
        }
      } else {
        try {
          Cap.resetRootProbe();
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putString(KEY_MODE, str)
        .putBoolean(KEY_ONBOARD, true)
        .apply();
    // 同步 defense_mode，避免下一次服务连接时 ensurePrefs 把 a11y 改回 privileged。
    try {
      DefenseMode.apply(this, "a11y".equals(str) ? DefenseMode.A11Y : DefenseMode.ABSOLUTE);
    } catch (Throwable ignored) {
    }
  }

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    // 运行方式选择界面已移除：旧快捷方式/显式启动直接进入主界面。
    getSharedPreferences("lk_prefs", 0).edit().putBoolean(KEY_ONBOARD, true).apply();
    startActivity(new Intent(this, (Class<?>) MainActivity.class));
    finish();
  }
}
