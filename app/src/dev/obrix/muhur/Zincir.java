package dev.obrix.muhur;

import java.util.Arrays;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Zincir {
    /**
     * Tek seferde kabul edilen en büyük sayaç atlaması. TCP sıralı akış olduğu için pratikte
     * atlama olmaz; yoğun video çağrısında ara çerçeveler düşerse bağlantı 512'de kapanmasın diye
     * geniş tutuldu (CPU DoS'a karşı yine sınırlı).
     */
    static final int EN_BUYUK_ATLAMA = 65536;

    /**
     * Yumuşak sınır: sayaç atlaması bu adetten fazlaysa çerçeve sessizce düşürülür (sahte büyük
     * sayaçla CPU yakma / bağlantı düşürme denemesi işe yaramasın).
     */
    static final int YUMUSAK_ATLAMA = 1024;

    private byte[] ck;
    private long sayac = 0;

    public Zincir(byte[] bArr) {
        this.ck = (byte[]) bArr.clone();
    }

    public long sayac() {
        return this.sayac;
    }

    public synchronized byte[] sonraki() {
        byte[] hmac;
        hmac = Kripto.hmac(this.ck, "obx-mk");
        this.ck = Kripto.hmac(this.ck, "obx-ck");
        this.sayac++;
        return hmac;
    }

    public synchronized byte[] ilerle(long j) {
        long j2 = this.sayac;
        byte[] bArr = null;
        if (j < j2) {
            return null;
        }
        if (j - j2 > EN_BUYUK_ATLAMA) {
            return null;
        }
        while (this.sayac <= j) {
            bArr = sonraki();
        }
        return bArr;
    }

    /** Kök türetmesi (ratchet): aynı zincir anahtarından "obx-root" çıktısı. Zinciri ilerletmez. */
    public synchronized byte[] kok() {
        return Kripto.hmac(this.ck, "obx-root");
    }

    /** ilerle() gibi ama atlama adedi yumuşak sınırı aşarsa null (bağlantı kapatılmaz). */
    public synchronized byte[] ilerleYumusak(long j) {
        if (j < this.sayac) {
            return null;
        }
        if (j - this.sayac > YUMUSAK_ATLAMA) {
            return null;
        }
        byte[] k = null;
        while (this.sayac <= j) {
            if (k != null) Arrays.fill(k, (byte) 0);
            k = sonraki();
        }
        return k;
    }

    /** Zinciri ilerletmeden j'inci mesaj anahtarını hesaplar; sınır dışıysa null. */
    public synchronized byte[] denemeAnahtari(long j) {
        if (j < this.sayac) {
            return null;
        }
        if (j - this.sayac > YUMUSAK_ATLAMA) {
            return null;
        }
        byte[] ck2 = this.ck.clone();
        byte[] k = null;
        for (long i = this.sayac; i <= j; i++) {
            byte[] yeni = Kripto.hmac(ck2, "obx-mk");
            if (k != null) Arrays.fill(k, (byte) 0);
            k = yeni;
            byte[] yeniCk = Kripto.hmac(ck2, "obx-ck");
            Arrays.fill(ck2, (byte) 0);
            ck2 = yeniCk;
        }
        Arrays.fill(ck2, (byte) 0);
        return k;
    }
}
