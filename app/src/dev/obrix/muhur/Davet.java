package dev.obrix.muhur;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * Kısa davet kodu ("MHR2|" + base64url) — yalnız sıkı paketleme, şifreleme DEĞİL.
 *
 * Eski biçim (MHR1|uid|nick|SPKI-base64|onion|port → base64) aynı bilgiyi metin olarak
 * taşıyordu: 240–300 karakter. Buradaki paket bilgi kaybı olmadan küçültür:
 *   [sürüm 1] [EC noktası 65] [onion 35] [port 2] [takma ad uzunluğu 1] [takma ad] [CRC16 2]
 *  - uid kodda yok: açık anahtardan yeniden hesaplanır (zaten doğrulama buydu)
 *  - P-256 SPKI'nin sabit 26 baytlık öneki atılır, 65 baytlık nokta taşınır
 *  - .onion adresinin base32 hâli (56 karakter) yerine 35 ham bayt taşınır
 *
 * Sürüm 2 (2.2.0): EC noktası 65 yerine 33 bayt (SEC1 sıkıştırılmış: X + Y paritesi).
 * Y eğri denkleminden geri hesaplanır — bilgi kaybı yok, aynı açık anahtar.
 *   [sürüm 2] [sıkıştırılmış nokta 33] [onion 35] [port 2] [nl 1] [takma ad] [CRC16 2]
 * Toplam 32 bayt (~43 karakter) kısalır. Sürüm 1 kodları hâlâ okunur.
 *
 * Güvenlik değişmez: açık anahtar, onion adresi ve port aynen gider; CRC16 yalnız yazım hatası yakalar.
 */
public final class Davet {
    public static final String ONEK = "MHR2|";
    private static final int SURUM = 2;
    private static final int SURUM_ESKI = 1;
    private static final int NOKTA = 65;
    private static final int SIKISIK = 33;
    private static final int ONION = 35;
    private static final int CRCN = 2;

    private Davet() {
    }

    /** SPKI + takma ad + onion + port → "MHR2|…" (paketlenemezse null). */
    public static String paketle(byte[] pubSpki, String nick, String onion, int port) {
        try {
            byte[] nokta = Hesap.noktaAl(pubSpki);
            if (nokta == null) return null;
            byte[] sikisik = Hesap.noktaSikistir(nokta);
            if (sikisik == null) return null;
            byte[] on = new byte[ONION];
            if (onion != null && !onion.isEmpty()) {
                String ad = onion.toLowerCase(Locale.US).replace(".onion", "");
                byte[] b = Kripto.base32c(ad);
                if (b.length != ONION) return null;
                on = b;
            }
            byte[] nickB = nick == null ? new byte[0] : nick.getBytes(StandardCharsets.UTF_8);
            if (nickB.length > 100) nickB = Arrays.copyOf(nickB, 100);
            ByteArrayOutputStream b = new ByteArrayOutputStream(1 + SIKISIK + ONION + 3 + nickB.length + CRCN);
            b.write(SURUM);
            b.write(sikisik, 0, sikisik.length);
            b.write(on, 0, on.length);
            b.write((port >> 8) & 255);
            b.write(port & 255);
            b.write(nickB.length);
            b.write(nickB, 0, nickB.length);
            byte[] govde = b.toByteArray();
            int c = crc16(govde, govde.length);
            b.write((c >> 8) & 255);
            b.write(c & 255);
            return ONEK + Kripto.b64u(b.toByteArray());
        } catch (Exception e) {
            return null;
        }
    }

    /** "MHR2|…" → {pubB64, nick, onion, port}; bozuksa null. */
    public static Object[] coz(String kod) {
        try {
            if (kod == null) return null;
            String s = kod.trim();
            if (!s.startsWith(ONEK)) return null;
            byte[] d = Kripto.b64uc(s.substring(ONEK.length()));
            int n = d.length;
            if (n < 2 + CRCN) return null;
            if ((crc16(d, n - CRCN) & 0xFFFF) != (((d[n - 2] & 255) << 8) | (d[n - 1] & 255))) return null;
            int surum = d[0] & 255;
            int nk = surum == SURUM ? SIKISIK : (surum == SURUM_ESKI ? NOKTA : -1);
            if (nk < 0) return null;
            int baslik = 1 + nk + ONION + 2 + 1;
            if (n < baslik + CRCN) return null;
            byte[] nokta;
            if (surum == SURUM) {
                nokta = Hesap.noktaAc(Arrays.copyOfRange(d, 1, 1 + nk));
            } else {
                nokta = Arrays.copyOfRange(d, 1, 1 + nk);
            }
            if (nokta == null || nokta.length != 65 || nokta[0] != 4) return null;
            byte[] on = Arrays.copyOfRange(d, 1 + nk, 1 + nk + ONION);
            boolean bos = true;
            for (byte x : on) if (x != 0) { bos = false; break; }
            String onion = "";
            if (!bos) {
                String ad = Kripto.base32(on).toLowerCase(Locale.US);
                if (ad.length() != 56) return null;
                onion = ad + ".onion";
            }
            int port = ((d[1 + nk + ONION] & 255) << 8) | (d[1 + nk + ONION + 1] & 255);
            int nl = d[baslik - 1] & 255;
            if (n != baslik + nl + CRCN) return null;
            String nick = new String(d, baslik, nl, StandardCharsets.UTF_8);
            return new Object[]{Kripto.b64(Hesap.spkiYap(nokta)), nick, onion, port};
        } catch (Exception e) {
            return null;
        }
    }

    private static int crc16(byte[] d, int uz) {
        int c = 0xFFFF;
        for (int i = 0; i < uz; i++) {
            c ^= (d[i] & 255) << 8;
            for (int k = 0; k < 8; k++) {
                c = ((c & 0x8000) != 0) ? ((c << 1) ^ 0x1021) & 0xFFFF : (c << 1) & 0xFFFF;
            }
        }
        return c & 0xFFFF;
    }
}
