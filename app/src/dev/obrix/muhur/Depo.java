package dev.obrix.muhur;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tüm veri cihazda: SQLite. Sunucu yok, bulut yok, senkron yok. */
public final class Depo extends SQLiteOpenHelper {
    private static final String AD = "obrix_messages.db";
    private static final int SURUM = 5;

    /** Disk içerik anahtarı (paroladan türetilir, yalnız RAM'de durur). */
    private static volatile byte[] kasa;

    public static void kasaAyarla(byte[] anahtar) {
        kasa = anahtar;
    }

    private static String kasaYaz(String duz) {
        byte[] k = kasa;
        if (k == null || duz == null || duz.isEmpty()) return duz;
        byte[] nonce = Kripto.rastgele(12);
        byte[] ct = Kripto.sifrele(k, nonce, duz.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return "k1:" + Kripto.b64(Kripto.birlestir(nonce, ct));
    }

    private static String kasaOku(String depo) {
        if (depo == null) return "";
        if (!depo.startsWith("k1:")) return depo;
        byte[] k = kasa;
        if (k == null) return "kilitli";
        try {
            byte[] paket = Kripto.b64c(depo.substring(3));
            byte[] acik = Kripto.coz(k, Kripto.kes(paket, 0, 12),
                    Kripto.kes(paket, 12, paket.length));
            return new String(acik, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "cozulemedi";
        }
    }

    public Depo(Context c) {
        super(c, AD, null, SURUM);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE hesap (id INTEGER PRIMARY KEY, kullanici TEXT, nick TEXT, uid TEXT,"
                + " tuz TEXT, iter INTEGER, kontrol TEXT, pub TEXT, sifreli_ozel TEXT, olusturma INTEGER)");
        db.execSQL("CREATE TABLE kisi (uid TEXT PRIMARY KEY, kullanici TEXT, nick TEXT, pub TEXT,"
                + " son_gorulme INTEGER DEFAULT 0, guvenilen INTEGER DEFAULT 1, notlar TEXT DEFAULT '',"
                + " adres TEXT DEFAULT '', port INTEGER DEFAULT 0,"
                + " onay INTEGER DEFAULT 1, yon TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE sohbet (id TEXT PRIMARY KEY, tip TEXT, ad TEXT, uyeler TEXT,"
                + " son_zaman INTEGER DEFAULT 0, arsiv INTEGER DEFAULT 0, sabit INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE kanal (id TEXT PRIMARY KEY, sohbet TEXT, ad TEXT, sira INTEGER DEFAULT 0,"
                + " olusturma INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE mesaj (id TEXT PRIMARY KEY, sohbet TEXT, kanal TEXT DEFAULT '',"
                + " yon TEXT, tur TEXT, govde TEXT, dosya TEXT, ad TEXT, boy INTEGER DEFAULT 0,"
                + " mime TEXT, ts INTEGER, durum TEXT, gonderen TEXT, ek TEXT,"
                + " duzenlendi INTEGER DEFAULT 0, gecmis TEXT DEFAULT '')");
        db.execSQL("CREATE INDEX mesaj_sohbet ON mesaj(sohbet, kanal, ts)");
        db.execSQL("CREATE TABLE ayar (k TEXT PRIMARY KEY, v TEXT)");
        db.execSQL("CREATE TABLE istek (id TEXT PRIMARY KEY, tip TEXT, uid TEXT, nick TEXT,"
                + " kullanici TEXT, pub TEXT, veri TEXT, ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE grup_davet (gid TEXT, uid TEXT, ts INTEGER DEFAULT 0,"
                + " PRIMARY KEY(gid, uid))");
        db.execSQL("CREATE TABLE arama_kayit (id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT, nick TEXT,"
                + " video INTEGER DEFAULT 0, yon TEXT, sonuc TEXT, sure INTEGER DEFAULT 0, ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE katilma (gid TEXT, uid TEXT, nick TEXT, kullanici TEXT, pub TEXT,"
                + " onion TEXT, port INTEGER DEFAULT 0, ad TEXT, yon TEXT, ts INTEGER DEFAULT 0,"
                + " PRIMARY KEY(gid, uid))");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int eski, int yeni) {
        if (eski < 2) {
            try { db.execSQL("ALTER TABLE kisi ADD COLUMN adres TEXT DEFAULT ''"); } catch (Exception ignored) {}
            try { db.execSQL("ALTER TABLE kisi ADD COLUMN port INTEGER DEFAULT 0"); } catch (Exception ignored) {}
        }
        if (eski < 3) {
            try { db.execSQL("ALTER TABLE kisi ADD COLUMN onay INTEGER DEFAULT 1"); } catch (Exception ignored) {}
            try { db.execSQL("ALTER TABLE kisi ADD COLUMN yon TEXT DEFAULT ''"); } catch (Exception ignored) {}
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS istek (id TEXT PRIMARY KEY, tip TEXT, uid TEXT,"
                        + " nick TEXT, kullanici TEXT, pub TEXT, veri TEXT, ts INTEGER DEFAULT 0)");
            } catch (Exception ignored) {}
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS grup_davet (gid TEXT, uid TEXT,"
                        + " ts INTEGER DEFAULT 0, PRIMARY KEY(gid, uid))");
            } catch (Exception ignored) {}
        }
        if (eski < 4) {
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS arama_kayit (id INTEGER PRIMARY KEY AUTOINCREMENT,"
                        + " uid TEXT, nick TEXT, video INTEGER DEFAULT 0, yon TEXT, sonuc TEXT,"
                        + " sure INTEGER DEFAULT 0, ts INTEGER DEFAULT 0)");
            } catch (Exception ignored) {}
        }
        if (eski < 5) {
            try { db.execSQL("ALTER TABLE mesaj ADD COLUMN duzenlendi INTEGER DEFAULT 0"); } catch (Exception ignored) {}
            try { db.execSQL("ALTER TABLE mesaj ADD COLUMN gecmis TEXT DEFAULT ''"); } catch (Exception ignored) {}
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS katilma (gid TEXT, uid TEXT, nick TEXT,"
                        + " kullanici TEXT, pub TEXT, onion TEXT, port INTEGER DEFAULT 0, ad TEXT,"
                        + " yon TEXT, ts INTEGER DEFAULT 0, PRIMARY KEY(gid, uid))");
            } catch (Exception ignored) {}
        }
    }

    // ---------------- hesap ----------------
    public boolean hesapVar() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM hesap", null)) {
            return c.moveToFirst() && c.getInt(0) > 0;
        }
    }

    public void hesapYaz(String kullanici, String nick, String uid, String tuz, int iter,
                         String kontrol, String pub, String sifreliOzel) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("hesap", "1", null);
        ContentValues v = new ContentValues();
        v.put("id", 1);
        v.put("kullanici", kullanici);
        v.put("nick", nick);
        v.put("uid", uid);
        v.put("tuz", tuz);
        v.put("iter", iter);
        v.put("kontrol", kontrol);
        v.put("pub", pub);
        v.put("sifreli_ozel", sifreliOzel);
        v.put("olusturma", System.currentTimeMillis());
        db.insert("hesap", null, v);
    }

    public Map<String, Object> hesapOku() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT kullanici,nick,uid,tuz,iter,kontrol,pub,sifreli_ozel,olusturma FROM hesap WHERE id=1",
                null)) {
            if (!c.moveToFirst()) return null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kullanici", c.getString(0));
            m.put("nick", c.getString(1));
            m.put("uid", c.getString(2));
            m.put("tuz", c.getString(3));
            m.put("iter", c.getInt(4));
            m.put("kontrol", c.getString(5));
            m.put("pub", c.getString(6));
            m.put("sifreli_ozel", c.getString(7));
            m.put("olusturma", c.getLong(8));
            return m;
        }
    }

    public void hesabiSil() {
        SQLiteDatabase db = getWritableDatabase();
        for (String t : new String[]{"hesap", "kisi", "sohbet", "kanal", "mesaj", "ayar", "istek", "grup_davet"}) {
            db.delete(t, "1", null);
        }
    }

    // ---------------- kişiler ----------------
    public void kisiKaydet(String uid, String kullanici, String nick, String pub) {
        kisiKaydet(uid, kullanici, nick, pub, null, 0, 1, "");
    }

    public void kisiKaydet(String uid, String kullanici, String nick, String pub,
                          String adres, int port, int onay, String yon) {
        if (uid == null || uid.isEmpty() || pub == null || pub.isEmpty()) return;
        ContentValues v = new ContentValues();
        v.put("uid", uid);
        v.put("kullanici", kullanici);
        v.put("nick", nick);
        v.put("pub", pub);
        v.put("son_gorulme", System.currentTimeMillis());
        if (adres != null && !adres.isEmpty()) {
            v.put("adres", adres);
            v.put("port", port);
        }
        if (onay >= 0) v.put("onay", onay);
        if (yon != null && !yon.isEmpty()) v.put("yon", yon);
        long r = getWritableDatabase().update("kisi", v, "uid=?", new String[]{uid});
        if (r == 0) getWritableDatabase().insert("kisi", null, v);
    }

    public void kisiOnay(String uid, int onay, String yon) {
        ContentValues v = new ContentValues();
        v.put("onay", onay);
        if (yon != null) v.put("yon", yon);
        getWritableDatabase().update("kisi", v, "uid=?", new String[]{uid});
    }

    public void kisiAdres(String uid, String adres, int port) {
        ContentValues v = new ContentValues();
        v.put("adres", adres == null ? "" : adres);
        v.put("port", port);
        getWritableDatabase().update("kisi", v, "uid=?", new String[]{uid});
    }

    public void kisiSon(String uid, long zaman) {
        ContentValues v = new ContentValues();
        v.put("son_gorulme", zaman);
        getWritableDatabase().update("kisi", v, "uid=?", new String[]{uid});
    }

    public Map<String, Object> kisiOku(String uid) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT uid,kullanici,nick,pub,son_gorulme,adres,port,onay,yon FROM kisi WHERE uid=?",
                new String[]{uid})) {
            if (!c.moveToFirst()) return null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", c.getString(0));
            m.put("kullanici", c.getString(1));
            m.put("nick", c.getString(2));
            m.put("pub", c.getString(3));
            m.put("son_gorulme", c.getLong(4));
            m.put("adres", c.getString(5) == null ? "" : c.getString(5));
            m.put("port", c.getInt(6));
            m.put("onay", c.getInt(7));
            m.put("yon", c.getString(8) == null ? "" : c.getString(8));
            return m;
        }
    }

    public List<Map<String, Object>> kisiler() {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT k.uid,k.kullanici,k.nick,k.son_gorulme,k.adres,k.port,k.onay,k.yon,"
                        + " (SELECT COUNT(*) FROM mesaj m WHERE m.sohbet=k.uid) AS adet FROM kisi k"
                        + " ORDER BY k.son_gorulme DESC", null)) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uid", c.getString(0));
                m.put("kullanici", c.getString(1));
                m.put("nick", c.getString(2));
                m.put("son_gorulme", c.getLong(3));
                m.put("adres", c.getString(4) == null ? "" : c.getString(4));
                m.put("port", c.getInt(5));
                m.put("onay", c.getInt(6));
                m.put("yon", c.getString(7) == null ? "" : c.getString(7));
                m.put("mesaj_sayisi", c.getInt(8));
                l.add(m);
            }
        }
        return l;
    }

    public void kisiSil(String uid) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("kisi", "uid=?", new String[]{uid});
        db.delete("sohbet", "id=?", new String[]{uid});
        db.delete("mesaj", "sohbet=?", new String[]{uid});
        db.delete("kanal", "sohbet=?", new String[]{uid});
        db.delete("istek", "uid=?", new String[]{uid});
        db.delete("grup_davet", "uid=?", new String[]{uid});
    }

    // ---------------- istekler (mesaj / grup daveti) ----------------
    public void istekEkle(String id, String tip, String uid, String nick, String kullanici,
                          String pub, String veri) {
        ContentValues v = new ContentValues();
        v.put("id", id);
        v.put("tip", tip);
        v.put("uid", uid);
        v.put("nick", nick);
        v.put("kullanici", kullanici);
        v.put("pub", pub);
        v.put("veri", veri);
        v.put("ts", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("istek", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<Map<String, Object>> istekler() {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,tip,uid,nick,kullanici,pub,veri,ts FROM istek ORDER BY ts DESC", null)) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getString(0));
                m.put("tip", c.getString(1));
                m.put("uid", c.getString(2));
                m.put("nick", c.getString(3));
                m.put("kullanici", c.getString(4));
                m.put("pub", c.getString(5));
                m.put("veri", c.getString(6));
                m.put("ts", c.getLong(7));
                l.add(m);
            }
        }
        return l;
    }

    public Map<String, Object> istekOku(String id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,tip,uid,nick,kullanici,pub,veri,ts FROM istek WHERE id=?",
                new String[]{id})) {
            if (!c.moveToFirst()) return null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getString(0));
            m.put("tip", c.getString(1));
            m.put("uid", c.getString(2));
            m.put("nick", c.getString(3));
            m.put("kullanici", c.getString(4));
            m.put("pub", c.getString(5));
            m.put("veri", c.getString(6));
            m.put("ts", c.getLong(7));
            return m;
        }
    }

    public void istekSil(String id) {
        getWritableDatabase().delete("istek", "id=?", new String[]{id});
    }

    // ---------------- grup davetleri ----------------
    public void grupDavetEkle(String gid, String uid) {
        ContentValues v = new ContentValues();
        v.put("gid", gid);
        v.put("uid", uid);
        v.put("ts", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("grup_davet", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void grupDavetSil(String gid, String uid) {
        getWritableDatabase().delete("grup_davet", "gid=? AND uid=?", new String[]{gid, uid});
    }

    public List<String> grupDavetliler(String gid) {
        List<String> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT uid FROM grup_davet WHERE gid=?", new String[]{gid})) {
            while (c.moveToNext()) l.add(c.getString(0));
        }
        return l;
    }

    public void grupDavetleriSil(String gid) {
        getWritableDatabase().delete("grup_davet", "gid=?", new String[]{gid});
    }

    // ---------------- sohbet ----------------
    public void sohbetGaranti(String id, String tip, String ad, String uyeler) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM sohbet WHERE id=?", new String[]{id})) {
            if (c.moveToFirst()) return;
        }
        ContentValues v = new ContentValues();
        v.put("id", id);
        v.put("tip", tip);
        v.put("ad", ad);
        v.put("uyeler", uyeler == null ? "" : uyeler);
        v.put("son_zaman", System.currentTimeMillis());
        getWritableDatabase().insert("sohbet", null, v);
    }

    public void sohbetAdi(String id, String ad) {
        ContentValues v = new ContentValues();
        v.put("ad", ad);
        getWritableDatabase().update("sohbet", v, "id=?", new String[]{id});
    }

    public void sohbetUyeler(String id, String uyeler) {
        ContentValues v = new ContentValues();
        v.put("uyeler", uyeler == null ? "" : uyeler);
        getWritableDatabase().update("sohbet", v, "id=?", new String[]{id});
    }

    public List<Map<String, Object>> sohbetler() {
        List<Map<String, Object>> l = new ArrayList<>();
        String sql = "SELECT s.id,s.tip,s.ad,s.uyeler,s.son_zaman,"
                + " (SELECT COUNT(*) FROM mesaj m WHERE m.sohbet=s.id AND m.yon='gelen'"
                + "   AND m.durum!='okundu') AS okunmadi,"
                + " (SELECT COALESCE(m2.govde,'') FROM mesaj m2 WHERE m2.sohbet=s.id"
                + "   ORDER BY m2.ts DESC LIMIT 1) AS son"
                + " FROM sohbet s ORDER BY s.sabit DESC, s.son_zaman DESC";
        try (Cursor c = getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getString(0));
                m.put("tip", c.getString(1));
                m.put("ad", c.getString(2));
                m.put("uyeler", c.getString(3));
                m.put("son_zaman", c.getLong(4));
                m.put("okunmadi", c.getInt(5));
                m.put("son", kasaOku(c.getString(6)));
                l.add(m);
            }
        }
        return l;
    }

    // ---------------- kanal ----------------
    public void kanalEkle(String id, String sohbet, String ad) {
        ContentValues v = new ContentValues();
        v.put("id", id);
        v.put("sohbet", sohbet);
        v.put("ad", ad);
        v.put("olusturma", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("kanal", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<Map<String, Object>> kanallar(String sohbet) {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,ad FROM kanal WHERE sohbet=? ORDER BY olusturma ASC", new String[]{sohbet})) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getString(0));
                m.put("ad", c.getString(1));
                l.add(m);
            }
        }
        return l;
    }

    public void kanalSil(String id) {
        getWritableDatabase().delete("kanal", "id=?", new String[]{id});
    }

    // ---------------- mesaj ----------------
    public void mesajYaz(Map<String, Object> m) {
        ContentValues v = new ContentValues();
        v.put("id", String.valueOf(m.get("id")));
        v.put("sohbet", String.valueOf(m.get("sohbet")));
        v.put("kanal", m.get("kanal") == null ? "" : String.valueOf(m.get("kanal")));
        v.put("yon", String.valueOf(m.get("yon")));
        v.put("tur", String.valueOf(m.get("tur")));
        v.put("govde", kasaYaz(m.get("govde") == null ? "" : String.valueOf(m.get("govde"))));
        v.put("dosya", m.get("dosya") == null ? "" : String.valueOf(m.get("dosya")));
        v.put("ad", kasaYaz(m.get("ad") == null ? "" : String.valueOf(m.get("ad"))));
        v.put("boy", Json.alSayi(m, "boy", 0));
        v.put("mime", m.get("mime") == null ? "" : String.valueOf(m.get("mime")));
        v.put("ts", Json.alSayi(m, "ts", System.currentTimeMillis()));
        v.put("durum", m.get("durum") == null ? "" : String.valueOf(m.get("durum")));
        v.put("gonderen", m.get("gonderen") == null ? "" : String.valueOf(m.get("gonderen")));
        v.put("ek", m.get("ek") == null ? "" : String.valueOf(m.get("ek")));
        v.put("duzenlendi", 0);
        v.put("gecmis", "");
        getWritableDatabase().insertWithOnConflict("mesaj", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        ContentValues s = new ContentValues();
        s.put("son_zaman", Json.alSayi(m, "ts", System.currentTimeMillis()));
        getWritableDatabase().update("sohbet", s, "id=?", new String[]{String.valueOf(m.get("sohbet"))});
    }

    public void mesajDurum(String id, String durum) {
        ContentValues v = new ContentValues();
        v.put("durum", durum);
        getWritableDatabase().update("mesaj", v, "id=?", new String[]{id});
    }

    /** Mesajın gönderen ve sohbeti (düzenleme yetkisi denetimi için). */
    public String[] mesajSahibi(String id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT gonderen,sohbet,kanal,ts,tur FROM mesaj WHERE id=? LIMIT 1", new String[]{id})) {
            if (c.moveToFirst()) return new String[]{c.getString(0), c.getString(1),
                    c.getString(2), String.valueOf(c.getLong(3)), c.getString(4)};
        }
        return null;
    }

    /** Durum yalnız ileri gider: okundu → teslim/gönderildi ile geri düşmez. */
    public void mesajDurumYukselt(String id, String durum) {
        getWritableDatabase().execSQL(
                "UPDATE mesaj SET durum=? WHERE id=? AND durum<>'okundu'",
                new Object[]{durum, id});
    }

    /** Karşı taraf okudum dedi: bu sohbetteki giden mesajlarımız okundu olur. */
    public int gidenleriOkundu(String sohbet, String kanal) {
        ContentValues v = new ContentValues();
        v.put("durum", "okundu");
        if (kanal == null) {
            return getWritableDatabase().update("mesaj", v,
                    "sohbet=? AND yon='giden' AND durum<>'okundu' AND durum<>'gonderiliyor'",
                    new String[]{sohbet});
        }
        return getWritableDatabase().update("mesaj", v,
                "sohbet=? AND kanal=? AND yon='giden' AND durum<>'okundu' AND durum<>'gonderiliyor'",
                new String[]{sohbet, kanal});
    }

    /**
     * Mesajı düzenler; önceki hâli (eski metin + düzenleme zamanı) gecmis alanına eklenir.
     * Gecmis, JSON dizi olarak şifreli saklanır: [{"g":"eski metin","s":zaman}].
     */
    public boolean mesajDuzenle(String id, String yeniGovde, long zaman) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT govde,gecmis FROM mesaj WHERE id=? LIMIT 1", new String[]{id})) {
            if (!c.moveToFirst()) return false;
            String eski = kasaOku(c.getString(0));
            String gecmisDuz = kasaOku(c.getString(1));
            List<Object> gecmis = new ArrayList<>();
            if (gecmisDuz != null && !gecmisDuz.trim().isEmpty()) {
                try {
                    Object o = Json.ayristir(gecmisDuz);
                    if (o instanceof List) {
                        for (Object x : (List<?>) o) gecmis.add(x);
                    }
                } catch (Exception ignored) {
                }
            }
            gecmis.add(Json.nesne("g", eski, "s", zaman));
            ContentValues v = new ContentValues();
            v.put("govde", kasaYaz(yeniGovde == null ? "" : yeniGovde));
            v.put("gecmis", kasaYaz(Json.yaz(gecmis)));
            v.put("duzenlendi", zaman);
            getWritableDatabase().update("mesaj", v, "id=?", new String[]{id});
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public void tumunuOkundu(String sohbet, String kanal) {
        ContentValues v = new ContentValues();
        v.put("durum", "okundu");
        if (kanal == null || kanal.isEmpty()) {
            getWritableDatabase().update("mesaj", v, "sohbet=? AND yon='gelen' AND durum!='okundu'",
                    new String[]{sohbet});
        } else {
            getWritableDatabase().update("mesaj", v,
                    "sohbet=? AND kanal=? AND yon='gelen' AND durum!='okundu'",
                    new String[]{sohbet, kanal});
        }
    }

    public List<Map<String, Object>> mesajlar(String sohbet, String kanal, int limit, int offset) {
        List<Map<String, Object>> l = new ArrayList<>();
        String sql = "SELECT id,yon,tur,govde,dosya,ad,boy,mime,ts,durum,gonderen,kanal,ek,"
                + "duzenlendi,gecmis FROM mesaj"
                + " WHERE sohbet=? AND kanal=? ORDER BY ts DESC LIMIT ? OFFSET ?";
        String[] args = new String[]{sohbet, kanal == null ? "" : kanal,
                String.valueOf(limit), String.valueOf(offset)};
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getString(0));
                m.put("yon", c.getString(1));
                m.put("tur", c.getString(2));
                m.put("govde", kasaOku(c.getString(3)));
                m.put("dosya", c.getString(4));
                m.put("ad", kasaOku(c.getString(5)));
                m.put("boy", c.getLong(6));
                m.put("mime", c.getString(7));
                m.put("ts", c.getLong(8));
                m.put("durum", c.getString(9));
                m.put("gonderen", c.getString(10));
                m.put("kanal", c.getString(11));
                m.put("ek", c.getString(12));
                m.put("duzenlendi", c.getLong(13));
                String gecmisDuz = kasaOku(c.getString(14));
                List<Object> gecmis = new ArrayList<>();
                if (gecmisDuz != null && !gecmisDuz.trim().isEmpty()) {
                    try {
                        Object o = Json.ayristir(gecmisDuz);
                        if (o instanceof List) {
                            for (Object x : (List<?>) o) gecmis.add(x);
                        }
                    } catch (Exception ignored) {
                    }
                }
                m.put("gecmis", gecmis);
                l.add(m);
            }
        }
        java.util.Collections.reverse(l);
        return l;
    }

    public void sohbetTemizle(String sohbet) {
        getWritableDatabase().delete("mesaj", "sohbet=?", new String[]{sohbet});
    }

    /** Sohbeti, kanallarını ve tüm mesajlarını kalıcı olarak siler. */
    public void sohbetTamSil(String sohbet) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("kanal", "sohbet=?", new String[]{sohbet});
        db.delete("mesaj", "sohbet=?", new String[]{sohbet});
        db.delete("sohbet", "id=?", new String[]{sohbet});
        db.delete("grup_davet", "gid=?", new String[]{sohbet});
    }

    /** Sohbete ait medya kimlikleri (dosya silmek için). */
    public List<String> medyaKimlikleri(String sohbet) {
        List<String> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT DISTINCT dosya FROM mesaj WHERE sohbet=? AND dosya<>''",
                new String[]{sohbet})) {
            while (c.moveToNext()) {
                String s = c.getString(0);
                if (s != null && !s.isEmpty()) l.add(s);
            }
        }
        return l;
    }

    /** Medya kimliğinden MIME türü (önbellek sunucusu için). */
    public String dosyaMime(String dosyaId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT mime FROM mesaj WHERE dosya=? LIMIT 1", new String[]{dosyaId})) {
            if (c.moveToFirst()) {
                String m = c.getString(0);
                if (m != null && !m.isEmpty()) return m;
            }
        }
        return "application/octet-stream";
    }

    // ---------------- arama geçmişi ----------------
    public void aramaEkle(String uid, String nick, boolean video, String yon, String sonuc, long sure) {
        try {
            ContentValues v = new ContentValues();
            v.put("uid", uid == null ? "" : uid);
            v.put("nick", nick == null ? "" : nick);
            v.put("video", video ? 1 : 0);
            v.put("yon", yon == null ? "" : yon);
            v.put("sonuc", sonuc == null ? "" : sonuc);
            v.put("sure", sure);
            v.put("ts", System.currentTimeMillis());
            getWritableDatabase().insert("arama_kayit", null, v);
        } catch (Exception ignored) {
        }
    }

    public List<Map<String, Object>> aramalar(int limit) {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT uid,nick,video,yon,sonuc,sure,ts FROM arama_kayit ORDER BY ts DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uid", c.getString(0));
                m.put("nick", c.getString(1));
                m.put("video", c.getInt(2) != 0);
                m.put("yon", c.getString(3));
                m.put("sonuc", c.getString(4));
                m.put("sure", c.getLong(5));
                m.put("ts", c.getLong(6));
                l.add(m);
            }
        } catch (Exception ignored) {
        }
        return l;
    }

    public void aramaTemizle() {
        try {
            getWritableDatabase().delete("arama_kayit", "1", null);
        } catch (Exception ignored) {
        }
    }

    // ---------------- gruba katılma istekleri ----------------
    public void katilmaEkle(String gid, String uid, String nick, String kullanici, String pub,
                            String onion, int port, String ad, String yon) {
        ContentValues v = new ContentValues();
        v.put("gid", gid);
        v.put("uid", uid);
        v.put("nick", nick == null ? uid : nick);
        v.put("kullanici", kullanici == null ? "" : kullanici);
        v.put("pub", pub == null ? "" : pub);
        v.put("onion", onion == null ? "" : onion);
        v.put("port", port);
        v.put("ad", ad == null ? "" : ad);
        v.put("yon", yon == null ? "gelen" : yon);
        v.put("ts", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("katilma", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<Map<String, Object>> katilmaListe(String gid, String yon) {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT uid,nick,kullanici,pub,onion,port,ad,ts FROM katilma WHERE gid=? AND yon=? ORDER BY ts ASC",
                new String[]{gid, yon == null ? "gelen" : yon})) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uid", c.getString(0));
                m.put("nick", c.getString(1));
                m.put("kullanici", c.getString(2));
                m.put("pub", c.getString(3));
                m.put("onion", c.getString(4));
                m.put("port", c.getInt(5));
                m.put("ad", c.getString(6));
                m.put("ts", c.getLong(7));
                l.add(m);
            }
        }
        return l;
    }

    public Map<String, Object> katilmaOku(String gid, String uid) {
        for (Map<String, Object> m : katilmaListe(gid, "gelen")) {
            if (uid.equals(String.valueOf(m.get("uid")))) return m;
        }
        return null;
    }

    public void katilmaSil(String gid, String uid) {
        getWritableDatabase().delete("katilma", "gid=? AND uid=?", new String[]{gid, uid});
    }

    // ---------------- ayar ----------------
    public String ayar(String k, String varsayilan) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT v FROM ayar WHERE k=?", new String[]{k})) {
            return c.moveToFirst() ? c.getString(0) : varsayilan;
        }
    }

    public void ayarYaz(String k, String v) {
        ContentValues cv = new ContentValues();
        cv.put("k", k);
        cv.put("v", v);
        getWritableDatabase().insertWithOnConflict("ayar", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public long boyut() {
        java.io.File f = new java.io.File(getReadableDatabase().getPath());
        return f.length();
    }
}
