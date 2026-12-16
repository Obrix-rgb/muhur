package dev.obrix.muhur;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Zincir {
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
        if (j - j2 > 512) {
            return null;
        }
        while (this.sayac <= j) {
            bArr = sonraki();
        }
        return bArr;
    }
}
