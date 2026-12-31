package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import java.io.FileInputStream;
import java.io.FileOutputStream;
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
 * 本地 DNS 拦截 VpnService。
 *
 * <p>三道保险（对应「广告拦截根治方案」第五节）： 1) 只接管 10.8.0.1/32 上的 DNS，其他流量完全不进隧道； 2) 上游全部超时/失败时回
 * SERVFAIL，应用立刻走备用逻辑，不会干等； 3) 每个上游 1 秒超时，两层上游（系统 DNS → 公共 DNS）依次兜底。
 */
public class AdBlockVpnService extends VpnService {
  private static final String CH = "maopai_adblock";
  private static final String DNS_ADDR = "10.8.0.1";
  private static final int UPSTREAM_TIMEOUT_MS = 800;
  private static final long UPSTREAM_TTL_MS = 30000L;

  private Thread worker;
  private Thread beat;
  private ParcelFileDescriptor tun;
  private FileInputStream tin;
  private FileOutputStream tout;
  private volatile boolean running;
  private ParcelFileDescriptor fwTun;
  private Thread fwThread;
  private volatile boolean fwRunning;
  private ExecutorService pool;

  private final AtomicInteger cTotal = new AtomicInteger();
  private final AtomicInteger cBlocked = new AtomicInteger();
  private final AtomicInteger failStreak = new AtomicInteger();

  private List<InetAddress> upstreams = new ArrayList<>();
  private long upstreamAt = 0L;

  /** 已解析答案缓存：同一个域名在窗口内不再走上游，避免解析被拖慢。 */
  private final java.util.LinkedHashMap<String, CacheEntry> cache =
      new java.util.LinkedHashMap<String, CacheEntry>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, CacheEntry> e) {
          return size() > 512;
        }
      };

  private static final class CacheEntry {
    final byte[] resp;
    final long exp;

    CacheEntry(byte[] r, long e) {
      resp = r;
      exp = e;
    }
  }

  private static final String[] BLOCK = {
    // Google / 海外广告网络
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
    // 游戏/应用内广告 SDK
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
    // 国内常见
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

  @Override
  public void onCreate() {
    super.onCreate();
    for (String s : BLOCK) rules.add(s);
    migrateStats(this);
    cTotal.set(getSharedPreferences("lk_prefs", 0).getInt("adblock_total", 0));
    cBlocked.set(getSharedPreferences("lk_prefs", 0).getInt("adblock_blocked", 0));
  }

  /** 旧版（dumpsys NXDOMAIN 增量）统计不可信：升级后第一次运行清零，之后只统计本服务。 */
  static void migrateStats(Context c) {
    android.content.SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
    if (sp.getBoolean("adblock_stats_v2", false)) return;
    sp.edit()
        .putInt("adblock_total", 0)
        .putInt("adblock_blocked", 0)
        .remove("adblock_nx_last")
        .putBoolean("adblock_stats_v2", true)
        .apply();
  }

  @Override
  public int onStartCommand(android.content.Intent intent, int flags, int startId) {
    String action0 = intent == null ? null : intent.getAction();
    if ("firewall_stop".equals(action0)) {
      stopFirewall();
      stopSelf();
      return START_NOT_STICKY;
    }
    if ("firewall_start".equals(action0)) {
      return startFirewall(intent);
    }
    if ("stop".equals(intent == null ? null : intent.getAction())) {
      // 外部/用户要求停止：记下"用户主动关闭"，看门狗不得再拉起
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("adblock_user_off", true)
          .putLong("adblock_auto_off_at", System.currentTimeMillis())
          .apply();
      stopVpn();
      stopSelf();
      return START_NOT_STICKY;
    }
    if (android.os.Build.VERSION.SDK_INT >= 29) {
      startForeground(3, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    } else {
      startForeground(3, notification());
    }
    if (running) return START_STICKY;
    if (fwRunning) stopFirewall();
    try {
      Builder b = new Builder();
      b.setSession("神游广告拦截");
      b.addAddress("10.8.0.2", 32);
      b.addDnsServer(DNS_ADDR);
      // ★ 只路由 DNS 虚拟地址，不加 0.0.0.0/0：其他流量根本不进隧道
      b.addRoute(DNS_ADDR, 32);
      addDnsRoutes(b);
      excludeFromVpn(b);
      b.setBlocking(true);
      tun = b.establish();
      if (tun == null) {
        // 授权被系统收回：标记后停掉，由页面提示重新授权，绝不留半截状态
        getSharedPreferences("lk_prefs", 0)
            .edit()
            .putBoolean("adblock_vpn_on", false)
            .putBoolean("adblock_need_consent", true)
            .apply();
        stopSelf();
        return START_NOT_STICKY;
      }

      tin = new FileInputStream(tun.getFileDescriptor());
      tout = new FileOutputStream(tun.getFileDescriptor());
      running = true;
      pool = Executors.newFixedThreadPool(4);
      worker =
          new Thread(
              new Runnable() {
                public void run() {
                  loop();
                }
              },
              "lk-adblock-dns");
      worker.start();
      beat =
          new Thread(
              new Runnable() {
                public void run() {
                  beat();
                }
              },
              "lk-adblock-beat");
      beat.start();
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("adblock_vpn_on", true)
          .putBoolean("adblock_need_consent", false)
          .putLong("adblock_auto_off_at", 0L)
          .apply();
      return START_STICKY;
    } catch (Throwable t) {
      // 建隧道失败：清状态并留下原因，页面/统计页能看到，不再"假运行"
      getSharedPreferences("lk_prefs", 0)
          .edit()
          .putBoolean("adblock_vpn_on", false)
          .putString("adblock_last_error", String.valueOf(t))
          .apply();
      stopSelf();
      return START_NOT_STICKY;
    }
  }

  /** VPN 不是默认网络时，系统仍用底层网络的 DNS。 把这些真实 DNS 服务器逐个 /32（IPv6 /128）路由进隧道，应用发出的 DNS 才会到达这里。 */
  private void addDnsRoutes(Builder b) {
    for (InetAddress ip : upstreams()) {
      try {
        int prefix = (ip instanceof java.net.Inet4Address) ? 32 : 128;
        b.addRoute(ip, prefix);
      } catch (Throwable ignored) {
      }
    }
  }

  /** 把「不能被拦截影响」的应用整体排除在隧道外： 神游自己、DSH（api.deepseek.com 走它）、所有输入法（语音输入要联网）。 */
  private void excludeFromVpn(Builder b) {
    Set<String> pkgs = new HashSet<>();
    pkgs.add(getPackageName());
    pkgs.add("com.dsharnessmobile.shell");
    try {
      InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
      if (imm != null) {
        for (InputMethodInfo mi : imm.getEnabledInputMethodList()) pkgs.add(mi.getPackageName());
      }
    } catch (Throwable ignored) {
    }
    try {
      String def =
          Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
      if (def != null && def.indexOf('/') > 0) pkgs.add(def.substring(0, def.indexOf('/')));
    } catch (Throwable ignored) {
    }
    for (String p :
        new String[] {
          "com.google.android.inputmethod.latin",
          "com.iflytek.inputmethod",
          "com.sohu.inputmethod.sogou",
          "com.baidu.input",
          "com.miui.voiceassist"
        }) {
      pkgs.add(p);
    }
    for (String p : pkgs) {
      try {
        b.addDisallowedApplication(p);
      } catch (Throwable ignored) {
      }
    }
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
        .setContentText("本地拦截 · 不连外网")
        .setSmallIcon(R.drawable.ic_ball)
        .setOngoing(true);
    // 通知栏一键停止：不需要进 App，停下来就记成"用户主动关闭"
    int flags =
        Build.VERSION.SDK_INT >= 23
            ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
            : PendingIntent.FLAG_UPDATE_CURRENT;
    Intent stopIntent = new Intent(this, AdBlockVpnService.class).setAction("stop");
    b.addAction(
        android.R.drawable.ic_menu_close_clear_cancel,
        "停止拦截",
        PendingIntent.getService(this, 1, stopIntent, flags));
    Intent open =
        new Intent(this, WhitelistActivity.class).putExtra(WhitelistActivity.EXTRA_MODE, "adblock");
    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    b.setContentIntent(PendingIntent.getActivity(this, 2, open, flags));
    return b.build();
  }

  /** 读包 → 分发到线程池，单包异常不会打断整个循环。 */
  private void loop() {
    try {
      FileInputStream in = tin;
      byte[] buf = new byte[4096];
      while (running) {
        int n;
        try {
          n = in.read(buf);
        } catch (Throwable e) {
          if (!running) break;
          Thread.sleep(20L);
          continue;
        }
        if (n <= 0) continue;
        try {
          dispatch(buf, n);
        } catch (Throwable ignored) {
          // 单包解析失败只丢这一个包
        }
      }
    } catch (Throwable ignored) {
    }
    flushCounters();
    if (running) {
      // 读线程意外退出：收掉隧道并停掉自己，心跳过期后由 AdBlockWatch 重新拉起
      stopVpn();
      stopSelf();
    }
  }

  private void dispatch(byte[] buf, int n) {
    int ihl = (buf[0] & 0x0f) * 4;
    if (ihl < 20 || n < ihl + 8 || buf[9] != 17) return;
    int dstPort = ((buf[ihl + 2] & 0xff) << 8) | (buf[ihl + 3] & 0xff);
    if (dstPort != 53) return;
    int qlen = ((buf[ihl + 4] & 0xff) << 8) | (buf[ihl + 5] & 0xff);
    int qoff = ihl + 8;
    if (qlen < 12 || qoff + qlen > n) return;

    final byte[] pkt = new byte[n];
    System.arraycopy(buf, 0, pkt, 0, n);
    final int total = n;
    final int hdr = ihl;
    final int off = qoff;
    final int len = qlen;

    ExecutorService p = pool;
    if (p == null) return;
    try {
      p.execute(
          new Runnable() {
            public void run() {
              handle(pkt, total, hdr, off, len);
            }
          });
    } catch (Throwable ignored) {
    }
  }

  private void handle(byte[] pkt, int total, int ihl, int qoff, int qlen) {
    String domain = qname(pkt, qoff, qlen);
    boolean hit = domain != null && !whitelisted(domain) && blocked(domain);
    long n = cTotal.incrementAndGet();
    if (hit) cBlocked.incrementAndGet();
    if (n % 20 == 0) {
      try { flushCounters(); } catch (Throwable ignored) {}
    }

    byte[] resp;
    if (hit) {
      resp = dnsError(pkt, qoff, qlen, blockModeRcode(AdBlockVpnService.this));
    } else {
      byte[] hitCache = cached(domain);
      if (hitCache != null) {
        resp = hitCache; // 命中缓存，完全不走网络
      } else {
        byte[] q = new byte[qlen];
        System.arraycopy(pkt, qoff, q, 0, qlen);
        resp = forward(q, qlen);
        if (resp != null) {
          remember(domain, resp);
          failStreak.set(0);
        } else {
          // 兜底：上游全挂也立即回 SERVFAIL，应用马上走备用逻辑
          resp = dnsError(pkt, qoff, qlen, 2);
          // 连续失败就自动撤掉隧道恢复系统 DNS：宁可拦截失效，也不能断网
          if (failStreak.incrementAndGet() >= 8) {
            getSharedPreferences("lk_prefs", 0)
                .edit()
                .putBoolean("adblock_user_off", true)
                .putLong("adblock_auto_off_at", System.currentTimeMillis())
                .apply();
            stopVpn();
            stopSelf();
            return;
          }
        }
      }
    }
    write(wrap(pkt, ihl, total, resp));
    if ((cTotal.get() & 0x07) == 0) flushCounters();
  }

  private synchronized void write(byte[] pkt) {
    if (pkt == null || tout == null || !running) return;
    try {
      tout.write(pkt);
      tout.flush();
    } catch (Throwable ignored) {
    }
  }

  // ---------------------------------------------------------------- 上游转发

  private byte[] cached(String domain) {
    if (domain == null) return null;
    synchronized (cache) {
      CacheEntry e = cache.get(domain.toLowerCase());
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
      cache.put(domain.toLowerCase(), new CacheEntry(resp, System.currentTimeMillis() + ttl));
    }
  }

  /** 依次尝试系统 DNS / 公共 DNS，每个 0.8 秒超时；全部失败返回 null。 */
  private byte[] forward(byte[] q, int len) {
    for (InetAddress up : upstreams()) {
      byte[] r = queryUpstream(q, len, up);
      if (r != null && r.length >= 12) return r;
    }
    return null;
  }

  private byte[] queryUpstream(byte[] q, int len, InetAddress up) {
    DatagramSocket s = null;
    try {
      s = new DatagramSocket();
      protect(s); // ★ 防环路：绕开自己的 VPN
      s.setSoTimeout(UPSTREAM_TIMEOUT_MS);
      s.send(new DatagramPacket(q, len, up, 53));
      byte[] buf = new byte[1500];
      DatagramPacket p = new DatagramPacket(buf, buf.length);
      s.receive(p);
      byte[] out = new byte[p.getLength()];
      System.arraycopy(p.getData(), p.getOffset(), out, 0, p.getLength());
      return out;
    } catch (Throwable t) {
      return null;
    } finally {
      try {
        if (s != null) s.close();
      } catch (Throwable ignored) {
      }
    }
  }

  private synchronized List<InetAddress> upstreams() {
    long now = System.currentTimeMillis();
    if (!upstreams.isEmpty() && now - upstreamAt < UPSTREAM_TTL_MS) return upstreams;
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
            if (a.getHostAddress() != null && a.getHostAddress().startsWith("10.8.0.")) continue;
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

  // ------------------------------------------------------------------ 计数

  private void flushCounters() {
    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putInt("adblock_total", cTotal.get())
        .putInt("adblock_blocked", cBlocked.get())
        .apply();
  }

  /** 心跳 + 定期落盘：GuardService 据此判断服务是否掉线并拉起。 */
  private void beat() {
    long last = 0L;
    while (running) {
      try {
        long now = System.currentTimeMillis();
        if (now - last >= 4000) {
          last = now;
          getSharedPreferences("lk_prefs", 0)
              .edit()
              .putLong("adblock_heartbeat", now)
              .putBoolean("adblock_vpn_on", true)
              .apply();
          flushCounters();
        }
        Thread.sleep(1000L);
      } catch (Throwable ignored) {
        try {
          Thread.sleep(1500L);
        } catch (Throwable ignored2) {
        }
      }
    }
  }

  // ------------------------------------------------------------------ DNS 解析

  private boolean whitelisted(String d) {
    d = d.toLowerCase();
    for (String r : WHITE) if (d.equals(r) || d.endsWith("." + r)) return true;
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

  /** 3=NXDOMAIN（拦截），2=SERVFAIL（上游失败兜底）。 */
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

  private static byte[] dnsError(byte[] b, int off, int len, int rcode) {
    byte[] r = new byte[len];
    System.arraycopy(b, off, r, 0, len);
    r[2] = (byte) 0x81; // QR=1, RD=1
    r[3] = (byte) (0x80 | (rcode & 0x0f)); // RA=1 + RCODE
    r[6] = 0;
    r[7] = 0; // ANCOUNT=0
    r[8] = 0;
    r[9] = 0; // NSCOUNT=0
    r[10] = 0;
    r[11] = 0; // ARCOUNT=0
    return r;
  }

  private static byte[] wrap(byte[] in, int ihl, int total, byte[] payload) {
    int udpLen = payload.length + 8;
    int ipLen = ihl + udpLen;
    byte[] o = new byte[ipLen];
    System.arraycopy(in, 0, o, 0, ihl);
    for (int i = 0; i < 4; i++) {
      byte t = o[12 + i];
      o[12 + i] = o[16 + i];
      o[16 + i] = t;
    }
    o[2] = (byte) (ipLen >> 8);
    o[3] = (byte) ipLen;
    o[8] = 64;
    o[9] = 17;
    o[10] = 0;
    o[11] = 0;
    o[ihl] = in[ihl + 2];
    o[ihl + 1] = in[ihl + 3];
    o[ihl + 2] = in[ihl];
    o[ihl + 3] = in[ihl + 1];
    o[ihl + 4] = (byte) (udpLen >> 8);
    o[ihl + 5] = (byte) udpLen;
    o[ihl + 6] = 0;
    o[ihl + 7] = 0;
    System.arraycopy(payload, 0, o, ihl + 8, payload.length);
    int sum = 0;
    for (int i = 0; i < ihl; i += 2) sum += ((o[i] & 0xff) << 8) | (o[i + 1] & 0xff);
    while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
    sum = ~sum & 0xffff;
    o[10] = (byte) (sum >> 8);
    o[11] = (byte) sum;
    return o;
  }

  private int startFirewall(android.content.Intent intent) {
    if (fwRunning) return START_STICKY;
    try {
      if (running) stopVpn();
      ArrayList<String> pkgs = intent == null ? null : intent.getStringArrayListExtra("fw_pkgs");
      if (pkgs == null) pkgs = new ArrayList<String>();
      Builder b = new Builder();
      b.setSession("神游按应用断网");
      b.addAddress("10.9.0.2", 32);
      b.addRoute("0.0.0.0", 0);
      try { b.addAddress("fd00:9::2", 128); b.addRoute("::", 0); } catch (Throwable ignored) {}
      int added = 0;
      for (String p : pkgs) {
        if (p == null || p.length() == 0) continue;
        if (p.equals(getPackageName()) || p.equals("com.dsharnessmobile.shell")) continue;
        try { b.addAllowedApplication(p); added++; } catch (Throwable ignored) {}
      }
      if (added == 0) {
        getSharedPreferences("lk_prefs", 0).edit().putBoolean("firewall_on", false)
            .putString("firewall_last_error", "没有可断网的应用").apply();
        stopSelf();
        return START_NOT_STICKY;
      }
      if (android.os.Build.VERSION.SDK_INT >= 29) {
        startForeground(4, firewallNotification(added), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      } else {
        startForeground(4, firewallNotification(added));
      }
      b.setBlocking(true);
      fwTun = b.establish();
      if (fwTun == null) {
        getSharedPreferences("lk_prefs", 0).edit().putBoolean("firewall_on", false)
            .putString("firewall_last_error", "VPN 授权被收回").apply();
        stopSelf();
        return START_NOT_STICKY;
      }
      fwRunning = true;
      StringBuilder ids = new StringBuilder();
      for (String p : pkgs) {
        if (p != null && p.length() > 0) {
          if (ids.length() > 0) ids.append(',');
          ids.append(p);
        }
      }
      getSharedPreferences("lk_prefs", 0).edit()
          .putBoolean("firewall_on", true)
          .putString("firewall_pkgs", ids.toString())
          .putString("firewall_last_error", "")
          .apply();
      fwThread = new Thread(new Runnable() {
        public void run() {
          try {
            FileInputStream in = new FileInputStream(fwTun.getFileDescriptor());
            byte[] buf = new byte[4096];
            while (fwRunning) {
              int n;
              try { n = in.read(buf); } catch (Throwable e) {
                if (!fwRunning) break;
                Thread.sleep(20L);
                continue;
              }
              if (n < 0) break;
            }
          } catch (Throwable ignored) {
          }
          if (fwRunning) {
            stopFirewall();
            stopSelf();
          }
        }
      }, "lk-firewall");
      fwThread.start();
      return START_NOT_STICKY;
    } catch (Throwable t) {
      getSharedPreferences("lk_prefs", 0).edit().putBoolean("firewall_on", false)
          .putString("firewall_last_error", String.valueOf(t)).apply();
      stopSelf();
      return START_NOT_STICKY;
    }
  }

  private void stopFirewall() {
    fwRunning = false;
    try { if (fwTun != null) fwTun.close(); } catch (Throwable ignored) {}
    fwTun = null;
    try { if (fwThread != null) fwThread.interrupt(); } catch (Throwable ignored) {}
    fwThread = null;
    try {
      getSharedPreferences("lk_prefs", 0).edit().putBoolean("firewall_on", false).apply();
    } catch (Throwable ignored) {}
  }

  private Notification firewallNotification(int count) {
    String ch = "maopai_firewall";
    if (android.os.Build.VERSION.SDK_INT >= 26) {
      NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
      if (nm != null && nm.getNotificationChannel(ch) == null) {
        nm.createNotificationChannel(new NotificationChannel(ch, "按应用断网", NotificationManager.IMPORTANCE_LOW));
      }
    }
    Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
        ? new Notification.Builder(this, ch) : new Notification.Builder(this);
    b.setContentTitle("神游按应用断网")
        .setContentText("已断网 " + count + " 个应用 · 点此停止")
        .setSmallIcon(R.drawable.ic_ball)
        .setOngoing(true);
    int flags = android.os.Build.VERSION.SDK_INT >= 23
        ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE) : PendingIntent.FLAG_UPDATE_CURRENT;
    Intent stopIntent = new Intent(this, AdBlockVpnService.class).setAction("firewall_stop");
    b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭断网",
        PendingIntent.getService(this, 3, stopIntent, flags));
    Intent open = new Intent(this, WhitelistActivity.class).putExtra(WhitelistActivity.EXTRA_MODE, "shell");
    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    b.setContentIntent(PendingIntent.getActivity(this, 4, open, flags));
    return b.build();
  }

  private void stopVpn() {
    running = false;
    flushCounters();
    try {
      if (tin != null) tin.close();
    } catch (Throwable ignored) {
    }
    try {
      if (tout != null) tout.close();
    } catch (Throwable ignored) {
    }
    tin = null;
    tout = null;
    try {
      if (tun != null) tun.close();
    } catch (Throwable ignored) {
    }
    tun = null;
    try {
      if (pool != null) pool.shutdownNow();
    } catch (Throwable ignored) {
    }
    pool = null;
    getSharedPreferences("lk_prefs", 0)
        .edit()
        .putBoolean("adblock_vpn_on", false)
        .putLong("adblock_heartbeat", 0L)
        .apply();
  }

  @Override
  public void onRevoke() {
    stopFirewall();
    stopVpn();
    stopSelf();
    super.onRevoke();
  }

  @Override
  public void onDestroy() {
    stopFirewall();
    stopVpn();
    super.onDestroy();
  }
}
