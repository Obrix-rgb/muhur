package dev.obrix.muhur;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

/**
 * Görüntülü arama için video çizen basit View.
 *
 * - Bitmap'i verilen yöne göre (0/90/180/270) döndürüp ekranı dolduracak şekilde
 *   kırpar (CENTER_CROP). Böylece gönderen tarafta piksel döngüsüyle döndürme gerekmez.
 * - Donanım hızlandırmalı Canvas kullanır; kare başına maliyet çok düşüktür.
 */
public final class VideoGorunum extends View {
    private Bitmap bmp;
    private int yon;

    public VideoGorunum(Context c) {
        super(c);
        setBackgroundColor(0xFF000000);
    }

    public void ayarla(Bitmap b, int yonDerece) {
        bmp = b;
        yon = ((yonDerece % 360) + 360) % 360;
        invalidate();
    }

    public void temizle() {
        bmp = null;
        invalidate();
    }

    public Bitmap bitmap() {
        return bmp;
    }

    @Override
    protected void onDraw(Canvas c) {
        Bitmap b = bmp;
        if (b == null || b.isRecycled()) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float bw = b.getWidth();
        float bh = b.getHeight();
        float scale;
        if (yon == 90 || yon == 270) {
            // Döndürülmüş içeriğin ekran genişliği = bh*scale, ekran yüksekliği = bw*scale
            scale = Math.max(w / bh, h / bw);
        } else {
            scale = Math.max(w / bw, h / bh);
        }
        c.save();
        c.translate(w / 2f, h / 2f);
        c.rotate(yon);
        c.scale(scale, scale);
        c.drawBitmap(b, -bw / 2f, -bh / 2f, null);
        c.restore();
    }
}
