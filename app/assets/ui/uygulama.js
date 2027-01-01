/* Mühür — arayüz mantığı (çerçevesiz, bağımlılıksız) */
(function () {
  'use strict';

  var $ = function (s) { return document.querySelector(s); };
  var $$ = function (s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };

  // ------------------------------------------------------------------ köprü
  var cbSayac = 0;
  var bekleyenCbs = {};
  var Android = window.Android;

  function cagir(metot, args) {
    return new Promise(function (coz, reddet) {
      var id = 'c' + (++cbSayac);
      bekleyenCbs[id] = coz;
      try {
        Android.cagir(metot, JSON.stringify(args || {}), id);
      } catch (e) {
        delete bekleyenCbs[id];
        reddet(e);
      }
      setTimeout(function () {
        if (bekleyenCbs[id]) { delete bekleyenCbs[id]; coz({ ok: false, hata: 'zaman aşımı' }); }
      }, 45000);
    });
  }
  window.__cevap = function (id, sonuc) {
    var f = bekleyenCbs[id];
    delete bekleyenCbs[id];
    if (f) f(sonuc || { ok: false, hata: 'boş yanıt' });
  };

  // ------------------------------------------------------------------ durum
  var S = {
    hazir: false,
    kullanici: '', nick: '', uid: '', davet: '', boyut: 0,
    sohbetler: [], kisiler: [], esler: [], cevrimici: {}, kanalOnbellek: {},
    sohbet: null, kanal: '', mesajlar: [], kanallar: [],
    istekler: [], tor: {}, agPort: 47111, guncelleme: null,
    arama: { durum: 'yok' }, mikrofonKapali: false, kameraAcik: true, hoparlor: true,
    video: { cozunurluk: '720', fps: '30' },
    sonYazma: 0,
    yuzdeler: {},
    otoKapat: '15', arkaPlan: true, arkaPlanMod: 'surekli', pilMuaf: false, sonUyanma: 0, uyanmaSayisi: 0, uyanPlanli: null,
    bekleyenDosya: null, duzenleId: null, aramaKucuk: false,
    yanit: null, ilkOkunmamis: null, gizlilik: { okundu: true, cevrimici: true, bildirimGizle: false },
    engelli: [], tema: 'koyu', yaziBoyut: '100', sesKayit: false, secim: null, otoHata: '', otoSakli: true,
    dogrulanan: {}, anahtarUyari: {}
  };

  // ------------------------------------------------------------------ yardımcı
  function kacis(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }
  function saat(ts) {
    var d = new Date(Number(ts) || Date.now());
    return ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
  }
  function tarihSaat(ts) {
    var d = new Date(Number(ts) || Date.now());
    return ('0' + d.getDate()).slice(-2) + '.' + ('0' + (d.getMonth() + 1)).slice(-2) + '.' +
      d.getFullYear() + ' ' + ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
  }
  function tarihEtiketi(ts) {
    var d = new Date(Number(ts) || Date.now());
    var bugun = new Date();
    var fark = Math.floor((new Date(bugun.getFullYear(), bugun.getMonth(), bugun.getDate()) -
      new Date(d.getFullYear(), d.getMonth(), d.getDate())) / 86400000);
    if (fark === 0) return 'bugün';
    if (fark === 1) return 'dün';
    return d.getDate() + '.' + (d.getMonth() + 1) + '.' + d.getFullYear();
  }
  function bas(ad) {
    ad = String(ad || '?').trim();
    if (!ad) return '?';
    var p = ad.split(/\s+/);
    if (p.length > 1) return (p[0][0] + p[1][0]).toUpperCase();
    return ad.slice(0, 2).toUpperCase();
  }
  function renk(tohum) {
    var h = 0, s = String(tohum || 'x');
    for (var i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) % 360;
    return 'linear-gradient(135deg, hsl(' + h + ',62%,58%), hsl(' + ((h + 46) % 360) + ',68%,46%))';
  }
  function boyutYazi(n) {
    n = Number(n) || 0;
    if (n < 1024) return n + ' B';
    if (n < 1048576) return (n / 1024).toFixed(1) + ' KB';
    if (n < 1073741824) return (n / 1048576).toFixed(1) + ' MB';
    return (n / 1073741824).toFixed(2) + ' GB';
  }
  function medyaUrl(id) {
    var yol = location.pathname;
    if (yol.slice(-1) === '/') yol = yol.slice(0, -1);
    return yol + '/m/' + encodeURIComponent(id);
  }
  var toastZaman = 0;
  function toast(metin, sure) {
    var t = $('#toast');
    t.textContent = metin;
    t.classList.remove('gizli');
    clearTimeout(toastZaman);
    toastZaman = setTimeout(function () { t.classList.add('gizli'); }, sure || 2400);
  }

  // ------------------------------------------------------------------ QR / davet kartı
  function qrMatris(metin) {
    if (!metin || !window.QR) return null;
    try { return window.QR.uret(metin, 'M'); } catch (e) { return null; }
  }

  function yuvarlakDikdortgen(ctx, x, y, w, h, r) {
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.arcTo(x + w, y, x + w, y + h, r);
    ctx.arcTo(x + w, y + h, x, y + h, r);
    ctx.arcTo(x, y + h, x, y, r);
    ctx.arcTo(x, y, x + w, y, r);
    ctx.closePath();
  }

  /** QR'ı canvasa çizer (beyaz zemin + 4 modül sessiz alan). */
  function qrCanvasCiz(el, metin, px) {
    if (typeof el === 'string') el = document.getElementById(el);
    if (!el) return false;
    var q = qrMatris(metin);
    if (!q) return false;
    px = px || 720;
    el.width = px;
    el.height = px;
    var ctx = el.getContext('2d');
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, px, px);
    var mod = Math.floor(px / (q.boyut + 8));
    var ic = mod * (q.boyut + 8);
    var bas = Math.floor((px - ic) / 2);
    ctx.fillStyle = '#0D0C15';
    for (var r = 0; r < q.boyut; r++) {
      for (var c = 0; c < q.boyut; c++) {
        if (!q.moduller[r * q.boyut + c]) continue;
        ctx.fillRect(bas + (c + 4) * mod, bas + (r + 4) * mod, mod, mod);
      }
    }
    return true;
  }

  function kirp(s, n) {
    s = String(s == null ? '' : s);
    return s.length > n ? s.slice(0, n - 1) + '…' : s;
  }

  /** Paylaşılabilir davet kartı (PNG data URL). */
  function davetKartiUret() {
    var q = qrMatris(S.davet);
    if (!q) return null;
    var W = 1080, H = 1600;
    var c = document.createElement('canvas');
    c.width = W;
    c.height = H;
    var ctx = c.getContext('2d');
    if (!ctx) return null;
    var g = ctx.createLinearGradient(0, 0, W, H);
    g.addColorStop(0, '#221A52');
    g.addColorStop(0.55, '#141227');
    g.addColorStop(1, '#0B0A14');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, W, H);
    ctx.save();
    ctx.globalAlpha = 0.07;
    ctx.fillStyle = '#7C6BF7';
    ctx.beginPath(); ctx.arc(W - 60, 40, 340, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = '#F2B84B';
    ctx.beginPath(); ctx.arc(30, H - 60, 300, 0, Math.PI * 2); ctx.fill();
    ctx.restore();
    ctx.textAlign = 'center';
    ctx.fillStyle = '#F2B84B';
    ctx.font = '800 92px "Segoe UI", Roboto, sans-serif';
    ctx.fillText('MÜHÜR', W / 2, 170);
    ctx.fillStyle = '#9694B0';
    ctx.font = '600 33px "Segoe UI", Roboto, sans-serif';
    ctx.fillText('Sunucusuz · uçtan uca şifreli', W / 2, 226);
    var levha = 820, lx = (W - levha) / 2, ly = 286;
    yuvarlakDikdortgen(ctx, lx, ly, levha, levha, 46);
    ctx.fillStyle = '#FFFFFF';
    ctx.fill();
    var toplam = q.boyut + 8;
    var mod = Math.floor((levha - 84) / toplam);
    var ic = mod * toplam;
    var ox = Math.round(lx + (levha - ic) / 2), oy = Math.round(ly + (levha - ic) / 2);
    ctx.fillStyle = '#0D0C15';
    for (var r = 0; r < q.boyut; r++) {
      for (var k = 0; k < q.boyut; k++) {
        if (!q.moduller[r * q.boyut + k]) continue;
        var px = ox + (k + 4) * mod, py = oy + (r + 4) * mod;
        var pw = ox + (k + 5) * mod - px, ph = oy + (r + 5) * mod - py;
        ctx.fillRect(px, py, pw, ph);
      }
    }
    ctx.fillStyle = '#ECEBF5';
    ctx.font = '800 74px "Segoe UI", Roboto, sans-serif';
    ctx.fillText(kirp(S.nick || '—', 18), W / 2, ly + levha + 100);
    ctx.fillStyle = '#9694B0';
    ctx.font = '600 40px ui-monospace, Menlo, monospace';
    ctx.fillText('Hesap No  ' + (S.hesapNo || S.kullanici || ''), W / 2, ly + levha + 172);
    ctx.fillStyle = '#A9A7C4';
    ctx.font = '600 33px "Segoe UI", Roboto, sans-serif';
    ctx.fillText('Uygulamada “Kişi ekle → QR okut” ile tara', W / 2, H - 150);
    ctx.fillStyle = '#6E6C86';
    ctx.font = '500 29px "Segoe UI", Roboto, sans-serif';
    ctx.fillText('Bu kodu yalnız güvendiğin kişiyle paylaş', W / 2, H - 98);
    try { return c.toDataURL('image/png'); } catch (e) { return null; }
  }

  function kartPaylas() {
    var url = null;
    try { url = davetKartiUret(); } catch (e) { url = null; }
    if (!url) return toast('Davet kodu hazır değil');
    toast('Kart hazırlanıyor…');
    cagir('kartPaylas', { a: url }).then(function (r) {
      if (!r.ok) toast(r.hata || 'Paylaşılamadı');
    });
  }

  function kartKaydet() {
    var url = null;
    try { url = davetKartiUret(); } catch (e) { url = null; }
    if (!url) return toast('Davet kodu hazır değil');
    cagir('kartKaydet', { a: url }).then(function (r) {
      toast(r.mesaj || (r.ok ? 'Galeriye kaydedildi' : 'Kaydedilemedi'));
    });
  }

  function qrPaneli() {
    if (!S.davet) return toast('Davet kodu hazır değil (Tor başlarken oluşur)');
    panel('<h3>Davet QR kodum</h3>' +
      '<div class="qr-kutu buyuk"><canvas id="qr-buyuk"></canvas></div>' +
      '<div class="dikey-satir"><span>Takma ad</span><span class="deger">' + kacis(S.nick) + '</span></div>' +
      '<div class="dikey-satir"><span>Hesap numarası</span><span class="deger">' + kacis(S.hesapNo || S.kullanici) + '</span></div>' +
      '<div class="ipucu">Karşı taraf <b>Kişi ekle → QR okut</b> ile bu kodu tarar; ya da ' +
      '<b>Ayarlar → Davet kodu</b> kutusuna yapıştırır.</div>' +
      '<div class="dugme-satir"><button class="mini" id="p-qr-kapat">Kapat</button>' +
      '<button class="birincil" id="p-kart-paylas">Kartı paylaş</button></div>' +
      '<div class="dugme-satir"><button class="mini" id="p-kart-kaydet">Galeriye kaydet</button>' +
      '<button class="mini" id="p-kod-kopyala">Kodu kopyala</button></div>');
    qrCanvasCiz('qr-buyuk', S.davet, 900);
    $('#p-qr-kapat').addEventListener('click', panelKapat);
    $('#p-kart-paylas').addEventListener('click', kartPaylas);
    $('#p-kart-kaydet').addEventListener('click', kartKaydet);
    $('#p-kod-kopyala').addEventListener('click', function () { kopyala(S.davet); });
  }

  // --- QR okuma (kamera) ---
  /** Kod grup daveti mi? (MHRG1|…) */
  function grupKoduMu(kod) {
    try {
      var s = String(kod).trim().replace(/-/g, '+').replace(/_/g, '/');
      while (s.length % 4) s += '=';
      return atob(s).indexOf('MHRG1|') === 0;
    } catch (e) { return false; }
  }
  function grubaKatilVeAc(kod) {
    cagir('grubaKatil', { a: kod }).then(function (r) {
      if (!r.ok) return toast(r.hata || 'Gruba katılınamadı');
      toast(r.mesaj || 'Katılma isteği gönderildi');
      yukleAna().then(function () { if (r.id) sohbetAc(r.id, ''); });
    });
  }
  var qrBekliyor = false;
  function qrSeritKapat() {
    var s = document.getElementById('qr-serit');
    if (s && s.parentNode) s.parentNode.removeChild(s);
    qrBekliyor = false;
  }
  function qrSeritGoster() {
    if (document.getElementById('qr-serit')) return;
    var s = document.createElement('div');
    s.id = 'qr-serit';
    s.className = 'qr-serit';
    s.innerHTML = '<div class="metin"><b>QR kodu</b> kameraya tut — kart otomatik okunur.</div>' +
      '<button class="mini" id="qr-vazgec">Vazgeç</button>';
    (document.getElementById('kok') || document.body).appendChild(s);
    document.getElementById('qr-vazgec').addEventListener('click', function () {
      cagir('qrDurdur');
      qrSeritKapat();
    });
  }
  function qrOkut() {
    panelKapat();
    cagir('qrBaslat').then(function (r) {
      if (!r.ok) {
        // Kamera izni istenmiş olabilir: "qr-kamera-verildi" olayında yeniden dener.
        qrBekliyor = /izin/i.test(r.hata || '');
        if (!qrBekliyor) toast(r.hata || 'QR okuyucu açılamadı');
        return;
      }
      qrBekliyor = false;
      qrSeritGoster();
    });
  }

  function ekranGoster(ad) {
    ['giris', 'ana', 'sohbet'].forEach(function (e) {
      var d = document.getElementById('ekran-' + e);
      if (d) d.classList.toggle('gizli', e !== ad);
    });
  }

  function panel(html) {
    $('#panel').innerHTML = html;
    $('#katman').classList.remove('gizli');
  }
  function panelKapat() {
    $('#katman').classList.add('gizli');
    $('#panel').innerHTML = '';
    // NSFW uyarısı onaylanmadan kapatıldıysa ekrandan çık
    if (S.nsfwAktif) {
      var a = S.nsfwAktif;
      S.nsfwAktif = null;
      var ek3 = document.getElementById('ekran-sohbet');
      if (ek3) ek3.classList.remove('nsfw-gizli');
      if (a.tur === 'grup') { gorunum = 'dm'; cizRay(); cizYan(); }
      else { ekranGoster('ana'); S.sohbet = null; S.kanal = ''; }
    }
  }
  $('#katman').addEventListener('click', function (ev) {
    if (ev.target.id === 'katman') panelKapat();
  });

  // ------------------------------------------------------------------ giriş
  var girisSekme = 'yeni';
  $$('#giris-sekme button').forEach(function (b) {
    b.addEventListener('click', function () {
      girisSekme = b.getAttribute('data-sekme');
      $$('#giris-sekme button').forEach(function (x) { x.classList.toggle('aktif', x === b); });
      $('#alan-yeni').classList.toggle('gizli', girisSekme !== 'yeni');
      $('#alan-mevcut').classList.toggle('gizli', girisSekme !== 'mevcut');
      $('#giris-hata').classList.add('gizli');
    });
  });
  function girisHata(metin) {
    var e = $('#giris-hata');
    e.textContent = metin;
    e.classList.remove('gizli');
  }

  function anahtarTemizle(k) {
    return String(k || '').toUpperCase().replace(/[^A-Z2-7]/g, '');
  }
  function anahtarBicim(k) {
    var s = anahtarTemizle(k);
    if (s.length !== 50) return 'Hesap anahtarı 50 karakter olmalı (şu an ' + s.length + ').';
    return '';
  }
  function anahtarGosterim(k) {
    var s = anahtarTemizle(k), p = [];
    for (var i = 0; i < s.length; i += 5) p.push(s.slice(i, i + 5));
    return p.join('-');
  }

  $('#btn-kayit').addEventListener('click', function () {
    var n = $('#y-nick').value.trim();
    if (!n) return girisHata('Takma adını yaz.');
    var btn = this;
    btn.disabled = true;
    cagir('kayit', { a: n }).then(function (r) {
      btn.disabled = false;
      if (!r.ok) return girisHata(r.hata || 'Hesap oluşturulamadı');
      S.anahtar = r.anahtar || '';
      S.hesapNo = r.hesapNo || '';
      yeniHesapPaneli(S.anahtar, S.hesapNo, function () { girisSonrasi(r); });
    });
  });

  /** Yeni hesap: anahtar bir kez gösterilir, kaydetmeden devam edilmez. */
  function yeniHesapPaneli(anahtar, hesapNo, devam) {
    var kod = anahtarGosterim(anahtar);
    panel('<h3>Hesabın hazır</h3>' +
      '<div class="ipucu">Bu <b>hesap anahtarın</b>. Sadece bu anahtar bu hesabı açar; ' +
      'başka bir hesabı açamaz. Başka bir cihazda giriş yapmak ya da hesabını kurtarmak için ' +
      'tek yol: bu anahtarı yazmak.<br><br><b>Not al, güvenli bir yere kaydet. ' +
      'Kaybedersen hesabını kimse kurtaramaz.</b></div>' +
      '<label>Hesap numaran (11 hane)</label>' +
      '<div class="kod" id="p-hesapno">' + kacis(hesapNo || '—') + '</div>' +
      '<label>Hesap anahtarın</label>' +
      '<div class="kod" id="p-anahtar">' + kacis(kod) + '</div>' +
      '<div class="dugme-satir"><button class="mini" id="p-kopyala-anahtar">Anahtarı kopyala</button>' +
      '<button class="mini" id="p-kopyala-no">Numarayı kopyala</button></div>' +
      '<div class="dugme-satir"><button class="birincil" id="p-devam">Kaydettim, devam et</button></div>');
    $('#p-kopyala-anahtar').addEventListener('click', function () { kopyala(kod); });
    $('#p-kopyala-no').addEventListener('click', function () { kopyala(hesapNo || ''); });
    $('#p-devam').addEventListener('click', function () { panelKapat(); devam(); });
  }

  $('#btn-giris').addEventListener('click', function () {
    var k = $('#m-anahtar').value.trim();
    var n = $('#m-nick').value.trim();
    var hata = anahtarBicim(k);
    if (hata) return girisHata(hata);
    var btn = this;
    btn.disabled = true;
    cagir('giris', { a: anahtarTemizle(k), b: n }).then(function (r) {
      btn.disabled = false;
      if (!r.ok) return girisHata(r.hata || 'Giriş yapılamadı');
      girisSonrasi(r);
    });
  });

  function girisSonrasi(r) {
    S.kullanici = r.kullanici || '';
    S.nick = r.nick || S.kullanici;
    S.uid = r.uid || '';
    S.hesapNo = r.hesapNo || S.hesapNo || '';
    S.anahtar = r.anahtar || S.anahtar || '';
    ekranGoster('ana');
    yukleAna();
    guncellemeDene();
  }

  var guncZaman = 0;
  function guncellemeDene(sessiz) {
    var simdi = Date.now();
    if (sessiz && simdi - guncZaman < 60000) return;
    guncZaman = simdi;
    cagir('guncellemeKontrol').then(function (r) {
      if (!r) return;
      S.guncelleme = r;
      if (r.ok && r.guncel === false) guncellemeEkrani(r);
      else if (!sessiz && ayarlarAcikMi()) ayarlariCiz();
    }).catch(function () {});
  }
  // 30 dakikada bir sessiz denetim: yeni sürüm çıkınca ekran kendiliğinden kilitlenir
  setInterval(function () {
    if (S.hazir && !document.getElementById('guncelleme-katman')) guncellemeDene(true);
  }, 30 * 60 * 1000);

  // ------------------------------------------------------------------ ana ekran · Fluxer düzeni
  // gorunum: 'dm' (doğrudan mesajlar sütunu) ya da açık sunucu (grup) kimliği
  var gorunum = 'dm';

  function ayarlarAcikMi() {
    var d = document.getElementById('gorunum-ayarlar');
    return !!(d && !d.classList.contains('gizli'));
  }
  function ayarlariAc() {
    document.getElementById('gorunum-ayarlar').classList.remove('gizli');
    ayarlariCiz();
  }
  function ayarlariKapat() {
    document.getElementById('gorunum-ayarlar').classList.add('gizli');
  }

  function grupBul(id) {
    return S.sohbetler.filter(function (x) { return x.id === id && x.tip === 'grup'; })[0] || null;
  }
  function grupUyeSayisi(s) {
    return String((s && s.uyeler) || '').split(',').filter(Boolean).length + 1;
  }

  function yukleAna() {
    return Promise.all([
      cagir('genel'),
      cagir('sohbetler'),
      cagir('kisiler'),
      cagir('istekler')
    ]).then(function (r) {
      var g = r[0] || {};
      S.kullanici = g.kullanici || S.kullanici;
      S.nick = g.nick || S.nick;
      S.uid = g.uid || S.uid;
      S.hesapNo = g.hesapNo || S.hesapNo;
      S.davet = g.davet || '';
      S.boyut = g.boyut || 0;
      S.esler = (g.ag && g.ag.esler) || [];
      S.agPort = (g.ag && g.ag.port) || 47111;
      S.tor = g.tor || {};
      if (g.surum) S.surum = g.surum;
      if (g.video) S.video = { cozunurluk: String(g.video.cozunurluk || '720'), fps: String(g.video.fps || '30') };
      if (typeof g.otoKapat !== 'undefined' && g.otoKapat !== null) S.otoKapat = String(g.otoKapat);
      if (typeof g.arkaPlan !== 'undefined') S.arkaPlan = !!g.arkaPlan;
      if (typeof g.arkaPlanMod !== 'undefined' && g.arkaPlanMod) S.arkaPlanMod = String(g.arkaPlanMod);
      if (typeof g.sonUyanma !== 'undefined') S.sonUyanma = Number(g.sonUyanma) || 0;
      if (typeof g.uyanmaSayisi !== 'undefined') S.uyanmaSayisi = Number(g.uyanmaSayisi) || 0;
      if (typeof g.uyanPlanli !== 'undefined') S.uyanPlanli = !!g.uyanPlanli;
      if (typeof g.pilMuaf !== 'undefined') S.pilMuaf = !!g.pilMuaf;
      if (g.gizlilik) S.gizlilik = g.gizlilik;
      if (typeof g.otoHata !== 'undefined') S.otoHata = String(g.otoHata || '');
      if (typeof g.oto !== 'undefined') S.oto = !!g.oto;
      if (typeof g.otoSakli !== 'undefined') S.otoSakli = !!g.otoSakli;
      if (Array.isArray(g.engelli)) S.engelli = g.engelli;
      if (typeof S.oto === 'undefined') S.oto = true;
      S.tor.adres = (g.tor && g.tor.onion)
        ? (g.tor.onion + ':' + ((g.ag && g.ag.port) || 47111)) : '';
      S.sohbetler = (r[1] && r[1].liste) || [];
      S.kisiler = (r[2] && r[2].liste) || [];
      S.cevrimici = (r[2] && r[2].cevrimici) || {};
      S.istekler = (r[3] && r[3].liste) || [];
      S.hazir = true;
      if (gorunum !== 'dm' && !grupBul(gorunum)) gorunum = 'dm';
      cizUst();
      cizRay();
      cizYan();
      if (ayarlarAcikMi()) ayarlariCiz();
    });
  }

  function cizUst() {
    var av = $('#ben-avatar');
    if (av) {
      av.textContent = bas(S.nick || S.kullanici);
      av.style.background = renk(S.uid);
    }
    $('#ben-ad').textContent = S.nick || S.kullanici || '—';
    var cevrimiciSayi = 0;
    for (var k in S.cevrimici) if (S.cevrimici[k]) cevrimiciSayi++;
    var torDur = (S.tor && S.tor.hazir) ? 'Tor ✓ onion' :
      ((S.tor && S.tor.calisiyor) ? 'Tor başlıyor…' : 'Tor kapalı');
    $('#ben-durum').textContent = torDur +
      (cevrimiciSayi > 0 ? ' · ' + cevrimiciSayi + ' çevrimiçi' : '');
  }

  function sohbetAdi(s) {
    if (s.ad && String(s.ad).trim()) return s.ad;
    var k = S.kisiler.filter(function (x) { return x.uid === s.id; })[0];
    return k ? (k.nick || k.kullanici) : s.id;
  }

  function grupAdi(i) {
    try {
      var v = JSON.parse(i.veri || '{}');
      return v.ad || 'Grup';
    } catch (e) { return 'Grup'; }
  }

  function onizleme(s) {
    if (s.son && String(s.son).trim()) return s.son;
    return 'Henüz mesaj yok';
  }

  // ---------------------------------------------------------------- sunucu rayı (sol şerit)
  function cizRay() {
    var dm = document.getElementById('ray-dm');
    if (dm) dm.classList.toggle('aktif', gorunum === 'dm');
    var rozet = document.getElementById('ray-rozet');
    var okunmadi = 0;
    S.sohbetler.forEach(function (s) {
      if (s.tip === 'birey') okunmadi += Number(s.okunmadi) || 0;
    });
    if (rozet) {
      rozet.textContent = String(okunmadi);
      rozet.classList.toggle('gizli', okunmadi <= 0);
    }
    var kap = document.getElementById('ray-sunucular');
    if (!kap) return;
    var h = '';
    S.sohbetler.forEach(function (s) {
      if (s.tip !== 'grup') return;
      var ad = sohbetAdi(s);
      var n = Number(s.okunmadi) || 0;
      var ic = (s.resim ? '<img class="ray-foto" src="' + kacis(s.resim) + '" alt="">' : kacis(bas(ad)));
      h += '<button class="ray-btn sunucu' + (gorunum === s.id ? ' aktif' : '') + '"' +
        ' data-sunucu="' + kacis(s.id) + '" title="' + kacis(ad) + '"' +
        ' style="background:' + renk(s.id) + ';color:#0B0918">' + ic +
        (n > 0 ? '<span class="ray-rozet kucuk">' + n + '</span>' : '') + '</button>';
    });
    kap.innerHTML = h;
    $$('#ray-sunucular [data-sunucu]').forEach(function (el) {
      el.addEventListener('click', function () {
        gorunum = el.getAttribute('data-sunucu');
        cizRay();
        cizYan();
        // Grup kanallarının okunmamış sayılarını her açılışta tazele
        if (gorunum && gorunum !== 'dm') {
          kanallariYukle(gorunum, function () { if (gorunum !== 'dm') cizYan(); });
          nsfwGrupKontrol(gorunum);
        }
      });
      uzunBas(el, function () { sohbetMenu(el.getAttribute('data-sunucu')); });
    });
  }

  // ---------------------------------------------------------------- yan sütun
  function cizYan() {
    var ust = document.getElementById('fx-yan-ust');
    var ic = document.getElementById('fx-yan-icerik');
    if (!ust || !ic) return;
    if (gorunum === 'dm') {
      yanDM(ust, ic);
      return;
    }
    var s = grupBul(gorunum);
    if (!s) {
      gorunum = 'dm';
      yanDM(ust, ic);
      return;
    }
    yanSunucu(s, ust, ic);
  }

  function yanDM(ust, ic) {
    ust.innerHTML = '<div class="yan-baslik">Mesajlar</div>' +
      '<button class="yan-dgm" id="yan-yeni" title="Yeni sohbet / sunucu">＋</button>';
    var by = document.getElementById('yan-yeni');
    if (by) by.addEventListener('click', yeniSohbetPaneli);

    var h = '';
    if (S.istekler.length) {
      h += '<div class="yan-grup-baslik">İstekler · ' + S.istekler.length + '</div>';
      S.istekler.forEach(function (i) {
        var grup = i.tip === 'grup';
        h += '<div class="yan-istek">' +
          '<div class="yan-istek-ad">' + kacis(i.nick || i.uid) +
          ' <span class="yan-istek-tur">' + (grup ? 'grup daveti' : 'mesaj isteği') +
          (grup ? ' · ' + kacis(grupAdi(i)) : '') + '</span></div>' +
          '<div class="yan-istek-dgm">' +
          '<button class="mini" data-istek-red="' + kacis(i.id) + '">Reddet</button>' +
          '<button class="mini vurgulu" data-istek-kabul="' + kacis(i.id) + '">Kabul</button>' +
          '</div></div>';
      });
    }
    var dmler = S.sohbetler.filter(function (s) { return s.tip === 'birey'; });
    if (dmler.length) h += '<div class="yan-grup-baslik">Doğrudan mesajlar</div>';
    else if (!S.istekler.length) {
      h += '<div class="yan-bos"><b>Henüz sohbet yok</b>' +
        'Birinin davet kodunu yapıştır ya da davet kartındaki QR\'ı okut: ' +
        'mesaj isteği gider, kabul edince yazışırsınız.</div>';
    }
    dmler.forEach(function (s) {
      var ad = sohbetAdi(s);
      var acik = !!S.cevrimici[s.id];
      var n = Number(s.okunmadi) || 0;
      h += '<div class="yan-satir' + (n > 0 ? ' okunmadi' : '') + '" data-dm="' + kacis(s.id) + '">' +
        '<div class="avatar kucuk" style="background:' + renk(s.id) + '">' + kacis(bas(ad)) +
        (acik ? '<span class="yan-nokta"></span>' : '') + '</div>' +
        '<div class="yan-satir-orta"><div class="yan-satir-ad">' + kacis(ad) + '</div>' +
        '<div class="yan-satir-alt">' + kacis(onizleme(s)) + '</div></div>' +
        (n > 0 ? '<span class="rozet kucuk">' + n + '</span>' : '') +
        '</div>';
    });
    h += '<div class="yan-alt">' +
      '<button class="yan-dgm2" id="yan-kisiler">👥 Kişiler (' + S.kisiler.length + ')</button>' +
      '<button class="yan-dgm2" id="yan-davet">📨 Kişi ekle · davet kodu / QR</button>' +
      '<button class="yan-dgm2" id="yan-arama-gecmisi">🕘 Arama geçmişi</button>' +
      '</div>';
    ic.innerHTML = h;

    $$('#fx-yan-icerik [data-istek-kabul]').forEach(function (el) {
      el.addEventListener('click', function () {
        var id = el.getAttribute('data-istek-kabul');
        cagir('istekKabul', { a: id }).then(function (r) {
          if (!r.ok) return toast(r.hata || 'Kabul edilemedi');
          toast(r.mesaj || 'İstek kabul edildi');
          yukleAna().then(function () { if (r.gid) sohbetAc(r.gid, ''); });
        });
      });
    });
    $$('#fx-yan-icerik [data-istek-red]').forEach(function (el) {
      el.addEventListener('click', function () {
        cagir('istekRed', { a: el.getAttribute('data-istek-red') }).then(function (r) {
          toast(r.ok ? 'İstek reddedildi' : (r.hata || 'Reddedilemedi'));
          yukleAna();
        });
      });
    });
    $$('#fx-yan-icerik [data-dm]').forEach(function (el) {
      var id = el.getAttribute('data-dm');
      el.addEventListener('click', function () {
        if (el.__uzunBasildi) { el.__uzunBasildi = false; return; }
        sohbetAc(id, '');
      });
      uzunBas(el, function () { sohbetMenu(id); });
    });
    var kk = document.getElementById('yan-kisiler');
    if (kk) kk.addEventListener('click', kisilerPaneli);
    var kd = document.getElementById('yan-davet');
    if (kd) kd.addEventListener('click', function () { davetEklePaneli(); });
    var kg = document.getElementById('yan-arama-gecmisi');
    if (kg) kg.addEventListener('click', aramaGecmisiPaneli);
  }

  function yanSunucu(s, ust, ic) {
    var id = s.id;
    var ad = sohbetAdi(s);
    ust.innerHTML = '<div class="yan-foto-kutu">' +
      (s.resim ? '<img class="yan-foto" src="' + kacis(s.resim) + '" alt="">' : '') +
      '</div><div class="yan-baslik" title="' + kacis(ad) + '">' + (s.nsfw ? '🔞 ' : '') + kacis(ad) + '</div>' +
      '<button class="yan-dgm" id="yan-sunucu-menu" title="Sunucu menüsü">⋮</button>';
    var sn = document.getElementById('yan-sunucu-menu');
    if (sn) sn.addEventListener('click', function () { sohbetMenu(id); });

    var kanallar = S.kanalOnbellek[id];
    if (!kanallar) {
      kanallariYukle(id, function () { if (gorunum === id) cizYan(); });
      kanallar = [];
    }
    var acikKanal = (S.sohbet === id) ? S.kanal : null;
    var dalEklenir = !(S.kanalYonetici && S.kanalYonetici[id] === false);
    var h = '<div class="yan-grup-baslik">Metin kanalları</div>';
    kanallar.filter(function (k) { return !k.ust; }).forEach(function (k) {
      var kid = (k.ad === 'genel') ? '' : k.id;
      var n = Number(k.okunmamis) || 0;
      h += '<button class="yan-kanal' + (acikKanal === kid ? ' aktif' : '') + '" data-kanal="' +
        kacis(kid) + '"><span class="kanal-isaret">#</span>' + kacis(k.ad) +
        (k.nsfw ? ' <span class="kanal-nsfw" title="NSFW (18+)">🔞</span>' : '') +
        (k.yazabilir === false ? ' <span class="kanal-kilit">🔒</span>' : '') +
        (n > 0 ? '<span class="kanal-sayi" title="okunmamış mesaj">' + n + '</span>' : '') + '</button>';
      // Kanalın dalları (alt başlıklar) — kanalın hemen altında, girintili.
      kanallar.filter(function (d) { return d.ust === k.id; }).forEach(function (d) {
        var dn = Number(d.okunmamis) || 0;
        h += '<button class="yan-kanal yan-dal' + (acikKanal === d.id ? ' aktif' : '') + '" data-kanal="' +
          kacis(d.id) + '" title="' + kacis(k.ad) + ' › ' + kacis(d.ad) +
          '"><span class="kanal-isaret">↳</span>' + kacis(d.ad) +
          (d.nsfw ? ' <span class="kanal-nsfw" title="NSFW (18+)">🔞</span>' : '') +
          (d.yazabilir === false ? ' <span class="kanal-kilit">🔒</span>' : '') +
          (dn > 0 ? '<span class="kanal-sayi" title="okunmamış mesaj">' + dn + '</span>' : '') + '</button>';
      });
      if (dalEklenir) h += '<button class="yan-kanal ekle yan-dal-ekle" data-dal-ekle="' + kacis(kid) +
        '"><span class="kanal-isaret">↳＋</span>dal ekle</button>';
    });
    h += (S.kanalYonetici && S.kanalYonetici[id] === false ? '' :
      '<button class="yan-kanal ekle" id="yan-kanal-ekle"><span class="kanal-isaret">＋</span>kanal ekle</button>');
    h += '<div class="yan-grup-baslik">Sesli</div>';
    h += '<button class="yan-kanal" id="yan-sesli"><span class="kanal-isaret">🔊</span>Sesli oda</button>';
    h += '<div class="yan-grup-baslik">Sunucu</div>';
    h += '<button class="yan-kanal" id="yan-uyeler"><span class="kanal-isaret">👥</span>Üyeler · ' +
      grupUyeSayisi(s) + '</button>';
    h += '<button class="yan-kanal" id="yan-uye-ekle"><span class="kanal-isaret">＋</span>Üye ekle</button>';
    h += (S.kanalYonetici && S.kanalYonetici[id] === false ? '' :
      '<button class="yan-kanal" id="yan-kanal-izinler"><span class="kanal-isaret">🔒</span>Kanal izinleri</button>');
    h += '<button class="yan-kanal" id="yan-katil-istek"><span class="kanal-isaret">🙋</span>Gruba katılmak isteyenler</button>';
    h += '<div class="yan-alt"><button class="yan-dgm2" id="yan-sunucu-davet">🔗 Davet kodum</button>' +
      '<button class="yan-dgm2" id="yan-sunucu-qr">▦ Davet QR\'ım</button></div>';
    ic.innerHTML = h;

    $$('#fx-yan-icerik [data-kanal]').forEach(function (el) {
      el.addEventListener('click', function () {
        sohbetAc(id, el.getAttribute('data-kanal') || '');
      });
    });
    var ke = document.getElementById('yan-kanal-ekle');
    if (ke) ke.addEventListener('click', function () { kanalPaneli(id); });
    $$('#fx-yan-icerik [data-dal-ekle]').forEach(function (el) {
      el.addEventListener('click', function (e) {
        if (e && e.stopPropagation) e.stopPropagation();
        dalPaneli(id, el.getAttribute('data-dal-ekle') || '');
      });
    });
    var sl = document.getElementById('yan-sesli');
    if (sl) sl.addEventListener('click', function () { sesliOdaPaneli(id); });
    var uy = document.getElementById('yan-uyeler');
    if (uy) uy.addEventListener('click', function () { uyePaneli(id); });
    var ue = document.getElementById('yan-uye-ekle');
    if (ue) ue.addEventListener('click', function () { uyePaneli(id); });
    var ki = document.getElementById('yan-kanal-izinler');
    if (ki) ki.addEventListener('click', function () { kanalIzinPaneli(id); });
    var kk = document.getElementById('yan-katil-istek');
    if (kk) kk.addEventListener('click', function () { grupKatilPaneli(id); });
    var sd = document.getElementById('yan-sunucu-davet');
    if (sd) sd.addEventListener('click', function () { grupDavetPaneli(id); });
    var sq = document.getElementById('yan-sunucu-qr');
    if (sq) sq.addEventListener('click', function () { grupDavetPaneli(id); });
  }

  /** Grup davet QR'ı / kodu: okutan kişi DOĞRUDAN gruba katılır. */
  function grupDavetPaneli(gid) {
    cagir('grupDavetKodu', { a: gid }).then(function (r) {
      if (!r.ok || !r.kod) return toast((r && r.hata) || 'Grup kodu alınamadı');
      panel('<h3>Grup davet QR\'ı</h3>' +
        '<div class="dikey-satir"><span>Grup</span><span class="deger">' + kacis(r.ad || '') + '</span></div>' +
        '<div class="qr-kutu buyuk"><canvas id="qr-grup"></canvas></div>' +
        '<div class="ipucu">Karşı taraf <b>Kişi ekle → QR okut</b> ile bu kodu tarar ya da kodu yapıştırır; ' +
        '<b>doğrudan gruba katılır</b>. Kodu yalnız güvendiğin kişilerle paylaş.</div>' +
        '<div class="kod" id="grup-kod-metin">' + kacis(r.kod) + '</div>' +
        '<div class="dugme-satir"><button id="p-iptal">Kapat</button>' +
        '<button class="birincil" id="p-grup-kod-kopyala">Kodu kopyala</button></div>' +
        '<button class="mini vurgulu" id="p-grup-qr-okut" style="width:100%;margin-top:10px">▦ Başka grubun QR\'ını okut (katıl)</button>' +
        '<label style="margin-top:14px">Gruba katılmak için davet kodu</label>' +
        '<textarea class="kod" id="p-grup-kod" placeholder="MHRG1… (grubun davet kodunu yapıştır)"></textarea>' +
        '<button class="mini vurgulu" id="p-grup-katil" style="width:100%">Kodla gruba katıl</button>');
      try { qrCanvasCiz('qr-grup', r.kod, 900); } catch (e) { toast('QR çizilemedi'); }
      $('#p-iptal').addEventListener('click', panelKapat);
      $('#p-grup-kod-kopyala').addEventListener('click', function () { kopyala(r.kod); });
      $('#p-grup-qr-okut').addEventListener('click', qrOkut);
      $('#p-grup-katil').addEventListener('click', function () {
        var kod = ($('#p-grup-kod').value || '').trim();
        if (!kod) return toast('Kod boş');
        panelKapat();
        grubaKatilVeAc(kod);
      });
    });
  }

  /** Yerel önbellekte bir kanal/dalın okunmamış sayısını bir artırır (anında rozet). */
  function kanalSayisiArtir(gid, kanalId) {
    var kl = S.kanalOnbellek && S.kanalOnbellek[gid];
    if (!kl) return;
    for (var i = 0; i < kl.length; i++) {
      var km = (kl[i].ad === 'genel') ? '' : kl[i].id;
      if (km === (kanalId || '') || kl[i].id === kanalId) {
        kl[i].okunmamis = (Number(kl[i].okunmamis) || 0) + 1;
        return;
      }
    }
  }

  // ---------------------------------------------------------------- NSFW (18+) uyarı
  function nsfwOnayli(gid, anahtar) {
    if (S.nsfwOnay && S.nsfwOnay[gid + ':' + anahtar]) return true;
    try { if (localStorage.getItem('nsfwOnay:' + gid + ':' + anahtar) === '1') return true; } catch (e) {}
    return false;
  }

  function nsfwOnayla(gid, anahtar, kalici) {
    if (!S.nsfwOnay) S.nsfwOnay = {};
    S.nsfwOnay[gid + ':' + anahtar] = true;
    if (kalici) {
      try { localStorage.setItem('nsfwOnay:' + gid + ':' + anahtar, '1'); } catch (e) {}
    }
  }

  function nsfwUyariGoster(gid, kanal, tur) {
    var anahtar = (tur === 'grup') ? '*' : (kanal || '');
    S.nsfwAktif = { gid: gid, tur: tur };
    var ek = document.getElementById('ekran-sohbet');
    if (ek) ek.classList.add('nsfw-gizli');
    var ad = (tur === 'grup') ? 'grup' : 'kanal';
    panel('<h3>🔞 NSFW — 18+ içerik</h3>' +
      '<div class="ipucu">Bu ' + ad + ' <b>NSFW (18+ / uygunsuz içerik)</b> olarak işaretlenmiş. ' +
      'Devam etmek için onaylaman gerekiyor.</div>' +
      '<label class="secim"><input type="checkbox" id="p-nsfw-tekrarlama"> Bu ' + ad +
      ' için uyarıyı bir daha gösterme</label>' +
      '<div class="dugme-satir"><button id="p-nsfw-geri">Geri dön</button>' +
      '<button class="birincil" id="p-nsfw-devam">18+ onaylıyorum, devam et</button></div>');
    $('#p-nsfw-geri').addEventListener('click', function () {
      S.nsfwAktif = null;
      var ek2 = document.getElementById('ekran-sohbet');
      if (ek2) ek2.classList.remove('nsfw-gizli');
      panelKapat();
      if (tur === 'grup') { gorunum = 'dm'; cizRay(); cizYan(); }
      else { ekranGoster('ana'); S.sohbet = null; S.kanal = ''; }
    });
    $('#p-nsfw-devam').addEventListener('click', function () {
      var kalici = false;
      try {
        var cb = document.getElementById('p-nsfw-tekrarlama');
        kalici = !!(cb && cb.checked);
      } catch (e) {}
      nsfwOnayla(gid, anahtar, kalici);
      S.nsfwAktif = null;
      var ek2 = document.getElementById('ekran-sohbet');
      if (ek2) ek2.classList.remove('nsfw-gizli');
      panelKapat();
    });
  }

  function nsfwGrupKontrol(gid) {
    var grs = S.sohbetler.filter(function (x) { return x.id === gid; })[0];
    if (grs && grs.nsfw && !nsfwOnayli(gid, '*')) nsfwUyariGoster(gid, '', 'grup');
  }

  function nsfwKontrol(gid, kanal, s) {
    var grs = S.sohbetler.filter(function (x) { return x.id === gid; })[0];
    if (grs && grs.nsfw) {
      if (nsfwOnayli(gid, '*')) return;
      nsfwUyariGoster(gid, '', 'grup');
      return;
    }
    var kl = S.kanallar || S.kanalOnbellek[gid] || [];
    var ak = kl.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === (kanal || ''); })[0];
    if (ak && ak.nsfw && !nsfwOnayli(gid, kanal || '')) {
      nsfwUyariGoster(gid, kanal || '', 'kanal');
    }
  }

  function kanallariYukle(gid, cb) {
    cagir('kanallar', { a: gid }).then(function (r) {
      if (r && r.ok) {
        S.kanalOnbellek[gid] = r.liste || [];
        if (typeof r.kurucu !== 'undefined') {
          if (!S.kanalYonetici) S.kanalYonetici = {};
          S.kanalYonetici[gid] = !!r.kurucu;
        }
      }
      if (cb) cb();
    });
  }

  // ---------------------------------------------------------------- arama geçmişi
  function sureYazi(sn) {
    sn = Number(sn) || 0;
    if (sn < 60) return sn + ' sn';
    return Math.floor(sn / 60) + ' dk ' + (sn % 60) + ' sn';
  }
  function aramaGecmisiPaneli() {
    cagir('aramaGecmisi').then(function (r) {
      var l = (r && r.liste) || [];
      var h = '<h3>🕘 Arama geçmişi</h3>';
      if (!l.length) h += '<div class="ipucu">Henüz arama kaydı yok.</div>';
      var sonGun = '';
      l.forEach(function (a) {
        var gun = tarihEtiketi(a.ts);
        if (gun !== sonGun) {
          h += '<div class="yan-grup-baslik">' + kacis(gun) + '</div>';
          sonGun = gun;
        }
        var sonuc = a.sonuc === 'tamamlandi' ? sureYazi(a.sure)
          : (a.sonuc === 'cevapsiz' ? 'cevapsız' : (a.sonuc === 'reddedildi' ? 'reddedildi' : 'iptal'));
        var ok = a.yon === 'giden' ? '↗' : '↙';
        h += '<div class="satir"><div class="avatar kucuk" style="background:' + renk(a.uid) + '">' +
          kacis(bas(a.nick || a.uid)) + '</div>' +
          '<div class="satir-orta"><div class="satir-ad">' + (a.video ? '📹 ' : '📞 ') +
          kacis(a.nick || a.uid) + '</div>' +
          '<div class="satir-alt">' + ok + ' ' + kacis(sonuc) + ' · ' + saat(a.ts) + '</div></div>' +
          '<button class="mini vurgulu" data-geri-ara="' + kacis(a.uid) + '" data-video="' +
          (a.video ? '1' : '0') + '">' + (a.video ? '📹' : '📞') + '</button></div>';
      });
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button>' +
        '<button class="mini tehlike" id="p-ag-temizle">Geçmişi temizle</button></div>';
      panel(h);
      $$('#panel [data-geri-ara]').forEach(function (el) {
        el.addEventListener('click', function () {
          var uid = el.getAttribute('data-geri-ara');
          var v = el.getAttribute('data-video') === '1';
          panelKapat();
          if (v) aramaYap(true, uid); else aramaYap(false, uid);
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
      document.getElementById('p-ag-temizle').addEventListener('click', function () {
        cagir('aramaGecmisiTemizle').then(function () { panelKapat(); toast('Arama geçmişi temizlendi'); });
      });
    });
  }

  // ---------------------------------------------------------------- kişiler paneli
  function kisilerPaneli() {
    var h = '<h3>Kişiler (' + S.kisiler.length + ')</h3>';
    if (S.kisiler.length) {
      S.kisiler.forEach(function (k) {
        var acik = !!S.cevrimici[k.uid];
        var onay = Number(k.onay);
        var durum = onay === 1 ? (acik ? 'çevrimiçi' : 'çevrimdışı')
          : (k.yon === 'giden' ? 'istek gönderildi · yanıt bekleniyor' : 'istek geldi');
        h += '<div class="satir" data-kisi="' + kacis(k.uid) + '">' +
          '<div class="avatar kucuk" style="background:' + renk(k.uid) + '">' +
          kacis(bas(k.nick || k.kullanici)) + '</div>' +
          '<div class="satir-orta"><div class="satir-ad">' + kacis(k.nick || k.kullanici) +
          (onay === 0 ? ' <span class="etiket">istek</span>' : '') + '</div>' +
          '<div class="satir-alt">' + kacis(durum) + ' · ' + kacis(k.kullanici || k.uid) + '</div></div>' +
          (onay === 1 ? '<button class="mini vurgulu" data-yaz="' + kacis(k.uid) + '">Yaz</button>' : '') +
          '</div>';
      });
    } else {
      h += '<div class="ipucu">Henüz kişi yok. Davet koduyla ekle ya da karşı tarafın QR\'ını okut.</div>';
    }
    h += '<div class="dugme-satir"><button class="mini" id="p-davet-ekle2">📨 Davet kodu / QR</button>' +
      '<button id="p-kapat">Kapat</button></div>';
    panel(h);
    $$('#panel [data-kisi]').forEach(function (el) {
      var uid = el.getAttribute('data-kisi');
      el.addEventListener('click', function () {
        if (el.__uzunBasildi) { el.__uzunBasildi = false; return; }
        sohbetAc(uid, '');
      });
      uzunBas(el, function () { kisiMenu(uid); });
    });
    $$('#panel [data-yaz]').forEach(function (el) {
      el.addEventListener('click', function (ev) {
        ev.stopPropagation();
        sohbetAc(el.getAttribute('data-yaz'), '');
      });
    });
    document.getElementById('p-davet-ekle2').addEventListener('click', function () { davetEklePaneli(); });
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }

  // ---------------------------------------------------------------- sesli oda
  function sesliOdaPaneli(gid) {
    Promise.all([cagir('grupUyeler', { a: gid }), cagir('odaDurum')]).then(function (rr) {
      var r = rr[0] || {};
      var od = (rr[1] && rr[1].oda) || {};
      if (!r.ok) return toast(r.hata || 'Üyeler alınamadı');
      var liste = r.liste || [];
      var h = '<h3>🔊 Sesli oda</h3>';
      if (od.aktif && od.gid === gid) {
        h += '<div class="ipucu">Odadasın — <b>' + kacis(od.ad || 'Grup') + '</b>. ' +
          'Uçtan uca şifreli ses, eşten eşe (arada sunucu yok).</div>';
        (od.uyeler || []).forEach(function (m) {
          h += '<div class="satir"><div class="avatar kucuk" style="background:' + renk(m.uid) + '">' +
            kacis(bas(m.nick || m.uid)) + '</div>' +
            '<div class="satir-orta"><div class="satir-ad">' + kacis(m.nick || m.uid) +
            (m.ben ? ' <span class="etiket">sen</span>' : '') + '</div>' +
            '<div class="satir-alt">' + (m.bagli ? 'ses bağlı' : 'bağlanıyor…') + '</div></div>' +
            (m.bagli ? '<span class="nokta acik"></span>' : '') + '</div>';
        });
        h += '<div class="dugme-satir">' +
          '<button class="mini' + (od.mikrofon ? '' : ' vurgulu') + '" id="p-oda-mik">' +
          (od.mikrofon ? '🎙 Mikrofonu kapat' : '🔇 Mikrofonu aç') + '</button>' +
          '<button class="mini" id="p-oda-hop">🔊 Hoparlör</button></div>' +
          '<div class="dugme-satir"><button class="mini tehlike" id="p-oda-ayril">📵 Odadan ayrıl</button></div>';
      } else if (od.aktif) {
        h += '<div class="ipucu">Başka bir sesli odadasın (' + kacis(od.ad || '') + '). ' +
          'Önce oradan ayrıl.</div>' +
          '<div class="dugme-satir"><button class="mini tehlike" id="p-oda-ayril">📵 Odadan ayrıl</button></div>';
      } else {
        h += '<div class="ipucu">Uçtan uca şifreli ses. <b>Odayı başlat</b>: gruptaki herkes davet edilir, ' +
          'katılanlarla ayrı ayrı (mesh) şifreli ses kanalı kurulur — çok katılımcılı görüşme.</div>';
        if (od.davet) {
          h += '<div class="kutu"><h4>Davet</h4><div class="bilgi">' + kacis(od.davet.nick || '') +
            ' seni <b>' + kacis(od.davet.ad || 'Grup') + '</b> sesli odasına çağırıyor.</div>' +
            '<div class="dugme-satir"><button class="mini" id="p-oda-red">Reddet</button>' +
            '<button class="birincil" id="p-oda-katil">🎙 Katıl</button></div></div>';
        }
        h += '<button class="mini vurgulu" id="p-oda-baslat" style="width:100%;margin-bottom:10px">🎙 Sesli odayı başlat</button>';
        h += '<div class="yan-grup-baslik">Üyeler — birebir aramak için dokun</div>';
        liste.forEach(function (m) {
          if (m.ben) return;
          h += '<div class="satir"><div class="avatar kucuk" style="background:' + renk(m.uid) + '">' +
            kacis(bas(m.nick || m.uid)) + '</div>' +
            '<div class="satir-orta"><div class="satir-ad">' + kacis(m.nick || m.uid) + '</div>' +
            '<div class="satir-alt">' + (m.cevrimici ? 'çevrimiçi' : 'çevrimdışı') + '</div></div>' +
            (m.cevrimici ? '<button class="mini vurgulu" data-ses-ara="' + kacis(m.uid) + '">📞 Ara</button>' : '') +
            '</div>';
        });
      }
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
      panel(h);
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
      var b = document.getElementById('p-oda-baslat');
      if (b) b.addEventListener('click', function () {
        cagir('odaBaslat', { a: gid }).then(function (x) {
          toast(x.ok ? 'Sesli oda başladı — üyeler davet edildi' : (x.hata || 'Oda açılamadı'));
          sesliOdaPaneli(gid);
        });
      });
      var k = document.getElementById('p-oda-katil');
      if (k) k.addEventListener('click', function () {
        cagir('odaKatil').then(function (x) {
          toast(x.ok ? 'Sesli odaya katıldın' : (x.hata || 'Katınamadın'));
          sesliOdaPaneli(gid);
        });
      });
      var rd = document.getElementById('p-oda-red');
      if (rd) rd.addEventListener('click', function () { cagir('odaReddet'); sesliOdaPaneli(gid); });
      var a = document.getElementById('p-oda-ayril');
      if (a) a.addEventListener('click', function () {
        cagir('odaAyril').then(function () { toast('Odadan ayrıldın'); sesliOdaPaneli(gid); });
      });
      var mk = document.getElementById('p-oda-mik');
      if (mk) mk.addEventListener('click', function () {
        cagir('odaMikrofon', { acik: !(od.mikrofon) }).then(function () { sesliOdaPaneli(gid); });
      });
      var hp = document.getElementById('p-oda-hop');
      if (hp) hp.addEventListener('click', function () { cagir('odaHoparlor', { acik: true }); });
      $$('#panel [data-ses-ara]').forEach(function (el) {
        el.addEventListener('click', function () {
          var uid = el.getAttribute('data-ses-ara');
          panelKapat();
          aramaYap(false, uid);
        });
      });
    });
  }

  // ---------------------------------------------------------------- yeni sohbet / sunucu
  function yeniSohbetPaneli() {
    var h = '<h3>Yeni</h3>';
    var kabul = S.kisiler.filter(function (k) { return Number(k.onay) === 1; });
    if (kabul.length) {
      h += '<div class="ipucu">Kişiye dokun: doğrudan mesaj açılır.</div>';
      kabul.forEach(function (k) {
        h += '<div class="satir" data-yeni="' + kacis(k.uid) + '">' +
          '<div class="avatar kucuk" style="background:' + renk(k.uid) + '">' +
          kacis(bas(k.nick || k.kullanici)) + '</div>' +
          '<div class="satir-orta"><div class="satir-ad">' + kacis(k.nick || k.kullanici) + '</div>' +
          '<div class="satir-alt">' + kacis(k.kullanici || k.uid) + '</div></div></div>';
      });
    } else {
      h += '<div class="ipucu">Kabul edilmiş kişi yok. Önce birini davet koduyla ekle.</div>';
    }
    h += '<div class="dugme-satir"><button id="p-grup">＋ Sunucu oluştur</button>' +
      '<button class="birincil" id="p-davet-ekle">📨 Davet kodu ekle</button></div>';
    panel(h);
    $$('#panel [data-yeni]').forEach(function (el) {
      el.addEventListener('click', function () {
        panelKapat();
        sohbetAc(el.getAttribute('data-yeni'), '');
      });
    });
    document.getElementById('p-grup').addEventListener('click', grupPaneli);
    document.getElementById('p-davet-ekle').addEventListener('click', function () { davetEklePaneli(); });
  }

  // ------------------------------------------------------------------ ayarlar
  function ayarlariCiz() {
    var h = '<div class="ayar-ust"><button class="mini" id="btn-ayar-kapat">← Geri</button>' +
      '<span class="ayar-baslik">Ayarlar</span><span style="width:64px"></span></div>';
    h += '<div class="kutu"><h4>Tor · internet üzerinden</h4>' + torOzet() + '</div>';
    h += '<div class="kutu"><h4>Hesabım</h4>' +
      '<div class="dikey-satir"><span>Takma ad</span><span class="deger">' + kacis(S.nick) + '</span></div>' +
      '<div class="dikey-satir"><span>Hesap numarası</span><span class="deger">' + kacis(S.hesapNo || S.kullanici) + '</span></div>' +
      '<div class="dikey-satir"><span>Kimlik</span><span class="deger">' + kacis(S.uid) + '</span></div>' +
      '<div class="dikey-satir"><span>Veri boyutu</span><span class="deger">' + boyutYazi(S.boyut) + '</span></div>' +
      '</div>';

    h += '<div class="kutu"><h4>Hesap anahtarı</h4>' +
      '<div class="bilgi">Hesabını açan tek şey bu 50 karakterlik anahtardır. Başka bir cihazda ' +
      'giriş yapmak ya da cihazını değiştirmek için gerekir. Kimseyle paylaşma; paylaşan hesabını verir.</div>' +
      '<div class="kod" id="anahtar-kutu">•••••-•••••-•••••-•••••-•••••-•••••-•••••-•••••-•••••-•••••</div>' +
      '<div class="dugme-satir"><button class="mini" id="btn-anahtar-goster">Göster</button>' +
      '<button class="mini" id="btn-anahtar-kopyala">Kopyala</button></div></div>';

    h += '<div class="kutu"><h4>Davet kodum</h4>' +
      '<div class="bilgi">Kişinin bu kodu bir kez yapıştırması ya da QR\'ı okutması yeterli; sonra doğrudan yazışabilirsiniz.</div>' +
      '<div class="qr-mini"><canvas id="davet-qr"></canvas></div>' +
      '<div class="dugme-satir"><button class="mini" id="btn-qr-buyut">QR\'ı büyüt</button>' +
      '<button class="mini vurgulu" id="btn-kart-paylas">Kartı paylaş</button></div>' +
      '<div class="dugme-satir"><button class="mini" id="btn-kart-kaydet">Galeriye kaydet</button>' +
      '<button class="mini" id="btn-davet-kopyala">Kodu kopyala</button></div>' +
      '<div class="kod" id="ben-davet" style="margin-top:12px">' + kacis(S.davet || '—') + '</div>' +
      '</div>';

    h += '<div class="kutu"><h4>Görüntülü arama kalitesi</h4>' +
      '<div class="bilgi">Bir sonraki aramada geçerli olur. Bağlantı yavaşsa görüntü kalitesi ' +
      'kendiliğinden düşürülür; kare hızı cihazın desteklediği en yakın değere ayarlanır.</div>' +
      '<div class="dikey-satir"><span>Çözünürlük</span><span class="deger">' +
      kacis(S.video.cozunurluk) + 'p</span></div>' +
      '<div class="dugme-satir" id="video-coz">' +
      ['1080', '720', '480'].map(function (v) {
        return '<button class="mini' + (S.video.cozunurluk === v ? ' vurgulu' : '') +
          '" data-vcoz="' + v + '">' + v + 'p</button>';
      }).join('') + '</div>' +
      '<div class="dikey-satir"><span>Kare hızı</span><span class="deger">' +
      kacis(S.video.fps) + ' fps</span></div>' +
      '<div class="dugme-satir" id="video-fps">' +
      ['60', '30'].map(function (v) {
        return '<button class="mini' + (S.video.fps === v ? ' vurgulu' : '') +
          '" data-vfps="' + v + '">' + v + ' fps</button>';
      }).join('') + '</div></div>';

    var aMod = S.arkaPlanMod || (S.arkaPlan ? 'surekli' : 'kapali');
    h += '<div class="kutu"><h4>Bildirimler · arka planda çalış</h4>' +
      '<div class="bilgi">Sunucu olmadığı için bildirimi taşıyan bir ara birim yok: bildirim ancak bu cihaz ' +
      'kendi Tor gizli servisini dinlerse gelir. Üç kip var:</div>' +
      '<div class="dugme-satir" id="arka-mod-satir">' +
      [['surekli', 'Sürekli (7/24)'], ['saatlik', 'Her saat başı'], ['kapali', 'Kapalı']].map(function (x) {
        return '<button class="mini' + (aMod === x[0] ? ' vurgulu' : '') + '" data-apm="' + x[0] + '">' +
          x[1] + '</button>';
      }).join('') + '</div>' +
      '<div class="bilgi">' +
      (aMod === 'saatlik'
        ? '<b>Her saat başı kısa uyanma:</b> uygulama saatte bir birkaç on saniyeliğine kendini açar, Tor\'a ' +
          'bağlanıp biriken mesajları alır, bildirim olarak iletir ve kapanır. Aradaki sürede Tor çalışmaz ' +
          '(pil dostu). Sınırı: bildirimler saat başına toplu gelir; anlık arama için uygun değildir.' +
          (S.sonUyanma ? '<br>Son uyanma: ' + kacis(tarihSaat(S.sonUyanma)) + ' · toplam ' +
            kacis(S.uyanmaSayisi || 0) + ' tur' : '<br>Henüz bir uyanma olmadı (ilk tur ~1 saat içinde).') +
          (S.uyanPlanli === false ? '<br><span style="color:#FFB3AE">Zamanlayıcı planı görünmüyor — Ayarlar\'ı ' +
            'kapatıp aç (ya da uygulamayı yeniden başlat).</span>' : '')
        : (aMod === 'surekli'
          ? '<b>Sürekli:</b> uygulamadan çıksan da dinleme sürer (üstte kalıcı “Mühür · Çalışıyor” bildirimi ' +
            'kalır), mesaj ve arama her an gelir; <b>otomatik kapanma uygulanmaz</b>. Pil tüketimi biraz artar.'
          : '<b>Kapalı:</b> arka planda kapanma süresi sonunda uygulama kapanır; bildirim/arama gelmez.')) +
      '</div>' +
      '<div class="dikey-satir"><span>Pil optimizasyonu muafiyeti</span>' +
      '<button class="mini' + (S.pilMuaf ? ' vurgulu' : '') + '" id="btn-pilmuaf">' +
      (S.pilMuaf ? 'Muaf' : 'Muaf değil · aç') + '</button></div>' +
      '<div class="bilgi">Doze (ekran uzun süre kapalı) ağı keser; muafiyet verilmezse tor dışarıdan ' +
      'bulunamaz hale gelir ve bildirim gecikir. Bazı üreticiler (Xiaomi/Huawei/Samsung) ayrıca ' +
      '“otomatik başlatma” izni ister — sistem ayarlarından Mühür\'e izin ver.</div></div>';

    h += '<div class="kutu"><h4>Otomatik kapanma</h4>' +
      '<div class="bilgi">Uygulamadan çıkınca (arka planda) bu süre sonunda uygulama kendini kapatır. ' +
      (aMod === 'surekli'
        ? '<b>Şu an uygulanmıyor:</b> “Sürekli (7/24)” seçili (bildirimler gelsin diye). Uygulanmasını istersen yukarıdaki kipi değiştir. '
        : 'Arka planda bir arama sürüyorsa kapanmaz; arama bitince süre yeniden başlar.') +
      '</div>' +
      '<div class="dikey-satir"><span>Süre</span><span class="deger">' +
      (S.otoKapat === '0' || S.otoKapat === 0 ? 'Kapalı' : kacis(S.otoKapat) + ' dakika') + '</span></div>' +
      '<div class="dugme-satir" id="oto-satir">' +
      [['5', '5 dk'], ['15', '15 dk'], ['30', '30 dk'], ['60', '60 dk'], ['0', 'Kapalı']].map(function (x) {
        return '<button class="mini' + (String(S.otoKapat) === x[0] ? ' vurgulu' : '') +
          '" data-oto="' + x[0] + '">' + x[1] + '</button>';
      }).join('') + '</div></div>';

    var gz = S.gizlilik || {};
    h += '<div class="kutu"><h4>Gizlilik</h4>' +
      '<div class="bilgi">Kimin neyi göreceğini sen seç.</div>' +
      '<div class="dikey-satir"><span>Okundu bilgisi gönder</span>' +
      '<button class="mini' + (gz.okundu ? ' vurgulu' : '') + '" id="gz-okundu">' +
      (gz.okundu ? 'Açık' : 'Kapalı') + '</button></div>' +
      '<div class="dikey-satir"><span>Çevrimiçi görün</span>' +
      '<button class="mini' + (gz.cevrimici ? ' vurgulu' : '') + '" id="gz-cevrimici">' +
      (gz.cevrimici ? 'Açık' : 'Kapalı') + '</button></div>' +
      '<div class="dikey-satir"><span>Bildirimde mesaj metnini gizle</span>' +
      '<button class="mini' + (gz.bildirimGizle ? ' vurgulu' : '') + '" id="gz-bildirim">' +
      (gz.bildirimGizle ? 'Açık' : 'Kapalı') + '</button></div>' +
      '<div class="dikey-satir"><span>Ekran görüntüsünü engelle (FLAG_SECURE)</span>' +
      '<button class="mini' + (S.ekranKoruma ? ' vurgulu' : '') + '" id="gz-ekran">' +
      (S.ekranKoruma ? 'Açık' : 'Kapalı') + '</button></div></div>';

    h += '<div class="kutu"><h4>Görünüm</h4>' +
      '<div class="dikey-satir"><span>Tema</span><span class="deger">' + (S.tema === 'acik' ? 'Açık' : 'Koyu') + '</span></div>' +
      '<div class="dugme-satir" id="tema-satir">' +
      [['koyu', 'Koyu'], ['acik', 'Açık']].map(function (t) {
        return '<button class="mini' + (S.tema === t[0] ? ' vurgulu' : '') + '" data-tema="' + t[0] + '">' + t[1] + '</button>';
      }).join('') + '</div>' +
      '<div class="dikey-satir"><span>Yazı boyutu</span><span class="deger">' +
      ({ '85': 'Küçük', '100': 'Normal', '115': 'Büyük' }[String(S.yaziBoyut)] || 'Normal') + '</span></div>' +
      '<div class="dugme-satir" id="yazi-satir">' +
      [['85', 'Küçük'], ['100', 'Normal'], ['115', 'Büyük']].map(function (t) {
        return '<button class="mini' + (String(S.yaziBoyut) === t[0] ? ' vurgulu' : '') + '" data-yazi="' + t[0] + '">' + t[1] + '</button>';
      }).join('') + '</div></div>';

    h += '<div class="kutu"><h4>Yedekleme (.mhrb)</h4>' +
      '<div class="bilgi">Kişiler, gruplar, mesajlar, ayarlar, arama geçmişi ve medya tek dosyada; ' +
      'parolayla şifrelenir (PBKDF2 + AES-256-GCM). Telefon değişince veya uygulama silinince kurtarır.</div>' +
      '<label>Yedek parolası</label><input id="p-yedek-parola" type="password" placeholder="en az 4 karakter">' +
      '<div class="dugme-satir"><button class="mini vurgulu" id="btn-yedek-kaydet">Yedeği kaydet</button>' +
      '<button class="mini" id="btn-yedek-yukle">Yedekten geri yükle</button></div></div>';

    h += '<div class="kutu"><h4>Depolama</h4>' +
      '<div class="dikey-satir"><span>Veritabanı</span><span class="deger">' + boyutYazi(S.boyut) + '</span></div>' +
      '<div class="dugme-satir"><button class="mini tehlike" id="btn-medya-temizle">Medyayı temizle</button></div></div>';

    h += '<div class="kutu"><h4>Yardım &amp; yenilikler</h4>' +
      '<div class="dugme-satir"><button class="mini" id="btn-yenilikler">Yenilikler (2.0)</button>' +
      '<button class="mini" id="btn-yardim">Yardım</button></div></div>';

    h += '<div class="kutu"><h4>Bağlantı</h4>' +
      '<div class="bilgi">Sunucu yok. Her cihaz kendi <b>.onion</b> adresini kendisi barındırır; ' +
      'mesajlar Tor ağı üzerinden eşten eşe, uçtan uca şifreli gider. Arada veriyi saklayan bir sunucu yoktur.</div>' +
      '<div class="dikey-satir"><span>Durum</span><span class="deger">' +
      (S.esler.length ? S.esler.length + ' kişi bağlı' : 'bağlı kişi yok') + '</span></div>' +
      '<div class="dugme-satir"><button class="mini" id="btn-gunluk">Ağ günlüğü</button></div></div>';

    h += '<div class="kutu"><h4>Güncelleme</h4>' +
      '<div class="dikey-satir"><span>Sürüm</span><span class="deger">' +
      kacis(S.surum || '—') + '</span></div>' +
      '<div class="bilgi" id="gunc-durum">' +
      (S.guncelleme ? kacis(guncellemeMetni(S.guncelleme))
        : 'Güncellemeler GitHub Releases sayfasından (Obrix-rgb/muhur) denetlenir.') +
      '</div><div class="dugme-satir">' +
      '<button class="mini" id="btn-gunc-kontrol">Güncellemeyi denetle</button>' +
      (S.guncelleme && S.guncelleme.guncel === false
        ? '<button class="mini vurgulu" id="btn-gunc-kur">Güncelle (tarayıcıdan indir)</button>' : '') +
      '</div></div>';

    var oto = !!S.oto;
    var otoEksik = !!(S.oto && S.otoSakli === false);
    var otoSorun = !!S.otoHata || otoEksik;
    var otoUyari = otoSorun
      ? '<div class="bilgi" style="color:#FFB3AE">Oturum anahtarı cihazın güvenli deposunda saklı değil ' +
        '(geçici keystore hatası olmuş). Bir sonraki açılışta giriş ekranı çıkabilir — aşağıdaki düğmeyle ' +
        'yeniden saklamayı dene.</div>' : '';
    h += '<div class="kutu"><h4>Oturum</h4>' +
      '<div class="bilgi">' + (oto
        ? 'Uygulama kapansa da oturum açık kalır: hesap anahtarın cihazın donanım destekli ' +
          'keystore\'unda şifreli saklanır, her açılışta yeniden yazmak gerekmez.'
        : 'Her açılışta hesap anahtarını yeniden yazman gerekir.') + '</div>' + otoUyari +
      '<div class="dikey-satir"><span>Kapanınca oturumu koru</span>' +
      '<button class="mini" id="btn-oto">' + (oto ? 'Açık · kapat' : 'Kapalı · aç') + '</button></div>' +
      (otoSorun ? '<div class="dugme-satir"><button class="mini vurgulu" id="btn-oto-onar">' +
        'Oturumu yeniden sakla</button></div>' : '') +
      '<div class="dugme-satir"><button class="mini" id="btn-kilitle2">Kilitle</button>' +
      '<button class="mini tehlike" id="btn-cikis">Çıkış yap</button></div></div>';

    h += '<div class="kutu"><h4>Güvenlik</h4><div class="bilgi">' +
      'Hesap anahtarın 240 bitlik rastgele bir tohumdur; özel anahtarın doğrudan ondan türetilir ' +
      '(secp256r1 / ECDH + HKDF + AES-256-GCM) ve cihazda bu tohumla sarılıp saklanır. ' +
      'Hesap numaran açık anahtarından gelir: iki ayrı hesap aynı numarayı alamaz. ' +
      'Her mesaj tek kullanımlık anahtarla (zincir) şifrelenir: geçmiş mesajlar sonradan çözülemez.</div>' +
      '<div class="dugme-satir"><button class="mini tehlike" id="btn-kilitle">Kilitle</button>' +
      '<button class="mini tehlike" id="btn-hesap-sil">Hesabı sil</button></div></div>';

    $('#gorunum-ayarlar').innerHTML = h;

    $('#btn-davet-kopyala').addEventListener('click', function () { kopyala(S.davet); });
    qrCanvasCiz('davet-qr', S.davet, 720);
    var qb = document.getElementById('btn-qr-buyut');
    if (qb) qb.addEventListener('click', qrPaneli);
    var kp = document.getElementById('btn-kart-paylas');
    if (kp) kp.addEventListener('click', kartPaylas);
    var kk = document.getElementById('btn-kart-kaydet');
    if (kk) kk.addEventListener('click', kartKaydet);
    function anahtarGetir() {
      if (S.anahtar) return Promise.resolve({ ok: true, anahtar: S.anahtar });
      return cagir('anahtarGoster');
    }
    var bag = document.getElementById('btn-anahtar-goster');
    if (bag) bag.addEventListener('click', function () {
      anahtarGetir().then(function (r) {
        if (!r || !r.ok) return toast(r && r.hata ? r.hata : 'Anahtar okunamadı');
        S.anahtar = r.anahtar;
        var ku = document.getElementById('anahtar-kutu');
        if (ku) ku.textContent = anahtarGosterim(r.anahtar);
      });
    });
    var bak = document.getElementById('btn-anahtar-kopyala');
    if (bak) bak.addEventListener('click', function () {
      anahtarGetir().then(function (r) {
        if (!r || !r.ok) return toast(r && r.hata ? r.hata : 'Anahtar okunamadı');
        S.anahtar = r.anahtar;
        kopyala(anahtarGosterim(r.anahtar));
      });
    });
    var vc = document.getElementById('video-coz');
    if (vc) vc.addEventListener('click', function (ev) {
      var b = ev.target && ev.target.getAttribute ? ev.target.getAttribute('data-vcoz') : null;
      if (!b) return;
      S.video.cozunurluk = String(b);
      cagir('ayarYaz', { a: 'video_cozunurluk', b: String(b) }).then(function () { ayarlariCiz(); });
    });
    var gzo = document.getElementById('gz-okundu');
    if (gzo) gzo.addEventListener('click', function () {
      var y = !(S.gizlilik && S.gizlilik.okundu);
      cagir('ayarYaz', { a: 'okundu_gonder', b: y ? '1' : '0' }).then(function () {
        S.gizlilik.okundu = y; yukleAna().then(ayarlariCiz);
      });
    });
    var gzc = document.getElementById('gz-cevrimici');
    if (gzc) gzc.addEventListener('click', function () {
      var y = !(S.gizlilik && S.gizlilik.cevrimici);
      cagir('ayarYaz', { a: 'cevrimici_goster', b: y ? '1' : '0' }).then(function () {
        S.gizlilik.cevrimici = y; ayarlariCiz();
      });
    });
    var gzb = document.getElementById('gz-bildirim');
    if (gzb) gzb.addEventListener('click', function () {
      var y = !(S.gizlilik && S.gizlilik.bildirimGizle);
      cagir('ayarYaz', { a: 'bildirim_gizle', b: y ? '1' : '0' }).then(function () {
        S.gizlilik.bildirimGizle = y; ayarlariCiz();
      });
    });
    var gze = document.getElementById('gz-ekran');
    if (gze) gze.addEventListener('click', function () {
      S.ekranKoruma = !S.ekranKoruma;
      cagir('ekranKoruma', { on: !!S.ekranKoruma });
      try { localStorage.setItem('ekranKoruma', S.ekranKoruma ? '1' : '0'); } catch (e) {}
      ayarlariCiz();
    });
    var temaS = document.getElementById('tema-satir');
    if (temaS) temaS.addEventListener('click', function (ev) {
      var b = ev.target && ev.target.getAttribute ? ev.target.getAttribute('data-tema') : null;
      if (!b) return;
      S.tema = b;
      try { localStorage.setItem('tema', b); } catch (e) {}
      temaUygula();
      ayarlariCiz();
    });
    var yaziS = document.getElementById('yazi-satir');
    if (yaziS) yaziS.addEventListener('click', function (ev) {
      var b = ev.target && ev.target.getAttribute ? ev.target.getAttribute('data-yazi') : null;
      if (!b) return;
      S.yaziBoyut = b;
      try { localStorage.setItem('yaziBoyut', b); } catch (e) {}
      cagir('yaziBoyut', { a: Number(b) });
      ayarlariCiz();
    });
    var yk = document.getElementById('btn-yedek-kaydet');
    if (yk) yk.addEventListener('click', function () {
      var p = (document.getElementById('p-yedek-parola').value || '').trim();
      if (p.length < 4) return toast('Yedek parolası en az 4 karakter olmalı');
      cagir('yedekKaydet', { a: p }).then(function (r) {
        if (!r.ok) return toast(r.hata || 'Başlatılamadı');
        toast(r.mesaj || 'Kaydedilecek yeri seç');
      });
    });
    var yy = document.getElementById('btn-yedek-yukle');
    if (yy) yy.addEventListener('click', function () {
      var p = (document.getElementById('p-yedek-parola').value || '').trim();
      if (!p) return toast('Yedek parolasını yaz');
      onayPaneli('Yedekten geri yükle', 'Mevcut veriler yedektekiyle değiştirilecek. Devam edilsin mi?', 'Geri yükle', function () {
        cagir('yedekYukle', { a: p }).then(function (r) {
          if (!r.ok) return toast(r.hata || 'Başlatılamadı');
          toast(r.mesaj || 'Yedek dosyasını seç');
        });
      });
    });
    var mt = document.getElementById('btn-medya-temizle');
    if (mt) mt.addEventListener('click', function () {
      onayPaneli('Medyayı temizle', 'İndirilen/gönderilen tüm fotoğraf, video ve dosyalar silinecek.', 'Temizle', function () {
        cagir('medyaTemizle').then(function (r) { toast(r.mesaj || 'Temizlendi'); yukleAna(); ayarlariCiz(); });
      });
    });
    var ynl = document.getElementById('btn-yenilikler');
    if (ynl) ynl.addEventListener('click', yeniliklerPaneli);
    var yrd = document.getElementById('btn-yardim');
    if (yrd) yrd.addEventListener('click', yardimPaneli);

    var oto = document.getElementById('oto-satir');
    if (oto) oto.addEventListener('click', function (ev) {
      var b = ev.target && ev.target.getAttribute ? ev.target.getAttribute('data-oto') : null;
      if (b === null || b === undefined) return;
      S.otoKapat = String(b);
      cagir('ayarYaz', { a: 'oto_kapat_dk', b: String(b) }).then(function () { ayarlariCiz(); });
    });
    var apm = document.getElementById('arka-mod-satir');
    if (apm) apm.addEventListener('click', function (ev) {
      var hedef = ev && ev.target && ev.target.getAttribute ? ev.target.getAttribute('data-apm') : null;
      if (!hedef) return;
      S.arkaPlanMod = hedef;
      cagir('arkaPlanModAyarla', { a: hedef, b: '' }).then(function (r) {
        toast((r && r.mesaj) || '');
        return yukleAna();
      }).then(function () { ayarlariCiz(); });
    });
    var pmb = document.getElementById('btn-pilmuaf');
    if (pmb) pmb.addEventListener('click', function () {
      cagir('pilMuafIste').then(function () { toast('Pil optimizasyonu ayarları açıldı — Mühür\'ü listeden seç'); });
    });
    var vf = document.getElementById('video-fps');
    if (vf) vf.addEventListener('click', function (ev) {
      var b = ev.target && ev.target.getAttribute ? ev.target.getAttribute('data-vfps') : null;
      if (!b) return;
      S.video.fps = String(b);
      cagir('ayarYaz', { a: 'video_fps', b: String(b) }).then(function () { ayarlariCiz(); });
    });
    var tb = document.getElementById('btn-tor');
    if (tb) tb.addEventListener('click', function () {
      if (S.tor && S.tor.calisiyor) {
        cagir('torDurdur').then(function () { toast('Tor durduruldu'); setTimeout(ayarlariCiz, 600); });
      } else {
        toast('Tor başlatılıyor… (30–60 sn sürebilir)');
        cagir('torBaslat').then(function () { setTimeout(ayarlariCiz, 2500); });
      }
    });
    var tg = document.getElementById('btn-tor-gunluk');
    if (tg) tg.addEventListener('click', function () {
      cagir('torDurum').then(function (r) {
        var satirlar = (r.tor && r.tor.gunluk) || [];
        var s = satirlar.slice(-80).join('\n') || 'kayıt yok';
        panel('<h3>Tor günlüğü</h3><div class="kod" style="max-height:50vh">' + kacis(s) + '</div>' +
          '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
        $('#p-kapat').addEventListener('click', panelKapat);
      });
    });
    var ta = document.getElementById('btn-tor-adres');
    if (ta) ta.addEventListener('click', function () {
      var adres = (S.tor && S.tor.adres) || '';
      if (!adres) return toast('Tor henüz hazır değil');
      kopyala(adres);
    });
    var dp = document.getElementById('btn-davet-paylas');
    if (dp) dp.addEventListener('click', function () {
      var t = document.createElement('textarea');
      t.value = S.davet;
      document.body.appendChild(t);
      t.select();
      try { document.execCommand('copy'); toast('Davet kodu kopyalandı'); } catch (e) { toast('Kopyalanamadı'); }
      document.body.removeChild(t);
    });
    var gk = document.getElementById('btn-gunc-kontrol');
    if (gk) gk.addEventListener('click', function () {
      toast('Güncelleme denetleniyor…');
      cagir('guncellemeKontrol').then(function (r) {
        S.guncelleme = r;
        if (ayarlarAcikMi()) ayarlariCiz();
        if (r && r.ok && r.guncel === false) guncellemeEkrani(r);
        else if (r && r.ok) toast('Güncelsin: ' + (r.mevcut || S.surum || ''));
        else toast(r && r.hata ? ('Denetlenemedi: ' + r.hata) : 'Denetlenemedi');
      });
    });
    var gk2 = document.getElementById('btn-gunc-kur');
    if (gk2) gk2.addEventListener('click', function () {
      if (S.guncelleme) guncellemeEkrani(S.guncelleme);
    });
    $('#btn-gunluk').addEventListener('click', function () {
      cagir('gunluk').then(function (r) {
        var s = (r.satirlar || []).slice(-60).join('\n') || 'kayıt yok';
        panel('<h3>Ağ günlüğü</h3><div class="kod" style="max-height:50vh">' + kacis(s) + '</div>' +
          '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
        $('#p-kapat').addEventListener('click', panelKapat);
      });
    });
    var bo = document.getElementById('btn-oto');
    if (bo) bo.addEventListener('click', function () {
      var yeni = !S.oto;
      cagir('otoGirisAyarla', { acik: yeni }).then(function (r) {
        S.oto = yeni && r.ok;
        toast(r.mesaj || (yeni ? 'Açıldı' : 'Kapatıldı'));
        return yukleAna();
      }).then(ayarlariCiz);
    });
    var boz = document.getElementById('btn-oto-onar');
    if (boz) boz.addEventListener('click', function () {
      cagir('otomatikGirisOnar').then(function (r) {
        toast(r.mesaj || r.hata || 'Tamam');
        return yukleAna();
      }).then(ayarlariCiz);
    });
    var bc = document.getElementById('btn-cikis');
    if (bc) bc.addEventListener('click', function () {
      onayPaneli('Çıkış yap', 'Oturum kapanır; tekrar girmek için hesap anahtarın gerekir. ' +
        'Mesajlar cihazda kalır.', 'Çıkış', function () {
        cagir('cikis').then(function () {
          S.oto = false;
          ekranGoster('giris');
          girisEkrani({ kurulu: true, kullanici: S.kullanici });
        });
      });
    });
    var bk2 = document.getElementById('btn-kilitle2');
    if (bk2) bk2.addEventListener('click', function () {
      cagir('cikis').then(function () {
        S.oto = false;
        ekranGoster('giris');
        girisEkrani({ kurulu: true, kullanici: S.kullanici });
        toast('Kilitlendi — hesap anahtarıyla aç');
      });
    });
    $('#btn-kilitle').addEventListener('click', function () {
      cagir('cikis').then(function () {
        panelKapat();
        S.oto = false;
        ekranGoster('giris');
        girisEkrani({ kurulu: true, kullanici: S.kullanici });
      });
    });
    $('#btn-hesap-sil').addEventListener('click', hesapSilPaneli);
    var ak = document.getElementById('btn-ayar-kapat');
    if (ak) ak.addEventListener('click', ayarlariKapat);
  }

  function torOzet() {
    var t = S.tor || {};
    if (!t.calisiyor) {
      return '<div class="bilgi">Tor kapalı. Uygulama açılınca Tor kendiliğinden başlar: ' +
        'bir <b>.onion</b> adresi açar ve tüm mesajlar internet üzerinden, <b>aradaki hiçbir sunucu olmadan</b> ' +
        'şifreli gider. Wi-Fi şart değil; mobil veri de yeter.</div>' +
        (t.hata ? '<div class="ipucu" style="color:#FFB3AE">' + kacis(t.hata) + '</div>' : '') +
        '<div class="dugme-satir"><button class="birincil" id="btn-tor">Tor\'u başlat</button>' +
        '<button class="mini" id="btn-tor-gunluk">Günlük</button></div>';
    }
    var hazir = !!t.hazir;
    return '<div class="bilgi">' + (hazir
      ? '✓ Tor hazır. Arkadaşların bu <b>.onion</b> adresiyle sana her yerden ulaşır:'
      : '⏳ Tor başlıyor… (devre kurulumu 30–60 sn)') + '</div>' +
      '<div class="kod" id="tor-adres">' + kacis((t.adres || 'henüz yok')) + '</div>' +
      (t.hata ? '<div class="ipucu" style="color:#FFB3AE">' + kacis(t.hata) + '</div>' : '') +
      '<div class="dugme-satir"><button class="mini" id="btn-tor-adres">Adresi kopyala</button>' +
      '<button class="mini" id="btn-tor-gunluk">Günlük</button>' +
      '<button class="mini tehlike" id="btn-tor">Durdur</button></div>';
  }

  function guncellemeMetni(g) {
    if (!g) return '';
    if (g.ok === false) return 'Denetlenemedi: ' + (g.hata || 'bilinmeyen hata');
    if (g.guncel) return 'Güncelsin (' + (g.mevcut || S.surum || '') + ').';
    return 'Yeni sürüm hazır: ' + (g.surum || '?') + ' — güncellenmeden kullanılamaz.';
  }

  var guncKatman = null;

  function guncellemeEkrani(g) {
    S.guncelleme = g;
    var eski = document.getElementById('guncelleme-katman');
    if (eski && eski.parentNode) eski.parentNode.removeChild(eski);
    if (g.guncel !== false) return;
    var k = document.createElement('div');
    k.id = 'guncelleme-katman';
    k.style.cssText = 'position:fixed;inset:0;z-index:999;background:#0D0C15;' +
      'display:flex;flex-direction:column;justify-content:center;padding:26px;gap:14px;' +
      'font-family:-apple-system,Roboto,sans-serif;color:#ECEBF5';
    k.innerHTML =
      '<div style="font-size:13px;letter-spacing:.6px;color:#7C6BF7;font-weight:800">GÜNCELLEME GEREKLİ</div>' +
      '<div style="font-size:26px;font-weight:800;line-height:1.15">Mühür ' +
      kacis(g.surum || '') + '</div>' +
      '<div style="font-size:14px;color:#9694B0">Mevcut sürüm: ' + kacis(g.mevcut || S.surum || '') +
      '<br>Yeni sürüm yüklenmeden uygulama kullanılamaz.</div>' +
      '<div style="background:#1A1929;border:1px solid rgba(255,255,255,.08);border-radius:14px;' +
      'padding:14px;font-size:13.5px;line-height:1.5;max-height:38vh;overflow:auto;white-space:pre-wrap">' +
      kacis(g.notlar || 'Yeni sürüm yayında.') + '</div>' +
      '<div id="gunc-yuzde" style="font-size:13px;color:#9694B0">' +
      (g.boyut ? ('Boyut: ' + boyutYazi(g.boyut)) : '') + '</div>' +
      '<div id="gunc-protect-ipucu" style="background:#1A1929;border:1px solid rgba(242,184,75,.35);' +
      'border-radius:12px;padding:12px;font-size:12.5px;line-height:1.5;color:#D9D7EE">' +
      'Kurulumda Google Play Protect <b>“Zararlı uygulama engellendi”</b> derse: büyük <b>“Anladım”</b> ' +
      'düğmesine <b>değil</b>, altındaki küçük <b>“Yine de yükleyin”</b> yazısına bas. ' +
      'Düğme görünmüyorsa: Play Store → profil → Play Protect → ⚙ → “Uygulama taramasını aç”ı ' +
      'geçici olarak kapat, kur, sonra yeniden aç.</div>' +
      '<div style="font-size:12.5px;color:#9694B0">Güncelleme tarayıcıdan indirilir: aşağıdaki düğmeye bas, ' +
      'APK inince bildirime dokunup kur. Kurduktan sonra uygulama yeni sürümle açılır.</div>' +
      '<button class="birincil" id="gunc-indir">APK\'yı indir (tarayıcı)</button>' +
      '<div class="dugme-satir">' +
      '<button class="mini" id="gunc-tarayici">Sürüm sayfası</button>' +
      '<button class="mini" id="gunc-tekrar">Tekrar dene</button></div>' +
      '<button class="mini" id="gunc-protect" style="width:100%">Play Protect ayarlarını aç</button>';
    document.body.appendChild(k);
    guncKatman = k;
    var indir = document.getElementById('gunc-indir');
    indir.addEventListener('click', function () {
      // viddown yöntemi: tarayıcı açılır, APK'yı tarayıcı indirir, kullanıcı APK'ya dokunup kurar
      cagir('guncellemeIndir', { a: g.url }).then(function (r) {
        document.getElementById('gunc-yuzde').textContent = r.ok
          ? 'Tarayıcı açıldı — APK inince bildirime dokunup kur. Play Protect derse küçük “Yine de yükleyin”e bas.'
          : ('Hata: ' + (r.hata || 'tarayıcı açılamadı'));
      });
    });
    document.getElementById('gunc-tekrar').addEventListener('click', function () {
      cagir('guncellemeKontrol').then(function (r) {
        if (r && r.ok && r.guncel === false) guncellemeEkrani(r);
        else toast('Güncelsin');
      });
    });
    var tar = document.getElementById('gunc-tarayici');
    if (tar) tar.addEventListener('click', function () {
      cagir('guncellemeAc', { a: g.sayfa || g.url || '' });
    });
    var pp = document.getElementById('gunc-protect');
    if (pp) pp.addEventListener('click', function () {
      cagir('playProtectAyarlari').then(function (r) {
        if (!r.ok) toast(r.hata || 'Ayarlar açılamadı');
      });
    });
  }

  function kopyala(metin) {
    var t = document.createElement('textarea');
    t.value = metin || '';
    t.style.position = 'fixed'; t.style.opacity = '0';
    document.body.appendChild(t);
    t.select();
    try { document.execCommand('copy'); toast('Kopyalandı'); } catch (e) { toast('Kopyalanamadı'); }
    document.body.removeChild(t);
  }

  function ipPaneli() {
    panel('<h3>IP ile bağlan</h3>' +
      '<div class="ipucu">Aynı ağda keşif yayını engellenmişse (ör. kurumsal Wi-Fi) ' +
      'karşı tarafın IP adresini elle girin.</div>' +
      '<label>IP adresi</label><input id="p-ip" placeholder="192.168.1.42" inputmode="decimal">' +
      '<label>Port</label><input id="p-port" value="47111" inputmode="numeric">' +
      '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
      '<button class="birincil" id="p-tamam">Bağlan</button></div>');
    $('#p-iptal').addEventListener('click', panelKapat);
    $('#p-tamam').addEventListener('click', function () {
      var ip = $('#p-ip').value.trim(), port = parseInt($('#p-port').value, 10) || 47111;
      if (!ip) return toast('IP gir');
      cagir('ipBaglan', { a: ip, port: port }).then(function (r) {
        panelKapat();
        toast(r.mesaj || r.hata || 'Deneniyor');
        setTimeout(yukleAna, 1800);
      });
    });
  }

  function hesapSilPaneli() {
    panel('<h3>Hesabı sil</h3>' +
      '<div class="ipucu">Bu cihazdaki <b>tüm</b> mesajlar, kişiler, medya ve anahtarlar silinir. ' +
      'Geri alınamaz. Hesabını başka cihazda açmak istersen hesap anahtarın yine çalışır; ' +
      'bu cihazdaki her şey gider.</div>' +
      '<label>Onay: 11 haneli hesap numaranı yaz</label><input id="p-onay" inputmode="numeric" maxlength="14">' +
      '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
      '<button class="birincil" id="p-sil" style="background:#F0524B;color:#fff">Kalıcı sil</button></div>');
    $('#p-iptal').addEventListener('click', panelKapat);
    $('#p-sil').addEventListener('click', function () {
      cagir('hesabiSil', { a: $('#p-onay').value }).then(function (r) {
        if (!r.ok) return toast(r.hata || 'Silinemedi');
        panelKapat();
        S.anahtar = '';
        ekranGoster('giris');
        toast('Hesap ve tüm veriler silindi');
      });
    });
  }

  /** Uzun basma algısı (mobil): 500 ms basılı tutunca tetikler. */
  function uzunBas(el, cb) {
    var zaman = 0;
    el.addEventListener('touchstart', function () {
      zaman = setTimeout(function () {
        el.__uzunBasildi = true;
        if (navigator.vibrate) { try { navigator.vibrate(12); } catch (e) {} }
        cb();
      }, 500);
    }, { passive: true });
    var iptal = function () { clearTimeout(zaman); };
    el.addEventListener('touchend', iptal);
    el.addEventListener('touchmove', iptal);
    el.addEventListener('touchcancel', iptal);
    el.addEventListener('contextmenu', function (ev) { ev.preventDefault(); el.__uzunBasildi = true; cb(); });
    // Uzun basma sistem metin seçimini (kelime seçmeyi) tetiklemesin: seçim başladıysa engelle
    el.addEventListener('selectstart', function (ev) {
      if (ev && ev.preventDefault) ev.preventDefault();
      try {
        var sec = window.getSelection && window.getSelection();
        if (sec && sec.removeAllRanges) sec.removeAllRanges();
      } catch (e) {}
    });
  }

  function onayPaneli(baslik, metin, dugme, cb) {
    panel('<h3>' + kacis(baslik) + '</h3><div class="ipucu">' + kacis(metin) + '</div>' +
      '<div class="dugme-satir"><button id="p-iptal">Vazgeç</button>' +
      '<button class="birincil" id="p-onay" style="background:#F0524B;color:#fff">' +
      kacis(dugme) + '</button></div>');
    document.getElementById('p-iptal').addEventListener('click', panelKapat);
    document.getElementById('p-onay').addEventListener('click', function () {
      panelKapat();
      cb();
    });
  }

  /** Sohbet satırı menüsü: temizle ya da kişiyi/grupu tamamen sil. */
  function sohbetMenu(id) {
    var s = S.sohbetler.filter(function (x) { return x.id === id; })[0] ||
      { id: id, tip: 'birey', ad: '' };
    var grup = s.tip === 'grup';
    var sabit = Number(s.sabit) === 1;
    var arsiv = Number(s.arsiv) === 1;
    var sessiz = false;
    panel('<h3>' + kacis(sohbetAdi(s)) + '</h3>' +
      '<div class="ipucu">' + (grup
        ? 'Grup, kanalları ve tüm mesajları silinir.'
        : 'Kişi ve bu kişiyle olan tüm mesajlar silinir.') + ' Geri alınamaz.</div>' +
      '<div class="satir" id="p-ac"><div class="satir-orta"><div class="satir-ad">Sohbeti aç</div></div></div>' +
      '<div class="satir" id="p-sbk-bul"><div class="satir-orta"><div class="satir-ad">🔍 Sohbette ara</div></div></div>' +
      '<div class="satir" id="p-sbk-sabit"><div class="satir-orta"><div class="satir-ad">' +
      (sabit ? '📌 Sabitlemeyi kaldır' : '📌 Sabitle') + '</div></div></div>' +
      '<div class="satir" id="p-sbk-arsiv"><div class="satir-orta"><div class="satir-ad">' +
      (arsiv ? '📥 Arşivden çıkar' : '📥 Arşivle') + '</div></div></div>' +
      '<div class="satir" id="p-sbk-sessiz"><div class="satir-orta"><div class="satir-ad">' +
      (sessiz ? '🔕 Sessizliği kaldır' : '🔕 Sessize al') + '</div>' +
      '<div class="satir-alt">Bildirim gelmesin</div></div></div>' +
      '<div class="satir" id="p-sbk-kaybolan"><div class="satir-orta"><div class="satir-ad">⏱ Kaybolan mesajlar</div>' +
      '<div class="satir-alt">Belirli süre sonra kendiliğinden silinsin</div></div></div>' +
      (!grup ? '<div class="satir" id="p-sbk-engel"><div class="satir-orta"><div class="satir-ad" ' +
        'style="color:#FFB3AE">🚫 Kişiyi engelle</div><div class="satir-alt">Mesajları ve istekleri yok say</div></div></div>' : '') +
      '<div class="satir" id="p-temizle"><div class="satir-orta"><div class="satir-ad">Mesajları temizle</div>' +
      '<div class="satir-alt">Kişi listede kalır, konuşma silinir</div></div></div>' +
      '<div class="satir" id="p-sil"><div class="satir-orta"><div class="satir-ad" ' +
      'style="color:#FFB3AE">' + (grup ? 'Grubu sil' : 'Kişiyi sil') + '</div>' +
      '<div class="satir-alt">Listeden tamamen kaldır</div></div></div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
    document.getElementById('p-ac').addEventListener('click', function () {
      panelKapat();
      sohbetAc(id, '');
    });
    document.getElementById('p-temizle').addEventListener('click', function () {
      panelKapat();
      onayPaneli('Mesajları temizle', 'Bu sohbetteki tüm mesajlar silinecek.', 'Temizle', function () {
        cagir('sohbetSil', { a: id }).then(function (r) {
          toast(r.ok ? 'Mesajlar temizlendi' : (r.hata || 'Temizlenemedi'));
          if (S.sohbet === id) mesajlariYukle(true);
          yukleAna();
        });
      });
    });
    var sb = document.getElementById('p-sbk-bul');
    if (sb) sb.addEventListener('click', function () {
      panelKapat();
      if (S.sohbet !== id) sohbetAc(id, '');
      sohbetAraPaneli();
    });
    var sbt = document.getElementById('p-sbk-sabit');
    if (sbt) sbt.addEventListener('click', function () {
      cagir('sohbetSabit', { a: id, on: !sabit }).then(function (r) { toast(r.mesaj || ''); yukleAna(); panelKapat(); });
    });
    var sar = document.getElementById('p-sbk-arsiv');
    if (sar) sar.addEventListener('click', function () {
      cagir('sohbetArsiv', { a: id, on: !arsiv }).then(function (r) { toast(r.mesaj || ''); yukleAna(); panelKapat(); });
    });
    var sse = document.getElementById('p-sbk-sessiz');
    if (sse) sse.addEventListener('click', function () {
      cagir('sohbetSessiz', { a: id, on: !sessiz }).then(function (r) { toast(r.mesaj || ''); panelKapat(); });
    });
    var skb = document.getElementById('p-sbk-kaybolan');
    if (skb) skb.addEventListener('click', function () {
      panel('<h3>Kaybolan mesajlar</h3><div class="ipucu">Bu sohbetteki mesajlar seçilen süre sonra ' +
        'kendiliğinden silinir (iki cihazda da). Geri alınamaz.</div>' +
        '<div class="dugme-satir">' + [['0', 'Kapalı'], ['3600', '1 saat'], ['86400', '24 saat'], ['604800', '7 gün']]
          .map(function (x) { return '<button class="mini" data-kayb="' + x[0] + '">' + x[1] + '</button>'; }).join('') +
        '</div><div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
      $$('#panel [data-kayb]').forEach(function (el) {
        el.addEventListener('click', function () {
          cagir('kaybolan', { a: id, saniye: Number(el.getAttribute('data-kayb')) }).then(function (r) {
            toast(r.mesaj || ''); panelKapat();
          });
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
    var seng = document.getElementById('p-sbk-engel');
    if (seng) seng.addEventListener('click', function () {
      cagir('engelle', { a: id, on: true }).then(function (r) {
        toast(r.mesaj || 'Engellendi'); panelKapat(); yukleAna();
      });
    });
    document.getElementById('p-sil').addEventListener('click', function () {
      panelKapat();
      onayPaneli(grup ? 'Grubu sil' : 'Kişiyi sil',
        (grup ? 'Grup' : 'Kişi') + ' ve tüm mesajlar bu cihazdan kalıcı olarak silinecek.',
        'Sil', function () {
          cagir('sohbetTamSil', { a: id }).then(function (r) {
            toast(r.mesaj || r.hata || 'Silindi');
            if (S.sohbet === id) { S.sohbet = null; ekranGoster('ana'); }
            yukleAna();
          });
        });
    });
  }

  /** Kişiler listesindeki satır menüsü. */
  function kisiMenu(uid) {
    var k = S.kisiler.filter(function (x) { return x.uid === uid; })[0] || { uid: uid, nick: uid };
    panel('<h3>' + kacis(k.nick || k.kullanici || uid) + '</h3>' +
      '<div class="dikey-satir"><span>Kimlik</span><span class="deger">' + kacis(uid) + '</span></div>' +
      '<div class="satir" id="p-profil"><div class="satir-orta"><div class="satir-ad">👤 Kullanıcı profili</div>' +
      '<div class="satir-alt">Hesap numarası, ortak gruplar, arama</div></div></div>' +
      '<div class="satir" id="p-ac"><div class="satir-orta"><div class="satir-ad">Sohbeti aç</div></div></div>' +
      '<div class="satir" id="p-k-engel"><div class="satir-orta"><div class="satir-ad">' +
      (S.engelli.indexOf(uid) >= 0 ? '🚫 Engeli kaldır' : '🚫 Engelle') + '</div></div></div>' +
      '<div class="satir" id="p-sil"><div class="satir-orta"><div class="satir-ad" ' +
      'style="color:#FFB3AE">Kişiyi sil</div><div class="satir-alt">Mesajlar da silinir</div></div></div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    var ke = document.getElementById('p-k-engel');
    if (ke) ke.addEventListener('click', function () {
      var engel = S.engelli.indexOf(uid) < 0;
      cagir('engelle', { a: uid, on: engel }).then(function (r) {
        toast(r.mesaj || ''); panelKapat(); yukleAna();
      });
    });
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
    document.getElementById('p-profil').addEventListener('click', function () {
      profilPaneli(uid);
    });
    document.getElementById('p-ac').addEventListener('click', function () {
      panelKapat();
      sohbetAc(uid, '');
    });
    document.getElementById('p-sil').addEventListener('click', function () {
      panelKapat();
      onayPaneli('Kişiyi sil', 'Kişi ve tüm mesajları bu cihazdan silinecek.', 'Sil', function () {
        cagir('kisiSil', { a: uid }).then(function (r) {
          toast(r.mesaj || r.hata || 'Silindi');
          yukleAna();
        });
      });
    });
  }

  // ------------------------------------------------------------------ davet / grup
  function davetEklePaneli(onDolgu) {
    panel('<h3>Davet koduyla kişi ekle</h3>' +
      '<div class="ipucu">Karşı tarafın <b>Ayarlar → Davet kodum</b> ekranındaki kodu yapıştır ya da ' +
      'karşı tarafın <b>davet kartındaki QR\'ı</b> okut. Eklediğinde ona bir <b>mesaj isteği</b> gider; ' +
      'kabul edince yazışabilirsiniz.<br><b>Grup QR\'ı</b> okutursan (MHRG1…) doğrudan gruba katılırsın.</div>' +
      '<button class="mini vurgulu" id="p-qr-okut" style="width:100%;margin-bottom:12px">QR okut (kamera)</button>' +
      '<label>Davet kodu</label>' +
      '<textarea class="kod" id="p-kod" placeholder="MHR2… (kodu yapıştır)"></textarea>' +
      '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
      '<button class="birincil" id="p-ekle">İstek gönder</button></div>');
    var alan = $('#p-kod');
    if (onDolgu && typeof onDolgu === 'string') alan.value = onDolgu;
    function gonder() {
      var kod = ($('#p-kod').value || '').trim();
      if (!kod) return toast('Kod boş');
      if (grupKoduMu(kod)) { panelKapat(); return grubaKatilVeAc(kod); }
      cagir('davetCoz', { a: kod }).then(function (r) {
        if (!r.ok) return toast(r.hata || 'Eklenemedi');
        panelKapat();
        toast(r.mesaj || 'Mesaj isteği gönderildi');
        yukleAna().then(function () { if (r.id) sohbetAc(r.id, ''); });
      });
    }
    $('#p-qr-okut').addEventListener('click', qrOkut);
    $('#p-iptal').addEventListener('click', function () { cagir('qrDurdur'); qrSeritKapat(); panelKapat(); });
    $('#p-ekle').addEventListener('click', gonder);
  }

  function grupPaneli() {
    var h = '<h3>Yeni grup</h3><label>Grup adı</label>' +
      '<input id="p-grupad" placeholder="ör. Aile, Proje Ekibi">' +
      '<label>Üyeler (davet gönderilir)</label>';
    var kabul = S.kisiler.filter(function (k) { return Number(k.onay) === 1; });
    if (!kabul.length) h += '<div class="ipucu">Henüz kabul edilmiş kişi yok. Önce davet koduyla kişi ekle.</div>';
    kabul.forEach(function (k) {
      h += '<div class="secim" data-uid="' + kacis(k.uid) + '">' +
        '<input type="checkbox" value="' + kacis(k.uid) + '">' +
        '<div class="avatar kucuk" style="background:' + renk(k.uid) + '">' +
        kacis(bas(k.nick || k.kullanici)) + '</div>' +
        '<div style="flex:1">' + kacis(k.nick || k.kullanici) + '</div></div>';
    });
    h += '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
      '<button class="birincil" id="p-olustur">Oluştur</button></div>' +
      '<button class="mini vurgulu" id="p-grup-katil-qr" style="width:100%;margin-top:10px">▦ QR okut → gruba katıl</button>' +
      '<label style="margin-top:12px">Gruba katıl (davet kodu)</label>' +
      '<textarea class="kod" id="p-grup-kod2" placeholder="MHRG1…"></textarea>' +
      '<button class="mini vurgulu" id="p-grup-katil2" style="width:100%">Kodla katıl</button>';
    panel(h);
    $$('#panel .secim').forEach(function (el) {
      el.addEventListener('click', function (ev) {
        var k = el.querySelector('input');
        if (ev.target !== k) k.checked = !k.checked;
        el.classList.toggle('secilmis', k.checked);
      });
    });
    $('#p-iptal').addEventListener('click', panelKapat);
    $('#p-grup-katil-qr').addEventListener('click', qrOkut);
    $('#p-grup-katil2').addEventListener('click', function () {
      var kod = ($('#p-grup-kod2').value || '').trim();
      if (!kod) return toast('Kod boş');
      panelKapat();
      grubaKatilVeAc(kod);
    });
    $('#p-olustur').addEventListener('click', function () {
      var ad = $('#p-grupad').value.trim();
      if (!ad) return toast('Grup adı gir');
      var uyeler = $$('#panel input[type=checkbox]').filter(function (c) { return c.checked; })
        .map(function (c) { return c.value; });
      cagir('grupOlustur', { a: ad, uyeler: uyeler }).then(function (r) {
        if (!r.ok) return toast(r.hata || 'Oluşturulamadı');
        panelKapat();
        toast('Grup oluşturuldu; davetler gönderildi');
        yukleAna().then(function () { if (r.id) sohbetAc(r.id, ''); });
      });
    });
  }

  // ------------------------------------------------------------------ sohbet
  var kaydirmaKilidi = false;

  function kanalAdiBul(gid, kid) {
    if (!kid) return 'genel';
    var l = S.kanalOnbellek[gid] || S.kanallar || [];
    for (var i = 0; i < l.length; i++) if (l[i].id === kid) return l[i].ad;
    var p = String(kid).split('_');
    return p[p.length - 1] || 'kanal';
  }

  function sohbetUstCiz(s) {
    var grup = s.tip === 'grup' || String(s.id).substring(0, 2) === 'g_';
    if (grup) {
      var kl0 = S.kanallar || S.kanalOnbellek[s.id] || [];
      var ak0 = kl0.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === (S.kanal || ''); })[0];
      var baslik = kanalAdiBul(s.id, S.kanal);
      if (ak0 && ak0.ust) {
        var ust0 = kl0.filter(function (x) { return x.id === ak0.ust; })[0];
        baslik = (ust0 ? ust0.ad + ' › ' : '') + ak0.ad;
      }
      var grsN2 = S.sohbetler.filter(function (x) { return x.id === s.id; })[0];
      var nsfwBaslik = (grsN2 && grsN2.nsfw) || (ak0 && ak0.nsfw);
      $('#sohbet-ad').textContent = (nsfwBaslik ? '🔞 ' : '') + '# ' + baslik;
      var grs = S.sohbetler.filter(function (x) { return x.id === s.id; })[0];
      var gresim = grs && grs.resim;
      if (gresim) {
        $('#sohbet-avatar').innerHTML = '<img class="avatar-foto" src="' + kacis(gresim) + '" alt="">';
        $('#sohbet-avatar').style.background = 'transparent';
      } else {
        $('#sohbet-avatar').innerHTML = '#';
        $('#sohbet-avatar').style.background = 'linear-gradient(135deg,#3A3557,#262238)';
      }
    } else {
      $('#sohbet-ad').textContent = sohbetAdi(s);
      $('#sohbet-avatar').innerHTML = kacis(bas(sohbetAdi(s)));
      $('#sohbet-avatar').style.background = renk(s.id);
    }
    $('#btn-arama').classList.toggle('gizli', grup);
    $('#btn-video').classList.toggle('gizli', grup);
    // kanal yazma kilidi: yazma izni yoksa giriş kutusu kapanır
    var mk = document.getElementById('metin');
    if (mk) {
      var kilitli = false;
      if (grup) {
        var kl = S.kanallar || S.kanalOnbellek[s.id] || [];
        var ak = kl.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === (S.kanal || ''); })[0];
        kilitli = !!(ak && ak.yazabilir === false);
      }
      mk.placeholder = kilitli ? 'Bu kanalda yazma iznin yok' : 'Mesaj yaz…';
      try { mk.disabled = kilitli; } catch (e) {}
    }
    guvenlikSeritCiz();
    guncelleSohbetDurum();
  }

  // Birebir sohbette güvenlik numarası durumu: doğrulanmadıysa / anahtar değiştiyse şerit göster
  function guvenlikSeritCiz() {
    var el = document.getElementById('guvenlik-serit');
    if (!el) return;
    var s = S.sohbet;
    var birey = !!(s && String(s).substring(0, 2) !== 'g_');
    var gizle = true;
    el.innerHTML = '';
    if (birey) {
      if (S.anahtarUyari && S.anahtarUyari[s]) {
        el.className = 'guvenlik-serit tehlike';
        el.innerHTML = '⚠️ <b>Güvenlik anahtarı değişti.</b> Bu kişinin anahtarı değişti — doğrulanana kadar güvenme. ' +
          '<button class="mini" id="gv-serit-ac">İncele</button>';
        gizle = false;
      } else if (S.dogrulanan && S.dogrulanan[s] === false) {
        el.className = 'guvenlik-serit';
        el.innerHTML = '🔓 Güvenlik numarası doğrulanmadı. ' +
          '<button class="mini" id="gv-serit-ac">Doğrula</button>';
        gizle = false;
      }
    }
    el.classList.toggle('gizli', gizle);
    var b = document.getElementById('gv-serit-ac');
    if (b) b.addEventListener('click', function () { guvenlikPaneli(s); });
  }

  function taslakYaz(sohbet, kanal, metin) {
    try {
      if (!sohbet) return;
      var k = 'taslak_' + sohbet + '|' + (kanal || '');
      if (metin) localStorage.setItem(k, metin); else localStorage.removeItem(k);
    } catch (e) {}
  }
  function taslakOku(sohbet, kanal) {
    try { return localStorage.getItem('taslak_' + sohbet + '|' + (kanal || '')) || ''; } catch (e) { return ''; }
  }
  function sohbetAc(id, kanal) {
    var hedefKanal = kanal || '';
    if (S.sohbet) taslakYaz(S.sohbet, S.kanal, metinKutu.value.trim());
    if ((S.bekleyenDosya && (S.sohbet !== id || S.kanal !== hedefKanal)) || S.duzenleId) {
      if (S.bekleyenDosya) cagir('dosyaBekleyenIptal');
      S.bekleyenDosya = null;
      bekleyenDosyaCiz();
      duzenlemeBitir();
    }
    S.sohbet = id;
    S.kanal = hedefKanal;
    S.mesajlar = [];
    var s = S.sohbetler.filter(function (x) { return x.id === id; })[0];
    if (!s) s = { id: id, tip: (String(id).substring(0, 2) === 'g_') ? 'grup' : 'birey', ad: '' };
    if (s.tip === 'grup') gorunum = id;
    ekranGoster('sohbet');
    metinKutu.value = taslakOku(id, S.kanal);
    metinBoyutla();
    sohbetUstCiz(s);
    if (s.tip === 'grup') nsfwKontrol(id, S.kanal, s);
    if (s.tip === 'grup') kanallariYukle(id, function () {
      if (S.sohbet === id) { sohbetUstCiz(s); nsfwKontrol(id, S.kanal, s); }
    });
    mesajlariYukle(true).then(function () {
      kanallariCiz(s);
      if (s.tip === 'grup') nsfwKontrol(id, S.kanal, s);
    });
    cagir('okundu', { a: id, b: S.kanal });
  }

  function guncelleSohbetDurum() {
    if (!S.sohbet) return;
    var cev = S.cevrimici[S.sohbet];
    var d = $('#sohbet-durum');
    if (S.sohbet.substring(0, 2) === 'g_') {
      var gs = grupBul(S.sohbet);
      d.textContent = (gs ? sohbetAdi(gs) + ' · ' : '') + 'uçtan uca şifreli';
      d.className = 'durum';
    } else {
      d.textContent = cev ? 'çevrimiçi' : 'çevrimdışı · ağda bekleniyor';
      d.className = 'durum' + (cev ? ' cevrimici' : '');
    }
  }

  function kanallariCiz(s) {
    var serit = document.getElementById('kanal-seridi');
    if (serit) serit.classList.add('gizli');
    if (s && s.tip === 'grup' && S.kanallar && S.kanallar.length) {
      S.kanalOnbellek[s.id] = S.kanallar.slice();
    }
  }

  function kanalPaneli(grupId) {
    var gid = grupId || S.sohbet;
    panel('<h3>Yeni kanal</h3>' +
      '<div class="ipucu">Gruplar konu başlıklarına ayrılır (ör. genel, duyurular, proje-x). ' +
      'Her kanalın mesajları ayrı akar; tüm üyeler görür.</div>' +
      '<label>Kanal adı</label><input id="p-kanalad" placeholder="ör. duyurular">' +
      '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
      '<button class="birincil" id="p-ekle">Oluştur</button></div>');
    $('#p-iptal').addEventListener('click', panelKapat);
    $('#p-ekle').addEventListener('click', function () {
      var ad = $('#p-kanalad').value.trim();
      if (!ad) return toast('Ad gir');
      cagir('kanalEkle', { a: gid, b: ad }).then(function (r) {
        if (!r.ok) return toast(r.hata || 'Eklenemedi');
        panelKapat();
        toast(r.mesaj || 'Kanal oluşturuldu');
        delete S.kanalOnbellek[gid];
        kanallariYukle(gid, function () {
          if (S.sohbet === gid && S.kanal === '') sohbetAc(gid, '');
          cizYan();
        });
      });
    });
  }

  function dalPaneli(gid, kid) {
    panel('<h3>Dal ekle · #' + kacis(kanalAdiBul(gid, kid)) + '</h3>' +
      '<div class="ipucu">Dal, kanalın içinde ayrı bir alt başlıktır (ör. “duyuru-taslagi”). ' +
      'Yalnız grup yöneticisi dal açabilir; dalın izinleri üst kanaldan gelir.</div>' +
      '<label>Dal adı</label><input id="p-dalad" placeholder="ör. duyuru-taslagi">' +
      '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
      '<button class="birincil" id="p-dal-ekle">Oluştur</button></div>');
    $('#p-iptal').addEventListener('click', panelKapat);
    $('#p-dal-ekle').addEventListener('click', function () {
      var d = $('#p-dalad').value.trim();
      if (!d) return toast('Ad gir');
      cagir('dalEkle', { a: gid, b: kid, c: d }).then(function (r) {
        if (!r.ok) return toast(r.hata || 'Eklenemedi');
        panelKapat();
        toast(r.mesaj || 'Dal oluşturuldu');
        delete S.kanalOnbellek[gid];
        kanallariYukle(gid, function () { cizYan(); });
      });
    });
  }

  /** Kanal / dal silme onayı: içerik herkesin cihazından silinir (yalnız yönetici). */
  function kanalSilOnay(gid, kid, ad, dal) {
    panelKapat();
    onayPaneli(dal ? 'Dalı sil' : 'Kanalı sil',
      '#' + (ad || '') + ' ve içindeki tüm mesajlar/medyalar herkesin cihazından silinecek. Geri alınamaz.',
      'Sil', function () {
        cagir('kanalSil', { a: kid }).then(function (r) {
          toast(r.ok ? (r.mesaj || 'Silindi') : (r.hata || 'Silinemedi'));
          delete S.kanalOnbellek[gid];
          kanallariYukle(gid, function () {
            if (S.sohbet === gid && (S.kanal || '') === kid) sohbetAc(gid, '');
            if (gorunum === gid) cizYan();
          });
        });
      });
  }

  /** Uzaktan silinen sohbet ekranda açıksa kapat. */
  function sohbetYoksaKapat() {
    if (!S.sohbet) return;
    var varMi = S.sohbetler.some(function (x) { return x.id === S.sohbet; });
    if (varMi) return;
    S.sohbet = null; S.kanal = '';
    if (!$('#ekran-sohbet').classList.contains('gizli')) ekranGoster('ana');
  }

  function mesajlariYukle(alta) {
    if (!S.sohbet) return Promise.resolve();
    return cagir('mesajlar', { a: S.sohbet, b: S.kanal, limit: 120 }).then(function (r) {
      S.mesajlar = (r && r.liste) || [];
      S.ilkOkunmamis = null;
      for (var ui = 0; ui < S.mesajlar.length; ui++) {
        if (S.mesajlar[ui].yon === 'gelen' && S.mesajlar[ui].durum !== 'okundu') {
          S.ilkOkunmamis = S.mesajlar[ui].id;
          break;
        }
      }
      S.kanallar = (r && r.kanallar) || [];
      if (r && typeof r.dogrulandi !== 'undefined') {
        S.dogrulanan[S.sohbet] = !!r.dogrulandi;
        S.anahtarUyari[S.sohbet] = !!r.anahtarUyari;
        guvenlikSeritCiz();
      }
      if (r && typeof r.kurucu !== 'undefined') {
        if (!S.kanalYonetici) S.kanalYonetici = {};
        S.kanalYonetici[S.sohbet] = !!r.kurucu;
      }
      cizMesajlar();
      kanallariCiz(S.sohbetler.filter(function (x) { return x.id === S.sohbet; })[0] ||
        { id: S.sohbet, tip: (S.sohbet && S.sohbet.substring(0, 2) === 'g_') ? 'grup' : 'birey' });
      if (alta) altaKaydir(true);
    });
  }

  function cizMesajlar() {
    var kap = $('#mesaj-alani');
    if (!S.mesajlar.length) {
      kap.innerHTML = '<div class="bos"><b>Mesaj yok</b>İlk mesajı sen yaz. ' +
        'Sohbet metinleri cihazda şifreli saklanır.</div>';
      return;
    }
    var h = '';
    var gun = '';
    var grupMu = S.sohbet && S.sohbet.substring(0, 2) === 'g_';
    S.mesajlar.forEach(function (m) {
      if (S.ilkOkunmamis && m.id === S.ilkOkunmamis) {
        h += '<div class="yeni-ayirici" id="yeni-ayirici">Yeni mesajlar</div>';
      }
      var g = tarihEtiketi(m.ts);
      if (g !== gun) {
        gun = g;
        h += '<div class="gun">' + kacis(g) + '</div>';
      }
      h += balon(m, grupMu);
    });
    kap.innerHTML = h;
    $$('#mesaj-alani [data-tepki]').forEach(function (el) {
      el.addEventListener('click', function (ev) {
        ev.stopPropagation();
        var p = String(el.getAttribute('data-tepki') || '').split(':');
        cagir('tepki', { a: S.sohbet, b: p[0], c: p[1] });
      });
    });
    $$('#mesaj-alani [data-gonderen]').forEach(function (el) {
      el.addEventListener('click', function () {
        var gid = (S.sohbet && String(S.sohbet).substring(0, 2) === 'g_') ? S.sohbet : null;
        profilPaneli(el.getAttribute('data-gonderen'), gid);
      });
    });
    $$('#mesaj-alani [data-gecmis]').forEach(function (el) {
      el.addEventListener('click', function (ev) {
        ev.stopPropagation();
        mesajGecmisiPaneli(el.getAttribute('data-gecmis'));
      });
    });
    $$('#mesaj-alani [data-mesaj]').forEach(function (el) {
      var mid = el.getAttribute('data-mesaj');
      uzunBas(el, function () { mesajMenu(mid); });
    });
    // ---- sağa kaydır → yanıtla (WhatsApp usulü; gelen mesajlar, DM + grup) ----
    $$('#mesaj-alani .balon.gelen').forEach(function (el) {
      var x0 = 0, y0 = 0, kaydir = 0, aktif = false, yatay = false;
      el.addEventListener('touchstart', function (ev) {
        if (!ev.touches || !ev.touches.length) return;
        x0 = ev.touches[0].clientX; y0 = ev.touches[0].clientY;
        kaydir = 0; aktif = true; yatay = false;
        el.style.transition = 'none';
      }, { passive: true });
      el.addEventListener('touchmove', function (ev) {
        if (!aktif || !ev.touches || !ev.touches.length) return;
        var dx = ev.touches[0].clientX - x0;
        var dy = ev.touches[0].clientY - y0;
        if (!yatay) {
          if (Math.abs(dy) > 14 && Math.abs(dy) > Math.abs(dx)) { aktif = false; el.style.transform = ''; return; }
          if (Math.abs(dx) < 10) return;
          yatay = true;
        }
        if (dx > 0) {
          kaydir = Math.min(76, dx);
        } else {
          kaydir = Math.max(-76, dx);
        }
        el.style.transform = 'translateX(' + kaydir + 'px)';
      }, { passive: true });
      var bitir = function (ev) {
        if (!aktif) { el.style.transform = ''; return; }
        aktif = false;
        el.style.transition = 'transform .16s ease';
        el.style.transform = '';
        if (Math.abs(kaydir) >= 54) {
          var mm = mesajBul(el.getAttribute('data-mesaj'));
          if (mm) { yanitBaslat(mm); }
        }
        kaydir = 0; yatay = false;
      };
      el.addEventListener('touchend', bitir);
      el.addEventListener('touchcancel', bitir);
    });
    $$('#mesaj-alani img[data-buyuk]').forEach(function (i) {
      i.addEventListener('click', function () {
        panel('<div style="text-align:center"><img src="' + i.getAttribute('src') +
          '" style="max-width:100%;border-radius:12px"></div>' +
          '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
        $('#p-kapat').addEventListener('click', panelKapat);
      });
    });
    // video küçük kutusuna dokununca tam boy oynatıcı
    $$('#mesaj-alani [data-video-src]').forEach(function (v) {
      v.addEventListener('click', function () {
        panel('<div style="text-align:center"><video controls autoplay playsinline src="' +
          v.getAttribute('data-video-src') +
          '" style="max-width:100%;max-height:68vh;border-radius:12px;background:#000"></video></div>' +
          '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
        $('#p-kapat').addEventListener('click', panelKapat);
      });
    });
    // mesajdaki bağlantı: tarayıcıda aç (köprü doğrular)
    $$('#mesaj-alani [data-url]').forEach(function (a) {
      a.addEventListener('click', function (ev) {
        if (ev && ev.stopPropagation) ev.stopPropagation();
        if (ev && ev.preventDefault) ev.preventDefault();
        var u = a.getAttribute('data-url');
        if (!u) return;
        cagir('baglantiAc', { a: u }).then(function (r) {
          if (r && !r.ok) toast((r && r.hata) || 'Bağlantı açılamadı');
        });
      });
    });
  }

  /** Uzun basınca sistem metin seçimi (kelime seçme) olmasın — menüyü biz açarız. */
  function secimKilitle() {
    try {
      document.addEventListener('contextmenu', function (e) { if (e && e.preventDefault) e.preventDefault(); });
      document.addEventListener('selectstart', function (e) {
        var t = e && e.target;
        if (!t || !t.closest) return;
        if (t.closest('#mesaj-alani')) { e.preventDefault(); }
      });
      document.addEventListener('selectionchange', function () {
        try {
          var s = window.getSelection ? window.getSelection() : null;
          if (!s || !s.rangeCount || s.isCollapsed) return;
          var a = s.anchorNode;
          var e = a && a.nodeType === 1 ? a : (a && a.parentNode ? a.parentNode : a);
          var icinde = !!(e && e.closest && e.closest('#mesaj-alani'));
          if (icinde) s.removeAllRanges();
        } catch (e2) {}
      });
    } catch (e) {}
  }

  /** Metindeki http(s)/www bağlantılarını tıklanabilir bağlantıya çevirir (tıklayınca köprü). */
  function baglantiCevir(metin) {
    if (!metin) return '';
    var re = /((?:https?:\/\/|www\.)[^\s<>"'`]+)/gi;
    var out = '', son = 0, m;
    while ((m = re.exec(metin))) {
      out += kacis(metin.slice(son, m.index));
      var ham = m[1];
      var url = ham.replace(/[.,;:!?)\]]+$/, '');
      var artan = ham.slice(url.length);
      var tam = /^www\./i.test(url) ? ('http://' + url) : url;
      out += '<a class="baglanti" data-url="' + kacis(tam) + '">' + kacis(url) + '</a>' + kacis(artan);
      son = m.index + ham.length;
    }
    out += kacis(metin.slice(son));
    return out;
  }

  function balon(m, grupMu) {
    var giden = m.yon === 'giden';
    var ic = '';
    if (grupMu && !giden && m.gonderen) {
      var k = S.kisiler.filter(function (x) { return x.uid === m.gonderen; })[0];
      ic += '<div class="gonderen" data-gonderen="' + kacis(m.gonderen) + '">' +
        kacis(k ? (k.nick || k.kullanici) : m.gonderen) + '</div>';
    }
    var tur = m.tur || 'metin';
    if (tur === 'silindi') {
      return '<div class="balon silindi ' + (giden ? 'giden' : 'gelen') + '" data-mesaj="' + kacis(m.id) + '">' +
        (grupMu && !giden && m.gonderen ? '<div class="gonderen" data-gonderen="' + kacis(m.gonderen) + '">' +
          kacis(m.ek || m.gonderen) + '</div>' : '') +
        '<div class="silindi-yazi">' + (m.silme === 'yonetici'
          ? '🚫 Yönetici tarafından silindi' : '🚫 Bu mesaj silindi') + '</div>' +
        '<div class="meta">' + tarihSaat(m.ts) + '</div></div>';
    }
    if (m.yanit) {
      var q = null;
      for (var qi = 0; qi < S.mesajlar.length; qi++) if (S.mesajlar[qi].id === m.yanit) q = S.mesajlar[qi];
      var qAd = 'Mesaj';
      var qMetin = '…';
      if (q) {
        var qk = S.kisiler.filter(function (x) { return x.uid === q.gonderen; })[0];
        qAd = q.yon === 'giden' ? 'Sen' : (qk ? (qk.nick || qk.kullanici) : (q.ek || 'Kişi'));
        qMetin = (q.tur || 'metin') === 'metin' ? (q.govde || '') :
          (q.tur === 'resim' ? '🖼 Fotoğraf' : q.tur === 'video' ? '🎬 Video' : q.tur === 'ses' ? '🎵 Ses' : '📎 Dosya');
      }
      ic += '<div class="alinti"><div class="a-ad">' + kacis(qAd) + '</div>' +
        '<div class="a-metin">' + kacis(qMetin) + '</div></div>';
    }
    if (tur === 'resim') {
      // Küçük önizleme (sohbette az yer kaplar); dokununca büyük açılır
      ic += '<img class="medya-buyut" data-buyuk="1" loading="lazy" src="' + medyaUrl(m.dosya) +
        '" alt="' + kacis(m.ad || 'resim') + '">';
      if (m.govde) ic += baglantiCevir(m.govde);
    } else if (tur === 'video') {
      // Küçük video kutusu (oynatma düğmesi); dokununca büyük oynatıcı açılır
      ic += '<div class="video-kutu medya-buyut" data-video-src="' + medyaUrl(m.dosya) + '">' +
        '<video preload="metadata" muted playsinline src="' + medyaUrl(m.dosya) + '"></video>' +
        '<span class="video-oynat">▶</span></div>';
      if (m.govde) ic += baglantiCevir(m.govde);
    } else if (tur === 'ses') {
      ic += '<audio controls preload="none" style="width:220px" src="' + medyaUrl(m.dosya) + '"></audio>';
    } else if (tur === 'dosya') {
      ic += '<a class="dosya-kart" href="' + medyaUrl(m.dosya) + '" target="_blank" download>' +
        '<span class="simg">📎</span><span class="dsag"><span class="dad">' + kacis(m.ad || 'dosya') +
        '</span><span class="dboy">' + boyutYazi(m.boy) + '</span></span></a>';
      if (m.govde) ic += baglantiCevir(m.govde);
    } else {
      ic += baglantiCevir(m.govde || '');
    }
    var tik = '';
    if (giden) {
      // WhatsApp mantığı: ✓ gönderildi · ✓✓ (gri) ulaştı · ✓✓ (MAVİ) görüldü · ⚠️ iletilemedi
      // Grup’ta görüldü ancak BÜTÜN üyeler okuyunca mavi olur; yanında "2/4" gibi sayaç da yazar.
      var hedef = Number(m.hedef) || 1;
      var okuyan = Number(m.okuyanSayi) || 0;
      var sayac = (hedef > 1 && (m.durum === 'okundu' || m.durum === 'teslim'))
        ? '<span class="tik-sayi">' + okuyan + '/' + hedef + '</span>' : '';
      if (m.durum === 'okundu') {
        tik = '<span class="tik okundu" title="' + (hedef > 1 ? 'hepsi gördü' : 'görüldü') + '">✓✓</span>' + sayac;
      } else if (m.durum === 'teslim') {
        tik = '<span class="tik teslim" title="' +
          (hedef > 1 ? 'iletildi — ' + okuyan + '/' + hedef + ' kişi gördü' : 'karşı tarafa ulaştı, henüz görülmedi') +
          '">✓✓</span>' + sayac;
      } else if (m.durum === 'gonderildi') {
        tik = '<span class="tik" title="gönderildi — karşı tarafa henüz ulaşmadı">✓</span>';
      } else if (m.durum === 'gonderiliyor') {
        var y = S.yuzdeler[m.dosya];
        tik = '<span class="tik">' + (y != null ? y + '%' : '…') + '</span>';
      } else if (m.durum === 'bekliyor') {
        tik = '<span class="tik" title="iletilemedi — kişi bağlanınca otomatik yeniden denenecek">⚠️</span>';
      } else tik = '<span class="tik">◌</span>';
    }
    var duz = '';
    if (m.duzenlendi) {
      duz = '<span class="duzenlendi" data-gecmis="' + kacis(m.id) + '">düzenlendi</span>';
    }
    var tepkiH = '';
    if (m.tepki && m.tepki.length) {
      var sayac = {};
      var sira = [];
      m.tepki.forEach(function (t) {
        if (!sayac[t.emoji]) { sayac[t.emoji] = { n: 0, benim: false }; sira.push(t.emoji); }
        sayac[t.emoji].n++;
        if (t.uid === S.uid) sayac[t.emoji].benim = true;
      });
      tepkiH = '<div class="tepki-satir">' + sira.map(function (e) {
        return '<span class="tepki' + (sayac[e].benim ? ' benim' : '') + '" data-tepki="' +
          kacis(m.id) + ':' + kacis(e) + '">' + kacis(e) + (sayac[e].n > 1 ? ' ' + sayac[e].n : '') + '</span>';
      }).join('') + '</div>';
    }
    return '<div class="balon ' + (giden ? 'giden' : 'gelen') + '" data-mesaj="' + kacis(m.id) + '">' + ic +
      tepkiH + '<div class="meta">' + tarihSaat(m.ts) + duz + tik + '</div></div>';
  }

  function altaKaydir(hemen) {
    var kap = $('#mesaj-alani');
    if (!kap) return;
    setTimeout(function () { kap.scrollTop = kap.scrollHeight; }, hemen ? 0 : 60);
  }

  // ------------------------------------------------------------------ gönderme
  var metinKutu = $('#metin');
  function metinBoyutla() {
    metinKutu.style.height = 'auto';
    metinKutu.style.height = Math.min(116, metinKutu.scrollHeight) + 'px';
  }
  metinKutu.addEventListener('input', function () {
    metinBoyutla();
    if (S.sohbet && !S.duzenleId) taslakYaz(S.sohbet, S.kanal, metinKutu.value.trim());
    var simdi = Date.now();
    if (simdi - S.sonYazma > 2500 && S.sohbet) {
      S.sonYazma = simdi;
      cagir('yaziyor', { a: S.sohbet, b: S.kanal, on: true });
    }
  });
  metinKutu.addEventListener('keydown', function (ev) {
    if (ev.key === 'Enter' && !ev.shiftKey) {
      ev.preventDefault();
      gonder();
    }
  });
  $('#btn-gonder').addEventListener('click', gonder);

  function gonder() {
    var metin = metinKutu.value.trim();
    if (!S.sohbet) return;
    if (S.duzenleId) {
      if (!metin) return toast('Yeni metni yaz');
      var did = S.duzenleId;
      duzenlemeBitir();
      cagir('mesajDuzenle', { a: S.sohbet, b: did, c: metin }).then(function (r) {
        if (!r.ok) toast(r.hata || 'Düzenlenemedi');
      });
      return;
    }
    if (S.bekleyenDosya) {
      var b = S.bekleyenDosya;
      S.bekleyenDosya = null;
      bekleyenDosyaCiz();
      var gd = {
        id: 'tmp' + Date.now(), yon: 'giden', tur: b.tur, govde: metin, dosya: b.id,
        ad: b.ad, boy: b.boy, ts: Date.now(), durum: 'gonderiliyor', gonderen: S.uid
      };
      S.mesajlar.push(gd);
      metinKutu.value = '';
      metinBoyutla();
      cizMesajlar();
      altaKaydir();
      cagir('gonderBekleyen', { a: S.sohbet, b: S.kanal, c: metin }).then(function (r) {
        if (!r.ok) {
          toast(r.hata || 'Gönderilemedi');
          S.mesajlar = S.mesajlar.filter(function (x) { return x.id !== gd.id; });
          cizMesajlar();
          return;
        }
        gd.id = r.id;
      });
      return;
    }
    if (!metin) return;
    metinKutu.value = '';
    metinBoyutla();
    if (S.sohbet) taslakYaz(S.sohbet, S.kanal, '');
    var yanitId = S.yanit ? S.yanit.id : '';
    if (S.yanit) { S.yanit = null; yanitCiz(); }
    var gecici = {
      id: 'tmp' + Date.now(), yon: 'giden', tur: 'metin', govde: metin,
      ts: Date.now(), durum: 'bekliyor', gonderen: S.uid, yanit: yanitId
    };
    S.mesajlar.push(gecici);
    cizMesajlar();
    altaKaydir();
    if (S.sohbet && String(S.sohbet).substring(0, 2) !== 'g_' && S.hazir && !S.cevrimici[S.sohbet]) {
      toast('Kişi şu an çevrimdışı — bağlanınca iletilecek');
    }
    cagir('gonder', { a: S.sohbet, b: S.kanal, c: metin, yanit: yanitId }).then(function (r) {
      if (!r.ok) {
        toast(r.hata || 'Gönderilemedi');
        S.mesajlar = S.mesajlar.filter(function (x) { return x.id !== gecici.id; });
        cizMesajlar();
        return;
      }
      gecici.id = r.id;
      gecici.durum = r.durum || 'gonderildi';
      cizMesajlar();
      altaKaydir();
    });
  }

  // ---- bekleyen dosya (WhatsApp usulü: seç, yazı ekle, sonra gönder) ----
  function bekleyenDosyaCiz() {
    var el = document.getElementById('ek-bekleyen');
    if (!el) return;
    var b = S.bekleyenDosya;
    if (!b) {
      el.classList.add('gizli');
      el.innerHTML = '';
      return;
    }
    var sim = '';
    if (b.tur === 'resim') sim = '<img src="' + medyaUrl(b.id) + '" alt="">';
    else sim = '<span class="ek-sim">' + (b.tur === 'video' ? '🎬' : b.tur === 'ses' ? '🎵' : '📎') + '</span>';
    el.innerHTML = sim + '<div class="ek-orta"><div class="ek-ad">' + kacis(b.ad || 'dosya') +
      '</div><div class="ek-alt">' + boyutYazi(b.boy) + ' · istersen yazı ekle, sonra gönder</div></div>' +
      '<button class="mini" id="ek-kaldir">✕</button>';
    el.classList.remove('gizli');
    var k = document.getElementById('ek-kaldir');
    if (k) k.addEventListener('click', function () {
      cagir('dosyaBekleyenIptal');
      S.bekleyenDosya = null;
      bekleyenDosyaCiz();
    });
  }

  // ---- mesaj düzenleme (15 dk) ----
  function duzenlemeBaslat(m) {
    S.duzenleId = m.id;
    metinKutu.value = m.govde || '';
    var cub = document.getElementById('duzenleme-cubugu');
    if (cub) cub.classList.remove('gizli');
    try { metinKutu.focus(); } catch (e) {}
    metinBoyutla();
  }
  function duzenlemeBitir() {
    S.duzenleId = null;
    var cub = document.getElementById('duzenleme-cubugu');
    if (cub) cub.classList.add('gizli');
    metinKutu.value = '';
    metinBoyutla();
  }
  function mesajBul(id) {
    for (var i = 0; i < S.mesajlar.length; i++) if (S.mesajlar[i].id === id) return S.mesajlar[i];
    return null;
  }
  // ---- yanıt çubuğu ----
  function yanitCiz() {
    var el = document.getElementById('yanit-cubugu');
    if (!el) return;
    var y = S.yanit;
    if (!y) { el.classList.add('gizli'); el.innerHTML = ''; return; }
    var metin = (y.tur || 'metin') === 'metin' ? (y.govde || '') :
      (y.tur === 'resim' ? '🖼 Fotoğraf' : y.tur === 'video' ? '🎬 Video' : y.tur === 'ses' ? '🎵 Ses' : '📎 Dosya');
    el.innerHTML = '<div class="y-orta">↩ <b>' + kacis(y.ad || (y.yon === 'giden' ? 'Sen' : 'Kişi')) +
      '</b>: ' + kacis(metin) + '</div><button class="mini" id="yanit-iptal">✕</button>';
    el.classList.remove('gizli');
    var ip = document.getElementById('yanit-iptal');
    if (ip) ip.addEventListener('click', function () { S.yanit = null; yanitCiz(); });
  }
  function yanitBaslat(m) {
    var k = S.kisiler.filter(function (x) { return x.uid === m.gonderen; })[0];
    S.yanit = {
      id: m.id, yon: m.yon, tur: m.tur,
      govde: m.govde || '',
      ad: m.yon === 'giden' ? 'Sen' : (k ? (k.nick || k.kullanici) : (m.ek || 'Kişi'))
    };
    yanitCiz();
    try { metinKutu.focus(); } catch (e) {}
  }
  function tepkiHizli(m) {
    var emojiler = ['👍', '❤️', '😂', '😮', '😢', '🙏'];
    var benim = '';
    (m.tepki || []).forEach(function (t) { if (t.uid === S.uid) benim = t.emoji; });
    panel('<h3>Tepki</h3><div class="dugme-satir">' + emojiler.map(function (e) {
      return '<button class="mini' + (benim === e ? ' vurgulu' : '') + '" data-emoji="' + e + '">' + e + '</button>';
    }).join('') + '</div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    $$('#panel [data-emoji]').forEach(function (el) {
      el.addEventListener('click', function () {
        var e = el.getAttribute('data-emoji');
        cagir('tepki', { a: S.sohbet, b: m.id, c: e }).then(function () { panelKapat(); });
      });
    });
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }
  function mesajIletPaneli(m) {
    var uygun = S.sohbetler.filter(function (x) {
      return !(x.tip === 'birey' && Number((S.kisiler.filter(function (k) { return k.uid === x.id; })[0] || {}).onay) !== 1);
    });
    var h = '<h3>İlet</h3><div class="ipucu">Mesajı hangi sohbete ileteyim?</div>';
    if (!uygun.length) h += '<div class="ipucu">Başka sohbet yok.</div>';
    uygun.forEach(function (x) {
      h += '<div class="satir" data-ilet="' + kacis(x.id) + '"><div class="satir-orta">' +
        '<div class="satir-ad">' + kacis(x.tip === 'grup' ? x.ad : sohbetAdi(x)) + '</div>' +
        '<div class="satir-alt">' + (x.tip === 'grup' ? 'grup' : 'birebir') + '</div></div></div>';
    });
    h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
    panel(h);
    $$('#panel [data-ilet]').forEach(function (el) {
      el.addEventListener('click', function () {
        var hedef = el.getAttribute('data-ilet');
        cagir('mesajIlet', { a: S.sohbet, b: m.id, hedef: hedef, hedefKanal: '' }).then(function (r) {
          panelKapat();
          toast(r.ok ? 'İletildi' : (r.hata || 'İletilemedi'));
          if (r.ok && S.sohbet === hedef) mesajlariYukle(true);
        });
      });
    });
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }
  function mesajMenu(id) {
    var m = mesajBul(id);
    if (!m) return;
    var giden = m.yon === 'giden';
    var grupMu = !!(S.sohbet && (String(S.sohbet).substring(0, 2) === 'g_' || grupBul(S.sohbet)));
    var yonetici = grupMu && !(S.kanalYonetici && S.kanalYonetici[S.sohbet] === false);
    var h = '<h3>Mesaj</h3>' +
      '<div class="ipucu">' + kacis(m.govde || (m.ad || 'dosya')) + '</div>';
    if (giden) {
      h += '<div class="satir" id="p-m-bilgi"><div class="satir-orta"><div class="satir-ad">ⓘ Bilgi</div>' +
        '<div class="satir-alt">Kimler gördü, kimler görmedi</div></div></div>';
    }
    if ((m.tur || 'metin') === 'metin') {
      h += '<div class="satir" id="p-m-yanitla"><div class="satir-orta"><div class="satir-ad">↩ Yanıtla</div></div></div>';
      h += '<div class="satir" id="p-m-tepki"><div class="satir-orta"><div class="satir-ad">😊 Tepki ekle</div></div></div>';
    }
    if (giden && (m.tur || 'metin') === 'metin') {
      var gecen = Date.now() - Number(m.ts || 0);
      if (gecen < 5 * 60 * 1000) {
        h += '<div class="satir" id="p-m-duzenle"><div class="satir-orta"><div class="satir-ad">✏️ Düzenle</div>' +
          '<div class="satir-alt">' + Math.max(1, Math.ceil((5 * 60 * 1000 - gecen) / 60000)) + ' dk içinde düzenleyebilirsin</div></div></div>';
      }
      if (m.gecmis && m.gecmis.length) {
        h += '<div class="satir" id="p-m-gecmis"><div class="satir-orta"><div class="satir-ad">🕘 Düzenleme geçmişi</div>' +
          '<div class="satir-alt">' + m.gecmis.length + ' önceki hâl</div></div></div>';
      }
    }
    if ((m.tur || 'metin') !== 'silindi') {
      h += '<div class="satir" id="p-m-ilet"><div class="satir-orta"><div class="satir-ad">➡️ İlet</div></div></div>';
      h += '<div class="satir" id="p-m-kopyala"><div class="satir-orta"><div class="satir-ad">Kopyala</div></div></div>';
    }
    if (m.dosya) {
      h += '<div class="satir" id="p-m-kaydet"><div class="satir-orta"><div class="satir-ad">⬇️ Kaydet (Download/Mühür)</div></div></div>';
      h += '<div class="satir" id="p-m-paylas"><div class="satir-orta"><div class="satir-ad">↗️ Paylaş</div></div></div>';
    }
    if (giden && (m.tur || 'metin') !== 'silindi') {
      h += '<div class="satir" id="p-m-benden"><div class="satir-orta"><div class="satir-ad">🗑 Benden sil</div>' +
        '<div class="satir-alt">Yalnız bu cihazdan kaldırılır</div></div></div>';
      var gecenSil = Date.now() - Number(m.ts || 0);
      if (yonetici || gecenSil < 5 * 60 * 1000) {
        h += '<div class="satir" id="p-m-herkes"><div class="satir-orta"><div class="satir-ad" style="color:#FFB3AE">' +
          '🚫 Herkesten sil</div><div class="satir-alt">' + (yonetici
            ? 'Yönetici: süresiz herkesten siler'
            : Math.max(1, Math.ceil((5 * 60 * 1000 - gecenSil) / 60000)) +
              ' dk içinde herkesten silebilirsin') + '</div></div></div>';
      }
    }
    if (!giden && yonetici && (m.tur || 'metin') !== 'silindi') {
      h += '<div class="satir" id="p-m-herkes"><div class="satir-orta"><div class="satir-ad" style="color:#FFB3AE">' +
        '🚫 Herkesten sil (yönetici)</div><div class="satir-alt">Gruptaki herkesin cihazından silinir</div></div></div>';
    }
    h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
    panel(h);
    var y = document.getElementById('p-m-yanitla');
    if (y) y.addEventListener('click', function () { panelKapat(); yanitBaslat(m); });
    var bi = document.getElementById('p-m-bilgi');
    if (bi) bi.addEventListener('click', function () { panelKapat(); mesajBilgiPaneli(m.id); });
    var t = document.getElementById('p-m-tepki');
    if (t) t.addEventListener('click', function () { tepkiHizli(m); });
    var dz = document.getElementById('p-m-duzenle');
    if (dz) dz.addEventListener('click', function () { panelKapat(); duzenlemeBaslat(m); });
    var gc = document.getElementById('p-m-gecmis');
    if (gc) gc.addEventListener('click', function () { mesajGecmisiPaneli(id); });
    var il = document.getElementById('p-m-ilet');
    if (il) il.addEventListener('click', function () { mesajIletPaneli(m); });
    document.getElementById('p-m-kopyala').addEventListener('click', function () { kopyala(m.govde || ''); });
    var ky = document.getElementById('p-m-kaydet');
    if (ky) ky.addEventListener('click', function () {
      cagir('medyaKaydet', { a: m.dosya, mime: m.mime || '', ad: m.ad || '' }).then(function (r) {
        toast(r.ok ? (r.mesaj || 'Kaydedildi') : (r.hata || 'Kaydedilemedi'));
      });
    });
    var py = document.getElementById('p-m-paylas');
    if (py) py.addEventListener('click', function () {
      cagir('medyaPaylas', { a: m.dosya, mime: m.mime || '', ad: m.ad || '' }).then(function (r) {
        if (!r.ok) toast(r.hata || 'Paylaşılamadı');
      });
    });
    var bd = document.getElementById('p-m-benden');
    if (bd) bd.addEventListener('click', function () {
      panelKapat();
      cagir('mesajSil', { a: S.sohbet, b: m.id, herkes: false }).then(function (r) {
        toast(r.ok ? 'Mesaj silindi' : (r.hata || 'Silinemedi'));
        if (r.ok) mesajlariYukle(false);
      });
    });
    var hk = document.getElementById('p-m-herkes');
    if (hk) hk.addEventListener('click', function () {
      panelKapat();
      cagir('mesajSil', { a: S.sohbet, b: m.id, herkes: true }).then(function (r) {
        toast(r.ok ? 'Herkes için silindi' : (r.hata || 'Silinemedi'));
        if (r.ok) mesajlariYukle(false);
      });
    });
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }

  // ---- mesaj bilgisi: kimler gördü / görmedi ----
  function mesajBilgiPaneli(id) {
    cagir('mesajBilgi', { a: S.sohbet, b: id }).then(function (r) {
      if (!r || !r.ok) return toast((r && r.hata) || 'Bilgi alınamadı');
      var g = r.okuyan || [];
      var gm = r.gormeyen || [];
      var h = '<h3>ⓘ Mesaj bilgisi</h3>' +
        '<div class="dikey-satir"><span>Durum</span><span class="deger">' +
        (r.durum === 'okundu' ? 'Görüldü' : (r.durum === 'teslim' ? 'Ulaştı' : 'Gönderildi')) + '</span></div>' +
        '<div class="yan-grup-baslik">✓ Gördü · ' + g.length + '/' + Number(r.hedef || 0) + '</div>';
      if (!g.length) h += '<div class="ipucu">Henüz kimse görmedi.</div>';
      g.forEach(function (u) {
        h += '<div class="satir"><div class="satir-orta"><div class="satir-ad">' + kacis(u.nick || u.uid) + '</div></div></div>';
      });
      if (gm.length) {
        h += '<div class="yan-grup-baslik">○ Görmedi · ' + gm.length + '</div>';
        gm.forEach(function (u) {
          h += '<div class="satir"><div class="satir-orta"><div class="satir-ad">' + kacis(u.nick || u.uid) + '</div></div></div>';
        });
      }
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
      panel(h);
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
  }

  // ---- sohbet içi arama ----
  function sohbetAraPaneli() {
    panel('<h3>Sohbette ara</h3>' +
      '<input id="p-ara-kutu" placeholder="aranacak kelime">' +
      '<div id="p-ara-sonuc"></div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    var kutu = document.getElementById('p-ara-kutu');
    function tara() {
      var q = (kutu.value || '').trim().toLowerCase();
      var kap = document.getElementById('p-ara-sonuc');
      if (!q) { kap.innerHTML = ''; return; }
      var bulunan = S.mesajlar.filter(function (m) {
        return (m.govde || '').toLowerCase().indexOf(q) >= 0;
      });
      if (!bulunan.length) { kap.innerHTML = '<div class="ipucu">Sonuç yok.</div>'; return; }
      kap.innerHTML = bulunan.slice(-30).reverse().map(function (m) {
        var k = S.kisiler.filter(function (x) { return x.uid === m.gonderen; })[0];
        return '<div class="arama-sonuc" data-git="' + kacis(m.id) + '">' +
          '<div class="as-ad">' + (m.yon === 'giden' ? 'Sen' : kacis(k ? (k.nick || k.kullanici) : (m.ek || ''))) +
          ' · ' + tarihSaat(m.ts) + '</div>' +
          '<div class="as-metin">' + kacis(m.govde || '') + '</div></div>';
      }).join('');
      $$('#p-ara-sonuc [data-git]').forEach(function (el) {
        el.addEventListener('click', function () {
          var id = el.getAttribute('data-git');
          panelKapat();
          mesajaGit(id);
        });
      });
    }
    kutu.addEventListener('input', tara);
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }
  function mesajaGit(id) {
    var el = document.querySelector('#mesaj-alani [data-mesaj="' + id + '"]');
    if (!el) { toast('Mesaj bu sayfada değil'); return; }
    try { el.scrollIntoView({ block: 'center' }); } catch (e) {}
    el.classList.add('secilen-balon');
    setTimeout(function () { el.classList.remove('secilen-balon'); }, 1600);
  }

  // ---- sesli mesaj (bas: kaydet, bırak: gönder) ----
  var sesZaman = 0;
  function sesliBasla() {
    if (!S.sohbet || S.sesKayit) return;
    cagir('sesKayitBaslat').then(function (r) {
      if (!r.ok) return toast(r.hata || 'Kayıt başlatılamadı');
      S.sesKayit = true;
      sesZaman = Date.now();
      var b = document.getElementById('btn-ses');
      if (b) b.classList.add('secili');
      toast('Kayıt… bırakınca gönderilir');
    });
  }
  function sesliBitir(iptal) {
    if (!S.sesKayit) return;
    S.sesKayit = false;
    var b = document.getElementById('btn-ses');
    if (b) b.classList.remove('secili');
    if (iptal) { cagir('sesKayitIptal'); return; }
    if (Date.now() - sesZaman < 700) {
      cagir('sesKayitIptal');
      toast('Çok kısa — en az ~1 saniye basılı tut');
      return;
    }
    cagir('sesKayitBitir', { a: S.sohbet, b: S.kanal }).then(function (r) {
      toast(r.ok ? 'Sesli mesaj gönderildi' : (r.hata || 'Gönderilemedi'));
    });
  }
  (function () {
    var b = document.getElementById('btn-ses');
    if (!b) return;
    b.addEventListener('click', function () {
      if (!S.sohbet) return;
      if (S.sesKayit) sesliBitir(false); else sesliBasla();
    });
  })();
  (function () {
    var kap = document.getElementById('mesaj-alani');
    var asagi = document.getElementById('btn-asagi');
    if (!kap || !asagi) return;
    kap.addEventListener('scroll', function () {
      var uzak = kap.scrollHeight - kap.scrollTop - kap.clientHeight;
      asagi.classList.toggle('gizli', uzak < 200);
    });
    asagi.addEventListener('click', function () { altaKaydir(true); });
  })();

  function mesajGecmisiPaneli(id) {
    var m = mesajBul(id);
    if (!m) return;
    var g = m.gecmis || [];
    var h = '<h3>Düzenleme geçmişi</h3>';
    if (!g.length) h += '<div class="ipucu">Bu mesaj düzenlenmemiş.</div>';
    for (var i = 0; i < g.length; i++) {
      h += '<div class="satir"><div class="satir-orta"><div class="satir-ad">' + kacis(g[i].g || '') +
        '</div><div class="satir-alt">' + tarihSaat(g[i].s) + ' · düzenlendi</div></div></div>';
    }
    h += '<div class="satir"><div class="satir-orta"><div class="satir-ad">' + kacis(m.govde || '') +
      '</div><div class="satir-alt">' + tarihSaat(m.duzenlendi || m.ts) + ' · şimdiki hâli</div></div></div>';
    h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
    panel(h);
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }

  $('#btn-ekle').addEventListener('click', function () {
    cagir('dosyaSec', { a: S.sohbet, b: S.kanal }).then(function (r) {
      if (r && !r.ok) toast(r.hata || 'Açılamadı');
    });
  });

  var gifBtn = document.getElementById('btn-gif');
  if (gifBtn) gifBtn.addEventListener('click', function () {
    if (!S.sohbet) return;
    cagir('klavyeGif', { a: S.sohbet, b: S.kanal }).then(function (r) {
      if (r && !r.ok) toast(r.hata || 'Klavye açılamadı');
    });
  });
  var dzIptal = document.getElementById('btn-duzenle-iptal');
  if (dzIptal) dzIptal.addEventListener('click', function () { duzenlemeBitir(); });
  var ekKaldir = document.getElementById('ek-kaldir');
  if (ekKaldir) ekKaldir.addEventListener('click', function () {
    cagir('dosyaBekleyenIptal');
    S.bekleyenDosya = null;
    bekleyenDosyaCiz();
  });

  $('#btn-geri').addEventListener('click', function () {
    ekranGoster('ana');
    S.sohbet = null;
    yukleAna();
  });

  // sohbet başlığına dokun: birebirde profil, grupta üyeler
  ['#sohbet-avatar', '#sohbet-ad'].forEach(function (sel) {
    var el = $(sel);
    if (el) el.addEventListener('click', function () {
      if (!S.sohbet) return;
      if (String(S.sohbet).substring(0, 2) === 'g_') uyePaneli(S.sohbet);
      else profilPaneli(S.sohbet);
    });
  });

  $('#btn-arama').addEventListener('click', function () {
    aramaYap(false);
  });

  $('#btn-video').addEventListener('click', function () {
    aramaYap(true);
  });

  function aramaYap(video, hedef) {
    var hd = hedef || S.sohbet;
    if (!hd) return;
    S.bekleyenVideo = !!video;
    toast(video ? 'Görüntülü aranıyor…' : 'Aranıyor…');
    cagir(video ? 'goruntuluArama' : 'arama', { a: hd }).then(function (r) {
      if (r.ok) return;
      if (r.hata === 'MIKROFON_IZNI' || r.hata === 'KAMERA_IZNI') {
        cagir('aramaIzinIste', { video: !!video }).then(function () {
          cagir(video ? 'goruntuluArama' : 'arama', { a: hd }).then(function (r2) {
            if (!r2.ok) toast(r2.hata || 'Arama başlatılamadı');
          });
        });
        return;
      }
      toast(r.hata || 'Arama başlatılamadı');
    });
  }

  $('#btn-sohbet-menu').addEventListener('click', function () {
    var s = S.sohbetler.filter(function (x) { return x.id === S.sohbet; })[0] ||
      { id: S.sohbet, tip: 'birey', ad: '' };
    var grup = s.tip === 'grup';
    var h = '<h3>' + kacis(sohbetAdi(s)) + '</h3>' +
      '<div class="dikey-satir"><span>Kimlik</span><span class="deger">' + kacis(s.id) + '</span></div>' +
      '<div class="dikey-satir"><span>Tür</span><span class="deger">' +
      (grup ? 'grup (üye sayısı ' + String(s.uyeler || '').split(',').filter(Boolean).length + ')' : 'birebir') +
      '</span></div>';
    if (!grup) {
      h += '<div class="satir" id="p-sb-profil"><div class="satir-orta"><div class="satir-ad">' +
        '👤 Kullanıcı profili</div><div class="satir-alt">Hesap numarası, ortak gruplar, arama</div></div></div>';
    }
    if (grup) {
      h += '<div class="dugme-satir"><button id="p-uye">👥 Üyeler (' +
        (String(s.uyeler || '').split(',').filter(Boolean).length + 1) + ')</button>' +
        '<button id="p-kanal">＋ Kanal</button></div>';
      var klM = S.kanallar || S.kanalOnbellek[S.sohbet] || [];
      var akM = klM.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === (S.kanal || ''); })[0];
      var yoneticiM = !(S.kanalYonetici && S.kanalYonetici[S.sohbet] === false);
      var grsM = S.sohbetler.filter(function (x) { return x.id === S.sohbet; })[0];
      if (yoneticiM) {
        h += '<div class="dugme-satir"><button id="p-grup-foto">🖼 Grup fotoğrafı</button>' +
          ((grsM && grsM.resim) ? '<button id="p-grup-foto-sil">Kaldır</button>' : '') + '</div>';
        h += '<div class="dugme-satir"><button id="p-grup-nsfw">' +
          ((grsM && grsM.nsfw) ? '🔞 Grup NSFW işaretini kaldır' : '🔞 Grubu NSFW işaretle') + '</button></div>';
        if (akM && akM.ad !== 'genel') {
          h += '<div class="dugme-satir"><button id="p-kanal-nsfw">' +
            (akM.nsfw ? '🔞 Bu kanalın NSFW işaretini kaldır' : '🔞 Bu kanalı NSFW işaretle') + '</button></div>';
        }
      }
      if (yoneticiM && akM && akM.ad !== 'genel') {
        h += '<div class="dugme-satir"><button class="tehlike" id="p-kanal-sil" ' +
          'style="color:#FFB3AE;border-color:rgba(240,82,75,.4)">🗑 ' +
          (akM.ust ? 'Bu dalı sil' : 'Bu kanalı sil') + '</button></div>';
      }
      if (yoneticiM) {
        h += '<div class="dugme-satir"><button class="tehlike" id="p-grup-sil-all" ' +
          'style="color:#FFB3AE;border-color:rgba(240,82,75,.4)">🗑 Grubu herkes için sil</button></div>';
      }
    }
    h += '<div class="dugme-satir"><button class="tehlike" id="p-temizle" ' +
      'style="color:#FFB3AE;border-color:rgba(240,82,75,.4)">Sohbeti temizle</button>' +
      '<button class="tehlike" id="p-kisi-sil" ' +
      'style="color:#FFB3AE;border-color:rgba(240,82,75,.4)">' +
      (grup ? 'Grubu sil' : 'Kişiyi sil') + '</button></div>';
    panel(h);
    if (grup) {
      $('#p-kanal').addEventListener('click', function () { panelKapat(); kanalPaneli(); });
      $('#p-uye').addEventListener('click', uyePaneli);
      var ks1 = document.getElementById('p-kanal-sil');
      if (ks1) ks1.addEventListener('click', function () {
        var klS = S.kanallar || S.kanalOnbellek[S.sohbet] || [];
        var akS = klS.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === (S.kanal || ''); })[0];
        if (akS) kanalSilOnay(S.sohbet, akS.id, akS.ad, !!akS.ust);
      });
      var gf = document.getElementById('p-grup-foto');
      if (gf) gf.addEventListener('click', function () {
        panelKapat();
        cagir('grupResimSec', { a: S.sohbet }).then(function (r) {
          if (r && !r.ok) toast((r && r.hata) || 'Fotoğraf seçici açılamadı');
        });
      });
      var gfs = document.getElementById('p-grup-foto-sil');
      if (gfs) gfs.addEventListener('click', function () {
        panelKapat();
        cagir('grupResimKaldir', { a: S.sohbet }).then(function (r) {
          toast(r.ok ? (r.mesaj || 'Grup fotoğrafı kaldırıldı') : (r.hata || 'Kaldırılamadı'));
          yukleAna();
        });
      });
      var gn = document.getElementById('p-grup-nsfw');
      if (gn) gn.addEventListener('click', function () {
        var gidN = S.sohbet;
        var grsN = S.sohbetler.filter(function (x) { return x.id === gidN; })[0];
        var on = !(grsN && grsN.nsfw);
        panelKapat();
        cagir('grupNsfwAyarla', { a: gidN, on: on }).then(function (r) {
          toast(r.ok ? (r.mesaj || (on ? 'Grup NSFW işaretlendi' : 'İşaret kaldırıldı')) : (r.hata || 'Değiştirilemedi'));
          if (r.ok) yukleAna();
        });
      });
      var kn = document.getElementById('p-kanal-nsfw');
      if (kn) kn.addEventListener('click', function () {
        var gidN = S.sohbet;
        var klN = S.kanallar || S.kanalOnbellek[gidN] || [];
        var akN = klN.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === (S.kanal || ''); })[0];
        if (!akN) { panelKapat(); return; }
        var on = !akN.nsfw;
        panelKapat();
        cagir('kanalNsfwAyarla', { a: gidN, b: akN.id, on: on }).then(function (r) {
          toast(r.ok ? (r.mesaj || (on ? 'Kanal NSFW işaretlendi' : 'İşaret kaldırıldı')) : (r.hata || 'Değiştirilemedi'));
          if (r.ok) {
            delete S.kanalOnbellek[gidN];
            kanallariYukle(gidN, function () { if (gorunum === gidN) cizYan(); });
          }
        });
      });
      var kgs = document.getElementById('p-grup-sil-all');
      if (kgs) kgs.addEventListener('click', function () {
        var gid = S.sohbet;
        panelKapat();
        onayPaneli('Grubu herkes için sil',
          'Grup, tüm kanalları ve mesajları HERKESİN cihazından silinecek; üyeler gruptan atılacak. ' +
          'Geri alınamaz.', 'Sil', function () {
            cagir('grupSil', { a: gid }).then(function (r) {
              toast(r.ok ? (r.mesaj || 'Grup silindi') : (r.hata || 'Silinemedi'));
              if (S.sohbet === gid) { S.sohbet = null; S.kanal = ''; ekranGoster('ana'); }
              yukleAna();
            });
          });
      });
    }
    var sbp = document.getElementById('p-sb-profil');
    if (sbp) sbp.addEventListener('click', function () { panelKapat(); profilPaneli(S.sohbet); });
    $('#p-temizle').addEventListener('click', function () {
      cagir('sohbetSil', { a: S.sohbet }).then(function (r) {
        panelKapat();
        toast(r.mesaj || 'Temizlendi');
        mesajlariYukle(true);
      });
    });
    var ks = document.getElementById('p-kisi-sil');
    if (ks) ks.addEventListener('click', function () {
      var silinen = S.sohbet;
      panelKapat();
      onayPaneli(grup ? 'Grubu sil' : 'Kişiyi sil',
        'Bu sohbet ve tüm mesajlar bu cihazdan kalıcı olarak silinecek.', 'Sil', function () {
          cagir('sohbetTamSil', { a: silinen }).then(function (r) {
            toast(r.mesaj || r.hata || 'Silindi');
            S.sohbet = null;
            ekranGoster('ana');
            yukleAna();
          });
        });
    });
  });

  // ---------------------------------------------------------------- güvenlik numarası
  function guvenlikPaneli(uid) {
    cagir('guvenlikNumarasi', { a: uid }).then(function (r) {
      if (!r.ok) return toast(r.hata || 'Alınamadı');
      panel('<h3>Güvenlik numarası</h3>' +
        '<div class="ipucu">İki cihazda da aynı sayı görünüyorsa aradaki şifreleme anahtarı doğru demektir. ' +
        'Farklıysa bağlantıda araya giren biri olabilir.</div>' +
        '<div class="kod" id="guvenlik-no">' + kacis(r.numara) + '</div>' +
        '<div class="dikey-satir"><span>Durum</span><span class="deger">' +
        (r.dogrulandi ? '✓ Doğrulandı' : 'Henüz doğrulanmadı') + '</span></div>' +
        '<div class="dugme-satir"><button class="mini" id="p-gv-kopyala">Kopyala</button>' +
        (r.dogrulandi ? '<button class="mini" id="p-gv-kaldir">Doğrulamayı kaldır</button>'
          : '<button class="mini vurgulu" id="p-gv-dogrula">Doğrulandı olarak işaretle</button>') + '</div>' +
        '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
      document.getElementById('p-gv-kopyala').addEventListener('click', function () { kopyala(r.numara); });
      var d = document.getElementById('p-gv-dogrula');
      if (d) d.addEventListener('click', function () {
        cagir('guvenlikDogrula', { a: uid, on: true }).then(function () {
          S.dogrulanan[uid] = true;
          if (S.anahtarUyari) delete S.anahtarUyari[uid];
          if (S.sohbet === uid) guvenlikSeritCiz();
          toast('Doğrulandı'); panelKapat();
        });
      });
      var k = document.getElementById('p-gv-kaldir');
      if (k) k.addEventListener('click', function () {
        cagir('guvenlikDogrula', { a: uid, on: false }).then(function () {
          S.dogrulanan[uid] = false;
          if (S.sohbet === uid) guvenlikSeritCiz();
          toast('Doğrulama kaldırıldı'); panelKapat();
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
  }

  // ---------------------------------------------------------------- kullanıcı profili
  function profilPaneli(uid, gid) {
    var istekler = [cagir('kullaniciProfili', { a: uid })];
    istekler.push(gid ? cagir('grupUyeler', { a: gid }) : Promise.resolve(null));
    Promise.all(istekler).then(function (rr) {
      var r = rr[0] || {};
      var uy = rr[1];
      if (!r.ok) return toast(r.hata || 'Profil alınamadı');
      var cev = !!r.cevrimici;
      var h = '<h3>Kullanıcı profili</h3>' +
        '<div class="profil-kafa">' +
        '<div class="avatar buyuk" style="background:' + renk(uid) + '">' + kacis(bas(r.nick || uid)) + '</div>' +
        '<div class="profil-orta"><div class="profil-ad">' + kacis(r.nick || uid) + '</div>' +
        '<div class="satir-alt">' + (cev ? 'çevrimiçi' : 'çevrimdışı') + '</div></div></div>' +
        '<div class="dikey-satir"><span>Hesap numarası</span><span class="deger" id="p-profil-no">' +
        kacis(r.kullanici || '—') + '</span></div>' +
        '<div class="dikey-satir"><span>Kimlik</span><span class="deger">' + kacis(uid) + '</span></div>';
      var gruplar = r.gruplar || [];
      if (gruplar.length) {
        h += '<div class="dikey-satir"><span>Ortak gruplar</span><span class="deger">' +
          kacis(gruplar.map(function (g) { return g.ad; }).join(', ')) + '</span></div>';
      }
      if (!r.ben) {
        if (r.kisi) {
          h += '<div class="dugme-satir">' +
            '<button class="birincil" id="p-profil-yaz">✉ Mesaj</button>' +
            '<button id="p-profil-ses">📞 Sesli</button>' +
            '<button id="p-profil-video">📹 Görüntülü</button></div>';
        } else {
          h += '<div class="ipucu">Bu kişiyle henüz mesajlaşma onayı yok.</div>';
        }
        if (r.kullanici) {
          h += '<button class="mini" id="p-profil-kopyala" style="width:100%;margin-top:8px">' +
            'Hesap numarasını kopyala</button>';
        }
      }
      if (!r.ben) {
        h += '<div class="dugme-satir"><button class="mini" id="p-profil-guvenlik">🔐 Güvenlik numarası</button>' +
          '<button class="mini" id="p-profil-engel">' +
          (S.engelli.indexOf(uid) >= 0 ? 'Engeli kaldır' : '🚫 Engelle') + '</button></div>';
      }
      var yonetici = !!(uy && uy.benKurucu && gid && !r.ben);
      var sust = false;
      if (uy && uy.liste) {
        var satir = uy.liste.filter(function (x) { return x.uid === uid; })[0];
        sust = !!(satir && satir.susturma);
      }
      if (yonetici) {
        h += '<div class="yan-grup-baslik">Yönetici işlemleri</div>';
        h += '<div class="dugme-satir">' +
          (sust
            ? '<button class="mini" id="p-profil-sustur-kaldir">Susturmayı kaldır</button>'
            : '<button class="mini" id="p-profil-sustur">🔇 15 dk sustur</button>') +
          '<button class="mini tehlike" id="p-profil-at">Gruptan at</button>' +
          '<button class="mini tehlike" id="p-profil-ban">Banla</button></div>';
      }
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
      panel(h);

      var y = document.getElementById('p-profil-yaz');
      if (y) y.addEventListener('click', function () { panelKapat(); sohbetAc(uid, ''); });
      var ss = document.getElementById('p-profil-ses');
      if (ss) ss.addEventListener('click', function () { panelKapat(); aramaYap(false, uid); });
      var vd = document.getElementById('p-profil-video');
      if (vd) vd.addEventListener('click', function () { panelKapat(); aramaYap(true, uid); });
      var kp = document.getElementById('p-profil-kopyala');
      if (kp) kp.addEventListener('click', function () { kopyala(r.kullanici || ''); });
      var gv = document.getElementById('p-profil-guvenlik');
      if (gv) gv.addEventListener('click', function () { guvenlikPaneli(uid); });
      var en = document.getElementById('p-profil-engel');
      if (en) en.addEventListener('click', function () {
        var engel = S.engelli.indexOf(uid) < 0;
        cagir('engelle', { a: uid, on: engel }).then(function (x) {
          toast(x.mesaj || ''); profilPaneli(uid, gid); yukleAna();
        });
      });
      var su = document.getElementById('p-profil-sustur');
      if (su) su.addEventListener('click', function () {
        cagir('grupSustur', { a: gid, b: uid, dk: 15 }).then(function (x) {
          toast(x.ok ? (x.mesaj || 'Susturuldu') : (x.hata || 'Susturulamadı'));
          if (x.ok) profilPaneli(uid, gid);
        });
      });
      var sk = document.getElementById('p-profil-sustur-kaldir');
      if (sk) sk.addEventListener('click', function () {
        cagir('grupSusturKaldir', { a: gid, b: uid }).then(function (x) {
          toast(x.ok ? (x.mesaj || 'Susturma kaldırıldı') : (x.hata || 'Kaldırılamadı'));
          if (x.ok) profilPaneli(uid, gid);
        });
      });
      var at = document.getElementById('p-profil-at');
      if (at) at.addEventListener('click', function () {
        cagir('grupUyeAt', { a: gid, b: uid, ban: false }).then(function (x) {
          toast(x.ok ? (x.mesaj || 'Gruptan atıldı') : (x.hata || 'Atılamadı'));
          if (x.ok) { panelKapat(); yukleAna(); }
        });
      });
      var bn = document.getElementById('p-profil-ban');
      if (bn) bn.addEventListener('click', function () {
        cagir('grupUyeBanla', { a: gid, b: uid }).then(function (x) {
          toast(x.ok ? (x.mesaj || 'Yasaklandı') : (x.hata || 'Yasaklanamadı'));
          if (x.ok) { panelKapat(); yukleAna(); }
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
  }

  // ---------------------------------------------------------------- kanal izinleri (yönetici)
  function izinYazi(kim, liste) {
    if (kim === 'yonetici') return 'yalnız yönetici';
    if (kim === 'secili') {
      if (!liste || !liste.length) return 'seçili üye yok';
      return liste.map(function (u) {
        var k = S.kisiler.filter(function (x) { return x.uid === u; })[0];
        return k ? (k.nick || k.kullanici) : u;
      }).join(', ');
    }
    return 'herkes';
  }

  // ---- gruba katılmak isteyenler (yönetici onayı / reddi) ----
  function grupKatilPaneli(gid) {
    cagir('grupKatilIstekleri', { a: gid }).then(function (r) {
      if (!r.ok) return toast(r.hata || 'İstekler alınamadı');
      if (!r.benKurucu) {
        panel('<h3>Gruba katılmak isteyenler</h3><div class="ipucu">Katılma isteklerini yalnız grubu ' +
          'kuran (yönetici) onaylayabilir ya da reddedebilir.</div>' +
          '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
        document.getElementById('p-kapat').addEventListener('click', panelKapat);
        return;
      }
      var liste = r.liste || [];
      var h = '<h3>Gruba katılmak isteyenler (' + liste.length + ')</h3>';
      if (!liste.length) h += '<div class="ipucu">Şu an bekleyen istek yok. Birisi QR ya da davet koduna ' +
        'başvurunca burada görünür; sen onaylayınca gruba katılır.</div>';
      liste.forEach(function (k) {
        h += '<div class="satir">' +
          '<div class="avatar kucuk" style="background:' + renk(k.uid) + '">' +
          kacis(bas(k.nick || k.uid)) + '</div>' +
          '<div class="satir-orta"><div class="satir-ad">' + kacis(k.nick || k.uid) + '</div>' +
          '<div class="satir-alt">' + kacis(k.kullanici || k.uid) + ' · ' + tarihSaat(k.ts) + '</div></div>' +
          '<span class="uye-dgm">' +
          '<button class="mini vurgulu" data-kabul="' + kacis(k.uid) + '">Onayla</button>' +
          '<button class="mini tehlike" data-reddet="' + kacis(k.uid) + '">Reddet</button></span></div>';
      });
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
      panel(h);
      $$('#panel [data-kabul]').forEach(function (el) {
        el.addEventListener('click', function () {
          var uid = el.getAttribute('data-kabul');
          cagir('grupKatilOnayla', { a: gid, b: uid }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Onaylandı') : (x.hata || 'Onaylanamadı'));
            if (x.ok) grupKatilPaneli(gid);
          });
        });
      });
      $$('#panel [data-reddet]').forEach(function (el) {
        el.addEventListener('click', function () {
          var uid = el.getAttribute('data-reddet');
          cagir('grupKatilReddet', { a: gid, b: uid }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Reddedildi') : (x.hata || 'Reddedilemedi'));
            if (x.ok) grupKatilPaneli(gid);
          });
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
  }

  function kanalIzinPaneli(gid) {
    Promise.all([cagir('kanallar', { a: gid }), cagir('grupUyeler', { a: gid })]).then(function (rr) {
      var kl = (rr[0] && rr[0].liste) || [];
      var uy = rr[1] || {};
      if (!uy.benKurucu) {
        panel('<h3>Kanal izinleri</h3><div class="ipucu">Kanal izinlerini yalnızca grubu kuran ' +
          '(yönetici) değiştirebilir.</div><div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
        document.getElementById('p-kapat').addEventListener('click', panelKapat);
        return;
      }
      var h = '<h3>Kanal izinleri</h3><div class="ipucu">Her kanal için kimlerin görebileceğini ve ' +
        'kimlerin yazabileceğini sen belirle. Değişiklikler gruptaki herkese uygulanır.</div>';
      kl.forEach(function (k, i) {
        var kid = (k.ad === 'genel') ? '' : k.id;
        h += '<div class="satir" data-izin-kanal="' + kacis(kid) + '" id="p-izin-' + i + '">' +
          '<div class="satir-orta"><div class="satir-ad">' + (k.ust ? '↳ ' : '# ') + kacis(k.ad) + '</div>' +
          '<div class="satir-alt">Gören: ' + kacis(izinYazi(k.g, k.gc)) + ' · Yazan: ' +
          kacis(izinYazi(k.y, k.yc)) + '</div></div>' +
          (k.ad === 'genel' ? '' : '<button class="mini" id="p-ksil-' + i + '" title="Kanalı sil">🗑</button>') +
          '<button class="mini vurgulu">Düzenle</button></div>';
      });
      if (!kl.length) h += '<div class="ipucu">Görünen kanal yok.</div>';
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
      panel(h);
      kl.forEach(function (k, i) {
        var el = document.getElementById('p-izin-' + i);
        if (!el) return;
        el.addEventListener('click', function () {
          var kid = (k.ad === 'genel') ? '' : k.id;
          kanalIzinDuzenle(gid, kid, k.ad, kl, uy);
        });
        var sb = document.getElementById('p-ksil-' + i);
        if (sb) sb.addEventListener('click', function (ev) {
          if (ev && ev.stopPropagation) ev.stopPropagation();
          kanalSilOnay(gid, k.id, k.ad, !!k.ust);
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
  }

  function kanalIzinDuzenle(gid, kid, ad, kl, uy) {
    var mev = kl.filter(function (x) { return ((x.ad === 'genel') ? '' : x.id) === kid; })[0] || {};
    var durum = {
      g: mev.g || 'herkes', y: mev.y || 'herkes',
      gc: (mev.gc || []).slice(), yc: (mev.yc || []).slice()
    };
    var uyeler = (uy.uyeler || []).filter(function (u) { return u && u !== S.uid; });
    function uad(u) {
      var l = (uy.liste || []).filter(function (x) { return x.uid === u; })[0];
      return l ? (l.nick || u) : u;
    }
    function secenek(alan, etiket, aciklama, secId) {
      var h = '<label>' + etiket + '</label>' +
        '<div class="yasli-secim" id="' + secId + '">';
      [['herkes', 'Herkes'], ['yonetici', 'Sadece yönetici'], ['secili', 'Seçili üyeler']].forEach(function (s) {
        h += '<button class="mini' + (durum[alan] === s[0] ? ' vurgulu' : '') +
          '" data-secim="' + alan + '" data-deger="' + s[0] + '">' + s[1] + '</button>';
      });
      h += '</div>';
      h += '<div class="uye-secim' + (durum[alan] === 'secili' ? '' : ' gizli') + '" id="' + secId + '-liste">';
      uyeler.forEach(function (u) {
        var sec = (durum[alan + 'c'] || []).indexOf(u) >= 0;
        h += '<label class="secim' + (sec ? ' secilmis' : '') + '">' +
          '<input type="checkbox" data-uye="' + alan + '" value="' + kacis(u) + '"' +
          (sec ? ' checked' : '') + '>' +
          '<div class="avatar kucuk" style="background:' + renk(u) + '">' +
          kacis(bas(uad(u))) + '</div>' +
          '<div style="flex:1">' + kacis(uad(u)) + '</div></label>';
      });
      if (!uyeler.length) h += '<div class="ipucu">Bu grupta başka üye yok.</div>';
      return h + '</div>' + (aciklama ? '<div class="ipucu">' + aciklama + '</div>' : '');
    }
    function ciz() {
      panel('<h3># ' + kacis(ad) + ' · kanal izinleri</h3>' +
        secenek('g', 'Bu kanalı kimler görebilir?', '', 'p-izin-sec-g') +
        secenek('y', 'Bu kanala kimler yazabilir?', 'Yönetici (grubu kuran) her zaman görür ve yazar.',
          'p-izin-sec-y') +
        '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
        '<button class="birincil" id="p-izin-kaydet">Kaydet</button></div>');

      function secimBagla(secId, alan) {
        var kap = document.getElementById(secId);
        if (!kap) return;
        kap.addEventListener('click', function (ev) {
          var b = ev.target && ev.target.getAttribute ? ev.target : null;
          var selv = null;
          if (b && b.getAttribute && b.getAttribute('data-secim')) {
            selv = b.getAttribute('data-deger');
          }
          if (!selv && b && b.getAttribute) selv = b.getAttribute('data-deger');
          if (!selv) return;
          durum[alan] = selv;
          ciz();
        });
      }
      secimBagla('p-izin-sec-g', 'g');
      secimBagla('p-izin-sec-y', 'y');

      $$('#panel [data-uye]').forEach(function (c) {
        c.addEventListener('change', function () {
          var alan = c.getAttribute('data-uye');
          var arr = durum[alan + 'c'];
          var i = arr.indexOf(c.value);
          if (c.checked && i < 0) arr.push(c.value);
          if (!c.checked && i >= 0) arr.splice(i, 1);
        });
      });
      document.getElementById('p-iptal').addEventListener('click', function () { kanalIzinPaneli(gid); });
      document.getElementById('p-izin-kaydet').addEventListener('click', function () {
        cagir('kanalIzinAyarla', {
          a: gid, b: kid, c: durum.g, y: durum.y, gc: durum.gc, yc: durum.yc
        }).then(function (x) {
          toast(x.ok ? (x.mesaj || 'Kanal izinleri kaydedildi') : (x.hata || 'Kaydedilemedi'));
          if (x.ok) {
            delete S.kanalOnbellek[gid];
            kanallariYukle(gid, function () { cizYan(); });
            kanalIzinPaneli(gid);
          }
        });
      });
    }
    ciz();
  }

  function uyePaneli(grupId) {
    var gid = grupId || S.sohbet;
    cagir('grupUyeler', { a: gid }).then(function (r) {
      if (!r.ok) return toast(r.hata || 'Üyeler alınamadı');
      var liste = r.liste || [];
      var uyeSet = {};
      (r.uyeler || []).forEach(function (u) { uyeSet[u] = true; });
      var h = '<h3>Üyeler (' + (r.sayi || liste.length) + ')</h3>';
      if (r.benKurucu) h += '<div class="ipucu">Bu grubu sen kurdun: üyeleri susturabilir, atabilir ya da ' +
        'yasaklayabilirsin. Addan profile bakabilirsin.</div>';
      if (r.benSusturuldu) h += '<div class="ipucu" style="color:#FFB3AE">Susturuldun: ' +
        Math.ceil(r.benSusturuldu / 60) + ' dk boyunca mesaj yazamazsın.</div>';
      liste.forEach(function (m) {
        var yonet = '';
        if (r.benKurucu && !m.ben && m.durum === 'üye') {
          yonet = '<span class="uye-dgm">' +
            (m.susturma
              ? '<button class="mini" data-sustur-kaldir="' + kacis(m.uid) + '">Aç</button>'
              : '<button class="mini" data-sustur="' + kacis(m.uid) + '">🔇</button>') +
            '<button class="mini" data-at="' + kacis(m.uid) + '">At</button>' +
            '<button class="mini tehlike" data-ban="' + kacis(m.uid) + '">Ban</button></span>';
        }
        if (r.benKurucu && !m.ben && m.durum === 'davet gönderildi') {
          yonet = '<span class="uye-dgm"><button class="mini" data-davet-geri="' + kacis(m.uid) +
            '">↩️ Geri al</button></span>';
        }
        h += '<div class="satir">' +
          '<div class="avatar kucuk" style="background:' + renk(m.uid) + '">' +
          kacis(bas(m.nick || m.uid)) + '</div>' +
          '<div class="satir-orta" id="p-uye-' + kacis(m.uid) + '" data-profil="' + kacis(m.uid) + '">' +
          '<div class="satir-ad">' + kacis(m.nick || m.uid) +
          (m.ben ? ' <span class="etiket">sen</span>' : '') + '</div>' +
          '<div class="satir-alt">' + kacis(m.uid) + ' · ' + kacis(m.durum || '') +
          (m.susturma ? ' · 🔇 ' + Math.ceil(m.susturma / 60) + ' dk' : '') + '</div></div>' +
          (m.cevrimici && !m.ben ? '<span class="nokta acik"></span>' : '') + yonet + '</div>';
      });
      if (r.benKurucu) {
        h += '<label style="margin-top:14px">Gruba üye ekle. Kişiye dokun: profil açılır; davet için ＋ Davet düğmesine bas.</label>';
      } else {
        h += '<label style="margin-top:14px">Gruba üye ekle (yalnız grup yöneticisi davet gönderebilir)</label>';
      }
      var aday = S.kisiler.filter(function (k) {
        return Number(k.onay) === 1 && !uyeSet[k.uid] && k.uid !== S.uid;
      });
      if (!aday.length) {
        h += '<div class="ipucu">Eklenebilecek kişi yok — tüm kişiler ya grupta ya da henüz davet bekliyor.</div>';
      }
      aday.forEach(function (k) {
        h += '<div class="satir" data-ekle-profil="' + kacis(k.uid) + '">' +
          '<div class="avatar kucuk" style="background:' + renk(k.uid) + '">' +
          kacis(bas(k.nick || k.kullanici)) + '</div>' +
          '<div class="satir-orta"><div class="satir-ad">' + kacis(k.nick || k.kullanici) + '</div>' +
          '<div class="satir-alt">' + kacis(k.uid) + '</div></div>' +
          (r.benKurucu ? '<button class="mini vurgulu" data-ekle="' + kacis(k.uid) + '">＋ Davet</button>' : '') +
          '</div>';
      });
      h += '<div class="satir" id="p-kodlu"><div class="satir-orta">' +
        '<div class="satir-ad">Davet koduyla üye ekle</div>' +
        '<div class="satir-alt">Kodu yapıştır: kişi eklenir + grup daveti gider</div></div></div>';
      h += '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>';
      panel(h);
      // DİKKAT: dinleyiciler panel(h)'dan SONRA bağlanmalı — önce bağlanırsa DOM henüz çizilmediği
      // için getElementById null döner ve tıklamalar hiç çalışmaz (2.3.1'de üye profili + 🔇 bozuktu).
      liste.forEach(function (m) {
        if (m.ben) return;
        var el = document.getElementById('p-uye-' + m.uid);
        if (el) el.addEventListener('click', function () { profilPaneli(m.uid, gid); });
      });
      $$('#panel [data-sustur]').forEach(function (el) {
        el.addEventListener('click', function (ev) {
          ev = ev || {};
          if (ev.stopPropagation) ev.stopPropagation();
          var uid = el.getAttribute('data-sustur');
          cagir('grupSustur', { a: gid, b: uid, dk: 15 }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Susturuldu') : (x.hata || 'Susturulamadı'));
            if (x.ok) uyePaneli(gid);
          });
        });
      });
      $$('#panel [data-sustur-kaldir]').forEach(function (el) {
        el.addEventListener('click', function (ev) {
          ev = ev || {};
          if (ev.stopPropagation) ev.stopPropagation();
          var uid = el.getAttribute('data-sustur-kaldir');
          cagir('grupSusturKaldir', { a: gid, b: uid }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Susturma kaldırıldı') : (x.hata || 'Kaldırılamadı'));
            if (x.ok) uyePaneli(gid);
          });
        });
      });
      $$('#panel [data-ekle-profil]').forEach(function (el) {
        el.addEventListener('click', function () {
          profilPaneli(el.getAttribute('data-ekle-profil'), gid);
        });
      });
      $$('#panel [data-ekle]').forEach(function (el) {
        el.addEventListener('click', function (ev) {
          if (ev && ev.stopPropagation) ev.stopPropagation();
          var uid = el.getAttribute('data-ekle');
          cagir('grupUyeDavet', { a: gid, b: uid }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Davet gönderildi') : (x.hata || 'Gönderilemedi'));
            if (x.ok) uyePaneli(gid);
          });
        });
      });
      $$('#panel [data-davet-geri]').forEach(function (el) {
        el.addEventListener('click', function (ev) {
          if (ev && ev.stopPropagation) ev.stopPropagation();
          var uid = el.getAttribute('data-davet-geri');
          cagir('grupDavetGeriAl', { a: gid, b: uid }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Davet geri alındı') : (x.hata || 'Geri alınamadı'));
            if (x.ok) uyePaneli(gid);
          });
        });
      });
      $$('#panel [data-at]').forEach(function (el) {
        el.addEventListener('click', function (ev) {
          ev = ev || {};
          if (ev.stopPropagation) ev.stopPropagation();
          var uid = el.getAttribute('data-at');
          cagir('grupUyeAt', { a: gid, b: uid, ban: false }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Gruptan atıldı') : (x.hata || 'Atılamadı'));
            if (x.ok) uyePaneli(gid);
          });
        });
      });
      $$('#panel [data-ban]').forEach(function (el) {
        el.addEventListener('click', function (ev) {
          ev = ev || {};
          if (ev.stopPropagation) ev.stopPropagation();
          var uid = el.getAttribute('data-ban');
          cagir('grupUyeBanla', { a: gid, b: uid }).then(function (x) {
            toast(x.ok ? (x.mesaj || 'Yasaklandı') : (x.hata || 'Yasaklanamadı'));
            if (x.ok) uyePaneli(gid);
          });
        });
      });
      document.getElementById('p-kodlu').addEventListener('click', function () {
        panel('<h3>Davet koduyla üye ekle</h3>' +
          '<div class="ipucu">Kişinin davet kodunu yapıştır. Kişi eklenir ve gruba davet gönderilir ' +
          '(önce mesaj isteğini kabul etmesi gerekir).</div>' +
          '<textarea class="kod" id="p-kod" placeholder="MHR2…"></textarea>' +
          '<div class="dugme-satir"><button id="p-iptal">İptal</button>' +
          '<button class="birincil" id="p-ekle2">Ekle ve davet et</button></div>');
        document.getElementById('p-iptal').addEventListener('click', panelKapat);
        document.getElementById('p-ekle2').addEventListener('click', function () {
          var kod = (document.getElementById('p-kod').value || '').trim();
          if (!kod) return toast('Kod boş');
          cagir('grupDavetKodla', { a: gid, b: kod }).then(function (x) {
            if (!x.ok) return toast(x.hata || 'Eklenemedi');
            panelKapat();
            toast(x.mesaj || 'Grup daveti gönderildi');
            yukleAna();
          });
        });
      });
      document.getElementById('p-kapat').addEventListener('click', panelKapat);
    });
  }

  // sunucu rayı düğmeleri
  (function () {
    var dm = document.getElementById('ray-dm');
    if (dm) dm.addEventListener('click', function () {
      gorunum = 'dm';
      cizRay();
      cizYan();
    });
    var se = document.getElementById('ray-sunucu-ekle');
    if (se) se.addEventListener('click', grupPaneli);
    var rk = document.getElementById('ray-kisiler');
    if (rk) rk.addEventListener('click', kisilerPaneli);
    var rd = document.getElementById('ray-davet');
    if (rd) rd.addEventListener('click', function () { davetEklePaneli(); });
    var ra = document.getElementById('ray-ayar');
    if (ra) ra.addEventListener('click', function () {
      if (ayarlarAcikMi()) ayarlariKapat(); else ayarlariAc();
    });
    var beni = document.querySelector('.fx-ben');
    if (beni) beni.addEventListener('click', function (ev) {
      if (ev.target && ev.target.id === 'ray-ayar') return;
      if (ayarlarAcikMi()) ayarlariKapat(); else ayarlariAc();
    });
  })();

  // üst menü
  $('#btn-ust-menu').addEventListener('click', function () {
    panel('<h3>Menü</h3>' +
      '<div class="ipucu">Kimlik: <b>' + kacis(S.uid) + '</b></div>' +
      '<div class="satir" id="p-davet"><div class="satir-orta"><div class="satir-ad">Davet kodum</div>' +
      '<div class="satir-alt">Kopyala ve paylaş</div></div></div>' +
      '<div class="satir" id="p-davet-ekle"><div class="satir-orta">' +
      '<div class="satir-ad">Kişi ekle</div>' +
      '<div class="satir-alt">Davet kodu yapıştır; mesaj isteği gönderilir</div></div></div>' +
      '<div class="satir" id="p-ayar"><div class="satir-orta"><div class="satir-ad">Ayarlar</div>' +
      '<div class="satir-alt">Güvenlik, veri, hesap</div></div></div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    $('#p-kapat').addEventListener('click', panelKapat);
    $('#p-davet').addEventListener('click', function () {
      panel('<h3>Davet kodum</h3><div class="ipucu">Bu kodu güvendiğin kişiye gönder.</div>' +
        '<div class="kod">' + kacis(S.davet) + '</div>' +
        '<div class="dugme-satir"><button id="p-kopyala">Kopyala</button>' +
        '<button class="birincil" id="p-kapat">Tamam</button></div>');
      $('#p-kopyala').addEventListener('click', function () { kopyala(S.davet); });
      $('#p-kapat').addEventListener('click', panelKapat);
    });
    $('#p-davet-ekle').addEventListener('click', davetEklePaneli);
    $('#p-ayar').addEventListener('click', function () {
      panelKapat();
      ekranGoster('ana');
      ayarlariAc();
    });
  });

  // ------------------------------------------------------------------ arama katmanı
  function aramaCiz(a) {
    S.arama = a || { durum: 'yok' };
    var kat = $('#arama-katman');
    var cubuk0 = document.getElementById('arama-cubugu');
    if (!a || a.durum === 'yok' || a.durum === 'bitti') {
      kat.classList.add('gizli');
      kat.classList.remove('gelen');
      kat.classList.remove('giden');
      document.documentElement.classList.remove('video-arama');
      if (cubuk0) cubuk0.classList.add('gizli');
      S.aramaKucuk = false;
      if (a && a.durum === 'bitti' && a.mesaj) toast(a.mesaj);
      return;
    }
    if (a.durum === 'gelen' || a.durum === 'giden') S.aramaKucuk = false;
    kat.classList.remove('gizli');
    kat.classList.toggle('gelen', a.durum === 'gelen');
    kat.classList.toggle('giden', a.durum === 'giden');
    // Görüntülü arama bağlandı: HTML zemini saydam olur, alttaki yerel video katmanı görünür
    // (uzak taraf büyük ekran, kendi kameramız sağ üstte küçük pencere).
    document.documentElement.classList.toggle('video-arama', a.durum === 'bagli' && !!a.video);
    // Küçültülmüş arama: ekran gizlenir, üstte ince bir çubuk kalır (uygulamada dolaşılabilir)
    var kucultF = document.getElementById('btn-kucult');
    if (kucultF) kucultF.classList.toggle('gizli', a.durum !== 'bagli');
    if (a.durum === 'bagli' && S.aramaKucuk) {
      kat.classList.add('gizli');
      document.documentElement.classList.remove('video-arama');
      if (cubuk0) {
        var bs = Number(a.sure) || 0;
        var m0 = document.getElementById('arama-cubugu-metin');
        if (m0) m0.textContent = '📞 ' + (a.nick || a.uid || '') + ' · ' +
          ('0' + Math.floor(bs / 60)).slice(-2) + ':' + ('0' + (bs % 60)).slice(-2);
        cubuk0.classList.remove('gizli');
      }
      return;
    }
    if (cubuk0) cubuk0.classList.add('gizli');
    var ad = a.nick || a.uid || '';
    $('#arama-avatar').textContent = bas(ad);
    $('#arama-avatar').style.background = renk(a.uid || ad);
    $('#arama-ad').textContent = ad;
    var d = 'bağlanıyor…';
    if (a.durum === 'giden') d = a.video ? 'Görüntülü arıyor…' : 'Çalıyor…';
    if (a.durum === 'gelen') d = a.video ? 'Gelen görüntülü arama' : 'Gelen arama';
    if (a.durum === 'bagli') {
      var s = Number(a.sure) || 0;
      d = ('0' + Math.floor(s / 60)).slice(-2) + ':' + ('0' + (s % 60)).slice(-2);
      if (a.mesaj) d += ' · ' + a.mesaj;
    }
    $('#arama-durum').textContent = d;
    $('#arama-not').textContent = a.video
      ? 'Uçtan uca şifreli · görüntü + ses'
      : 'Uçtan uca şifreli · eşten eşe';
    // Durum her zaman sunucudan (Java) gelir: yeni arama başlarken eski "Sessiz" kalmaz.
    if (typeof a.mikrofon === 'boolean') S.mikrofonKapali = !a.mikrofon;
    if (typeof a.kamera === 'boolean') S.kameraAcik = a.kamera;
    if (typeof a.hoparlor === 'boolean') S.hoparlor = a.hoparlor;
    $('#btn-kamera').classList.toggle('gizli', !a.video);
    $('#btn-kamera').classList.toggle('secili', !!S.kameraAcik);
    $('#btn-kamera').innerHTML = S.kameraAcik ? '📹<span>Kamera</span>' : '📷<span>Kapalı</span>';
    $('#btn-sessiz').classList.toggle('secili', !!S.mikrofonKapali);
    $('#btn-sessiz').innerHTML = S.mikrofonKapali ? '🔇<span>Sessiz</span>' : '🎙<span>Mikrofon</span>';
    $('#btn-hoparlor').classList.toggle('secili', !!S.hoparlor);
    $('#btn-hoparlor').innerHTML = S.hoparlor ? '🔊<span>Hoparlör</span>' : '📞<span>Kulaklık</span>';
  }

  /** Kabul: izin eksikse istenir, sonra tekrar denenir. Red yalnız kullanıcı reddederse. */
  function aramaKabul() {
    var v = !!(S.arama && S.arama.video);
    cagir('aramaYanitla', { kabul: true }).then(function (r) {
      if (r.ok) {
        S.arama.durum = 'bagli';
        aramaCiz(S.arama);
        return;
      }
      if (r.hata === 'MIKROFON_IZNI' || r.hata === 'KAMERA_IZNI') {
        toast('İzin isteniyor…');
        cagir('aramaIzinIste', { video: v }).then(function () {
          setTimeout(function () {
            cagir('aramaYanitla', { kabul: true }).then(function (r2) {
              if (r2.ok) {
                S.arama.durum = 'bagli';
                aramaCiz(S.arama);
              } else {
                toast(r2.hata === 'MIKROFON_IZNI' ? 'Mikrofon izni verilmedi'
                  : (r2.hata || 'Kabul edilemedi'));
              }
            });
          }, 700);
        });
        return;
      }
      toast(r.hata || 'Kabul edilemedi');
    });
  }

  var kucultBtn = document.getElementById('btn-kucult');
  if (kucultBtn) kucultBtn.addEventListener('click', function () {
    if (!S.arama || S.arama.durum !== 'bagli') return;
    S.aramaKucuk = true;
    aramaCiz(S.arama);
    toast('Arama küçültüldü — üstteki çubuktan geri dönebilirsin');
  });
  var barDon = document.getElementById('btn-bar-don');
  if (barDon) barDon.addEventListener('click', function () {
    S.aramaKucuk = false;
    if (S.arama) aramaCiz(S.arama);
  });
  var barKapat = document.getElementById('btn-bar-kapat');
  if (barKapat) barKapat.addEventListener('click', function () {
    cagir('aramaBitir').then(function () { S.aramaKucuk = false; aramaCiz({ durum: 'yok' }); });
  });
  $('#btn-kapat').addEventListener('click', function () {
    cagir('aramaBitir').then(function () { S.aramaKucuk = false; aramaCiz({ durum: 'yok' }); });
  });
  $('#btn-reddet').addEventListener('click', function () {
    if (S.arama && S.arama.durum === 'gelen') {
      cagir('aramaYanitla', { kabul: false }).then(function () { aramaCiz({ durum: 'yok' }); });
    } else {
      cagir('aramaBitir').then(function () { aramaCiz({ durum: 'yok' }); });
    }
  });
  $('#btn-yanitla').addEventListener('click', function () {
    if (S.arama && S.arama.durum === 'gelen') aramaKabul();
  });
  $('#btn-sessiz').addEventListener('click', function () {
    if (!S.arama || S.arama.durum === 'yok') return;
    S.mikrofonKapali = !S.mikrofonKapali;
    cagir('mikrofon', { acik: !S.mikrofonKapali });
    this.classList.toggle('secili', S.mikrofonKapali);
    this.innerHTML = S.mikrofonKapali ? '🔇<span>Sessiz</span>' : '🎙<span>Mikrofon</span>';
  });
  $('#btn-kamera').addEventListener('click', function () {
    if (!S.arama || S.arama.durum === 'yok') return;
    S.kameraAcik = !S.kameraAcik;
    cagir('kamera', { acik: S.kameraAcik });
    this.classList.toggle('secili', S.kameraAcik);
    this.innerHTML = S.kameraAcik ? '📹<span>Kamera</span>' : '📷<span>Kapalı</span>';
  });
  $('#btn-hoparlor').addEventListener('click', function () {
    if (!S.arama || S.arama.durum === 'yok') return;
    S.hoparlor = !S.hoparlor;
    cagir('hoparlor', { acik: S.hoparlor });
    this.classList.toggle('secili', S.hoparlor);
    this.innerHTML = S.hoparlor ? '🔊<span>Hoparlör</span>' : '📞<span>Kulaklık</span>';
  });

  // ------------------------------------------------------------------ olaylar
  window.__olay = function (paket) {
    if (!paket || !paket.olay) return;
    var o = paket.olay, v = paket.veri;
    if (o === 'giris') {
      if (v && v.acik) girisSonrasi(v);
    } else if (o === 'kilit') {
      ekranGoster('giris');
    } else if (o === 'yenile') {
      if (!$('#ekran-ana').classList.contains('gizli')) yukleAna().then(function () { sohbetYoksaKapat(); });
      // Yan sütundaki kanal okunmamış rozetlerini de tazele
      if (gorunum && gorunum !== 'dm' && S.kanalOnbellek) {
        kanallariYukle(gorunum, function () {
          if (gorunum === 'dm') return;
          var kl = S.kanalOnbellek[gorunum] || [];
          // Açık kanal yönetici tarafından silindiyse genel kanala dön
          if (S.sohbet === gorunum && S.kanal &&
              !kl.some(function (x) { return x.id === S.kanal; })) {
            sohbetAc(gorunum, '');
            return;
          }
          cizYan();
        });
      }
    } else if (o === 'mesaj') {
      if (v && v.sohbet === S.sohbet && (v.kanal || '') === (S.kanal || '')) {
        var varMi = false;
        for (var i = 0; i < S.mesajlar.length; i++) if (S.mesajlar[i].id === v.id) varMi = true;
        if (!varMi) {
          // Aynı mesajın geçici (tmp…) kopyası varsa onunla değiştir (çift görünmesin)
          var tmpIdx = -1;
          for (var k = 0; k < S.mesajlar.length; k++) {
            var e = S.mesajlar[k];
            if (String(e.id).indexOf('tmp') !== 0) continue;
            if (v.dosya && e.dosya === v.dosya) { tmpIdx = k; break; }
            if ((v.tur || 'metin') === 'metin' && !v.dosya && (e.tur || 'metin') === 'metin' &&
                e.govde === v.govde && Math.abs(Number(e.ts) - Number(v.ts)) < 60000) { tmpIdx = k; break; }
          }
          if (tmpIdx >= 0) S.mesajlar[tmpIdx] = v;
          else S.mesajlar.push(v);
          cizMesajlar();
          altaKaydir();
        }
      }
      if (!$('#ekran-ana').classList.contains('gizli')) yukleAna();
      if (v && v.yon === 'gelen' && v.sohbet === S.sohbet) {
        cagir('okundu', { a: S.sohbet, b: S.kanal });
        cagir('kanallar', { a: S.sohbet }).then(function (r2) {
          if (r2 && r2.ok) { S.kanalOnbellek[S.sohbet] = r2.liste || []; if (gorunum === S.sohbet) cizYan(); }
        });
      }
      // Grup kanal/dal sayaçları ANINDA güncellenir (grup simgesindeki sayı gibi)
      if (v && v.yon === 'gelen' && String(v.sohbet || '').substring(0, 2) === 'g_') {
        var gidM = v.sohbet;
        var acikKanalM = (S.sohbet === gidM && (S.kanal || '') === (v.kanal || ''));
        if (!acikKanalM) {
          kanalSayisiArtir(gidM, v.kanal);
          if (gorunum === gidM) cizYan();
        }
        kanallariYukle(gidM, function () { if (gorunum === gidM) cizYan(); });
      }
    } else if (o === 'mesajSil') {
      if (v && v.sohbet === S.sohbet) {
        var iSil = -1;
        for (var si = 0; si < S.mesajlar.length; si++) if (S.mesajlar[si].id === v.id) iSil = si;
        if (iSil >= 0) { mesajlariYukle(false); }
      }
      if (!$('#ekran-ana').classList.contains('gizli')) yukleAna();
    } else if (o === 'tepki') {
      var mm = mesajBul(v && v.id);
      if (mm) {
        mm.tepki = mm.tepki || [];
        mm.tepki = mm.tepki.filter(function (t) { return t.uid !== v.uid; });
        if (v.emoji) mm.tepki.push({ uid: v.uid, emoji: v.emoji });
        cizMesajlar();
      }
    } else if (o === 'yedek') {
      toast((v && v.mesaj) || (v && v.hata) || 'Yedek işlemi tamamlandı');
      if (v && v.ok && S.oto === false) { /* geri yükleme sonrası giriş gerekir */ }
    } else if (o === 'dosyaSecildi') {
      if (v && v.id) {
        S.bekleyenDosya = v;
        bekleyenDosyaCiz();
        toast('Dosya hazır — istersen yazı ekle, sonra gönder');
      }
    } else if (o === 'mesajDuzenle') {
      mesajlariYukle(false);
    } else if (o === 'grupKatildi') {
      if (v && v.gid) {
        toast('Gruba katıldın');
        yukleAna().then(function () { sohbetAc(v.gid, ''); });
      }
    } else if (o === 'grupKatilIstek') {
      toast((v && v.nick ? v.nick : 'Bir kişi') + ' gruba katılmak istiyor');
      yukleAna();
    } else if (o === 'mesajDurum') {
      for (var j = 0; j < S.mesajlar.length; j++) {
        if (S.mesajlar[j].id === v.id) {
          S.mesajlar[j].durum = v.durum;
          if (typeof v.okuyan !== 'undefined') S.mesajlar[j].okuyanSayi = Number(v.okuyan) || 0;
          if (typeof v.hedef !== 'undefined') S.mesajlar[j].hedef = Number(v.hedef) || 1;
          cizMesajlar();
        }
      }
    } else if (o === 'okunduHepsi') {
      mesajlariYukle(false);
    } else if (o === 'durum') {
      if (Array.isArray(v)) {
        S.cevrimici = {};
        v.forEach(function (x) { S.cevrimici[x.uid] = !!x.cevrimici; });
      }
      guncelleSohbetDurum();
      cizUst();
    } else if (o === 'yaziyor') {
      if (v && v.sohbet === S.sohbet) {
        var y = $('#yaziyor');
        y.textContent = (v.nick || '') + ' yazıyor…';
        y.classList.toggle('gizli', !v.on);
        if (v.on) { clearTimeout(S.yazZaman); S.yazZaman = setTimeout(function () { y.classList.add('gizli'); }, 4000); }
      }
    } else if (o === 'ilerleme') {
      if (v) {
        S.yuzdeler[v.dosya] = v.yuzde;
        cizMesajlar();
      }
    } else if (o === 'arama') {
      aramaCiz(v);
      if (v && v.durum === 'gelen') toast((v.nick || '') + ' arıyor');
    } else if (o === 'aramaEkran') {
      cagir('aramaDurum').then(function (r) {
        if (r && r.arama && r.arama.durum && r.arama.durum !== 'yok') aramaCiz(r.arama);
      });
    } else if (o === 'tor') {
      S.tor = v || {};
      S.tor.adres = (v && v.onion) ? (v.onion + ':' + ((S.agPort) || 47111)) : (v.adres || '');
      if (v && v.adres) S.tor.adres = v.adres;
      if (ayarlarAcikMi()) ayarlariCiz();
      yukleAna();
    } else if (o === 'istek') {
      toast(String(v || 'Yeni istek'));
      yukleAna();
    } else if (o === 'anahtarDegisti') {
      if (v && v.uid) {
        S.dogrulanan[v.uid] = false;
        S.anahtarUyari[v.uid] = true;
        if (S.sohbet === v.uid) guvenlikSeritCiz();
        toast((v.nick || 'Bir kişi') + ' kişisinin güvenlik anahtarı değişti!');
      }
    } else if (o === 'toast') {
      toast(String(v || ''));
    } else if (o === 'guncelleme') {
      if (v && v.durum === 'indiriliyor') {
        var gy = document.getElementById('gunc-yuzde');
        if (gy) gy.textContent = 'İndiriliyor… ' + (v.yuzde >= 0 ? v.yuzde + '%' : '');
        return;
      }
      if (v && v.ok === false && v.guncel === false) {
        S.guncelleme = v;
        guncellemeEkrani(v);
      } else if (v && v.ok) {
        S.guncelleme = v;
        if (v.guncel === false) guncellemeEkrani(v);
      }
    } else if (o === 'hata') {
      toast(String(v || 'Hata'));
    } else if (o === 'oda') {
      S.oda = v || {};
      if (v && v.durum === 'davet') {
        toast(v.mesaj || 'Sesli oda daveti');
        if (v.gid) sesliOdaPaneli(v.gid);
      } else if (v && v.mesaj) {
        toast(v.mesaj);
      }
    } else if (o === 'qr') {
      qrSeritKapat();
      cagir('qrDurdur');
      var qrMetin = String(v || '');
      if (grupKoduMu(qrMetin)) {
        // Grup QR'ı: onay beklemeden doğrudan katıl
        grubaKatilVeAc(qrMetin);
      } else {
        davetEklePaneli(qrMetin);
        toast('QR okundu — isteği onayla');
      }
    } else if (o === 'qrHata') {
      qrSeritKapat();
      toast(String(v || 'QR okunamadı'));
    } else if (o === 'izin') {
      var m = String(v || '');
      if (m.indexOf('qr-kamera-verildi') === 0) {
        if (qrBekliyor) {
          qrBekliyor = false;
          cagir('qrBaslat').then(function (r) {
            if (r && r.ok) qrSeritGoster();
            else toast((r && r.hata) || 'QR okuyucu açılamadı');
          });
        }
      } else if (m.indexOf('qr-kamera-yok') === 0) {
        qrBekliyor = false;
        toast('Kamera izni verilmedi');
      } else if (m.indexOf('mikrofon-verildi') === 0) {
        var videoIste = S.arama && S.arama.durum === 'gelen' ? !!S.arama.video : S.bekleyenVideo;
        if (S.arama && S.arama.durum === 'gelen') {
          aramaKabul();
        } else if (videoIste) {
          cagir('goruntuluArama', { a: S.sohbet }).then(function (r) {
            if (!r.ok) toast(r.hata || 'Arama başlatılamadı');
          });
        }
      } else {
        toast('Mikrofon izni verilmedi');
      }
    } else if (o === 'ac') {
      if (v && v.sohbet) sohbetAc(v.sohbet, '');
    }
  };

  // ------------------------------------------------------------------ geri tuşu
  window.__geri = function () {
    if (document.getElementById('qr-serit')) { cagir('qrDurdur'); qrSeritKapat(); return true; }
    if (ayarlarAcikMi()) { ayarlariKapat(); return true; }
    if (!$('#katman').classList.contains('gizli')) { panelKapat(); return true; }
    if (!$('#arama-katman').classList.contains('gizli')) {
      if (S.arama && S.arama.durum === 'bagli') {
        S.aramaKucuk = true;
        aramaCiz(S.arama);
        return true;
      }
      cagir('aramaBitir'); aramaCiz({ durum: 'yok' }); return true;
    }
    if (!$('#ekran-sohbet').classList.contains('gizli')) {
      ekranGoster('ana');
      S.sohbet = null;
      yukleAna();
      return true;
    }
    return false;
  };

  // ------------------------------------------------------------------ açılış
  // ---------------------------------------------------------------- tema & bilgi panelleri
  function temaUygula() {
    try {
      document.documentElement.classList.toggle('acik', S.tema === 'acik');
    } catch (e) {}
  }
  function yeniliklerPaneli() {
    var satirlar = [
      'YENİ (2.3): oturum başına geçici (ephemeral) anahtar — ileri gizlilik (forward secrecy)',
      'YENİ (2.3): kişinin güvenlik anahtarı değişirse uyarı + doğrulama sıfırlanır',
      'YENİ (2.3): güvenlik numarası doğrulanmamış birebir sohbette uyarı şeridi',
      'YENİ (2.3): şifreli çerçevelere ek doğrulama (AAD) — tür ve taraflara bağlı',
      'YENİ (2.3): yedek parolası 600.000 iterasyon (eski .mhrb yedekleri yine açılır)',
      'Şifreli yedek/geri yükleme (.mhrb; parola + AES-256-GCM)',
      'Mesaj silme: benden sil / herkesten sil ("Bu mesaj silindi")',
      'Çevrimdışıyken yazılan mesajlar kuyruğa girer, bağlanınca otomatik gider (⚠️)',
      'Yanıtla (alıntılı), tepki (emoji), iletme, sesli mesaj, GIF',
      'Sohbet içi arama, okunmamış ayırıcı, okunmamışa inen düğme',
      'Taslak (sohbetten çıkınca yarım yazı hatırlanır)',
      'Sessize al, sabitle, arşivle, kaybolan mesajlar (1 saat / 24 saat / 7 gün)',
      'Engelle (kişi), güvenlik numarası + "doğrulandı" işareti',
      'Gizlilik: okundu bilgisi, çevrimiçi görünme, bildirim metnini gizle, ekran koruması',
      'Tema (koyu/açık), yazı boyutu, depolama yönetimi',
      'Arama: simetrik NAT ise ses Tor üzerinden devam eder (düşük kalite)',
      'Arama istatistikleri (kbps), kulaklık/Bluetooth yönlendirme',
      'Medyayı kaydet/paylaş (Download/Mühür, sistem paylaşımı)',
      'Güncelleme artık tarayıcıdan: APK iner, sen kurarsın (viddown yöntemi)',
      'Kısa davet kodu (MHR2): aynı bilgi, yarı uzunlukta — QR daha kolay okunur',
      'Sinyal sürüm kapısı: karşı taraf eskiyse uyarı'
    ];
    panel('<h3>Mühür 2.3 — yenilikler</h3>' +
      '<div class="kod" style="white-space:pre-wrap;max-height:56vh;overflow:auto">• ' +
      kacis(satirlar.join('\n• ')) + '</div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }
  function yardimPaneli() {
    var satirlar = [
      'Hesap anahtarın TEK yedeğindir: kaybetme; başka yere kaydet.',
      'Ayarlar → Yedekleme ile şifreli yedek alabilirsin (.mhrb).',
      'Kişi ekleme: davet kodu ya da QR. Grup: MHRG1 kodu (yönetici onayı ile).',
      'Görüntülü arama birebirde olur; iki taraf da simetrik NAT ise ses Tor üzerinden devam eder.',
      'Play Protect "Zararlı uygulama engellendi" derse: küçük "Yine de yükleyin"e bas.',
      'Güncelleme: ekrandaki "APK indir" tarayıcıyı açar; inen APK dosyasına dokun.',
      'Bildirim gelmiyorsa: Ayarlar → bildirim izni + pil optimizasyonundan muaf tut.'
    ];
    panel('<h3>Yardım</h3>' +
      '<div class="kod" style="white-space:pre-wrap;max-height:56vh;overflow:auto">• ' +
      kacis(satirlar.join('\n• ')) + '</div>' +
      '<div class="dugme-satir"><button id="p-kapat">Kapat</button></div>');
    document.getElementById('p-kapat').addEventListener('click', panelKapat);
  }

  function girisEkrani(r) {
    ekranGoster('giris');
    if (r && r.kurulu) {
      var btn = document.querySelector('#giris-sekme button[data-sekme=mevcut]');
      if (btn) btn.click();
      if (r.hesapNo || r.kullanici) {
        var ip = $('#m-ipucu');
        if (ip) ip.innerHTML = 'Bu cihazdaki hesap: <b>' + kacis(r.hesapNo || r.kullanici) +
          '</b>. Aynı hesaba girmek için hesap anahtarını yaz; başka bir cihazdan gelen anahtar ' +
          'yeni bir hesap açar.';
      }
    }
  }

  function acilis() {
    secimKilitle();
    cagir('durum').then(function (r) {
      S.oto = !!(r && r.oto);
      if (r && r.acik) {
        girisSonrasi(r);
        return;
      }
      // Uygulama kapandığında oturum korunur: saklanan anahtarla sessiz giriş
      if (r && r.kurulu && r.oto) {
        cagir('otoGiris').then(function (r2) {
          if (r2 && r2.ok) girisSonrasi(r2);
          else girisEkrani(r);
        });
        return;
      }
      girisEkrani(r);
    });
    // arama durumu geri yüklemesi
    cagir('aramaDurum').then(function (r) {
      if (r && r.arama && r.arama.durum && r.arama.durum !== 'yok') aramaCiz(r.arama);
    });
    // tema / yazı boyutu / ekran koruma (cihazda saklı)
    try {
      var tm = localStorage.getItem('tema');
      if (tm) S.tema = tm;
      var yb = localStorage.getItem('yaziBoyut');
      if (yb) S.yaziBoyut = yb;
      if (localStorage.getItem('ekranKoruma') === '1') {
        S.ekranKoruma = true;
        cagir('ekranKoruma', { on: true });
      }
    } catch (e) {}
    temaUygula();
    cagir('yaziBoyut', { a: Number(S.yaziBoyut) || 100 });
    // hafif döngü: ana ekranda listeleri tazele
    setInterval(function () {
      if (!$('#ekran-ana').classList.contains('gizli') && S.hazir) {
        cagir('kisiler').then(function (r) {
          if (!r || !r.liste) return;
          S.kisiler = r.liste;
          S.esler = r.esler || S.esler;
          S.cevrimici = r.cevrimici || S.cevrimici;
          cizUst();
        });
      }
      if (S.arama && S.arama.durum === 'bagli') {
        S.arama.sure = (S.arama.sure || 0) + 4;
        var d = ('0' + Math.floor(S.arama.sure / 60)).slice(-2) + ':' +
          ('0' + (S.arama.sure % 60)).slice(-2);
        if (S.arama.mesaj) d += ' · ' + S.arama.mesaj;
        var durEl = document.getElementById('arama-durum');
        if (durEl) durEl.textContent = d;
        if (S.aramaKucuk) {
          var bm = document.getElementById('arama-cubugu-metin');
          if (bm) bm.textContent = '📞 ' + (S.arama.nick || S.arama.uid || '') + ' · ' +
            ('0' + Math.floor(S.arama.sure / 60)).slice(-2) + ':' +
            ('0' + (S.arama.sure % 60)).slice(-2);
        }
      }
    }, 4000);
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', acilis);
  } else {
    acilis();
  }
})();
