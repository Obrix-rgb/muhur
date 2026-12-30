package dev.obrix.muhur;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;

/**
 * Hesap kimliği — sunucusuz, kayıtsız model:
 *
 *   - Takma ad   : serbest etiket (tekil değil, değiştirilebilir)
 *   - Hesap No   : 11 haneli TEKİL numara, açık anahtardan türetilir (kimlik numarası gibi).
 *                  İki ayrı hesap aynı numarayı alamaz; numaranın kime ait olduğu açık anahtarla kanıtlanır.
 *   - Hesap Anahtarı : 30 baytlık gizli tohumun 50 karakterlik okunur kodu. Özel anahtar doğrudan
 *                  bu tohumdan türetilir; anahtarı bilen aynı hesabı her cihazda açar, başkası açamaz.
 *
 * Kripto: secp256r1 (NIST P-256), ECDH + HKDF + AES-256-GCM (bkz. Kripto).
 */
public final class Hesap {
    public static final int TOHUM_UZUNLUK = 30;   // 240 bit
    public static final int KOD_UZUNLUK = 50;     // 48 veri + 2 denetim karakteri

    private static final BigInteger P = new BigInteger(
            "ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16);
    private static final BigInteger A = P.subtract(BigInteger.valueOf(3));
    private static final BigInteger B = new BigInteger(
            "5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16);
    private static final BigInteger N = new BigInteger(
            "ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16);
    private static final BigInteger GX = new BigInteger(
            "6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296", 16);
    private static final BigInteger GY = new BigInteger(
            "4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5", 16);

    private static final char[] B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();

    private Hesap() {
    }

    // ------------------------------------------------------------------ hesap anahtarı (gizli tohum)

    public static byte[] tohumUret() {
        return Kripto.rastgele(TOHUM_UZUNLUK);
    }

    /** Tohumu 10 x 5 karakterlik okunur koda çevirir (48 veri + 2 denetim karakteri). */
    public static String anahtarKodu(byte[] tohum) {
        if (tohum == null || tohum.length != TOHUM_UZUNLUK) return "";
        String govde = Kripto.base32(tohum);
        byte[] d = Kripto.sha256("muhur-anahtar-denetim|".getBytes(StandardCharsets.UTF_8), tohum);
        String denetim = "" + B32[(d[0] >> 3) & 31] + B32[((d[0] & 7) << 2 | ((d[1] >> 6) & 3)) & 31];
        String tum = govde + denetim;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tum.length(); i += 5) {
            if (i > 0) sb.append('-');
            sb.append(tum, i, Math.min(tum.length(), i + 5));
        }
        return sb.toString();
    }

    /** Kodu çözer; denetim karakteri tutmazsa null döner. */
    public static byte[] anahtarOku(String kod) {
        if (kod == null) return null;
        String s = kod.toUpperCase().replaceAll("[^A-Z2-7]", "");
        if (s.length() != KOD_UZUNLUK) return null;
        byte[] tum = b32coz(s.substring(0, 48), TOHUM_UZUNLUK);
        if (tum == null) return null;
        String beklenen = anahtarKodu(tum).replace("-", "");
        if (!beklenen.equals(s)) return null;
        return tum;
    }

    /** Kullanıcı yazarken hatalı karakter olup olmadığını söyler (arayüz için). */
    public static boolean anahtarBicimGecerli(String kod) {
        if (kod == null) return false;
        String s = kod.toUpperCase().replaceAll("[^A-Z2-7]", "");
        return s.length() == KOD_UZUNLUK;
    }

    private static byte[] b32coz(String s, int bayt) {
        byte[] c = new byte[bayt];
        int acc = 0, bit = 0, o = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            int v = -1;
            for (int j = 0; j < 32; j++) if (B32[j] == ch) v = j;
            if (v < 0) return null;
            acc = (acc << 5) | v;
            bit += 5;
            if (bit >= 8) {
                if (o >= bayt) return null;
                c[o++] = (byte) ((acc >> (bit - 8)) & 255);
                bit -= 8;
            }
        }
        return o == bayt ? c : null;
    }

    // ------------------------------------------------------------------ tohumdan anahtar çifti

    /** Tohumdan özel anahtar skaleri (1 .. n-1). */
    public static byte[] ozelSayi(byte[] tohum) {
        byte[] h = Kripto.hkdf(tohum, Kripto.sha256("muhur-ec|".getBytes(StandardCharsets.UTF_8)),
                "muhur-p256", 32);
        BigInteger d = new BigInteger(1, h).mod(N.subtract(BigInteger.ONE)).add(BigInteger.ONE);
        return sabit32(d);
    }

    public static PrivateKey ozelAnahtar(byte[] tohum) {
        BigInteger d = new BigInteger(1, ozelSayi(tohum));
        byte[] der = pkcs8(sabit32(d));
        try {
            return Kripto.ecOzel(der);
        } catch (RuntimeException e) {
            // Bazı sağlayıcılar iç parametreyi zorunlu tutar; onsuz da dene.
            return Kripto.ecOzel(pkcs8Paramsiz(sabit32(d)));
        }
    }

    /** Tohumdan açık anahtar (X.509 SubjectPublicKeyInfo: 04 || X || Y). */
    public static byte[] genelAnahtar(byte[] tohum) {
        BigInteger d = new BigInteger(1, ozelSayi(tohum));
        BigInteger[] q = carp(d, new BigInteger[]{GX, GY});
        byte[] nokta = new byte[65];
        nokta[0] = 4;
        System.arraycopy(sabit32(q[0]), 0, nokta, 1, 32);
        System.arraycopy(sabit32(q[1]), 0, nokta, 33, 32);
        return spki(nokta);
    }

    // ------------------------------------------------------------------ 11 haneli hesap numarası

    /** Açık anahattan tekil 11 haneli hesap numarası (son iki hane denetim). */
    public static String hesapNo(byte[] pub) {
        byte[] h = Kripto.sha256("muhur-hesap-no|".getBytes(StandardCharsets.UTF_8), pub);
        long v = 0;
        for (int i = 0; i < 8; i++) v = (v << 8) | (h[i] & 255L);
        long taban = Math.floorMod(v, 900000000L) + 100000000L; // 9 hane, ilk hane 0 olamaz
        String s = Long.toString(taban);
        int[] d = new int[11];
        for (int i = 0; i < 9; i++) d[i] = s.charAt(i) - '0';
        int tek = d[0] + d[2] + d[4] + d[6] + d[8];
        int cift = d[1] + d[3] + d[5] + d[7];
        d[9] = Math.floorMod(tek * 7 - cift, 10);
        int toplam = 0;
        for (int i = 0; i < 10; i++) toplam += d[i];
        d[10] = toplam % 10;
        StringBuilder sb = new StringBuilder(11);
        for (int x : d) sb.append(x);
        return sb.toString();
    }

    public static boolean hesapNoGecerli(String no) {
        if (no == null) return false;
        String s = no.replaceAll("[^0-9]", "");
        if (s.length() != 11 || s.charAt(0) == '0') return false;
        int[] d = new int[11];
        for (int i = 0; i < 11; i++) d[i] = s.charAt(i) - '0';
        int tek = d[0] + d[2] + d[4] + d[6] + d[8];
        int cift = d[1] + d[3] + d[5] + d[7];
        if (Math.floorMod(tek * 7 - cift, 10) != d[9]) return false;
        int toplam = 0;
        for (int i = 0; i < 10; i++) toplam += d[i];
        return toplam % 10 == d[10];
    }

    // ------------------------------------------------------------------ P-256 aritmetiği (küçük, bağımlılıksız)

    private static BigInteger[] ekle(BigInteger[] p, BigInteger[] q) {
        if (p == null) return q;
        if (q == null) return p;
        BigInteger x1 = p[0], y1 = p[1], x2 = q[0], y2 = q[1];
        BigInteger egim;
        if (x1.equals(x2)) {
            if (y1.add(y2).mod(P).signum() == 0) return null; // sonsuz nokta
            egim = x1.multiply(x1).multiply(BigInteger.valueOf(3)).add(A)
                    .multiply(y1.shiftLeft(1).modInverse(P)).mod(P);
        } else {
            egim = y2.subtract(y1).multiply(x2.subtract(x1).modInverse(P)).mod(P);
        }
        BigInteger x3 = egim.multiply(egim).subtract(x1).subtract(x2).mod(P);
        BigInteger y3 = egim.multiply(x1.subtract(x3)).subtract(y1).mod(P);
        return new BigInteger[]{x3, y3};
    }

    private static BigInteger[] carp(BigInteger k, BigInteger[] p) {
        BigInteger[] r = null;
        BigInteger[] e = p;
        while (k.signum() > 0) {
            if (k.testBit(0)) r = ekle(r, e);
            e = ekle(e, e);
            k = k.shiftRight(1);
        }
        return r;
    }

    private static byte[] sabit32(BigInteger v) {
        byte[] b = v.toByteArray();
        byte[] out = new byte[32];
        if (b.length > 32) System.arraycopy(b, b.length - 32, out, 0, 32);
        else System.arraycopy(b, 0, out, 32 - b.length, b.length);
        return out;
    }

    // DER yardımcıları (bağımlılık yok)
    private static final byte[] OID_EC_PUBLIC = {0x06, 0x07, 0x2a, (byte) 0x86, 0x48,
            (byte) 0xce, 0x3d, 0x02, 0x01};
    private static final byte[] OID_P256 = {0x06, 0x08, 0x2a, (byte) 0x86, 0x48,
            (byte) 0xce, 0x3d, 0x03, 0x01, 0x07};

    private static byte[] uzunluk(int n) {
        if (n < 128) return new byte[]{(byte) n};
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] l = BigInteger.valueOf(n).toByteArray();
        if (l.length > 1 && l[0] == 0) b.write(l, 1, l.length - 1);
        else b.write(l, 0, l.length);
        byte[] c = b.toByteArray();
        byte[] out = new byte[c.length + 1];
        out[0] = (byte) (0x80 | c.length);
        System.arraycopy(c, 0, out, 1, c.length);
        return out;
    }

    private static byte[] tlv(int etiket, byte[]... parcalar) {
        int n = 0;
        for (byte[] p : parcalar) n += p.length;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(etiket);
        byte[] u = uzunluk(n);
        b.write(u, 0, u.length);
        for (byte[] p : parcalar) b.write(p, 0, p.length);
        return b.toByteArray();
    }

    private static byte[] pkcs8(byte[] d) {
        byte[] ic = tlv(0x30,
                new byte[]{0x02, 0x01, 0x01},
                tlv(0x04, d),
                tlv(0xa0, OID_P256));
        return tlv(0x30,
                new byte[]{0x02, 0x01, 0x00},
                tlv(0x30, OID_EC_PUBLIC, OID_P256),
                tlv(0x04, ic));
    }

    private static byte[] pkcs8Paramsiz(byte[] d) {
        byte[] ic = tlv(0x30, new byte[]{0x02, 0x01, 0x01}, tlv(0x04, d));
        return tlv(0x30,
                new byte[]{0x02, 0x01, 0x00},
                tlv(0x30, OID_EC_PUBLIC, OID_P256),
                tlv(0x04, ic));
    }

    private static byte[] spki(byte[] nokta) {
        byte[] bit = new byte[nokta.length + 1];
        bit[0] = 0;
        System.arraycopy(nokta, 0, bit, 1, nokta.length);
        return tlv(0x30,
                tlv(0x30, OID_EC_PUBLIC, OID_P256),
                tlv(0x03, bit));
    }

    /** Ham EC noktasından (65 bayt: 04||X||Y) P-256 SPKI (91 bayt) üretir. */
    public static byte[] spkiYap(byte[] nokta) {
        return spki(nokta);
    }

    /** SPKI'den ham EC noktasını çıkarır (65 bayt); P-256 SPKI değilse null. */
    public static byte[] noktaAl(byte[] spki) {
        if (spki == null || spki.length != 91) return null;
        if (spki[0] != 0x30 || spki[26] != 0x04) return null;
        return java.util.Arrays.copyOfRange(spki, 26, 91);
    }

    // ------------------------------------------------------------------ sıkıştırılmış nokta
    // (SEC1): aynı açık anahtar 65 bayt yerine 33 baytta taşınır (ön ek 0x02/0x03 + X; Y
    // eğri denkleminden geri hesaplanır). Bilgi kaybı yok — güvenlik değişmez, yalnız kod kısalır.

    /** Ham nokta (65 bayt: 04||X||Y) → sıkıştırılmış nokta (33 bayt). */
    public static byte[] noktaSikistir(byte[] nokta) {
        if (nokta == null || nokta.length != 65 || nokta[0] != 0x04) return null;
        byte[] s = new byte[33];
        s[0] = (nokta[64] & 1) == 1 ? (byte) 0x03 : (byte) 0x02;
        System.arraycopy(nokta, 1, s, 1, 32);
        return s;
    }

    /** Sıkıştırılmış nokta (33 bayt) → ham nokta (65 bayt); geçersizse null. */
    public static byte[] noktaAc(byte[] s) {
        if (s == null || s.length != 33) return null;
        if (s[0] != 0x02 && s[0] != 0x03) return null;
        try {
            byte[] xb = new byte[33];
            xb[0] = 0;
            System.arraycopy(s, 1, xb, 1, 32);
            BigInteger x = new BigInteger(xb);
            if (x.compareTo(P) >= 0) return null;
            // y^2 = x^3 + A*x + B (mod p)
            BigInteger rhs = x.multiply(x).mod(P).multiply(x).add(A.multiply(x)).add(B).mod(P);
            // p ≡ 3 (mod 4) → y = rhs^((p+1)/4)
            BigInteger y = rhs.modPow(P.add(BigInteger.ONE).shiftRight(2), P);
            if (!y.multiply(y).mod(P).equals(rhs)) return null; // eğri üzerinde değil
            if ((y.testBit(0) ? 1 : 0) != (s[0] & 1)) y = P.subtract(y);
            byte[] nokta = new byte[65];
            nokta[0] = 0x04;
            System.arraycopy(s, 1, nokta, 1, 32);
            byte[] yb = y.toByteArray();
            int e = 0;
            for (int i = yb.length - 1; i >= 0 && e < 32; i--, e++) nokta[64 - e] = yb[i];
            if (yb.length > 32 && yb[yb.length - 33] != 0) return null;
            return nokta;
        } catch (Exception ex) {
            return null;
        }
    }
}
