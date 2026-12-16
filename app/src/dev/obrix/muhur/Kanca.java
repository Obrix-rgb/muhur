package dev.obrix.muhur;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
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

    private void elSikis() throws IOException {
        byte[] rastgele = Kripto.rastgele(16);
        Kimlik.yaz(this.out, 0, Json.yaz(Json.nesne("t", "merhaba", "v", 2, "uid", this.ben.uid, "nick", this.ben.nick, "pub", this.ben.pubB64(), "nonce", Kripto.b64u(rastgele))).getBytes("UTF-8"));
        int[] okuBaslik = Kimlik.okuBaslik(this.in);
        if (okuBaslik[0] != 0) {
            throw new IOException("el sıkışmada şifreli çerçeve");
        }
        Map<String, Object> nesneOku = Json.nesneOku(new String(Kimlik.tamOku(this.in, okuBaslik[1]), "UTF-8"));
        if (!"merhaba".equals(Json.al(nesneOku, "t", ""))) {
            throw new IOException("el sıkışma hatası");
        }
        if (Json.alSayi(nesneOku, "v", 0L) != 2) {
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
        byte[][] oturumAnahtarlari = this.ben.oturumAnahtarlari(al, b64c, rastgele, b64uc);
        this.gonderZincir = new Zincir(oturumAnahtarlari[0]);
        this.alZincir = new Zincir(oturumAnahtarlari[1]);
        this.uid = al;
        this.pub = b64c;
        this.nick = Json.al(nesneOku, "nick", al);
        gonderJson(Json.nesne("t", "hos", "uid", this.ben.uid, "nick", this.ben.nick));
    }

    private void isle(int i, byte[] bArr) throws IOException {
        if (i == 0) {
            throw new IOException("şifresiz çerçeve reddedildi");
        }
        if (bArr.length < 32) {
            throw new IOException("kısa çerçeve");
        }
        long j = ((bArr[0] & 255) << 24) | ((bArr[1] & 255) << 16) | ((bArr[2] & 255) << 8) | (bArr[3] & 255);
        byte[] copyOfRange = Arrays.copyOfRange(bArr, 4, 16);
        byte[] copyOfRange2 = Arrays.copyOfRange(bArr, 16, bArr.length);
        if (j < this.alZincir.sayac()) {
            return;
        }
        byte[] ilerle = this.alZincir.ilerle(j);
        if (ilerle == null) {
            throw new IOException("sayaç atlaması reddedildi");
        }
        try {
            byte[] coz = Kripto.coz(ilerle, copyOfRange, copyOfRange2);
            if (i == 1) {
                Map<String, Object> nesneOku = Json.nesneOku(new String(coz, "UTF-8"));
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
        } catch (Exception unused) {
            throw new IOException("şifre çözülemedi");
        }
    }

    private byte[] cercevele(byte[] bArr) {
        long sayac;
        byte[] sonraki;
        synchronized (this.gonderZincir) {
            sayac = this.gonderZincir.sayac();
            sonraki = this.gonderZincir.sonraki();
        }
        byte[] rastgele = Kripto.rastgele(12);
        byte[] sifrele = Kripto.sifrele(sonraki, rastgele, bArr);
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
            Kimlik.yaz(this.out, 1, cercevele(bytes));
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
            Kimlik.yaz(this.out, 2, cercevele(bArr2));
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
}
