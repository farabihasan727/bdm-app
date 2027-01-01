// For sites where the user wants to select, copy and paste although the site forbids it. Runs only there.
(function () {
  if (window.__bullsCopy) { window.__bullsCopy.on(); return; }
  var isOn = true, style = null;
  // First in line, so the page never hears of it and cannot say no. The browser then does what it always does.
  function keep(event) { if (isOn) event.stopImmediatePropagation(); }
  ['copy', 'cut', 'paste', 'contextmenu', 'selectstart', 'dragstart'].forEach(function (name) {
    window.addEventListener(name, keep, true);
  });
  window.addEventListener('keydown', function (event) {
    if ((event.ctrlKey || event.metaKey) && /^[acvx]$/i.test(event.key)) keep(event);
  }, true);
  function dress() {
    if (!isOn || (style && style.isConnected) || !document.documentElement) return;
    style = document.createElement('style');
    style.textContent = '*,*::before,*::after{-webkit-user-select:text!important;user-select:text!important;-webkit-touch-callout:default!important}';
    (document.head || document.documentElement).appendChild(style);
  }
  window.__bullsCopy = {
    on: function () { isOn = true; dress(); },
    off: function () { isOn = false; if (style) style.remove(); style = null; }
  };
  dress();
  document.addEventListener('DOMContentLoaded', dress);
})();
