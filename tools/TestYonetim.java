package dev.obrix.muhur;

/** JVM testi: grup yöneticisi sertifikası (ECDSA imza) — taklit edilemezlik. */
public class TestYonetim {
    static int gecen = 0, kalan = 0;
    static void ok(boolean k, String ad) {
        if (k) { gecen++; System.out.println("  gecti: " + ad); }
        else { kalan++; System.out.println("  KALDI: " + ad); }
    }
    static byte[] veri(String gid, String uid) {
        return ("muhur-grup-kurucu|" + gid + "|" + uid).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
    public static void main(String[] a) throws Exception {
        Kimlik A = Kimlik.tohumla("kurucu", Hesap.tohumUret());
        Kimlik B = Kimlik.tohumla("uye", Hesap.tohumUret());
        String gid = "g_123";
        byte[] sig = A.imzala(veri(gid, A.uid));
        ok(sig != null && sig.length > 60, "imza üretildi (" + (sig == null ? 0 : sig.length) + " bayt)");
        ok(Kripto.imzaDogrula(Kripto.ecGenel(A.pub), veri(gid, A.uid), sig), "kurucunun imzası kendi açık anahtarıyla doğrulandı");
        ok(!Kripto.imzaDogrula(Kripto.ecGenel(B.pub), veri(gid, A.uid), sig), "başkasının anahtarıyla doğrulanmıyor");
        ok(!Kripto.imzaDogrula(Kripto.ecGenel(A.pub), veri(gid, B.uid), sig), "uid değiştirilince imza geçersiz");
        ok(!Kripto.imzaDogrula(Kripto.ecGenel(A.pub), veri("g_999", A.uid), sig), "gid değiştirilince imza geçersiz");
        // Saldırgan: kendini kurucu gibi gösteren sertifika üretmeye çalışır (B'nin anahtarıyla A adına)
        byte[] sahte = B.imzala(veri(gid, A.uid));
        ok(!Kripto.imzaDogrula(Kripto.ecGenel(A.pub), veri(gid, A.uid), sahte), "B, A adına sahte sertifika üretemiyor");
        // Bozuk imza
        byte[] bozuk = sig.clone(); bozuk[bozuk.length / 2] ^= 0x55;
        ok(!Kripto.imzaDogrula(Kripto.ecGenel(A.pub), veri(gid, A.uid), bozuk), "bozuk imza reddedildi");
        ok(!Kripto.imzaDogrula(Kripto.ecGenel(A.pub), veri(gid, A.uid), new byte[0]), "boş imza reddedildi");
        System.out.println("\nSONUC: " + gecen + " gecti, " + kalan + " kaldi");
        if (kalan > 0) System.exit(1);
    }
}
