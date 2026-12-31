package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** 连点方案管理：新建、编辑、置顶、重命名、删除和切换当前方案。 */
final class ClickSchemeManager {
  private ClickSchemeManager() {}

  static void show(final Activity a) {
    if (a == null) return;
    final LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(a, 20), dp(a, 4), dp(a, 20), dp(a, 4));

    TextView tip = new TextView(a);
    tip.setText("每个方案会分别记住自己的点位、顺序、间隔和重复轮数。点方案可进入编辑，点 ⋯ 可置顶或重命名。");
    tip.setTextSize(12);
    tip.setTextColor(Color.parseColor("#64748B"));
    tip.setLineSpacing(dp(a, 2), 1.05f);
    box.addView(tip);

    Button create = new Button(a);
    create.setText("＋ 新建方案");
    create.setAllCaps(false);
    GradientDrawable cb = new GradientDrawable();
    cb.setColor(Color.parseColor("#EFF6FF"));
    cb.setCornerRadius(dp(a, 14));
    cb.setStroke(dp(a, 1), Color.parseColor("#BFDBFE"));
    create.setBackground(cb);
    create.setTextColor(Color.parseColor("#1D4ED8"));
    create.setStateListAnimator(null);
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(a, 44));
    clp.topMargin = dp(a, 10);
    clp.bottomMargin = dp(a, 4);
    box.addView(create, clp);

    final LinearLayout listBox = new LinearLayout(a);
    listBox.setOrientation(LinearLayout.VERTICAL);
    box.addView(listBox);

    final AlertDialog[] dialogRef = new AlertDialog[1];
    final Runnable[] rebuild = new Runnable[1];
    rebuild[0] = new Runnable() {
      public void run() {
        listBox.removeAllViews();
        ClickSchemeStore.Data data = ClickSchemeStore.load(a);
        List<ClickSchemeStore.Scheme> list = ClickSchemeStore.sorted(data);
        if (list.isEmpty()) {
          TextView empty = new TextView(a);
          empty.setText("还没有方案，点上方新建");
          empty.setTextColor(Color.parseColor("#94A3B8"));
          empty.setGravity(17);
          empty.setPadding(0, dp(a, 20), 0, dp(a, 20));
          listBox.addView(empty);
          return;
        }
        for (final ClickSchemeStore.Scheme s : list) {
          LinearLayout row = new LinearLayout(a);
          row.setGravity(17);
          row.setPadding(dp(a, 12), dp(a, 10), dp(a, 6), dp(a, 10));
          GradientDrawable bg = new GradientDrawable();
          bg.setColor(Color.parseColor("#FFFFFF"));
          bg.setCornerRadius(dp(a, 16));
          bg.setStroke(dp(a, 1),
              s.id.equals(data.activeId) ? Color.parseColor("#93C5FD") : Color.parseColor("#E2E8F0"));
          row.setBackground(bg);

          LinearLayout texts = new LinearLayout(a);
          texts.setOrientation(LinearLayout.VERTICAL);
          TextView name = new TextView(a);
          String prefix = (s.pinned ? "📌 " : "") + s.name + (s.id.equals(data.activeId) ? "  · 当前" : "");
          name.setText(prefix);
          name.setTextSize(14);
          name.setTypeface(null, 1);
          name.setTextColor(Color.parseColor("#0F172A"));
          texts.addView(name);
          TextView sub = new TextView(a);
          sub.setText(s.points.size() + " 个点位 · 间隔 " + s.interval + "ms · 重复 "
              + (s.repeat == 0 ? "∞" : String.valueOf(s.repeat)));
          sub.setTextSize(11);
          sub.setTextColor(Color.parseColor("#64748B"));
          texts.addView(sub);
          row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

          TextView more = new TextView(a);
          more.setText("⋯");
          more.setTextSize(22);
          more.setTextColor(Color.parseColor("#64748B"));
          more.setGravity(17);
          more.setPadding(dp(a, 10), dp(a, 4), dp(a, 10), dp(a, 4));
          more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
              showActions(a, s, dialogRef[0], rebuild[0]);
            }
          });
          row.addView(more);

          row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
              ClickSchemeStore.setActive(a, s.id);
              if (dialogRef[0] != null) dialogRef[0].dismiss();
              ClickSequenceEditor.show(a, s.id);
            }
          });
          LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
          rlp.topMargin = dp(a, 6);
          listBox.addView(row, rlp);
        }
      }
    };

    create.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        final int next = ClickSchemeStore.load(a).schemes.size() + 1;
        promptName(a, "新建方案", "方案 " + next, new NameCallback() {
          public void onName(String name) {
            ClickSchemeStore.Scheme s = ClickSchemeStore.create(a, name);
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            ClickSequenceEditor.show(a, s.id);
          }
        });
      }
    });

    ScrollView sv = new ScrollView(a);
    sv.addView(box);
    final AlertDialog dialog = new AlertDialog.Builder(a)
        .setTitle("🎯 连点方案")
        .setView(sv)
        .setNegativeButton("关闭", null)
        .create();
    dialogRef[0] = dialog;
    dialog.show();
    rebuild[0].run();
  }

  private interface NameCallback {
    void onName(String name);
  }

  private static void promptName(
      Activity a, String title, String initial, final NameCallback callback) {
    final EditText edit = new EditText(a);
    edit.setSelectAllOnFocus(true);
    edit.setText(initial);
    edit.setHint("方案名称");
    new AlertDialog.Builder(a)
        .setTitle(title)
        .setView(edit)
        .setNegativeButton("取消", null)
        .setPositiveButton("确定", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            callback.onName(edit.getText().toString());
          }
        })
        .show();
  }

  private static void showActions(
      final Activity a,
      final ClickSchemeStore.Scheme s,
      final AlertDialog manager,
      final Runnable rebuild) {
    final String[] items = {
      s.pinned ? "取消置顶" : "置顶",
      "重命名",
      "设为当前方案",
      "删除方案"
    };
    new AlertDialog.Builder(a)
        .setTitle(s.name)
        .setItems(items, new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            if (which == 0) {
              ClickSchemeStore.togglePin(a, s);
              rebuild.run();
            } else if (which == 1) {
              promptName(a, "重命名方案", s.name, new NameCallback() {
                public void onName(String name) {
                  ClickSchemeStore.rename(a, s, name);
                  rebuild.run();
                }
              });
            } else if (which == 2) {
              ClickSchemeStore.setActive(a, s.id);
              rebuild.run();
            } else if (which == 3) {
              new AlertDialog.Builder(a)
                  .setTitle("删除方案？")
                  .setMessage("将删除「" + s.name + "」及其全部点位。")
                  .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d2, int which2) {
                      if (!ClickSchemeStore.delete(a, s)) {
                        Toast.makeText(a, "至少保留一个方案", Toast.LENGTH_SHORT).show();
                      }
                      rebuild.run();
                    }
                  })
                  .setNegativeButton("取消", null)
                  .show();
            }
          }
        })
        .show();
  }

  private static int dp(Activity a, int v) {
    return Math.round(v * a.getResources().getDisplayMetrics().density);
  }
}
