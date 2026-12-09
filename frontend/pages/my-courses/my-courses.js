/**
 * KizunaTutor - FE-06 Trang "Lớp học của tôi" của học viên.
 * UC-58 View Course (kèm lịch học hằng tuần), UC-61 View Learning Materials. Dữ liệu lấy từ API /api/classrooms.
 */

import { previousPage, pageLabel } from '../../js/back-nav.js';
import { API } from '../../js/api.js';
import {
  classroomStatusLabel,
  classroomStatusTone,
  formatDateVi,
  sortSchedules,
  summarizeSchedules,
  courseCardLines,
  dayOfWeekLabel,
  shortTime,
  durationLabel,
  friendlyErrorMessage,
  escapeHtml,
  ROLE_LEARNER,
  getCurrentRole,
  roleDeniedHtml,
  clearSessionAndGoToLogin,
  formatDeadline
} from '../../js/classroom-helpers.js';
import { fileChipHtml, RETRY_BUTTON_HTML } from './my-courses-ui.js';
import {
  normalizeTab,
  groupByWeek,
  FILE_KINDS,
  fileKindIcon,
  filterMaterials,
  countMaterialKinds,
  isRecent,
  nextSessionOf
} from '../../js/class-tabs-helpers.js';
import { mapLink } from '../../js/address-helpers.js';
import { ymdLocal } from '../../js/assignment-overview-helpers.js';
import { loadLearnerAssignments, hideLearnerAssignments } from './my-assignments.js';
import { showLearnerHub } from './my-hub.js';

const $ = (id) => document.getElementById(id);
let currentSpace = null;
let materials = [];
const materialFilter = { kind: '', keyword: '' };
/** Số tài liệu hiện mỗi lần ("Xem thêm" để hiện tiếp). */
const MATERIAL_PAGE = 10;
let materialLimit = MATERIAL_PAGE;
const openMaterialGroups = new Set();
let currentTab = 'tong-quan';

// ----------------------------------------------------------------------------
// Tab của lớp: Tổng quan · Bài tập · Tài liệu (?tab=)
// ----------------------------------------------------------------------------
const TAB_PANELS = { 'tong-quan': 'myTabOverview', 'bai-tap': 'myTabAssignments', 'tai-lieu': 'myTabMaterials' };

function setTab(key, { updateUrl = true } = {}) {
  currentTab = normalizeTab(key);
  Object.entries(TAB_PANELS).forEach(([k, id]) => $(id)?.classList.toggle('hidden', k !== currentTab));
  document.querySelectorAll('#myCourseTabs [data-tab]').forEach((b) => {
    b.setAttribute('aria-selected', String(b.dataset.tab === currentTab));
    b.tabIndex = b.dataset.tab === currentTab ? 0 : -1;
  });
  if (updateUrl) {
    const url = new URL(window.location.href);
    if (currentTab === 'tong-quan') url.searchParams.delete('tab');
    else url.searchParams.set('tab', currentTab);
    window.history.replaceState(window.history.state, '', url);
  }
}

function renderStateBox(el, message, retry) {
  el.innerHTML = `
    <p>${escapeHtml(message)}</p>
    ${retry ? RETRY_BUTTON_HTML : ''}
  `;
  el.classList.remove('hidden');
  if (retry) el.querySelector('[data-retry]').addEventListener('click', retry);
}

/** Hình thức học của lớp để học viên kiểm tra trước khi xác nhận: "Học online" / "Học trực tiếp tại …". */
function deliveryText(c, { lower = false } = {}) {
  const offline = c?.learningMode === 'OFFLINE';
  const place = offline && c?.locationDetails ? ` tại ${c.locationDetails}` : '';
  const head = offline ? 'Học trực tiếp' : 'Học online';
  return (lower ? head.toLowerCase() : head) + place;
}

/**
 * Lý do đóng lớp nói theo góc nhìn học viên. Hai lý do do hệ thống ghi là câu cố định
 * (ClassroomServiceImpl.withdraw / closeUnconfirmed); còn lại là lý do học viên nhập khi Từ chối.
 */
function closedReasonText(note) {
  const text = String(note || '').trim();
  if (!text) return 'Lớp đã đóng.';
  if (text.startsWith('Gia sư đã hủy lớp')) return 'Gia sư đã hủy lớp trước khi bạn xác nhận.';
  if (text.startsWith('Học viên chưa xác nhận trong')) {
    const hours = text.match(/\d+/)?.[0] || '24';
    return `Lớp đã đóng vì bạn chưa xác nhận trong ${hours} giờ.`;
  }
  return null; // học viên tự từ chối → hiện kèm lý do đã nhập
}

/** Mục "Lớp đã đóng (n)" ở cuối danh sách: bấm tiêu đề để thu gọn / mở; mỗi lớp chỉ có tên, gia sư, nhãn, lý do. */
function closedCoursesHtml(list) {
  if (!list.length) return '';
  const cards = list.map((c) => {
    const fixed = closedReasonText(c.statusNote);
    const reason = fixed !== null
      ? escapeHtml(fixed)
      : `Bạn đã từ chối lớp này. Lý do: <em>${escapeHtml(c.statusNote)}</em>`;
    const expired = String(c.statusNote || '').startsWith('Học viên chưa xác nhận trong');
    return `
      <li class="kz-item p-4 flex items-start gap-3">
        <span class="w-10 h-10 shrink-0 rounded-xl bg-surface-container-high text-on-surface-variant flex items-center justify-center" aria-hidden="true">
          <span class="material-symbols-outlined text-[22px]">${expired ? 'schedule' : 'block'}</span></span>
        <div class="min-w-0 space-y-0.5">
          <p class="flex flex-wrap items-center gap-2"><span class="font-semibold text-on-surface [overflow-wrap:anywhere]">${escapeHtml(c.title)}</span>
            <span class="kz-badge" data-tone="${classroomStatusTone(c.status)}">${escapeHtml(classroomStatusLabel(c.status))}</span></p>
          <p class="font-body-sm text-body-sm text-on-surface-variant">Gia sư ${escapeHtml(c.tutorName || '')}</p>
          <p class="font-body-sm text-body-sm text-on-surface-variant [overflow-wrap:anywhere]">${reason}</p>
        </div>
      </li>`;
  }).join('');
  return `
    <details class="col-span-full group border-t border-outline-variant pt-4 mt-2" open>
      <summary class="flex items-center gap-2 cursor-pointer select-none list-none font-title-sm text-title-sm text-on-surface [&::-webkit-details-marker]:hidden">
        <span class="material-symbols-outlined text-[22px] transition-transform group-open:rotate-180" aria-hidden="true">expand_more</span>
        Lớp đã đóng <span class="kz-badge" data-tone="neutral">${list.length}</span>
      </summary>
      <p class="font-body-sm text-body-sm text-on-surface-variant mt-1 ml-8">Lớp chưa bắt đầu học và đã đóng. Bạn không cần làm gì thêm.</p>
      <ul class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3 mt-3">${cards}</ul>
    </details>`;
}

function showError(message) {
  const toast = $('myCoursesToast');
  if (!toast) return;
  toast.textContent = message;
  toast.classList.remove('hidden');
  clearTimeout(showError.timer);
  showError.timer = setTimeout(() => toast.classList.add('hidden'), 4000);
}

// ----------------------------------------------------------------------------
// Danh sách lớp
// ----------------------------------------------------------------------------
async function loadCourses() {
  const grid = $('myCoursesGrid');
  const stateBox = $('myCoursesState');
  stateBox.classList.add('hidden');
  grid.innerHTML = '<p class="text-on-surface-variant">Đang tải danh sách lớp học...</p>';
  try {
    const courses = await API.classrooms.list() || [];
    if (!courses.length) {
      grid.innerHTML = '';
      renderStateBox(stateBox, 'Bạn chưa tham gia lớp học nào. Sau khi gia sư chấp nhận kết nối và mở lớp, lớp học sẽ hiển thị tại đây.');
      return;
    }
    // Lớp đã đóng (từ chối / gia sư hủy / quá hạn xác nhận) chưa từng học: gom xuống mục riêng ở cuối, thẻ gọn
    const openCourses = courses.filter((c) => c.status !== 'CLOSED');
    const closedCourses = courses.filter((c) => c.status === 'CLOSED');
    grid.innerHTML = openCourses.map((c) => {
      const lines = courseCardLines(c);
      const active = c.status === 'ACTIVE';
      return `
      <article class="kz-card p-5 flex flex-col gap-4">
        <div class="flex items-start gap-3">
          <div class="mc-icon shrink-0 ${active ? 'bg-primary-fixed text-on-primary-fixed-variant' : 'bg-surface-container-high text-on-surface-variant'}" aria-hidden="true">
            <span class="material-symbols-outlined text-[24px]">${active ? 'school' : 'pause_circle'}</span></div>
          <!-- Nhãn trạng thái nằm dưới tên gia sư (không chung hàng) để tên lớp có đủ chiều ngang -->
          <div class="flex-1 min-w-0 space-y-1">
            <h3 class="font-title-sm text-title-sm text-on-surface [overflow-wrap:break-word]">${escapeHtml(c.title)}</h3>
            <p class="font-body-sm text-body-sm text-on-surface-variant">Gia sư ${escapeHtml(c.tutorName || '')}</p>
            <span class="kz-badge inline-flex" data-tone="${classroomStatusTone(c.status)}">${escapeHtml(classroomStatusLabel(c.status))}</span>
          </div>
        </div>
        <ul class="space-y-1.5 text-on-surface-variant">
          <li class="flex items-start gap-2"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">date_range</span><span class="min-w-0">${escapeHtml(lines.period)}</span></li>
          ${lines.progress ? `<li class="flex items-start gap-2"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">trending_up</span><span class="min-w-0">Tiến độ: ${escapeHtml(lines.progress)}</span></li>` : ''}
          <li class="flex items-start gap-2"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">calendar_month</span><span class="min-w-0">${c.schedules?.length ? escapeHtml(summarizeSchedules(c.schedules)) : 'Chưa có lịch học'}</span></li>
          <li class="flex items-start gap-2"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">folder_open</span><span class="min-w-0">${Number(c.materialCount) || 0} tài liệu</span></li>
          ${c.deliveryChange?.status === 'PENDING' ? `<li class="flex items-start gap-2 font-semibold text-sky-900"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">home_pin</span><span class="min-w-0">Gia sư đề nghị đổi hình thức học, vào lớp để trả lời</span></li>` : ''}
        </ul>
        ${c.status === 'PENDING_CONFIRM' ? `
        <div class="rounded-xl border border-sky-200 bg-sky-50/60 p-3 space-y-2.5">
          <p class="font-body-sm text-body-sm text-sky-900">
            Gia sư đã tạo lớp với <strong>${Number(c.totalSessions) || 0} buổi</strong> theo lịch trên.
            Bạn hãy kiểm tra lịch học, thời lượng mỗi buổi, số buổi và hình thức học rồi xác nhận${c.confirmDeadline ? ` trước <strong>${escapeHtml(formatDeadline(c.confirmDeadline))}</strong>` : ''}.
          </p>
          <p class="flex items-start gap-2 font-body-sm text-body-sm text-sky-900">
            <span class="material-symbols-outlined text-[18px]" aria-hidden="true">${c.learningMode === 'OFFLINE' ? 'home_pin' : 'videocam'}</span>
            <span class="min-w-0 [overflow-wrap:anywhere]">Hình thức: <strong>${escapeHtml(deliveryText(c))}</strong></span>
          </p>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="kz-btn kz-btn-primary" data-confirm-course="${escapeHtml(c.spaceId)}"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">check_circle</span>Đồng ý lớp học</button>
            <button type="button" class="kz-btn" data-decline-course="${escapeHtml(c.spaceId)}"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">close</span>Từ chối</button>
          </div>
        </div>` : `
        <button type="button" class="kz-btn ${active ? 'kz-btn-primary' : ''} mt-auto h-11" data-open-course="${escapeHtml(c.spaceId)}">${active ? 'Vào lớp học<span class="material-symbols-outlined text-[18px]" aria-hidden="true">arrow_forward</span>' : 'Xem lớp học'}</button>
        ${c.status !== 'COMPLETED' ? '' : c.reviewed
          ? `<div class="h-11 flex items-center justify-center gap-2 font-body-sm text-body-sm text-on-surface-variant">
              <span class="text-amber-500 tracking-tight" aria-label="${Number(c.reviewRating) || 0} sao">${'★'.repeat(Number(c.reviewRating) || 0)}<span class="text-slate-300">${'★'.repeat(5 - (Number(c.reviewRating) || 0))}</span></span>
              <span>Bạn đã đánh giá gia sư</span>
              <button type="button" class="font-semibold text-primary hover:underline cursor-pointer" data-review-course="${escapeHtml(c.spaceId)}">Sửa đánh giá</button>
            </div>`
          : `<button type="button" class="kz-btn kz-btn-primary h-11" data-review-course="${escapeHtml(c.spaceId)}"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">star</span>Đánh giá gia sư</button>`}`}
      </article>`;
    }).join('') + closedCoursesHtml(closedCourses);
    grid.querySelectorAll('[data-open-course]').forEach((btn) => {
      btn.addEventListener('click', () => showCourse(btn.dataset.openCourse));
    });
    // Lớp gia sư vừa tạo: học viên đồng ý (lớp bắt đầu hoạt động) hoặc từ chối kèm lý do (lớp đóng, gia sư được báo)
    const courseOf = (id) => courses.find((c) => String(c.spaceId) === String(id));
    grid.querySelectorAll('[data-confirm-course]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const c = courseOf(btn.dataset.confirmCourse);
        confirmCourseDialog({
          tone: 'primary',
          icon: 'check_circle',
          title: 'Xác nhận lớp học',
          text: `Bạn đồng ý tham gia lớp "${c?.title || ''}": ${Number(c?.totalSessions) || 0} buổi, lịch ${c?.schedules?.length ? summarizeSchedules(c.schedules) : 'như trên'}, ${deliveryText(c, { lower: true })}.`,
          noteTitle: 'Sau khi xác nhận',
          noteText: 'Lớp học bắt đầu hoạt động và các buổi học hiện trong Lịch học của bạn. Muốn đổi lịch về sau, hãy trao đổi với gia sư.',
          okText: 'Đồng ý',
          action: () => API.classrooms.confirm(btn.dataset.confirmCourse)
        });
      });
    });
    grid.querySelectorAll('[data-review-course]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const c = courseOf(btn.dataset.reviewCourse);
        confirmCourseDialog({
          tone: 'primary',
          icon: 'star',
          title: c?.reviewed ? 'Sửa đánh giá gia sư' : 'Đánh giá gia sư',
          text: `Bạn thấy gia sư ${c?.tutorName || ''} dạy lớp "${c?.title || ''}" thế nào?`,
          noteTitle: 'Đánh giá được hiển thị công khai',
          noteText: 'Tên của bạn, tên lớp, số sao và nhận xét hiện ở trang hồ sơ gia sư. Mỗi gia sư bạn chỉ có một đánh giá; bạn có thể sửa lại bất cứ lúc nào.',
          okText: c?.reviewed ? 'Lưu đánh giá' : 'Gửi đánh giá',
          withRating: true,
          initialRating: c?.reviewed ? Number(c.reviewRating) || 0 : 0,
          initialText: c?.reviewed ? c.reviewComment || '' : '',
          reasonPlaceholder: 'Ví dụ: Gia sư dạy dễ hiểu, sửa phát âm kỹ.',
          action: (comment, _end, rating) => API.classrooms.review(btn.dataset.reviewCourse, rating, comment)
        });
      });
    });
    grid.querySelectorAll('[data-decline-course]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const c = courseOf(btn.dataset.declineCourse);
        confirmCourseDialog({
          tone: 'danger',
          icon: 'warning',
          title: 'Từ chối lớp học',
          text: `Lớp "${c?.title || ''}" sẽ đóng và gia sư nhận được lý do bạn gửi.`,
          noteTitle: 'Bạn có muốn học tiếp với gia sư này không?',
          noteText: 'Nếu chỉ muốn đổi lịch hoặc số buổi, hãy ghi rõ trong lý do để gia sư tạo lại lớp.',
          okText: 'Từ chối',
          withReason: true,
          withEndChoice: true,
          action: (reason, endConnection) => API.classrooms.decline(btn.dataset.declineCourse, reason, endConnection)
        });
      });
    });
  } catch (err) {
    grid.innerHTML = '';
    renderStateBox(stateBox, friendlyErrorMessage(err), loadCourses);
  }
}

// ----------------------------------------------------------------------------
// Hộp xác nhận lớp chờ xác nhận (cùng kiểu hộp "Xóa ca rảnh" của gia sư)
// ----------------------------------------------------------------------------
const COURSE_DIALOG_TONES = {
  primary: { box: 'bg-primary-fixed text-primary', ok: 'bg-primary hover:bg-primary-container' },
  danger: { box: 'bg-red-50 text-red-600', ok: 'bg-red-600 hover:bg-red-700' }
};

function ensureCourseDialog() {
  if ($('courseConfirmModal')) return;
  document.body.insertAdjacentHTML('beforeend', `
  <div id="courseConfirmModal" class="fixed inset-0 z-[60] hidden bg-black/40 backdrop-blur-sm flex items-center justify-center p-4" role="alertdialog" aria-modal="true" aria-labelledby="courseConfirmTitle" aria-describedby="courseConfirmText">
    <div class="bg-surface-container-lowest rounded-3xl shadow-xl w-full max-w-md p-6 space-y-4">
      <div class="flex items-center gap-3">
        <div id="courseConfirmIconBox" class="w-12 h-12 rounded-2xl flex items-center justify-center shrink-0">
          <span id="courseConfirmIcon" class="material-symbols-outlined text-[24px]" aria-hidden="true">warning</span>
        </div>
        <h2 id="courseConfirmTitle" class="text-title-md font-bold text-on-surface"></h2>
      </div>
      <div class="p-4 rounded-2xl bg-surface-container-low border border-outline-variant/40 space-y-3">
        <p id="courseConfirmText" class="text-body-sm text-on-surface [overflow-wrap:anywhere]"></p>
        <div class="space-y-1 pt-3 border-t border-outline-variant/40">
          <p id="courseConfirmNoteTitle" class="text-body-sm font-bold text-on-surface"></p>
          <p id="courseConfirmNoteText" class="text-body-sm text-on-surface-variant"></p>
        </div>
      </div>
      <fieldset id="courseConfirmEndWrap" class="hidden space-y-2">
        <legend class="text-body-sm font-semibold text-on-surface mb-1.5">Lựa chọn của bạn</legend>
        <label class="flex items-start gap-2 text-body-sm text-on-surface cursor-pointer">
          <input type="radio" name="courseConfirmEnd" id="courseConfirmKeep" class="mt-1 shrink-0" checked>
          <span>Muốn đổi lịch hoặc số buổi (vẫn giữ kết nối)</span>
        </label>
        <label class="flex items-start gap-2 text-body-sm text-on-surface cursor-pointer">
          <input type="radio" name="courseConfirmEnd" id="courseConfirmEnd" class="mt-1 shrink-0">
          <span>Không học nữa (hủy kết nối với gia sư này)</span>
        </label>
      </fieldset>
      <style>
        .kz-star { color: #cbd5e1; }
        .kz-star:has(:checked), .kz-star:has(~ .kz-star :checked) { color: #f59e0b; }
        .kz-star:has(:focus-visible) { outline: 2px solid currentColor; border-radius: 8px; }
      </style>
      <fieldset id="courseConfirmRatingWrap" class="hidden">
        <legend class="text-body-sm font-semibold text-on-surface">Số sao (bắt buộc)</legend>
        <div class="flex gap-1">${[1, 2, 3, 4, 5].map((n) => `
          <label class="kz-star relative text-4xl leading-none px-1 cursor-pointer"><input type="radio" name="courseConfirmRating" value="${n}" class="sr-only" aria-label="${n} sao"><span aria-hidden="true">★</span></label>`).join('')}
        </div>
      </fieldset>
      <div id="courseConfirmReasonWrap" class="hidden">
        <label id="courseConfirmReasonLabel" for="courseConfirmReason" class="text-body-sm font-semibold text-on-surface">Lý do (bắt buộc)</label>
        <textarea id="courseConfirmReason" rows="3" maxlength="1000" class="kz-input mt-1.5 w-full" placeholder="Ví dụ: Em muốn mỗi buổi 60 phút và học 8 buổi."></textarea>
      </div>
      <p id="courseConfirmError" class="hidden text-body-sm text-error"></p>
      <div class="grid grid-cols-2 gap-3 pt-1">
        <button type="button" id="courseConfirmCancel" class="py-3 rounded-2xl border-2 border-outline-variant bg-white hover:bg-surface-container-low text-on-surface text-label-md font-semibold cursor-pointer">Hủy</button>
        <button type="button" id="courseConfirmOk" class="py-3 rounded-2xl text-white text-label-md font-semibold shadow-md cursor-pointer disabled:opacity-60"></button>
      </div>
    </div>
  </div>`);
}

/** Mở hộp xác nhận; bấm nút hành động thì chạy action(reason, endConnection, rating), xong thì đóng hộp và tải lại danh sách lớp. */
function confirmCourseDialog({ tone, icon, title, text, noteTitle, noteText, okText, withReason = false, withEndChoice = false, withRating = false, initialRating = 0, initialText = '', reasonPlaceholder = '', action, after = loadCourses }) {
  ensureCourseDialog();
  const modal = $('courseConfirmModal');
  const t = COURSE_DIALOG_TONES[tone];
  const okBtn = $('courseConfirmOk');
  const reasonEl = $('courseConfirmReason');
  const errorEl = $('courseConfirmError');
  $('courseConfirmIconBox').className = `w-12 h-12 rounded-2xl flex items-center justify-center shrink-0 ${t.box}`;
  $('courseConfirmIcon').textContent = icon;
  $('courseConfirmTitle').textContent = title;
  $('courseConfirmText').textContent = text;
  $('courseConfirmNoteTitle').textContent = noteTitle;
  $('courseConfirmNoteText').textContent = noteText;
  $('courseConfirmReasonWrap').classList.toggle('hidden', !withReason && !withRating);
  $('courseConfirmReasonLabel').textContent = withRating ? 'Nhận xét (không bắt buộc)' : 'Lý do (bắt buộc)';
  $('courseConfirmRatingWrap').classList.toggle('hidden', !withRating);
  const stars = [...modal.querySelectorAll('[name="courseConfirmRating"]')];
  stars.forEach((s) => { s.checked = Number(s.value) === Number(initialRating); });
  $('courseConfirmEndWrap').classList.toggle('hidden', !withEndChoice);
  $('courseConfirmKeep').checked = true;
  reasonEl.value = initialText || '';
  reasonEl.placeholder = reasonPlaceholder || 'Ví dụ: Em muốn mỗi buổi 60 phút và học 8 buổi.';
  errorEl.classList.add('hidden');
  okBtn.className = `py-3 rounded-2xl text-white text-label-md font-semibold shadow-md cursor-pointer disabled:opacity-60 ${t.ok}`;
  okBtn.textContent = okText;
  okBtn.disabled = false;
  modal.classList.remove('hidden');
  (withRating ? stars[0] : withReason ? reasonEl : okBtn).focus();

  const close = () => {
    modal.classList.add('hidden');
    okBtn.onclick = null;
    $('courseConfirmCancel').onclick = null;
    modal.onclick = null;
    document.removeEventListener('keydown', onKey);
  };
  const onKey = (e) => { if (e.key === 'Escape' && !okBtn.disabled) close(); };
  document.addEventListener('keydown', onKey);
  $('courseConfirmCancel').onclick = close;
  modal.onclick = (e) => { if (e.target === modal && !okBtn.disabled) close(); };
  okBtn.onclick = async () => {
    const reason = reasonEl.value.trim();
    if (withReason && !reason) {
      errorEl.textContent = 'Vui lòng nhập lý do để gia sư điều chỉnh lớp học.';
      errorEl.classList.remove('hidden');
      reasonEl.focus();
      return;
    }
    const rating = Number(stars.find((s) => s.checked)?.value) || 0;
    if (withRating && !rating) {
      errorEl.textContent = 'Vui lòng chọn số sao.';
      errorEl.classList.remove('hidden');
      stars[0].focus();
      return;
    }
    okBtn.disabled = true;
    okBtn.textContent = 'Đang xử lý...';
    try {
      await action(reason, withEndChoice && $('courseConfirmEnd').checked, rating);
      close();
      await after();
    } catch (err) {
      errorEl.textContent = friendlyErrorMessage(err);
      errorEl.classList.remove('hidden');
      okBtn.disabled = false;
      okBtn.textContent = okText;
    }
  };
}

// ----------------------------------------------------------------------------
// Chi tiết lớp + tài liệu
// ----------------------------------------------------------------------------
function setSpaceParam(spaceId) {
  // replaceState để không xung đột với bộ điều hướng sidebar (popstate) của khung học viên.
  const url = new URL(window.location.href);
  if (spaceId) url.searchParams.set('space', spaceId);
  else url.searchParams.delete('space');
  window.history.replaceState(window.history.state, '', url);
}

function showList() {
  setSpaceParam(null);
  const url = new URL(window.location.href);
  url.searchParams.delete('tab');
  window.history.replaceState(window.history.state, '', url);
  currentSpace = null;
  $('myCourseDetailView').classList.add('hidden');
  $('myCoursesListView').classList.remove('hidden');
  loadCourses();
}

function showCourse(spaceId) {
  setSpaceParam(spaceId);
  $('myCoursesListView').classList.add('hidden');
  $('myCourseDetailView').classList.remove('hidden');
  loadCourse(spaceId);
}

async function loadCourse(spaceId) {
  const stateBox = $('myCourseDetailState');
  const card = $('myCourseDetailCard');
  const materialsCard = $('myCourseMaterials');
  stateBox.classList.add('hidden');
  card.classList.add('hidden');
  materialsCard.classList.add('hidden');
  $('myCourseSchedule').classList.add('hidden');
  Object.values(TAB_PANELS).forEach((id) => $(id)?.classList.add('hidden'));
  $('myCourseCrumbClass').textContent = '';
  materials = [];
  materialFilter.kind = '';
  materialFilter.keyword = '';
  materialLimit = MATERIAL_PAGE;
  openMaterialGroups.clear();
  $('myMaterialSearch').value = '';
  hideLearnerAssignments();
  try {
    currentSpace = await API.classrooms.detail(spaceId);
    $('myCourseTitle').textContent = currentSpace.title;
    $('myCourseCrumbClass').textContent = currentSpace.title;
    const badge = $('myCourseStatus');
    badge.textContent = classroomStatusLabel(currentSpace.status);
    badge.dataset.tone = classroomStatusTone(currentSpace.status);
    $('myCourseTutor').textContent = currentSpace.tutorName || 'Gia sư';
    $('myCourseCreated').textContent = formatDateVi(currentSpace.courseStartDate || currentSpace.createdAt);
    renderDelivery(currentSpace);
    $('myCourseReadOnlyNote').classList.toggle('hidden', !currentSpace.readOnly);
    $('myCourseTutorPausedNote')?.classList.toggle('hidden', !currentSpace.tutorInactive || currentSpace.readOnly);
    $('myCourseReadOnlyNote').textContent = currentSpace.status === 'COMPLETED'
      ? 'Khóa học đã kết thúc. Bạn vẫn xem lại được tài liệu, bài tập và điểm của lớp này.'
      : 'Lớp học đang ở chế độ chỉ xem. Bạn vẫn có thể xem lại các tài liệu đã được chia sẻ.';
    const progress = courseCardLines(currentSpace).progress;
    $('myCourseProgress').innerHTML = progress
      ? `<span class="material-symbols-outlined text-[18px]" aria-hidden="true">trending_up</span>${escapeHtml(progress)}` : '';
    $('myCourseProgress').classList.toggle('hidden', !progress);
    card.classList.remove('hidden');
    setTab(new URLSearchParams(window.location.search).get('tab'));
    renderSchedule(currentSpace.schedules);
    loadNextSession(currentSpace);
    materialsCard.classList.remove('hidden');
    loadLearnerAssignments(currentSpace, { notify: showError });
    await loadMaterials();
  } catch (err) {
    renderStateBox(stateBox, friendlyErrorMessage(err), () => loadCourse(spaceId));
  }
}

/** Hình thức học: lớp online có nút vào phòng học (khi gia sư đã gửi link), lớp trực tiếp hiện địa điểm. */
function renderDelivery(space) {
  const box = $('myCourseDelivery');
  const join = $('myCourseJoin');
  join.innerHTML = '';
  if (space.learningMode === 'OFFLINE') {
    box.innerHTML = `
      <p class="flex items-center gap-2 text-on-surface-variant"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">home_pin</span>Học trực tiếp</p>
      <div class="flex items-start gap-2.5 rounded-xl bg-surface-container-low px-3.5 py-3">
        <span class="material-symbols-outlined text-[20px] text-primary" aria-hidden="true">location_on</span>
        <div class="min-w-0"><p class="font-semibold text-on-surface">${escapeHtml(space.locationDetails || '')}</p>
          ${space.locationDetails ? `<a href="${escapeHtml(mapLink(space.locationDetails))}" target="_blank" rel="noopener noreferrer" class="inline-flex items-center gap-1 font-label-md text-label-md text-primary hover:underline mt-1">Mở bản đồ<span class="material-symbols-outlined text-[16px]" aria-hidden="true">open_in_new</span></a>` : ''}</div>
      </div>`;
  } else if (space.meetingLink && /^https?:\/\//i.test(space.meetingLink)) {
    box.innerHTML = '<p class="flex items-center gap-2 text-on-surface-variant"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">videocam</span>Học online · bấm “Vào phòng học” ở đầu trang</p>';
    join.innerHTML = `<a href="${escapeHtml(space.meetingLink)}" target="_blank" rel="noopener noreferrer" class="kz-btn kz-btn-primary h-12 px-5 text-[14px] no-underline">
      <span class="material-symbols-outlined text-[20px]" aria-hidden="true">video_call</span>Vào phòng học<span class="material-symbols-outlined text-[16px]" aria-hidden="true">open_in_new</span></a>`;
  } else {
    box.innerHTML = '<p class="flex items-center gap-2 text-on-surface-variant"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">videocam</span>Học online · Gia sư chưa gửi link phòng học.</p>';
  }
  renderDeliveryChange(space, box);
}

/**
 * Gia sư đề nghị chuyển sang học trực tiếp / đổi địa điểm: học viên đồng ý hoặc từ chối (kèm lý do) trước hạn 24 giờ.
 * Trong lúc chờ lớp vẫn học theo hình thức hiện tại.
 */
function renderDeliveryChange(space, box) {
  const r = space.deliveryChange;
  if (!r || r.status !== 'PENDING' || space.readOnly) return;
  box.insertAdjacentHTML('beforeend', `
    <div class="rounded-xl border border-sky-200 bg-sky-50/60 p-3 space-y-2.5">
      <p class="font-body-sm text-body-sm text-sky-900">
        Gia sư đề nghị chuyển sang <strong>học trực tiếp tại ${escapeHtml(r.locationDetails || '')}</strong>.
        Hạn trả lời: <strong>${escapeHtml(formatDeadline(r.expiresAt))}</strong>. Trong lúc chờ, lớp vẫn học theo hình thức hiện tại.
      </p>
      <div class="flex flex-wrap gap-2">
        <button type="button" class="kz-btn kz-btn-primary" id="acceptDeliveryBtn"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">check_circle</span>Đồng ý</button>
        <button type="button" class="kz-btn" id="declineDeliveryBtn"><span class="material-symbols-outlined text-[18px]" aria-hidden="true">close</span>Từ chối</button>
      </div>
    </div>`);
  const reload = () => loadCourse(space.spaceId);
  $('acceptDeliveryBtn').addEventListener('click', () => confirmCourseDialog({
    tone: 'primary',
    icon: 'home_pin',
    title: 'Đồng ý học trực tiếp',
    text: `Lớp "${space.title || ''}" sẽ chuyển sang học trực tiếp tại ${r.locationDetails || ''}.`,
    noteTitle: 'Áp dụng khi nào',
    noteText: 'Từ buổi học tiếp theo chưa bắt đầu. Gia sư sẽ nhận được thông báo.',
    okText: 'Đồng ý',
    action: () => API.classrooms.acceptDeliveryChange(space.spaceId),
    after: reload
  }));
  $('declineDeliveryBtn').addEventListener('click', () => confirmCourseDialog({
    tone: 'danger',
    icon: 'warning',
    title: 'Từ chối đổi hình thức học',
    text: `Lớp "${space.title || ''}" giữ hình thức học hiện tại và gia sư nhận được lý do bạn gửi.`,
    noteTitle: 'Muốn học ở chỗ khác?',
    noteText: 'Hãy ghi rõ địa điểm hoặc hình thức bạn mong muốn để gia sư điều chỉnh.',
    okText: 'Từ chối',
    withReason: true,
    reasonPlaceholder: 'Ví dụ: Nhà em xa, em muốn tiếp tục học online.',
    action: (reason) => API.classrooms.declineDeliveryChange(space.spaceId, reason),
    after: reload
  }));
}

function renderSchedule(list) {
  const schedules = sortSchedules(list);
  const ul = $('myCourseScheduleList');
  const stateBox = $('myCourseScheduleState');
  if (!schedules.length) {
    ul.innerHTML = '';
    renderStateBox(stateBox, 'Gia sư chưa xếp lịch học cho lớp này.');
  } else {
    stateBox.classList.add('hidden');
    ul.innerHTML = schedules.map((s) => `
      <li class="flex items-center gap-3 px-3.5 py-3 rounded-xl bg-surface-container-low">
        <span class="material-symbols-outlined text-[20px] text-primary" aria-hidden="true">calendar_today</span>
        <p class="flex-1 min-w-0"><b class="font-semibold">${escapeHtml(dayOfWeekLabel(s.dayOfWeek))}</b> · ${escapeHtml(shortTime(s.startTime))} – ${escapeHtml(shortTime(s.endTime))}</p>
        <span class="font-body-sm text-[12px] text-on-surface-variant shrink-0">${escapeHtml(durationLabel(s.startTime, s.endTime))}</span>
      </li>
    `).join('');
  }
  $('myCourseSchedule').classList.remove('hidden');
}

/** "Buổi tới: Thứ Năm 20/11 · 19:00" từ các buổi cụ thể của lớp (đã tính buổi dời / buổi thêm). */
async function loadNextSession(space) {
  const line = $('myNextSession');
  line.classList.add('hidden');
  if (!space || space.readOnly) return;
  try {
    const from = new Date();
    const to = new Date(from.getTime() + 45 * 24 * 60 * 60 * 1000);
    const next = nextSessionOf(await API.classrooms.sessions(ymdLocal(from), ymdLocal(to)), space.spaceId);
    if (!next || currentSpace?.spaceId !== space.spaceId) return;
    const d = new Date(`${next.date}T00:00:00`);
    const day = ['Chủ nhật', 'Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy'][d.getDay()];
    line.innerHTML = `<span class="font-semibold">Buổi tới:</span> ${day} ${escapeHtml(formatDateVi(next.date).slice(0, 5))} · ${escapeHtml(String(next.startTime).slice(0, 5))}`
      + `${next.number ? ` <span class="text-on-surface-variant">(buổi ${next.number}${next.totalSessions ? `/${next.totalSessions}` : ''})</span>` : ''}`;
    line.classList.remove('hidden');
  } catch (err) {
    // Không có lịch / lỗi mạng: chỉ bỏ dòng "Buổi tới"
  }
}

function materialItemHtml(m) {
  return `
    <li class="flex flex-wrap gap-3.5 p-4 rounded-xl border border-surface-container-high">
      <div class="mc-icon bg-surface-container-low text-primary" aria-hidden="true"><span class="material-symbols-outlined">folder_open</span></div>
      <div class="flex-1 min-w-[200px] space-y-2">
        <div class="flex flex-wrap items-center gap-2">
          <h3 class="font-title-sm text-title-sm text-on-surface [overflow-wrap:anywhere]">${escapeHtml(m.title)}</h3>
          ${isRecent(m.createdAt) ? '<span class="kz-badge" data-tone="active">Mới</span>' : ''}
        </div>
        ${m.description ? `<p class="text-on-surface-variant whitespace-pre-line [overflow-wrap:anywhere]">${escapeHtml(m.description)}</p>` : ''}
        <div class="flex flex-wrap gap-2">${(m.files || []).map((f) => fileChipHtml(f,
          `data-open-material="${escapeHtml(m.materialId)}" data-file="${escapeHtml(f.fileId)}"`)).join('')}</div>
        <p class="font-body-sm text-[12px] text-on-surface-variant">${(m.files || []).length} tệp · Tải lên ngày ${escapeHtml(formatDateVi(m.createdAt))}</p>
      </div>
    </li>`;
}

function renderMaterialsOverview() {
  const n = materials.length;
  $('myMaterialsBadge').textContent = String(n);
  $('myMaterialsBadge').classList.toggle('hidden', !n);
  $('myOverviewMaterialsMore').textContent = n ? `Xem tất cả ${n} tài liệu` : 'Mở tab Tài liệu';
  const recent = [...materials].sort((a, b) => String(b.createdAt || '').localeCompare(String(a.createdAt || ''))).slice(0, 3);
  $('myOverviewMaterials').innerHTML = recent.length ? recent.map((m) => `
    <li class="flex items-center gap-3 px-3.5 py-3 rounded-xl bg-surface-container-low">
      <span class="material-symbols-outlined text-[22px] text-primary shrink-0" aria-hidden="true">${fileKindIcon((m.files || [])[0])}</span>
      <div class="flex-1 min-w-0">
        <p class="font-label-md text-label-md text-on-surface truncate">${escapeHtml(m.title)}</p>
        <p class="font-body-sm text-[12px] text-on-surface-variant">${(m.files || []).length} tệp · ${escapeHtml(formatDateVi(m.createdAt))}</p>
      </div>
      ${isRecent(m.createdAt) ? '<span class="kz-badge" data-tone="active">Mới</span>' : ''}
    </li>`).join('') : '<li class="text-on-surface-variant">Chưa có tài liệu nào.</li>';
}

function renderMaterials() {
  const list = $('myCourseMaterialsList');
  const stateBox = $('myCourseMaterialsState');
  renderMaterialsOverview();
  const counts = countMaterialKinds(materials);
  const kinds = [{ key: '', label: 'Tất cả', icon: '' }, ...FILE_KINDS.filter((k) => counts[k.key])];
  $('myMaterialChips').innerHTML = materials.length ? kinds.map((k) => `
    <button type="button" class="kz-chip" data-kind="${k.key}" aria-pressed="${materialFilter.kind === k.key}">
      ${k.icon ? `<span class="material-symbols-outlined text-[16px]" aria-hidden="true">${k.icon}</span>` : ''}${k.label} · ${k.key ? counts[k.key] : counts.all}</button>`).join('') : '';
  if (!materials.length) {
    list.innerHTML = '';
    renderStateBox(stateBox, 'Hiện chưa có tài liệu nào trong lớp học này.');
    return;
  }
  const filtered = filterMaterials(materials, materialFilter);
  if (!filtered.length) {
    list.innerHTML = '';
    renderStateBox(stateBox, 'Không tìm thấy tài liệu phù hợp.');
    return;
  }
  stateBox.classList.add('hidden');
  const visible = [...filtered].sort((a, b) => String(b.createdAt || '').localeCompare(String(a.createdAt || '')))
    .slice(0, materialLimit);
  if (materialFilter.keyword.trim() || materialFilter.kind) {
    list.innerHTML = `<p class="font-body-sm text-[12px] text-on-surface-variant">${filtered.length} tài liệu phù hợp</p>
      <ul class="flex flex-col gap-3">${visible.map(materialItemHtml).join('')}</ul>` + (filtered.length > visible.length ? `
      <div class="flex justify-center"><button type="button" class="kz-btn" data-more-materials>Xem thêm ${Math.min(MATERIAL_PAGE, filtered.length - visible.length)} tài liệu (còn ${filtered.length - visible.length})</button></div>` : '');
  } else {
    list.innerHTML = groupByWeek(visible, (m) => m.createdAt).map((g, gi) => {
      const open = gi === 0 || openMaterialGroups.has(g.key);
      return `
        <section>
          <button type="button" class="kz-group-head" data-mgroup="${escapeHtml(g.key)}" aria-expanded="${open}">
            <span class="material-symbols-outlined text-[18px]" aria-hidden="true">${open ? 'expand_more' : 'chevron_right'}</span>${escapeHtml(g.label)}<span class="normal-case font-normal">· ${g.items.length} tài liệu</span></button>
          <ul class="flex flex-col gap-3 mt-2 ${open ? '' : 'hidden'}">${g.items.map(materialItemHtml).join('')}</ul>
        </section>`;
    }).join('') + (filtered.length > visible.length ? `
      <div class="flex justify-center"><button type="button" class="kz-btn" data-more-materials>Xem thêm ${Math.min(MATERIAL_PAGE, filtered.length - visible.length)} tài liệu (còn ${filtered.length - visible.length})</button></div>` : '');
  }
  list.querySelectorAll('[data-open-material]').forEach((btn) => {
    btn.addEventListener('click', () => openMaterial(btn.dataset.openMaterial, btn.dataset.file, btn));
  });
}

async function loadMaterials() {
  const list = $('myCourseMaterialsList');
  const stateBox = $('myCourseMaterialsState');
  stateBox.classList.add('hidden');
  list.innerHTML = '<p class="text-on-surface-variant">Đang tải tài liệu...</p>';
  try {
    materials = await API.classrooms.materials(currentSpace.spaceId) || [];
    renderMaterials();
  } catch (err) {
    list.innerHTML = '';
    renderStateBox(stateBox, friendlyErrorMessage(err), loadMaterials);
  }
}

async function openMaterial(materialId, fileId, button) {
  const tab = window.open('', '_blank');
  button.disabled = true;
  try {
    const blob = await API.classrooms.materialFile(currentSpace.spaceId, materialId, fileId);
    const url = URL.createObjectURL(blob);
    if (tab) tab.location.href = url;
    else window.location.href = url;
    setTimeout(() => URL.revokeObjectURL(url), 60000);
  } catch (err) {
    if (tab) tab.close();
    showError(friendlyErrorMessage(err));
  } finally {
    button.disabled = false;
  }
}

// ----------------------------------------------------------------------------
// Khởi tạo (chạy được cả khi tải trực tiếp lẫn khi điều hướng bằng sidebar)
// ----------------------------------------------------------------------------
function init() {
  const root = $('myCoursesRoot');
  if (!root || root.dataset.initialized === 'true') return;
  root.dataset.initialized = 'true';

  let hasToken = false;
  try {
    hasToken = !!localStorage.getItem('kizuna_token');
  } catch (e) {
    hasToken = false;
  }
  if (!hasToken) {
    window.location.href = '/login';
    return;
  }

  // Chỉ tài khoản học viên được dùng trang Lớp học của tôi
  const role = getCurrentRole();
  if (role !== ROLE_LEARNER) {
    root.innerHTML = roleDeniedHtml('Lớp học của tôi', 'học viên', role);
    root.querySelector('[data-switch-account]')?.addEventListener('click', clearSessionAndGoToLogin);
    return;
  }

  $('myCoursesBackBtn').addEventListener('click', showList);
  document.querySelectorAll('#myCourseTabs [data-tab]').forEach((b) => b.addEventListener('click', () => setTab(b.dataset.tab)));
  $('myCourseTabs').addEventListener('keydown', (e) => {
    if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
    const tabs = [...document.querySelectorAll('#myCourseTabs [data-tab]')];
    const i = tabs.findIndex((t) => t.dataset.tab === currentTab);
    const next = tabs[(i + (e.key === 'ArrowRight' ? 1 : tabs.length - 1)) % tabs.length];
    setTab(next.dataset.tab);
    next.focus();
  });
  document.querySelectorAll('[data-goto-tab]').forEach((b) => b.addEventListener('click', () => setTab(b.dataset.gotoTab)));
  $('myMaterialSearch').addEventListener('input', (e) => {
    materialFilter.keyword = e.target.value;
    materialLimit = MATERIAL_PAGE;
    renderMaterials();
  });
  $('myMaterialChips').addEventListener('click', (e) => {
    const chip = e.target.closest('[data-kind]');
    if (!chip) return;
    materialFilter.kind = chip.dataset.kind;
    materialLimit = MATERIAL_PAGE;
    renderMaterials();
  });
  $('myCourseMaterialsList').addEventListener('click', (e) => {
    if (e.target.closest('[data-more-materials]')) {
      materialLimit += MATERIAL_PAGE;
      renderMaterials();
      return;
    }
    const head = e.target.closest('[data-mgroup]');
    if (!head) return;
    const open = head.getAttribute('aria-expanded') === 'true';
    if (open) openMaterialGroups.delete(head.dataset.mgroup); else openMaterialGroups.add(head.dataset.mgroup);
    head.setAttribute('aria-expanded', String(!open));
    head.querySelector('.material-symbols-outlined').textContent = open ? 'chevron_right' : 'expand_more';
    head.nextElementSibling.classList.toggle('hidden', open);
  });
  const params = new URLSearchParams(window.location.search);
  const spaceId = params.get('space');
  // Mở lớp bằng link từ trang chung (bấm nhãn lớp ở "Tài liệu học tập" / "Bài tập của tôi"): hiện nút quay lại trang đó
  const prev = spaceId ? previousPage(null) : null;
  if (prev && /[?&]view=(materials|assignments)\b/.test(prev)) {
    const back = $('myCourseBackPrev');
    back.href = prev;
    back.querySelector('[data-label]').textContent = `Quay lại ${pageLabel(prev)}`;
    back.classList.remove('hidden');
    $('myCoursesBackBtn').addEventListener('click', () => back.classList.add('hidden'), { once: true });
  }
  // Mục "Tài liệu học tập" / "Bài tập của tôi" trên thanh bên: trang chung mọi lớp
  if (!spaceId && showLearnerHub(params.get('view'), { notify: showError })) return;
  if (spaceId) showCourse(spaceId);
  else showList();
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', init);
} else {
  init();
}
document.addEventListener('DOMContentLoaded', init);
