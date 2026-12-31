package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.IBinder;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Root 模式广告拦截：iptables 把全机 UDP/53 重定向到本机 127.0.0.1:1053， 本服务做黑名单判定，其余转发真实 DNS。
 *
 * <p>为什么不用 VpnService：没有默认路由的 VPN 在 Android 15 上不是默认网络， 系统不会把 DNS 交给它（实测 RX=0，一个查询都收不到）。iptables
 * 重定向不依赖默认网络。
 */
public class AdBlockDnsService extends Service {
  private static final String CH = "maopai_adblock";
  private static final String CHAIN = "lk_dns";
  private static final int PORT = 1053;
  private static final int UPSTREAM_TIMEOUT_MS = 800;

  private DatagramSocket sock;
  private volatile boolean running;
  private volatile boolean starting;
  private volatile boolean shutdownDone;
  private volatile boolean pausedForAssistant;
  private Thread loop;
  private Thread beat;
  private ExecutorService pool;

  private final AtomicInteger cTotal = new AtomicInteger();
  private final AtomicInteger cBlocked = new AtomicInteger();
  private final AtomicInteger failStreak = new AtomicInteger();

  private final java.util.LinkedHashMap<String, CacheItem> cache =
      new java.util.LinkedHashMap<String, CacheItem>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, CacheItem> e) {
          return size() > 512;
        }
      };

  private static final class CacheItem {
    final byte[] resp;
    final long exp;

    CacheItem(byte[] r, long e) {
      resp = r;
      exp = e;
    }
  }

  private static final String[] BLOCK = {
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "adservice.google.com",
    "2mdn.net",
    "admob.com",
    "adnxs.com",
    "appnexus.com",
    "scorecardresearch.com",
    "quantserve.com",
    "amazon-adsystem.com",
    "adsrvr.org",
    "criteo.com",
    "criteo.net",
    "taboola.com",
    "outbrain.com",
    "moatads.com",
    "pubmatic.com",
    "rubiconproject.com",
    "openx.net",
    "casalemedia.com",
    "smartadserver.com",
    "adform.net",
    "teads.tv",
    "spotxchange.com",
    "springserve.com",
    "innovid.com",
    "serving-sys.com",
    "flashtalking.com",
    "sizmek.com",
    "mookie1.com",
    "exelator.com",
    "agkn.com",
    "krxd.net",
    "bluekai.com",
    "tribalfusion.com",
    "contextweb.com",
    "adsystem.com",
    "unityads.unity3d.com",
    "applovin.com",
    "mopub.com",
    "inmobi.com",
    "chartboost.com",
    "vungle.com",
    "ironsrc.com",
    "tapjoy.com",
    "adcolony.com",
    "startapp.com",
    "mintegral.com",
    "pangle.io",
    "umeng.com",
    "gdt.qq.com",
    "e.qq.com",
    "tanx.com",
    "mmstat.com",
    "pangolin-sdk-toutiao.com",
    "pglstatp-toutiao.com",
    "adsmind.apdcdn.tc.qq.com",
    "ad.qq.com",
    "splash-screen.qq.com"
  };

  /** 白名单：这些域名（含子域）永远放行，覆盖网盘/支付/系统/推送/视频/语音等易误伤场景。 */
  private static final String[] WHITE = {
    // 网盘 / 云存储
    "baidu.com",
    "baidupcs.com",
    "bdstatic.com",
    "pcs.baidu.com",
    "aliyundrive.com",
    "alipan.com",
    "aliyun.com",
    "aliyuncs.com",
    "quark.cn",
    "uc.cn",
    "123pan.com",
    "115.com",
    "weiyun.com",
    "pan.xunlei.com",
    "xunlei.com",
    "ctyun.cn",
    "189.cn",
    "jianguoyun.com",
    "dropbox.com",
    "mega.nz",
    "drive.google.com",
    "onedrive.live.com",
    "sharepoint.com",
    "icloud.com",
    "apple.com",
    // 支付 / 账号
    "alipay.com",
    "alipayobjects.com",
    "tenpay.com",
    "unionpay.com",
    "95516.com",
    "weixin.qq.com",
    "wechat.com",
    "wx.qq.com",
    // 系统 / 商店 / 推送
    "mi.com",
    "xiaomi.com",
    "miui.com",
    "huawei.com",
    "hicloud.com",
    "oppo.com",
    "vivo.com",
    "googleapis.com",
    "gstatic.com",
    "android.com",
    "message.umeng.com",
    "push.umeng.com",
    "umengcloud.com",
    "getui.com",
    "jpush.cn",
    "jiguang.cn",
    // 视频 / 音乐 / 直播
    "bilibili.com",
    "bilivideo.com",
    "hdslb.com",
    "iqiyi.com",
    "qy.net",
    "youku.com",
    "ykimg.com",
    "music.163.com",
    "kugou.com",
    "qqmusic.qq.com",
    "douyin.com",
    "douyinvod.com",
    "douyinpic.com",
    "ixigua.com",
    // 语音输入 / 语音识别
    "iflytek.com",
    "xfyun.cn",
    "speech.qq.com"
  };

  private final Set<String> rules = new HashSet<>();

  private List<InetAddress> upstreams = new ArrayList<>();
  private long upstreamAt = 0L;

  @Override
  public void onCreate() {
    super.onCreate();
    for (String s : BLOCK) rules.add(s);
    AdBlockVpnService.migrateStats(this);
    cTotal.set(getSharedPreferences("lk_prefs", 0).getInt("adblock_total", 0));
    cBlocked.set(getSharedPreferences("lk_prefs", 0).getInt("adblock_blocked", 0));
  }

  @Override
  public synchronized int onStartCommand(Intent intent, int flags, int startId) {
    if ("stop".equals(intent == null ? null : intent.getAction())) {
      ModuleLogs.add(ModuleLogs.AD, "收到停止指令，正在清理 iptables 规则");
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("adblock_user_off", true)
          .putLong("adblock_auto_off_at", System.currentTimeMillis())
          .apply();
      Bg.run("adblock-stop", new Runnable() { public void run() {
        try { shutdown(); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
      }});
      return START_NOT_STICKY;
    }
    if (android.os.Build.VERSION.SDK_INT >= 29) {
      startForeground(4, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    } else {
      startForeground(4, notification());
    }
    if (running || starting) return START_STICKY;
    starting = true;
    // v11.2：建隧道 + 规则合并成一次 su，仍要几秒；放到后台线程，别把主线程冻住
    Bg.run("lk-adblock-start", 
            new Runnable() {
              public void run() {
                try {
                  startEngine();
                } catch (Throwable t) {
                  fail("启动异常: " + t);
                } finally {
                  starting = false;
                }
              }
            });
    return START_STICKY;
  }

  private void startEngine() {
    if (!RootShell.isAvailable()) {
      fail("需要 Root");
      return;
    }
    // 只保留一个引擎
    try {
      stopService(new Intent(this, AdBlockVpnService.class));
    } catch (Throwable ignored) {
    }
    cleanupRules();
    String out = applyRules();
    if (out == null) {
      fail("iptables 规则应用失败");
      return;
    }
    try {
      sock = new DatagramSocket(PORT, InetAddress.getByName("127.0.0.1"));
      sock.setSoTimeout(1000);
    } catch (Throwable t) {
      cleanupRules();
      fail("本地 1053 端口占用: " + t);
      return;
    }
    running = true;
    pool = Executors.newFixedThreadPool(4);
    loop =
        new Thread(
            new Runnable() {
              public void run() {
                serve();
              }
            },
            "lk-dns-serve");
    loop.start();
    beat =
        new Thread(
            new Runnable() {
              public void run() {
                beat();
              }
            },
            "lk-dns-beat");
    beat.start();

    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean("adblock_vpn_on", true)
        .putBoolean("adblock_user_off", false)
        .putString("adblock_last_error", "")
        .putString("adblock_engine", "root")
        .putLong("adblock_auto_off_at", 0L)
        .apply();
    ModuleLogs.add(
        ModuleLogs.AD,
        "Root 引擎已启动：规则 "
            + out
            + " 条，跳过 uid "
            + skipUids().size()
            + " 个（自身/DSH/输入法），黑名单 "
            + rules.size()
            + " 条");
    try {
      guardAssistant();
    } catch (Throwable ignored) {
    }
  }

  // ------------------------------------------------------------------ 规则

  /** 需要跳过重定向的 uid：自己、DSH（模型）、所有输入法（语音输入）。 */
  private java.util.List<Integer> skipUids() {
    java.util.LinkedHashSet<Integer> set = new java.util.LinkedHashSet<>();
    set.add(android.os.Process.myUid());
    java.util.LinkedHashSet<String> pkgs = new java.util.LinkedHashSet<>();
    pkgs.add(getPackageName());
    pkgs.add("com.dsharnessmobile.shell");
    try {
      android.view.inputmethod.InputMethodManager imm =
          (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
      if (imm != null) {
        for (android.view.inputmethod.InputMethodInfo mi : imm.getEnabledInputMethodList()) {
          pkgs.add(mi.getPackageName());
        }
      }
    } catch (Throwable ignored) {
    }
    try {
      String def =
          android.provider.Settings.Secure.getString(
              getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
      if (def != null && def.indexOf('/') > 0) pkgs.add(def.substring(0, def.indexOf('/')));
    } catch (Throwable ignored) {
    }
    // 语音/输入相关服务常常是独立包（讯飞语音、小米语音服务等），按包名一并放行
    try {
      for (android.content.pm.ApplicationInfo ai :
          getPackageManager().getInstalledApplications(0)) {
        String p = ai.packageName == null ? "" : ai.packageName.toLowerCase();
        if (p.contains("inputmethod") || p.contains(".ime") || p.contains("speech")
            || p.contains("voice") || p.contains("iflytek") || p.contains("sogou")
            || p.contains("baidu.input") || p.contains("xiaoai") || p.contains("voiceassist")) {
          pkgs.add(ai.packageName);
        }
      }
    } catch (Throwable ignored) {}
    for (String p : pkgs) {
      try {
        set.add(getPackageManager().getPackageUid(p, 0));
      } catch (Throwable ignored) {
      }
    }
    return new java.util.ArrayList<>(set);
  }

  /** 当前前台应用包名（需要 Root；拿不到返回空串）。 */
  private String topPackage() {
    try {
      String out =
          RootShell.run("dumpsys activity activities 2>/dev/null | grep -m1 topResumedActivity");
      if (out == null) return "";
      int u = out.indexOf(" u0 ");
      int slash = out.indexOf('/', u >= 0 ? u + 4 : 0);
      if (slash < 0) return "";
      int b = slash;
      while (b > 0) {
        char ch = out.charAt(b - 1);
        if (Character.isLetterOrDigit(ch) || ch == '.' || ch == '_') b--;
        else break;
      }
      return out.substring(b, slash).trim();
    } catch (Throwable ignored) {
      return "";
    }
  }

  /** 助手保护：DSH 在前台时整条 iptables 规则撤掉（DNS 直连），离开再装回去。 */
  private void guardAssistant() {
    if (true) return; // 取消前台暂停：DSH 也走同一套 DNS，白名单已放行 deepseek
    
    String top = topPackage();
    boolean dsh = top.contains("com.dsharnessmobile.shell");
    if (dsh && !pausedForAssistant) {
      pausedForAssistant = true;
      cleanupRules();
      ModuleLogs.add(ModuleLogs.AD, "检测到 DSH 在前台，已暂停拦截（DNS 直连，不影响模型）");
    } else if (!dsh && pausedForAssistant && !top.isEmpty()) {
      pausedForAssistant = false;
      applyRules();
      ModuleLogs.add(ModuleLogs.AD, "DSH 已离开前台，恢复拦截");
    }
  }

  /** 把 DSH / 输入法 / 自己的 uid 逐个 RETURN：这些应用的 DNS 完全不经过拦截。 */
  private String skipRule() {
    StringBuilder sb = new StringBuilder();
    for (Integer id : skipUids()) {
      sb.append("iptables -t nat -A ")
          .append(CHAIN)
          .append(" -m owner --uid-owner ")
          .append(id)
          .append(" -j RETURN; ");
    }
    return sb.length() == 0 ? "true" : sb.toString();
  }

  private String skipRule6() {
    StringBuilder sb = new StringBuilder();
    for (Integer id : skipUids()) {
      sb.append("ip6tables -A ")
          .append(CHAIN)
          .append("6")
          .append(" -m owner --uid-owner ")
          .append(id)
          .append(" -j RETURN; ");
    }
    return sb.length() == 0 ? "true" : sb.toString();
  }

  private String applyRules() {
    // v11.2：21 条命令合并成一次 su，避免开拦截时连起 21 个进程把界面冻住
    StringBuilder cmd = new StringBuilder();
    cmd.append("iptables -t nat -N ").append(CHAIN).append(" 2>/dev/null; ");
    cmd.append("iptables -t nat -F ").append(CHAIN).append(" 2>/dev/null; ");
    cmd.append(skipRule());
    cmd.append("iptables -t nat -A ")
        .append(CHAIN)
        .append(" -p udp --dport 53 -j REDIRECT --to-ports ")
        .append(PORT)
        .append("; ");
    cmd.append("iptables -t nat -D OUTPUT -j ").append(CHAIN).append(" 2>/dev/null; ");
    cmd.append("iptables -t nat -I OUTPUT -j ").append(CHAIN).append("; ");
    cmd.append("ip6tables -N ").append(CHAIN).append("6 2>/dev/null; ");
    cmd.append("ip6tables -F ").append(CHAIN).append("6 2>/dev/null; ");
    cmd.append(skipRule6());
    cmd.append("ip6tables -A ")
        .append(CHAIN)
        .append("6 -p udp --dport 53 -j REJECT --reject-with icmp6-port-unreachable 2>/dev/null; ");
    cmd.append("ip6tables -A ").append(CHAIN).append("6 -j RETURN; ");
    cmd.append("ip6tables -D OUTPUT -j ").append(CHAIN).append("6 2>/dev/null; ");
    cmd.append("ip6tables -I OUTPUT -j ").append(CHAIN).append("6; ");
    cmd.append("iptables -t nat -S OUTPUT | grep -c ").append(CHAIN);

    String out = "";
    try {
      out = RootShell.run(cmd.toString());
    } catch (Throwable ignored) {
    }
    String last = "";
    if (out != null) {
      String[] lines = out.trim().split("\n");
      if (lines.length > 0) last = lines[lines.length - 1].trim();
    }
    return last.matches("[1-9][0-9]*") ? last : null;
  }

  private void cleanupRules() {
    try {
      RootShell.run(
          "iptables -t nat -D OUTPUT -j "
              + CHAIN
              + " 2>/dev/null; "
              + "iptables -t nat -F "
              + CHAIN
              + " 2>/dev/null; "
              + "iptables -t nat -X "
              + CHAIN
              + " 2>/dev/null; "
              + "ip6tables -D OUTPUT -j "
              + CHAIN
              + "6 2>/dev/null; "
              + "ip6tables -F "
              + CHAIN
              + "6 2>/dev/null; "
              + "ip6tables -X "
              + CHAIN
              + "6 2>/dev/null; "
              + "ip6tables -D OUTPUT -p udp --dport 53 -j REJECT 2>/dev/null");
    } catch (Throwable ignored) {
    }
  }

  static void cleanupRulesExternal(Context ctx) {
    String[] cmds =
        new String[] {
          "iptables -t nat -D OUTPUT -j " + CHAIN + " 2>/dev/null",
          "iptables -t nat -F " + CHAIN + " 2>/dev/null",
          "iptables -t nat -X " + CHAIN + " 2>/dev/null",
          "ip6tables -t nat -D OUTPUT -j " + CHAIN + " 2>/dev/null",
          "ip6tables -t nat -F " + CHAIN + " 2>/dev/null",
          "ip6tables -t nat -X " + CHAIN + " 2>/dev/null",
          "ip6tables -D OUTPUT -j " + CHAIN + "6 2>/dev/null",
          "ip6tables -F " + CHAIN + "6 2>/dev/null",
          "ip6tables -X " + CHAIN + "6 2>/dev/null",
          "ip6tables -D OUTPUT -p udp --dport 53 -j REJECT --reject-with icmp6-port-unreachable"
              + " 2>/dev/null"
        };
    for (String cmd : cmds) {
      try {
        RootShell.run(cmd);
      } catch (Throwable ignored) {
      }
    }
  }

  // ------------------------------------------------------------------ 服务

  private void serve() {
    byte[] buf = new byte[1500];
    while (running) {
      try {
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        sock.receive(p);
        final byte[] q = new byte[p.getLength()];
        System.arraycopy(p.getData(), p.getOffset(), q, 0, p.getLength());
        final InetAddress from = p.getAddress();
        final int fromPort = p.getPort();
        ExecutorService es = pool;
        if (es != null) {
          es.execute(
              new Runnable() {
                public void run() {
                  handle(q, from, fromPort);
                }
              });
        }
      } catch (java.net.SocketTimeoutException ignored) {
      } catch (Throwable t) {
        if (!running) break;
        try {
          Thread.sleep(20L);
        } catch (Throwable ignored) {
        }
      }
    }
  }

  private void handle(byte[] q, InetAddress from, int fromPort) {
    String domain = qname(q, 0, q.length);
    boolean hit = domain != null && !whitelisted(domain) && blocked(domain);
    long n = cTotal.incrementAndGet();
    if (hit) cBlocked.incrementAndGet();
    if (n % 20 == 0) {
      try { flushCounters(); } catch (Throwable ignored) {}
    }

    byte[] resp;
    if (hit) {
      noteBlocked(domain);
      resp = dnsError(q, blockModeRcode(AdBlockDnsService.this));
    } else {
      byte[] cacheHit = cached(domain);
      if (cacheHit != null) {
        resp = cacheHit;
      } else {
        resp = forward(q);
        if (resp != null) {
          remember(domain, resp);
          failStreak.set(0);
        } else {
          resp = dnsError(q, 2); // SERVFAIL 兜底，不让应用干等
          if (failStreak.incrementAndGet() >= 8) {
            ModuleLogs.add(ModuleLogs.AD, "上游 DNS 连续失败 8 次，已自动停止并恢复系统 DNS");
            getSharedPreferences("lk_prefs", 0)
                .edit()
                .putBoolean("adblock_user_off", true)
                .putLong("adblock_auto_off_at", System.currentTimeMillis())
                .apply();
            shutdown();
            stopSelf();
            return;
          }
        }
      }
    }
    try {
      sock.send(new DatagramPacket(resp, resp.length, from, fromPort));
    } catch (Throwable ignored) {
    }
    if ((cTotal.get() & 0x07) == 0) flushCounters();
  }

  private byte[] forward(byte[] q) {
    for (InetAddress up : upstreams()) {
      DatagramSocket s = null;
      try {
        s = new DatagramSocket();
        s.setSoTimeout(UPSTREAM_TIMEOUT_MS);
        s.send(new DatagramPacket(q, q.length, up, 53));
        byte[] buf = new byte[1500];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        s.receive(p);
        byte[] out = new byte[p.getLength()];
        System.arraycopy(p.getData(), p.getOffset(), out, 0, p.getLength());
        return out;
      } catch (Throwable ignored) {
      } finally {
        try {
          if (s != null) s.close();
        } catch (Throwable ignored) {
        }
      }
    }
    return null;
  }

  private synchronized List<InetAddress> upstreams() {
    long now = System.currentTimeMillis();
    if (!upstreams.isEmpty() && now - upstreamAt < 30000L) return upstreams;
    List<InetAddress> list = new ArrayList<>();
    try {
      ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
      if (cm != null) {
        for (Network n : cm.getAllNetworks()) {
          NetworkCapabilities nc = cm.getNetworkCapabilities(n);
          if (nc == null) continue;
          if (nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
          if (!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
          LinkProperties lp = cm.getLinkProperties(n);
          if (lp == null) continue;
          for (InetAddress a : lp.getDnsServers()) {
            if (a == null || a.isAnyLocalAddress() || a.isLoopbackAddress()) continue;
            if (!list.contains(a)) list.add(a);
          }
        }
      }
    } catch (Throwable ignored) {
    }
    java.util.Collections.sort(
        list,
        new java.util.Comparator<InetAddress>() {
          @Override
          public int compare(InetAddress x, InetAddress y) {
            boolean x4 = x instanceof java.net.Inet4Address;
            boolean y4 = y instanceof java.net.Inet4Address;
            if (x4 == y4) return 0;
            return x4 ? -1 : 1;
          }
        });
    if (list.isEmpty()) {
      for (String s : new String[] {"223.5.5.5", "119.29.29.29"}) {
        try {
          list.add(InetAddress.getByName(s));
        } catch (Throwable ignored) {
        }
      }
    }
    upstreams = list;
    upstreamAt = now;
    return list;
  }

  // ------------------------------------------------------------------ 工具

  private byte[] cached(String domain) {
    if (domain == null) return null;
    synchronized (cache) {
      CacheItem e = cache.get(domain.toLowerCase());
      if (e == null) return null;
      if (e.exp < System.currentTimeMillis()) {
        cache.remove(domain.toLowerCase());
        return null;
      }
      return e.resp;
    }
  }

  private void remember(String domain, byte[] resp) {
    if (domain == null || resp == null || resp.length < 12) return;
    int an = ((resp[6] & 0xff) << 8) | (resp[7] & 0xff);
    long ttl = an > 0 ? 120000L : 10000L;
    synchronized (cache) {
      cache.put(domain.toLowerCase(), new CacheItem(resp, System.currentTimeMillis() + ttl));
    }
  }

  private final Set<String> loggedDomains = new HashSet<>();

  private void noteBlocked(String domain) {
    try {
      if (domain == null || loggedDomains.size() >= 40) return;
      synchronized (loggedDomains) {
        if (!loggedDomains.add(domain)) return;
      }
      ModuleLogs.add(ModuleLogs.AD, "已拦截 " + domain + " → NXDOMAIN");
    } catch (Throwable ignored) {
    }
  }

  private boolean whitelisted(String d) {
    d = d.toLowerCase();
    for (String r : WHITE) if (d.equals(r) || d.endsWith("." + r)) return true;
    // v11.3：自身 / 助手 / 用户自定义白名单域名
    String[] self = {"dsharness", "deepseek", "lockkiller", "localhost", "local"};
    for (String r : self) if (d.contains(r)) return true;
    try {
      for (String r :
          getSharedPreferences("lk_prefs", 0)
              .getStringSet("adblock_white", new java.util.HashSet<String>())) {
        if (r == null || r.isEmpty()) continue;
        r = r.toLowerCase();
        if (d.equals(r) || d.endsWith("." + r)) return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private boolean blocked(String d) {
    d = d.toLowerCase();
    for (String r : rules) if (d.equals(r) || d.endsWith("." + r)) return true;
    return false;
  }

  private static String qname(byte[] b, int off, int len) {
    try {
      StringBuilder sb = new StringBuilder();
      int p = off + 12, end = off + len;
      while (p < end) {
        int l = b[p++] & 0xff;
        if (l == 0) return sb.toString();
        if (l > 63 || p + l > end) return null;
        if (sb.length() > 0) sb.append('.');
        sb.append(new String(b, p, l, "US-ASCII"));
        p += l;
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  /** v11.3：拦截模式真正生效（nxdomain / http204 / rst）。 */
  private static int blockModeRcode(android.content.Context c) {
    try {
      String m =
          c.getSharedPreferences("lk_prefs", 0).getString("adblock_mode", "nxdomain");
      if ("http204".equals(m)) return 0;
      if ("rst".equals(m)) return 5; // REFUSED
    } catch (Throwable ignored) {}
    return 3;
  }

  private static byte[] dnsError(byte[] q, int rcode) {
    byte[] r = new byte[q.length];
    System.arraycopy(q, 0, r, 0, q.length);
    r[2] = (byte) 0x81;
    r[3] = (byte) (0x80 | (rcode & 0x0f));
    r[6] = 0;
    r[7] = 0;
    r[8] = 0;
    r[9] = 0;
    r[10] = 0;
    r[11] = 0;
    return r;
  }

  private void flushCounters() {
    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putInt("adblock_total", cTotal.get())
        .putInt("adblock_blocked", cBlocked.get())
        .apply();
  }

  private void beat() {
    long lastBeat = 0L, lastGuard = 0L, lastRuleCheck = 0L;
    while (running) {
      try {
        long now = System.currentTimeMillis();
        if (now - lastBeat >= 8000L) {
          lastBeat = now;
          getSharedPreferences("lk_prefs", 0)
              .edit()
              .putLong("adblock_heartbeat", now)
              .putBoolean("adblock_vpn_on", true)
              .apply();
          flushCounters();
        }
        // 助手保护：12 秒看一次前台就够，避免频繁 dumpsys
        if (now - lastGuard >= 12000L) {
          lastGuard = now;
          try {
            guardAssistant();
          } catch (Throwable ignored) {
          }
        }
        // 规则自愈：20 秒校验一次，减少 root shell 调用
        if (!pausedForAssistant && now - lastRuleCheck >= 20000L) {
          lastRuleCheck = now;
          try {
            String have = RootShell.run("iptables -t nat -S OUTPUT | grep -c " + CHAIN);
            if (have == null || !have.trim().matches("[1-9][0-9]*")) {
              applyRules();
              ModuleLogs.add(ModuleLogs.AD, "检测到 iptables 规则丢失，已自动补回");
            }
          } catch (Throwable ignored) {
          }
        }
        Thread.sleep(1500L);
      } catch (Throwable ignored) {
        try {
          Thread.sleep(2000L);
        } catch (Throwable ignored2) {
        }
      }
    }
  }

  private void fail(String why) {
    ModuleLogs.add(ModuleLogs.AD, "启动失败：" + why);
    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean("adblock_vpn_on", false)
        .putString("adblock_last_error", why)
        .apply();
    stopSelf();
  }

  private synchronized void shutdown() {
    if (shutdownDone) return;
    shutdownDone = true;
    running = false;
    try {
      if (sock != null) sock.close();
    } catch (Throwable ignored) {
    }
    sock = null;
    try {
      if (pool != null) pool.shutdownNow();
    } catch (Throwable ignored) {
    }
    pool = null;
    cleanupRules();
    flushCounters();
    ModuleLogs.add(
        ModuleLogs.AD, "引擎已停止，规则已清理（已拦截 " + cBlocked.get() + " / 总请求 " + cTotal.get() + "）");
    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean("adblock_vpn_on", false)
        .putLong("adblock_heartbeat", 0L)
        .apply();
  }

  private Notification notification() {
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
      if (nm != null && nm.getNotificationChannel(CH) == null) {
        nm.createNotificationChannel(
            new NotificationChannel(CH, "广告拦截", NotificationManager.IMPORTANCE_LOW));
      }
    }
    Notification.Builder b =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CH)
            : new Notification.Builder(this);
    b.setContentTitle("神游广告拦截")
        .setContentText("本地拦截 · Root 模式")
        .setSmallIcon(R.drawable.ic_ball)
        .setOngoing(true);
    int flags =
        Build.VERSION.SDK_INT >= 23
            ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
            : PendingIntent.FLAG_UPDATE_CURRENT;
    Intent stop = new Intent(this, AdBlockDnsService.class).setAction("stop");
    b.addAction(
        android.R.drawable.ic_menu_close_clear_cancel,
        "停止拦截",
        PendingIntent.getService(this, 3, stop, flags));
    Intent open =
        new Intent(this, WhitelistActivity.class).putExtra(WhitelistActivity.EXTRA_MODE, "adblock");
    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    b.setContentIntent(PendingIntent.getActivity(this, 4, open, flags));
    return b.build();
  }

  @Override
  public void onDestroy() {
    shutdown();
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }
}
