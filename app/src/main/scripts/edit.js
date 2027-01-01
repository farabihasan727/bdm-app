// Lets the user change the text of a page on this phone. Nothing is sent anywhere, and a reload brings the page back.
(function () {
  if (window.__bullsEdit) return;
  var isOn = false, style = null;
  // The page must not take the typing for its own shortcuts, and a tap on a link must only place the cursor.
  function keep(event) { if (isOn) event.stopImmediatePropagation(); }
  ['keydown', 'keypress', 'keyup', 'beforeinput', 'input', 'copy', 'cut', 'paste', 'contextmenu', 'selectstart',
    'mousedown', 'mouseup', 'pointerdown', 'pointerup', 'touchstart', 'touchend'].forEach(function (name) {
    window.addEventListener(name, keep, { capture: true, passive: true });
  });
  ['click', 'auxclick', 'submit', 'dragstart'].forEach(function (name) {
    window.addEventListener(name, function (event) { if (isOn) { event.preventDefault(); keep(event); } }, true);
  });
  window.__bullsEdit = {
    start: function () {
      isOn = true;
      style = document.createElement('style');
      style.textContent = '*{-webkit-user-select:text!important;user-select:text!important}';
      (document.head || document.documentElement).appendChild(style);
      document.designMode = 'on';
      return document.designMode === 'on' ? 1 : 0;
    },
    step: function (name) {
      return document.queryCommandEnabled(name) && document.execCommand(name) ? 1 : 0;
    },
    stop: function () {
      isOn = false;
      document.designMode = 'off';
      if (style) style.remove();
      style = null;
      getSelection().removeAllRanges();
      if (document.activeElement) document.activeElement.blur();
      return 1;
    }
  };
})();
