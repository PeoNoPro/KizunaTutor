/**
 * KizunaTutor - Hàm tiện ích dùng chung cho FE-06 (Lớp học & Tài liệu học tập).
 * Hàm thuần, không phụ thuộc DOM để kiểm thử được bằng `node --test`.
 */

export const MAX_MATERIAL_SIZE_BYTES = 25 * 1024 * 1024;
export const MAX_FILES_PER_UPLOAD = 5;
export const ALLOWED_MATERIAL_EXTENSIONS = ['pdf', 'doc', 'docx', 'png', 'jpg', 'jpeg', 'mp3'];
export const FILE_RULES_TEXT = 'Định dạng PDF, DOC, DOCX, PNG, JPG, MP3. Mỗi tệp tối đa 25 MB, tối đa 5 tệp.';
export const INVALID_FILE_MESSAGE = 'Dung lượng tệp vượt quá giới hạn 25 MB. Định dạng cho phép: PDF, DOC, DOCX, PNG, JPG, MP3.';
export const UNSUPPORTED_FORMAT_MESSAGE = 'Định dạng tệp không được hỗ trợ. Định dạng cho phép: PDF, DOC, DOCX, PNG, JPG, MP3.';
export const MATERIAL_ACCEPT_ATTR = '.pdf,.doc,.docx,.png,.jpg,.jpeg,.mp3,application/pdf,application/msword,'
  + 'application/vnd.openxmlformats-officedocument.wordprocessingml.document,image/png,image/jpeg,audio/mpeg';

const STATUS_LABELS = {
  ACTIVE: 'Đang hoạt động',
  COMPLETED: 'Đã hoàn thành',
  CLOSED: 'Đã đóng',
  PENDING_CONFIRM: 'Chờ học viên xác nhận'
};

const STATUS_TONES = {
  ACTIVE: 'active',
  COMPLETED: 'done',
  CLOSED: 'done',
  PENDING_CONFIRM: 'paused'
};

const FILE_TYPE_LABELS = {
  PDF: 'Tài liệu PDF',
  DOC: 'Tài liệu Word',
  DOCX: 'Tài liệu Word',
  PNG: 'Hình ảnh PNG',
  JPG: 'Hình ảnh JPG',
  MP3: 'Âm thanh MP3'
};

export function classroomStatusLabel(status) {
  return STATUS_LABELS[status] || 'Không xác định';
}

export function classroomStatusTone(status) {
  return STATUS_TONES[status] || 'done';
}

export function fileTypeLabel(fileType) {
  return FILE_TYPE_LABELS[fileType] || 'Tệp tài liệu';
}

export function formatDateVi(value) {
  if (!value) return '';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' });
}

export function fileExtension(name) {
  if (!name || typeof name !== 'string') return '';
  const dot = name.lastIndexOf('.');
  if (dot < 0 || dot === name.length - 1) return '';
  return name.slice(dot + 1).toLowerCase();
}

/**
 * Kiểm tra sơ bộ phía trình duyệt (máy chủ vẫn kiểm tra lại nội dung tệp).
 * @returns {string|null} thông điệp lỗi tiếng Việt hoặc null nếu hợp lệ
 */
export function validateMaterialFile(file, { required = true } = {}) {
  if (!file) return required ? 'Vui lòng chọn tệp tài liệu.' : null;
  if (!ALLOWED_MATERIAL_EXTENSIONS.includes(fileExtension(file.name))) return UNSUPPORTED_FORMAT_MESSAGE;
  if (typeof file.size !== 'number' || file.size <= 0) return 'Tệp đã chọn không có nội dung. Vui lòng chọn tệp khác.';
  if (file.size > MAX_MATERIAL_SIZE_BYTES) return INVALID_FILE_MESSAGE;
  return null;
}

/**
 * Kiểm tra nhiều tệp chọn cùng lúc.
 * @param {FileList|File[]} files tệp mới chọn
 * @param {{required?: boolean, existing?: number}} opts existing = số tệp đang có (khi thêm vào bài đã có tệp)
 * @returns {string|null} lỗi đầu tiên (kèm tên tệp) hoặc null
 */
export function validateMaterialFiles(files, { required = false, existing = 0 } = {}) {
  const list = Array.from(files || []);
  if (!list.length) return required ? 'Vui lòng chọn ít nhất một tệp.' : null;
  const errors = [];
  if (list.length + existing > MAX_FILES_PER_UPLOAD) {
    errors.push(`Tối đa ${MAX_FILES_PER_UPLOAD} tệp (đang chọn ${list.length + existing} tệp).`);
  }
  // Liệt kê MỌI tệp lỗi (mỗi tệp một dòng) để sửa một lần; có lỗi thì không tệp nào được gửi
  for (const f of list) {
    const err = validateMaterialFile(f, { required: true });
    if (err) errors.push(`Tệp "${f.name}": ${err}`);
  }
  return errors.length ? errors.join('\n') : null;
}

/** "1,2 MB" / "350 KB" */
export function formatFileSize(bytes) {
  const n = Number(bytes) || 0;
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1).replace('.', ',')} MB`;
  return `${Math.max(1, Math.round(n / 1024))} KB`;
}

/** @returns {{title?: string, description?: string}} lỗi theo trường, rỗng nếu hợp lệ */
export function validateMaterialFields({ title, description }) {
  const errors = {};
  const t = (title || '').trim();
  if (!t) errors.title = 'Vui lòng nhập tiêu đề tài liệu.';
  else if (t.length > 150) errors.title = 'Tiêu đề tài liệu tối đa 150 ký tự.';
  if ((description || '').trim().length > 1000) errors.description = 'Mô tả tối đa 1000 ký tự.';
  return errors;
}

export function validateClassroomTitle(title) {
  const t = (title || '').trim();
  if (!t) return 'Vui lòng nhập tên lớp học.';
  if (t.length > 150) return 'Tên lớp học tối đa 150 ký tự.';
  return null;
}

/** Tên mới khác tên hiện tại (bỏ khoảng trắng đầu/cuối như máy chủ) → mới cho bấm "Lưu tên lớp". */
export function isTitleChanged(current, next) {
  return (next || '').trim() !== (current || '').trim();
}

// ----------------------------------------------------------------------------
// Khóa học: ngày bắt đầu + tổng số buổi (lịch tự sinh cho đủ số buổi rồi dừng) — khớp quy tắc máy chủ
// ----------------------------------------------------------------------------
export const MAX_TOTAL_SESSIONS = 500;

/** "yyyy-MM-dd" theo giờ máy */
export function localYmd(date = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}`;
}

/**
 * Kiểm tra thông tin khóa học.
 * @param {{startDate?: string, totalSessions?: string|number, minTotal?: number, weeklySlots?: number,
 *          today?: string, checkStartDate?: boolean}} p
 *   minTotal = số buổi đã học; weeklySlots = số buổi trong một tuần của lịch hằng tuần.
 *   Tổng số buổi tối thiểu = max(minTotal, weeklySlots). checkStartDate = false khi không đổi ngày bắt đầu.
 * @returns {{startDate?: string, totalSessions?: string}} lỗi theo từng ô
 */
export function validateCourseFields({ startDate, totalSessions, minTotal = 0, weeklySlots = 0, today = localYmd(), checkStartDate = true }) {
  const errors = {};
  if (checkStartDate) {
    if (!startDate) errors.startDate = 'Vui lòng chọn ngày bắt đầu khóa học.';
    else if (startDate < today) errors.startDate = 'Ngày bắt đầu khóa học phải từ hôm nay trở đi.';
  }
  const raw = String(totalSessions ?? '').trim();
  const n = Number(raw);
  const min = minCourseSessions({ started: minTotal, weeklySlots });
  if (!raw) errors.totalSessions = 'Vui lòng nhập tổng số buổi của khóa học.';
  else if (!Number.isInteger(n)) errors.totalSessions = 'Số buổi phải là số tròn, ví dụ 24.';
  else if (n > MAX_TOTAL_SESSIONS) errors.totalSessions = `Mỗi khóa học có tối đa ${MAX_TOTAL_SESSIONS} buổi.`;
  else if (n < min) errors.totalSessions = minSessionsHint({ started: minTotal, weeklySlots });
  return errors;
}

/** Tổng số buổi tối thiểu của khóa = max(1, số buổi đã học, số buổi trong một tuần). */
export function minCourseSessions({ started = 0, weeklySlots = 0 } = {}) {
  return Math.max(1, started, weeklySlots);
}

/** Câu giải thích vì sao tổng số buổi phải từ mức tối thiểu trở lên. */
export function minSessionsHint({ started = 0, weeklySlots = 0 } = {}) {
  const min = minCourseSessions({ started, weeklySlots });
  if (min <= 1) return 'Khóa học cần có ít nhất 1 buổi.';
  const reason = started >= weeklySlots && started > 0
    ? `Khóa học đã học ${started} buổi`
    : `Lịch học có ${weeklySlots} buổi mỗi tuần`;
  return `${reason} nên tổng số buổi cần từ ${min} buổi trở lên.`;
}

/** Dòng tóm tắt tiến độ khóa học hiển thị trong lớp. */
export function courseSummaryText(c) {
  if (!c) return '';
  if (!c.totalSessions) return 'Lớp chưa có tổng số buổi nên lịch đang lặp lại hằng tuần.';
  const parts = [`Đã học ${c.startedSessions || 0}/${c.totalSessions} buổi`];
  if (c.courseStartDate) parts.push(`bắt đầu ${formatDateVi(c.courseStartDate)}`);
  if (c.courseEndDate) parts.push(`dự kiến kết thúc ${formatDateVi(c.courseEndDate)}`);
  return parts.join(' · ');
}

/**
 * Hai dòng thời gian cho thẻ lớp ở danh sách (gia sư và học viên dùng chung):
 * - period: "20/11/2026 → dự kiến 15/01/2027" (lớp cũ chưa có ngày bắt đầu: "Bắt đầu {ngày mở lớp}")
 * - progress: "Đã học 3/16 buổi" (null khi lớp chưa đặt tổng số buổi)
 */
export function courseCardLines(c) {
  if (!c) return { period: '', progress: null };
  let period;
  if (c.courseStartDate) {
    period = formatDateVi(c.courseStartDate)
      + (c.courseEndDate ? ` → dự kiến ${formatDateVi(c.courseEndDate)}` : '');
  } else {
    period = `Bắt đầu ${formatDateVi(c.createdAt)}`;
  }
  const progress = c.totalSessions ? `Đã học ${c.startedSessions || 0}/${c.totalSessions} buổi` : null;
  return { period, progress };
}

// ----------------------------------------------------------------------------
// Lịch học hằng tuần (1 = Thứ Hai ... 7 = Chủ nhật; giờ "HH:mm") — khớp quy tắc máy chủ
// ----------------------------------------------------------------------------
export const DAYS_OF_WEEK = [
  { value: 1, label: 'Thứ Hai', short: 'T2' },
  { value: 2, label: 'Thứ Ba', short: 'T3' },
  { value: 3, label: 'Thứ Tư', short: 'T4' },
  { value: 4, label: 'Thứ Năm', short: 'T5' },
  { value: 5, label: 'Thứ Sáu', short: 'T6' },
  { value: 6, label: 'Thứ Bảy', short: 'T7' },
  { value: 7, label: 'Chủ nhật', short: 'CN' }
];
export const MAX_SCHEDULE_SLOTS = 14;

export function dayOfWeekLabel(day) {
  return DAYS_OF_WEEK.find((d) => d.value === Number(day))?.label || '';
}

export function dayOfWeekShort(day) {
  return DAYS_OF_WEEK.find((d) => d.value === Number(day))?.short || '';
}

/** "19:00:00" hoặc "19:00" → số phút trong ngày; null nếu không hợp lệ. */
export function timeToMinutes(value) {
  const m = /^(\d{1,2}):(\d{2})/.exec(String(value || ''));
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h > 23 || min > 59) return null;
  return h * 60 + min;
}

export function shortTime(value) {
  const mins = timeToMinutes(value);
  if (mins === null) return '';
  return `${String(Math.floor(mins / 60)).padStart(2, '0')}:${String(mins % 60).padStart(2, '0')}`;
}

/** "1 giờ 30 phút" */
export function durationLabel(start, end) {
  const a = timeToMinutes(start);
  const b = timeToMinutes(end);
  if (a === null || b === null || b <= a) return '';
  const h = Math.floor((b - a) / 60);
  const m = (b - a) % 60;
  return [h ? `${h} giờ` : '', m ? `${m} phút` : ''].filter(Boolean).join(' ');
}

export function sortSchedules(list) {
  return [...(list || [])].sort((x, y) =>
    (x.dayOfWeek - y.dayOfWeek) || ((timeToMinutes(x.startTime) ?? 0) - (timeToMinutes(y.startTime) ?? 0)));
}

/** "T2 19:00–20:30 · T5 18:00–19:00" — dùng trên thẻ lớp học. */
export function summarizeSchedules(list) {
  const sorted = sortSchedules(list);
  if (!sorted.length) return '';
  return sorted.map((s) => `${dayOfWeekShort(s.dayOfWeek)} ${shortTime(s.startTime)}–${shortTime(s.endTime)}`).join(' · ');
}

/** Một buổi học dài 60 – 120 phút; khớp ClassScheduleRules ở máy chủ. */
export const SESSION_MIN_MINUTES = 60;
export const SESSION_MAX_MINUTES = 120;
export const SESSION_DURATION_MESSAGE = 'Mỗi buổi học dài từ 60 phút đến 120 phút.';

/** @returns {string|null} lỗi khi thời lượng buổi học (giờ "HH:mm") nằm ngoài 60 – 120 phút */
export function sessionDurationError(startTime, endTime) {
  const start = timeToMinutes(startTime);
  const end = timeToMinutes(endTime);
  if (start === null || end === null || end <= start) return null;
  const length = end - start;
  return length < SESSION_MIN_MINUTES || length > SESSION_MAX_MINUTES ? SESSION_DURATION_MESSAGE : null;
}

// ----------------------------------------------------------------------------
// Chọn giờ học: định dạng 24 giờ, nấc 30 phút (07:00, 07:30, 08:00…);
// giờ kết thúc chỉ gồm các mốc cách giờ bắt đầu 60 – 120 phút.
// ----------------------------------------------------------------------------
export const SESSION_STEP_MINUTES = 30;
export const FIRST_START_MINUTES = 6 * 60; // 06:00
export const LAST_START_MINUTES = 22 * 60; // 22:00
const LAST_END_MINUTES = 23 * 60 + 30; // 23:30 — buổi học không qua ngày hôm sau

/** 450 → "07:30" */
export function minutesToTime(total) {
  const h = Math.floor(total / 60);
  const m = total % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

/**
 * Các giờ bắt đầu được chọn (06:00 → 22:00, cách nhau 30 phút).
 * Giờ đang có của buổi cũ (vd "18:45") được giữ trong danh sách để không bị đổi ngầm.
 */
export function startTimeOptions(current = '') {
  const list = [];
  for (let m = FIRST_START_MINUTES; m <= LAST_START_MINUTES; m += SESSION_STEP_MINUTES) list.push(minutesToTime(m));
  const cur = timeToMinutes(current);
  if (cur !== null && !list.includes(minutesToTime(cur))) list.push(minutesToTime(cur));
  return list.sort();
}

/**
 * Các giờ kết thúc hợp lệ cho một giờ bắt đầu: +60, +90, +120 phút (không quá 23:30).
 * Giờ kết thúc cũ vẫn trong khoảng 60 – 120 phút (vd buổi 75 phút) được giữ lại.
 */
export function endTimeOptions(startTime, current = '') {
  const start = timeToMinutes(startTime);
  if (start === null) return [];
  const list = [];
  for (let len = SESSION_MIN_MINUTES; len <= SESSION_MAX_MINUTES; len += SESSION_STEP_MINUTES) {
    if (start + len <= LAST_END_MINUTES) list.push(minutesToTime(start + len));
  }
  const cur = timeToMinutes(current);
  if (cur !== null && cur - start >= SESSION_MIN_MINUTES && cur - start <= SESSION_MAX_MINUTES
      && cur <= LAST_END_MINUTES && !list.includes(minutesToTime(cur))) {
    list.push(minutesToTime(cur));
  }
  return list.sort();
}

/** Giờ kết thúc mặc định khi đổi giờ bắt đầu: giữ thời lượng cũ nếu còn hợp lệ, không thì 90 phút (hoặc mốc đầu tiên). */
export function pickEndTime(startTime, previousStart = '', previousEnd = '') {
  const options = endTimeOptions(startTime);
  if (!options.length) return '';
  const start = timeToMinutes(startTime);
  const oldStart = timeToMinutes(previousStart);
  const oldEnd = timeToMinutes(previousEnd);
  if (oldStart !== null && oldEnd !== null) {
    const keep = minutesToTime(start + (oldEnd - oldStart));
    if (options.includes(keep)) return keep;
  }
  const ninety = minutesToTime(start + 90);
  return options.includes(ninety) ? ninety : options[0];
}

function timeOptionsHtml(values, selected, placeholder) {
  const head = placeholder ? `<option value="">${placeholder}</option>` : '';
  return head + values.map((v) => `<option value="${v}"${v === selected ? ' selected' : ''}>${v}</option>`).join('');
}

/**
 * Gắn cặp ô chọn giờ bắt đầu / kết thúc (thẻ select).
 * Đổi giờ bắt đầu thì danh sách giờ kết thúc tự cập nhật, giữ thời lượng cũ nếu được.
 */
export function bindSessionTimeSelects(startEl, endEl, { start = '', end = '' } = {}) {
  const startValue = shortTime(start);
  startEl.innerHTML = timeOptionsHtml(startTimeOptions(startValue), startValue, 'Giờ bắt đầu');
  const fillEnd = (selectedEnd) => {
    const s = startEl.value;
    const options = endTimeOptions(s, selectedEnd);
    endEl.innerHTML = s
      ? options.map((v) => `<option value="${v}"${v === selectedEnd ? ' selected' : ''}>${v} (${durationLabel(s, v)})</option>`).join('')
      : '<option value="">Chọn giờ bắt đầu trước</option>';
    endEl.disabled = !s;
  };
  fillEnd(startValue ? (endTimeOptions(startValue, shortTime(end)).includes(shortTime(end)) ? shortTime(end) : pickEndTime(startValue)) : '');
  let lastStart = startEl.value;
  startEl.onchange = () => {
    const next = pickEndTime(startEl.value, lastStart, endEl.value);
    lastStart = startEl.value;
    fillEnd(next);
  };
}

/** @returns {string|null} lỗi tiếng Việt của một buổi học */
export function validateScheduleSlot(slot) {
  const day = Number(slot?.dayOfWeek);
  if (!Number.isInteger(day) || day < 1 || day > 7) return 'Vui lòng chọn thứ trong tuần cho buổi học.';
  const start = timeToMinutes(slot.startTime);
  const end = timeToMinutes(slot.endTime);
  if (start === null || end === null) return 'Vui lòng nhập giờ bắt đầu và giờ kết thúc của buổi học.';
  if (end <= start) return 'Giờ kết thúc phải sau giờ bắt đầu.';
  if (end - start < SESSION_MIN_MINUTES || end - start > SESSION_MAX_MINUTES) return SESSION_DURATION_MESSAGE;
  return null;
}

/** @returns {string|null} lỗi của cả danh sách buổi học khi tạo lớp */
export function validateScheduleList(list) {
  if (!list || !list.length) return 'Vui lòng thêm ít nhất một buổi học trong tuần.';
  if (list.length > MAX_SCHEDULE_SLOTS) return `Mỗi lớp có tối đa ${MAX_SCHEDULE_SLOTS} buổi học mỗi tuần.`;
  for (const slot of list) {
    const err = validateScheduleSlot(slot);
    if (err) return err;
  }
  for (let i = 0; i < list.length; i++) {
    for (let j = i + 1; j < list.length; j++) {
      const a = list[i];
      const b = list[j];
      if (Number(a.dayOfWeek) === Number(b.dayOfWeek)
        && timeToMinutes(a.startTime) < timeToMinutes(b.endTime)
        && timeToMinutes(b.startTime) < timeToMinutes(a.endTime)) {
        return `Các buổi học bị trùng giờ nhau (${dayOfWeekLabel(b.dayOfWeek)}).`;
      }
    }
  }
  return null;
}

/**
 * Chuyển lỗi bất kỳ thành thông điệp thân thiện; không bao giờ hiển thị mã lỗi kỹ thuật.
 * Máy chủ FE-06 đã trả message tiếng Việt nên ưu tiên dùng khi có.
 */
export function friendlyErrorMessage(err) {
  if (err && typeof err.userMessage === 'string' && err.userMessage.trim()) return err.userMessage;
  if (err && err.status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (err && err.status === 403) return 'Bạn không có quyền thực hiện thao tác này.';
  if (err && err.status === 404) return 'Không tìm thấy dữ liệu yêu cầu.';
  return 'Không thể kết nối đến máy chủ. Vui lòng kiểm tra kết nối và thử lại.';
}

export function escapeHtml(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

// ----------------------------------------------------------------------------
// Phân quyền trang theo vai trò (chỉ để điều hướng giao diện; API vẫn kiểm quyền ở máy chủ)
// ----------------------------------------------------------------------------
export const ROLE_TUTOR = 'ROLE_TUTOR';
export const ROLE_LEARNER = 'ROLE_LEARNER';

/** Trang lớp học tương ứng mỗi vai trò (đường dẫn đầy đủ, chạy được ở cả cổng 3000 và 8085). */
export const CLASSROOM_HOME_BY_ROLE = {
  [ROLE_TUTOR]: '/pages/tutor-classrooms/index.html',
  [ROLE_LEARNER]: '/pages/my-courses/index.html'
};

/** Giải mã phần payload của JWT (không xác minh chữ ký). */
export function decodeJwtPayload(token) {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length < 2) return null;
  try {
    let b64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    while (b64.length % 4) b64 += '=';
    const bytes = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch (e) {
    return null;
  }
}

/** Vai trò hiện tại: ưu tiên claim "role" trong token, sau đó tới kizuna_user.role. */
export function resolveRole(token, userJson) {
  const payload = decodeJwtPayload(token);
  if (payload && typeof payload.role === 'string' && payload.role) return payload.role;
  try {
    const user = typeof userJson === 'string' ? JSON.parse(userJson) : userJson;
    if (user && typeof user.role === 'string' && user.role) return user.role;
  } catch (e) {
    /* dữ liệu người dùng không đọc được */
  }
  return null;
}

export function getCurrentRole() {
  try {
    return resolveRole(localStorage.getItem('kizuna_token'), localStorage.getItem('kizuna_user'));
  } catch (e) {
    return null;
  }
}

/** Nội dung thông báo khi mở trang không đúng vai trò. */
export function roleDeniedHtml(pageName, requiredRoleLabel, actualRole) {
  const home = CLASSROOM_HOME_BY_ROLE[actualRole];
  const homeLabel = actualRole === ROLE_TUTOR ? 'Đến trang Quản lý lớp học' : 'Đến trang Lớp học của tôi';
  return `
    <div class="border border-black rounded-[5px] bg-white p-6 text-center space-y-4" style="box-shadow:4px 4px 0 0 #000">
      <h1 style="font-family:'Itim',cursive;font-size:24px">Bạn không có quyền truy cập trang này</h1>
      <p>Trang ${escapeHtml(pageName)} chỉ dành cho tài khoản ${escapeHtml(requiredRoleLabel)}.</p>
      <div class="flex flex-wrap justify-center gap-3">
        ${home ? `<a href="${home}" class="inline-flex items-center border border-black rounded-[5px] px-4 py-2 font-semibold bg-white" style="box-shadow:3px 3px 0 0 #000">${homeLabel}</a>` : ''}
        <button type="button" data-switch-account class="inline-flex items-center border border-black rounded-[5px] px-4 py-2 font-semibold bg-white" style="box-shadow:3px 3px 0 0 #000">Đăng nhập bằng tài khoản khác</button>
      </div>
    </div>`;
}

export function clearSessionAndGoToLogin() {
  try {
    localStorage.removeItem('kizuna_token');
    localStorage.removeItem('kizuna_user');
  } catch (e) {
    /* không truy cập được bộ nhớ trình duyệt */
  }
  document.cookie = 'access_token=; Max-Age=0; path=/';
  window.location.href = '/login';
}

/** Hạn xác nhận lớp: "14:30 30/11/2026" (giờ máy người dùng). */
export function formatDeadline(value) {
  if (!value) return '';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '';
  const p = (n) => String(n).padStart(2, '0');
  return `${p(d.getHours())}:${p(d.getMinutes())} ${p(d.getDate())}/${p(d.getMonth() + 1)}/${d.getFullYear()}`;
}

/** Lỗi 403 "cần gói hội viên" do CurrentUserResolver trả về khi gia sư hết gói / chưa có gói. */
export function isMembershipLockedError(err) {
  return Boolean(err) && err.status === 403 && /gói hội viên/i.test(String(err.userMessage || err.message || ''));
}

/**
 * Hiện thông báo lỗi tải dữ liệu, trừ khi đó là lỗi "cần gói hội viên" và trang đã có thẻ khóa của tutor-layout
 * (thẻ khóa đã nói đúng nội dung đó). Thẻ khóa có thể hiện sau lỗi API một chút nên chờ trước khi quyết định;
 * không thấy thẻ khóa (ví dụ không kiểm tra được gói) thì vẫn hiện thông báo như bình thường.
 */
export function notifyUnlessMembershipGate(err, show, { doc = globalThis.document, waitMs = 1500 } = {}) {
  if (!isMembershipLockedError(err)) {
    show();
    return;
  }
  setTimeout(() => {
    if (!doc || !doc.querySelector('[data-membership-gate]')) show();
  }, waitMs);
}

/**
 * Hình thức học trong form tạo lớp: luôn cho cả hai hình thức (không phụ thuộc bài đăng), điền sẵn theo hình thức
 * học viên chọn khi kết nối (kết nối kiểu cũ: online). Gia sư đổi thì học viên thấy rõ khi xác nhận lớp.
 * @returns {{modes: string[], mode: string, note: string}} note rỗng = không cần ghi chú
 */
export function createModeOptions(learner) {
  const chosen = learner?.learningMode === 'OFFLINE' || learner?.learningMode === 'ONLINE' ? learner.learningMode : null;
  return {
    modes: ['ONLINE', 'OFFLINE'],
    mode: chosen || 'ONLINE',
    note: chosen
      ? `Học viên chọn ${chosen === 'OFFLINE' ? 'học trực tiếp' : 'học online'} khi kết nối. Bạn vẫn đổi được; học viên sẽ thấy rõ chỗ khác khi xác nhận lớp.`
      : ''
  };
}

/**
 * Đề nghị đổi hình thức học nói bằng lời (giống thông báo máy chủ gửi).
 * @param {{learningMode:string, locationDetails?:string, meetingLink?:string}} r đề nghị
 * @param {string} currentMode hình thức lớp đang học
 */
export function deliveryProposalPhrase(r, currentMode) {
  if (!r) return '';
  if (r.learningMode === 'OFFLINE') {
    return currentMode === 'OFFLINE'
      ? `đổi địa điểm học sang ${r.locationDetails || ''}`
      : `chuyển sang học trực tiếp tại ${r.locationDetails || ''}`;
  }
  return `chuyển sang học online${r.meetingLink ? `, link phòng học: ${r.meetingLink}` : ''}`;
}

/**
 * Gia sư sửa hình thức học: có phải gửi đề nghị chờ học viên đồng ý không.
 * Đổi online ↔ trực tiếp hoặc đổi địa điểm → cần đồng ý; lớp online chỉ đổi link → áp dụng ngay.
 */
export function deliveryNeedsConsent(current, next) {
  const wasOffline = current?.learningMode === 'OFFLINE';
  const toOffline = next?.learningMode === 'OFFLINE';
  if (wasOffline !== toOffline) return true;
  return toOffline && (next.locationDetails || '').trim() !== (current.locationDetails || '').trim();
}

/**
 * Lịch hằng tuần, mỗi buổi một dòng: "Thứ Ba · 19:30 – 21:00 (90 phút)".
 * @returns {string[]}
 */
export function scheduleLines(list, { withDuration = false } = {}) {
  return sortSchedules(list).map((s) => `${dayOfWeekLabel(s.dayOfWeek)} · ${shortTime(s.startTime)} – ${shortTime(s.endTime)}`
    + (withDuration ? ` (${durationLabel(s.startTime, s.endTime)})` : '')
    + (s.startsFrom ? ` · từ ${ymdToVi(s.startsFrom)}` : ''));
}

/**
 * Lớp đã thật sự mở (đang hoạt động hoặc đã hoàn thành). Lớp chờ xác nhận / đã đóng (học viên từ chối, gia sư hủy,
 * quá hạn xác nhận) chưa từng hoạt động nên không có bài tập, tài liệu — không tính vào các trang tổng hợp.
 */
export function isOpenedClass(c) {
  return c?.status === 'ACTIVE' || c?.status === 'COMPLETED';
}

/** "2026-12-14" → "14/12/2026" (không qua Date nên không lệch múi giờ); chuỗi không hợp lệ → ''. */
export function ymdToVi(ymd) {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(ymd || ''));
  return m ? `${m[3]}/${m[2]}/${m[1]}` : '';
}

/** Thứ của ngày "yyyy-mm-dd" theo quy ước 1 = Thứ Hai … 7 = Chủ nhật. */
function isoDayOf(ymd) {
  const [y, mo, d] = String(ymd).split('-').map(Number);
  const day = new Date(Date.UTC(y, mo - 1, d)).getUTCDay();
  return day === 0 ? 7 : day;
}

/** Buổi đầu tiên theo lịch mới: ngày đúng thứ dayOfWeek trong tuần bắt đầu từ applyFrom (Thứ Hai) → "yyyy-mm-dd". */
export function firstNewSessionDate(applyFrom, dayOfWeek) {
  if (!applyFrom || !dayOfWeek) return '';
  const [y, mo, d] = String(applyFrom).split('-').map(Number);
  const date = new Date(Date.UTC(y, mo - 1, d + (Number(dayOfWeek) - isoDayOf(applyFrom) + 7) % 7));
  return date.toISOString().slice(0, 10);
}

/**
 * Một buổi đã dời / hủy riêng của khung đang sửa (được giữ nguyên khi đổi lịch cố định):
 * "Thứ Hai 14/12/2026: đã dời sang Thứ Bảy 19/12/2026, 19:00 – 20:30" hoặc "Thứ Hai 21/12/2026: đã hủy".
 */
export function keptChangeLine(c) {
  const head = `${dayOfWeekLabel(isoDayOf(c.originalDate))} ${ymdToVi(c.originalDate)}`;
  if (c.cancelled) return `${head}: đã hủy`;
  return `${head}: đã dời sang ${dayOfWeekLabel(isoDayOf(c.newDate))} ${ymdToVi(c.newDate)}, ${shortTime(c.startTime)} – ${shortTime(c.endTime)}`;
}

/**
 * Thông tin chi tiết lớp gia sư vừa tạo (chờ học viên xác nhận), mỗi mục một nhãn + các dòng, để hộp "Xem chi tiết lớp".
 * @returns {{label:string, lines:string[]}[]}
 */
export function pendingCourseDetail(c) {
  if (!c) return [];
  const offline = c.learningMode === 'OFFLINE';
  const rows = [
    { label: 'Gia sư', lines: [c.tutorName || 'Gia sư'] },
    { label: 'Ngày bắt đầu', lines: [c.courseStartDate ? formatDateVi(c.courseStartDate) : 'Chưa có'] }
  ];
  if (c.courseEndDate) rows.push({ label: 'Dự kiến kết thúc', lines: [formatDateVi(c.courseEndDate)] });
  if (c.totalSessions) rows.push({ label: 'Tổng số buổi', lines: [`${c.totalSessions} buổi`] });
  rows.push({ label: 'Lịch học hằng tuần', lines: c.schedules?.length ? scheduleLines(c.schedules, { withDuration: true }) : ['Chưa có lịch học'] });
  rows.push({
    label: 'Hình thức học',
    lines: offline
      ? ['Học trực tiếp', c.locationDetails ? `Địa điểm: ${c.locationDetails}` : 'Chưa có địa điểm']
      : ['Học online', c.meetingLink ? `Link phòng học: ${c.meetingLink}` : 'Gia sư sẽ gửi link phòng học']
  });
  if (c.confirmDeadline) rows.push({ label: 'Hạn xác nhận', lines: [formatDeadline(c.confirmDeadline)] });
  return rows;
}

/**
 * Một chỗ khác yêu cầu kết nối, chuẩn bị để so sánh hai cột: dòng nào chỉ có ở một bên thì changed = true
 * (bên học viên chọn: bị bỏ; bên gia sư xếp: mới thêm). Dòng có ở cả hai bên là giữ nguyên.
 * @param {{field:string, requested:string[], actual:string[]}} change
 */
export function connectionChangeColumns(change) {
  const requested = Array.isArray(change?.requested) ? change.requested : [];
  const actual = Array.isArray(change?.actual) ? change.actual : [];
  return {
    field: change?.field || '',
    requested: requested.map((text) => ({ text, changed: !actual.includes(text) })),
    actual: actual.map((text) => ({ text, changed: !requested.includes(text) }))
  };
}

/** Lớp chờ học viên xác nhận đã quá hạn (confirmDeadline đã qua) → không còn cho Đồng ý / Từ chối / Hủy. */
export function isConfirmExpired(c, now = Date.now()) {
  if (!c || c.status !== 'PENDING_CONFIRM' || !c.confirmDeadline) return false;
  const t = new Date(c.confirmDeadline).getTime();
  return !Number.isNaN(t) && t <= now;
}

/** Số mili giây tới hạn xác nhận gần nhất còn chưa qua (để tải lại danh sách đúng lúc hết hạn); null nếu không có. */
export function msUntilNextConfirmDeadline(list, now = Date.now()) {
  let best = null;
  for (const c of Array.isArray(list) ? list : []) {
    if (!c || c.status !== 'PENDING_CONFIRM' || !c.confirmDeadline) continue;
    const t = new Date(c.confirmDeadline).getTime();
    if (Number.isNaN(t) || t <= now) continue;
    if (best === null || t - now < best) best = t - now;
  }
  return best;
}

/** Form tạo lớp: nhắc khi lớp gần nhất với học viên đã tự đóng vì quá hạn xác nhận. */
export function unconfirmedHintText(learner) {
  if (!learner?.lastUnconfirmedAt) return '';
  const d = new Date(learner.lastUnconfirmedAt);
  const when = Number.isNaN(d.getTime()) ? '' : ` (${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')})`;
  return `Lớp trước với học viên này đã đóng do quá hạn xác nhận${when}. Nên liên hệ học viên trước khi tạo lại.`;
}

/** Đầu câu ghi chú của lớp học viên từ chối vì không muốn học với gia sư này nữa (khớp ClassroomServiceImpl.STOPPED_NOTE). */
export const STOPPED_NOTE = 'Học viên không muốn tiếp tục học';

/** Lớp bị từ chối kiểu "không muốn học nữa" → lý do học viên ghi ('' nếu không ghi); lớp khác → null. */
export function stoppedReason(note) {
  const text = String(note || '').trim();
  if (!text.startsWith(STOPPED_NOTE)) return null;
  return text.slice(STOPPED_NOTE.length).replace(/^\.\s*Lý do:\s*/, '').trim();
}

/** Số thẻ lớp mỗi trang của danh sách lớp. */
export const CLASS_LIST_PAGE = 6;

/** Nút lọc trạng thái của danh sách lớp (thứ tự hiển thị). */
export const CLASS_FILTERS = [
  { key: 'active', label: 'Đang hoạt động' },
  { key: 'pending', label: 'Chờ xác nhận' },
  { key: 'completed', label: 'Đã hoàn thành' },
  { key: 'closed', label: 'Đã đóng' },
  { key: 'all', label: 'Tất cả' }
];
const FILTER_OF_STATUS = { ACTIVE: 'active', PENDING_CONFIRM: 'pending', COMPLETED: 'completed', CLOSED: 'closed' };

/**
 * Thứ tự thẻ lớp khi xem "Tất cả": chờ xác nhận, đang hoạt động, đã hoàn thành, đã đóng.
 * Cùng nhóm thì giữ thứ tự backend trả về.
 */
export function sortClassesForList(list) {
  const rank = { PENDING_CONFIRM: 0, ACTIVE: 1, COMPLETED: 2, CLOSED: 3 };
  return (list || []).map((c, i) => ({ c, i }))
    .sort((a, b) => ((rank[a.c.status] ?? 4) - (rank[b.c.status] ?? 4)) || a.i - b.i)
    .map((x) => x.c);
}

/**
 * Nút lọc mở sẵn khi vào trang. Học viên (`preferPending`) có lớp chờ xác nhận thì mở "Chờ xác nhận" vì chỉ có
 * 24 giờ để trả lời; còn lại mở "Đang hoạt động", chưa có lớp nào đang hoạt động thì "Tất cả" (không ra trang trống).
 */
export function defaultClassFilter(list, { preferPending = false } = {}) {
  const has = (st) => (list || []).some((c) => c.status === st);
  if (preferPending && has('PENDING_CONFIRM')) return 'pending';
  return has('ACTIVE') ? 'active' : 'all';
}

/**
 * Danh sách lớp sau tìm kiếm + lọc trạng thái + phân trang.
 * Tìm trong tên lớp hoặc tên người còn lại (`nameOf`: học viên với gia sư, gia sư với học viên), phân biệt dấu tiếng Việt.
 * `counts` đếm theo kết quả tìm kiếm để số trên nút lọc khớp với ô tìm.
 */
export function classListView(list, { status = 'all', keyword = '', page = 0, size = CLASS_LIST_PAGE, nameOf = (c) => c.learnerName } = {}) {
  // Tìm đúng chữ tiếng Việt (có dấu), không phân biệt hoa thường: "ăn" khớp "Văn", "an" thì không khớp "Văn" / "Hoàng"
  const viLower = (x) => String(x || '').normalize('NFC').toLocaleLowerCase('vi').replace(/\s+/g, ' ').trim();
  const kw = viLower(keyword);
  const matches = (c) => viLower(`${c.title} ${nameOf(c) || ''}`).includes(kw);
  const matched = sortClassesForList(list).filter((c) => !kw || matches(c));
  const counts = { all: matched.length };
  CLASS_FILTERS.forEach((f) => { if (f.key !== 'all') counts[f.key] = matched.filter((c) => FILTER_OF_STATUS[c.status] === f.key).length; });
  const filtered = status === 'all' ? matched : matched.filter((c) => FILTER_OF_STATUS[c.status] === status);
  const totalPages = Math.max(1, Math.ceil(filtered.length / size));
  const current = Math.min(Math.max(0, Number(page) || 0), totalPages - 1);
  return { counts, total: filtered.length, page: current, totalPages, size, items: filtered.slice(current * size, (current + 1) * size) };
}

// ----------------------------------------------------------------------------
// Mở tệp của lớp (tài liệu, đề bài, bài nộp): xem trong tab mới hay tải về
// ----------------------------------------------------------------------------
const VIEWABLE_EXTENSIONS = new Set(['pdf', 'png', 'jpg', 'jpeg', 'gif', 'webp', 'mp3', 'wav', 'ogg', 'm4a', 'txt']);

/** Trình duyệt xem trực tiếp được (PDF, ảnh, âm thanh); tệp Word… thì chỉ tải về. Không rõ tên tệp → coi như xem được. */
export function canViewInBrowser(fileName) {
  const m = /\.([a-z0-9]+)$/i.exec(String(fileName || '').trim());
  return !m || VIEWABLE_EXTENSIONS.has(m[1].toLowerCase());
}

/** Phần thêm vào nút tệp: thuộc tính tên tệp + biểu tượng tải xuống cho tệp trình duyệt không xem được. */
export function fileOpenAttrs(fileName) {
  return `data-file-name="${escapeHtml(fileName || '')}"`;
}
export function downloadBadgeHtml(fileName) {
  return canViewInBrowser(fileName) ? ''
    : '<span class="material-symbols-outlined text-[16px] shrink-0 text-on-surface-variant" title="Tải về" aria-label="Tải về">download</span>';
}

/**
 * Mở tệp lấy qua API (có token): tệp xem được → tab mới (mở tab ngay khi bấm để không bị chặn cửa sổ bật lên);
 * tệp Word… → tải thẳng về máy với đúng tên, không mở tab trống.
 */
export async function openFileBlob(load, { button = null, fileName = '', onError = () => {} } = {}) {
  const view = canViewInBrowser(fileName);
  const tab = view ? window.open('', '_blank') : null;
  if (button) button.disabled = true;
  try {
    const blob = await load();
    const url = URL.createObjectURL(blob);
    if (view) {
      if (tab) tab.location.href = url;
      else window.location.href = url;
    } else {
      const link = document.createElement('a');
      link.href = url;
      link.download = fileName || 'tep-tai-ve';
      document.body.appendChild(link);
      link.click();
      link.remove();
    }
    setTimeout(() => URL.revokeObjectURL(url), 60000);
  } catch (err) {
    if (tab) tab.close();
    onError(err);
  } finally {
    if (button) button.disabled = false;
  }
}

/**
 * Hộp xác nhận dùng chung (thay confirm() của trình duyệt): trả Promise<boolean>.
 * Esc / bấm nền / "Ở lại" = false. Mở lại khi đang mở thì hộp cũ trả false.
 */
export function confirmDialog({ title, text, okText = 'Đồng ý', cancelText = 'Ở lại', danger = false } = {}) {
  let modal = document.getElementById('kzConfirmDialog');
  if (!modal) {
    modal = document.createElement('div');
    modal.id = 'kzConfirmDialog';
    modal.className = 'fixed inset-0 z-[70] hidden items-center justify-center bg-black/40 p-4';
    modal.setAttribute('role', 'dialog');
    modal.setAttribute('aria-modal', 'true');
    modal.innerHTML = `
      <div class="kz-card w-full max-w-md p-6 space-y-3 bg-surface-container-lowest rounded-2xl shadow-xl">
        <h2 data-title class="font-title-md text-title-md text-on-surface"></h2>
        <p data-text class="text-on-surface-variant [overflow-wrap:anywhere]"></p>
        <div class="flex justify-end gap-2 pt-2">
          <button type="button" data-cancel class="kz-btn h-10 px-4"></button>
          <button type="button" data-ok class="kz-btn kz-btn-primary h-10 px-4"></button>
        </div>
      </div>`;
    document.body.appendChild(modal);
  }
  modal._resolve?.(false);
  modal.querySelector('[data-title]').textContent = title || '';
  modal.querySelector('[data-text]').textContent = text || '';
  const ok = modal.querySelector('[data-ok]');
  ok.textContent = okText;
  ok.classList.toggle('!bg-error', danger);
  modal.querySelector('[data-cancel]').textContent = cancelText;
  modal.classList.remove('hidden');
  modal.classList.add('flex');
  return new Promise((resolve) => {
    const done = (v) => {
      modal.classList.add('hidden');
      modal.classList.remove('flex');
      document.removeEventListener('keydown', onKey);
      modal._resolve = null;
      resolve(v);
    };
    const onKey = (e) => { if (e.key === 'Escape') done(false); };
    modal._resolve = done;
    document.addEventListener('keydown', onKey);
    ok.onclick = () => done(true);
    modal.querySelector('[data-cancel]').onclick = () => done(false);
    modal.onclick = (e) => { if (e.target === modal) done(false); };
    ok.focus();
  });
}
