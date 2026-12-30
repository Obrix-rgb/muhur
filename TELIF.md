# Mühür — telif, lisans ve kaynak bilgisi

Mühür, **Obrix Messages 2.0.0** projesinin kendi kod tabanı üzerine kurulmuş bir
Android uygulamasıdır. Kaynak kodu **GitHub'da açıktır: https://github.com/Obrix-rgb/muhur**
(AGPL-3.0-or-later). Sürümler GitHub Releases altında `Muhur-<sürüm>.apk` olarak yayımlanır;
uygulama içi güncelleme denetimi de bu deponun `releases/latest` kaydını okur.

## Temel

- Mühür kaynak kodu (`app/`, `tools/`, `build.sh`): Obrix Messages 2.0.0'dan türetilmiştir.
  Obrix Messages tamamen bu proje için yazılmış özgün koddur (bkz. `obrix-messages-projesi.md`).
- Kodun, simgenin ve uygulama adının üçüncü bir kişi ya da şirkete ait telif hakkı yoktur;
  simge `tools/simge.py` tarafından üretilmiştir, font/varlık gömülü değildir.

## Fluxer'dan uyarlananlar

Kullanıcı isteğiyle ("açık kaynak fuxer uygulamasının kodlarını kullanarak") **Fluxer**
(https://github.com/fluxerapp/fluxer) deposunun yalnızca **renk sistemi** incelenmiştir:

- `fluxer_app/src/features/theme/utils/ColorSystemPalette.ts` içindeki renk aileleri
  (hue/saturation değerleri: neutralDark 258, brand 242, accentPurple 258/278, statusOnline 152 vb.)
  ve `fluxer_docs/src/styles/tokens.css` içindeki yarıçap/marka değerleri okundu.
- Bu değerlerden **renk paleti uyarlaması** yapıldı: `app/assets/ui/stil.css` değişkenleri ve
  `tools/simge.py` renkleri bu ailelerden türetildi.
- **Fluxer'dan tek satır kod kopyalanmadı**; sunucu/gateway/istemci mimarisi kullanılmadı,
  Fluxer adı, logosu, simgesi, yazı tipi veya varlığı uygulamada **yer almıyor**.
- Fluxer kaynak kodu **AGPL-3.0-or-later** ile lisanslıdır; bu proje de uyumluluk için
  **AGPL-3.0-or-later** altında kabul edilmiştir. Tam metin: `LICENSE` (Fluxer deposundan alınmamıştır,
  GNU'nun yayımladığı metindir; bu dosyadaki LICENSE Fluxer deposunun LICENSE dosyasının aynısıdır).

Sonuç: Mühür hiçbir yerde **Fluxer** adıyla anılmaz; kullanıcı arayüzünde yalnızca yukarıdaki
atıf notu yer alır.

## Sunucusuzluk

Mühür'ün hiçbir sunucusu, kaydı, hesap veritabanı veya bulutu yoktur:

- hesap cihazda doğar (takma ad + rastgele hesap anahtarı),
- kimlik doğrulama bir sunucuya değil, **anahtarın kendisine** dayanır,
- mesajlaşma Tor (.onion) üzerinden eşten eşe çalışır; her cihaz kendi gizli servisini kendisi
  barındırır, arada veriyi saklayan bir sunucu yoktur,
- arama/görüntü Tor'dan geçmez: UDP + STUN ile doğrudan delik açılır (iki taraf da simetrik NAT
  arkasındaysa TURN sunucusuz kurulamaz).

Fluxer'ın kendi sunucuları, API'leri, Discord benzeri bot/gateway altyapısı bu uygulamada
bulunmaz ve kullanılmaz.

## Sürüm 1.0.1 (15 Aralık 2026)

- Davet kodu öneki `MHR1` (eski `OBX4` kodları da kabul edilir).
- Bildirim başlığı "Mühür" (önceki "Obrix Messages" kalmıştı).
- Güncelleme katmanı tamamen kapatıldı: eski sürümdeki `Guncelleme.java` GitHub Releases
  (Obrix-rgb/obrix-messages) adresini sorguluyordu; artık ağ isteği yok, indirme kapalı
  ("Güncelleme kapalı — bu sürüm yerel olarak derlendi").
- Ayarlar'daki "Bağlantı" ve "Güncelleme" kutuları Tor'a ve yerel sürüme göre yeniden yazıldı.

## Sürüm 1.1.0 (15 Aralık 2026)

- **Açılış hatası düzeltildi** (`yok` ekranı): `YerelSunucu` kök isteği (`/<jeton>/`) hâlâ
  `assets/index.html` arıyordu; dosya taşındığı için 404 dönüyordu → artık `ui/index.html`.
- **QR kod** (kendi kodumuz): `app/assets/ui/qr.js` — ISO/IEC 18004 bayt kipi, sürüm 1–40,
  seviye L/M/Q/H, Reed–Solomon, maske ceza seçimi; blok/hizalama sayıları `ui/qr-tablo.js`
  (QR standardı sayıları, `tools/QrTablo.java` ile ZXing tablosundan okundu). Gidiş-dönüş testi:
  `tools/qr_test.js` + `tools/TestQr.java` (ZXing ile çözümleme) → **19/19 geçti**.
- **QR okuma (kamera)**: `Qr.java` (Camera1 + TextureView önizleme, ekranın üst %52'si) +
  ZXing core 3.5.3 (Apache-2.0, `app/libs/zxing-core-3.5.3.jar`, DEX'e gömülür). Okunan metin
  `qr` olayıyla gelir ve davet kodu alanına yazılır. Kamera izni yoksa istenir (istek kodu 13).
- **Davet kartı**: `davetKartiUret()` (canvas 1080×1600: MÜHÜR başlık, QR, takma ad, hesap no,
  "Kişi ekle → QR okut" yönlendirmesi) → `Paylas.java` + `KartProvider` (authority
  `dev.obrix.muhur.kart`): sistem paylaşım penceresi **veya** Galeriye kaydet (Resimler/Mühür).
- Ayarlar → "Davet kodum" kutusu: küçük QR, "QR'ı büyüt", "Kartı paylaş", "Galeriye kaydet".
  "Davet koduyla kişi ekle" paneli: "QR okut (kamera)" düğmesi + kod alanı.
- `build.sh`: `app/libs/*.jar` hem javac sınıf yoluna hem D8 girdisine eklenir.
- Bağımlılık notu: ZXing core Apache-2.0; QR standart tabloları (sayılar) ISO/IEC 18004'ten,
  ZXing'den **kod kopyalanmadı** (yalnız `Version` tablosunun sayıları okundu).

## Sürüm 1.2.0 (15 Aralık 2026) — Fluxer düzeni

Fluxer'ın mobil APK'sı (kullanıcının `/home/agora/Fluxer/com.fluxer-3160.apk`) incelendi:
Flutter (Dart AOT, 59,7 MB `libapp.so`), `libfluxer_voice`/`livekit`/`jingle_peerconnection` ve
`instance URL` (örn. fluxer.com) girişi içeren bir **istemci**; sunucu API'si + gateway olmadan
çalışmıyor ve E2EE/P2P'si yok. Dart AOT ikili kodu smali gibi yamanamadığı için "Fluxer APK'sını
sunucusuz yapmak" teknik olarak mümkün değil; kullanıcı bunun yerine **Fluxer düzeni**ni seçti.

- Arayüz yeniden düzenlendi (`app/assets/ui/index.html`, `uygulama.js`, `stil.css`):
  - Sol **sunucu rayı**: DM (✉) + gruplar (renkli baş harf düğmeleri, okunmamış rozeti) + ＋ (sunucu
    oluştur) + kişiler/davet + alt: benlik bilgisi çubuğu (avatar, ad, durum, ⋮ menü, ⚙ ayarlar).
  - **Yan sütun**: DM görünümü (istekler, doğrudan mesajlar, kişi ekle) ya da sunucu görünümü
    (metin kanalları: `# genel` + diğerleri, `＋ kanal ekle`, `🔊 Sesli oda`, `👥 Üyeler · N`,
    `＋ Üye ekle`, davet kodum / davet QR'ım).
  - Sohbet başlığı grup kanalında `# kanal` + "sunucu · uçtan uca şifreli"; kanal şeridi (eski
    cip satırı) gizlendi.
  - Ayarlar artık **kaplama** (`#gorunum-ayarlar`), geri düğmesi ve donanım geri tuşuyla kapanır.
  - "Kişiler" ve "Yeni sohbet" panelleri bloğa taşındı; `#fab` ve sekmeler kaldırıldı.
  - **Sesli oda**: üye listesi; bir üyeye dokun → birebir uçtan uca sesli arama (çok katılımcılı
    oda yok — `Arama` hâlâ tek eşli; panel bunu açıkça yazıyor).
- `Kopru.java`: yeni köprü metodu `kanallar` (grup kanallarını yan sütun için listeler).
- Test: `node tools/ui_test.js` — mini DOM ile 24/24 geçti (ray, yan sütun, kanal geçişi, başlık,
  ayarlar kaplaması, geri tuşu). `node --check` temiz.

## Sürüm 1.2.1 (16 Aralık 2026) — arama düzeltmeleri

- **Kök neden (gelen aramada "Sessiz" görünüp basınca aramanın açılması):** `index.html`'de
  `<div class="arama-not">` öğesinde `id="arama-not"` yoktu; `aramaCiz()` `$('#arama-not').textContent`
  satırında `TypeError` atıp **fonksiyonun geri kalanını (düğme etiketleri) hiç çalıştırmıyordu**.
  Bu yüzden gelen aramada düğme "✓ Kabul" yerine "🔇 Sessiz" kalıyor, ama tıklama işleyicisi
  `durum === 'gelen'` → `aramaKabul()` çağırdığı için "mute basınca açılıyor" görünüyordu.
  Düzeltme: `id="arama-not"` eklendi + gelen arama için **ayrı düğmeler** (`#btn-yanitla` yeşil,
  `#btn-reddet` kırmızı; `.arama-cevap` satırı, `.arama-katman.gelen` iken gösterilir ve
  `.arama-dugmeler` gizlenir). Çalarken (giden) yalnız Kapat görünür (`.giden` sınıfı).
- **Kök neden (arayanın sesi karşıya gitmiyor):** `mikrofonAcik` (Java) ve `S.mikrofonKapali` (JS)
  **aramalar arasında sıfırlanmıyordu**; bir aramada "Sessiz"e basıldıktan sonra sonraki aramada
  mikrofon sessiz kalıyordu (JS yeniden yüklenince düğme "mute değil" görünür, yani kullanıcı
  "Sessiz"e basınca ses açılır). Düzeltme: `Arama.baslat()` / `sinyal("arama")` / `bitir()` →
  `mikrofonAcik=true, kameraAcik=true, hoparlorAcik=true`; JS `aramaCiz` her olayda durumu
  `a.mikrofon / a.kamera / a.hoparlor` alanlarından eşitler.
- **Hoparlör düğmesi artık gerçek:** `Arama.hoparlor(boolean)` → `AudioManager.setSpeakerphoneOn`;
  `ozet()` "hoparlor" alanı; köprüye `hoparlor` metodu eklendi. Eskiden düğme sadece görseldi.
- **Dış adres keşfi geri geldi:** Mühür (Obrix 2.0.0 tabanı) `Medya.stunKesfet` çağırmıyordu →
  aramalar yalnız aynı ağda kuruluyordu. `baslat` (1600 ms) ve `yanitla` (1400 ms) STUN keşfi +
  `dogrudanBekci()` (20 sn içinde UDP bağlantısı yoksa "Doğrudan bağlantı kurulamadı (NAT)" ile bitir).
- Bildirime dokunma: JS `aramaEkran` olayını işler → `aramaDurum` çekip katmanı açar (önceden boştu).
- Test: `node tools/ui_test.js` **31/31** (gelen arama katmanı, Yanıtla → `aramaYanitla`,
  mikrofon kapalı → "Sessiz" seçili, bitince katman kapanır).

## Sürüm 1.3.0 (16 Aralık 2026) — GitHub'dan güncelleme, arama düzeltmeleri

- Proje GitHub'a taşındı: **Obrix-rgb/muhur** (public, AGPL-3.0-or-later). İmza anahtarı (`keys/`)
  ve derleme çıktıları (`yap/`, `*.apk`) depoya konmaz.
- **Güncelleme denetimi** (`Guncelleme.java`): GitHub Releases `releases/latest` → `tag_name` vs
  `versionCode`, APK eki boyutu/bağlantısı, sürüm notları. Yeni sürüm varsa uygulama **engelleyici
  ekranla kilitlenir** ("GÜNCELLEME GEREKLİ"); "İndir ve kur" APK'yı indirip sistem kurulum
  ekranını açar (`ApkProvider`), "Tarayıcıda aç" yedek yoldur. 30 dakikada bir sessiz denetim.
- **Mesaj isteği gecikmesi**: onion bağlantı zaman aşımı 60 sn → 25 sn; bekçi döngüsü 3 sn → 1,5 sn;
  başarılı bağlantıdan sonraki gereksiz 3 sn bekleme 300 ms; Tor hazır olunca `Ag.tumunuDene()`
  ile tüm bilinen eşlere hemen bağlanma denemesi (önce en fazla 1,5 sn beklenirdi).
- **Görüntülü arama**: `Kamera.java` yeniden yazıldı (kendi `HandlerThread`'i, önizleme geri
  çağrıları ana iş parçacığını bloklamaz; `SurfaceTexture(0)` + `setDefaultBufferSize`; çerçeve
  tamponu yeniden kullanılır; sensör yönüne göre 90/180/270° döndürme; ≤640 genişlik). Eski sürümde
  `Camera.open` Looper'sız iş parçacığından çağrıldığı için geri çağrılar ana iş parçacığına
  düşüyor, 1×1 yüzeyde bazı cihazlarda önizleme hiç başlamıyordu → görüntü yok.
- `Arama`: AudioTrack yazımı artık **bloklamayan** (`WRITE_NON_BLOCKING`) — alım döngüsü tıkanıp
  video karelerini bekletmiyor; `AudioRecord` kurulamazsa eski nesne bırakılır; kamera açılamazsa
  neden 1,8 sn sonra ekrana yazılır (`Kamera.sonHata()`).
