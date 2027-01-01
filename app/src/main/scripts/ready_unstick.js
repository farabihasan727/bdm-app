// ==UserScript==
// @name         Free the screen
// @description  Bars that stay on the screen while you scroll go away with the page.
// @version      1.0
// @match        *://*/*
// @run-at       document-idle
// @noframes
// ==/UserScript==
function free() {
  // Only at the edges and only bars: a player or a menu in the middle stays as it is.
  [[2, 2], [innerWidth - 2, 2], [2, innerHeight - 2], [innerWidth - 2, innerHeight - 2]].forEach(function (point) {
    document.elementsFromPoint(point[0], point[1]).forEach(function (part) {
      var look = getComputedStyle(part);
      if (look.position !== 'fixed' && look.position !== 'sticky') return;
      var size = part.getBoundingClientRect();
      if (size.width < innerWidth * 0.8 || size.height > innerHeight * 0.4) return;
      if (look.position === 'sticky') part.style.setProperty('position', 'relative', 'important');
      else if (size.top < innerHeight / 2) part.style.setProperty('position', 'absolute', 'important');
      else part.style.setProperty('display', 'none', 'important');
    });
  });
}
var waiting = 0;
addEventListener('scroll', function () { clearTimeout(waiting); waiting = setTimeout(free, 120); }, { passive: true });
free();
