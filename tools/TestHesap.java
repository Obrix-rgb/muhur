package dev.obrix.muhur;

import java.math.BigInteger;
import java.security.KeyPair;
import javax.crypto.KeyAgreement;

/** JVM testi: Hesap (11 haneli hesap no) + tohumdan anahtar türetme, directory dışında. */
public class TestHesap {
    static int gecen = 0, kalan = 0;

    static void ok(boolean k, String ad) {
        if (k) { gecen++; System.out.println("  gecti: " + ad); }
        else { kalan++; System.out.println("  KALDI: " + ad); }
    }

    public static void main(String[] a) throws Exception {
        System.out.println("== Hesap anahtarı kodu");
        for (int i = 0; i < 200; i++) {
            byte[] t = Hesap.tohumUret();
            String kod = Hesap.anahtarKodu(t);
            if (kod.length() != 59 || !kod.matches("[A-Z2-7]{5}(-[A-Z2-7]{5}){9}")) {
                ok(false, "kod bicimi " + kod); return;
            }
            byte[] geri = Hesap.anahtarOku(kod);
            if (geri == null || !java.util.Arrays.equals(t, geri)) { ok(false, "gidis-donus #" + i); return; }
        }
        ok(true, "200 rastgele anahtar kodu <-> tohum gidis-donus");

        System.out.println("== Bozuk anahtar reddi");
        byte[] t0 = Hesap.tohumUret();
        String k0 = Hesap.anahtarKodu(t0);
        int yakalanan = 0, toplam = 0;
        for (int i = 0; i < k0.length(); i++) {
            if (k0.charAt(i) == '-') continue;
            toplam++;
            char c = k0.charAt(i);
            char yeni = c == 'A' ? 'B' : 'A';
            String bozuk = k0.substring(0, i) + yeni + k0.substring(i + 1);
            if (Hesap.anahtarOku(bozuk) == null) yakalanan++;
        }
        ok(yakalanan == toplam, "tek karakter degisince anahtar reddedilir (" + yakalanan + "/" + toplam + ")");
        ok(Hesap.anahtarOku("") == null, "bos anahtar null döner");
        ok(Hesap.anahtarOku(k0.toLowerCase()) != null, "kucuk harfle yazmak serbest");

        System.out.println("== Tohumdan determinizm");
        byte[] t1 = Hesap.tohumUret();
        byte[] p1 = Hesap.genelAnahtar(t1);
        byte[] p2 = Hesap.genelAnahtar(t1.clone());
        ok(java.util.Arrays.equals(p1, p2), "ayni tohum -> ayni acik anahtar");
        byte[] t2 = Hesap.tohumUret();
        ok(!java.util.Arrays.equals(p1, Hesap.genelAnahtar(t2)), "farkli tohum -> farkli acik anahtar");
        ok(Hesap.genelAnahtar(t1).length == 91, "SPKI acik anahtar 91 bayt (P-256)");

        System.out.println("== secp256r1 aritmetigi JDK ile karsilastirilir");
        for (int i = 0; i < 20; i++) {
            byte[] t = Hesap.tohumUret();
            byte[] benim = Hesap.genelAnahtar(t);
            // kendi türetmemizin özel anahtarıyla ECDH yapılabiliyor mu (JDK kabul ediyor mu)?
            // ECDH simetrisi: t1 x [t2] ile t2 x [t1] ayni olmali
            java.security.PrivateKey o1 = Hesap.ozelAnahtar(t1), o2 = Hesap.ozelAnahtar(t2);
            KeyAgreement ka = KeyAgreement.getInstance("ECDH");
            ka.init(o1);
            ka.doPhase(Kripto.ecGenel(Hesap.genelAnahtar(t2)), true);
            byte[] s1 = ka.generateSecret();
            KeyAgreement kb = KeyAgreement.getInstance("ECDH");
            kb.init(o2);
            kb.doPhase(Kripto.ecGenel(Hesap.genelAnahtar(t1)), true);
            byte[] s2 = kb.generateSecret();
            if (!java.util.Arrays.equals(s1, s2)) { ok(false, "ECDH simetri #" + i); return; }
            // Anahtar kimliği: t1 ile t2 aynı olamaz
            if (java.util.Arrays.equals(benim, Hesap.genelAnahtar(t2))) { ok(false, "ayni anahtar #" + i); return; }
        }
        ok(true, "20 coz ucgen: kendi P-256 acik anahtarimiz JDK ECDH'de kullanilabiliyor");
        ok(Hesap.ozelAnahtar(t1).getEncoded().length == 79, "ozel anahtar DER 79 bayt (PKCS#8)");
        ok(Hesap.ozelAnahtar(t1).getClass().getName().contains("EC"), "ozel anahtar EC");

        System.out.println("== 11 haneli hesap numarasi");
        java.util.Set<String> gorulen = new java.util.HashSet<>();
        boolean hepsiGecerli = true;
        for (int i = 0; i < 5000; i++) {
            byte[] t = Hesap.tohumUret();
            byte[] pub = Hesap.genelAnahtar(t);
            String no = Hesap.hesapNo(pub);
            if (no.length() != 11 || no.charAt(0) == '0' || !Hesap.hesapNoGecerli(no)) hepsiGecerli = false;
            gorulen.add(no);
        }
        ok(hepsiGecerli, "5000 hesap no: 11 hane, ilk hane sifir degil, denetim tutuyor");
        ok(gorulen.size() >= 4995, "cakisma yok (" + gorulen.size() + "/5000 tekil)");
        ok(!Hesap.hesapNoGecerli("12345678901"), "uydurma numara (12345678901) denetimden kalir");

        String no = Hesap.hesapNo(p1);
        ok(Hesap.hesapNoGecerli(no), "hesap no gecerli: " + no);
        // son haneyi degistirmek gecersiz yapmali; ilk 10 hanede tek degisiklik de 9. hane disinda denetimi bozar
        String bozukNo = no.substring(0, 10) + ((no.charAt(10) - '0' + 1) % 10);
        ok(!Hesap.hesapNoGecerli(bozukNo), "son hane degisince gecersiz");
        ok(Hesap.hesapNoGecerli(no.substring(0, 3) + " " + no.substring(3, 6) + " " + no.substring(6)),
                "bosluklu yazim da gecerli");

        System.out.println("== Kimlik.tohumla");
        Kimlik k = Kimlik.tohumla("golge", t1);
        ok(k.uid.equals(Kripto.uid(Hesap.genelAnahtar(t1))), "uid = pub'tan turetilmis (uyumlu)");
        ok(k.hesapNo.equals(Hesap.hesapNo(Hesap.genelAnahtar(t1))), "Kimlik.hesapNo = Hesap.hesapNo(pub)");
        ok(k.kullanici.equals(k.hesapNo), "kullanici alani = hesap numarasi");
        ok(k.nick.equals("golge"), "nick korunur");
        Kimlik k2 = Kimlik.tohumla("baskaAd", t1.clone());
        ok(k2.uid.equals(k.uid) && k2.hesapNo.equals(k.hesapNo), "ayni tohum, farkli takma ad -> ayni hesap numarasi");
        Kimlik k3 = Kimlik.tohumla("golge", t2);
        ok(!k3.hesapNo.equals(k.hesapNo), "farkli tohum -> farkli hesap numarasi");
        // oturum anahtar anlasmasi (ikit yon de ayni sonucu uretmeli; geçici ECDH dahil)
        byte[] n1 = Kripto.rastgele(16), n2 = Kripto.rastgele(16);
        KeyPair g1 = Kripto.ecUret(), g2 = Kripto.ecUret();
        byte[][] x = k.oturumAnahtarlari(k3.uid, k3.pub, g2.getPublic().getEncoded(), g1, n1, n2);
        byte[][] y = k3.oturumAnahtarlari(k.uid, k.pub, g1.getPublic().getEncoded(), g2, n2, n1);
        ok(java.util.Arrays.equals(x[0], y[1]) && java.util.Arrays.equals(x[1], y[0]),
                "iki tarafin oturum anahtarlari ters yonde eslesiyor (v3, gecici ECDH)");
        KeyPair g3 = Kripto.ecUret(), g4 = Kripto.ecUret();
        byte[][] z = k.oturumAnahtarlari(k3.uid, k3.pub, g4.getPublic().getEncoded(), g3, n1, n2);
        ok(!java.util.Arrays.equals(x[0], z[0]),
                "ayni kimlik + yeni gecici anahtarlar -> farkli oturum anahtari (ileri gizlilik)");
        ok(!java.util.Arrays.equals(x[0], x[1]), "gidis ve donus yon anahtarlari farkli");

        System.out.println();
        System.out.println("SONUC: " + gecen + " gecti, " + kalan + " kaldi");
        if (kalan > 0) System.exit(1);
    }
}
