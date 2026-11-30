/**
 * Quy tắc biểu mẫu dùng chung cho khu quản trị (Admin, Quản lý, CS — FE-11, FE-12).
 *
 * 1. Dấu sao đỏ: nhãn của mọi ô đang bắt buộc (thuộc tính `required` hoặc `aria-required="true"`, không bị vô hiệu)
 *    tự có dấu * đỏ; ô đổi bắt buộc ↔ không bắt buộc bằng JS (ví dụ theo vai trò, theo nhà cung cấp) thì dấu sao tự đổi theo.
 *    Nhãn nhóm (một dòng chữ cho cả cụm lựa chọn) đặt `data-required` để có dấu sao; `data-required="false"` để tạm ẩn.
 *
 * 2. Kiểm tra khi bấm gửi (chặn trước khi trang gọi máy chủ, báo ngay tại ô sai bằng tiếng Việt):
 *    - ô bắt buộc để trống hoặc chỉ có khoảng trắng;
 *    - email, số điện thoại, địa chỉ https, số nằm ngoài khoảng cho phép, quá số ký tự;
 *    - khoảng ngày của bộ lọc: `<form data-date-range="tên ô từ ngày,tên ô đến ngày">`, thêm tùy chọn
 *      `data-range-both` (chọn đủ hai ngày hoặc bỏ trống cả hai), `data-range-not-future` (không chọn ngày sau hôm nay),
 *      `data-range-max-days="366"` (độ dài tối đa của khoảng).
 *    Biểu mẫu khai báo sẵn `novalidate` trong HTML là biểu mẫu tự kiểm tra bằng code riêng: chỉ nhận dấu sao, không bị chặn ở đây.
 *    Biểu mẫu nào không muốn áp dụng thì thêm `data-no-rules`.
 */

const STYLE = `.req-mark{color:#c62828;font-weight:700;margin-left:3px;text-decoration:none}`;
/** Giống quy tắc máy chủ (PersonalProfileService): chữ số, dấu + và khoảng trắng, 8–20 ký tự. */
export const PHONE_PATTERN = /^[0-9+ ]{8,20}$/;
export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const TEXT_TYPES = new Set(['text', 'search', 'email', 'tel', 'url', 'password', 'number', 'textarea', 'date', 'datetime-local', 'time', 'month', 'select-one', 'file']);

let started = false;
let scheduled = false;

function controlOf(label) {
  return label.control || (label.htmlFor ? document.getElementById(label.htmlFor) : null);
}

export function isRequired(control) {
  return Boolean(control) && !control.disabled && (control.required || control.getAttribute('aria-required') === 'true');
}

/** Ô đang hiển thị (ô ẩn hoặc nằm trong khối ẩn thì không kiểm tra, không báo lỗi). */
function visible(control) {
  return control.type !== 'hidden' && !control.closest('[hidden]') && control.getClientRects().length > 0;
}

function setMark(element, on) {
  let mark = element.querySelector(':scope > .req-mark');
  if (on && !mark) {
    mark = document.createElement('span');
    mark.className = 'req-mark'; mark.setAttribute('aria-hidden', 'true'); mark.textContent = '*';
    // Nhãn bọc cả ô nhập: đặt dấu sao ngay sau chữ của nhãn, trước ô nhập.
    const inner = element.querySelector(':scope > input, :scope > select, :scope > textarea');
    element.insertBefore(mark, inner || null);
  } else if (!on && mark) mark.remove();
}

/** Cập nhật dấu sao cho toàn trang (gọi lại được nhiều lần, không thay đổi gì nếu đã đúng). */
export function refreshRequiredMarks(root = document) {
  root.querySelectorAll('label').forEach(label => {
    if (label.hasAttribute('data-required')) return;
    const control = controlOf(label);
    const choice = control && (control.type === 'checkbox' || control.type === 'radio');
    setMark(label, Boolean(control) && !choice && isRequired(control));
  });
  root.querySelectorAll('[data-required]').forEach(element => setMark(element, element.dataset.required !== 'false'));
}

function scheduleRefresh() {
  if (scheduled) return;
  scheduled = true;
  requestAnimationFrame(() => { scheduled = false; refreshRequiredMarks(); });
}

/** Tên ô để ghép vào câu báo lỗi: chữ của nhãn (bỏ dấu *), nếu không có thì lấy title / aria-label. */
function fieldName(control) {
  const label = control.labels && control.labels[0];
  let name = '';
  if (label) {
    const copy = label.cloneNode(true);
    copy.querySelectorAll('.req-mark, input, select, textarea, small').forEach(node => node.remove());
    name = copy.textContent;
  }
  name = (name || control.getAttribute('aria-label') || control.title || control.placeholder || 'thông tin này')
    .replace(/\(.*?\)/g, '').replace(/\s+/g, ' ').trim();
  // "Họ và tên" → "họ và tên" để ghép vào câu; giữ nguyên chữ viết tắt như "API key", "SMTP".
  return /^\p{Lu}\p{Ll}/u.test(name) ? name.charAt(0).toLowerCase() + name.slice(1) : name;
}
const upperFirst = text => text.charAt(0).toUpperCase() + text.slice(1);

/** Ô theo tên trong biểu mẫu. */
const fieldByName = (form, name) => form.querySelector('[name="' + name + '"]');
const formatDay = value => value.split('-').reverse().join('/');
const today = () => {
  const now = new Date(); const local = new Date(now.getTime() - now.getTimezoneOffset() * 60000);
  return local.toISOString().slice(0, 10);
};

/** Lỗi của một ô (chuỗi rỗng nếu hợp lệ). */
export function fieldError(control) {
  if (control.disabled || !visible(control)) return '';
  const type = control.type;
  const raw = typeof control.value === 'string' ? control.value : '';
  const value = raw.trim();
  const name = fieldName(control);
  if (isRequired(control) && TEXT_TYPES.has(type) && (type === 'file' ? !control.files?.length : !value)) {
    return (control.tagName === 'SELECT' || type === 'date' || type === 'datetime-local' || type === 'file' ? 'Vui lòng chọn ' : 'Vui lòng nhập ') + name + '.';
  }
  if (!value) return '';
  if (type === 'email' && !EMAIL_PATTERN.test(value)) return 'Email chưa đúng định dạng, ví dụ: ten@kizuna.vn.';
  if (type === 'tel' && !PHONE_PATTERN.test(value)) return 'Số điện thoại chỉ gồm chữ số, dấu + hoặc khoảng trắng, dài 8–20 ký tự.';
  if (type === 'url' && !/^https:\/\/[^\s/$.?#].[^\s]*$/i.test(value) && !/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?(\/\S*)?$/i.test(value))
    return 'Địa chỉ phải bắt đầu bằng https://, ví dụ: https://api.groq.com/openai/v1.';
  if (type === 'number') {
    const number = Number(value);
    if (!Number.isFinite(number) || control.validity.badInput) return 'Vui lòng nhập số cho ' + name + '.';
    if (control.step !== 'any' && control.validity.stepMismatch) return upperFirst(name) + ' phải là số nguyên.';
    if (control.min !== '' && number < Number(control.min)) return upperFirst(name) + ' tối thiểu là ' + control.min + '.';
    if (control.max !== '' && number > Number(control.max)) return upperFirst(name) + ' tối đa là ' + control.max + '.';
  }
  if (type === 'date') {
    if (control.max && value > control.max) return upperFirst(name) + ' không được sau ngày ' + formatDay(control.max) + '.';
    if (control.min && value < control.min) return upperFirst(name) + ' không được trước ngày ' + formatDay(control.min) + '.';
  }
  if (control.maxLength > 0 && [...raw].length > control.maxLength) return upperFirst(name) + ' tối đa ' + control.maxLength + ' ký tự.';
  if (control.minLength > 0 && [...value].length < control.minLength) return upperFirst(name) + ' cần ít nhất ' + control.minLength + ' ký tự.';
  return '';
}

/** Lỗi của khoảng ngày trong bộ lọc: [ô cần báo, câu báo lỗi] hoặc null. */
export function dateRangeError(form) {
  const names = (form.dataset.dateRange || '').split(',').map(name => name.trim()).filter(Boolean);
  if (names.length !== 2) return null;
  const from = fieldByName(form, names[0]), to = fieldByName(form, names[1]);
  if (!from || !to) return null;
  const start = from.value, end = to.value;
  if (form.hasAttribute('data-range-both') && Boolean(start) !== Boolean(end))
    return [start ? to : from, 'Vui lòng chọn đủ cả "Từ ngày" và "Đến ngày", hoặc bỏ trống cả hai để xem 7 ngày gần nhất.'];
  if (form.hasAttribute('data-range-not-future')) {
    const now = today();
    if (start && start > now) return [from, '"Từ ngày" không được sau hôm nay (' + formatDay(now) + ').'];
    if (end && end > now) return [to, '"Đến ngày" không được sau hôm nay (' + formatDay(now) + ').'];
  }
  if (start && end && start > end) return [to, '"Đến ngày" phải bằng hoặc sau "Từ ngày".'];
  const maxDays = Number(form.dataset.rangeMaxDays || 0);
  if (start && end && maxDays) {
    const days = Math.round((Date.parse(end) - Date.parse(start)) / 86400000) + 1;
    if (days > maxDays) return [to, 'Khoảng thời gian tối đa ' + maxDays + ' ngày (đang chọn ' + days + ' ngày).'];
  }
  return null;
}

/** Kiểm tra cả biểu mẫu; sai thì báo ở ô sai đầu tiên và trả false. */
export function validateForm(form) {
  let first = null;
  for (const control of form.querySelectorAll('input, select, textarea')) {
    const message = fieldError(control);
    control.setCustomValidity(message);
    if (message && !first) first = control;
  }
  if (!first) {
    const range = dateRangeError(form);
    if (range) { range[0].setCustomValidity(range[1]); first = range[0]; }
  }
  if (first) { first.focus(); first.reportValidity(); return false; }
  return true;
}

/** Bộ lọc ngày "không quá hôm nay": đặt max cho ô chọn ngày để lịch không cho chọn ngày tương lai. */
function applyDateLimits(root = document) {
  root.querySelectorAll('form[data-range-not-future][data-date-range]').forEach(form => {
    const now = today();
    form.dataset.dateRange.split(',').forEach(name => { const input = fieldByName(form, name.trim()); if (input && !input.max) input.max = now; });
  });
}

/** Bật quy tắc cho trang hiện tại (gọi một lần, an toàn nếu gọi lại). */
export function startFormRules() {
  if (started) return;
  started = true;
  if (!document.getElementById('kzFormRulesStyle')) {
    const style = document.createElement('style'); style.id = 'kzFormRulesStyle'; style.textContent = STYLE; document.head.append(style);
  }
  // Biểu mẫu tự kiểm tra (novalidate có sẵn trong HTML) được giữ nguyên; các biểu mẫu khác do lớp này kiểm tra.
  const adopt = form => {
    if (form.dataset.formRules || form.hasAttribute('data-no-rules')) return;
    form.dataset.formRules = form.noValidate ? 'self' : 'on';
    if (form.dataset.formRules === 'on') form.noValidate = true;
  };
  document.querySelectorAll('form').forEach(adopt);
  applyDateLimits();
  document.addEventListener('submit', event => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement)) return;
    adopt(form);
    if (form.dataset.formRules !== 'on') return;
    if (!validateForm(form)) { event.preventDefault(); event.stopImmediatePropagation(); }
  }, true);
  // Sửa ô đang báo lỗi thì bỏ báo lỗi ngay.
  const clear = event => { const control = event.target; if (control?.setCustomValidity && control.validationMessage) control.setCustomValidity(''); };
  document.addEventListener('input', clear, true);
  document.addEventListener('change', clear, true);
  refreshRequiredMarks();
  new MutationObserver(records => {
    if (records.every(record => record.type === 'childList' && [...record.addedNodes, ...record.removedNodes].every(node => node.classList?.contains('req-mark')))) return;
    records.forEach(record => record.addedNodes.forEach(node => {
      if (node.nodeType !== 1) return;
      if (node.tagName === 'FORM') adopt(node);
      node.querySelectorAll?.('form').forEach(adopt);
    }));
    applyDateLimits();
    scheduleRefresh();
  }).observe(document.body, {subtree: true, childList: true, attributes: true, attributeFilter: ['required', 'disabled', 'aria-required', 'data-required', 'hidden']});
}
