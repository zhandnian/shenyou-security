package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/** v11.3：启动时检查官网版本（唯一联网点，只 GET 一个 JSON）。 */
public final class UpdateCheck {
  private static final String URL_JSON = "https://maopai.pages.dev/version.json";
  private static volatile long lastAt = 0L;

  private UpdateCheck() {}

    /** 启动时 GET version.json，仅提示新版本，不上传任何数据。 */
public static void check(final Activity a) {
    if (a == null) return;
    long now = System.currentTimeMillis();
    if (now - lastAt < 6 * 3600 * 1000L) return;
    lastAt = now;
    Bg.run("lk-update-check", 
            new Runnable() {
              public void run() {
                HttpURLConnection c = null;
                try {
                  c = (HttpURLConnection) new URL(URL_JSON).openConnection();
                  c.setConnectTimeout(6000);
                  c.setReadTimeout(6000);
                  c.setRequestProperty("Accept", "application/json");
                  if (c.getResponseCode() != 200) return;
                  BufferedReader r =
                      new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
                  StringBuilder sb = new StringBuilder();
                  String line;
                  while ((line = r.readLine()) != null) sb.append(line);
                  r.close();
                  JSONObject o = new JSONObject(sb.toString());
                  final int remoteCode = o.optInt("versionCode", 0);
                  final String remoteName = o.optString("versionName", "");
                  final String apk = o.optString("apk", "");
                  int local = 0;
                  try {
                    local =
                        (int)
                            (a.getPackageManager()
                                .getPackageInfo(a.getPackageName(), 0)
                                .versionCode);
                  } catch (Throwable ignored) {
                  }
                  if (remoteCode <= local || remoteName.isEmpty()) return;
                  final int skipped =
                      a.getSharedPreferences("lk_prefs", 0).getInt("skip_version", 0);
                  if (remoteCode <= skipped) return;
                  final String url = "https://maopai.pages.dev/" + apk;
                  a.runOnUiThread(
                      new Runnable() {
                        public void run() {
                          new AlertDialog.Builder(a)
                              .setTitle("发现新版本 v" + remoteName)
                              .setMessage("当前版本已可升级。\n\n只下载 APK，不会上传任何数据。")
                              .setPositiveButton(
                                  "去下载",
                                  new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int w) {
                                      try {
                                        a.startActivity(
                                            new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                                      } catch (Throwable ignored) {
                                      }
                                    }
                                  })
                              .setNeutralButton(
                                  "忽略此版本",
                                  new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int w) {
                                      a.getSharedPreferences("lk_prefs", 0)
                                          .edit()
                                          .putInt("skip_version", remoteCode)
                                          .apply();
                                    }
                                  })
                              .setNegativeButton("以后再说", null)
                              .show();
                        }
                      });
                } catch (Throwable ignored) {
                } finally {
                  try {
                    if (c != null) c.disconnect();
                  } catch (Throwable ignored) {
                  }
                }
              }
            });
  }
}
