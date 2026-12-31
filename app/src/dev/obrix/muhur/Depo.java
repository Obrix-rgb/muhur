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
    private static final int SURUM = 9;

    /** Disk içerik anahtarı (paroladan türetilir, yalnız RAM'de durur). */
    private static volatile byte[] kasa;

    public static void kasaAyarla(byte[] anahtar) {
        kasa = anahtar;
    }

    /**
     * Yönetim ayarı (grup kurucusu, yasak/susturma listeleri, kanal izinleri) — kasa anahtarıyla
     * ŞİFRELİ saklanır. Veritabanı dosyası düz düzenlense bile içerik okunamaz/değiştirilemez
     * (kasa anahtarı cihazda hesap tohumundan türetilir, diskte durmaz).
     */
    public String yonetimOku(String k, String varsayilan) {
        try {
            String v = kasaOku(ayar(k, ""));
            if (v == null || v.isEmpty()) return varsayilan;
            // Kilitliyken (kasa anahtarı yok) dönen özel değerler girdi sayılmaz
            if ("kilitli".equals(v) || "cozulemedi".equals(v)) return varsayilan;
            return v;
        } catch (Throwable t) {
            return varsayilan;
        }
    }

    public void yonetimYaz(String k, String v) {
        try {
            ayarYaz(k, v == null || v.isEmpty() ? "" : kasaYaz(v));
        } catch (Throwable ignored) {
        }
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
                + " olusturma INTEGER DEFAULT 0, ust TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE mesaj (id TEXT PRIMARY KEY, sohbet TEXT, kanal TEXT DEFAULT '',"
                + " yon TEXT, tur TEXT, govde TEXT, dosya TEXT, ad TEXT, boy INTEGER DEFAULT 0,"
                + " mime TEXT, ts INTEGER, durum TEXT, gonderen TEXT, ek TEXT,"
                + " duzenlendi INTEGER DEFAULT 0, gecmis TEXT DEFAULT '', yanit TEXT DEFAULT '',"
                + " silme TEXT DEFAULT '')");
        db.execSQL("CREATE INDEX mesaj_sohbet ON mesaj(sohbet, kanal, ts)");
        db.execSQL("CREATE TABLE tepki (mesaj TEXT, uid TEXT, emoji TEXT, ts INTEGER DEFAULT 0,"
                + " PRIMARY KEY(mesaj, uid))");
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
        if (eski < 6) {
            try { db.execSQL("ALTER TABLE mesaj ADD COLUMN yanit TEXT DEFAULT ''"); } catch (Exception ignored) {}
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS tepki (mesaj TEXT, uid TEXT, emoji TEXT,"
                        + " ts INTEGER DEFAULT 0, PRIMARY KEY(mesaj, uid))");
            } catch (Exception ignored) {}
        }
        if (eski < 7) {
            // Kim okudu? (grup içinde üye başına görüldü bilgisi)
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS okunma (mesaj TEXT, uid TEXT,"
                        + " ts INTEGER DEFAULT 0, PRIMARY KEY(mesaj, uid))");
            } catch (Exception ignored) {}
        }
        if (eski < 8) {
            // Dal (kanal içi alt başlık): ust = üst kanalın id'si, boşsa normal kanal.
            try { db.execSQL("ALTER TABLE kanal ADD COLUMN ust TEXT DEFAULT ''"); } catch (Exception ignored) {}
        }
        if (eski < 9) {
            // Herkesten silinen mesajın kim sildiği: "" = gönderen, "yonetici" = grup yöneticisi.
            try { db.execSQL("ALTER TABLE mesaj ADD COLUMN silme TEXT DEFAULT ''"); } catch (Exception ignored) {}
        }
    }

    // ---------------- görüldü (okunma) ----------------
    public void okumaEkle(String mesaj, String uid) {
        if (mesaj == null || mesaj.isEmpty() || uid == null || uid.isEmpty()) return;
        try {
            ContentValues v = new ContentValues();
            v.put("mesaj", mesaj);
            v.put("uid", uid);
            v.put("ts", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("okunma", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Throwable ignored) {
        }
    }

    /** Okunmamış gelen mesajların id'leri (en yeniden eskiye doğru, en çok `sinir`). */
    public List<String> okunmamisGelenIdler(String sohbet, String kanal, int sinir) {
        List<String> l = new ArrayList<>();
        try {
            // kanal == null → sohbetin tümü; kanal == "" → yalnız genel (kanal='') mesajları.
            String sql = (kanal == null)
                    ? "SELECT id FROM mesaj WHERE sohbet=? AND yon='gelen' AND durum!='okundu' ORDER BY ts DESC LIMIT ?"
                    : "SELECT id FROM mesaj WHERE sohbet=? AND kanal=? AND yon='gelen' AND durum!='okundu' ORDER BY ts DESC LIMIT ?";
            String[] args = (kanal == null)
                    ? new String[]{sohbet, String.valueOf(sinir)}
                    : new String[]{sohbet, kanal, String.valueOf(sinir)};
            try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
                while (c.moveToNext()) l.add(c.getString(0));
            }
        } catch (Throwable ignored) {
        }
        return l;
    }

    /** Bir mesajı okuyan üyelerin uid listesi. */
    public List<String> okuyanlar(String mesaj) {
        List<String> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT uid FROM okunma WHERE mesaj=?", new String[]{mesaj})) {
            while (c.moveToNext()) l.add(c.getString(0));
        } catch (Throwable ignored) {
        }
        return l;
    }

    /** Bir kanalda okunmamış gelen mesaj sayısı (kanal == null → sohbetin tümü; "" → genel). */
    public int okunmamisSayi(String sohbet, String kanal) {
        try {
            if (kanal == null) {
                try (Cursor c = getReadableDatabase().rawQuery(
                        "SELECT COUNT(*) FROM mesaj WHERE sohbet=? AND yon='gelen' AND durum!='okundu'",
                        new String[]{sohbet})) {
                    return c.moveToFirst() ? c.getInt(0) : 0;
                }
            }
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM mesaj WHERE sohbet=? AND kanal=? AND yon='gelen' AND durum!='okundu'",
                    new String[]{sohbet, kanal})) {
                return c.moveToFirst() ? c.getInt(0) : 0;
            }
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Belirli bir gönderenden okunmamış gelen mesaj sayısı (bildirim: "Kişi: N mesaj"). */
    public int okunmamisGonderen(String sohbet, String gonderen) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM mesaj WHERE sohbet=? AND yon='gelen' AND durum!='okundu'"
                        + " AND gonderen=?", new String[]{sohbet, gonderen})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } catch (Throwable t) {
            return 0;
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
        String sql = "SELECT s.id,s.tip,s.ad,s.uyeler,s.son_zaman,s.sabit,s.arsiv,"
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
                m.put("okunmadi", c.getInt(7));
                m.put("son", kasaOku(c.getString(8)));
                m.put("sabit", c.getInt(5));
                m.put("arsiv", c.getInt(6));
                l.add(m);
            }
        }
        return l;
    }

    // ---------------- kanal ----------------
    public void kanalEkle(String id, String sohbet, String ad) {
        kanalEkle(id, sohbet, ad, "");
    }

    /** ust: kanal içi dal (thread) ise üst kanalın id'si, normal kanal ise "". */
    public void kanalEkle(String id, String sohbet, String ad, String ust) {
        ContentValues v = new ContentValues();
        v.put("id", id);
        v.put("sohbet", sohbet);
        v.put("ad", ad);
        v.put("olusturma", System.currentTimeMillis());
        v.put("ust", ust == null ? "" : ust);
        getWritableDatabase().insertWithOnConflict("kanal", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<Map<String, Object>> kanallar(String sohbet) {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,ad,ust FROM kanal WHERE sohbet=? ORDER BY olusturma ASC", new String[]{sohbet})) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getString(0));
                m.put("ad", c.getString(1));
                String ust = c.getString(2);
                m.put("ust", ust == null ? "" : ust);
                l.add(m);
            }
        }
        return l;
    }

    /** Kanal silinince içindeki dallar da gider. */
    public void kanalSil(String id) {
        getWritableDatabase().delete("kanal", "id=? OR ust=?", new String[]{id, id});
    }

    /** Kanal(lar)ın medya kimlikleri (kanalDegerleri: mesaj tablosundaki kanal alanı). */
    public List<String> kanalMedyaKimlikleri(String sohbet, List<String> kanalDegerleri) {
        List<String> l = new ArrayList<>();
        if (kanalDegerleri == null) return l;
        for (String kb : kanalDegerleri) {
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT DISTINCT dosya FROM mesaj WHERE sohbet=? AND kanal=? AND dosya<>''",
                    new String[]{sohbet, kb})) {
                while (c.moveToNext()) {
                    String s = c.getString(0);
                    if (s != null && !s.isEmpty() && !l.contains(s)) l.add(s);
                }
            }
        }
        return l;
    }

    /** Kanal(lar)ın tüm mesajlarını (tepki ve okunma kayıtlarıyla) siler; silinen satır sayısı. */
    public int kanalMesajSil(String sohbet, List<String> kanalDegerleri) {
        if (kanalDegerleri == null) return 0;
        int n = 0;
        SQLiteDatabase db = getWritableDatabase();
        for (String kb : kanalDegerleri) {
            List<String> idler = new ArrayList<>();
            try (Cursor c = db.rawQuery("SELECT id FROM mesaj WHERE sohbet=? AND kanal=?",
                    new String[]{sohbet, kb})) {
                while (c.moveToNext()) idler.add(c.getString(0));
            }
            for (String id : idler) {
                db.delete("tepki", "mesaj=?", new String[]{id});
                db.delete("okunma", "mesaj=?", new String[]{id});
            }
            n += db.delete("mesaj", "sohbet=? AND kanal=?", new String[]{sohbet, kb});
        }
        return n;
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
        v.put("yanit", m.get("yanit") == null ? "" : String.valueOf(m.get("yanit")));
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

    /** Mesajın durumu ("gonderildi" / "teslim" / "okundu" …). */
    public String mesajDurumAl(String id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT durum FROM mesaj WHERE id=? LIMIT 1", new String[]{id})) {
            if (c.moveToFirst()) {
                String d = c.getString(0);
                return d == null ? "" : d;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** Mesajın yönü: "giden" / "gelen" (yoksa ""). */
    public String mesajYon(String id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT yon FROM mesaj WHERE id=? LIMIT 1", new String[]{id})) {
            if (c.moveToFirst()) return c.getString(0) == null ? "" : c.getString(0);
        } catch (Throwable ignored) {
        }
        return "";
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
        if (kanal == null) {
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
                + "duzenlendi,gecmis,yanit,silme FROM mesaj"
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
                m.put("yanit", c.getString(15) == null ? "" : c.getString(15));
                String silme = c.getString(16);
                if (silme != null && !silme.isEmpty()) m.put("silme", silme);
                try {
                    if ("giden".equals(c.getString(1))) {
                        m.put("okuyan", okuyanlar(c.getString(0)));
                    }
                } catch (Throwable ignored) {
                }
                l.add(m);
            }
        }
        java.util.Collections.reverse(l);
        Map<String, List<Object>> tepkiler = tepkiTumu(sohbet);
        if (!tepkiler.isEmpty()) {
            for (Map<String, Object> m : l) {
                List<Object> t = tepkiler.get(String.valueOf(m.get("id")));
                if (t != null) m.put("tepki", t);
            }
        }
        return l;
    }

    // ---------------- tepki / silme ----------------
    public void tepkiKoy(String mesaj, String uid, String emoji) {
        try {
            if (emoji == null || emoji.isEmpty()) {
                getWritableDatabase().delete("tepki", "mesaj=? AND uid=?", new String[]{mesaj, uid});
                return;
            }
            ContentValues v = new ContentValues();
            v.put("mesaj", mesaj);
            v.put("uid", uid);
            v.put("emoji", emoji);
            v.put("ts", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("tepki", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Throwable ignored) {
        }
    }

    public List<Object> tepkiListesi(String mesaj) {
        List<Object> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT uid,emoji FROM tepki WHERE mesaj=? ORDER BY ts ASC", new String[]{mesaj})) {
            while (c.moveToNext()) l.add(Json.nesne("uid", c.getString(0), "emoji", c.getString(1)));
        }
        return l;
    }

    public Map<String, List<Object>> tepkiTumu(String sohbet) {
        Map<String, List<Object>> m = new LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT t.mesaj,t.uid,t.emoji FROM tepki t JOIN mesaj x ON x.id=t.mesaj"
                        + " WHERE x.sohbet=? ORDER BY t.ts ASC", new String[]{sohbet})) {
            while (c.moveToNext()) {
                String mid = c.getString(0);
                List<Object> l = m.get(mid);
                if (l == null) {
                    l = new ArrayList<>();
                    m.put(mid, l);
                }
                l.add(Json.nesne("uid", c.getString(1), "emoji", c.getString(2)));
            }
        } catch (Throwable ignored) {
        }
        return m;
    }

    /** Yerel silme: mesajı ve tepkilerini bu cihazdan kaldırır. */
    public void mesajSil(String id) {
        getWritableDatabase().delete("tepki", "mesaj=?", new String[]{id});
        getWritableDatabase().delete("mesaj", "id=?", new String[]{id});
    }

    /** Herkesten sil: gövde boşalır, "silindi" olur (düzenleme geçmişi de gider). */
    public void mesajHerkesSil(String id) {
        mesajHerkesSil(id, "");
    }

    /** silme: "" = gönderen sildi, "yonetici" = grup yöneticisi sildi. */
    public void mesajHerkesSil(String id, String silme) {
        ContentValues v = new ContentValues();
        v.put("tur", "silindi");
        v.put("govde", "");
        v.put("ad", "");
        v.put("dosya", "");
        v.put("gecmis", "");
        v.put("duzenlendi", 0);
        v.put("silme", silme == null ? "" : silme);
        getWritableDatabase().update("mesaj", v, "id=?", new String[]{id});
        getWritableDatabase().delete("tepki", "mesaj=?", new String[]{id});
    }

    /** Çevrimdışıyken gönderilen (durum = bekliyor) giden mesajlar. */
    public List<Map<String, Object>> bekleyenMesajlar(String sohbet) {
        List<Map<String, Object>> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,kanal,govde,ts,yanit FROM mesaj WHERE sohbet=? AND yon='giden'"
                        + " AND durum='bekliyor' AND tur!='silindi' ORDER BY ts ASC",
                new String[]{sohbet})) {
            while (c.moveToNext()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getString(0));
                m.put("kanal", c.getString(1) == null ? "" : c.getString(1));
                m.put("govde", kasaOku(c.getString(2)));
                m.put("ts", c.getLong(3));
                m.put("yanit", c.getString(4) == null ? "" : c.getString(4));
                l.add(m);
            }
        }
        return l;
    }

    /** Kaybolan mesajlar: sohbetin eski mesajlarını siler. */
    public int eskiMesajSil(String sohbet, long onceTs) {
        try {
            int n = getWritableDatabase().delete("mesaj", "sohbet=? AND ts<?",
                    new String[]{sohbet, String.valueOf(onceTs)});
            getWritableDatabase().execSQL("DELETE FROM tepki WHERE mesaj NOT IN (SELECT id FROM mesaj)");
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ---------------- sohbet sabit / arşiv ----------------
    public void sohbetSabit(String id, boolean sabit) {
        ContentValues v = new ContentValues();
        v.put("sabit", sabit ? 1 : 0);
        getWritableDatabase().update("sohbet", v, "id=?", new String[]{id});
    }

    public void sohbetArsiv(String id, boolean arsiv) {
        ContentValues v = new ContentValues();
        v.put("arsiv", arsiv ? 1 : 0);
        getWritableDatabase().update("sohbet", v, "id=?", new String[]{id});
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

    // ---------------- yedek (tüm tablolar) ----------------
    public static final String[] YEDEK_TABLOLAR = {
            "hesap", "kisi", "sohbet", "kanal", "mesaj", "ayar", "istek", "grup_davet",
            "arama_kayit", "katilma", "tepki"
    };

    /** Tüm tabloları JSON-uyumlu bir yapıya döker (yedekleme için). */
    public Map<String, Object> disariAktar() {
        Map<String, Object> kok = new LinkedHashMap<>();
        for (String t : YEDEK_TABLOLAR) {
            List<Object> satirlar = new ArrayList<>();
            try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM " + t, null)) {
                int n = c.getColumnCount();
                while (c.moveToNext()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 0; i < n; i++) {
                        String k = c.getColumnName(i);
                        if ("ayar".equals(t)) {
                            String ayk = c.getString(0);
                            if (ayk == null) continue;
                            if ("oto_anahtar".equals(ayk) || ayk.startsWith("katilma_bekle_")) continue;
                        }
                        int tip = c.getType(i);
                        if (tip == Cursor.FIELD_TYPE_INTEGER) row.put(k, c.getLong(i));
                        else if (tip == Cursor.FIELD_TYPE_FLOAT) row.put(k, c.getDouble(i));
                        else if (tip == Cursor.FIELD_TYPE_NULL) row.put(k, null);
                        else row.put(k, c.getString(i));
                    }
                    satirlar.add(row);
                }
            } catch (Throwable ignored) {
            }
            kok.put(t, satirlar);
        }
        return kok;
    }

    /** Yedekteki tabloları geri yükler (mevcut tabloların yerine geçer). */
    public void geriYukle(Map<String, Object> kok) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String t : YEDEK_TABLOLAR) {
                db.delete(t, null, null);
                for (Object o : Json.alDizi(kok, t)) {
                    if (!(o instanceof Map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> row = (Map<String, Object>) o;
                    ContentValues v = new ContentValues();
                    for (Map.Entry<String, Object> e : row.entrySet()) {
                        Object val = e.getValue();
                        if (val == null) v.putNull(e.getKey());
                        else if (val instanceof Number) {
                            if (val instanceof Double || val instanceof Float) v.put(e.getKey(), ((Number) val).doubleValue());
                            else v.put(e.getKey(), ((Number) val).longValue());
                        } else if (val instanceof Boolean) v.put(e.getKey(), (Boolean) val ? 1 : 0);
                        else v.put(e.getKey(), String.valueOf(val));
                    }
                    db.insertWithOnConflict(t, null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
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
