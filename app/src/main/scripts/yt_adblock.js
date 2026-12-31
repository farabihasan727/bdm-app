// BULL_YT_ADBLOCK_VERSION: 2026.12.30.1
// Removes ads from YouTube pages opened in BULLS. Runs before YouTube's own scripts.
// To publish a change: edit this file, raise the version number above, and upload it to GitHub.
(function () {
  'use strict';
  if (window.__bullYtAdblockLoaded) return;
  window.__bullYtAdblockLoaded = true;
  if (!/(^|\.)youtube\.com$/.test(location.hostname)) return;

  // ---------------------------------------------------------------- Ad data
  var AD_KEYS = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams'];
  var AD_TEXT = /"(adPlacements|playerAds|adSlots|adBreakHeartbeatParams|adClientParams)"/;
  var API = /\/youtubei\/v1\/(player|next|get_watch|reel\/)/;
  var realLengths = []; // Lengths of the real videos seen so far, so none is ever mistaken for an ad.

  function rememberLength(text) {
    var seconds = Number(text);
    if (seconds > 0 && realLengths.indexOf(seconds) < 0) realLengths = realLengths.concat(seconds).slice(-30);
  }

  function isAdShort(entry) {
    var end = entry && entry.command && entry.command.reelWatchEndpoint;
    return !!(end && end.adClientParams && end.adClientParams.isAd);
  }

  // Deletes the ad fields wherever they are and leaves everything else untouched.
  function prune(value, depth) {
    if (!value || typeof value !== 'object' || depth > 14) return value;
    if (Array.isArray(value)) {
      for (var i = 0; i < value.length; i++) prune(value[i], depth + 1);
      return value;
    }
    AD_KEYS.forEach(function (key) { if (key in value) delete value[key]; });
    if (Array.isArray(value.entries)) value.entries = value.entries.filter(function (entry) { return !isAdShort(entry); });
    var details = value.videoDetails;
    if (details && details.lengthSeconds) rememberLength(details.lengthSeconds);
    for (var name in value) prune(value[name], depth + 1);
    return value;
  }

  // Returns the same text when there is nothing to remove, or when it is not JSON after all.
  function cleanText(text) {
    try {
      if (typeof text !== 'string') return text;
      var prefix = /^\)\]\}'\s*/.exec(text);
      var body = prefix ? text.slice(prefix[0].length) : text;
      if (!AD_TEXT.test(body)) {
        var length = /"lengthSeconds":"(\d+)"/.exec(body);
        if (length) rememberLength(length[1]);
        return text;
      }
      return (prefix ? prefix[0] : '') + JSON.stringify(prune(JSON.parse(body), 0));
    } catch (e) {
      return text;
    }
  }

  function guardVariable(name) {
    var current;
    try {
      current = prune(window[name], 0);
      Object.defineProperty(window, name, {
        configurable: true,
        enumerable: true,
        get: function () { return current; },
        set: function (value) { current = prune(value, 0); }
      });
    } catch (e) {}
  }
  guardVariable('ytInitialPlayerResponse');
  guardVariable('ytInitialReelWatchSequenceResponse');

  // ---------------------------------------------------------------- fetch
  // A Proxy keeps the function looking like the browser's own one.
  var realFetch = window.fetch;
  if (realFetch && window.Proxy) {
    window.fetch = new Proxy(realFetch, {
      apply: function (target, self, args) {
        var answer = Reflect.apply(target, self, args);
        var address = '';
        try { address = String(args[0] && args[0].url || args[0]); } catch (e) {}
        if (!API.test(address)) return answer;
        return answer.then(function (response) {
          if (!response.ok) return response;
          return response.clone().text().then(function (text) {
            var clean = cleanText(text);
            if (clean === text) return response;
            var headers = new Headers(response.headers);
            headers.delete('content-length');
            headers.delete('content-encoding');
            var copy = new Response(clean, { status: response.status, statusText: response.statusText, headers: headers });
            try {
              Object.defineProperty(copy, 'url', { value: response.url });
              Object.defineProperty(copy, 'type', { value: response.type });
            } catch (e) {}
            return copy;
          }).catch(function () { return response; });
        });
      }
    });
  }

  // ---------------------------------------------------------------- XMLHttpRequest
  var XHR = window.XMLHttpRequest && window.XMLHttpRequest.prototype;
  if (XHR && window.Proxy && window.WeakMap) {
    var requests = new WeakMap();
    XHR.open = new Proxy(XHR.open, {
      apply: function (target, self, args) {
        try { requests.set(self, { wanted: API.test(String(args[1])) }); } catch (e) {}
        return Reflect.apply(target, self, args);
      }
    });
    ['responseText', 'response'].forEach(function (name) {
      var field = Object.getOwnPropertyDescriptor(XHR, name);
      if (!field || !field.get) return;
      Object.defineProperty(XHR, name, {
        configurable: true,
        enumerable: field.enumerable,
        get: new Proxy(field.get, {
          apply: function (target, self, args) {
            var value = Reflect.apply(target, self, args);
            var state = requests.get(self);
            if (!state || !state.wanted || self.readyState !== 4 || !value) return value;
            if (!('clean' in state)) {
              state.clean = typeof value === 'string' ? cleanText(value)
                : self.responseType === 'json' ? prune(value, 0) : value;
            }
            return state.clean;
          }
        })
      });
    });
  }

  // ---------------------------------------------------------------- Page elements
  var HIDDEN = [
    'ytm-promoted-sparkles-web-renderer', 'ytm-promoted-video-renderer', 'ad-slot-renderer', 'ytd-ad-slot-renderer',
    'ytm-companion-slot', 'ytm-statement-banner-renderer', '.ytp-ad-overlay-container', '.ytp-ad-message-container',
    'ytm-in-feed-ad-layout-renderer', 'ytd-in-feed-ad-layout-renderer', 'ytm-reel-shelf-renderer[is-ad]',
    'ytd-promoted-sparkles-web-renderer', 'ytd-display-ad-renderer', 'ytd-banner-promo-renderer', '#masthead-ad', '#player-ads'
  ];
  // Kept apart: a browser that does not know :has() would drop the whole rule.
  var EMPTY_BOXES = ['ytm-rich-item-renderer:has(ad-slot-renderer)', 'ytd-rich-item-renderer:has(ytd-ad-slot-renderer)'];

  function addStyle() {
    var home = document.head || document.documentElement;
    if (!home || document.getElementById('bull-yt-style')) return;
    var style = document.createElement('style');
    style.id = 'bull-yt-style';
    style.textContent = HIDDEN.join(',') + '{display:none !important;}\n' + EMPTY_BOXES.join(',') + '{display:none !important;}';
    home.appendChild(style);
  }

  // ---------------------------------------------------------------- Ads that slip through
  var SKIP = '.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytm-skip-ad-button';
  var WARNING = 'ytd-enforcement-message-view-model,ytm-enforcement-message-view-model';
  var player = null, playerWatcher = null, adTimer = 0, mutedBefore = null;

  function adIsShowing() {
    return !!player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
  }

  function handleAd() {
    var video = player && player.querySelector('video');
    if (!adIsShowing()) {
      clearInterval(adTimer);
      adTimer = 0;
      if (video && mutedBefore !== null) video.muted = mutedBefore;
      mutedBefore = null;
      return;
    }
    if (video) {
      if (mutedBefore === null) mutedBefore = video.muted;
      video.muted = true;
      var length = video.duration;
      // If the length matches a real video, the page is only slow to remove its ad label.
      var isRealVideo = realLengths.some(function (seconds) { return Math.abs(length - seconds) < 2; });
      if (isFinite(length) && length > 0 && !isRealVideo && video.currentTime < length - 0.2) video.currentTime = length;
    }
    var buttons = document.querySelectorAll(SKIP);
    for (var i = 0; i < buttons.length; i++) if (buttons[i].offsetParent !== null) buttons[i].click();
  }

  function onPlayerChange() {
    if (!adIsShowing() && !adTimer) return;
    if (!adTimer && adIsShowing()) adTimer = setInterval(handleAd, 300);
    handleAd();
  }

  function closeWarning() {
    var warning = document.querySelector(WARNING);
    if (!warning) return;
    var dialog = warning.closest('tp-yt-paper-dialog,ytm-popup-container,.dialog-container,dialog') || warning;
    dialog.remove();
    var shades = document.querySelectorAll('tp-yt-iron-overlay-backdrop,.dialog-backdrop');
    for (var i = 0; i < shades.length; i++) shades[i].remove();
    if (document.body) document.body.style.removeProperty('overflow');
    var video = document.querySelector('video');
    if (video && video.paused) { var start = video.play(); if (start && start.catch) start.catch(function () {}); }
  }

  // The player itself is watched closely. The rest of the page is looked at twice a second at most, to save battery.
  function look() {
    waiting = 0;
    addStyle();
    closeWarning();
    var found = document.querySelector('#movie_player,.html5-video-player');
    if (found === player) return;
    if (playerWatcher) playerWatcher.disconnect();
    player = found;
    if (!player) return;
    playerWatcher = new MutationObserver(onPlayerChange);
    playerWatcher.observe(player, { attributes: true, attributeFilter: ['class'] });
    onPlayerChange();
  }
  var waiting = 0;
  function lookSoon() { if (!waiting) waiting = setTimeout(look, 500); }

  function start() {
    look();
    new MutationObserver(lookSoon).observe(document.documentElement, { childList: true, subtree: true });
  }
  if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
})();
