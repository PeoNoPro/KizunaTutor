/**
 * KizunaTutor - Khung thông báo nổi (Floating Overlay Alert) cho các trang xác thực (/login, /register).
 * Hiển thị cố định ở chính giữa phía trên màn hình (đè lên trang và modal để không làm xê dịch bố cục),
 * tự động ẩn sau 5 giây và có nút tắt nhanh.
 */

let hideTimer = null;

function ensureFloatingAlertElements() {
  if (typeof document === 'undefined' || !document.body) return null;

  let box = document.getElementById('authFloatingAlert');
  if (box) {
    return {
      box,
      iconEl: document.getElementById('authFloatingAlertIcon'),
      msgEl: document.getElementById('authFloatingAlertMessage'),
      closeBtn: document.getElementById('authFloatingAlertClose')
    };
  }

  box = document.createElement('div');
  box.id = 'authFloatingAlert';
  box.setAttribute('role', 'alert');
  box.setAttribute('aria-live', 'polite');

  const iconEl = document.createElement('span');
  iconEl.id = 'authFloatingAlertIcon';
  iconEl.className = 'material-symbols-outlined text-[18px] shrink-0';
  iconEl.setAttribute('aria-hidden', 'true');

  const msgEl = document.createElement('span');
  msgEl.id = 'authFloatingAlertMessage';
  msgEl.className = 'min-w-0 flex-1 break-words';

  const closeBtn = document.createElement('button');
  closeBtn.id = 'authFloatingAlertClose';
  closeBtn.type = 'button';
  closeBtn.setAttribute('aria-label', 'Đóng thông báo');
  closeBtn.className = 'shrink-0 p-1 rounded-lg opacity-70 hover:opacity-100 hover:bg-black/5 transition cursor-pointer inline-flex items-center justify-center';
  closeBtn.innerHTML = '<span class="material-symbols-outlined text-[18px]" aria-hidden="true">close</span>';
  closeBtn.addEventListener('click', () => hideFloatingAuthAlert());

  box.appendChild(iconEl);
  box.appendChild(msgEl);
  box.appendChild(closeBtn);
  document.body.appendChild(box);

  return { box, iconEl, msgEl, closeBtn };
}

export function showFloatingAuthAlert(message, type = 'danger', { durationMs = 5000 } = {}) {
  const parts = ensureFloatingAlertElements();
  if (!parts) return;

  if (hideTimer) {
    clearTimeout(hideTimer);
    hideTimer = null;
  }

  const { box, iconEl, msgEl } = parts;
  const isSuccess = type === 'success';
  const toneClasses = isSuccess
    ? 'bg-emerald-50 text-emerald-900 border-emerald-200'
    : 'bg-rose-50 text-rose-900 border-rose-200';

  box.className = `fixed top-5 left-1/2 -translate-x-1/2 z-[80] w-[calc(100%-2rem)] max-w-md p-3.5 rounded-xl text-xs sm:text-sm font-medium border shadow-lg flex items-start gap-2.5 ${toneClasses}`;
  box.classList.remove('hidden');

  if (iconEl) {
    iconEl.textContent = isSuccess ? 'check_circle' : 'warning';
  }
  if (msgEl) {
    msgEl.textContent = message == null ? '' : String(message);
  }

  if (durationMs > 0) {
    hideTimer = setTimeout(() => {
      hideFloatingAuthAlert();
    }, durationMs);
  }
}

export function hideFloatingAuthAlert() {
  if (hideTimer) {
    clearTimeout(hideTimer);
    hideTimer = null;
  }
  if (typeof document === 'undefined') return;
  const box = document.getElementById('authFloatingAlert');
  if (box) {
    box.classList.add('hidden');
  }
}
