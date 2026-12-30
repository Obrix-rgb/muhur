package dev.obrix.muhur;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;

/**
 * STUN (RFC 5389) istemcisi — yalnız "dışarıdan bana hangi IP:port görünüyor?" sorusunu sorar.
 *
 * Arada veri taşıyan bir sunucu DEĞİLDİR: Binding isteği gönderilir, sunucu yalnız
 * gördüğü adresi geri yazar. Ses/görüntü paketleri bu sunucudan geçmez; cihazlar
 * öğrendikleri adreslere doğrudan UDP deliği açarak bağlanır.
 */
public final class Stun {
    private static final int BINDING_ISTEK = 0x0001;
    private static final int BINDING_YANIT = 0x0101;
    private static final int COOKIE = 0x2112A442;

    /** Genel, ücretsiz STUN sunucuları (yalnız adres yansıtma). */
    public static final String[] SUNUCULAR = {
            "stun.l.google.com:19302",
            "stun1.l.google.com:19302",
            "stun.cloudflare.com:3478",
            "stun2.l.google.com:19302"
    };

    private Stun() {
    }

    /**
     * Verilen (bağlı) UDP soketinden dış adresi öğrenmeye çalışır.
     * @return bulunan adres ya da null
     */
    public static InetSocketAddress kesfet(DatagramSocket soket, String[] sunucular, int zamanAsimiMs) {
        long bitis = System.currentTimeMillis() + zamanAsimiMs;
        for (String s : sunucular) {
            long kalan = bitis - System.currentTimeMillis();
            if (kalan <= 0) break;
            try {
                String host = s;
                int port = 3478;
                int i = s.lastIndexOf(':');
                if (i > 0) {
                    host = s.substring(0, i);
                    port = Integer.parseInt(s.substring(i + 1));
                }
                InetAddress adres = InetAddress.getByName(host);
                InetSocketAddress sonuc = tekDene(soket, new InetSocketAddress(adres, port),
                        (int) Math.min(1500, kalan));
                if (sonuc != null) return sonuc;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static InetSocketAddress tekDene(DatagramSocket soket, InetSocketAddress sunucu, int ms) {
        try {
            int eski = soket.getSoTimeout();
            byte[] istek = new byte[20];
            istek[0] = (byte) (BINDING_ISTEK >> 8);
            istek[1] = (byte) BINDING_ISTEK;
            istek[4] = (byte) (COOKIE >> 24);
            istek[5] = (byte) (COOKIE >> 16);
            istek[6] = (byte) (COOKIE >> 8);
            istek[7] = (byte) COOKIE;
            byte[] tid = Kripto.rastgele(12);
            System.arraycopy(tid, 0, istek, 8, 12);
            soket.send(new DatagramPacket(istek, istek.length, sunucu));
            long son = System.currentTimeMillis() + ms;
            byte[] tampon = new byte[1024];
            soket.setSoTimeout(Math.max(200, ms));
            while (System.currentTimeMillis() < son) {
                try {
                    DatagramPacket p = new DatagramPacket(tampon, tampon.length);
                    soket.receive(p);
                    if (p.getLength() < 20) continue;
                    if (!ayniTid(tampon, tid)) continue;
                    InetSocketAddress sonuc = ayristir(tampon, p.getLength(), tid);
                    if (sonuc != null) {
                        soket.setSoTimeout(eski);
                        return sonuc;
                    }
                } catch (java.net.SocketTimeoutException e) {
                    break;
                }
            }
            soket.setSoTimeout(eski);
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean ayniTid(byte[] b, byte[] tid) {
        for (int i = 0; i < 12; i++) if (b[8 + i] != tid[i]) return false;
        return true;
    }

    /** STUN yanıtını çözüp XOR-MAPPED-ADDRESS (ya da MAPPED-ADDRESS) döndürür. */
    public static InetSocketAddress ayristir(byte[] b, int uzunluk, byte[] tid) {
        if (uzunluk < 20) return null;
        int tur = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
        if (tur != BINDING_YANIT) return null;
        int uz = ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
        int p = 20;
        int sinir = Math.min(uzunluk, 20 + uz);
        while (p + 4 <= sinir) {
            int at = ((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF);
            int al = ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
            int v = p + 4;
            if (v + al > sinir) break;
            boolean xor = at == 0x0020;
            if ((xor || at == 0x0001) && al >= 8) {
                int aile = b[v + 1] & 0xFF;
                int port = ((b[v + 2] & 0xFF) << 8) | (b[v + 3] & 0xFF);
                if (xor) port ^= (COOKIE >> 16);
                int baytSayisi = aile == 2 ? 16 : 4;
                if (al < 4 + baytSayisi) {
                    p = v + ((al + 3) & ~3);
                    continue;
                }
                byte[] ip = new byte[baytSayisi];
                System.arraycopy(b, v + 4, ip, 0, baytSayisi);
                if (xor) {
                    ip[0] ^= (byte) (COOKIE >> 24);
                    ip[1] ^= (byte) (COOKIE >> 16);
                    ip[2] ^= (byte) (COOKIE >> 8);
                    ip[3] ^= (byte) COOKIE;
                    if (aile == 2 && tid != null) {
                        for (int i = 0; i < 12; i++) ip[4 + i] ^= tid[i];
                    }
                }
                try {
                    InetAddress a = InetAddress.getByAddress(ip);
                    if (a instanceof Inet4Address || a instanceof Inet6Address) {
                        return new InetSocketAddress(a, port);
                    }
                } catch (Exception e) {
                    return null;
                }
            }
            p = v + ((al + 3) & ~3);
        }
        return null;
    }

    /** Aday listesi biçimi: IPv4 "a.b.c.d:port", IPv6 "[..]:port". */
    public static String adayMetni(InetSocketAddress a) {
        if (a == null || a.getAddress() == null) return null;
        String h = a.getAddress().getHostAddress();
        if (a.getAddress() instanceof Inet6Address) {
            int p = h.indexOf('%');
            if (p > 0) h = h.substring(0, p);
            return "[" + h + "]:" + a.getPort();
        }
        return h + ":" + a.getPort();
    }
}
