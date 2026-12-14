/**
 * KizunaTutor - Trang trí sticker Capybara ngẫu nhiên vào các khoảng trống
 * trên trang Đăng nhập (/login) và Đăng ký (/register).
 */

const CAPYBARA_STICKERS = [
  'Capybara Samurai Bị Sốc.png',
  'Capybara Samurai Chibi Lấp Lánh.png',
  'Capybara Samurai Gầm Thét.png',
  'Capybara Samurai Ngượng Ngùng.png',
  'Capybara Samurai Tinh Nghịch lấp lánh.png',
  'Capybara Samurai Vui Nhộn.png',
  'Chiến binh samurai capybara rực lửa.png',
  'Lính Capybara Samurai Kawaii Giơ Ngón Cái.png',
  'Samouraï capybara éploré au katana.png',
  'Samurai Capybara Bối Rối.png'
];

// Các vùng khoảng trống hai bên trái/phải khung form (tránh vùng trung tâm chứa form)
const STICKER_SLOTS = [
  { side: 'left',  top: '14%', x: '4%',  minSize: 96,  maxSize: 148, hideOnMobile: true },
  { side: 'left',  top: '44%', x: '7%',  minSize: 80,  maxSize: 132, hideOnMobile: true },
  { side: 'left',  top: '72%', x: '3%',  minSize: 92,  maxSize: 144, hideOnMobile: true },
  { side: 'right', top: '16%', x: '4%',  minSize: 92,  maxSize: 144, hideOnMobile: true },
  { side: 'right', top: '46%', x: '7%',  minSize: 84,  maxSize: 136, hideOnMobile: true },
  { side: 'right', top: '74%', x: '4%',  minSize: 96,  maxSize: 152, hideOnMobile: true },
  { side: 'left',  top: '28%', x: '17%', minSize: 68,  maxSize: 104, desktopOnly: true },
  { side: 'right', top: '62%', x: '17%', minSize: 68,  maxSize: 104, desktopOnly: true }
];

function shuffle(items) {
  const arr = [...items];
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [arr[i], arr[j]] = [arr[j], arr[i]];
  }
  return arr;
}

function randomBetween(min, max) {
  return Math.floor(Math.random() * (max - min + 1)) + min;
}

function initAuthStickers() {
  const main = document.querySelector('main');
  if (!main || main.querySelector('[data-auth-stickers]')) return;

  main.classList.add('relative', 'overflow-hidden');
  Array.from(main.children).forEach((child) => {
    child.classList.add('relative', 'z-10');
  });

  const layer = document.createElement('div');
  layer.setAttribute('data-auth-stickers', 'true');
  layer.setAttribute('aria-hidden', 'true');
  layer.className = 'pointer-events-none select-none absolute inset-0 z-0 overflow-hidden';

  const pickedStickers = shuffle(CAPYBARA_STICKERS);
  const activeSlots = shuffle(STICKER_SLOTS).slice(0, randomBetween(6, STICKER_SLOTS.length));

  activeSlots.forEach((slot, index) => {
    const fileName = pickedStickers[index % pickedStickers.length];
    const size = randomBetween(slot.minSize, slot.maxSize);
    const rotate = randomBetween(-14, 14);
    const topJitter = randomBetween(-3, 3);
    const xJitter = randomBetween(-1, 2);

    const img = document.createElement('img');
    img.src = `/assets/stickers/${encodeURIComponent(fileName)}`;
    img.alt = '';
    img.loading = 'lazy';
    img.decoding = 'async';

    const visibilityClass = slot.desktopOnly
      ? 'hidden xl:block'
      : (slot.hideOnMobile ? 'hidden md:block' : 'block');

    img.className = `${visibilityClass} absolute object-contain opacity-90 drop-shadow-sm transition-transform duration-300`;
    img.style.width = `${size}px`;
    img.style.height = `${size}px`;
    img.style.top = `calc(${slot.top} + ${topJitter}%)`;
    img.style[slot.side] = `calc(${slot.x} + ${xJitter}%)`;
    img.style.transform = `rotate(${rotate}deg)`;

    layer.appendChild(img);
  });

  main.prepend(layer);
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', initAuthStickers);
} else {
  initAuthStickers();
}
