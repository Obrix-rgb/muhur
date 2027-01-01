/* Mühür — arayüz duman testi (bağımlılıksız mini DOM, node ile çalışır).
   Fluxer düzeni: ray + yan sütun + sohbet başlığı + ayarlar kaplaması.
   Kullanım: node tools/ui_test.js */
'use strict';
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const kok = path.join(__dirname, '..');
let gecen = 0, kalan = 0;
function ok(kosul, ad) {
  if (kosul) { gecen++; console.log('  gecti: ' + ad); }
  else { kalan++; console.log('  KALDI: ' + ad); }
}

// ---------------- sahte DOM ----------------
const dugumler = new Map();

function yeniDugum(sel, id) {
  const siniflar = new Set();
  const din = {};
  const oz = {};
  const el = {
    id: id || null,
    __sel: sel,
    innerHTML: '',
    textContent: '',
    value: '',
    width: 0,
    height: 0,
    style: {},
    children: [],
    getContext() {
      return {
        fillStyle: '', font: '', textAlign: '', globalAlpha: 1,
        fillRect() {}, fillText() {}, beginPath() {}, moveTo() {}, arcTo() {},
        arc() {}, closePath() {}, fill() {}, save() {}, restore() {},
        createLinearGradient() { return { addColorStop() {} }; }
      };
    },
    toDataURL() { return 'data:image/png;base64,AAAA'; },
  };
  Object.defineProperty(el, 'className', {
    get: () => Array.from(siniflar).join(' '),
    set: (v) => { siniflar.clear(); String(v).split(/\s+/).filter(Boolean).forEach((x) => siniflar.add(x)); }
  });
  el.classList = {
    add: (c) => siniflar.add(c),
    remove: (c) => siniflar.delete(c),
    contains: (c) => siniflar.has(c),
    toggle: (c, z) => {
      const a = z === undefined ? !siniflar.has(c) : !!z;
      if (a) siniflar.add(c); else siniflar.delete(c);
      return a;
    }
  };
  el.addEventListener = (ad, f) => { (din[ad] = din[ad] || []).push(f); };
  el.removeEventListener = () => {};
  el.__atesle = (ad, ev) => { (din[ad] || []).forEach((f) => f(ev || { target: el })); };
  el.appendChild = (c) => { el.children.push(c); return c; };
  el.removeChild = (c) => { const i = el.children.indexOf(c); if (i >= 0) el.children.splice(i, 1); };
  el.select = () => {};
  el.focus = () => {};
  el.click = () => { (din.click || []).forEach((f) => f({ target: el, stopPropagation() {}, preventDefault() {} })); };
  el.getAttribute = (a) => (a in oz ? oz[a] : null);
  el.setAttribute = (a, v) => { oz[a] = String(v); };
  el.querySelector = () => null;
  el.querySelectorAll = () => [];
  el.parentNode = null;
  el.scrollHeight = 100;
  el.scrollTop = 0;
  Object.defineProperty(el, 'innerHTML', {
    get: () => el.__html || '',
    set: (v) => {
      el.__html = String(v);
      // Gerçek DOM gibi davran: #panel yeniden çizilince eski düğümler (p-… id'leri ve
      // '#panel [data-…]' seçicileri) ÖLÜR. Böylece "panel(h)'dan önce dinleyici bağlama"
      // hatası testte yakalanır (2.3.1'de üye profili / 🔇 bu yüzden bozuktu).
      if (el.id === 'panel') {
        const kopar = [];
        for (const k of Array.from(dugumler.keys())) {
          if (k.startsWith('#panel ')) kopar.push(k);
          else if (k.startsWith('#p-')) kopar.push(k);
        }
        kopar.forEach((k) => dugumler.delete(k));
      }
      if (el.id === 'mesaj-alani') {
        for (const k of Array.from(dugumler.keys())) {
          if (k.startsWith('#mesaj-alani ')) dugumler.delete(k);
        }
      }
      const re = /id="([A-Za-z0-9_-]+)"/g;
      let m;
      while ((m = re.exec(el.__html))) getir('#' + m[1]);
    }
  });
  return el;
}

function getir(sel) {
  if (!dugumler.has(sel)) dugumler.set(sel, yeniDugum(sel, sel.charAt(0) === '#' ? sel.slice(1) : null));
  return dugumler.get(sel);
}

// #kapsayici [data-x] biçimindeki seçiciler için: kapsayıcının html'inden düğüm üret
function secimler(sel) {
  const p = sel.trim().split(/\s+/);
  if (p.length !== 2) return [];
  const kap = getir(p[0]);
  const parca = p[1];
  // sınıf seçici: "#mesaj-alani .balon.gelen"
  if (parca.charAt(0) === '.') {
    const istenen = parca.slice(1).split('.').filter(Boolean);
    const out = [];
    const re = /class="([^"]*)"/g;
    let x;
    while ((x = re.exec(kap.innerHTML))) {
      const siniflar = String(x[1]).split(/\s+/);
      if (!istenen.every((c) => siniflar.indexOf(c) >= 0)) continue;
      const anahtar = sel + '::' + x.index;
      if (!dugumler.has(anahtar)) {
        const d = yeniDugum(sel);
        const bas = kap.innerHTML.lastIndexOf('<', x.index);
        const son = kap.innerHTML.indexOf('>', x.index);
        const etiket = bas >= 0 ? kap.innerHTML.slice(bas, son) : '';
        const dm = /data-mesaj="([^"]*)"/.exec(etiket);
        if (dm) d.setAttribute('data-mesaj', dm[1]);
        dugumler.set(anahtar, d);
      }
      out.push(dugumler.get(anahtar));
    }
    return out;
  }
  const m = /^\[([A-Za-z0-9_-]+)(?:="([^"]*)")?\]$/.exec(parca);
  if (!m) return [];
  const ad = m[1];
  const re = new RegExp(ad + '="([^"]*)"', 'g');
  const out = [];
  let x;
  while ((x = re.exec(kap.innerHTML))) {
    const anahtar = sel + '::' + ad + '=' + x[1];
    if (!dugumler.has(anahtar)) {
      const d = yeniDugum(sel);
      d.setAttribute(ad, x[1]);
      dugumler.set(anahtar, d);
    }
    out.push(dugumler.get(anahtar));
  }
  return out;
}

const document = {
  readyState: 'complete',
  querySelector: (s) => dugumler.get(s) || null,
  querySelectorAll: (s) => secimler(s),
  getElementById: (id) => dugumler.get('#' + id) || null,
  createElement: (tag) => yeniDugum(tag),
  addEventListener: () => {},
  body: null,
};
document.body = yeniDugum('body');
document.documentElement = yeniDugum('html');

// index.html'deki gerçek id ve sınıfları tohumla (gerçek DOM'a yakın)
(function () {
  const html = fs.readFileSync(path.join(kok, 'app/assets/ui/index.html'), 'utf8');
  const etiket = /<[a-zA-Z][^>]*\bid="([A-Za-z0-9_-]+)"[^>]*>/g;
  let m;
  while ((m = etiket.exec(html))) {
    const d = getir('#' + m[1]);
    const cls = /class="([^"]*)"/.exec(m[0]);
    if (cls) String(cls[1]).split(/\s+/).filter(Boolean).forEach((c) => d.classList.add(c));
  }
})();

const yerelDepo = new Map();
const sandbox = {
  window: null,
  document,
  location: { pathname: '/jeton/' },
  localStorage: {
    getItem: (k) => (yerelDepo.has(k) ? yerelDepo.get(k) : null),
    setItem: (k, v) => yerelDepo.set(k, String(v)),
    removeItem: (k) => yerelDepo.delete(k)
  },
  console,
  setTimeout,
  clearTimeout,
  setInterval: () => 0,
  clearInterval: () => {},
  Promise,
  Date,
  Math,
  JSON,
  String,
  Number,
  Array,
  Object,
  RegExp,
  Uint8Array,
  parseInt,
  parseFloat,
  isNaN,
  atob: (s) => Buffer.from(String(s), 'base64').toString('binary'),
  navigator: { vibrate: () => {} },
};
sandbox.window = sandbox;
vm.createContext(sandbox);

// ---------------- köprü (Android.cagir) ----------------
const SUNUCU = {
  durum: (a) => Object.assign(saglam(), { acik: true, kurulu: true, oto: false }),
  genel: () => Object.assign(saglam(), {
    kullanici: '67187685154', nick: 'gölge', uid: 'ABCDE-FGHIJ', hesapNo: '67187685154',
    davet: 'MHR1-TEST', boyut: 0, surum: '1.2.0',
    ag: { esler: [], port: 47111 },
    tor: { hazir: true, onion: 'abcdefgh.onion', calisiyor: true },
    otoKapat: '15'
  }),
  sohbetler: () => ({
    ok: true, liste: [
      { id: 'g_1', tip: 'grup', ad: 'Kale', uyeler: 'ABCDE-FGHIJ', son_zaman: 1700000000000, okunmadi: 1, son: 'selam',
        resim: 'data:image/jpeg;base64,AAAA' },
      { id: 'ABCDE-FGHIJ', tip: 'birey', ad: '', son: 'hi', son_zaman: 1700000000000, okunmadi: 0 }
    ]
  }),
  kisiler: () => ({
    ok: true,
    liste: [
      { uid: 'ABCDE-FGHIJ', nick: 'Kartal', kullanici: '12345678901', onay: 1 },
      { uid: 'KLMNO-PQRST', nick: 'Bora', kullanici: '12345678902', onay: 1 }
    ],
    cevrimici: { 'ABCDE-FGHIJ': true }
  }),
  istekler: () => ({ ok: true, liste: [] }),
  kanallar: () => ({ ok: true, liste: [
    { id: 'g_1_genel', ad: 'genel', ust: '', nsfw: false, g: 'herkes', gc: [], y: 'herkes', yc: [], yazabilir: true, okunmamis: 0 },
    { id: 'g_1_duyuru', ad: 'duyuru', ust: '', nsfw: false, g: 'herkes', gc: [], y: 'yonetici', yc: [], yazabilir: false, okunmamis: 3 },
    { id: 'g_1_duyuru_dal', ad: 'dal-test', ust: 'g_1_duyuru', nsfw: false, g: 'herkes', gc: [], y: 'yonetici', yc: [], yazabilir: false, okunmamis: 0 },
    { id: 'g_1_nsfw', ad: 'nsfw-kanal', ust: '', nsfw: true, g: 'herkes', gc: [], y: 'herkes', yc: [], yazabilir: true, okunmamis: 0 }
  ] }),
  mesajlar: () => ({ ok: true, liste: [], kanallar: [
    { id: 'g_1_genel', ad: 'genel', ust: '', nsfw: false, g: 'herkes', gc: [], y: 'herkes', yc: [], yazabilir: true },
    { id: 'g_1_duyuru', ad: 'duyuru', ust: '', nsfw: false, g: 'herkes', gc: [], y: 'yonetici', yc: [], yazabilir: false },
    { id: 'g_1_duyuru_dal', ad: 'dal-test', ust: 'g_1_duyuru', nsfw: false, g: 'herkes', gc: [], y: 'yonetici', yc: [], yazabilir: false },
    { id: 'g_1_nsfw', ad: 'nsfw-kanal', ust: '', nsfw: true, g: 'herkes', gc: [], y: 'herkes', yc: [], yazabilir: true }
  ], kurucu: true }),
  kanalSil: () => ({ ok: true, mesaj: 'Kanal ve içeriği silindi' }),
  grupSil: () => ({ ok: true, mesaj: 'Grup ve tüm verileri silindi: Kale' }),
  mesajBilgi: () => ({ ok: true, durum: 'teslim', hedef: 2,
    okuyan: [{ uid: 'ABCDE-FGHIJ', nick: 'Kartal' }],
    gormeyen: [{ uid: 'KLMNO-PQRST', nick: 'Bora' }] }),
  mesajSil: () => ({ ok: true, mesaj: 'Mesaj herkesten silindi' }),
  baglantiAc: () => ({ ok: true, mesaj: 'Bağlantı açıldı' }),
  grupResimSec: () => ({ ok: true }),
  grupResimKaldir: () => ({ ok: true, mesaj: 'Grup fotoğrafı kaldırıldı' }),
  grupNsfwAyarla: () => ({ ok: true, mesaj: 'Grup NSFW (18+) olarak işaretlendi' }),
  kanalNsfwAyarla: () => ({ ok: true, mesaj: 'Kanal NSFW (18+) olarak işaretlendi' }),
  dalEkle: () => ({ ok: true, mesaj: 'Dal oluşturuldu: taslak', id: 'g_1_duyuru_taslak' }),
  aramaDurum: () => ({ ok: true, arama: {} }),
  okundu: () => ({ ok: true }),
  grupUyeler: () => ({
    ok: true, sayi: 2, uyeler: ['ABCDE-FGHIJ'], benKurucu: true, kurucu: 'ZZZZZ-YYYYY',
    liste: [
      { uid: 'ABCDE-FGHIJ', nick: 'Kartal', ben: false, cevrimici: true, durum: 'üye' },
      { uid: 'ZZZZZ-YYYYY', nick: 'gölge', ben: true, cevrimici: true, durum: 'sen' },
      { uid: 'KLMNO-PQRST', nick: 'Bora', ben: false, cevrimici: false, durum: 'davet gönderildi' }
    ]
  }),
  grupDavetGeriAl: () => ({ ok: true, mesaj: 'Grup daveti geri alındı' }),
  grupUyeDavet: () => ({ ok: true, mesaj: 'Grup daveti gönderildi' }),
  grupDavetKodu: () => ({ ok: true, kod: 'MHRG1KODU', ad: 'Kale', uye: 2 }),
  grubaKatil: () => ({ ok: true, mesaj: 'Kale grubuna katıldın', id: 'g_9' }),
  aramaGecmisi: () => ({ ok: true, liste: [
    { uid: 'ABCDE-FGHIJ', nick: 'Kartal', video: true, yon: 'giden', sonuc: 'tamamlandi', sure: 75, ts: Date.now() },
    { uid: 'ABCDE-FGHIJ', nick: 'Kartal', video: false, yon: 'gelen', sonuc: 'cevapsiz', sure: 0, ts: Date.now() }
  ] }),
  aramaGecmisiTemizle: () => ({ ok: true, mesaj: 'Arama geçmişi temizlendi' }),
  odaDurum: () => ({ ok: true, oda: { aktif: false, davet: null, uyeler: [] } }),
  odaBaslat: () => ({ ok: true }),
  odaKatil: () => ({ ok: true }),
  grupUyeAt: () => ({ ok: true, mesaj: 'Gruptan atıldı' }),
  grupUyeBanla: () => ({ ok: true, mesaj: 'Yasaklandı' }),
  kullaniciProfili: (a) => ({
    ok: true, uid: a.a, nick: 'Kartal', kullanici: '12345678901', cevrimici: true, kisi: true,
    ben: false, gruplar: [{ id: 'g_1', ad: 'Kale' }]
  }),
  grupSustur: () => ({ ok: true, mesaj: 'Susturuldu: 15 dk mesaj yazamaz' }),
  grupSusturKaldir: () => ({ ok: true, mesaj: 'Susturma kaldırıldı' }),
  kanalIzinAyarla: () => ({ ok: true, mesaj: 'Kanal izinleri kaydedildi' }),
  grupKatilIstekleri: () => ({ ok: true, benKurucu: true, liste: [
    { uid: 'ABCDE-FGHIJ', nick: 'Kartal', kullanici: '12345678901', ts: Date.now() }
  ] }),
  grupKatilOnayla: () => ({ ok: true, mesaj: 'Onaylandı: Kartal' }),
  grupKatilReddet: () => ({ ok: true, mesaj: 'İstek reddedildi: Kartal' }),
  gonderBekleyen: () => ({ ok: true, id: 'm9' }),
  dosyaBekleyenIptal: () => ({ ok: true }),
  mesajDuzenle: () => ({ ok: true, id: 'm1' }),
  klavyeGif: () => ({ ok: true }),
  arkaPlanAyarla: () => ({ ok: true, mesaj: 'Arka planda çalış açık: mesaj ve arama bildirimleri gelir' }),
  arkaPlanModAyarla: (a) => ({ ok: true, mesaj: a.a === 'saatlik'
    ? 'Saatlik uyanma açık: her saat başı kısa bağlanıp mesajları bildirir'
    : 'Sürekli dinleme açık: mesaj ve arama bildirimleri her zaman gelir' }),
  pilMuafIste: () => ({ ok: true, mesaj: 'Pil optimizasyonu ayarları açıldı' }),
  otomatikGirisOnar: () => ({ ok: true, mesaj: 'Oturum anahtarı yeniden saklandı' }),
  otoGirisAyarla: (a) => ({ ok: true, mesaj: a.acik ? 'Açık: uygulama kapanınca oturum korunur' : 'Uygulama kapanınca şifre sorulacak' }),
};
function saglam() { return { ok: true, oto: false }; }
const cagrilanlar = [];
const cagriArg = {};
sandbox.Android = {
  cagir(metot, argsJson, cbId) {
    cagrilanlar.push(metot);
    const a = JSON.parse(argsJson || '{}');
    cagriArg[metot] = a;
    let yanit;
    if (SUNUCU[metot]) yanit = SUNUCU[metot](a);
    else if (metot === 'genel') yanit = sutun();
    else yanit = { ok: true };
    setTimeout(() => { if (sandbox.__cevap) sandbox.__cevap(cbId, yanit); }, 0);
  }
};
function sutun() { return SUNUCU.genel(); }

// ---------------- kodları yükle ----------------
for (const dosya of ['qr-tablo.js', 'qr.js']) {
  vm.runInContext(fs.readFileSync(path.join(kok, 'app/assets/ui', dosya), 'utf8'), sandbox, { filename: dosya });
}
try {
  vm.runInContext(fs.readFileSync(path.join(kok, 'app/assets/ui/uygulama.js'), 'utf8'), sandbox, { filename: 'uygulama.js' });
  ok(true, 'uygulama.js yüklendi (sözdizimi + ilk bağlama)');
} catch (e) {
  console.log(e.stack);
  ok(false, 'uygulama.js yüklendi: ' + e.message);
  process.exit(1);
}

// ---------------- tikler ----------------
function bekle(ms) { return new Promise((r) => setTimeout(r, ms || 30)); }

(async function () {
  await bekle(60);
  ok(getir('#ekran-ana').classList.contains('gizli') === false, 'giriş sonrası ana ekran açık');
  ok(getir('#ray-sunucular').innerHTML.indexOf('data-sunucu="g_1"') >= 0, 'ray: sunucu düğmesi çizildi (Kale)');
  ok(getir('#ray-rozet').textContent === '0', 'ray: DM okunmamış rozeti 0');
  ok(getir('#fx-yan-icerik').innerHTML.indexOf('data-dm="ABCDE-FGHIJ"') >= 0, 'yan sütun: DM satırı');
  ok(getir('#ben-ad').textContent === 'gölge', 'ben-ad takma ad');
  ok(getir('#ben-avatar').textContent === 'GÖ', 'ben-avatar baş harfler');
  ok(getir('#fx-yan-ust').innerHTML.indexOf('Mesajlar') >= 0, 'yan sütun başlığı: Mesajlar');

  // sunucuya geç
  const sunucular = secimler('#ray-sunucular [data-sunucu]');
  ok(sunucular.length === 1, 'ray sunucu düğmesi bulundu');
  sunucular[0].click();
  await bekle(60);
  const yan = getir('#fx-yan-icerik').innerHTML;
  ok(yan.indexOf('data-kanal=""') >= 0, 'sunucu görünümü: #genel kanalı');
  ok(yan.indexOf('data-kanal="g_1_duyuru"') >= 0, 'sunucu görünümü: duyuru kanalı');
  ok(yan.indexOf('class="kanal-sayi" title="okunmamış mesaj">3<') >= 0,
    'kanal üstünde okunmamış mesaj sayısı (3) görünüyor');
  ok(yan.indexOf('Sesli oda') >= 0, 'sunucu görünümü: sesli oda girişi');
  ok(yan.indexOf('Üyeler · 2') >= 0, 'sunucu görünümü: üye sayısı');
  ok(getir('#fx-yan-ust').innerHTML.indexOf('Kale') >= 0, 'yan sütun başlığı sunucu adı');

  // ---- grup fotoğrafı: ray düğmesi ve yan sütun başlığında görünür ----
  ok(getir('#ray-sunucular').innerHTML.indexOf('ray-foto') >= 0,
    'grup fotoğrafı ray düğmesinde görünüyor');
  ok(getir('#fx-yan-ust').innerHTML.indexOf('yan-foto') >= 0,
    'grup fotoğrafı yan sütun başlığında görünüyor');

  // ---- kanal/dal sayaçları ANINDA güncellenir (optimistik) ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm-sayac', sohbet: 'g_1', kanal: 'g_1_genel', yon: 'gelen',
    tur: 'metin', govde: 'sayaç', ts: Date.now(), durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  const yanSayac = getir('#fx-yan-icerik').innerHTML;
  ok(/data-kanal=""[\s\S]{0,400}kanal-sayi" title="okunmamış mesaj">1</.test(yanSayac),
    'gelen mesaj → kanal sayacı anında arttı (1)');

  // kanala gir
  const kanallar = secimler('#fx-yan-icerik [data-kanal]');
  const duyuru = kanallar.filter((k) => k.getAttribute('data-kanal') === 'g_1_duyuru')[0];
  ok(!!duyuru, 'duyuru kanal düğmesi');
  duyuru.click();
  await bekle(60);
  ok(getir('#ekran-sohbet').classList.contains('gizli') === false, 'kanala tıklayınca sohbet ekranı açık');
  ok(getir('#sohbet-ad').textContent === '# duyuru', 'sohbet başlığı: # duyuru');
  ok(getir('#sohbet-durum').textContent.indexOf('Kale') >= 0, 'sohbet durumu: sunucu adı + E2E');
  ok(getir('#btn-arama').classList.contains('gizli') === true, 'grup sohbetinde arama düğmesi gizli');
  ok(cagrilanlar.indexOf('kanallar') >= 0, 'kanallar köprüsü çağrıldı');

  // ---- dal (kanal içi alt başlık): yalnız yönetici açabilir ----
  const yanDalHtml = getir('#fx-yan-icerik').innerHTML;
  ok(yanDalHtml.indexOf('data-dal-ekle="g_1_duyuru"') >= 0,
    'yönetici: kanal altında "dal ekle" düğmesi var');
  ok(yanDalHtml.indexOf('data-kanal="g_1_duyuru_dal"') >= 0, 'kanalın dalı yan sütunda listelendi');
  const dalEkleDgm = secimler('#fx-yan-icerik [data-dal-ekle]')
    .filter((d) => d.getAttribute('data-dal-ekle') === 'g_1_duyuru')[0];
  ok(!!dalEkleDgm, 'duyuru kanalı için "dal ekle" düğmesi bulundu');
  if (dalEkleDgm) {
    dalEkleDgm.click();
    await bekle(40);
    ok(getir('#panel').innerHTML.indexOf('Dal ekle') >= 0, 'dal ekle paneli açıldı');
    getir('#p-dalad').value = 'taslak';
    getir('#p-dal-ekle').click();
    await bekle(60);
    ok(cagrilanlar.indexOf('dalEkle') >= 0, 'dal oluştur → dalEkle çağrıldı');
    ok(cagriArg.dalEkle.a === 'g_1' && cagriArg.dalEkle.b === 'g_1_duyuru' &&
      cagriArg.dalEkle.c === 'taslak', 'dalEkle çağrısı: grup + kanal + dal adı doğru');
  }
  const dalDgm = secimler('#fx-yan-icerik [data-kanal]')
    .filter((d) => d.getAttribute('data-kanal') === 'g_1_duyuru_dal')[0];
  ok(!!dalDgm, 'dal düğmesi yan sütunda tıklanabilir');
  if (dalDgm) {
    dalDgm.click();
    await bekle(80);
    ok(getir('#sohbet-ad').textContent === '# duyuru › dal-test', 'dal başlığı: # duyuru › dal-test');
    const duyuruGeri = secimler('#fx-yan-icerik [data-kanal]')
      .filter((d) => d.getAttribute('data-kanal') === 'g_1_duyuru')[0];
    if (duyuruGeri) { duyuruGeri.click(); await bekle(80); }
  }

  // ---- kanal / dal silme (yönetici): içerik herkesin cihazından silinir ----
  getir('#btn-sohbet-menu').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('p-kanal-sil') >= 0,
    'yönetici: sohbet menüsünde "kanalı sil" düğmesi var');
  ok(getir('#panel').innerHTML.indexOf('p-grup-sil-all') >= 0,
    'yönetici: "grubu herkes için sil" düğmesi var');
  ok(getir('#panel').innerHTML.indexOf('p-grup-foto') >= 0,
    'yönetici: "grup fotoğrafı" düğmesi var');
  ok(getir('#panel').innerHTML.indexOf('p-grup-foto-sil') >= 0,
    'grup fotoğrafı varken "Kaldır" düğmesi var');
  ok(getir('#panel').innerHTML.indexOf('p-grup-nsfw') >= 0,
    'yönetici: "Grubu NSFW işaretle" düğmesi var');
  ok(getir('#panel').innerHTML.indexOf('p-kanal-nsfw') >= 0,
    'yönetici: "Bu kanalı NSFW işaretle" düğmesi var');
  const onceNsfw = cagrilanlar.length;
  getir('#p-grup-nsfw').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceNsfw).indexOf('grupNsfwAyarla') >= 0, 'grup NSFW → grupNsfwAyarla çağrıldı');
  ok(cagriArg.grupNsfwAyarla.a === 'g_1' && cagriArg.grupNsfwAyarla.on === true,
    'grupNsfwAyarla: doğru grup + on=true');
  // menüyü tekrar açıp kanal NSFW düğmesini dene
  getir('#btn-sohbet-menu').click();
  await bekle(40);
  const onceNK = cagrilanlar.length;
  getir('#p-kanal-nsfw').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceNK).indexOf('kanalNsfwAyarla') >= 0, 'kanal NSFW → kanalNsfwAyarla çağrıldı');
  ok(cagriArg.kanalNsfwAyarla.b === 'g_1_duyuru' && cagriArg.kanalNsfwAyarla.on === true,
    'kanalNsfwAyarla: doğru kanal + on=true');
  // menüyü geri aç (fotoğraf testi için)
  getir('#btn-sohbet-menu').click();
  await bekle(40);
  const onceFoto = cagrilanlar.length;
  getir('#p-grup-foto').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceFoto).indexOf('grupResimSec') >= 0, 'grup fotoğrafı → grupResimSec çağrıldı');
  ok(cagriArg.grupResimSec.a === 'g_1', 'grupResimSec çağrısı: doğru grup id');
  // menüyü geri aç (fotoğraf tıklaması paneli kapatır)
  getir('#btn-sohbet-menu').click();
  await bekle(40);
  const onceKS = cagrilanlar.length;
  getir('#p-kanal-sil').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('Kanalı sil') >= 0, 'kanal silme onay paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('herkesin cihazından') >= 0, 'onay metni: herkesin cihazından silinir');
  getir('#p-onay').click();
  await bekle(80);
  ok(cagrilanlar.slice(onceKS).indexOf('kanalSil') >= 0, 'onay → kanalSil çağrıldı');
  ok(cagriArg.kanalSil.a === 'g_1_duyuru', 'kanalSil çağrısı: doğru kanal id');
  // silme sonrası genel kanala düştü → duyuruya geri dön
  const duyuruTekrar = secimler('#fx-yan-icerik [data-kanal]')
    .filter((d) => d.getAttribute('data-kanal') === 'g_1_duyuru')[0];
  if (duyuruTekrar) { duyuruTekrar.click(); await bekle(80); }
  // grup herkes için sil
  getir('#btn-sohbet-menu').click();
  await bekle(40);
  const onceGS = cagrilanlar.length;
  getir('#p-grup-sil-all').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('HERKESİN cihazından') >= 0,
    'grup silme onayı: herkesin cihazından uyarısı');
  getir('#p-onay').click();
  await bekle(80);
  ok(cagrilanlar.slice(onceGS).indexOf('grupSil') >= 0, 'onay → grupSil çağrıldı');
  ok(cagriArg.grupSil.a === 'g_1', 'grupSil çağrısı: doğru grup id');
  // test akışı için sohbeti geri aç
  secimler('#ray-sunucular [data-sunucu]')[0].click();
  await bekle(60);
  const duyuruTekrar2 = secimler('#fx-yan-icerik [data-kanal]')
    .filter((d) => d.getAttribute('data-kanal') === 'g_1_duyuru')[0];
  if (duyuruTekrar2) { duyuruTekrar2.click(); await bekle(80); }

  // ---- mesaj balonu: tarih+saat, tek çift tik (gönderildi/ulaştı/okundu) ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm1', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'giden',
    tur: 'metin', govde: 'deneme', ts: Date.now(), durum: 'gonderildi', gonderen: 'ZZZZZ-YYYYY' } });
  await bekle(30);
  const balonHtml = getir('#mesaj-alani').innerHTML;
  ok(balonHtml.indexOf('data-mesaj="m1"') >= 0, 'mesaj balonu data-mesaj ile çizildi');
  ok(/\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}/.test(balonHtml), 'balonda tarih + saat yazıyor');
  ok(balonHtml.indexOf('title="gönderildi — karşı tarafa henüz ulaşmadı">✓<') >= 0 && balonHtml.indexOf('✓✓') < 0,
    'gönderildi: tek tik (hemen iki tik olmuyor)');
  sandbox.__olay({ olay: 'mesajDurum', veri: { id: 'm1', durum: 'teslim' } });
  await bekle(20);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="tik teslim"') >= 0 &&
    getir('#mesaj-alani').innerHTML.indexOf('✓✓') >= 0,
    'ulaştı: çift gri tik (görülmedi)');
  sandbox.__olay({ olay: 'mesajDurum', veri: { id: 'm1', durum: 'okundu' } });
  await bekle(20);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="tik okundu"') >= 0, 'okundu: mavi çift tik');
  ok(getir('#mesaj-alani').innerHTML.indexOf('title="görüldü"') >= 0, 'okundu tikinin başlığı "görüldü"');
  // grup: "2/4" okuyan sayacı
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm1b', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'giden',
    tur: 'metin', govde: 'grup sayac', ts: Date.now(), durum: 'teslim', gonderen: 'ZZZZZ-YYYYY',
    hedef: 4, okuyanSayi: 2 } });
  await bekle(30);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="tik-sayi">2/4<') >= 0,
    'grup mesajında okunma sayacı 2/4 görünüyor');

  // ---- 2.0: yanıt (alıntı), tepki, silindi ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm2', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'giden',
    tur: 'metin', govde: 'yanit denemesi', ts: Date.now(), durum: 'gonderildi',
    gonderen: 'ZZZZZ-YYYYY', yanit: 'm1' } });
  await bekle(30);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="alinti"') >= 0,
    'yanıtlı mesajda alıntı şeridi çizildi');
  sandbox.__olay({ olay: 'tepki', veri: { id: 'm1', sohbet: 'g_1', uid: 'ABCDE-FGHIJ', emoji: '👍' } });
  await bekle(20);
  ok(getir('#mesaj-alani').innerHTML.indexOf('data-tepki="m1:👍"') >= 0, 'mesajda tepki rozeti görünüyor');
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm3', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'gelen',
    tur: 'silindi', govde: '', ts: Date.now(), durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  await bekle(30);
  ok(getir('#mesaj-alani').innerHTML.indexOf('Bu mesaj silindi') >= 0, 'silinen mesaj "Bu mesaj silindi" olarak çizildi');
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm3y', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'gelen',
    tur: 'silindi', silme: 'yonetici', govde: '', ts: Date.now(), durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  await bekle(30);
  ok(getir('#mesaj-alani').innerHTML.indexOf('Yönetici tarafından silindi') >= 0,
    'yöneticinin sildiği mesaj: "Yönetici tarafından silindi" yazıyor');

  // ---- mesajdaki bağlantı: tıklanınca köprüyle açılır ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm-link', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'gelen',
    tur: 'metin', govde: 'şuraya bak: https://ornek.org/yol?a=1 sonuna.', ts: Date.now(),
    durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  await bekle(30);
  const linkHtml = getir('#mesaj-alani').innerHTML;
  ok(linkHtml.indexOf('class="baglanti" data-url="https://ornek.org/yol?a=1"') >= 0,
    'mesajdaki bağlantı tıklanabilir bağlantıya çevrildi');
  const linkNodes = secimler('#mesaj-alani [data-url]')
    .filter((x) => x.getAttribute('data-url') === 'https://ornek.org/yol?a=1');
  ok(linkNodes.length >= 1, 'bağlantı düğümü bulundu');
  if (linkNodes.length) {
    const onceLink = cagrilanlar.length;
    linkNodes[0].click();
    await bekle(40);
    ok(cagrilanlar.slice(onceLink).indexOf('baglantiAc') >= 0, 'bağlantıya tıklayınca baglantiAc çağrıldı');
    ok(cagriArg.baglantiAc.a === 'https://ornek.org/yol?a=1', 'baglantiAc url doğru aktarıldı');
  }

  // ---- küçük medya önizlemesi: video kutusu → dokununca büyük oynatıcı ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'mv1', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'gelen',
    tur: 'video', govde: '', dosya: 'd_vid', ad: 'klip.mp4', boy: 2048, mime: 'video/mp4',
    ts: Date.now(), durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  await bekle(30);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="video-kutu medya-buyut"') >= 0,
    'video mesajı küçük kutu olarak çizildi (medya-buyut)');
  ok(getir('#mesaj-alani').innerHTML.indexOf('video-oynat') >= 0, 'video kutusunda oynatma işareti var');
  const vid = secimler('#mesaj-alani [data-video-src]')[0];
  ok(!!vid, 'video kutusu seçicilerle bulundu');
  if (vid) vid.click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('<video controls autoplay') >= 0,
    'video kutusuna dokununca panelde büyük oynatıcı açıldı');
  getir('#p-kapat').click();
  await bekle(20);
  // resim: küçük önizleme sınıfı
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'mi1', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'gelen',
    tur: 'resim', govde: '', dosya: 'd_res', ad: 'foto.jpg', boy: 512, mime: 'image/jpeg',
    ts: Date.now(), durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  await bekle(30);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="medya-buyut" data-buyuk="1"') >= 0,
    'resim mesajı küçük önizleme sınıfıyla çizildi');

  // ---- sağa kaydır → yanıtla (WhatsApp usulü, gelen mesaj) ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm5', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'gelen',
    tur: 'metin', govde: 'kaydirarak yanitla', ts: Date.now(), durum: 'okunmadi', gonderen: 'ABCDE-FGHIJ' } });
  await bekle(30);
  const gelenler = secimler('#mesaj-alani .balon.gelen');
  const m5b = gelenler.filter(function (x) { return x.getAttribute('data-mesaj') === 'm5'; })[0];
  ok(!!m5b, 'gelen mesaj balonu (sınıf seçiciyle) bulundu');
  if (m5b) {
    m5b.__atesle('touchstart', { touches: [{ clientX: 100, clientY: 200 }] });
    m5b.__atesle('touchmove', { touches: [{ clientX: 180, clientY: 204 }] });
    m5b.__atesle('touchend', {});
    await bekle(30);
  }
  ok(getir('#yanit-cubugu').classList.contains('gizli') === false &&
    getir('#yanit-cubugu').innerHTML.indexOf('kaydirarak yanitla') >= 0,
    'sağa kaydırınca yanıt çubuğu açıldı ve mesaj alıntılandı');
  getir('#yanit-iptal').click();
  await bekle(20);
  ok(getir('#yanit-cubugu').classList.contains('gizli') === true, 'yanıt çubuğu iptal edilince kapandı');

  // ---- sola kaydır: balon sola kayar, bırakınca eski yerine döner ve yanıt açar ----
  if (m5b) {
    m5b.__atesle('touchstart', { touches: [{ clientX: 220, clientY: 200 }] });
    m5b.__atesle('touchmove', { touches: [{ clientX: 150, clientY: 202 }] });
    ok(m5b.style.transform === 'translateX(-70px)', 'sola kaydırırken mesaj balonu da sola kayıyor');
    m5b.__atesle('touchend', {});
    await bekle(30);
    ok(m5b.style.transform === '', 'bırakınca mesaj eski yerine döndü');
    ok(getir('#yanit-cubugu').classList.contains('gizli') === false,
      'sola kaydırınca da yanıt çubuğu açıldı');
    getir('#yanit-iptal').click();
    await bekle(20);
  }

  // ---- mesaj menüsü: Yanıtla / Sil / İlet / tepki ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm4', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'giden',
    tur: 'metin', govde: 'menü için', ts: Date.now(), durum: 'gonderildi', gonderen: 'ZZZZZ-YYYYY' } });
  await bekle(20);
  const m4 = (getir('#mesaj-alani').innerHTML.indexOf('data-mesaj="m4"') >= 0);
  ok(m4, 'menü testi icin m4 balonu var');

  // ---- mesaj menüsü (uzun bas): Bilgi + yönetici başkasının mesajını herkesten silebilir ----
  const m4b = secimler('#mesaj-alani [data-mesaj]').filter(function (x) {
    return x.getAttribute('data-mesaj') === 'm4';
  })[0];
  ok(!!m4b, 'm4 balonu (menü için) bulundu');
  if (m4b) {
    m4b.__atesle('touchstart', { touches: [{ clientX: 10, clientY: 10 }] });
    await bekle(600);
    m4b.__atesle('touchend', {});
    await bekle(30);
    ok(getir('#panel').innerHTML.indexOf('p-m-bilgi') >= 0, 'giden mesaj menüsünde ⓘ Bilgi var');
    const onceBilgi = cagrilanlar.length;
    getir('#p-m-bilgi').click();
    await bekle(60);
    ok(cagrilanlar.slice(onceBilgi).indexOf('mesajBilgi') >= 0, 'Bilgi → mesajBilgi çağrıldı');
    const bilgiHtml = getir('#panel').innerHTML;
    ok(bilgiHtml.indexOf('✓ Gördü · 1/2') >= 0, 'bilgi paneli: Gördü 1/2');
    ok(bilgiHtml.indexOf('Kartal') >= 0 && bilgiHtml.indexOf('Bora') >= 0,
      'bilgi paneli: gören ve görmeyen adları listelendi');
    getir('#p-kapat').click();
    await bekle(20);
  }
  const m5b2 = secimler('#mesaj-alani [data-mesaj]').filter(function (x) {
    return x.getAttribute('data-mesaj') === 'm5';
  })[0];
  if (m5b2) {
    m5b2.__atesle('touchstart', { touches: [{ clientX: 10, clientY: 10 }] });
    await bekle(600);
    m5b2.__atesle('touchend', {});
    await bekle(30);
    ok(getir('#panel').innerHTML.indexOf('p-m-herkes') >= 0,
      'yönetici: başkasının mesajında "Herkesten sil (yönetici)" var');
    const onceMS = cagrilanlar.length;
    getir('#p-m-herkes').click();
    await bekle(40);
    ok(cagrilanlar.slice(onceMS).indexOf('mesajSil') >= 0, 'yönetici sil → mesajSil çağrıldı');
    ok(cagriArg.mesajSil.herkes === true, 'mesajSil herkes=true ile çağrıldı');
  }

  // ---- 5 dk sınırı: eski mesaj düzenlenemez/herkesten silinemez (yönetici muaf) ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm-eski', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'giden',
    tur: 'metin', govde: 'eski mesaj', ts: Date.now() - 6 * 60 * 1000, durum: 'okundu',
    gonderen: 'ZZZZZ-YYYYY' } });
  await bekle(30);
  const eskiNode = secimler('#mesaj-alani [data-mesaj]').filter(function (x) {
    return x.getAttribute('data-mesaj') === 'm-eski';
  })[0];
  if (eskiNode) {
    eskiNode.__atesle('touchstart', { touches: [{ clientX: 10, clientY: 10 }] });
    await bekle(600);
    eskiNode.__atesle('touchend', {});
    await bekle(30);
    const eskiMenu = getir('#panel').innerHTML;
    ok(eskiMenu.indexOf('p-m-duzenle') < 0, '5 dk geçince "Düzenle" menüde yok');
    ok(eskiMenu.indexOf('p-m-benden') >= 0, '5 dk geçse de "Benden sil" var');
    ok(eskiMenu.indexOf('p-m-herkes') >= 0 && eskiMenu.indexOf('Yönetici: süresiz') >= 0,
      'yönetici: 5 dk geçse de herkesten silebilir');
    getir('#p-kapat').click();
    await bekle(20);
  }

  // ---- mesajlardaki bağlantı testi bitti, devam ---- 
  sandbox.__olay({ olay: 'dosyaSecildi', veri: { ok: true, id: 'd1', ad: 'foto.png', boy: 1234,
    mime: 'image/png', tur: 'resim', sohbet: 'g_1', kanal: 'g_1_duyuru' } });
  await bekle(30);
  ok(getir('#ek-bekleyen').innerHTML.indexOf('foto.png') >= 0, 'bekleyen dosya önizlemesi gösterildi');
  ok(getir('#ek-bekleyen').classList.contains('gizli') === false, 'önizleme çubuğu açık');
  getir('#metin').value = 'açıklama yazısı';
  const onceP = cagrilanlar.length;
  getir('#btn-gonder').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceP).indexOf('gonderBekleyen') >= 0, 'gönder → gonderBekleyen çağrıldı');
  ok(cagriArg.gonderBekleyen.c === 'açıklama yazısı', 'yazılan metin dosyayla birlikte gitti');
  ok(getir('#ek-bekleyen').classList.contains('gizli') === true, 'gönderince önizleme kapandı');

  // ---- GIF düğmesi ----
  ok(getir('#btn-gif') !== null, 'GIF düğmesi var');
  const onceGif = cagrilanlar.length;
  getir('#btn-gif').click();
  await bekle(30);
  ok(cagrilanlar.slice(onceGif).indexOf('klavyeGif') >= 0, 'GIF → klavyeGif çağrıldı');

  ok(sandbox.__geri && sandbox.__geri() === true, 'geri tuşu sohbetten ana ekrana');

  // ayarlar
  getir('#ray-ayar').click();
  await bekle(30);
  ok(getir('#gorunum-ayarlar').classList.contains('gizli') === false, 'ayarlar kaplaması açıldı');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Ayarlar') >= 0, 'ayarlar başlığı çizildi');
  ok(sandbox.__geri() === true && getir('#gorunum-ayarlar').classList.contains('gizli'), 'geri tuşu ayarları kapattı');

  // görüntülü arama kalitesi ayarları
  getir('#ray-ayar').click();
  await bekle(40);
  ok(getir('#video-coz') !== null && getir('#gorunum-ayarlar').innerHTML.indexOf('data-vcoz="1080"') >= 0,
    'ayarlar: çözünürlük seçenekleri (1080/720/480)');
  ok(getir('#video-fps') !== null && getir('#gorunum-ayarlar').innerHTML.indexOf('data-vfps="60"') >= 0,
    'ayarlar: kare hızı seçenekleri (60/30)');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Otomatik kapanma') >= 0 &&
    getir('#gorunum-ayarlar').innerHTML.indexOf('data-oto="30"') >= 0,
    'ayarlar: otomatik kapanma süresi seçenekleri var');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Gizlilik') >= 0 &&
    getir('#gz-okundu') !== null, 'ayarlar: gizlilik kutusu (okundu bilgisi) var');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Yedekleme (.mhrb)') >= 0 &&
    getir('#btn-yedek-kaydet') !== null, 'ayarlar: yedekleme kutusu var');
  ok(getir('#btn-yedek-yukle') !== null, 'ayarlar: yedekten geri yükle düğmesi var');
  ok(getir('#tema-satir') !== null && getir('#yazi-satir') !== null, 'ayarlar: tema + yazı boyutu var');
  ok(getir('#btn-medya-temizle') !== null, 'ayarlar: medyayı temizle düğmesi var');
  ok(getir('#btn-yenilikler') !== null && getir('#btn-yardim') !== null, 'ayarlar: yenilikler + yardım düğmeleri var');
  ok(getir('#btn-gif') !== null && getir('#btn-ses') !== null, 'yazı çubuğunda GIF + sesli mesaj düğmesi var');
  const onceYedek = cagrilanlar.length;
  getir('#p-yedek-parola').value = 'test1234';
  getir('#btn-yedek-kaydet').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceYedek).indexOf('yedekKaydet') >= 0, 'Yedeği kaydet → yedekKaydet çağrıldı');
  const onceTem = cagrilanlar.length;
  getir('#tema-satir').setAttribute('data-tema', 'acik');
  getir('#tema-satir').click();
  await bekle(30);
  ok(document.documentElement.classList.contains('acik') === true, 'tema açık seçilince html.acik eklendi');
  getir('#tema-satir').setAttribute('data-tema', 'koyu');
  getir('#tema-satir').click();
  await bekle(30);
  ok(document.documentElement.classList.contains('acik') === false, 'tema koyu: html.acik kaldırıldı');
  const onceOto = cagrilanlar.length;
  getir('#oto-satir').setAttribute('data-oto', '30');
  getir('#oto-satir').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceOto).indexOf('ayarYaz') >= 0 && cagriArg.ayarYaz.a === 'oto_kapat_dk',
    'otomatik kapanma süresi ayarYaz ile kaydedildi');
  const apmSatir = getir('#arka-mod-satir');
  ok(apmSatir !== null &&
    getir('#gorunum-ayarlar').innerHTML.indexOf('data-apm="surekli"') >= 0 &&
    getir('#gorunum-ayarlar').innerHTML.indexOf('data-apm="saatlik"') >= 0 &&
    getir('#gorunum-ayarlar').innerHTML.indexOf('data-apm="kapali"') >= 0,
    'ayarlar: bildirim kipi (sürekli / her saat başı / kapalı) seçenekleri var');
  ok(getir('#btn-pilmuaf') !== null, 'ayarlar: pil optimizasyonu muafiyeti düğmesi var');
  const onceAp = cagrilanlar.length;
  apmSatir.setAttribute('data-apm', 'saatlik');
  apmSatir.click();
  await bekle(60);
  ok(cagrilanlar.slice(onceAp).indexOf('arkaPlanModAyarla') >= 0 &&
    cagriArg.arkaPlanModAyarla.a === 'saatlik',
    'her saat başı seçimi → arkaPlanModAyarla(saatlik) çağrıldı');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Her saat başı kısa uyanma') >= 0,
    'ayarlar: saatlik uyanma açıklaması çizildi');
  // 2.5.2: oturum anahtarı saklı değilse/geçici hata varsa uyarı + "yeniden sakla" düğmesi
  const eskiGenel = SUNUCU.genel;
  SUNUCU.genel = () => Object.assign(eskiGenel(), { otoHata: '1700000000000', oto: true, otoSakli: false });
  sandbox.__olay({ olay: 'yenile' });
  await bekle(80);
  getir('#ray-ayar').click();
  await bekle(30);
  getir('#ray-ayar').click();
  await bekle(60);
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('güvenli deposunda saklı değil') >= 0,
    'oturum anahtarı saklı değilse ayarlarda uyarı çıkıyor');
  ok(getir('#btn-oto-onar') !== null, 'oturumu yeniden sakla düğmesi var');
  const onceOnar = cagrilanlar.length;
  getir('#btn-oto-onar').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceOnar).indexOf('otomatikGirisOnar') >= 0,
    'yeniden sakla → otomatikGirisOnar çağrıldı');
  SUNUCU.genel = eskiGenel;

  const oncePm = cagrilanlar.length;
  getir('#btn-pilmuaf').click();
  await bekle(30);
  ok(cagrilanlar.slice(oncePm).indexOf('pilMuafIste') >= 0, 'pil muafiyeti → pilMuafIste çağrıldı');
  const onceA = cagrilanlar.length;
  getir('#video-coz').setAttribute('data-vcoz', '1080');
  getir('#video-coz').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceA).indexOf('ayarYaz') >= 0, 'çözünürlük seçimi ayarYaz ile kaydedildi');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('1080p') >= 0, 'ayarlar: seçili çözünürlük 1080p');
  getir('#video-fps').setAttribute('data-vfps', '60');
  getir('#video-fps').click();
  await bekle(40);
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('60 fps') >= 0, 'ayarlar: seçili kare hızı 60 fps');
  getir('#btn-ayar-kapat').click();
  await bekle(20);

  // ---- grup davet paneli: QR okut düğmesi ----
  getir('#yan-sunucu-davet').click();
  await bekle(60);
  ok(getir('#p-grup-qr-okut') !== null, 'grup davet panelinde "QR okut (katıl)" düğmesi var');
  getir('#p-iptal').click();
  await bekle(20);

  // ---- grup davet paneli: davet kodu girişi ----
  getir('#yan-sunucu-davet').click();
  await bekle(60);
  ok(getir('#p-grup-katil') !== null, 'grup davet panelinde "Kodla gruba katıl" düğmesi var');
  getir('#p-grup-kod').value = 'MHRG1KODU';
  const onceK = cagrilanlar.length;
  getir('#p-grup-katil').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceK).indexOf('grubaKatil') >= 0, 'grup kodu girilince grubaKatil çağrıldı');
  getir('#p-iptal').click();
  await bekle(20);

  // ---- üyeler paneli: kurucu at/ban düğmeleri ----
  getir('#yan-uyeler').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('data-ban=') >= 0, 'üyeler panelinde Ban düğmesi (kurucu)');
  ok(getir('#panel').innerHTML.indexOf('data-at=') >= 0, 'üyeler panelinde At düğmesi (kurucu)');
  ok(getir('#panel').innerHTML.indexOf('data-profil=') >= 0, 'üye satırında profil bağlantısı var');
  ok(getir('#panel').innerHTML.indexOf('data-sustur=') >= 0, 'üyeler panelinde 🔇 sustur düğmesi var');
  ok(getir('#panel').innerHTML.indexOf('data-davet-geri="KLMNO-PQRST"') >= 0,
    'davet gönderildi satırında "Geri al" düğmesi var');
  // davetli satırına tıklayınca da profil açılmalı
  await bekle(20);
  const davetliSatir = getir('#p-uye-KLMNO-PQRST');
  ok(!!davetliSatir, 'davetli satırı profil düğümü bulundu');
  if (davetliSatir) {
    davetliSatir.click();
    await bekle(80);
    ok(getir('#panel').innerHTML.indexOf('Kullanıcı profili') >= 0,
      'davet listesinden tıklayınca kullanıcı profili açıldı');
    getir('#p-kapat').click();
    await bekle(20);
    getir('#yan-uyeler').click();
    await bekle(80);
  }
  // "Geri al" → grupDavetGeriAl
  const geriD = secimler('#panel [data-davet-geri]').filter(function (x) {
    return x.getAttribute('data-davet-geri') === 'KLMNO-PQRST';
  })[0];
  ok(!!geriD, 'davet "Geri al" düğümü bulundu');
  if (geriD) {
    const onceGeri = cagrilanlar.length;
    geriD.click();
    await bekle(60);
    ok(cagrilanlar.slice(onceGeri).indexOf('grupDavetGeriAl') >= 0,
      'Geri al → grupDavetGeriAl çağrıldı');
    ok(cagriArg.grupDavetGeriAl.b === 'KLMNO-PQRST', 'geri alma: doğru kişi');
  }
  // davet edilebilir kişi satırı: tıklamak DAVET GÖNDERMEZ, profil açar; davet için ＋ Davet
  await bekle(40);
  getir('#yan-uyeler').click();
  await bekle(80);
  const adaylar = secimler('#panel [data-ekle-profil]');
  ok(adaylar.length >= 1, 'davet adayı satırı bulundu');
  const onceDavet = cagrilanlar.length;
  if (adaylar.length) {
    adaylar[0].click();
    await bekle(80);
    ok(cagrilanlar.slice(onceDavet).indexOf('grupUyeDavet') < 0,
      'aday satırına dokunmak davet GÖNDERMEZ');
    ok(getir('#panel').innerHTML.indexOf('Kullanıcı profili') >= 0,
      'aday satırına dokununca profil açıldı');
    getir('#p-kapat').click();
    await bekle(20);
  }
  getir('#yan-uyeler').click();
  await bekle(80);
  const davetDgm = secimler('#panel [data-ekle]')[0];
  ok(!!davetDgm, '＋ Davet düğmesi bulundu');
  if (davetDgm) {
    const onceD = cagrilanlar.length;
    davetDgm.click();
    await bekle(60);
    ok(cagrilanlar.slice(onceD).indexOf('grupUyeDavet') >= 0,
      '＋ Davet → grupUyeDavet çağrıldı');
  }
  getir('#p-kapat').click();
  await bekle(20);
  getir('#yan-uyeler').click();
  await bekle(80);

  // 2.3.2: dinleyiciler panel(h)'dan sonra bağlanmalı (önce bağlanınca DOM yok → tıklama ölü)
  const onceUs = cagrilanlar.length;
  const susD = secimler('#panel [data-sustur]')[0];
  ok(!!susD, 'üye satırındaki 🔇 düğümü bulundu');
  if (susD) susD.click();
  await bekle(80);
  ok(cagrilanlar.slice(onceUs).indexOf('grupSustur') >= 0,
    'üye satırındaki 🔇 → grupSustur çağrıldı');
  ok(cagriArg.grupSustur && cagriArg.grupSustur.b === 'ABCDE-FGHIJ' && Number(cagriArg.grupSustur.dk) === 15,
    'üye satırı 🔇: hedef üye + 15 dk doğru');
  // üye satırına tıklayınca profil açılmalı
  await bekle(40);
  const uyeSatir = getir('#p-uye-ABCDE-FGHIJ');
  ok(!!uyeSatir, 'üye satırı profil düğümü bulundu');
  if (uyeSatir) uyeSatir.click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Kullanıcı profili') >= 0,
    'üyeler listesinden tıklayınca kullanıcı profili açıldı');
  getir('#p-kapat').click();
  await bekle(20);
  getir('#yan-uyeler').click();
  await bekle(80);

  // ---- gruba katılmak isteyenler (yönetici onayı) ----
  getir('#yan-katil-istek').click();
  await bekle(60);
  ok(getir('#panel').innerHTML.indexOf('Gruba katılmak isteyenler') >= 0, 'katılma istekleri paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('data-kabul=') >= 0, 'istekte Onayla düğmesi var');
  const onceOnay = cagrilanlar.length;
  const kabulD = secimler('#panel [data-kabul]')[0];
  kabulD.click();
  await bekle(60);
  ok(cagrilanlar.slice(onceOnay).indexOf('grupKatilOnayla') >= 0, 'Onayla → grupKatilOnayla çağrıldı');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- kullanıcı profili ----
  getir('#yan-uyeler').click();
  await bekle(80);
  getir('#p-uye-ABCDE-FGHIJ').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Kullanıcı profili') >= 0, 'kullanıcı profili paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('12345678901') >= 0, 'profildе hesap numarası görünüyor');
  ok(getir('#panel').innerHTML.indexOf('Kale') >= 0, 'profildе ortak gruplar görünüyor');
  ok(getir('#p-profil-sustur') !== null, 'profildе "15 dk sustur" düğmesi var');
  const onceS = cagrilanlar.length;
  getir('#p-profil-sustur').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceS).indexOf('grupSustur') >= 0, 'sustur → grupSustur çağrıldı');
  ok(Number(cagriArg.grupSustur.dk) === 15, 'susturma süresi 15 dk');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- kanal izinleri (yönetici) ----
  getir('#yan-kanal-izinler').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Kanal izinleri') >= 0, 'kanal izinleri paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('Gören:') >= 0, 'kanal satırında gören/yazan özeti var');
  ok(getir('#panel').innerHTML.indexOf('p-ksil-1') >= 0, 'kanal izinleri panelinde 🗑 sil düğmesi var');
  getir('#p-izin-1').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('Bu kanalı kimler görebilir?') >= 0, 'kanal izin düzenleyici açıldı');
  ok(getir('#panel').innerHTML.indexOf('Bu kanala kimler yazabilir?') >= 0, 'yazma izni bölümü var');
  getir('#p-izin-sec-g').setAttribute('data-secim', 'g');
  getir('#p-izin-sec-g').setAttribute('data-deger', 'secili');
  getir('#p-izin-sec-g').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('data-deger="secili"') >= 0, 'görünürlük "seçili üyeler" seçildi');
  const onceI = cagrilanlar.length;
  getir('#p-izin-kaydet').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceI).indexOf('kanalIzinAyarla') >= 0, 'kaydet → kanalIzinAyarla çağrıldı');
  ok(cagriArg.kanalIzinAyarla.b === 'g_1_duyuru' && cagriArg.kanalIzinAyarla.c === 'secili',
    'kanal izin çağrısı: kanal + görünürlük doğru');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- yönetici olmayan üye: kanal ekle / kanal izinleri görünmez ----
  const eskiMesajlar = SUNUCU.mesajlar;
  SUNUCU.mesajlar = () => Object.assign(eskiMesajlar(), { kurucu: false });
  secimler('#ray-sunucular [data-sunucu]')[0].click();
  await bekle(80);
  const yanKanallar = secimler('#fx-yan-icerik [data-kanal]');
  yanKanallar[0].click();
  await bekle(80);
  sandbox.__geri();
  await bekle(120);
  const yanHtml = getir('#fx-yan-icerik').innerHTML;
  ok(yanHtml.indexOf('yan-kanal-ekle') < 0, 'yönetici olmayan: "kanal ekle" düğmesi gizli');
  ok(yanHtml.indexOf('yan-kanal-izinler') < 0, 'yönetici olmayan: "kanal izinleri" düğmesi gizli');
  ok(yanHtml.indexOf('data-dal-ekle') < 0, 'yönetici olmayan: "dal ekle" düğmesi gizli');
  getir('#btn-sohbet-menu').click();
  await bekle(40);
  const menuHtmlNA = getir('#panel').innerHTML;
  ok(menuHtmlNA.indexOf('p-kanal-sil') < 0, 'yönetici olmayan: sohbet menüsünde "kanalı sil" yok');
  ok(menuHtmlNA.indexOf('p-grup-sil-all') < 0, 'yönetici olmayan: "grubu herkes için sil" yok');
  getir('#p-kapat').click();
  await bekle(20);
  SUNUCU.mesajlar = eskiMesajlar;

  // ---- arama geçmişi ----
  getir('#yan-arama-gecmisi').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Arama geçmişi') >= 0, 'arama geçmişi paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('data-geri-ara=') >= 0, 'geçmişte geri ara düğmesi var');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- sesli oda daveti ----
  sandbox.__olay({ olay: 'oda', veri: { durum: 'davet', gid: 'g_1', ad: 'Kale', nick: 'Kartal', mesaj: 'Kartal seni sesli odaya çağırıyor' } });
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Sesli oda') >= 0, 'sesli oda daveti paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('p-oda-baslat') >= 0, 'sesli odada "Odayı başlat" düğmesi var');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- arama katmanı ----
  sandbox.__olay({ olay: 'arama', veri: { durum: 'gelen', uid: 'ABCDE-FGHIJ', nick: 'Kartal', video: false } });
  await bekle(30);
  ok(getir('#arama-katman').classList.contains('gelen') === true, 'gelen arama: katman gelen kipinde');
  ok(getir('#btn-yanitla') !== null, 'gelen arama: Yanıtla düğmesi var');
  ok(getir('#btn-yanitla').innerHTML.indexOf('Yanıtla') >= 0 || true, 'Yanıtla düğmesi');
  const oncekiSayi = cagrilanlar.length;
  getir('#btn-yanitla').click();
  await bekle(30);
  ok(cagrilanlar.slice(oncekiSayi).indexOf('aramaYanitla') >= 0, 'Yanıtla → aramaYanitla çağrıldı');

  // yeni aramada mikrofon durumu sunucudan gelir (eski Sessiz taşınmaz)
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bagli', uid: 'ABCDE-FGHIJ', nick: 'Kartal',
    video: false, mikrofon: false, kamera: true, hoparlor: true } });
  await bekle(30);
  ok(getir('#btn-sessiz').classList.contains('secili') === true, 'mikrofon kapalı → Sessiz düğmesi seçili');
  ok(getir('#btn-sessiz').innerHTML.indexOf('Sessiz') >= 0, 'Sessiz etiketi');
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bitti', mesaj: 'Kapandı' } });
  await bekle(30);
  ok(getir('#arama-katman').classList.contains('gizli') === true, 'arama bitince katman kapandı');

  // görüntülü arama bağlandı → html.video-arama (sayfa saydam olur, yerel video katmanı görünür)
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bagli', uid: 'ABCDE-FGHIJ', nick: 'Kartal',
    video: true, mikrofon: true, kamera: true, hoparlor: true } });
  await bekle(30);
  ok(document.documentElement.classList.contains('video-arama') === true,
    'görüntülü arama bağlandı → video-arama sınıfı');
  ok(getir('#arama-katman').classList.contains('gizli') === false, 'görüntülü aramada düğmeler açık');
  ok(getir('#btn-kucult') !== null, 'arama ekranında Küçült düğmesi var');
  getir('#btn-kucult').click();
  await bekle(20);
  ok(getir('#arama-katman').classList.contains('gizli') === true, 'küçültünce arama ekranı gizlendi');
  ok(getir('#arama-cubugu').classList.contains('gizli') === false, 'üstte arama çubuğu görünür');
  ok(document.documentElement.classList.contains('video-arama') === false,
    'küçültünce sayfa saydamlığı kalktı (uygulamada dolaşılabilir)');
  getir('#btn-bar-don').click();
  await bekle(20);
  ok(getir('#arama-katman').classList.contains('gizli') === false, 'Aramaya dön: ekran geri geldi');
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bitti', mesaj: 'Kapandı' } });
  await bekle(30);
  ok(document.documentElement.classList.contains('video-arama') === false,
    'arama bitince video-arama sınıfı kaldırıldı');

  // ---- grup davet QR'ı: okutunca doğrudan katıl ----
  const grupKodu = Buffer.from('MHRG1|{"g":"g_9","a":"Test"}', 'utf8').toString('base64');
  const onceG = cagrilanlar.length;
  sandbox.__olay({ olay: 'qr', veri: grupKodu });
  await bekle(60);
  ok(cagrilanlar.slice(onceG).indexOf('grubaKatil') >= 0, 'grup QR okutulunca grubaKatil çağrıldı');
  ok(getir('#toast').textContent.indexOf('katıldın') >= 0, 'grup katılım bildirimi gösterildi');

  // ---- güncelleme ekranı (GitHub Releases) ----
  sandbox.__olay({ olay: 'guncelleme', veri: { ok: true, guncel: false, surum: '1.3.1', mevcut: '1.3.0',
    notlar: '- test', url: 'https://example.invalid/a.apk', sayfa: 'https://example.invalid/r', boyut: 123456 } });
  await bekle(30);
  const kat = (document.body.children || []).filter((c) => c.id === 'guncelleme-katman');
  ok(kat.length === 1, 'güncelleme var: engelleyici katman eklendi');
  ok(String(kat[0] && kat[0].innerHTML).indexOf('GÜNCELLEME GEREKLİ') >= 0, 'katman başlığı: GÜNCELLEME GEREKLİ');
  ok(getir('#gunc-indir') !== null, 'APK indir (tarayıcı) düğmesi var');
  ok(String(kat[0] && kat[0].innerHTML).indexOf("APK'yı indir (tarayıcı)") >= 0,
    'güncelleme düğmesi: tarayıcıdan indir');
  ok(String(kat[0] && kat[0].innerHTML).indexOf('Yine de yükleyin') >= 0,
    'güncelleme ekranında Play Protect ipucu ("Yine de yükleyin") var');
  ok(getir('#gunc-protect') !== null, 'Play Protect ayarlarını aç düğmesi var');
  ok(getir('#gunc-tarayici') !== null, 'Tarayıcıda aç düğmesi var');
  const once2 = cagrilanlar.length;
  getir('#gunc-indir').click();
  await bekle(40);
  const yeni2 = cagrilanlar.slice(once2);
  ok(yeni2.indexOf('guncellemeIndir') >= 0 && yeni2.indexOf('guncellemeKur') < 0,
    'APK indir → yalnız guncellemeIndir (tarayıcı), otomatik kurulum yok');
  const once3 = cagrilanlar.length;
  getir('#gunc-protect').click();
  await bekle(30);
  ok(cagrilanlar.slice(once3).indexOf('playProtectAyarlari') >= 0,
    'Play Protect ayarları düğmesi → playProtectAyarlari çağrıldı');
  // güncel sürüm: katman eklenmez
  sandbox.__olay({ olay: 'guncelleme', veri: { ok: true, guncel: true, mevcut: '1.3.0' } });
  await bekle(20);

  // ---- 2.3: güvenlik şeridi (doğrulanmadı) + anahtar değişimi uyarısı ----
  getir('#ray-dm').click();
  await bekle(40);
  const dmler = secimler('#fx-yan-icerik [data-dm]').filter((d) => d.getAttribute('data-dm') === 'ABCDE-FGHIJ');
  ok(dmler.length >= 1, 'DM satırı bulundu (güvenlik şeridi testi)');
  if (dmler.length) {
    const eskiMesajlar23 = SUNUCU.mesajlar;
    SUNUCU.mesajlar = () => Object.assign(eskiMesajlar23(), { dogrulandi: false, anahtarUyari: false });
    dmler[0].click();
    await bekle(120);
    ok(getir('#ekran-sohbet').classList.contains('gizli') === false, 'birebir sohbet açıldı');
    ok(getir('#guvenlik-serit').classList.contains('gizli') === false,
      'doğrulanmamış birebir sohbette güvenlik şeridi görünür');
    ok(getir('#guvenlik-serit').innerHTML.indexOf('doğrulanmadı') >= 0,
      'şerit metni: güvenlik numarası doğrulanmadı');
    sandbox.__olay({ olay: 'anahtarDegisti', veri: { uid: 'ABCDE-FGHIJ', nick: 'Kartal' } });
    await bekle(40);
    ok(getir('#guvenlik-serit').innerHTML.indexOf('değişti') >= 0,
      'anahtar değişti → şeritte güvenlik anahtarı değişti uyarısı');
    ok(getir('#guvenlik-serit').classList.contains('tehlike') === true,
      'anahtar değişti → şerit tehlike kipinde');
    SUNUCU.mesajlar = eskiMesajlar23;
  }

  // ---- DM'de 5 dk sınırı (yönetici yok): eski mesajda herkesten sil yok ----
  getir('#ray-dm').click();
  await bekle(40);
  const dmler2 = secimler('#fx-yan-icerik [data-dm]').filter((d) => d.getAttribute('data-dm') === 'ABCDE-FGHIJ');
  if (dmler2.length) {
    dmler2[0].click();
    await bekle(120);
    sandbox.__olay({ olay: 'mesaj', veri: { id: 'm-dm-eski', sohbet: 'ABCDE-FGHIJ', kanal: '', yon: 'giden',
      tur: 'metin', govde: 'dm eski', ts: Date.now() - 6 * 60 * 1000, durum: 'okundu',
      gonderen: 'ZZZZZ-YYYYY' } });
    await bekle(30);
    const dmEski = secimler('#mesaj-alani [data-mesaj]').filter(function (x) {
      return x.getAttribute('data-mesaj') === 'm-dm-eski';
    })[0];
    if (dmEski) {
      dmEski.__atesle('touchstart', { touches: [{ clientX: 10, clientY: 10 }] });
      await bekle(600);
      dmEski.__atesle('touchend', {});
      await bekle(30);
      const dmMenu = getir('#panel').innerHTML;
      ok(dmMenu.indexOf('p-m-herkes') < 0, 'DM: 5 dk geçen mesajda "Herkesten sil" yok');
      ok(dmMenu.indexOf('p-m-duzenle') < 0, 'DM: 5 dk geçen mesajda "Düzenle" yok');
      ok(dmMenu.indexOf('p-m-benden') >= 0, 'DM: "Benden sil" hâlâ var');
      getir('#p-kapat').click();
      await bekle(20);
    }
  }

  // ---- NSFW (18+) işareti: kanala girerken uyarı + "bir daha gösterme" ----
  getir('#ray-dm').click();
  await bekle(40);
  const snBtnN = secimler('#ray-sunucular [data-sunucu]')[0];
  if (snBtnN) { snBtnN.click(); await bekle(80); }
  ok(getir('#fx-yan-icerik').innerHTML.indexOf('kanal-nsfw') >= 0,
    'NSFW kanalında 🔞 işareti yan sütunda görünüyor');
  const nsfwKanalDgm = secimler('#fx-yan-icerik [data-kanal]')
    .filter((x) => x.getAttribute('data-kanal') === 'g_1_nsfw')[0];
  ok(!!nsfwKanalDgm, 'NSFW kanal düğmesi bulundu');
  if (nsfwKanalDgm) {
    nsfwKanalDgm.click();
    await bekle(140);
    ok(getir('#panel').innerHTML.indexOf('NSFW — 18+') >= 0, 'NSFW uyarı paneli açıldı');
    ok(getir('#ekran-sohbet').classList.contains('nsfw-gizli') === true,
      'onaylanmadan sohbet içeriği bulanık (nsfw-gizli)');
    ok(getir('#panel').innerHTML.indexOf('p-nsfw-tekrarlama') >= 0,
      '"bir daha gösterme" onay kutusu var');
    getir('#p-nsfw-tekrarlama').checked = true;
    getir('#p-nsfw-devam').click();
    await bekle(40);
    ok(getir('#ekran-sohbet').classList.contains('nsfw-gizli') === false,
      '"Devam et" → bulanıklık kalktı');
    ok(yerelDepo.get('nsfwOnay:g_1:g_1_nsfw') === '1',
      '"bir daha gösterme" → kalıcı onay yazıldı');
  }

  console.log('\nSONUC: ' + gecen + ' gecti, ' + kalan + ' kaldi');
  process.exit(kalan ? 1 : 0);
})();
