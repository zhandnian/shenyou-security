package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * 自动更新：每次进入主页（onResume）都检查一次官网 version.json；有新版就提示一次。
 * 只 GET 一个 JSON，不上传任何数据；“以后再说”只关闭本次提示，下次进页面仍会提示。
 */
public final class UpdateCheck {
  private static final String BASE = "https://maopai.pages.dev/";
  private static final String URL_JSON = BASE + "version.json";
  private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);
  private static volatile boolean dialogShowing = false;

  private UpdateCheck() {}

  public static void check(final Activity a) {
    if (a == null || a.isFinishing()) return;
    if (dialogShowing || !IN_FLIGHT.compareAndSet(false, true)) return;
    Bg.run(
        "lk-update-check",
        new Runnable() {
          public void run() {
            HttpURLConnection c = null;
            try {
              c = (HttpURLConnection) new URL(URL_JSON + "?t=" + System.currentTimeMillis()).openConnection();
              c.setConnectTimeout(6000);
              c.setReadTimeout(6000);
              c.setUseCaches(false);
              c.setRequestProperty("Accept", "application/json");
              c.setRequestProperty("Cache-Control", "no-cache");
              c.setRequestProperty("Pragma", "no-cache");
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
              final String notes = o.optString("notes", "");
              final String remotePkg = o.optString("package", "");
              int localCode = 0;
              String localName = "";
              try {
                android.content.pm.PackageInfo pi =
                    a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
                localCode = (int) pi.versionCode;
                localName = pi.versionName == null ? "" : pi.versionName;
              } catch (Throwable ignored) {
              }
              if (remoteCode <= localCode || remoteName.isEmpty() || apk.isEmpty()) return;
              final String url =
                  (apk.startsWith("http://") || apk.startsWith("https://")) ? apk : BASE + apk;
              final boolean crossPkg =
                  remotePkg != null && !remotePkg.isEmpty() && !remotePkg.equals(a.getPackageName());
              final String msg =
                  "当前版本：v" + localName + "（" + localCode + "）\n"
                      + "新版本：v" + remoteName + "（" + remoteCode + "）"
                      + (notes.isEmpty() ? "" : "\n\n" + notes)
                      + (crossPkg
                          ? "\n\n注意：新版包名为 " + remotePkg + "，会安装为新应用，旧包需要手动卸载。"
                          : "")
                      + "\n\n只下载 APK，不会上传任何数据。";
              a.runOnUiThread(
                  new Runnable() {
                    public void run() {
                      if (a.isFinishing() || dialogShowing) return;
                      try {
                        dialogShowing = true;
                        AlertDialog d =
                            new AlertDialog.Builder(a)
                                .setTitle("发现新版本 v" + remoteName)
                                .setMessage(msg)
                                .setPositiveButton(
                                    "去下载",
                                    new DialogInterface.OnClickListener() {
                                      @Override
                                      public void onClick(DialogInterface x, int w) {
                                        try {
                                          a.startActivity(
                                              new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                                        } catch (Throwable ignored) {
                                        }
                                      }
                                    })
                                .setNegativeButton("以后再说", null)
                                .create();
                        d.setOnDismissListener(
                            new DialogInterface.OnDismissListener() {
                              public void onDismiss(DialogInterface x) {
                                dialogShowing = false;
                              }
                            });
                        d.show();
                      } catch (Throwable t) {
                        dialogShowing = false;
                      }
                    }
                  });
            } catch (Throwable ignored) {
            } finally {
              try {
                if (c != null) c.disconnect();
              } catch (Throwable ignored) {
              }
              IN_FLIGHT.set(false);
            }
          }
        });
  }
}
