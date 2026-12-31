// A small QR code writer: text of up to 106 bytes, error correction level M. Returns an SVG element.

// For the versions 1 to 6: bytes for data, bytes for correction in each block, number of blocks.
const SIZES = [[16, 10, 1], [28, 16, 1], [44, 26, 1], [64, 18, 2], [86, 24, 2], [108, 16, 4]];

const EXP = new Uint8Array(512);
const LOG = new Uint8Array(256);
for (let i = 0, x = 1; i < 255; i++) {
  EXP[i] = EXP[i + 255] = x;
  LOG[x] = i;
  x = (x << 1) ^ (x & 128 ? 0x11d : 0);
}
const times = (a, b) => (a && b ? EXP[LOG[a] + LOG[b]] : 0);

function correction(data, count) {
  let factors = [1];
  for (let i = 0; i < count; i++) {
    const next = new Array(factors.length + 1).fill(0);
    factors.forEach((f, j) => {
      next[j] ^= f;
      next[j + 1] ^= times(f, EXP[i]);
    });
    factors = next;
  }
  const rest = [...data, ...new Array(count).fill(0)];
  for (let i = 0; i < data.length; i++) {
    const lead = rest[i];
    factors.forEach((f, j) => { rest[i + j] ^= times(f, lead); });
  }
  return rest.slice(data.length);
}

export function modules(text) {
  const bytes = [...new TextEncoder().encode(text)];
  const index = SIZES.findIndex(([room]) => bytes.length + 2 <= room);
  if (index < 0) throw new Error('The text is too long.');
  const [room, extra, blocks] = SIZES[index];
  const size = 21 + index * 4;

  // "Bytes follow", their number, the bytes, the end mark, and filling.
  const nibbles = [4, bytes.length >> 4, bytes.length & 15, ...bytes.flatMap((b) => [b >> 4, b & 15]), 0];
  const data = [];
  for (let i = 0; i < nibbles.length; i += 2) data.push((nibbles[i] << 4) | (nibbles[i + 1] ?? 0));
  for (let i = 0; data.length < room; i++) data.push(i % 2 ? 17 : 236);

  const each = room / blocks;
  const parts = Array.from({ length: blocks }, (_, i) => data.slice(i * each, (i + 1) * each));
  const checks = parts.map((part) => correction(part, extra));
  const all = [];
  for (let i = 0; i < each; i++) parts.forEach((part) => all.push(part[i]));
  for (let i = 0; i < extra; i++) checks.forEach((part) => all.push(part[i]));

  const grid = Array.from({ length: size }, () => new Array(size).fill(null));
  const put = (row, column, dark) => { if (row >= 0 && column >= 0 && row < size && column < size) grid[row][column] = dark ? 1 : 0; };
  const finder = (row, column) => {
    for (let r = -1; r <= 7; r++) {
      for (let c = -1; c <= 7; c++) {
        const ring = Math.max(Math.abs(r - 3), Math.abs(c - 3));
        put(row + r, column + c, ring !== 2 && ring !== 4);
      }
    }
  };
  finder(0, 0);
  finder(0, size - 7);
  finder(size - 7, 0);
  if (index > 0) {
    for (let r = -2; r <= 2; r++) for (let c = -2; c <= 2; c++) put(size - 7 + r, size - 7 + c, Math.max(Math.abs(r), Math.abs(c)) !== 1);
  }
  for (let i = 8; i < size - 8; i++) {
    put(6, i, i % 2 === 0);
    put(i, 6, i % 2 === 0);
  }

  // Level M with mask 0, and its check bits.
  let check = 0;
  for (let i = 0; i < 10; i++) check = (check << 1) ^ ((check >> 9) * 0x537);
  const format = ((0 << 10) | check) ^ 0x5412;
  const bit = (i) => (format >> i) & 1;
  for (let i = 0; i <= 5; i++) put(i, 8, bit(i));
  put(7, 8, bit(6));
  put(8, 8, bit(7));
  put(8, 7, bit(8));
  for (let i = 9; i < 15; i++) put(8, 14 - i, bit(i));
  for (let i = 0; i < 8; i++) put(8, size - 1 - i, bit(i));
  for (let i = 8; i < 15; i++) put(size - 15 + i, 8, bit(i));
  put(size - 8, 8, 1);

  let at = 0;
  let up = true;
  for (let right = size - 1; right > 0; right -= 2, up = !up) {
    if (right === 6) right = 5;
    for (let step = 0; step < size; step++) {
      const row = up ? size - 1 - step : step;
      for (const column of [right, right - 1]) {
        if (grid[row][column] !== null) continue;
        const value = at < all.length * 8 ? (all[at >> 3] >> (7 - (at & 7))) & 1 : 0;
        at++;
        grid[row][column] = value ^ ((row + column) % 2 === 0 ? 1 : 0);
      }
    }
  }
  return grid;
}

export function qr(text) {
  const grid = modules(text);
  const picture = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  picture.setAttribute('viewBox', `0 0 ${grid.length} ${grid.length}`);
  picture.setAttribute('shape-rendering', 'crispEdges');
  picture.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  path.setAttribute('d', grid.flatMap((row, r) => row.map((dark, c) => (dark ? `M${c} ${r}h1v1h-1z` : ''))).join(''));
  picture.append(path);
  return picture;
}
