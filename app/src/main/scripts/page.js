// Runs in every frame and tells the app what its video player is doing. "bullsBridge" must match PageScript.BRIDGE.
(function () {
  if (window.__bulls) return;
  window.__bulls = true;
  var bridge = window.bullsBridge;
  if (!bridge) return;
  var active = null, rate = 0, timer = 0;
  function send(type, fields) {
    try {
      var message = fields || {};
      message.t = type;
      message.f = location.href;
      bridge.postMessage(JSON.stringify(message));
    } catch (e) {}
  }
  function state(type, player) {
    send(type, {
      w: player.videoWidth || 0, h: player.videoHeight || 0,
      s: player.currentTime || 0, d: isFinite(player.duration) ? player.duration || 0 : 0
    });
  }
  var groups = new WeakMap(), groupCount = 0, frameName = Math.random().toString(36).slice(2, 8), told = {}, here = location.href;
  function groupOf(player) {
    if (!groups.has(player)) groups.set(player, frameName + '-' + (++groupCount));
    return groups.get(player);
  }
  // The caption that belongs to this player only: search upwards until another video comes into view.
  function titleOf(element) {
    var name = element.getAttribute('title') || element.getAttribute('aria-label') || '';
    for (var box = element.parentElement, step = 0; !name && box && step < 6; box = box.parentElement, step++) {
      if (box.querySelectorAll('video,iframe').length > 1) break;
      var heading = box.querySelector('h1,h2,h3,h4,h5,figcaption,[class*="title"],[class*="caption"]');
      if (heading) name = heading.textContent || '';
    }
    return name.replace(/\s+/g, ' ').trim().slice(0, 150);
  }
  // The same fact is sent once. The scanner may look at a page many times.
  function report(type, fields) {
    if (here !== location.href) { here = location.href; told = {}; }
    var key = type + '|' + fields.u + '|' + (fields.h || 0) + '|' + (fields.l || '') + '|' + (fields.n || '');
    if (told[key]) return;
    told[key] = true;
    send(type, fields);
  }
  function look(player) {
    var address = player.currentSrc || player.src || player.getAttribute('data-src') || '';
    var name = titleOf(player), group = groupOf(player);
    if (/^\/\//.test(address)) address = location.protocol + address;
    if (/^https?:/.test(address)) report('file', { u: address, w: player.videoWidth || 0, h: player.videoHeight || 0, n: name, g: group });
    var texts = player.querySelectorAll('track');
    for (var j = 0; j < texts.length && j < 20; j++) {
      var kind = texts[j].getAttribute('kind') || 'subtitles';
      if (/^https?:/.test(texts[j].src) && /^(subtitles|captions)$/.test(kind)) {
        report('track', { u: texts[j].src, l: texts[j].getAttribute('srclang') || '', n: texts[j].getAttribute('label') || '', g: group });
      }
    }
    var list = player.querySelectorAll('source');
    for (var i = 0; i < list.length; i++) {
      var s = list[i];
      if (/^https?:/.test(s.src)) {
        report('file', { u: s.src, n: name, g: group, l: s.getAttribute('label') || s.getAttribute('size') || s.getAttribute('res') || s.getAttribute('title') || '' });
      }
    }
  }
  // Silent looping clips are decoration, not something a person is watching.
  function counts(player) { return !(player.muted && player.loop && !player.controls) && !(player.duration > 0 && player.duration < 4); }
  function skip(player) {
    if (/^https?:/.test(player.currentSrc || '')) report('skip', { u: player.currentSrc });
  }
  function tick() { if (active && !active.paused) state('time', active); }
  function onPlay(event) {
    var player = event.target;
    if (!(player instanceof HTMLMediaElement)) return;
    if (!counts(player)) return skip(player);
    look(player);
    active = player;
    if (rate) player.playbackRate = rate;
    state('playing', player);
    if (!timer) timer = setInterval(tick, 5000);
  }
  function onStop(event) {
    if (event.target !== active) return;
    clearInterval(timer);
    timer = 0;
    state('paused', active);
  }
  document.addEventListener('playing', onPlay, true);
  document.addEventListener('pause', onStop, true);
  document.addEventListener('ended', onStop, true);
  document.addEventListener('loadedmetadata', function (event) {
    if (!(event.target instanceof HTMLMediaElement)) return;
    if (counts(event.target)) look(event.target); else skip(event.target);
  }, true);
  bridge.onmessage = function (event) {
    if (!active) return;
    var parts = String(event.data).split(' '), value = parseFloat(parts[1]);
    if (parts[0] === 'seek') active.currentTime = Math.max(0, active.currentTime + value);
    if (parts[0] === 'jump') active.currentTime = value;
    if (parts[0] === 'speed') { rate = value; active.playbackRate = value; }
    if (parts[0] === 'pause') active.pause();
  };

  // Tells real links from invisible sheets that ad scripts spread over the page.
  document.addEventListener('click', function (event) {
    try {
      var link = event.target && event.target.closest && event.target.closest('a[href]');
      if (!link || !event.isTrusted) return;
      var box = link.getBoundingClientRect();
      var small = box.width * box.height < innerWidth * innerHeight * 0.4;
      var shown = (link.innerText || '').trim() !== '' || !!link.querySelector('img,svg,picture');
      if (small && shown) send('link', { u: link.href });
    } catch (e) {}
  }, true);

  // YouTube, Facebook and similar sites are read through their page link, so their code is left alone.
  if (/(^|\.)(youtube|facebook|instagram|tiktok|twitter|x|vimeo|dailymotion|reddit|twitch)\.(com|tv)$/.test(location.hostname)) return;
  var mediaFile = /\.(mp4|webm|mkv|m4v|mov|m3u8|mpd)($|[?#])/i;
  var textFile = /\.(srt|vtt|ass|ssa)($|[?#])/i, textType = /vtt|subrip/i;
  var embed = /^https?:\/\/((www\.)?(youtube|youtube-nocookie)\.com\/embed\/|player\.vimeo\.com\/video\/|(www\.|geo\.)?dailymotion\.com\/(embed|player)|(www\.)?facebook\.com\/plugins\/video)/i;
  var waiting = 0, looked = new WeakMap();
  // A player that stays the same is looked at a few times, because its title can come late, and then left alone.
  function isNew(player) {
    var sign = [player.currentSrc, player.getAttribute('src'), player.getAttribute('data-src'), player.videoHeight, player.childElementCount].join('|');
    var old = looked.get(player);
    if (!old || old.sign !== sign) looked.set(player, old = { sign: sign, times: 0 });
    return ++old.times <= 5;
  }
  function scan() {
    waiting = 0;
    if (document.hidden) return;
    try {
      var players = document.querySelectorAll('video'), i;
      for (i = 0; i < players.length && i < 60; i++) if (!counts(players[i])) skip(players[i]); else if (isNew(players[i])) look(players[i]);
      var frames = document.querySelectorAll('iframe');
      for (i = 0; i < frames.length && i < 60; i++) {
        var address = frames[i].src || frames[i].getAttribute('data-src') || '';
        if (/^\/\//.test(address)) address = 'https:' + address;
        if (embed.test(address)) report('embed', { u: address, n: titleOf(frames[i]) });
      }
      var links = document.querySelectorAll('a[href]');
      for (i = 0; i < links.length && i < 1500; i++) {
        // The text as it is written costs almost nothing. The full address is worked out only for the few that matter.
        var written = links[i].getAttribute('href') || '';
        if (textFile.test(written) && /^https?:/.test(links[i].href)) report('subfile', { u: links[i].href });
        if (mediaFile.test(written)) report('file', { u: links[i].href, n: (links[i].textContent || '').replace(/\s+/g, ' ').trim().slice(0, 150) });
      }
    } catch (e) {}
  }
  // Pages that load more videos while scrolling are scanned again, at most about once a second.
  // It waits for a moment in which the page has nothing to do, so scrolling does not stutter.
  function scanCalmly() { if (window.requestIdleCallback) requestIdleCallback(scan, { timeout: 1500 }); else scan(); }
  function scanSoon() { if (!waiting) waiting = setTimeout(scanCalmly, 900); }
  function watchPage() {
    scan();
    new MutationObserver(scanSoon).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['src', 'data-src'] });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', watchPage); else watchPage();
  window.addEventListener('load', scanSoon);

  var playlist = /mpegurl|dash\+xml/i;
  var realOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function () {
    this.addEventListener('load', function () {
      try {
        var text = this.responseType === '' || this.responseType === 'text';
        if (playlist.test(this.getResponseHeader('content-type') || '') || (text && this.responseText.slice(0, 7) === '#EXTM3U')) {
          send('stream', { u: this.responseURL });
        } else if (textType.test(this.getResponseHeader('content-type') || '') || (text && /^\uFEFF?WEBVTT/.test(this.responseText.slice(0, 7)))) {
          report('track', { u: this.responseURL });
        }
      } catch (e) {}
    });
    return realOpen.apply(this, arguments);
  };
  var realFetch = window.fetch;
  if (realFetch) {
    window.fetch = function () {
      return realFetch.apply(this, arguments).then(function (response) {
        try {
          if (playlist.test(response.headers.get('content-type') || '')) send('stream', { u: response.url });
          if (textType.test(response.headers.get('content-type') || '')) report('track', { u: response.url });
        } catch (e) {}
        return response;
      });
    };
  }
})();
