package com.maojieshenyou.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 神游安全 · PipelineActivity。 */
public class PipelineActivity extends Activity {
  private LinearLayout list;
  private final List<String> order = new ArrayList();
  private final Set<String> enabled = new HashSet();

  private View buildUi() {
    ScrollView scrollView = new ScrollView(this);
    LinearLayout linearLayout = new LinearLayout(this);
    linearLayout.setOrientation(1);
    linearLayout.setPadding(dp(14), dp(14), dp(14), dp(20));
    TextView textView = new TextView(this);
    textView.setText("⚙ 处置流程编排");
    textView.setTextSize(20.0f);
    textView.setTextColor(-16777216);
    linearLayout.addView(textView);
    TextView textView2 = new TextView(this);
    textView2.setText("勾选要执行的步骤，用 ↑↓ 调整顺序。强杀时按此顺序依次执行。\n建议顺序：先断根（无障碍/悬浮窗/桌面）→ 再杀进程 → 再冻结/卸载");
    textView2.setTextSize(11.0f);
    textView2.setTextColor(Color.parseColor("#666666"));
    textView2.setPadding(0, dp(6), 0, dp(8));
    linearLayout.addView(textView2);
    LinearLayout linearLayout2 = new LinearLayout(this);
    this.list = linearLayout2;
    linearLayout2.setOrientation(1);
    linearLayout.addView(this.list);
    LinearLayout linearLayout3 = new LinearLayout(this);
    linearLayout3.setOrientation(0);
    linearLayout3.setPadding(0, dp(14), 0, 0);
    Button button = new Button(this);
    button.setText("保存流程");
    button.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            ArrayList arrayList = new ArrayList();
            for (String str : PipelineActivity.this.order) {
              if (PipelineActivity.this.enabled.contains(str)) {
                arrayList.add(str);
              }
            }
            Actions.setPipeline(PipelineActivity.this, arrayList);
            Toast.makeText(
                    PipelineActivity.this, "已保存：" + Actions.preview(PipelineActivity.this), 1)
                .show();
            PipelineActivity.this.finish();
          }
        });
    linearLayout3.addView(button, new LinearLayout.LayoutParams(0, -2, 1.0f));
    Button button2 = new Button(this);
    button2.setText("恢复默认");
    button2.setOnClickListener(
        new View.OnClickListener() {
          @Override // android.view.View.OnClickListener
          public void onClick(View view) {
            Actions.setPipeline(PipelineActivity.this, Arrays.asList(Actions.DEFAULT.split(",")));
            PipelineActivity.this.rebuildState();
            PipelineActivity.this.render();
          }
        });
    linearLayout3.addView(button2, new LinearLayout.LayoutParams(0, -2, 1.0f));
    linearLayout.addView(linearLayout3);
    TextView textView3 = new TextView(this);
    textView3.setText("当前：" + Actions.preview(this));
    textView3.setTextSize(11.0f);
    textView3.setTextColor(Color.parseColor("#1565C0"));
    textView3.setPadding(dp(4), dp(10), 0, 0);
    linearLayout.addView(textView3);
    scrollView.addView(linearLayout);
    return scrollView;
  }

  private int dp(int i) {
    return (int) (i * getResources().getDisplayMetrics().density);
  }

  public void rebuildState() {
    this.order.clear();
    this.enabled.clear();
    List<String> pipeline = Actions.getPipeline(this);
    this.enabled.addAll(pipeline);
    this.order.addAll(pipeline);
    for (String str : Actions.KEYS) {
      if (!this.order.contains(str)) {
        this.order.add(str);
      }
    }
  }

  public void render() {
    this.list.removeAllViews();
    int idx = 0;
    while (idx < this.order.size()) {
      final int i = idx;
      final String str = this.order.get(i);
      LinearLayout linearLayout = new LinearLayout(this);
      linearLayout.setOrientation(0);
      linearLayout.setGravity(16);
      linearLayout.setPadding(dp(8), dp(8), dp(8), dp(8));
      GradientDrawable gradientDrawable = new GradientDrawable();
      gradientDrawable.setCornerRadius(dp(10));
      gradientDrawable.setColor(this.enabled.contains(str) ? -1 : Color.parseColor("#F2F2F2"));
      gradientDrawable.setStroke(
          dp(1), Color.parseColor(this.enabled.contains(str) ? "#3482FF" : "#DDDDDD"));
      linearLayout.setBackground(gradientDrawable);
      CheckBox checkBox = new CheckBox(this);
      checkBox.setChecked(this.enabled.contains(str));
      checkBox.setOnCheckedChangeListener(
          new CompoundButton.OnCheckedChangeListener() {
            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
              if (z) {
                PipelineActivity.this.enabled.add(str);
              } else {
                PipelineActivity.this.enabled.remove(str);
              }
              PipelineActivity.this.render();
            }
          });
      linearLayout.addView(checkBox);
      LinearLayout linearLayout2 = new LinearLayout(this);
      linearLayout2.setOrientation(1);
      TextView textView = new TextView(this);
      StringBuilder sb = new StringBuilder();
      int i2 = i + 1;
      sb.append(i2);
      sb.append(". ");
      sb.append(Actions.nameOf(str));
      textView.setText(sb.toString());
      textView.setTextSize(13.0f);
      textView.setTextColor(this.enabled.contains(str) ? -16777216 : -7829368);
      linearLayout2.addView(textView);
      TextView textView2 = new TextView(this);
      textView2.setText(Actions.descOf(str));
      textView2.setTextSize(10.0f);
      textView2.setTextColor(Color.parseColor("#888888"));
      linearLayout2.addView(textView2);
      linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
      Button button = new Button(this);
      button.setText("↑");
      button.setTextSize(12.0f);
      button.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              if (i > 0) {
                String str2 = (String) PipelineActivity.this.order.get(i - 1);
                PipelineActivity.this.order.set(i - 1, (String) PipelineActivity.this.order.get(i));
                PipelineActivity.this.order.set(i, str2);
                PipelineActivity.this.render();
              }
            }
          });
      linearLayout.addView(button);
      Button button2 = new Button(this);
      button2.setText("↓");
      button2.setTextSize(12.0f);
      button2.setOnClickListener(
          new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
              if (i < PipelineActivity.this.order.size() - 1) {
                String str2 = (String) PipelineActivity.this.order.get(i + 1);
                PipelineActivity.this.order.set(i + 1, (String) PipelineActivity.this.order.get(i));
                PipelineActivity.this.order.set(i, str2);
                PipelineActivity.this.render();
              }
            }
          });
      linearLayout.addView(button2);
      LinearLayout linearLayout3 = new LinearLayout(this);
      linearLayout3.setOrientation(1);
      linearLayout3.setPadding(0, dp(3), 0, dp(3));
      linearLayout3.addView(linearLayout);
      this.list.addView(linearLayout3);
      idx = i2;
    }
  }

  @Override // android.app.Activity
  protected void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    rebuildState();
    setContentView(buildUi());
    render();
  }
}
