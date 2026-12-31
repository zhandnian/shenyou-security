package com.maojieshenyou.app;

/** 构建时固定的发布签名证书 SHA-256（hex）。用于自校验，禁止运行时用当前签名覆盖基线。 */
public final class AppPin {
  private AppPin() {}

  /** 与 build/keystore 及 rules.conf 的 e0c092c2 前缀对应的证书指纹。 */
  public static final String SIGNING_SHA256 =
      "e0c092c27c2168699954ef37ac3011929dc05198803e6ba3deecce8d937f5009";
}
