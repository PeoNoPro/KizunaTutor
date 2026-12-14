/**
 * KizunaTutor - Hồ sơ cá nhân của học viên (FE-02, User Story 1), mở từ menu tài khoản trong dashboard học viên.
 * Đặc tả: specs/002-profile-management/. Dữ liệu từ GET/PUT /api/profile/learner/me.
 *
 * Trang chia thành các hàng (thông tin cá nhân, địa chỉ, trình độ & mục tiêu, số điện thoại, mật khẩu).
 * Ba hàng đầu dùng chung một nút "Lưu thay đổi" (#profileSaveBar); số điện thoại và mật khẩu lưu riêng.
 * PUT cần đủ trường nên mỗi lần lưu ghép giá trị mới với hồ sơ hiện tại.
 * Trang có thể được nạp lại bởi sidebarRouter (thay <main> rồi import lại module) nên khởi tạo ngay khi module chạy.
 */

import { API, ApiError } from '/js/api.js';
import { API_CONFIG } from '/js/config/api.config.js';
import { mountChangePasswordForm } from '/components/change-password/change-password.js';
import { plainText } from '/js/address-helpers.js';
import { mountSearchableSelect } from '/js/searchable-select.js';

const MAX_AVATAR_SIZE = 5 * 1024 * 1024;
const AVATAR_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
const PHONE_PATTERN = /^(0|\+84)[0-9]{9}$/;
const AVATAR_URL_PATTERN = /^(https?:\/\/\S+|\/api\/profile\/avatar\/[A-Za-z0-9._-]+)?$/;
const DEFAULT_ERROR = 'Hệ thống đang bận, bạn vui lòng thử lại sau.';
const API_ORIGIN = new URL(API_CONFIG.BASE_URL).origin;

const $ = (id) => document.getElementById(id);
let profile = null;
let avatarUrl = '';
let vnProvinces = []; // [mã, tên tỉnh, [[mã, tên phường/xã]]] từ /js/vn-address-data.js
let provinceSelect = null;
let wardSelect = null;

function errorText(err) {
  return err instanceof ApiError ? err.message : DEFAULT_ERROR;
}

function showState(id) {
  ['profileLoading', 'profileError', 'profileContent'].forEach((s) => $(s).classList.toggle('hidden', s !== id));
}

// ----------------------------------------------------------------- Tiện ích hiển thị

/** Ảnh tải lên lưu dạng /api/profile/avatar/... nên cần gắn địa chỉ máy chủ backend. */
function avatarSrc(url) {
  if (!url) return '';
  return url.startsWith('/api/') ? `${API_ORIGIN}${url}` : url;
}

function renderAvatar(container, url, fullName) {
  container.replaceChildren();
  const initial = (fullName || '?').trim().charAt(0).toUpperCase() || '?';
  if (!url) {
    container.textContent = initial;
    return;
  }
  const img = document.createElement('img');
  img.src = avatarSrc(url);
  img.alt = 'Ảnh đại diện';
  img.className = 'w-full h-full object-cover';
  img.addEventListener('error', () => { container.textContent = initial; }, { once: true });
  container.appendChild(img);
}

function setFieldError(field, message) {
  const input = $(field);
  const hint = document.querySelector(`[data-error-for="${field}"]`);
  if (input) input.classList.toggle('border-[#BA1A1A]', Boolean(message));
  if (hint) {
    hint.textContent = message || '';
    hint.classList.toggle('hidden', !message);
  }
}

function setFormMessage(form, message, type = 'error') {
  const box = form.querySelector('[data-form-message]');
  const spacing = form.id === 'phoneForm' ? 'mt-3 ' : '';
  box.textContent = message || '';
  box.className = `${spacing}rounded-lg px-4 py-3 text-sm ${type === 'success'
    ? 'bg-[#059669]/10 border border-[#059669]/20 text-[#047857]'
    : 'bg-[#BA1A1A]/5 border border-[#BA1A1A]/20 text-[#BA1A1A]'}`;
  box.classList.toggle('hidden', !message);
}

function setSaving(form, saving, label) {
  const button = form.querySelector('[data-save]');
  button.disabled = saving;
  form.querySelector('[data-save-label]').textContent = saving ? 'Đang lưu...' : label;
}

function formatDateTime(value) {
  const date = value ? new Date(value) : null;
  return date && !Number.isNaN(date.getTime())
    ? date.toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' }) : '';
}

/** Đồng bộ tên và ảnh hiển thị ở sidebar/header dùng chung (đọc từ kizuna_user). */
function syncStoredUser(data) {
  try {
    const raw = localStorage.getItem('kizuna_user');
    if (!raw) return;
    const user = JSON.parse(raw) || {};
    user.fullName = data.fullName;
    user.avatarUrl = data.avatarUrl;
    localStorage.setItem('kizuna_user', JSON.stringify(user));
  } catch (e) { /* bỏ qua khi trình duyệt chặn localStorage */ }
  const sidebarName = $('sidebarLearnerName');
  if (sidebarName) sidebarName.textContent = data.fullName;
}

// ----------------------------------------------------------------- Đổ dữ liệu vào từng hàng

function fillPersonal() {
  avatarUrl = profile.avatarUrl || '';
  $('fullName').value = profile.fullName || '';
  $('email').value = profile.email || '';
  $('avatarUrl').value = avatarUrl;
  $('btnRemoveAvatar').classList.toggle('hidden', !avatarUrl);
  renderAvatar($('avatarPreview'), avatarUrl, profile.fullName);
  updateProfileDirty();
}

function fillLearning() {
  $('currentLevel').value = profile.currentLevel || '';
  $('targetLevel').value = profile.targetLevel || '';
  $('learningGoals').value = profile.learningGoals || '';
  updateProfileDirty();
}

function fillPhone() {
  $('phoneText').textContent = profile.phone || 'Chưa cập nhật';
  $('phoneText').classList.toggle('text-[#68737D]', !profile.phone);
  $('btnEditPhone').textContent = profile.phone ? 'Đổi số' : 'Thêm số';
  setPhoneEditing(false);
}

function fillAddress() {
  const province = matchName(provinceNames(), profile.province);
  provinceSelect.setOptions(withExtra(provinceNames(), province));
  provinceSelect.setValue(province);
  refreshWardOptions(province);
  wardSelect.setValue(matchName(wardNames(province), profile.ward));
  // Giá trị cũ không có trong danh mục (gõ tự do trước đây) vẫn giữ để không mất khi lưu
  wardSelect.setOptions(withExtra(wardNames(province), wardSelect.getValue()));
  $('address').value = profile.address || '';
  updateProfileDirty();
}

/** Danh mục 34 tỉnh / phường xã (sau 01/07/2025), tải động một lần; lỗi tải → danh sách rỗng. */
function loadVnProvinces() {
  return import('/js/vn-address-data.js')
    .then((m) => { vnProvinces = m.VN_PROVINCES; })
    .catch(() => { vnProvinces = []; });
}

/** "Thành phố Hà Nội" → "Hà Nội", "Tỉnh Bắc Ninh" → "Bắc Ninh" (tên ngắn, khớp dữ liệu cũ và khu vực gia sư). */
function shortProvinceName(name) {
  return String(name).replace(/^(Tỉnh|Thành phố)\s+/, '');
}

function provinceNames() {
  return vnProvinces.map((p) => shortProvinceName(p[1]));
}

function wardNames(province) {
  const p = vnProvinces.find((item) => shortProvinceName(item[1]) === province);
  return p ? p[2].map((w) => w[1]) : [];
}

/** Tìm tên trong danh mục khớp giá trị đã lưu, bỏ qua dấu / hoa thường / tiền tố "TP.", "Tỉnh"; không khớp → giữ nguyên. */
function matchName(names, saved) {
  const key = (s) => plainText(s).replace(/^(tp\.?|thanh pho|tinh)\s+/, '');
  const raw = String(saved || '').trim();
  if (!raw) return '';
  return names.find((n) => key(n) === key(raw)) || raw;
}

function withExtra(names, value) {
  return value && !names.includes(value) ? [value, ...names] : names;
}

/** Đổi tỉnh → nạp phường/xã của tỉnh đó; chưa chọn tỉnh thì khóa ô phường/xã. */
function refreshWardOptions(province) {
  wardSelect.setOptions(wardNames(province));
  wardSelect.setDisabled(!province);
}

function renderUpdatedAt() {
  const updated = formatDateTime(profile?.updatedAt);
  $('profileUpdatedAt').textContent = updated ? `Cập nhật lần cuối: ${updated}` : '';
}

function renderAll() {
  fillPersonal();
  fillLearning();
  fillPhone();
  fillAddress();
  renderUpdatedAt();
}

/** Nút lưu chung chỉ bật khi có ít nhất một thay đổi ở thông tin cá nhân, địa chỉ hoặc trình độ & mục tiêu. */
function updateProfileDirty() {
  const dirty = $('fullName').value.trim() !== (profile.fullName || '')
    || avatarUrl !== (profile.avatarUrl || '')
    || provinceSelect.getValue() !== (profile.province || '')
    || wardSelect.getValue() !== (profile.ward || '')
    || $('address').value.trim() !== (profile.address || '')
    || $('currentLevel').value !== (profile.currentLevel || '')
    || $('targetLevel').value !== (profile.targetLevel || '')
    || $('learningGoals').value.trim() !== (profile.learningGoals || '');
  $('btnSaveProfile').disabled = !dirty;
}

function setPhoneEditing(editing) {
  $('phoneView').classList.toggle('hidden', editing);
  $('phoneEdit').classList.toggle('hidden', !editing);
  setFieldError('phone', '');
  if (editing) {
    $('phone').value = profile.phone || '';
    $('phone').focus();
  }
}

// ----------------------------------------------------------------- Lưu

async function save(form, overrides, label) {
  const payload = {
    fullName: profile.fullName,
    phone: profile.phone || '',
    avatarUrl: profile.avatarUrl || '',
    currentLevel: profile.currentLevel || null,
    targetLevel: profile.targetLevel || null,
    learningGoals: profile.learningGoals || '',
    province: profile.province || '',
    ward: profile.ward || '',
    address: profile.address || '',
    ...overrides
  };
  setFormMessage(form, '');
  setSaving(form, true, label);
  try {
    profile = await API.profile.updateLearnerProfile(payload);
    syncStoredUser(profile);
    renderUpdatedAt();
    return true;
  } catch (err) {
    setFormMessage(form, errorText(err));
    return false;
  } finally {
    setSaving(form, false, label);
  }
}

/** Lưu chung thông tin cá nhân, địa chỉ, trình độ & mục tiêu trong một lần PUT; báo lỗi từng ô trước khi gửi. */
async function handleProfileSave(event) {
  event.preventDefault();
  const bar = $('profileSaveBar');
  const fullName = $('fullName').value.trim();
  const province = provinceSelect.getValue();
  const ward = wardSelect.getValue();
  const address = $('address').value.trim();
  const learningGoals = $('learningGoals').value.trim();

  const errors = {
    fullName: !fullName ? 'Vui lòng nhập họ và tên.'
      : fullName.length > 100 ? 'Họ và tên tối đa 100 ký tự.' : '',
    avatarUrl: AVATAR_URL_PATTERN.test(avatarUrl) ? '' : 'Đường dẫn ảnh đại diện phải bắt đầu bằng http:// hoặc https://.',
    province: province.length > 100 ? 'Tỉnh/Thành phố tối đa 100 ký tự.' : '',
    address: address.length > 255 ? 'Địa chỉ chi tiết tối đa 255 ký tự.' : '',
    learningGoals: learningGoals.length > 2000 ? 'Mục tiêu học tập tối đa 2000 ký tự.' : ''
  };
  Object.entries(errors).forEach(([field, message]) => setFieldError(field, message));
  const firstError = Object.keys(errors).find((field) => errors[field]);
  if (firstError) {
    setFormMessage(bar, 'Vui lòng kiểm tra lại các ô được đánh dấu đỏ.');
    if (firstError !== 'avatarUrl') $(firstError).focus();
    return;
  }

  const overrides = {
    fullName,
    avatarUrl,
    province,
    ward,
    address,
    currentLevel: $('currentLevel').value || null,
    targetLevel: $('targetLevel').value || null,
    learningGoals
  };
  if (await save(bar, overrides, 'Lưu thay đổi')) {
    fillPersonal();
    fillAddress();
    fillLearning();
    setFormMessage(bar, 'Cập nhật hồ sơ thành công.', 'success');
  }
}

async function handlePhoneSubmit(event) {
  event.preventDefault();
  const form = event.currentTarget;
  const phone = $('phone').value.trim();
  setFieldError('phone', '');
  if (!PHONE_PATTERN.test(phone)) return setFieldError('phone', 'Số điện thoại không đúng định dạng 10 chữ số.');
  if (phone === (profile.phone || '')) return setPhoneEditing(false);
  if (await save(form, { phone }, 'Lưu số mới')) {
    fillPhone();
    setFormMessage(form, 'Cập nhật số điện thoại thành công.', 'success');
  }
}

// ----------------------------------------------------------------- Ảnh đại diện

function setAvatar(url) {
  avatarUrl = url;
  $('avatarUrl').value = url;
  $('btnRemoveAvatar').classList.toggle('hidden', !url);
  renderAvatar($('avatarPreview'), url, $('fullName').value);
  updateProfileDirty();
}

async function handleAvatarFile(event) {
  const file = event.target.files && event.target.files[0];
  if (!file) return;
  setFieldError('avatarUrl', '');
  if (!AVATAR_TYPES.includes(file.type) || file.size > MAX_AVATAR_SIZE) {
    setFieldError('avatarUrl', 'Ảnh đại diện chỉ nhận tệp JPG, PNG hoặc WEBP, dung lượng tối đa 5MB.');
    event.target.value = '';
    return;
  }
  const label = $('avatarUploadLabel');
  label.textContent = 'Đang tải ảnh...';
  try {
    const uploaded = await API.profile.uploadAvatar(file);
    setAvatar(uploaded.avatarUrl);
  } catch (err) {
    setFieldError('avatarUrl', errorText(err));
  } finally {
    label.textContent = 'Tải ảnh lên';
    event.target.value = '';
  }
}

// ----------------------------------------------------------------- Khởi tạo

async function loadProfile() {
  showState('profileLoading');
  try {
    // Cần danh mục tỉnh / phường xã trước khi đổ địa chỉ vào ô chọn
    [profile] = await Promise.all([API.profile.getLearnerProfile(), provincesReady]);
    renderAll();
    showState('profileContent');
  } catch (err) {
    $('profileErrorMessage').textContent = errorText(err);
    showState('profileError');
  }
}

function bindEvents() {
  $('btnRetryProfile').addEventListener('click', loadProfile);

  // Một nút lưu chung; Enter trong ô nhập của 3 khối cũng lưu chung
  $('btnSaveProfile').addEventListener('click', handleProfileSave);
  ['personalForm', 'addressForm', 'learningForm'].forEach((id) => $(id).addEventListener('submit', handleProfileSave));
  ['fullName', 'address', 'learningGoals'].forEach((id) => $(id).addEventListener('input', updateProfileDirty));
  provinceSelect.onChange((province) => {
    refreshWardOptions(province);
    wardSelect.setValue(''); // đổi tỉnh thì phải chọn lại phường/xã
    setFieldError('ward', '');
    updateProfileDirty();
  });
  wardSelect.onChange(() => { setFieldError('ward', ''); updateProfileDirty(); });
  ['currentLevel', 'targetLevel'].forEach((id) => $(id).addEventListener('change', updateProfileDirty));
  $('avatarFile').addEventListener('change', handleAvatarFile);
  $('btnRemoveAvatar').addEventListener('click', () => setAvatar(''));

  $('phoneForm').addEventListener('submit', handlePhoneSubmit);
  $('btnEditPhone').addEventListener('click', () => {
    setFormMessage($('phoneForm'), '');
    setPhoneEditing(true);
  });
  $('btnCancelPhone').addEventListener('click', () => setPhoneEditing(false));

}

let provincesReady = Promise.resolve();

if ($('profileContent')) {
  provinceSelect = mountSearchableSelect($('provinceSelect'), { id: 'province', placeholder: 'Chọn tỉnh/thành phố', label: 'tỉnh / thành phố' });
  wardSelect = mountSearchableSelect($('wardSelect'), { id: 'ward', placeholder: 'Chọn phường/xã', label: 'phường / xã' });
  wardSelect.setDisabled(true);
  provincesReady = loadVnProvinces();
  bindEvents();
  mountChangePasswordForm($('changePasswordSection'));
  loadProfile();
}
