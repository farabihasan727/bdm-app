// The small working samples of the app on this page. Nothing here is downloaded, and nothing is sent anywhere.
{
  const one = (name) => document.querySelector(`[data-${name}]`);
  const calm = matchMedia('(prefers-reduced-motion: reduce)');

  // One file in eight parts.
  const SIZE = 248;
  const SPEEDS = [1.15, 0.8, 1.35, 0.95, 0.7, 1.25, 0.9, 1.05]; // Every part has its own.
  const task = one('task');
  const bars = [...task.querySelectorAll('.eight i')];
  const pause = one('pause');
  const net = one('net');
  let parts = SPEEDS.map(() => 0);
  let isPaused = false;
  let isOnline = true;
  let isSeen = false;
  let last = 0;
  let frame = 0;

  const isDone = () => parts.every((part) => part >= 1);

  function draw(speed) {
    const share = parts.reduce((sum, part) => sum + part, 0) / parts.length;
    bars.forEach((bar, i) => bar.style.setProperty('--part', parts[i]));
    const have = Math.round(share * SIZE);
    const line = isDone() ? `${SIZE} MB, Videos`
      : !isOnline ? `${have} of ${SIZE} MB, waiting for the internet`
      : isPaused ? `${have} of ${SIZE} MB, paused`
      : `${have} of ${SIZE} MB, ${speed.toFixed(1)} MB/s`;
    if (one('line').textContent !== line) one('line').textContent = line;
    task.classList.toggle('stopped', isPaused || !isOnline);
    task.classList.toggle('complete', isDone());
    task.classList.toggle('still', isPaused || isDone());
    pause.setAttribute('aria-label', isDone() ? 'Play again' : isPaused ? 'Continue' : 'Pause');
  }

  let shown = 0;
  let speed = 21;
  function step(now) {
    // Paused or offline since this picture was asked for: nothing moves any more.
    if (isPaused || !isOnline) {
      frame = 0;
      return draw(speed);
    }
    const seconds = Math.min(0.1, (now - last) / 1000);
    last = now;
    parts = parts.map((part, i) => Math.min(1, part + (seconds * SPEEDS[i]) / 11));
    if (now - shown > 450) {
      shown = now;
      const running = SPEEDS.reduce((sum, value, i) => sum + (parts[i] < 1 ? value : 0), 0);
      speed = running * 2.8 + Math.sin(now / 700) * 0.8;
    }
    draw(Math.max(0.4, speed));
    frame = 0;
    go();
  }

  function go() {
    if (frame || !isSeen || isPaused || !isOnline || isDone()) return draw(speed);
    if (last === 0 || performance.now() - last > 200) last = performance.now();
    frame = requestAnimationFrame(step);
  }

  pause.addEventListener('click', () => {
    if (isDone()) parts = SPEEDS.map(() => 0);
    else isPaused = !isPaused;
    go();
  });
  net.addEventListener('click', () => {
    isOnline = !isOnline;
    net.setAttribute('aria-checked', isOnline);
    go();
  });
  // Whoever asked for less motion starts it with the button.
  if (calm.matches) {
    isPaused = true;
    parts = [0.62, 0.41, 0.7, 0.5, 0.36, 0.66, 0.47, 0.55];
  }
  new IntersectionObserver(([entry]) => {
    isSeen = entry.isIntersecting;
    go();
  }, { threshold: 0.3 }).observe(task);
  draw(speed);

  // Ads on and off.
  one('block').addEventListener('click', () => {
    const isOn = one('ads').classList.toggle('clean');
    one('block').setAttribute('aria-checked', isOn);
  });

  // The line under the film, in both ways the app can write it.
  const choose = (group, button) => group.querySelectorAll('button').forEach((other) => other.setAttribute('aria-pressed', other === button));
  one('pick').addEventListener('click', ({ target }) => {
    const button = target.closest('button');
    if (!button) return;
    choose(one('pick'), button);
    const isEnglish = button.dataset.as === 'english';
    one('said').textContent = isEnglish ? 'How far will the boat go today?' : 'নৌকাটা আজ কত দূর যাবে?';
    one('said').lang = isEnglish ? 'en' : 'bn';
  });

  // A link from one of the two sites, and what the app shows for it.
  let looking = 0;
  one('from').addEventListener('click', ({ target }) => {
    const button = target.closest('button');
    if (!button) return;
    choose(one('from'), button);
    clearTimeout(looking);
    one('address').textContent = button.dataset.link;
    one('title').textContent = `${button.textContent} reel`;
    one('got').classList.add('empty');
  });
  one('fetch').addEventListener('click', () => {
    one('got').classList.add('empty');
    clearTimeout(looking);
    looking = setTimeout(() => one('got').classList.remove('empty'), calm.matches ? 0 : 500);
  });

  one('sizes').addEventListener('click', ({ target }) => {
    const button = target.closest('button');
    if (button) choose(one('sizes'), button);
  });

  one('open').addEventListener('click', () => {
    const isOpen = one('vault').classList.toggle('open');
    one('open').setAttribute('aria-pressed', isOpen);
  });
}
