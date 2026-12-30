package dev.obrix.muhur;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.widget.EditText;

/**
 * Klavyedeki GIF / çıkartma içeriğini (Gboard commitContent) yakalayan giriş kutusu.
 * WebView'ın textarea'sı klavyeden gelen GIF'i kabul etmez; bu yüzden GIF seçimi için
 * kısa süreli bir yerel EditText açılır.
 */
public final class GifGirdi extends EditText {
    public interface IcerikDinleyici {
        void icerik(Uri uri, String mime);
    }

    private IcerikDinleyici dinleyici;

    public GifGirdi(Context c) {
        super(c);
    }

    public void setIcerikDinleyici(IcerikDinleyici d) {
        this.dinleyici = d;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        final InputConnection taban = super.onCreateInputConnection(outAttrs);
        if (taban == null) return null;
        // Klavyenin (Gboard vb.) GIF/sticker düğmesini göstermesi ve commitContent
        // gönderebilmesi için kabul edilen içerik MIME türlerini bildirmek ZORUNLU.
        // (Eksikti: GIF seçiliyordu ama uygulamaya hiç ulaşmıyordu.)
        try {
            outAttrs.contentMimeTypes = new String[]{"image/*", "image/gif", "image/png",
                    "image/jpeg", "image/webp"};
        } catch (Throwable ignored) {
        }
        return new InputConnectionWrapper(taban, false) {
            @Override
            public boolean commitContent(InputContentInfo info, int flags, Bundle opts) {
                try {
                    if (info != null && info.getDescription() != null) {
                        String mime = info.getDescription().getMimeTypeCount() > 0
                                ? info.getDescription().getMimeType(0) : "";
                        if (mime != null && mime.startsWith("image/")) {
                            try {
                                info.requestPermission();
                            } catch (Throwable ignored) {
                            }
                            IcerikDinleyici d = dinleyici;
                            if (d != null) {
                                d.icerik(info.getContentUri(), mime);
                                return true;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return super.commitContent(info, flags, opts);
            }
        };
    }
}
