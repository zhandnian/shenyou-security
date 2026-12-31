package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;

/** v5.01：通知点按/动作一键进入无线调试通道页 */
public final class WirelessNotify {
  private WirelessNotify() {}

  public static Intent intent(Context c) {
    Intent it = new Intent(c, WirelessActivity.class);
    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    return it;
  }
}
