// What a site says about itself when it is added to the home screen.
(function () {
  function meta(name) {
    var tag = document.querySelector('meta[name="' + name + '"],meta[property="' + name + '"]');
    return tag ? tag.content || '' : '';
  }
  var manifest = document.querySelector('link[rel="manifest"]');
  return JSON.stringify({
    name: meta('application-name') || meta('apple-mobile-web-app-title') || meta('og:site_name') || document.title,
    color: meta('theme-color'),
    manifest: manifest ? manifest.href : '',
    icons: Array.from(document.querySelectorAll('link[rel~="icon"],link[rel^="apple-touch-icon"]')).slice(0, 20).map(function (link) {
      var size = link.getAttribute('sizes') || '';
      return { src: link.href, sizes: size || (link.rel.indexOf('apple') === 0 ? '180x180' : '') };
    })
  });
})()
