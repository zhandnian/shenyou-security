package com.maojieshenyou.app;

/** v5.44：已知同机高权限配套/测试应用，自动处置时互不攻击。 */
public final class MutualPeers {
  private static final String[] PEERS = {
    "com.maopai.fakeshield", "com.youlong.hd", "com.youlong.tool"
  };

  private MutualPeers() {}

  public static boolean isPeer(String pkg) {
    if (pkg == null) return false;
    for (String p : PEERS) if (p.equals(pkg)) return true;
    return false;
  }
}
