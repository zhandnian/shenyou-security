package com.maojieshenyou.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/* loaded from: classes.dex */
public final class AdbTls {
  private static final String KS_PASS = "adbdummy";
  private static final X509TrustManager TRUST_ALL =
      new X509TrustManager() {
        @Override // javax.net.ssl.X509TrustManager
        public void checkClientTrusted(X509Certificate[] x509CertificateArr, String str) {}

        @Override // javax.net.ssl.X509TrustManager
        public void checkServerTrusted(X509Certificate[] x509CertificateArr, String str) {}

        @Override // javax.net.ssl.X509TrustManager
        public X509Certificate[] getAcceptedIssuers() {
          return new X509Certificate[0];
        }
      };

  private AdbTls() {}

  /** v4.98：给 LibADB 配对客户端提供同一把私钥对应的自签证书 */
  public static Certificate certificate(PrivateKey privateKey, RSAPublicKey rSAPublicKey)
      throws Exception {
    return CertificateFactory.getInstance("X.509")
        .generateCertificate(new ByteArrayInputStream(selfSignedCert(privateKey, rSAPublicKey)));
  }

  private static byte[] bitString(byte[] bArr) {
    byte[] bArr2 = new byte[bArr.length + 1];
    bArr2[0] = 0;
    System.arraycopy(bArr, 0, bArr2, 1, bArr.length);
    return der(3, bArr2);
  }

  private static byte[] cat(byte[]... bArr) {
    int i = 0;
    for (byte[] bArr2 : bArr) {
      i += bArr2.length;
    }
    byte[] bArr3 = new byte[i];
    int i2 = 0;
    for (byte[] bArr4 : bArr) {
      System.arraycopy(bArr4, 0, bArr3, i2, bArr4.length);
      i2 += bArr4.length;
    }
    return bArr3;
  }

  public static SSLContext context(final PrivateKey privateKey, RSAPublicKey rSAPublicKey)
      throws Exception {
    final X509Certificate cert =
        (X509Certificate)
            CertificateFactory.getInstance("X.509")
                .generateCertificate(
                    new ByteArrayInputStream(selfSignedCert(privateKey, rSAPublicKey)));
    X509ExtendedKeyManager keyManager =
        new X509ExtendedKeyManager() {
          private static final String ALIAS = "adbtls";

          @Override
          public String[] getClientAliases(String keyType, Principal[] issuers) {
            return new String[] {ALIAS};
          }

          @Override
          public String chooseClientAlias(
              String[] keyType, Principal[] issuers, java.net.Socket socket) {
            return ALIAS;
          }

          @Override
          public String chooseEngineClientAlias(
              String[] keyType, Principal[] issuers, SSLEngine engine) {
            return ALIAS;
          }

          @Override
          public String[] getServerAliases(String keyType, Principal[] issuers) {
            return null;
          }

          @Override
          public String chooseServerAlias(
              String keyType, Principal[] issuers, java.net.Socket socket) {
            return null;
          }

          @Override
          public String chooseEngineServerAlias(
              String keyType, Principal[] issuers, SSLEngine engine) {
            return null;
          }

          @Override
          public X509Certificate[] getCertificateChain(String alias) {
            return new X509Certificate[] {cert};
          }

          @Override
          public PrivateKey getPrivateKey(String alias) {
            return privateKey;
          }
        };
    SSLContext sslContext = SSLContext.getInstance("TLS");
    sslContext.init(
        new KeyManager[] {keyManager}, new TrustManager[] {TRUST_ALL}, new SecureRandom());
    return sslContext;
  }

  private static byte[] der(int i, byte[] bArr) {
    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
    byteArrayOutputStream.write(i);
    int length = bArr.length;
    if (length < 128) {
      byteArrayOutputStream.write(length);
    } else if (length < 256) {
      byteArrayOutputStream.write(129);
      byteArrayOutputStream.write(length);
    } else if (length < 65536) {
      byteArrayOutputStream.write(130);
      byteArrayOutputStream.write((length >> 8) & 255);
      byteArrayOutputStream.write(length & 255);
    } else {
      byteArrayOutputStream.write(131);
      byteArrayOutputStream.write((length >> 16) & 255);
      byteArrayOutputStream.write((length >> 8) & 255);
      byteArrayOutputStream.write(length & 255);
    }
    byteArrayOutputStream.write(bArr, 0, length);
    return byteArrayOutputStream.toByteArray();
  }

  private static byte[] derNull() {
    return new byte[] {5, 0};
  }

  private static byte[] integer(BigInteger bigInteger) {
    return der(2, bigInteger.toByteArray());
  }

  private static byte[] oid(String str) {
    String[] split = str.split("\\.");
    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
    writeBase128(
        byteArrayOutputStream, (Integer.parseInt(split[0]) * 40) + Integer.parseInt(split[1]));
    for (int i = 2; i < split.length; i++) {
      writeBase128(byteArrayOutputStream, Long.parseLong(split[i]));
    }
    return der(6, byteArrayOutputStream.toByteArray());
  }

  public static byte[] selfSignedCert(PrivateKey privateKey, RSAPublicKey rSAPublicKey)
      throws Exception {
    BigInteger modulus = rSAPublicKey.getModulus();
    BigInteger publicExponent = rSAPublicKey.getPublicExponent();
    byte[] seq = seq(oid("1.2.840.113549.1.1.11"), derNull());
    byte[] seq2 = seq(set(seq(oid("2.5.4.3"), utf8("adbshell"))));
    byte[] seq3 =
        seq(
            seq(oid("1.2.840.113549.1.1.1"), derNull()),
            bitString(seq(integer(modulus), integer(publicExponent))));
    long currentTimeMillis = System.currentTimeMillis();
    byte[] der =
        der(
            48,
            cat(
                der(160, integer(BigInteger.valueOf(2L))),
                integer(BigInteger.valueOf(currentTimeMillis & 2147483647L)),
                seq,
                seq2,
                seq(utcTime(currentTimeMillis - 86400000), utcTime(864000000 + currentTimeMillis)),
                seq2,
                seq3));
    Signature signature = Signature.getInstance("SHA256withRSA");
    signature.initSign(privateKey);
    signature.update(der);
    return der(48, cat(der, seq, bitString(signature.sign())));
  }

  private static byte[] seq(byte[]... bArr) {
    return der(48, cat(bArr));
  }

  private static byte[] set(byte[]... bArr) {
    return der(49, cat(bArr));
  }

  private static byte[] utcTime(long j) throws Exception {
    SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
    simpleDateFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
    return der(23, simpleDateFormat.format(new Date(j)).getBytes("UTF-8"));
  }

  private static byte[] utf8(String str) throws Exception {
    return der(12, str.getBytes("UTF-8"));
  }

  private static void writeBase128(ByteArrayOutputStream byteArrayOutputStream, long j) {
    int numberOfLeadingZeros = 63 - Long.numberOfLeadingZeros(Math.max(j, 1L));
    for (int i = numberOfLeadingZeros - (numberOfLeadingZeros % 7); i >= 0; i -= 7) {
      int i2 = (int) ((j >> i) & 127);
      if (i > 0) {
        i2 |= 128;
      }
      byteArrayOutputStream.write(i2);
    }
  }
}
