package dev.obrix.muhur;

import java.security.KeyPair;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Oturum içi DH ratchet (protokol v4): bağlantı kopmadan yeni bir ECDH girdisi ekler
 * (post-compromise security). Tetik: 64 gönderilen çerçeve ya da 300 sn.
 * Kök = 32 bayt; her ratchet'te root' = HKDF(ss, root ‖ eşin anahtarı, "obx4-ratchet|a|b").
 * Durum yalnız bellekte tutulur, diske yazılmaz.
 */
public final class Ratchet {
    static int MESAJ_ESIK = 64;
    static long SURE_MS = 300_000L;

    /** Alma adayı: bir kök ve ondan türeyen zincir (eşzamanlı ratchet'te iki aday olabilir). */
    public static final class Aday {
        public final byte[] kok;
        public final Zincir zincir;

        Aday(byte[] kok, Zincir zincir) {
            this.kok = kok;
            this.zincir = zincir;
        }
    }

    private byte[] gonderKok;
    private byte[] alKok;
    private KeyPair gonderCifti;
    private KeyPair oncekiGonder;
    private byte[] karsiPub;
    private Zincir oncekiAlZincir;
    private long sonRatchet;
    private int sayac;
    private int ratchetSayisi;

    public Ratchet(byte[] kok, KeyPair gonderCifti, byte[] karsiPub) {
        this.gonderKok = kok.clone();
        this.alKok = kok.clone();
        this.gonderCifti = gonderCifti;
        this.oncekiGonder = gonderCifti;
        this.karsiPub = karsiPub == null ? new byte[0] : karsiPub.clone();
        this.sonRatchet = System.currentTimeMillis();
    }

    public synchronized int gonderSayac() {
        return sayac;
    }

    public synchronized int ratchetSayisi() {
        return ratchetSayisi;
    }

    public synchronized void gonderildi() {
        sayac++;
    }

    /** Ratchet zamanı mı? (yanlız hazir bağlantıda çağrılır) */
    public synchronized boolean tetik(long simdi) {
        if (sayac >= MESAJ_ESIK) return true;
        return simdi - sonRatchet >= SURE_MS;
    }

    /** Test kancası: sayacı eşiğe çeker, sonraki gönderimde ratchet zorlanır. */
    synchronized void zorla() {
        sayac = MESAJ_ESIK;
    }

    public synchronized byte[] gonderKok() {
        return gonderKok.clone();
    }

    public synchronized byte[] alKok() {
        return alKok.clone();
    }

    public synchronized String karsiPubB64() {
        return Kripto.b64(karsiPub);
    }

    public synchronized void kokAyarla(byte[] kok) {
        this.alKok = kok.clone();
    }

    public synchronized void oncekiAl(Zincir z) {
        this.oncekiAlZincir = z;
    }

    public synchronized Zincir oncekiAlZincir() {
        return oncekiAlZincir;
    }

    /** Gönderen: yeni DH çifti + yeni gönderme kökü → {dhB64, yeniKok}; null = yapılamadı. */
    public synchronized Object[] gonder(String benimUid, String karsiUid) {
        try {
            KeyPair yeni = Kripto.ecUret();
            byte[] ss = Kripto.ecdh(yeni.getPrivate(), Kripto.ecGenel(karsiPub));
            byte[] yeniKok = kokTuret(ss, gonderKok, karsiPub, benimUid, karsiUid);
            Arrays.fill(ss, (byte) 0);
            oncekiGonder = gonderCifti;
            gonderCifti = yeni;
            gonderKok = yeniKok;
            sayac = 0;
            ratchetSayisi++;
            sonRatchet = System.currentTimeMillis();
            return new Object[]{Kripto.b64(yeni.getPublic().getEncoded()), yeniKok};
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Alan: eşin yeni DH açık anahtarı. Aday alma zincirlerini döner (güncel ve önceki gönderme
     * anahtarımı dener; eşzamanlı ratchet'te doğrusu ikincisi olabilir). Geçersiz dh → null;
     * bu durumda durum değişmez.
     */
    public synchronized List<Aday> al(String benimUid, String karsiUid, byte[] yeniPub) {
        if (yeniPub == null || yeniPub.length < 60 || yeniPub.length > 200) return null;
        PublicKey pk;
        try {
            pk = Kripto.ecGenel(yeniPub);
        } catch (RuntimeException e) {
            return null;
        }
        List<Aday> out = new ArrayList<>();
        adayEkle(out, gonderCifti, pk, benimUid, karsiUid);
        if (oncekiGonder != null && oncekiGonder != gonderCifti) {
            adayEkle(out, oncekiGonder, pk, benimUid, karsiUid);
        }
        if (out.isEmpty()) return null;
        karsiPub = yeniPub.clone();
        return out;
    }

    private void adayEkle(List<Aday> out, KeyPair cift, PublicKey pk, String benimUid, String karsiUid) {
        try {
            byte[] ss = Kripto.ecdh(cift.getPrivate(), pk);
            byte[] kok = kokTuret(ss, alKok, cift.getPublic().getEncoded(), benimUid, karsiUid);
            Arrays.fill(ss, (byte) 0);
            out.add(new Aday(kok, new Zincir(kok)));
        } catch (Exception ignored) {
        }
    }

    /** root' = HKDF(ss, tuz = kök ‖ eşin anahtarı, "obx4-ratchet|a|b"). */
    private static byte[] kokTuret(byte[] ss, byte[] kok, byte[] karsi, String benimUid, String karsiUid) {
        String a = benimUid.compareTo(karsiUid) <= 0 ? benimUid : karsiUid;
        String b = benimUid.compareTo(karsiUid) <= 0 ? karsiUid : benimUid;
        return Kripto.hkdf(ss, Kripto.birlestir(kok, karsi), "obx4-ratchet|" + a + "|" + b, 32);
    }
}
