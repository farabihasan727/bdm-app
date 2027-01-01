// Gets a page ready for one long picture: bars that stay on the screen would be in every part of it.
(function () {
  var moved = [];
  function set(part, name, value) {
    moved.push([part, name, part.style.getPropertyValue(name), part.style.getPropertyPriority(name)]);
    part.style.setProperty(name, value, 'important');
  }
  function each(kind, work) {
    document.querySelectorAll('body *').forEach(function (part) { if (getComputedStyle(part).position === kind) work(part); });
  }
  window.__bullsShot = {
    first: function () {
      set(document.documentElement, 'scroll-behavior', 'auto');
      each('sticky', function (part) { set(part, 'position', 'static'); });
      // At the bottom of the first part they would end up in the middle of the page.
      each('fixed', function (part) { if (part.getBoundingClientRect().top > innerHeight / 2) set(part, 'visibility', 'hidden'); });
    },
    // The bars at the top belong into the first part only.
    rest: function () { each('fixed', function (part) { set(part, 'visibility', 'hidden'); }); },
    end: function () {
      moved.reverse().forEach(function (one) { one[0].style.setProperty(one[1], one[2], one[3]); });
      delete window.__bullsShot;
    }
  };
  window.__bullsShot.first();
})()
