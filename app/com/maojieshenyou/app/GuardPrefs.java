package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 主进程写 SharedPreferences，:guard 进程只读磁盘快照。
 *
 * <p>:guard 的 SharedPreferences 实例不会随主进程 apply() 刷新；守卫巡检如果读旧白名单/旧总开关，
 * 可能误处置或无法停止。这里按进程区分：主进程走正常 SharedPreferences，守卫进程每次从
 * lk_prefs.xml 读最新值，不依赖跨进程缓存。
 */
public final class GuardPrefs {
  private static final Object LOCK = new Object();

  private GuardPrefs() {}

  private static boolean isGuardProcess() {
    try {
      String p = android.app.Application.getProcessName();
      if (p != null) return p.endsWith(":guard");
    } catch (Throwable ignored) {
      // API < 28 没有 Application.getProcessName，走 /proc/self/cmdline
    }
    try {
      byte[] b = new byte[256];
      java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/cmdline");
      int n = in.read(b);
      in.close();
      if (n > 0) {
        String p = new String(b, 0, n, "UTF-8");
        int z = p.indexOf(0);
        if (z > 0) p = p.substring(0, z);
        return p.endsWith(":guard");
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  public static boolean getBoolean(Context c, String key, boolean def) {
    if (c == null) return def;
    if (!isGuardProcess()) return c.getSharedPreferences("lk_prefs", 0).getBoolean(key, def);
    Object v = read(c, key);
    return v instanceof Boolean ? ((Boolean) v).booleanValue() : def;
  }

  public static int getInt(Context c, String key, int def) {
    if (c == null) return def;
    if (!isGuardProcess()) return c.getSharedPreferences("lk_prefs", 0).getInt(key, def);
    Object v = read(c, key);
    return v instanceof Number ? ((Number) v).intValue() : def;
  }

  public static long getLong(Context c, String key, long def) {
    if (c == null) return def;
    if (!isGuardProcess()) return c.getSharedPreferences("lk_prefs", 0).getLong(key, def);
    Object v = read(c, key);
    return v instanceof Number ? ((Number) v).longValue() : def;
  }

  public static String getString(Context c, String key, String def) {
    if (c == null) return def;
    if (!isGuardProcess()) return c.getSharedPreferences("lk_prefs", 0).getString(key, def);
    Object v = read(c, key);
    return v instanceof String ? (String) v : def;
  }

  public static Set<String> getStringSet(Context c, String key, Set<String> def) {
    if (c == null) return def;
    if (!isGuardProcess()) {
      return c.getSharedPreferences("lk_prefs", 0).getStringSet(key, def);
    }
    Object v = read(c, key);
    if (v instanceof Set) {
      Set<String> out = new HashSet<>();
      for (Object o : (Set<?>) v) if (o != null) out.add(String.valueOf(o));
      return out;
    }
    return def;
  }

  private static Object read(Context c, String key) {
    synchronized (LOCK) {
      try {
        File f = new File(c.getApplicationInfo().dataDir, "shared_prefs/lk_prefs.xml");
        if (!f.isFile()) return null;
        Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f);
        Element root = d.getDocumentElement();
        if (root == null) return null;
        NodeList nodes = root.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
          Node n = nodes.item(i);
          if (n.getNodeType() != Node.ELEMENT_NODE) continue;
          Element e = (Element) n;
          if (!key.equals(e.getAttribute("name"))) continue;
          String tag = e.getTagName();
          // SharedPreferences 的 boolean/int/long/float 存在 value 属性里，不是文本节点。
          if ("boolean".equals(tag)) return Boolean.valueOf(e.getAttribute("value"));
          if ("int".equals(tag)) return Integer.valueOf(e.getAttribute("value"));
          if ("long".equals(tag)) return Long.valueOf(e.getAttribute("value"));
          if ("float".equals(tag)) return Float.valueOf(e.getAttribute("value"));
          if ("string".equals(tag)) return e.getTextContent();
          if ("set".equals(tag)) {
            Set<String> out = new HashSet<>();
            NodeList kids = e.getChildNodes();
            for (int j = 0; j < kids.getLength(); j++) {
              Node k = kids.item(j);
              if (k.getNodeType() == Node.ELEMENT_NODE) out.add(k.getTextContent());
            }
            return out;
          }
        }
      } catch (Throwable ignored) {
      }
      return null;
    }
  }
}
