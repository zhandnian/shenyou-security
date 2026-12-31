package com.maojieshenyou.app;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/** v5.04：从通知直接回复 6 位配对码 */
public class PairReplyReceiver extends BroadcastReceiver {
  public static final String ACTION = "com.maojieshenyou.app.PAIR_CODE";
  public static final String KEY = "pair_code";

  @Override
  public void onReceive(Context context, Intent intent) {
    try {
      Bundle results = RemoteInput.getResultsFromIntent(intent);
      String code = results != null ? results.getString(KEY) : null;
      if (code == null) code = intent.getStringExtra(KEY);
      if (code == null) return;
      code = code.trim();
      Log.i("LKKiller", "PairReplyReceiver 收到配对码，长度=" + code.length());
      MainKeepService.pairWithCode(context.getApplicationContext(), code);
    } catch (Throwable t) {
      Log.w("LKKiller", "PairReplyReceiver error: " + t);
    }
  }
}
