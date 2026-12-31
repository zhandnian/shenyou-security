package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;
import com.maojieshenyou.app.defense.EvidenceLog;
import java.util.List;

/** v4.37：无 root / 无 Shizuku 时，用无障碍“代点”系统卸载框来卸载病毒。 */
public final class A11yUninstaller {
  private static volatile String pendingPkg;
  public static final Object CLICK_LOCK = new Object();
  private static volatile long pendingAt;
  private static volatile long startedAt;
  private static volatile boolean clicking;
  private static volatile int tries;
  private static volatile boolean retryRunning;
  private static volatile Context pendingCtx;
  private static volatile boolean forceStopOnly;
  private static volatile String lastDonePkg;
  private static volatile int requestGen;
  private static void toast(final Context c, final String msg, final int dur) {
    try {
      if (c == null) return;
      Runnable r = new Runnable() {
        public void run() {
          try { Toast.makeText(c, msg, dur).show(); } catch (Throwable ignored) {}
        }
      };
      if (Looper.myLooper() == Looper.getMainLooper()) r.run();
      else new Handler(Looper.getMainLooper()).post(r);
    } catch (Throwable ignored) {}
  }
  private static final java.util.ArrayDeque<String[]> PENDING_QUEUE = new java.util.ArrayDeque<>();
  private static volatile long lastDoneAt;
  private static final Handler UI = new Handler(Looper.getMainLooper());

  private A11yUninstaller() {}

  public static void request(Context c, String pkg) {
    if (c == null || pkg == null || pkg.isEmpty()) {
      return;
    }
    synchronized (PENDING_QUEUE) {
      if (pendingPkg != null || retryRunning) {
        if (PENDING_QUEUE.size() < 50) PENDING_QUEUE.addLast(new String[] {pkg, "0"});
        return;
      }
    }
    forceStopOnly = false;
    requestGen++;
    lastDonePkg = null; // 强制停止后立即卸载不能被通用去重吞掉
    try { PanelOverlay.close(c); } catch (Throwable ignored) {}
    long now = System.currentTimeMillis();
    // 去重：同一目标已在处理 / 60 秒内刚成功 → 不重复发起（防止自动反打重复触发）
    if (pkg.equals(pendingPkg) && retryRunning && tries < 20 && now - pendingAt < 60000L) {
      return;
    }
    if (pkg.equals(lastDonePkg) && now - lastDoneAt < 60000L) {
      return;
    }
    pendingPkg = pkg;
    pendingCtx = c.getApplicationContext();
    pendingAt = System.currentTimeMillis();
    startedAt = System.currentTimeMillis();
    tries = 0;
    clicking = false;
    retryRunning = false;
    LockKillerService.addLog("A11y请求: " + pkg);
    try {
      c.getPackageManager().getPackageInfo(pkg, 0);
    } catch (Throwable t) {
      // 包管理器可能暂时看不到目标；系统卸载框仍可能可以打开
    }
    try {
      EvidenceLog.action(c, pkg, 1, "开始无障碍代点卸载", "a11y-uninstall-start", true);
    } catch (Throwable ignored) {
    }
    try {
      try {
        LockKillerService svc0 = LockKillerService.instance;
        if (svc0 != null) svc0.closeShield();
      } catch (Throwable ignored) {
      }
      // 神陨模式：桌面隐藏/被隐藏的应用在 ACTION_DELETE 里可能找不到卸载入口，
      // 统一走“设置 → 应用详情”，详情页仍能进入卸载流程。
      if (DefenseMode.get(c) == DefenseMode.A11Y) {
        Intent i =
            new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + pkg));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
        toast(c, "已打开应用详情，无障碍将代点「强行停止/卸载」…", 1);
      } else {
        // 有特权时仍直接拉起系统卸载框，少一步。
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
        toast(c, "已打开系统卸载框，无障碍将代点「卸载/确定」…", 1);
      }
    } catch (Throwable t) {
      try {
        Intent i =
            new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
        toast(c, "已打开应用详情，无障碍将代点「强行停止/卸载」…", 1);
      } catch (Throwable t2) {
        toast(c, "打开卸载界面失败: " + t2, 1);
      }
    }
    startRetry();
  }

  private static void stopOverlayHome() {
    try {
      if (pendingCtx != null) PanelOverlay.close(pendingCtx);
    } catch (Throwable ignored) {}
    try { LockKillerService.stopOverlaySuppress(); } catch (Throwable ignored) {}
  }

  /** 神陨：只打开应用详情并代点“强行停止”，不做卸载。 */
  public static void requestForceStop(Context c, String pkg) {
    if (c == null || pkg == null || pkg.isEmpty()) return;
    synchronized (PENDING_QUEUE) {
      if (pendingPkg != null || retryRunning) {
        if (PENDING_QUEUE.size() < 50) PENDING_QUEUE.addLast(new String[] {pkg, "1"});
        return;
      }
    }
    try { PanelOverlay.close(c); } catch (Throwable ignored) {}
    forceStopOnly = true;
    requestGen++;
    lastDonePkg = null;
    pendingPkg = pkg;
    pendingCtx = c.getApplicationContext();
    pendingAt = System.currentTimeMillis();
    startedAt = System.currentTimeMillis();
    tries = 0;
    clicking = false;
    retryRunning = false;
    try { EvidenceLog.action(c, pkg, 1, "开始无障碍强制停止", "a11y-force-stop-start", true); } catch (Throwable ignored) {}
    try {
      Intent i =
          new Intent(
              Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              Uri.parse("package:" + pkg));
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      c.startActivity(i);
      toast(c, "已打开应用详情，无障碍将代点「强行停止」…", 1);
    } catch (Throwable t) {
      toast(c, "打开应用详情失败: " + t, 1);
      finishCurrent();
      return;
    }
    startRetry();
  }

  private static void finishCurrent() {
    final Context ctx = pendingCtx;
    pendingPkg = null;
    pendingCtx = null;
    retryRunning = false;
    clicking = false;
    tries = 0;
    String[] next = null;
    synchronized (PENDING_QUEUE) { next = PENDING_QUEUE.pollFirst(); }
    if (next != null && ctx != null) {
      if ("1".equals(next[1])) requestForceStop(ctx, next[0]);
      else request(ctx, next[0]);
    }
  }

  private static void startRetry() {
    if (retryRunning) return;
    retryRunning = true;
    UI.postDelayed(
        new Runnable() {
          public void run() {
            if (pendingPkg == null) {
              retryRunning = false;
              return;
            }
            if (tries >= 20) {
              finishCurrent();
              return;
            }
            try {
              // 页面被打断/切走后，重新拉起应用详情页，恢复代点。
              if (tries > 0 && (tries % 5) == 0) {
                Context rc = pendingCtx;
                if (rc != null) {
                  try {
                    Intent again = new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + pendingPkg));
                    again.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    rc.startActivity(again);
                  } catch (Throwable ignored) {}
                }
              }
              LockKillerService svc = LockKillerService.instance;
              if (svc != null) {
                AccessibilityEvent e =
                    AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
                e.setPackageName(
                    forceStopOnly ? "com.android.settings" : "com.miui.packageinstaller");
                handleEvent(svc, e);
              }
            } catch (Throwable ignored) {
            }
            if (pendingPkg != null) UI.postDelayed(this, 450L);
            else retryRunning = false;
          }
        },
        1200L);
  }

  public static void cancel() {
    requestGen++;
    synchronized (PENDING_QUEUE) { PENDING_QUEUE.clear(); }
    pendingPkg = null;
    pendingCtx = null;
    retryRunning = false;
    clicking = false;
    forceStopOnly = false;
    stopOverlayHome();
  }

  public static boolean handleEvent(LockKillerService svc, AccessibilityEvent e) {
    final String pkg = pendingPkg;
    if (pkg == null || svc == null || e == null) {
      return false;
    }
    final int myGen = requestGen;
    if (System.currentTimeMillis() - startedAt > 120000L) {
      try {
        LockKillerService.addLog("无障碍卸载超时: " + pkg);
        EvidenceLog.action(
            svc, pkg, 1, "无障碍代点卸载超时失败，回退 pm uninstall", "a11y-uninstall-timeout", false);
        if (!com.maojieshenyou.app.Cap.mustUseA11y(svc)) {
          com.maojieshenyou.app.UninstallQueue.uninstall(svc, pkg);
        }
      } catch (Throwable ignored) {
      }
      finishCurrent();
      stopOverlayHome();
      return false;
    }
    CharSequence pn = e.getPackageName();
    if (pn == null) {
      return false;
    }
    final String p = pn.toString();
    Log.i("LKKiller", "A11y event pkg=" + p + " pending=" + pkg);
    final boolean installer = p.contains("packageinstaller");
    final boolean details =
        p.equals("com.android.settings")
            || p.equals("com.miui.securitycenter")
            || p.equals("com.miui.appmanager")
            || p.contains("appmanager");
    if (!installer && !details) {
      return false;
    }
    if (clicking) {
      return false;
    }
    clicking = true;
    final int attempt = tries++;
    UI.postDelayed(
        new Runnable() {
          @Override
          public void run() {
            if (myGen != requestGen || !pkg.equals(pendingPkg)) return;
            try {
              AccessibilityNodeInfo root = bestRoot(svc, p);
              LockKillerService.addLog("无障碍事件: " + p + " root=" + (root != null));
              if (root != null) {
                if (!pageMentionsTarget(svc, root, pkg)) {
                  LockKillerService.addLog("无障碍页面目标不匹配，跳过点击: " + pkg);
                  return;
                }
                if (installer) {
                  // 系统卸载框：直接找“卸载/确定”；找不到就滚动再找
                  if (!click(root, "卸载", "卸载应用", "卸载更新", "仍要卸载", "Uninstall", "删除", "确定", "OK", "确认", "继续")
                      && !bfsClick(
                          root, "卸载", "卸载应用", "卸载更新", "仍要卸载", "Uninstall", "删除", "确定", "OK", "确认", "继续")) {
                    scrollForward(root);
                    UI.postDelayed(
                        new Runnable() {
                          public void run() {
                            try {
                              AccessibilityNodeInfo r = svc.getRootInActiveWindow();
                              if (r != null) {
                                if (!click(
                                    r,
                                    "卸载",
                                    "卸载应用",
                                    "仍要卸载",
                                    "Uninstall",
                                    "删除",
                                    "确定",
                                    "OK",
                                    "确认",
                                    "继续")) {
                                  bfsClick(
                                      r,
                                      "卸载",
                                      "卸载应用",
                                      "仍要卸载",
                                      "Uninstall",
                                      "删除",
                                      "确定",
                                      "OK",
                                      "确认",
                                      "继续");
                                }
                              }
                            } catch (Throwable ignored) {
                            }
                          }
                        },
                        500L);
                  }
                } else {
                  if (forceStopOnly) {
                    boolean stopped =
                        click(root, "强行停止", "强制停止", "结束运行", "Force stop")
                            || bfsClick(root, "强行停止", "强制停止", "结束运行", "Force stop");
                    if (stopped) {
                      UI.postDelayed(
                          new Runnable() {
                            public void run() {
                              try {
                                AccessibilityNodeInfo r2 = svc.getRootInActiveWindow();
                                if (r2 != null) {
                                  if (!click(r2, "确定", "强行停止", "OK", "确认")) {
                                    bfsClick(r2, "确定", "强行停止", "OK", "确认");
                                  }
                                }
                                lastDonePkg = pkg;
                                lastDoneAt = System.currentTimeMillis();
                                LockKillerService.addLog("无障碍强制停止成功: " + pkg);
                                toast(svc, "已强制停止: " + pkg, 1);
                                stopOverlayHome();
                                finishCurrent();
                              } catch (Throwable ignored) {
                                finishCurrent();
                              }
                            }
                          },
                          300L);
                    }
                    return;
                  }
                  // MIUI 的 com.miui.securitycenter 页面可能直接是卸载确认框，
                  // 先尝试卸载按钮；找不到才按应用详情页的“强停→确认→卸载”流程。
                  boolean direct =
                      click(root, "卸载", "卸载应用", "卸载更新", "仍要卸载", "Uninstall", "删除", "确定", "OK", "确认", "继续")
                          || bfsClick(
                              root, "卸载", "卸载应用", "卸载更新", "仍要卸载", "Uninstall", "删除", "确定", "OK", "确认", "继续");
                  if (!direct) {
                    boolean stopped =
                        click(root, "强行停止", "强制停止", "结束运行", "Force stop")
                            || bfsClick(root, "强行停止", "强制停止", "结束运行", "Force stop");
                    if (stopped) {
                      UI.postDelayed(
                          new Runnable() {
                            public void run() {
                              try {
                                AccessibilityNodeInfo r2 = svc.getRootInActiveWindow();
                                if (r2 != null) {
                                  if (!click(r2, "确定", "强行停止", "OK", "确认")) {
                                    bfsClick(r2, "确定", "强行停止", "OK", "确认");
                                  }
                                }
                              } catch (Throwable ignored) {
                              }
                            }
                          },
                          250L);
                    }
                  }
                  UI.postDelayed(
                      new Runnable() {
                        public void run() {
                          try {
                            AccessibilityNodeInfo r3 = svc.getRootInActiveWindow();
                            if (r3 != null
                                && !click(r3, "卸载", "卸载应用", "卸载更新", "Uninstall", "确定", "OK", "确认")) {
                              bfsClick(r3, "卸载", "卸载应用", "卸载更新", "Uninstall", "确定", "OK", "确认");
                            }
                          } catch (Throwable ignored) {
                          }
                        }
                      },
                      500L);
                }
              }
              try {
                svc.getPackageManager().getPackageInfo(pkg, 0);
                // 还在：多轮重试（最多 10 次，间隔由系统事件驱动）
                // v11.3：不再刷新超时基准，避免 120s 形同虚设

              } catch (PackageManager.NameNotFoundException nnf) {
                lastDonePkg = pkg;
                lastDoneAt = System.currentTimeMillis();
                try {
                  LockKillerService.addLog("无障碍卸载成功: " + pkg);
                  EvidenceLog.action(svc, pkg, 2, "无障碍代点卸载成功", "a11y-uninstall-ok", true);
                } catch (Throwable ignored) {
                }
                try {
                  svc.cleanupAfterUninstall(pkg);
                } catch (Throwable ignored) {
                }
                stopOverlayHome();
                toast(svc, "已卸载: " + pkg, 1);
                finishCurrent();
              }
            } catch (Throwable ignored) {
            } finally {
              clicking = false;
            }
          }
        },
        250L);
    return true;
  }

  private static boolean pageMentionsTarget(
      LockKillerService svc, AccessibilityNodeInfo root, String pkg) {
    if (root == null || pkg == null) return false;
    try {
      if (root.findAccessibilityNodeInfosByText(pkg) != null) {
        java.util.List<AccessibilityNodeInfo> ns = root.findAccessibilityNodeInfosByText(pkg);
        if (ns != null && !ns.isEmpty()) return true;
      }
      String label = null;
      try {
        label = String.valueOf(svc.getPackageManager().getApplicationLabel(
            svc.getPackageManager().getApplicationInfo(pkg, 0)));
      } catch (Throwable ignored) {}
      if (label != null && label.length() > 0) {
        java.util.List<AccessibilityNodeInfo> ns = root.findAccessibilityNodeInfosByText(label);
        if (ns != null && !ns.isEmpty()) return true;
      }
    } catch (Throwable ignored) {}
    return false;
  }

  private static AccessibilityNodeInfo bestRoot(LockKillerService svc, String eventPkg) {
    try {
      AccessibilityNodeInfo r = svc.getRootInActiveWindow();
      if (r != null) {
        CharSequence pn = r.getPackageName();
        String p = pn == null ? "" : pn.toString();
        if (p.contains("packageinstaller")
            || p.equals("com.android.settings")
            || p.contains("securitycenter")
            || p.contains("appmanager")) {
          return r;
        }
      }
      java.util.List<AccessibilityWindowInfo> ws = svc.getWindows();
      if (ws != null) {
        for (AccessibilityWindowInfo w : ws) {
          if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
          AccessibilityNodeInfo wr = w.getRoot();
          if (wr == null) continue;
          CharSequence pn = wr.getPackageName();
          String p = pn == null ? "" : pn.toString();
          if (p.contains("packageinstaller")
              || p.equals("com.android.settings")
              || p.contains("securitycenter")
              || p.contains("appmanager")) {
            return wr;
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static boolean bfsClick(AccessibilityNodeInfo root, String... texts) {
    try {
      if (root == null) return false;
      java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
      q.add(root);
      int n = 0;
      while (!q.isEmpty() && n++ < 1200) {
        AccessibilityNodeInfo x = q.removeFirst();
        if (x == null) continue;
        CharSequence tx = x.getText();
        CharSequence dc = x.getContentDescription();
        String s0 = (tx == null ? "" : tx.toString()) + " " + (dc == null ? "" : dc.toString());
        if (s0.trim().endsWith("？") || s0.trim().endsWith("?")) continue;
        String s = s0;
        for (String t : texts) {
          if (!s.contains(t)) continue;
          AccessibilityNodeInfo c = x;
          while (c != null && !c.isClickable()) c = c.getParent();
          if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
          if (x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        for (int i = 0; i < x.getChildCount(); i++) {
          AccessibilityNodeInfo ch = x.getChild(i);
          if (ch != null) q.add(ch);
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static boolean scrollForward(AccessibilityNodeInfo root) {
    try {
      if (root == null) return false;
      if (root.isScrollable() && root.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
        return true;
      java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
      q.add(root);
      int guard = 0;
      while (!q.isEmpty() && guard++ < 800) {
        AccessibilityNodeInfo n = q.removeFirst();
        if (n == null) continue;
        if (n.isScrollable() && n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
          return true;
        for (int i = 0; i < n.getChildCount(); i++) {
          AccessibilityNodeInfo ch = n.getChild(i);
          if (ch != null) q.add(ch);
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static boolean clickInner(AccessibilityNodeInfo root, String... texts) {
    // 先做精确文本匹配：卸载确认框标题“要卸载此应用吗？”也包含“卸载”，
    // 若直接按 contains，可能点到标题容器而不是按钮。
    for (String t : texts) {
      try {
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(t);
        if (nodes == null) continue;
        for (AccessibilityNodeInfo n : nodes) {
          if (n == null) continue;
          String txt = n.getText() == null ? "" : n.getText().toString();
          String dsc = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
          if (txt.equals(t) || dsc.equals(t)) {
            AccessibilityNodeInfo c = n;
            while (c != null && !c.isClickable()) c = c.getParent();
            if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
          }
        }
      } catch (Throwable ignored) {
      }
    }
    for (String t : texts) {
      try {
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(t);
        if (nodes == null) continue;
        for (AccessibilityNodeInfo n : nodes) {
          if (n == null) continue;
          String txt = n.getText() == null ? "" : n.getText().toString();
          String dsc = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
          if (!txt.contains(t) && !dsc.contains(t)) continue;
          if (txt.trim().endsWith("？") || txt.trim().endsWith("?")
              || dsc.trim().endsWith("？") || dsc.trim().endsWith("?")) continue;
          AccessibilityNodeInfo c = n;
          while (c != null && !c.isClickable()) c = c.getParent();
          if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
          if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
      } catch (Throwable ignored) {
      }
    }
    return false;
  }

  /** 与 AdminRemover 共用一把锁，避免两个状态机同时点同一个设置窗口 */
  private static boolean click(AccessibilityNodeInfo root, String... texts) {
    synchronized (CLICK_LOCK) {
      return clickInner(root, texts);
    }
  }
}
