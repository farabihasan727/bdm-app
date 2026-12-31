// Fills in what changes: the newest version, the number of downloads, the history and the code of the file.
const REPOSITORY = 'farabihasan727/bdm-app';
const MAIN = 'BDM.apk';
const OLD = 'BDM-old-32bit-phones.apk';

const $ = (name) => document.querySelector(`[data-${name}]`);
const isBangla = () => document.documentElement.lang === 'bn';
const locale = () => (isBangla() ? 'bn-BD' : 'en-GB');
const both = (bn, en) => (isBangla() ? bn : en);
const number = (value, options) => new Intl.NumberFormat(locale(), options).format(value);
const date = (text) => new Intl.DateTimeFormat(locale(), { day: 'numeric', month: 'long', year: 'numeric' }).format(new Date(text));
const digits = (text) => (isBangla() ? text.replace(/\d/g, (d) => '০১২৩৪৫৬৭৮৯'[d]) : text);

let versions = [];
let android = null;

function sizeOf(bytes) {
  return `${number(bytes / 1e6, { maximumFractionDigits: 0 })} MB`;
}

/** Only links to this project's own files are ever put on the page. */
function link(file) {
  const address = file?.browser_download_url ?? '';
  return address.startsWith(`https://github.com/${REPOSITORY}/releases/download/`) ? address : null;
}

function read(releases) {
  return releases
    .filter((release) => !release.draft && !release.prerelease)
    .map((release) => {
      const files = (release.assets ?? []).filter((file) => file.name.endsWith('.apk'));
      return {
        name: release.tag_name.replace(/^v/, ''),
        date: release.published_at,
        notes: release.body ?? '',
        main: files.find((file) => file.name === MAIN),
        old: files.find((file) => file.name === OLD),
        downloads: files.reduce((sum, file) => sum + file.download_count, 0),
      };
    })
    .filter((version) => version.main);
}

/** The points under "## বাংলা" or "## English" in the text of the release. */
function points(notes) {
  const part = notes.split(/^## +/m).find((text) => text.startsWith(both('বাংলা', 'English'))) ?? '';
  return part.split('\n').filter((line) => /^[-*] /.test(line)).map((line) => line.slice(2).trim());
}

function show() {
  document.title = both('BULL DOWNLOAD MANAGER (BDM): Android ব্রাউজার ও ডাউনলোড ম্যানেজার', 'BULL DOWNLOAD MANAGER (BDM): browser and download manager for Android');
  if (android) {
    $('fits').textContent = android >= 8
      ? both(`আপনার ফোনে Android ${digits(String(android))} আছে, অ্যাপটি চলবে।`, `Your phone has Android ${android}, so the app will work.`)
      : both(`আপনার ফোনে Android ${digits(String(android))} আছে। অ্যাপটি চলতে অন্তত Android ৮ লাগে।`, `Your phone has Android ${android}. The app needs Android 8 or newer.`);
  }
  const newest = versions[0];
  if (!newest) return;

  $('facts').textContent = both(`সংস্করণ ${digits(newest.name)}, ${sizeOf(newest.main.size)}`, `Version ${newest.name}, ${sizeOf(newest.main.size)}`);
  if (link(newest.main)) [$('get'), ...document.querySelectorAll('[data-get-again]')].forEach((button) => { button.href = link(newest.main); });
  if (link(newest.old)) $('get-old').href = link(newest.old);

  const total = versions.reduce((sum, version) => sum + version.downloads, 0);
  $('count').hidden = false;
  $('total').hidden = total === 0;
  $('count-words').textContent = total === 0
    ? both('একদম নতুন। প্রথম ডাউনলোডটি আপনারই হতে পারে।', 'Brand new. Yours can be the first download.')
    : both('বার ডাউনলোড হয়েছে', total === 1 ? 'download so far' : 'downloads so far');
  countTo(total);

  const list = points(newest.notes);
  $('news').hidden = list.length === 0 && versions.length < 2;
  $('news-list').replaceChildren(...list.map((text) => Object.assign(document.createElement('li'), { textContent: text })));
  $('versions').hidden = false;
  $('rows').replaceChildren(...versions.slice(0, 10).map((version) => {
    const row = document.createElement('tr');
    const name = Object.assign(document.createElement('th'), { scope: 'row', textContent: digits(version.name) });
    const day = Object.assign(document.createElement('td'), { textContent: date(version.date) });
    const count = Object.assign(document.createElement('td'), { className: 'number', textContent: number(version.downloads) });
    row.append(name, day, count);
    return row;
  }));

  const sum = /^sha256:([0-9a-f]{64})$/.exec(newest.main.digest ?? '')?.[1];
  if (sum) {
    $('sum').textContent = sum;
    $('copy-sum').hidden = false;
  }
}

/** Runs up to the number once. After that it only changes the digits, for the other language. */
let counted = false;
function countTo(total) {
  const from = performance.now();
  const isStill = counted || total < 10 || matchMedia('(prefers-reduced-motion: reduce)').matches;
  counted = true;
  const step = (now) => {
    const part = isStill ? 1 : Math.min(1, (now - from) / 1100);
    $('total').textContent = number(Math.round(total * (1 - (1 - part) ** 3)));
    if (part < 1) requestAnimationFrame(step);
  };
  step(from);
}

async function ask(address) {
  const answer = await fetch(address, { signal: AbortSignal.timeout?.(10000) });
  if (!answer.ok) throw new Error(`${answer.status}`);
  return read(await answer.json());
}

async function load() {
  try {
    versions = await ask('/api/release');
  } catch {
    try {
      versions = await ask(`https://api.github.com/repos/${REPOSITORY}/releases?per_page=100`);
    } catch {
      return; // The download button still works: GitHub itself leads it to the newest file.
    }
  }
  show();
}

let quiet;
function tell(text) {
  $('told').textContent = text;
  clearTimeout(quiet);
  quiet = setTimeout(() => { $('told').textContent = ''; }, 3000);
}

async function copy(text, done) {
  try {
    await navigator.clipboard.writeText(text);
    tell(done);
  } catch {
    tell(both('কপি করা গেল না। লেখাটি চেপে ধরে কপি করুন।', 'Could not copy it. Press and hold the text to copy it.'));
  }
}

$('language').addEventListener('click', () => {
  document.documentElement.lang = both('en', 'bn');
  try { localStorage.setItem('language', document.documentElement.lang); } catch { /* Then only for this visit. */ }
  show();
  horizon();
});

$('get').addEventListener('click', () => {
  const button = $('get');
  if (button.classList.contains('running')) return;
  // Every part arrives in its own time, as in the app.
  button.querySelectorAll('.parts i').forEach((part, i) => part.style.setProperty('--time', `${[1.1, 1.7, 0.9, 1.5, 1.9, 1.2, 1.6, 1.0][i]}s`));
  button.classList.add('running');
  const labels = button.querySelectorAll('[data-label]');
  labels[0].textContent = 'ডাউনলোড শুরু হয়েছে';
  labels[1].textContent = 'Your download has started';
  setTimeout(() => document.getElementById('install').scrollIntoView(), 2100);
});

$('copy-sum').addEventListener('click', () => copy($('sum').textContent, both('কোড কপি হয়েছে', 'Code copied')));

$('share').addEventListener('click', async () => {
  const address = location.origin + location.pathname;
  if (navigator.share) {
    try { await navigator.share({ title: 'BULL DOWNLOAD MANAGER', url: address }); } catch { /* Closed again. */ }
  } else {
    copy(address, both('লিংক কপি হয়েছে', 'Link copied'));
  }
});

/** The sky ends in the middle of the button, but never cuts through the words beside it. */
function horizon() {
  const button = $('get').getBoundingClientRect();
  const words = document.querySelector('.words').getBoundingClientRect();
  document.body.style.setProperty('--horizon', `${scrollY + Math.max(button.top + button.height / 2, words.bottom + 20)}px`);
}
new ResizeObserver(horizon).observe(document.body);
horizon();

// The small button comes when the large one has left the screen, and goes again before the last one.
const near = { hero: true, end: false };
const watch = (name, element) => new IntersectionObserver(([entry]) => {
  near[name] = entry.isIntersecting;
  $('near').classList.toggle('here', !near.hero && !near.end);
}).observe(element);
watch('hero', $('get'));
watch('end', document.querySelector('footer'));

const isPhone = /Android/i.test(navigator.userAgent);
if (isPhone) {
  navigator.userAgentData?.getHighEntropyValues(['platformVersion']).then((phone) => {
    android = parseInt(phone.platformVersion, 10) || null;
    show();
  }).catch(() => {});
} else {
  import('./qr.js').then(({ qr }) => {
    $('code').firstElementChild.replaceChildren(qr(location.origin + location.pathname));
    $('code').hidden = false;
  }).catch(() => {});
}

show();
load();
