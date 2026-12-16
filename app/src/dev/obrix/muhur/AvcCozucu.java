package dev.obrix.muhur;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * H.264 (AVC) donanım çözücü → Surface (TextureView).
 *
 * Gelen erişim birimleri sıraya alınır; tek iş parçacığı hem besler hem boşaltır.
 * Sıra numarası atlarsa (UDP kaybı) karşı taraftan IDR (anahtar kare) istenir.
 */
public final class AvcCozucu {
    public interface Dinleyici {
        void idrIste();
    }

    private MediaCodec kod;
    private Surface yuzey;
    private volatile boolean calisiyor;
    private Thread isci;
    private final ArrayDeque<byte[]> kuyruk = new ArrayDeque<>();
    private final Object kilit = new Object();
    private long pts;
    private long sonSeq = -1;
    private final Dinleyici dinleyici;
    private volatile String hataMesaji = "";

    public AvcCozucu(Dinleyici dinleyici) {
        this.dinleyici = dinleyici;
    }

    public String sonHata() {
        return hataMesaji;
    }

    public boolean basla(Surface cikis, int w, int h) {
        try {
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
            try {
                f.setInteger(MediaFormat.KEY_PRIORITY, 0); // gerçek zamanlı
            } catch (Throwable ignored) {
            }
            kod = MediaCodec.createDecoderByType("video/avc");
            kod.configure(f, cikis, null, 0);
            kod.start();
            yuzey = cikis;
            sonSeq = -1;
            pts = 0;
            calisiyor = true;
            isci = new Thread(this::dongu, "avc-coz");
            isci.setDaemon(true);
            isci.start();
            return true;
        } catch (Throwable t) {
            hataMesaji = "Çözücü açılamadı: " + t.getMessage();
            durdur();
            return false;
        }
    }

    /** Gelen erişim birimi (Annex-B). */
    public void au(byte[] veri, long seq, boolean idr) {
        if (!calisiyor || veri == null) return;
        boolean kopuk = sonSeq >= 0 && seq != sonSeq + 1;
        sonSeq = seq;
        if (kopuk && !idr) {
            try {
                dinleyici.idrIste();
            } catch (Throwable ignored) {
            }
        }
        synchronized (kilit) {
            kuyruk.add(veri);
            while (kuyruk.size() > 90) kuyruk.pollFirst();
            kilit.notifyAll();
        }
    }

    private void dongu() {
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        while (calisiyor) {
            byte[] veri = null;
            synchronized (kilit) {
                veri = kuyruk.pollFirst();
                if (veri == null) {
                    try {
                        kilit.wait(20);
                    } catch (InterruptedException e) {
                        return;
                    }
                    veri = kuyruk.pollFirst();
                }
            }
            try {
                MediaCodec k = kod;
                if (k == null) return;
                if (veri != null) {
                    int g = k.dequeueInputBuffer(10_000);
                    if (g >= 0) {
                        ByteBuffer b = k.getInputBuffer(g);
                        if (b != null) {
                            b.clear();
                            b.put(veri);
                            pts += 33_333;
                            k.queueInputBuffer(g, 0, veri.length, pts, 0);
                        }
                    }
                }
                int c = 0;
                int sayac = 0;
                while (sayac++ < 4) {
                    c = k.dequeueOutputBuffer(bi, 0);
                    if (c < 0) break;
                    k.releaseOutputBuffer(c, true);
                }
            } catch (Throwable t) {
                if (calisiyor) {
                    hataMesaji = "Çözme hatası: " + t.getMessage();
                }
                return;
            }
        }
    }

    public void durdur() {
        calisiyor = false;
        synchronized (kilit) {
            kuyruk.clear();
            kilit.notifyAll();
        }
        MediaCodec k = kod;
        kod = null;
        try {
            if (k != null) {
                try {
                    k.stop();
                } catch (Throwable ignored) {
                }
                try {
                    k.release();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
