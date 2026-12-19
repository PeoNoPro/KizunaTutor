/**
 * KizunaTutor - Quản lý Yêu cầu kết nối dành cho Gia sư (tutor-connections.js)
 * Phân hệ Gia sư - Sử dụng layout Stitch Tutor Dashboard
 */

import { API, ApiError } from '/js/api.js';
import { prefillMeetingLink } from '/js/tutor-default-meeting-link.js';
import { contactHtml, avatarHtml } from '/js/contact-card.js';
import { mountTutorLayout, setTutorIdentity } from '/components/tutor-layout/tutor-layout.js';
// Sắp xếp theo từng nhóm: chờ phản hồi (hạn phản hồi gần nhất) → đã xác nhận (buổi gần nhất) → lịch sử (mới nhất)
import { sortTrials, sortDirect, expireOverdueTrials, expireOverdueDirect, trialDeadline, directDeadline, classCreateDeadline, responseDeadlineHtml, CLASS_CREATE_HOURS } from '/js/request-sorting.js';

const $ = (id) => document.getElementById(id);

let bookingsList = [];
let currentFilter = 'ALL';
let activeBooking = null;
let activeCompleteBooking = null;
// Lớp đang học (ACTIVE/PAUSED) của gia sư theo học viên — từ FE-06 GET /api/classrooms — để biết đã tạo lớp chưa
let openClassByLearner = new Map();
// Mọi lớp (kể cả đã đóng): kết nối đã từng có lớp thì backend không tự hủy, hạn 24h tạo lớp không còn áp dụng
let allClassrooms = [];

function setVisible(el, visible) {
  if (!el) return;
  el.classList.toggle('hidden', !visible);
}

// ---------------------------------------------------------------- Phân trang (7 mục mỗi trang)
const PAGE_SIZE = 7;
let bookingsPage = 0;
let directPage = 0;

/** Cắt danh sách theo trang; trả về { items, page } với page đã được giới hạn trong khoảng hợp lệ. */
function pageSlice(list, page) {
  const totalPages = Math.max(1, Math.ceil(list.length / PAGE_SIZE));
  const p = Math.min(Math.max(0, page), totalPages - 1);
  return { items: list.slice(p * PAGE_SIZE, (p + 1) * PAGE_SIZE), page: p };
}

/** Vẽ thanh phân trang: « ‹ 1 2 3 … › » kèm "Hiển thị 1–7 / 20". Ẩn nếu chỉ có 1 trang. */
function renderPager(containerId, total, page, onChange) {
  const el = $(containerId);
  if (!el) return;
  const totalPages = Math.ceil(total / PAGE_SIZE);
  if (totalPages <= 1) {
    el.classList.add('hidden');
    el.innerHTML = '';
    return;
  }
  el.classList.remove('hidden');

  const pages = [];
  for (let i = 0; i < totalPages; i++) {
    if (i === 0 || i === totalPages - 1 || Math.abs(i - page) <= 1) pages.push(i);
    else if (pages[pages.length - 1] !== '…') pages.push('…');
  }
  const btnBase = 'min-w-9 h-9 px-2.5 rounded-xl text-label-md font-semibold inline-flex items-center justify-center transition-all';
  const idle = 'border border-outline-variant/40 bg-surface-container-lowest text-on-surface hover:bg-surface-container';
  const from = page * PAGE_SIZE + 1;
  const to = Math.min(total, (page + 1) * PAGE_SIZE);

  el.innerHTML = `
    <div class="flex flex-col sm:flex-row items-center justify-between gap-3 pt-2">
      <p class="text-body-sm text-on-surface-variant">Hiển thị <strong class="text-on-surface">${from}–${to}</strong> / ${total} yêu cầu</p>
      <nav class="flex items-center gap-1.5" aria-label="Phân trang">
        <button type="button" data-page="${page - 1}" ${page === 0 ? 'disabled' : ''}
          class="${btnBase} ${idle} disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer" aria-label="Trang trước">
          <span class="material-symbols-outlined text-[18px]">chevron_left</span>
        </button>
        ${pages.map(p => p === '…'
          ? `<span class="px-1 text-body-sm text-on-surface-variant">…</span>`
          : `<button type="button" data-page="${p}" ${p === page ? 'aria-current="page"' : ''}
              class="${btnBase} cursor-pointer ${p === page ? 'bg-primary text-on-primary shadow-xs' : idle}">${p + 1}</button>`).join('')}
        <button type="button" data-page="${page + 1}" ${page >= totalPages - 1 ? 'disabled' : ''}
          class="${btnBase} ${idle} disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer" aria-label="Trang sau">
          <span class="material-symbols-outlined text-[18px]">chevron_right</span>
        </button>
      </nav>
    </div>`;
  el.querySelectorAll('button[data-page]').forEach(btn => btn.addEventListener('click', () => {
    if (btn.disabled) return;
    onChange(Number(btn.dataset.page));
  }));
}

function scrollToList(listId) {
  const el = $(listId);
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' });
}

/** " • 8 buổi (17/11 – 11/12/2026)" cho yêu cầu kết nối có buổi cụ thể; rỗng với yêu cầu cũ. */
function courseRangeText(r) {
  if (!r || !r.totalSessions || !r.startDate || !r.endDate) return '';
  const [, sm, sd] = String(r.startDate).split('-');
  const [ey, em, ed] = String(r.endDate).split('-');
  return ` • ${r.totalSessions} buổi (${sd}/${sm} – ${ed}/${em}/${ey})`;
}

function escapeHtml(text) {
  const div = document.createElement('div');
  div.textContent = text == null ? '' : String(text);
  return div.innerHTML;
}

function formatBookingTime(startTimeStr, durationMinutes = 50) {
  if (!startTimeStr) return 'Chưa định dạng';
  const start = new Date(startTimeStr);
  if (Number.isNaN(start.getTime())) return 'Chưa định dạng';

  const end = new Date(start.getTime() + durationMinutes * 60 * 1000);
  const pad = (n) => String(n).padStart(2, '0');
  const DAYS = ['Chủ nhật', 'Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy'];

  const startTime = `${pad(start.getHours())}:${pad(start.getMinutes())}`;
  const endTime = `${pad(end.getHours())}:${pad(end.getMinutes())}`;
  const dayName = DAYS[start.getDay()];
  const dateStr = `${pad(start.getDate())}/${pad(start.getMonth() + 1)}/${start.getFullYear()}`;

  return `${dayName}, ${dateStr} • ${startTime} - ${endTime}`;
}

function showToast(message, type = 'success') {
  const toast = $('toastNotification');
  const msgEl = $('toastMsg');
  const iconEl = $('toastIcon');
  if (!toast || !msgEl || !iconEl) return;

  msgEl.textContent = message;
  if (type === 'error') {
    toast.className = 'fixed bottom-6 right-6 z-50 max-w-sm px-4 py-3 rounded-xl shadow-lg text-body-sm font-semibold flex items-center gap-2 transition-all bg-error text-on-error';
    iconEl.textContent = 'error';
  } else {
    toast.className = 'fixed bottom-6 right-6 z-50 max-w-sm px-4 py-3 rounded-xl shadow-lg text-body-sm font-semibold flex items-center gap-2 transition-all bg-[#0F2545] text-white';
    iconEl.textContent = 'check_circle';
  }

  toast.classList.remove('hidden');
  clearTimeout(toast.__timer);
  toast.__timer = setTimeout(() => {
    toast.classList.add('hidden');
  }, 3500);
}

/**
 * Cập nhật số liệu thống kê trên các thẻ KPI và nhãn của từng Tab
 */
// Trạng thái từ backend: từ chối = DECLINED (giữ REJECTED cho dữ liệu cũ), dời lịch = RESCHEDULED, quá hạn = EXPIRED
const CONFIRMED_STATUSES = ['CONFIRMED', 'RESCHEDULED'];

function updateCounts() {
  const total = bookingsList.length;
  const pending = bookingsList.filter(b => b.bookingStatus === 'PENDING').length;
  const confirmed = bookingsList.filter(b => CONFIRMED_STATUSES.includes(b.bookingStatus)).length;
  const cancelled = bookingsList.filter(b => b.bookingStatus === 'CANCELLED').length;

  if ($('typeCountTrial')) {
    $('typeCountTrial').textContent = pending;
    $('typeCountTrial').title = `${pending} yêu cầu học thử đang chờ bạn phản hồi`;
    $('typeCountTrial').classList.toggle('hidden', pending === 0);
  }

  syncToolbar('trial', { ALL: total, PENDING: pending, CONFIRMED: confirmed, CANCELLED: cancelled }, bookingsList);
}

// ---------------------------------------------------------------- Thanh tìm kiếm + lọc (tên học viên, trạng thái, môn học)
// Bỏ dấu để gõ "huong" vẫn tìm ra "Hương"
const normalizeText = (s) => String(s || '').normalize('NFD').replace(/[̀-ͯ]/g, '')
  .replace(/đ/g, 'd').replace(/Đ/g, 'D').toLowerCase().trim();

function hasSearchFilter(prefix) {
  return Boolean(normalizeText($(prefix + 'Search')?.value) || $(prefix + 'Subject')?.value);
}

function matchesSearch(item, prefix) {
  const q = normalizeText($(prefix + 'Search')?.value);
  const subject = $(prefix + 'Subject')?.value || '';
  return (!q || normalizeText(item.partnerName).includes(q)) && (!subject || item.learningGoals === subject);
}

/** Ghi số đếm vào từng lựa chọn trạng thái và nạp danh sách môn học (giữ môn đang chọn nếu còn). */
// Tất cả môn của hệ thống (tên như trang hồ sơ, backend PriceLevel), thứ tự như ô Mục tiêu học ở trang tìm gia sư
const SUBJECT_LABELS = ['Giao tiếp (Kaiwa)', 'JLPT N5', 'JLPT N4', 'JLPT N3', 'JLPT N2', 'JLPT N1',
  'Tiếng Nhật thương mại', 'Luyện thi EJU'];

/**
 * Ghi số đếm vào từng lựa chọn trạng thái và nạp ô lọc thứ hai (giữ lựa chọn đang chọn nếu còn).
 * Kết nối trực tiếp: luôn đủ mọi môn của hệ thống. Học thử: mục tiêu học viên tự ghi.
 */
function syncToolbar(prefix, counts, items) {
  $(prefix + 'Status')?.querySelectorAll('option').forEach(o => {
    o.textContent = `${o.dataset.label} (${counts[o.value] ?? 0})`;
  });
  const subjectEl = $(prefix + 'Subject');
  if (!subjectEl) return;
  const present = new Set(items.map(i => i.learningGoals).filter(Boolean));
  const subjects = prefix === 'direct'
    ? SUBJECT_LABELS
    : [...present].sort((a, b) => a.localeCompare(b, 'vi'));
  const current = subjectEl.value;
  subjectEl.innerHTML = `<option value="">${prefix === 'direct' ? 'Tất cả môn học' : 'Tất cả mục tiêu'}</option>`
    + subjects.map(s => `<option value="${escapeHtml(s)}">${escapeHtml(s)}</option>`).join('');
  subjectEl.value = subjects.includes(current) ? current : '';
}

function bindToolbar(prefix, onChange) {
  $(prefix + 'Status')?.addEventListener('change', (e) => onChange(e.target.value));
  $(prefix + 'Subject')?.addEventListener('change', () => onChange());
  $(prefix + 'Search')?.addEventListener('input', () => onChange());
}

/**
 * Hiển thị danh sách thẻ yêu cầu kết nối
 */
function renderBookings() {
  const listEl = $('bookingsList');
  const emptyEl = $('emptyState');
  if (!listEl || !emptyEl) return;

  let filtered = bookingsList;
  if (currentFilter === 'PENDING') {
    filtered = bookingsList.filter(b => b.bookingStatus === 'PENDING');
  } else if (currentFilter === 'CONFIRMED') {
    filtered = bookingsList.filter(b => CONFIRMED_STATUSES.includes(b.bookingStatus));
  } else if (currentFilter === 'CANCELLED') {
    filtered = bookingsList.filter(b => b.bookingStatus === 'CANCELLED');
  }
  filtered = filtered.filter(b => matchesSearch(b, 'trial'));

  if (filtered.length === 0) {
    setVisible(listEl, false);
    setVisible(emptyEl, true);
    renderPager('bookingsPager', 0, 0, () => {});
    const msgEl = $('emptyMessage');
    if (msgEl) {
      if (hasSearchFilter('trial')) {
        msgEl.textContent = 'Không có học viên nào khớp với tìm kiếm.';
      } else if (currentFilter === 'PENDING') {
        msgEl.textContent = 'Bạn không có yêu cầu học thử nào đang chờ phản hồi.';
      } else if (currentFilter === 'CONFIRMED') {
        msgEl.textContent = 'Chưa có buổi học thử nào được xác nhận.';
      } else {
        msgEl.textContent = 'Chưa có yêu cầu nào trong danh mục này.';
      }
    }
    return;
  }

  setVisible(emptyEl, false);
  setVisible(listEl, true);

  const paged = pageSlice(filtered, bookingsPage);
  bookingsPage = paged.page;
  renderPager('bookingsPager', filtered.length, bookingsPage, (p) => {
    bookingsPage = p;
    renderBookings();
    scrollToList('bookingsList');
  });

  listEl.innerHTML = paged.items.map(item => {
    const isPending = item.bookingStatus === 'PENDING';
    const isConfirmed = CONFIRMED_STATUSES.includes(item.bookingStatus);
    const isRescheduled = item.bookingStatus === 'RESCHEDULED';
    const isRejected = item.bookingStatus === 'REJECTED' || item.bookingStatus === 'DECLINED';
    const isCancelled = item.bookingStatus === 'CANCELLED';
    const isCompleted = item.bookingStatus === 'COMPLETED';
    const isExpired = item.bookingStatus === 'EXPIRED';

    const partnerName = escapeHtml(item.partnerName || 'Học viên');
    const timeFormatted = formatBookingTime(item.scheduledStartTime, item.durationMinutes);
    const isOnline = item.learningMode === 'ONLINE';

    // Badge trạng thái
    let badgeHtml = '';
    if (isPending) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-amber-100 text-amber-800 flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">hourglass_top</span>Chờ phản hồi</span>`;
    } else if (isRescheduled) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-emerald-100 text-emerald-800 flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">event_repeat</span>Đã dời lịch</span>`;
    } else if (isConfirmed) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-emerald-100 text-emerald-800 flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">check_circle</span>Đã xác nhận</span>`;
    } else if (isRejected) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-error-container text-error flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">cancel</span>Đã từ chối</span>`;
    } else if (isCancelled) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-surface-container text-on-surface-variant flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">close</span>Đã hủy</span>`;
    } else if (isExpired) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-surface-container text-on-surface-variant flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">timer_off</span>Đã quá hạn</span>`;
    } else if (isCompleted) {
      badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-primary-fixed text-primary flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">task_alt</span>Đã hoàn thành</span>`;
    }
    // Học viên đề xuất giờ ngoài lịch rảnh của gia sư
    if (item.offSchedule) {
      badgeHtml = `<span class="flex flex-wrap items-center gap-1.5">${badgeHtml}<span class="px-2.5 py-1 rounded-full text-xs font-bold bg-amber-50 text-amber-800 border border-amber-200 flex items-center gap-1" title="Giờ này nằm ngoài lịch rảnh bạn đã khai báo"><span class="material-symbols-outlined text-[14px]">edit_calendar</span>Ngoài lịch rảnh</span></span>`;
    }

    // Các nút hành động
    let actionsHtml = '';
    if (isPending) {
      actionsHtml = `
        <div class="flex flex-wrap items-center gap-2 pt-3 border-t border-outline-variant/40">
          <button type="button" class="btn-open-accept px-4 py-2 rounded-xl bg-primary hover:bg-primary-container text-on-primary text-label-md font-semibold inline-flex items-center gap-1.5 shadow-sm transition-all" data-id="${item.bookingId}">
            <span class="material-symbols-outlined text-[18px]">check_circle</span>
            <span>Chấp nhận</span>
          </button>
          <button type="button" class="btn-open-decline px-4 py-2 rounded-xl bg-surface-container hover:bg-error-container hover:text-error text-on-surface text-label-md font-semibold inline-flex items-center gap-1.5 transition-all" data-id="${item.bookingId}">
            <span class="material-symbols-outlined text-[18px]">cancel</span>
            <span>Từ chối</span>
          </button>
          <span class="ml-auto">${responseDeadlineHtml(trialDeadline(item))}</span>
        </div>
      `;
    } else if (isConfirmed) {
      const sTime = item.scheduledStartTime ? new Date(item.scheduledStartTime) : null;
      const eTime = item.scheduledEndTime
        ? new Date(item.scheduledEndTime)
        : (sTime ? new Date(sTime.getTime() + (item.durationMinutes || 60) * 60000) : null);
      const isEnded = eTime ? (Date.now() >= eTime.getTime()) : true;
      const padNum = (n) => String(n).padStart(2, '0');
      const endTimeStr = eTime ? `${padNum(eTime.getHours())}:${padNum(eTime.getMinutes())}` : '';

      actionsHtml = `
        <div class="flex flex-wrap items-center justify-between gap-3 bg-emerald-50/50 p-3 rounded-xl">
          ${item.meetingLink ? `
            <div class="flex items-center gap-2 min-w-0">
              <span class="material-symbols-outlined text-emerald-700 text-[20px] shrink-0">video_camera_front</span>
              <div class="min-w-0">
                <p class="text-caption text-emerald-800 font-bold">Phòng học Google Meet đã sẵn sàng:</p>
                <a href="${item.meetingLink}" target="_blank" rel="noopener noreferrer" class="text-body-sm text-emerald-700 hover:text-emerald-900 font-medium underline truncate block">
                  ${escapeHtml(item.meetingLink)}
                </a>
              </div>
            </div>
          ` : `
            <div class="flex items-center gap-2 text-body-sm text-emerald-800 font-medium">
              <span class="material-symbols-outlined text-emerald-700 text-[20px] shrink-0">verified</span>
              <span>Buổi học thử đã được xác nhận.</span>
            </div>
          `}
          <div class="flex items-center gap-2 shrink-0">
            ${item.meetingLink ? `
              <button type="button" class="btn-copy-link px-3 py-1.5 rounded-lg bg-white border border-emerald-300 text-emerald-800 hover:bg-emerald-100 text-label-sm font-semibold inline-flex items-center gap-1 transition-all" data-link="${escapeHtml(item.meetingLink)}">
                <span class="material-symbols-outlined text-[16px]">content_copy</span>
                <span>Sao chép</span>
              </button>
              <a href="${item.meetingLink}" target="_blank" rel="noopener noreferrer" class="px-4 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-800 text-white text-label-sm font-semibold inline-flex items-center gap-1 shadow-xs transition-all no-underline">
                <span class="material-symbols-outlined text-[16px]">open_in_new</span>
                <span>Vào lớp</span>
              </a>
            ` : ''}
            ${isEnded ? `
              <button type="button" class="btn-complete-booking px-3.5 py-1.5 rounded-lg bg-primary hover:bg-primary-container text-on-primary text-label-sm font-semibold inline-flex items-center gap-1 transition-all cursor-pointer" data-id="${item.bookingId}" data-ended="true" title="Xác nhận hoàn thành buổi học thử">
                <span class="material-symbols-outlined text-[16px]">task_alt</span>
                <span>Hoàn thành</span>
              </button>
            ` : `
              <button type="button" class="btn-complete-booking px-3.5 py-1.5 rounded-lg bg-slate-100 border border-slate-300 text-slate-400 text-label-sm font-semibold inline-flex items-center gap-1 transition-all cursor-not-allowed opacity-80" data-id="${item.bookingId}" data-ended="false" data-endtime="${endTimeStr}" title="Chỉ có thể xác nhận sau khi kết thúc buổi học lúc ${endTimeStr}">
                <span class="material-symbols-outlined text-[16px]">schedule</span>
                <span>Chưa kết thúc (${endTimeStr})</span>
              </button>
            `}
          </div>
        </div>
      `;
    } else if (isCompleted) {
      const createClassUrl = `/tutor/classrooms?taoLop=1&learnerId=${encodeURIComponent(item.learnerId || '')}`;
      const openClass = item.officialArrangementAgreed ? openClassByLearner.get(String(item.learnerId)) : null;
      actionsHtml = openClass ? `
        <div class="flex flex-wrap items-center justify-between gap-3 bg-emerald-50/50 p-3 rounded-xl">
          <div class="flex items-center gap-2 text-body-sm text-emerald-900 font-medium min-w-0">
            <span class="material-symbols-outlined text-emerald-700 text-[20px] shrink-0">school</span>
            <span class="min-w-0 [overflow-wrap:anywhere]">Đã tạo lớp học <strong>${escapeHtml(openClass.title || '')}</strong> với học viên này.</span>
          </div>
          <div class="flex items-center gap-2 shrink-0">
            <a href="/tutor/classrooms?space=${encodeURIComponent(openClass.spaceId)}" class="px-4 py-2 rounded-xl bg-primary hover:bg-primary-container text-on-primary text-label-md font-semibold inline-flex items-center gap-1.5 shadow-sm transition-all no-underline">
              <span class="material-symbols-outlined text-[18px]">arrow_forward</span>
              <span>Vào lớp học</span>
            </a>
          </div>
        </div>
      ` : item.officialArrangementAgreed ? `
        <div class="flex flex-wrap items-center justify-between gap-3 bg-emerald-50/50 p-3 rounded-xl">
          <div class="flex items-center gap-2 text-body-sm text-emerald-900 font-medium">
            <span class="material-symbols-outlined text-emerald-700 text-[20px] shrink-0">handshake</span>
            <span>Bạn đã đồng ý kết nối với học viên này. Hãy tạo lớp học và xếp lịch học hằng tuần.</span>
          </div>
          <div class="flex items-center gap-2 shrink-0">
            <a href="${createClassUrl}" class="px-4 py-2 rounded-xl bg-primary hover:bg-primary-container text-on-primary text-label-md font-semibold inline-flex items-center gap-1.5 shadow-sm transition-all no-underline">
              <span class="material-symbols-outlined text-[18px]">add_circle</span>
              <span>Tạo lớp học</span>
            </a>
          </div>
          <p class="w-full text-caption text-on-surface-variant">Đang thỏa thuận lịch học chính thức với học viên? Hãy tạm tắt khung giờ đó trong <a href="/tutor/schedule" class="text-primary font-semibold hover:underline">Lịch rảnh</a> để người khác không đặt mất trước khi bạn tạo lớp.</p>
        </div>
      ` : `
        <div class="flex flex-wrap items-center justify-between gap-3 bg-sky-50/50 p-3 rounded-xl">
          <div class="flex items-center gap-2 text-body-sm text-sky-900 font-medium">
            <span class="material-symbols-outlined text-sky-700 text-[20px] shrink-0">task_alt</span>
            <span>Buổi học thử đã hoàn thành. Nếu học viên muốn học tiếp, bạn sẽ nhận được yêu cầu kết nối ở tab Kết nối trực tiếp.</span>
          </div>
        </div>
      `;
    } else if (isRejected) {
      actionsHtml = `
        <div class="pt-2 text-caption text-error flex items-center gap-1">
          <span class="material-symbols-outlined text-[16px]">info</span>
          <span>Yêu cầu học thử này đã được từ chối.</span>
        </div>
      `;
    } else if (isExpired) {
      actionsHtml = `
        <div class="pt-2 text-caption text-on-surface-variant flex items-center gap-1">
          <span class="material-symbols-outlined text-[16px]">info</span>
          <span>Yêu cầu học thử này đã quá hạn phản hồi.</span>
        </div>
      `;
    }

    return `
      <div class="bg-surface-container-lowest rounded-2xl p-5 sm:p-6 shadow-sm border border-outline-variant/40 hover:border-primary/40 transition-all space-y-4">
        <!-- Hàng đầu: Thông tin học viên + Trạng thái -->
        <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div class="flex items-center gap-3">
            ${avatarHtml(item.partnerAvatarUrl, item.partnerName)}
            <div>
              <div class="flex items-center gap-2">
                <h2 class="text-title-md font-bold text-on-surface">${partnerName}</h2>
                <span class="px-2 py-0.5 rounded text-[11px] font-bold bg-primary-fixed text-primary">Học viên</span>
              </div>
              <p class="text-caption text-on-surface-variant mt-0.5">${item.durationMinutes || 50} phút • Học thử miễn phí 0đ</p>
            </div>
          </div>
          <div class="self-start sm:self-center">
            ${badgeHtml}
          </div>
        </div>

        <!-- Khối chi tiết lịch hẹn -->
        <div class="grid grid-cols-1 md:grid-cols-2 gap-3 p-3.5 rounded-xl bg-surface-container-low text-body-sm">
          <div class="flex items-center gap-2 text-on-surface font-medium">
            <span class="material-symbols-outlined text-[20px] text-primary shrink-0">calendar_today</span>
            <span>${timeFormatted}</span>
          </div>
          <div class="flex items-center gap-2 text-on-surface-variant">
            <span class="material-symbols-outlined text-[20px] text-primary shrink-0">${isOnline ? 'laptop_chromebook' : 'pin_drop'}</span>
            <span>${isOnline ? 'Trực tuyến (Google Meet)' : `Trực tiếp tại ${escapeHtml(item.locationDetails || 'địa chỉ hẹn')}`}</span>
          </div>

          ${item.currentLevel ? `
            <div class="flex items-center gap-2 text-on-surface-variant">
              <span class="material-symbols-outlined text-[20px] text-amber-700 shrink-0">school</span>
              <span>Trình độ hiện tại: <strong class="text-on-surface font-semibold">${escapeHtml(item.currentLevel)}</strong></span>
            </div>
          ` : ''}

          ${item.learningGoals ? `
            <div class="flex items-center gap-2 text-on-surface-variant">
              <span class="material-symbols-outlined text-[20px] text-primary shrink-0">flag</span>
              <span>Mục tiêu: <span class="text-on-surface font-medium">${escapeHtml(item.learningGoals)}</span></span>
            </div>
          ` : ''}
        </div>

        <!-- Lời nhắn ban đầu của học viên -->
        ${(item.initialMessage && item.initialMessage.trim()) ? `
          <div class="text-body-sm text-on-surface-variant border-l-2 border-primary/40 pl-3 italic">
            "${escapeHtml(item.initialMessage)}"
          </div>
        ` : ''}

        <!-- Hàng nút hành động -->
        ${contactHtml(item, 'Liên hệ học viên')}
        ${actionsHtml}
      </div>
    `;
  }).join('');

  bindCardActionEvents();
}

/**
 * Gắn sự kiện cho các nút trên từng thẻ yêu cầu
 */
function bindCardActionEvents() {
  // Nút mở modal Chấp nhận
  document.querySelectorAll('.btn-open-accept').forEach(btn => {
    btn.addEventListener('click', () => {
      const id = btn.dataset.id;
      const booking = bookingsList.find(b => String(b.bookingId) === String(id));
      if (!booking) return;
      openAcceptModal(booking);
    });
  });

  // Nút mở modal Từ chối
  document.querySelectorAll('.btn-open-decline').forEach(btn => {
    btn.addEventListener('click', () => {
      const id = btn.dataset.id;
      const booking = bookingsList.find(b => String(b.bookingId) === String(id));
      if (!booking) return;
      openDeclineModal(booking);
    });
  });

  // Nút sao chép link Google Meet
  document.querySelectorAll('.btn-copy-link').forEach(btn => {
    btn.addEventListener('click', async () => {
      const link = btn.dataset.link;
      if (!link) return;
      try {
        await navigator.clipboard.writeText(link);
        showToast('Đã sao chép link Google Meet vào bộ nhớ tạm!');
      } catch (e) {
        showToast('Không thể sao chép link', 'error');
      }
    });
  });

  // Nút xác nhận hoàn thành buổi học
  document.querySelectorAll('.btn-complete-booking').forEach(btn => {
    btn.addEventListener('click', () => {
      const id = btn.dataset.id;
      if (!id) return;
      if (btn.dataset.ended === 'false') {
        const endTimeStr = btn.dataset.endtime || 'kết thúc';
        showToast(`Buổi học chưa kết thúc. Bạn chỉ có thể xác nhận hoàn thành sau ${endTimeStr}.`, 'error');
        return;
      }
      const booking = bookingsList.find(b => String(b.bookingId) === String(id));
      if (!booking) return;
      openCompleteModal(booking);
    });
  });
}

/**
 * Mở modal Chấp nhận
 */
function openAcceptModal(booking) {
  activeBooking = booking;
  $('acceptStudentName').textContent = booking.partnerName || 'Học viên';
  $('acceptTimeStr').textContent = formatBookingTime(booking.scheduledStartTime, booking.durationMinutes);

  const meetInput = $('acceptMeetingLink');
  meetInput.value = booking.meetingLink || '';
  prefillMeetingLink(meetInput); // FE-02: buổi chưa có link → điền sẵn link phòng học mặc định
  meetInput.classList.remove('has-error');
  $('acceptMeetingLinkError').classList.add('hidden');
  $('acceptNote').value = '';

  $('modalAcceptBooking').classList.remove('hidden');
  meetInput.focus();
}

/**
 * Mở modal Từ chối
 */
function openDeclineModal(booking) {
  activeBooking = booking;
  $('declineStudentName').textContent = booking.partnerName || 'Học viên';
  $('declineTimeStr').textContent = formatBookingTime(booking.scheduledStartTime, booking.durationMinutes);

  $('declineReasonSelect').value = 'Trùng lịch với ca dạy hoặc công việc khác';
  $('declineCustomReason').value = '';
  $('declineCustomReason').classList.add('hidden');

  $('modalDeclineBooking').classList.remove('hidden');
}

/**
 * Mở modal Xác nhận hoàn thành
 */
function openCompleteModal(booking) {
  activeCompleteBooking = booking;
  if ($('completeStudentName')) {
    $('completeStudentName').textContent = booking.partnerName || 'Học viên';
  }
  if ($('completeTimeStr')) {
    $('completeTimeStr').textContent = formatBookingTime(booking.scheduledStartTime, booking.durationMinutes);
  }
  $('modalConfirmComplete')?.classList.remove('hidden');
}

/**
 * Đóng tất cả modal
 */
function closeModals() {
  $('modalAcceptBooking')?.classList.add('hidden');
  $('modalDeclineBooking')?.classList.add('hidden');
  $('modalConfirmComplete')?.classList.add('hidden');
  $('modalDirectRespond')?.classList.add('hidden');
  activeBooking = null;
  activeCompleteBooking = null;
  activeDirect = null;
  directAction = null;
}

// ====================================================================
// Kết nối trực tiếp (không học thử): học viên chọn ca hằng tuần, gia sư đồng ý / từ chối
// ====================================================================
let directRequests = [];
let directFilter = 'ALL';
let activeDirect = null;
let directAction = null; // 'ACCEPT' | 'RESCHEDULE' | 'DECLINE'
let directLoaded = false;


function slotText(s) {
  // Yêu cầu chưa có độ dài ca: gia sư chốt khi tạo lớp học
  return s.endTime
    ? `${s.dayName} ${s.startTime}–${s.endTime} (${s.durationMinutes} phút)`
    : `${s.dayName} ${s.startTime}`;
}

function renderDirect() {
  const listEl = $('directList');
  if (!listEl || !directLoaded) return;

  const pending = directRequests.filter(r => r.status === 'PENDING').length;
  const badge = $('directPendingBadge');
  if (badge) {
    badge.textContent = pending;
    badge.title = `${pending} yêu cầu kết nối đang chờ bạn phản hồi`;
    badge.classList.toggle('hidden', pending === 0);
  }
  // Số đếm từng trạng thái trong ô lọc (cùng kiểu với Học thử)
  const countOf = (pred) => directRequests.filter(pred).length;
  syncToolbar('direct', {
    ALL: directRequests.length,
    PENDING: pending,
    ACCEPTED: countOf(r => r.status === 'ACCEPTED'),
    COMPLETED: countOf(r => r.status === 'COMPLETED'),
    CANCELLED: countOf(r => r.status === 'CANCELLED')
  }, directRequests);

  const filtered = directRequests.filter(r =>
    (directFilter === 'ALL' || r.status === directFilter)
    && matchesSearch(r, 'direct'));
  const paged = pageSlice(filtered, directPage);
  directPage = paged.page;
  renderPager('directPager', filtered.length, directPage, (p) => {
    directPage = p;
    renderDirect();
    scrollToList('directList');
  });

  if (!filtered.length) {
    const emptyText = hasSearchFilter('direct') ? 'Không có học viên nào khớp với tìm kiếm.'
      : directFilter === 'PENDING'
      ? 'Chưa có yêu cầu kết nối nào đang chờ bạn phản hồi.'
      : directFilter === 'ACCEPTED' ? 'Bạn chưa đồng ý kết nối trực tiếp với học viên nào.'
      : directFilter === 'ALL' ? 'Chưa có yêu cầu kết nối nào.' : 'Chưa có yêu cầu nào trong mục này.';
    listEl.innerHTML = `
      <div class="bg-surface-container-lowest rounded-2xl p-6 text-center shadow-sm border border-outline-variant/30 text-body-sm text-on-surface-variant">
        ${emptyText}
      </div>`;
    return;
  }

  listEl.innerHTML = paged.items.map(r => {
    const name = escapeHtml(r.partnerName || 'Học viên');
    // Badge cùng kiểu với card học thử: màu + icon theo trạng thái
    const badge = {
      PENDING: ['bg-amber-100 text-amber-800', 'hourglass_top'],
      ACCEPTED: ['bg-emerald-100 text-emerald-800', 'check_circle'],
      DECLINED: ['bg-error-container text-error', 'cancel'],
      RESCHEDULE_REQUESTED: ['bg-amber-100 text-amber-800', 'edit_calendar'],
      CANCELLED: ['bg-surface-container text-on-surface-variant', 'close'],
      COMPLETED: ['bg-surface-container text-on-surface-variant', 'task_alt'],
      EXPIRED: ['bg-surface-container text-on-surface-variant', 'timer_off']
    }[r.status] || ['bg-surface-container text-on-surface-variant', 'info'];
    const badgeHtml = `<span class="px-2.5 py-1 rounded-full text-xs font-bold ${badge[0]} flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">${badge[1]}</span>${escapeHtml(r.statusLabel || '')}</span>`;
    const slotsText = (r.slots || []).map(slotText).join(', ');
    const isOffline = r.learningMode === 'OFFLINE';
    const reason = r.responseMessage ? ` Lý do: "${escapeHtml(r.responseMessage)}".` : '';
    // Dòng trạng thái của yêu cầu đã đóng: cùng kiểu với card học thử đã từ chối / quá hạn
    const closedLine = (cls, text) => `
        <div class="pt-2 text-caption ${cls} flex items-center gap-1">
          <span class="material-symbols-outlined text-[16px] shrink-0">info</span>
          <span class="[overflow-wrap:anywhere]">${text}</span>
        </div>`;

    let actionsHtml = '';
    if (r.status === 'PENDING') {
      actionsHtml = `
        <div class="flex flex-wrap items-center gap-2 pt-3 border-t border-outline-variant/40">
          ${r.slotBlocked
            // Ca trùng lịch đã nhận: chưa đồng ý được (backend cũng chặn), chỉ còn đề nghị đổi giờ hoặc từ chối
            ? `<button type="button" disabled aria-disabled="true" class="px-4 py-2 rounded-xl bg-surface-container text-on-surface-variant opacity-60 cursor-not-allowed text-label-md font-semibold inline-flex items-center gap-1.5"
                title="Ca trùng lịch của bạn nên chưa thể đồng ý. Hãy đề nghị đổi giờ hoặc từ chối.">
                <span class="material-symbols-outlined text-[18px]">handshake</span><span>Đồng ý kết nối</span>
              </button>`
            : `<button type="button" class="btn-direct-accept px-4 py-2 rounded-xl bg-primary hover:bg-primary-container text-on-primary text-label-md font-semibold inline-flex items-center gap-1.5 shadow-sm transition-all" data-id="${r.requestId}">
                <span class="material-symbols-outlined text-[18px]">handshake</span><span>Đồng ý kết nối</span>
              </button>`}
          <button type="button" class="btn-direct-reschedule px-4 py-2 rounded-xl bg-surface-container hover:bg-amber-100 hover:text-amber-800 text-on-surface text-label-md font-semibold inline-flex items-center gap-1.5 transition-all" data-id="${r.requestId}">
            <span class="material-symbols-outlined text-[18px]">edit_calendar</span><span>Đề nghị đổi giờ</span>
          </button>
          <button type="button" class="btn-direct-decline px-4 py-2 rounded-xl bg-surface-container hover:bg-error-container hover:text-error text-on-surface text-label-md font-semibold inline-flex items-center gap-1.5 transition-all" data-id="${r.requestId}">
            <span class="material-symbols-outlined text-[18px]">cancel</span><span>Từ chối</span>
          </button>
          <span class="ml-auto">${responseDeadlineHtml(directDeadline(r))}</span>
        </div>`;
    } else if (r.status === 'ACCEPTED') {
      const openClass = openClassByLearner.get(String(r.learnerId));
      // Cùng điều kiện với backend findAcceptedDirectWithoutClassBefore: có lớp tạo sau lúc đồng ý → không còn hạn tạo lớp
      const acceptedAt = Date.parse(r.respondedAt || r.createdAt || '');
      // Lớp gần nhất đã đóng / kết thúc của kết nối này (backend trả lớp mới nhất trước hay không cũng được: sắp lại)
      const lastClass = openClass ? null : allClassrooms
        .filter(c => String(c.learnerId) === String(r.learnerId) && Date.parse(c.createdAt || '') >= acceptedAt)
        .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt))[0];
      const hadClass = !!lastClass;
      const lastTitle = lastClass ? `<strong>${escapeHtml(lastClass.title || '')}</strong>` : '';
      const lastClassText = !lastClass ? ''
        : lastClass.status === 'COMPLETED'
          ? `Khóa học ${lastTitle} đã kết thúc. Bạn có thể tạo lớp học mới khi hai bên thống nhất.`
          : `Lớp ${lastTitle} đã đóng${lastClass.statusNote ? `. Lý do: "${escapeHtml(lastClass.statusNote)}"` : ''}. Học viên vẫn giữ kết nối để học tiếp, hãy liên hệ và tạo lại lớp phù hợp.`;
      actionsHtml = `
        <div class="flex flex-wrap items-center justify-between gap-3 bg-emerald-50/50 p-3 rounded-xl">
          <div class="flex items-center gap-2 text-body-sm text-emerald-900 font-medium min-w-0">
            <span class="material-symbols-outlined text-emerald-700 text-[20px] shrink-0">${openClass ? 'school' : 'handshake'}</span>
            <span class="min-w-0 [overflow-wrap:anywhere]">${openClass
              ? `Đã tạo lớp học <strong>${escapeHtml(openClass.title || '')}</strong> với học viên này${openClass.status === 'PENDING_CONFIRM' ? ', đang chờ học viên xác nhận' : ''}.`
              : hadClass
                ? lastClassText
                : `Đã kết nối. Hãy tạo lớp học và chốt số buổi theo các ca học viên đã chọn trong ${CLASS_CREATE_HOURS} giờ, quá hạn kết nối sẽ tự hủy và các ca được trả lại.`}</span>
          </div>
          <div class="flex items-center gap-2 shrink-0 ${openClass || hadClass ? '' : 'w-full'}">
            <a href="${openClass ? `/tutor/classrooms?space=${encodeURIComponent(openClass.spaceId)}` : `/tutor/classrooms?taoLop=1&learnerId=${encodeURIComponent(r.learnerId || '')}`}" class="px-4 py-2 rounded-xl bg-primary hover:bg-primary-container text-on-primary text-label-md font-semibold inline-flex items-center gap-1.5 shadow-sm transition-all no-underline">
              <span class="material-symbols-outlined text-[18px]">${openClass ? 'arrow_forward' : 'add_circle'}</span>
              <span>${openClass ? 'Vào lớp học' : 'Tạo lớp học'}</span>
            </a>
            ${openClass || hadClass ? '' : `<span class="ml-auto">${responseDeadlineHtml(classCreateDeadline(r), Date.now(), 'tạo lớp')}</span>`}
          </div>
        </div>`;
    } else if (r.status === 'RESCHEDULE_REQUESTED') {
      actionsHtml = closedLine('text-amber-800', `Bạn đã đề nghị học viên đổi giờ.${reason} Đang chờ học viên chọn giờ khác.`);
    } else if (r.status === 'DECLINED') {
      actionsHtml = closedLine('text-error', `Yêu cầu kết nối này đã được từ chối.${reason}`);
    } else if (r.status === 'EXPIRED') {
      actionsHtml = closedLine('text-on-surface-variant', `Yêu cầu kết nối này đã quá hạn.${reason}`);
    } else if (r.status === 'COMPLETED') {
      actionsHtml = closedLine('text-on-surface-variant', 'Khóa học với học viên này đã kết thúc. Nếu học viên muốn học tiếp, bạn sẽ nhận được yêu cầu kết nối mới.');
    } else if (r.status === 'CANCELLED') {
      actionsHtml = closedLine('text-on-surface-variant', `Yêu cầu kết nối này đã đóng.${reason}`);
    }

    return `
      <div class="bg-surface-container-lowest rounded-2xl p-5 sm:p-6 shadow-sm border border-outline-variant/40 hover:border-primary/40 transition-all space-y-4">
        <!-- Hàng đầu: Thông tin học viên + Trạng thái -->
        <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div class="flex items-center gap-3">
            ${avatarHtml(r.partnerAvatarUrl, r.partnerName)}
            <div>
              <div class="flex items-center gap-2">
                <h2 class="text-title-md font-bold text-on-surface">${name}</h2>
                <span class="px-2 py-0.5 rounded text-[11px] font-bold bg-primary-fixed text-primary">Kết nối trực tiếp</span>
              </div>
              <p class="text-caption text-on-surface-variant mt-0.5">${(r.slots || []).length} ca mỗi tuần${courseRangeText(r)} • Học chính thức</p>
            </div>
          </div>
          <div class="self-start sm:self-center">
            ${badgeHtml}
          </div>
        </div>

        <!-- Khối chi tiết lịch học -->
        <div class="grid grid-cols-1 md:grid-cols-2 gap-3 p-3.5 rounded-xl bg-surface-container-low text-body-sm">
          <div class="flex items-center gap-2 text-on-surface font-medium">
            <span class="material-symbols-outlined text-[20px] text-primary shrink-0">event_repeat</span>
            <span>${escapeHtml(slotsText || 'Chưa có ca học')} • hằng tuần</span>
          </div>
          <div class="flex items-center gap-2 text-on-surface-variant">
            <span class="material-symbols-outlined text-[20px] text-primary shrink-0">${isOffline ? 'pin_drop' : 'laptop_chromebook'}</span>
            <span>${isOffline ? `Trực tiếp tại ${escapeHtml(r.locationDetails || 'địa điểm thỏa thuận')}` : 'Trực tuyến (Google Meet)'}</span>
          </div>
          ${r.currentLevel ? `
            <div class="flex items-center gap-2 text-on-surface-variant">
              <span class="material-symbols-outlined text-[20px] text-amber-700 shrink-0">school</span>
              <span>Trình độ hiện tại: <strong class="text-on-surface font-semibold">${escapeHtml(r.currentLevel)}</strong></span>
            </div>` : ''}
          ${r.learningGoals ? `
            <div class="flex items-center gap-2 text-on-surface-variant">
              <span class="material-symbols-outlined text-[20px] text-primary shrink-0">flag</span>
              <span>Môn học: <span class="text-on-surface font-medium">${escapeHtml(r.learningGoals)}</span></span>
            </div>` : ''}
        </div>

        <!-- Lời nhắn ban đầu của học viên -->
        ${(r.initialMessage && r.initialMessage.trim()) ? `
          <div class="text-body-sm text-on-surface-variant border-l-2 border-primary/40 pl-3 italic">
            "${escapeHtml(r.initialMessage)}"
          </div>` : ''}
        ${r.slotWarning ? `<div class="flex items-start gap-2 p-3 rounded-xl bg-amber-50 border border-amber-200 text-body-sm text-amber-900"><span class="material-symbols-outlined text-[18px] text-amber-600 shrink-0">warning</span><span>${escapeHtml(r.slotWarning)}</span></div>` : ''}

        <!-- Hàng nút hành động -->
        ${contactHtml(r, 'Liên hệ học viên')}
        ${actionsHtml}
      </div>`;
  }).join('');

  listEl.querySelectorAll('.btn-direct-accept').forEach(btn =>
    btn.addEventListener('click', () => openDirectRespond(btn.dataset.id, 'ACCEPT')));
  listEl.querySelectorAll('.btn-direct-reschedule').forEach(btn =>
    btn.addEventListener('click', () => openDirectRespond(btn.dataset.id, 'RESCHEDULE')));
  listEl.querySelectorAll('.btn-direct-decline').forEach(btn =>
    btn.addEventListener('click', () => openDirectRespond(btn.dataset.id, 'DECLINE')));
}

const DIRECT_ACTION_TEXT = {
  ACCEPT: {
    title: 'Đồng ý kết nối', icon: 'handshake', iconCls: 'bg-primary-fixed text-primary',
    subtitle: 'Học viên sẽ thấy số điện thoại, email của bạn. Độ dài ca và số buổi bạn chốt khi tạo lớp học.',
    label: 'Lời nhắn gửi học viên (tùy chọn)',
    placeholder: 'Ví dụ: Chào em, thầy sẽ tạo lớp và gửi tài liệu trước buổi đầu tiên.',
    btnCls: 'bg-primary hover:bg-primary-container text-on-primary', btn: 'Xác nhận đồng ý',
    done: 'Đã đồng ý kết nối. Bạn có thể tạo lớp học cho học viên.'
  },
  RESCHEDULE: {
    title: 'Đề nghị đổi giờ', icon: 'edit_calendar', iconCls: 'bg-amber-100 text-amber-800',
    subtitle: 'Học viên sẽ nhận được lý do và có thể gửi lại yêu cầu với giờ khác',
    label: 'Lý do đề nghị đổi giờ (bắt buộc)',
    placeholder: 'Ví dụ: Tối thứ hai thầy bận, em chọn tối thứ ba hoặc thứ năm giúp thầy nhé.',
    btnCls: 'bg-amber-600 hover:bg-amber-700 text-white', btn: 'Gửi đề nghị đổi giờ',
    done: 'Đã gửi đề nghị đổi giờ cho học viên.'
  },
  DECLINE: {
    title: 'Từ chối yêu cầu kết nối', icon: 'cancel', iconCls: 'bg-error-container text-error',
    subtitle: 'Học viên sẽ nhận được lý do bạn gửi',
    label: 'Lý do từ chối (bắt buộc)',
    placeholder: 'Ví dụ: Thầy hiện không nhận thêm học viên trình độ này.',
    btnCls: 'bg-error hover:opacity-90 text-on-error', btn: 'Xác nhận từ chối',
    done: 'Đã từ chối yêu cầu kết nối.'
  }
};

/** Thông tin học viên gửi kèm yêu cầu kết nối, hiện trong hộp phản hồi để gia sư đọc đủ trước khi quyết định. */
function directRequestDetailsHtml(r) {
  const row = (icon, label, value) => `
    <div class="flex items-start gap-2 text-on-surface">
      <span class="material-symbols-outlined text-[18px] text-primary shrink-0">${icon}</span>
      <span class="min-w-0 [overflow-wrap:anywhere]">${label}: <strong class="font-semibold">${value}</strong></span>
    </div>`;
  const mode = r.learningMode === 'OFFLINE'
    ? `Trực tiếp tại ${escapeHtml(r.locationDetails || 'địa điểm thỏa thuận')}`
    : 'Trực tuyến (Google Meet)';
  const contact = [r.partnerPhone, r.partnerEmail].filter(Boolean).map(escapeHtml).join(' · ');
  return [
    row(r.learningMode === 'OFFLINE' ? 'pin_drop' : 'laptop_chromebook', 'Hình thức học', mode),
    r.currentLevel ? row('school', 'Trình độ hiện tại', escapeHtml(r.currentLevel)) : '',
    r.learningGoals ? row('flag', 'Mục tiêu', escapeHtml(r.learningGoals)) : '',
    r.initialMessage && r.initialMessage.trim() ? row('chat', 'Lời nhắn', `"${escapeHtml(r.initialMessage)}"`) : '',
    contact ? row('call', 'Liên hệ', contact) : ''
  ].join('');
}

function openDirectRespond(requestId, action) {
  activeDirect = directRequests.find(r => String(r.requestId) === String(requestId));
  if (!activeDirect) return;
  directAction = action;
  const t = DIRECT_ACTION_TEXT[action];
  $('directRespondTitle').textContent = t.title;
  $('directRespondSubtitle').textContent = t.subtitle;
  $('directRespondIcon').textContent = t.icon;
  $('directRespondIconWrap').className = `w-10 h-10 rounded-xl flex items-center justify-center shrink-0 ${t.iconCls}`;
  $('directRespondLearner').textContent = activeDirect.partnerName || 'Học viên';
  $('directRespondDetails').innerHTML = directRequestDetailsHtml(activeDirect);
  $('directRespondSlots').innerHTML = (activeDirect.slots || [])
    .map(s => `<li>${escapeHtml(slotText(s))}</li>`).join('')
    + ((activeDirect.sessions || []).length
      ? `<li class="font-semibold">${activeDirect.sessions.length} buổi: ${activeDirect.sessions.map(s => {
          const [, m, d] = String(s.date).split('-');
          return `${d}/${m}`;
        }).join(', ')}</li>`
      : '');
  $('directRespondMessageLabel').textContent = t.label;
  const msg = $('directRespondMessage');
  msg.value = '';
  msg.placeholder = t.placeholder;
  const btn = $('btnSubmitDirectRespond');
  btn.className = `px-5 py-2.5 rounded-xl text-label-md font-semibold inline-flex items-center gap-2 shadow-sm transition-all ${t.btnCls}`;
  $('btnSubmitDirectRespondText').textContent = t.btn;
  $('modalDirectRespond').classList.remove('hidden');
}

async function submitDirectRespond() {
  if (!activeDirect || !directAction) return;
  const message = $('directRespondMessage').value.trim();
  if (directAction !== 'ACCEPT' && !message) {
    showToast(directAction === 'DECLINE' ? 'Vui lòng nhập lý do từ chối để học viên biết.'
      : 'Vui lòng nhập lý do đề nghị đổi giờ để học viên chọn giờ phù hợp hơn.', 'error');
    $('directRespondMessage').focus();
    return;
  }
  const btn = $('btnSubmitDirectRespond');
  const btnText = $('btnSubmitDirectRespondText');
  const original = btnText.textContent;
  btn.disabled = true;
  btnText.textContent = 'Đang xử lý...';
  try {
    await API.connectionRequests.respond(activeDirect.requestId, { action: directAction, message: message || null });
    const done = DIRECT_ACTION_TEXT[directAction].done;
    closeModals();
    showToast(done);
    await Promise.all([loadDirect(), loadBookings()]);
  } catch (err) {
    showToast(err.message || 'Không thể xử lý yêu cầu lúc này. Vui lòng thử lại.', 'error');
  } finally {
    btn.disabled = false;
    btnText.textContent = original;
  }
}

async function loadDirect() {
  const listEl = $('directList');
  try {
    const res = await API.connectionRequests.getMyRequests('ALL', 0, 100);
    directRequests = sortDirect(expireOverdueDirect(res?.items), 'tutor');
    directLoaded = true;
    renderDirect();
  } catch (err) {
    console.error('Lỗi tải yêu cầu kết nối trực tiếp:', err);
    if (listEl) {
      listEl.innerHTML = `
        <div class="bg-surface-container-lowest rounded-2xl p-6 text-center shadow-sm border border-outline-variant/30 text-body-sm text-on-surface-variant">
          ${escapeHtml(err.message || 'Không thể tải yêu cầu kết nối. Vui lòng thử lại sau.')}
        </div>`;
    }
  }
}

function initDirectEvents() {
  bindToolbar('direct', (status) => {
    if (status) directFilter = status;
    directPage = 0;
    renderDirect();
  });
  $('btnSubmitDirectRespond')?.addEventListener('click', submitDirectRespond);
}

/**
 * Tải danh sách yêu cầu học thử từ máy chủ
 */
async function loadBookings() {
  setVisible($('loadingState'), true);
  setVisible($('errorState'), false);
  setVisible($('emptyState'), false);
  setVisible($('bookingsList'), false);

  try {
    const [res, classrooms] = await Promise.all([
      API.trialBookings.getMyRequests('ALL', 0, 100),
      API.classrooms.list().catch(() => [])
    ]);
    bookingsList = sortTrials(expireOverdueTrials(res?.items || res?.content || res?.data?.items || res?.data?.content || (Array.isArray(res) ? res : [])), 'tutor');
    allClassrooms = Array.isArray(classrooms) ? classrooms : [];
    openClassByLearner = new Map(allClassrooms
      .filter(c => c.status === 'ACTIVE' || c.status === 'PAUSED' || c.status === 'PENDING_CONFIRM')
      .map(c => [String(c.learnerId), c]));

    updateCounts();
    renderBookings();
    renderDirect(); // cập nhật nút "Tạo lớp / Vào lớp" theo danh sách lớp mới nhất
  } catch (err) {
    console.error('Lỗi tải danh sách yêu cầu kết nối:', err);
    $('errorMessage').textContent = err instanceof ApiError ? err.message : 'Không thể kết nối đến máy chủ. Vui lòng thử lại sau.';
    setVisible($('errorState'), true);
  } finally {
    setVisible($('loadingState'), false);
  }
}

/**
 * Khởi tạo sự kiện chung trên trang
 */
function initEvents() {
  // Thanh tìm kiếm + lọc trạng thái / môn học
  bindToolbar('trial', (status) => {
    if (status) currentFilter = status;
    bookingsPage = 0;
    renderBookings();
  });

  // Nút làm mới & thử lại
  $('btnRetry')?.addEventListener('click', loadBookings);

  // Đóng modal
  document.querySelectorAll('.modal-close').forEach(btn => {
    btn.addEventListener('click', closeModals);
  });

  // Đổi lựa chọn lý do từ chối
  $('declineReasonSelect')?.addEventListener('change', (e) => {
    const isCustom = e.target.value === 'Khác';
    $('declineCustomReason').classList.toggle('hidden', !isCustom);
    if (isCustom) $('declineCustomReason').focus();
  });

  // Gửi xác nhận Chấp nhận (ACCEPT)
  $('btnSubmitAccept')?.addEventListener('click', async () => {
    if (!activeBooking) return;

    const meetInput = $('acceptMeetingLink');
    const meetingLink = meetInput.value.trim();
    const note = $('acceptNote').value.trim();

    if (!meetingLink) {
      meetInput.classList.add('has-error');
      const errEl = $('acceptMeetingLinkError');
      errEl.textContent = 'Vui lòng nhập đường link Google Meet để hai bên gặp gỡ.';
      errEl.classList.remove('hidden');
      meetInput.focus();
      return;
    }

    const btn = $('btnSubmitAccept');
    const btnText = $('btnSubmitAcceptText');
    btn.disabled = true;
    btnText.textContent = 'Đang xử lý...';

    try {
      await API.trialBookings.respond(activeBooking.bookingId, {
        action: 'ACCEPT',
        meetingLink: meetingLink,
        note: note || null
      });

      closeModals();
      showToast('Đã chấp nhận lịch học thử thành công! Link Google Meet đã được gửi cho học viên.');
      await loadBookings();
    } catch (err) {
      showToast(err.message || 'Không thể chấp nhận yêu cầu lúc này', 'error');
    } finally {
      btn.disabled = false;
      btnText.textContent = 'Xác nhận chấp nhận';
    }
  });

  // Gửi xác nhận Từ chối (DECLINE)
  $('btnSubmitDecline')?.addEventListener('click', async () => {
    if (!activeBooking) return;

    const select = $('declineReasonSelect');
    let reason = select.value;
    if (reason === 'Khác') {
      const customVal = $('declineCustomReason').value.trim();
      reason = customVal || 'Bận việc đột xuất không thể sắp xếp ca học';
    }

    const btn = $('btnSubmitDecline');
    const btnText = $('btnSubmitDeclineText');
    btn.disabled = true;
    btnText.textContent = 'Đang xử lý...';

    try {
      await API.trialBookings.respond(activeBooking.bookingId, {
        action: 'DECLINE',
        declineReason: reason
      });

      closeModals();
      showToast('Đã từ chối yêu cầu học thử.');
      await loadBookings();
    } catch (err) {
      showToast(err.message || 'Không thể từ chối yêu cầu lúc này', 'error');
    } finally {
      btn.disabled = false;
      btnText.textContent = 'Xác nhận từ chối';
    }
  });

  // Gửi xác nhận Hoàn thành buổi học (COMPLETE)
  $('btnSubmitComplete')?.addEventListener('click', async () => {
    if (!activeCompleteBooking) return;
    const btn = $('btnSubmitComplete');
    const btnText = $('btnSubmitCompleteText');
    btn.disabled = true;
    if (btnText) btnText.textContent = 'Đang xử lý...';

    try {
      await API.trialBookings.complete(activeCompleteBooking.bookingId);
      closeModals();
      showToast('Đã xác nhận hoàn thành buổi học thành công!');
      await loadBookings();
    } catch (err) {
      showToast(err.message || 'Không thể hoàn thành buổi học lúc này', 'error');
    } finally {
      btn.disabled = false;
      if (btnText) btnText.textContent = 'Xác nhận hoàn thành';
    }
  });
}

// Khởi chạy khi tài liệu sẵn sàng
mountTutorLayout('connections');

// Tải thông tin hồ sơ gia sư để đồng bộ Sidebar & Topbar
API.tutorVerification.getMine()
  .then(data => {
    if (data?.profile) {
      setTutorIdentity({
        fullName: data.profile.fullName,
        jlptLevel: data.profile.highestJlptLevel,
        statusLabel: data.statusLabel
      });
    }
  })
  .catch(() => {});

// ---------------------------------------------------------------- Chọn loại yêu cầu: Học thử | Kết nối trực tiếp
const TYPE_ACTIVE = 'type-btn px-4 py-2.5 rounded-xl bg-surface-container-lowest text-on-surface shadow-xs font-bold text-label-md flex items-center gap-2 cursor-pointer';
const TYPE_IDLE = 'type-btn px-4 py-2.5 rounded-xl text-on-surface-variant hover:text-on-surface font-semibold text-label-md flex items-center gap-2 cursor-pointer';

function switchType(type) {
  const isDirect = type === 'direct';
  document.querySelectorAll('#typeTabs .type-btn').forEach(b => {
    b.className = b.dataset.type === type ? TYPE_ACTIVE : TYPE_IDLE;
  });
  setVisible($('trialPanel'), !isDirect);
  setVisible($('directPanel'), isDirect);
  // Ghi nhớ tab trên URL để tải lại trang vẫn mở đúng tab
  const url = new URL(window.location.href);
  url.searchParams.set('tab', isDirect ? 'direct' : 'trial');
  window.history.replaceState(null, '', url);
}

document.addEventListener('DOMContentLoaded', () => {
  document.querySelectorAll('#typeTabs .type-btn').forEach(btn =>
    btn.addEventListener('click', () => switchType(btn.dataset.type)));
  switchType(new URLSearchParams(window.location.search).get('tab') === 'direct' ? 'direct' : 'trial');
  initEvents();
  initDirectEvents();
  loadDirect();
  loadBookings();
});

