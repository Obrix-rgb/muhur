/* Mühür — QR kodlayıcı (saf JS, bağımlılıksız).
   ISO/IEC 18004: bayt kipi (UTF-8), sürüm 1–40, seviye L/M/Q/H.
   Blok/hizalama sayıları: ui/qr-tablo.js (window.QR_TABLO).
   Kullanım:
     var q = QR.uret(metin);            // { boyut, moduller: Uint8Array, surum, seviye }
     var q = QR.uret(metin, 'M');       // seviye seçimi
   moduller[satir * boyut + sutun] = 1 (koyu) / 0 (açık). Sessiz alan (4 modül) çağıranda eklenir. */
(function () {
  'use strict';

  var SEVIYE_BIT = { L: 1, M: 0, Q: 3, H: 2 }; // biçim bilgisinde kullanılan 2 bit
  var SEVIYE_SIRA = { L: 0, M: 1, Q: 2, H: 3 }; // QR_TABLO içindeki sıra

  // ---------------------------------------------------------------- GF(256), 0x11D
  var GF_EXP = new Uint8Array(512);
  var GF_LOG = new Uint8Array(256);
  (function () {
    var x = 1;
    for (var i = 0; i < 255; i++) {
      GF_EXP[i] = x;
      GF_LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11D;
    }
    for (var j = 255; j < 512; j++) GF_EXP[j] = GF_EXP[j - 255];
  })();

  function gmul(a, b) {
    if (a === 0 || b === 0) return 0;
    return GF_EXP[GF_LOG[a] + GF_LOG[b]];
  }

  function rsUret(derece) {
    var p = [1];
    for (var i = 0; i < derece; i++) {
      var np = new Array(p.length + 1);
      for (var z = 0; z < np.length; z++) np[z] = 0;
      for (var j = 0; j < p.length; j++) {
        np[j] ^= p[j];
        np[j + 1] ^= gmul(p[j], GF_EXP[i]);
      }
      p = np;
    }
    return p;
  }

  function rsKalan(veri, ecAdet) {
    var gen = rsUret(ecAdet);
    var kalan = new Array(ecAdet);
    for (var z = 0; z < ecAdet; z++) kalan[z] = 0;
    for (var i = 0; i < veri.length; i++) {
      var faktor = veri[i] ^ kalan[0];
      kalan.shift();
      kalan.push(0);
      for (var j = 0; j < ecAdet; j++) kalan[j] ^= gmul(gen[j + 1], faktor);
    }
    return kalan;
  }

  // ---------------------------------------------------------------- yardımcı
  function utf8Bayt(metin) {
    var s = String(metin == null ? '' : metin);
    var cikti = [];
    for (var i = 0; i < s.length; i++) {
      var c = s.charCodeAt(i);
      if (c >= 0xD800 && c <= 0xDBFF && i + 1 < s.length) {
        var d = s.charCodeAt(i + 1);
        if (d >= 0xDC00 && d <= 0xDFFF) {
          c = 0x10000 + ((c - 0xD800) << 10) + (d - 0xDC00);
          i++;
        }
      }
      if (c < 0x80) cikti.push(c);
      else if (c < 0x800) {
        cikti.push(0xC0 | (c >> 6), 0x80 | (c & 63));
      } else if (c < 0x10000) {
        cikti.push(0xE0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
      } else {
        cikti.push(0xF0 | (c >> 18), 0x80 | ((c >> 12) & 63), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
      }
    }
    return cikti;
  }

  function bitEkle(bits, deger, uzunluk) {
    for (var i = uzunluk - 1; i >= 0; i--) bits.push((deger >>> i) & 1);
  }

  function seviyeBilgi(surum, seviyeAd) {
    var v = window.QR_TABLO[surum];
    return v.b[SEVIYE_SIRA[seviyeAd]];
  }

  function veriKapasite(surum, seviyeAd) {
    var bloklar = seviyeBilgi(surum, seviyeAd)[1];
    var n = 0;
    for (var i = 0; i < bloklar.length; i++) n += bloklar[i][0] * bloklar[i][1];
    return n;
  }

  function surumSec(baytUzunluk, seviyeAd) {
    for (var v = 1; v <= 40; v++) {
      var baslikBit = 4 + (v < 10 ? 8 : 16);
      if (baytUzunluk * 8 + baslikBit <= veriKapasite(v, seviyeAd) * 8) return v;
    }
    return 0;
  }

  // ---------------------------------------------------------------- veri kod sözcükleri
  function veriKodlari(baytlar, surum, seviyeAd) {
    var kap = veriKapasite(surum, seviyeAd);
    var bits = [];
    bitEkle(bits, 4, 4); // bayt kipi
    bitEkle(bits, baytlar.length, surum < 10 ? 8 : 16);
    for (var i = 0; i < baytlar.length; i++) bitEkle(bits, baytlar[i], 8);
    var toplamBit = kap * 8;
    var sonlandir = Math.min(4, toplamBit - bits.length);
    for (var j = 0; j < sonlandir; j++) bits.push(0);
    while (bits.length % 8 !== 0) bits.push(0);
    var cw = [];
    for (var k = 0; k < bits.length; k += 8) {
      var b = 0;
      for (var m = 0; m < 8; m++) b = (b << 1) | bits[k + m];
      cw.push(b);
    }
    var dolgu = [0xEC, 0x11], d = 0;
    while (cw.length < kap) cw.push(dolgu[(d++) & 1]);
    return cw;
  }

  function bloklaraBol(cw, surum, seviyeAd) {
    var bilgi = seviyeBilgi(surum, seviyeAd);
    var ecAdet = bilgi[0], bloklar = bilgi[1];
    var veriBloklari = [], ecBloklari = [], konum = 0;
    for (var i = 0; i < bloklar.length; i++) {
      for (var t = 0; t < bloklar[i][0]; t++) {
        var dilim = cw.slice(konum, konum + bloklar[i][1]);
        konum += bloklar[i][1];
        veriBloklari.push(dilim);
        ecBloklari.push(rsKalan(dilim, ecAdet));
      }
    }
    // Serpiştirme
    var sonuc = [];
    var enUzunVeri = 0;
    for (var a = 0; a < veriBloklari.length; a++) enUzunVeri = Math.max(enUzunVeri, veriBloklari[a].length);
    for (var s = 0; s < enUzunVeri; s++) {
      for (var q = 0; q < veriBloklari.length; q++) {
        if (s < veriBloklari[q].length) sonuc.push(veriBloklari[q][s]);
      }
    }
    for (var e = 0; e < ecAdet; e++) {
      for (var r = 0; r < ecBloklari.length; r++) sonuc.push(ecBloklari[r][e]);
    }
    return sonuc;
  }

  // ---------------------------------------------------------------- matris
  function formatBitleri(seviyeAd, maske) {
    var veri = (SEVIYE_BIT[seviyeAd] << 3) | maske;
    var kalan = veri;
    for (var i = 0; i < 10; i++) kalan = (kalan << 1) ^ ((kalan >>> 9) * 0x537);
    return ((veri << 10) | kalan) ^ 0x5412;
  }

  function surumBitleri(surum) {
    var kalan = surum;
    for (var i = 0; i < 12; i++) kalan = (kalan << 1) ^ ((kalan >>> 11) * 0x1F25);
    return (surum << 12) | kalan;
  }

  function matrisKur(surum, seviyeAd, codewords) {
    var boyut = surum * 4 + 17;
    var mod = new Uint8Array(boyut * boyut);
    var islev = new Uint8Array(boyut * boyut);

    function koy(x, y, karanlik) {
      if (x < 0 || y < 0 || x >= boyut || y >= boyut) return;
      mod[y * boyut + x] = karanlik ? 1 : 0;
      islev[y * boyut + x] = 1;
    }

    // Bulucu desenleri + ayırıcılar (7x7 + 1 modül çerçeve)
    function bulucu(x0, y0) {
      for (var dy = -1; dy <= 7; dy++) {
        for (var dx = -1; dx <= 7; dx++) {
          var x = x0 + dx, y = y0 + dy;
          if (x < 0 || y < 0 || x >= boyut || y >= boyut) continue;
          var icerde = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6;
          var koyu = icerde && (dx === 0 || dx === 6 || dy === 0 || dy === 6 ||
            (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
          koy(x, y, koyu);
        }
      }
    }
    bulucu(0, 0);
    bulucu(boyut - 7, 0);
    bulucu(0, boyut - 7);

    // Zamanlama desenleri
    for (var i = 8; i < boyut - 8; i++) {
      if (!islev[6 * boyut + i]) koy(i, 6, i % 2 === 0);
      if (!islev[i * boyut + 6]) koy(6, i, i % 2 === 0);
    }

    // Hizalama desenleri (yalnız üç bulucu köşesi atlanır; zamanlama deseninin üstüne çizilir)
    var hiza = window.QR_TABLO[surum].h;
    for (var a = 0; a < hiza.length; a++) {
      for (var b = 0; b < hiza.length; b++) {
        var cx = hiza[a], cy = hiza[b];
        var son = hiza.length - 1;
        if ((a === 0 && b === 0) || (a === 0 && b === son) || (a === son && b === 0)) continue;
        for (var dy2 = -2; dy2 <= 2; dy2++) {
          for (var dx2 = -2; dx2 <= 2; dx2++) {
            var m = Math.max(Math.abs(dx2), Math.abs(dy2));
            koy(cx + dx2, cy + dy2, m !== 1);
          }
        }
      }
    }

    // Biçim bilgisi alanı (sonra doldurulacak)
    for (var f = 0; f <= 8; f++) {
      if (!islev[f * boyut + 8]) koy(8, f, false);
      if (!islev[8 * boyut + f]) koy(f, 8, false);
    }
    for (var g = 0; g < 8; g++) {
      koy(boyut - 1 - g, 8, false);
      koy(8, boyut - 1 - g, false);
    }
    koy(8, boyut - 8, true); // her zaman koyu modül

    // Sürüm bilgisi (v >= 7)
    if (surum >= 7) {
      var vb = surumBitleri(surum);
      for (var vi = 0; vi < 18; vi++) {
        var bit = (vb >>> vi) & 1;
        var xx = boyut - 11 + (vi % 3), yy = Math.floor(vi / 3);
        koy(xx, yy, bit === 1);
        koy(yy, xx, bit === 1);
      }
    }

    // Veri sözcüklerini zikzakla yerleştir
    var bitIndeksi = 0;
    var toplamBit = codewords.length * 8;
    for (var sag = boyut - 1; sag >= 1; sag -= 2) {
      if (sag === 6) sag = 5;
      for (var dikey = 0; dikey < boyut; dikey++) {
        for (var j = 0; j < 2; j++) {
          var px = sag - j;
          var yukari = ((sag + 1) & 2) === 0;
          var py = yukari ? boyut - 1 - dikey : dikey;
          if (!islev[py * boyut + px] && bitIndeksi < toplamBit) {
            var bitDeger = (codewords[bitIndeksi >>> 3] >>> (7 - (bitIndeksi & 7))) & 1;
            mod[py * boyut + px] = bitDeger;
            bitIndeksi++;
          }
        }
      }
    }
    return { mod: mod, islev: islev, boyut: boyut };
  }

  function maskeUygula(m, maske) {
    var boyut = m.boyut, mod = m.mod, islev = m.islev;
    for (var y = 0; y < boyut; y++) {
      for (var x = 0; x < boyut; x++) {
        var i = y * boyut + x;
        if (islev[i]) continue;
        var ters = false;
        switch (maske) {
          case 0: ters = (x + y) % 2 === 0; break;
          case 1: ters = y % 2 === 0; break;
          case 2: ters = x % 3 === 0; break;
          case 3: ters = (x + y) % 3 === 0; break;
          case 4: ters = (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0; break;
          case 5: ters = (x * y) % 2 + (x * y) % 3 === 0; break;
          case 6: ters = ((x * y) % 2 + (x * y) % 3) % 2 === 0; break;
          default: ters = ((x + y) % 2 + (x * y) % 3) % 2 === 0; break;
        }
        if (ters) mod[i] ^= 1;
      }
    }
  }

  function bicimYaz(mod, boyut, seviyeAd, maske) {
    var b = formatBitleri(seviyeAd, maske);
    function yaz(x, y, koyu) { mod[y * boyut + x] = koyu ? 1 : 0; }
    for (var i = 0; i <= 5; i++) yaz(8, i, ((b >>> i) & 1) === 1);
    yaz(8, 7, ((b >>> 6) & 1) === 1);
    yaz(8, 8, ((b >>> 7) & 1) === 1);
    yaz(7, 8, ((b >>> 8) & 1) === 1);
    for (var k = 9; k < 15; k++) yaz(14 - k, 8, ((b >>> k) & 1) === 1);
    for (var j = 0; j < 8; j++) yaz(boyut - 1 - j, 8, ((b >>> j) & 1) === 1);
    for (var t = 8; t < 15; t++) yaz(8, boyut - 15 + t, ((b >>> t) & 1) === 1);
    yaz(8, boyut - 8, true);
  }

  function ceza(mod, boyut) {
    var p = 0, x, y, d = 0, renk;
    // Kural 1: 5+ aynı renk dizisi (satır ve sütun)
    for (y = 0; y < boyut; y++) {
      d = 0; renk = -1;
      for (x = 0; x < boyut; x++) {
        var v = mod[y * boyut + x];
        if (v === renk) d++; else { if (d >= 5) p += d - 2; renk = v; d = 1; }
      }
      if (d >= 5) p += d - 2;
    }
    for (x = 0; x < boyut; x++) {
      d = 0; renk = -1;
      for (y = 0; y < boyut; y++) {
        var v2 = mod[y * boyut + x];
        if (v2 === renk) d++; else { if (d >= 5) p += d - 2; renk = v2; d = 1; }
      }
      if (d >= 5) p += d - 2;
    }
    // Kural 2: 2x2 aynı renk blokları
    for (y = 0; y < boyut - 1; y++) {
      for (x = 0; x < boyut - 1; x++) {
        var a = mod[y * boyut + x];
        if (a === mod[y * boyut + x + 1] && a === mod[(y + 1) * boyut + x] && a === mod[(y + 1) * boyut + x + 1]) p += 3;
      }
    }
    // Kural 3: 1:1:3:1:1 + 4 açık deseni
    var desen1 = [1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0];
    var desen2 = [0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1];
    function eslesirSatir(sat) {
      for (var k = 0; k + 11 <= boyut; k++) {
        var a1 = true, a2 = true;
        for (var i = 0; i < 11; i++) {
          var v3 = mod[sat * boyut + k + i];
          if (v3 !== desen1[i]) a1 = false;
          if (v3 !== desen2[i]) a2 = false;
        }
        if (a1 || a2) p += 40;
      }
    }
    function eslesirSutun(sut) {
      for (var k = 0; k + 11 <= boyut; k++) {
        var a1 = true, a2 = true;
        for (var i = 0; i < 11; i++) {
          var v3 = mod[(k + i) * boyut + sut];
          if (v3 !== desen1[i]) a1 = false;
          if (v3 !== desen2[i]) a2 = false;
        }
        if (a1 || a2) p += 40;
      }
    }
    for (y = 0; y < boyut; y++) eslesirSatir(y);
    for (x = 0; x < boyut; x++) eslesirSutun(x);
    // Kural 4: koyu modül oranı
    var koyu = 0;
    for (var i2 = 0; i2 < boyut * boyut; i2++) koyu += mod[i2];
    var yuzde = koyu * 100 / (boyut * boyut);
    p += Math.floor(Math.abs(yuzde - 50) / 5) * 10;
    return p;
  }

  function uret(metin, seviyeAd) {
    var seviye = SEVIYE_SIRA[seviyeAd] == null ? 'M' : seviyeAd;
    var baytlar = utf8Bayt(metin);
    var surum = surumSec(baytlar.length, seviye);
    if (!surum) {
      if (seviye !== 'L') return uret(metin, 'L');
      throw new Error('QR: veri çok uzun (' + baytlar.length + ' bayt)');
    }
    var cw = veriKodlari(baytlar, surum, seviye);
    var akis = bloklaraBol(cw, surum, seviye);
    var temel = matrisKur(surum, seviye, akis);
    var enIyi = null, enIyiPuan = Infinity, enIyiMaske = 0;
    for (var maske = 0; maske < 8; maske++) {
      var kopya = new Uint8Array(temel.mod);
      var m = { mod: kopya, islev: temel.islev, boyut: temel.boyut };
      maskeUygula(m, maske);
      bicimYaz(m.mod, m.boyut, seviye, maske);
      var puan = ceza(m.mod, m.boyut);
      if (puan < enIyiPuan) { enIyiPuan = puan; enIyi = m.mod; enIyiMaske = maske; }
    }
    return {
      boyut: temel.boyut,
      moduller: enIyi,
      surum: surum,
      seviye: seviye,
      maske: enIyiMaske,
      uzunluk: baytlar.length
    };
  }

  window.QR = { uret: uret, surumSec: surumSec };
})();
