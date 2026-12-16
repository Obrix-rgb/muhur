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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Sunucusuz eşten-eşe medya kanalı (UDP).
 *
 *  - Sinyalleşme (arama daveti, anahtar, aday adresler) Tor üzerinden şifreli TCP ile yapılır.
 *  - Ses ve görüntü doğrudan UDP ile akar; her paket AES-256-GCM ile ayrıca şifrelidir.
 *  - Aday adresler (IPv4/IPv6) karşılıklı denenir (UDP deliklama). Arada STUN/TURN/sunucu yoktur.
 *  - IPv6 (mobil şebekede global adres) ya da aynı ağ varsa bağlantı kurulur.
 */
public final class Medya {
    public interface Dinleyici {
        void baglandi(String uzakAdres);

        void ses(byte[] pcm16);

        void kare(byte[] jpeg, int yon);

        void kapandi();
    }

    public static final byte TIP_SES = 0x4F;
    public static final byte TIP_KARE = 0x56;
    public static final byte TIP_YOKLAMA = 0x50;
    private static final byte[] YOKLAMA_ACIK = "OBX-PROBE-1".getBytes();
    private static final int PARCA = 1000;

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
    private int sonKareSayaci;

    public Medya(byte[] anahtar, Dinleyici dinleyici) throws IOException {
        this.anahtar = anahtar;
        this.dinleyici = dinleyici;
        this.soket = new DatagramSocket(0);
        this.soket.setSoTimeout(0);
        // Kare parçaları art arda geldiği için tamponları büyüt (varsayılan 64-212 KB taşıyor)
        try {
            this.soket.setReceiveBufferSize(1 << 20);
            this.soket.setSendBufferSize(1 << 20);
        } catch (Exception ignored) {
        }
    }

    public int port() {
        return soket.getLocalPort();
    }

    /**
     * Başlamadan önce çağrılır: STUN ile dışarıdan görünen (reflexive) IP:port'u öğrenir.
     * Yalnız kendi adresimizi sorar — veri bu sunucudan geçmez.
     */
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

    /**
     * Kareyi parçalara böler ve gönderir. Son parça XOR eşliktir: tek bir parça
     * kaybolursa alıcı kareyi yine de kurabilir (UDP'de geri gönderim yok).
     *
     * Başlık (27 bayt): [0] tip, [1..4] kareId, [5..6] i, [7..8] toplam, [9..12] uzunluk,
     * [13] yön/90, [14..25] nonce, [26..] şifreli parça.
     */
    public void gonderKare(byte[] jpeg, int yon) {
        if (!calisiyor || jpeg == null || jpeg.length == 0) return;
        int uzunluk = jpeg.length;
        int veriParca = (uzunluk + PARCA - 1) / PARCA;
        int toplam = veriParca + 1; // son parça eşlik
        if (toplam > 600) return;
        int kareId = (int) (System.nanoTime() & 0x7FFFFFFF);
        int ykB = (Math.max(0, yon) / 90) & 3;
        byte[] eslik = new byte[PARCA];
        for (int i = 0; i < toplam; i++) {
            byte[] parca;
            if (i < veriParca) {
                int bas = i * PARCA;
                int son = Math.min(uzunluk, bas + PARCA);
                parca = Arrays.copyOfRange(jpeg, bas, son);
                for (int k = 0; k < parca.length; k++) eslik[k] ^= parca[k];
            } else {
                parca = eslik;
            }
            try {
                byte[] n = Kripto.rastgele(12);
                byte[] ct = Kripto.sifrele(anahtar, n, parca);
                byte[] p = new byte[1 + 4 + 2 + 2 + 4 + 1 + 12 + ct.length];
                p[0] = TIP_KARE;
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
                System.arraycopy(n, 0, p, 14, 12);
                System.arraycopy(ct, 0, p, 26, ct.length);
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
                    // bağlantı kurulduktan sonra seyrek canlı tutma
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

    private final java.util.Map<Integer, Kare> kareler = new java.util.LinkedHashMap<>();

    private void isle(DatagramPacket p) {
        int n = p.getLength();
        if (n < 30) return;
        byte[] d = p.getData();
        byte tur = d[0];
        byte[] nonce;
        byte[] ct;
        if (tur == TIP_SES) {
            nonce = Arrays.copyOfRange(d, 1, 13);
            ct = Arrays.copyOfRange(d, 13, n);
        } else if (tur == TIP_YOKLAMA) {
            nonce = Arrays.copyOfRange(d, 1, 13);
            ct = Arrays.copyOfRange(d, 13, n);
        } else if (tur == TIP_KARE) {
            if (n < 27) return;
            nonce = Arrays.copyOfRange(d, 14, 26);
            ct = Arrays.copyOfRange(d, 26, n);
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
        if (tur == TIP_SES) {
            if (acik.length < 5) return;
            byte[] pcm = Arrays.copyOfRange(acik, 4, acik.length);
            try {
                dinleyici.ses(pcm);
            } catch (Exception ignored) {
            }
        } else if (tur == TIP_KARE) {
            int kareId = ((d[1] & 0xFF) << 24) | ((d[2] & 0xFF) << 16) | ((d[3] & 0xFF) << 8) | (d[4] & 0xFF);
            int i = ((d[5] & 0xFF) << 8) | (d[6] & 0xFF);
            int toplam = ((d[7] & 0xFF) << 8) | (d[8] & 0xFF);
            int uzunluk = ((d[9] & 0xFF) << 24) | ((d[10] & 0xFF) << 16) | ((d[11] & 0xFF) << 8) | (d[12] & 0xFF);
            int yon = ((d[13] & 0xFF) & 3) * 90;
            if (toplam <= 1 || toplam > 600 || i >= toplam) return;
            kareParcasi(kareId, i, toplam, uzunluk, yon, acik);
        }
    }

    /** Bir karenin parça birikimi (son parça XOR eşlik). */
    private static final class Kare {
        byte[][] parca;
        int toplam;
        int uzunluk;
        int yon;
    }

    private void kareParcasi(int kareId, int i, int toplam, int uzunluk, int yon, byte[] parca) {
        byte[] tam = null;
        int tamYon = 0;
        synchronized (kareler) {
            if (uzunluk <= 0 || uzunluk > (toplam - 1) * PARCA) return;
            if (uzunluk <= (toplam - 2) * PARCA) return; // son veri parçası boş kalır
            Kare k = kareler.get(kareId);
            if (k == null) {
                if (kareler.size() >= 8) {
                    java.util.Iterator<Integer> it = kareler.keySet().iterator();
                    if (it.hasNext()) {
                        it.next();
                        it.remove();
                    }
                }
                k = new Kare();
                k.toplam = toplam;
                k.uzunluk = uzunluk;
                k.yon = yon;
                k.parca = new byte[toplam][];
                kareler.put(kareId, k);
            }
            if (k.toplam != toplam || k.uzunluk != uzunluk) return;
            if (k.parca[i] != null) return; // yinelenen parça: sayaç şişmesin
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
                // XOR eşlikten tek eksik parçayı geri kazan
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
                    int n = Math.min(q.length, uzunluk - o);
                    if (n > 0) System.arraycopy(q, 0, tam, o, n);
                    o += n;
                }
                if (tam != null) {
                    tamYon = k.yon;
                    kareler.remove(kareId);
                }
            }
        }
        if (tam != null) {
            try {
                dinleyici.kare(tam, tamYon);
            } catch (Exception ignored) {
            }
        }
    }
}
