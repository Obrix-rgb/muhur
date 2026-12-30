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

    /** Kimlik anahtarının ÖZEL yarısıyla imza üret (SHA256withECDSA). Tahmin edilemez, taklit edilemez. */
    public byte[] imzala(byte[] veri) {
        return Kripto.imzala(this.ozel, veri);
    }

    public byte[] ozelDer() {
        return this.ozel.getEncoded();
    }

    public String pubB64() {
        return Kripto.b64(this.pub);
    }

    /**
     * Oturum anahtarları — protokol sürüm 3.
     *
     * Anahtar malzemesi iki ECDH'den oluşur:
     *   - kimlik anahtarları arasındaki ECDH  → karşı tarafın gerçekten o kişi olduğunu bağlar
     *   - oturum başına üretilen GEÇİCİ (ephemeral) anahtar çiftleri arasındaki ECDH
     *
     * Geçici özel anahtar yalnızca bellekte kalır ve bağlantı kurulduktan sonra atılır.
     * Böylece kimlik anahtarı (hesap anahtarı/tohum) sonradan ele geçse bile, daha önce
     * kaydedilmiş trafik geriye dönük çözülemez (ileri gizlilik / forward secrecy).
     *
     * Tuz: kimlik açık anahtarları + geçici açık anahtarlar + iki nonce'un sıralı özeti
     * (transkript bağlama). Bilgi alanı yön ayrımı yapar (A2B / B2A).
     *
     * @param peerUid    karşı tarafın uid'si
     * @param peerPub    karşı tarafın kimlik açık anahtarı (SPKI DER)
     * @param peerEphPub karşı tarafın geçici açık anahtarı (SPKI DER)
     * @param eph        bu tarafın geçici anahtar çifti
     * @param myNonce    16 bayt (bu taraf)
     * @param peerNonce  16 bayt (karşı taraf)
     */
    public byte[][] oturumAnahtarlari(String peerUid, byte[] peerPub, byte[] peerEphPub,
                                      KeyPair eph, byte[] myNonce, byte[] peerNonce) {
        byte[] ssKimlik = ortakSir(peerPub);
        byte[] ssGecici = Kripto.ecdh(eph.getPrivate(), Kripto.ecGenel(peerEphPub));
        boolean benOnce = this.uid.compareTo(peerUid) <= 0;
        String a = benOnce ? this.uid : peerUid;
        String b = benOnce ? peerUid : this.uid;
        byte[] idA = benOnce ? this.pub : peerPub;
        byte[] idB = benOnce ? peerPub : this.pub;
        byte[] ephA = benOnce ? eph.getPublic().getEncoded() : peerEphPub;
        byte[] ephB = benOnce ? peerEphPub : eph.getPublic().getEncoded();
        byte[] nA = benOnce ? myNonce : peerNonce;
        byte[] nB = benOnce ? peerNonce : myNonce;
        byte[] tuz = Kripto.sha256("obx4-session|".getBytes(StandardCharsets.UTF_8),
                idA, idB, ephA, ephB, nA, nB);
        byte[] ikm = Kripto.birlestir(ssKimlik, ssGecici);
        byte[] a2b = Kripto.hkdf(ikm, tuz, "A2B|" + a + "|" + b, 32);
        byte[] b2a = Kripto.hkdf(ikm, tuz, "B2A|" + a + "|" + b, 32);
        boolean kendiOnce = this.uid.equals(a);
        byte[][] out = new byte[2][];
        out[0] = kendiOnce ? a2b : b2a;
        out[1] = kendiOnce ? b2a : a2b;
        return out;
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
