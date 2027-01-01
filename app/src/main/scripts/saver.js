// While the data saver is on: a video loads and plays only after the user has touched the page.
(function () {
  if (window.__bullsSaver || (typeof bullsSkip !== 'undefined' && bullsSkip.some(function (host) {
    return location.hostname === host || location.hostname.endsWith('.' + host);
  }))) return;
  window.__bullsSaver = true;
  var touched = 0, play = HTMLMediaElement.prototype.play;
  ['pointerdown', 'touchend', 'keydown'].forEach(function (name) {
    window.addEventListener(name, function (event) { if (event.isTrusted) touched = Date.now(); }, true);
  });
  function isMeant() { return Date.now() - touched < 5000 || (navigator.userActivation && navigator.userActivation.isActive); }
  HTMLMediaElement.prototype.play = function () {
    if (this.__bullsMeant || isMeant()) { this.__bullsMeant = true; return play.apply(this, arguments); }
    return Promise.reject(new DOMException('The data saver waits for a tap.', 'NotAllowedError'));
  };
  function calm(media) {
    if (media.__bullsMeant || media.__bullsCalm) return;
    media.__bullsCalm = true;
    if (isMeant()) return;
    media.autoplay = false;
    media.removeAttribute('autoplay');
    if (media.paused) media.preload = 'none';
  }
  new MutationObserver(function (changes) {
    changes.forEach(function (change) {
      change.addedNodes.forEach(function (node) {
        if (node instanceof HTMLMediaElement) calm(node);
        else if (node.querySelectorAll) node.querySelectorAll('video,audio').forEach(calm);
      });
    });
  }).observe(document, { childList: true, subtree: true });
  // Sites that ask for it send less by themselves.
  try { Object.defineProperty(NetworkInformation.prototype, 'saveData', { get: function () { return true; } }); } catch (e) { /* not in this Chrome */ }
})();
