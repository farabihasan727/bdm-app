// Watches sign-in forms for the password manager. It runs only in the page itself, never in embedded frames, only on
// https, and never in incognito tabs. "bdmLogin" must match LoginScript.BRIDGE. It reports to the app and to nobody else.
(function () {
  'use strict';
  if (window !== window.top || location.protocol !== 'https:' || window.__bdmLogin) return;
  var bridge = window.bdmLogin;
  if (!bridge) return;
  Object.defineProperty(window, '__bdmLogin', { value: true });

  var writeValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  // An "eye" button turns a password field into a text field. It is still one.
  var seen = new WeakSet();
  var lastUser = '', shown = false, waiting = null, timer = 0;

  function send(message) {
    try { bridge.postMessage(JSON.stringify(message)); } catch (e) {}
  }
  function isVisible(field) {
    if (!field.isConnected || field.disabled || field.getClientRects().length === 0) return false;
    var style = getComputedStyle(field);
    return style.visibility !== 'hidden' && style.display !== 'none' && Number(style.opacity) > 0.01;
  }
  function hint(field) {
    return ((field.getAttribute('autocomplete') || '') + ' ' + field.name + ' ' + field.id).toLowerCase();
  }
  // Codes from messages and the numbers on bank cards are typed into the same kind of field.
  function isPassword(field) {
    if (field.type === 'password') seen.add(field);
    return seen.has(field) && !/one-time-code|cc-|\botp\b|cvv|cvc|security.?code/.test(hint(field));
  }
  function passwordFields() {
    return Array.prototype.filter.call(document.querySelectorAll('input'), function (field) {
      return isPassword(field) && isVisible(field);
    });
  }
  function isNew(field) { return /new-password/.test(field.getAttribute('autocomplete') || ''); }
  function mayBeUser(field) { return /^(text|email|tel|)$/.test(field.type) && !seen.has(field) && !/search|captcha|one-time-code|\botp\b/.test(hint(field)); }

  // The field for the name is the closest one before the password. One that says what it is wins.
  function userField(password) {
    var area = password.form || document;
    var before = Array.prototype.filter.call(area.querySelectorAll('input'), function (field) {
      return mayBeUser(field) && isVisible(field) && (field.compareDocumentPosition(password) & Node.DOCUMENT_POSITION_FOLLOWING);
    });
    for (var i = before.length - 1; i >= 0; i--) if (/username|email/.test(before[i].getAttribute('autocomplete') || '')) return before[i];
    return before[before.length - 1] || null;
  }
  // Some sites ask for the name first and for the password on the next step. They keep the name in a hidden field.
  function userOf(password) {
    var field = userField(password);
    if (field && field.value.trim()) return field.value.trim();
    var hidden = (password.form || document).querySelector('input[autocomplete~="username"],input[type="email"],input[name="email"],input[name="username"]');
    return (hidden && !seen.has(hidden) && hidden.value.trim()) || lastUser;
  }

  // Which of several fields holds the password that counts: "old, new, repeat" or "new, repeat".
  function chosen(fields) {
    var filled = fields.filter(function (field) { return field.value; });
    if (filled.length < 2) return filled[0] || null;
    var last = filled[filled.length - 1];
    if (last.value === filled[filled.length - 2].value) return last;
    return filled.filter(isNew)[0] || (filled.length === 2 ? filled[0] : null);
  }

  function remember(area) {
    var fields = passwordFields().filter(function (field) { return !area || area === document || area.contains(field) || field.form === area; });
    var password = chosen(fields);
    if (!password) return;
    var user = userOf(password);
    if (!user) return;
    // Pressing Enter also counts as a click and as a submit. The app hears of it once.
    var isSame = waiting && waiting.user === user && waiting.password === password.value;
    waiting = { field: password, user: user, password: password.value, place: location.pathname, until: Date.now() + 15000 };
    if (!isSame) send({ t: 'login', u: user, p: password.value, n: document.title });
    clearInterval(timer);
    // The app asks only after the form is gone. While it is still there, the site has probably refused the password.
    timer = setInterval(watch, 400);
  }
  function watch() {
    if (!waiting) return clearInterval(timer);
    if (!isVisible(waiting.field) || location.pathname !== waiting.place) {
      waiting = null;
      clearInterval(timer);
      send({ t: 'gone' });
    } else if (Date.now() > waiting.until) {
      waiting = null;
      clearInterval(timer);
      send({ t: 'kept' });
    }
  }

  document.addEventListener('submit', function (event) { remember(event.target); }, true);
  document.addEventListener('keydown', function (event) {
    if (event.key === 'Enter' && event.target instanceof HTMLInputElement && isPassword(event.target)) remember(event.target.form || document);
  }, true);
  // Pages without a real form send the password when a button is pressed.
  document.addEventListener('click', function (event) {
    var button = event.target instanceof Element && event.target.closest('button,input[type="submit"],input[type="button"],input[type="image"],[role="button"]');
    if (!button) return;
    remember(button.form || document);
  }, true);
  document.addEventListener('change', function (event) {
    var field = event.target;
    if (field instanceof HTMLInputElement && mayBeUser(field) && /user|mail|login|phone|identifier/.test(hint(field) + ' ' + field.type)) lastUser = field.value.trim().slice(0, 200);
  }, true);

  function look() {
    var fields = passwordFields().filter(function (field) { return !isNew(field); });
    if (fields.length > 0 === shown) return;
    shown = fields.length > 0;
    send({ t: shown ? 'form' : 'noform' });
  }
  var planned = 0;
  function plan() {
    if (planned) return;
    planned = setTimeout(function () { planned = 0; look(); }, 300);
  }
  new MutationObserver(plan).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style', 'type', 'hidden', 'disabled'] });
  look();

  // Written like a person typing: through the browser's own setter, with the events that React, Vue and Angular wait for.
  function write(field, value) {
    field.focus();
    writeValue.call(field, value);
    field.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertReplacementText', data: value }));
    field.dispatchEvent(new Event('change', { bubbles: true }));
  }
  bridge.onmessage = function (event) {
    var login;
    try { login = JSON.parse(event.data); } catch (e) { return; }
    if (login.t !== 'fill') return;
    var password = passwordFields().filter(function (field) { return !isNew(field); })[0];
    if (!password) return;
    var user = userField(password);
    if (user && login.u && !user.readOnly) write(user, login.u);
    write(password, login.p);
    password.blur();
  };
})();
