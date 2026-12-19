/**
 * Phần form dùng chung giữa popup chọn giờ (tutor-profile) và trang xác nhận đặt lịch (booking-confirm):
 * trình độ theo hồ sơ, liên hệ học viên, thông báo lỗi thân thiện.
 */
import { API } from './api.js';
import { escapeHtml } from './profile-utils.js';
import { getCurrentRole, ROLE_LEARNER, ROLE_TUTOR } from './classroom-helpers.js';

export const isLoggedIn = () => !!(localStorage.getItem('kizuna_token') || localStorage.getItem('token'));

/**
 * Đã đăng nhập nhưng không phải học viên (gia sư, quản trị...): trả câu báo lỗi để chặn ngay khi bấm
 * đặt lịch học thử / kết nối; null nếu được phép (học viên hoặc chưa đăng nhập). Backend vẫn chặn khi gửi.
 */
export function nonLearnerBookingMessage() {
  if (!isLoggedIn()) return null;
  const raw = String(getCurrentRole() || '').toUpperCase();
  const role = raw && !raw.startsWith('ROLE_') ? `ROLE_${raw}` : raw;
  if (!role || role === ROLE_LEARNER) return null;
  return role === ROLE_TUTOR
    ? 'Tài khoản gia sư không thể đặt lịch học thử hay kết nối với gia sư. Vui lòng dùng tài khoản học viên.'
    : 'Chỉ tài khoản học viên mới đặt lịch học thử và kết nối với gia sư.';
}

/** Lý do hiện khi trỏ vào nút đặt lịch / kết nối đã khóa với tài khoản không phải học viên. */
export const LEARNER_ONLY_TEXT = 'Chỉ học viên mới có thể đăng ký';

export function friendlyError(err, fallback) {
  if (err && (err.status === 401)) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (err && (err.name === 'TypeError' || err.name === 'TimeoutError' || String(err.message || '').toLowerCase().includes('fetch'))) {
    return 'Không thể kết nối đến máy chủ. Vui lòng kiểm tra lại kết nối mạng hoặc thử lại sau.';
  }
  if (err && err.status === 403) return 'Chỉ tài khoản học viên mới có thể gửi yêu cầu này.';
  return (err && err.message) ? err.message : fallback;
}

// Trình độ lấy từ hồ sơ học viên; đổi ngay trên form thì lưu luôn vào hồ sơ
const LEVEL_LABELS = { BEGINNER: 'Mới bắt đầu', N5: 'N5', N4: 'N4', N3: 'N3', N2: 'N2', N1: 'N1' };
let learnerProfilePromise = null;

export function renderLearnerLevel() {
  const boxes = document.querySelectorAll('[data-learner-level]');
  if (!boxes.length || !isLoggedIn()) return;
  if (!learnerProfilePromise) {
    learnerProfilePromise = API.profile.getLearnerProfile().catch(() => null);
  }
  learnerProfilePromise.then((profile) => {
    // Điền sẵn liên hệ (chỉ khi ô còn trống, không ghi đè thứ học viên đã sửa)
    document.querySelectorAll('[data-contact-phone]').forEach((el) => { if (!el.value && profile && profile.phone) el.value = profile.phone; });
    document.querySelectorAll('[data-contact-email]').forEach((el) => { if (!el.value && profile && profile.email) el.value = profile.email; });
    if (!profile) {
      boxes.forEach((b) => { b.innerHTML = 'Không tải được trình độ · <a href="/pages/learner-profile/" target="_blank" class="text-[#006194] font-semibold hover:underline">Mở hồ sơ</a>'; });
      return;
    }
    const current = String(profile.currentLevel || '').toUpperCase();
    const options = `<option value="" ${current ? '' : 'selected'} disabled>Chọn trình độ</option>`
      + Object.entries(LEVEL_LABELS).map(([v, l]) => `<option value="${v}" ${v === current ? 'selected' : ''}>${l}</option>`).join('');
    boxes.forEach((b) => {
      b.innerHTML = `<label class="inline-flex items-center gap-2">Trình độ hiện tại:
          <select data-level-select class="px-2 py-1 text-xs font-semibold rounded-lg border border-slate-300 bg-white text-[#0F2545] focus:outline-none focus:border-[#006194]">${options}</select>
        </label> <span data-level-status class="text-[11px]"></span>`;
      const select = b.querySelector('[data-level-select]');
      const status = b.querySelector('[data-level-status]');
      select.addEventListener('change', async () => {
        const previous = String(profile.currentLevel || '').toUpperCase();
        select.disabled = true;
        status.className = 'text-[11px] text-slate-500';
        status.textContent = 'Đang lưu...';
        try {
          // PUT hồ sơ cần đủ trường: gửi lại giá trị cũ, chỉ đổi trình độ
          profile = await API.profile.updateLearnerProfile({
            fullName: profile.fullName,
            phone: profile.phone || '',
            avatarUrl: profile.avatarUrl || '',
            currentLevel: select.value,
            targetLevel: profile.targetLevel || null,
            learningGoals: profile.learningGoals || '',
            province: profile.province || '',
            ward: profile.ward || '',
            address: profile.address || ''
          });
          learnerProfilePromise = Promise.resolve(profile);
          status.className = 'text-[11px] text-emerald-600';
          status.textContent = 'Đã lưu vào hồ sơ';
        } catch (err) {
          select.value = previous;
          status.className = 'text-[11px] text-rose-600';
          status.textContent = friendlyError(err, 'Không lưu được trình độ. Vui lòng thử lại.');
        } finally {
          select.disabled = false;
        }
      });
    });
  });
}

/** Liên hệ học viên gửi cho gia sư; trả về { error } nếu thiếu đồng ý hoặc số điện thoại sai. */
export function readContact(prefix) {
  const phoneEl = document.getElementById(`${prefix}-contact-phone`);
  const emailEl = document.getElementById(`${prefix}-contact-email`);
  const consentEl = document.getElementById(`${prefix}-contact-consent`);
  let phone = phoneEl ? phoneEl.value.replace(/[^0-9+]/g, '') : '';
  if (phone.startsWith('+84')) phone = '0' + phone.slice(3);
  const email = emailEl ? emailEl.value.trim() : '';
  if (!/^0\d{9}$/.test(phone)) {
    if (phoneEl) phoneEl.focus();
    return { error: 'Vui lòng nhập số điện thoại hợp lệ (10 số, bắt đầu bằng 0) để gia sư liên hệ với bạn.' };
  }
  if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    if (emailEl) emailEl.focus();
    return { error: 'Email liên hệ không hợp lệ.' };
  }
  if (!consentEl || !consentEl.checked) {
    return { error: 'Vui lòng tích đồng ý gửi hồ sơ và liên hệ cho gia sư.' };
  }
  return { contactPhone: phone, contactEmail: email || null, shareContact: true };
}

/** Ngược với parseBookingParams: lựa chọn giờ → query của trang xác nhận. */
export function buildBookingQuery(sel) {
  const q = new URLSearchParams({ type: sel.type, tutorId: sel.tutorId });
  if (sel.type === 'trial') {
    q.set('start', sel.start);
    if (sel.offSchedule) q.set('propose', '1');
  } else {
    if (sel.subject) q.set('subject', sel.subject);
    q.set('slots', sel.slots.map(s => `${s.dayOfWeek}-${s.startTime}`).join(','));
    if (sel.replace) q.set('replace', '1');
  }
  return q;
}

/**
 * Đọc lựa chọn giờ từ URL của trang xác nhận. Trả về null nếu thiếu/sai (người dùng có thể sửa URL).
 * trial:   start=YYYY-MM-DDTHH:MM (giờ Việt Nam), propose=1 nếu đề xuất ngoài lịch rảnh
 * connect: subject=mã môn (vd JLPT_N3; thiếu = null, trang xác nhận bắt chọn lại), slots=dow-HH:MM,... (dow 1=CN..7=T7)
 *          — giờ bắt đầu; độ dài ca = thời lượng buổi của môn trong bài đăng của gia sư
 *          replace=1 nếu đổi giờ yêu cầu đang chờ (yêu cầu cũ được thay bằng yêu cầu này)
 */
export function parseBookingParams(search, now = new Date()) {
  const q = new URLSearchParams(search);
  const type = q.get('type');
  const tutorId = q.get('tutorId');
  if (!tutorId) return null;
  if (type === 'trial') {
    const start = q.get('start') || '';
    if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(start)) return null;
    const scheduledStartTime = `${start}:00+07:00`;
    const at = new Date(scheduledStartTime);
    if (Number.isNaN(at.getTime()) || at <= now) return null;
    return { type, tutorId, start, scheduledStartTime, offSchedule: q.get('propose') === '1' };
  }
  if (type === 'connect') {
    const slots = (q.get('slots') || '').split(',').filter(Boolean).map((s) => {
      const m = /^([1-7])-(\d{2}):(\d{2})$/.exec(s);
      if (!m || Number(m[2]) > 23 || Number(m[3]) > 59) return null;
      return { dayOfWeek: Number(m[1]), startTime: `${m[2]}:${m[3]}` };
    });
    if (!slots.length || slots.length > 50 || slots.includes(null)) return null;
    const subject = /^[A-Z0-9_]{1,50}$/.test(q.get('subject') || '') ? q.get('subject') : null;
    return { type, tutorId, subject, slots, replace: q.get('replace') === '1' };
  }
  return null;
}
