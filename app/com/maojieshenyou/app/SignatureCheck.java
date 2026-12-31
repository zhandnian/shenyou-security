package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.os.Build;
import java.security.MessageDigest;

/** v11.3：自身签名校验，防重打包/替换。 */
public final class SignatureCheck {
  private static final String CERT =
      "e0c092c27c2168699954ef37ac3011929dc05198803e6ba3deecce8d937f5009";

  private SignatureCheck() {}

  public static boolean verify(Context c) {
    try {
      PackageInfo pi;
      if (Build.VERSION.SDK_INT >= 28) {
        pi =
            c.getPackageManager()
                .getPackageInfo(
                    c.getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
        if (pi.signingInfo == null) return false;
        Signature[] arr =
            pi.signingInfo.hasMultipleSigners()
                ? pi.signingInfo.getApkContentsSigners()
                : pi.signingInfo.getSigningCertificateHistory();
        return matches(arr);
      }
      pi =
          c.getPackageManager()
              .getPackageInfo(c.getPackageName(), android.content.pm.PackageManager.GET_SIGNATURES);
      return matches(pi.signatures);
    } catch (Throwable t) {
      return false;
    }
  }

  private static boolean matches(Signature[] arr) {
    if (arr == null || arr.length == 0) return false;
    try {
      for (Signature s : arr) {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(s.toByteArray());
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        if (CERT.equals(sb.toString())) return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }
}
