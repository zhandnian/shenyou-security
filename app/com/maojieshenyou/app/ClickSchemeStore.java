package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** 连点方案的持久化：多方案、点位、间隔、重复轮数、置顶和当前方案。 */
final class ClickSchemeStore {
  private static final String PREFS = "lk_prefs";
  private static final String KEY = "clicker_schemes_v1";
  private static final int MAX_POINTS = 30;

  private static int idSeq;

  private ClickSchemeStore() {}

  static final class Scheme {
    String id;
    String name;
    boolean pinned;
    List<int[]> points = new ArrayList<>();
    int interval = 100;
    int repeat = 1;
    long createdAt;
  }

  static final class Data {
    List<Scheme> schemes = new ArrayList<>();
    String activeId;
  }

  static Data load(Context c) {
    SharedPreferences sp = c.getSharedPreferences(PREFS, 0);
    String raw = sp.getString(KEY, "");
    if (raw != null && raw.length() > 0) {
      try {
        JSONObject root = new JSONObject(raw);
        Data d = new Data();
        d.activeId = root.optString("active", "");
        JSONArray arr = root.optJSONArray("schemes");
        if (arr != null) {
          for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Scheme s = new Scheme();
            s.id = o.optString("id", newId());
            s.name = o.optString("name", "方案 " + (i + 1));
            s.pinned = o.optBoolean("pinned", false);
            s.interval = Math.max(1, Math.min(2000, o.optInt("interval", 100)));
            s.repeat = Math.max(0, o.optInt("repeat", 1));
            s.createdAt = o.optLong("createdAt", 0L);
            JSONArray pts = o.optJSONArray("points");
            if (pts != null) {
              for (int j = 0; j < pts.length() && s.points.size() < MAX_POINTS; j++) {
                JSONArray p = pts.optJSONArray(j);
                if (p == null || p.length() < 2) continue;
                s.points.add(new int[] {p.optInt(0), p.optInt(1)});
              }
            }
            d.schemes.add(s);
          }
        }
        if (!d.schemes.isEmpty()) {
          normalizeActive(d);
          return d;
        }
      } catch (Throwable ignored) {
      }
    }
    return migrateLegacy(c);
  }

  private static Data migrateLegacy(Context c) {
    SharedPreferences sp = c.getSharedPreferences(PREFS, 0);
    String legacy = sp.getString("clicker_seq", "");
    Data d = new Data();
    Scheme s = newScheme("默认方案");
    s.points = decodeLegacy(legacy);
    s.interval = Math.max(1, Math.min(2000, sp.getInt("clicker_ms", 100)));
    s.repeat = Math.max(0, sp.getInt("clicker_seq_repeat", 1));
    d.schemes.add(s);
    d.activeId = s.id;
    save(c, d);
    return d;
  }

  private static List<int[]> decodeLegacy(String s) {
    List<int[]> out = new ArrayList<>();
    if (s == null || s.trim().isEmpty()) return out;
    for (String part : s.split(";")) {
      String[] xy = part.split(",");
      if (xy.length != 2) continue;
      try {
        out.add(new int[] {Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim())});
        if (out.size() >= MAX_POINTS) break;
      } catch (Throwable ignored) {
      }
    }
    return out;
  }

  static void save(Context c, Data d) {
    try {
      JSONObject root = new JSONObject();
      root.put("active", d.activeId == null ? "" : d.activeId);
      JSONArray arr = new JSONArray();
      for (Scheme s : d.schemes) {
        JSONObject o = new JSONObject();
        o.put("id", s.id);
        o.put("name", s.name);
        o.put("pinned", s.pinned);
        o.put("interval", s.interval);
        o.put("repeat", s.repeat);
        o.put("createdAt", s.createdAt);
        JSONArray pts = new JSONArray();
        for (int[] p : s.points) {
          JSONArray xy = new JSONArray();
          xy.put(p[0]);
          xy.put(p[1]);
          pts.put(xy);
        }
        o.put("points", pts);
        arr.put(o);
      }
      root.put("schemes", arr);
      c.getSharedPreferences(PREFS, 0).edit().putString(KEY, root.toString()).apply();
    } catch (Throwable ignored) {
    }
  }

  private static Scheme newScheme(String name) {
    Scheme s = new Scheme();
    s.id = newId();
    s.name = name;
    s.createdAt = System.currentTimeMillis();
    return s;
  }

  private static String newId() {
    idSeq++;
    return "s" + System.currentTimeMillis() + "_" + idSeq;
  }

  private static void normalizeActive(Data d) {
    if (d.activeId != null && find(d, d.activeId) != null) return;
    d.activeId = d.schemes.isEmpty() ? null : sorted(d).get(0).id;
  }

  static Scheme find(Data d, String id) {
    if (d == null || id == null) return null;
    for (Scheme s : d.schemes) {
      if (id.equals(s.id)) return s;
    }
    return null;
  }

  static Scheme getActive(Context c) {
    Data d = load(c);
    Scheme s = find(d, d.activeId);
    if (s != null) return s;
    if (d.schemes.isEmpty()) return null;
    s = sorted(d).get(0);
    d.activeId = s.id;
    save(c, d);
    return s;
  }

  static Scheme get(Context c, String id) {
    Data d = load(c);
    Scheme s = find(d, id);
    if (s != null) return s;
    return getActive(c);
  }

  static int activeIdIndex(Data d) {
    if (d == null || d.activeId == null) return -1;
    for (int i = 0; i < d.schemes.size(); i++) {
      if (d.activeId.equals(d.schemes.get(i).id)) return i;
    }
    return -1;
  }

  static List<Scheme> sorted(Data d) {
    List<Scheme> out = new ArrayList<>(d.schemes);
    Collections.sort(out, new Comparator<Scheme>() {
      public int compare(Scheme a, Scheme b) {
        if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
        long at = a.createdAt == 0 ? Long.MAX_VALUE : a.createdAt;
        long bt = b.createdAt == 0 ? Long.MAX_VALUE : b.createdAt;
        return at < bt ? -1 : (at > bt ? 1 : 0);
      }
    });
    return out;
  }

  static Scheme create(Context c, String name) {
    Data d = load(c);
    Scheme s = newScheme(cleanName(name));
    d.schemes.add(s);
    d.activeId = s.id;
    save(c, d);
    return s;
  }

  static void saveScheme(Context c, Scheme updated) {
    if (updated == null || updated.id == null) return;
    Data d = load(c);
    boolean replaced = false;
    for (int i = 0; i < d.schemes.size(); i++) {
      if (updated.id.equals(d.schemes.get(i).id)) {
        d.schemes.set(i, updated);
        replaced = true;
        break;
      }
    }
    if (!replaced) d.schemes.add(updated);
    normalizeActive(d);
    save(c, d);
  }

  static void setActive(Context c, String id) {
    Data d = load(c);
    if (find(d, id) == null) return;
    d.activeId = id;
    save(c, d);
  }

  static void rename(Context c, Scheme s, String name) {
    if (s == null) return;
    s.name = cleanName(name);
    saveScheme(c, s);
  }

  static void togglePin(Context c, Scheme s) {
    if (s == null) return;
    s.pinned = !s.pinned;
    saveScheme(c, s);
  }

  static boolean delete(Context c, Scheme s) {
    if (s == null) return false;
    Data d = load(c);
    if (d.schemes.size() <= 1) return false;
    for (int i = 0; i < d.schemes.size(); i++) {
      if (s.id.equals(d.schemes.get(i).id)) {
        d.schemes.remove(i);
        break;
      }
    }
    if (s.id.equals(d.activeId)) d.activeId = null;
    normalizeActive(d);
    save(c, d);
    return true;
  }

  static void saveActivePoints(Context c, Scheme s, List<int[]> points, int interval, int repeat) {
    if (s == null) return;
    s.points = new ArrayList<>();
    for (int[] p : points) {
      if (p != null && p.length >= 2 && s.points.size() < MAX_POINTS) {
        s.points.add(new int[] {p[0], p[1]});
      }
    }
    s.interval = Math.max(1, Math.min(2000, interval));
    s.repeat = Math.max(0, repeat);
    saveScheme(c, s);
  }

  private static String cleanName(String name) {
    String n = name == null ? "" : name.trim();
    if (n.length() > 24) n = n.substring(0, 24);
    return n.isEmpty() ? "未命名方案" : n;
  }
}
