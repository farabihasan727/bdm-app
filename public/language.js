// Runs before the page is drawn, so the wrong language never flashes. The choice stays in this browser only.
(function () {
  var saved = null;
  try { saved = localStorage.getItem('language'); } catch (e) { /* Private windows can refuse it. */ }
  var bangla = /^bn/i.test(navigator.language || '');
  try { bangla = bangla || Intl.DateTimeFormat().resolvedOptions().timeZone === 'Asia/Dhaka'; } catch (e) { /* An old browser. */ }
  document.documentElement.lang = saved === 'bn' || saved === 'en' ? saved : bangla ? 'bn' : 'en';
})();
