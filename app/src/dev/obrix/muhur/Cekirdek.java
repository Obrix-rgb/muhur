package dev.obrix.muhur;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Uygulamanın beyni: hesap, Tor, mesajlaşma, dosya, gruplar/kanallar, istekler,
 * arama yönlendirmesi ve güncelleme denetimi. Tüm durum cihazda tutulur.
 */
public final class Cekirdek implements Ag.Dinleyici {
    private static final Cekirdek[] ORNEK = new Cekirdek[1];

    public final Context ctx;
    public final Depo depo;
    public final ExecutorService isler = Executors.newFixedThreadPool(4);
    public Kimlik kimlik;
    public Ag ag;
    private volatile Kopru kopru;
    private volatile boolean acik;
    private final Map<String, GelenDosya> gelenDosyalar = new LinkedHashMap<>();
    /** Açık oturumun tohumu (RAM'de; oto_kaydet başarısız olursa yeniden denemek için). */
    private byte[] acikTohum;

    public static synchronized Cekirdek al(Context c) {
        if (ORNEK[0] == null) ORNEK[0] = new Cekirdek(c.getApplicationContext());
        return ORNEK[0];
    }

    public static synchronized Cekirdek varsa() {
        return ORNEK[0];
    }

    private Cekirdek(Context c) {
        this.ctx = c;
        this.depo = new Depo(c);
        // 2.5.2 onarım: eski sürümde tek bir keystore hatası oto_giris'i 0 yapıp oturumu
        // kalıcı kapatıyordu, oysa anahtar güvenli depoda duruyordu → ayarı geri aç.
        // (Kullanıcı kapatmışsa anahtar silinmiştir, bu durumda dokunmayız.)
        try {
            if ("0".equals(depo.ayar("oto_giris", "1")) && Kasa.varMi(c)) {
                depo.ayarYaz("oto_giris", "1");
                depo.ayarYaz("oto_hata", "");
            }
        } catch (Throwable ignored) {
        }
    }

    public void kopruAyarla(Kopru k) {
        this.kopru = k;
    }

    public boolean acik() {
        return acik;
    }

    // ---------------- olay yayını ----------------
    public void olay(String ad, Object veri) {
        Kopru k = kopru;
        if (k != null) k.olay(ad, veri);
    }

    public void yenile() {
        olay("yenile", null);
    }

    public File medyaDir() {
        File d = new File(ctx.getFilesDir(), "medya");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public File medyaDosya(String kimlik) {
        return new File(medyaDir(), kimlik);
    }

    // ---------------- hesap ----------------
    public Map<String, Object> hesapDurumu() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kurulu", depo.hesapVar());
        m.put("acik", acik);
        Map<String, Object> h = depo.hesapOku();
        if (h != null) {
            m.put("kullanici", h.get("kullanici"));
            m.put("nick", h.get("nick"));
            m.put("uid", h.get("uid"));
            m.put("hesapNo", h.get("kullanici"));
        }
        m.put("oto", "1".equals(depo.ayar("oto_giris", "1"))
                && (Kasa.varMi(ctx) || depo.ayar("oto_anahtar", "").length() > 20));
        m.put("otoHata", depo.ayar("oto_hata", ""));
        m.put("surum", surumAdi());
        return m;
    }

    /** Yeni hesap: yalnız takma ad yeter. Anahtar çifti cihazda üretilir, sunucu yok. */
    public Map<String, Object> hesapOlustur(String nick) {
        if (depo.hesapVar()) return hata("Bu cihazda zaten bir hesap var");
        nick = nick == null ? "" : nick.trim();
        if (nick.isEmpty()) return hata("Takma adını yaz (özellikle istediğin adı seçebilirsin)");
        if (nick.length() > 32) nick = nick.substring(0, 32);
        byte[] tohum = Hesap.tohumUret();
        Kimlik yeni = Kimlik.tohumla(nick, tohum);
        hesabiKaydet(yeni, tohum);
        Map<String, Object> r = baslat(yeni);
        r.put("anahtar", Hesap.anahtarKodu(tohum));
        r.put("hesapNo", yeni.hesapNo);
        r.put("yeniHesap", Boolean.TRUE);
        return r;
    }

    /**
     * Giriş: yalnızca hesap anahtarı (+ gerekiyorsa takma ad).
     * Aynı cihazdaki hesapla uyuşmazsa hata; anahtar yeni cihazda hesabı baştan kurar.
     */
    public Map<String, Object> giris(String anahtarKodu, String nick) {
        byte[] tohum = Hesap.anahtarOku(anahtarKodu);
        if (tohum == null) {
            return hata("Hesap anahtarı geçersiz. 50 karakter: 10 grup, 5'er harf/rakam (A-Z, 2-7).");
        }
        Map<String, Object> h = depo.hesapOku();
        if (h != null) {
            return tohumIleBaslat(tohum);
        }
        nick = nick == null ? "" : nick.trim();
        if (nick.isEmpty()) return hata("Bu cihazda hesap yok: takma adını da yaz");
        if (nick.length() > 32) nick = nick.substring(0, 32);
        Kimlik k = Kimlik.tohumla(nick, tohum);
        hesabiKaydet(k, tohum);
        Map<String, Object> r = baslat(k);
        r.put("hesapNo", k.hesapNo);
        return r;
    }

    private void hesabiKaydet(Kimlik k, byte[] tohum) {
        byte[] sarma = Kripto.hkdf(tohum, Kripto.sha256("muhur-kimlik|".getBytes()), "sarma", 32);
        byte[] nonce = Kripto.rastgele(12);
        byte[] ct = Kripto.sifrele(sarma, nonce, k.ozelDer());
        depo.hesapYaz(k.hesapNo, k.nick, k.uid, "", 0, "",
                k.pubB64(), Kripto.b64(Kripto.birlestir(nonce, ct)));
        kasaAc(tohum);
        otoKaydet(tohum);
    }

    private Map<String, Object> tohumIleBaslat(byte[] tohum) {
        Map<String, Object> h = depo.hesapOku();
        if (h == null) return hata("Bu cihazda hesap yok");
        try {
            byte[] sarma = Kripto.hkdf(tohum, Kripto.sha256("muhur-kimlik|".getBytes()), "sarma", 32);
            byte[] paket = Kripto.b64c(String.valueOf(h.get("sifreli_ozel")));
            byte[] ozel = Kripto.coz(sarma, Kripto.kes(paket, 0, 12), Kripto.kes(paket, 12, paket.length));
            Kimlik k = new Kimlik(String.valueOf(h.get("kullanici")), String.valueOf(h.get("nick")),
                    Kripto.b64c(String.valueOf(h.get("pub"))), Kripto.ecOzel(ozel));
            kasaAc(tohum);
            // Tohumu kısa sure RAM'de tut (oto_kaydet geç başarısız olursa tekrar denemek için)
            acikTohum = java.util.Arrays.copyOf(tohum, tohum.length);
            otoKaydet(tohum);
            java.util.Arrays.fill(tohum, (byte) 0);
            return baslat(k);
        } catch (Exception e) {
            return hata("Bu hesap anahtarı bu cihazdaki hesapla uyuşmuyor");
        }
    }

    /** Hesap anahtarını yeniden göster (keystore'da saklıysa). */
    public Map<String, Object> anahtarGoster() {
        if (!acik || kimlik == null) return hata("Önce giriş yap");
        byte[] tohum = Kasa.coz(ctx);
        if (tohum == null || tohum.length != Hesap.TOHUM_UZUNLUK) {
            return hata("Anahtar bu cihazda saklı değil: Ayarlar > Oturum'dan korumayı açmalısın");
        }
        Map<String, Object> m = basarili("");
        m.put("anahtar", Hesap.anahtarKodu(tohum));
        m.put("hesapNo", kimlik.hesapNo);
        java.util.Arrays.fill(tohum, (byte) 0);
        return m;
    }

    /** Bir hesap numarasının verilen açık anahtara ait olup olmadığını doğrular. */
    public Map<String, Object> hesapDogrula(String hesapNo, String pubB64) {
        String no = hesapNo == null ? "" : hesapNo.replaceAll("[^0-9]", "");
        if (!Hesap.hesapNoGecerli(no)) return hata("Hesap numarası geçersiz (11 hane, denetim hanesi tutmuyor)");
        byte[] pub = Kripto.b64c(pubB64);
        if (pub.length < 60) return hata("Açık anahtar okunamadı");
        String hesaplanan = Hesap.hesapNo(pub);
        Map<String, Object> m = basarili(hesaplanan.equals(no) ? "Aynı: bu anahtar bu hesap numarasına ait"
                : "Farklı: bu anahtar " + hesaplanan + " numarasına ait");
        m.put("ayni", hesaplanan.equals(no));
        m.put("hesaplanan", hesaplanan);
        return m;
    }

    private void otoKaydet(byte[] anahtar) {
        if (!"1".equals(depo.ayar("oto_giris", "1"))) {
            depo.ayarYaz("oto_anahtar", "");
            return;
        }
        // 2.5.2: tek bir keystore hatası otomatik girişi KALICI kapatmaz (eski hata:
        // sakla başarısız olunca oto_giris=0 yazılıyordu → sonraki açılışta giriş ekranı geliyordu).
        // Birkaç kez dener; yine olmazsa oto_giris=1 kalır, hata işaretlenir ve bir sonraki
        // açılış/girişte tekrar denenir.
        boolean ok = Kasa.sakla(ctx, anahtar);
        for (int i = 0; !ok && i < 3; i++) {
            try {
                Thread.sleep(250L * (i + 1));
            } catch (InterruptedException e) {
                break;
            }
            ok = Kasa.sakla(ctx, anahtar);
        }
        if (ok) {
            depo.ayarYaz("oto_hata", "");
        } else {
            depo.ayarYaz("oto_hata", String.valueOf(System.currentTimeMillis()));
            olay("toast", "Oturum anahtarı cihazda şifreli saklanamadı — bir sonraki açılışta tekrar denenecek");
        }
    }

    /** Saklanan oturum anahtarını onarmayı dene (para varsa ve keystore'da anahtar yoksa). */
    public Map<String, Object> otoOnar() {
        if (!"1".equals(depo.ayar("oto_giris", "1"))) return hata("Otomatik giriş kapalı");
        if (Kasa.coz(ctx) != null) {
            depo.ayarYaz("oto_hata", "");
            return basarili("Oturum anahtarı zaten saklı");
        }
        if (acikTohum == null) return hata("Oturum açık değil — hesap anahtarını bir kez yaz");
        boolean ok = Kasa.sakla(ctx, acikTohum);
        if (ok) {
            depo.ayarYaz("oto_hata", "");
            return basarili("Oturum anahtarı yeniden saklandı");
        }
        depo.ayarYaz("oto_hata", String.valueOf(System.currentTimeMillis()));
        return hata("Anahtar cihazda şifreli saklanamadı (keystore) — tekrar dene");
    }

    public Map<String, Object> otomatikGiris() {
        if (acik) return basarili("zaten açık");
        if (!depo.hesapVar()) return hata("Hesap yok");
        if (!"1".equals(depo.ayar("oto_giris", "1"))) return hata("Otomatik giriş kapalı");
        byte[] tohum = Kasa.coz(ctx);
        if (tohum == null) return hata("Saklanan anahtar okunamadı");
        if (tohum.length != Hesap.TOHUM_UZUNLUK) return hata("Saklanan anahtar bu sürümle uyumlu değil; hesap anahtarını gir");
        return tohumIleBaslat(tohum);
    }

    public Map<String, Object> otoGiris(boolean acikMi) {
        if (!acikMi) {
            depo.ayarYaz("oto_giris", "0");
            depo.ayarYaz("oto_anahtar", "");
            depo.ayarYaz("oto_hata", "");
            Kasa.sil(ctx);
            return basarili("Uygulama kapanınca şifre sorulacak");
        }
        if (kimlik == null) return hata("Önce giriş yap");
        // 2.5.2: açarken anahtar gerçekten saklanıyor mu? Eski sürümde ayar yazılıp tohum
        // saklanmıyordu → sonraki açılışta "Saklanan anahtar okunamadı" hatası.
        if (Kasa.coz(ctx) == null) {
            if (acikTohum == null || !Kasa.sakla(ctx, acikTohum)) {
                return hata("Anahtar cihazın güvenli deposuna yazılamadı — tekrar dene");
            }
        }
        depo.ayarYaz("oto_giris", "1");
        depo.ayarYaz("oto_hata", "");
        return basarili("Açık: uygulama kapanınca oturum korunur");
    }

    public Map<String, Object> cikisYap() {
        depo.ayarYaz("oto_anahtar", "");
        Kasa.sil(ctx);
        kilitlen();
        return basarili("Çıkış yapıldı");
    }

    private void kasaAc(byte[] parolaAnahtari) {
        byte[] kasa = Kripto.hkdf(parolaAnahtari, Kripto.sha256("obx-kasa|".getBytes()), "kasa", 32);
        Depo.kasaAyarla(kasa);
    }

    private Map<String, Object> baslat(Kimlik k) {
        this.kimlik = k;
        this.acik = true;
        try {
            ag = new Ag(k, this);
            ag.basla();
        } catch (Exception e) {
            olay("hata", "Ağ başlatılamadı: " + e.getMessage());
        }
        // Kayıtlı kişilerin onion adreslerini ağa tanıt
        for (Map<String, Object> kisi : depo.kisiler()) {
            String adres = String.valueOf(kisi.get("adres") == null ? "" : kisi.get("adres"));
            if (!adres.isEmpty() && ag != null) {
                ag.kayitliEs(String.valueOf(kisi.get("uid")), String.valueOf(kisi.get("nick")),
                        String.valueOf(kisi.get("kullanici")),
                        Kripto.b64c(String.valueOf(kisi.get("pub"))), adres,
                        (int) Json.alSayi(kisi, "port", 47111));
            }
        }
        // Tor girer girmez başlar (kullanıcı isteği): internetten mesajlaşma hemen hazır
        torBaslatSessiz();
        DinleServisi.baslat(ctx);
        Arama.al(ctx, this);
        isler.execute(() -> {
            try {
                Map<String, Object> g = Guncelleme.kontrol(ctx);
                if (g != null) olay("guncelleme", g);
            } catch (Exception ignored) {
            }
        });
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put("kullanici", k.kullanici);
        m.put("nick", k.nick);
        m.put("uid", k.uid);
        m.put("hesapNo", k.hesapNo);
        olay("giris", genelDurum());
        return m;
    }

    // ---------------- Tor ----------------
    private void torBaslatSessiz() {
        if (ag == null) return;
        depo.ayarYaz("tor_oto", "1");
        Tor tor = Tor.al(ctx);
        tor.basla(ag.port());
        isler.execute(() -> {
            long bitis = System.currentTimeMillis() + 180000;
            boolean sonHazir = false;
            while (System.currentTimeMillis() < bitis) {
                boolean h = tor.hazir();
                if (h && !tor.onion().isEmpty()) {
                    olay("tor", torDurum());
                    if (ag != null) ag.tumunuDene(); // Tor hazır: eşlere hemen bağlanmayı dene
                    break;
                }
                if (!tor.calisiyor()) break;
                if (h != sonHazir) {
                    sonHazir = h;
                    olay("tor", torDurum());
                }
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    return;
                }
            }
            olay("tor", torDurum());
            yenile();
        });
    }

    public Map<String, Object> torBaslat() {
        if (ag == null) return hata("Ağ hazır değil");
        Tor tor = Tor.al(ctx);
        tor.basla(ag.port());
        depo.ayarYaz("tor_oto", "1");
        isler.execute(() -> {
            for (int i = 0; i < 120; i++) {
                if (tor.hazir()) break;
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
            }
            olay("tor", torDurum());
            yenile();
        });
        Map<String, Object> m = basarili("Tor başlatılıyor…");
        m.put("tor", torDurum());
        return m;
    }

    public Map<String, Object> torDurdur() {
        Tor.al(ctx).durdur();
        depo.ayarYaz("tor_oto", "0");
        olay("tor", torDurum());
        return basarili("Tor durduruldu");
    }

    public Map<String, Object> torDurum() {
        Map<String, Object> m = Tor.al(ctx).durum();
        m.put("adres", torAdresi());
        return m;
    }

    public String torAdresi() {
        Tor tor = Tor.al(ctx);
        if (!tor.hazir() || tor.onion().isEmpty() || ag == null) return "";
        return tor.onion() + ":" + ag.port();
    }

    // ---------------- kilit ----------------
    public void kilitlen() {
        acik = false;
        if (acikTohum != null) {
            java.util.Arrays.fill(acikTohum, (byte) 0);
        }
        acikTohum = null;
        Depo.kasaAyarla(null);
        try {
            if (Arama.var()) Arama.al(ctx, this).bitir("kilitlendi");
        } catch (Exception ignored) {
        }
        try {
            Tor.al(ctx).durdur();
        } catch (Exception ignored) {
        }
        if (ag != null) {
            ag.dur();
            ag = null;
        }
        DinleServisi.durdur(ctx);
        olay("kilit", null);
    }

    public Map<String, Object> hesabiSil(String onayNo) {
        Map<String, Object> h = depo.hesapOku();
        if (h == null) return hata("Hesap yok");
        String kayitli = String.valueOf(h.get("kullanici"));
        String girilen = onayNo == null ? "" : onayNo.replaceAll("[^0-9]", "");
        if (!kayitli.equals(girilen)) {
            return hata("Onay için 11 haneli hesap numaranı doğru yazmalısın");
        }
        kilitlen();
        depo.hesabiSil();
        Kasa.sil(ctx);
        File[] dosyalar = medyaDir().listFiles();
        if (dosyalar != null) for (File f : dosyalar) f.delete();
        File[] tor = new File(ctx.getFilesDir(), "tor").listFiles();
        if (tor != null) {
            for (File f : tor) silRec(f);
        }
        olay("kilit", null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        return m;
    }

    private static void silRec(File f) {
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) for (File c : cs) silRec(c);
        }
        f.delete();
    }

    // ---------------- genel durum ----------------
    public Map<String, Object> genelDurum() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("acik", acik);
        if (kimlik != null) {
            m.put("kullanici", kimlik.kullanici);
            m.put("nick", kimlik.nick);
            m.put("uid", kimlik.uid);
            m.put("hesapNo", kimlik.hesapNo);
            m.put("davet", davetKodu());
        }
        m.put("ag", ag != null ? ag.durum() : new LinkedHashMap<>());
        m.put("tor", torDurum());
        m.put("boyut", depo.boyut());
        m.put("surum", surumAdi());
        Map<String, Object> video = new LinkedHashMap<>();
        video.put("cozunurluk", depo.ayar("video_cozunurluk", "720"));
        video.put("fps", depo.ayar("video_fps", "30"));
        m.put("video", video);
        m.put("otoKapat", depo.ayar("oto_kapat_dk", "15"));
        m.put("arkaPlan", ArkaPlan.acik(ctx));
        m.put("arkaPlanMod", ArkaPlan.mod(ctx));
        m.put("sonUyanma", UyanIsi.sonUyanma(ctx));
        m.put("uyanmaSayisi", UyanIsi.uyanmaSayisi(ctx));
        m.put("uyanPlanli", UyanIsi.planliMi(ctx));
        m.put("pilMuaf", ArkaPlan.pilMuaf(ctx));
        Map<String, Object> giz = new LinkedHashMap<>();
        giz.put("okundu", !"0".equals(depo.ayar("okundu_gonder", "1")));
        giz.put("cevrimici", !"0".equals(depo.ayar("cevrimici_goster", "1")));
        giz.put("bildirimGizle", "1".equals(depo.ayar("bildirim_gizle", "0")));
        m.put("gizlilik", giz);
        m.put("engelli", engelliListesi());
        m.put("otoHata", depo.ayar("oto_hata", ""));
        m.put("oto", "1".equals(depo.ayar("oto_giris", "1")));
        m.put("otoSakli", Kasa.varMi(ctx) || depo.ayar("oto_anahtar", "").length() > 20);
        return m;
    }

    public String surumAdi() {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    public int surumKodu() {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------- davet kodu / kişi ekleme (mesaj isteği) ----------------

    /**
     * Kısa davet kodu: "MHR2|" + base64url(ikili paket).
     * Paket: [sürüm 1] [EC noktası 65] [onion 35] [port 2] [nick uzunluğu 1] [nick] [CRC16 2]
     * Uzunluk, bilgi kaybı olmadan azalır (güvenlik aynı): uid açık anahtardan yeniden hesaplanır,
     * SPKI sabit öneki ve onion base32'si atılır. Eski MHR1/OBX4/OBX3 kodları hâlâ okunur.
     */
    public String davetKodu() {
        if (kimlik == null) return "";
        String onion = "";
        int port = 0;
        Tor tor = Tor.al(ctx);
        if (tor.hazir() && !tor.onion().isEmpty() && ag != null) {
            onion = tor.onion();
            port = ag.port();
        }
        String kod = Davet.paketle(kimlik.pub, kimlik.nick, onion, port);
        return kod != null ? kod : davetKoduEski();
    }

    /** Eski (uzun) davet kodu biçimi — yalnız gerekirse kullanılır. */
    private String davetKoduEski() {
        if (kimlik == null) return "";
        String onion = "";
        int port = 0;
        Tor tor = Tor.al(ctx);
        if (tor.hazir() && !tor.onion().isEmpty() && ag != null) {
            onion = tor.onion();
            port = ag.port();
        }
        String veri = "MHR1|" + kimlik.uid + "|" + kimlik.nick + "|" + kimlik.pubB64()
                + "|" + onion + "|" + port;
        return Kripto.b64(veri.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Davet kodundan kişiyi ekler ve ona MESAJ İSTEĞİ gönderir (kabul edilince yazışılır). */
    public Map<String, Object> davetCoz(String kod) {
        String temiz = kod == null ? "" : kod.trim();
        // Grup kodu (MHRG1|…) ise doğrudan gruba katıl.
        if (!temiz.isEmpty()) {
            try {
                String on = new String(Kripto.b64c(temiz), java.nio.charset.StandardCharsets.UTF_8);
                if (on.startsWith("MHRG1|")) return grubaKatil(temiz);
            } catch (Exception ignored) {
            }
        }
        try {
            byte[] pub;
            String uid;
            String nick;
            String onion;
            int port;
            if (temiz.startsWith(Davet.ONEK)) {
                Object[] k = Davet.coz(temiz);
                if (k == null) return hata("Davet kodu bozuk");
                pub = Kripto.b64c((String) k[0]);
                nick = (String) k[1];
                onion = (String) k[2];
                port = (Integer) k[3];
                uid = Kripto.uid(pub);
            } else {
                String s = new String(Kripto.b64c(temiz), java.nio.charset.StandardCharsets.UTF_8);
                String[] p = s.split("\\|", -1);
                if (p.length < 4 || !(p[0].equals("MHR1") || p[0].equals("OBX4") || p[0].equals("OBX3"))) {
                    return hata("Davet kodu tanınmadı");
                }
                pub = Kripto.b64c(p[3]);
                uid = Kripto.uid(pub);
                if (!uid.equals(p[1])) return hata("Davet kodu bozuk (kimlik uyuşmuyor)");
                onion = p.length > 4 ? p[4].trim() : "";
                port = 0;
                if (p.length > 5) {
                    try {
                        port = Integer.parseInt(p[5].trim());
                    } catch (Exception ignored) {
                    }
                }
                nick = p[2];
            }
            if (uid.equals(kimlik.uid)) return hata("Bu kendi davet kodun");
            if (!onion.isEmpty() && !Socks.onionMu(onion)) onion = "";
            Map<String, Object> var = depo.kisiOku(uid);
            int onay = var == null ? 0 : (int) Json.alSayi(var, "onay", 0);
            String kullanici = Hesap.hesapNo(pub);
            String pubB64 = Kripto.b64(pub);
            depo.kisiKaydet(uid, kullanici, nick, pubB64, onion, port, onay, var == null ? "giden" : "");
            depo.sohbetGaranti(uid, "birey", nick, uid);
            if (ag != null && !onion.isEmpty()) {
                ag.kayitliEs(uid, nick, kullanici, pub, onion, port);
            }
            if (onay == 0) {
                // mesaj isteği gönder
                ag.gonder(uid, Json.nesne("t", "istek", "uid", kimlik.uid, "nick", kimlik.nick,
                        "kullanici", kimlik.kullanici, "pub", kimlik.pubB64()));
                yenile();
                return basarili("Mesaj isteği gönderildi: " + nick + ". Kabul edince yazışabilirsin.");
            }
            yenile();
            return basarili("Kişi zaten ekli: " + nick);
        } catch (Exception e) {
            return hata("Davet kodu okunamadı");
        }
    }

    public List<Map<String, Object>> istekler() {
        return depo.istekler();
    }

    public Map<String, Object> istekKabul(String id) {
        Map<String, Object> i = depo.istekOku(id);
        if (i == null) return hata("İstek bulunamadı");
        String tip = String.valueOf(i.get("tip"));
        String uid = String.valueOf(i.get("uid"));
        String nick = String.valueOf(i.get("nick"));
        if ("grup".equals(tip)) {
            String gid = id;
            Map<String, Object> veri = Json.nesneOku(String.valueOf(i.get("veri")));
            String ad = Json.al(veri, "ad", "Grup");
            List<String> uyeler = new ArrayList<>();
            for (Object o : Json.alDizi(veri, "uyeler")) {
                String u = String.valueOf(o);
                if (!u.equals(kimlik.uid) && !uyeler.contains(u)) uyeler.add(u);
            }
            depo.sohbetGaranti(gid, "grup", ad, birlestir(uyeler));
            for (Object o : Json.alDizi(veri, "kanallar")) {
                Map<String, Object> k = o instanceof Map ? castMap(o) : new LinkedHashMap<>();
                String kid = Json.al(k, "id", "");
                String kad = Json.al(k, "ad", "");
                if (!kid.isEmpty()) depo.kanalEkle(kid, gid, kad.isEmpty() ? "genel" : kad);
            }
            if (depo.kanallar(gid).isEmpty()) depo.kanalEkle(gid + "_genel", gid, "genel");
            depo.istekSil(id);
            // kişi kaydını kabul et
            depo.kisiOnay(uid, 1, "gelen");
            Map<String, Object> k = depo.kisiOku(uid);
            if (k == null) {
                depo.kisiKaydet(uid, nick, nick, String.valueOf(i.get("pub")), null, 0, 1, "gelen");
            }
            if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_davet_kabul", "gid", gid,
                    "uid", kimlik.uid, "nick", kimlik.nick));
            yenile();
            Map<String, Object> m = basarili("Gruba katıldın: " + ad);
            m.put("gid", gid);
            return m;
        }
        depo.kisiOnay(uid, 1, "gelen");
        depo.sohbetGaranti(uid, "birey", nick, uid);
        depo.istekSil(id);
        if (ag != null) ag.gonder(uid, Json.nesne("t", "istek_kabul", "uid", kimlik.uid));
        yenile();
        return basarili("İstek kabul edildi");
    }

    public Map<String, Object> istekRed(String id) {
        Map<String, Object> i = depo.istekOku(id);
        if (i == null) return hata("İstek bulunamadı");
        String tip = String.valueOf(i.get("tip"));
        String uid = String.valueOf(i.get("uid"));
        if ("grup".equals(tip)) {
            depo.istekSil(id);
            if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_davet_red", "gid", id));
        } else {
            depo.istekSil(id);
            if (ag != null) ag.gonder(uid, Json.nesne("t", "istek_red", "uid", kimlik.uid));
            depo.kisiSil(uid);
        }
        yenile();
        return basarili("İstek reddedildi");
    }

    // ---------------- grup / kanal ----------------
    private static String birlestir(List<String> l) {
        return String.join(",", l);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    public Map<String, Object> grupOlustur(String ad, List<String> uyeler) {
        if (ad == null || ad.trim().isEmpty()) return hata("Grup adı boş olamaz");
        String gid = "g_" + UUID.randomUUID().toString().substring(0, 8);
        List<String> u = new ArrayList<>();
        if (uyeler != null) for (String x : uyeler) {
            if (x != null && !x.isEmpty() && !x.equals(kimlik.uid) && !u.contains(x)) u.add(x);
        }
        depo.sohbetGaranti(gid, "grup", ad.trim(), birlestir(u));
        grupKurucuYaz(gid, kimlik.uid);
        depo.kanalEkle(gid + "_genel", gid, "genel");
        for (String uid : u) grupDavetGonder(gid, uid);
        yenile();
        Map<String, Object> m = basarili("Grup oluşturuldu");
        m.put("id", gid);
        return m;
    }

    private void grupDavetGonder(String gid, String uid) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || ag == null) return;
        List<String> tum = new ArrayList<>();
        tum.add(kimlik.uid);
        tum.addAll(uyeListesi(String.valueOf(s.get("uyeler"))));
        List<Object> kanallar = new ArrayList<>();
        for (Map<String, Object> k : depo.kanallar(gid)) {
            String kid = String.valueOf(k.get("id"));
            Map<String, Object> iz = kanalIzinOku(gid, kid);
            kanallar.add(Json.nesne("id", kid, "ad", k.get("ad"),
                    "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc")));
        }
        ag.gonder(uid, Json.nesne("t", "grup_davet", "gid", gid, "ad", String.valueOf(s.get("ad")),
                "uyeler", tum, "kanallar", kanallar,
                "uid", kimlik.uid, "nick", kimlik.nick, "kullanici", kimlik.kullanici,
                "pub", kimlik.pubB64()));
        depo.grupDavetEkle(gid, uid);
    }

    /** Gruba, mesajlaşılan bir kişiyi davet eder (üye ekleme isteği gönderir). Yalnız grup yöneticisi. */
    public Map<String, Object> grupUyeDavet(String sohbet, String uid) {
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(sohbet)) return hata("Üye davetini yalnız grup yöneticisi gönderebilir");
        Map<String, Object> k = depo.kisiOku(uid);
        if (k == null) return hata("Kişi bulunamadı");
        if ((int) Json.alSayi(k, "onay", 0) != 1) {
            return hata("Kişi mesaj isteğini henüz kabul etmedi");
        }
        List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
        if (u.contains(uid)) return hata("Bu kişi zaten grupta");
        grupDavetGonder(sohbet, uid);
        yenile();
        return basarili("Grup daveti gönderildi");
    }

    /** Gönderilen grup davetini geri alır: davetli cihazın isteğini kaldırır, kaydı siler. */
    public Map<String, Object> grupDavetGeriAl(String sohbet, String uid) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(sohbet)) return hata("Daveti yalnız grup yöneticisi geri alabilir");
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
        if (u.contains(uid)) return hata("Bu kişi zaten grupta");
        depo.grupDavetSil(sohbet, uid);
        if (ag != null) {
            ag.gonder(uid, Json.nesne("t", "grup_davet_iptal", "gid", sohbet,
                    "ad", String.valueOf(s.get("ad"))));
        }
        yenile();
        return basarili("Grup daveti geri alındı");
    }

    /** Davet koduyla gruba üye ekleme: kişiyi ekler (istek) ve grup daveti gönderir. */
    public Map<String, Object> grupDavetKodla(String sohbet, String kod) {
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        Map<String, Object> r = davetCoz(kod);
        if (!Json.alBool(r, "ok", false)) return r;
        // hangi uid eklendi? kod içinden çöz
        try {
            String t = new String(Kripto.b64c(kod.trim()), java.nio.charset.StandardCharsets.UTF_8);
            String uid = t.split("\\|", -1)[1];
            Map<String, Object> k = depo.kisiOku(uid);
            if (k == null) return hata("Kişi eklenemedi");
            if ((int) Json.alSayi(k, "onay", 0) == 1) {
                List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
                if (!u.contains(uid)) grupDavetGonder(sohbet, uid);
                yenile();
                return basarili("Grup daveti gönderildi");
            }
            grupDavetGonder(sohbet, uid);
            yenile();
            return basarili("Kişi eklendi; grup daveti gönderildi (önce mesaj isteğini kabul etmeli)");
        } catch (Exception e) {
            return hata("Kod okunamadı");
        }
    }

    /** Grubun davet kodu: QR ya da metin olarak paylaşılır; okutan kişi doğrudan gruba katılır. */
    public Map<String, Object> grupDavetKodu(String sohbet) {
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        try {
            Map<String, Object> veri = new LinkedHashMap<>();
            veri.put("g", sohbet);
            veri.put("a", String.valueOf(s.get("ad")));
            List<Object> ks = new ArrayList<>();
            for (Map<String, Object> k : depo.kanallar(sohbet)) {
                String kid = String.valueOf(k.get("id"));
                Map<String, Object> iz = kanalIzinOku(sohbet, kid);
                ks.add(Json.nesne("i", kid, "a", k.get("ad"),
                        "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc")));
            }
            if (ks.isEmpty()) ks.add(Json.nesne("i", sohbet + "_genel", "a", "genel"));
            veri.put("k", ks);
            // Kısa kod: yalnız DAVET EDENİN bilgisi (QR küçük kalsın, kolay okunsun).
            // Diğer üyelerin adresleri katılınca "grup_uye_bilgi" sinyaliyle gelir.
            Map<String, Object> ben = new LinkedHashMap<>();
            ben.put("u", kimlik.uid);
            ben.put("n", kimlik.nick);
            ben.put("p", kimlik.pubB64());
            Tor tor = Tor.al(ctx);
            if (tor.hazir() && !tor.onion().isEmpty() && ag != null) {
                ben.put("o", tor.onion());
                ben.put("r", ag.port());
            }
            List<Object> us = new ArrayList<>();
            us.add(ben);
            veri.put("u", us);
            String kurucu = grupKurucu(sohbet);
            veri.put("f", kurucu.isEmpty() ? kimlik.uid : kurucu);
            veri.put("fs", kurucuImzasi(sohbet));
            String kod = Kripto.b64(("MHRG1|" + Json.yaz(veri))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Map<String, Object> m = basarili("");
            m.put("kod", kod);
            m.put("ad", String.valueOf(s.get("ad")));
            m.put("uye", uyeListesi(String.valueOf(s.get("uyeler"))).size() + 1);
            return m;
        } catch (Exception e) {
            return hata("Grup kodu üretilemedi");
        }
    }

    // ---------------- grup kurucusu / ban ----------------
    /** Kurucu sertifikası imza etiketi (DOMAIN SEPARATION): gid + kurucu uid bağlanır. */
    private static byte[] kurucuImzaVerisi(String gid, String uid) {
        return ("muhur-grup-kurucu|" + gid + "|" + uid).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Kurucu kaydı: `uid|imza` (imza = kurucunun kimlik anahtarıyla ECDSA, base64url) — kasa
     * anahtarıyla ŞİFRELİ saklanır. Böylece:
     *   - diskteki veritabanını doğrudan düzenlemek işe yaramaz (şifreli + imza kontrolü)
     *   - uygulama kodu değiştirilse bile başka biri kurucunun özel anahtarı olmadan
     *     kendini grup yöneticisi gibi gösteremez (imza doğrulanmadan kabul edilmez)
     */
    public String grupKurucu(String gid) {
        try {
            String k = depo.yonetimOku("grup_kurucu_" + gid, "");
            if (k == null || k.isEmpty()) return "";
            int i = k.indexOf('|');
            String uid = i < 0 ? k : k.substring(0, i);
            String imza = i < 0 ? "" : k.substring(i + 1);
            // Şifreli kayıttır; imza varsa kurucunun kendi açık anahtarıyla doğrulanır. Doğrulanamayan
            // kayıt yönetici hakkı vermez (disk/uygulama kurcalamasına karşı). İmzasız eski kayıt geçerli.
            if (!imza.isEmpty() && kurucuImzaDurum(gid, uid, imza) == 0) return "";
            return uid;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 1 = geçerli, 0 = geçersiz (farklı anahtar / bozuk), -1 = doğrulanamadı (açık anahtar yok). */
    private int kurucuImzaDurum(String gid, String uid, String imzaB64) {
        try {
            byte[] imza = Kripto.b64uc(imzaB64);
            if (imza == null || imza.length == 0) return 0;
            byte[] pub = null;
            if (kimlik != null && uid.equals(kimlik.uid)) pub = kimlik.pub;
            if (pub == null) {
                Map<String, Object> k = depo.kisiOku(uid);
                String pb = k == null ? "" : String.valueOf(k.get("pub"));
                if (pb == null || pb.isEmpty()) return -1;
                pub = Kripto.b64c(pb);
            }
            if (pub == null || pub.length < 60) return -1;
            if (!Kripto.uid(pub).equals(uid)) return 0;
            return Kripto.imzaDogrula(Kripto.ecGenel(pub), kurucuImzaVerisi(gid, uid), imza) ? 1 : 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    private String grupKurucuImza(String gid) {
        try {
            String k = depo.yonetimOku("grup_kurucu_" + gid, "");
            int i = k == null ? -1 : k.indexOf('|');
            return (i < 0 || i == k.length() - 1) ? "" : k.substring(i + 1);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Sinyallere eklenen kurucu imzası (biz kurucuysak taze imza, değilsek saklı sertifika). */
    public String kurucuImzasi(String gid) {
        String k = grupKurucu(gid);
        if (k.isEmpty()) k = kimlik == null ? "" : kimlik.uid;
        if (k.isEmpty()) return "";
        if (kimlik != null && k.equals(kimlik.uid)) {
            byte[] s = kimlik.imzala(kurucuImzaVerisi(gid, k));
            return s == null ? "" : Kripto.b64u(s);
        }
        return grupKurucuImza(gid);
    }

    /** Yerel yazım (biz kurucuyuz: kimlik anahtarımızla imzalarız; yoksa eski davranış). */
    private void grupKurucuYaz(String gid, String uid) {
        try {
            if (uid == null || uid.isEmpty()) return;
            String imza = "";
            if (kimlik != null && uid.equals(kimlik.uid)) {
                byte[] s = kimlik.imzala(kurucuImzaVerisi(gid, uid));
                if (s != null) imza = Kripto.b64u(s);
            }
            depo.yonetimYaz("grup_kurucu_" + gid, imza.isEmpty() ? uid : uid + "|" + imza);
        } catch (Throwable ignored) {
        }
    }

    /**
     * UZAKTAN gelen kurucu sertifikası: imza doğrulanmadan yazılmaz.
     * @return kabul edildi mi
     */
    private boolean grupKurucuYazImzali(String gid, String uid, String imzaB64, String pubB64) {
        try {
            if (uid == null || uid.isEmpty()) return false;
            if (kimlik != null && uid.equals(kimlik.uid)) {
                grupKurucuYaz(gid, uid);
                return true;
            }
            String mevcut = grupKurucu(gid);
            if (!mevcut.isEmpty() && !mevcut.equals(uid)) return false; // kurucu değiştirilemez
            if (imzaB64 == null || imzaB64.isEmpty()) {
                // Eski sürüm (≤2.3.0) imza göndermiyor: yalnız kurucu henüz bilinmiyorken kabul et.
                if (mevcut.isEmpty()) {
                    depo.yonetimYaz("grup_kurucu_" + gid, uid);
                    return true;
                }
                return false;
            }
            byte[] imza = Kripto.b64uc(imzaB64);
            if (imza == null) return false;
            // İmzayı doğrulayacak açık anahtar: verilen listeden ya da kişi kaydından
            String pub = pubB64;
            if (pub == null || pub.isEmpty()) {
                Map<String, Object> k = depo.kisiOku(uid);
                pub = k == null ? "" : String.valueOf(k.get("pub"));
            }
            if (pub == null || pub.isEmpty()) return false;
            byte[] pb = Kripto.b64c(pub);
            if (pb == null || pb.length < 60 || !Kripto.uid(pb).equals(uid)) return false;
            if (!Kripto.imzaDogrula(Kripto.ecGenel(pb), kurucuImzaVerisi(gid, uid), imza)) return false;
            depo.yonetimYaz("grup_kurucu_" + gid, uid + "|" + imzaB64);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Mesajdaki üye listesinden (u[{u,p}]) bir uid'nin açık anahtarını bulur. */
    private static String pubBul(Map<String, Object> m, String uid) {
        for (Object o : Json.alDizi(m, "u")) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> x = castMap(o);
            if (uid.equals(Json.al(x, "u", ""))) return Json.al(x, "p", "");
        }
        return "";
    }

    /**
     * Yönetim sinyalinde (kanal/izin/sustur) kurucu kimin olduğunu bulur. Kurucu henüz bilinmiyorsa
     * ya da imzasız kayıtlıysa, gönderenin imzasını (fs) doğrulayıp sertifikayı yazar; doğrulanamazsa
     * boş döner (sinyal işlenmez).
     */
    private String yoneticiKurucu(String gid, String uid, Map<String, Object> m, byte[] gondericiPub) {
        String kurucu = grupKurucu(gid);
        String fs = Json.al(m, "fs", "");
        boolean imzasizKayit = kurucu.isEmpty() || (kurucu.equals(uid) && grupKurucuImza(gid).isEmpty());
        if (imzasizKayit && !fs.isEmpty()) {
            String pubB = pubBul(m, uid);
            if (pubB.isEmpty() && gondericiPub != null && gondericiPub.length >= 60) pubB = Kripto.b64(gondericiPub);
            if (grupKurucuYazImzali(gid, uid, fs, pubB)) kurucu = uid;
        }
        return kurucu;
    }

    /** Kurucu, grubun sahibi mi? (kurucu kayıtlı değilse false) */
    public boolean grupSahibiMi(String gid) {
        String k = grupKurucu(gid);
        return !k.isEmpty() && k.equals(kimlik.uid);
    }

    private static List<String> banListesi(String deger) {
        List<String> l = new ArrayList<>();
        if (deger == null || deger.isEmpty()) return l;
        for (String p : deger.split(",")) {
            if (!p.trim().isEmpty()) l.add(p.trim());
        }
        return l;
    }

    public boolean grupBanli(String gid, String uid) {
        return banListesi(depo.yonetimOku("grup_ban_" + gid, "")).contains(uid);
    }

    private void grupBanEkle(String gid, String uid) {
        try {
            List<String> l = banListesi(depo.yonetimOku("grup_ban_" + gid, ""));
            if (!l.contains(uid)) l.add(uid);
            StringBuilder sb = new StringBuilder();
            for (String x : l) {
                if (sb.length() > 0) sb.append(',');
                sb.append(x);
            }
            depo.yonetimYaz("grup_ban_" + gid, sb.toString());
        } catch (Throwable ignored) {
        }
    }

    /** Kurucu bir üyeyi gruptan çıkarır (ban=true ise bir daha katılamaz). */
    public Map<String, Object> grupUyeAt(String gid, String uid, boolean ban) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (uid == null || uid.isEmpty()) return hata("Üye belirtilmedi");
        if (uid.equals(kimlik.uid)) return hata("Kendini atamazsın");
        if (!grupSahibiMi(gid)) return hata("Sadece grubu kuran atabilir");
        List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
        if (!u.contains(uid)) return hata("Bu kişi grupta değil");
        u.remove(uid);
        depo.sohbetUyeler(gid, birlestir(u));
        if (ban) grupBanEkle(gid, uid);
        if (ag != null) {
            ag.gonder(uid, Json.nesne("t", "grup_at", "gid", gid, "ban", ban, "sebep",
                    ban ? "Gruptan yasaklandın" : "Gruptan çıkarıldın",
                    "fs", kurucuImzasi(gid)));
            grupUyeleriYayinla(gid);
        }
        String ad = String.valueOf(s.get("ad"));
        yenile();
        return basarili((ban ? "Yasaklandı: " : "Gruptan atıldı: ") + ad);
    }

    // ---------------- kanal izinleri: kim görür, kim yazar ----------------
    private static final String IZ_HERKES = "herkes";
    private static final String IZ_YONETICI = "yonetici";
    private static final String IZ_SECILI = "secili";

    /** Kanal kaydındaki id → mesaj tablosundaki kanal değeri (genel kanal "" olarak saklanır). */
    private static String mesajKanal(String gid, String kid) {
        return "genel".equals(kanalKisaAd(gid, kid)) ? "" : kid;
    }

    /** Kanalın kısa adı: "genel" (id boş ya da <gid>_genel) veya id'nin gid sonrası kısmı. */
    private static String kanalKisaAd(String gid, String kid) {
        if (kid == null || kid.isEmpty() || "genel".equals(kid)) return "genel";
        if (gid != null && kid.startsWith(gid + "_")) return kid.substring(gid.length() + 1);
        return kid;
    }

    private String kanalIzinYolu(String gid, String kid) {
        return "kanal_izin_" + gid + "_" + kanalKisaAd(gid, kid);
    }

    private static List<String> uidListesi(Object dizi) {
        List<String> l = new ArrayList<>();
        if (dizi instanceof List) {
            for (Object o : (List<?>) dizi) {
                String x = String.valueOf(o);
                if (!x.isEmpty() && !"null".equals(x) && !l.contains(x)) l.add(x);
            }
        }
        return l;
    }

    private static String izDuzelt(String v) {
        if (IZ_YONETICI.equals(v) || IZ_SECILI.equals(v)) return v;
        return IZ_HERKES;
    }

    /** Kanal izni: {"g":"herkes|yonetici|secili","gc":[uid...],"y":"...","yc":[uid...]} */
    public Map<String, Object> kanalIzinOku(String gid, String kid) {
        return kanalIzinOku(gid, kid, 0);
    }

    private Map<String, Object> kanalIzinOku(String gid, String kid, int derinlik) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("g", IZ_HERKES);
        m.put("gc", new ArrayList<String>());
        m.put("y", IZ_HERKES);
        m.put("yc", new ArrayList<String>());
        try {
            String s = depo.yonetimOku(kanalIzinYolu(gid, kid), "");
            if (s == null || s.isEmpty()) {
                // Dal kendi izni kayıtlı değilse üst kanalın iznini devralır.
                String ust = derinlik < 3 ? kanalUstBul(gid, kid) : "";
                if (!ust.isEmpty()) return kanalIzinOku(gid, ust, derinlik + 1);
                return m;
            }
            Map<String, Object> v = Json.nesneOku(s);
            m.put("g", izDuzelt(Json.al(v, "g", IZ_HERKES)));
            m.put("y", izDuzelt(Json.al(v, "y", IZ_HERKES)));
            m.put("gc", uidListesi(v.get("gc")));
            m.put("yc", uidListesi(v.get("yc")));
        } catch (Throwable ignored) {
        }
        return m;
    }

    /** Kanal bir dal (thread) ise üst kanalının id'si, değilse "". */
    private String kanalUstBul(String gid, String kid) {
        if (gid == null || gid.isEmpty() || kid == null || kid.isEmpty()) return "";
        String aradim = "genel".equals(kid) ? gid + "_genel" : kid;
        for (Map<String, Object> k : depo.kanallar(gid)) {
            if (aradim.equals(String.valueOf(k.get("id")))) {
                Object u = k.get("ust");
                return u == null ? "" : String.valueOf(u);
            }
        }
        return "";
    }

    /** Kısa adı/idsi verilen kanalın kayıtlı id'si ("" ya da "genel" → <gid>_genel). */
    private String kanalIdCoz(String gid, String kid) {
        String aradim = (kid == null || kid.isEmpty() || "genel".equals(kid)) ? gid + "_genel" : kid;
        for (Map<String, Object> k : depo.kanallar(gid)) {
            if (aradim.equals(String.valueOf(k.get("id")))) return aradim;
        }
        return "";
    }

    private void kanalIzinKaydet(String gid, String kid, Map<String, Object> m) {
        Map<String, Object> iz = new LinkedHashMap<>();
        iz.put("g", izDuzelt(Json.al(m, "g", IZ_HERKES)));
        iz.put("gc", uidListesi(m.get("gc")));
        iz.put("y", izDuzelt(Json.al(m, "y", IZ_HERKES)));
        iz.put("yc", uidListesi(m.get("yc")));
        try {
            depo.yonetimYaz(kanalIzinYolu(gid, kid), Json.yaz(iz));
        } catch (Throwable ignored) {
        }
        // NSFW işareti aynı sinyalle taşınıyor; varsa ayrı ayar olarak yaz, yoksa dokunma.
        if (m.containsKey("nsfw")) kanalNsfwYaz(gid, kid, Json.alBool(m, "nsfw", false));
    }

    /** Grubun kurucusu (kayıtlı değilse davranışı engellemeyen yerel sahip). */
    private String kurucuVeyaBen(String gid) {
        String k = grupKurucu(gid);
        return k.isEmpty() ? (kimlik == null ? "" : kimlik.uid) : k;
    }

    /** uid bu kanalı görebilir mi? (grubu kuran her zaman görür) */
    public boolean kanalGorunur(String gid, String kid, String uid) {
        if (uid == null || uid.isEmpty()) return false;
        if (uid.equals(kurucuVeyaBen(gid))) return true;
        Map<String, Object> iz = kanalIzinOku(gid, kid);
        String g = String.valueOf(iz.get("g"));
        if (IZ_HERKES.equals(g)) return true;
        if (IZ_YONETICI.equals(g)) return false;
        return uidListesi(iz.get("gc")).contains(uid);
    }

    /** uid bu kanala yazabilir mi? (grubu kuran her zaman yazar) */
    public boolean kanalYazabilir(String gid, String kid, String uid) {
        if (uid == null || uid.isEmpty()) return false;
        if (uid.equals(kurucuVeyaBen(gid))) return true;
        if (!kanalGorunur(gid, kid, uid)) return false;
        Map<String, Object> iz = kanalIzinOku(gid, kid);
        String y = String.valueOf(iz.get("y"));
        if (IZ_HERKES.equals(y)) return true;
        if (IZ_YONETICI.equals(y)) return false;
        return uidListesi(iz.get("yc")).contains(uid);
    }

    /** Yerel kullanıcı bu gruptaki kanala yazabilir mi? Değilse nedeni (yoksa null). */
    public String yazmaEngeli(String gid, String kid) {
        if (kimlik == null) return "Oturum kapalı";
        long kalan = susturKalan(gid, kimlik.uid);
        if (kalan > 0) {
            long dk = (kalan + 59999) / 60000;
            return "Susturuldun: " + dk + " dk sonra yeniden yazabilirsin";
        }
        if (!kanalYazabilir(gid, kid, kimlik.uid)) return "Bu kanalda yazma iznin yok";
        return null;
    }

    /** Kurucu kanal izinlerini değiştirir: görünürlük ve yazma. Üyelere sinyalle dağıtılır. */
    public Map<String, Object> kanalIzinAyarla(String gid, String kid, String gorunurluk,
                                                List<String> gorunurSecili, String yazma, List<String> yazarSecili) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(gid)) return hata("Kanal izinlerini yalnızca grubu kuran değiştirebilir");
        Map<String, Object> iz = new LinkedHashMap<>();
        iz.put("g", izDuzelt(gorunurluk));
        iz.put("gc", seciliTemizle(gorunurSecili));
        iz.put("y", izDuzelt(yazma));
        iz.put("yc", seciliTemizle(yazarSecili));
        try {
            depo.yonetimYaz(kanalIzinYolu(gid, kid), Json.yaz(iz));
        } catch (Exception e) {
            return hata("İzin kaydedilemedi");
        }
        if (ag != null) {
            for (String uid : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (uid.equals(kimlik.uid)) continue;
                ag.gonder(uid, Json.nesne("t", "grup_kanal_izin", "gid", gid, "kid", kid,
                        "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc"),
                        "fs", kurucuImzasi(gid)));
            }
        }
        yenile();
        return basarili("Kanal izinleri kaydedildi");
    }

    private List<String> seciliTemizle(List<String> giris) {
        List<String> l = new ArrayList<>();
        if (giris == null) return l;
        for (String u : giris) {
            if (u == null || u.isEmpty() || l.contains(u)) continue;
            if (kimlik != null && u.equals(kimlik.uid)) continue; // kurucu zaten her zaman
            l.add(u);
        }
        return l;
    }

    /** Kanalın izniyle birlikte listesi (davet kodu / grup sinyalleri için). */
    private List<Object> kanalListesiIzinli(String gid) {
        List<Object> l = new ArrayList<>();
        for (Map<String, Object> k : depo.kanallar(gid)) {
            String kid = String.valueOf(k.get("id"));
            String ad = String.valueOf(k.get("ad"));
            Map<String, Object> iz = kanalIzinOku(gid, kid);
            l.add(Json.nesne("id", kid, "ad", ad, "ust", k.get("ust") == null ? "" : k.get("ust"),
                    "nsfw", kanalNsfw(gid, kid),
                    "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc")));
        }
        return l;
    }

    /** Bana görünen kanallar: id, ad, g, y, gc, yc, yazabilir. */
    public List<Map<String, Object>> gorunurKanallar(String gid) {
        List<Map<String, Object>> l = new ArrayList<>();
        String ben = kimlik == null ? "" : kimlik.uid;
        for (Map<String, Object> k : depo.kanallar(gid)) {
            String kid = String.valueOf(k.get("id"));
            if (!kanalGorunur(gid, kid, ben)) continue;
            Map<String, Object> iz = kanalIzinOku(gid, kid);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", kid);
            m.put("ad", k.get("ad"));
            m.put("ust", k.get("ust") == null ? "" : k.get("ust"));
            m.put("g", iz.get("g"));
            m.put("y", iz.get("y"));
            m.put("gc", iz.get("gc"));
            m.put("yc", iz.get("yc"));
            m.put("yazabilir", kanalYazabilir(gid, kid, ben));
            m.put("nsfw", kanalNsfw(gid, kid));
            m.put("okunmamis", depo.okunmamisSayi(gid, mesajKanal(gid, kid)));
            l.add(m);
        }
        return l;
    }

    // ---------------- NSFW (18+) işareti -------------

    private String kanalNsfwYolu(String gid, String kid) {
        return "kanal_nsfw_" + gid + "_" + kanalKisaAd(gid, kid);
    }

    /** Kanal NSFW mi? Dalın kendi kaydı yoksa üst kanaldan devralır. */
    public boolean kanalNsfw(String gid, String kid) {
        String v = depo.yonetimOku(kanalNsfwYolu(gid, kid), "");
        if ("1".equals(v)) return true;
        if ("0".equals(v)) return false;
        String ust = kanalUstBul(gid, kid);
        if (!ust.isEmpty() && !ust.equals(kid)) return kanalNsfwDerin(gid, ust, 1);
        return false;
    }

    private boolean kanalNsfwDerin(String gid, String kid, int derinlik) {
        String v = depo.yonetimOku(kanalNsfwYolu(gid, kid), "");
        if ("1".equals(v)) return true;
        if ("0".equals(v)) return false;
        if (derinlik > 3) return false;
        String ust = kanalUstBul(gid, kid);
        if (!ust.isEmpty() && !ust.equals(kid)) return kanalNsfwDerin(gid, ust, derinlik + 1);
        return false;
    }

    private void kanalNsfwYaz(String gid, String kid, boolean on) {
        try {
            depo.yonetimYaz(kanalNsfwYolu(gid, kid), on ? "1" : "0");
        } catch (Throwable ignored) {
        }
    }

    public boolean grupNsfw(String gid) {
        return "1".equals(depo.yonetimOku("grup_nsfw_" + gid, ""));
    }

    private void grupNsfwYaz(String gid, boolean on) {
        try {
            depo.yonetimYaz("grup_nsfw_" + gid, on ? "1" : "");
        } catch (Throwable ignored) {
        }
    }

    /** Kanal NSFW işaretini değiştirir (yalnız grup yöneticisi); üyelere sinyalle yayılır. */
    public Map<String, Object> kanalNsfwAyarla(String gid, String kid, boolean on) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(gid)) return hata("NSFW işaretini yalnız grup yöneticisi değiştirebilir");
        String gercek = kanalIdCoz(gid, kid);
        if (gercek.isEmpty()) return hata("Kanal bulunamadı");
        kanalNsfwYaz(gid, gercek, on);
        Map<String, Object> iz = kanalIzinOku(gid, gercek);
        if (ag != null) {
            for (String uid : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (uid.equals(kimlik.uid)) continue;
                ag.gonder(uid, Json.nesne("t", "grup_kanal_izin", "gid", gid, "kid", gercek,
                        "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc"),
                        "nsfw", on, "fs", kurucuImzasi(gid)));
            }
        }
        yenile();
        return basarili(on ? "Kanal NSFW (18+) olarak işaretlendi" : "Kanal NSFW işareti kaldırıldı");
    }

    /** Grup NSFW işaretini değiştirir (yalnız grup yöneticisi); üyelere sinyalle yayılır. */
    public Map<String, Object> grupNsfwAyarla(String gid, boolean on) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(gid)) return hata("NSFW işaretini yalnız grup yöneticisi değiştirebilir");
        grupNsfwYaz(gid, on);
        if (ag != null) {
            for (String uid : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (uid.equals(kimlik.uid)) continue;
                ag.gonder(uid, Json.nesne("t", "grup_nsfw", "gid", gid, "on", on,
                        "ad", String.valueOf(s.get("ad")), "fs", kurucuImzasi(gid)));
            }
        }
        yenile();
        return basarili(on ? "Grup NSFW (18+) olarak işaretlendi" : "Grup NSFW işareti kaldırıldı");
    }

    // ---------------- geçici susturma (15 dk mesaj yazamaz) ----------------
    public static final int SUSTURMA_DK = 15;

    private Map<String, Long> susturmaOku(String gid) {
        Map<String, Long> m = new LinkedHashMap<>();
        String s = depo.yonetimOku("sustur_" + gid, "");
        if (s == null || s.isEmpty()) return m;
        long simdi = System.currentTimeMillis();
        for (String p : s.split(",")) {
            int i = p.indexOf(':');
            if (i <= 0) continue;
            try {
                long bitis = Long.parseLong(p.substring(i + 1).trim());
                if (bitis > simdi) m.put(p.substring(0, i).trim(), bitis);
            } catch (Exception ignored) {
            }
        }
        return m;
    }

    private void susturmaYaz(String gid, Map<String, Long> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getKey()).append(':').append(e.getValue());
        }
        depo.yonetimYaz("sustur_" + gid, sb.toString());
    }

    /** uid bu grupta susturuldu mu? Kalan süre (ms), 0 = değil. */
    public long susturKalan(String gid, String uid) {
        Long bitis = susturmaOku(gid).get(uid);
        if (bitis == null) return 0;
        return Math.max(0, bitis - System.currentTimeMillis());
    }

    /** Kurucu bir üyeyi geçici susturur (varsayılan 15 dk): bu süre boyunca mesaj yazamaz. */
    public Map<String, Object> grupSustur(String gid, String uid, int dakika) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (uid == null || uid.isEmpty()) return hata("Üye belirtilmedi");
        if (uid.equals(kimlik.uid)) return hata("Kendini susturamazsın");
        if (!grupSahibiMi(gid)) return hata("Susturmayı yalnızca grubu kuran yapabilir");
        if (!uyeListesi(String.valueOf(s.get("uyeler"))).contains(uid)) return hata("Bu kişi grupta değil");
        if (dakika <= 0) dakika = SUSTURMA_DK;
        long bitis = System.currentTimeMillis() + dakika * 60000L;
        Map<String, Long> m = susturmaOku(gid);
        m.put(uid, bitis);
        susturmaYaz(gid, m);
        susturYayinla(gid, uid, bitis);
        yenile();
        return basarili("Susturuldu: " + dakika + " dk mesaj yazamaz");
    }

    public Map<String, Object> grupSusturKaldir(String gid, String uid) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (uid == null || uid.isEmpty()) return hata("Üye belirtilmedi");
        if (!grupSahibiMi(gid)) return hata("Susturmayı yalnızca grubu kuran kaldırabilir");
        Map<String, Long> m = susturmaOku(gid);
        m.remove(uid);
        susturmaYaz(gid, m);
        susturYayinla(gid, uid, 0);
        yenile();
        return basarili("Susturma kaldırıldı");
    }

    private void susturYayinla(String gid, String uid, long bitis) {
        if (ag == null || sohbetOku(gid) == null) return;
        for (String u : uyeListesi(String.valueOf(sohbetOku(gid).get("uyeler")))) {
            if (u.equals(kimlik.uid)) continue;
            ag.gonder(u, Json.nesne("t", "grup_sustur", "gid", gid, "uid", uid, "bitis", bitis,
                    "fs", kurucuImzasi(gid)));
        }
    }

    // ---------------- kullanıcı profili ----------------
    /** Yaş veya istediğin kullanıcının profili: takma ad, hesap no, çevrimiçi, ortak gruplar. */
    public Map<String, Object> kullaniciProfili(String uid) {
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        String ben = kimlik == null ? "" : kimlik.uid;
        boolean kendim = uid.equals(ben);
        Map<String, Object> k = depo.kisiOku(uid);
        Map<String, Object> m = basarili("");
        m.put("uid", uid);
        m.put("ben", kendim);
        if (kendim) {
            m.put("nick", kimlik.nick);
            m.put("kullanici", kimlik.kullanici);
            m.put("cevrimici", true);
            m.put("kisi", true);
        } else if (k != null) {
            m.put("nick", String.valueOf(k.get("nick")));
            m.put("kullanici", String.valueOf(k.get("kullanici") == null ? "" : k.get("kullanici")));
            m.put("cevrimici", ag != null && ag.cevrimici(uid));
            m.put("kisi", (int) Json.alSayi(k, "onay", 0) == 1);
        } else {
            m.put("nick", uid);
            m.put("kullanici", "");
            m.put("cevrimici", ag != null && ag.cevrimici(uid));
            m.put("kisi", false);
        }
        m.put("gruplar", ortakGruplar(uid, kendim));
        return m;
    }

    private List<Object> ortakGruplar(String uid, boolean kendim) {
        List<Object> l = new ArrayList<>();
        try {
            for (Map<String, Object> s : depo.sohbetler()) {
                if (!"grup".equals(String.valueOf(s.get("tip")))) continue;
                if (!kendim && !uyeListesi(String.valueOf(s.get("uyeler"))).contains(uid)) continue;
                l.add(Json.nesne("id", s.get("id"), "ad", s.get("ad")));
            }
        } catch (Throwable ignored) {
        }
        return l;
    }

    // ---------------- sesli oda yardımcıları ----------------
    public List<String> grupUyeUidlari(String gid) {
        List<String> l = new ArrayList<>();
        Map<String, Object> s = sohbetOku(gid);
        if (s == null) return l;
        for (String u : uyeListesi(String.valueOf(s.get("uyeler")))) {
            if (!u.equals(kimlik.uid) && !l.contains(u)) l.add(u);
        }
        return l;
    }

    public String grupAdi(String gid) {
        Map<String, Object> s = sohbetOku(gid);
        return s == null ? "Grup" : String.valueOf(s.get("ad"));
    }

    public String benimUid() {
        return kimlik == null ? "" : kimlik.uid;
    }

    public String benimNick() {
        return kimlik == null ? "" : kimlik.nick;
    }

    public String benimPub() {
        return kimlik == null ? "" : kimlik.pubB64();
    }

    public String benimOnion() {
        Tor tor = Tor.al(ctx);
        if (tor.hazir() && !tor.onion().isEmpty() && ag != null) return tor.onion();
        return "";
    }

    public int benimPort() {
        return ag == null ? 0 : ag.port();
    }

    // ---------------- arama geçmişi ----------------
    public Map<String, Object> aramaGecmisi() {
        Map<String, Object> m = basarili("");
        m.put("liste", depo.aramalar(120));
        return m;
    }

    public Map<String, Object> aramaGecmisiTemizle() {
        depo.aramaTemizle();
        return basarili("Arama geçmişi temizlendi");
    }

    /**
     * Grup davet kodunu okur ve grup yöneticisine KATILMA İSTEĞİ gönderir.
     * Yönetici onaylayınca "grup_katil_onay" ile grup kurulur (onaysız katılma yok).
     */
    public Map<String, Object> grubaKatil(String kod) {
        try {
            if (kod == null || kod.trim().isEmpty()) return hata("Kod boş");
            String t = new String(Kripto.b64c(kod.trim()), java.nio.charset.StandardCharsets.UTF_8);
            if (!t.startsWith("MHRG1|")) return hata("Grup kodu tanınmadı");
            Map<String, Object> veri = Json.nesneOku(t.substring(6));
            String gid = Json.al(veri, "g", "");
            String ad = Json.al(veri, "a", "Grup");
            if (gid.isEmpty()) return hata("Grup kodu bozuk");
            if (sohbetOku(gid) != null) return hataSm("Zaten üyesin: " + ad, gid);
            if (grupBanli(gid, kimlik.uid)) return hata("Bu gruba katılman yasaklandı");
            // Kapıcı: kodun içindeki davet eden (yoksa kurucu)
            String kapici = "";
            for (Object o : Json.alDizi(veri, "u")) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> kapi = castMap(o);
                String ku = Json.al(kapi, "u", "");
                if (ku.isEmpty() || ku.equals(kimlik.uid)) continue;
                String kp = Json.al(kapi, "p", "");
                byte[] pb = Kripto.b64c(kp);
                if (pb == null || !Kripto.uid(pb).equals(ku)) continue;
                String kon = Json.al(kapi, "o", "");
                int kport = (int) Json.alSayi(kapi, "r", 0);
                String knick = Json.al(kapi, "n", ku);
                String kkul = Hesap.hesapNo(pb);
                depo.kisiKaydet(ku, kkul, knick, kp, kon, kport, 1, "grup");
                if (ag != null && !kon.isEmpty()) ag.kayitliEs(ku, knick, kkul, pb, kon, kport);
                kapici = ku;
                break;
            }
            if (kapici.isEmpty()) return hata("Grup kodu geçersiz (davet eden yok)");
            Tor tor = Tor.al(ctx);
            boolean onionVar = tor.hazir() && !tor.onion().isEmpty() && ag != null;
            Map<String, Object> istek = new LinkedHashMap<>();
            istek.put("gid", gid);
            istek.put("ad", ad);
            istek.put("kurucu", Json.al(veri, "f", ""));
            istek.put("ks", Json.al(veri, "fs", ""));
            istek.put("kapici", kapici);
            istek.put("ts", System.currentTimeMillis());
            depo.ayarYaz("katilma_bekle_" + gid, Json.yaz(istek));
            if (ag == null || !ag.gonder(kapici, Json.nesne("t", "grup_katil_istek", "gid", gid,
                    "ad", ad, "uid", kimlik.uid, "nick", kimlik.nick, "kullanici", kimlik.kullanici,
                    "pub", kimlik.pubB64(), "onion", onionVar ? tor.onion() : "",
                    "port", onionVar ? ag.port() : 0))) {
                return hata("İstek gönderilemedi: davet edene bağlanılamadı");
            }
            yenile();
            Map<String, Object> m = basarili("Katılma isteği gönderildi: " + ad +
                    " (grup yöneticisi onaylayınca katılırsın)");
            m.put("bekliyor", true);
            return m;
        } catch (Exception e) {
            return hata("Grup kodu okunamadı");
        }
    }

    /** Yönetici: gruba katılmak isteyenlerin listesi. */
    public Map<String, Object> grupKatilIstekleri(String gid) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null) return hata("Grup bulunamadı");
        Map<String, Object> m = basarili("");
        m.put("benKurucu", grupSahibiMi(gid));
        m.put("liste", depo.katilmaListe(gid, "gelen"));
        return m;
    }

    /** Yönetici: gruba katılma isteğini onaylar ya da reddeder. */
    public Map<String, Object> grupKatilOnayla(String gid, String uid, boolean kabul) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(gid)) return hata("Yalnızca grubu kuran onaylayabilir");
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        Map<String, Object> r = depo.katilmaOku(gid, uid);
        if (r == null) return hata("Bekleyen istek yok");
        depo.katilmaSil(gid, uid);
        String nick = String.valueOf(r.get("nick") == null ? uid : r.get("nick"));
        if (!kabul) {
            if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_katil_red", "gid", gid,
                    "sebep", "Grup yöneticisi isteğini reddetti"));
            yenile();
            return basarili("İstek reddedildi: " + nick);
        }
        if (grupBanli(gid, uid)) {
            if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_katil_red", "gid", gid,
                    "sebep", "Bu gruba katılman yasaklandı"));
            return hata("Bu kişi grupta yasaklı");
        }
        String pubB = String.valueOf(r.get("pub") == null ? "" : r.get("pub"));
        String onion = String.valueOf(r.get("onion") == null ? "" : r.get("onion"));
        int port = (int) Json.alSayi(r, "port", 0);
        String kul = String.valueOf(r.get("kullanici") == null ? "" : r.get("kullanici"));
        byte[] pb = Kripto.b64c(pubB);
        if (pb != null && Kripto.uid(pb).equals(uid)) {
            depo.kisiKaydet(uid, kul, nick, pubB, onion, port, 1, "grup");
            if (ag != null && !onion.isEmpty()) ag.kayitliEs(uid, nick, kul, pb, onion, port);
        }
        List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
        if (!u.contains(uid)) u.add(uid);
        depo.sohbetUyeler(gid, birlestir(u));
        // Onay: tüm üyelerin adresleri + kanallar (izinleriyle) + kurucu
        List<Object> tum = new ArrayList<>();
        tum.add(kimlik.uid);
        tum.addAll(u);
        List<Object> us = new ArrayList<>();
        for (Object ox : tum) {
            String x = String.valueOf(ox);
            if (x.equals(kimlik.uid)) {
                Map<String, Object> ben = new LinkedHashMap<>();
                ben.put("u", kimlik.uid);
                ben.put("n", kimlik.nick);
                ben.put("p", kimlik.pubB64());
                String bon = benimOnion();
                if (!bon.isEmpty()) {
                    ben.put("o", bon);
                    ben.put("r", benimPort());
                }
                us.add(ben);
                continue;
            }
            Map<String, Object> k = depo.kisiOku(x);
            if (k == null) continue;
            Map<String, Object> bx = new LinkedHashMap<>();
            bx.put("u", x);
            bx.put("n", String.valueOf(k.get("nick")));
            bx.put("p", String.valueOf(k.get("pub")));
            String adres = String.valueOf(k.get("adres"));
            if (adres != null && !adres.isEmpty() && !"null".equals(adres)) {
                bx.put("o", adres);
                bx.put("r", (int) Json.alSayi(k, "port", 0));
            }
            us.add(bx);
        }
        String kurucu = grupKurucu(gid);
        if (kurucu.isEmpty()) kurucu = kimlik.uid;
        if (ag != null) {
            ag.gonder(uid, Json.nesne("t", "grup_katil_onay", "gid", gid,
                    "ad", String.valueOf(s.get("ad")), "f", kurucu, "fs", kurucuImzasi(gid),
                    "u", us, "kanallar", kanalListesiIzinli(gid),
                    "nsfw", grupNsfw(gid),
                    "resim", depo.ayar("grup_resim_" + gid, "")));
            grupUyeleriYayinla(gid);
            grupGecmisGonder(gid, uid);
        }
        olay("toast", nick + " gruba katıldı");
        yenile();
        return basarili("Onaylandı: " + nick);
    }

    private static Map<String, Object> hataSm(String s, String id) {
        Map<String, Object> m = hata(s);
        m.put("id", id);
        return m;
    }

    public Map<String, Object> grupUyeler(String sohbet) {        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null) return hata("Sohbet yok");
        List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
        List<String> davetli = depo.grupDavetliler(sohbet);
        List<Object> liste = new ArrayList<>();
        Map<String, Object> ben = new LinkedHashMap<>();
        ben.put("uid", kimlik.uid);
        ben.put("nick", kimlik.nick);
        ben.put("ben", true);
        ben.put("cevrimici", true);
        ben.put("durum", "sen");
        liste.add(ben);
        for (String uid : u) {
            Map<String, Object> k = depo.kisiOku(uid);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", uid);
            m.put("nick", k == null ? uid : String.valueOf(k.get("nick")));
            m.put("ben", false);
            m.put("cevrimici", ag != null && ag.cevrimici(uid));
            m.put("durum", "üye");
            long sk = susturKalan(sohbet, uid);
            if (sk > 0) m.put("susturma", (sk + 999) / 1000);
            liste.add(m);
        }
        for (String uid : davetli) {
            if (u.contains(uid)) continue;
            Map<String, Object> k = depo.kisiOku(uid);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", uid);
            m.put("nick", k == null ? uid : String.valueOf(k.get("nick")));
            m.put("ben", false);
            m.put("cevrimici", false);
            m.put("durum", "davet gönderildi");
            liste.add(m);
        }
        // Eski sürümlerde kurulmuş gruplarda kurucu kayıtlı değil: üye panelini ilk açan
        // (pratikte grubu kuran) kurucu olarak yazılır; sonraki açılışlarda değişmez.
        String kurucu = grupKurucu(sohbet);
        if (kurucu.isEmpty()) {
            grupKurucuYaz(sohbet, kimlik.uid);
            kurucu = kimlik.uid;
        }
        Map<String, Object> m = basarili("");
        m.put("liste", liste);
        m.put("sayi", u.size() + 1);
        m.put("uyeler", u);
        m.put("kurucu", kurucu);
        m.put("benKurucu", kurucu.equals(kimlik.uid));
        long benS = susturKalan(sohbet, kimlik.uid);
        m.put("benSusturuldu", benS > 0 ? (benS + 999) / 1000 : 0);
        return m;
    }

    /**
     * Yeni katılan üyeye grubun önceki (metin) mesajlarını gönderir: görünür kanalların son
     * 100 metin mesajı. Alıcı bunları kendi veritabanına ekler (grup_gecmis).
     */
    private void grupGecmisGonder(String gid, String hedefUid) {
        if (ag == null || hedefUid == null || hedefUid.isEmpty()) return;
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || hedefUid.equals(kimlik.uid)) return;
        List<Map<String, Object>> tum = new ArrayList<>();
        for (Map<String, Object> k : depo.kanallar(gid)) {
            String kid = String.valueOf(k.get("id"));
            if (!kanalGorunur(gid, kid, hedefUid)) continue;
            for (Map<String, Object> mm : depo.mesajlar(gid, mesajKanal(gid, kid), 100, 0)) {
                if (!"metin".equals(String.valueOf(mm.get("tur")))) continue;
                String govde = mm.get("govde") == null ? "" : String.valueOf(mm.get("govde"));
                if (govde.isEmpty()) continue;
                tum.add(mm);
            }
        }
        if (tum.isEmpty()) return;
        java.util.Collections.sort(tum, new java.util.Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return Long.compare(Json.alSayi(a, "ts", 0), Json.alSayi(b, "ts", 0));
            }
        });
        int bas = Math.max(0, tum.size() - 100);
        List<Object> liste = new ArrayList<>();
        for (int i = bas; i < tum.size(); i++) {
            Map<String, Object> mm = tum.get(i);
            liste.add(Json.nesne("id", mm.get("id"), "kanal", mm.get("kanal"),
                    "govde", mm.get("govde"), "ts", mm.get("ts"), "gonderen", mm.get("gonderen")));
        }
        ag.gonder(hedefUid, Json.nesne("t", "grup_gecmis", "gid", gid, "liste", liste));
    }

    /** QR/kod ile yeni katılan üyeye diğer üyelerin adreslerini gönderir. */
    private void grupUyeBilgiGonder(String gid, String hedefUid) {
        if (ag == null) return;
        Map<String, Object> s = sohbetOku(gid);
        if (s == null) return;
        List<Object> us = new ArrayList<>();
        List<String> tum = new ArrayList<>();
        tum.add(kimlik.uid);
        tum.addAll(uyeListesi(String.valueOf(s.get("uyeler"))));
        for (String uid : tum) {
            if (uid.equals(hedefUid)) continue;
            Map<String, Object> k = depo.kisiOku(uid);
            if (k == null) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("u", uid);
            x.put("n", String.valueOf(k.get("nick")));
            x.put("p", String.valueOf(k.get("pub")));
            String adres = String.valueOf(k.get("adres"));
            if (adres != null && !adres.isEmpty() && !"null".equals(adres)) {
                x.put("o", adres);
                x.put("r", (int) Json.alSayi(k, "port", 0));
            }
            us.add(x);
        }
        String kurucu = grupKurucu(gid);
        if (kurucu.isEmpty()) kurucu = kimlik.uid;
        ag.gonder(hedefUid, Json.nesne("t", "grup_uye_bilgi", "gid", gid,
                "u", us, "f", kurucu, "fs", kurucuImzasi(gid),
                "ad", String.valueOf(s.get("ad"))));
    }

    private void grupUyeleriYayinla(String gid) {
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || ag == null) return;
        List<String> tum = new ArrayList<>();
        tum.add(kimlik.uid);
        tum.addAll(uyeListesi(String.valueOf(s.get("uyeler"))));
        for (String uid : tum) {
            if (uid.equals(kimlik.uid)) continue;
            ag.gonder(uid, Json.nesne("t", "grup_uyeler", "gid", gid, "uyeler", tum));
        }
    }

    /** Bir kanalın kendisi + dalları (dal = ust alanı bu kanal olan kayıtlar). */
    private List<String> kanalDallari(String gid, String kid) {
        List<String> l = new ArrayList<>();
        l.add(kid);
        for (Map<String, Object> k : depo.kanallar(gid)) {
            if (kid.equals(String.valueOf(k.get("ust")))) l.add(String.valueOf(k.get("id")));
        }
        return l;
    }

    /**
     * Kanal(lar)ın bu cihazdaki tüm verilerini siler: mesajlar, medya dosyaları, izin kaydı ve
     * kanal kayıtları. Herkesten silinme: çağıran sinyalle dağıtır (grup_kanal_sil / grup_sil).
     */
    private int kanalVerileriniSil(String gid, String kid) {
        List<String> idler = kanalDallari(gid, kid);
        List<String> degerler = new ArrayList<>();
        for (String id : idler) degerler.add(mesajKanal(gid, id));
        for (String kimlik : depo.kanalMedyaKimlikleri(gid, degerler)) {
            File f = medyaDosya(kimlik);
            if (f.exists()) f.delete();
        }
        int sayi = depo.kanalMesajSil(gid, degerler);
        for (String id : idler) {
            try { depo.yonetimYaz(kanalIzinYolu(gid, id), ""); } catch (Throwable ignored) {}
        }
        depo.kanalSil(kid);
        return sayi;
    }

    /** Kanal / dal silme (köprüden): yalnız grup yöneticisi; içerik her cihazdan silinir. */
    public Map<String, Object> kanalSil(String kid) {
        if (!acik) return hata("Oturum kapalı");
        if (kid == null || kid.isEmpty()) return hata("Kanal belirtilmedi");
        String gid = "";
        for (Map<String, Object> s : depo.sohbetler()) {
            if (!"grup".equals(String.valueOf(s.get("tip")))) continue;
            for (Map<String, Object> k : depo.kanallar(String.valueOf(s.get("id")))) {
                if (kid.equals(String.valueOf(k.get("id")))) { gid = String.valueOf(s.get("id")); break; }
            }
            if (!gid.isEmpty()) break;
        }
        if (gid.isEmpty()) return hata("Kanal bulunamadı");
        if (!kanalEkleyebilir(gid)) return hata("Yalnız grup yöneticisi kanal silebilir");
        if ("genel".equals(kanalKisaAd(gid, kid))) return hata("Genel kanal silinemez");
        boolean dal = !kanalUstBul(gid, kid).isEmpty();
        kanalVerileriniSil(gid, kid);
        Map<String, Object> s = sohbetOku(gid);
        if (s != null && ag != null) {
            for (String uid : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (uid.equals(kimlik.uid)) continue;
                ag.gonder(uid, Json.nesne("t", "grup_kanal_sil", "gid", gid, "kid", kid,
                        "fs", kurucuImzasi(gid)));
            }
        }
        yenile();
        return basarili(dal ? "Dal ve içeriği silindi" : "Kanal ve içeriği silindi");
    }

    /** Grubu herkes için siler (yalnız grup yöneticisi): üyeler otomatik atılır, veriler gider. */
    public Map<String, Object> grupSil(String gid) {
        if (!acik) return hata("Oturum kapalı");
        if (gid == null || gid.isEmpty()) return hata("Grup belirtilmedi");
        Map<String, Object> s = sohbetOku(gid);
        if (s == null) return hata("Grup bulunamadı");
        if (!"grup".equals(String.valueOf(s.get("tip")))) return hata("Bu bir grup değil");
        if (!grupSahibiMi(gid)) return hata("Yalnız grup yöneticisi grubu silebilir");
        String ad = String.valueOf(s.get("ad"));
        if (ag != null) {
            for (String uid : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (uid.equals(kimlik.uid)) continue;
                ag.gonder(uid, Json.nesne("t", "grup_sil", "gid", gid, "fs", kurucuImzasi(gid)));
            }
        }
        grupVerileriniSil(gid);
        yenile();
        return basarili("Grup ve tüm verileri silindi: " + ad);
    }

    /** Grup kaydı + mesajlar + medya + yönetim kayıtları (kurucu/ban/sustur/kanal izni) silinir. */
    private void grupVerileriniSil(String gid) {
        for (String kimlik : depo.medyaKimlikleri(gid)) {
            File f = medyaDosya(kimlik);
            if (f.exists()) f.delete();
        }
        for (Map<String, Object> k : depo.kanallar(gid)) {
            String kid0 = String.valueOf(k.get("id"));
            try { depo.yonetimYaz(kanalIzinYolu(gid, kid0), ""); } catch (Throwable ignored) {}
            try { depo.yonetimYaz(kanalNsfwYolu(gid, kid0), ""); } catch (Throwable ignored) {}
        }
        depo.sohbetTamSil(gid);
        try {
            depo.yonetimYaz("grup_kurucu_" + gid, "");
            depo.yonetimYaz("grup_ban_" + gid, "");
            depo.yonetimYaz("sustur_" + gid, "");
            depo.yonetimYaz("grup_nsfw_" + gid, "");
        } catch (Throwable ignored) {}
        depo.ayarYaz("grup_resim_" + gid, "");
    }

    // ---------------- grup fotoğrafı (yalnız yönetici) ----------------

    /** Seçilen görseli 200×200 JPEG'e küçültüp data URL olarak döndürür (başarısızsa null). */
    private String resimKucult(String uriStr) {
        try {
            Uri uri = Uri.parse(uriStr);
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream i1 = ctx.getContentResolver().openInputStream(uri);
            if (i1 == null) return null;
            android.graphics.BitmapFactory.decodeStream(i1, null, o);
            i1.close();
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int k = 1;
            int en = Math.max(o.outWidth, o.outHeight);
            while (en / k > 480) k *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = k;
            InputStream i2 = ctx.getContentResolver().openInputStream(uri);
            if (i2 == null) return null;
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(i2, null, o2);
            i2.close();
            if (bm == null) return null;
            int w = bm.getWidth(), h = bm.getHeight(), yan = Math.min(w, h);
            android.graphics.Bitmap kare = android.graphics.Bitmap.createBitmap(bm,
                    (w - yan) / 2, (h - yan) / 2, yan, yan);
            android.graphics.Bitmap olcek = android.graphics.Bitmap.createScaledBitmap(kare, 200, 200, true);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            olcek.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, bos);
            byte[] jpeg = bos.toByteArray();
            if (jpeg.length > 40000) {
                bos.reset();
                olcek.compress(android.graphics.Bitmap.CompressFormat.JPEG, 45, bos);
                jpeg = bos.toByteArray();
            }
            return "data:image/jpeg;base64," + Kripto.b64(jpeg);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Grup fotoğrafını kaydeder ve üyelere (imzalı) yayınlar. Yalnız grup yöneticisi. */
    public Map<String, Object> grupResimAyarla(String gid, String uriStr) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(gid)) return hata("Yalnız grup yöneticisi grup fotoğrafı ekleyebilir");
        String dataUrl = resimKucult(uriStr);
        if (dataUrl == null) return hata("Fotoğraf okunamadı");
        return grupResimYaz(gid, dataUrl);
    }

    /** Grup fotoğrafını kaldırır (yalnız grup yöneticisi). */
    public Map<String, Object> grupResimKaldir(String gid) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s = sohbetOku(gid);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return hata("Grup bulunamadı");
        if (!grupSahibiMi(gid)) return hata("Yalnız grup yöneticisi grup fotoğrafını değiştirebilir");
        return grupResimYaz(gid, "");
    }

    private Map<String, Object> grupResimYaz(String gid, String dataUrl) {
        depo.ayarYaz("grup_resim_" + gid, dataUrl == null ? "" : dataUrl);
        Map<String, Object> s = sohbetOku(gid);
        if (s != null && ag != null) {
            for (String uid : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (uid.equals(kimlik.uid)) continue;
                ag.gonder(uid, Json.nesne("t", "grup_resim", "gid", gid,
                        "img", dataUrl == null ? "" : dataUrl, "fs", kurucuImzasi(gid)));
            }
        }
        yenile();
        return basarili(dataUrl == null || dataUrl.isEmpty() ? "Grup fotoğrafı kaldırıldı" : "Grup fotoğrafı kaydedildi");
    }

    /** Yerel kullanıcı bu grupta kanal açabilir mi? (yalnız grup yöneticisi = kurucu) */
    public boolean kanalEkleyebilir(String gid) {
        if (kimlik == null) return false;
        String k = grupKurucu(gid);
        if (k.isEmpty()) return true; // eski gruplarda kurucu kayıtlı değil
        return k.equals(kimlik.uid);
    }

    public Map<String, Object> kanalEkle(String sohbet, String ad) {
        if (!acik) return hata("Oturum kapalı");
        if (ad == null || ad.trim().isEmpty()) return hata("Kanal adı boş olamaz");
        Map<String, Object> s0 = sohbetOku(sohbet);
        if (s0 == null) return hata("Sohbet bulunamadı");
        if (!"grup".equals(String.valueOf(s0.get("tip")))) return hata("Kanal yalnız gruplarda açılır");
        // Yetki: yalnız grubu kuran (yönetici). Eski gruplarda kurucu kayıtlı değilse ilk
        // kanal açan kurucu olarak yazılır (üye panelindeki davranışın aynısı).
        String kurucu = grupKurucu(sohbet);
        if (kurucu.isEmpty()) {
            grupKurucuYaz(sohbet, kimlik.uid);
            kurucu = kimlik.uid;
        }
        if (!kurucu.equals(kimlik.uid)) return hata("Yalnız grup yöneticisi kanal ekleyebilir");
        String temiz = ad.trim().toLowerCase().replaceAll("[^a-z0-9]+", "-");
        if (temiz.isEmpty()) return hata("Kanal adı geçersiz");
        String id = sohbet + "_" + temiz;
        depo.kanalEkle(id, sohbet, ad.trim());
        Map<String, Object> iz = kanalIzinOku(sohbet, id);
        for (String uid : uyeListesi(String.valueOf(sohbetOku(sohbet) == null ? "" : sohbetOku(sohbet).get("uyeler")))) {
            if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_kanal", "gid", sohbet,
                    "kid", id, "ad", ad.trim(),
                    "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc"),
                    "nsfw", kanalNsfw(sohbet, id),
                    "fs", kurucuImzasi(sohbet)));
        }
        yenile();
        Map<String, Object> m = basarili("Kanal oluşturuldu: " + ad.trim());
        m.put("id", id);
        return m;
    }

    /** Kanal içinde dal (alt başlık) açar — yalnız grup yöneticisi (kurucu). */
    public Map<String, Object> dalEkle(String sohbet, String kanal, String ad) {
        if (!acik) return hata("Oturum kapalı");
        if (ad == null || ad.trim().isEmpty()) return hata("Dal adı boş olamaz");
        Map<String, Object> s0 = sohbetOku(sohbet);
        if (s0 == null) return hata("Sohbet bulunamadı");
        if (!"grup".equals(String.valueOf(s0.get("tip")))) return hata("Dal yalnız gruplarda açılır");
        String kurucu = grupKurucu(sohbet);
        if (kurucu.isEmpty()) {
            grupKurucuYaz(sohbet, kimlik.uid);
            kurucu = kimlik.uid;
        }
        if (!kurucu.equals(kimlik.uid)) return hata("Yalnız grup yöneticisi dal ekleyebilir");
        String ust = kanalIdCoz(sohbet, kanal);
        if (ust.isEmpty()) return hata("Kanal bulunamadı");
        String temiz = ad.trim().toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-", "").replaceAll("-", "-");
        if (temiz.isEmpty()) return hata("Dal adı geçersiz");
        String id = ust + "_" + temiz;
        for (Map<String, Object> k : depo.kanallar(sohbet)) {
            String mevcut = String.valueOf(k.get("id"));
            if (id.equals(mevcut)) return hata("Bu adda bir dal zaten var");
        }
        depo.kanalEkle(id, sohbet, ad.trim(), ust);
        Map<String, Object> iz = kanalIzinOku(sohbet, id);
        for (String uid : uyeListesi(String.valueOf(s0.get("uyeler")))) {
            if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_dal", "gid", sohbet,
                    "kid", id, "ust", ust, "ad", ad.trim(),
                    "g", iz.get("g"), "gc", iz.get("gc"), "y", iz.get("y"), "yc", iz.get("yc"),
                    "fs", kurucuImzasi(sohbet)));
        }
        yenile();
        Map<String, Object> m = basarili("Dal oluşturuldu: " + ad.trim());
        m.put("id", id);
        return m;
    }

    // ---------------- sohbet / kişi silme ----------------
    public Map<String, Object> sohbetSil(String sohbet) {
        depo.sohbetTemizle(sohbet);
        yenile();
        return basarili("Sohbet temizlendi");
    }

    public Map<String, Object> sohbetTamSil(String sohbet) {
        Map<String, Object> s = sohbetOku(sohbet);
        boolean grup = s != null && "grup".equals(String.valueOf(s.get("tip")));
        int medya = 0;
        for (String kimlik : depo.medyaKimlikleri(sohbet)) {
            File f = medyaDosya(kimlik);
            if (f.exists() && f.delete()) medya++;
        }
        if (grup) {
            depo.sohbetTamSil(sohbet);
        } else {
            depo.kisiSil(sohbet);
            if (ag != null) ag.esSil(sohbet);
        }
        yenile();
        String mesaj = grup ? "Grup ve mesajları silindi" : "Kişi ve tüm mesajları silindi";
        if (medya > 0) mesaj += " (" + medya + " medya)";
        return basarili(mesaj);
    }

    public Map<String, Object> kisiSil(String uid) {
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        Map<String, Object> k = depo.kisiOku(uid);
        String ad = k == null ? uid : String.valueOf(k.get("nick"));
        depo.kisiSil(uid);
        if (ag != null) ag.esSil(uid);
        yenile();
        return basarili(ad + " silindi");
    }

    public Map<String, Object> medyaTemizle() {
        long n = 0;
        File[] fs = medyaDir().listFiles();
        if (fs != null) for (File f : fs) {
            n += f.length();
            f.delete();
        }
        yenile();
        return basarili(n / 1024 + " KB medya silindi");
    }

    // ---------------- Ag.Dinleyici ----------------
    @Override
    public void mesajGeldi(String uid, String nick, byte[] pub, Map<String, Object> m) {
        String t = Json.al(m, "t", "");
        switch (t) {
            case "arama":
            case "arama_kabul":
            case "arama_red":
            case "arama_bitir":
            case "kamera":
                if (Arama.var()) Arama.al(ctx, this).sinyal(uid, nick, m);
                else olay("arama", m);
                break;
            case "istek":
            case "istek_kabul":
            case "istek_red":
            case "grup_davet":
            case "grup_davet_kabul":
            case "grup_davet_red":
            case "grup_davet_iptal":
            case "grup_nsfw":
            case "grup_katil":
            case "grup_uye_bilgi":
            case "grup_at":
            case "grup_uyeler":
            case "grup_kanal":
            case "grup_kanal_izin":
            case "grup_kanal_sil":
            case "grup_sil":
            case "grup_resim":
            case "grup_gecmis":
            case "grup_sustur":
            case "grup_katil_istek":
            case "grup_katil_onay":
            case "grup_katil_red":
                isler.execute(() -> gelenYonetim(uid, nick, pub, m));
                break;
            case "oda_davet":
            case "oda_katil":
            case "oda_uye":
            case "oda_ayril":
            case "oda_kapali":
                SesOda.al(ctx, this).sinyal(uid, nick, m);
                break;
            default:
                isler.execute(() -> gelenMesaj(uid, nick, m));
        }
    }

    private void gelenYonetim(String uid, String nick, byte[] pub, Map<String, Object> m) {
        String t = Json.al(m, "t", "");
        switch (t) {
            case "istek": {
                Map<String, Object> k = depo.kisiOku(uid);
                if (k != null && (int) Json.alSayi(k, "onay", 0) == 1) {
                    if (ag != null) ag.gonder(uid, Json.nesne("t", "istek_kabul", "uid", kimlik.uid));
                    return;
                }
                String pubB64 = Json.al(m, "pub", "");
                if (pubB64.isEmpty() && pub != null) pubB64 = Kripto.b64(pub);
                String isim = Json.al(m, "nick", nick == null ? uid : nick);
                String kul = Json.al(m, "kullanici", isim.toLowerCase());
                depo.kisiKaydet(uid, kul, isim, pubB64, null, 0, 0, "gelen");
                depo.istekEkle(uid, "kisi", uid, isim, kul, pubB64, "");
                olay("istek", isim);
                if (!uygulamadaMi()) Bildirim.goster(ctx, "Mesaj isteği", isim + " seninle mesajlaşmak istiyor");
                yenile();
                break;
            }
            case "istek_kabul": {
                depo.kisiOnay(uid, 1, "giden");
                olay("toast", "İsteğin kabul edildi");
                yenile();
                break;
            }
            case "istek_red": {
                Map<String, Object> k = depo.kisiOku(uid);
                if (k != null && (int) Json.alSayi(k, "onay", 0) == 0) {
                    depo.kisiSil(uid);
                    olay("toast", "Mesaj isteğin reddedildi");
                    yenile();
                }
                break;
            }
            case "grup_davet": {
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                String ad = Json.al(m, "ad", "Grup");
                Map<String, Object> s = sohbetOku(gid);
                if (s != null) return; // zaten üye
                String pubB64 = Json.al(m, "pub", "");
                if (pubB64.isEmpty() && pub != null) pubB64 = Kripto.b64(pub);
                Map<String, Object> k = depo.kisiOku(uid);
                if (k == null) {
                    depo.kisiKaydet(uid, Json.al(m, "kullanici", nick), nick, pubB64, null, 0, 0, "gelen");
                }
                Map<String, Object> veri = new LinkedHashMap<>();
                veri.put("ad", ad);
                veri.put("uyeler", Json.alDizi(m, "uyeler"));
                veri.put("kanallar", Json.alDizi(m, "kanallar"));
                depo.istekEkle(gid, "grup", uid, nick == null ? uid : nick, Json.al(m, "kullanici", ""),
                        pubB64, Json.yaz(veri));
                olay("istek", nick + " seni " + ad + " grubuna davet etti");
                if (!uygulamadaMi()) Bildirim.goster(ctx, "Grup daveti", (nick == null ? "" : nick) + ": " + ad);
                yenile();
                break;
            }
            case "grup_davet_kabul": {
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                depo.grupDavetSil(gid, uid);
                Map<String, Object> s = sohbetOku(gid);
                if (s != null) {
                    List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
                    if (!u.contains(uid)) {
                        u.add(uid);
                        depo.sohbetUyeler(gid, birlestir(u));
                        grupUyeleriYayinla(gid);
                    }
                }
                olay("toast", (nick == null ? "Üye" : nick) + " gruba katıldı");
                yenile();
                break;
            }
            case "grup_davet_red": {
                String gid = Json.al(m, "gid", "");
                depo.grupDavetSil(gid, uid);
                olay("toast", (nick == null ? "Kişi" : nick) + " grup davetini reddetti");
                yenile();
                break;
            }
            case "grup_nsfw": {
                // Grup NSFW işareti: yalnız imzalı kurucudan gelen değişiklik geçerli.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                grupNsfwYaz(gid, Json.alBool(m, "on", false));
                yenile();
                break;
            }
            case "grup_davet_iptal": {
                // Yönetici gönderdiği grup davetini geri aldı: isteği ve kaydı sil.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                depo.grupDavetSil(gid, kimlik.uid);
                depo.istekSil(gid);
                String ad = Json.al(m, "ad", "");
                olay("toast", (ad.isEmpty() ? "Grup" : ad) + " daveti geri alındı");
                yenile();
                break;
            }
            case "grup_katil": {
                // QR/kodla gruba katılan yeni üye: üye listesine ekle, herkese yayınla.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                Map<String, Object> s = sohbetOku(gid);
                if (s == null) return; // bu grubun üyesi değiliz
                if (grupBanli(gid, uid)) {
                    // Yasaklı kişi kodu İle geri gelmiş: gruba sokma, haber ver.
                    if (ag != null) ag.gonder(uid, Json.nesne("t", "grup_at", "gid", gid,
                            "ban", true, "sebep", "Bu gruba katılman yasaklandı"));
                    return;
                }
                String pubB64 = Json.al(m, "pub", "");
                if (pubB64.isEmpty() && pub != null) pubB64 = Kripto.b64(pub);
                String onion = Json.al(m, "onion", "");
                int port = (int) Json.alSayi(m, "port", 0);
                String adm = nick == null || nick.isEmpty() ? uid : nick;
                String kul = Json.al(m, "kullanici", "");
                if (!pubB64.isEmpty()) {
                    byte[] pubB2 = Kripto.b64c(pubB64);
                    if (pubB2 != null && Kripto.uid(pubB2).equals(uid)) {
                        depo.kisiKaydet(uid, kul, adm, pubB64, onion, port, 1, "grup");
                        if (ag != null && !onion.isEmpty()) ag.kayitliEs(uid, adm, kul, pubB2, onion, port);
                    }
                }
                List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
                boolean yeni = !u.contains(uid) && !uid.equals(kimlik.uid);
                if (yeni) u.add(uid);
                depo.sohbetUyeler(gid, birlestir(u));
                // Kanallar/izinler yalnız grubu kuranın mesajıyla uygulanır (yeni üyenin kopyası
                // değil) — kanal açma/silme yetkisi gibi (bkz. grup_kanal kuralı).
                boolean kurucuGonderen = uid.equals(grupKurucu(gid));
                for (Object o : Json.alDizi(m, "kanallar")) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> k = castMap(o);
                    String kid = Json.al(k, "id", "");
                    String kad = Json.al(k, "ad", "");
                    if (!kid.isEmpty() && kurucuGonderen) {
                        depo.kanalEkle(kid, gid, kad.isEmpty() ? kid : kad, Json.al(k, "ust", ""));
                        if (k.containsKey("g") || k.containsKey("y")) kanalIzinKaydet(gid, kid, k);
                    }
                }
                grupUyeleriYayinla(gid);
                grupUyeBilgiGonder(gid, uid);
                // Yeni katılan üyeye önceki mesajları gönder (yönetici ya da kurucu yoksa)
                if (yeni) {
                    String kurucu0 = grupKurucu(gid);
                    if (kurucu0.isEmpty() || kurucu0.equals(kimlik.uid)) grupGecmisGonder(gid, uid);
                }
                if (yeni) olay("toast", adm + " gruba katıldı");
                yenile();
                break;
            }
            case "grup_uye_bilgi": {
                // QR kodla katıldıktan sonra diğer üyelerin adresleri gelir.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                Map<String, Object> s = sohbetOku(gid);
                if (s == null) return;
                List<String> u = uyeListesi(String.valueOf(s.get("uyeler")));
                for (Object o : Json.alDizi(m, "u")) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> x = castMap(o);
                    String xuid = Json.al(x, "u", "");
                    String xnick = Json.al(x, "n", xuid);
                    String pubB = Json.al(x, "p", "");
                    if (xuid.isEmpty() || pubB.isEmpty() || xuid.equals(kimlik.uid)) continue;
                    byte[] pubB2 = Kripto.b64c(pubB);
                    if (pubB2 == null || !Kripto.uid(pubB2).equals(xuid)) continue;
                    String onion = Json.al(x, "o", "");
                    int port = (int) Json.alSayi(x, "r", 0);
                    String kul = Hesap.hesapNo(pubB2);
                    depo.kisiKaydet(xuid, kul, xnick, pubB, onion, port, 1, "grup");
                    if (ag != null && !onion.isEmpty()) ag.kayitliEs(xuid, xnick, kul, pubB2, onion, port);
                    if (!u.contains(xuid)) u.add(xuid);
                }
                String f = Json.al(m, "f", "");
                if (!f.isEmpty()) {
                    // İmza doğrulanmadan kurucu yazılmaz (imzası ya da başkasınınki ise yok sayılır)
                    grupKurucuYazImzali(gid, f, Json.al(m, "fs", ""), pubBul(m, f));
                }
                depo.sohbetUyeler(gid, birlestir(u));
                yenile();
                break;
            }
            case "grup_at": {
                // Kurucu bizi gruptan attı / yasakladı. Yalnız imzalı kurucu bildirimi geçerlidir.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                boolean ban = Json.alBool(m, "ban", false);
                depo.sohbetTamSil(gid);
                olay("toast", ban ? "Bir gruptan yasaklandın" : "Bir gruptan çıkarıldın");
                yenile();
                break;
            }
            case "grup_uyeler": {
                String gid = Json.al(m, "gid", "");
                Map<String, Object> s = sohbetOku(gid);
                if (s == null) return;
                List<String> u = new ArrayList<>();
                for (Object o : Json.alDizi(m, "uyeler")) {
                    String x = String.valueOf(o);
                    if (!x.equals(kimlik.uid) && !u.contains(x)) u.add(x);
                }
                depo.sohbetUyeler(gid, birlestir(u));
                yenile();
                break;
            }
            case "grup_kanal": {
                String gid = Json.al(m, "gid", "");
                String kid = Json.al(m, "kid", "");
                String ad = Json.al(m, "ad", "");
                if (gid.isEmpty() || kid.isEmpty()) return;
                if (sohbetOku(gid) == null) return;
                // Yalnız grubu kuranın açtığı kanal geçerlidir (grup_kanal_izin ile aynı kural).
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                depo.kanalEkle(kid, gid, ad.isEmpty() ? kid : ad);
                if (m.containsKey("g") || m.containsKey("y")) kanalIzinKaydet(gid, kid, m);
                yenile();
                break;
            }
            case "grup_dal": {
                // Kanal içi dal (alt başlık): yalnız grubu kuran açabilir; izni üst kanaldan devralır.
                String gid = Json.al(m, "gid", "");
                String kid = Json.al(m, "kid", "");
                String ust = Json.al(m, "ust", "");
                String ad = Json.al(m, "ad", "");
                if (gid.isEmpty() || kid.isEmpty() || ust.isEmpty()) return;
                if (sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                depo.kanalEkle(kid, gid, ad.isEmpty() ? kid : ad, ust);
                yenile();
                break;
            }
            case "grup_kanal_sil": {
                // Kanal / dal silindi: içerik bu cihazdan da silinir (yalnız imzalı kurucu bildirimi).
                String gid = Json.al(m, "gid", "");
                String kid = Json.al(m, "kid", "");
                if (gid.isEmpty() || kid.isEmpty()) return;
                if (sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                kanalVerileriniSil(gid, kid);
                olay("toast", "Bir kanal yönetici tarafından silindi");
                yenile();
                break;
            }
            case "grup_sil": {
                // Yönetici grubu sildi: bu cihaz da gruptan atılır, grup ve verileri silinir.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                grupVerileriniSil(gid);
                olay("toast", "Grup yöneticisi grubu sildi");
                yenile();
                break;
            }
            case "grup_resim": {
                // Grup fotoğrafı: yalnız imzalı kurucudan gelen değişiklik geçerli.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                String img = Json.al(m, "img", "");
                if (img.length() > 400000) return;
                if (!img.isEmpty() && !img.startsWith("data:image/")) return;
                depo.ayarYaz("grup_resim_" + gid, img);
                yenile();
                break;
            }
            case "grup_gecmis": {
                // Yeni katılan üyeye gelen geçmiş mesajlar: var olanlar atlanır, yalnız bu cihazda yoksa eklenir.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                Map<String, Object> sock = sohbetOku(gid);
                if (sock == null) return;
                List<String> uy = uyeListesi(String.valueOf(sock.get("uyeler")));
                if (!uy.contains(uid)) return; // gönderen grubun üyesi olmalı
                int n = 0;
                for (Object o : Json.alDizi(m, "liste")) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> x = castMap(o);
                    String id = Json.al(x, "id", "");
                    String kanal = Json.al(x, "kanal", "");
                    String govde = Json.al(x, "govde", "");
                    if (id.isEmpty() || govde.isEmpty()) continue;
                    if (depo.mesajSahibi(id) != null) continue; // zaten var
                    if (!kanalGorunur(gid, kanal, kimlik.uid)) continue; // göremediğim kanal
                    String gonderen = Json.al(x, "gonderen", "");
                    Map<String, Object> kayit = new LinkedHashMap<>();
                    kayit.put("id", id);
                    kayit.put("sohbet", gid);
                    kayit.put("kanal", kanal);
                    kayit.put("yon", kimlik.uid.equals(gonderen) ? "giden" : "gelen");
                    kayit.put("tur", "metin");
                    kayit.put("govde", govde);
                    kayit.put("ts", Json.alSayi(x, "ts", System.currentTimeMillis()));
                    kayit.put("durum", "okundu");
                    kayit.put("gonderen", gonderen);
                    depo.mesajYaz(kayit);
                    n++;
                }
                if (n > 0) {
                    olay("toast", "Önceki " + n + " mesaj gruba eklendi");
                    yenile();
                }
                break;
            }
            case "grup_kanal_izin": {
                String gid = Json.al(m, "gid", "");
                String kid = Json.al(m, "kid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                kanalIzinKaydet(gid, kid, m);
                yenile();
                break;
            }
            case "grup_sustur": {
                // Kurucu bir üyeyi geçici susturdu (bitis = bitiş zamanı, 0 = kaldırıldı).
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String kurucu = yoneticiKurucu(gid, uid, m, pub);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
                String hedef = Json.al(m, "uid", "");
                long bitis = Json.alSayi(m, "bitis", 0);
                if (hedef.isEmpty()) return;
                Map<String, Long> sm = susturmaOku(gid);
                if (bitis <= System.currentTimeMillis()) sm.remove(hedef);
                else sm.put(hedef, bitis);
                susturmaYaz(gid, sm);
                if (hedef.equals(kimlik.uid)) {
                    if (bitis > System.currentTimeMillis()) olay("toast", "Yönetici seni 15 dakika susturdu");
                    else olay("toast", "Susturman kaldırıldı");
                }
                yenile();
                break;
            }
            case "grup_katil_istek": {
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) == null) return;
                String iuid = Json.al(m, "uid", "");
                if (iuid.isEmpty() || iuid.equals(kimlik.uid)) return;
                String pubB64 = Json.al(m, "pub", "");
                if (pubB64.isEmpty() && pub != null) pubB64 = Kripto.b64(pub);
                byte[] pb = Kripto.b64c(pubB64);
                boolean iletildi = Json.alBool(m, "ilet", false);
                if (pb == null || !Kripto.uid(pb).equals(iuid)) return;
                if (!iletildi && !iuid.equals(uid)) return;
                String inick = Json.al(m, "nick", nick == null ? iuid : nick);
                if (grupBanli(gid, iuid)) {
                    if (ag != null) ag.gonder(iuid, Json.nesne("t", "grup_katil_red", "gid", gid,
                            "sebep", "Bu gruba katılman yasaklandı"));
                    return;
                }
                String kurucu = grupKurucu(gid);
                if (kurucu.isEmpty()) {
                    grupKurucuYaz(gid, kimlik.uid);
                    kurucu = kimlik.uid;
                }
                String gad = String.valueOf(sohbetOku(gid).get("ad"));
                if (!kurucu.equals(kimlik.uid)) {
                    // İsteği grubu kuranın kapısına ilet
                    Map<String, Object> ok = depo.kisiOku(kurucu);
                    if (ok == null) return;
                    String adres = String.valueOf(ok.get("adres") == null ? "" : ok.get("adres"));
                    if (ag != null && adres != null && !adres.isEmpty() && !"null".equals(adres)) {
                        ag.gonder(kurucu, Json.nesne("t", "grup_katil_istek", "gid", gid, "ad", gad,
                                "uid", iuid, "nick", inick, "kullanici", Json.al(m, "kullanici", ""),
                                "pub", pubB64, "onion", Json.al(m, "onion", ""),
                                "port", Json.alSayi(m, "port", 0), "ilet", true));
                    }
                    return;
                }
                depo.katilmaEkle(gid, iuid, inick, Json.al(m, "kullanici", ""), pubB64,
                        Json.al(m, "onion", ""), (int) Json.alSayi(m, "port", 0), gad, "gelen");
                olay("toast", inick + " gruba katılmak istiyor");
                olay("grupKatilIstek", Json.nesne("gid", gid, "nick", inick));
                yenile();
                break;
            }
            case "grup_katil_onay": {
                // Yönetici onayladı: grubu kur, üyeleri ve kanalları (izinleriyle) yükle.
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty() || sohbetOku(gid) != null) return;
                String f = Json.al(m, "f", "");
                if (!f.isEmpty() && !f.equals(uid)) return; // onay yalnız kurucudan gelir
                String ad = Json.al(m, "ad", "Grup");
                List<String> uyeler = new ArrayList<>();
                for (Object o : Json.alDizi(m, "u")) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> x = castMap(o);
                    String xuid = Json.al(x, "u", "");
                    String xnick = Json.al(x, "n", xuid);
                    String pubB = Json.al(x, "p", "");
                    if (xuid.isEmpty() || pubB.isEmpty() || xuid.equals(kimlik.uid)) continue;
                    byte[] pb = Kripto.b64c(pubB);
                    if (pb == null || !Kripto.uid(pb).equals(xuid)) continue;
                    String onion = Json.al(x, "o", "");
                    int port = (int) Json.alSayi(x, "r", 0);
                    String kul = Hesap.hesapNo(pb);
                    depo.kisiKaydet(xuid, kul, xnick, pubB, onion, port, 1, "grup");
                    if (ag != null && !onion.isEmpty()) ag.kayitliEs(xuid, xnick, kul, pb, onion, port);
                    if (!uyeler.contains(xuid)) uyeler.add(xuid);
                }
                depo.sohbetGaranti(gid, "grup", ad, birlestir(uyeler));
                if (!f.isEmpty()) {
                    // Kurucu sertifikası: imza doğrulanmadan yazılmaz (yalnız onaylayanın imzası geçer)
                    String fs = Json.al(m, "fs", "");
                    boolean yazildi = grupKurucuYazImzali(gid, f, fs, pubBul(m, f));
                    if (!yazildi && fs.isEmpty()) {
                        // Eski sürüm imza göndermiyor: kurucu = onayı gönderen kişi (taşıma kimliği kanıtlı);
                        // ama daha önce kayıtlı bir kurucu varsa değiştirilmez.
                        String mevcut = grupKurucu(gid);
                        if (mevcut.isEmpty() || mevcut.equals(uid)) grupKurucuYaz(gid, uid);
                    }
                }
                boolean kanalVar = false;
                for (Object o : Json.alDizi(m, "kanallar")) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> k = castMap(o);
                    String kid = Json.al(k, "id", "");
                    String kad = Json.al(k, "ad", "");
                    if (kid.isEmpty()) continue;
                    depo.kanalEkle(kid, gid, kad.isEmpty() ? kid : kad, Json.al(k, "ust", ""));
                    if (k.containsKey("g") || k.containsKey("y")) kanalIzinKaydet(gid, kid, k);
                    kanalVar = true;
                }
                if (!kanalVar) depo.kanalEkle(gid + "_genel", gid, "genel");
                // Yeni üyeye grubun fotoğrafı da gelir (onaylayan yönetici gönderir).
                String grFoto = Json.al(m, "resim", "");
                if (!grFoto.isEmpty() && grFoto.startsWith("data:image/") && grFoto.length() <= 400000) {
                    depo.ayarYaz("grup_resim_" + gid, grFoto);
                }
                // Grup NSFW işareti de onayla birlikte gelir
                if (m.containsKey("nsfw")) grupNsfwYaz(gid, Json.alBool(m, "nsfw", false));
                depo.ayarYaz("katilma_bekle_" + gid, "");
                List<Object> tum = new ArrayList<>();
                tum.add(kimlik.uid);
                tum.addAll(uyeler);
                List<Object> kanallar = kanalListesiIzinli(gid);
                Tor tor = Tor.al(ctx);
                boolean onionVar = tor.hazir() && !tor.onion().isEmpty() && ag != null;
                String benimOnion = onionVar ? tor.onion() : "";
                int benimPort = onionVar ? ag.port() : 0;
                for (String xuid : uyeler) {
                    if (ag == null) break;
                    ag.gonder(xuid, Json.nesne("t", "grup_katil", "gid", gid, "ad", ad,
                            "uid", kimlik.uid, "nick", kimlik.nick, "kullanici", kimlik.kullanici,
                            "pub", kimlik.pubB64(), "onion", benimOnion, "port", benimPort,
                            "uyeler", tum, "kanallar", kanallar));
                }
                olay("toast", ad + " grubuna katıldın");
                olay("grupKatildi", Json.nesne("gid", gid));
                yenile();
                break;
            }
            case "grup_katil_red": {
                String gid = Json.al(m, "gid", "");
                if (gid.isEmpty()) return;
                depo.ayarYaz("katilma_bekle_" + gid, "");
                String sebep = Json.al(m, "sebep", "Grup yöneticisi isteğini reddetti");
                olay("toast", sebep);
                yenile();
                break;
            }
            default:
                break;
        }
    }

    @Override
    public void ikiliGeldi(String uid, Map<String, Object> baslik, byte[] veri) {
        if ("tses".equals(Json.al(baslik, "t", ""))) {
            if (Arama.var()) Arama.al(ctx, this).torSes(uid, veri);
            return;
        }
        isler.execute(() -> gelenParca(uid, baslik, veri));
    }

    @Override
    public void baglantiDurumu(String uid, boolean bagli) {
        olay("durum", durumlar());
        if (bagli && ag != null) {
            try {
                isler.execute(() -> bekleyenleriGonder(uid));
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Güvenli oturum kuruldu: el sıkışmada kanıtlanmış açık anahtarı kişi kaydındakiyle karşılaştır.
     * Farklıysa (TOFU ihlali ya da hesap değişimi) kayıtlı anahtarı güncelle, "doğrulandı" işaretini
     * sıfırla ve kullanıcıyı uyar — Signal/WhatsApp'taki "güvenlik numarası değişti" uyarısının karşılığı.
     */
    @Override
    public void kimlikKontrol(String uid, String nick, byte[] pub) {
        if (uid == null || uid.isEmpty() || pub == null || pub.length == 0) return;
        try {
            Map<String, Object> k = depo.kisiOku(uid);
            if (k == null) return;
            byte[] eski = Kripto.b64c(String.valueOf(k.get("pub")));
            if (eski.length == 0) {
                // Kayıtlı anahtar yoktu: ilk karşılaşma (TOFU), sessizce yaz.
                depo.kisiKaydet(uid, String.valueOf(k.get("kullanici")), String.valueOf(k.get("nick")),
                        Kripto.b64(pub), null, 0, -1, "");
                return;
            }
            if (java.util.Arrays.equals(eski, pub)) return;
            depo.kisiKaydet(uid, String.valueOf(k.get("kullanici")), String.valueOf(k.get("nick")),
                    Kripto.b64(pub), null, 0, -1, "");
            depo.ayarYaz("dogrulandi_" + uid, "0");
            depo.ayarYaz("anahtar_uyari_" + uid, "1");
            String isim = nick == null || nick.isEmpty() ? uid : nick;
            olay("anahtarDegisti", Json.nesne("uid", uid, "nick", isim));
            olay("toast", isim + " kişisinin güvenlik anahtarı değişti — güvenlik numarasını yeniden doğrula");
            yenile();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void gunluk(String satir) {
        olay("gunluk", satir);
    }

    private List<Object> durumlar() {
        List<Object> l = new ArrayList<>();
        if (ag != null) {
            for (Ag.Es e : ag.esler()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uid", e.uid);
                m.put("nick", e.nick);
                m.put("cevrimici", ag.cevrimici(e.uid));
                l.add(m);
            }
        }
        return l;
    }

    // ---------------- yardımcılar ----------------
    private Map<String, Object> sohbetOku(String id) {
        for (Map<String, Object> s : depo.sohbetler()) {
            if (id.equals(String.valueOf(s.get("id")))) return s;
        }
        return null;
    }

    private static List<String> uyeListesi(String uyeler) {
        List<String> l = new ArrayList<>();
        if (uyeler == null || uyeler.isEmpty()) return l;
        for (String p : uyeler.split(",")) if (!p.trim().isEmpty()) l.add(p.trim());
        return l;
    }

    private List<String> hedefler(String sohbet) {
        List<String> l = new ArrayList<>();
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null) {
            l.add(sohbet);
            return l;
        }
        if ("birey".equals(String.valueOf(s.get("tip")))) {
            l.add(sohbet);
        } else {
            l.addAll(uyeListesi(String.valueOf(s.get("uyeler"))));
        }
        return l;
    }

    // ---------------- mesaj düzenleme (5 dakika) ----------------
    public static final long DUZENLEME_SURESI_MS = 5L * 60 * 1000;
    /** Gönderen kendi mesajını herkesten silebilme penceresi (grup yöneticisi muaf). */
    public static final long SILME_SURESI_MS = 5L * 60 * 1000;

    /** Gönderdiğin bir mesajı 5 dakika içinde düzenler; eski hâller geçmişte saklanır. */
    public Map<String, Object> mesajDuzenle(String sohbet, String id, String yeni) {
        if (!acik) return hata("Oturum kapalı");
        if (id == null || id.isEmpty()) return hata("Mesaj belirtilmedi");
        if (yeni == null || yeni.trim().isEmpty()) return hata("Boş mesaj");
        yeni = yeni.trim();
        if (yeni.length() > 8000) return hata("Mesaj çok uzun (en fazla 8000 karakter)");
        String[] sh = depo.mesajSahibi(id);
        if (sh == null) return hata("Mesaj bulunamadı");
        if (!kimlik.uid.equals(sh[0])) return hata("Yalnızca kendi mesajını düzenleyebilirsin");
        if (!"metin".equals(sh[4])) return hata("Yalnızca metin mesajı düzenlenebilir");
        long ts0 = 0;
        try { ts0 = Long.parseLong(sh[3]); } catch (Exception ignored) { }
        long gecen = System.currentTimeMillis() - ts0;
        if (ts0 <= 0 || gecen > DUZENLEME_SURESI_MS) {
            return hata("Mesajın üzerinden 5 dakikadan fazla geçti; artık düzenlenemez");
        }
        long simdi = System.currentTimeMillis();
        String mesajKanal = sh[2] == null ? "" : sh[2];
        if (!depo.mesajDuzenle(id, yeni, simdi)) return hata("Düzenlenemedi");
        Map<String, Object> sg = Json.nesne("t", "msg_duzenle", "id", id,
                "kanal", mesajKanal, "govde", yeni, "ts", simdi,
                "gonderen", kimlik.uid, "nick", kimlik.nick);
        Map<String, Object> sb = sohbetOku(sohbet);
        if (sb != null && "grup".equals(String.valueOf(sb.get("tip")))) sg.put("gid", sohbet);
        if (ag != null) {
            for (String h : hedefler(sohbet)) ag.gonder(h, sg);
        }
        olay("mesajDuzenle", Json.nesne("id", id, "sohbet", sohbet));
        Map<String, Object> m = basarili("Mesaj düzenlendi");
        m.put("id", id);
        return m;
    }

    // ---------------- mesaj silme / tepki / iletme / yeniden gönderim ----------------
    public Map<String, Object> mesajSil(String sohbet, String id, boolean herkes) {
        if (!acik) return hata("Oturum kapalı");
        String[] sh = depo.mesajSahibi(id);
        if (sh == null) return hata("Mesaj bulunamadı");
        boolean benim = kimlik.uid.equals(sh[0]);
        Map<String, Object> sb0 = sohbetOku(sohbet);
        boolean grup0 = sb0 != null && "grup".equals(String.valueOf(sb0.get("tip")));
        boolean yonetici = grup0 && grupSahibiMi(sohbet);
        if (!benim) {
            // Grup yöneticisi (kurucu) başkasının mesajını her zaman herkesten silebilir.
            if (!(grup0 && herkes && yonetici)) {
                return hata("Yalnızca kendi mesajını silebilirsin");
            }
        }
        if (!herkes) {
            depo.mesajSil(id);
            olay("mesajSil", Json.nesne("id", id, "sohbet", sohbet));
            return basarili("Mesaj silindi");
        }
        // Herkesten silme: gönderen için 5 dakika (DM ve grup). Grup yöneticisi süresiz.
        if (benim && !yonetici) {
            long ts0 = 0;
            try { ts0 = Long.parseLong(sh[3]); } catch (Exception ignored) { }
            long gecen = System.currentTimeMillis() - ts0;
            if (ts0 <= 0 || gecen > SILME_SURESI_MS) {
                return hata("Mesajın üzerinden 5 dakikadan fazla geçti; artık herkesten silinemez (yalnızca benden sil)");
            }
        }
        depo.mesajHerkesSil(id, benim ? "" : "yonetici");
        Map<String, Object> sg = Json.nesne("t", "msg_sil", "id", id,
                "kanal", sh[2] == null ? "" : sh[2], "gonderen", sh[0]);
        if (!benim) sg.put("silme", "yonetici");
        Map<String, Object> sb = sohbetOku(sohbet);
        if (sb != null && "grup".equals(String.valueOf(sb.get("tip")))) {
            sg.put("gid", sohbet);
            // Yönetici başkasının mesajını silerken imzasını da ekler (karşı cihaz doğrular)
            if (!benim) sg.put("fs", kurucuImzasi(sohbet));
        }
        if (ag != null) for (String h : hedefler(sohbet)) ag.gonder(h, sg);
        olay("mesajSil", Json.nesne("id", id, "sohbet", sohbet));
        return basarili(benim ? "Mesaj herkesten silindi" : "Mesaj yönetici olarak herkesten silindi");
    }

    /** Mesaj bilgisi: kimler gördü, kimler görmedi (giden mesajların bilgi paneli). */
    public Map<String, Object> mesajBilgi(String sohbet, String id) {
        if (!acik) return hata("Oturum kapalı");
        String[] sh = depo.mesajSahibi(id);
        if (sh == null) return hata("Mesaj bulunamadı");
        List<String> okuyan = depo.okuyanlar(id);
        Map<String, Object> m = basarili("");
        m.put("id", id);
        m.put("durum", depo.mesajDurumAl(id));
        m.put("hedef", digerUyeSayisi(sohbet));
        m.put("yon", depo.mesajYon(id));
        List<Object> gordu = new ArrayList<>();
        for (String u : okuyan) {
            if (kimlik != null && u.equals(kimlik.uid)) continue;
            gordu.add(kisiOzet(u));
        }
        m.put("okuyan", gordu);
        Map<String, Object> s = sohbetOku(sohbet);
        List<Object> gormedi = new ArrayList<>();
        if (s != null && "grup".equals(String.valueOf(s.get("tip")))) {
            for (String u : uyeListesi(String.valueOf(s.get("uyeler")))) {
                if (kimlik != null && u.equals(kimlik.uid)) continue;
                if (okuyan.contains(u)) continue;
                gormedi.add(kisiOzet(u));
            }
        } else {
            String oteki = sohbet;
            if (okuyan.contains(oteki)) {
                // DM: karşı taraf okudı
            } else gormedi.add(kisiOzet(oteki));
        }
        m.put("gormeyen", gormedi);
        return m;
    }

    /** Bilgi panelsi için kişi özeti {uid, nick}. */
    private Map<String, Object> kisiOzet(String uid) {
        Map<String, Object> k = depo.kisiOku(uid);
        String nick = k == null ? null : String.valueOf(k.get("nick"));
        if (nick == null || nick.isEmpty() || "null".equals(nick)) nick = uid;
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("uid", uid);
        o.put("nick", nick);
        return o;
    }

    public Map<String, Object> tepkiVer(String sohbet, String id, String emoji) {
        if (!acik) return hata("Oturum kapalı");
        if (id == null || id.isEmpty()) return hata("Mesaj belirtilmedi");
        if (emoji == null) emoji = "";
        if (emoji.length() > 8) emoji = emoji.substring(0, 8);
        List<Object> mevcut = depo.tepkiListesi(id);
        boolean ayni = false;
        for (Object o : mevcut) {
            if (o instanceof Map) {
                Map<?, ?> mm = (Map<?, ?>) o;
                if (kimlik.uid.equals(String.valueOf(mm.get("uid")))
                        && emoji.equals(String.valueOf(mm.get("emoji")))) ayni = true;
            }
        }
        String yeni = (ayni || emoji.isEmpty()) ? "" : emoji;
        depo.tepkiKoy(id, kimlik.uid, yeni);
        Map<String, Object> sg = Json.nesne("t", "msg_tepki", "id", id, "emoji", yeni);
        Map<String, Object> sb = sohbetOku(sohbet);
        if (sb != null && "grup".equals(String.valueOf(sb.get("tip")))) sg.put("gid", sohbet);
        if (ag != null) for (String h : hedefler(sohbet)) ag.gonder(h, sg);
        olay("tepki", Json.nesne("id", id, "sohbet", sohbet, "uid", kimlik.uid, "emoji", yeni));
        return basarili("");
    }

    /** Bir mesajı başka bir sohbete/kanala iletir (medya kopyalanır). */
    public Map<String, Object> mesajIlet(String kaynakSohbet, String id, String hedefSohbet, String hedefKanal) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s = sohbetOku(hedefSohbet);
        if (s == null) return hata("Hedef sohbet bulunamadı");
        boolean hedefGrup = "grup".equals(String.valueOf(s.get("tip")));
        if (hedefGrup) {
            String neden = yazmaEngeli(hedefSohbet, hedefKanal == null ? "" : hedefKanal);
            if (neden != null) return hata(neden);
        } else {
            Map<String, Object> k = depo.kisiOku(hedefSohbet);
            if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) return hata("Hedef kişiyle yazışma onayı yok");
        }
        // Kaynağı doğrudan oku
        try (android.database.Cursor c = depo.getReadableDatabase().rawQuery(
                "SELECT tur,govde,dosya,ad,boy,mime FROM mesaj WHERE id=? LIMIT 1", new String[]{id})) {
            if (!c.moveToFirst()) return hata("Mesaj bulunamadı");
            String tur = c.getString(0);
            String govde = c.getString(1);
            String dosya = c.getString(2);
            String ad = c.getString(3);
            long boy = c.getLong(4);
            String mime = c.getString(5);
            if ("silindi".equals(tur)) return hata("Silinmiş mesaj iletilemez");
            if ("metin".equals(tur)) {
                return mesajGonder(hedefSohbet, hedefKanal, govde == null ? "" : govde, "");
            }
            // medya: dosyayı yeni kimlikle kopyala
            String yeniKimlik = UUID.randomUUID().toString().replace("-", "");
            File eski = medyaDosya(dosya == null ? "" : dosya);
            if (eski.exists()) {
                try (FileInputStream in = new FileInputStream(eski);
                     FileOutputStream out = new FileOutputStream(medyaDosya(yeniKimlik))) {
                    byte[] b = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(b)) > 0) out.write(b, 0, r);
                } catch (Exception e) {
                    return hata("Medya kopyalanamadı");
                }
            }
            String msgId = UUID.randomUUID().toString();
            long ts = System.currentTimeMillis();
            Map<String, Object> kayit = new LinkedHashMap<>();
            kayit.put("id", msgId);
            kayit.put("sohbet", hedefSohbet);
            kayit.put("kanal", hedefKanal == null ? "" : hedefKanal);
            kayit.put("yon", "giden");
            kayit.put("tur", tur);
            kayit.put("govde", govde == null ? "" : govde);
            kayit.put("dosya", yeniKimlik);
            kayit.put("ad", ad == null ? "" : ad);
            kayit.put("boy", boy);
            kayit.put("mime", mime == null ? "" : mime);
            kayit.put("ts", ts);
            kayit.put("durum", "gonderiliyor");
            kayit.put("gonderen", kimlik.uid);
            kayit.put("ek", kimlik.nick);
            depo.mesajYaz(kayit);
            olay("mesaj", kayit);
            final String fad = ad == null ? "" : ad;
            final String fmime = mime == null ? "" : mime;
            isler.execute(() -> dosyayiGonder(hedefSohbet, hedefKanal, yeniKimlik, msgId, fad, boy,
                    fmime, ts, govde == null ? "" : govde));
            yenile();
            return basarili("İletildi");
        } catch (Exception e) {
            return hata("İletilemedi: " + e.getMessage());
        }
    }

    /** Çevrimdışıyken biriken giden mesajları eş bağlanınca sırayla yollar. */
    private void bekleyenleriGonder(String uid) {
        if (ag == null || kimlik == null) return;
        for (Map<String, Object> b : depo.bekleyenMesajlar(uid)) {
            String id = String.valueOf(b.get("id"));
            String kanal = String.valueOf(b.get("kanal"));
            Map<String, Object> govde = Json.nesne("t", "msg", "id", id, "kanal", kanal,
                    "govde", b.get("govde"), "ts", Json.alSayi(b, "ts", System.currentTimeMillis()),
                    "gonderen", kimlik.uid, "nick", kimlik.nick, "sv", surumKodu());
            String yanit = String.valueOf(b.get("yanit"));
            if (!yanit.isEmpty() && !"null".equals(yanit)) govde.put("yanit", yanit);
            Map<String, Object> s = sohbetOku(uid);
            if (s != null && "grup".equals(String.valueOf(s.get("tip")))) {
                govde.put("gid", uid);
                govde.put("grup", String.valueOf(s.get("ad")));
            }
            boolean ok = true;
            for (String h : hedefler(uid)) {
                if (!ag.gonder(h, govde)) ok = false;
            }
            if (ok) {
                depo.mesajDurumYukselt(id, "gonderildi");
                olay("mesajDurum", Json.nesne("id", id, "durum", "gonderildi"));
            }
        }
    }

    // ---------------- mesaj gönderme ----------------
    public Map<String, Object> mesajGonder(String sohbet, String kanal, String metin) {
        return mesajGonder(sohbet, kanal, metin, "");
    }

    public Map<String, Object> mesajGonder(String sohbet, String kanal, String metin, String yanit) {
        if (!acik) return hata("Oturum kapalı");
        if (metin == null || metin.trim().isEmpty()) return hata("Boş mesaj");
        metin = metin.trim();
        if (metin.length() > 8000) return hata("Mesaj çok uzun (en fazla 8000 karakter)");
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null) return hata("Sohbet bulunamadı");
        boolean grup = "grup".equals(String.valueOf(s.get("tip")));
        if (!grup) {
            Map<String, Object> k = depo.kisiOku(sohbet);
            if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) {
                return hata("Mesaj isteği kabul edilmeden yazamazsın");
            }
        } else {
            String neden = yazmaEngeli(sohbet, kanal == null ? "" : kanal);
            if (neden != null) return hata(neden);
        }
        String id = UUID.randomUUID().toString();
        long ts = System.currentTimeMillis();
        Map<String, Object> kayit = new LinkedHashMap<>();
        kayit.put("id", id);
        kayit.put("sohbet", sohbet);
        kayit.put("kanal", kanal == null ? "" : kanal);
        kayit.put("yon", "giden");
        kayit.put("tur", "metin");
        kayit.put("govde", metin);
        kayit.put("ts", ts);
        kayit.put("durum", "bekliyor");
        kayit.put("gonderen", kimlik.uid);
        kayit.put("ek", kimlik.nick);
        kayit.put("yanit", yanit == null ? "" : yanit);
        depo.mesajYaz(kayit);
        Map<String, Object> govde = new LinkedHashMap<>();
        govde.put("t", "msg");
        govde.put("id", id);
        govde.put("kanal", kanal == null ? "" : kanal);
        govde.put("govde", metin);
        govde.put("ts", ts);
        govde.put("gonderen", kimlik.uid);
        govde.put("nick", kimlik.nick);
        govde.put("sv", surumKodu());
        if (yanit != null && !yanit.isEmpty()) govde.put("yanit", yanit);
        if (grup) {
            govde.put("grup", String.valueOf(s.get("ad")));
            govde.put("gid", sohbet);
        }
        boolean hepsi = true;
        for (String h : hedefler(sohbet)) {
            if (ag == null || !ag.gonder(h, govde)) hepsi = false;
        }
        if (hepsi) {
            depo.mesajDurum(id, "gonderildi");
            kayit.put("durum", "gonderildi");
        }
        olay("mesaj", kayit);
        yenile();
        Map<String, Object> m = basarili("");
        m.put("id", id);
        m.put("durum", kayit.get("durum"));
        return m;
    }

    public void yaziyorBildir(String sohbet, String kanal, boolean yaziyor) {
        if (ag == null) return;
        Map<String, Object> s = sohbetOku(sohbet);
        boolean grup = s != null && "grup".equals(String.valueOf(s.get("tip")));
        for (String h : hedefler(sohbet)) {
            ag.gonder(h, Json.nesne("t", "yaziyor", "kanal", kanal == null ? "" : kanal,
                    "on", yaziyor, "gonderen", kimlik.uid, "gid", grup ? sohbet : ""));
        }
    }

    /** Bu sohbette benden başka kaç kişi var? (görüldü tikleri: hepsi okuyunca mavi ✓✓) */
    private int digerUyeSayisi(String sohbet) {
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null || !"grup".equals(String.valueOf(s.get("tip")))) return 1;
        int n = 0;
        for (String u : uyeListesi(String.valueOf(s.get("uyeler")))) {
            if (kimlik != null && u.equals(kimlik.uid)) continue;
            n++;
        }
        return Math.max(n, 1);
    }

    public Map<String, Object> okundu(String sohbet, String kanal) {
        // Hangi mesajları okudum? Karşıya MESAJ MESAJ bildirilecek (grup’ta üye başına görüldü).
        List<String> idler = depo.okunmamisGelenIdler(sohbet, kanal, 200);
        depo.tumunuOkundu(sohbet, kanal);
        boolean gonder = !"0".equals(depo.ayar("okundu_gonder", "1"));
        // Mesaj id'si yoksa (okunmamış yok) hiçbir şey bildirme: yoksa karşı cihaz eski
        // "hepsini okundu yap" yoluna düşer ve grup tikleri yanlış mavi olur.
        if (idler.isEmpty()) {
            yenile();
            return basarili("");
        }
        if (ag != null && gonder) {
            Map<String, Object> sb = sohbetOku(sohbet);
            boolean grp = sb != null && "grup".equals(String.valueOf(sb.get("tip")));
            for (String h : hedefler(sohbet)) {
                Map<String, Object> o = Json.nesne("t", "okundu", "sohbet", sohbet, "kanal",
                        kanal == null ? "" : kanal, "gonderen", kimlik.uid);
                if (grp) o.put("gid", sohbet);
                List<Object> l = new ArrayList<>();
                for (String id : idler) l.add(id);
                o.put("msgler", l);
                ag.gonder(h, o);
            }
        }
        yenile();
        return basarili("");
    }

    /** Gelen `okundu`: hangi mesajları kimin okuduğunu kaydeder, giden tiklere yansıtır. */
    private void okunduIsle(String uid, String sohbet, Map<String, Object> m) {
        Map<String, Object> sok = sohbetOku(sohbet);
        boolean grup = sok != null && "grup".equals(String.valueOf(sok.get("tip")));
        List<Object> idler = Json.alDizi(m, "msgler");
        if (idler.isEmpty()) {
            // Eski sürüm (≤2.4.0): mesaj id'si yok → eski davranış
            depo.gidenleriOkundu(sohbet, grup ? Json.al(m, "kanal", "") : "");
            olay("okunduHepsi", Json.nesne("sohbet", sohbet));
            return;
        }
        int hedef = digerUyeSayisi(sohbet);
        for (Object o : idler) {
            String id = String.valueOf(o);
            String[] sh = depo.mesajSahibi(id);
            if (sh == null || !sohbet.equals(sh[1])) continue;      // başka sohbetin mesajı
            if (!"giden".equals(depo.mesajYon(id))) continue;      // yalnız bizim gönderdiğimiz
            depo.okumaEkle(id, uid);
            List<String> okuyan = depo.okuyanlar(id);
            int sayi = 0;
            for (String u : okuyan) {
                if (kimlik != null && u.equals(kimlik.uid)) continue;
                sayi++;
            }
            String durum = sayi >= hedef ? "okundu" : "teslim";
            depo.mesajDurumYukselt(id, durum);
            olay("mesajDurum", Json.nesne("id", id, "durum", durum,
                    "okuyan", sayi, "hedef", hedef));
        }
        olay("okunduHepsi", Json.nesne("sohbet", sohbet));
    }

    /** Uygulama ekranda açık mı? Açıkken mesaj bildirimi göstermeyiz (sohbet zaten önünde). */
    private static boolean uygulamadaMi() {
        try {
            return MainActivity.onPlandaMi();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Gelen mesaj bildirimi: içerik GÖSTERİLMEZ — "Kartal: 3 yeni mesaj" denir.
     * Sayı, o gönderenden okunmamış kaç mesaj olduğunu verir (grup’ta grup adı da yazılır).
     */
    private void gelenBildir(String sohbet, String gonderen, String nick) {
        if (uygulamadaMi()) return;
        try {
            int n = depo.okunmamisGonderen(sohbet, gonderen);
            if (n <= 0) n = 1;
            Map<String, Object> s = sohbetOku(sohbet);
            boolean grup = s != null && "grup".equals(String.valueOf(s.get("tip")));
            String ad = nick == null || nick.trim().isEmpty() ? "Bir kişi" : nick.trim();
            String baslik = grup ? String.valueOf(s.get("ad")) : ad;
            String metin = grup ? (ad + " · " + n + " yeni mesaj") : (n + " yeni mesaj");
            Bildirim.goster(ctx, baslik, metin);
        } catch (Throwable ignored) {
        }
    }

    // ---------------- gelen mesajlar ----------------
    private void gelenMesaj(String uid, String nick, Map<String, Object> m) {
        String t = Json.al(m, "t", "");
        if (engelliMi(uid)) return;
        String sohbet = sohbetBul(uid, nick, m);
        if (sohbet == null) return;

        if ("yaziyor".equals(t)) {
            olay("yaziyor", Json.nesne("sohbet", sohbet, "kanal", Json.al(m, "kanal", ""),
                    "on", Json.alBool(m, "on", false), "nick", nick));
            return;
        }
        if ("ack".equals(t)) {
            String id = Json.al(m, "id", "");
            if (!id.isEmpty()) {
                depo.mesajDurumYukselt(id, "teslim");
                olay("mesajDurum", Json.nesne("id", id, "durum", "teslim"));
            }
            return;
        }
        if ("okundu".equals(t)) {
            okunduIsle(uid, sohbet, m);
            return;
        }
        if ("msg_duzenle".equals(t)) {
            String did = Json.al(m, "id", "");
            if (did.isEmpty()) return;
            String[] sh = depo.mesajSahibi(did);
            if (sh == null || !uid.equals(sh[0])) return;
            Map<String, Object> sg = sohbetOku(sohbet);
            if (sg != null && "grup".equals(String.valueOf(sg.get("tip")))) {
                if (!kanalGorunur(sohbet, Json.al(m, "kanal", ""), uid)) return;
                if (susturKalan(sohbet, uid) > 0) return;
            } else {
                Map<String, Object> kkr = depo.kisiOku(sohbet);
                if (kkr == null || (int) Json.alSayi(kkr, "onay", 0) != 1) return;
            }
            String dyeni = Json.al(m, "govde", "");
            if (dyeni.length() > 8000) dyeni = dyeni.substring(0, 8000);
            if (depo.mesajDuzenle(did, dyeni, Json.alSayi(m, "ts", System.currentTimeMillis()))) {
                olay("mesajDuzenle", Json.nesne("id", did, "sohbet", sohbet));
                yenile();
            }
            return;
        }
        if ("dosya_bas".equals(t)) {
            String dosyaId = Json.al(m, "dosya", "");
            Map<String, Object> sb = sohbetOku(sohbet);
            if (sb != null && "grup".equals(String.valueOf(sb.get("tip")))) {
                String kb = Json.al(m, "kanal", "");
                if (!kanalGorunur(sohbet, kb, uid)) return;
                if (!kanalYazabilir(sohbet, kb, uid)) return;
                if (susturKalan(sohbet, uid) > 0) return;
            }
            kanalGaranti(sohbet, Json.al(m, "kanal", ""));
            GelenDosya g = new GelenDosya();
            g.id = dosyaId;
            g.sohbet = sohbet;
            g.kanal = Json.al(m, "kanal", "");
            g.ad = Json.al(m, "ad", "dosya");
            g.boy = Json.alSayi(m, "boy", 0);
            g.mime = Json.al(m, "mime", "application/octet-stream");
            g.msgId = Json.al(m, "msg", dosyaId);
            g.gonderen = uid;
            g.gonderenNick = nick;
            g.govde = Json.al(m, "govde", "");
            g.dosya = new File(medyaDir(), dosyaId + ".indiriliyor");
            gelenDosyalar.put(dosyaId, g);
            return;
        }
        if ("dosya_son".equals(t)) {
            String dosyaId = Json.al(m, "dosya", "");
            GelenDosya g = gelenDosyalar.remove(dosyaId);
            if (g == null) return;
            File hedef = medyaDosya(dosyaId);
            if (g.dosya.renameTo(hedef)) {
                Map<String, Object> kayit = new LinkedHashMap<>();
                kayit.put("id", g.msgId);
                kayit.put("sohbet", g.sohbet);
                kayit.put("kanal", g.kanal);
                kayit.put("yon", "gelen");
                kayit.put("tur", medyaTuru(g.mime));
                kayit.put("govde", g.govde == null ? "" : g.govde);
                kayit.put("dosya", dosyaId);
                kayit.put("ad", g.ad);
                kayit.put("boy", hedef.length());
                kayit.put("mime", g.mime);
                kayit.put("ts", Json.alSayi(m, "ts", System.currentTimeMillis()));
                kayit.put("durum", "okunmadi");
                kayit.put("gonderen", uid);
                kayit.put("ek", g.gonderenNick);
                depo.mesajYaz(kayit);
                olay("mesaj", kayit);
                if (!sessizMi(g.sohbet)) {
                    gelenBildir(g.sohbet, uid, g.gonderenNick);
                }
                yenile();
            }
            return;
        }
        if ("msg".equals(t)) {
            String id = Json.al(m, "id", "");
            if (id.isEmpty()) return;
            Map<String, Object> s = sohbetOku(sohbet);
            boolean grup = s != null && "grup".equals(String.valueOf(s.get("tip")));
            if (!grup) {
                Map<String, Object> k = depo.kisiOku(sohbet);
                if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) return; // istek kabul edilmeden mesaj yok
            }
            String kanalId = Json.al(m, "kanal", "");
            if (grup) {
                // Kanal izinleri + geçici susturma: yetkisiz yazılan mesaj kabul edilmez.
                if (!kanalGorunur(sohbet, kanalId, uid)) return;
                if (!kanalYazabilir(sohbet, kanalId, uid)) return;
                if (susturKalan(sohbet, uid) > 0) return;
            }
            kanalGaranti(sohbet, kanalId);
            Map<String, Object> kayit = new LinkedHashMap<>();
            kayit.put("id", id);
            kayit.put("sohbet", sohbet);
            kayit.put("kanal", kanalId);
            kayit.put("yon", "gelen");
            kayit.put("tur", "metin");
            kayit.put("govde", Json.al(m, "govde", ""));
            kayit.put("ts", Json.alSayi(m, "ts", System.currentTimeMillis()));
            kayit.put("durum", "okunmadi");
            kayit.put("gonderen", uid);
            kayit.put("ek", nick);
            kayit.put("yanit", Json.al(m, "yanit", ""));
            depo.mesajYaz(kayit);
            if (ag != null) ag.gonder(uid, Json.nesne("t", "ack", "id", id));
            surumDenetle(uid, nick, m);
            olay("mesaj", kayit);
            String govde = Json.al(m, "govde", "");
            if (!sessizMi(sohbet)) {
                gelenBildir(sohbet, uid, nick);
            }
            yenile();
        }
        if ("msg_sil".equals(t)) {
            String id = Json.al(m, "id", "");
            if (id.isEmpty()) return;
            String[] sh = depo.mesajSahibi(id);
            if (sh == null) return;
            boolean sahibi = uid.equals(sh[0]);
            if (!sahibi) {
                // Grup yöneticisi başkasının mesajını silebilir: imzalı kurucu bildirimi şart.
                Map<String, Object> sb = sohbetOku(sohbet);
                boolean grup = sb != null && "grup".equals(String.valueOf(sb.get("tip")));
                if (!grup) return;
                String kurucu = yoneticiKurucu(sohbet, uid, m, null);
                if (kurucu.isEmpty() || !uid.equals(kurucu)) return;
            }
            boolean yoneticiSildi = "yonetici".equals(Json.al(m, "silme", "")) || !sahibi;
            depo.mesajHerkesSil(id, yoneticiSildi ? "yonetici" : "");
            olay("mesajSil", Json.nesne("id", id, "sohbet", sohbet));
            yenile();
            return;
        }
        if ("msg_tepki".equals(t)) {
            String id = Json.al(m, "id", "");
            if (id.isEmpty()) return;
            String emoji = Json.al(m, "emoji", "");
            if (emoji.length() > 8) emoji = emoji.substring(0, 8);
            depo.tepkiKoy(id, uid, emoji);
            olay("tepki", Json.nesne("id", id, "sohbet", sohbet, "uid", uid, "emoji", emoji));
            return;
        }
    }

    private String sohbetBul(String uid, String nick, Map<String, Object> m) {
        String gid = Json.al(m, "gid", "");
        if (!gid.isEmpty()) {
            if (sohbetOku(gid) == null) return null;
            return gid;
        }
        Map<String, Object> s = sohbetOku(uid);
        if (s == null) {
            Map<String, Object> k = depo.kisiOku(uid);
            if (k == null) return null; // tanımadığımızdan gelen mesaj
            depo.sohbetGaranti(uid, "birey", String.valueOf(k.get("nick")), uid);
        }
        return uid;
    }

    private void kanalGaranti(String sohbet, String kanalId) {
        if (kanalId == null || kanalId.isEmpty()) return;
        for (Map<String, Object> k : depo.kanallar(sohbet)) {
            if (kanalId.equals(String.valueOf(k.get("id")))) return;
        }
        String ad = kanalId;
        int i = kanalId.lastIndexOf('_');
        if (i >= 0 && i + 1 < kanalId.length()) ad = kanalId.substring(i + 1);
        depo.kanalEkle(kanalId, sohbet, ad);
    }

    private void gelenParca(String uid, Map<String, Object> baslik, byte[] veri) {
        String dosyaId = Json.al(baslik, "dosya", "");
        GelenDosya g = gelenDosyalar.get(dosyaId);
        if (g == null) return;
        try (FileOutputStream fos = new FileOutputStream(g.dosya, true)) {
            fos.write(veri);
        } catch (Exception e) {
            gelenDosyalar.remove(dosyaId);
            return;
        }
        g.yazilan += veri.length;
        if (g.boy > 0) {
            olay("ilerleme", Json.nesne("dosya", dosyaId, "yuzde",
                    (int) (g.yazilan * 100 / g.boy), "yon", "gelen"));
        }
    }

    private static final class GelenDosya {
        String id, sohbet, kanal, ad, mime, msgId, gonderen, gonderenNick, govde;
        long boy;
        long yazilan;
        File dosya;
    }

    static String medyaTuru(String mime) {
        if (mime == null) return "dosya";
        if (mime.startsWith("image/")) return "resim";
        if (mime.startsWith("video/")) return "video";
        if (mime.startsWith("audio/")) return "ses";
        return "dosya";
    }

    // ---------------- dosya gönderme ----------------
    public Map<String, Object> dosyaGonder(String sohbet, String kanal, Uri uri) {
        return dosyaGonder(sohbet, kanal, uri, "");
    }

    public Map<String, Object> dosyaGonder(String sohbet, String kanal, Uri uri, String govde) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s0 = sohbetOku(sohbet);
        if (s0 == null) return hata("Sohbet bulunamadı");
        if (!"grup".equals(String.valueOf(s0.get("tip")))) {
            Map<String, Object> k = depo.kisiOku(sohbet);
            if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) {
                return hata("Mesaj isteği kabul edilmeden dosya gönderilemez");
            }
        } else {
            String neden = yazmaEngeli(sohbet, kanal == null ? "" : kanal);
            if (neden != null) return hata(neden);
        }
        String ad = "dosya";
        String mime = "application/octet-stream";
        long boy = 0;
        try {
            android.database.Cursor c = ctx.getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                if (c.moveToFirst()) {
                    int iAd = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    int iBoy = c.getColumnIndex(android.provider.OpenableColumns.SIZE);
                    if (iAd >= 0) ad = c.getString(iAd);
                    if (iBoy >= 0) boy = c.getLong(iBoy);
                }
                c.close();
            }
            String m = ctx.getContentResolver().getType(uri);
            if (m != null) mime = m;
        } catch (Exception ignored) {
        }
        if (boy > 1024L * 1024 * 1024) return hata("Dosya 1 GB'tan büyük");
        String dosyaId = UUID.randomUUID().toString().replace("-", "");
        File hedef = medyaDosya(dosyaId);
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(hedef)) {
            if (in == null) return hata("Dosya açılamadı");
            byte[] b = new byte[64 * 1024];
            int r;
            while ((r = in.read(b)) > 0) out.write(b, 0, r);
        } catch (Exception e) {
            return hata("Dosya kopyalanamadı: " + e.getMessage());
        }
        boy = hedef.length();
        if (boy > 1024L * 1024 * 1024) {
            hedef.delete();
            return hata("Dosya 1 GB'tan büyük");
        }
        String msgId = UUID.randomUUID().toString();
        long ts = System.currentTimeMillis();
        Map<String, Object> kayit = new LinkedHashMap<>();
        kayit.put("id", msgId);
        kayit.put("sohbet", sohbet);
        kayit.put("kanal", kanal == null ? "" : kanal);
        kayit.put("yon", "giden");
        kayit.put("tur", medyaTuru(mime));
        kayit.put("govde", govde == null ? "" : govde);
        kayit.put("dosya", dosyaId);
        kayit.put("ad", ad);
        kayit.put("boy", boy);
        kayit.put("mime", mime);
        kayit.put("ts", ts);
        kayit.put("durum", "gonderiliyor");
        kayit.put("gonderen", kimlik.uid);
        kayit.put("ek", kimlik.nick);
        depo.mesajYaz(kayit);
        olay("mesaj", kayit);
        yenile();
        final String fad = ad;
        final String fmime = mime;
        final long fboy = boy;
        final String fgovde = govde == null ? "" : govde;
        isler.execute(() -> dosyayiGonder(sohbet, kanal, dosyaId, msgId, fad, fboy, fmime, ts, fgovde));
        Map<String, Object> m = basarili("");
        m.put("id", msgId);
        return m;
    }

    private void dosyayiGonder(String sohbet, String kanal, String dosyaId, String msgId,
                               String ad, long boy, String mime, long ts, String govde) {
        List<String> hd = hedefler(sohbet);
        File f = medyaDosya(dosyaId);
        int parcaBoy = 256 * 1024;
        int toplamParca = (int) Math.max(1, (boy + parcaBoy - 1) / parcaBoy);
        boolean hataVar = false;
        try (FileInputStream fis = new FileInputStream(f)) {
            for (String h : hd) {
                Map<String, Object> bas = Json.nesne("t", "dosya_bas", "dosya", dosyaId, "msg", msgId,
                        "ad", ad, "boy", boy, "mime", mime, "kanal", kanal == null ? "" : kanal,
                        "ts", ts, "gonderen", kimlik.uid, "nick", kimlik.nick, "tur", medyaTuru(mime),
                        "govde", govde == null ? "" : govde);
                Map<String, Object> s = sohbetOku(sohbet);
                if (s != null && "grup".equals(String.valueOf(s.get("tip")))) {
                    bas.put("gid", sohbet);
                    bas.put("grup", String.valueOf(s.get("ad")));
                }
                if (ag == null || !ag.gonder(h, bas)) {
                    hataVar = true;
                    continue;
                }
                fis.getChannel().position(0);
                byte[] tampon = new byte[parcaBoy];
                int okunan;
                int i = 0;
                boolean koptu = false;
                while ((okunan = fis.read(tampon)) > 0) {
                    byte[] parca = new byte[okunan];
                    System.arraycopy(tampon, 0, parca, 0, okunan);
                    if (ag == null || !ag.gonderIkili(h, Json.nesne("t", "parca", "dosya", dosyaId,
                            "i", i), parca)) {
                        koptu = true;
                        break;
                    }
                    i++;
                    if (boy > 0) olay("ilerleme", Json.nesne("dosya", dosyaId,
                            "yuzde", (int) (Math.min(boy, (long) i * parcaBoy) * 100 / boy), "yon", "giden"));
                }
                if (koptu) {
                    hataVar = true;
                    continue;
                }
                ag.gonder(h, Json.nesne("t", "dosya_son", "dosya", dosyaId, "parca", toplamParca,
                        "ts", ts, "gonderen", kimlik.uid));
            }
        } catch (Exception e) {
            hataVar = true;
            olay("hata", "Dosya gönderilemedi: " + e.getMessage());
        }
        depo.mesajDurumYukselt(msgId, hataVar ? "bekliyor" : "gonderildi");
        olay("mesajDurum", Json.nesne("id", msgId, "durum", hataVar ? "bekliyor" : "gonderildi"));
        yenile();
    }

    /** Yerel bir dosyayı (ör. sesli mesaj kaydı) medyaya kopyalayıp gönderir. */
    public Map<String, Object> dosyaGonderDosya(String sohbet, String kanal, File kaynak,
                                                 String ad, String mime, String govde) {
        if (!acik) return hata("Oturum kapalı");
        if (kaynak == null || !kaynak.exists()) return hata("Dosya yok");
        Map<String, Object> s0 = sohbetOku(sohbet);
        if (s0 == null) return hata("Sohbet bulunamadı");
        if (!"grup".equals(String.valueOf(s0.get("tip")))) {
            Map<String, Object> k = depo.kisiOku(sohbet);
            if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) {
                return hata("Mesaj isteği kabul edilmeden dosya gönderilemez");
            }
        } else {
            String neden = yazmaEngeli(sohbet, kanal == null ? "" : kanal);
            if (neden != null) return hata(neden);
        }
        long boy = kaynak.length();
        if (boy > 1024L * 1024 * 1024) return hata("Dosya 1 GB'tan büyük");
        String dosyaId = UUID.randomUUID().toString().replace("-", "");
        File hedef = medyaDosya(dosyaId);
        try (FileInputStream in = new FileInputStream(kaynak);
             FileOutputStream out = new FileOutputStream(hedef)) {
            byte[] b = new byte[64 * 1024];
            int r;
            while ((r = in.read(b)) > 0) out.write(b, 0, r);
        } catch (Exception e) {
            return hata("Dosya kopyalanamadı: " + e.getMessage());
        }
        try {
            kaynak.delete();
        } catch (Throwable ignored) {
        }
        String msgId = UUID.randomUUID().toString();
        long ts = System.currentTimeMillis();
        Map<String, Object> kayit = new LinkedHashMap<>();
        kayit.put("id", msgId);
        kayit.put("sohbet", sohbet);
        kayit.put("kanal", kanal == null ? "" : kanal);
        kayit.put("yon", "giden");
        kayit.put("tur", medyaTuru(mime));
        kayit.put("govde", govde == null ? "" : govde);
        kayit.put("dosya", dosyaId);
        kayit.put("ad", ad == null ? "ses.m4a" : ad);
        kayit.put("boy", boy);
        kayit.put("mime", mime);
        kayit.put("ts", ts);
        kayit.put("durum", "gonderiliyor");
        kayit.put("gonderen", kimlik.uid);
        kayit.put("ek", kimlik.nick);
        depo.mesajYaz(kayit);
        olay("mesaj", kayit);
        yenile();
        final String fad = ad == null ? "ses.m4a" : ad;
        final String fmime = mime;
        final String fgovde = govde == null ? "" : govde;
        isler.execute(() -> dosyayiGonder(sohbet, kanal, dosyaId, msgId, fad, boy, fmime, ts, fgovde));
        Map<String, Object> m = basarili("");
        m.put("id", msgId);
        return m;
    }

    // ---------------- seçilen medya: önce önizleme, sonra (yazıyla birlikte) gönder ----------------
    private String bekleyenDosyaId, bekleyenAd, bekleyenMime, bekleyenSohbet, bekleyenKanal;
    private long bekleyenBoy;

    /** Dosya seçici döndü: dosyayı hazırla (henüz gönderme), önizleme bilgisini döndür. */
    public Map<String, Object> dosyaSecildi(String sohbet, String kanal, Uri uri) {
        if (!acik) return hata("Oturum kapalı");
        Map<String, Object> s0 = sohbetOku(sohbet);
        if (s0 == null) return hata("Sohbet bulunamadı");
        if (!"grup".equals(String.valueOf(s0.get("tip")))) {
            Map<String, Object> k = depo.kisiOku(sohbet);
            if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) {
                return hata("Mesaj isteği kabul edilmeden dosya gönderilemez");
            }
        } else {
            String neden = yazmaEngeli(sohbet, kanal == null ? "" : kanal);
            if (neden != null) return hata(neden);
        }
        String ad = "dosya";
        String mime = "application/octet-stream";
        try {
            android.database.Cursor c = ctx.getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                if (c.moveToFirst()) {
                    int iAd = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (iAd >= 0) ad = c.getString(iAd);
                }
                c.close();
            }
            String m = ctx.getContentResolver().getType(uri);
            if (m != null && !m.isEmpty()) mime = m;
        } catch (Exception ignored) {
        }
        if (mime == null || mime.isEmpty() || "application/octet-stream".equals(mime)) {
            String alt = ad == null ? "" : ad.toLowerCase();
            if (alt.endsWith(".gif")) mime = "image/gif";
            else if (alt.endsWith(".png")) mime = "image/png";
            else if (alt.endsWith(".jpg") || alt.endsWith(".jpeg")) mime = "image/jpeg";
            else if (alt.endsWith(".webp")) mime = "image/webp";
            else if (alt.endsWith(".mp4")) mime = "video/mp4";
        }
        String dosyaId = UUID.randomUUID().toString().replace("-", "");
        File hedef = medyaDosya(dosyaId);
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(hedef)) {
            if (in == null) return hata("Dosya açılamadı");
            byte[] b = new byte[64 * 1024];
            int r;
            while ((r = in.read(b)) > 0) out.write(b, 0, r);
        } catch (Exception e) {
            hedef.delete();
            return hata("Dosya kopyalanamadı: " + e.getMessage());
        }
        long boy = hedef.length();
        if (boy > 1024L * 1024 * 1024) {
            hedef.delete();
            return hata("Dosya 1 GB'tan büyük");
        }
        if (boy == 0) {
            hedef.delete();
            return hata("Dosya boş");
        }
        bekleyenDosyaId = dosyaId;
        bekleyenAd = ad;
        bekleyenMime = mime;
        bekleyenBoy = boy;
        bekleyenSohbet = sohbet;
        bekleyenKanal = kanal == null ? "" : kanal;
        Map<String, Object> m = basarili("");
        m.put("id", dosyaId);
        m.put("ad", ad);
        m.put("boy", boy);
        m.put("mime", mime);
        m.put("tur", medyaTuru(mime));
        m.put("sohbet", sohbet);
        m.put("kanal", kanal == null ? "" : kanal);
        return m;
    }

    /** Önizlemedeki dosyayı (varsa yazılan metinle birlikte) gönderir. */
    public Map<String, Object> bekleyenDosyaGonder(String sohbet, String kanal, String govde) {
        if (bekleyenDosyaId == null) return hata("Seçilmiş dosya yok");
        if (sohbet == null || !sohbet.equals(bekleyenSohbet)
                || !(kanal == null ? "" : kanal).equals(bekleyenKanal)) {
            return hata("Seçilen dosya başka sohbete ait");
        }
        String dosyaId = bekleyenDosyaId;
        String ad = bekleyenAd;
        String mime = bekleyenMime;
        long boy = bekleyenBoy;
        bekleyenDosyaId = null;
        bekleyenAd = null;
        bekleyenMime = null;
        bekleyenBoy = 0;
        bekleyenSohbet = null;
        bekleyenKanal = null;
        if (govde != null && govde.length() > 8000) govde = govde.substring(0, 8000);
        String msgId = UUID.randomUUID().toString();
        long ts = System.currentTimeMillis();
        Map<String, Object> kayit = new LinkedHashMap<>();
        kayit.put("id", msgId);
        kayit.put("sohbet", sohbet);
        kayit.put("kanal", kanal == null ? "" : kanal);
        kayit.put("yon", "giden");
        kayit.put("tur", medyaTuru(mime));
        kayit.put("govde", govde == null ? "" : govde);
        kayit.put("dosya", dosyaId);
        kayit.put("ad", ad);
        kayit.put("boy", boy);
        kayit.put("mime", mime);
        kayit.put("ts", ts);
        kayit.put("durum", "gonderiliyor");
        kayit.put("gonderen", kimlik.uid);
        kayit.put("ek", kimlik.nick);
        depo.mesajYaz(kayit);
        olay("mesaj", kayit);
        yenile();
        final String fad = ad;
        final String fmime = mime;
        final long fboy = boy;
        final String fgovde = govde == null ? "" : govde;
        isler.execute(() -> dosyayiGonder(sohbet, kanal, dosyaId, msgId, fad, fboy, fmime, ts, fgovde));
        Map<String, Object> m = basarili("");
        m.put("id", msgId);
        return m;
    }

    public Map<String, Object> bekleyenDosyaIptal() {
        if (bekleyenDosyaId != null) {
            try { medyaDosya(bekleyenDosyaId).delete(); } catch (Throwable ignored) {}
        }
        bekleyenDosyaId = null;
        bekleyenAd = null;
        bekleyenMime = null;
        bekleyenBoy = 0;
        bekleyenSohbet = null;
        bekleyenKanal = null;
        return basarili("");
    }

    // ---------------- mesaj listesi (kaybolan mesaj temizliğiyle) ----------------
    public Map<String, Object> mesajlariGetir(String sohbet, String kanal, int limit, int offset) {
        String kb = depo.ayar("kaybolan_" + sohbet, "");
        if (kb != null && !kb.isEmpty()) {
            try {
                long sn = Long.parseLong(kb.trim());
                if (sn > 0) depo.eskiMesajSil(sohbet, System.currentTimeMillis() - sn * 1000L);
            } catch (Exception ignored) {
            }
        }
        Map<String, Object> m = basarili("");
        m.put("liste", depo.mesajlar(sohbet, kanal, limit, offset));
        m.put("kanallar", gorunurKanallar(sohbet));
        Map<String, Object> sst = sohbetOku(sohbet);
        boolean grupS = sst != null && "grup".equals(String.valueOf(sst.get("tip")));
        m.put("kurucu", grupS && kanalEkleyebilir(sohbet));
        // Görüldü tikleri: bu sohbette kaç kişinin okuması gerekiyor?
        int hedefOkuma = digerUyeSayisi(sohbet);
        for (Object o : (List<?>) m.get("liste")) {
            if (!(o instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> mm = (Map<String, Object>) o;
            if ("giden".equals(String.valueOf(mm.get("yon")))) {
                mm.put("hedef", hedefOkuma);
                Object okuyan = mm.get("okuyan");
                int sayi = 0;
                if (okuyan instanceof List) {
                    for (Object u : (List<?>) okuyan) {
                        if (kimlik != null && String.valueOf(u).equals(kimlik.uid)) continue;
                        sayi++;
                    }
                }
                mm.put("okuyanSayi", sayi);
            }
        }
        boolean birey = !grupS;
        if (birey) {
            m.put("dogrulandi", "1".equals(depo.ayar("dogrulandi_" + sohbet, "0")));
            m.put("anahtarUyari", "1".equals(depo.ayar("anahtar_uyari_" + sohbet, "0")));
        }
        return m;
    }

    // ---------------- sohbet sabit / arşiv / sessiz / kaybolan ----------------
    public Map<String, Object> sohbetSabitle(String sohbet, boolean sabit) {
        depo.sohbetSabit(sohbet, sabit);
        yenile();
        return basarili(sabit ? "Sabitlendi" : "Sabit kaldırıldı");
    }

    public Map<String, Object> sohbetArsivle(String sohbet, boolean arsiv) {
        depo.sohbetArsiv(sohbet, arsiv);
        yenile();
        return basarili(arsiv ? "Arşivlendi" : "Arşivden çıkarıldı");
    }

    public boolean sessizMi(String sohbet) {
        try {
            return "1".equals(depo.ayar("sessiz_" + sohbet, "0"));
        } catch (Throwable t) {
            return false;
        }
    }

    public Map<String, Object> sohbetSessiz(String sohbet, boolean sessiz) {
        depo.ayarYaz("sessiz_" + sohbet, sessiz ? "1" : "0");
        yenile();
        return basarili(sessiz ? "Bu sohbet sessize alındı" : "Sessizlik kaldırıldı");
    }

    public Map<String, Object> kaybolanAyarla(String sohbet, int saniye) {
        depo.ayarYaz("kaybolan_" + sohbet, String.valueOf(Math.max(0, saniye)));
        if (saniye > 0) depo.eskiMesajSil(sohbet, System.currentTimeMillis() - saniye * 1000L);
        yenile();
        return basarili(saniye > 0 ? "Kaybolan mesajlar: " + saniye + " sn" : "Kaybolan mesajlar kapalı");
    }

    // ---------------- engelleme ----------------
    private List<String> engelliListesi() {
        List<String> l = new ArrayList<>();
        String s = depo.ayar("engelli", "");
        if (s == null || s.isEmpty()) return l;
        for (String p : s.split(",")) if (!p.trim().isEmpty()) l.add(p.trim());
        return l;
    }

    public boolean engelliMi(String uid) {
        return uid != null && engelliListesi().contains(uid);
    }

    public Map<String, Object> engelle(String uid, boolean engel) {
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        List<String> l = engelliListesi();
        if (engel && !l.contains(uid)) l.add(uid);
        if (!engel) l.remove(uid);
        depo.ayarYaz("engelli", String.join(",", l));
        yenile();
        return basarili(engel ? "Engellendi" : "Engel kaldırıldı");
    }

    public List<String> engelliListe() {
        return engelliListesi();
    }

    // ---------------- güvenlik numarası (anahtar doğrulama) ----------------
    /** İki tarafın açık anahtarlarından türetilen 60 haneli güvenlik numarası (12×5 hane). */
    public Map<String, Object> guvenlikNumarasi(String uid) {
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        Map<String, Object> k = depo.kisiOku(uid);
        if (k == null) return hata("Kişi bulunamadı");
        byte[] a = Kripto.b64c(String.valueOf(k.get("pub")));
        if (a == null || a.length < 30) return hata("Anahtar yok");
        byte[] b = Kripto.b64c(kimlik.pubB64());
        // sıralı birleştirme: iki taraf aynı numarayı hesaplasın
        boolean benOnce = baytKarsilastir(b, a) <= 0;
        byte[] h = Kripto.sha256(Kripto.sha256("muhur-guvenlik|".getBytes()), benOnce ? b : a,
                benOnce ? a : b);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            long v = ((h[i * 2] & 0xFFL) << 8) | (h[i * 2 + 1] & 0xFFL);
            v = v % 100000;
            String s = String.format("%05d", v);
            if (sb.length() > 0) sb.append(' ');
            sb.append(s);
        }
        Map<String, Object> m = basarili("");
        m.put("numara", sb.toString());
        m.put("dogrulandi", "1".equals(depo.ayar("dogrulandi_" + uid, "0")));
        return m;
    }

    private static int baytKarsilastir(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = a[i] & 0xFF, y = b[i] & 0xFF;
            if (x != y) return x - y;
        }
        return a.length - b.length;
    }

    public Map<String, Object> guvenlikDogrula(String uid, boolean dogru) {
        if (uid == null || uid.isEmpty()) return hata("Kişi belirtilmedi");
        depo.ayarYaz("dogrulandi_" + uid, dogru ? "1" : "0");
        if (dogru) depo.ayarYaz("anahtar_uyari_" + uid, "0");
        return basarili(dogru ? "Anahtar doğrulandı" : "Doğrulama kaldırıldı");
    }

    private final java.util.Set<String> eskiSurumUyarilan = new java.util.HashSet<>();

    /** Karşı taraf bizden eski sürümse (protokol uyumsuzluğu) bir kez uyarır. */
    private void surumDenetle(String uid, String nick, Map<String, Object> m) {
        try {
            if (!m.containsKey("sv")) return;
            long sv = Json.alSayi(m, "sv", 0);
            int benim = surumKodu();
            if (sv > 0 && sv < benim && eskiSurumUyarilan.add(uid)) {
                olay("toast", (nick == null ? "Karşı taraf" : nick) + " eski bir sürüm kullanıyor — güncellemesini isteyin");
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------- şifreli yedekleme ----------------
    public Map<String, Object> yedekKaydet(android.net.Uri hedef, String parola) {
        return Yedek.kaydet(ctx, hedef, parola);
    }

    public Map<String, Object> yedekGeriYukle(android.net.Uri kaynak, String parola) {
        Map<String, Object> r = Yedek.geriYukle(ctx, kaynak, parola);
        if (Json.alBool(r, "ok", false)) {
            // tüm bağlantılar ve kilit durumu sıfırlansın; hesap anahtarıyla giriş gerekir
            kilitlen();
            olay("toast", "Yedek geri yüklendi — hesap anahtarınla giriş yap");
        }
        return r;
    }

    // ---------------- arama ----------------
    public Map<String, Object> aramaBaslat(String sohbet) {
        return aramaBaslat(sohbet, false);
    }

    public Map<String, Object> goruntuluArama(String sohbet) {
        return aramaBaslat(sohbet, true);
    }

    private Map<String, Object> aramaBaslat(String sohbet, boolean video) {
        if (!acik) return hata("Oturum kapalı");
        if (sohbet == null || sohbet.isEmpty()) return hata("Sohbet yok");
        Map<String, Object> s = sohbetOku(sohbet);
        if (s == null || !"birey".equals(String.valueOf(s.get("tip")))) {
            return hata("Arama yalnız birebir sohbetlerde");
        }
        Map<String, Object> k = depo.kisiOku(sohbet);
        if (k == null || (int) Json.alSayi(k, "onay", 0) != 1) {
            return hata("Mesaj isteği kabul edilmeden arama yapılamaz");
        }
        return Arama.al(ctx, this).baslat(sohbet, video);
    }

    /** Eski arayüz uyumu: artık kişi eklemek için davet kodu gerekir. */
    public Map<String, Object> kisiEkle(String uid) {
        return hata("Kişi eklemek için davet kodu kullan");
    }

    // ---------------- güncelleme ----------------
    public Map<String, Object> guncellemeKontrol() {
        return Guncelleme.kontrol(ctx);
    }

    public Map<String, Object> guncellemeIndir(String url) {
        return Guncelleme.indir(ctx, this, url);
    }

    public Map<String, Object> guncellemeKur() {
        return Guncelleme.kur(ctx);
    }

    public Map<String, Object> guncellemeAc(String url) {
        return Guncelleme.ac(ctx, url);
    }

    /** Mesajdaki bağlantı: yalnız http/https adresleri tarayıcıda açılır. */
    public Map<String, Object> baglantiAc(String url) {
        try {
            String u = url == null ? "" : url.trim();
            if (u.isEmpty()) return hata("Bağlantı boş");
            String kucuk = u.toLowerCase();
            if (!kucuk.startsWith("http://") && !kucuk.startsWith("https://")) {
                return hata("Yalnız http/https bağlantıları açılabilir");
            }
            if (u.length() > 2048) return hata("Bağlantı çok uzun");
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    Uri.parse(u));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return basarili("Bağlantı açıldı");
        } catch (Exception e) {
            return hata("Bağlantı açılamadı: " + e.getMessage());
        }
    }

    // ---------------- ortak sonuçlar ----------------
    public static Map<String, Object> hata(String s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("hata", s);
        return m;
    }

    public static Map<String, Object> basarili(String mesaj) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        if (mesaj != null && !mesaj.isEmpty()) m.put("mesaj", mesaj);
        return m;
    }
}
