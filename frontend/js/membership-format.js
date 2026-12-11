/**
 * KizunaTutor - Định dạng dùng chung cho các trang gói hội viên và thanh toán (FE-09).
 * Số tiền "199.000 đ", ngày "dd/MM/yyyy"; mọi chuỗi chèn vào HTML phải qua escapeHtml.
 */

export function escapeHtml(text) {
  const div = document.createElement('div');
  div.textContent = text == null ? '' : String(text);
  return div.innerHTML;
}

export function formatMoney(amount) {
  const value = Number(amount || 0);
  return `${new Intl.NumberFormat('vi-VN').format(value)} đ`;
}

export function formatDate(value) {
  if (!value) return '—';
  const text = String(value);
  const match = text.match(/^(\d{4})-(\d{2})-(\d{2})/);
  if (match && text.length === 10) return `${match[3]}/${match[2]}/${match[1]}`;
  const d = new Date(text);
  if (Number.isNaN(d.getTime())) return '—';
  return `${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')}/${d.getFullYear()}`;
}

export function formatDateTime(value) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '—';
  return `${formatDate(value)} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

const TONES = {
  success: 'bg-emerald-50 text-emerald-700',
  warning: 'bg-amber-50 text-amber-700',
  danger: 'bg-red-50 text-red-700',
  info: 'bg-sky-50 text-sky-700',
  neutral: 'bg-surface-container text-on-surface-variant'
};

/** Màu nhãn theo mã trạng thái nội bộ; chữ hiển thị luôn là nhãn tiếng Việt từ API. */
export function statusTone(code, label = '') {
  if (code === 'SUCCESS') return 'success';
  if (code === 'FAILED') return 'danger';
  if (code === 'PENDING') return 'warning';
  if (code === 'ACTIVE') return String(label).startsWith('Đã gia hạn') ? 'info' : 'success';
  if (code === 'EXPIRED' || code === 'CANCELLED') return 'neutral';
  return 'neutral';
}

export function badge(label, tone = 'neutral') {
  return `<span class="inline-flex items-center px-2.5 py-1 rounded-full text-label-sm whitespace-nowrap ${TONES[tone] || TONES.neutral}">${escapeHtml(label)}</span>`;
}

export function statusBadge(code, label) {
  return badge(label, statusTone(code, label));
}

export async function toast(message, type = 'info') {
  try {
    const { showToast } = await import('/js/main.js');
    showToast(message, type);
  } catch (e) {
    window.alert(message);
  }
}

/**
 * FE-18: lượt AI / ngày của gói (aiLimits từ API). Trong aiLimits: null = không giới hạn, 0 = gói không có AI.
 * aiLimits null (DB chưa có thông số) → trả null để trang không hiện gì.
 */
function dailyCount(value) {
  return new Intl.NumberFormat('vi-VN').format(Number(value));
}

export function aiLimitLines(aiLimits) {
  if (!aiLimits) return null;
  const tutor = aiLimits.tutorDailyLimit;
  const learner = aiLimits.learnerDailyLimit;
  return {
    tutor: tutor == null ? 'Không giới hạn lượt AI chấm bài'
      : Number(tutor) === 0 ? 'Không có AI chấm bài' : `${dailyCount(tutor)} lượt AI chấm bài mỗi ngày`,
    learner: learner == null ? 'Không giới hạn lượt AI cho học viên'
      : Number(learner) === 0 ? 'Không có lượt AI cho học viên' : `${dailyCount(learner)} lượt AI mỗi ngày cho mỗi học viên`
  };
}

/** Một dòng gọn cho bảng Quản lý gói: "Gia sư: 20 · Học viên: 10". */
export function aiLimitSummary(aiLimits) {
  if (!aiLimits) return '—';
  const one = (v) => (v == null ? 'Không giới hạn' : Number(v) === 0 ? 'Không có AI' : dailyCount(v));
  return `Gia sư: ${one(aiLimits.tutorDailyLimit)} · Học viên: ${one(aiLimits.learnerDailyLimit)}`;
}

/**
 * Đọc ô "lượt AI / ngày" của biểu mẫu Quản lý gói. unlimited = đã chọn "Không giới hạn".
 * Trả { value } (null = không giới hạn) hoặc { error }.
 */
/**
 * Đọc số tiền gõ tay (đồng): "199000" hoặc "199.000" (dấu chấm ngăn hàng nghìn).
 * Số lẻ / sai định dạng ("199000.5", "199.5", "1.99.000") trả NaN — không bỏ dấu chấm để thành số khác.
 */
export function parseVndAmount(text) {
  const typed = String(text == null ? '' : text).trim();
  if (!/^\d+$/.test(typed) && !/^\d{1,3}(\.\d{3})+$/.test(typed)) return NaN;
  return Number(typed.replace(/\./g, ''));
}

export function parseAiLimit(text, unlimited) {
  if (unlimited) return { value: null };
  const typed = String(text == null ? '' : text).trim();
  // Dấu chấm chỉ được là dấu ngăn hàng nghìn (vd. "10.000"): 15.5, 1.5, 2.50 là số lẻ → báo lỗi, không bỏ dấu chấm thành 155
  if (!/^\d+$/.test(typed) && !/^\d{1,3}(\.\d{3})+$/.test(typed)) {
    return { error: 'Nhập số nguyên từ 0 đến 10.000, hoặc chọn "Không giới hạn".' };
  }
  const raw = typed.replace(/\./g, '');
  if (Number(raw) > 10000) {
    return { error: 'Nhập số nguyên từ 0 đến 10.000, hoặc chọn "Không giới hạn".' };
  }
  return { value: Number(raw) };
}
