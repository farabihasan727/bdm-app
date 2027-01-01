// Reading mode. ReaderScript.kt puts this behind Mozilla's Readability.js, inside one function, so nothing of it stays in
// the page. It works on a copy of the page. The page itself is only looked at.
function bdmReadPage() {
  try {
    if (!document.body || !/html/i.test(document.contentType || 'html')) return null;
    const copy = document.cloneNode(true);

    // The page has already chosen and loaded its pictures. The same files come from the cache, without using more data.
    const shown = document.getElementsByTagName('img');
    const copied = copy.getElementsByTagName('img');
    if (shown.length === copied.length) {
      for (let i = 0; i < shown.length; i++) {
        const address = shown[i].currentSrc;
        if (shown[i].naturalWidth < 80 || !/^https?:/i.test(address)) continue;
        const image = copied[i];
        image.setAttribute('src', address);
        image.removeAttribute('srcset');
        image.removeAttribute('sizes');
        const parent = image.parentNode;
        if (parent && parent.nodeName === 'PICTURE') parent.querySelectorAll('source').forEach((source) => source.remove());
      }
    }

    // Google Translate's own bars and windows. The translated words themselves are inside the page.
    if (/\.translate\.goog$/i.test(location.hostname)) {
      copy.querySelectorAll('[id^="goog-gt-"], #gt-nvframe, .goog-te-banner-frame, .goog-te-spinner-pos, .goog-te-balloon-frame, ' +
        'body > .skiptranslate, body > [class*="VIpgJd-"]').forEach((bar) => bar.remove());
    }

    const root = document.documentElement;
    const article = new Readability(copy).parse();
    if (!article || !article.content) return null;
    const text = (value) => (typeof value === 'string' ? value : '');
    return {
      title: text(article.title) || document.title,
      byline: text(article.byline),
      siteName: text(article.siteName),
      content: article.content,
      dir: text(article.dir) || getComputedStyle(root).direction,
      lang: text(article.lang) || root.lang,
    };
  } catch (e) {
    return null;
  }
}
