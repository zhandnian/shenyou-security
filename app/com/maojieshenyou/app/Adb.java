package com.maojieshenyou.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

/**
 * 无线调试通道（自研 ADB over TLS 客户端，纯 Java，不依赖任何外部 App）。
 *
 * <p>Android 11+ 的无线调试端口要求先明文 CNXN，等 adbd 回 STLS 后原地升级 TLS； TLS 客户端证书由本机 adb 密钥对自签，adbd 用
 * /data/misc/adb/adb_keys 里的公钥校验。 公钥在系统目录里，重装 App 不会丢 —— 这是最耐折腾的一条特权通道。
 *
 * <p>关键点（真机验证过）： 1) socket → 明文 CNXN → 读包：STLS ⇒ 回 STLS 再 TLS 升级；CNXN ⇒ 明文已可用；AUTH ⇒ 老式签名认证 2) TLS
 * 必须 TLSv1.3，且必须用自定义 X509ExtendedKeyManager 强送客户端证书 3) TLS 升级完先收 adbd 的 CNXN banner，再 OPEN shell
 */
public final class Adb {
  private static final String TAG = "LKKiller";
  private static final String HOST = "127.0.0.1";
  private static final int MAXDATA = 256 * 1024;

  private static final int C_CNXN = 0x4e584e43;
  private static final int C_AUTH = 0x48545541;
  private static final int C_STLS = 0x534c5453;
  private static final int C_OPEN = 0x4e45504f;
  private static final int C_OKAY = 0x59414b4f;
  private static final int C_WRTE = 0x45545257;
  private static final int C_CLSE = 0x45534c43;

  private static final int AUTH_TOKEN = 1;
  private static final int AUTH_SIGNATURE = 2;
  private static final int AUTH_RSAPUBLICKEY = 3;

  private static final int VERSION = 0x01000000;
  private static final int STLS_VERSION = 0x01000000;

  private static final Object LOCK = new Object();
  private static final byte[] EMPTY = new byte[0];

  private static Context ctx = null;
  private static volatile String status = "未连接";
  private static volatile String lastError = "";
  private static volatile boolean ready = false;
  private static volatile long readyAt = 0L;
  private static volatile long probeAt = 0L;
  private static volatile boolean probing = false;
  private static volatile int livePort = 0;
  private static volatile int lastGoodPort = 0;
  private static volatile boolean useTls = true;
  private static volatile int lastProbeTls = 1;
  // v4.21：无线调试端口/证书变化时进入冷却，避免每个状态轮询都疯狂重连刷 SSL 错误
  private static volatile long cooldownUntil = 0L;
  private static volatile int sslFailures = 0;

  private static volatile int nsdPort = 0;
  private static final java.util.Set<Integer> nsdPorts =
      java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<Integer>());
  private static volatile WifiManager.MulticastLock nsdLock = null;
  private static volatile android.net.nsd.NsdManager.DiscoveryListener nsdListener;
  private static volatile long nsdAt = 0L;

  private static PrivateKey cachedKey = null;
  private static SSLContext cachedSsl = null;
  private static Session sess = null;

  private Adb() {}

  private static final class Session {
    InputStream in;
    OutputStream out;
    Socket raw;
    Socket tls;
    long lastUsed;
    int nextId = 1;
  }

  // ===================== 对外状态 =====================

  // v11.3：无线 ADB 自愈——断了自动重连，指数退避，不再"一次连不上就永远没通道"
  private static volatile boolean healthStarted = false;

  private static void startHealthLoop(final Context c) {
    if (healthStarted || c == null) return;
    healthStarted = true;
    Thread t =
        new Thread(
            new Runnable() {
              public void run() {
                long backoff = 5000L;
                while (true) {
                  try {
                    Thread.sleep(backoff);
                  } catch (Throwable ignored) {
                  }
                  try {
                    // 通道隔离：只在使用无线 ADB 通道时做后台重连/自愈
                    if (!"wireless".equals(PrivilegeEngineActivity.preferred(c))) continue;
                    if (!isAvailable()) {
                      probe();
                      if (!ready) {
                        if (Shell.available()) {
                          try {
                            setup(ctx);
                          } catch (Throwable ignored) {
                          }
                        }
                        try {
                          discover(false);
                        } catch (Throwable ignored) {
                        }
                        probe();
                      }
                      if (ready) {
                        backoff = 60000L;
                        Log.i(TAG, "无线ADB 自愈成功 port=" + livePort);
                      } else {
                        backoff = Math.min(120000L, Math.max(5000L, backoff * 2));
                        Log.w(TAG, "无线ADB 仍不可用，下次重试 " + (backoff / 1000) + "s：" + status);
                      }
                    } else {
                      backoff = 60000L;
                    }
                  } catch (Throwable ignored) {
                    backoff = Math.min(120000L, Math.max(5000L, backoff * 2));
                  }
                }
              }
            },
            "adb-health");
    t.setDaemon(true);
    t.start();
  }

  public static void init(Context context) {
    if (context == null) {
      return;
    }
    if (ctx == null) {
      ctx = context.getApplicationContext();
    }
    if (lastGoodPort == 0) {
      try {
        lastGoodPort = ctx.getSharedPreferences("lk_prefs", 0).getInt("adb_port", 0);
      } catch (Throwable ignored) {
      }
    }
    try {
      startHealthLoop(ctx);
    } catch (Throwable ignored) {
    }
  }

  public static String statusText() {
    return status;
  }

  public static String lastError() {
    return lastError;
  }

  public static int port() {
    return livePort != 0 ? livePort : lastGoodPort;
  }

  public static boolean isAvailable() {
    return ready;
  }

  public static String mode() {
    return ready ? "无线ADB" : "无";
  }

  public static void forget() {
    ready = false;
    livePort = 0;
    lastGoodPort = 0;
    status = "未连接";
    closeSessionLocked();
    try {
      if (ctx != null) {
        ctx.getSharedPreferences("lk_prefs", 0).edit().remove("adb_port").apply();
      }
    } catch (Throwable ignored) {
    }
  }

  private static void savePort(int port) {
    if (port == 0 || port == lastGoodPort) {
      return;
    }
    lastGoodPort = port;
    try {
      if (ctx != null) {
        ctx.getSharedPreferences("lk_prefs", 0).edit().putInt("adb_port", port).apply();
      }
    } catch (Throwable ignored) {
    }
  }

  // ===================== 密钥 =====================

  private static File keyFile() {
    return new File(ctx.getFilesDir(), "adbkey.pk8");
  }

  private static File pubFile() {
    return new File(ctx.getFilesDir(), "adbkey.pub");
  }

  private static boolean pubHeaderOk() {
    try {
      FileInputStream in = new FileInputStream(pubFile());
      byte[] b = new byte[8];
      int n = in.read(b);
      in.close();
      return n >= 8 && new String(b, "UTF-8").startsWith("QAAA");
    } catch (Throwable t) {
      return false;
    }
  }

  // ===================== v4.24：ADB 密钥外部持久化（MediaStore Downloads） =====================
  // 目标：重装 App 丢失 files/adbkey.* 后，能从 Downloads 里自动恢复同一对密钥，
  // 从而不用再点“允许调试”就能重新连上无线调试（授权在白名单里按公钥记，不随 uid 变）。
  private static final String BACKUP_REL_PATH = Environment.DIRECTORY_DOWNLOADS + "/DSHA/lk_adb";
  private static volatile long lastBackupAt = 0L;

  private static byte[] mediaRead(String displayName) {
    Cursor cur = null;
    try {
      Uri uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
      cur =
          ctx.getContentResolver()
              .query(
                  uri,
                  new String[] {"_id"},
                  MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                  new String[] {displayName + "%"},
                  null);
      if (cur == null || !cur.moveToFirst()) {
        return null;
      }
      long id = cur.getLong(0);
      Uri item = Uri.withAppendedPath(uri, String.valueOf(id));
      InputStream in = ctx.getContentResolver().openInputStream(item);
      if (in == null) {
        return null;
      }
      java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) {
        bos.write(buf, 0, n);
      }
      in.close();
      return bos.toByteArray();
    } catch (Throwable t) {
      Log.w(TAG, "密钥备份读取失败: " + t);
      return null;
    } finally {
      if (cur != null) {
        try {
          cur.close();
        } catch (Throwable ignored) {
        }
      }
    }
  }

  private static void mediaWrite(String displayName, byte[] data, String mime) {
    try {
      Uri uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
      // 先删旧的
      try {
        ctx.getContentResolver()
            .delete(
                uri,
                MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                new String[] {displayName + "%"});
      } catch (Throwable ignored) {
      }
      ContentValues cv = new ContentValues();
      cv.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
      cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
      cv.put(MediaStore.MediaColumns.RELATIVE_PATH, BACKUP_REL_PATH);
      Uri item = ctx.getContentResolver().insert(uri, cv);
      if (item == null) {
        Log.w(TAG, "密钥备份写入失败: insert null " + displayName);
        return;
      }
      OutputStream out = ctx.getContentResolver().openOutputStream(item);
      if (out == null) {
        return;
      }
      out.write(data);
      out.close();
    } catch (Throwable t) {
      Log.w(TAG, "密钥备份写入失败(" + displayName + "): " + t);
    }
  }

  private static void backupKeysToMedia() {
    try {
      long now = System.currentTimeMillis();
      if (now - lastBackupAt < 3600000L) {
        return;
      }
      lastBackupAt = now;
      if (!pubFile().exists()) {
        return;
      }
      byte[] pub = readAll(pubFile());
      // v11.3：私钥绝不落共享目录，只备份公钥
      mediaWrite("lk_adbkey.pub", pub, "application/octet-stream");
      Log.i(TAG, "ADB 密钥已备份到 Downloads/DSHA/lk_adb");
    } catch (Throwable t) {
      Log.w(TAG, "ADB 密钥备份失败: " + t);
    }
  }

  /** v4.25 私用版：从 APK 内置 assets 恢复同一把已授权 ADB 密钥（重装/换 uid 都能用） */
  /** v11.3：删除历史版本写到共享目录里的私钥 */
  private static void cleanupMediaPrivateKey() {
    try {
      android.net.Uri uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
      // 删除所有历史私钥（含 “lk_adbkey (1).pk8” 这类重名副本）
      ctx.getContentResolver().delete(uri, MediaStore.Downloads.DISPLAY_NAME + " LIKE ?", new String[]{"lk_adbkey%.pk8"});
    } catch (Throwable ignored) {}
  }

  private static boolean restoreKeysFromAssets() {
    try {
      InputStream in = ctx.getAssets().open("lk_adbkey.pk8");
      java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) {
        bos.write(buf, 0, n);
      }
      in.close();
      byte[] pk8 = bos.toByteArray();
      InputStream pin = ctx.getAssets().open("lk_adbkey.pub");
      java.io.ByteArrayOutputStream pbs = new java.io.ByteArrayOutputStream();
      while ((n = pin.read(buf)) > 0) {
        pbs.write(buf, 0, n);
      }
      pin.close();
      byte[] pub = pbs.toByteArray();
      if (pk8.length < 100 || pub.length < 100) {
        return false;
      }
      FileOutputStream out = new FileOutputStream(keyFile());
      out.write(pk8);
      out.close();
      FileOutputStream pout = new FileOutputStream(pubFile());
      pout.write(pub);
      pout.close();
      if (!pubHeaderOk()) {
        return false;
      }
      Log.i(TAG, "已从 APK 内置密钥恢复 ADB 密钥（私用版：重装后免重新授权）");
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static boolean restoreKeysFromMedia() {
    try {
      byte[] pk8 = mediaRead("lk_adbkey.pk8");
      byte[] pub = mediaRead("lk_adbkey.pub");
      if (pk8 == null || pub == null || pk8.length < 100 || pub.length < 100) {
        return false;
      }
      FileOutputStream out = new FileOutputStream(keyFile());
      out.write(pk8);
      out.close();
      FileOutputStream pout = new FileOutputStream(pubFile());
      pout.write(pub);
      pout.close();
      if (!pubHeaderOk()) {
        return false;
      }
      Log.i(TAG, "已从 Downloads/DSHA/lk_adb 恢复 ADB 密钥（重装后免重新授权）");
      return true;
    } catch (Throwable t) {
      Log.w(TAG, "密钥恢复失败: " + t);
      return false;
    }
  }

  private static byte[] readAll(File f) throws Exception {
    byte[] b = new byte[(int) f.length()];
    FileInputStream in = new FileInputStream(f);
    int off = 0;
    while (off < b.length) {
      int n = in.read(b, off, b.length - off);
      if (n <= 0) {
        break;
      }
      off += n;
    }
    in.close();
    return b;
  }

  private static void ensureKeyPair() throws Exception {
    if (keyFile().exists() && pubFile().exists() && pubHeaderOk()) {
      backupKeysToMedia();
      return;
    }
    cleanupMediaPrivateKey();
    if (false) {
      return;
    }
    if (restoreKeysFromMedia()) {
      return;
    }
    try {
      keyFile().delete();
      pubFile().delete();
    } catch (Throwable ignored) {
    }
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    KeyPair kp = kpg.generateKeyPair();
    RSAPublicKey pub = (RSAPublicKey) kp.getPublic();
    FileOutputStream out = new FileOutputStream(keyFile());
    out.write(kp.getPrivate().getEncoded());
    out.close();
    FileOutputStream pout = new FileOutputStream(pubFile());
    pout.write((adbPubkeyBlob(pub) + " lockkiller@maopai\n").getBytes("UTF-8"));
    pout.close();
    Log.i(TAG, "已生成 ADB 密钥对");
    backupKeysToMedia();
  }

  /** AOSP 的 RSAPublicKey 结构：header(64), n0inv, modulus[256], rr[256], exponent（小端） */
  private static String adbPubkeyBlob(RSAPublicKey pub) throws Exception {
    BigInteger n = pub.getModulus();
    BigInteger e = pub.getPublicExponent();
    int len = 2048 / 8;
    BigInteger r32 = BigInteger.ONE.shiftLeft(32);
    BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32)).mod(r32);
    BigInteger r = BigInteger.ONE.shiftLeft(2048);
    BigInteger rr = r.multiply(r).mod(n);
    ByteBuffer buf = ByteBuffer.allocate(4 + 4 + len + len + 4);
    buf.order(ByteOrder.LITTLE_ENDIAN);
    buf.putInt(64);
    buf.putInt(n0inv.intValue());
    putLittleEndian(buf, n, len);
    putLittleEndian(buf, rr, len);
    buf.putInt(e.intValue());
    return Base64.encodeToString(buf.array(), Base64.NO_WRAP);
  }

  private static void putLittleEndian(ByteBuffer buf, BigInteger v, int len) {
    byte[] be = v.toByteArray();
    byte[] outBytes = new byte[len];
    int copy = Math.min(be.length, len);
    for (int i = 0; i < copy; i++) {
      outBytes[i] = be[(be.length - 1) - i];
    }
    buf.put(outBytes);
  }

  /** v4.98：给原生配对复用同一把 ADB 私钥，配对后旧通道也能直接用 */
  public static PrivateKey pairPrivateKey() throws Exception {
    ensureKeyPair();
    return loadPrivateKey();
  }

  public static java.security.interfaces.RSAPublicKey pairPublicKey() throws Exception {
    PrivateKey priv = pairPrivateKey();
    java.security.interfaces.RSAPrivateCrtKey crt =
        (java.security.interfaces.RSAPrivateCrtKey) priv;
    return (java.security.interfaces.RSAPublicKey)
        KeyFactory.getInstance("RSA")
            .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
  }

  private static PrivateKey loadPrivateKey() throws Exception {
    int length = (int) keyFile().length();
    byte[] data = new byte[length];
    FileInputStream in = new FileInputStream(keyFile());
    int off = 0;
    while (off < length) {
      int r = in.read(data, off, length - off);
      if (r <= 0) {
        break;
      }
      off += r;
    }
    in.close();
    return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(data));
  }

  /** 公钥行（AUTH 协议要的：base64 + 空格 + 注释 + '\0'） */
  private static String pubLine() {
    try {
      byte[] data = new byte[(int) pubFile().length()];
      FileInputStream in = new FileInputStream(pubFile());
      int n = in.read(data);
      in.close();
      String s = new String(data, 0, n, "UTF-8").trim();
      return s.endsWith("\u0000") ? s : s + "\u0000";
    } catch (Throwable t) {
      return null;
    }
  }

  public static String pubkeyBase64() {
    try {
      ensureKeyPair();
      String line = pubLine();
      return line == null ? "" : line.replace("\u0000", "");
    } catch (Throwable t) {
      return "";
    }
  }

  private static SSLContext sslContext() throws Exception {
    synchronized (Adb.class) {
      if (cachedSsl != null && cachedKey != null) {
        return cachedSsl;
      }
      ensureKeyPair();
      PrivateKey priv = loadPrivateKey();
      if (!(priv instanceof RSAPrivateCrtKey)) {
        throw new IllegalStateException("私钥类型不支持");
      }
      RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
      RSAPublicKey pub =
          (RSAPublicKey)
              KeyFactory.getInstance("RSA")
                  .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
      cachedKey = priv;
      cachedSsl = AdbTls.context(priv, pub);
      return cachedSsl;
    }
  }

  // ===================== 一次性部署（需要 root / Shizuku） =====================

  /** 生成密钥 + 写进 adb_keys + 打开 TLS 无线调试端口（需要一次特权，之后就不再需要）。 */
  public static String setup(Context context) {
    init(context);
    if (!Shell.available()) {
      return "需要 root 或 Shizuku 才能做这一步（之后就再也不需要它们了）";
    }
    try {
      ensureKeyPair();
      Shell.run("cp -f '" + pubFile().getAbsolutePath() + "' /data/local/tmp/mk_adb.pub");
      String r1 =
          Shell.run(
              "grep -q -f /data/local/tmp/mk_adb.pub /data/misc/adb/adb_keys 2>/dev/null || "
                  + "cat /data/local/tmp/mk_adb.pub >> /data/misc/adb/adb_keys; "
                  + "chown system:shell /data/misc/adb/adb_keys 2>/dev/null; "
                  + "chmod 640 /data/misc/adb/adb_keys 2>/dev/null; echo keys-ok");
      String r2 =
          Shell.run(
              "setprop service.adb.tls_server.enable 1; "
                  + "setprop persist.adb.tls_server.enable 1; echo tls-ok");
      int port = 0;
      for (int i = 0; i < 15; i++) {
        String p = Shell.run("getprop service.adb.tls.port").trim();
        try {
          port = Integer.parseInt(p);
        } catch (Throwable ignored) {
          port = 0;
        }
        if (port > 0) {
          break;
        }
        try {
          Thread.sleep(300L);
        } catch (Throwable ignored) {
        }
      }
      if (port > 0) {
        savePort(port);
        livePort = port;
        useTls = true;
      }
      ready = false;
      status = "配置已写入，尚未验证连接";
      lastError = "";
      return "配置已写入，尚未验证连接；密钥："
          + (r1.trim().isEmpty() ? "ok" : r1.trim())
          + "   端口："
          + (port > 0 ? String.valueOf(port) : "未拿到")
          + "（无线调试未开启时端口不会真正连通）";
    } catch (Throwable t) {
      return "失败: " + t;
    }
  }

  // ===================== 端口发现 =====================

  private static String localGetprop(String name) {
    try {
      Process p = Runtime.getRuntime().exec(new String[] {"/system/bin/getprop", name});
      java.io.BufferedReader r =
          new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
      String line = r.readLine();
      r.close();
      try { p.waitFor(); } catch (Throwable ignored) {}
      return line == null ? "" : line.trim();
    } catch (Throwable ignored) {
      return "";
    }
  }

  public static int discover(boolean deepScan) {
    init(ctx);
    if (ctx == null) {
      return 0;
    }
    if (android.os.Build.VERSION.SDK_INT >= 30) {
      try {
        if (android.provider.Settings.Global.getInt(
                ctx.getContentResolver(), "adb_wifi_enabled", 0) != 1) {
          ready = false;
          lastError = "无线调试未开启";
          status = "未连接：无线调试未开启";
          return 0;
        }
      } catch (Throwable ignored) {
      }
    }
    // 0) 上次成功的端口（不再使用老式明文 5555）
    if (lastGoodPort != 0 && lastGoodPort != 5555) {
      int m = knockMode(lastGoodPort);
      if (m != 0) {
        livePort = lastGoodPort;
        useTls = m == 2;
        return livePort;
      }
    }
    // 1) 先直接读系统属性（App 自己读 getprop 即可，不再依赖特权通道）；
    //    只有读不到时才尝试 Root/Shizuku（且受引擎通道门控）。
    int propPort = 0;
    try {
      String prop = localGetprop("service.adb.tls.port");
      if (prop == null || prop.isEmpty()) {
        if (RootShell.isAvailable()) {
          prop = RootShell.run("getprop service.adb.tls.port");
        } else if (Shell.useShizuku() && ShizukuHelper.hasPermission()) {
          prop = ShizukuHelper.run("getprop service.adb.tls.port", null);
        }
      }
      if (prop != null) {
        try {
          propPort = Integer.parseInt(prop.trim());
        } catch (Throwable ignored) {
          propPort = 0;
        }
      }
    } catch (Throwable ignored) {
    }
    if (propPort > 0) {
      int m = knockMode(propPort);
      if (m == 2) {
        livePort = propPort;
        useTls = true;
        savePort(propPort);
        return livePort;
      }
    }
    // 2) mDNS 发现（_adb-tls-connect._tcp），收集所有候选端口后逐个验证。
    //    旧会话可能还残留在 mDNS 缓存里（端口已失效），不能只取第一个/最后一个。
    startNsdDiscovery();
    long waitUntil = System.currentTimeMillis() + 2200L;
    while (System.currentTimeMillis() < waitUntil && nsdPorts.isEmpty()) {
      try {
        Thread.sleep(150L);
      } catch (Throwable ignored) {
      }
    }
    if (!nsdPorts.isEmpty()) {
      try {
        Thread.sleep(350L); // 给同时解析出的其它服务一点时间
      } catch (Throwable ignored) {
      }
    }
    java.util.List<Integer> nsdList;
    synchronized (nsdPorts) {
      nsdList = new ArrayList<Integer>(nsdPorts);
    }
    stopNsdDiscovery();
    for (Integer np : nsdList) {
      if (np == null) continue;
      int m = knockMode(np.intValue());
      if (m == 2) {
        livePort = np.intValue();
        useTls = true;
        nsdPort = np.intValue();
        nsdPorts.clear();
        savePort(livePort);
        return livePort;
      }
    }
    // 3) /proc/net/tcp 里挑监听端口（多数 ROM 上 App 读不到，读不到就算）
    //    不再回退老式明文 5555：那需要另一套 AUTH，且会和无线调试 TLS 混淆。
    List<Integer> cand = new ArrayList<Integer>();
    for (Integer p : procListenPorts()) {
      if (p.intValue() >= 1024) {
        cand.add(p);
      }
    }
    int hit = probePorts(cand);
    if (hit != 0) {
      livePort = hit;
      useTls = lastProbeTls == 1;
      savePort(hit);
      return hit;
    }
    if (!deepScan) {
      return 0;
    }
    // 5) 深度扫描（用户点「扫描并连接」才走这里）
    List<Integer> range = new ArrayList<Integer>();
    for (int p = 30000; p <= 55000; p++) {
      range.add(Integer.valueOf(p));
    }
    hit = probePorts(range);
    if (hit == 0) {
      return 0;
    }
    livePort = hit;
    useTls = lastProbeTls == 1;
    savePort(hit);
    return hit;
  }

  /** 探测一个端口：0=不是 adb，1=明文 ADB，2=TLS（需要 STLS 升级） */
  private static int knockMode(int port) {
    Socket socket = null;
    try {
      socket = new Socket();
      socket.connect(new InetSocketAddress(HOST, port), 300);
      socket.setSoTimeout(1200);
      send(socket.getOutputStream(), C_CNXN, VERSION, MAXDATA, "host::\u0000".getBytes("UTF-8"));
      int cmd =
          ByteBuffer.wrap(readFully(socket.getInputStream(), 24))
              .order(ByteOrder.LITTLE_ENDIAN)
              .getInt();
      if (cmd == C_STLS) {
        return 2;
      }
      if (cmd == C_AUTH || cmd == C_CNXN) {
        return 1;
      }
    } catch (Throwable ignored) {
    } finally {
      closeQuietly(socket);
    }
    return 0;
  }

  private static int probePorts(List<Integer> ports) {
    if (ports == null || ports.isEmpty()) {
      return 0;
    }
    ExecutorService pool = Executors.newFixedThreadPool(Math.min(48, ports.size()));
    try {
      List<Future<Integer>> futures = new ArrayList<Future<Integer>>();
      for (final Integer p : ports) {
        futures.add(
            pool.submit(
                new Callable<Integer>() {
                  public Integer call() {
                    int m = knockMode(p.intValue());
                    if (m != 2) {
                      return Integer.valueOf(0);
                    }
                    lastProbeTls = 2;
                    return p;
                  }
                }));
      }
      for (Future<Integer> f : futures) {
        try {
          Integer v = f.get(7L, TimeUnit.SECONDS);
          if (v != null && v.intValue() != 0) {
            return v.intValue();
          }
        } catch (Throwable ignored) {
        }
      }
      return 0;
    } finally {
      pool.shutdownNow();
    }
  }

  private static List<Integer> procListenPorts() {
    Set<Integer> out = new LinkedHashSet<Integer>();
    collectProc("/proc/net/tcp", out);
    collectProc("/proc/net/tcp6", out);
    return new ArrayList<Integer>(out);
  }

  private static void collectProc(String path, Set<Integer> out) {
    BufferedReader r = null;
    try {
      r = new BufferedReader(new FileReader(path));
      String line = r.readLine();
      while ((line = r.readLine()) != null) {
        String[] f = line.trim().split("\\s+");
        if (f.length < 4 || !"0A".equals(f[3])) {
          continue;
        }
        int idx = f[1].lastIndexOf(58);
        if (idx < 0) {
          continue;
        }
        int p = Integer.parseInt(f[1].substring(idx + 1), 16);
        if (p >= 1024) {
          out.add(Integer.valueOf(p));
        }
      }
    } catch (Throwable ignored) {
    } finally {
      if (r != null) {
        try {
          r.close();
        } catch (Throwable ignored) {
        }
      }
    }
  }

  public static void startNsdDiscovery() {
    if (ctx == null || System.currentTimeMillis() - nsdAt < 8000L) {
      return;
    }
    nsdAt = System.currentTimeMillis();
    try {
      try {
        if (nsdLock == null) nsdLock = multicastLock(ctx);
      } catch (Throwable ignored) {
      }
      final NsdManager manager = (NsdManager) ctx.getSystemService("servicediscovery");
      if (manager == null) {
        return;
      }
      try {
        if (nsdListener != null) manager.stopServiceDiscovery(nsdListener);
      } catch (Throwable ignored) {
      }
      nsdListener = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String type) {}

            public void onDiscoveryStopped(String type) {}

            public void onServiceFound(NsdServiceInfo info) {
              try {
                manager.resolveService(
                    info,
                    new NsdManager.ResolveListener() {
                      public void onResolveFailed(NsdServiceInfo i, int code) {}

                      public void onServiceResolved(NsdServiceInfo i) {
                        int port = i.getPort();
                        if (port <= 0) return;
                        nsdPort = port;
                        nsdPorts.add(Integer.valueOf(port));
                        Log.i(TAG, "mDNS 发现无线调试端口 " + port);
                      }
                    });
              } catch (Throwable ignored) {
              }
            }

            public void onServiceLost(NsdServiceInfo info) {}

            public void onStartDiscoveryFailed(String type, int code) {}

            public void onStopDiscoveryFailed(String type, int code) {}
          };
      manager.discoverServices(
          "_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, nsdListener);

    } catch (Throwable t) {
      Log.w(TAG, "mDNS 发现失败: " + t);
    }
  }

  private static void stopNsdDiscovery() {
    try {
      NsdManager manager = (NsdManager) ctx.getSystemService("servicediscovery");
      if (manager != null && nsdListener != null) {
        manager.stopServiceDiscovery(nsdListener);
      }
    } catch (Throwable ignored) {
    }
    nsdListener = null;
    try {
      if (nsdLock != null) {
        nsdLock.release();
        nsdLock = null;
      }
    } catch (Throwable ignored) {
    }
  }

  public static int nsdPort() {
    return nsdPort;
  }

  /** mDNS 需要多播锁（部分 ROM 不加锁收不到广播） */
  public static WifiManager.MulticastLock multicastLock(Context context) {
    try {
      WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService("wifi");
      if (wm != null) {
        WifiManager.MulticastLock l = wm.createMulticastLock("lk-adb");
        l.setReferenceCounted(false);
        l.acquire();
        return l;
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  // ===================== 连接 / 执行 =====================

  /** 建立一条 ADB transport（TLS 或明文），并完成握手（拿到 CNXN banner）。 */
  private static Session openSession(int port, boolean tlsWanted) throws Exception {
    Socket raw = new Socket();
    raw.connect(new InetSocketAddress(HOST, port), 2500);
    raw.setSoTimeout(15000);
    InputStream in = raw.getInputStream();
    OutputStream out = raw.getOutputStream();

    send(out, C_CNXN, VERSION, MAXDATA, "host::\u0000".getBytes("UTF-8"));
    ByteBuffer hb = ByteBuffer.wrap(readFully(in, 24)).order(ByteOrder.LITTLE_ENDIAN);
    int cmd = hb.getInt();
    int arg0 = hb.getInt();
    hb.getInt();
    int len = hb.getInt();
    hb.getInt();
    hb.getInt();
    byte[] data = len > 0 ? readFully(in, len) : EMPTY;

    Socket sock = raw;
    if (cmd == C_STLS) {
      // Android 11+ 无线调试：原地升级 TLS
      send(out, C_STLS, STLS_VERSION, 0, EMPTY);
      SSLSocket ssl =
          (SSLSocket) sslContext().getSocketFactory().createSocket(raw, HOST, port, true);
      ssl.setUseClientMode(true);
      ssl.setSoTimeout(15000);
      try {
        ssl.setEnabledProtocols(new String[] {"TLSv1.3"});
      } catch (Throwable ignored) {
      }
      ssl.startHandshake();
      sock = ssl;
      in = ssl.getInputStream();
      out = ssl.getOutputStream();
      int c2 = readCmd(in);
      if (c2 != C_CNXN) {
        throw new IOException("TLS 后未收到 CNXN banner: 0x" + Integer.toHexString(c2));
      }
      useTls = true;
      Log.i(TAG, "STLS→TLS 握手成功 port=" + port + " proto=" + ssl.getSession().getProtocol());
    } else if (cmd == C_CNXN) {
      useTls = false;
    } else if (cmd == C_AUTH) {
      if (port != 5555) {
        throw new IOException("端口 " + port + " 是明文 AUTH，不是无线调试 TLS 端口（已跳过）");
      }
      if (!plainAuth(in, out, arg0, data)) {
        throw new IOException("明文 AUTH 失败：" + lastError);
      }
      useTls = false;
    } else {
      throw new IOException("不是 ADB 端口: 0x" + Integer.toHexString(cmd));
    }

    Session s = new Session();
    s.raw = raw;
    s.tls = sock instanceof SSLSocket ? sock : null;
    s.in = sock.getInputStream();
    s.out = sock.getOutputStream();
    s.lastUsed = System.currentTimeMillis();
    return s;
  }

  /** 老式明文 ADB 的 AUTH 签名流程（Android 11+ 无线调试不使用） */
  private static boolean plainAuth(
      InputStream in, OutputStream out, int firstArg0, byte[] firstData) throws Exception {
    PrivateKey key = loadPrivateKey();
    byte[] sigData = firstData;
    int sigTries = 0;
    while (true) {
      if (firstArg0 == C_CNXN) {
        return true;
      }
      if (firstArg0 != C_AUTH) {
        return false;
      }
      if (firstArg0 == C_AUTH && sigData == null) {
        return false;
      }
      sigTries++;
      String alg = sigTries <= 2 ? "SHA1withRSA" : "SHA256withRSA";
      Signature sig = Signature.getInstance(alg);
      sig.initSign(key);
      sig.update(sigData);
      send(out, C_AUTH, AUTH_SIGNATURE, 0, sig.sign());
      ByteBuffer hb = ByteBuffer.wrap(readFully(in, 24)).order(ByteOrder.LITTLE_ENDIAN);
      int cmd = hb.getInt();
      int a0 = hb.getInt();
      hb.getInt();
      int len = hb.getInt();
      hb.getInt();
      hb.getInt();
      byte[] data = len > 0 ? readFully(in, len) : EMPTY;
      firstArg0 = cmd;
      sigData = data;
      if (cmd == C_CNXN) {
        return true;
      }
      if (cmd == C_AUTH && a0 == AUTH_TOKEN) {
        if (sigTries > 6) {
          lastError = "AUTH 签名被拒绝（公钥未授权？）";
          return false;
        }
        continue;
      }
      return false;
    }
  }

  private static int readCmd(InputStream in) throws Exception {
    ByteBuffer hb = ByteBuffer.wrap(readFully(in, 24)).order(ByteOrder.LITTLE_ENDIAN);
    int cmd = hb.getInt();
    hb.getInt();
    hb.getInt();
    int len = hb.getInt();
    hb.getInt();
    hb.getInt();
    if (len > 0) {
      readFully(in, len);
    }
    return cmd;
  }

  private static String runOn(Session session, String cmdline, int timeoutMs) throws Exception {
    Socket sock = session.tls != null ? session.tls : session.raw;
    sock.setSoTimeout(timeoutMs);
    int localId = session.nextId++;
    send(session.out, C_OPEN, localId, 0, ("shell:" + cmdline + "\u0000").getBytes("UTF-8"));
    StringBuilder sb = new StringBuilder();
    int remoteId = -1;
    while (true) {
      ByteBuffer hb = ByteBuffer.wrap(readFully(session.in, 24)).order(ByteOrder.LITTLE_ENDIAN);
      int cmd = hb.getInt();
      int a0 = hb.getInt();
      int a1 = hb.getInt();
      int len = hb.getInt();
      hb.getInt();
      hb.getInt();
      byte[] data = len > 0 ? readFully(session.in, len) : EMPTY;
      if (remoteId < 0) {
        if (cmd == C_OKAY && a1 == localId) {
          remoteId = a0;
        } else if (cmd == C_CLSE && a1 == localId) {
          return "";
        }
        continue;
      }
      if (cmd == C_WRTE && a1 == localId) {
        sb.append(new String(data, "UTF-8"));
        send(session.out, C_OKAY, localId, remoteId, EMPTY);
      } else if (cmd == C_CLSE && a1 == localId) {
        return sb.toString();
      }
    }
  }

  private static void closeSession() {
    Session s = sess;
    sess = null;
    if (s == null) {
      return;
    }
    closeQuietly(s.tls);
    closeQuietly(s.raw);
  }

  private static void closeSessionLocked() {
    synchronized (LOCK) {
      closeSession();
    }
  }

  private static void closeQuietly(Socket s) {
    if (s != null) {
      try {
        s.close();
      } catch (Throwable ignored) {
      }
    }
  }

  private static boolean isMutating(String c) {
    if (c == null) return false;
    String s = c.toLowerCase();
    return s.contains("pm install") || s.contains("pm uninstall") || s.contains("pm clear")
        || s.contains("pm enable") || s.contains("pm disable") || s.contains("pm suspend")
        || s.contains("pm unsuspend") || s.contains("pm grant") || s.contains("pm revoke")
        || s.contains("cmd package") || s.contains("appops set") || s.contains("settings put")
        || s.contains("settings delete") || s.contains("am force-stop") || s.contains("rm -")
        || s.contains("mv ") || s.contains("cp ") || s.contains("chmod ")
        || s.contains("iptables ") || s.contains("kill -");
  }

  private static String exec(String cmdline, int timeoutMs, boolean deepScan) throws Exception {
    init(ctx);
    if (ctx == null) {
      return "";
    }
    if (Looper.myLooper() != null && Looper.myLooper() == Looper.getMainLooper()) {
      Log.w(TAG, "跳过主线程上的无线ADB调用（网络不允许在主线程）：" + cmdline);
      return "";
    }
    synchronized (LOCK) {
      long now = System.currentTimeMillis();
      if (now < cooldownUntil) {
        return "";
      }
      if (sess != null && (now - sess.lastUsed > 120000L || sess.nextId > 4000)) {
        closeSession();
      }
      for (int attempt = 1; attempt <= 2; attempt++) {
        try {
          if (sess == null) {
            int port = livePort != 0 ? livePort : discover(deepScan);
            if (port == 0) {
              ready = false;
              if (lastError.isEmpty()) {
                lastError = "没有发现无线调试端口（开发者选项 → 无线调试 要打开）";
              }
              return "";
            }
            Session s = openSession(port, useTls);
            if (s == null) {
              ready = false;
              return "";
            }
            sess = s;
            livePort = port;
          }
          String out = runOn(sess, cmdline, timeoutMs);
          sess.lastUsed = System.currentTimeMillis();
          sslFailures = 0;
          cooldownUntil = 0L;
          ready = true;
          readyAt = System.currentTimeMillis();
          return out;
        } catch (Throwable t) {
          ready = false;
          Log.w(TAG, "会话异常（第 " + attempt + " 次），重连：" + t);
          lastError = String.valueOf(t);
          closeSession();
          String em = String.valueOf(t);
          if (isMutating(cmdline)) {
            // mutation 可能已送达/执行；不自动重试，避免重复卸载/重复设置
            Log.w(TAG, "mutation 执行异常，不重试: " + cmdline);
            break;
          }
          if (em.contains("SSL") || em.contains("CERTIFICATE") || em.contains("certificate")) {
            sslFailures++;
            long backoff = sslFailures >= 3 ? 600000L : 120000L;
            cooldownUntil = System.currentTimeMillis() + backoff;
            livePort = 0;
            lastGoodPort = 0;
            ready = false;
            status = "无线调试需重新配对";
            lastError = "无线调试端口/证书已变化，请重新配对（已暂停重试）";
            try {
              if (ctx != null) {
                ctx.getSharedPreferences("lk_prefs", 0).edit().remove("adb_port").apply();
              }
            } catch (Throwable ignored) {
            }
            Log.i(TAG, "无线ADB 证书/端口失效，退避 " + (backoff / 1000) + "s 并清除旧端口");
            break;
          }
        }
      }
      return "";
    }
  }

  public static String run(String cmd) {
    if (Shell.a11yMode() && !YunMode.active()) return "";
    try {
      return exec(cmd, 15000, false);
    } catch (Throwable t) {
      Log.w(TAG, "adb run 失败: " + t);
      return "";
    }
  }

  /** 同步探测一次（只能在后台线程调用） */
  public static boolean probe() {
    init(ctx);
    if (ctx == null) {
      return false;
    }
    if (android.os.Build.VERSION.SDK_INT >= 30) {
      try {
        if (android.provider.Settings.Global.getInt(
                ctx.getContentResolver(), "adb_wifi_enabled", 0) != 1) {
          ready = false;
          status = "未连接：无线调试未开启";
          return false;
        }
      } catch (Throwable ignored) {
      }
    }
    if (System.currentTimeMillis() < cooldownUntil) {
      return false;
    }
    if (probing) {
      return ready;
    }
    probing = true;
    try {
      String out = exec("echo adb-ok", 10000, false);
      boolean ok = out != null && out.contains("adb-ok");
      ready = ok;
      readyAt = System.currentTimeMillis();
      probeAt = readyAt;
      if (ok) {
        status = "已连接 · 端口 " + livePort + (useTls ? "（TLS）" : "（明文）");
        Log.i(TAG, "无线ADB 已连接 port=" + livePort + " tls=" + useTls);
        savePort(livePort);
      } else {
        status = lastError.isEmpty() ? "未连接（端口没发现，或手机上没点允许）" : ("未连接：" + lastError);
      }
      try { Cap.refreshNow(); } catch (Throwable ignored) {}
      return ok;
    } catch (Throwable t) {
      ready = false;
      status = "未连接：" + t;
      return false;
    } finally {
      probing = false;
    }
  }

  public static void probeIfStale(long minIntervalMs) {
    long now = System.currentTimeMillis();
    if (probing || now - probeAt < minIntervalMs) {
      return;
    }
    probeAt = now;
    Bg.run(
            new Runnable() {
              public void run() {
                try {
                  Adb.probe();
                } catch (Throwable ignored) {
                }
              }
            });
  }

  public static boolean scanNow() {
    init(ctx);
    if (ctx == null) {
      return false;
    }
    status = "正在扫描…";
    // 已连接时不要先拆会话再重新发现；直接探测现有连接，避免每次点扫描都等一轮。
    if (livePort != 0 && probe()) return true;
    closeSessionLocked();
    livePort = 0;
    // 默认不做 30000-55000 的全端口深度扫描；无 root 时优先靠 mDNS/配对，
    // 否则 2.5 万端口串行探测会把“扫描并连接”拖到几十秒。
    if (discover(false) != 0) {
      return probe();
    }
    ready = false;
    status = "没找到无线调试端口（开发者选项 → 无线调试 要打开）";
    return false;
  }

  // ===================== ADB 报文 =====================

  private static void send(OutputStream os, int cmd, int a0, int a1, byte[] data) throws Exception {
    CRC32 crc = new CRC32();
    crc.update(data);
    ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
    b.putInt(cmd);
    b.putInt(a0);
    b.putInt(a1);
    b.putInt(data.length);
    b.putInt((int) crc.getValue());
    b.putInt(cmd ^ 0xFFFFFFFF);
    b.put(data);
    os.write(b.array());
    os.flush();
  }

  private static byte[] readFully(InputStream in, int n) throws Exception {
    byte[] buf = new byte[n];
    int off = 0;
    while (off < n) {
      int r = in.read(buf, off, n - off);
      if (r <= 0) {
        throw new EOFException("adb stream closed");
      }
      off += r;
    }
    return buf;
  }

  /** 打开系统「开发者选项」，方便用户手动开无线调试 */
  public static void openDevSettings(Context context) {
    try {
      Intent i = new Intent("android.settings.APPLICATION_DEVELOPMENT_SETTINGS");
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      context.startActivity(i);
    } catch (Throwable t) {
      try {
        Intent i2 = new Intent("android.settings.SETTINGS");
        i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(i2);
      } catch (Throwable ignored) {
      }
    }
  }
}
