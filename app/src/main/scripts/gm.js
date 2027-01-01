// Runs one user script on the pages it is meant for, and gives it the helpers that such scripts expect.
(function (bulls) {
  var address = location.href.split('#')[0];
  if (!/^https?:/.test(address) || (!bulls.frames && window.top !== window)) return;
  if (bulls.skip.some(function (host) { return location.hostname === host || location.hostname === 'www.' + host; })) return;
  function fits(rule) { try { return new RegExp(rule).test(address); } catch (e) { return false; } }
  if (!bulls.on.some(fits) || bulls.not.some(fits)) return;
  var ran = window.__bullsRan || (window.__bullsRan = {});
  if (ran[bulls.id]) return;
  ran[bulls.id] = true;

  var box = 'bulls:' + bulls.id + ':';
  function addStyle(css) {
    // A sheet made this way is also allowed on sites that forbid foreign styles.
    try {
      var sheet = new CSSStyleSheet();
      sheet.replaceSync(css);
      document.adoptedStyleSheets = document.adoptedStyleSheets.concat(sheet);
    } catch (e) { /* the element below is enough */ }
    var style = document.createElement('style');
    style.textContent = css;
    (document.head || document.documentElement || document).appendChild(style);
    return style;
  }
  function getValue(key, other) {
    try { var text = localStorage.getItem(box + key); return text === null ? other : JSON.parse(text); } catch (e) { return other; }
  }
  function setValue(key, value) { try { localStorage.setItem(box + key, JSON.stringify(value)); } catch (e) { /* the site allows no storage */ } }
  function deleteValue(key) { try { localStorage.removeItem(box + key); } catch (e) { /* the same */ } }
  function listValues() {
    try { return Object.keys(localStorage).filter(function (key) { return key.indexOf(box) === 0; }).map(function (key) { return key.slice(box.length); }); } catch (e) { return []; }
  }
  function openInTab(url) { return window.open(url, '_blank'); }
  function setClipboard(text) { if (navigator.clipboard) navigator.clipboard.writeText(String(text)).catch(function () {}); }
  function log() { console.log.apply(console, arguments); }
  // Only what the site itself may load. More would need rights that no page should have.
  function request(details) {
    fetch(details.url, { method: details.method || 'GET', headers: details.headers, body: details.data }).then(function (answer) {
      return answer.text().then(function (text) {
        var result = { status: answer.status, statusText: answer.statusText, responseText: text, response: text, finalUrl: answer.url, readyState: 4 };
        if (details.responseType === 'json') try { result.response = JSON.parse(text); } catch (e) { result.response = null; }
        if (details.onload) details.onload(result);
      });
    }).catch(function (error) { if (details.onerror) details.onerror({ status: 0, error: String(error) }); });
  }
  function nothing() {}
  function later(work) { return function () { var all = arguments; return Promise.resolve().then(function () { return work.apply(null, all); }); }; }
  var info = { script: { name: bulls.name, version: bulls.version }, scriptHandler: 'Bull Browser', version: '1.0' };
  var GM = {
    info: info, addStyle: later(addStyle), getValue: later(getValue), setValue: later(setValue), deleteValue: later(deleteValue), listValues: later(listValues),
    openInTab: openInTab, setClipboard: setClipboard, xmlHttpRequest: request, registerMenuCommand: nothing, notification: nothing, log: log
  };
  function start() {
    try {
      bulls.run.call(window, info, GM, addStyle, getValue, setValue, deleteValue, listValues, openInTab, setClipboard, log, request, nothing, nothing, window);
    } catch (error) { console.error(bulls.name + ': ' + (error && error.stack || error)); }
  }
  if (bulls.at === 'START') start();
  else if (bulls.at === 'END') { if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start(); }
  else if (document.readyState === 'complete') start();
  else window.addEventListener('load', function () { setTimeout(start, 0); });
})
