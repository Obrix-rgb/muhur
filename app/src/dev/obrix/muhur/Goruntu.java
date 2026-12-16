package dev.obrix.muhur;

import android.graphics.Bitmap;
import android.widget.ImageView;
import java.lang.ref.WeakReference;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Goruntu {
    private static WeakReference<ImageView> gorunum = new WeakReference<>(null);
    private static WeakReference<MainActivity> aktivite = new WeakReference<>(null);

    private Goruntu() {
    }

    public static void bagla(MainActivity mainActivity, ImageView imageView) {
        aktivite = new WeakReference<>(mainActivity);
        gorunum = new WeakReference<>(imageView);
    }

    public static void ac() {
        MainActivity mainActivity = aktivite.get();
        final ImageView imageView = gorunum.get();
        if (mainActivity == null || imageView == null) {
            return;
        }
        mainActivity.runOnUiThread(new Runnable() { // from class: dev.obrix.muhur.Goruntu$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                imageView.setVisibility(0);
            }
        });
    }

    public static void kapat() {
        MainActivity mainActivity = aktivite.get();
        final ImageView imageView = gorunum.get();
        if (mainActivity == null || imageView == null) {
            return;
        }
        mainActivity.runOnUiThread(new Runnable() { // from class: dev.obrix.muhur.Goruntu$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                Goruntu.lambda$kapat$1(imageView);
            }
        });
    }

    static /* synthetic */ void lambda$kapat$1(ImageView imageView) {
        imageView.setImageDrawable(null);
        imageView.setVisibility(8);
    }

    public static void kare(final Bitmap bitmap) {
        MainActivity mainActivity = aktivite.get();
        final ImageView imageView = gorunum.get();
        if (mainActivity == null || imageView == null) {
            return;
        }
        mainActivity.runOnUiThread(new Runnable() { // from class: dev.obrix.muhur.Goruntu$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                Goruntu.lambda$kare$2(imageView, bitmap);
            }
        });
    }

    static /* synthetic */ void lambda$kare$2(ImageView imageView, Bitmap bitmap) {
        imageView.setImageBitmap(bitmap);
        if (imageView.getVisibility() != 0) {
            imageView.setVisibility(0);
        }
    }
}
