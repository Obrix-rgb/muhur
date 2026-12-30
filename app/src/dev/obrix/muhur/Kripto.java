package dev.obrix.muhur;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Kripto {
    public static final int ITER = 200000;
    private static final SecureRandom RND = new SecureRandom();
    private static final char[] B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private static int indexB64(char c) {
        if (c >= 'A' && c <= 'Z') {
            return c - 'A';
        }
        if (c >= 'a' && c <= 'z') {
            return c - 'G';
        }
        if (c >= '0' && c <= '9') {
            return c + 4;
        }
        if (c == '+') {
            return 62;
        }
        return c == '/' ? 63 : -1;
    }

    private Kripto() {
    }

    public static byte[] rastgele(int i) {
        byte[] bArr = new byte[i];
        RND.nextBytes(bArr);
        return bArr;
    }

    public static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] sha256(byte[]... bArr) {
        MessageDigest sha = sha();
        for (byte[] bArr2 : bArr) {
            sha.update(bArr2);
        }
        return sha.digest();
    }

    public static byte[] sha256(String str) {
        return sha256(str.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] hmac(byte[] bArr, byte[] bArr2) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(bArr, "HmacSHA256"));
            return mac.doFinal(bArr2);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] hmac(byte[] bArr, String str) {
        return hmac(bArr, str.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean esitZamanli(byte[] bArr, byte[] bArr2) {
        if (bArr == null || bArr2 == null) {
            return false;
        }
        return MessageDigest.isEqual(bArr, bArr2);
    }

    public static byte[] pbkdf2(char[] cArr, byte[] bArr, int i, int i2) {
        try {
            PBEKeySpec pBEKeySpec = new PBEKeySpec(cArr, bArr, i, i2 * 8);
            byte[] encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(pBEKeySpec).getEncoded();
            pBEKeySpec.clearPassword();
            return encoded;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] hkdf(byte[] bArr, byte[] bArr2, String str, int i) {
        return hkdf(bArr, bArr2, str.getBytes(StandardCharsets.UTF_8), i);
    }

    public static byte[] hkdf(byte[] bArr, byte[] bArr2, byte[] bArr3, int i) {
        if (bArr2 == null) {
            bArr2 = new byte[32];
        }
        byte[] hmac = hmac(bArr2, bArr);
        byte[] bArr4 = new byte[i];
        byte[] bArr5 = new byte[0];
        int i2 = 0;
        int i3 = 1;
        while (i2 < i) {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            byteArrayOutputStream.write(bArr5, 0, bArr5.length);
            byteArrayOutputStream.write(bArr3, 0, bArr3.length);
            byteArrayOutputStream.write(i3 & 255);
            bArr5 = hmac(hmac, byteArrayOutputStream.toByteArray());
            int min = Math.min(bArr5.length, i - i2);
            System.arraycopy(bArr5, 0, bArr4, i2, min);
            i2 += min;
            i3++;
        }
        return bArr4;
    }

    public static KeyPair ecUret() {
        try {
            KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("EC");
            keyPairGenerator.initialize(new ECGenParameterSpec("secp256r1"), RND);
            return keyPairGenerator.generateKeyPair();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static PrivateKey ecOzel(byte[] bArr) {
        try {
            return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(bArr));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static PublicKey ecGenel(byte[] bArr) {
        try {
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(bArr));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] ecdh(PrivateKey privateKey, PublicKey publicKey) {
        try {
            KeyAgreement keyAgreement = KeyAgreement.getInstance("ECDH");
            keyAgreement.init(privateKey);
            keyAgreement.doPhase(publicKey, true);
            return keyAgreement.generateSecret();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ------------------------------------------------------------------ imza (ECDSA)
    // Grup yönetimi bilgileri (kurucu sertifikası, yasak listesi, susturma, kanal izinleri)
    // kimlik anahtarıyla İMZALANIR; başka cihazlar yalnız imzayı doğrulayarak kabul eder.
    // Böylece uygulama kodu değiştirilse de saldırgan başkasının özel anahtarı olmadan
    // kendini grup yöneticisi gibi gösteremez (cryptographic proof, not app-level trust).

    /** Veriyi kimlik anahtarının özel yarısıyla imzalar (SHA256withECDSA, ASN.1 DER). */
    public static byte[] imzala(PrivateKey oze1, byte[] veri) {
        try {
            java.security.Signature s = java.security.Signature.getInstance("SHA256withECDSA");
            s.initSign(oze1);
            s.update(veri);
            return s.sign();
        } catch (Exception e) {
            return null;
        }
    }

    /** İmzayı açık anahtarla doğrular. Veri/anahtar/imza bozuksa false. */
    public static boolean imzaDogrula(PublicKey genel, byte[] veri, byte[] imza) {
        if (genel == null || veri == null || imza == null || imza.length < 8) return false;
        try {
            java.security.Signature s = java.security.Signature.getInstance("SHA256withECDSA");
            s.initVerify(genel);
            s.update(veri);
            return s.verify(imza);
        } catch (Exception e) {
            return false;
        }
    }

    public static byte[] aesGcm(byte[] bArr, byte[] bArr2, byte[] bArr3, boolean z, byte[] bArr4) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(z ? 1 : 2, new SecretKeySpec(bArr, "AES"), new GCMParameterSpec(128, bArr2));
            if (bArr4 != null) {
                cipher.updateAAD(bArr4);
            }
            return cipher.doFinal(bArr3);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] sifrele(byte[] bArr, byte[] bArr2, byte[] bArr3) {
        return aesGcm(bArr, bArr2, bArr3, true, null);
    }

    public static byte[] coz(byte[] bArr, byte[] bArr2, byte[] bArr3) {
        return aesGcm(bArr, bArr2, bArr3, false, null);
    }

    /** AES-256-GCM, ek doğrulama verisiyle (AAD) şifreleme. */
    public static byte[] sifreleGcm(byte[] anahtar, byte[] nonce, byte[] acik, byte[] aad) {
        return aesGcm(anahtar, nonce, acik, true, aad);
    }

    public static String b64(byte[] bArr) {
        StringBuilder sb = new StringBuilder(((bArr.length + 2) / 3) * 4);
        int i = 0;
        while (true) {
            int i2 = i + 2;
            if (i2 >= bArr.length) {
                break;
            }
            int i3 = (bArr[i2] & 255) | ((bArr[i] & 255) << 16) | ((bArr[i + 1] & 255) << 8);
            char[] cArr = B64;
            sb.append(cArr[(i3 >> 18) & 63]);
            sb.append(cArr[(i3 >> 12) & 63]);
            sb.append(cArr[(i3 >> 6) & 63]);
            sb.append(cArr[i3 & 63]);
            i += 3;
        }
        int length = bArr.length - i;
        if (length == 1) {
            int i4 = (bArr[i] & 255) << 16;
            char[] cArr2 = B64;
            sb.append(cArr2[(i4 >> 18) & 63]);
            sb.append(cArr2[(i4 >> 12) & 63]);
            sb.append("==");
        } else if (length == 2) {
            int i5 = ((bArr[i + 1] & 255) << 8) | ((bArr[i] & 255) << 16);
            char[] cArr3 = B64;
            sb.append(cArr3[(i5 >> 18) & 63]);
            sb.append(cArr3[(i5 >> 12) & 63]);
            sb.append(cArr3[(i5 >> 6) & 63]);
            sb.append('=');
        }
        return sb.toString();
    }

    public static byte[] b64c(String str) {
        if (str == null) {
            return new byte[0];
        }
        String replaceAll = str.replaceAll("[^A-Za-z0-9+/]", "");
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream(((replaceAll.length() * 3) / 4) + 3);
        int i = 0;
        int i2 = 0;
        for (int i3 = 0; i3 < replaceAll.length(); i3++) {
            int indexB64 = indexB64(replaceAll.charAt(i3));
            if (indexB64 >= 0) {
                i = (i << 6) | indexB64;
                int i4 = i2 + 6;
                if (i4 >= 8) {
                    byteArrayOutputStream.write((i >> (i2 - 2)) & 255);
                    i2 -= 2;
                } else {
                    i2 = i4;
                }
            }
        }
        return byteArrayOutputStream.toByteArray();
    }

    public static String b64u(byte[] bArr) {
        return b64(bArr).replace('+', '-').replace('/', '_').replaceAll("=+$", "");
    }

    public static byte[] b64uc(String str) {
        String replace = str == null ? "" : str.replace('-', '+').replace('_', '/');
        while (replace.length() % 4 != 0) {
            replace = replace + "=";
        }
        return b64c(replace);
    }

    public static String base32(byte[] bArr) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int i2 = 0;
        for (byte b : bArr) {
            i2 = (i2 << 8) | (b & 255);
            i += 8;
            while (i >= 5) {
                sb.append(B32[(i2 >> (i - 5)) & 31]);
                i -= 5;
            }
        }
        if (i > 0) {
            sb.append(B32[(i2 << (5 - i)) & 31]);
        }
        return sb.toString();
    }

    public static byte[] base32c(String str) {
        if (str == null) return new byte[0];
        String s = str.trim().toUpperCase(java.util.Locale.US).replace("=", "").replace(".ONION", "");
        ByteArrayOutputStream b = new ByteArrayOutputStream((s.length() * 5) / 8 + 2);
        int acc = 0, bit = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int v;
            if (c >= 'A' && c <= 'Z') v = c - 'A';
            else if (c >= '2' && c <= '7') v = c - '2' + 26;
            else continue;
            acc = (acc << 5) | v;
            bit += 5;
            if (bit >= 8) {
                b.write((acc >> (bit - 8)) & 255);
                bit -= 8;
            }
        }
        return b.toByteArray();
    }

    public static String uid(byte[] bArr) {
        String base32 = base32(sha256(bArr));
        return base32.substring(0, 5) + "-" + base32.substring(5, 10);
    }

    public static String uidTemiz(String str) {
        return str == null ? "" : str.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
    }

    public static String hex(byte[] bArr) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bArr) {
            sb.append(String.format("%02x", Byte.valueOf(b)));
        }
        return sb.toString();
    }

    public static byte[] birlestir(byte[]... bArr) {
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

    public static byte[] kes(byte[] bArr, int i, int i2) {
        int min = Math.min(i2, bArr.length);
        if (i >= min) {
            return new byte[0];
        }
        return Arrays.copyOfRange(bArr, i, min);
    }
}
