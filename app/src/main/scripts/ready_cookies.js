// ==UserScript==
// @name         Hide cookie questions
// @description  Removes the boxes that ask about cookies, and lets the page scroll again.
// @version      1.0
// @match        *://*/*
// @run-at       document-start
// @noframes
// ==/UserScript==
var known = '#onetrust-consent-sdk,#CybotCookiebotDialog,#CybotCookiebotDialogBodyUnderlay,.qc-cmp2-container,#qc-cmp2-container,#didomi-host,.fc-consent-root,#sp_message_container,[id^="sp_message_container"],#usercentrics-root,#usercentrics-cmp-ui,.cky-consent-container,.cky-overlay,#cookiescript_injected,#cookie-law-info-bar,.cli-modal-backdrop,#cmplz-cookiebanner-container,.cmplz-cookiebanner,#truste-consent-track,.truste_overlay,.truste_box_overlay,#iubenda-cs-banner,#osano-cm-window,.osano-cm-window,#klaro .cookie-modal,#klaro .cookie-notice,#cookiefirst-root,#axeptio_overlay,.cc-window.cc-banner,#gdpr-cookie-message,#tarteaucitronRoot,#cookie-banner,#cookie-notice,.cookie-banner,.cookie-consent,#cookie-consent,#cookieConsent';
GM_addStyle(known + '{display:none!important}');
// Some sites stop the page from scrolling while they ask.
document.addEventListener('DOMContentLoaded', function () {
  var tries = 0;
  var timer = setInterval(function () {
    if (++tries > 10) return clearInterval(timer);
    if (!document.querySelector(known)) return;
    [document.documentElement, document.body].forEach(function (part) {
      if (part && getComputedStyle(part).overflowY === 'hidden') part.style.setProperty('overflow-y', 'auto', 'important');
      if (part && getComputedStyle(part).position === 'fixed') part.style.setProperty('position', 'static', 'important');
    });
    clearInterval(timer);
  }, 500);
});
