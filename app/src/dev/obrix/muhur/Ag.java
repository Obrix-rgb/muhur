package dev.obrix.muhur;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Taşıma katmanı — yalnız internet (Tor .onion) üzerinden.
 * Yerel ağ keşfi YOKTUR: her cihaz kendi onion adresini dinler, diğerleri
 * davet kodundan öğrendiği onion adresine SOCKS5 (Tor) üzerinden bağlanır.
 * Arada sunucu, aktarıcı ya da sinyal servisi yoktur.
 */
public final class Ag {
    public static final int TCP_PORTU = 47111;
    private static final String SURUM = "OBX5";

    public interface Dinleyici {
        void mesajGeldi(String uid, String nick, byte[] pub, Map<String, Object> mesaj);

        void ikiliGeldi(String uid, Map<String, Object> baslik, byte[] veri);

        void baglantiDurumu(String uid, boolean bagli);

        /**
         * Güvenli oturum kuruldu; karşı tarafın el sıkışmada kanıtlanmış kimlik açık anahtarı.
         * Cekirdek bunu kayıtlı anahtarla karşılaştırır (değiştiyse kullanıcıyı uyarır).
         */
        void kimlikKontrol(String uid, String nick, byte[] pub);

        void gunluk(String satir);
    }

    public static final class Es {
        public final String uid;
        public volatile String nick;
        public volatile String kullanici;
        public volatile byte[] pub;
        public volatile String adres;
        public volatile int port;
        public volatile long son;

        Es(String uid, String nick, String kullanici, byte[] pub, String adres, int port) {
            this.uid = uid;
            this.nick = nick == null ? uid : nick;
            this.kullanici = kullanici == null ? "" : kullanici;
            this.pub = pub == null ? new byte[0] : pub;
            this.adres = adres == null ? "" : adres;
            this.port = port;
            this.son = System.currentTimeMillis();
        }
    }

    private final Kimlik ben;
    private final Dinleyici dinleyici;
    private final Map<String, Es> esler = new ConcurrentHashMap<>();
    private final Map<String, Kanca> kancalar = new ConcurrentHashMap<>();
    private final Map<String, List<BekleyenKare>> bekleyen = new HashMap<>();
    private final Set<String> deneniyor = Collections.synchronizedSet(new HashSet<>());
    private final List<String> gunlukler = new CopyOnWriteArrayList<>();

    private ServerSocket tcp;
    private volatile boolean calisiyor;
    private volatile int tcpPort = TCP_PORTU;
    private volatile long sonTorBaslama;

    public Ag(Kimlik ben, Dinleyici dinleyici) {
        this.ben = ben;
        this.dinleyici = dinleyici;
    }

    public int port() {
        return tcpPort;
    }

    public boolean calisiyor() {
        return calisiyor;
    }

    public List<String> gunluk() {
        return new ArrayList<>(gunlukler);
    }

    private void log(String s) {
        gunlukler.add(s);
        if (gunlukler.size() > 200) gunlukler.remove(0);
        try {
            dinleyici.gunluk(s);
        } catch (Exception ignored) {
        }
    }

    // ---------------- yaşam döngüsü ----------------
    public synchronized void basla() {
        if (calisiyor) return;
        calisiyor = true;
        for (int p = TCP_PORTU; p < TCP_PORTU + 12; p++) {
            try {
                tcp = new ServerSocket();
                tcp.setReuseAddress(true);
                tcp.bind(new InetSocketAddress(p));
                tcpPort = p;
                break;
            } catch (Exception e) {
                tcp = null;
            }
        }
        if (tcp != null) {
            log("gelen bağlantı dinleyicisi: 127.0.0.1:" + tcpPort + " (Tor onion'a bağlı)");
            Thread t = new Thread(this::sunucuDongusu, "tcp-sunucu");
            t.setDaemon(true);
            t.start();
        } else {
            log("TCP dinleyicisi açılamadı");
        }
        Thread t = new Thread(this::bekciDongusu, "bekci");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void dur() {
        calisiyor = false;
        for (Kanca k : new ArrayList<>(kancalar.values())) k.kapat("kapatıldı");
        kancalar.clear();
        if (tcp != null) {
            try {
                tcp.close();
            } catch (IOException ignored) {
            }
        }
        tcp = null;
    }

    // ---------------- TCP sunucu ----------------
    private void sunucuDongusu() {
        while (calisiyor) {
            try {
                Socket s = tcp.accept();
                new Kanca(s, ben, kancaOlay);
            } catch (Exception e) {
                if (calisiyor) {
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        }
    }

    private final Kanca.Olay kancaOlay = new Kanca.Olay() {
        @Override
        public void cerceve(Kanca k, int tur, Map<String, Object> baslik, byte[] veri) {
            if (tur == 1) {
                try {
                    dinleyici.mesajGeldi(k.uid(), k.nick(), k.pub(), baslik);
                } catch (Exception ignored) {
                }
            } else {
                try {
                    dinleyici.ikiliGeldi(k.uid(), baslik, veri);
                } catch (Exception ignored) {
                }
            }
        }

        @Override
        public void hazir(Kanca k) {
            String uid = k.uid();
            try {
                dinleyici.kimlikKontrol(uid, k.nick(), k.pub());
            } catch (Exception ignored) {
            }
            Kanca eski = kancalar.put(uid, k);
            if (eski != null && eski != k) eski.kapat("yenisi açıldı");
            Es es = esler.get(uid);
            if (es == null) {
                es = new Es(uid, k.nick(), "", k.pub(), k.adres(), k.port());
                esler.put(uid, es);
            }
            es.nick = k.nick();
            if (k.pub().length > 0) es.pub = k.pub();
            es.son = System.currentTimeMillis();
            log("güvenli oturum: " + k.nick());
            bekletenleriGonder(uid, k);
            try {
                dinleyici.baglantiDurumu(uid, true);
            } catch (Exception ignored) {
            }
        }

        @Override
        public void kapandi(Kanca k, String neden) {
            String uid = k.uid();
            if (uid != null && !uid.isEmpty() && kancalar.get(uid) == k) {
                kancalar.remove(uid);
                try {
                    dinleyici.baglantiDurumu(uid, false);
                } catch (Exception ignored) {
                }
            }
        }
    };

    // ---------------- dışa açık işlemler ----------------
    public List<Es> esler() {
        return new ArrayList<>(esler.values());
    }

    public Es es(String uid) {
        return esler.get(uid);
    }

    /** Tor yeni hazır olduğunda çağrılır: bekçiyi beklemeden tüm eşlere hemen bağlanmayı dener. */
    public void tumunuDene() {
        if (!calisiyor) return;
        for (Es e : esler.values()) {
            if (kancalar.containsKey(e.uid)) continue;
            if (e.adres.isEmpty()) continue;
            baglan(e.adres, e.port, e.uid);
        }
    }

    /** Bilinen eşi (onion adresiyle) kaydeder. */
    public void kayitliEs(String uid, String nick, String kullanici, byte[] pub,
                          String adres, int port) {
        if (uid == null || uid.isEmpty() || adres == null || adres.isEmpty()) return;
        Es var = esler.get(uid);
        if (var != null) {
            var.nick = nick == null ? var.nick : nick;
            var.kullanici = kullanici == null ? var.kullanici : kullanici;
            if (pub != null && pub.length > 0) var.pub = pub;
            var.adres = adres;
            var.port = port;
        } else {
            esler.put(uid, new Es(uid, nick, kullanici, pub, adres, port));
        }
    }

    public void esSil(String uid) {
        if (uid == null) return;
        esler.remove(uid);
        Kanca k = kancalar.remove(uid);
        if (k != null) k.kapat("kişi silindi");
        synchronized (bekleyen) {
            bekleyen.remove(uid);
        }
    }

    public boolean cevrimici(String uid) {
        Kanca k = kancalar.get(uid);
        return k != null && k.hazir();
    }

    public String adres(String uid) {
        Es e = esler.get(uid);
        return e == null ? null : e.adres;
    }

    public Map<String, Object> durum() {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Object> l = new ArrayList<>();
        for (Es e : esler.values()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("uid", e.uid);
            o.put("nick", e.nick);
            o.put("adres", e.adres);
            o.put("cevrimici", cevrimici(e.uid));
            l.add(o);
        }
        m.put("esler", l);
        m.put("port", tcpPort);
        m.put("calisiyor", calisiyor);
        return m;
    }

    /** Tor onion adresi üzerinden eşe bağlanır. */
    public void baglan(String host, int port) {
        baglan(host, port, null);
    }

    private void baglan(String host, int port, String beklenenUid) {
        String anahtar = host + ":" + port;
        synchronized (deneniyor) {
            if (deneniyor.contains(anahtar)) return;
            deneniyor.add(anahtar);
        }
        Thread t = new Thread(() -> {
            Socket s = null;
            try {
                s = soketAc(host, port);
                Kanca kanca = new Kanca(s, ben, kancaOlay);
                if (Socks.onionMu(host)) kanca.hedefAd(host);
                Thread.sleep(300);
            } catch (Exception e) {
                if (s != null) {
                    try {
                        s.close();
                    } catch (IOException ignored) {
                    }
                }
                log("bağlanamadı " + (Socks.onionMu(host) ? "onion" : anahtar) + ": " + e.getMessage());
            } finally {
                synchronized (deneniyor) {
                    deneniyor.remove(anahtar);
                }
            }
        }, "baglan");
        t.setDaemon(true);
        t.start();
    }

    /** Doğrudan TCP ya da (.onion ise) SOCKS5 üzerinden tünel soketi. */
    private static Socket soketAc(String host, int port) throws IOException {
        if (Socks.onionMu(host)) {
            // 25 sn: onion'a ulaşılamıyorsa uzun uzun bekleyip kullanıcıyı bekletmeyiz;
            // bekçi birkaç saniye sonra yeniden dener (Tor descriptor'ı artık önbellekte olur).
            return Socks.ac(host, port, 25000);
        }
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 6000);
        return s;
    }

    /** Mesajı gönderir; bağlantı yoksa kuyruğa alır ve bağlanmayı dener. */
    public boolean gonder(String uid, Map<String, Object> m) {
        Kanca k = kancalar.get(uid);
        if (k != null && k.hazir()) {
            try {
                k.gonderJson(m);
                return true;
            } catch (Exception e) {
                k.kapat("gönderim hatası");
            }
        }
        kuyrukla(uid, new BekleyenKare(1, m, null));
        Es es = esler.get(uid);
        if (es != null && !es.adres.isEmpty()) baglan(es.adres, es.port, uid);
        return false;
    }

    public boolean gonderIkili(String uid, Map<String, Object> baslik, byte[] veri) {
        Kanca k = kancalar.get(uid);
        if (k != null && k.hazir()) {
            try {
                k.gonderIkili(baslik, veri);
                return true;
            } catch (Exception e) {
                k.kapat("gönderim hatası");
            }
        }
        return false;
    }

    private static final class BekleyenKare {
        final int tur;
        final Map<String, Object> baslik;
        final byte[] veri;
        final long zaman = System.currentTimeMillis();

        BekleyenKare(int tur, Map<String, Object> baslik, byte[] veri) {
            this.tur = tur;
            this.baslik = baslik;
            this.veri = veri;
        }
    }

    private void kuyrukla(String uid, BekleyenKare k) {
        synchronized (bekleyen) {
            List<BekleyenKare> l = bekleyen.get(uid);
            if (l == null) {
                l = new ArrayList<>();
                bekleyen.put(uid, l);
            }
            if (l.size() > 200) l.remove(0);
            l.add(k);
        }
    }

    private void bekletenleriGonder(String uid, Kanca k) {
        List<BekleyenKare> kopya;
        synchronized (bekleyen) {
            List<BekleyenKare> l = bekleyen.remove(uid);
            if (l == null) return;
            kopya = new ArrayList<>(l);
        }
        for (BekleyenKare b : kopya) {
            if (System.currentTimeMillis() - b.zaman > 30 * 60 * 1000) continue;
            try {
                if (b.tur == 2) k.gonderIkili(b.baslik, b.veri);
                else k.gonderJson(b.baslik);
            } catch (Exception e) {
                k.kapat("gönderim hatası");
                return;
            }
        }
    }

    private void bekciDongusu() {
        long son = 0;
        while (calisiyor) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            long simdi = System.currentTimeMillis();
            if (simdi - son < 1500) continue;
            son = simdi;
            for (Es e : esler.values()) {
                if (kancalar.containsKey(e.uid)) continue;
                if (e.adres.isEmpty()) continue;
                // Tor hazır değilse onion bağlantısı kurulamaz, boşuna denemeyelim
                if (Socks.onionMu(e.adres) && !Socks.portAcik(Socks.TOR_SOCKS)) continue;
                baglan(e.adres, e.port, e.uid);
            }
            for (Kanca k : new ArrayList<>(kancalar.values())) {
                if (k.kapali()) kancalar.remove(k.uid());
            }
        }
    }
}
