package dev.obrix.muhur;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Tor {
    private static Tor ORNEK;
    private long baslangic;
    private volatile boolean calisiyor;
    private final Context ctx;
    private volatile boolean durduruldu;
    private Thread gozcu;
    private volatile boolean hazir;
    private volatile int lanPort;
    private Thread okuyucu;
    private Process proc;
    private final List<String> gunluk = new CopyOnWriteArrayList();
    private volatile String onion = "";
    private volatile String sonHata = "";

    public static synchronized Tor al(Context context) {
        Tor tor;
        synchronized (Tor.class) {
            if (ORNEK == null) {
                ORNEK = new Tor(context.getApplicationContext());
            }
            tor = ORNEK;
        }
        return tor;
    }

    public static boolean onionMu(String str) {
        return Socks.onionMu(str);
    }

    private Tor(Context context) {
        this.ctx = context;
    }

    public boolean hazir() {
        return this.hazir;
    }

    public boolean calisiyor() {
        return this.calisiyor;
    }

    public String onion() {
        return this.onion;
    }

    public String sonHata() {
        return this.sonHata;
    }

    public List<String> gunluk() {
        return new ArrayList(this.gunluk);
    }

    public Map<String, Object> durum() {
        ArrayList arrayList;
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        linkedHashMap.put("hazir", Boolean.valueOf(this.hazir));
        linkedHashMap.put("calisiyor", Boolean.valueOf(this.calisiyor));
        linkedHashMap.put("onion", this.onion);
        linkedHashMap.put("sure", Long.valueOf(this.baslangic != 0 ? (System.currentTimeMillis() - this.baslangic) / 1000 : 0L));
        linkedHashMap.put("hata", this.sonHata);
        if (this.gunluk.size() > 60) {
            List<String> list = this.gunluk;
            arrayList = new ArrayList(list.subList(list.size() - 60, this.gunluk.size()));
        } else {
            arrayList = new ArrayList(this.gunluk);
        }
        linkedHashMap.put("gunluk", arrayList);
        return linkedHashMap;
    }

    private void log(String str) {
        this.gunluk.add(str);
        if (this.gunluk.size() > 400) {
            this.gunluk.remove(0);
        }
    }

    private File kok() {
        File file = new File(this.ctx.getFilesDir(), "tor");
        if (!file.exists()) {
            file.mkdirs();
        }
        return file;
    }

    public synchronized void basla(int i) {
        if (this.calisiyor && this.lanPort == i && (this.hazir || this.proc != null)) {
            return;
        }
        durdur();
        this.lanPort = i;
        this.durduruldu = false;
        this.hazir = false;
        this.onion = "";
        this.sonHata = "";
        this.baslangic = System.currentTimeMillis();
        File kok = kok();
        File file = new File(kok, "veri");
        final File file2 = new File(kok, "hs");
        File file3 = new File(kok, "torrc");
        file.mkdirs();
        file2.mkdirs();
        try {
            String str = "SocksPort 127.0.0.1:9151\nSocksPolicy accept 127.0.0.1\nDataDirectory " + file.getAbsolutePath() + "\nCacheDirectory " + new File(kok, "onbellek").getAbsolutePath() + "\nHiddenServiceDir " + file2.getAbsolutePath() + "\nHiddenServiceVersion 3\nHiddenServicePort " + i + " 127.0.0.1:" + i + "\nAvoidDiskWrites 1\nLog notice stdout\n";
            FileOutputStream fileOutputStream = new FileOutputStream(file3);
            try {
                fileOutputStream.write(str.getBytes(StandardCharsets.UTF_8));
                fileOutputStream.close();
                new File(kok, "onbellek").mkdirs();
                log("tor başlatılıyor (gelen port " + i + ")");
                String[] adaylar = adaylar();
                int length = adaylar.length;
                for (int i2 = 0; i2 < length; i2++) {
                    String str2 = adaylar[i2];
                    if (str2 != null) {
                        try {
                            ProcessBuilder processBuilder = new ProcessBuilder(str2, "--ignore-missing-torrc", "-f", file3.getAbsolutePath());
                            processBuilder.redirectErrorStream(true);
                            processBuilder.directory(kok);
                            Map<String, String> environment = processBuilder.environment();
                            environment.put("HOME", kok.getAbsolutePath());
                            String str3 = this.ctx.getApplicationInfo().nativeLibraryDir;
                            if (str3 == null) {
                                str3 = "";
                            }
                            environment.put("LD_LIBRARY_PATH", str3);
                            this.proc = processBuilder.start();
                            this.calisiyor = true;
                            log("tor süreci başladı: " + str2);
                            Thread thread = new Thread(new Runnable() { // from class: dev.obrix.muhur.Tor$$ExternalSyntheticLambda0
                                @Override // java.lang.Runnable
                                public final void run() {
                                    Tor.this.lambda$basla$0();
                                }
                            });
                            this.okuyucu = thread;
                            thread.setDaemon(true);
                            this.okuyucu.start();
                            Thread thread2 = new Thread(new Runnable() { // from class: dev.obrix.muhur.Tor$$ExternalSyntheticLambda1
                                @Override // java.lang.Runnable
                                public final void run() {
                                    Tor.this.lambda$basla$1(file2);
                                }
                            });
                            this.gozcu = thread2;
                            thread2.setDaemon(true);
                            this.gozcu.start();
                            break;
                        } catch (Exception e) {
                            log("çalıştırılamadı " + str2 + ": " + e.getMessage());
                            this.sonHata = e.getMessage();
                        }
                    }
                }
                if (this.proc == null) {
                    this.sonHata = "Tor ikilisi çalıştırılamadı. " + (this.sonHata == null ? "" : this.sonHata);
                    log(this.sonHata);
                }
            } catch (Throwable th) {
                try {
                    fileOutputStream.close();
                } catch (Throwable th2) {
                    th.addSuppressed(th2);
                }
                throw th;
            }
        } catch (Exception e2) {
            this.sonHata = "torrc yazılamadı: " + e2.getMessage();
            log(this.sonHata);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$basla$0() {
        oku(this.proc);
    }

    private String[] adaylar() {
        ArrayList arrayList = new ArrayList();
        try {
            String str = this.ctx.getApplicationInfo().nativeLibraryDir;
            if (str != null) {
                File file = new File(str, "libtor.so");
                if (file.exists()) {
                    if (!file.canExecute()) {
                        file.setExecutable(true);
                    }
                    arrayList.add(file.getAbsolutePath());
                }
            }
        } catch (Exception unused) {
        }
        try {
            File file2 = new File(this.ctx.getCodeCacheDir(), "tor");
            if (!file2.exists()) {
                InputStream open = this.ctx.getAssets().open("libtor.bin");
                try {
                    FileOutputStream fileOutputStream = new FileOutputStream(file2);
                    try {
                        byte[] bArr = new byte[65536];
                        while (true) {
                            int read = open.read(bArr);
                            if (read <= 0) {
                                break;
                            }
                            fileOutputStream.write(bArr, 0, read);
                        }
                        fileOutputStream.close();
                        if (open != null) {
                            open.close();
                        }
                        file2.setExecutable(true);
                    } finally {
                    }
                } finally {
                }
            }
            arrayList.add(file2.getAbsolutePath());
        } catch (Exception unused2) {
        }
        return (String[]) arrayList.toArray(new String[0]);
    }

    private void oku(Process process) {
        int i;
        try {
            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
            while (true) {
                try {
                    String readLine = bufferedReader.readLine();
                    if (readLine == null) {
                        break;
                    }
                    log(readLine);
                    if (readLine.contains("Bootstrapped 100%")) {
                        this.hazir = true;
                    }
                    if (readLine.contains("Could not bind") || readLine.contains("Error")) {
                        this.sonHata = readLine;
                    }
                    readLine.contains("Hidden service");
                } finally {
                }
            }
            bufferedReader.close();
        } catch (Exception e) {
            log("günlük okuması bitti: " + e.getMessage());
        }
        if (this.durduruldu) {
            return;
        }
        try {
            i = process.waitFor();
        } catch (Exception unused) {
            i = -1;
        }
        this.calisiyor = false;
        this.hazir = false;
        if (i != 0 && this.sonHata.isEmpty()) {
            this.sonHata = "Tor süreci kapandı (kod " + i + ")";
        }
        log("tor süreci kapandı, kod " + i);
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* renamed from: gozetle, reason: merged with bridge method [inline-methods] */
    public void lambda$basla$1(File file) {
        File file2 = new File(file, "hostname");
        while (!this.durduruldu && this.calisiyor) {
            if (this.onion.isEmpty()) {
                try {
                    if (file2.exists()) {
                        String trim = new String(Files.readAllBytes(file2.toPath()), StandardCharsets.UTF_8).trim();
                        if (trim.endsWith(".onion") && trim.length() > 20) {
                            this.onion = trim;
                            log("onion adresi hazır: " + trim);
                        }
                    }
                } catch (Exception unused) {
                }
            }
            try {
                Thread.sleep(1200L);
            } catch (InterruptedException unused2) {
                return;
            }
        }
    }

    public synchronized void durdur() {
        this.durduruldu = true;
        this.hazir = false;
        this.calisiyor = false;
        Process process = this.proc;
        if (process != null) {
            try {
                process.destroy();
            } catch (Exception unused) {
            }
            this.proc = null;
        }
        this.okuyucu = null;
        this.gozcu = null;
    }
}
