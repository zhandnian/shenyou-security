package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** 连点序列编辑器：拖动添加点位、调整顺序、设置间隔和重复轮数。 */
public final class ClickSequenceEditor {
  private static final String KEY_SEQ = "clicker_seq";
  private static final int MAX_POINTS = 30;

  private ClickSequenceEditor() {}

  public static void show(final Activity a) {
    ClickSchemeStore.Scheme s = ClickSchemeStore.getActive(a);
    if (s == null) s = ClickSchemeStore.create(a, "默认方案");
    show(a, s.id);
  }

  public static void show(final Activity a, final String schemeId) {
    if (a == null) return;
    final ClickSchemeStore.Scheme scheme = ClickSchemeStore.get(a, schemeId);
    if (scheme == null) return;
    final List<int[]> points = new ArrayList<>();
    for (int[] p : scheme.points) points.add(new int[] {p[0], p[1]});
    int savedMs = Math.max(1, Math.min(2000, scheme.interval));
    int savedRepeat = Math.max(0, scheme.repeat);
    final int[] currentMs = {savedMs};
    final int[] repeatValue = {savedRepeat};

    final LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(a, 20), dp(a, 4), dp(a, 20), dp(a, 4));

    TextView tip = new TextView(a);
    tip.setText("先点「添加点位」，拖动蓝色标靶到目标位置，再点控制条的「＋」。点位会按添加顺序点击，可在下面调整顺序。");
    tip.setTextSize(12);
    tip.setTextColor(Color.parseColor("#64748B"));
    tip.setLineSpacing(dp(a, 2), 1.05f);
    box.addView(tip);

    final LinearLayout listBox = new LinearLayout(a);
    listBox.setOrientation(LinearLayout.VERTICAL);
    box.addView(listBox);

    final Runnable[] rebuild = new Runnable[1];
    final AlertDialog[] dialogRef = new AlertDialog[1];
    final Runnable save = new Runnable() {
      public void run() {
        ClickSchemeStore.saveActivePoints(
            a, scheme, points, currentMs[0], repeatValue[0]);
      }
    };
    rebuild[0] = new Runnable() {
      public void run() {
        listBox.removeAllViews();
        if (points.isEmpty()) {
          TextView empty = new TextView(a);
          empty.setText("还没有点位\n点「添加点位」开始录制");
          empty.setTextSize(12);
          empty.setTextColor(Color.parseColor("#94A3B8"));
          empty.setGravity(17);
          empty.setPadding(0, dp(a, 18), 0, dp(a, 18));
          listBox.addView(empty);
          return;
        }
        for (int i = 0; i < points.size(); i++) {
          final int idx = i;
          int[] p = points.get(i);
          LinearLayout row = new LinearLayout(a);
          row.setGravity(17);
          row.setPadding(dp(a, 10), dp(a, 6), dp(a, 6), dp(a, 6));
          GradientDrawable bg = new GradientDrawable();
          bg.setColor(Color.parseColor("#F8FAFC"));
          bg.setCornerRadius(dp(a, 12));
          bg.setStroke(dp(a, 1), Color.parseColor("#E2E8F0"));
          row.setBackground(bg);

          TextView label = new TextView(a);
          label.setText((i + 1) + ".  (" + p[0] + ", " + p[1] + ")");
          label.setTextSize(13);
          label.setTextColor(Color.parseColor("#334155"));
          row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
          row.addView(iconButton(a, "↑", new View.OnClickListener() {
            public void onClick(View v) {
              if (idx <= 0) return;
              int[] t = points.get(idx - 1);
              points.set(idx - 1, points.get(idx));
              points.set(idx, t);
              save.run();
              rebuild[0].run();
            }
          }));
          row.addView(iconButton(a, "↓", new View.OnClickListener() {
            public void onClick(View v) {
              if (idx >= points.size() - 1) return;
              int[] t = points.get(idx + 1);
              points.set(idx + 1, points.get(idx));
              points.set(idx, t);
              save.run();
              rebuild[0].run();
            }
          }));
          row.addView(iconButton(a, "✕", new View.OnClickListener() {
            public void onClick(View v) {
              if (idx >= 0 && idx < points.size()) points.remove(idx);
              save.run();
              rebuild[0].run();
            }
          }));
          LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
          rlp.topMargin = dp(a, 6);
          listBox.addView(row, rlp);
        }
      }
    };

    LinearLayout addRow = new LinearLayout(a);
    addRow.setPadding(0, dp(a, 10), 0, 0);
    Button add = new Button(a);
    add.setText("＋ 添加点位");
    add.setAllCaps(false);
    add.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (points.size() >= MAX_POINTS) {
          Toast.makeText(a, "最多 " + MAX_POINTS + " 个点位", Toast.LENGTH_SHORT).show();
          return;
        }
        if (dialogRef[0] != null) dialogRef[0].hide();
        ClickPointPicker.start(a, new ClickPointPicker.Callback() {
          public void onAdd(int x, int y) {
            if (points.size() >= MAX_POINTS) {
              Toast.makeText(a, "最多 " + MAX_POINTS + " 个点位", Toast.LENGTH_SHORT).show();
              return;
            }
            points.add(new int[] {x, y});
            save.run();
            rebuild[0].run();
          }

          public void onFinish() {
            try {
              if (dialogRef[0] != null && !dialogRef[0].isShowing()) dialogRef[0].show();
            } catch (Throwable ignored) {
            }
          }
        });
      }
    });
    addRow.addView(add, new LinearLayout.LayoutParams(0, -2, 1));
    Button clear = new Button(a);
    clear.setText("清空");
    clear.setAllCaps(false);
    clear.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        points.clear();
        save.run();
        rebuild[0].run();
      }
    });
    addRow.addView(clear);
    box.addView(addRow);

    final TextView msLabel = new TextView(a);
    msLabel.setText("点间间隔：" + savedMs + " ms");
    msLabel.setTextSize(13);
    msLabel.setTypeface(null, 1);
    msLabel.setTextColor(Color.parseColor("#0F172A"));
    msLabel.setPadding(0, dp(a, 14), 0, 0);
    box.addView(msLabel);

    final SeekBar seek = new SeekBar(a);
    seek.setMax(1999);
    seek.setProgress(Math.max(0, Math.min(1999, savedMs - 1)));
    box.addView(seek);
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        currentMs[0] = 1 + progress;
        msLabel.setText("点间间隔：" + currentMs[0] + " ms");
      }
      public void onStartTrackingTouch(SeekBar bar) {}
      public void onStopTrackingTouch(SeekBar bar) {}
    });

    TextView repeatLabel = new TextView(a);
    repeatLabel.setText("重复轮数（0 = 无限）");
    repeatLabel.setTextSize(12);
    repeatLabel.setTextColor(Color.parseColor("#64748B"));
    repeatLabel.setPadding(0, dp(a, 8), 0, 0);
    box.addView(repeatLabel);
    final EditText repeatEdit = new EditText(a);
    repeatEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
    repeatEdit.setText(String.valueOf(savedRepeat));
    repeatEdit.setTextSize(15);
    box.addView(repeatEdit);

    ScrollView sv = new ScrollView(a);
    sv.setFillViewport(false);
    sv.addView(box);

    final AlertDialog dialog = new AlertDialog.Builder(a)
        .setTitle("🎯 " + scheme.name)
        .setView(sv)
        .setNegativeButton("关闭", null)
        .setNeutralButton("停止", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            ClickPointPicker.stop();
            ClickSequenceOverlay.stop();
          }
        })
        .setPositiveButton("运行", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            if (points.isEmpty()) {
              Toast.makeText(a, "先添加至少一个点位", Toast.LENGTH_SHORT).show();
              return;
            }
            int repeat = 0;
            try {
              repeat = Math.max(0, Integer.parseInt(repeatEdit.getText().toString().trim()));
            } catch (Throwable ignored) {
            }
            repeatValue[0] = repeat;
            ClickSchemeStore.setActive(a, scheme.id);
            save.run();
            ClickPointPicker.stop();
            ClickSequenceOverlay.start(a, points, currentMs[0], repeat);
          }
        }).create();
    dialogRef[0] = dialog;
    dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
      public void onDismiss(DialogInterface d) {
        try {
          repeatValue[0] = Math.max(0, Integer.parseInt(repeatEdit.getText().toString().trim()));
        } catch (Throwable ignored) {
        }
        save.run();
        ClickPointPicker.stop();
      }
    });
    dialog.show();
    rebuild[0].run();
  }

  private static TextView iconButton(Activity a, String text, View.OnClickListener l) {
    TextView v = new TextView(a);
    v.setText(text);
    v.setTextSize(16);
    v.setTextColor(Color.parseColor("#475569"));
    v.setGravity(17);
    v.setPadding(dp(a, 9), dp(a, 4), dp(a, 9), dp(a, 4));
    v.setOnClickListener(l);
    return v;
  }

  private static String encode(List<int[]> pts) {
    StringBuilder sb = new StringBuilder();
    for (int[] p : pts) {
      if (p == null || p.length < 2) continue;
      if (sb.length() > 0) sb.append(';');
      sb.append(p[0]).append(',').append(p[1]);
    }
    return sb.toString();
  }

  private static List<int[]> decode(String s) {
    List<int[]> out = new ArrayList<>();
    if (s == null || s.trim().isEmpty()) return out;
    String[] parts = s.split(";");
    for (String part : parts) {
      String[] xy = part.split(",");
      if (xy.length != 2) continue;
      try {
        int x = Integer.parseInt(xy[0].trim());
        int y = Integer.parseInt(xy[1].trim());
        out.add(new int[] {x, y});
        if (out.size() >= MAX_POINTS) break;
      } catch (Throwable ignored) {
      }
    }
    return out;
  }

  private static int dp(Activity a, int v) {
    return Math.round(v * a.getResources().getDisplayMetrics().density);
  }
}
