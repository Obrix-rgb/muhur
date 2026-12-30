package dev.obrix.muhur;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Size;
import android.view.Surface;
import android.graphics.SurfaceTexture;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Uçtan uca şifreli sesli / görüntülü arama.
 *
 * Sinyalleşme (davet, anahtar, aday adresler) Tor üzerinden şifreli TCP ile yapılır.
 * Ses ve görüntü ise Tor'dan GEÇMEZ: doğrudan internet (UDP, eşten eşe) üzerinden akar,
 * her paket ayrıca AES-256-GCM ile şifrelenir. Arada sunucu/STUN/TURN yoktur.
 */
public final class Arama {
    private static Arama ORNEK;

    public static synchronized Arama al(Context c, Cekirdek cek) {
        if (ORNEK == null) ORNEK = new Arama(c.getApplicationContext(), cek);
        else ORNEK.cek = cek;
        return ORNEK;
    }

    public static boolean var() {
        return ORNEK != null;
    }

    /** Aktif arama durumu: yok | giden | gelen | bagli (MainActivity/OtoKapat için). */
    public static String durumDegeri() {
        Arama a = ORNEK;
        return a == null ? "yok" : a.durum;
    }

    private static final int HIZ = 16000;
    private static final int ORNEK_SAYISI = 320; // 20 ms

    private final Context ctx;
    private Cekirdek cek;

    private volatile String durum = "yok"; // yok | giden | gelen | bagli
    private volatile boolean video;
    private String esUid, esNick, cagriId;
    private byte[] anahtar;
    private Medya medya;
    private volatile boolean calisiyor;
    private volatile boolean mikrofonAcik = true;
    private volatile boolean kameraAcik = true;
    private volatile boolean hoparlorAcik = true;
    private volatile boolean torYedek;
    private volatile long sesSayac, sonSesZaman;
    private volatile long baslangic;
    private Thread gonderParcasi;
    private AudioRecord kayit;
    private AudioTrack calma;

    // ---- gerçek zamanlı H.264 görüntü (MediaCodec) ----
    private volatile boolean karsiAvc;      // karşı taraf H.264 destekliyor mu
    private AvcGonderici avcGonderici;
    private AvcCozucu cozucu;
    private Surface cozucuSurface;
    private int avcYon = -1;
    private int avcGenislik, avcYukseklik;
    private volatile long sonPip = 0;

    // Gelen JPEG kareleri alım iş parçacığında çözülmesin: tek "en son kare" işçisi.
    // Tanı sayaçları (arama ekranında gösterilir): giden/gelen erişim birimi sayısı
    private volatile long gidenAU, gelenAU, gelenJpeg;
    private volatile String yon = "";
    private volatile long gunlukBaslangic, gidenBayt, gelenKayip;

    private final ExecutorService kareHavuzu = Executors.newSingleThreadExecutor();
    private final AtomicReference<byte[]> bekleyenKare = new AtomicReference<>();
    private final AtomicInteger bekleyenYon = new AtomicInteger(0);
    private final AtomicBoolean kareCalisiyor = new AtomicBoolean(false);
    private final Runnable kareCevirici = new Runnable() {
        @Override
        public void run() {
            try {
                while (true) {
                    byte[] j = bekleyenKare.getAndSet(null);
                    if (j == null) {
                        kareCalisiyor.set(false);
                        if (bekleyenKare.get() != null && kareCalisiyor.compareAndSet(false, true)) continue;
                        return;
                    }
                    int yn = bekleyenYon.get();
                    Bitmap bmp = BitmapFactory.decodeByteArray(j, 0, j.length);
                    if (bmp != null) {
                        if (!video) {
                            video = true;
                            olay(durum, "Karşı taraf video gönderiyor");
                        }
                        Goruntu.kare(bmp, yn);
                    }
                }
            } catch (Throwable t) {
                kareCalisiyor.set(false);
            }
        }
    };

    private Arama(Context c, Cekirdek cek) {
        this.ctx = c;
        this.cek = cek;
        Goruntu.yuzeyDinleyiciAyarla(new Goruntu.YuzeyDinleyici() {
            @Override
            public void yuzeyHazir(SurfaceTexture st) {
                // yüzey (TextureView) hazır oldu; çözücü ilk AU geldiğinde kurulur
            }

            @Override
            public void yuzeyGitti() {
            }
        });
    }

    public String durum() {
        return durum;
    }

    public Map<String, Object> ozet() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("durum", durum);
        m.put("uid", esUid);
        m.put("nick", esNick);
        m.put("video", video);
        m.put("mikrofon", mikrofonAcik);
        m.put("kamera", kameraAcik);
        m.put("hoparlor", hoparlorAcik);
        m.put("dogrudan", medya != null && medya.bagli());
        m.put("sure", baslangic == 0 ? 0 : (System.currentTimeMillis() - baslangic) / 1000);
        m.put("giden", gidenAU);
        m.put("gelen", gelenAU);
        m.put("kodlayici", avcGonderici != null);
        m.put("cozucu", cozucu != null);
        m.put("avc", karsiAvc);
        m.put("tor", torYedek);
        m.put("sesGiden", sesSayac);
        if (gunlukBaslangic > 0) {
            long sn = Math.max(1, (System.currentTimeMillis() - gunlukBaslangic) / 1000);
            m.put("kbps", (int) (gidenBayt * 8 / sn / 1000));
            m.put("kayip", gelenKayip);
        }
        return m;
    }

    private void olay(String d, String ek) {
        Map<String, Object> m = ozet();
        m.put("durum", d);
        if (ek != null) m.put("mesaj", ek);
        cek.olay("arama", m);
    }

    // ---------------- arama başlatma ----------------
    public synchronized Map<String, Object> baslat(String sohbetUid, boolean videoIste) {
        if (!"yok".equals(durum)) return Cekirdek.hata("Zaten bir arama var");
        if (cek.ag == null) return Cekirdek.hata("Ağ hazır değil");
        // Yeni arama: önceki aramadan kalan mikrofon/kamera/hoparlör durumu taşınmaz
        mikrofonAcik = true;
        kameraAcik = true;
        hoparlorAcik = true;
        if (!Izinler.mikrofonVar(ctx)) return Cekirdek.hata("MIKROFON_IZNI");
        if (videoIste && !Izinler.kameraVar(ctx)) return Cekirdek.hata("KAMERA_IZNI");
        karsiAvc = false;
        anahtar = Kripto.rastgele(32);
        try {
            medya = new Medya(anahtar, medyaDinleyici);
        } catch (Exception e) {
            return Cekirdek.hata("UDP açılamadı: " + e.getMessage());
        }
        // Dış adresimizi öğren (STUN yalnız adres yansıtır; veri oradan geçmez)
        try {
            medya.stunKesfet(1600);
        } catch (Exception ignored) {
        }
        medya.basla();
        cagriId = UUID.randomUUID().toString();
        esUid = sohbetUid;
        Map<String, Object> arkadas = cek.depo.kisiOku(sohbetUid);
        esNick = arkadas == null ? sohbetUid : String.valueOf(arkadas.get("nick"));
        video = videoIste;
        durum = "giden";
        yon = "giden";
        gidenAU = 0;
        gelenAU = 0;
        gelenJpeg = 0;
        baslangic = 0; // süre ancak arama kabul edilip bağlanınca başlar
        boolean gitti = cek.ag.gonder(sohbetUid, Json.nesne("t", "arama", "id", cagriId,
                "anahtar", Kripto.b64(anahtar), "video", video,
                "adaylar", medya.yerelAdaylar(),
                "avc", true,
                "nick", cek.kimlik.nick, "uid", cek.kimlik.uid));
        if (!gitti) {
            bitir("Bağlantı kurulamadı");
            return Cekirdek.hata("Karşı tarafa ulaşılamadı (Tor hazır mı?)");
        }
        olay("giden", video ? "Görüntülü arıyor…" : "Çalıyor…");
        new Thread(() -> {
            try {
                Thread.sleep(60000);
            } catch (InterruptedException ignored) {
            }
            if ("giden".equals(durum)) bitir("Yanıt yok");
        }).start();
        Map<String, Object> m = Cekirdek.basarili("");
        m.put("cagri", cagriId);
        return m;
    }

    // ---------------- sinyalleşme (Tor üzerinden) ----------------
    public synchronized void sinyal(String uid, String nick, Map<String, Object> m) {
        String t = Json.al(m, "t", "");
        String id = Json.al(m, "id", "");
        switch (t) {
            case "arama": {
                if (id.equals(cagriId)) return; // aynı davet iki kez geldi
                if (!"yok".equals(durum)) {
                    cek.ag.gonder(uid, Json.nesne("t", "arama_red", "id", id, "sebep", "mesgul"));
                    return;
                }
                anahtar = Kripto.b64c(Json.al(m, "anahtar", ""));
                if (anahtar == null || anahtar.length != 32) return;
                cagriId = id;
                esUid = uid;
                esNick = nick == null || nick.isEmpty() ? uid : nick;
                video = Json.alBool(m, "video", false);
                karsiAvc = Json.alBool(m, "avc", false);
                List<String> adaylar = new ArrayList<>();
                for (Object o : Json.alDizi(m, "adaylar")) adaylar.add(String.valueOf(o));
                cekirdekAdaylari = adaylar;
                mikrofonAcik = true;
                kameraAcik = true;
                hoparlorAcik = true;
                durum = "gelen";
                yon = "gelen";
                gidenAU = 0;
                gelenAU = 0;
                gelenJpeg = 0;
                baslangic = 0;
                olay("gelen", esNick + (video ? " görüntülü arıyor" : " arıyor"));
                Bildirim.arama(ctx, esNick, cagriId);
                AramaSesi.cal(ctx);
                break;
            }
            case "arama_kabul": {
                if (!"giden".equals(durum) || !id.equals(cagriId)) return;
                karsiAvc = Json.alBool(m, "avc", false);
                if (medya != null) medya.uzakAdaylar(adayListesi(m));
                durum = "bagli";
                baslangic = System.currentTimeMillis();
                olay("bagli", medya != null && medya.bagli() ? null : "Bağlantı kuruluyor…");
                Bildirim.aramaIptal(ctx);
                aramaBagliBasladi();
                sesiBasla();
                dogrudanBekci();
                break;
            }
            case "arama_red": {
                if (id.equals(cagriId) && !"bagli".equals(durum)) bitir("Reddedildi");
                break;
            }
            case "arama_bitir": {
                if (id.equals(cagriId)) bitir("Karşı taraf kapattı");
                break;
            }
            case "kamera": {
                if (id.equals(cagriId)) olay("bagli", Json.alBool(m, "on", true)
                        ? "Karşı taraf kamerayı açtı" : "Karşı taraf kamerayı kapattı");
                break;
            }
            default:
        }
    }

    private List<String> cekirdekAdaylari = new ArrayList<>();

    private static List<String> adayListesi(Map<String, Object> m) {
        List<String> l = new ArrayList<>();
        for (Object o : Json.alDizi(m, "adaylar")) l.add(String.valueOf(o));
        return l;
    }

    public synchronized Map<String, Object> yanitla(boolean kabul) {
        if (!"gelen".equals(durum)) return Cekirdek.hata("Bekleyen arama yok");
        AramaSesi.dur(ctx);
        if (!kabul) {
            Bildirim.aramaIptal(ctx);
            cek.ag.gonder(esUid, Json.nesne("t", "arama_red", "id", cagriId, "sebep", "red"));
            bitir("Reddedildi");
            return Cekirdek.basarili("");
        }
        if (!Izinler.mikrofonVar(ctx)) return Cekirdek.hata("MIKROFON_IZNI");
        if (video && !Izinler.kameraVar(ctx)) return Cekirdek.hata("KAMERA_IZNI");
        Bildirim.aramaIptal(ctx);
        try {
            medya = new Medya(anahtar, medyaDinleyici);
            medya.uzakAdaylar(cekirdekAdaylari);
            try {
                medya.stunKesfet(1400);
            } catch (Exception ignored) {
            }
            medya.basla();
        } catch (Exception e) {
            cek.ag.gonder(esUid, Json.nesne("t", "arama_red", "id", cagriId, "sebep", "udp"));
            bitir("UDP açılamadı");
            return Cekirdek.hata("UDP açılamadı");
        }
        cek.ag.gonder(esUid, Json.nesne("t", "arama_kabul", "id", cagriId,
                "avc", true,
                "adaylar", medya.yerelAdaylar()));
        durum = "bagli";
        baslangic = System.currentTimeMillis();
        olay("bagli", "Doğrudan bağlantı kuruluyor…");
        aramaBagliBasladi();
        sesiBasla();
        dogrudanBekci();
        return Cekirdek.basarili("");
    }

    /** Arama bağlandı: arka planda da kamerayı/mikrofonu ayakta tutan servis + ekran kilidi. */
    private void aramaBagliBasladi() {
        gunlukBaslangic = System.currentTimeMillis();
        gidenBayt = 0;
        gelenKayip = 0;
        try {
            AramaServisi.baslat(ctx);
        } catch (Throwable ignored) {
        }
        if (video) {
            try {
                MainActivity.ekranAcikTut(true);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Aramanın "bağlı" sayılması için iki cihazın UDP üzerinden birbirine ulaşması gerekir.
     * 20 saniye içinde doğrudan bağlantı kurulamazsa (iki taraf da simetrik NAT arkasında
     * olabilir) aramayı temiz şekilde bitir — kullanıcı boşuna beklemesin.
     */
    private void dogrudanBekci() {
        Thread t = new Thread(() -> {
            long bitis = System.currentTimeMillis() + 20000;
            while (System.currentTimeMillis() < bitis) {
                if (!"bagli".equals(durum)) return;
                Medya m = medya;
                if (m != null && m.bagli()) return;
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    return;
                }
            }
            if ("bagli".equals(durum)) {
                torYedegineGec();
            }
        }, "arama-bekci");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Simetrik NAT: doğrudan UDP kurulamadıysa görüntüyü kapat, sesi Tor üzerinden
     * (düşük kalite, 16 kHz mono PCM paketleri) sürdür. Arada röle sunucusu yok.
     */
    private void torYedegineGec() {
        if (torYedek || !"bagli".equals(durum)) return;
        torYedek = true;
        video = false;
        try {
            if (avcGonderici != null) {
                avcGonderici.durdur();
                avcGonderici = null;
            }
            KameraYuzey.durdur();
            Kamera.durdur();
            Goruntu.kapat();
            if (cozucu != null) {
                cozucu.durdur();
                cozucu = null;
            }
        } catch (Throwable ignored) {
        }
        olay(durum, "Doğrudan bağlantı yok (NAT) — ses Tor üzerinden sürüyor (düşük kalite)");
    }

    /** Karşıdan Tor üzerinden gelen ses paketi (AES'i Ag taşıma katmanı sağlar). */
    public void torSes(String uid, byte[] pcm16) {
        try {
            if (!"bagli".equals(durum) || uid == null || !uid.equals(esUid)) return;
            if (pcm16 == null || pcm16.length == 0) return;
            AudioTrack t = calma;
            if (t != null) t.write(pcm16, 0, pcm16.length, AudioTrack.WRITE_NON_BLOCKING);
        } catch (Throwable ignored) {
        }
    }

    public void mikrofon(boolean acik) {
        mikrofonAcik = acik;
        olay(durum, null);
    }

    /** Hoparlör (true) / kulaklık (false) — ses yönlendirmesini değiştirir. */
    public void hoparlor(boolean acik) {
        hoparlorAcik = acik;
        yonlendir(acik);
        olay(durum, null);
    }

    /**
     * Ses yönlendirmesi: Android 12+ için setCommunicationDevice (hoparlör/kulaklık),
     * eski sürümler için setSpeakerphoneOn. (MODIFY_AUDIO_SETTINGS izni manifest'te.)
     */
    @SuppressWarnings("deprecation")
    private void yonlendir(boolean hoparlor) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            try {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            } catch (Throwable ignored) {
            }
            try {
                am.setSpeakerphoneOn(hoparlor);
            } catch (Throwable ignored) {
            }
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    int istenen = hoparlor ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                            : AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
                    // Kulaklık (kablo ya da Bluetooth) bağlıysa hoparlör hariç onu tercih et
                    if (!hoparlor) {
                        for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                            int t = d.getType();
                            if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                                    || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                                    || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                                    || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                                am.setCommunicationDevice(d);
                                return;
                            }
                        }
                    }
                    AudioDeviceInfo sec = null;
                    for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                        if (d.getType() == istenen) {
                            sec = d;
                            break;
                        }
                    }
                    if (sec != null) am.setCommunicationDevice(sec);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public void kamera(boolean acik) {
        kameraAcik = acik;
        if (acik) kameraBasla();
        else {
            Kamera.durdur();
            KameraYuzey.durdur();
            if (avcGonderici != null) {
                avcGonderici.durdur();
                avcGonderici = null;
            }
        }
        Goruntu.kendiGoster(acik && video && "bagli".equals(durum));
        if (cek.ag != null && esUid != null && cagriId != null) {
            cek.ag.gonder(esUid, Json.nesne("t", "kamera", "id", cagriId, "on", acik));
        }
        olay(durum, acik ? "Kamera açık" : "Kamera kapalı");
    }

    public boolean mikrofonAcik() {
        return mikrofonAcik;
    }

    // ---------------- medya köprüsü ----------------
    private final Medya.Dinleyici medyaDinleyici = new Medya.Dinleyici() {
        @Override
        public void baglandi(String uzakAdres) {
            if ("bagli".equals(durum)) olay("bagli", "Doğrudan bağlantı kuruldu");
        }

        @Override
        public void ses(byte[] pcm16) {
            if (calma != null) {
                try {
                    AudioTrack t = calma;
                    if (t != null) {
                        // bloklamayan yazım: tampon dolarsa bu paketi atla, alım döngüsü durmasın
                        t.write(pcm16, 0, pcm16.length, AudioTrack.WRITE_NON_BLOCKING);
                    }
                } catch (Exception ignored) {
                }
            }
        }

        @Override
        public void kare(byte[] jpeg, int yon) {
            gelenJpeg++;
            // Çözme işi alım döngüsünü bloklamasın; ara kareler düşsün, son kare işlensin.
            bekleyenYon.set(yon);
            bekleyenKare.set(jpeg);
            if (kareCalisiyor.compareAndSet(false, true)) kareHavuzu.execute(kareCevirici);
        }

        @Override
        public void avc(byte[] au, int yon, int w, int h, long seq, boolean idr) {
            gelenAU++;
            if (!"bagli".equals(durum)) return;
            if (!video) {
                video = true;
                olay(durum, "Karşı taraf video gönderiyor");
            }
            if (cozucu == null) {
                if (!cozucuKur(w, h, yon)) return;
            } else if (yon != avcYon || w != avcGenislik || h != avcYukseklik) {
                avcGenislik = w;
                avcYukseklik = h;
                avcYon = yon;
                Goruntu.avcYerlesim(w, h, yon);
            }
            cozucu.au(au, seq, idr);
        }

        @Override
        public void ktrl(int tur) {
            if (tur == Medya.KTRL_IDR) {
                AvcGonderici g = avcGonderici;
                if (g != null) g.idrIste();
            }
        }

        @Override
        public void kapandi() {
        }
    };

    /** H.264 çözücüyü (TextureView yüzeyi) kurar. */
    private boolean cozucuKur(int w, int h, int yon) {
        try {
            SurfaceTexture st = Goruntu.yuzey();
            if (st == null || w <= 0 || h <= 0) return false;
            Goruntu.avcAc();
            Goruntu.avcYerlesim(w, h, yon);
            Surface y = new Surface(st);
            AvcCozucu c = new AvcCozucu(new AvcCozucu.Dinleyici() {
                @Override
                public void idrIste() {
                    Medya m = medya;
                    if (m != null) m.gonderKtrl(Medya.KTRL_IDR);
                }
            });
            if (!c.basla(y, w, h)) {
                String hata = c.sonHata();
                try {
                    y.release();
                } catch (Throwable ignored) {
                }
                olay(durum, hata == null || hata.isEmpty() ? "Video çözücü açılamadı" : hata);
                return false;
            }
            cozucuSurface = y;
            cozucu = c;
            avcYon = yon;
            avcGenislik = w;
            avcYukseklik = h;
            return true;
        } catch (Throwable t) {
            olay(durum, "Video çözücü kurulamadı: " + t.getMessage());
            return false;
        }
    }

    /** H.264 bant genişliği (bit/sn): 720p30 ≈ 1,3 Mbit/s, çözünürlük ve fps'e göre ölçeklenir. */
    private static int bitrateSec(int w, int h, int fps) {
        long temel = 1_300_000L * ((long) w * h) / (1280L * 720) * fps / 30;
        if (temel < 400_000) temel = 400_000;
        if (temel > 2_500_000) temel = 2_500_000;
        return (int) temel;
    }

    // ---------------- ses ----------------
    private void sesiBasla() {
        if (baslangic == 0) baslangic = System.currentTimeMillis();
        calisiyor = true;
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        try {
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        } catch (Throwable ignored) {
        }
        yonlendir(hoparlorAcik);
        int tampon = AudioRecord.getMinBufferSize(HIZ, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        int boyut = Math.max(tampon, ORNEK_SAYISI * 2 * 4);
        try {
            AudioRecord aday = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, HIZ,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, boyut);
            if (aday.getState() != AudioRecord.STATE_INITIALIZED) {
                try {
                    aday.release();
                } catch (Exception ignored) {
                }
                aday = new AudioRecord(MediaRecorder.AudioSource.MIC, HIZ,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, boyut);
            }
            kayit = aday;
            kayit.startRecording();
        } catch (Exception e) {
            bitir("Mikrofon açılamadı");
            return;
        }
        // Çalma: USAGE_VOICE_COMMUNICATION → hoparlör/kulaklık yönlendirmesine uyar.
        try {
            calma = sesCikisKur();
            calma.play();
        } catch (Throwable e) {
            try {
                calma = new AudioTrack(AudioManager.STREAM_MUSIC, HIZ,
                        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(tampon, ORNEK_SAYISI * 2 * 6), AudioTrack.MODE_STREAM);
                calma.play();
            } catch (Exception e2) {
                bitir("Hoparlör açılamadı");
                return;
            }
        }
        // Track kurulduktan sonra yönlendirmeyi tazele (bazı cihazlar mod değişiminde sıfırlar)
        yonlendir(hoparlorAcik);
        gonderParcasi = new Thread(this::sesGonderDongusu, "arama-ses");
        gonderParcasi.setDaemon(true);
        gonderParcasi.start();
        if (video) {
            // Görüntülü arama bağlandı: büyük ekran (karşı taraf) + küçük pencere (biz)
            Goruntu.ac();
            Goruntu.kendiGoster(kameraAcik);
        }
        if (video && kameraAcik) kameraBasla();
        if (video) videoIzle();
    }

    /**
     * Görüntü sağlığı izleyicisi: H.264 kare üretilmiyorsa (kodlayıcı/oturum sorunu) bir kez
     * JPEG yoluna düşer; karşı taraf hiç görüntü göndermiyorsa durumu ekrana yazar.
     */
    private volatile boolean videoIzleCalisiyor;

    private void videoIzle() {
        if (videoIzleCalisiyor) return;
        videoIzleCalisiyor = true;
        Thread t = new Thread(() -> {
            long bas = System.currentTimeMillis();
            boolean jpegGecti = false;
            boolean uyariVerildi = false;
            long sonAU = gidenAU;
            long sonAUZaman = System.currentTimeMillis();
            try {
                while (calisiyor && "bagli".equals(durum)) {
                    Thread.sleep(500);
                    if (!video || !kameraAcik) {
                        bas = System.currentTimeMillis();
                        sonAU = gidenAU;
                        sonAUZaman = System.currentTimeMillis();
                        continue;
                    }
                    long gecen = System.currentTimeMillis() - bas;
                    if (gidenAU != sonAU) {
                        sonAU = gidenAU;
                        sonAUZaman = System.currentTimeMillis();
                    } else if (!jpegGecti && avcGonderici != null
                            && System.currentTimeMillis() - sonAUZaman > 5000) {
                        // Kamera/ kodlayıcı akışı durdu (ör. sistem kamerayı geri aldı):
                        // temiz kapat ve yeniden başlat — görüntü donuk kalmasın.
                        sonAUZaman = System.currentTimeMillis();
                        olay(durum, "Görüntü durdu — kendiliğinden yeniden başlatılıyor…");
                        try { avcGonderici.durdur(); } catch (Throwable ignored) {}
                        avcGonderici = null;
                        try { KameraYuzey.durdur(); } catch (Throwable ignored) {}
                        try { Thread.sleep(400); } catch (InterruptedException e) { return; }
                        if (!calisiyor || !"bagli".equals(durum) || !video || !kameraAcik) return;
                        if (!avcKameraBasla()) {
                            jpegGecti = true;
                            jpegKameraBasla();
                        }
                        continue;
                    }
                    if (avcGonderici != null && gidenAU == 0 && gecen > 3500) {
                        // H.264 kare üretmedi → temiz kapat, JPEG yoluna geç
                        String hata = KameraYuzey.sonHata();
                        try { avcGonderici.durdur(); } catch (Throwable ignored) {}
                        avcGonderici = null;
                        try { KameraYuzey.durdur(); } catch (Throwable ignored) {}
                        try { Thread.sleep(700); } catch (InterruptedException e) { return; }
                        if (!calisiyor || !"bagli".equals(durum)) return;
                        jpegGecti = true;
                        bas = System.currentTimeMillis();
                        olay(durum, (hata == null || hata.isEmpty() ? "H.264 kurulamadı" : hata)
                                + " — JPEG'e geçildi");
                        jpegKameraBasla();
                        continue;
                    }
                    if (jpegGecti && Kamera.kareSayisi() == 0 && gecen > 4000 && !uyariVerildi) {
                        uyariVerildi = true;
                        String h = Kamera.sonHata();
                        olay(durum, h != null && !h.isEmpty() ? h : "Kamera görüntü üretmiyor");
                    }
                    if (!uyariVerildi && gecen > 6000 && gelenAU == 0 && gelenJpeg == 0) {
                        uyariVerildi = true;
                        olay(durum, "Karşı taraf görüntü göndermiyor");
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                videoIzleCalisiyor = false;
            }
        }, "arama-video-izle");
        t.setDaemon(true);
        t.start();
    }

    private AudioTrack sesCikisKur() {
        int tampon = Math.max(AudioTrack.getMinBufferSize(HIZ, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT), ORNEK_SAYISI * 2 * 8);
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        AudioFormat af = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(HIZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build();
        return new AudioTrack.Builder()
                .setAudioAttributes(aa)
                .setAudioFormat(af)
                .setBufferSizeInBytes(tampon)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
    }

    // Kare gönderimi kamera geri çağrısını bekletmesin: ayrı iş parçacığı en son kareyi yollar.
    private final AtomicReference<byte[]> gonderilecekKare = new AtomicReference<>();
    private final AtomicInteger gonderilecekYon = new AtomicInteger(0);
    private volatile boolean kareGonderimCalisiyor;

    private void kareGonderiminiBaslat() {
        if (kareGonderimCalisiyor) return;
        kareGonderimCalisiyor = true;
        Thread t = new Thread(() -> {
            while (calisiyor) {
                byte[] j = gonderilecekKare.getAndSet(null);
                if (j == null) {
                    try {
                        Thread.sleep(3);
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
                int y = gonderilecekYon.get();
                Medya m = medya;
                if (m != null) m.gonderKare(j, y);
            }
        }, "arama-kare-gonder");
        t.setDaemon(true);
        t.start();
    }

    /** Ayarlardan seçilen görüntülü arama çözünürlüğü/kare hızı (1080p/720p/480p · 60/30). */
    private void videoAyariUygula() {
        String c = "720";
        String f = "30";
        try {
            if (cek != null && cek.depo != null) {
                c = cek.depo.ayar("video_cozunurluk", "720");
                f = cek.depo.ayar("video_fps", "30");
            }
        } catch (Throwable ignored) {
        }
        int w = 1280, h = 720;
        if ("1080".equals(c)) { w = 1920; h = 1080; }
        else if ("480".equals(c)) { w = 854; h = 480; }
        int fps = "60".equals(f) ? 60 : 30;
        Kamera.hedefAyarla(w, h, fps);
    }

    private void kameraBasla() {
        if (!video || !kameraAcik || !Izinler.kameraVar(ctx)) return;
        videoAyariUygula();
        if (karsiAvc && avcKameraBasla()) return;
        jpegKameraBasla();
    }

    /** Gerçek zamanlı H.264: kamera → MediaCodec Surface → UDP erişim birimleri. */
    private boolean avcKameraBasla() {
        try {
            int hw = Kamera.hedefGenislik();
            int hh = Kamera.hedefYukseklik();
            int fps = Kamera.hedefFps();
            Size sz = KameraYuzey.boyutSec(ctx, hw, hh);
            if (sz == null) return false;
            // Kodlayıcının desteklediği en iyi boyut/kare hızı (1080p60 yoksa 720p30 gibi)
            int[] u = AvcGonderici.uygunHedef(sz.getWidth(), sz.getHeight(), fps);
            if (u == null) return false;
            if (u[0] != sz.getWidth() || u[1] != sz.getHeight()) {
                Size sz2 = KameraYuzey.boyutSec(ctx, u[0], u[1]);
                if (sz2 != null) sz = sz2;
            }
            fps = u[2];
            final int w = sz.getWidth();
            final int h = sz.getHeight();
            final int fFps = fps;
            final int bitrate = bitrateSec(w, h, fFps);
            AvcGonderici g = new AvcGonderici(new AvcGonderici.Dinleyici() {
                @Override
                public void au(byte[] veri, boolean idr, long seq) {
                    Medya m = medya;
                    if (m != null && calisiyor) {
                        m.gonderAvc(veri, KameraYuzey.yonDerece(), w, h, seq, idr);
                        gidenAU++;
                    }
                }

                @Override
                public void hata(String mesaj) {
                    olay(durum, mesaj);
                }
            });
            Surface yuzey = g.basla(w, h, fFps, bitrate);
            if (yuzey == null) {
                String hata = g.sonHata();
                g.durdur();
                olay(durum, hata == null || hata.isEmpty() ? "Kodlayıcı açılamadı" : hata);
                return false;
            }
            avcGonderici = g;
            KameraYuzey.basla(ctx, yuzey, w, h, fFps, new KameraYuzey.PipDinleyici() {
                @Override
                public void kare(byte[] jpeg, int yon) {
                    long simdi = System.currentTimeMillis();
                    if (simdi - sonPip < 220) return;
                    sonPip = simdi;
                    Bitmap kb = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                    if (kb != null) Goruntu.kendiKare(kb, yon);
                }
            });
            return true;
        } catch (Throwable t) {
            olay(durum, "Görüntü kodlayıcı başlatılamadı: " + t.getMessage());
            avcGonderici = null;
            return false;
        }
    }

    /** Yedek yol: JPEG kareleri (H.264 kurulamazsa). */
    private void jpegKameraBasla() {
        kareGonderiminiBaslat();
        Kamera.basla(ctx, new Kamera.KareDinleyici() {
            @Override
            public void kare(byte[] jpeg, int yon) {
                // Gönderim ayrı iş parçacığında; ara kareler düşsün, en son kare gitsin.
                gonderilecekYon.set(yon);
                gonderilecekKare.set(jpeg);
                // Kendi kameramızı küçük pencerede göster (kare çözme ~8 fps'e sınırlı)
                long simdi = System.currentTimeMillis();
                if (simdi - sonPip < 120) return;
                sonPip = simdi;
                Bitmap kb = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                if (kb != null) Goruntu.kendiKare(kb, yon);
            }
        });
        // Kamera açılamadıysa ya da önizleme hiç kare üretmiyorsa kullanıcı sessizce
        // "görüntü yok" görmesin: nedeni yaz. (Camera2 oturumu birkaç saniye sürebilir,
        // bu yüzden 4 kez denenir.)
        new Thread(() -> {
            for (int i = 0; i < 4; i++) {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    return;
                }
                if (!"bagli".equals(durum) || !video || !kameraAcik) return;
                if (Kamera.kareSayisi() > 0) return; // kareler geliyor
                String h = Kamera.sonHata();
                boolean bitti = h != null && !h.isEmpty();
                if (bitti) {
                    olay(durum, h);
                    return;
                }
                if (i == 3) {
                    olay(durum, Kamera.acik()
                            ? "Kamera açık ama görüntü üretemiyor"
                            : "Kamera açılamadı (yanıt yok)");
                }
            }
        }, "arama-kamera-den").start();
    }

    private void sesGonderDongusu() {
        short[] tampon = new short[ORNEK_SAYISI];
        byte[] sessiz = new byte[ORNEK_SAYISI * 2];
        while (calisiyor) {
            int okunan = 0;
            if (mikrofonAcik && kayit != null) {
                try {
                    okunan = kayit.read(tampon, 0, ORNEK_SAYISI);
                } catch (Exception e) {
                    okunan = 0;
                }
            }
            byte[] ham;
            if (okunan <= 0) {
                ham = sessiz;
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    return;
                }
            } else {
                ham = new byte[okunan * 2];
                for (int i = 0; i < okunan; i++) {
                    ham[i * 2] = (byte) (tampon[i] & 0xFF);
                    ham[i * 2 + 1] = (byte) ((tampon[i] >> 8) & 0xFF);
                }
            }
            sesSayac++;
            if (torYedek) {
                try {
                    if (cek.ag != null && esUid != null) {
                        cek.ag.gonderIkili(esUid, Json.nesne("t", "tses", "id", cagriId), ham);
                    }
                } catch (Throwable ignored) {
                }
            } else {
                Medya m = medya;
                if (m != null) m.gonderSes(ham);
            }
            gidenBayt += ham.length;
        }
    }

    // ---------------- bitirme ----------------
    public synchronized void bitir(String sebep) {
        boolean vardi = !"yok".equals(durum);
        String sonDurum = durum;
        // Arama geçmişi kaydı (bağlıysa süre, değilse sonuç)
        if (vardi && esUid != null) {
            try {
                long saniye = baslangic == 0 ? 0 : (System.currentTimeMillis() - baslangic) / 1000;
                String sonuc;
                if ("bagli".equals(sonDurum)) sonuc = "tamamlandi";
                else if (sebep != null && sebep.contains("Reddedildi")) sonuc = "reddedildi";
                else if ("gelen".equals(yon)) sonuc = "cevapsiz";
                else sonuc = (sebep != null && sebep.contains("Yanıt yok")) ? "cevapsiz" : "iptal";
                cek.depo.aramaEkle(esUid, esNick, video, yon, sonuc, saniye);
            } catch (Throwable ignored) {
            }
        }
        durum = "yok";
        calisiyor = false;
        if (vardi && cek.ag != null && esUid != null && cagriId != null) {
            cek.ag.gonder(esUid, Json.nesne("t", "arama_bitir", "id", cagriId));
        }
        try {
            if (kayit != null) {
                kayit.stop();
                kayit.release();
            }
        } catch (Exception ignored) {
        }
        try {
            if (calma != null) {
                calma.stop();
                calma.release();
            }
        } catch (Exception ignored) {
        }
        kayit = null;
        calma = null;
        gonderilecekKare.set(null);
        kareGonderimCalisiyor = false;
        bekleyenKare.set(null);
        if (avcGonderici != null) {
            avcGonderici.durdur();
            avcGonderici = null;
        }
        KameraYuzey.durdur();
        if (cozucu != null) {
            cozucu.durdur();
            cozucu = null;
        }
        try {
            if (cozucuSurface != null) cozucuSurface.release();
        } catch (Throwable ignored) {
        }
        cozucuSurface = null;
        avcYon = -1;
        avcGenislik = 0;
        avcYukseklik = 0;
        karsiAvc = false;
        torYedek = false;
        gunlukBaslangic = 0;
        gidenBayt = 0;
        gelenKayip = 0;
        Kamera.durdur();
        Goruntu.kapat();
        if (medya != null) {
            try {
                medya.durdur();
            } catch (Exception ignored) {
            }
        }
        medya = null;
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    am.clearCommunicationDevice();
                } catch (Throwable ignored) {
                }
            }
            am.setMode(AudioManager.MODE_NORMAL);
            am.setSpeakerphoneOn(false);
        } catch (Exception ignored) {
        }
        Bildirim.aramaIptal(ctx);
        AramaSesi.dur(ctx);
        try {
            AramaServisi.durdur(ctx);
        } catch (Throwable ignored) {
        }
        try {
            MainActivity.ekranAcikTut(false);
        } catch (Throwable ignored) {
        }
        if (vardi) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("durum", "bitti");
            m.put("mesaj", sebep);
            m.put("sure", baslangic == 0 ? 0 : (System.currentTimeMillis() - baslangic) / 1000);
            cek.olay("arama", m);
        }
        baslangic = 0;
        esUid = null;
        cagriId = null;
        video = false;
        mikrofonAcik = true;
        kameraAcik = true;
        hoparlorAcik = true;
        cekirdekAdaylari = new ArrayList<>();
        // Uygulama arka plandaysa ve arama yüzünden sayaç durdurulduysa yeniden başlat
        try {
            if (MainActivity.arkaPlandaMi()) OtoKapat.planla(ctx);
        } catch (Throwable ignored) {
        }
    }
}
