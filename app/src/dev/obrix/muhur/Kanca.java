package dev.obrix.muhur;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Kanca {
    private final String adres;
    private Zincir alZincir;
    private final Kimlik ben;
    private Zincir gonderZincir;
    private volatile boolean hazir;
    private final InputStream in;
    private volatile boolean kapali;
    private final Olay olay;
    private final OutputStream out;
    private final Socket soket;
    private volatile String uid = "";
    private volatile String nick = "";
    private volatile byte[] pub = new byte[0];
    private volatile String hedefAd = "";
    private final Object yazKilit = new Object();
    private Ratchet ratchet;
    private volatile Ratchet.Aday yedekAday;
    private volatile byte[] sonCerceve;

    public interface Olay {
        void cerceve(Kanca kanca, int i, Map<String, Object> map, byte[] bArr);

        void hazir(Kanca kanca);

        void kapandi(Kanca kanca, String str);
    }

    public Kanca(Socket socket, Kimlik kimlik, Olay olay) throws IOException {
        this.soket = socket;
        this.ben = kimlik;
        this.olay = olay;
        this.adres = socket.getInetAddress() == null ? "?" : socket.getInetAddress().getHostAddress();
        try {
            socket.setTcpNoDelay(true);
            socket.setKeepAlive(true);
            socket.setSoTimeout(20000);
        } catch (Exception unused) {
        }
        this.in = new BufferedInputStream(socket.getInputStream(), 65536);
        this.out = new BufferedOutputStream(socket.getOutputStream(), 65536);
        Thread thread = new Thread(new Runnable() { // from class: dev.obrix.muhur.Kanca$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                Kanca.this.dongu();
            }
        }, "kanca-" + this.adres);
        thread.setDaemon(true);
        thread.start();
    }

    public String uid() {
        return this.uid;
    }

    public String nick() {
        return this.nick;
    }

    public byte[] pub() {
        return this.pub;
    }

    public String adres() {
        return this.hedefAd.isEmpty() ? this.adres : this.hedefAd;
    }

    public void hedefAd(String str) {
        if (str == null) {
            str = "";
        }
        this.hedefAd = str;
    }

    public int port() {
        return this.soket.getPort();
    }

    public boolean hazir() {
        return this.hazir && !this.kapali;
    }

    public boolean kapali() {
        return this.kapali;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void dongu() {
        try {
            elSikis();
            this.soket.setSoTimeout(0);
            while (!this.kapali) {
                int[] okuBaslik = Kimlik.okuBaslik(this.in);
                isle(okuBaslik[0], Kimlik.tamOku(this.in, okuBaslik[1]));
            }
        } catch (Exception e) {
            kapat(kisaMesaj(e));
        }
    }

    private static String kisaMesaj(Exception exc) {
        String message = exc.getMessage();
        if (message == null || message.isEmpty()) {
            message = exc.getClass().getSimpleName();
        }
        return message.length() > 120 ? message.substring(0, 120) : message;
    }

    /**
     * Çerçeve sürüm 3 el sıkışması: iki taraf da sahte (sağlam) olmayan "merhaba"yı yollar,
     * kimlik açık anahtarının yanı sıra OTURUM BAŞINA üretilen geçici açık anahtarı (epub)
     * paylaşır. Oturum anahtarı iki ECDH'den türetilir (kimlik × kimlik + geçici × geçici).
     * Geçici özel anahtar yalnızca bu metottan çıkar ve saklanmaz → ileri gizlilik.
     */
    private void elSikis() throws IOException {
        byte[] rastgele = Kripto.rastgele(16);
        KeyPair gecici = Kripto.ecUret();
        String epub = Kripto.b64(gecici.getPublic().getEncoded());
        Kimlik.yaz(this.out, 0, Json.yaz(Json.nesne("t", "merhaba", "v", 4, "uid", this.ben.uid,
                "nick", this.ben.nick, "pub", this.ben.pubB64(), "nonce", Kripto.b64u(rastgele),
                "epub", epub)).getBytes("UTF-8"));
        int[] okuBaslik = Kimlik.okuBaslik(this.in);
        if (okuBaslik[0] != 0) {
            throw new IOException("el sıkışmada şifreli çerçeve");
        }
        Map<String, Object> nesneOku = Json.nesneOku(new String(Kimlik.tamOku(this.in, okuBaslik[1]), "UTF-8"));
        if (!"merhaba".equals(Json.al(nesneOku, "t", ""))) {
            throw new IOException("el sıkışma hatası");
        }
        long surum = Json.alSayi(nesneOku, "v", 0L);
        if (surum == 2) {
            throw new IOException("karşı taraf çok eski sürüm — iki cihaz da güncellenmeli");
        }
        if (surum == 3) {
            throw new IOException("karşı taraf Mühür 2.6.0 öncesi sürümde — iki cihaz da güncellenmeli");
        }
        if (surum != 4) {
            throw new IOException("sürüm uyumsuz");
        }
        byte[] b64c = Kripto.b64c(Json.al(nesneOku, "pub", ""));
        String al = Json.al(nesneOku, "uid", "");
        if (b64c.length == 0) {
            throw new IOException("açık anahtar yok");
        }
        if (!Kripto.uid(b64c).equals(al)) {
            throw new IOException("kimlik uyuşmuyor");
        }
        if (al.equals(this.ben.uid)) {
            throw new IOException("kendine bağlantı");
        }
        byte[] b64uc = Kripto.b64uc(Json.al(nesneOku, "nonce", ""));
        if (b64uc.length != 16) {
            throw new IOException("nonce geçersiz");
        }
        byte[] karsiGecici = Kripto.b64c(Json.al(nesneOku, "epub", ""));
        if (karsiGecici.length < 60 || karsiGecici.length > 200) {
            throw new IOException("geçici anahtar geçersiz");
        }
        byte[][] oturumAnahtarlari;
        try {
            oturumAnahtarlari = this.ben.oturumAnahtarlari(al, b64c, karsiGecici, gecici, rastgele, b64uc);
        } catch (RuntimeException e) {
            throw new IOException("geçici anahtar geçersiz");
        }
        this.gonderZincir = new Zincir(oturumAnahtarlari[0]);
        this.alZincir = new Zincir(oturumAnahtarlari[1]);
        // Ratchet kökü: iki taraf da aynı (A→B) zincir anahtarından türetir
        byte[] kok = (this.ben.uid.compareTo(al) <= 0 ? this.gonderZincir : this.alZincir).kok();
        this.ratchet = new Ratchet(kok, gecici, karsiGecici);
        this.uid = al;
        this.pub = b64c;
        this.nick = Json.al(nesneOku, "nick", al);
        gonderJson(Json.nesne("t", "hos", "uid", this.ben.uid, "nick", this.ben.nick));
    }

    /**
     * Ek doğrulama verisi (AAD): çerçeve türü ve iki tarafın uid'si. Şifreli gövdeye bağlanır;
     * bir saldırgan çerçeve türünü değiştiremez ya da başka oturuma/kişiye taşıyamaz.
     */
    private byte[] aad(int tur) {
        String a = this.ben.uid.compareTo(this.uid) <= 0 ? this.ben.uid : this.uid;
        String b = this.ben.uid.compareTo(this.uid) <= 0 ? this.uid : this.ben.uid;
        return Kripto.birlestir("obx4-aad|".getBytes(StandardCharsets.UTF_8),
                new byte[]{(byte) tur}, a.getBytes(StandardCharsets.UTF_8),
                new byte[]{0}, b.getBytes(StandardCharsets.UTF_8));
    }

    private void isle(int i, byte[] bArr) throws IOException {
        if (i == 0) {
            throw new IOException("şifresiz çerçeve reddedildi");
        }
        if (i == 3 && !this.hazir) {
            throw new IOException("ratchet erken");
        }
        if (bArr.length < 32) {
            return; // kısa çerçeve: sessizce düşür, bağlantı kapanmaz
        }
        long j = ((bArr[0] & 255) << 24) | ((bArr[1] & 255) << 16) | ((bArr[2] & 255) << 8) | (bArr[3] & 255);
        byte[] nonce = Arrays.copyOfRange(bArr, 4, 16);
        byte[] sifreli = Arrays.copyOfRange(bArr, 16, bArr.length);
        byte[] coz = cozCerceve(j, nonce, sifreli, i);
        if (coz == null) {
            return; // sayaç sınırı / GCM tutmadı: sessiz düşür, hazir korunur, döngü sürer
        }
        if (i == 3) {
            Map<String, Object> r;
            try {
                r = Json.nesneOku(new String(coz, "UTF-8"));
            } catch (Exception e) {
                return;
            }
            if ("ratchet".equals(Json.al(r, "t", ""))) {
                ratchetAl(r);
            }
            return;
        }
        if (i == 1) {
            Map<String, Object> nesneOku;
            try {
                nesneOku = Json.nesneOku(new String(coz, "UTF-8"));
            } catch (Exception e) {
                return;
            }
            if (!this.hazir) {
                if (!"hos".equals(Json.al(nesneOku, "t", ""))) {
                    throw new IOException("hos bekleniyordu");
                }
                this.hazir = true;
                this.olay.hazir(this);
                return;
            }
            this.olay.cerceve(this, 1, nesneOku, null);
            return;
        }
        if (i == 2) {
            if (coz.length < 5) {
                throw new IOException("ikili çerçeve kısa");
            }
            int i2 = ((coz[0] & 255) << 24) | ((coz[1] & 255) << 16) | ((coz[2] & 255) << 8) | (coz[3] & 255);
            if (i2 < 2 || i2 > coz.length - 4) {
                throw new IOException("ikili başlık bozuk");
            }
            this.olay.cerceve(this, 2, Json.nesneOku(new String(coz, 4, i2, "UTF-8")), Arrays.copyOfRange(coz, i2 + 4, coz.length));
        }
    }

    /**
     * Çerçeveyi çözer. Sayaç atlaması yumuşak sınırı aşarsa ya da GCM tutmazsa null döner;
     * çağıran çerçeveyi sessiz düşürür (bağlantı kapanmaz, hazir korunur).
     */
    private byte[] cozCerceve(long j, byte[] nonce, byte[] sifreli, int tur) {
        Zincir zincir = this.alZincir;
        byte[] anahtar = zincir.denemeAnahtari(j);
        if (anahtar != null) {
            try {
                byte[] acik = Kripto.aesGcm(anahtar, nonce, sifreli, false, aad(tur));
                zincir.ilerleYumusak(j);
                return acik;
            } catch (Exception ignored) {
            } finally {
                Arrays.fill(anahtar, (byte) 0);
            }
        }
        // Eşzamanlı ratchet'te doğru alma zinciri ikinci aday olabilir
        Ratchet.Aday a = this.yedekAday;
        if (a != null) {
            byte[] k2 = a.zincir.denemeAnahtari(j);
            if (k2 != null) {
                try {
                    byte[] acik = Kripto.aesGcm(k2, nonce, sifreli, false, aad(tur));
                    a.zincir.ilerleYumusak(j);
                    this.alZincir = a.zincir;
                    this.ratchet.kokAyarla(a.kok);
                    this.yedekAday = null;
                    return acik;
                } catch (Exception ignored) {
                } finally {
                    Arrays.fill(k2, (byte) 0);
                }
            }
        }
        return null;
    }

    /** Tür 3 ratchet çerçevesi: eşin yeni DH anahtarından yeni alma zinciri(leri). */
    private void ratchetAl(Map<String, Object> r) {
        Ratchet rt = this.ratchet;
        if (rt == null) return;
        byte[] dh = Kripto.b64c(Json.al(r, "dh", ""));
        java.util.List<Ratchet.Aday> adaylar = rt.al(this.ben.uid, this.uid, dh);
        if (adaylar == null || adaylar.isEmpty()) {
            return; // geçersiz dh: durum değişmedi
        }
        rt.oncekiAl(this.alZincir);
        Ratchet.Aday ilk = adaylar.get(0);
        this.alZincir = ilk.zincir;
        rt.kokAyarla(ilk.kok);
        this.yedekAday = adaylar.size() > 1 ? adaylar.get(1) : null;
    }

    /** Gerekirse tür 3 ratchet çerçevesini gönderir ve yeni gönderme zincirine geçer. */
    private void ratchetBelki() throws IOException {
        Ratchet rt = this.ratchet;
        if (rt == null || !this.hazir) return;
        if (!rt.tetik(System.currentTimeMillis())) return;
        Object[] sonuc = rt.gonder(this.ben.uid, this.uid);
        if (sonuc == null) return;
        // tür 3 çerçeve ESKİ zincirle gider; yeni zincir ondan sonra yürürlüğe girer
        byte[] govde = Json.yaz(Json.nesne("t", "ratchet", "dh", sonuc[0])).getBytes("UTF-8");
        Kimlik.yaz(this.out, 3, cercevele(govde, 3));
        this.gonderZincir = new Zincir((byte[]) sonuc[1]);
    }

    private byte[] cercevele(byte[] bArr, int tur) {
        long sayac;
        byte[] sonraki;
        synchronized (this.gonderZincir) {
            sayac = this.gonderZincir.sayac();
            sonraki = this.gonderZincir.sonraki();
        }
        byte[] rastgele = Kripto.rastgele(12);
        byte[] sifrele;
        try {
            sifrele = Kripto.sifreleGcm(sonraki, rastgele, bArr, aad(tur));
        } finally {
            Arrays.fill(sonraki, (byte) 0);
        }
        byte[] bArr2 = new byte[sifrele.length + 16];
        bArr2[0] = (byte) (sayac >>> 24);
        bArr2[1] = (byte) (sayac >>> 16);
        bArr2[2] = (byte) (sayac >>> 8);
        bArr2[3] = (byte) sayac;
        System.arraycopy(rastgele, 0, bArr2, 4, 12);
        System.arraycopy(sifrele, 0, bArr2, 16, sifrele.length);
        return bArr2;
    }

    public void gonderJson(Map<String, Object> map) throws IOException {
        if (this.kapali) {
            throw new IOException("kanca kapalı");
        }
        byte[] bytes = Json.yaz(map).getBytes("UTF-8");
        synchronized (this.yazKilit) {
            ratchetBelki();
            byte[] cerceve = cercevele(bytes, 1);
            this.sonCerceve = cerceve;
            Kimlik.yaz(this.out, 1, cerceve);
            if (this.ratchet != null) this.ratchet.gonderildi();
        }
    }

    public void gonderIkili(Map<String, Object> map, byte[] bArr) throws IOException {
        if (this.kapali) {
            throw new IOException("kanca kapalı");
        }
        byte[] bytes = Json.yaz(map).getBytes("UTF-8");
        byte[] bArr2 = new byte[bytes.length + 4 + bArr.length];
        bArr2[0] = (byte) (bytes.length >>> 24);
        bArr2[1] = (byte) (bytes.length >>> 16);
        bArr2[2] = (byte) (bytes.length >>> 8);
        bArr2[3] = (byte) bytes.length;
        System.arraycopy(bytes, 0, bArr2, 4, bytes.length);
        System.arraycopy(bArr, 0, bArr2, bytes.length + 4, bArr.length);
        synchronized (this.yazKilit) {
            ratchetBelki();
            Kimlik.yaz(this.out, 2, cercevele(bArr2, 2));
            if (this.ratchet != null) this.ratchet.gonderildi();
        }
    }

    public void kapat(String str) {
        if (this.kapali) {
            return;
        }
        this.kapali = true;
        this.hazir = false;
        try {
            this.soket.close();
        } catch (IOException unused) {
        }
        try {
            this.olay.kapandi(this, str);
        } catch (Exception unused2) {
        }
    }

    public Map<String, Object> ozet() {
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        linkedHashMap.put("uid", this.uid);
        linkedHashMap.put("nick", this.nick);
        linkedHashMap.put("adres", adres());
        linkedHashMap.put("durum", this.hazir ? "bagli" : "baglaniyor");
        return linkedHashMap;
    }

    // ---------------- test kancaları (üretimde kullanılmaz) ----------------

    /** Sonraki gönderimde ratchet zorlar. */
    void testRatchetZorla() {
        Ratchet rt = this.ratchet;
        if (rt != null) rt.zorla();
    }

    /** Son gönderilen tür 1 çerçevenin ham baytları (eski zincir çerçevesi sınaması için). */
    byte[] testSonCerceve() {
        return this.sonCerceve;
    }

    /** Ham çerçeve yazar (sahte sayaç / sahte şifreli gövde). */
    void testHamCerceve(int tur, byte[] govde) throws IOException {
        synchronized (this.yazKilit) {
            Kimlik.yaz(this.out, tur, govde);
        }
    }

    /** Verilen dh ile tür 3 ratchet çerçevesi (bozuk dh sınaması için). */
    void testRatchetDh(String dhB64) throws IOException {
        byte[] govde = Json.yaz(Json.nesne("t", "ratchet", "dh", dhB64)).getBytes("UTF-8");
        synchronized (this.yazKilit) {
            Kimlik.yaz(this.out, 3, cercevele(govde, 3));
        }
    }

    /** Sahte şifreli çerçeve gövdesi: [4B sayaç][12B rastgele nonce][rastgele ct]. */
    static byte[] testSahteGovde(long sayac, int ctUzunluk) {
        int n = Math.max(1, ctUzunluk);
        byte[] b = new byte[16 + n];
        b[0] = (byte) (sayac >>> 24);
        b[1] = (byte) (sayac >>> 16);
        b[2] = (byte) (sayac >>> 8);
        b[3] = (byte) sayac;
        byte[] r = Kripto.rastgele(12);
        System.arraycopy(r, 0, b, 4, 12);
        byte[] c = Kripto.rastgele(n);
        System.arraycopy(c, 0, b, 16, n);
        return b;
    }

    /** Bir sonraki gelen çerçeve için alma zinciri sayacı (test). */
    long testAlSayac() {
        return this.alZincir.sayac();
    }

    Ratchet testRatchet() {
        return this.ratchet;
    }
}
