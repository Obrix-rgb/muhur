package dev.obrix.muhur;

import android.webkit.JavascriptInterface;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * WebView <-> Java köprüsü:
 *   Android.cagir(metot, argsJson, cbId)  ->  window.__cevap(cbId, sonuc)
 * Java olayları: window.__olay({olay:"...", veri:...})
 */
public final class Kopru {
    public interface Yuva {
        void jsCalistir(String kod);
    }

    private final Cekirdek cek;
    private final Yuva yuva;
    private final ExecutorService havuz = Executors.newFixedThreadPool(4);

    public Kopru(Cekirdek cek, Yuva yuva) {
        this.cek = cek;
        this.yuva = yuva;
    }

    @JavascriptInterface
    public void cagir(String metot, String argsJson, String cbId) {
        havuz.execute(() -> {
            Map<String, Object> sonuc;
            try {
                sonuc = isle(metot, Json.nesneOku(argsJson));
            } catch (Exception e) {
                sonuc = Cekirdek.hata(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            cevap(cbId, sonuc);
        });
    }

    public void cevap(String cbId, Map<String, Object> sonuc) {
        yuva.jsCalistir("window.__cevap(" + Json.yaz(cbId) + "," + Json.yaz(sonuc) + ")");
    }

    public void olay(String ad, Object veri) {
        yuva.jsCalistir("window.__olay(" + Json.yaz(Json.nesne("olay", ad, "veri", veri)) + ")");
    }

    private Map<String, Object> isle(String metot, Map<String, Object> a) {
        String s1 = Json.al(a, "a", "");
        String s2 = Json.al(a, "b", "");
        String s3 = Json.al(a, "c", "");
        switch (metot) {
            case "durum":
                return cek.hesapDurumu();
            case "kayit":
                return cek.hesapOlustur(s1);
            case "giris":
                return cek.giris(s1, s2);
            case "anahtarGoster":
                return cek.anahtarGoster();
            case "hesapDogrula":
                return cek.hesapDogrula(s1, s2);
            case "kilit":
                cek.cikisYap();
                return Cekirdek.basarili("");
            case "hesabiSil":
                return cek.hesabiSil(s1);
            case "genel":
                return cek.genelDurum();
            case "sohbetler": {
                Map<String, Object> m = Cekirdek.basarili("");
                java.util.List<Map<String, Object>> l = cek.depo.sohbetler();
                for (Map<String, Object> x : l) {
                    if ("grup".equals(String.valueOf(x.get("tip")))) {
                        String r = cek.depo.ayar("grup_resim_" + x.get("id"), "");
                        if (r != null && !r.isEmpty()) x.put("resim", r);
                        x.put("nsfw", cek.grupNsfw(String.valueOf(x.get("id"))));
                    }
                }
                m.put("liste", l);
                return m;
            }
            case "kisiler": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("liste", cek.depo.kisiler());
                m.put("cevrimici", cevrimici());
                return m;
            }
            case "mesajlar":
                return cek.mesajlariGetir(s1, s2,
                        (int) Json.alSayi(a, "limit", 80), (int) Json.alSayi(a, "offset", 0));
            case "gonder":
                return cek.mesajGonder(s1, s2, s3, Json.al(a, "yanit", ""));
            case "mesajSil":
                return cek.mesajSil(s1, s2, Json.alBool(a, "herkes", false));
            case "mesajBilgi":
                return cek.mesajBilgi(s1, s2);
            case "tepki":
                return cek.tepkiVer(s1, s2, s3);
            case "mesajIlet":
                return cek.mesajIlet(s1, s2, Json.al(a, "hedef", ""), Json.al(a, "hedefKanal", ""));
            case "sohbetSabit":
                return cek.sohbetSabitle(s1, Json.alBool(a, "on", true));
            case "sohbetArsiv":
                return cek.sohbetArsivle(s1, Json.alBool(a, "on", true));
            case "sohbetSessiz":
                return cek.sohbetSessiz(s1, Json.alBool(a, "on", true));
            case "kaybolan":
                return cek.kaybolanAyarla(s1, (int) Json.alSayi(a, "saniye", 0));
            case "engelle":
                return cek.engelle(s1, Json.alBool(a, "on", true));
            case "guvenlikNumarasi":
                return cek.guvenlikNumarasi(s1);
            case "guvenlikDogrula":
                return cek.guvenlikDogrula(s1, Json.alBool(a, "on", true));
            case "yedekKaydet":
                return MainActivity.yedekKaydetAc(s1);
            case "yedekYukle":
                return MainActivity.yedekYukleAc(s1);
            case "yaziBoyut":
                MainActivity.yaziBoyut((int) Json.alSayi(a, "a", 100));
                return Cekirdek.basarili("");
            case "ekranKoruma":
                MainActivity.ekranKoruma(Json.alBool(a, "on", true));
                return Cekirdek.basarili("");
            case "medyaPaylas":
                return Paylas.medyaPaylas(cek.ctx, s1, Json.al(a, "mime", ""), Json.al(a, "ad", ""));
            case "medyaKaydet":
                return Paylas.medyaKaydet(cek.ctx, s1, Json.al(a, "mime", ""), Json.al(a, "ad", ""));
            case "sesKayitBaslat":
                return SesKayit.baslat(cek.ctx);
            case "sesKayitBitir": {
                Map<String, Object> b = SesKayit.bitir();
                if (!Json.alBool(b, "ok", false)) return b;
                java.io.File f = SesKayit.sonDosya();
                if (f == null) return Cekirdek.hata("Kayıt dosyası yok");
                return cek.dosyaGonderDosya(s1, s2, f, "sesli-mesaj.m4a", "audio/mp4", "");
            }
            case "sesKayitIptal":
                return SesKayit.iptal();
            case "okundu":
                return cek.okundu(s1, s2);
            case "yaziyor":
                cek.yaziyorBildir(s1, s2, Json.alBool(a, "on", false));
                return Cekirdek.basarili("");
            case "kisiEkle":
                return cek.kisiEkle(s1);
            case "sohbetAc": {
                Map<String, Object> k = cek.depo.kisiOku(s1);
                if (k == null) return Cekirdek.hata("Kişi bulunamadı");
                cek.depo.sohbetGaranti(s1, "birey", String.valueOf(k.get("nick")), s1);
                return Cekirdek.basarili("");
            }
            case "grupOlustur": {
                List<String> uyeler = new ArrayList<>();
                for (Object o : Json.alDizi(a, "uyeler")) uyeler.add(String.valueOf(o));
                return cek.grupOlustur(s1, uyeler);
            }
            case "grupUyeDavet":
                return cek.grupUyeDavet(s1, s2);
            case "grupDavetGeriAl":
                return cek.grupDavetGeriAl(s1, s2);
            case "grupDavetKodla":
                return cek.grupDavetKodla(s1, s2);
            case "grupDavetKodu":
                return cek.grupDavetKodu(s1);
            case "grubaKatil":
                return cek.grubaKatil(s1);
            case "grupUyeler":
                return cek.grupUyeler(s1);
            case "grupUyeAt":
                return cek.grupUyeAt(s1, s2, Json.alBool(a, "ban", false));
            case "grupUyeBanla":
                return cek.grupUyeAt(s1, s2, true);
            case "grupSustur":
                return cek.grupSustur(s1, s2, (int) Json.alSayi(a, "dk", Cekirdek.SUSTURMA_DK));
            case "grupSusturKaldir":
                return cek.grupSusturKaldir(s1, s2);
            case "kullaniciProfili":
                return cek.kullaniciProfili(s1);
            case "kanalIzinAyarla": {
                List<String> gc = new ArrayList<>();
                for (Object o : Json.alDizi(a, "gc")) gc.add(String.valueOf(o));
                List<String> yc = new ArrayList<>();
                for (Object o : Json.alDizi(a, "yc")) yc.add(String.valueOf(o));
                return cek.kanalIzinAyarla(s1, s2, s3, gc, Json.al(a, "y", "herkes"), yc);
            }
            case "kanalIzin":
                return cek.kanalIzinOku(s1, s2);
            case "aramaGecmisi":
                return cek.aramaGecmisi();
            case "aramaGecmisiTemizle":
                return cek.aramaGecmisiTemizle();
            case "odaBaslat":
                return SesOda.al(cek.ctx, cek).baslat(s1);
            case "odaKatil":
                return SesOda.al(cek.ctx, cek).katil();
            case "odaAyril":
                SesOda.al(cek.ctx, cek).ayril("Odadan ayrıldın");
                return Cekirdek.basarili("");
            case "odaReddet":
                SesOda.al(cek.ctx, cek).davetReddet();
                return Cekirdek.basarili("");
            case "odaMikrofon":
                SesOda.al(cek.ctx, cek).mikrofon(Json.alBool(a, "acik", true));
                return Cekirdek.basarili("");
            case "odaHoparlor":
                SesOda.al(cek.ctx, cek).hoparlor(Json.alBool(a, "acik", true));
                return Cekirdek.basarili("");
            case "odaDurum": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("oda", SesOda.var() ? SesOda.al(cek.ctx, cek).ozet() : new LinkedHashMap<>());
                return m;
            }
            case "kanalEkle":
                return cek.kanalEkle(s1, s2);
            case "dalEkle":
                return cek.dalEkle(s1, s2, s3);
            case "kanalSil":
                return cek.kanalSil(s1);
            case "grupSil":
                return cek.grupSil(s1);
            case "grupResimSec":
                MainActivity.grupResimSeciciBaslat(s1);
                return Cekirdek.basarili("");
            case "grupResimKaldir":
                return cek.grupResimKaldir(s1);
            case "kanalNsfwAyarla":
                return cek.kanalNsfwAyarla(s1, s2, Json.alBool(a, "on", false));
            case "grupNsfwAyarla":
                return cek.grupNsfwAyarla(s1, Json.alBool(a, "on", false));
            case "kanallar": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("liste", cek.gorunurKanallar(s1));
                m.put("kurucu", cek.kanalEkleyebilir(s1));
                return m;
            }
            case "sohbetSil":
                return cek.sohbetSil(s1);
            case "sohbetTamSil":
                return cek.sohbetTamSil(s1);
            case "kisiSil":
                return cek.kisiSil(s1);
            case "istekler": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("liste", cek.istekler());
                return m;
            }
            case "istekKabul":
                return cek.istekKabul(s1);
            case "istekRed":
                return cek.istekRed(s1);
            case "davet":
                return Cekirdek.basarili(cek.davetKodu());
            case "davetCoz":
                return cek.davetCoz(s1);
            case "arama":
                return cek.aramaBaslat(s1);
            case "goruntuluArama":
                return cek.goruntuluArama(s1);
            case "aramaIzinIste":
                MainActivity.izinIsteArama(Json.alBool(a, "video", false));
                return Cekirdek.basarili("");
            case "aramaYanitla":
                return Arama.al(cek.ctx, cek).yanitla(Json.alBool(a, "kabul", true));
            case "aramaBitir":
                Arama.al(cek.ctx, cek).bitir("Kapatıldı");
                return Cekirdek.basarili("");
            case "mikrofon":
                Arama.al(cek.ctx, cek).mikrofon(Json.alBool(a, "acik", true));
                return Cekirdek.basarili("");
            case "kamera":
                Arama.al(cek.ctx, cek).kamera(Json.alBool(a, "acik", true));
                return Cekirdek.basarili("");
            case "hoparlor":
                Arama.al(cek.ctx, cek).hoparlor(Json.alBool(a, "acik", true));
                return Cekirdek.basarili("");
            case "aramaDurum": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("arama", Arama.var() ? Arama.al(cek.ctx, cek).ozet() : new LinkedHashMap<>());
                return m;
            }
            case "gunluk": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("satirlar", cek.ag == null ? new ArrayList<>() : cek.ag.gunluk());
                return m;
            }
            case "medyaTemizle":
                return cek.medyaTemizle();
            case "ayarOku": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("deger", cek.depo.ayar(s1, s2));
                return m;
            }
            case "ayarYaz":
                cek.depo.ayarYaz(s1, s2);
                return Cekirdek.basarili("");
            case "dosyaSec":
                MainActivity.dosyaSeciciBaslat(s1, s2);
                return Cekirdek.basarili("");
            case "izinIste":
                MainActivity.izinIsteMikrofon();
                return Cekirdek.basarili("");
            case "torBaslat":
                return cek.torBaslat();
            case "torDurdur":
                return cek.torDurdur();
            case "torDurum": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("tor", cek.torDurum());
                m.put("adres", cek.torAdresi());
                return m;
            }
            case "otoGiris":
                return cek.otomatikGiris();
            case "otoGirisAyarla":
                return cek.otoGiris(Json.alBool(a, "acik", true));
            case "otomatikGirisOnar":
                return cek.otoOnar();
            case "arkaPlanAyarla":
                ArkaPlan.ayarla(cek.ctx, Json.alBool(a, "acik", true));
                return Cekirdek.basarili(ArkaPlan.acik(cek.ctx)
                        ? "Arka planda çalış açık: mesaj ve arama bildirimleri gelir"
                        : "Arka planda çalış kapalı: arka planda kapanma süresi uygulanır");
            case "arkaPlanModAyarla":
                ArkaPlan.modAyarla(cek.ctx, s1);
                return Cekirdek.basarili(ArkaPlan.SAATLIK.equals(ArkaPlan.mod(cek.ctx))
                        ? "Saatlik uyanma açık: her saat başı kısa bağlanıp mesajları bildirir"
                        : (ArkaPlan.acik(cek.ctx)
                            ? "Sürekli dinleme açık: mesaj ve arama bildirimleri her zaman gelir"
                            : "Kapalı: arka planda kapanma süresi uygulanır"));
            case "arkaPlanDurum": {
                Map<String, Object> m = Cekirdek.basarili("");
                m.put("acik", ArkaPlan.acik(cek.ctx));
                m.put("mod", ArkaPlan.mod(cek.ctx));
                m.put("planli", UyanIsi.planliMi(cek.ctx));
                m.put("sonUyanma", UyanIsi.sonUyanma(cek.ctx));
                m.put("pilMuaf", ArkaPlan.pilMuaf(cek.ctx));
                return m;
            }
            case "pilMuafIste":
                ArkaPlan.pilMuafIste(cek.ctx);
                return Cekirdek.basarili("Pil optimizasyonu ayarları açıldı");
            case "cikis":
                return cek.cikisYap();
            case "guncellemeKontrol":
                return cek.guncellemeKontrol();
            case "guncellemeIndir":
                return cek.guncellemeIndir(s1);
            case "guncellemeKur":
                return cek.guncellemeKur();
            case "gonderBekleyen":
                return cek.bekleyenDosyaGonder(s1, s2, s3);
            case "dosyaBekleyenIptal":
                return cek.bekleyenDosyaIptal();
            case "mesajDuzenle":
                return cek.mesajDuzenle(s1, s2, s3);
            case "klavyeGif":
                return MainActivity.klavyeGifAc(s1, s2);
            case "grupKatilIstekleri":
                return cek.grupKatilIstekleri(s1);
            case "grupKatilOnayla":
                return cek.grupKatilOnayla(s1, s2, true);
            case "grupKatilReddet":
                return cek.grupKatilOnayla(s1, s2, false);
            case "playProtectAyarlari":
                return Guncelleme.playProtectAyarlari(cek.ctx);
            case "guncellemeAc":
                return cek.guncellemeAc(s1);
            case "baglantiAc":
                return cek.baglantiAc(s1);
            case "qrBaslat":
                return MainActivity.qrBaslat();
            case "qrDurdur":
                return MainActivity.qrDurdur();
            case "kartPaylas":
                return Paylas.paylas(cek.ctx, s1);
            case "kartKaydet":
                return Paylas.kaydet(cek.ctx, s1);
            default:
                return Cekirdek.hata("Bilinmeyen metot: " + metot);
        }
    }

    private Map<String, Object> cevrimici() {
        Map<String, Object> m = new LinkedHashMap<>();
        if (cek.ag != null) {
            for (Ag.Es e : cek.ag.esler()) m.put(e.uid, cek.ag.cevrimici(e.uid));
        }
        return m;
    }
}
