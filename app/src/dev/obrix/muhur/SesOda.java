package dev.obrix.muhur;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Çok katılımcılı sesli oda (mesh): her üye diğer her üyeyle ayrı, uçtan uca şifreli
 * UDP kanalı kurar (Medya). Sunucu / TURN yok; sinyalleşme Tor üzerinden.
 *
 *  - Odayı başlatan kişi rastgele 32 baytlık oda anahtarı üretir ve davetle dağıtır.
 *  - Her çift (A,B) için anahtar = HMAC(odaAnahtarı, "oda|" + sıralı uid'ler) → 32 bayt.
 *  - Ses: 16 kHz mono PCM, 20 ms paketler; her eşe ayrı ayrı şifreli paket gider.
 *  - Gelen sesler tek AudioTrack'e yazılır (doğal karışım).
 */
public final class SesOda {
    private static SesOda ORNEK;

    public static synchronized SesOda al(Context c, Cekirdek cek) {
        if (ORNEK == null) ORNEK = new SesOda(c.getApplicationContext(), cek);
        else ORNEK.cek = cek;
        return ORNEK;
    }

    public static boolean var() {
        return ORNEK != null;
    }

    private static final int HIZ = 16000;
    private static final int ORNEK_SAYISI = 320; // 20 ms

    private final Context ctx;
    private Cekirdek cek;

    private volatile String gid = "";
    private volatile String oda = "";
    private volatile String odaAdi = "";
    private volatile byte[] odaAnahtar;
    private volatile boolean calisiyor;
    private volatile boolean mikrofonAcik = true;

    private final Map<String, Es> esler = new ConcurrentHashMap<>();
    private final Map<String, String> nickler = new ConcurrentHashMap<>();

    private AudioRecord kayit;
    private AudioTrack calma;
    private Thread gonderParcasi;
    private Thread izleyici;

    // bekleyen davet (kullanıcı "Katıl"a basınca kullanılır)
    private volatile Map<String, Object> bekleyenDavet;

    private static final class Es {
        String uid;
        String nick;
        Medya medya;
        volatile boolean bagli;
    }

    private SesOda(Context c, Cekirdek cek) {
        this.ctx = c;
        this.cek = cek;
    }

    public boolean aktif() {
        return calisiyor;
    }

    public String odaGrubu() {
        return gid;
    }

    public Map<String, Object> ozet() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("aktif", calisiyor);
        m.put("gid", gid);
        m.put("oda", oda);
        m.put("ad", odaAdi);
        m.put("mikrofon", mikrofonAcik);
        List<Object> l = new ArrayList<>();
        if (calisiyor) {
            Map<String, Object> ben = new LinkedHashMap<>();
            ben.put("uid", cek.benimUid());
            ben.put("nick", cek.benimNick());
            ben.put("ben", true);
            ben.put("bagli", true);
            l.add(ben);
            for (Es e : esler.values()) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("uid", e.uid);
                x.put("nick", e.nick);
                x.put("ben", false);
                x.put("bagli", e.bagli);
                l.add(x);
            }
        }
        m.put("uyeler", l);
        m.put("davet", bekleyenDavet);
        return m;
    }

    private void olay(String durum, String mesaj) {
        Map<String, Object> m = ozet();
        m.put("durum", durum);
        if (mesaj != null) m.put("mesaj", mesaj);
        cek.olay("oda", m);
    }

    // ---------------- oda başlatma ----------------
    public synchronized Map<String, Object> baslat(String grupId) {
        if (calisiyor) return Cekirdek.hata("Zaten bir sesli odadasın");
        if (grupId == null || grupId.isEmpty()) return Cekirdek.hata("Grup yok");
        if (!Izinler.mikrofonVar(ctx)) return Cekirdek.hata("MIKROFON_IZNI");
        gid = grupId;
        odaAdi = cek.grupAdi(grupId);
        oda = UUID.randomUUID().toString().substring(0, 8);
        odaAnahtar = Kripto.rastgele(32);
        mikrofonAcik = true;
        esler.clear();
        nickler.clear();
        if (!sesiBasla()) return Cekirdek.hata("Ses açılamadı");
        calisiyor = true;
        sesDongusuBaslat();
        bekleyenDavet = null;
        // grubun diğer üyelerine davet
        List<String> uyeler = cek.grupUyeUidlari(grupId);
        for (String uid : uyeler) {
            if (uid.equals(cek.benimUid())) continue;
            if (cek.ag == null) break;
            cek.ag.gonder(uid, Json.nesne("t", "oda_davet", "oda", oda, "gid", gid,
                    "ad", odaAdi, "anahtar", Kripto.b64(odaAnahtar),
                    "uid", cek.benimUid(), "nick", cek.benimNick()));
        }
        olay("basladi", "Sesli oda açıldı");
        return Cekirdek.basarili("Sesli oda açıldı");
    }

    /** Bekleyen daveti kabul et (davet edilen tarafta). */
    public synchronized Map<String, Object> katil() {
        if (calisiyor) return Cekirdek.hata("Zaten bir sesli odadasın");
        Map<String, Object> d = bekleyenDavet;
        if (d == null) return Cekirdek.hata("Bekleyen davet yok");
        if (!Izinler.mikrofonVar(ctx)) return Cekirdek.hata("MIKROFON_IZNI");
        byte[] an = Kripto.b64c(Json.al(d, "anahtar", ""));
        if (an == null || an.length != 32) return Cekirdek.hata("Davet bozuk");
        gid = Json.al(d, "gid", "");
        oda = Json.al(d, "oda", "");
        odaAdi = Json.al(d, "ad", "Grup");
        odaAnahtar = an;
        mikrofonAcik = true;
        esler.clear();
        nickler.clear();
        if (!sesiBasla()) return Cekirdek.hata("Ses açılamadı");
        calisiyor = true;
        sesDongusuBaslat();
        String host = Json.al(d, "uid", "");
        String hostNick = Json.al(d, "nick", host);
        Es e = esKur(host, hostNick, null);
        if (e != null && cek.ag != null) {
            cek.ag.gonder(host, Json.nesne("t", "oda_katil", "oda", oda, "uid", cek.benimUid(),
                    "nick", cek.benimNick(), "anahtar", Kripto.b64(odaAnahtar),
                    "adaylar", e.medya == null ? new ArrayList<>() : e.medya.yerelAdaylar()));
        }
        bekleyenDavet = null;
        olay("katildi", "Sesli odaya katıldın");
        return Cekirdek.basarili("Sesli odaya katıldın");
    }

    public synchronized void ayril(String sebep) {
        if (!calisiyor && esler.isEmpty()) return;
        String ben = cek.benimUid();
        if (cek.ag != null) {
            for (Es e : esler.values()) {
                cek.ag.gonder(e.uid, Json.nesne("t", "oda_ayril", "oda", oda, "uid", ben));
            }
        }
        kapat();
        olay("ayrildi", sebep == null ? "Sesli odadan ayrıldın" : sebep);
    }

    public void davetReddet() {
        bekleyenDavet = null;
        olay("davet-yok", null);
    }

    public void mikrofon(boolean acik) {
        mikrofonAcik = acik;
        olay("mikrofon", null);
    }

    public void hoparlor(boolean acik) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            am.setMode(acik ? AudioManager.MODE_IN_COMMUNICATION : AudioManager.MODE_IN_COMMUNICATION);
            try {
                am.setSpeakerphoneOn(acik);
            } catch (Throwable ignored) {
            }
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    int istenen = acik ? android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                            : android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
                    for (android.media.AudioDeviceInfo dd : am.getAvailableCommunicationDevices()) {
                        if (dd.getType() == istenen) {
                            am.setCommunicationDevice(dd);
                            break;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        olay("hoparlor", null);
    }

    // ---------------- sinyalleşme ----------------
    public void sinyal(String uid, String nick, Map<String, Object> m) {
        String t = Json.al(m, "t", "");
        String o = Json.al(m, "oda", "");
        switch (t) {
            case "oda_davet": {
                if (calisiyor) {
                    // Aynı odadaysa yok say; farklı odada isek "mesgul" de
                    if (!oda.equals(o) && cek.ag != null) {
                        cek.ag.gonder(uid, Json.nesne("t", "oda_ayril", "oda", o, "uid", cek.benimUid()));
                    }
                    return;
                }
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("oda", o);
                d.put("gid", Json.al(m, "gid", ""));
                d.put("ad", Json.al(m, "ad", "Grup"));
                d.put("anahtar", Json.al(m, "anahtar", ""));
                d.put("uid", uid);
                d.put("nick", nick == null ? uid : nick);
                bekleyenDavet = d;
                olay("davet", (nick == null ? uid : nick) + " seni sesli odaya çağırıyor");
                return;
            }
            case "oda_katil": {
                if (!calisiyor || !oda.equals(o)) return;
                String xuid = Json.al(m, "uid", uid);
                String xnick = Json.al(m, "nick", xuid);
                byte[] an = Kripto.b64c(Json.al(m, "anahtar", ""));
                if (an == null || an.length != 32) an = odaAnahtar;
                List<String> aday = new ArrayList<>();
                for (Object x : Json.alDizi(m, "adaylar")) aday.add(String.valueOf(x));
                Es es = esKur(xuid, xnick, aday);
                if (es == null) return;
                // yeni üyeye kendi adaylarımızı gönder
                if (cek.ag != null) {
                    cek.ag.gonder(xuid, Json.nesne("t", "oda_uye", "oda", oda,
                            "adaylar", es.medya == null ? new ArrayList<>() : es.medya.yerelAdaylar()));
                }
                // diğer üyelere yeni üyeyi haber ver (onlar da kendi aralarında kanal kursun)
                for (Es e : esler.values()) {
                    if (e.uid.equals(xuid)) continue;
                    if (cek.ag == null) break;
                    cek.ag.gonder(e.uid, Json.nesne("t", "oda_katil", "oda", oda,
                            "uid", xuid, "nick", xnick, "anahtar", Kripto.b64(odaAnahtar),
                            "adaylar", aday));
                }
                olay("uye", xnick + " odaya katıldı");
                return;
            }
            case "oda_uye": {
                if (!calisiyor || !oda.equals(o)) return;
                List<String> aday = new ArrayList<>();
                for (Object x : Json.alDizi(m, "adaylar")) aday.add(String.valueOf(x));
                Es es = esler.get(uid);
                if (es == null) es = esKur(uid, nick == null ? uid : nick, aday);
                else if (es.medya != null) es.medya.uzakAdaylar(aday);
                return;
            }
            case "oda_ayril": {
                String xuid = Json.al(m, "uid", uid);
                Es es = esler.remove(xuid);
                if (es != null && es.medya != null) {
                    try {
                        es.medya.durdur();
                    } catch (Throwable ignored) {
                    }
                }
                if (calisiyor) olay("uye", (nick == null ? xuid : nick) + " odadan ayrıldı");
                return;
            }
            case "oda_kapali": {
                if (calisiyor && oda.equals(o)) {
                    kapat();
                    olay("kapandi", "Oda kapandı");
                }
                return;
            }
            default:
        }
    }

    /** Bir eş için UDP kanalı kurar (anahtar çift bazlı türetilir). */
    private Es esKur(String uid, String nick, List<String> adaylar) {
        if (uid == null || uid.isEmpty() || uid.equals(cek.benimUid())) return null;
        synchronized (esler) {
            Es var = esler.get(uid);
            if (var != null) {
                if (adaylar != null && var.medya != null) var.medya.uzakAdaylar(adaylar);
                return var;
            }
            try {
                byte[] an = ciftAnahtar(uid);
                final String fu = uid;
                final String fn = nick == null ? uid : nick;
                Medya md = new Medya(an, new Medya.Dinleyici() {
                    @Override
                    public void baglandi(String uzakAdres) {
                        Es e = esler.get(fu);
                        if (e != null) e.bagli = true;
                        olay("uye", null);
                    }

                    @Override
                    public void ses(byte[] pcm16) {
                        calmaYaz(pcm16);
                    }

                    @Override
                    public void kare(byte[] jpeg, int yon) {
                    }

                    @Override
                    public void avc(byte[] au, int yon, int w, int h, long seq, boolean idr) {
                    }

                    @Override
                    public void ktrl(int tur) {
                    }

                    @Override
                    public void kapandi() {
                    }
                });
                Es e = new Es();
                e.uid = uid;
                e.nick = fn;
                e.medya = md;
                if (adaylar != null) md.uzakAdaylar(adaylar);
                md.basla();
                esler.put(uid, e);
                nickler.put(uid, fn);
                return e;
            } catch (Exception ex) {
                return null;
            }
        }
    }

    /**
     * Çift başına oturum anahtarı. Oda anahtarı tek başına yetmesin diye iki tarafın KİMLİK
     * anahtarları arasındaki ECDH de karıştırılır:  HKDF(ECDH(kimlikA, kimlikB), tuz = odaAnahtarı).
     * Böylece oda anahtarını bilen bir üye, başka iki üyenin (A↔B) trafiğini çözemez/taklit edemez.
     * Karşı tarafın açık anahtarı yoksa (eski kayıt) oda anahtarına geri düşülür.
     */
    private byte[] ciftAnahtar(String digerUid) {
        String a = cek.benimUid();
        String b = digerUid;
        if (a.compareTo(b) > 0) {
            String t = a;
            a = b;
            b = t;
        }
        String bilgi = "oda|" + a + "|" + b;
        try {
            Map<String, Object> k = cek.depo.kisiOku(digerUid);
            if (k != null && cek.kimlik != null) {
                byte[] pb = Kripto.b64c(String.valueOf(k.get("pub")));
                if (pb != null && pb.length > 0 && Kripto.uid(pb).equals(digerUid)) {
                    byte[] ortak = cek.kimlik.ortakSir(pb);
                    return Kripto.hkdf(ortak, odaAnahtar, bilgi, 32);
                }
            }
        } catch (Throwable ignored) {
        }
        return Kripto.hmac(odaAnahtar, bilgi);
    }

    // ---------------- ses ----------------
    private boolean sesiBasla() {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                try {
                    am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    am.setSpeakerphoneOn(true);
                } catch (Throwable ignored) {
                }
            }
            int tampon = Math.max(AudioRecord.getMinBufferSize(HIZ, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT), ORNEK_SAYISI * 2 * 4);
            AudioRecord aday;
            try {
                aday = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, HIZ,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, tampon);
            } catch (Throwable t) {
                aday = null;
            }
            if (aday == null || aday.getState() != AudioRecord.STATE_INITIALIZED) {
                try {
                    if (aday != null) aday.release();
                } catch (Throwable ignored) {
                }
                aday = new AudioRecord(MediaRecorder.AudioSource.MIC, HIZ,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, tampon);
            }
            kayit = aday;
            kayit.startRecording();
            calma = sesCikisKur();
            calma.play();
            return true;
        } catch (Throwable t) {
            try {
                if (kayit != null) kayit.release();
            } catch (Throwable ignored) {
            }
            kayit = null;
            try {
                if (calma != null) calma.release();
            } catch (Throwable ignored) {
            }
            calma = null;
            return false;
        }
    }

    private AudioTrack sesCikisKur() {
        int tampon = Math.max(AudioTrack.getMinBufferSize(HIZ, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT), ORNEK_SAYISI * 2 * 10);
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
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

    private void calmaYaz(byte[] pcm) {
        AudioTrack t = calma;
        if (t == null || pcm == null) return;
        try {
            t.write(pcm, 0, pcm.length, AudioTrack.WRITE_NON_BLOCKING);
        } catch (Throwable ignored) {
        }
    }

    private void sesDongusuBaslat() {
        try {
            if (gonderParcasi != null && gonderParcasi.isAlive()) return;
        } catch (Throwable ignored) {
        }
        gonderParcasi = new Thread(this::gonderDongusu, "oda-ses");
        gonderParcasi.setDaemon(true);
        gonderParcasi.start();
    }

    private void gonderDongusu() {
        short[] tampon = new short[ORNEK_SAYISI];
        byte[] sessiz = new byte[ORNEK_SAYISI * 2];
        while (calisiyor) {
            int okunan = 0;
            if (mikrofonAcik && kayit != null) {
                try {
                    okunan = kayit.read(tampon, 0, ORNEK_SAYISI);
                } catch (Throwable t) {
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
            for (Es e : esler.values()) {
                try {
                    if (e.medya != null) e.medya.gonderSes(ham);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void kapat() {
        calisiyor = false;
        try {
            if (kayit != null) {
                kayit.stop();
                kayit.release();
            }
        } catch (Throwable ignored) {
        }
        kayit = null;
        try {
            if (calma != null) {
                calma.stop();
                calma.release();
            }
        } catch (Throwable ignored) {
        }
        calma = null;
        synchronized (esler) {
            for (Es e : esler.values()) {
                try {
                    if (e.medya != null) e.medya.durdur();
                } catch (Throwable ignored) {
                }
            }
            esler.clear();
        }
        gid = "";
        oda = "";
        odaAnahtar = null;
        odaAdi = "";
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        am.clearCommunicationDevice();
                    } catch (Throwable ignored) {
                    }
                }
                am.setMode(AudioManager.MODE_NORMAL);
                am.setSpeakerphoneOn(false);
            }
        } catch (Throwable ignored) {
        }
    }
}
