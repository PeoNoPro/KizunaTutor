import test from 'node:test';
import assert from 'node:assert/strict';

// Môi trường tối thiểu: form-rules.js chỉ cần document/requestAnimationFrame khi startFormRules() chạy.
globalThis.document = {getElementById: () => null};
const {fieldError, dateRangeError, PHONE_PATTERN, EMAIL_PATTERN} = await import('../js/form-rules.js');

/** Ô nhập giả: đủ thuộc tính mà fieldError đọc. */
function control({type = 'text', value = '', label = 'Họ và tên', required = false, tag = 'INPUT', ...rest} = {}) {
  return {
    type, value, tagName: tag, required, disabled: false, maxLength: -1, minLength: -1, min: '', max: '', step: '',
    labels: label ? [{cloneNode: () => ({querySelectorAll: () => [], textContent: label})}] : [],
    getAttribute: () => null, closest: () => null, getClientRects: () => [1],
    validity: {badInput: false, stepMismatch: false}, ...rest,
  };
}

test('ô bắt buộc trống hoặc chỉ có khoảng trắng -> "Vui lòng nhập ..." với tên ô viết thường', () => {
  assert.equal(fieldError(control({required: true, value: ''})), 'Vui lòng nhập họ và tên.');
  assert.equal(fieldError(control({required: true, value: '   '})), 'Vui lòng nhập họ và tên.');
});

test('ô chọn bắt buộc chưa chọn -> "Vui lòng chọn ..."', () => {
  assert.equal(fieldError(control({type: 'select-one', tag: 'SELECT', required: true, label: 'Vai trò'})), 'Vui lòng chọn vai trò.');
});

test('giữ nguyên chữ viết tắt trong tên ô (API key)', () => {
  assert.equal(fieldError(control({type: 'password', required: true, label: 'API key'})), 'Vui lòng nhập API key.');
});

test('ô bị vô hiệu hoặc đang ẩn thì không báo lỗi', () => {
  assert.equal(fieldError(control({required: true, disabled: true})), '');
  assert.equal(fieldError(control({required: true, closest: () => ({})})), '');
});

test('ô không bắt buộc để trống thì hợp lệ', () => {
  assert.equal(fieldError(control({type: 'tel', label: 'Số điện thoại'})), '');
});

test('email sai định dạng', () => {
  assert.match(fieldError(control({type: 'email', value: 'abc@', label: 'Email'})), /Email chưa đúng định dạng/);
  assert.equal(fieldError(control({type: 'email', value: 'ten@kizuna.vn', label: 'Email'})), '');
  assert.ok(!EMAIL_PATTERN.test('a b@kizuna.vn'));
});

test('số điện thoại theo đúng quy tắc máy chủ (8–20 ký tự: số, +, khoảng trắng)', () => {
  assert.match(fieldError(control({type: 'tel', value: '09abc12345', label: 'Số điện thoại'})), /Số điện thoại chỉ gồm/);
  assert.match(fieldError(control({type: 'tel', value: '0123', label: 'Số điện thoại'})), /8–20/);
  assert.equal(fieldError(control({type: 'tel', value: '+84 901 234 567', label: 'Số điện thoại'})), '');
  assert.ok(PHONE_PATTERN.test('0901234567'));
});

test('số ngoài khoảng min/max', () => {
  const limit = extra => control({type: 'number', label: 'Dung lượng tối đa mỗi tệp (MB)', min: '1', max: '10', ...extra});
  assert.equal(fieldError(limit({value: '0'})), 'Dung lượng tối đa mỗi tệp tối thiểu là 1.');
  assert.equal(fieldError(limit({value: '11'})), 'Dung lượng tối đa mỗi tệp tối đa là 10.');
  assert.equal(fieldError(limit({value: '5'})), '');
});

test('địa chỉ máy chủ phải là https (hoặc localhost khi chạy thử)', () => {
  const url = value => fieldError(control({type: 'url', value, label: 'Địa chỉ máy chủ AI'}));
  assert.match(url('http://api.groq.com'), /https:\/\//);
  assert.equal(url('https://api.groq.com/openai/v1'), '');
  assert.equal(url('http://localhost:11434/v1'), '');
});

test('quá số ký tự cho phép', () => {
  assert.equal(fieldError(control({value: 'x'.repeat(6), maxLength: 5, label: 'Lý do'})), 'Lý do tối đa 5 ký tự.');
});

/** Biểu mẫu lọc giả có hai ô ngày. */
function filter(start, end, attrs = {}) {
  const from = {value: start, name: 'startDate'}, to = {value: end, name: 'endDate'};
  return {
    form: {dataset: {dateRange: 'startDate,endDate', rangeMaxDays: attrs.maxDays},
      querySelector: selector => ({'[name="startDate"]': from, '[name="endDate"]': to})[selector] || null,
      hasAttribute: name => Boolean(attrs[name])},
    from, to,
  };
}

test('khoảng ngày: chỉ chọn một ngày khi bộ lọc yêu cầu đủ cả hai', () => {
  const {form, to} = filter('2026-11-01', '', {'data-range-both': true});
  const [field, message] = dateRangeError(form);
  assert.equal(field, to);
  assert.match(message, /chọn đủ cả "Từ ngày" và "Đến ngày"/);
});

test('khoảng ngày: "Đến ngày" trước "Từ ngày"', () => {
  const {form} = filter('2026-11-20', '2026-11-10');
  assert.equal(dateRangeError(form)[1], '"Đến ngày" phải bằng hoặc sau "Từ ngày".');
});

test('khoảng ngày: chọn ngày sau hôm nay khi bộ lọc không cho tương lai', () => {
  const {form} = filter('2026-11-01', '2099-01-01', {'data-range-not-future': true});
  assert.match(dateRangeError(form)[1], /không được sau hôm nay/);
});

test('khoảng ngày: quá 366 ngày', () => {
  const {form} = filter('2025-01-01', '2026-01-10', {maxDays: '366'});
  assert.match(dateRangeError(form)[1], /tối đa 366 ngày \(đang chọn 375 ngày\)/);
});

test('khoảng ngày hợp lệ hoặc bỏ trống cả hai -> không lỗi', () => {
  assert.equal(dateRangeError(filter('2026-11-01', '2026-11-07', {'data-range-both': true, maxDays: '366'}).form), null);
  assert.equal(dateRangeError(filter('', '', {'data-range-both': true}).form), null);
});
