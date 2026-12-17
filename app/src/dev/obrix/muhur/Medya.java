package dev.obrix.muhur;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Sunucusuz eşten-eşe medya kanalı (UDP).
 *
 *  - Sinyalleşme (arama daveti, anahtar, aday adresler) Tor üzerinden şifreli TCP ile yapılır.
 *  - Ses (PCM), görüntü (H.264 erişim birimi) ve yedek JPEG kareleri doğrudan UDP ile akar;
 *    her paket AES-256-GCM ile ayrıca şifrelenir.
 *  - Paket başlığı (35 bayt) ve sonunda XOR eşlik parçası: tek parça kaybı kareyi düşürmez.
 */
public final class Medya {
    public interface Dinleyici {
        void baglandi(String uzakAdres);

        void ses(byte[] pcm16);

        /** Yedek JPEG kare (eski yol). */
        void kare(byte[] jpeg, int yon);

        /** H.264 erişim birimi (Annex-B). */
        void avc(byte[] au, int yon, int genislik, int yukseklik, long seq, boolean idr);

        /** Karşı taraftan kontrol (ör. IDR isteği). */
        void ktrl(int tur);

        void kapandi();
    }

    public static final byte TIP_SES = 0x4F;
    public static final byte TIP_KARE = 0x56;   // JPEG
    public static final byte TIP_YOKLAMA = 0x50;
    public static final byte TIP_AVC = 0x41;    // H.264
    public static final byte TIP_KTRL = 0x4B;   // kontrol

    public static final int KTRL_IDR = 1;

    private static final byte[] YOKLAMA_ACIK = "OBX-PROBE-1".getBytes();
    private static final int PARCA = 1000;
    private static final int BASLIK = 35;

    private final DatagramSocket soket;
    private final byte[] anahtar;
    private final Dinleyici dinleyici;
    private final List<InetSocketAddress> adaylar = Collections.synchronizedList(new ArrayList<>());
    private final Set<String> adayMetin = Collections.synchronizedSet(new LinkedHashSet<>());
    private volatile InetSocketAddress uzak;
    private volatile String disAday = "";
    private volatile boolean calisiyor;
    private Thread alici, sondalayici;
    private long sesSayac;

    public Medya(byte[] anahtar, Dinleyici dinleyici) throws IOException {
        this.anahtar = anahtar;
        this.dinleyici = dinleyici;
        this.soket = new DatagramSocket(0);
        this.soket.setSoTimeout(0);
        try {
            this.soket.setReceiveBufferSize(1 << 20);
            this.soket.setSendBufferSize(1 << 20);
        } catch (Exception ignored) {
        }
    }

    public int port() {
        return soket.getLocalPort();
    }

    /** STUN ile dışarıdan görünen (reflexive) IP:port'u öğrenir. Yalnız adres yansıtır. */
    public boolean stunKesfet(int zamanAsimiMs) {
        try {
            InetSocketAddress dis = Stun.kesfet(soket, Stun.SUNUCULAR, zamanAsimiMs);
            String m = Stun.adayMetni(dis);
            if (m != null && !m.isEmpty()) {
                disAday = m;
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public String disAday() {
        return disAday;
    }

    /** Bu cihazın aday adresleri: ip:port (IPv6 köşeli parantezle). */
    public List<String> yerelAdaylar() {
        Set<String> set = new LinkedHashSet<>();
        if (!disAday.isEmpty()) set.add(disAday);
        try {
            Enumeration<NetworkInterface> ni = NetworkInterface.getNetworkInterfaces();
            while (ni != null && ni.hasMoreElements()) {
                NetworkInterface n = ni.nextElement();
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress()) continue;
                    if (a instanceof Inet6Address) {
                        String h = a.getHostAddress();
                        int p = h.indexOf('%');
                        if (p > 0) h = h.substring(0, p);
                        set.add("[" + h + "]:" + port());
                    } else if (a instanceof Inet4Address) {
                        set.add(a.getHostAddress() + ":" + port());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return new ArrayList<>(set);
    }

    public void uzakAdaylar(List<String> liste) {
        if (liste == null) return;
        for (String s : liste) {
            if (s == null) continue;
            String t = s.trim();
            if (t.isEmpty() || !adayMetin.add(t)) continue;
            InetSocketAddress a = coz(t);
            if (a != null && a.getAddress() != null) adaylar.add(a);
        }
    }

    public static InetSocketAddress coz(String s) {
        try {
            String host, portStr;
            if (s.startsWith("[")) {
                int i = s.indexOf("]:");
                if (i < 0) return null;
                host = s.substring(1, i);
                portStr = s.substring(i + 2);
            } else {
                int i = s.lastIndexOf(':');
                if (i <= 0) return null;
                host = s.substring(0, i);
                portStr = s.substring(i + 1);
            }
            int port = Integer.parseInt(portStr);
            InetAddress a = InetAddress.getByName(host);
            return new InetSocketAddress(a, port);
        } catch (Exception e) {
            return null;
        }
    }

    public void basla() {
        if (calisiyor) return;
        calisiyor = true;
        alici = new Thread(this::alDongusu, "medya-al");
        alici.setDaemon(true);
        alici.start();
        sondalayici = new Thread(this::sondalamaDongusu, "medya-yokla");
        sondalayici.setDaemon(true);
        sondalayici.start();
    }

    public void durdur() {
        calisiyor = false;
        try {
            soket.close();
        } catch (Exception ignored) {
        }
        try {
            dinleyici.kapandi();
        } catch (Exception ignored) {
        }
    }

    public boolean bagli() {
        return uzak != null;
    }

    public String uzakAdres() {
        InetSocketAddress a = uzak;
        if (a == null) return "";
        String h = a.getAddress().getHostAddress();
        if (a.getAddress() instanceof Inet6Address) return "[" + h + "]:" + a.getPort();
        return h + ":" + a.getPort();
    }

    // ---------------- gönderme ----------------
    private void yolla(byte[] paket) {
        InetSocketAddress u = uzak;
        try {
            if (u != null) {
                soket.send(new DatagramPacket(paket, paket.length, u));
            } else {
                List<InetSocketAddress> liste;
                synchronized (adaylar) {
                    liste = new ArrayList<>(adaylar);
                }
                for (InetSocketAddress a : liste) {
                    soket.send(new DatagramPacket(paket, paket.length, a));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private byte[] yoklamaPaketi() {
        byte[] nonce = Kripto.rastgele(12);
        byte[] ct = Kripto.sifrele(anahtar, nonce, YOKLAMA_ACIK);
        byte[] p = new byte[1 + 12 + ct.length];
        p[0] = TIP_YOKLAMA;
        System.arraycopy(nonce, 0, p, 1, 12);
        System.arraycopy(ct, 0, p, 13, ct.length);
        return p;
    }

    public void gonderSes(byte[] pcm) {
        if (!calisiyor || pcm == null) return;
        try {
            long sayac = sesSayac++;
            byte[] nonce = Kripto.rastgele(12);
            byte[] acik = new byte[4 + pcm.length];
            acik[0] = (byte) (sayac >>> 24);
            acik[1] = (byte) (sayac >>> 16);
            acik[2] = (byte) (sayac >>> 8);
            acik[3] = (byte) sayac;
            System.arraycopy(pcm, 0, acik, 4, pcm.length);
            byte[] ct = Kripto.sifrele(anahtar, nonce, acik);
            byte[] p = new byte[1 + 12 + ct.length];
            p[0] = TIP_SES;
            System.arraycopy(nonce, 0, p, 1, 12);
            System.arraycopy(ct, 0, p, 13, ct.length);
            yolla(p);
        } catch (Exception ignored) {
        }
    }

    /** Küçük kontrol paketi (ör. IDR isteği). */
    public void gonderKtrl(int tur) {
        if (!calisiyor) return;
        try {
            byte[] acik = new byte[]{(byte) tur};
            byte[] nonce = Kripto.rastgele(12);
            byte[] ct = Kripto.sifrele(anahtar, nonce, acik);
            byte[] p = new byte[1 + 12 + ct.length];
            p[0] = TIP_KTRL;
            System.arraycopy(nonce, 0, p, 1, 12);
            System.arraycopy(ct, 0, p, 13, ct.length);
            yolla(p);
        } catch (Exception ignored) {
        }
    }

    /** Yedek JPEG kare (eski yol / uyumluluk). */
    public void gonderKare(byte[] jpeg, int yon) {
        if (!calisiyor || jpeg == null || jpeg.length == 0) return;
        gonderVeri(TIP_KARE, jpeg, yon, 0, 0, 0, false);
    }

    /** H.264 erişim birimi (Annex-B). */
    public void gonderAvc(byte[] au, int yon, int w, int h, long seq, boolean idr) {
        if (!calisiyor || au == null || au.length == 0) return;
        gonderVeri(TIP_AVC, au, yon, w, h, seq, idr);
    }

    private void gonderVeri(byte tip, byte[] veri, int yon, int w, int h, long seq, boolean idr) {
        int uzunluk = veri.length;
        int veriParca = (uzunluk + PARCA - 1) / PARCA;
        int toplam = veriParca + 1; // son parça eşlik
        if (toplam > 4096) return; // ~4 MB üst sınır (1080p IDR kareleri için geniş)
        int kareId = (int) (System.nanoTime() & 0x7FFFFFFF);
        int ykB = (Math.max(0, yon) / 90) & 3;
        byte[] eslik = new byte[PARCA];
        for (int i = 0; i < toplam; i++) {
            byte[] parca;
            if (i < veriParca) {
                int bas = i * PARCA;
                int son = Math.min(uzunluk, bas + PARCA);
                parca = Arrays.copyOfRange(veri, bas, son);
                for (int k = 0; k < parca.length; k++) eslik[k] ^= parca[k];
            } else {
                parca = eslik;
            }
            try {
                byte[] n = Kripto.rastgele(12);
                byte[] ct = Kripto.sifrele(anahtar, n, parca);
                byte[] p = new byte[BASLIK + ct.length];
                p[0] = tip;
                p[1] = (byte) (kareId >>> 24);
                p[2] = (byte) (kareId >>> 16);
                p[3] = (byte) (kareId >>> 8);
                p[4] = (byte) kareId;
                p[5] = (byte) (i >> 8);
                p[6] = (byte) i;
                p[7] = (byte) (toplam >> 8);
                p[8] = (byte) toplam;
                p[9] = (byte) (uzunluk >>> 24);
                p[10] = (byte) (uzunluk >>> 16);
                p[11] = (byte) (uzunluk >>> 8);
                p[12] = (byte) uzunluk;
                p[13] = (byte) ykB;
                p[14] = (byte) (idr ? 1 : 0);
                p[15] = (byte) (w >> 8);
                p[16] = (byte) w;
                p[17] = (byte) (h >> 8);
                p[18] = (byte) h;
                p[19] = (byte) (seq >>> 24);
                p[20] = (byte) (seq >>> 16);
                p[21] = (byte) (seq >>> 8);
                p[22] = (byte) seq;
                System.arraycopy(n, 0, p, 23, 12);
                System.arraycopy(ct, 0, p, BASLIK, ct.length);
                yolla(p);
            } catch (Exception ignored) {
            }
        }
    }

    // ---------------- yoklama (UDP deliklama) ----------------
    private void sondalamaDongusu() {
        int tur = 0;
        while (calisiyor) {
            try {
                if (uzak == null) {
                    if (!adaylar.isEmpty()) yolla(yoklamaPaketi());
                } else if (tur % 8 == 0) {
                    yolla(yoklamaPaketi());
                }
                tur++;
                Thread.sleep(uzak == null ? 250 : 1000);
            } catch (InterruptedException e) {
                return;
            } catch (Exception ignored) {
            }
        }
    }

    // ---------------- alma ----------------
    private void alDongusu() {
        byte[] tampon = new byte[8192];
        while (calisiyor) {
            try {
                DatagramPacket p = new DatagramPacket(tampon, tampon.length);
                soket.receive(p);
                isle(p);
            } catch (Exception e) {
                if (!calisiyor) return;
            }
        }
    }

    private final Map<Integer, Parca> kareler = new LinkedHashMap<>();

    private void isle(DatagramPacket p) {
        int n = p.getLength();
        if (n < 30) return;
        byte[] d = p.getData();
        byte tur = d[0];
        byte[] nonce;
        byte[] ct;
        if (tur == TIP_SES || tur == TIP_YOKLAMA || tur == TIP_KTRL) {
            nonce = Arrays.copyOfRange(d, 1, 13);
            ct = Arrays.copyOfRange(d, 13, n);
        } else if (tur == TIP_KARE || tur == TIP_AVC) {
            if (n < BASLIK + 16) return;
            nonce = Arrays.copyOfRange(d, 23, 35);
            ct = Arrays.copyOfRange(d, BASLIK, n);
        } else {
            return;
        }
        byte[] acik;
        try {
            acik = Kripto.coz(anahtar, nonce, ct);
        } catch (Exception e) {
            return; // yanlış anahtar / kurcalanmış paket
        }
        // İlk geçerli paket: eşin gerçek adresi öğrenildi
        if (uzak == null) {
            InetSocketAddress adres = (InetSocketAddress) p.getSocketAddress();
            uzak = adres;
            try {
                soket.send(new DatagramPacket(yoklamaPaketi(), yoklamaPaketi().length, adres));
            } catch (Exception ignored) {
            }
            try {
                dinleyici.baglandi(uzakAdres());
            } catch (Exception ignored) {
            }
        }
        if (tur == TIP_YOKLAMA) return;
        if (tur == TIP_KTRL) {
            if (acik.length > 0) {
                try {
                    dinleyici.ktrl(acik[0] & 0xFF);
                } catch (Exception ignored) {
                }
            }
            return;
        }
        if (tur == TIP_SES) {
            if (acik.length < 5) return;
            byte[] pcm = Arrays.copyOfRange(acik, 4, acik.length);
            try {
                dinleyici.ses(pcm);
            } catch (Exception ignored) {
            }
            return;
        }
        // TIP_KARE veya TIP_AVC
        int kareId = ((d[1] & 0xFF) << 24) | ((d[2] & 0xFF) << 16) | ((d[3] & 0xFF) << 8) | (d[4] & 0xFF);
        int i = ((d[5] & 0xFF) << 8) | (d[6] & 0xFF);
        int toplam = ((d[7] & 0xFF) << 8) | (d[8] & 0xFF);
        int uzunluk = ((d[9] & 0xFF) << 24) | ((d[10] & 0xFF) << 16) | ((d[11] & 0xFF) << 8) | (d[12] & 0xFF);
        int yon = ((d[13] & 0xFF) & 3) * 90;
        boolean idr = (d[14] & 1) != 0;
        int gw = ((d[15] & 0xFF) << 8) | (d[16] & 0xFF);
        int gh = ((d[17] & 0xFF) << 8) | (d[18] & 0xFF);
        long seq = ((long) (d[19] & 0xFF) << 24) | ((d[20] & 0xFF) << 16) | ((d[21] & 0xFF) << 8) | (d[22] & 0xFF);
        if (toplam <= 1 || toplam > 65535 || i >= toplam) return;
        parcaEkle(tur, kareId, i, toplam, uzunluk, yon, idr, gw, gh, seq, acik);
    }

    /** Bir çerçevenin parça birikimi (son parça XOR eşlik). */
    private static final class Parca {
        byte[][] parca;
        int toplam;
        int uzunluk;
        int yon;
        int gw, gh;
        boolean idr;
        long seq;
        byte tip;
    }

    private void parcaEkle(byte tip, int kareId, int i, int toplam, int uzunluk, int yon,
                           boolean idr, int gw, int gh, long seq, byte[] parca) {
        byte[] tam = null;
        Parca tamP = null;
        synchronized (kareler) {
            if (uzunluk <= 0 || uzunluk > (toplam - 1) * PARCA) return;
            if (uzunluk <= (toplam - 2) * PARCA) return;
            Parca k = kareler.get(kareId);
            if (k == null) {
                if (kareler.size() >= 8) {
                    Iterator<Integer> it = kareler.keySet().iterator();
                    if (it.hasNext()) {
                        it.next();
                        it.remove();
                    }
                }
                k = new Parca();
                k.toplam = toplam;
                k.uzunluk = uzunluk;
                k.yon = yon;
                k.idr = idr;
                k.gw = gw;
                k.gh = gh;
                k.seq = seq;
                k.tip = tip;
                k.parca = new byte[toplam][];
                kareler.put(kareId, k);
            }
            if (k.toplam != toplam || k.uzunluk != uzunluk || k.tip != tip) return;
            if (k.parca[i] != null) return;
            k.parca[i] = parca;
            int eksik = -1;
            int eksikSayi = 0;
            for (int j = 0; j < toplam - 1; j++) {
                if (k.parca[j] == null) {
                    eksik = j;
                    eksikSayi++;
                    if (eksikSayi > 1) break;
                }
            }
            boolean tamam = eksikSayi == 0;
            if (!tamam && eksikSayi == 1 && k.parca[toplam - 1] != null) {
                byte[] eslik = k.parca[toplam - 1];
                byte[] geri = new byte[PARCA];
                for (int j = 0; j < toplam - 1; j++) {
                    if (j == eksik) continue;
                    byte[] q = k.parca[j];
                    if (q == null) return;
                    for (int x = 0; x < q.length; x++) geri[x] ^= q[x];
                }
                for (int x = 0; x < eslik.length; x++) geri[x] ^= eslik[x];
                k.parca[eksik] = geri;
                tamam = true;
            }
            if (tamam) {
                tam = new byte[uzunluk];
                int o = 0;
                for (int j = 0; j < toplam - 1; j++) {
                    byte[] q = k.parca[j];
                    if (q == null) {
                        tam = null;
                        break;
                    }
                    int m = Math.min(q.length, uzunluk - o);
                    if (m > 0) System.arraycopy(q, 0, tam, o, m);
                    o += m;
                }
                if (tam != null) {
                    tamP = k;
                    kareler.remove(kareId);
                }
            }
        }
        if (tam != null) {
            try {
                if (tamP.tip == TIP_AVC) {
                    dinleyici.avc(tam, tamP.yon, tamP.gw, tamP.gh, tamP.seq, tamP.idr);
                } else {
                    dinleyici.kare(tam, tamP.yon);
                }
            } catch (Exception ignored) {
            }
        }
    }
}
