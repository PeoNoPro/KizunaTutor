/**
 * FE-18: Helper dùng chung hiển thị trạng thái lượt AI và khóa nút khi hết hạn mức
 * trên các trang AI của học viên (AI Đọc hiểu & AI Chữa câu).
 */

export function formatResetHourVn(resetAt) {
  if (!resetAt) return '00:00';
  const date = new Date(resetAt);
  if (Number.isNaN(date.getTime())) return '00:00';
  try {
    return new Intl.DateTimeFormat('vi-VN', {
      timeZone: 'Asia/Ho_Chi_Minh',
      hour: '2-digit',
      minute: '2-digit',
      hour12: false,
    }).format(date);
  } catch {
    return '00:00';
  }
}

export function formatAiQuotaBannerState(quotaData) {
  if (!quotaData || typeof quotaData !== 'object' || Array.isArray(quotaData)) return null;

  if (quotaData.unlimited) {
    return {
      blocked: false,
      tone: 'unlimited',
      text: 'Không giới hạn số lần sử dụng chức năng này.',
    };
  }

  if (quotaData.reason) {
    return {
      blocked: true,
      tone: 'warning',
      text: quotaData.reason,
    };
  }

  const remaining = Number(quotaData.remaining ?? 0);
  if (!Number.isFinite(remaining) || remaining <= 0) {
    const resetHour = formatResetHourVn(quotaData.resetAt);
    return {
      blocked: true,
      tone: 'warning',
      text: `Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc ${resetHour}.`,
    };
  }

  return {
    blocked: false,
    tone: 'info',
    text: `Bạn còn ${remaining} lần sử dụng chức năng này.`,
  };
}

export async function fetchMyAiQuota() {
  const headers = {};
  try {
    const token =
      localStorage.getItem('kizuna_token') ||
      localStorage.getItem('access_token') ||
      localStorage.getItem('token');
    if (token) headers['Authorization'] = `Bearer ${token}`;
  } catch {
    // ignore storage errors
  }

  try {
    const res = await fetch('/api/ai-quota/me', { headers });
    if (!res.ok) return null;
    const body = await res.json().catch(() => null);
    return body && typeof body === 'object' && 'data' in body ? body.data : body;
  } catch {
    return null;
  }
}

const TONE_CLASSES = {
  info: ['bg-sky-50', 'border-sky-200', 'text-sky-900'],
  unlimited: ['bg-emerald-50', 'border-emerald-200', 'text-emerald-900'],
  warning: ['bg-rose-50', 'border-rose-200', 'text-rose-800'],
};

const ALL_TONE_CLASSES = Object.values(TONE_CLASSES).flat();

const STICKER_BY_TONE = {
  warning: encodeURI('/assets/stickers/Capybara Samurai Bị Sốc.png'),
  info: encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png'),
  unlimited: encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png'),
};

export function getAiQuotaStickerSrc(tone) {
  return STICKER_BY_TONE[tone] || STICKER_BY_TONE.info;
}

let latestSyncSeq = 0;

export async function syncAiQuotaUi({ bannerEl, bubbleEl, stickerEl, textEl, submitBtn } = {}) {
  const seq = ++latestSyncSeq;
  const quotaData = await fetchMyAiQuota();
  if (seq !== latestSyncSeq) return null;
  if (bannerEl && bannerEl.isConnected === false) return null;

  const state = formatAiQuotaBannerState(quotaData);
  if (!state) return null;

  if (textEl) {
    textEl.textContent = state.text;
  }
  if (stickerEl) {
    stickerEl.src = getAiQuotaStickerSrc(state.tone);
  }
  const toneTarget = bubbleEl || bannerEl;
  if (toneTarget) {
    toneTarget.classList.remove(...ALL_TONE_CLASSES);
    toneTarget.classList.add(...(TONE_CLASSES[state.tone] || TONE_CLASSES.info));
  }
  if (bannerEl) {
    bannerEl.classList.remove('hidden');
  }
  if (submitBtn) {
    submitBtn.dataset.quotaBlocked = state.blocked ? 'true' : 'false';
    submitBtn.disabled = state.blocked;
    submitBtn.classList.toggle('opacity-60', state.blocked);
    submitBtn.classList.toggle('cursor-not-allowed', state.blocked);
  }
  return state;
}
