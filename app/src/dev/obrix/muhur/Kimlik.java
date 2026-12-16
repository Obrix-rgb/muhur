package dev.obrix.muhur;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.util.LinkedHashMap;
import java.util.Map;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Kimlik {
    public final String kullanici;
    public final String nick;
    private final PrivateKey ozel;
    public final byte[] pub;
    public final String uid;
    /** 11 haneli tekil hesap numarası — açık anahtardan türetilir (bkz. Hesap.hesapNo). */
    public final String hesapNo;

    public Kimlik(String str, String str2, byte[] bArr, PrivateKey privateKey) {
        this.kullanici = str;
        this.nick = str2;
        this.pub = bArr;
        this.ozel = privateKey;
        this.uid = Kripto.uid(bArr);
        this.hesapNo = Hesap.hesapNo(bArr);
    }

    public static Kimlik uret(String str, String str2) {
        KeyPair ecUret = Kripto.ecUret();
        return new Kimlik(str, str2, ecUret.getPublic().getEncoded(), ecUret.getPrivate());
    }

    /** Tohumdan deterministik kimlik: aynı anahtar + aynı takma ad -> aynı hesap her cihazda. */
    public static Kimlik tohumla(String nick, byte[] tohum) {
        byte[] pub = Hesap.genelAnahtar(tohum);
        return new Kimlik(Hesap.hesapNo(pub), nick, pub, Hesap.ozelAnahtar(tohum));
    }

    public byte[] ortakSir(byte[] bArr) {
        return Kripto.ecdh(this.ozel, Kripto.ecGenel(bArr));
    }

    public byte[] ozelDer() {
        return this.ozel.getEncoded();
    }

    public String pubB64() {
        return Kripto.b64(this.pub);
    }

    public byte[][] oturumAnahtarlari(String str, byte[] bArr, byte[] bArr2, byte[] bArr3) {
        byte[] ortakSir = ortakSir(bArr);
        String str2 = this.uid.compareTo(str) <= 0 ? this.uid : str;
        String str3 = this.uid.compareTo(str) <= 0 ? str : this.uid;
        byte[] bArr4 = this.uid.compareTo(str) <= 0 ? bArr2 : bArr3;
        if (this.uid.compareTo(str) <= 0) {
            bArr2 = bArr3;
        }
        byte[] sha256 = Kripto.sha256("obx2-session|".getBytes(StandardCharsets.UTF_8), bArr4, bArr2);
        byte[] hkdf = Kripto.hkdf(ortakSir, sha256, "A2B|" + str2 + "|" + str3, 32);
        byte[] hkdf2 = Kripto.hkdf(ortakSir, sha256, "B2A|" + str2 + "|" + str3, 32);
        boolean equals = this.uid.equals(str2);
        byte[][] bArr5 = new byte[2][];
        bArr5[0] = equals ? hkdf : hkdf2;
        if (equals) {
            hkdf = hkdf2;
        }
        bArr5[1] = hkdf;
        return bArr5;
    }

    public static void yaz(OutputStream outputStream, int i, byte[] bArr) throws IOException {
        byte[] bArr2 = new byte[bArr.length + 5];
        bArr2[0] = (byte) i;
        bArr2[1] = (byte) (bArr.length >>> 24);
        bArr2[2] = (byte) (bArr.length >>> 16);
        bArr2[3] = (byte) (bArr.length >>> 8);
        bArr2[4] = (byte) bArr.length;
        System.arraycopy(bArr, 0, bArr2, 5, bArr.length);
        outputStream.write(bArr2);
        outputStream.flush();
    }

    public static int[] okuBaslik(InputStream inputStream) throws IOException {
        byte[] tamOku = tamOku(inputStream, 5);
        int i = tamOku[0] & 255;
        int i2 = (tamOku[4] & 255) | ((tamOku[1] & 255) << 24) | ((tamOku[2] & 255) << 16) | ((tamOku[3] & 255) << 8);
        if (i2 < 0 || i2 > 25165824) {
            throw new IOException("çerçeve çok büyük: " + i2);
        }
        return new int[]{i, i2};
    }

    public static byte[] tamOku(InputStream inputStream, int i) throws IOException {
        byte[] bArr = new byte[i];
        int i2 = 0;
        while (i2 < i) {
            int read = inputStream.read(bArr, i2, i - i2);
            if (read < 0) {
                throw new EOFException();
            }
            i2 += read;
        }
        return bArr;
    }

    public static Map<String, Object> cerceveJson(int i, byte[] bArr) {
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        linkedHashMap.put("t", Integer.valueOf(i));
        return linkedHashMap;
    }
}
