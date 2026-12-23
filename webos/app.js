(function () {
'use strict';

var Q = String.fromCharCode(34);
var LS = window.localStorage;
var NS = 'http://www.w3.org/2000/svg';

var ICONS = {
  play: 'M8 5v14l11-7z',
  pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
  next: 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z',
  prev: 'M6 6h2v12H6zm3.5 6l8.5 6V6z',
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  rew: 'M11 18V6l-8.5 6 8.5 6zm.5-6l8.5 6V6l-8.5 6z',
  fwd: 'M4 18l8.5-6L4 6v12zm9-12v12l8.5-6L13 6z',
  shuffle: 'M10.59 9.17L5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5zm.33 9.41l-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z',
  home: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z',
  explore: 'M12 10.9c-.61 0-1.1.49-1.1 1.1s.49 1.1 1.1 1.1c.61 0 1.1-.49 1.1-1.1s-.49-1.1-1.1-1.1zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm2.19 12.19L6 18l3.81-8.19L18 6l-3.81 8.19z',
  list: 'M15 6H3v2h12V6zm0 4H3v2h12v-2zM3 16h8v-2H3v2zM17 6v8.18c-.31-.11-.65-.18-1-.18-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3V8h3V6h-5z',
  lib: 'M20 2H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-2 5h-3v5.5c0 1.38-1.12 2.5-2.5 2.5S10 13.88 10 12.5s1.12-2.5 2.5-2.5c.57 0 1.08.19 1.5.51V5h4v2zM4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6z',
  pod: 'M14 12c0 .74-.4 1.38-1 1.72V22h-2v-8.28c-.6-.34-1-.98-1-1.72 0-1.1.9-2 2-2s2 .9 2 2zm-2-6c-3.31 0-6 2.69-6 6 0 1.74.75 3.31 1.94 4.4l1.42-1.42C8.54 14.2 8 13.16 8 12c0-2.21 1.79-4 4-4s4 1.79 4 4c0 1.16-.54 2.2-1.36 2.98l1.42 1.42C17.25 15.31 18 13.74 18 12c0-3.31-2.69-6-6-6zm0-4C6.48 2 2 6.48 2 12c0 2.8 1.15 5.33 3.01 7.14l1.42-1.42C4.93 16.27 4 14.25 4 12c0-4.41 3.59-8 8-8s8 3.59 8 8c0 2.25-.93 4.27-2.43 5.72l1.42 1.42C20.85 17.33 22 14.8 22 12c0-5.52-4.48-10-10-10z',
  fav: 'M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z',
  favo: 'M16.5 3c-1.74 0-3.41.81-4.5 2.09C10.91 3.81 9.24 3 7.5 3 4.42 3 2 5.42 2 8.5c0 3.78 3.4 6.86 8.55 11.54L12 21.35l1.45-1.32C18.6 15.36 22 12.28 22 8.5 22 5.42 19.58 3 16.5 3zm-4.4 15.55l-.1.1-.1-.1C7.14 14.24 4 11.39 4 8.5 4 6.5 5.5 5 7.5 5c1.54 0 3.04.99 3.57 2.36h1.87C13.46 5.99 14.96 5 16.5 5c2 0 3.5 1.5 3.5 3.5 0 2.89-3.14 5.74-7.9 10.05z',
  out: 'M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z',
  add: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z',
  check: 'M9 16.2L4.8 12l-1.4 1.4L9 19 21 7l-1.4-1.4L9 16.2z',
  refresh: 'M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z',
  search: 'M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z',
  lyrics: 'M12 14c1.66 0 3-1.34 3-3V5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z'
};

var COUNTRY_LIST = 'AE:United Arab Emirates|AL:Albania|AM:Armenia|AO:Angola|AR:Argentina|AT:Austria|AU:Australia|AZ:Azerbaijan|BA:Bosnia and Herzegovina|BE:Belgium|BG:Bulgaria|BH:Bahrain|BO:Bolivia|BR:Brazil|BY:Belarus|CA:Canada|CH:Switzerland|CL:Chile|CN:China|CO:Colombia|CR:Costa Rica|CY:Cyprus|CZ:Czechia|DE:Germany|DK:Denmark|DO:Dominican Republic|DZ:Algeria|EC:Ecuador|EE:Estonia|EG:Egypt|ES:Spain|FI:Finland|FR:France|GB:United Kingdom|GE:Georgia|GH:Ghana|GR:Greece|GT:Guatemala|HK:Hong Kong|HN:Honduras|HR:Croatia|HU:Hungary|ID:Indonesia|IE:Ireland|IL:Israel|IN:India|IQ:Iraq|IS:Iceland|IT:Italy|JM:Jamaica|JO:Jordan|JP:Japan|KE:Kenya|KR:South Korea|KW:Kuwait|KZ:Kazakhstan|LB:Lebanon|LK:Sri Lanka|LT:Lithuania|LU:Luxembourg|LV:Latvia|MA:Morocco|MD:Moldova|MK:North Macedonia|MT:Malta|MX:Mexico|MY:Malaysia|NG:Nigeria|NI:Nicaragua|NL:Netherlands|NO:Norway|NP:Nepal|NZ:New Zealand|OM:Oman|PA:Panama|PE:Peru|PH:Philippines|PK:Pakistan|PL:Poland|PT:Portugal|PY:Paraguay|QA:Qatar|RO:Romania|RS:Serbia|RU:Russia|SA:Saudi Arabia|SE:Sweden|SG:Singapore|SI:Slovenia|SK:Slovakia|SN:Senegal|SV:El Salvador|TH:Thailand|TN:Tunisia|TR:Turkey|TT:Trinidad and Tobago|TW:Taiwan|TZ:Tanzania|UA:Ukraine|UG:Uganda|US:United States|UY:Uruguay|UZ:Uzbekistan|VE:Venezuela|VN:Vietnam|ZA:South Africa|ZW:Zimbabwe';
var COUNTRIES = COUNTRY_LIST.split('|').map(function (s) { var i = s.indexOf(':'); return [s.slice(0, i), s.slice(i + 1)]; });
function countryName(code) {
  for (var i = 0; i < COUNTRIES.length; i++) if (COUNTRIES[i][0] === code) return COUNTRIES[i][1];
  return code;
}

function $(s) { return document.querySelector(s); }
function el(tag, cls, text) {
  var e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}
function fmt(ms) {
  var s = Math.max(0, Math.floor(ms / 1000));
  return Math.floor(s / 60) + ':' + ('0' + (s % 60)).slice(-2);
}
function enc(s) { return encodeURIComponent(s); }

function ico(name) {
  var s = document.createElementNS(NS, 'svg');
  s.setAttribute('viewBox', '0 0 24 24');
  s.setAttribute('class', 'ico');
  var p = document.createElementNS(NS, 'path');
  p.setAttribute('d', ICONS[name]);
  p.setAttribute('fill', 'currentColor');
  s.appendChild(p);
  return s;
}
function setIcon(btn, name) {
  var old = btn.querySelector('svg');
  if (old) btn.removeChild(old);
  btn.insertBefore(ico(name), btn.firstChild);
}

function logo(w, h) {
  var s = document.createElementNS(NS, 'svg');
  s.setAttribute('viewBox', '30 34 48 40');
  s.setAttribute('width', w);
  s.setAttribute('height', h);
  var defs = document.createElementNS(NS, 'defs');
  var g = document.createElementNS(NS, 'linearGradient');
  g.setAttribute('id', 'lg' + w);
  g.setAttribute('gradientUnits', 'userSpaceOnUse');
  g.setAttribute('x1', '32'); g.setAttribute('y1', '0'); g.setAttribute('x2', '76'); g.setAttribute('y2', '0');
  var a = document.createElementNS(NS, 'stop');
  a.setAttribute('offset', '0'); a.setAttribute('stop-color', '#AA5CC3');
  var b = document.createElementNS(NS, 'stop');
  b.setAttribute('offset', '1'); b.setAttribute('stop-color', '#00A4DC');
  g.appendChild(a); g.appendChild(b); defs.appendChild(g); s.appendChild(defs);
  var p = document.createElementNS(NS, 'path');
  p.setAttribute('d', 'M35.6,46.05 L35.6,61.95 M44.8,38 L44.8,70 M54,43.85 L54,64.15 M63.2,38 L63.2,70 M72.4,46.05 L72.4,61.95');
  p.setAttribute('stroke', 'url(#lg' + w + ')');
  p.setAttribute('stroke-width', '6');
  p.setAttribute('stroke-linecap', 'round');
  p.setAttribute('fill', 'none');
  s.appendChild(p);
  return s;
}

function mixArt(c1, c2) {
  var c = document.createElement('canvas');
  c.width = 300; c.height = 300;
  var x = c.getContext('2d');
  var g = x.createLinearGradient(0, 0, 300, 300);
  g.addColorStop(0, c1);
  g.addColorStop(1, c2);
  x.fillStyle = g;
  x.fillRect(0, 0, 300, 300);
  return c.toDataURL('image/png');
}
var MIX_RECO = ['#fa2d48', '#7a1fa2'];
var MIX_GLOBAL = ['#00a4dc', '#1a2a6c'];
var MIX_COUNTRY = ['#f7971e', '#c0392b'];

var deviceId = LS.getItem('museio_device');
if (!deviceId) {
  deviceId = 'webos-' + Math.random().toString(36).slice(2) + Date.now().toString(36);
  LS.setItem('museio_device', deviceId);
}
var remember = LS.getItem('museio_remember') === '1';
var session = null;
if (remember) {
  try { session = JSON.parse(LS.getItem('museio_session') || 'null'); } catch (e) { session = null; }
} else {
  LS.removeItem('museio_session');
}
var quality = LS.getItem('museio_quality') || 'mp3';
var QUALITIES = ['mp3', 'flac', 'opus'];
var QNAME = { mp3: 'MP3 320', flac: 'FLAC', opus: 'Opus 128' };
var pods = [];
try { pods = JSON.parse(LS.getItem('museio_pods') || '[]'); } catch (e) { pods = []; }
var countries = null;
try { countries = JSON.parse(LS.getItem('museio_countries') || 'null'); } catch (e) { countries = null; }
if (!countries || !countries.length) {
  var rm = (navigator.language || '').match(/[-_]([A-Za-z]{2})$/);
  countries = [rm ? rm[1].toUpperCase() : 'US'];
}
function saveCountries() { LS.setItem('museio_countries', JSON.stringify(countries)); }
function addCountry(code) {
  if (countries.indexOf(code) < 0) countries.push(code);
  saveCountries();
}
function removeCountry(code) {
  countries = countries.filter(function (c) { return c !== code; });
  saveCountries();
}

/* ---------- outside connections ---------- */

var EXT_HOSTS = ['itunes.apple.com', 'rss.marketingtools.apple.com', 'api.listenbrainz.org', 'api.deezer.com'];
function parseUrl(u) {
  var a = document.createElement('a');
  a.href = u;
  return a;
}
function extUrl(url) {
  var a = parseUrl(url);
  if (a.protocol !== 'https:' || EXT_HOSTS.indexOf(a.hostname) < 0) throw new Error('Blocked connection');
  return url;
}
function extFetch(url) {
  return fetch(extUrl(url), { credentials: 'omit', referrerPolicy: 'no-referrer' });
}
function httpsOnly(u) {
  if (!u) return '';
  if (u.indexOf('http://') === 0) u = 'https://' + u.slice(7);
  return u.indexOf('https://') === 0 ? u : '';
}

function authValue(token) {
  return 'MediaBrowser ' + (token ? 'Token=' + Q + token + Q + ', ' : '') +
    'Client=' + Q + 'Museio' + Q + ', Device=' + Q + 'LG webOS' + Q +
    ', DeviceId=' + Q + deviceId + Q + ', Version=' + Q + '0.5.0' + Q;
}

function normalize(input) {
  var s = input.trim();
  while (s.length && s.charAt(s.length - 1) === '/') s = s.slice(0, -1);
  var low = s.toLowerCase();
  if (low.indexOf('http://') !== 0 && low.indexOf('https://') !== 0) s = 'https://' + s;
  return s;
}

var httpAck = '';
function isPrivateHost(h) {
  h = h.toLowerCase();
  if (h === 'localhost' || /\.local$/.test(h) || h.indexOf('.') < 0) return true;
  var m = h.match(/^(\d+)\.(\d+)\.(\d+)\.(\d+)$/);
  if (!m) return false;
  var a = +m[1];
  var b = +m[2];
  return a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 169 && b === 254);
}
function schemeCheck(server) {
  var a = parseUrl(server);
  if (!a.hostname) return 'Enter a valid server address';
  if (a.protocol === 'https:') return '';
  if (a.protocol !== 'http:') return 'Only http and https addresses are supported';
  if (!isPrivateHost(a.hostname)) return 'Plain http:// is only allowed for servers on your home network. Use https:// for this server.';
  if (httpAck !== server) {
    httpAck = server;
    return 'Warning: http:// sends your password and session unencrypted over your network. Press the button again to continue.';
  }
  return '';
}

function api(method, path, body, server, token) {
  var opts = { method: method, headers: { 'Authorization': authValue(token) }, credentials: 'omit' };
  if (body) {
    opts.headers['Content-Type'] = 'application/json';
    opts.body = JSON.stringify(body);
  }
  return fetch(server + path, opts).then(function (r) {
    if (!r.ok) {
      var e = new Error('HTTP ' + r.status);
      e.code = r.status;
      throw e;
    }
    return r.text().then(function (t) { return t ? JSON.parse(t) : {}; });
  });
}
function S(method, path, body) { return api(method, path, body, session.server, session.token); }
function img(id) { return session.server + '/Items/' + id + '/Images/Primary?maxHeight=500&quality=90&api_key=' + session.token; }

function streamUrl(id) {
  var base = session.server + '/Audio/' + id + '/universal?UserId=' + session.userId +
    '&DeviceId=' + enc(deviceId) + '&api_key=' + session.token;
  if (quality === 'opus') {
    return base + '&Container=opus&TranscodingContainer=opus&TranscodingProtocol=http&AudioCodec=opus&MaxStreamingBitrate=128000';
  }
  if (quality === 'flac') {
    return base + '&Container=flac,mp3,ogg,opus,wav&TranscodingContainer=flac&TranscodingProtocol=http&AudioCodec=flac&MaxStreamingBitrate=999999999';
  }
  return base + '&Container=mp3&TranscodingContainer=mp3&TranscodingProtocol=http&AudioCodec=mp3&MaxStreamingBitrate=320000';
}

/* ---------- backdrop ---------- */

var artTint = null;
function paintBackdrop() {
  var bg = $('#bg');
  if (current === 'now' && artTint) {
    bg.style.background = 'linear-gradient(180deg, rgba(' + artTint + ',0.75), rgba(4,4,5,1) 85%)';
  } else {
    bg.style.background = 'linear-gradient(180deg, rgba(250,45,72,0.14), rgba(0,0,0,0) 45%, rgba(250,45,72,0.06))';
  }
}
function tintFrom(url) {
  artTint = null;
  paintBackdrop();
  var im = new Image();
  im.crossOrigin = 'anonymous';
  im.onload = function () {
    try {
      var c = document.createElement('canvas');
      c.width = 8; c.height = 8;
      var x = c.getContext('2d');
      x.drawImage(im, 0, 0, 8, 8);
      var d = x.getImageData(0, 0, 8, 8).data;
      var best = null; var bestSat = -1;
      for (var i = 0; i < d.length; i += 4) {
        var mx = Math.max(d[i], d[i + 1], d[i + 2]);
        var mn = Math.min(d[i], d[i + 1], d[i + 2]);
        var sat = (mx - mn) * (mx > 40 ? 1 : 0);
        if (sat > bestSat) { bestSat = sat; best = [d[i], d[i + 1], d[i + 2]]; }
      }
      if (best) {
        artTint = Math.round(best[0] * 0.55) + ',' + Math.round(best[1] * 0.55) + ',' + Math.round(best[2] * 0.55);
        paintBackdrop();
      }
    } catch (e) { artTint = null; paintBackdrop(); }
  };
  im.src = url;
}

/* ---------- navigation ---------- */

var views = { login: $('#login'), main: $('#main'), detail: $('#detail'), now: $('#now') };
var current = '';
var history = [];
var hasTrack = false;
var lyricsMode = false;

function show(name) {
  lyricsMode = false;
  $('#now').classList.remove('lmode');
  Object.keys(views).forEach(function (k) { views[k].classList.toggle('hidden', k !== name); });
  current = name;
  $('#nav').classList.toggle('hidden', name !== 'main');
  $('#gback').classList.toggle('hidden', name === 'main' || name === 'login');
  $('#mini').classList.toggle('hidden', !hasTrack || name === 'now' || name === 'login');
  paintBackdrop();
  if (name === 'now') views.now.scrollTop = 0;
  setTimeout(focusFirst, 60);
}
function go(name) {
  if (current) history.push(current);
  show(name);
}
function back() {
  if (current === 'now' && lyricsMode) { setLyricsMode(false); return; }
  if (current === 'main' && tab === 'countries') { loadTab('discover'); return; }
  var p = history.pop();
  if (p) show(p);
}

function setLyricsMode(on) {
  lyricsMode = on;
  $('#now').classList.toggle('lmode', on);
  $('#now').scrollTop = 0;
  lyricIdx = -2;
  if (on) onTime();
  setTimeout(function () {
    var f = on ? $('#gback') : $('#n-lyrics');
    if (f) f.focus();
  }, 50);
}

function focusables() {
  var root = views[current];
  if (!root) return [];
  var list = [].slice.call(root.querySelectorAll('button, input'));
  if (current === 'main') list = [].slice.call($('#nav').querySelectorAll('button')).concat(list);
  if (!$('#mini').classList.contains('hidden')) list = list.concat([].slice.call($('#mini').querySelectorAll('button')));
  var gb = $('#gback');
  if (!gb.classList.contains('hidden')) list.push(gb);
  return list.filter(function (e) { return e.offsetParent !== null; });
}
function focusFirst() {
  var list = focusables();
  var pick = null;
  if (current === 'main') {
    pick = list.filter(function (e) { return e.classList.contains('card') || e.classList.contains('lead') || e.tagName === 'INPUT'; })[0];
  } else if (current === 'now') {
    pick = lyricsMode ? $('#gback') : $('#n-play');
  }
  if (!pick) pick = list[0];
  if (pick) pick.focus();
}

function reveal(el) {
  if (el.id === 'gback') return;
  var v = views[current];
  if (current === 'now' && el.closest && el.closest('.now-top')) {
    v.scrollTop = 0;
    return;
  }
  var r = el.getBoundingClientRect();
  var vr = v.getBoundingClientRect();
  var top = vr.top + (current === 'main' ? 150 : 100);
  var bottom = vr.bottom - (current === 'now' ? 60 : 130);
  if (r.top < top) v.scrollTop -= (top - r.top);
  else if (r.bottom > bottom) v.scrollTop += (r.bottom - bottom);
  var row = el.parentNode;
  if (row && row.classList && row.classList.contains('rowh')) {
    var rr = row.getBoundingClientRect();
    if (r.left < rr.left + 32) row.scrollLeft -= (rr.left + 32 - r.left);
    else if (r.right > rr.right - 32) row.scrollLeft += (r.right - (rr.right - 32));
  }
}

function move(dir) {
  var cur = document.activeElement;
  var list = focusables();
  if (!cur || list.indexOf(cur) < 0) { focusFirst(); return; }
  var r = cur.getBoundingClientRect();
  var cx = r.left + r.width / 2;
  var cy = r.top + r.height / 2;
  var best = null;
  var bestScore = 1e18;
  list.forEach(function (c) {
    if (c === cur) return;
    var b = c.getBoundingClientRect();
    var dx = b.left + b.width / 2 - cx;
    var dy = b.top + b.height / 2 - cy;
    var primary = dir === 'left' ? -dx : dir === 'right' ? dx : dir === 'up' ? -dy : dy;
    var perp = (dir === 'left' || dir === 'right') ? Math.abs(dy) : Math.abs(dx);
    if (primary < 4) return;
    var score = primary + perp * 3;
    if (score < bestScore) { bestScore = score; best = c; }
  });
  if (best) {
    best.focus();
    reveal(best);
  }
}

document.addEventListener('keydown', function (e) {
  var k = e.keyCode;
  var ae = document.activeElement;
  var inp = ae && ae.tagName === 'INPUT';
  if (current === 'now' && lyricsMode && (k === 38 || k === 40)) {
    $('#lyrics').scrollTop += (k === 38 ? -180 : 180);
    e.preventDefault();
    return;
  }
  if ((k === 37 || k === 39) && ae && ae.id === 'n-seek') {
    seekBy((k === 37 ? -1 : 1) * (e.repeat ? 20 : 5));
    e.preventDefault();
    return;
  }
  if (k === 37 || k === 39) {
    if (inp) return;
    move(k === 37 ? 'left' : 'right');
    e.preventDefault();
  } else if (k === 38 || k === 40) {
    move(k === 38 ? 'up' : 'down');
    e.preventDefault();
  } else if (k === 461 || k === 27 || (k === 8 && !inp)) {
    back();
    e.preventDefault();
  } else if (k === 415) { audio.play(); }
  else if (k === 19 || k === 413) { audio.pause(); }
  else if (k === 417) { seekBy(10); }
  else if (k === 412) { seekBy(-10); }
  else if (k === 13 && ae && ae.id === 'pass') { doLogin(); }
});

/* ---------- login ---------- */

var qcTimer = null;
function loginErr(m) { $('#login-err').textContent = m; }
function stopQc() { if (qcTimer) { clearInterval(qcTimer); qcTimer = null; } }

function paintRemember() {
  $('#btn-remember').textContent = 'Remember this TV: ' + (remember ? 'On' : 'Off');
}

function saveSession(server, a) {
  session = { server: server, userId: a.User.Id, token: a.AccessToken, userName: a.User.Name };
  if (remember) LS.setItem('museio_session', JSON.stringify(session));
  else LS.removeItem('museio_session');
  $('#pass').value = '';
  history = [];
  enterMain();
}

function checkServer(server) {
  return api('GET', '/System/Info/Public', null, server, null).catch(function (e) {
    if (e.code) throw new Error('That does not look like a Jellyfin server (HTTP ' + e.code + ')');
    throw new Error('Could not reach the server: ' + e.message);
  });
}

function doLogin() {
  stopQc();
  $('#qc-code').textContent = '';
  if (!$('#server').value.trim()) { loginErr('Enter the server address'); return; }
  var server = normalize($('#server').value);
  var sc = schemeCheck(server);
  if (sc) { loginErr(sc); return; }
  loginErr('Signing in...');
  checkServer(server).then(function () {
    return api('POST', '/Users/AuthenticateByName', { Username: $('#user').value, Pw: $('#pass').value }, server, null)
      .catch(function (e) {
        if (e.code === 400 || e.code === 401) throw new Error('Wrong username or password');
        throw e;
      });
  }).then(function (a) {
    loginErr('');
    saveSession(server, a);
  }).catch(function (e) { loginErr(e.message); });
}

function quickConnect() {
  stopQc();
  if (!$('#server').value.trim()) { loginErr('Enter the server address'); return; }
  var server = normalize($('#server').value);
  var sc = schemeCheck(server);
  if (sc) { loginErr(sc); return; }
  loginErr('');
  checkServer(server).then(function () {
    return api('POST', '/QuickConnect/Initiate', null, server, null);
  }).then(function (r) {
    $('#qc-code').textContent = 'Quick Connect code: ' + r.Code + ' (enter it in Jellyfin under Quick Connect on another device)';
    var secret = r.Secret;
    var tries = 0;
    qcTimer = setInterval(function () {
      tries++;
      if (tries > 100) {
        stopQc();
        $('#qc-code').textContent = '';
        loginErr('Quick Connect timed out');
        return;
      }
      api('GET', '/QuickConnect/Connect?secret=' + enc(secret), null, server, null).then(function (s) {
        if (!s.Authenticated) return null;
        stopQc();
        return api('POST', '/Users/AuthenticateWithQuickConnect', { Secret: secret }, server, null).then(function (a) {
          $('#qc-code').textContent = '';
          saveSession(server, a);
        });
      }).catch(function () {});
    }, 3000);
  }).catch(function (e) {
    loginErr(e.code ? 'Quick Connect is not available on this server' : e.message);
  });
}

function logout(reason) {
  var s = session;
  stopQc();
  audio.pause();
  audio.removeAttribute('src');
  queue = [];
  qi = -1;
  shuffleAll.on = false;
  renderQueue();
  hasTrack = false;
  session = null;
  mixCovers = {};
  mixCache = {};
  recoCache = null;
  httpAck = '';
  LS.removeItem('museio_session');
  history = [];
  show('login');
  if (!s) return;
  if (reason === 'expired') {
    loginErr('Your session expired. Please sign in again.');
    return;
  }
  loginErr('Signing out...');
  api('POST', '/Sessions/Logout', null, s.server, s.token).then(function () {
    loginErr('Signed out.');
  }).catch(function (e) {
    if (e && e.code === 401) loginErr('Signed out.');
    else loginErr('Signed out on this TV, but the server did not confirm it. Remove this device in the Jellyfin dashboard under Devices.');
  });
}

/* ---------- charts and recommendations ---------- */

function jsonp(url) {
  return new Promise(function (resolve, reject) {
    var cb = 'mcb' + Date.now() + Math.floor(Math.random() * 1000);
    var s = document.createElement('script');
    var done = false;
    var target = extUrl(url);
    function fin() {
      clearTimeout(t);
      try { delete window[cb]; } catch (e) { window[cb] = undefined; }
      if (s.parentNode) s.parentNode.removeChild(s);
    }
    var t = setTimeout(function () {
      if (done) return;
      done = true;
      fin();
      reject(new Error('timeout'));
    }, 15000);
    window[cb] = function (d) {
      if (done) return;
      done = true;
      fin();
      resolve(d);
    };
    s.onerror = function () {
      if (done) return;
      done = true;
      fin();
      reject(new Error('network'));
    };
    s.src = target + (target.indexOf('?') < 0 ? '?' : '&') + 'output=jsonp&callback=' + cb;
    document.head.appendChild(s);
  });
}

var chartCache = {};
var mixCovers = {};
var mixCache = {};
var recoCache = null;

function globalChart() {
  return jsonp('https://api.deezer.com/chart/0/tracks?limit=100').then(function (d) {
    if (!d || !d.data || !d.data.length) throw new Error('empty');
    return d.data.map(function (o) { return { title: o.title || '', artist: (o.artist && o.artist.name) || '' }; });
  }).catch(function () {
    return extFetch('https://api.listenbrainz.org/1/stats/sitewide/recordings?range=week&count=100')
      .then(function (r) { return r.json(); })
      .then(function (j) {
        return ((j.payload && j.payload.recordings) || []).map(function (o) { return { title: o.track_name || '', artist: o.artist_name || '' }; });
      });
  });
}

function countryChart(code) {
  if (!/^[A-Za-z]{2}$/.test(code)) return Promise.reject(new Error('Invalid country'));
  return extFetch('https://rss.marketingtools.apple.com/api/v2/' + code.toLowerCase() + '/music/most-played/100/songs.json')
    .then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.json();
    })
    .then(function (j) {
      return ((j.feed && j.feed.results) || []).map(function (o) { return { title: o.name || '', artist: o.artistName || '' }; });
    });
}

function getChart(kind, code) {
  var key = kind === 'global' ? 'global' : 'c_' + code;
  if (chartCache[key]) return Promise.resolve(chartCache[key]);
  var p = kind === 'global' ? globalChart() : countryChart(code);
  return p.then(function (list) {
    list = list.filter(function (e) { return e.title; });
    if (list.length) chartCache[key] = list;
    return list;
  });
}

function normS(s) {
  return (s || '').toLowerCase()
    .replace(/\(.*?\)|\[.*?\]/g, ' ')
    .replace(/\s-\s.*/g, ' ')
    .replace(/\b(feat|ft|featuring)\b.*/g, ' ')
    .replace(/[^a-z0-9\u00c0-\uffff]/g, '');
}
function cleanTitle(s) {
  return (s || '').replace(/\(.*?\)|\[.*?\]/g, ' ').replace(/\s-\s.*/, '').trim();
}
function sameTrack(e, t) {
  var a = normS(e.title);
  if (!a || a !== normS(t.title)) return false;
  var x = normS(e.artist);
  var y = normS(t.artist);
  return !x || !y || x.indexOf(y) >= 0 || y.indexOf(x) >= 0;
}
function searchTrack(e, term, limit) {
  return S('GET', '/Items?userId=' + session.userId + '&Recursive=true&IncludeItemTypes=Audio&SearchTerm=' + enc(term) + '&Limit=' + limit)
    .then(function (r) {
      var l = (r.Items || []).map(toTrack);
      for (var i = 0; i < l.length; i++) if (sameTrack(e, l[i])) return l[i];
      return null;
    }).catch(function () { return null; });
}
function matchOne(e) {
  var title = cleanTitle(e.title);
  var artist = (e.artist.split(/[,&;\/]/)[0] || '').trim();
  if (artist) {
    return searchTrack(e, title + ' ' + artist, 25).then(function (hit) {
      return hit || searchTrack(e, title, 50);
    });
  }
  return searchTrack(e, title, 50);
}
function matchLibrary(entries, onProg) {
  entries = entries.slice(0, 100);
  return new Promise(function (resolve) {
    if (!entries.length) { resolve([]); return; }
    var out = new Array(entries.length);
    var next = 0;
    var active = 0;
    var done = 0;
    function finish() {
      var seen = {};
      var res = [];
      out.forEach(function (t) {
        if (t && !seen[t.id]) { seen[t.id] = 1; res.push(t); }
      });
      resolve(res);
    }
    function launch(i) {
      active++;
      matchOne(entries[i]).then(function (t) {
        out[i] = t;
        active--;
        done++;
        if (onProg) onProg(done, entries.length);
        if (done === entries.length) finish();
        else pump();
      });
    }
    function pump() {
      while (active < 6 && next < entries.length) {
        var i = next;
        next++;
        launch(i);
      }
    }
    pump();
  });
}

function loadRecommended() {
  var base = '/Items?userId=' + session.userId + '&Recursive=true&IncludeItemTypes=Audio&Limit=60';
  var reqs = [
    S('GET', base + '&Filters=IsFavorite&SortBy=Random'),
    S('GET', base + '&Filters=IsPlayed&SortBy=PlayCount&SortOrder=Descending'),
    S('GET', base + '&SortBy=Random')
  ].map(function (p) { return p.catch(function () { return { Items: [] }; }); });
  return Promise.all(reqs).then(function (rs) {
    var seen = {};
    var out = [];
    for (var i = 0; i < 60; i++) {
      for (var k = 0; k < rs.length; k++) {
        var it = rs[k].Items && rs[k].Items[i];
        if (it && !seen[it.Id]) { seen[it.Id] = 1; out.push(toTrack(it)); }
      }
    }
    return out.slice(0, 60);
  });
}

function getReco() {
  if (recoCache) return Promise.resolve(recoCache);
  return loadRecommended().then(function (t) {
    recoCache = t;
    return t;
  });
}

function uniqueAlbums(tracks) {
  var seen = {};
  var out = [];
  tracks.forEach(function (t) {
    if (t.albumId && !seen[t.albumId]) { seen[t.albumId] = 1; out.push(t.albumId); }
  });
  return out;
}

function mixKey(kind, code) {
  return kind === 'reco' ? 'reco' : kind === 'global' ? 'global' : 'c_' + code;
}

function coverIds(key) {
  if (key === 'reco') return getReco().then(uniqueAlbums);
  var kind = key === 'global' ? 'global' : 'country';
  var code = key.indexOf('c_') === 0 ? key.slice(2) : '';
  return getChart(kind, code).then(function (entries) {
    return matchLibrary(entries.slice(0, 15));
  }).then(uniqueAlbums);
}

function paintMosaic(m, ids) {
  m.textContent = '';
  if (!ids || !ids.length) return;
  var one = ids.length < 4;
  m.classList.toggle('one', one);
  (one ? ids.slice(0, 1) : ids.slice(0, 4)).forEach(function (id) {
    var im = el('img');
    im.src = img(id);
    m.appendChild(im);
  });
}

function mixCard(key, title, sub, colors, onclick) {
  var b = el('button', 'card');
  var m = el('div', 'mosaic');
  m.style.background = 'linear-gradient(135deg,' + colors[0] + ',' + colors[1] + ')';
  b.appendChild(m);
  b.appendChild(el('div', 't', title));
  b.appendChild(el('div', 's', sub));
  b.addEventListener('click', onclick);
  if (mixCovers[key]) {
    paintMosaic(m, mixCovers[key]);
  } else {
    coverIds(key).then(function (ids) {
      mixCovers[key] = ids;
      paintMosaic(m, ids);
    }).catch(function () {});
  }
  return b;
}

function addMixes(row) {
  row.appendChild(mixCard('reco', 'Recommended for You', 'From your library', MIX_RECO, function () { openMix('reco'); }));
  row.appendChild(mixCard('global', 'Trending - Global', 'Top charts', MIX_GLOBAL, function () { openMix('global'); }));
  countries.forEach(function (c) {
    row.appendChild(mixCard('c_' + c, 'Trending - ' + countryName(c), c, MIX_COUNTRY, function () { openMix('country', c); }));
  });
  row.appendChild(card('', 'Add country', 'Trending chart', function () { loadTab('countries'); }, 'add'));
}

/* ---------- main tabs ---------- */

var tab = 'home';
var renderToken = 0;
var libStatusEl = null;

function failed(e, statusEl) {
  if (e && e.code === 401) { logout('expired'); return; }
  statusEl.textContent = 'Could not load: ' + (e && e.message);
}

function refreshTabs() {
  var shown = tab === 'countries' ? 'discover' : tab;
  [].slice.call(document.querySelectorAll('.tab')).forEach(function (b) {
    b.classList.toggle('active', b.getAttribute('data-tab') === shown);
  });
  $('#btn-quality').textContent = 'Quality: ' + QNAME[quality];
}

function card(imgUrl, title, sub, onclick, iconName) {
  var b = el('button', 'card');
  if (imgUrl) {
    var im = el('img');
    im.src = imgUrl;
    b.appendChild(im);
  } else {
    var ph = el('div', 'ph');
    ph.appendChild(ico(iconName || 'add'));
    b.appendChild(ph);
  }
  b.appendChild(el('div', 't', title || ''));
  b.appendChild(el('div', 's', sub || ''));
  b.addEventListener('click', onclick);
  return b;
}

function section(title, asGrid) {
  var wrap = el('div', 'section');
  if (title) wrap.appendChild(el('h3', null, title));
  var row = el('div', asGrid ? 'grid' : 'rowh');
  wrap.appendChild(row);
  $('#content').appendChild(wrap);
  return row;
}

function fetchItems(extra) {
  return S('GET', '/Items?userId=' + session.userId + '&Recursive=true&ImageTypeLimit=1&EnableImageTypes=Primary&' + extra)
    .then(function (r) { return r.Items || []; });
}

function favArtists() {
  return S('GET', '/Artists?userId=' + session.userId + '&Filters=IsFavorite&Recursive=true&SortBy=SortName&SortOrder=Ascending&ImageTypeLimit=1&EnableImageTypes=Primary')
    .then(function (r) { return r.Items || []; });
}

function albumCard(o) {
  var artist = o.AlbumArtist || (o.Artists && o.Artists[0]) || '';
  return card(img(o.Id), o.Name, artist, function () { openDetail(o, false); });
}
function playlistCard(o) {
  return card(img(o.Id), o.Name, (o.ChildCount || 0) + ' tracks', function () { openDetail(o, true); });
}
function artistCard(o) {
  return card(img(o.Id), o.Name, 'Artist', function () { openDetail(o, false, true); });
}
function podCard(p) {
  return card(p.art, p.title, p.author, function () { openPodcast(p); });
}
function onlyAudioPlaylists(items) {
  return items.filter(function (o) { return !o.MediaType || o.MediaType === 'Audio'; });
}

function fillRow(row, promise, make, token, empty) {
  promise.then(function (items) {
    if (token !== renderToken) return;
    if (!items.length && empty) row.appendChild(el('p', 'info', empty));
    items.forEach(function (o) { row.appendChild(make(o)); });
  }).catch(function (e) {
    if (token !== renderToken) return;
    if (e && e.code === 401) { logout('expired'); return; }
    row.appendChild(el('p', 'info', 'Could not load: ' + (e && e.message)));
  });
}

function podsRow(row) {
  pods.forEach(function (p) { row.appendChild(podCard(p)); });
  row.appendChild(card('', 'Find podcasts', 'Search', function () { loadTab('podcasts'); }, 'add'));
}

function loadTab(t) {
  tab = t;
  refreshTabs();
  renderToken++;
  var token = renderToken;
  var content = $('#content');
  content.textContent = '';
  views.main.scrollTop = 0;

  if (t === 'home') {
    addMixes(section('Mixes for you'));
    fillRow(section('Playlists'), fetchItems('IncludeItemTypes=Playlist&SortBy=SortName&SortOrder=Ascending&Fields=ChildCount').then(onlyAudioPlaylists), playlistCard, token, 'No playlists yet');
    podsRow(section('Your podcasts'));
  } else if (t === 'discover') {
    addMixes(section('Mixes for you'));
    fillRow(section('Discover albums'), fetchItems('IncludeItemTypes=MusicAlbum&SortBy=Random&Limit=30'), albumCard, token, 'Nothing to discover yet');
  } else if (t === 'library') {
    var lead = el('div', 'row');
    var shuf = el('button', 'pill glass lead');
    shuf.appendChild(ico('shuffle'));
    shuf.appendChild(document.createTextNode('Shuffle play all'));
    shuf.addEventListener('click', startShuffleAll);
    lead.appendChild(shuf);
    content.appendChild(lead);
    libStatusEl = el('p', 'info', '');
    content.appendChild(libStatusEl);
    fillRow(section('Favourite artists'), favArtists(), artistCard, token, 'No favourite artists yet');
    fillRow(section('Favourite albums'), fetchItems('IncludeItemTypes=MusicAlbum&Filters=IsFavorite&SortBy=SortName&SortOrder=Ascending'), albumCard, token, 'No favourite albums yet');
    fillRow(section('Favourite playlists'), fetchItems('IncludeItemTypes=Playlist&Filters=IsFavorite&SortBy=SortName&SortOrder=Ascending&Fields=ChildCount').then(onlyAudioPlaylists), playlistCard, token, 'No favourite playlists yet');
    var favSongs = [];
    fillRow(section('Favourite songs', true), fetchItems('IncludeItemTypes=Audio&Filters=IsFavorite&SortBy=SortName&SortOrder=Ascending&Limit=300').then(function (items) {
      favSongs = items.map(toTrack);
      return favSongs;
    }), function (tr) {
      var i = favSongs.indexOf(tr);
      return card(img(tr.albumId), tr.title, tr.artist, function () { playQueue(favSongs, i, 'Favourite songs'); go('now'); });
    }, token, 'No favourite songs yet');
  } else if (t === 'countries') {
    var cs = el('div', 'search');
    var ci = el('input');
    ci.type = 'text';
    ci.placeholder = 'Search countries';
    cs.appendChild(ci);
    content.appendChild(cs);
    content.appendChild(el('p', 'info', 'Pick a country to add its trending chart'));
    var grid = el('div', 'grid');
    content.appendChild(grid);
    var draw = function () {
      var q = ci.value.trim().toLowerCase();
      grid.textContent = '';
      COUNTRIES.forEach(function (c) {
        if (countries.indexOf(c[0]) >= 0) return;
        if (q && c[1].toLowerCase().indexOf(q) < 0 && c[0].toLowerCase() !== q) return;
        var b = el('button', 'pill glass', c[1]);
        b.addEventListener('click', function () {
          addCountry(c[0]);
          loadTab('discover');
        });
        grid.appendChild(b);
      });
    };
    ci.addEventListener('input', draw);
    draw();
  } else if (t === 'playlists') {
    fillRow(section('Playlists', true), fetchItems('IncludeItemTypes=Playlist&SortBy=SortName&SortOrder=Ascending&Fields=ChildCount').then(onlyAudioPlaylists), playlistCard, token, 'No playlists yet');
  } else {
    var sb = el('div', 'search');
    var inp = el('input');
    inp.type = 'text';
    inp.placeholder = 'Search podcasts';
    inp.id = 'pod-q';
    var go1 = el('button', 'ib glass');
    go1.title = 'Search';
    go1.appendChild(ico('search'));
    sb.appendChild(inp);
    sb.appendChild(go1);
    content.appendChild(sb);
    var resultsHost = el('div');
    content.appendChild(resultsHost);
    var mine = section('Your podcasts', true);
    pods.forEach(function (p) { mine.appendChild(podCard(p)); });
    if (!pods.length) mine.appendChild(el('p', 'info', 'Search above and open a podcast to add it to Home'));
    var runSearch = function () {
      var term = inp.value.trim();
      if (!term) return;
      resultsHost.textContent = '';
      var msg = el('p', 'info', 'Searching...');
      resultsHost.appendChild(msg);
      podSearch(term).then(function (list) {
        resultsHost.textContent = '';
        if (!list.length) { resultsHost.appendChild(el('p', 'info', 'No podcasts found')); return; }
        resultsHost.appendChild(el('h3', null, 'Results'));
        var g = el('div', 'grid');
        list.forEach(function (p) { g.appendChild(podCard(p)); });
        resultsHost.appendChild(g);
      }).catch(function (e) { msg.textContent = 'Could not search: ' + e.message; });
    };
    go1.addEventListener('click', runSearch);
    inp.addEventListener('keydown', function (e) { if (e.keyCode === 13) runSearch(); });
  }
  setTimeout(focusFirst, 120);
}

function enterMain() {
  show('main');
  loadTab(tab === 'countries' ? 'discover' : tab);
}

/* ---------- podcasts ---------- */

function savePods() { LS.setItem('museio_pods', JSON.stringify(pods)); }
function isSub(id) { return pods.some(function (p) { return p.id === id; }); }
function toggleSub(p) {
  if (isSub(p.id)) pods = pods.filter(function (x) { return x.id !== p.id; });
  else pods.push(p);
  savePods();
}
function podFrom(o) {
  return { id: String(o.collectionId), title: o.collectionName || '', author: o.artistName || '', art: httpsOnly(o.artworkUrl600 || o.artworkUrl100 || '') };
}
function plain(html) {
  try { return new DOMParser().parseFromString(html, 'text/html').body.textContent || ''; } catch (e) { return ''; }
}
function podSearch(term) {
  return extFetch('https://itunes.apple.com/search?media=podcast&entity=podcast&limit=25&term=' + enc(term))
    .then(function (r) { return r.json(); })
    .then(function (j) { return (j.results || []).map(podFrom); });
}
function podEpisodes(p) {
  if (!/^[0-9]+$/.test(p.id)) return Promise.reject(new Error('Invalid podcast'));
  return extFetch('https://itunes.apple.com/lookup?id=' + p.id + '&entity=podcastEpisode&limit=200')
    .then(function (r) { return r.json(); })
    .then(function (j) {
      return (j.results || []).filter(function (o) { return httpsOnly(o.episodeUrl); }).map(function (o) {
        return {
          id: 'pod:' + o.trackId, title: o.trackName || 'Episode', artist: p.title,
          art: httpsOnly(o.artworkUrl600 || o.artworkUrl160 || '') || p.art, url: httpsOnly(o.episodeUrl),
          len: o.trackTimeMillis || 0, date: o.releaseDate ? new Date(o.releaseDate).toLocaleDateString() : '',
          desc: plain(o.description || ''), podcast: true, albumId: ''
        };
      });
    });
}

var detailTracks = [];
var detailPod = null;
var detailRemove = null;
var detailLabel = '';
var mixToken = 0;

function openPodcast(p) {
  detailPod = p;
  detailRemove = null;
  detailLabel = p.title;
  $('#d-title').textContent = p.title;
  $('#d-sub').textContent = p.author;
  $('#d-art').src = p.art;
  $('#d-list').textContent = '';
  $('#d-status').textContent = 'Loading episodes...';
  $('#d-shuffle').classList.add('hidden');
  var sb = $('#d-sub-btn');
  sb.classList.remove('hidden');
  paintSub();
  detailTracks = [];
  go('detail');
  podEpisodes(p).then(function (eps) {
    if (detailPod !== p) return;
    detailTracks = eps;
    $('#d-status').textContent = eps.length ? eps.length + ' episodes' : 'No episodes found';
    var list = $('#d-list');
    eps.forEach(function (t, i) {
      var b = el('button', 'glass', t.title);
      var sub = [t.date, t.len ? fmt(t.len) : ''].filter(function (x) { return x; }).join('  -  ');
      if (sub) b.appendChild(el('span', 'sub', sub));
      b.addEventListener('click', function () { playQueue(detailTracks, i, detailLabel); go('now'); });
      list.appendChild(b);
    });
  }).catch(function (e) { $('#d-status').textContent = 'Could not load episodes: ' + e.message; });
}

function paintSub() {
  var sb = $('#d-sub-btn');
  var on = detailPod && isSub(detailPod.id);
  sb.textContent = on ? 'On Home' : 'Add to home';
  setIcon(sb, on ? 'check' : 'add');
}

/* ---------- album, playlist and mix detail ---------- */

function toTrack(o) {
  var artist = (o.Artists && o.Artists.length) ? o.Artists.join(', ') : (o.AlbumArtist || '');
  var albumId = o.AlbumId || o.Id;
  return { id: o.Id, title: o.Name || '', artist: artist, album: o.Album || '', albumId: albumId, len: o.RunTimeTicks ? o.RunTimeTicks / 10000 : 0 };
}

function fillDetailList() {
  var list = $('#d-list');
  list.textContent = '';
  detailTracks.forEach(function (t, i) {
    var b = el('button', 'glass', (i + 1) + '.  ' + t.title);
    var sub = [t.artist, t.len ? fmt(t.len) : ''].filter(function (x) { return x; }).join('  -  ');
    if (sub) b.appendChild(el('span', 'sub', sub));
    b.addEventListener('click', function () { playQueue(detailTracks, i, detailLabel); go('now'); });
    list.appendChild(b);
  });
}

function openDetail(o, isPlaylist, isArtist) {
  detailPod = null;
  detailRemove = null;
  detailLabel = o.Name || '';
  mixToken++;
  $('#d-sub-btn').classList.add('hidden');
  $('#d-shuffle').classList.remove('hidden');
  $('#d-title').textContent = o.Name || '';
  $('#d-sub').textContent = isArtist ? 'Artist' : (isPlaylist ? 'Playlist' : (o.AlbumArtist || ''));
  $('#d-art').src = img(o.Id);
  $('#d-list').textContent = '';
  $('#d-status').textContent = 'Loading...';
  detailTracks = [];
  go('detail');
  var path;
  if (isArtist) {
    path = '/Items?userId=' + session.userId + '&ArtistIds=' + o.Id + '&IncludeItemTypes=Audio&Recursive=true&SortBy=Album,ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending';
  } else if (isPlaylist) {
    path = '/Playlists/' + o.Id + '/Items?userId=' + session.userId + '&Limit=2000';
  } else {
    path = '/Items?userId=' + session.userId + '&ParentId=' + o.Id + '&IncludeItemTypes=Audio&Recursive=true&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending';
  }
  S('GET', path).then(function (r) {
    detailTracks = (r.Items || []).map(toTrack);
    $('#d-status').textContent = detailTracks.length + ' tracks';
    fillDetailList();
  }).catch(function (e) { failed(e, $('#d-status')); });
}

function openMix(kind, code) {
  var title = kind === 'reco' ? 'Recommended for You'
    : kind === 'global' ? 'Trending - Global'
    : 'Trending - ' + countryName(code);
  var colors = kind === 'reco' ? MIX_RECO : kind === 'global' ? MIX_GLOBAL : MIX_COUNTRY;
  var key = mixKey(kind, code);
  detailPod = null;
  detailRemove = kind === 'country' ? code : null;
  detailLabel = title;
  var token = ++mixToken;
  $('#d-title').textContent = title;
  $('#d-sub').textContent = kind === 'reco' ? 'Based on your favourites and what you play most' : 'Chart songs found in your library';
  $('#d-art').src = (mixCovers[key] && mixCovers[key].length) ? img(mixCovers[key][0]) : mixArt(colors[0], colors[1]);
  $('#d-list').textContent = '';
  $('#d-status').textContent = 'Loading...';
  $('#d-shuffle').classList.remove('hidden');
  var sb = $('#d-sub-btn');
  if (kind === 'country') {
    sb.textContent = 'Remove country';
    sb.classList.remove('hidden');
  } else {
    sb.classList.add('hidden');
  }
  detailTracks = [];
  go('detail');
  var p;
  if (mixCache[key]) {
    p = Promise.resolve(mixCache[key]);
  } else if (kind === 'reco') {
    p = getReco();
  } else {
    p = getChart(kind, code).then(function (entries) {
      if (!entries.length) return [];
      return matchLibrary(entries, function (d, n) {
        if (token === mixToken) $('#d-status').textContent = 'Matching chart to your library... ' + d + '/' + n;
      });
    });
  }
  p.then(function (tracks) {
    if (token !== mixToken) return;
    if (tracks.length) {
      mixCache[key] = tracks;
      mixCovers[key] = uniqueAlbums(tracks);
      $('#d-art').src = img(tracks[0].albumId);
    }
    detailTracks = tracks;
    if (tracks.length) {
      $('#d-status').textContent = tracks.length + (kind === 'reco' ? ' tracks' : ' chart songs in your library');
    } else {
      $('#d-status').textContent = kind === 'reco' ? 'Nothing to recommend yet' : 'None of this chart is in your library';
    }
    fillDetailList();
  }).catch(function (e) {
    if (token !== mixToken) return;
    failed(e, $('#d-status'));
  });
}

/* ---------- player ---------- */

var audio = new Audio();
var queue = [];
var qi = -1;
var queueLabel = '';
var lyrics = [];
var lyricIdx = -1;
var fav = false;
var baseSec = 0;
var seekTarget = null;
var seekTimer = null;
var shuffleAll = { on: false, seen: {}, loading: false };

audio.addEventListener('ended', function () { next(true); });
audio.addEventListener('timeupdate', onTime);
audio.addEventListener('play', refreshPlay);
audio.addEventListener('pause', refreshPlay);
audio.addEventListener('error', function () { $('#mini-title').textContent = 'Playback error'; });

function trackArt(t) { return t.art || img(t.albumId); }

function curPos() { return baseSec + audio.currentTime; }
function trackDurSec() {
  var t = queue[qi];
  if (t && t.len > 0) return t.len / 1000;
  if (isFinite(audio.duration)) return baseSec + audio.duration;
  return 0;
}

function renderQueue() {
  $('#q-title').textContent = queueLabel ? 'Playing from ' + queueLabel : 'Up next';
  var list = $('#q-list');
  list.textContent = '';
  queue.forEach(function (t, i) {
    var b = el('button', 'glass' + (i === qi ? ' cur' : ''), (i + 1) + '.  ' + t.title);
    var sub = [t.artist, t.len ? fmt(t.len) : ''].filter(function (x) { return x; }).join('  -  ');
    if (sub) b.appendChild(el('span', 'sub', sub));
    b.addEventListener('click', function () { playAt(i); });
    list.appendChild(b);
  });
}
function markQueue() {
  var bs = $('#q-list').children;
  for (var j = 0; j < bs.length; j++) bs[j].classList.toggle('cur', j === qi);
}

function playQueue(list, i, label) {
  shuffleAll.on = false;
  queue = list.slice();
  queueLabel = label || '';
  qi = i;
  renderQueue();
  playAt(i);
}

function randomBatch() {
  return S('GET', '/Items?userId=' + session.userId + '&Recursive=true&IncludeItemTypes=Audio&SortBy=Random&Limit=150').then(function (r) {
    var out = [];
    (r.Items || []).forEach(function (o) {
      if (!shuffleAll.seen[o.Id]) {
        shuffleAll.seen[o.Id] = 1;
        out.push(toTrack(o));
      }
    });
    return out;
  });
}
function startShuffleAll() {
  if (libStatusEl) libStatusEl.textContent = 'Shuffling your library...';
  shuffleAll = { on: false, seen: {}, loading: false };
  randomBatch().then(function (list) {
    if (!list.length) {
      if (libStatusEl) libStatusEl.textContent = 'There are no songs in your library';
      return;
    }
    if (libStatusEl) libStatusEl.textContent = '';
    playQueue(list, 0, 'Shuffle all');
    shuffleAll.on = true;
    go('now');
  }).catch(function (e) {
    if (e && e.code === 401) { logout('expired'); return; }
    if (libStatusEl) libStatusEl.textContent = 'Could not shuffle: ' + (e && e.message);
  });
}
function topUpShuffle() {
  if (!shuffleAll.on || shuffleAll.loading || queue.length - qi > 15) return;
  shuffleAll.loading = true;
  randomBatch().then(function (list) {
    if (list.length) return list;
    shuffleAll.seen = {};
    return randomBatch();
  }).then(function (list) {
    shuffleAll.loading = false;
    if (!shuffleAll.on || !list.length) return;
    queue = queue.concat(list);
    renderQueue();
  }).catch(function () { shuffleAll.loading = false; });
}

function playAt(i) {
  if (i < 0 || i >= queue.length) return;
  qi = i;
  var t = queue[i];
  baseSec = 0;
  seekTarget = null;
  if (seekTimer) { clearTimeout(seekTimer); seekTimer = null; }
  audio.src = t.url ? t.url : streamUrl(t.id);
  var p = audio.play();
  if (p && p.catch) p.catch(function () {});
  hasTrack = true;
  markQueue();
  updateMeta(t);
  loadLyrics(t);
  loadFav(t);
  topUpShuffle();
}
function next(auto) {
  if (qi + 1 < queue.length) playAt(qi + 1);
  else if (auto) audio.pause();
}
function prev() {
  if (curPos() > 3) seekTo(0);
  else if (qi > 0) playAt(qi - 1);
}
function toggle() {
  if (audio.paused) audio.play(); else audio.pause();
}

function seekTo(sec) {
  var t = queue[qi];
  if (!t) return;
  sec = Math.max(0, sec);
  if (t.url) {
    audio.currentTime = sec;
    return;
  }
  var local = sec - baseSec;
  var ok = false;
  var s = audio.seekable;
  for (var i = 0; i < s.length; i++) {
    if (local >= s.start(i) && local <= s.end(i)) ok = true;
  }
  if (ok) {
    audio.currentTime = local;
  } else {
    baseSec = sec;
    audio.src = streamUrl(t.id) + '&StartTimeTicks=' + Math.floor(sec * 10000000);
    var p = audio.play();
    if (p && p.catch) p.catch(function () {});
  }
}

function previewSeek() {
  var d = trackDurSec();
  $('#n-pos').textContent = fmt(seekTarget * 1000);
  if (d) $('#n-fill').style.width = Math.min(100, seekTarget / d * 100) + '%';
}
function seekBy(sec) {
  if (!queue[qi]) return;
  var base = seekTarget !== null ? seekTarget : curPos();
  var d = trackDurSec();
  var tgt = Math.max(0, base + sec);
  if (d) tgt = Math.min(tgt, Math.max(0, d - 1));
  seekTarget = tgt;
  previewSeek();
  if (seekTimer) clearTimeout(seekTimer);
  seekTimer = setTimeout(function () {
    var s = seekTarget;
    seekTarget = null;
    seekTimer = null;
    if (s !== null) seekTo(s);
  }, 350);
}

function refreshPlay() {
  var n = audio.paused ? 'play' : 'pause';
  setIcon($('#n-play'), n);
  setIcon($('#mini-play'), n);
}

function updateMeta(t) {
  var art = trackArt(t);
  $('#mini').classList.toggle('hidden', current === 'now' || current === 'login');
  $('#mini-title').textContent = t.title + (t.artist ? '  -  ' + t.artist : '');
  $('#mini-art').src = art;
  $('#n-title').textContent = t.title;
  $('#n-artist').textContent = t.artist;
  $('#n-art').src = art;
  $('#n-fill').style.width = '0%';
  $('#n-pos').textContent = '0:00';
  $('#n-dur').textContent = t.len ? fmt(t.len) : '0:00';
  $('#n-back10').classList.toggle('hidden', !t.podcast);
  $('#n-fwd10').classList.toggle('hidden', !t.podcast);
  refreshPlay();
  tintFrom(art);
}

function paintFav() { setIcon($('#n-fav'), fav ? 'fav' : 'favo'); }
function loadFav(t) {
  fav = false;
  paintFav();
  if (t.podcast) return;
  S('GET', '/Users/' + session.userId + '/Items/' + t.id).then(function (r) {
    if (queue[qi] && queue[qi].id === t.id) {
      fav = !!(r.UserData && r.UserData.IsFavorite);
      paintFav();
    }
  }).catch(function () {});
}
function toggleFav() {
  var t = queue[qi];
  if (!t || t.podcast) return;
  var want = !fav;
  fav = want;
  paintFav();
  S(want ? 'POST' : 'DELETE', '/UserFavoriteItems/' + t.id + '?userId=' + session.userId, want ? {} : null)
    .catch(function () { fav = !want; paintFav(); });
}

function renderLyrics(msg) {
  var box = $('#lyrics');
  box.textContent = '';
  lyricIdx = -1;
  box.appendChild(el('div', 'pad'));
  if (msg) { box.appendChild(el('p', 'plain', msg)); return; }
  var synced = lyrics.some(function (l) { return l.start >= 0; });
  lyrics.forEach(function (l) {
    box.appendChild(el('p', synced ? '' : 'plain', l.text || ' '));
  });
  box.appendChild(el('div', 'pad'));
}

function loadLyrics(t) {
  lyrics = [];
  if (t.podcast) {
    renderLyrics(t.desc || 'Podcast episode');
    return;
  }
  renderLyrics('Loading lyrics...');
  S('GET', '/Audio/' + t.id + '/Lyrics').then(function (r) {
    return (r.Lyrics || []).map(function (l) {
      return { start: l.Start != null ? l.Start / 10000 : -1, text: l.Text || '' };
    });
  }).catch(function () { return []; }).then(function (l) {
    if (!queue[qi] || queue[qi].id !== t.id) return;
    lyrics = l;
    renderLyrics(l.length ? '' : 'No lyrics for this track');
    if (lyricsMode) { lyricIdx = -2; onTime(); }
  });
}

function onTime() {
  if (seekTarget !== null) return;
  var pos = curPos() * 1000;
  var dur = trackDurSec() * 1000;
  $('#n-pos').textContent = fmt(pos);
  if (dur) {
    $('#n-dur').textContent = fmt(dur);
    $('#n-fill').style.width = Math.min(100, pos / dur * 100) + '%';
  }
  if (current !== 'now' || !lyricsMode || !lyrics.length) return;
  var idx = -1;
  for (var i = 0; i < lyrics.length; i++) {
    if (lyrics[i].start >= 0 && lyrics[i].start <= pos) idx = i;
  }
  if (idx === lyricIdx) return;
  lyricIdx = idx;
  var box = $('#lyrics');
  var ps = box.querySelectorAll('p');
  for (var j = 0; j < ps.length; j++) ps[j].classList.toggle('on', j === idx);
  if (idx >= 0) {
    var p = ps[idx];
    box.scrollTop = p.offsetTop - box.clientHeight / 2 + p.clientHeight / 2;
  }
}

/* ---------- wiring ---------- */

function initIcons() {
  [].slice.call(document.querySelectorAll('[data-icon]')).forEach(function (b) {
    b.insertBefore(ico(b.getAttribute('data-icon')), b.firstChild);
  });
  $('#brand-logo').appendChild(logo(56, 48));
  $('#login-logo').appendChild(logo(120, 100));
}
initIcons();

$('#btn-login').addEventListener('click', doLogin);
$('#btn-qc').addEventListener('click', quickConnect);
$('#btn-remember').addEventListener('click', function () {
  remember = !remember;
  LS.setItem('museio_remember', remember ? '1' : '0');
  if (!remember) LS.removeItem('museio_session');
  paintRemember();
});
$('#btn-signout').addEventListener('click', function () { logout(); });
$('#btn-quality').addEventListener('click', function () {
  quality = QUALITIES[(QUALITIES.indexOf(quality) + 1) % QUALITIES.length];
  LS.setItem('museio_quality', quality);
  refreshTabs();
});
[].slice.call(document.querySelectorAll('.tab')).forEach(function (b) {
  b.addEventListener('click', function () { loadTab(b.getAttribute('data-tab')); });
});
$('#gback').addEventListener('click', back);
$('#d-play').addEventListener('click', function () {
  if (detailTracks.length) { playQueue(detailTracks, 0, detailLabel); go('now'); }
});
$('#d-shuffle').addEventListener('click', function () {
  if (!detailTracks.length) return;
  var a = detailTracks.slice();
  for (var i = a.length - 1; i > 0; i--) {
    var j = Math.floor(Math.random() * (i + 1));
    var x = a[i]; a[i] = a[j]; a[j] = x;
  }
  playQueue(a, 0, detailLabel);
  go('now');
});
$('#d-sub-btn').addEventListener('click', function () {
  if (detailRemove) {
    removeCountry(detailRemove);
    detailRemove = null;
    back();
    if (tab === 'discover') loadTab('discover');
    return;
  }
  if (!detailPod) return;
  toggleSub(detailPod);
  paintSub();
});
$('#mini-open').addEventListener('click', function () { if (current !== 'now') go('now'); });
$('#mini-play').addEventListener('click', toggle);
$('#n-play').addEventListener('click', toggle);

var seekBtn = $('#n-seek');
var seekDrag = false;
function pointerSeek(e) {
  var d = trackDurSec();
  if (!d) return;
  var r = seekBtn.getBoundingClientRect();
  var f = Math.max(0, Math.min(1, (e.clientX - r.left) / r.width));
  if (seekTimer) { clearTimeout(seekTimer); seekTimer = null; }
  seekTarget = Math.min(f * d, Math.max(0, d - 1));
  previewSeek();
}
seekBtn.addEventListener('mousedown', function (e) {
  if (!queue[qi]) return;
  seekDrag = true;
  pointerSeek(e);
  e.preventDefault();
});
document.addEventListener('mousemove', function (e) {
  if (seekDrag) pointerSeek(e);
});
document.addEventListener('mouseup', function () {
  if (!seekDrag) return;
  seekDrag = false;
  var s = seekTarget;
  seekTarget = null;
  if (s !== null) seekTo(s);
});
seekBtn.addEventListener('click', function (e) {
  if (e.detail === 0) toggle();
});

$('#n-next').addEventListener('click', function () { next(false); });
$('#n-prev').addEventListener('click', prev);
$('#n-back10').addEventListener('click', function () { seekBy(-10); });
$('#n-fwd10').addEventListener('click', function () { seekBy(10); });
$('#n-fav').addEventListener('click', toggleFav);
$('#n-lyrics').addEventListener('click', function () { setLyricsMode(!lyricsMode); });

paintRemember();
refreshTabs();
if (session && session.token) {
  history = [];
  enterMain();
} else {
  show('login');
}

})();
