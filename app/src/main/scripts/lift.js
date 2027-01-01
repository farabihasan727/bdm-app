// The bar of the browser floats over the lower end of the page. What a site has fixed down there, such as its own menu,
// moves up just as far, so that it can still be seen and tapped.
(function () {
  if (window.__bullsLift) return;
  var part = 0, lifted = [];
  function shiftOf(element) {
    for (var i = 0; i < lifted.length; i++) if (lifted[i].element === element) return lifted[i].by;
    return 0;
  }
  function put(one, by) {
    if (one.by === by) return;
    one.by = by;
    var style = one.element.style;
    if (!by) {
      style.translate = one.old;
      return;
    }
    style.setProperty('translate', one.x + ' calc(' + one.y + ' - ' + by + 'px)', 'important');
  }
  function add(element, by) {
    for (var i = 0; i < lifted.length; i++) if (lifted[i].element === element) return put(lifted[i], by);
    var now = getComputedStyle(element).translate;
    var ways = !now || now === 'none' ? [] : now.split(' ');
    var one = { element: element, old: element.style.translate, x: ways[0] || '0px', y: ways[1] || '0px', by: 0 };
    lifted.push(one);
    put(one, by);
  }
  function look() {
    lifted = lifted.filter(function (one) { return one.element.isConnected; });
    var height = innerHeight, by = Math.round(part * height);
    if (!by) {
      lifted.forEach(function (one) { put(one, 0); });
      lifted = [];
      return;
    }
    var found = [];
    [0.08, 0.5, 0.92].forEach(function (x) {
      [height - 3, height - by / 2, height - by - 3].forEach(function (y) {
        document.elementsFromPoint(x * innerWidth, y).forEach(function (element) {
          // The outermost one that is fixed: everything in it goes with it.
          var fixed = null;
          for (var box = element; box && box !== document.body && box !== document.documentElement; box = box.parentElement) {
            if (getComputedStyle(box).position === 'fixed') fixed = box;
          }
          if (!fixed || found.indexOf(fixed) >= 0) return;
          var place = fixed.getBoundingClientRect(), end = place.bottom + shiftOf(fixed), top = place.top + shiftOf(fixed);
          // A sheet over the whole page stays where it is, or its upper end would leave the screen.
          if (end > height - by + 1 && top > height * 0.1 && place.height > 0) found.push(fixed);
        });
      });
    });
    found.forEach(function (element) { add(element, by); });
    lifted = lifted.filter(function (one) {
      if (found.indexOf(one.element) >= 0 || one.element.getBoundingClientRect().height === 0) return true;
      put(one, 0);
      return false;
    });
  }
  function safely() { try { if (!document.hidden) look(); } catch (e) { /* the page stays as it is */ } }
  window.__bullsLift = function (next) {
    part = next;
    safely();
  };
  // Menus that open after a tap, and those that come late.
  document.addEventListener('click', function () { if (part) setTimeout(safely, 350); }, true);
  setInterval(function () { if (part) safely(); }, 1500);
})();
