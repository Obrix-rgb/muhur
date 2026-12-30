package dev.obrix.muhur;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JVM testi: Kanca v4 el sıkışması (geçici ECDH), AAD, eski sürüm/bozuk anahtar reddi,
 * DH ratchet (eşik, eşzamanlı ratchet, bozuk dh, sahte büyük sayaç).
 * Kullanım: javac ile Kripto/Hesap/Kimlik/Json/Zincir/Ratchet/Kanca + bu dosya derlenir, main çalıştırılır.
 */
public class TestKanca {
    static int gecen = 0, kalan = 0;

    static void ok(boolean k, String ad) {
        if (k) { gecen++; System.out.println("  gecti: " + ad); }
        else { kalan++; System.out.println("  KALDI: " + ad); }
    }

    static Kanca.Olay olay(final CountDownLatch hazir, final BlockingQueue<Object[]> kuyruk,
                           final AtomicReference<String> kapanis) {
        return new Kanca.Olay() {
            @Override
            public void cerceve(Kanca k, int tur, Map<String, Object> baslik, byte[] veri) {
                kuyruk.add(new Object[]{tur, baslik, veri});
            }

            @Override
            public void hazir(Kanca k) {
                hazir.countDown();
            }

            @Override
            public void kapandi(Kanca k, String neden) {
                if (kapanis != null) kapanis.set(neden == null ? "" : neden);
            }
        };
    }

    /** Yeni bağlantı çifti kurar: {kA, kB, ServerSocket} döner (el sıkışma tamamlanmış). */
    static Object[] baglan(Kimlik a, Kimlik b, BlockingQueue<Object[]> qa, BlockingQueue<Object[]> qb,
                           AtomicReference<String> kapA, AtomicReference<String> kapB) throws Exception {
        final ServerSocket ss = new ServerSocket(0);
        final CountDownLatch hA = new CountDownLatch(1), hB = new CountDownLatch(1);
        final Kanca[] kb = new Kanca[1];
        Thread sunucu = new Thread(new Runnable() {
            public void run() {
                try {
                    Socket s = ss.accept();
                    kb[0] = new Kanca(s, b, olay(hB, qb, kapB));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });
        sunucu.setDaemon(true);
        sunucu.start();
        Socket istemci = new Socket("127.0.0.1", ss.getLocalPort());
        Kanca ka = new Kanca(istemci, a, olay(hA, qa, kapA));
        boolean hazir = hA.await(8, TimeUnit.SECONDS) && hB.await(8, TimeUnit.SECONDS);
        return new Object[]{ka, kb[0], ss, hazir};
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> baslikOf(Object[] f) {
        return (Map<String, Object>) f[1];
    }

    public static void main(String[] args) throws Exception {
        Kimlik a = Kimlik.tohumla("ali", Hesap.tohumUret());
        Kimlik b = Kimlik.tohumla("ayse", Hesap.tohumUret());

        // ---------------- 1) v4 el sıkışma + iki yönlü çerçeve ----------------
        System.out.println("== Kanca v4 el sıkışma");
        BlockingQueue<Object[]> qA = new LinkedBlockingQueue<>(), qB = new LinkedBlockingQueue<>();
        Object[] cift = baglan(a, b, qA, qB, null, null);
        Kanca kA = (Kanca) cift[0];
        Kanca kB = (Kanca) cift[1];
        ok((Boolean) cift[3], "iki taraf da v4 el sıkışmasını tamamladı");
        ok(kA.uid().equals(b.uid) && kB != null && kB.uid().equals(a.uid),
                "karşılıklı uid doğru");

        kA.gonderJson(Json.nesne("t", "test", "metin", "selam"));
        Object[] f = qB.poll(8, TimeUnit.SECONDS);
        ok(f != null && ((Integer) f[0]) == 1 && "selam".equals(Json.al(baslikOf(f), "metin", "")),
                "A→B JSON çerçevesi çözüldü");

        kB.gonderJson(Json.nesne("t", "test", "metin", "merhaba"));
        f = qA.poll(8, TimeUnit.SECONDS);
        ok(f != null && "merhaba".equals(Json.al(baslikOf(f), "metin", "")),
                "B→A JSON çerçevesi çözüldü");

        byte[] ikili = new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        kA.gonderIkili(Json.nesne("t", "parca"), ikili);
        f = qB.poll(8, TimeUnit.SECONDS);
        ok(f != null && ((Integer) f[0]) == 2 && Arrays.equals((byte[]) f[2], ikili),
                "A→B ikili çerçeve (AAD tür=2 ile) çözüldü");

        // arka arkaya 600 çerçeve: ratchet eşikleri aşılsa da iletişim kesintisiz sürmeli
        boolean toplu = true;
        for (int i = 0; i < 600; i++) {
            try {
                kA.gonderJson(Json.nesne("t", "akis", "i", i));
            } catch (Exception e) {
                toplu = false;
                break;
            }
        }
        Object[] son = null;
        for (int i = 0; i < 600; i++) {
            son = qB.poll(8, TimeUnit.SECONDS);
            if (son == null) { toplu = false; break; }
        }
        ok(toplu && son != null && Json.alSayi(baslikOf(son), "i", -1) == 599,
                "600 ardışık çerçeve kayıpsız iletildi (ratchet dahil)");
        ok(kA.testRatchet().ratchetSayisi() >= 1,
                "64 mesaj eşiği aşılınca ratchet tetiklendi (A ratchet sayısı: " +
                        kA.testRatchet().ratchetSayisi() + ")");
        kA.kapat("test bitti");
        kB.kapat("test bitti");
        ((ServerSocket) cift[2]).close();

        // ---------------- 2) sürüm 2 ve 3 (eski istemci) reddi ----------------
        System.out.println("== Eski sürüm reddi");
        for (int eskiSurum : new int[]{2, 3}) {
            ServerSocket ss2 = new ServerSocket(0);
            final AtomicReference<String> kapanis2 = new AtomicReference<>("");
            final CountDownLatch kapanisL = new CountDownLatch(1);
            Thread sunucu2 = new Thread(new Runnable() {
                public void run() {
                    try {
                        Socket s = ss2.accept();
                        new Kanca(s, b, new Kanca.Olay() {
                            public void cerceve(Kanca k, int tur, Map<String, Object> baslik, byte[] veri) { }
                            public void hazir(Kanca k) { }
                            public void kapandi(Kanca k, String neden) {
                                kapanis2.set(neden == null ? "" : neden);
                                kapanisL.countDown();
                            }
                        });
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });
            sunucu2.setDaemon(true);
            sunucu2.start();
            Socket eski = new Socket("127.0.0.1", ss2.getLocalPort());
            InputStream ein = eski.getInputStream();
            OutputStream eout = eski.getOutputStream();
            int[] baslik = Kimlik.okuBaslik(ein);
            Kimlik.tamOku(ein, baslik[1]); // sunucunun merhaba'sı
            Kimlik.yaz(eout, 0, Json.yaz(Json.nesne("t", "merhaba", "v", eskiSurum, "uid", a.uid,
                    "nick", a.nick, "pub", a.pubB64(),
                    "nonce", Kripto.b64u(Kripto.rastgele(16)))).getBytes("UTF-8"));
            boolean kapandi = kapanisL.await(8, TimeUnit.SECONDS);
            String neden = kapanis2.get();
            if (eskiSurum == 2) {
                ok(kapandi && neden.contains("çok eski sürüm"), "v2 merhaba reddedildi: " + neden);
            } else {
                ok(kapandi && neden.contains("2.6.0 öncesi"), "v3 merhaba reddedildi: " + neden);
            }
            eski.close();
            ss2.close();
        }

        // ---------------- 3) bozuk geçici anahtar reddi (v4) ----------------
        System.out.println("== Bozuk geçici anahtar reddi");
        ServerSocket ss3 = new ServerSocket(0);
        final AtomicReference<String> kapanis3 = new AtomicReference<>("");
        final CountDownLatch kapanis3L = new CountDownLatch(1);
        Thread sunucu3 = new Thread(new Runnable() {
            public void run() {
                try {
                    Socket s = ss3.accept();
                    new Kanca(s, b, new Kanca.Olay() {
                        public void cerceve(Kanca k, int tur, Map<String, Object> baslik, byte[] veri) { }
                        public void hazir(Kanca k) { }
                        public void kapandi(Kanca k, String neden) {
                            kapanis3.set(neden == null ? "" : neden);
                            kapanis3L.countDown();
                        }
                    });
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });
        sunucu3.setDaemon(true);
        sunucu3.start();
        Socket bozuk = new Socket("127.0.0.1", ss3.getLocalPort());
        InputStream bin = bozuk.getInputStream();
        OutputStream bout = bozuk.getOutputStream();
        int[] b3 = Kimlik.okuBaslik(bin);
        Kimlik.tamOku(bin, b3[1]);
        Kimlik.yaz(bout, 0, Json.yaz(Json.nesne("t", "merhaba", "v", 4, "uid", a.uid, "nick", a.nick,
                "pub", a.pubB64(), "nonce", Kripto.b64u(Kripto.rastgele(16)),
                "epub", Kripto.b64(Kripto.rastgele(80)))).getBytes("UTF-8"));
        ok(kapanis3L.await(8, TimeUnit.SECONDS) && kapanis3.get().contains("geçici anahtar"),
                "bozuk epub reddedildi: " + kapanis3.get());
        bozuk.close();
        ss3.close();

        // ---------------- 4) AAD bağlama ----------------
        System.out.println("== AAD");
        byte[] anahtar = Kripto.rastgele(32), nonce = Kripto.rastgele(12);
        byte[] aad1 = "obx4-aad|1|A|B".getBytes("UTF-8");
        byte[] aad2 = "obx4-aad|3|A|B".getBytes("UTF-8");
        byte[] acik = "merhaba".getBytes("UTF-8");
        byte[] ct = Kripto.sifreleGcm(anahtar, nonce, acik, aad1);
        boolean dogruAad = Arrays.equals(Kripto.aesGcm(anahtar, nonce, ct, false, aad1), acik);
        boolean yanlisAadRed = false;
        try {
            Kripto.aesGcm(anahtar, nonce, ct, false, aad2);
        } catch (RuntimeException e) {
            yanlisAadRed = true;
        }
        boolean aadYokRed = false;
        try {
            Kripto.aesGcm(anahtar, nonce, ct, false, null);
        } catch (RuntimeException e) {
            aadYokRed = true;
        }
        ok(dogruAad, "doğru AAD ile çözüldü");
        ok(yanlisAadRed, "farklı çerçeve türü/kişi AAD'si ile çözülmedi");
        ok(aadYokRed, "AAD'siz çözüm reddedildi");

        // ---------------- 5) ratchet: zorla → eski zincir çerçevesi sessiz düşer ----------------
        System.out.println("== Ratchet: eski zincir çerçevesi");
        BlockingQueue<Object[]> rA = new LinkedBlockingQueue<>(), rB = new LinkedBlockingQueue<>();
        Object[] rc = baglan(a, b, rA, rB, null, null);
        Kanca xA = (Kanca) rc[0], xB = (Kanca) rc[1];
        xA.gonderJson(Json.nesne("t", "m", "i", 0));
        Object[] m0 = rB.poll(8, TimeUnit.SECONDS);
        ok(m0 != null, "ratchet öncesi mesaj iletildi");
        byte[] eskiCerceve = xA.testSonCerceve();          // eski (ratchet öncesi) zincir çerçevesi

        xA.testRatchetZorla();
        xA.gonderJson(Json.nesne("t", "m", "i", 1));       // ratchet çerçevesi + yeni zincir mesajı
        Object[] m1 = rB.poll(8, TimeUnit.SECONDS);
        ok(m1 != null && Json.alSayi(baslikOf(m1), "i", -1) == 1, "ratchet sonrası ilk mesaj çözüldü");
        ok(xA.testRatchet().ratchetSayisi() == 1, "zorla ratchet tetiklendi");

        xA.testHamCerceve(1, eskiCerceve);                  // eski zincirle gelen çerçeve
        xA.gonderJson(Json.nesne("t", "m", "i", 2));       // hemen ardından meşru mesaj
        Object[] m2 = rB.poll(8, TimeUnit.SECONDS);
        ok(m2 != null && Json.alSayi(baslikOf(m2), "i", -1) == 2,
                "eski zincir çerçevesi sessizce düştü, sonraki meşru çerçeve çözüldü");
        ok(xB.hazir(), "eski zincir çerçevesi bağlantıyı kapatmadı (hazir true)");
        ok(rB.poll(300, TimeUnit.MILLISECONDS) == null, "eski zincir çerçevesi teslim edilmedi");
        xA.kapat("bitti");
        xB.kapat("bitti");
        ((ServerSocket) rc[2]).close();

        // ---------------- 6) eşzamanlı ratchet (birim) ----------------
        System.out.println("== Eşzamanlı ratchet");
        byte[] kok = Kripto.rastgele(32);
        java.security.KeyPair ka1 = Kripto.ecUret(), kb1 = Kripto.ecUret();
        Ratchet ra = new Ratchet(kok, ka1, kb1.getPublic().getEncoded());
        Ratchet rb = new Ratchet(kok, kb1, ka1.getPublic().getEncoded());
        Object[] ga = ra.gonder(a.uid, b.uid);
        Object[] gb = rb.gonder(b.uid, a.uid);              // iki taraf da aynı anda ratchet etti
        ok(ga != null && gb != null, "iki taraf da ratchet anahtarı üretti");
        List<Ratchet.Aday> adayB = rb.al(b.uid, a.uid, Kripto.b64c((String) ga[0]));
        List<Ratchet.Aday> adayA = ra.al(a.uid, b.uid, Kripto.b64c((String) gb[0]));
        ok(adayB != null && adayB.size() == 2, "alıcı iki aday zincir üretti (güncel + önceki anahtar)");
        ok(adayA != null && adayA.size() == 2, "karşı taraf da iki aday üretti");
        // her iki yönde de birer aday, gönderenin yeni zinciriyle aynı anahtarı vermeli
        boolean ayniB = zincirEsit(adayB, (byte[]) ga[1]);
        boolean ayniA = zincirEsit(adayA, (byte[]) gb[1]);
        ok(ayniB, "B'nin adaylarından biri A'nın yeni gönderme zinciriyle birebir aynı");
        ok(ayniA, "A'nın adaylarından biri B'nin yeni gönderme zinciriyle birebir aynı");
        ok(Arrays.equals(ra.gonderKok(), rb.gonderKok()) == false,
                "eşzamanlı ratchet'te iki yönün kökleri ayrıştı (beklenen)");

        // ---------------- 7) eşzamanlı ratchet (uçtan uca) ----------------
        System.out.println("== Eşzamanlı ratchet (uçtan uca)");
        BlockingQueue<Object[]> sA = new LinkedBlockingQueue<>(), sB = new LinkedBlockingQueue<>();
        Object[] sc = baglan(a, b, sA, sB, null, null);
        Kanca yA = (Kanca) sc[0], yB = (Kanca) sc[1];
        boolean esz = true;
        for (int tur = 0; tur < 4; tur++) {
            yA.testRatchetZorla();
            yB.testRatchetZorla();
            yA.gonderJson(Json.nesne("t", "m", "i", tur * 2));
            yB.gonderJson(Json.nesne("t", "m", "i", tur * 2 + 1));
            Object[] x1 = sB.poll(8, TimeUnit.SECONDS);
            Object[] x2 = sA.poll(8, TimeUnit.SECONDS);
            if (x1 == null || x2 == null) { esz = false; break; }
            if (Json.alSayi(baslikOf(x1), "i", -1) != tur * 2) esz = false;
            if (Json.alSayi(baslikOf(x2), "i", -1) != tur * 2 + 1) esz = false;
            // ardından karşılıklı birer mesaj daha
            yA.gonderJson(Json.nesne("t", "m", "i", 100 + tur));
            yB.gonderJson(Json.nesne("t", "m", "i", 200 + tur));
            Object[] x3 = sB.poll(8, TimeUnit.SECONDS);
            Object[] x4 = sA.poll(8, TimeUnit.SECONDS);
            if (x3 == null || x4 == null) { esz = false; break; }
            if (Json.alSayi(baslikOf(x3), "i", -1) != 100 + tur) esz = false;
            if (Json.alSayi(baslikOf(x4), "i", -1) != 200 + tur) esz = false;
        }
        ok(esz, "karşılıklı/aynı anda ratchet: 4 turda her iki yön de mesajları çözdü");
        ok(yA.hazir() && yB.hazir(), "eşzamanlı ratchet sonrası bağlantılar hazir");
        yA.kapat("bitti");
        yB.kapat("bitti");
        ((ServerSocket) sc[2]).close();

        // ---------------- 8) bozuk dh: durum değişmez ----------------
        System.out.println("== Bozuk dh");
        BlockingQueue<Object[]> dA = new LinkedBlockingQueue<>(), dB = new LinkedBlockingQueue<>();
        Object[] dc = baglan(a, b, dA, dB, null, null);
        Kanca zA = (Kanca) dc[0], zB = (Kanca) dc[1];
        zA.testRatchetDh(Kripto.b64(Kripto.rastgele(10)));             // çok kısa
        zA.testRatchetDh(Kripto.b64(Kripto.rastgele(300)));            // çok uzun
        zA.testRatchetDh(Kripto.b64(Kripto.rastgele(91)));             // yanlış uzunluk (P-256 SPKI değil)
        zA.testRatchetDh("");                                          // boş
        zA.gonderJson(Json.nesne("t", "m", "i", 7));                   // meşru çerçeve
        Object[] m7 = dB.poll(8, TimeUnit.SECONDS);
        ok(m7 != null && Json.alSayi(baslikOf(m7), "i", -1) == 7,
                "bozuk dh'ler yok sayıldı, sonraki meşru çerçeve çözüldü");
        ok(zB.hazir(), "bozuk dh sonrası bağlantı hazir");
        ok(zB.testRatchet().ratchetSayisi() == 0, "bozuk dh ratchet saymadı (durum değişmedi)");

        // ---------------- 9) sahte büyük sayaç (DoS) ----------------
        System.out.println("== Sahte büyük sayaç");
        long sayac = zB.testAlSayac();
        long t0 = System.nanoTime();
        zA.testHamCerceve(1, Kanca.testSahteGovde(sayac + 60000, 40));
        zA.gonderJson(Json.nesne("t", "m", "i", 8));
        Object[] m8 = dB.poll(8, TimeUnit.SECONDS);
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        ok(m8 != null && Json.alSayi(baslikOf(m8), "i", -1) == 8,
                "sayaç +60000 sahte çerçevesi sessizce düştü, sonraki meşru çerçeve çözüldü");
        ok(ms < 3000, "CPU patlaması yok (geçen süre " + ms + " ms)");
        ok(zB.hazir(), "sahte büyük sayaç bağlantıyı kapatmadı");
        zA.kapat("bitti");
        zB.kapat("bitti");
        ((ServerSocket) dc[2]).close();

        // ---------------- 10) determinizm ----------------
        System.out.println("== Ratchet determinizmi");
        byte[] kok2 = Kripto.rastgele(32);
        java.security.KeyPair ea = Kripto.ecUret(), eb = Kripto.ecUret();
        Ratchet da = new Ratchet(kok2, ea, eb.getPublic().getEncoded());
        Ratchet db = new Ratchet(kok2, eb, ea.getPublic().getEncoded());
        Object[] gda = da.gonder(a.uid, b.uid);
        List<Ratchet.Aday> adayDb = db.al(b.uid, a.uid, Kripto.b64c((String) gda[0]));
        ok(adayDb != null && Arrays.equals(adayDb.get(0).kok, (byte[]) gda[1]),
                "A gönderen / B alan aynı kökü üretti");
        ok(zincirEsit(adayDb, (byte[]) gda[1]), "aynı girdilerle aynı alma zinciri üretildi");
        // Zincir eski davranışı
        Zincir z1 = new Zincir(kok2), z2 = new Zincir(kok2);
        ok(Arrays.equals(z1.sonraki(), z2.sonraki()), "Zincir.sonraki determinist");
        ok(z1.ilerle(5) != null && z1.sayac() == 6, "Zincir.ilerle(5) beklendiği gibi ilerletti");
        ok(z1.ilerle(2) == null, "Zincir.ilerle geriye null");
        ok(z1.ilerle(z1.sayac() + 70000) == null, "Zincir.ilerle 65536 üstü atlama null");
        Zincir z3 = new Zincir(kok2);
        ok(z3.ilerleYumusak(2000) == null, "Zincir.ilerleYumusak 1024 üstü atlama null");
        Zincir z4 = new Zincir(kok2);
        byte[] k5 = z4.denemeAnahtari(5);
        ok(k5 != null && z4.sayac() == 0, "denemeAnahtari zinciri ilerletmez");
        ok(Arrays.equals(k5, new Zincir(kok2).ilerle(5)), "denemeAnahtari doğru anahtarı verir");

        System.out.println();
        System.out.println("SONUC: " + gecen + " gecti, " + kalan + " kaldi");
        if (kalan > 0) System.exit(1);
    }

    /** Aday listesinde verilen kökün zinciriyle aynı ilk mesaj anahtarı var mı? */
    static boolean zincirEsit(List<Ratchet.Aday> adaylar, byte[] beklenenKok) {
        if (adaylar == null) return false;
        byte[] beklenen = new Zincir(beklenenKok).sonraki();
        for (Ratchet.Aday ad : adaylar) {
            if (Arrays.equals(ad.kok, beklenenKok) && Arrays.equals(ad.zincir.sonraki(), beklenen)) {
                return true;
            }
        }
        return false;
    }
}
