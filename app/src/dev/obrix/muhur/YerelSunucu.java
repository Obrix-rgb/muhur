package dev.obrix.muhur;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class YerelSunucu {
    private volatile boolean calisiyor;
    private final Cekirdek cekirdek;
    private final Context ctx;
    private final String jeton = Kripto.hex(Kripto.rastgele(12));
    private int port;
    private ServerSocket ss;

    public YerelSunucu(Context context) {
        this.ctx = context.getApplicationContext();
        this.cekirdek = Cekirdek.al(context);
    }

    public void basla() throws IOException {
        ServerSocket serverSocket = new ServerSocket(0, 24, InetAddress.getByName("127.0.0.1"));
        this.ss = serverSocket;
        this.port = serverSocket.getLocalPort();
        this.calisiyor = true;
        Thread thread = new Thread(new Runnable() { // from class: dev.obrix.muhur.YerelSunucu$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                YerelSunucu.this.dongu();
            }
        }, "yerel-sunucu");
        thread.setDaemon(true);
        thread.start();
    }

    public String url() {
        return "http://127.0.0.1:" + this.port + "/" + this.jeton + "/";
    }

    public void dur() {
        this.calisiyor = false;
        try {
            ServerSocket serverSocket = this.ss;
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException unused) {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void dongu() {
        while (this.calisiyor) {
            try {
                final Socket accept = this.ss.accept();
                Thread thread = new Thread(new Runnable() { // from class: dev.obrix.muhur.YerelSunucu$$ExternalSyntheticLambda0
                    @Override // java.lang.Runnable
                    public final void run() {
                        YerelSunucu.this.istek(accept);
                    }
                }, "yerel-istek");
                thread.setDaemon(true);
                thread.start();
            } catch (Exception unused) {
                if (!this.calisiyor) {
                    return;
                } else {
                    try {
                        Thread.sleep(200L);
                    } catch (InterruptedException unused2) {
                    }
                }
            }
        }
    }

    /* Yerel HTTP isteği: /<jeton>/index.html, /<jeton>/ui/..., /<jeton>/m/<medya Kimliği> */
    private void istek(Socket soket) {
        try (Socket s = soket) {
            s.setSoTimeout(15000);
            InputStream giris = s.getInputStream();
            OutputStream cikis = s.getOutputStream();
            String basliklar = baslikOku(giris);
            if (basliklar == null || basliklar.isEmpty()) return;
            String[] satirlar = basliklar.split("\r\n");
            String[] ilk = satirlar[0].split(" ");
            if (ilk.length < 2) {
                yaz(cikis, "400 Bad Request", "text/plain", new byte[0]);
                return;
            }
            String yontem = ilk[0].toUpperCase();
            String hedef = ilk[1];
            long bas = -1L;
            long son = -1L;
            for (int i = 1; i < satirlar.length; i++) {
                String satir = satirlar[i];
                int iki = satir.indexOf(':');
                if (iki <= 0) continue;
                if (!"range".equalsIgnoreCase(satir.substring(0, iki).trim())) continue;
                String deger = satir.substring(iki + 1).trim();
                if (deger.toLowerCase().startsWith("bytes=")) deger = deger.substring(6).trim();
                int tire = deger.indexOf('-');
                if (tire < 0) continue;
                try {
                    String a = deger.substring(0, tire).trim();
                    String b = deger.substring(tire + 1).trim();
                    if (!a.isEmpty()) bas = Long.parseLong(a);
                    if (!b.isEmpty()) son = Long.parseLong(b);
                } catch (Exception ignored) {
                }
            }
            int soru = hedef.indexOf('?');
            if (soru >= 0) hedef = hedef.substring(0, soru);
            String onEk = "/" + this.jeton;
            if (!hedef.startsWith(onEk + "/")) {
                yaz(cikis, "403 Forbidden", "text/plain", new byte[0]);
                return;
            }
            String yol = yuzdeCoz(hedef.substring(onEk.length() + 1));
            if (yol.contains("..")) {
                yaz(cikis, "403 Forbidden", "text/plain", new byte[0]);
                return;
            }
            if (yol.startsWith("m/")) {
                medya(cikis, yol.substring(2), yontem, bas, son);
                return;
            }
            if (yol.isEmpty()) yol = "ui/index.html";
            else if (yol.endsWith("/")) yol = yol + "index.html";
            arayuz(cikis, yol, yontem);
        } catch (Exception ignored) {
        }
    }

    private static String baslikOku(InputStream giris) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int durum = 0;
        while (b.size() < 16384) {
            int c = giris.read();
            if (c < 0) break;
            b.write(c);
            if (durum == 0 && c == '\r') durum = 1;
            else if (durum == 1 && c == '\n') durum = 2;
            else if (durum == 2 && c == '\r') durum = 3;
            else if (durum == 3 && c == '\n') return new String(b.toByteArray(), StandardCharsets.UTF_8);
            else durum = c == '\r' ? 1 : 0;
        }
        return b.size() == 0 ? null : new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String yuzdeCoz(String str) {
        if (str == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            if (c == '%' && i + 2 < str.length()) {
                try {
                    b.write(Integer.parseInt(str.substring(i + 1, i + 3), 16));
                    i += 2;
                    continue;
                } catch (Exception ignored) {
                }
            }
            if (c < 128) b.write(c);
            else {
                byte[] u = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                b.write(u, 0, u.length);
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private void arayuz(OutputStream outputStream, String str, String str2) throws IOException {
        if (str.contains("..")) {
            yaz(outputStream, "403 Forbidden", "text/plain", new byte[0]);
            return;
        }
        try {
            InputStream open = this.ctx.getAssets().open(str);
            try {
                byte[] oku = oku(open);
                if (open != null) {
                    open.close();
                }
                yaz(outputStream, "200 OK", tur(str), oku);
            } finally {
            }
        } catch (IOException unused) {
            yaz(outputStream, "404 Not Found", "text/plain", "yok".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void medya(OutputStream outputStream, String str, String str2, long j, long j2) throws IOException {
        if (!str.matches("[A-Za-z0-9_.-]{1,80}")) {
            yaz(outputStream, "400 Bad Request", "text/plain", new byte[0]);
            return;
        }
        File medyaDosya = this.cekirdek.medyaDosya(str);
        if (!medyaDosya.exists() || !medyaDosya.isFile()) {
            yaz(outputStream, "404 Not Found", "text/plain", "yok".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String dosyaMime = this.cekirdek.depo.dosyaMime(str);
        if (dosyaMime == null || dosyaMime.isEmpty() || "application/octet-stream".equals(dosyaMime)) {
            dosyaMime = tahminMime(medyaDosya);
        }
        long length = medyaDosya.length();
        long min = j < 0 ? 0L : Math.min(j, length);
        long min2 = j2 < 0 ? length - 1 : Math.min(j2, length - 1);
        if (min > min2) {
            min = 0;
        }
        long j3 = (min2 - min) + 1;
        boolean z = j >= 0 || j2 >= 0;
        StringBuilder sb = new StringBuilder("HTTP/1.1 ");
        sb.append(z ? "206 Partial Content" : "200 OK");
        sb.append("\r\nContent-Type: ");
        sb.append(dosyaMime);
        sb.append("\r\nContent-Length: ");
        sb.append(j3);
        sb.append("\r\nAccept-Ranges: bytes\r\n");
        if (z) {
            sb.append("Content-Range: bytes ");
            sb.append(min);
            sb.append('-');
            sb.append(min2);
            sb.append('/');
            sb.append(length);
            sb.append("\r\n");
        }
        sb.append("Cache-Control: no-store\r\nConnection: close\r\n\r\n");
        outputStream.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        if ("HEAD".equals(str2)) {
            outputStream.flush();
            return;
        }
        RandomAccessFile randomAccessFile = new RandomAccessFile(medyaDosya, "r");
        try {
            randomAccessFile.seek(min);
            byte[] bArr = new byte[65536];
            while (j3 > 0) {
                int read = randomAccessFile.read(bArr, 0, (int) Math.min(65536, j3));
                if (read <= 0) {
                    break;
                }
                outputStream.write(bArr, 0, read);
                j3 -= read;
            }
            randomAccessFile.close();
        } finally {
        }
    }

    private static byte[] oku(InputStream inputStream) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] bArr = new byte[8192];
        while (true) {
            int read = inputStream.read(bArr);
            if (read <= 0) {
                return byteArrayOutputStream.toByteArray();
            }
            byteArrayOutputStream.write(bArr, 0, read);
        }
    }

    private void yaz(OutputStream outputStream, String str, String str2, byte[] bArr) throws IOException {
        outputStream.write(("HTTP/1.1 " + str + "\r\nContent-Type: " + str2 + "\r\nContent-Length: " + bArr.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        outputStream.write(bArr);
    }

    private static String tur(String str) {
        String lowerCase = str.toLowerCase();
        if (lowerCase.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (lowerCase.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (lowerCase.endsWith(".js")) {
            return "application/javascript; charset=utf-8";
        }
        if (lowerCase.endsWith(".json")) {
            return "application/json; charset=utf-8";
        }
        if (lowerCase.endsWith(".png")) {
            return "image/png";
        }
        if (lowerCase.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lowerCase.endsWith(".woff2")) {
            return "font/woff2";
        }
        if (lowerCase.endsWith(".jpg") || lowerCase.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        return "application/octet-stream";
    }

    /** Dosya başlığından MIME (gönderilmeden önceki bekleyen dosya önizlemesi için). */
    private static String tahminMime(File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[12];
            int n = in.read(b);
            if (n >= 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "image/gif";
            if (n >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
            if (n >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return "image/jpeg";
            if (n >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[8] == 'W' && b[9] == 'E') return "image/webp";
        } catch (Throwable ignored) {
        }
        return "application/octet-stream";
    }
}
