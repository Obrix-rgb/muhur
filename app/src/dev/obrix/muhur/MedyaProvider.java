package dev.obrix.muhur;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;

/** Medya dosyalarını (fotoğraf/video/ses/dosya) paylaşım için güvenle sunan minik sağlayıcı. */
public final class MedyaProvider extends ContentProvider {
    public static final String YETKI = "dev.obrix.muhur.medya";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) {
        try {
            String ad = uri.getLastPathSegment();
            if (ad == null || !ad.matches("[A-Za-z0-9_.-]{1,80}")) return null;
            File f = Cekirdek.al(getContext()).medyaDosya(ad);
            if (!f.exists() || !f.isFile()) return null;
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        try {
            String ad = uri.getLastPathSegment();
            if (ad != null) {
                String mime = Cekirdek.al(getContext()).depo.dosyaMime(ad);
                if (mime != null && !mime.isEmpty()) return mime;
            }
        } catch (Throwable ignored) {
        }
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
