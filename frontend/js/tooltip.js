/**
 * Tooltip dùng chung: import file này rồi gắn data-tooltip="nội dung" lên phần tử (thay cho title của trình duyệt).
 * Một hộp duy nhất đặt ở <body> nên không bị khung cuộn cắt. Hiện khi trỏ chuột hoặc focus, Esc để ẩn.
 * Nút bị khóa phải dùng aria-disabled="true", không dùng disabled: nút disabled không phát sự kiện chuột / focus.
 */
const GAP = 10;
const EDGE = 8;
let current = null;

const tip = document.createElement('div');
tip.id = 'kizuna-tooltip';
tip.setAttribute('role', 'tooltip');
tip.className = 'fixed top-0 left-0 z-[110] w-max max-w-[260px] px-3 py-2 rounded-lg bg-[#0F2545] text-white text-[13px] leading-snug font-medium text-center shadow-lg pointer-events-none opacity-0 invisible scale-95 transition duration-150 motion-reduce:transition-none';
const text = document.createElement('span');
const arrow = document.createElement('span');
arrow.className = 'absolute w-2.5 h-2.5 -ml-[5px] rotate-45 bg-[#0F2545]';
tip.append(text, arrow);
document.body.append(tip);

function hide() {
  if (!current) return;
  current.removeAttribute('aria-describedby');
  current = null;
  tip.classList.add('opacity-0', 'invisible', 'scale-95');
}

function show(el) {
  if (el === current) return;
  hide();
  if (!el) return;
  current = el;
  text.textContent = el.dataset.tooltip;
  el.setAttribute('aria-describedby', tip.id);
  const r = el.getBoundingClientRect();
  const center = r.left + r.width / 2;
  // offsetWidth / offsetHeight không tính scale của hiệu ứng
  const left = Math.max(EDGE, Math.min(center - tip.offsetWidth / 2, document.documentElement.clientWidth - tip.offsetWidth - EDGE));
  const above = r.top - tip.offsetHeight - GAP >= EDGE; // không đủ chỗ phía trên thì hiện bên dưới
  tip.style.left = `${left}px`;
  tip.style.top = `${above ? r.top - tip.offsetHeight - GAP : r.bottom + GAP}px`;
  arrow.style.left = `${center - left}px`;
  arrow.style.top = above ? 'auto' : '-4px';
  arrow.style.bottom = above ? '-4px' : 'auto';
  tip.classList.remove('opacity-0', 'invisible', 'scale-95');
}

const targetOf = (e) => e.target.closest?.('[data-tooltip]') || null;
document.addEventListener('pointerover', (e) => show(targetOf(e)));
document.documentElement.addEventListener('pointerleave', hide);
document.addEventListener('focusin', (e) => show(targetOf(e)));
document.addEventListener('focusout', hide);
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') hide(); });
window.addEventListener('scroll', hide, true);
// Bấm xong danh sách vẽ lại: phần tử đang chỉ tới đã bị gỡ khỏi trang
document.addEventListener('click', () => { if (current && !current.isConnected) hide(); });
