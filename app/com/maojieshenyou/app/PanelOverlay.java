package com.maojieshenyou.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

/** v5.15：完全沿用旧面板白卡网格布局，额外加多选与反制模式 */
public final class PanelOverlay {
  private static View current;
  private static volatile Runnable currentLoad;
  private static volatile int panelLoadGen = 0;
  private static final List<TextView> CHECKS = new ArrayList<>();
  private static Context suppressCtx;
  private static volatile boolean suppressBusy = false;
  private static volatile boolean fastBusy = false;
  private static volatile String lastKillFg = null;
  private static final Handler SUPPRESS = new Handler(Looper.getMainLooper());
  private static final java.util.Set<String> DISABLED_BY_PANEL = new java.util.HashSet<>();

  /** v11.2：0.5 秒一轮，只打最上方应用（连续强杀 6 次），保证锁机类应用起不来。 */
  private static final Runnable FAST_RUN =
      new Runnable() {
        @Override
        public void run() {
          final Context c = suppressCtx;
          if (c == null || current == null) return;
          if (DefenseMode.get(c) == DefenseMode.A11Y) {
            String t = panelTarget;
            boolean targetOk = t != null && !t.equals(c.getPackageName());
            if (targetOk) {
              try { targetOk = !Whitelist.isProtected(c, t); } catch (Throwable ignored) {}
            }
            if (targetOk) {
              try {
                LockKillerService svc = LockKillerService.instance;
                if (svc != null) svc.performGlobalActionHome();
              } catch (Throwable ignored) {}
            }
            fastBusy = false;
            SUPPRESS.postDelayed(this, 500L);
            return;
          }
          if (fastBusy) {
            SUPPRESS.postDelayed(this, 500L);
            return;
          }
          fastBusy = true;
          Bg.runOrNewThread(
              "panel-fast",
              new Runnable() {
                @Override
                public void run() {
                  try {
                    String fg = panelTarget;
                    if (fg == null) fg = LockKillerService.currentAppForeground();
                    if (fg != null && fg.equals(c.getPackageName())) fg = panelTarget;
                    if (fg != null && !Whitelist.isProtected(c, fg)) {
                      // 不再单独做前台 6 连杀：panelStrike 会一次批量强杀所有非白名单应用（含前台），
                      // 省掉每轮 ~0.9s 的重复单目标强杀，清场更快更狠。
                      if (!fg.equals(lastKillFg)) {
                        lastKillFg = fg;
                        LockKillerService.addLog("持续强杀：前台 " + fg + "（本轮清场包含）");
                      }
                      // 锁机类应用光殺不够：面板期间直接 disable-user，关面板再恢复
                      boolean lockLike =
                          fg.toLowerCase().contains("lock")
                              || fg.toLowerCase().contains("suo")
                              || fg.contains("锁")
                              || VirusDb.isKnownVirus(fg);
                      if (lockLike && !DISABLED_BY_PANEL.contains(fg)) {
                        DISABLED_BY_PANEL.add(fg);
                        boolean autoMode = DefenseMode.canAutoUninstall(c);
                        boolean dailySafe =
                            Risks.isDailyProtected(c, fg)
                                || Whitelist.isProtected(c, fg)
                                || Whitelist.isScreenRecorder(fg);
                        if (autoMode && !dailySafe) {
                          LockKillerService.addLog("持续强杀：神罚引擎识别锁机应用 " + fg);
                          PunishEngine.autoPunish(c, fg, "panel");
                        } else {
                          SelfGuard.disableForPanel(c, fg);
                          LockKillerService.addLog("持续强杀：已停用锁机应用 " + fg);
                        }
                      }
                    }
                    // 合并原 SUPPRESS_RUN：面板期间同时清理高风险应用与冻结自启项，只保留一条 500ms 回路
                    int n = 0;
                    try { n = SelfGuard.panelStrike(c); } catch (Throwable ignored) {}
                    if (!firstKillLogged) {
                      firstKillLogged = true;
                      LockKillerService.addLog("面板预清场（后台）：" + n + " 个");
                    }
                    try { SelfGuard.enforceFrozen(c); } catch (Throwable ignored) {}
                  } catch (Throwable ignored) {
                  } finally {
                    fastBusy = false;
                    SUPPRESS.postDelayed(FAST_RUN, 500L);
                  }
                }
              });
        }
      };

  private static final Runnable SUPPRESS_RUN =
      new Runnable() {
        @Override
        public void run() {
          final Context c = suppressCtx;
          if (c == null || current == null) return;
          if (DefenseMode.get(c) == DefenseMode.A11Y) {
            SUPPRESS.postDelayed(this, 1000L);
            return;
          }
          if (!suppressBusy) {
            suppressBusy = true;
            Bg.run(
                    new Runnable() {
                      public void run() {
                        try {
                          // v11.2：先把最上方应用连续强杀，再对所有非白名单应用连杀（含后台服务）
                          String fg = panelTarget;
                          if (fg == null) fg = LockKillerService.currentAppForeground();
                          if (fg != null && fg.equals(c.getPackageName())) fg = panelTarget;
                          // panelStrike 已一次性清掉所有非白名单应用（含前台），不再单独重复杀前台
                          if (fg != null && !Whitelist.isProtected(c, fg)) {
                            if (!fg.equals(lastKillFg)) {
                              lastKillFg = fg;
                              LockKillerService.addLog("持续强杀：前台 " + fg + "（本轮清场包含）");
                            }
                          } else {
                            lastKillFg = null;
                          }
                          int n = SelfGuard.panelStrike(c);
                          if (!firstKillLogged) {
                            firstKillLogged = true;
                            LockKillerService.addLog("面板预清场（后台）：" + n + " 个");
                          }
                          SelfGuard.enforceFrozen(c);
                        } catch (Throwable ignored) {
                        }
                        suppressBusy = false;
                      }
                    });
          }
          SUPPRESS.postDelayed(this, 500L);
        }
      };

  private static void vibrateFeedback(Context c) {
    try {
      Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
      if (v == null || !v.hasVibrator()) return;
      if (Build.VERSION.SDK_INT >= 26) {
        v.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE));
      } else {
        v.vibrate(45L);
      }
    } catch (Throwable ignored) {
    }
  }

  /** v11.3：面板打开后前台就是我们自己，必须记住"面板前的目标" */
  private static volatile String panelTarget = null;
  private static volatile boolean firstKillLogged = false;
  private static volatile String lastRenderedSig = null;

  private static volatile long lastShowAt = 0L;

  private static void startSuppress(Context c) {
    stopSuppress();
    try {
      String fg = LockKillerService.currentAppForeground();
      if (fg == null || fg.equals(c.getPackageName())) {
        fg = LockKillerService.getPanelTargetFallback();
      }
      if (fg != null && !fg.equals(c.getPackageName())) {
        boolean skip = false;
        try {
          android.content.pm.ApplicationInfo ai =
              c.getPackageManager().getApplicationInfo(fg, 0);
          skip = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable ignored) {}
        String low = fg.toLowerCase();
        if (low.contains("systemui") || low.contains("launcher") || low.contains("inputmethod")) {
          skip = true;
        }
        try {
          if (Whitelist.isProtected(c, fg)) skip = true;
        } catch (Throwable ignored) {}
        if (skip) {
          LockKillerService.addLog(
              (DefenseMode.get(c) == DefenseMode.A11Y ? "切后台跳过" : "持续强杀跳过")
                  + "系统/桌面/输入法/白名单: " + fg);
        } else {
          panelTarget = fg;
          LockKillerService.addLog(
              (DefenseMode.get(c) == DefenseMode.A11Y ? "切后台目标: " : "持续强杀目标: ") + fg);
        }
      }
    } catch (Throwable ignored) {
    }
    suppressCtx = c.getApplicationContext();
    firstKillLogged = false;
    // 首屏列表先出，再启动清场：延迟 300ms，只保留一条 FAST_RUN 回路，避免开面板瞬间 root 风暴卡 UI
    SUPPRESS.postDelayed(FAST_RUN, 300L);
  }

  private static void stopSuppress() {
    SUPPRESS.removeCallbacks(SUPPRESS_RUN);
    SUPPRESS.removeCallbacks(FAST_RUN);
    Context c = suppressCtx;
    if (c != null) {
      synchronized (DISABLED_BY_PANEL) {
        for (String p : new java.util.ArrayList<>(DISABLED_BY_PANEL)) {
          try {
            SelfGuard.enableAfterPanel(c, p);
          } catch (Throwable ignored) {
          }
        }
      }
    }
    synchronized (DISABLED_BY_PANEL) { DISABLED_BY_PANEL.clear(); }
    panelTarget = null;
    suppressCtx = null;
    suppressBusy = false;
    fastBusy = false;
  }
  private PanelOverlay() {}

  private static int dp(Context c, int v) {
    return (int) (v * c.getResources().getDisplayMetrics().density);
  }

  /** 系统栏实际高度，避免标题被状态栏压住 */
  private static int sysBar(Context c, String name, int fallbackDp) {
    try {
      int id = c.getResources().getIdentifier(name, "dimen", "android");
      if (id > 0) {
        int px = c.getResources().getDimensionPixelSize(id);
        if (px > 0) return px + dp(c, 4);
      }
    } catch (Throwable ignored) {
    }
    return dp(c, fallbackDp);
  }

  /** v11.3：入口统一走悬浮窗（应用内面板已回退，仅保留代码备用） */
  /** v11.3：真实是否显示（current 被系统移除后不能再算"打开"） */
  public static void close(Context c) {
    try {
      stopSuppress();
      if (current != null) {
        WindowManager wm =
            (WindowManager) current.getContext().getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) wm.removeViewImmediate(current);
      }
    } catch (Throwable ignored) {}
    current = null;
    currentLoad = null;
    panelLoadGen++;
  }

  public static void refreshIfOpen() {
    try {
      if (!isOpen()) return;
      Runnable r = currentLoad;
      if (r != null) r.run();
    } catch (Throwable ignored) {
    }
  }

  public static boolean isOpen() {
    try {
      return current != null && current.isAttachedToWindow();
    } catch (Throwable t) {
      return false;
    }
  }

  public static void openInApp(Context c) {
    show(c);
  }

  private static long panelOpenAt = 0L;

  public static void show(final Context c) {
    panelOpenAt = System.currentTimeMillis();
    // v11.3：防抖——摇一摇/按键可能双通道触发；已展开或 1.2 秒内刚开过就不再重建
    try {
      long nowS = System.currentTimeMillis();
      if (isOpen() || nowS - lastShowAt < 1200L) return;
      lastShowAt = nowS;
    } catch (Throwable ignored) {
    }
    // v11.3：3 轮强杀放到后台线程，杀完再挂面板（避免主线程 ANR）
    // 面板挂载不依赖线程池：点击后立刻进入主线程队列
    try {
      new android.os.Handler(android.os.Looper.getMainLooper())
          .post(new Runnable() { public void run() { attachPanel(c); } });
    } catch (Throwable ignored) {}
    if (DefenseMode.get(c) == DefenseMode.A11Y) {
      try {
        LockKillerService svc = LockKillerService.instance;
        if (svc != null) svc.performGlobalActionHome();
      } catch (Throwable ignored) {}
    }
    // v18.6：不再在 show() 里同步/并发跑两轮全量强杀（曾把主线程/CPU 拖住，导致列表 1~2 秒才出来）。
    // 首屏先同步渲染缓存列表，清场由 startSuppress 的 FAST_RUN 在 300ms 后单轮启动。
  }

  private static String panelSubtitle(Context c) {
    return DefenseMode.get(c) == DefenseMode.A11Y
        ? "面板开启期间持续将应用切到后台：只处理非白名单应用"
        : "面板开启期间持续强杀：只处理非白名单应用";
  }

  private static void attachPanel(final Context c) {
    try {
      if (!LockKillerService.overlayAllowed(c)) {
        Toast.makeText(c, "没有悬浮窗权限；Root/无线 ADB 会自动授权", Toast.LENGTH_LONG).show();
        return;
      }
      final WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
      if (wm == null) return;
      if (current != null) {
        try { wm.removeViewImmediate(current); } catch (Throwable ignored) {}
        current = null;
      }
      LockKillerService.stopOverlaySuppress();
      CHECKS.clear();
      final Context app = c.getApplicationContext();
      final Handler ui = new Handler(Looper.getMainLooper());
      final long panelStart = System.currentTimeMillis();

      // 旧版软件内处置面板的视觉：浅蓝底、单列列表，不采用四列白卡网格。
      final LinearLayout root = new LinearLayout(c);
      root.setOrientation(LinearLayout.VERTICAL);
      root.setBackgroundColor(Color.parseColor("#EEF5FF"));
      // 让窗口自己处理系统栏 insets，避免 overlay 被系统避让一次、这里又手动 padding 一次。
      root.setPadding(0, 0, 0, 0);
      root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
        @Override
        public android.view.WindowInsets onApplyWindowInsets(
            View v, android.view.WindowInsets insets) {
          int top = 0;
          int bottom = 0;
          try {
            if (Build.VERSION.SDK_INT >= 30) {
              android.graphics.Insets i =
                  insets.getInsets(android.view.WindowInsets.Type.systemBars());
              top = i.top;
              bottom = i.bottom;
            } else {
              top = insets.getSystemWindowInsetTop();
              bottom = insets.getSystemWindowInsetBottom();
            }
          } catch (Throwable ignored) {
          }
          v.setPadding(0, top, 0, bottom);
          return insets;
        }
      });

      final LinearLayout card = new LinearLayout(c);
      card.setOrientation(LinearLayout.VERTICAL);
      card.setBackgroundColor(Color.TRANSPARENT);
      card.setPadding(dp(c, 12), dp(c, 4), dp(c, 12), dp(c, 4));

      final TextView title = new TextView(c);
      title.setText("神游安全 · 处置面板");
      title.setTextSize(18);
      title.setTypeface(null, 1);
      title.setTextColor(Color.parseColor("#0F172A"));
      title.setPadding(0, 0, 0, dp(c, 4));
      card.addView(title);

      final TextView sub = new TextView(c);
      sub.setText(panelSubtitle(c));
      sub.setTextSize(11);
      sub.setTextColor(Color.parseColor("#64748B"));
      sub.setPadding(0, 0, 0, dp(c, 10));
      card.addView(sub);

      final TextView notice = new TextView(c);
      notice.setTextSize(12);
      notice.setTextColor(Color.parseColor("#B45309"));
      notice.setGravity(Gravity.CENTER);
      notice.setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6));
      notice.setBackgroundColor(Color.parseColor("#FFF3CD"));
      notice.setVisibility(View.GONE);
      card.addView(notice, new LinearLayout.LayoutParams(-1, -2));
      final Runnable clearNotice = new Runnable() {
        @Override public void run() { notice.setVisibility(View.GONE); }
      };

      final ScrollView scroll = new ScrollView(c);
      final LinearLayout list = new LinearLayout(c);
      list.setOrientation(LinearLayout.VERTICAL);
      try {
        TextView loading = new TextView(c);
        loading.setText("正在加载应用列表…");
        loading.setTextSize(12);
        loading.setTextColor(Color.parseColor("#94A3B8"));
        loading.setPadding(dp(c, 8), dp(c, 12), dp(c, 8), dp(c, 12));
        list.addView(loading);
      } catch (Throwable ignored) {}
      scroll.addView(list);
      card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

      Button refresh = new Button(c);
      refresh.setText("刷新");
      Button whitelist = new Button(c);
      whitelist.setText("白名单管理（勾选后批量加入）");
      Button dispose = new Button(c);
      dispose.setText("立即处置（勾选或全部）");
      dispose.setTextColor(Color.parseColor("#C62828"));
      Button close = new Button(c);
      close.setText("关闭");
      card.addView(refresh, new LinearLayout.LayoutParams(-1, dp(c, 46)));
      card.addView(whitelist, new LinearLayout.LayoutParams(-1, dp(c, 46)));
      card.addView(dispose, new LinearLayout.LayoutParams(-1, dp(c, 46)));
      card.addView(close, new LinearLayout.LayoutParams(-1, dp(c, 46)));

      root.addView(card, new LinearLayout.LayoutParams(-1, -1));
      current = root;
      WindowManager.LayoutParams lp =
          new WindowManager.LayoutParams(
              -1,
              -1,
              Build.VERSION.SDK_INT >= 26
                  ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                  : WindowManager.LayoutParams.TYPE_PHONE,
              WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                  | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                  | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
              -3);
      // Android 11+ 会默认给 overlay 预留系统栏安全区；目标 SDK 33 时 NO_LIMITS 也会被忽略。
      // 这里关闭系统自动 fit，再通过上面的 insets listener 只处理一次安全区。
      if (Build.VERSION.SDK_INT >= 30) {
        lp.setFitInsetsTypes(0);
        lp.setFitInsetsSides(0);
      }
      if (Build.VERSION.SDK_INT >= 28) {
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
      }
      wm.addView(root, lp);
      try {
        root.requestApplyInsets();
      } catch (Throwable ignored) {
      }
      vibrateFeedback(c);
      // load 在 startSuppress 之前：保证首屏列表先渲染/入队，再启动 300ms 后的清场回路
      final Runnable load =
          new Runnable() {
            public void run() {
              final int gen = ++panelLoadGen;
              final LockKillerService svc = LockKillerService.instance;
              // 首屏：主线程只读缓存（内存/3.7KB 磁盘文件），立刻渲染列表，不等 PackageManager
              List<LockKillerService.Entry> first = null;
              try {
                first = svc != null ? svc.peekEntries() : LockKillerService.readEntryCache(app);
              } catch (Throwable ignored) {
              }
              if (first != null && !first.isEmpty()) {
                renderPanelRows(c, ui, list, sub, first, gen, panelStart, true);
              }
              // 后台刷新：真正扫描包列表/风险；耗时再长也不挡住首屏
              Bg.runOrNewThread(
                  "panel-load-fresh",
                  new Runnable() {
                    public void run() {
                      try { ShellGate.refreshAllow(c); } catch (Throwable ignored) {}
                      List<LockKillerService.Entry> fresh = null;
                      try {
                        fresh =
                            svc != null
                                ? svc.collectEntriesFreshForced()
                                : LockKillerService.collectAllFresh(app);
                      } catch (Throwable ignored) {
                      }
                      if (fresh != null) {
                        renderPanelRows(c, ui, list, sub, fresh, gen, panelStart, false);
                      } else if (gen == panelLoadGen) {
                        ui.post(
                            new Runnable() {
                              public void run() {
                                if (gen == panelLoadGen) sub.setText("应用列表读取失败，请点刷新重试");
                              }
                            });
                      }
                    }
                  });
            }
          };
      currentLoad = load;

      refresh.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { load.run(); }
      });
      whitelist.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) {
          final List<String> pkgs = selected();
          if (pkgs.isEmpty()) {
            try {
              close(c);
              android.content.Intent it = new android.content.Intent(c, WhitelistActivity.class);
              it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
              c.startActivity(it);
            } catch (Throwable t) {
              notice.setText("打开白名单失败: " + t);
              notice.setVisibility(View.VISIBLE);
              ui.removeCallbacks(clearNotice);
              ui.postDelayed(clearNotice, 2500L);
            }
          } else {
            for (String p : pkgs) Whitelist.addUser(c, p);
            notice.setText("已加入白名单 " + pkgs.size() + " 个");
            notice.setVisibility(View.VISIBLE);
            ui.removeCallbacks(clearNotice);
            ui.postDelayed(clearNotice, 2500L);
            load.run();
          }
        }
      });
      dispose.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) {
          final List<String> pkgs = selected();
          if (pkgs.isEmpty()) {
            notice.setText("没有勾选的应用");
            notice.setVisibility(View.VISIBLE);
            ui.removeCallbacks(clearNotice);
            ui.postDelayed(clearNotice, 2500L);
            return;
          }
          if (pkgs.size() == 1) showActionDialog(c, pkgs.get(0));
          else showBulkActionDialog(c, pkgs);
        }
      });
      close.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) {
          stopSuppress();
          try { wm.removeViewImmediate(root); } catch (Throwable ignored) {}
          current = null;
          CHECKS.clear();
          lastRenderedSig = null;
          ui.removeCallbacks(clearNotice);
          LockKillerService.stopOverlaySuppress();
        }
      });
      load.run();
      startSuppress(c);
    } catch (Throwable t) {
      Toast.makeText(c, "面板失败: " + t, Toast.LENGTH_LONG).show();
    }
  }

  /** 旧面板单列样式 + 高危权限角标 + 多选勾。 */
  private static View makeRow(final Context c, final LockKillerService.Entry entry) {
    LinearLayout row = new LinearLayout(c);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(c, 6), dp(c, 8), dp(c, 6), dp(c, 8));
    boolean risk = entry.accessibility || entry.score > 0;

    TextView cb = new TextView(c);
    cb.setTag(entry.pkg);
    cb.setText("☐");
    cb.setTextSize(18);
    cb.setTextColor(Color.parseColor("#1565C0"));
    cb.setGravity(Gravity.CENTER);
    row.addView(cb, new LinearLayout.LayoutParams(dp(c, 28), dp(c, 36)));

    TextView tv = new TextView(c);
    String badges = Risks.badges(entry.root, entry.shizuku, entry.accessibility,
        entry.overlay, entry.accOn, entry.settingWriter);
    tv.setText(entry.label + "\n" + entry.pkg + (badges.isEmpty() ? "" : "\n" + badges));
    tv.setTextSize(13);
    tv.setTextColor(risk ? Color.parseColor("#C62828") : Color.parseColor("#1E293B"));
    tv.setPadding(dp(c, 8), 0, 0, 0);
    tv.setMaxLines(4);
    tv.setEllipsize(TextUtils.TruncateAt.END);
    row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));

    CHECKS.add(cb);
    row.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        cb.setText("☑".equals(cb.getText().toString()) ? "☐" : "☑");
      }
    });
    row.setOnLongClickListener(new View.OnLongClickListener() {
      @Override public boolean onLongClick(View v) {
        showActionDialog(c, entry.pkg);
        return true;
      }
    });
    return row;
  }

  private static final android.util.LruCache<String, Drawable> ICON_CACHE =
      new android.util.LruCache<>(80);

  /** 面板只列高危应用；同名应用成组同步列出，避免同名克隆杀不干净。 */
  private static String labelKey(LockKillerService.Entry e) {
    String s = e == null || e.label == null ? "" : e.label.trim();
    if (s.isEmpty() && e != null) s = e.pkg;
    return s.toLowerCase(java.util.Locale.ROOT);
  }

  private static void renderPanelRows(
      final Context c,
      final Handler ui,
      final LinearLayout list,
      final TextView sub,
      final List<LockKillerService.Entry> raw,
      final int gen,
      final long panelStart,
      final boolean firstPhase) {
    final List<LockKillerService.Entry> targets = selectHighRiskWithSameName(c, raw);
    final StringBuilder sigB = new StringBuilder();
    for (LockKillerService.Entry e : targets) {
      sigB.append(e.pkg).append(':').append(e.accessibility ? '1' : '0').append(e.score).append(':')
          .append(e.accOn ? '1' : '0').append(e.overlay ? '1' : '0').append('|');
    }
    final String sig = sigB.toString();
    final boolean sameAsBefore = !firstPhase && sig.equals(lastRenderedSig);
    ui.post(
        new Runnable() {
          public void run() {
            if (gen != panelLoadGen) return;
            try {
              if (sameAsBefore) {
                long now = System.currentTimeMillis();
                LockKillerService.addLog(
                    "面板后台刷新完成：" + (now - panelStart) + "ms · " + targets.size() + " 个（列表无变化，未重绘）");
                return;
              }
              lastRenderedSig = sig;
              list.removeAllViews();
              CHECKS.clear();
              sub.setText(panelSubtitle(c) + " · 共 " + targets.size() + " 个");
              for (LockKillerService.Entry e : targets) {
                list.addView(makeRow(c, e), new LinearLayout.LayoutParams(-1, -2));
              }
              long now = System.currentTimeMillis();
              if (firstPhase) {
                LockKillerService.addLog("面板展开耗时：" + (now - panelStart) + "ms");
              } else {
                LockKillerService.addLog(
                    "面板刷新耗时：" + (now - panelStart) + "ms · " + targets.size() + " 个");
              }
            } catch (Throwable ignored) {
            }
          }
        });
  }

  private static List<LockKillerService.Entry> selectHighRiskWithSameName(
      Context c, List<LockKillerService.Entry> list) {
    Set<String> allow = new HashSet<>(Whitelist.userWhitelist(c));
    for (String s : Whitelist.ESSENTIALS) allow.add(s);
    allow.add(c.getPackageName());
    List<LockKillerService.Entry> visible = new ArrayList<>();
    if (list != null) {
      for (LockKillerService.Entry e : list) {
        if (e != null && !allow.contains(e.pkg)) visible.add(e);
      }
    }
    Set<String> riskKeys = new HashSet<>();
    for (LockKillerService.Entry e : visible) {
      if (e.accessibility || e.score > 0) riskKeys.add(labelKey(e));
    }
    List<LockKillerService.Entry> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    // 高危优先
    for (LockKillerService.Entry e : visible) {
      if ((e.accessibility || e.score > 0) && seen.add(e.pkg)) out.add(e);
    }
    // 同名应用同步（防杀不干净）
    for (LockKillerService.Entry e : visible) {
      if (!seen.contains(e.pkg) && riskKeys.contains(labelKey(e)) && seen.add(e.pkg)) out.add(e);
    }
    // 其余普通应用也全部保留，避免漏杀和列表太空
    for (LockKillerService.Entry e : visible) {
      if (seen.add(e.pkg)) out.add(e);
    }
    return out;
  }

  private static View makeCell(final Context c, final LockKillerService.Entry entry) {
    FrameLayout cell = new FrameLayout(c);
    boolean risk = entry.accessibility || entry.score > 0;
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(dp(c, 10));
    bg.setColor(Color.parseColor(risk ? "#FFEBEE" : "#F7F7F7"));
    bg.setStroke(
        dp(c, risk ? 2 : 1),
        Color.parseColor(risk ? (entry.accessibility ? "#C62828" : "#EF9A9A") : "#E0E0E0"));
    cell.setBackground(bg);

    LinearLayout content = new LinearLayout(c);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setGravity(Gravity.CENTER);
    content.setPadding(dp(c, 2), dp(c, 2), dp(c, 2), dp(c, 2));
    TextView label = new TextView(c);
    label.setText(entry.label);
    label.setTextSize(7);
    label.setMaxLines(1);
    label.setEllipsize(TextUtils.TruncateAt.END);
    label.setGravity(Gravity.CENTER);
    label.setTextColor(risk ? Color.parseColor("#C62828") : Color.parseColor("#333333"));
    content.addView(label);
    String badges =
        Risks.badges(
            entry.root,
            entry.shizuku,
            entry.accessibility,
            entry.overlay,
            entry.accOn,
            entry.settingWriter);
    if (!badges.isEmpty() && risk) {
      TextView b = new TextView(c);
      b.setText(badges.replace(" ", ""));
      b.setTextSize(6);
      b.setMaxLines(1);
      b.setEllipsize(TextUtils.TruncateAt.END);
      b.setTextColor(Color.parseColor("#C62828"));
      b.setGravity(Gravity.CENTER);
      content.addView(b);
    }
    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-1, -1);
    cell.addView(content, flp);

    TextView cb = new TextView(c);
    cb.setTag(entry.pkg);
    cb.setText("☐");
    cb.setTextSize(14);
    cb.setTextColor(Color.parseColor("#1565C0"));
    cb.setGravity(Gravity.CENTER);
    cb.setPadding(0, 0, 0, 0);
    CHECKS.add(cb);
    FrameLayout.LayoutParams clp =
        new FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.TOP | Gravity.END);
    clp.setMargins(0, dp(c, 2), dp(c, 2), 0);
    cell.addView(cb, clp);
    cell.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View v) {
            cb.setText("☑".equals(cb.getText().toString()) ? "☐" : "☑");
          }
        });
    cell.setOnLongClickListener(
        new View.OnLongClickListener() {
          @Override
          public boolean onLongClick(View v) {
            showActionDialog(c, entry.pkg);
            return true;
          }
        });
    return cell;
  }

  private static void showOverlayDialog(android.app.AlertDialog dlg) {
    try {
      if (dlg.getWindow() != null) {
        dlg.getWindow()
            .setType(
                android.os.Build.VERSION.SDK_INT >= 26
                    ? android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : android.view.WindowManager.LayoutParams.TYPE_PHONE);
      }
    } catch (Throwable ignored) {
    }
    try {
      dlg.show();
    } catch (Throwable ignored) {
    }
  }

  private static String labelOf(Context c, String pkg) {
    try {
      return c.getPackageManager()
          .getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))
          .toString();
    } catch (Throwable t) {
      return pkg;
    }
  }

  private static void showActionDialog(final Context c, final String pkg) {
    final String[] items =
        DefenseMode.get(c) == DefenseMode.A11Y
            ? new String[] {"强制停止", "卸载"}
            : new String[] {"强杀", "冻结", "卸载"};
    android.app.AlertDialog dlg =
        new android.app.AlertDialog.Builder(c)
            .setTitle(labelOf(c, pkg) + "\n" + pkg)
            .setItems(
                items,
                new android.content.DialogInterface.OnClickListener() {
                  @Override
                  public void onClick(android.content.DialogInterface d, int which) {
                    performAction(c, pkg, which);
                  }
                })
            .create();
    showOverlayDialog(dlg);
  }

  private static void showBulkActionDialog(final Context c, final List<String> pkgs) {
    final String[] items =
        DefenseMode.get(c) == DefenseMode.A11Y
            ? new String[] {"强制停止", "卸载"}
            : new String[] {"强杀", "冻结", "卸载"};
    android.app.AlertDialog dlg =
        new android.app.AlertDialog.Builder(c)
            .setTitle("立即处置 · " + pkgs.size() + " 个应用")
            .setItems(
                items,
                new android.content.DialogInterface.OnClickListener() {
                  @Override
                  public void onClick(android.content.DialogInterface d, int which) {
                    for (String p : pkgs) performAction(c, p, which);
                  }
                })
            .create();
    showOverlayDialog(dlg);
  }

  private static void performAction(final Context c, final String pkg, int which) {
    // 面板是全屏悬浮层，执行系统卸载/强制停止前必须先收起，否则会挡住无障碍代点。
    try { close(c); } catch (Throwable ignored) {}
    boolean yun = DefenseMode.get(c) == DefenseMode.A11Y;
    try {
      LockKillerService.addLog("面板动作 which=" + which + " pkg=" + pkg + " yun=" + yun);
    } catch (Throwable ignored) {
    }
    if (yun) {
      if (which == 0) {
        A11yUninstaller.requestForceStop(c, pkg);
        LockKillerService.addLog("面板强制停止(神陨/无障碍): " + pkg);
      } else if (which == 1) {
        UninstallFlow.run(c, pkg, pkg);
      }
      return;
    }
    if (which == 2) { // 卸载：统一流程（正门 → L1 → L2）
      UninstallFlow.run(c, pkg, Whitelist.isProtected(c, pkg) ? pkg : pkg);
      return;
    }
    if (!Shell.available()) {
      if (which == 0) {
        // “强杀”只能强制停止，不能误调用卸载状态机。
        A11yUninstaller.requestForceStop(c, pkg);
        Toast.makeText(c, "纯无障碍：正在强制停止 " + pkg, Toast.LENGTH_SHORT).show();
      } else {
        Toast.makeText(c, "冻结需要 Root/Shizuku/无线ADB", Toast.LENGTH_LONG).show();
      }
      return;
    }
    if (which == 0) { // 强杀：按「处置流程编排」执行（含卸载步骤）
      AppHistory.record(c, pkg, pkg, "强杀");
      LockKillerService.addLog("面板强杀→先极速强杀: " + pkg);
      Bg.run("lk-panel-pipeline", 
              new Runnable() {
                public void run() {
                  try {
                    Shell.run(
                        "am force-stop "
                            + pkg
                            + " 2>/dev/null; for x in $(pidof "
                            + pkg
                            + "); do kill -9 $x 2>/dev/null; done; echo ok");
                  } catch (Throwable ignored) {
                  }
                  try {
                    String out = Actions.runPipeline(c, pkg);
                    LockKillerService.addLog(
                        "面板强杀结果: " + pkg + " " + (out == null ? "" : out.trim()));
                    // v11.3：不再按隐藏开关自动卸载；卸载统一由流程编排/卸载按钮决定
                  } catch (Throwable t) {
                    LockKillerService.addLog("面板强杀异常: " + pkg + " " + t);
                  }
                }
              });
    } else if (which == 1) { // 冻结
      AppHistory.record(c, pkg, pkg, "冻结");
      Bg.run(
              new Runnable() {
                public void run() {
                  Shell.run("pm disable-user " + Platform.userArg() + " '" + pkg + "' 2>/dev/null");
                  try {
                    SelfGuard.markFrozen(c, pkg);
                  } catch (Throwable ignored) {
                  }
                }
              });
    }
  }

  private static List<String> selected() {
    List<String> out = new ArrayList<>();
    for (TextView cb : CHECKS)
      if ("☑".equals(cb.getText().toString()) && cb.getTag() != null)
        out.add(cb.getTag().toString());
    return out;
  }
}
