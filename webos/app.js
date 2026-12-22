(function () {
'use strict';

var Q = String.fromCharCode(34);
var LS = window.localStorage;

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

var deviceId = LS.getItem('museio_device');
if (!deviceId) {
  deviceId = 'webos-' + Math.random().toString(36).slice(2) + Date.now().toString(36);
  LS.setItem('museio_device', deviceId);
}
var session = null;
try { session = JSON.parse(LS.getItem('museio_session') || 'null'); } catch (e) { session = null; }
var quality = LS.getItem('museio_quality') || 'mp3';
var QUALITIES = ['mp3', 'flac', 'opus'];
var QNAME = { mp3: 'MP3 320', flac: 'FLAC', opus: 'Opus 128' };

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

function api(method, path, body, server, token) {
  var opts = { method: method, headers: { 'Authorization': authValue(token) } };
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
function img(id) { return session.server + '/Items/' + id + '/Images/Primary?maxHeight=400&quality=90&api_key=' + session.token; }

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

/* ---------- navigation ---------- */

var views = { login: $('#login'), home: $('#home'), detail: $('#detail'), now: $('#now') };
var current = '';
var history = [];

function show(name) {
  Object.keys(views).forEach(function (k) { views[k].classList.toggle('hidden', k !== name); });
  current = name;
  setTimeout(focusFirst, 60);
}
function go(name) {
  if (current) history.push(current);
  show(name);
}
function back() {
  var p = history.pop();
  if (p) show(p);
}

function focusables() {
  var root = views[current];
  if (!root) return [];
  var list = [].slice.call(root.querySelectorAll('button, input'));
  var mini = $('#mini');
  if (!mini.classList.contains('hidden')) list.push(mini);
  return list.filter(function (e) { return e.offsetParent !== null; });
}
function focusFirst() {
  var list = focusables();
  if (list.length) list[0].focus();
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
    if (best.scrollIntoView) best.scrollIntoView({ block: 'center' });
  }
}

document.addEventListener('keydown', function (e) {
  var k = e.keyCode;
  var inp = document.activeElement && document.activeElement.tagName === 'INPUT';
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
  else if (k === 417) { next(false); }
  else if (k === 412) { prev(); }
});

/* ---------- login ---------- */

var qcTimer = null;
function loginErr(m) { $('#login-err').textContent = m; }
function stopQc() { if (qcTimer) { clearInterval(qcTimer); qcTimer = null; } }

function saveSession(server, a) {
  session = { server: server, userId: a.User.Id, token: a.AccessToken, userName: a.User.Name };
  LS.setItem('museio_session', JSON.stringify(session));
  history = [];
  enterHome();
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

function logout() {
  audio.pause();
  audio.removeAttribute('src');
  queue = [];
  qi = -1;
  $('#mini').classList.add('hidden');
  session = null;
  LS.removeItem('museio_session');
  history = [];
  show('login');
}

/* ---------- home ---------- */

var tab = 'playlists';

function failed(e, statusEl) {
  if (e && e.code === 401) { logout(); return; }
  statusEl.textContent = 'Could not load: ' + (e && e.message);
}

function refreshTabs() {
  [].slice.call(document.querySelectorAll('.tab')).forEach(function (b) {
    b.classList.toggle('active', b.getAttribute('data-tab') === tab);
  });
  $('#btn-quality').textContent = 'Quality: ' + QNAME[quality];
}

function loadTab(t) {
  tab = t;
  refreshTabs();
  var grid = $('#grid');
  var status = $('#status');
  grid.textContent = '';
  status.textContent = 'Loading...';
  var base = '/Items?userId=' + session.userId + '&Recursive=true&ImageTypeLimit=1&EnableImageTypes=Primary';
  var path;
  if (t === 'playlists') path = base + '&IncludeItemTypes=Playlist&SortBy=SortName&SortOrder=Ascending&Fields=ChildCount';
  else if (t === 'recent') path = base + '&IncludeItemTypes=MusicAlbum&SortBy=DateCreated&SortOrder=Descending&Limit=60';
  else path = base + '&IncludeItemTypes=MusicAlbum&SortBy=Random&Limit=60';
  S('GET', path).then(function (r) {
    if (tab !== t) return;
    var items = (r.Items || []).filter(function (o) {
      return t !== 'playlists' || !o.MediaType || o.MediaType === 'Audio';
    });
    status.textContent = items.length ? '' : 'Nothing here';
    items.forEach(function (o) {
      var b = el('button', 'card');
      var im = el('img');
      im.src = img(o.Id);
      b.appendChild(im);
      b.appendChild(el('div', 't', o.Name || ''));
      var sub = t === 'playlists' ? (o.ChildCount || 0) + ' tracks' : (o.AlbumArtist || (o.Artists && o.Artists[0]) || '');
      b.appendChild(el('div', 's', sub));
      b.addEventListener('click', function () { openDetail(o, t === 'playlists'); });
      grid.appendChild(b);
    });
  }).catch(function (e) { failed(e, status); });
}

function enterHome() {
  show('home');
  loadTab(tab);
}

/* ---------- detail ---------- */

var detailTracks = [];

function toTrack(o) {
  var artist = (o.Artists && o.Artists.length) ? o.Artists.join(', ') : (o.AlbumArtist || '');
  var albumId = o.AlbumId || o.Id;
  return { id: o.Id, title: o.Name || '', artist: artist, album: o.Album || '', albumId: albumId, len: o.RunTimeTicks ? o.RunTimeTicks / 10000 : 0 };
}

function openDetail(o, isPlaylist) {
  $('#d-title').textContent = o.Name || '';
  $('#d-sub').textContent = isPlaylist ? 'Playlist' : (o.AlbumArtist || '');
  $('#d-art').src = img(o.Id);
  $('#d-list').textContent = '';
  $('#d-status').textContent = 'Loading...';
  detailTracks = [];
  go('detail');
  var path = isPlaylist
    ? '/Playlists/' + o.Id + '/Items?userId=' + session.userId + '&Limit=2000'
    : '/Items?userId=' + session.userId + '&ParentId=' + o.Id + '&IncludeItemTypes=Audio&Recursive=true&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending';
  S('GET', path).then(function (r) {
    detailTracks = (r.Items || []).map(toTrack);
    $('#d-status').textContent = detailTracks.length + ' tracks';
    var list = $('#d-list');
    detailTracks.forEach(function (t, i) {
      var b = el('button', null, (i + 1) + '.  ' + t.title + (t.artist ? '  -  ' + t.artist : '') + (t.len ? '   ' + fmt(t.len) : ''));
      b.addEventListener('click', function () { playQueue(detailTracks, i); go('now'); });
      list.appendChild(b);
    });
  }).catch(function (e) { failed(e, $('#d-status')); });
}

/* ---------- player ---------- */

var audio = new Audio();
var queue = [];
var qi = -1;
var lyrics = [];
var lyricIdx = -1;

audio.addEventListener('ended', function () { next(true); });
audio.addEventListener('timeupdate', onTime);
audio.addEventListener('play', refreshPlay);
audio.addEventListener('pause', refreshPlay);
audio.addEventListener('error', function () { $('#mini-title').textContent = 'Playback error'; });

function playQueue(list, i) {
  queue = list.slice();
  playAt(i);
}
function playAt(i) {
  if (i < 0 || i >= queue.length) return;
  qi = i;
  var t = queue[i];
  audio.src = streamUrl(t.id);
  var p = audio.play();
  if (p && p.catch) p.catch(function () {});
  updateMeta(t);
  loadLyrics(t);
}
function next(auto) {
  if (qi + 1 < queue.length) playAt(qi + 1);
  else if (auto) audio.pause();
}
function prev() {
  if (audio.currentTime > 3) audio.currentTime = 0;
  else if (qi > 0) playAt(qi - 1);
}
function toggle() {
  if (audio.paused) audio.play(); else audio.pause();
}
function seekBy(sec) {
  var d = audio.duration;
  var t = Math.max(0, audio.currentTime + sec);
  audio.currentTime = isFinite(d) ? Math.min(t, d) : t;
}

function refreshPlay() {
  $('#n-play').textContent = audio.paused ? 'Play' : 'Pause';
}

function updateMeta(t) {
  $('#mini').classList.remove('hidden');
  $('#mini-title').textContent = 'Now playing: ' + t.title + (t.artist ? '  -  ' + t.artist : '');
  $('#n-title').textContent = t.title;
  $('#n-artist').textContent = t.artist;
  $('#n-art').src = img(t.albumId);
  $('#n-fill').style.width = '0%';
  $('#n-pos').textContent = '0:00';
  $('#n-dur').textContent = t.len ? fmt(t.len) : '0:00';
  refreshPlay();
}

function renderLyrics(msg) {
  var box = $('#lyrics');
  box.textContent = '';
  lyricIdx = -1;
  if (msg) { box.appendChild(el('p', 'plain', msg)); return; }
  var synced = lyrics.some(function (l) { return l.start >= 0; });
  lyrics.forEach(function (l) {
    box.appendChild(el('p', synced ? '' : 'plain', l.text || ' '));
  });
}

function loadLyrics(t) {
  lyrics = [];
  renderLyrics('Loading lyrics...');
  S('GET', '/Audio/' + t.id + '/Lyrics').then(function (r) {
    return (r.Lyrics || []).map(function (l) {
      return { start: l.Start != null ? l.Start / 10000 : -1, text: l.Text || '' };
    });
  }).catch(function () { return []; }).then(function (l) {
    if (!queue[qi] || queue[qi].id !== t.id) return;
    lyrics = l;
    renderLyrics(l.length ? '' : 'No lyrics for this track');
  });
}

function onTime() {
  var pos = audio.currentTime * 1000;
  var d = audio.duration;
  var dur = isFinite(d) ? d * 1000 : (queue[qi] ? queue[qi].len : 0);
  $('#n-pos').textContent = fmt(pos);
  if (dur) {
    $('#n-dur').textContent = fmt(dur);
    $('#n-fill').style.width = Math.min(100, pos / dur * 100) + '%';
  }
  if (current !== 'now' || !lyrics.length) return;
  var idx = -1;
  for (var i = 0; i < lyrics.length; i++) {
    if (lyrics[i].start >= 0 && lyrics[i].start <= pos) idx = i;
  }
  if (idx === lyricIdx) return;
  lyricIdx = idx;
  var ps = $('#lyrics').children;
  for (var j = 0; j < ps.length; j++) ps[j].classList.toggle('on', j === idx);
  if (idx >= 0) {
    var box = $('#lyrics');
    var p = ps[idx];
    box.scrollTop = p.offsetTop - box.clientHeight / 2 + p.clientHeight / 2;
  }
}

/* ---------- wiring ---------- */

$('#btn-login').addEventListener('click', doLogin);
$('#btn-qc').addEventListener('click', quickConnect);
$('#btn-signout').addEventListener('click', logout);
$('#btn-quality').addEventListener('click', function () {
  quality = QUALITIES[(QUALITIES.indexOf(quality) + 1) % QUALITIES.length];
  LS.setItem('museio_quality', quality);
  refreshTabs();
});
[].slice.call(document.querySelectorAll('.tab')).forEach(function (b) {
  b.addEventListener('click', function () { loadTab(b.getAttribute('data-tab')); });
});
$('#d-back').addEventListener('click', back);
$('#d-play').addEventListener('click', function () {
  if (detailTracks.length) { playQueue(detailTracks, 0); go('now'); }
});
$('#d-shuffle').addEventListener('click', function () {
  if (!detailTracks.length) return;
  var a = detailTracks.slice();
  for (var i = a.length - 1; i > 0; i--) {
    var j = Math.floor(Math.random() * (i + 1));
    var x = a[i]; a[i] = a[j]; a[j] = x;
  }
  playQueue(a, 0);
  go('now');
});
$('#mini').addEventListener('click', function () { if (current !== 'now') go('now'); });
$('#n-play').addEventListener('click', toggle);
$('#n-next').addEventListener('click', function () { next(false); });
$('#n-prev').addEventListener('click', prev);
$('#n-back10').addEventListener('click', function () { seekBy(-10); });
$('#n-fwd10').addEventListener('click', function () { seekBy(10); });
$('#n-close').addEventListener('click', back);

if (session && session.token) {
  history = [];
  enterHome();
} else {
  show('login');
}

})();
