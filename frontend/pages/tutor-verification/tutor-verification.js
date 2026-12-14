/**
 * KizunaTutor - Xác minh hồ sơ gia sư (FE-03: UC-22, UC-23, UC-24, UC-82, UC-83; FE-16; FE-17 phương án A)
 * - Hồ sơ chưa nộp / cần bổ sung / được nộp lại: 3 bước (thông tin → giấy tờ → xác nhận và nộp).
 * - Đã nộp / đã phê duyệt / bị từ chối còn thời gian chờ: chế độ xem. Đã phê duyệt chỉ sửa được Chuyên môn
 *   (kinh nghiệm, giới thiệu — lưu ngay) và Giấy tờ (gửi yêu cầu cập nhật để cán bộ học vụ thẩm định).
 * Dữ liệu lấy từ API /api/tutor/verification; không dùng dữ liệu giả.
 */

import { API, ApiError } from '/js/api.js';
import { showToast } from '/js/main.js';
import { mountTutorLayout, setTutorIdentity } from '/components/tutor-layout/tutor-layout.js';
import {
  hasPendingUpdate, canUploadDocuments, documentChangeable, newDocumentCount, profileUpdateError,
  canRequestRemoval, removalError, rejectedProfileHint
} from '/js/verification-update-helpers.js';
import {
  REQUIRED_SLOTS, OPTIONAL_TYPES, documentsForSlot, otherIdentityDocuments, optionalDocuments, slotSatisfied,
  slotAcceptsUpload, slotDocumentTitle, optionalDocumentTitle, provinceOptions, wardOptions, addressFromChoice,
  choiceFromAddress, addressLabel, profileStepErrors, missingRequiredSlots, UPDATE_UPLOAD_CHOICES, uploadTarget,
  resumeStep, startStep, duplicateDocumentMessage, experienceError
} from '/js/verification-document-slots.js';
import { mountAddressCascade } from '/js/address-cascade-select.js';

mountTutorLayout('verification');

const MAX_FILE_SIZE = 10 * 1024 * 1024;
const ALLOWED_EXTENSIONS = ['pdf', 'png', 'jpg', 'jpeg'];
const MSG_INVALID_FILE = 'Tệp không hợp lệ. Vui lòng chọn tệp PDF, PNG hoặc JPG có dung lượng tối đa 10MB.';
const MSG_ADDRESS_LOAD_FAILED = 'Không tải được danh sách địa chỉ, vui lòng tải lại trang.';
const PROFILE_FIELDS = ['fullName', 'phone', 'dateOfBirth', 'address', 'experienceYears', 'highestJlptLevel', 'bio'];
const STAR = ' <span class="text-[#BA1A1A]" aria-hidden="true">*</span>';
const STEPS = ['Thông tin cá nhân', 'Giấy tờ xác minh', 'Xác nhận và nộp'];

const STATUS_STYLES = {
  UNVERIFIED: { css: 'tv-status-unverified', icon: 'radio_button_unchecked' },
  PENDING: { css: 'tv-status-pending', icon: 'hourglass_top' },
  ADDITIONAL_INFO_REQUIRED: { css: 'tv-status-needs-info', icon: 'edit_note' },
  APPROVED: { css: 'tv-status-approved', icon: 'verified' },
  REJECTED: { css: 'tv-status-rejected', icon: 'block' }
};

const DOC_CHIP = {
  PENDING: 'bg-[#fff1e0] text-[#8d4b00]',
  VERIFIED: 'bg-[#dcf3e3] text-[#1E8B3F]',
  REJECTED: 'bg-[#ffdad6] text-[#93000a]'
};

const state = {
  data: null,
  started: false,
  step: 1,
  // Vào lại trang: chọn bước theo dữ liệu đã lưu một lần (giữ tiến trình), sau đó theo thao tác của gia sư
  stepResumed: false,
  // Đã phê duyệt: đang sửa chuyên môn / đang soạn yêu cầu cập nhật giấy tờ
  editingExpertise: false,
  updating: false,
  // Giấy tờ đã xác minh gia sư chọn gỡ (gửi kèm yêu cầu cập nhật, chỉ bị xóa khi cán bộ chấp nhận)
  removedIds: new Set(),
  replaceTargetId: null,
  // Đích của tệp đang chọn: 'slot:<khóa mục>' | 'optional' | 'update:<lựa chọn>'
  uploadTarget: null,
  actionButton: null,
  optionalType: '',
  // Đang nhập dở ở bước 1 → không ghi đè khi tải lại dữ liệu
  profileDirty: false,
  previewUrl: null,
  // Ảnh thu nhỏ giấy tờ: mã giấy tờ → Promise<{url}|null>
  thumbs: new Map(),
  // FE-17: mã SHA-256 nội dung tệp theo id giấy tờ, để chặn tải trùng tệp (vd CCCD mặt trước = mặt sau)
  fileHashes: new Map()
};

const $ = (id) => document.getElementById(id);

// Trường Địa chỉ = một ô chọn tỉnh / thành phố rồi phường / xã (danh mục /js/vn-address-data.js)
const address = { provinces: [], loadFailed: false, picker: null, ready: Promise.resolve() };

// =========================================================================
// 1. TIỆN ÍCH
// =========================================================================
function formatDate(value) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '—';
  return `${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')}/${d.getFullYear()}`;
}

function todayIso() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function escapeHtml(text) {
  const div = document.createElement('div');
  div.textContent = text == null ? '' : String(text);
  return div.innerHTML;
}

function fileExtension(name) {
  const idx = (name || '').lastIndexOf('.');
  return idx < 0 ? '' : name.slice(idx + 1).toLowerCase();
}

function isAcceptableFile(file) {
  return file && file.size > 0 && file.size <= MAX_FILE_SIZE && ALLOWED_EXTENSIONS.includes(fileExtension(file.name));
}

function setVisible(el, visible) {
  if (el) el.classList.toggle('hidden', !visible);
}

function showFieldErrors(fields = {}) {
  document.querySelectorAll('[data-error-for]').forEach((el) => {
    el.textContent = fields[el.dataset.errorFor] || '';
  });
  PROFILE_FIELDS.forEach((key) => {
    const input = document.querySelector(`#profileForm [name="${key}"]`);
    if (input) input.classList.toggle('has-error', Boolean(fields[key]));
  });
}

function messageOf(err) {
  return err instanceof ApiError ? err.message : 'Hệ thống đang bận, bạn vui lòng thử lại sau.';
}

/** Khóa nút trong lúc chờ máy chủ và hiện vòng xoay (lớp is-busy trong tutor-theme.css). */
function setBusy(button, busy) {
  if (!button) return;
  button.disabled = busy;
  button.classList.toggle('is-busy', busy);
  button.setAttribute('aria-busy', busy ? 'true' : 'false');
}

/** Nút vừa mở hộp chọn tệp / bấm gỡ: hiện vòng xoay trên đúng nút đó trong lúc gửi. */
function takeActionButton() {
  const button = state.actionButton;
  state.actionButton = null;
  return button && button.isConnected ? button : null;
}

function icon(name, cls = 'text-base') {
  return `<span class="material-symbols-outlined ${cls}" aria-hidden="true">${name}</span>`;
}

// =========================================================================
// 2. TẢI DỮ LIỆU
// =========================================================================
async function loadVerification() {
  setVisible($('loadingState'), true);
  setVisible($('errorState'), false);
  setVisible($('contentState'), false);
  try {
    state.data = await API.tutorVerification.getMine();
    render();
    setVisible($('contentState'), true);
  } catch (err) {
    if (err instanceof ApiError && err.status === 401) return;
    $('errorMessage').textContent = err instanceof ApiError && err.status === 404
      ? 'Không tìm thấy hồ sơ gia sư của tài khoản này. Vui lòng liên hệ bộ phận hỗ trợ.'
      : messageOf(err);
    setVisible($('errorState'), true);
  } finally {
    setVisible($('loadingState'), false);
  }
}

async function refreshQuietly() {
  try {
    state.data = await API.tutorVerification.getMine();
    render();
  } catch (err) {
    showToast(messageOf(err), 'error');
  }
}

// =========================================================================
// 3. HIỂN THỊ CHUNG
// =========================================================================
function isUntouched(data) {
  const p = data.profile || {};
  return data.status === 'UNVERIFIED' && !data.submittedAt && (data.documents || []).length === 0
    && !p.phone && !p.dateOfBirth && !p.address && !p.highestJlptLevel;
}

function render() {
  const data = state.data;
  const profile = data.profile || {};
  setTutorIdentity({ fullName: profile.fullName, jlptLevel: profile.highestJlptLevel, statusLabel: data.statusLabel });
  if (!data.updatable) {
    state.updating = false;
    state.editingExpertise = false;
  }
  // Bỏ các mục đã chọn gỡ không còn hợp lệ (giấy tờ đã bị xóa hoặc đang có yêu cầu chờ)
  state.removedIds = new Set([...state.removedIds].filter((id) =>
    (data.documents || []).some((d) => d.id === id && canRequestRemoval(data, d))));

  renderHeader(data);
  renderBanner(data);
  renderFeedback(data);

  const editable = Boolean(data.editable);
  const showStart = editable && isUntouched(data) && !state.started;
  setVisible($('startBlock'), showStart);
  setVisible($('wizard'), editable && !showStart);
  setVisible($('viewArea'), !editable);
  if (editable && !showStart && !state.stepResumed) {
    // Mở bước đang đứng lúc rời trang; không vượt quá bước dữ liệu cho phép
    state.step = startStep(rememberedStep(), resumeStep(data, todayIso()));
    state.stepResumed = true;
  }
  if (editable) renderWizard(data);
  else renderView(data);
}

function renderHeader(data) {
  const style = STATUS_STYLES[data.status] || STATUS_STYLES.UNVERIFIED;
  const badge = $('statusBadge');
  badge.className = `tv-badge text-sm self-start md:self-center ${style.css}`;
  badge.innerHTML = `${icon(style.icon)}${escapeHtml(data.statusLabel)}`;
  const parts = [];
  if (data.submittedAt) parts.push(`Ngày nộp: ${formatDate(data.submittedAt)}`);
  if (data.verifiedAt) parts.push(`Ngày phê duyệt: ${formatDate(data.verifiedAt)}`);
  $('headerSub').textContent = parts.length ? parts.join(' · ') : 'Hoàn thiện thông tin và giấy tờ để cán bộ học vụ xác minh hồ sơ.';
}

/** Lời nhắc theo trạng thái: đang thẩm định, bị từ chối (FE-16: thời điểm được nộp lại). */
function renderBanner(data) {
  const banner = $('statusBanner');
  let cfg = null;
  if (data.status === 'PENDING') {
    cfg = { cls: 'bg-[#fff8ee] text-[#6b3a00]', icon: 'hourglass_top', title: 'Hồ sơ đang được cán bộ học vụ thẩm định',
      text: 'Bạn chỉ xem được hồ sơ trong lúc chờ. Kết quả sẽ được gửi qua email và thông báo.' };
  } else if (data.status === 'REJECTED') {
    cfg = { cls: 'bg-[#ffedea] text-[#93000a]', icon: 'block', title: 'Hồ sơ không được chấp nhận', text: rejectedProfileHint(data) };
  }
  setVisible(banner, Boolean(cfg));
  banner.classList.toggle('flex', Boolean(cfg));
  if (!cfg) return;
  banner.className = `rounded-2xl p-5 flex items-start gap-4 ${cfg.cls}`;
  $('statusBannerIcon').textContent = cfg.icon;
  $('statusBannerTitle').textContent = cfg.title;
  $('statusBannerText').textContent = cfg.text;
}

function renderFeedback(data) {
  const fb = data.latestFeedback;
  const show = Boolean(fb) && data.status !== 'APPROVED';
  setVisible($('feedbackBlock'), show);
  $('feedbackBlock').classList.toggle('flex', show);
  if (!show) return;
  $('feedbackKind').textContent = fb.kindLabel || 'Phản hồi từ cán bộ học vụ';
  $('feedbackDate').textContent = fb.createdAt ? ` · ${formatDate(fb.createdAt)}` : '';
  $('feedbackReason').textContent = fb.reasonLabel ? `Lý do: ${fb.reasonLabel}` : '';
  setVisible($('feedbackReason'), Boolean(fb.reasonLabel));
  $('feedbackText').textContent = fb.content || '';
}

// -------------------------------------------------------------------------
// Thẻ giấy tờ (ảnh thu nhỏ + trạng thái + thao tác)
// -------------------------------------------------------------------------
function docChip(doc) {
  return `<span class="tv-badge !text-[11px] shrink-0 ${DOC_CHIP[doc.status] || DOC_CHIP.PENDING}">${escapeHtml(doc.statusLabel)}</span>`;
}

function thumbBox(doc) {
  const fallback = doc.fileAvailable ? 'description' : 'broken_image';
  return `<div class="aspect-[1.6] rounded-xl bg-gradient-to-br from-[#dbeafe] to-[#eef2ff] border border-[#c7d2fe] grid place-items-center overflow-hidden"
    data-thumb="${doc.id}" data-available="${doc.fileAvailable ? '1' : '0'}">${icon(fallback, 'text-[40px] text-[#4059aa]')}</div>`;
}

/**
 * @param {object} doc giấy tờ từ API
 * @param {{change?: boolean, removal?: boolean, compact?: boolean}} opts change = được Thay / Gỡ;
 *   removal = được đề nghị gỡ (đã phê duyệt); compact = nằm trong mục đã có tên (không lặp tên giấy tờ)
 */
function docCard(doc, { change = false, removal = false, compact = false } = {}) {
  const marked = state.removedIds.has(doc.id);
  const badge = marked
    ? '<p class="tv-meta mt-1 text-[var(--tv-warn)]">Sẽ gỡ khi yêu cầu được chấp nhận</p>'
    : doc.removalRequested ? '<p class="tv-meta mt-1 text-[var(--tv-warn)]">Đã đề nghị gỡ · chờ thẩm định</p>' : '';
  const unavailable = doc.fileAvailable ? ''
    : '<p class="tv-meta mt-1 text-[var(--tv-warn)]">Không thể hiển thị tệp này. Tệp có thể bị lỗi hoặc không được hỗ trợ.</p>';
  const changeButtons = change ? `
      <button type="button" class="tv-btn tv-btn-small" data-action="replace" data-id="${doc.id}">${icon('swap_horiz')}Thay</button>
      <button type="button" class="tv-btn tv-btn-small tv-btn-danger" data-action="remove" data-id="${doc.id}">${icon('delete')}Gỡ</button>` : '';
  const removalButton = removal ? (marked
    ? `<button type="button" class="tv-btn tv-btn-small" data-action="unmark-remove" data-id="${doc.id}">${icon('undo')}Hoàn tác</button>`
    : `<button type="button" class="tv-btn tv-btn-small tv-btn-danger" data-action="mark-remove" data-id="${doc.id}">${icon('delete')}Đề nghị gỡ</button>`) : '';
  return `
    <div class="rounded-2xl border border-[#e5e7eb] p-3 bg-white ${marked ? 'opacity-70' : ''}">
      ${thumbBox(doc)}
      <div class="mt-3 flex items-start justify-between gap-2">
        <div class="min-w-0">
          ${compact ? '' : `<p class="font-semibold text-[14px] [overflow-wrap:anywhere] ${marked ? 'line-through' : ''}">${escapeHtml(doc.title)}</p>`}
          <p class="tv-meta text-[var(--tv-muted)]">Tải lên ${formatDate(doc.uploadedAt)}</p>
        </div>
        ${docChip(doc)}
      </div>
      ${badge}${unavailable}
      <div class="mt-2 flex flex-wrap gap-2">
        <button type="button" class="tv-btn tv-btn-small" data-action="view" data-id="${doc.id}" ${doc.fileAvailable ? '' : 'disabled'}>${icon('visibility')}Xem</button>
        ${changeButtons}${removalButton}
      </div>
    </div>`;
}

/** Nạp ảnh thu nhỏ cho các thẻ vừa vẽ (ảnh thật; PDF hiện biểu tượng). */
function loadThumbs(root) {
  root.querySelectorAll('[data-thumb]').forEach((box) => {
    if (box.dataset.available !== '1') return;
    const id = box.dataset.thumb;
    if (!state.thumbs.has(id)) {
      state.thumbs.set(id, API.tutorVerification.getDocumentFile(id)
        .then((blob) => ((blob.type || '').startsWith('image/') ? { url: URL.createObjectURL(blob) } : { pdf: true }))
        .catch(() => null));
    }
    state.thumbs.get(id).then((t) => {
      if (!t || !box.isConnected) return;
      box.innerHTML = t.url
        ? `<img src="${t.url}" alt="" class="w-full h-full object-cover">`
        : icon('picture_as_pdf', 'text-[40px] text-[#ba1a1a]');
    });
  });
}

// =========================================================================
// 4. CHẾ ĐỘ CÁC BƯỚC (hồ sơ chưa nộp / cần bổ sung / được nộp lại)
// =========================================================================
function renderWizard(data) {
  renderStepper();
  [1, 2, 3].forEach((n) => setVisible($(`step${n}`), state.step === n));
  renderProfile(data);
  renderDocumentSlots(data);
  if (state.step === 3) renderSummary(data);
  const resubmit = data.status === 'ADDITIONAL_INFO_REQUIRED' || data.status === 'REJECTED';
  $('submitButtonText').textContent = resubmit ? 'Nộp lại hồ sơ' : 'Nộp hồ sơ';
  $('confirmSubmitButton').textContent = resubmit ? 'Nộp lại hồ sơ' : 'Nộp hồ sơ';
}

function renderStepper() {
  $('stepper').innerHTML = STEPS.map((label, i) => {
    const n = i + 1;
    const st = n < state.step ? 'done' : n === state.step ? 'now' : 'todo';
    const circle = st === 'done' ? 'bg-[#1E8B3F] text-white' : st === 'now' ? 'bg-[var(--tv-tutor)] text-white ring-4 ring-[#cfe5ff]' : 'bg-[#eef0f6] text-[#64748b]';
    const line = n < STEPS.length ? `<span class="flex-1 h-[3px] mx-4 rounded ${n < state.step ? 'bg-[#1E8B3F]' : 'bg-[#e5e7eb]'}" aria-hidden="true"></span>` : '';
    return `<li class="flex items-center gap-3 ${n < STEPS.length ? 'flex-1' : ''}" ${st === 'now' ? 'aria-current="step"' : ''}>
      <span class="w-10 h-10 rounded-full grid place-items-center font-bold shrink-0 ${circle}">${st === 'done' ? icon('check', 'text-[20px]') : n}</span>
      <span class="hidden sm:block"><span class="tv-meta text-[var(--tv-muted)] block">Bước ${n}</span>
        <span class="font-semibold ${st === 'todo' ? 'text-[#94a3b8]' : ''}">${label}</span></span>${line}</li>`;
  }).join('');
}

// Nhớ bước gia sư đang đứng (chỉ trên trình duyệt này) để vào lại trang mở đúng bước
function stepStorageKey() {
  try {
    const user = JSON.parse(localStorage.getItem('kizuna_user') || '{}');
    return `kizuna_verification_step_${user.userId || user.email || 'me'}`;
  } catch (e) {
    return 'kizuna_verification_step_me';
  }
}

function rememberStep(n) {
  try {
    if (n) localStorage.setItem(stepStorageKey(), String(n));
    else localStorage.removeItem(stepStorageKey());
  } catch (e) { /* trình duyệt chặn lưu trữ: bỏ qua */ }
}

function rememberedStep() {
  try {
    return localStorage.getItem(stepStorageKey());
  } catch (e) {
    return null;
  }
}

function goStep(n) {
  state.step = n;
  rememberStep(n);
  render();
  $('wizard').scrollIntoView({ behavior: 'smooth', block: 'start' });
}

// ---- Bước 1 -------------------------------------------------------------
function renderProfile(data) {
  // Đang nhập dở thì giữ nguyên, không ghi đè bằng dữ liệu tải lại
  if (state.profileDirty) return;
  const p = data.profile || {};
  $('fullNameInput').value = p.fullName || '';
  $('phoneInput').value = p.phone || '';
  $('dateOfBirthInput').value = p.dateOfBirth || '';
  fillAddress(p.address);
  $('experienceYearsInput').value = p.experienceYears ?? 0;
  $('highestJlptLevelInput').value = p.highestJlptLevel || '';
  $('bioInput').value = p.bio || '';
  $('bioCounter').textContent = String(($('bioInput').value || '').length);
}

function readProfileForm() {
  const value = (id) => $(id).value.trim();
  const years = $('experienceYearsInput').value;
  return {
    fullName: value('fullNameInput'),
    phone: value('phoneInput'),
    dateOfBirth: $('dateOfBirthInput').value || null,
    address: readAddress().value,
    experienceYears: years === '' ? null : Number(years),
    highestJlptLevel: $('highestJlptLevelInput').value,
    bio: value('bioInput')
  };
}

/** Lưu thông tin bước 1 (PUT). Thông tin chỉ được lưu khi bấm "Tiếp tục" hoặc khi nộp, không có nút lưu riêng. */
async function saveProfile() {
  showFieldErrors({});
  const addressError = readAddress().error;
  if (addressError) {
    showFieldErrors({ address: addressError });
    return false;
  }
  try {
    state.data = await API.tutorVerification.saveProfile(readProfileForm());
    state.profileDirty = false;
    return true;
  } catch (err) {
    showFieldErrors(err.fields || {});
    showToast(messageOf(err), 'error');
    if (err.code === 'VERIFICATION_LOCKED' || err.code === 'VERIFICATION_REJECTED') await loadVerification();
    return false;
  }
}

async function nextFromStep1() {
  const form = readProfileForm();
  const addr = readAddress();
  const errors = profileStepErrors({ ...form, address: addr.error ? '' : form.address }, todayIso());
  if (addr.error) errors.address = addr.error;
  showFieldErrors(errors);
  if (Object.keys(errors).length) {
    showToast('Vui lòng hoàn thiện các trường bắt buộc.', 'error');
    $('step1').scrollIntoView({ behavior: 'smooth', block: 'start' });
    return;
  }
  const button = $('step1Next');
  setBusy(button, true);
  const saved = await saveProfile();
  setBusy(button, false);
  if (saved) goStep(2);
}

// Trường Địa chỉ
function mountAddressPicker() {
  address.picker = mountAddressCascade($('addressField'), { id: 'addressPicker', placeholder: 'Chọn tỉnh / thành phố, phường / xã' });
  address.picker.setDisabled(true);
  address.picker.onChange(() => {
    state.profileDirty = true;
    const el = document.querySelector('#step1 [data-error-for="address"]');
    if (el && el.textContent !== MSG_ADDRESS_LOAD_FAILED) el.textContent = '';
  });
  address.ready = import('/js/vn-address-data.js')
    .then((m) => {
      address.provinces = m.VN_PROVINCES;
      address.picker.setData(provinceOptions(address.provinces), (province) => wardOptions(address.provinces, province));
      address.picker.setDisabled(false);
      // Danh mục tải xong sau lần hiển thị đầu → vẽ lại để địa chỉ hiện dạng gọn ("Phường …, Hà Nội")
      if (state.data) render();
    })
    .catch(() => {
      address.loadFailed = true;
      document.querySelector('#step1 [data-error-for="address"]').textContent = MSG_ADDRESS_LOAD_FAILED;
    });
}

/** Chọn sẵn theo địa chỉ đã lưu; địa chỉ cũ gõ tự do thì nhắc chọn lại. */
function fillAddress(saved) {
  address.ready.then(() => {
    const note = $('addressOldNote');
    if (address.loadFailed) {
      note.textContent = saved ? `Địa chỉ đã lưu: ${saved}` : '';
      setVisible(note, Boolean(saved));
      return;
    }
    const choice = choiceFromAddress(address.provinces, saved);
    address.picker.setValue(choice);
    note.textContent = choice.needsReview ? `Địa chỉ đã lưu: “${saved}”. Vui lòng chọn lại tỉnh / thành phố và phường / xã.` : '';
    setVisible(note, choice.needsReview);
  });
}

/** Không tải được danh mục → giữ nguyên địa chỉ đã lưu (không ghi đè rỗng). */
function readAddress() {
  if (address.loadFailed || !address.provinces.length) {
    return { value: (state.data && state.data.profile && state.data.profile.address) || '', error: null };
  }
  const { province, ward } = address.picker.getValue();
  return addressFromChoice(address.provinces, province, ward);
}

/** Địa chỉ hiển thị gọn: "Phường Hai Bà Trưng, Hà Nội". */
function displayAddress(saved) {
  if (!saved) return '—';
  if (!address.provinces.length) return saved;
  const c = choiceFromAddress(address.provinces, saved);
  return c.needsReview ? saved : addressLabel(c.province, c.ward);
}

// ---- Bước 2 -------------------------------------------------------------
function renderDocumentSlots(data) {
  const docs = data.documents || [];
  const uploadAllowed = canUploadDocuments(data);
  const required = REQUIRED_SLOTS.map((slot) => renderSlot(data, slot, docs, uploadAllowed)).join('');
  const others = otherIdentityDocuments(docs);
  const otherBlock = others.length ? `
    <div class="rounded-2xl border border-[#eef0f6] p-4">
      <p class="font-semibold">Giấy tờ tùy thân đã tải trước đây</p>
      <p class="tv-meta text-[var(--tv-muted)]">Không thay cho ảnh mặt trước, mặt sau ở trên.</p>
      <div class="mt-3 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">${others.map((d) => docCard(d, { change: documentChangeable(data, d) })).join('')}</div>
    </div>` : '';
  $('documentSlots').innerHTML = `<div class="grid grid-cols-1 md:grid-cols-3 gap-4">${required}</div>${otherBlock}${renderOptional(data, docs, uploadAllowed)}`;
  loadThumbs($('documentSlots'));
}

function renderSlot(data, slot, docs, uploadAllowed) {
  const items = documentsForSlot(slot, docs);
  const done = slotSatisfied(slot, docs);
  const chip = done
    ? `<span class="tv-badge !text-[11px] shrink-0 bg-[#dcf3e3] text-[#1E8B3F]">${icon('check_circle', 'text-[14px]')}Đã tải lên</span>`
    : '<span class="tv-badge !text-[11px] shrink-0 bg-[#fff1e0] text-[#8d4b00]">Chưa có</span>';
  const canAdd = uploadAllowed && slotAcceptsUpload(slot, docs);
  const placeholder = canAdd && !items.length ? `
      <button type="button" class="mt-3 w-full aspect-[1.6] rounded-xl border-2 border-dashed border-[#c5d0dc] grid place-items-center text-[#64748b] hover:bg-[#f4f7ff]"
        data-action="upload-slot" data-slot="${slot.key}">
        <span class="text-center">${icon('add_a_photo', 'text-[32px]')}<span class="block text-[13px] mt-1">Bấm để chọn ảnh</span></span>
      </button>` : '';
  const list = items.map((d) => `<div class="mt-3">${docCard(d, { change: documentChangeable(data, d), compact: slot.single })}</div>`).join('');
  const addMore = canAdd && items.length ? `
      <button type="button" class="tv-btn tv-btn-small mt-3" data-action="upload-slot" data-slot="${slot.key}">${icon('upload')}${slot.single ? 'Tải lại' : 'Tải thêm'}</button>` : '';
  return `
    <div class="rounded-2xl border ${done ? 'border-[#bfe3c9] bg-[#f4fbf6]' : 'border-dashed border-[#9fb4c8] bg-[#fafbff]'} p-4" data-slot-box="${slot.key}">
      <div class="flex items-start justify-between gap-2">
        <p class="font-semibold text-[14px]">${escapeHtml(slot.label)}${STAR}</p>${chip}
      </div>
      <p class="tv-meta text-[var(--tv-muted)] mt-1">${escapeHtml(slot.hint)}</p>
      ${placeholder}${list}${addMore}
    </div>`;
}

/** Giấy tờ không bắt buộc: chọn loại trong ô rồi tải lên. */
function renderOptional(data, docs, uploadAllowed) {
  const items = optionalDocuments(docs);
  const picker = uploadAllowed ? `
      <div class="mt-3 flex flex-col sm:flex-row sm:items-end gap-3">
        <div class="sm:w-72">
          <label class="tv-label" for="optionalTypeInput">Loại giấy tờ</label>
          <select id="optionalTypeInput" class="tv-input">
            <option value="">Chọn loại giấy tờ</option>
            ${OPTIONAL_TYPES.map(([value, label]) => `<option value="${value}" ${value === state.optionalType ? 'selected' : ''}>${label}</option>`).join('')}
          </select>
        </div>
        <button type="button" class="tv-btn" data-action="upload-optional">${icon('upload')}Tải lên</button>
      </div>` : '';
  const list = items.length
    ? `<div class="mt-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">${items.map((d) => docCard(d, { change: documentChangeable(data, d) })).join('')}</div>` : '';
  return `
    <details class="rounded-2xl border border-[#eef0f6] p-4" ${items.length ? 'open' : ''}>
      <summary class="font-semibold cursor-pointer">Giấy tờ không bắt buộc <span class="tv-meta text-[var(--tv-muted)]">(bằng cấp, chứng chỉ sư phạm…)</span></summary>
      ${picker}${list}
    </details>`;
}

function nextFromStep2() {
  const missing = missingRequiredSlots(state.data.documents || []);
  if (missing.length) {
    showToast(`Còn thiếu: ${missing.join(', ')}.`, 'error');
    return;
  }
  goStep(3);
}

// ---- Bước 3 -------------------------------------------------------------
function renderSummary(data) {
  const p = data.profile || {};
  const rows = [
    ['Họ và tên', p.fullName], ['Ngày sinh', p.dateOfBirth ? formatDate(p.dateOfBirth) : ''], ['Số điện thoại', p.phone],
    ['Địa chỉ', displayAddress(p.address)], ['Trình độ', p.highestJlptLevel ? `JLPT ${p.highestJlptLevel} · ${p.experienceYears ?? 0} năm kinh nghiệm` : ''],
    ['Giới thiệu', p.bio]
  ];
  $('summaryInfo').innerHTML = rows.map(([k, v]) =>
    `<dt class="text-[var(--tv-muted)]">${k}</dt><dd class="[overflow-wrap:anywhere]">${escapeHtml(v || '—')}</dd>`).join('');
  const docs = data.documents || [];
  const lines = REQUIRED_SLOTS.map((slot) => {
    const ok = slotSatisfied(slot, docs);
    return `<li class="flex items-center gap-2">${icon(ok ? 'check_circle' : 'cancel', `text-[18px] ${ok ? 'text-[#1E8B3F]' : 'text-[#ba1a1a]'}`)}${escapeHtml(slot.label)}</li>`;
  });
  const optional = optionalDocuments(docs);
  lines.push(optional.length
    ? `<li class="flex items-center gap-2">${icon('add_circle', 'text-[18px] text-[var(--tv-tutor)]')}${optional.length} giấy tờ không bắt buộc</li>`
    : `<li class="flex items-center gap-2 text-[var(--tv-muted)]">${icon('remove', 'text-[18px]')}Không có giấy tờ không bắt buộc</li>`);
  $('summaryDocs').innerHTML = lines.join('');
}

function requestSubmit() {
  showFieldErrors({});
  if (!$('commitmentInput').checked) {
    showFieldErrors({ commitment: 'Vui lòng xác nhận cam kết trước khi nộp hồ sơ.' });
    return;
  }
  openModal('confirmModal');
}

async function confirmSubmit() {
  const confirmButton = $('confirmSubmitButton');
  const submitButton = $('submitButton');
  setBusy(confirmButton, true);
  setBusy(submitButton, true);
  try {
    if (state.profileDirty) {
      const saved = await saveProfile();
      if (!saved) {
        closeModal('confirmModal');
        goStep(1);
        return;
      }
    }
    state.data = await API.tutorVerification.submit(true);
    closeModal('confirmModal');
    $('commitmentInput').checked = false;
    // Đã nộp: bỏ bước đã nhớ; lần sau được sửa lại (cần bổ sung / nộp lại) sẽ chọn bước theo dữ liệu
    rememberStep(null);
    state.step = 1;
    state.stepResumed = false;
    render();
    showToast(state.data.message, 'success');
    window.scrollTo({ top: 0, behavior: 'smooth' });
  } catch (err) {
    closeModal('confirmModal');
    if (err.code === 'SUBMISSION_INCOMPLETE') {
      // Thiếu thông tin → về bước 1 (lỗi dưới từng trường); thiếu giấy tờ → về bước 2
      const fields = err.fields || {};
      const missingDocs = err.missingDocuments || [];
      goStep(Object.keys(fields).length ? 1 : 2);
      showFieldErrors(fields);
      showToast(missingDocs.length ? `Không thể nộp hồ sơ. Còn thiếu: ${missingDocs.join(', ')}.` : messageOf(err), 'error');
    } else {
      // FE-17: số điện thoại bị trùng / sai định dạng → về bước 1 để thấy lỗi dưới ô
      if (err.fields && err.fields.phone) goStep(1);
      showFieldErrors(err.fields || {});
      showToast(messageOf(err), 'error');
    }
    if (err.code === 'VERIFICATION_LOCKED' || err.code === 'VERIFICATION_REJECTED') await loadVerification();
  } finally {
    setBusy(confirmButton, false);
    setBusy(submitButton, false);
  }
}

// =========================================================================
// 5. CHẾ ĐỘ XEM (đã nộp / đã phê duyệt / bị từ chối còn thời gian chờ)
// =========================================================================
function renderView(data) {
  const p = data.profile || {};
  const approved = data.status === 'APPROVED';
  const dl = (rows) => rows.map(([k, v]) =>
    `<dt class="text-[var(--tv-muted)]">${k}</dt><dd class="font-medium [overflow-wrap:anywhere]">${escapeHtml(v || '—')}</dd>`).join('');
  $('personalView').innerHTML = dl([['Họ và tên', p.fullName], ['Ngày sinh', p.dateOfBirth ? formatDate(p.dateOfBirth) : ''],
    ['Số điện thoại', p.phone], ['Địa chỉ', displayAddress(p.address)]]);
  setVisible($('personalLockNote'), approved);

  // Chuyên môn: đã phê duyệt thì sửa được kinh nghiệm, giới thiệu (lưu ngay) và JLPT (gửi cán bộ học vụ thẩm định)
  const update = data.profileUpdate;
  const pendingJlpt = update && update.status === 'PENDING' && update.requestedJlptLevel;
  const jlptText = p.highestJlptLevel
    ? `JLPT ${p.highestJlptLevel}${pendingJlpt ? ` · đang chờ duyệt lên ${update.requestedJlptLevel}` : ''}` : '';
  $('expertiseView').innerHTML = dl([['Trình độ JLPT', jlptText],
    ['Kinh nghiệm', `${p.experienceYears ?? 0} năm`], ['Giới thiệu', p.bio]]);
  setVisible($('editExpertiseButton'), Boolean(data.updatable) && !state.editingExpertise);
  setVisible($('expertiseView'), !state.editingExpertise);
  setVisible($('expertiseForm'), state.editingExpertise);

  const docs = data.documents || [];
  setVisible($('docsEmpty'), docs.length === 0);
  $('docsView').innerHTML = docs.map((d) => docCard(d)).join('');
  loadThumbs($('docsView'));
  setVisible($('startUpdateButton'), Boolean(data.updatable) && canUploadDocuments(data) && !state.updating);
  setVisible($('docsViewSection'), !state.updating);
  renderUpdate(data);
}

function startExpertiseEdit() {
  const p = state.data.profile || {};
  const pending = hasPendingUpdate(state.data);
  $('expertiseJlpt').value = p.highestJlptLevel || 'N5';
  $('expertiseJlpt').disabled = pending;
  $('expertiseJlptHint').textContent = pending
    ? 'Đang có yêu cầu cập nhật chờ thẩm định nên chưa đổi được trình độ JLPT.'
    : 'Đổi trình độ JLPT cần cán bộ học vụ thẩm định; trong lúc chờ, hồ sơ vẫn hiện trình độ hiện tại.';
  $('expertiseYears').value = p.experienceYears ?? 0;
  $('expertiseBio').value = p.bio || '';
  showFieldErrors({});
  state.editingExpertise = true;
  render();
}

/**
 * Đã phê duyệt — lưu Chuyên môn:
 * - kinh nghiệm, giới thiệu: lưu ngay (PUT; máy chủ giữ nguyên thông tin cá nhân);
 * - trình độ JLPT đổi: gửi yêu cầu cập nhật để cán bộ học vụ thẩm định (hồ sơ vẫn hiện trình độ cũ trong lúc chờ).
 */
async function saveExpertise(event) {
  event.preventDefault();
  showFieldErrors({});
  const p = state.data.profile || {};
  const years = $('expertiseYears').value;
  const experienceYears = years === '' ? null : Number(years);
  const bio = $('expertiseBio').value.trim();
  const jlpt = $('expertiseJlpt').disabled ? (p.highestJlptLevel || '') : $('expertiseJlpt').value;
  if (bio.length < 20) {
    showFieldErrors({ bio: 'Vui lòng viết phần giới thiệu tối thiểu 20 ký tự.' });
    return;
  }
  const experience = experienceError(p.dateOfBirth, experienceYears, todayIso());
  if (experience) {
    showFieldErrors({ experienceYears: experience });
    return;
  }
  const textChanged = bio !== (p.bio || '') || (experienceYears ?? 0) !== (p.experienceYears ?? 0);
  const jlptChanged = Boolean(jlpt) && jlpt !== (p.highestJlptLevel || '');
  if (!textChanged && !jlptChanged) {
    state.editingExpertise = false;
    render();
    return;
  }
  const button = $('expertiseSave');
  setBusy(button, true);
  try {
    const messages = [];
    if (textChanged) {
      state.data = await API.tutorVerification.saveProfile({
        fullName: p.fullName || '', phone: p.phone || '', dateOfBirth: p.dateOfBirth || null, address: p.address || '',
        highestJlptLevel: p.highestJlptLevel || '', experienceYears, bio
      });
      messages.push(state.data.message || 'Đã lưu thông tin hồ sơ.');
    }
    if (jlptChanged) {
      state.data = await API.tutorVerification.submitProfileUpdate({ highestJlptLevel: jlpt, note: '', removedDocumentIds: [] });
      messages.push(`Đã gửi yêu cầu đổi trình độ lên JLPT ${jlpt} để cán bộ học vụ thẩm định.`);
    }
    state.editingExpertise = false;
    render();
    showToast(messages.join(' '), 'success');
  } catch (err) {
    showFieldErrors(err.fields || {});
    showToast(messageOf(err), 'error');
  } finally {
    setBusy(button, false);
  }
}

// ---- Yêu cầu cập nhật giấy tờ / trình độ (đã phê duyệt) ----------------
function renderUpdate(data) {
  const update = data.profileUpdate;
  const pending = hasPendingUpdate(data);
  const show = Boolean(data.updatable) && (state.updating || Boolean(update));
  setVisible($('updateSection'), show);
  if (!show) return;

  setVisible($('updateStatusBox'), Boolean(update));
  if (update) {
    $('updateStatusLabel').textContent = update.status === 'PENDING'
      ? 'Yêu cầu cập nhật đang chờ thẩm định'
      : `Yêu cầu cập nhật gần nhất: ${update.statusLabel}`;
    const when = update.status === 'PENDING' ? update.submittedAt : update.reviewedAt;
    $('updateStatusDate').textContent = when ? ` · ${formatDate(when)}` : '';
    const lines = [];
    if (update.requestedJlptLevel) lines.push(`Trình độ JLPT: ${update.currentJlptLevel || '—'} → ${update.requestedJlptLevel}`);
    if (update.removedDocuments && update.removedDocuments.length) {
      lines.push(`Đề nghị gỡ giấy tờ: ${update.removedDocuments.map((d) => d.title || 'Giấy tờ').join(', ')}`);
    }
    if (update.note) lines.push(`Ghi chú: ${update.note}`);
    if (update.status === 'REJECTED' && update.feedback) lines.push(`Lý do không chấp nhận: ${update.feedback}`);
    if (pending) lines.push('Bạn chưa thể thay đổi giấy tờ hoặc trình độ JLPT cho tới khi có kết quả.');
    $('updateStatusDetail').textContent = lines.join('\n');
  }

  const composing = state.updating && !pending;
  setVisible($('updateForm'), composing);
  setVisible($('updateBadge'), composing);
  if (!composing) return;

  const docs = data.documents || [];
  $('updateDocs').innerHTML = docs.map((d) => docCard(d, {
    change: documentChangeable(data, d), removal: canRequestRemoval(data, d)
  })).join('');
  loadThumbs($('updateDocs'));
  const select = $('updateUploadType');
  if (select.options.length <= 1) {
    select.insertAdjacentHTML('beforeend', UPDATE_UPLOAD_CHOICES.map(([v, l]) => `<option value="${v}">${l}</option>`).join(''));
  }
  renderUpdateSummary(data);
}

/** Tóm tắt yêu cầu cập nhật giấy tờ (đổi JLPT nằm ở khối Chuyên môn). */
function renderUpdateSummary(data) {
  const lines = [];
  const fresh = (data.documents || []).filter((d) => d.status === 'PENDING' && d.fileAvailable);
  if (fresh.length) lines.push(`Thêm: ${fresh.map((d) => d.title).join(', ')}`);
  const removed = (data.documents || []).filter((d) => state.removedIds.has(d.id));
  if (removed.length) lines.push(`Gỡ khi được chấp nhận: ${removed.map((d) => d.title).join(', ')}`);
  $('updateSummary').innerHTML = lines.length
    ? lines.map((l) => `<li>${escapeHtml(l)}</li>`).join('')
    : '<li>Chưa có thay đổi. Hãy tải giấy tờ mới hoặc chọn giấy tờ cần gỡ.</li>';
  document.querySelector('[data-error-for="removedDocumentIds"]').textContent = removalError(data, [...state.removedIds]) || '';
}

function startUpdate() {
  state.updating = true;
  render();
  $('updateSection').scrollIntoView({ behavior: 'smooth', block: 'start' });
}

function cancelUpdate() {
  if (state.removedIds.size > 0
    && !window.confirm('Bạn đã chọn giấy tờ cần gỡ nhưng chưa gửi yêu cầu cập nhật. Bỏ các lựa chọn này?')) return;
  if (newDocumentCount(state.data) > 0) {
    showToast('Giấy tờ mới đã tải vẫn được giữ, bạn có thể gửi yêu cầu sau.', 'info');
  }
  state.updating = false;
  state.removedIds = new Set();
  showFieldErrors({});
  render();
}

/** Gửi yêu cầu cập nhật giấy tờ: giấy tờ mới + giấy tờ đề nghị gỡ; giữ nguyên JLPT, không ghi chú. */
async function submitProfileUpdate(event) {
  event.preventDefault();
  showFieldErrors({});
  const highestJlptLevel = (state.data.profile && state.data.profile.highestJlptLevel) || '';
  const removedDocumentIds = [...state.removedIds];
  if (newDocumentCount(state.data) === 0 && removedDocumentIds.length === 0) {
    showToast('Chưa có thay đổi. Hãy tải giấy tờ mới hoặc chọn giấy tờ cần gỡ.', 'error');
    return;
  }
  const error = profileUpdateError(state.data, highestJlptLevel, '', removedDocumentIds);
  if (error) {
    showToast(error, 'error');
    return;
  }
  const button = $('updateSubmitButton');
  setBusy(button, true);
  try {
    state.data = await API.tutorVerification.submitProfileUpdate({ highestJlptLevel, note: '', removedDocumentIds });
    state.removedIds = new Set();
    state.updating = false;
    render();
    showToast(state.data.message, 'success');
  } catch (err) {
    showFieldErrors(err.fields || {});
    showToast(messageOf(err), 'error');
    if (['PROFILE_UPDATE_PENDING', 'VERIFICATION_LOCKED'].includes(err.code)) await refreshQuietly();
  } finally {
    setBusy(button, false);
  }
}

// =========================================================================
// 6. THAO TÁC GIẤY TỜ
// =========================================================================
/** Mở hộp chọn tệp (gọi trong sự kiện bấm để trình duyệt cho mở). */
function chooseFile(target) {
  state.uploadTarget = target;
  $('slotFileInput').value = '';
  $('slotFileInput').click();
}

function chooseOptionalFile() {
  state.optionalType = $('optionalTypeInput') ? $('optionalTypeInput').value : '';
  if (!state.optionalType) {
    showToast('Vui lòng chọn loại giấy tờ trước khi tải lên.', 'error');
    $('optionalTypeInput')?.focus();
    return;
  }
  chooseFile('optional');
}

function chooseUpdateFile() {
  const choice = $('updateUploadType').value;
  if (!choice) {
    showToast('Vui lòng chọn loại giấy tờ trước khi tải lên.', 'error');
    $('updateUploadType').focus();
    return;
  }
  state.actionButton = $('updateUploadButton');
  chooseFile(`update:${choice}`);
}

/** Loại và tên gửi lên theo đích đang chọn; không hợp lệ → null. */
function resolveTarget(target, docs) {
  if (!target) return null;
  if (target === 'optional') {
    const title = optionalDocumentTitle(state.optionalType, docs);
    return title ? { type: state.optionalType, title } : null;
  }
  if (target.startsWith('slot:')) {
    const slot = REQUIRED_SLOTS.find((s) => s.key === target.slice(5));
    return slot ? { type: slot.type, title: slotDocumentTitle(slot, docs) } : null;
  }
  if (target.startsWith('update:')) return uploadTarget(target.slice(7), docs);
  return null;
}

/** SHA-256 (hex) nội dung tệp; trình duyệt không hỗ trợ → null (bỏ qua kiểm tra trùng). */
async function hashOf(blob) {
  if (!blob || !(window.crypto && window.crypto.subtle)) return null;
  const digest = await window.crypto.subtle.digest('SHA-256', await blob.arrayBuffer());
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** Mã nội dung các giấy tờ đang có (tải tệp một lần rồi nhớ). Giấy tờ không đọc được tệp thì bỏ qua. */
async function documentHashes(documents) {
  await Promise.all((documents || []).filter((d) => d.fileAvailable !== false && !state.fileHashes.has(d.id))
    .map(async (d) => {
      try {
        const hash = await hashOf(await API.tutorVerification.getDocumentFile(d.id));
        if (hash) state.fileHashes.set(d.id, hash);
      } catch (e) { /* không đọc được tệp: không so trùng với giấy tờ này */ }
    }));
  return state.fileHashes;
}

/** FE-17: câu báo lỗi nếu tệp vừa chọn trùng nội dung với giấy tờ khác trong hồ sơ, '' nếu không trùng. */
async function duplicateError(file, title, excludeId = null) {
  try {
    const documents = state.data.documents || [];
    const [hash, hashes] = await Promise.all([hashOf(file), documentHashes(documents)]);
    return duplicateDocumentMessage(hash, title, documents, hashes, excludeId);
  } catch (e) {
    return '';
  }
}

async function uploadChosenFile(file) {
  const target = state.uploadTarget;
  state.uploadTarget = null;
  if (!target || !file) return;
  const dest = resolveTarget(target, state.data.documents || []);
  if (!dest) return;
  showFieldErrors({});
  if (!isAcceptableFile(file)) {
    showFieldErrors({ file: MSG_INVALID_FILE });
    showToast(MSG_INVALID_FILE, 'error');
    return;
  }
  const duplicate = await duplicateError(file, dest.title);
  if (duplicate) {
    showFieldErrors({ file: duplicate });
    showToast(duplicate, 'error');
    return;
  }
  const button = takeActionButton();
  setBusy(button, true);
  try {
    await API.tutorVerification.addDocument({ type: dest.type, title: dest.title, file });
    showToast(`Đã tải lên ${dest.title.toLowerCase()}.`, 'success');
    if (target === 'optional') state.optionalType = '';
    if (target.startsWith('update:')) $('updateUploadType').value = '';
    await refreshQuietly();
  } catch (err) {
    showFieldErrors(err.code === 'INVALID_FILE' ? { file: err.message } : (err.fields || {}));
    showToast(messageOf(err), 'error');
  } finally {
    setBusy(button, false);
  }
}

async function replaceDocument(file) {
  const id = state.replaceTargetId;
  state.replaceTargetId = null;
  if (!id || !file) return;
  if (!isAcceptableFile(file)) {
    showToast(MSG_INVALID_FILE, 'error');
    return;
  }
  const doc = (state.data.documents || []).find((d) => d.id === id);
  const duplicate = await duplicateError(file, doc ? doc.title : '', id);
  if (duplicate) {
    showToast(duplicate, 'error');
    return;
  }
  const button = takeActionButton();
  setBusy(button, true);
  try {
    await API.tutorVerification.updateDocument(id, { file });
    state.thumbs.delete(id);
    state.fileHashes.delete(id);
    showToast('Đã thay tệp giấy tờ.', 'success');
    await refreshQuietly();
  } catch (err) {
    showToast(messageOf(err), 'error');
  } finally {
    setBusy(button, false);
  }
}

async function removeDocument(id) {
  const doc = (state.data.documents || []).find((d) => d.id === id);
  if (!window.confirm(`Gỡ giấy tờ "${doc ? doc.title : ''}" khỏi hồ sơ?`)) return;
  const button = takeActionButton();
  setBusy(button, true);
  try {
    await API.tutorVerification.removeDocument(id);
    showToast('Đã gỡ giấy tờ.', 'success');
    await refreshQuietly();
  } catch (err) {
    showToast(messageOf(err), 'error');
  } finally {
    setBusy(button, false);
  }
}

async function viewDocument(id) {
  const doc = (state.data.documents || []).find((d) => d.id === id);
  const body = $('previewBody');
  $('previewTitle').textContent = doc ? doc.title : 'Xem giấy tờ';
  body.innerHTML = '<div class="tv-skeleton w-full h-[300px]"></div>';
  openModal('previewModal');
  try {
    const blob = await API.tutorVerification.getDocumentFile(id);
    releasePreview();
    state.previewUrl = URL.createObjectURL(blob);
    body.innerHTML = (blob.type || '').startsWith('image/')
      ? `<img src="${state.previewUrl}" alt="${escapeHtml(doc ? doc.title : 'Giấy tờ')}" class="max-w-full max-h-[70vh] object-contain">`
      : `<iframe src="${state.previewUrl}" title="${escapeHtml(doc ? doc.title : 'Giấy tờ')}" class="w-full h-[70vh]"></iframe>`;
  } catch (err) {
    body.innerHTML = '<p class="p-6 text-center text-[var(--tv-warn)]">Không thể hiển thị tệp này. Tệp có thể bị lỗi hoặc không được hỗ trợ.</p>';
  }
}

// =========================================================================
// 7. HỘP THOẠI
// =========================================================================
function openModal(id) {
  const modal = $(id);
  modal.classList.remove('hidden');
  modal.classList.add('flex');
}

function closeModal(id) {
  const modal = $(id);
  modal.classList.add('hidden');
  modal.classList.remove('flex');
  if (id === 'previewModal') releasePreview();
}

function releasePreview() {
  if (state.previewUrl) {
    URL.revokeObjectURL(state.previewUrl);
    state.previewUrl = null;
  }
}

// =========================================================================
// 8. KHỞI TẠO
// =========================================================================
function bindEvents() {
  $('retryButton').addEventListener('click', loadVerification);
  $('startButton').addEventListener('click', () => {
    state.started = true;
    render();
    $('fullNameInput').focus();
  });

  // Các bước
  $('step1Next').addEventListener('click', nextFromStep1);
  $('step2Next').addEventListener('click', nextFromStep2);
  $('wizard').addEventListener('click', (event) => {
    const back = event.target.closest('[data-go-step]');
    if (back) goStep(Number(back.dataset.goStep));
  });
  $('profileForm').addEventListener('submit', (event) => event.preventDefault());
  $('profileForm').addEventListener('input', () => { state.profileDirty = true; });
  $('profileForm').addEventListener('change', () => { state.profileDirty = true; });
  $('bioInput').addEventListener('input', () => { $('bioCounter').textContent = String($('bioInput').value.length); });
  window.addEventListener('beforeunload', (event) => {
    if (state.profileDirty && state.data && state.data.editable) {
      event.preventDefault();
      event.returnValue = '';
    }
  });
  $('submitButton').addEventListener('click', requestSubmit);

  // Chế độ xem: chuyên môn, yêu cầu cập nhật
  $('editExpertiseButton').addEventListener('click', startExpertiseEdit);
  $('expertiseCancel').addEventListener('click', () => { state.editingExpertise = false; showFieldErrors({}); render(); });
  $('expertiseForm').addEventListener('submit', saveExpertise);
  $('startUpdateButton').addEventListener('click', startUpdate);
  $('updateCancel').addEventListener('click', cancelUpdate);
  $('updateForm').addEventListener('submit', submitProfileUpdate);
  $('updateUploadButton').addEventListener('click', chooseUpdateFile);

  // Thao tác trên thẻ giấy tờ (cả bước 2, chế độ xem, yêu cầu cập nhật)
  $('contentState').addEventListener('click', (event) => {
    const button = event.target.closest('[data-action]');
    if (!button || button.disabled) return;
    const { action, id } = button.dataset;
    if (['upload-slot', 'upload-optional', 'replace', 'remove'].includes(action)) state.actionButton = button;
    if (action === 'upload-slot') chooseFile(`slot:${button.dataset.slot}`);
    if (action === 'upload-optional') chooseOptionalFile();
    if (action === 'view') viewDocument(id);
    if (action === 'remove') removeDocument(id);
    if (action === 'replace') {
      state.replaceTargetId = id;
      $('replaceFileInput').value = '';
      $('replaceFileInput').click();
    }
    if (action === 'mark-remove' || action === 'unmark-remove') {
      if (action === 'mark-remove') state.removedIds.add(id);
      else state.removedIds.delete(id);
      render();
    }
  });
  $('contentState').addEventListener('change', (event) => {
    if (event.target.id === 'optionalTypeInput') state.optionalType = event.target.value;
  });
  $('slotFileInput').addEventListener('change', (event) => uploadChosenFile(event.target.files[0]));
  $('replaceFileInput').addEventListener('change', (event) => replaceDocument(event.target.files[0]));

  // Hộp thoại
  $('confirmCancelButton').addEventListener('click', () => closeModal('confirmModal'));
  $('confirmSubmitButton').addEventListener('click', confirmSubmit);
  $('previewCloseButton').addEventListener('click', () => closeModal('previewModal'));
  ['confirmModal', 'previewModal'].forEach((id) => {
    $(id).addEventListener('click', (event) => { if (event.target.id === id) closeModal(id); });
  });
  document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape') {
      closeModal('confirmModal');
      closeModal('previewModal');
    }
  });
}

document.addEventListener('DOMContentLoaded', () => {
  mountAddressPicker();
  bindEvents();
  loadVerification();
});
