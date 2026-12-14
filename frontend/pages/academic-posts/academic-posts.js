/**
 * KizunaTutor - Cán bộ học vụ duyệt bài đăng của gia sư.
 * API: GET /api/academic/posts(/summary), POST /api/academic/posts/{id}/approve|reject.
 */

import { API, ApiError } from '/js/api.js';
import { debounce, showToast } from '/js/main.js';
import { mountAcademicLayout, refreshAcademicNavCounts } from '/components/academic-layout/academic-layout.js';
import { renderPagination, PAGE_SIZE_OPTIONS } from '/components/pagination/pagination.js';

const STATUS_STYLE = {
  PENDING: 'bg-tertiary-fixed text-tertiary',
  NEEDS_INFO: 'bg-secondary-fixed text-on-secondary-fixed',
  APPROVED: 'bg-[#e3f4e8] text-success',
  REJECTED: 'bg-error-container text-error'
};

const state = { status: 'PENDING', page: 0, size: PAGE_SIZE_OPTIONS[0], items: [], dialog: null };

// Hai thao tác cần nhập nội dung dùng chung một hộp thoại
const DIALOGS = {
  info: {
    title: 'Yêu cầu bổ sung',
    hint: (name) => `Gia sư ${name} sẽ sửa bài theo nội dung này và gửi lại để duyệt.`,
    placeholder: 'Ví dụ: Vui lòng ghi rõ lộ trình học cho từng trình độ và cập nhật học phí theo buổi 90 phút...',
    confirm: 'Gửi yêu cầu',
    confirmClass: 'bg-secondary',
    empty: 'Vui lòng nêu rõ thông tin gia sư cần bổ sung.',
    call: (id, text) => API.academicPosts.requestInfo(id, text)
  },
  reject: {
    title: 'Từ chối bài đăng',
    // FE-16: bài đầu tiên bị từ chối được gửi bài mới sau 3 ngày; bản cập nhật bị từ chối gửi lại ngay
    hint: (name) => `Gia sư ${name} sẽ nhận lý do từ chối. Nếu đây là bài đầu tiên, gia sư chỉ gửi được bài mới sau 3 ngày; nếu là bản cập nhật, bài đang hiển thị vẫn giữ nguyên. Nếu bài chỉ cần sửa, hãy dùng "Yêu cầu bổ sung".`,
    placeholder: 'Ví dụ: Bài đăng chứa thông tin liên hệ ngoài hệ thống, nội dung không phù hợp...',
    confirm: 'Từ chối',
    confirmClass: 'bg-error',
    empty: 'Vui lòng nhập lý do từ chối.',
    call: (id, text) => API.academicPosts.reject(id, text)
  }
};
const $ = (id) => document.getElementById(id);

function escapeHtml(text) {
  const div = document.createElement('div');
  div.textContent = text == null ? '' : String(text);
  return div.innerHTML;
}

const pad = (n) => String(n).padStart(2, '0');
function formatDateTime(value) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '—';
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

const formatMoney = (v) => `${new Intl.NumberFormat('vi-VN').format(Number(v || 0))} đ`;

function renderTabs() {
  document.querySelectorAll('.status-tab').forEach((tab) => {
    const active = tab.dataset.status === state.status;
    tab.className = `status-tab px-3 py-1.5 rounded-full text-label-sm transition-colors ${active
      ? 'bg-primary text-on-primary shadow-sm'
      : 'bg-surface-container-low text-on-surface-variant hover:bg-surface-container'}`;
    tab.setAttribute('aria-selected', active ? 'true' : 'false');
  });
}

/** Số đếm trên tab; trả về số bài chờ duyệt (null nếu không tải được) để chọn tab mặc định khi mở trang. */
async function loadSummary() {
  refreshAcademicNavCounts();
  try {
    const s = await API.academicPosts.getSummary();
    document.querySelectorAll('[data-count]').forEach((el) => {
      const n = s[el.dataset.count] || 0;
      el.textContent = n ? `(${n})` : '';
    });
    return s.pendingCount || 0;
  } catch (e) {
    // Số đếm chỉ để tham khảo
    return null;
  }
}

/** Giá một dòng học phí: "90 phút · 300.000 đ/buổi"; dữ liệu cũ chưa có giá theo buổi thì hiện theo giờ. */
function priceItemText(p) {
  return p.pricePerSession != null
    ? `${p.sessionMinutes} phút · ${formatMoney(p.pricePerSession)}/buổi`
    : `${formatMoney(p.hourlyRate)}/giờ`;
}

/** Học phí tóm tắt: giá một buổi thấp nhất ("Từ ..." khi có nhiều môn); bài cũ không có bảng giá thì theo giờ. */
function priceSummary(c, prices) {
  const perSession = prices.map((p) => p.pricePerSession).filter((v) => v != null).map(Number);
  if (perSession.length) return `${prices.length > 1 ? "Từ " : ""}${formatMoney(Math.min(...perSession))}/buổi`;
  return c.hourlyRate != null ? `${prices.length > 1 ? "Từ " : ""}${formatMoney(c.hourlyRate)}/giờ` : "";
}

function contentBlock(label, c, tone) {
  if (!c) return '';
  const tags = (c.specialties || '').split(',').map((s) => s.trim()).filter(Boolean);
  const prices = Array.isArray(c.prices) ? c.prices : [];
  // Bảng học phí theo môn học / cấp độ; bài cũ chỉ có một mức giá chung
  const priceHtml = prices.length
    ? `<div class="mt-2 rounded-lg bg-surface-container-lowest/70 divide-y divide-surface-container">
        ${prices.map((p) => `
          <div class="flex items-center justify-between gap-3 px-3 py-1.5 text-body-sm">
            <span class="text-on-surface">${escapeHtml(p.levelLabel)}</span>
            <span class="font-semibold text-primary">${priceItemText(p)}</span>
          </div>`).join('')}
      </div>`
    : '';
  return `
    <div class="rounded-xl p-4 ${tone}">
      <p class="text-caption text-on-surface-variant font-semibold mb-2">${label}</p>
      <p class="text-label-md font-semibold text-on-surface">${escapeHtml(c.title)}</p>
      <div class="flex flex-wrap items-center gap-2 mt-1.5 text-body-sm">
        <span class="px-2 py-0.5 rounded-full bg-primary-fixed text-primary text-caption font-semibold">${escapeHtml(c.teachingFormatLabel || '')}</span>
        <span class="font-semibold text-primary">${priceSummary(c, prices)}</span>
      </div>
      ${priceHtml}
      ${tags.length ? `<div class="flex flex-wrap gap-1.5 mt-2">${tags.map((t) => `<span class="px-2 py-0.5 rounded-lg bg-surface-container text-caption">${escapeHtml(t)}</span>`).join('')}</div>` : ''}
      <p class="text-body-sm text-on-surface mt-2 whitespace-pre-line">${escapeHtml(c.description)}</p>
    </div>`;
}

function statusBadges(p, { showMembership = true } = {}) {
  return `
    <span class="px-2 py-0.5 rounded-full text-caption font-semibold ${STATUS_STYLE[p.reviewStatus] || ''}">${escapeHtml(p.reviewStatusLabel)}</span>
    ${p.reviewStatus === 'PENDING' && p.published ? '<span class="px-2 py-0.5 rounded-full bg-primary-fixed text-primary text-caption font-semibold">Bản cập nhật</span>' : ''}
    ${showMembership && !p.membershipActive ? '<span class="px-2 py-0.5 rounded-full bg-surface-container text-on-surface-variant text-caption font-semibold">Gói đã hết hạn</span>' : ''}`;
}

/** Một dòng tóm tắt trong danh sách; toàn bộ nội dung xem ở "Xem chi tiết". */
function itemHtml(p) {
  const c = p.draft || {};
  const prices = Array.isArray(c.prices) ? c.prices : [];
  return `
    <li class="px-6 py-4 border-t border-surface-container first:border-t-0 flex flex-col md:flex-row md:items-center justify-between gap-3 hover:bg-surface-container-low/60 transition-colors">
      <div class="min-w-0">
        <div class="flex flex-wrap items-center gap-2">
          <span class="text-body-md font-bold text-on-surface">${escapeHtml(p.tutorName)}</span>
          ${p.highestJlptLevel ? `<span class="text-caption text-outline">JLPT ${escapeHtml(p.highestJlptLevel)}</span>` : ''}
          ${statusBadges(p)}
        </div>
        <p class="text-label-md text-on-surface mt-1 truncate">${escapeHtml(c.title || '—')}</p>
        <p class="text-caption text-outline mt-0.5">
          ${escapeHtml(c.teachingFormatLabel || '')}${priceSummary(c, prices) ? ` · ${priceSummary(c, prices)}` : ''}
          · Gửi lúc ${formatDateTime(p.submittedAt)}
        </p>
      </div>
      <button type="button" data-detail="${p.postId}" class="shrink-0 inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg ${p.reviewStatus === 'PENDING' ? 'bg-primary text-on-primary hover:bg-primary-container shadow-sm' : 'bg-surface-container text-on-surface hover:bg-surface-container-high'} text-label-sm">
        <span class="material-symbols-outlined text-[18px]">visibility</span>Xem chi tiết
      </button>
    </li>`;
}

// ---------------------------------------------------------------------------
// Chi tiết bài đăng
// ---------------------------------------------------------------------------
function openDetail(postId) {
  const p = state.items.find((x) => x.postId === postId);
  if (!p) return;
  state.detailId = postId;
  const pending = p.reviewStatus === 'PENDING';
  // Bản đang hiển thị chỉ đáng so sánh khi đang chờ duyệt bản cập nhật
  const showPublished = p.published && pending;

  $('detailTitle').textContent = (p.draft && p.draft.title) || 'Chi tiết bài đăng';
  $('detailHeader').innerHTML = `
    <div class="flex flex-wrap items-center gap-2">
      <span class="text-body-md font-semibold text-on-surface">${escapeHtml(p.tutorName)}</span>
      ${p.highestJlptLevel ? `<span class="text-caption text-outline">JLPT ${escapeHtml(p.highestJlptLevel)}</span>` : ''}
      ${statusBadges(p, { showMembership: false })}
    </div>`;

  const facts = [
    ['Email gia sư', escapeHtml(p.tutorEmail || '—')],
    ['Gửi lúc', formatDateTime(p.submittedAt)],
    ...(p.reviewedAt ? [[`${escapeHtml(p.reviewStatusLabel)} lúc`, `${formatDateTime(p.reviewedAt)} bởi ${escapeHtml(p.reviewerName || '—')}`]] : [])
  ];
  const feedback = p.reviewFeedback && (p.reviewStatus === 'REJECTED' || p.reviewStatus === 'NEEDS_INFO')
    ? `<div class="rounded-xl p-4 ${p.reviewStatus === 'REJECTED' ? 'bg-error-container' : 'bg-secondary-fixed'}">
         <p class="text-caption font-semibold text-on-surface-variant">${p.reviewStatus === 'REJECTED' ? 'Lý do từ chối' : 'Nội dung yêu cầu bổ sung'}</p>
         <p class="text-body-sm text-on-surface mt-1 whitespace-pre-line">${escapeHtml(p.reviewFeedback)}</p>
       </div>`
    : '';

  $('detailBody').innerHTML = `
    <dl class="grid grid-cols-1 sm:grid-cols-2 gap-3">
      ${facts.map(([k, v]) => `
        <div class="p-3 rounded-lg bg-surface-container-low">
          <dt class="text-caption text-outline">${k}</dt>
          <dd class="text-label-md text-on-surface mt-0.5">${v}</dd>
        </div>`).join('')}
    </dl>
    ${feedback}
    <div class="grid grid-cols-1 ${showPublished ? 'lg:grid-cols-2' : ''} gap-4">
      ${contentBlock(pending ? (p.published ? 'Bản mới chờ duyệt' : 'Nội dung chờ duyệt') : 'Nội dung', p.draft, 'bg-surface-container-low')}
      ${showPublished ? contentBlock('Bản đang hiển thị', p.published, 'bg-surface-container-lowest ring-1 ring-surface-container') : ''}
    </div>
    <a href="/academic/verifications/detail?tutorId=${encodeURIComponent(p.tutorId)}" class="self-start inline-flex items-center gap-1.5 text-label-md text-primary hover:underline">
      <span class="material-symbols-outlined text-[18px]">badge</span>Xem hồ sơ xác minh của gia sư
    </a>`;

  $('detailActions').innerHTML = pending ? `
    <button type="button" data-dialog="reject" data-id="${p.postId}" class="px-4 py-2 rounded-lg bg-surface-container text-error text-label-md hover:bg-error-container">Từ chối</button>
    <button type="button" data-dialog="info" data-id="${p.postId}" class="px-4 py-2 rounded-lg bg-secondary-fixed text-on-secondary-fixed text-label-md hover:opacity-90">Yêu cầu bổ sung</button>
    <button type="button" data-approve="${p.postId}" class="px-4 py-2 rounded-lg bg-primary text-on-primary text-label-md hover:bg-primary-container shadow-sm">Duyệt và hiển thị</button>` : '';
  $('detailActions').classList.toggle('hidden', !pending);
  $('detailModal').classList.remove('hidden');
}

function closeDetail() {
  state.detailId = null;
  $('detailModal').classList.add('hidden');
}

function showState({ icon, title, retry = false }) {
  $('postList').innerHTML = '';
  $('listStateIcon').textContent = icon;
  $('listStateTitle').textContent = title;
  $('retryButton').classList.toggle('hidden', !retry);
  $('listState').classList.remove('hidden');
}

/** Bộ lọc danh sách: từ khóa, trình độ JLPT của gia sư, khoảng ngày gửi, thứ tự (mặc định mới nhất). */
function currentFilters() {
  return {
    keyword: $('keywordInput').value.trim(),
    jlptLevel: $('levelSelect').value,
    submittedFrom: $('fromInput').value,
    submittedTo: $('toInput').value,
    sort: $('sortSelect').value
  };
}

async function load() {
  $('listState').classList.add('hidden');
  $('postList').innerHTML = Array.from({ length: 2 }).map(() =>
    '<li class="px-6 py-3"><div class="tv-skeleton h-32"></div></li>').join('');
  const filters = currentFilters();
  // Kiểm tra khoảng ngày trước khi gọi máy chủ
  $('filterError').classList.add('hidden');
  if (filters.submittedFrom && filters.submittedTo && filters.submittedFrom > filters.submittedTo) {
    $('filterError').textContent = 'Ngày kết thúc phải sau hoặc bằng ngày bắt đầu.';
    $('filterError').classList.remove('hidden');
    $('postList').innerHTML = '';
    return;
  }
  const narrowed = filters.keyword || filters.jlptLevel || filters.submittedFrom || filters.submittedTo;
  try {
    const page = await API.academicPosts.list({ status: state.status, ...filters, page: state.page, size: state.size });
    state.items = page.content || [];
    if (state.items.length === 0) {
      showState(narrowed
        ? { icon: 'search_off', title: 'Không tìm thấy bài đăng phù hợp.' }
        : { icon: state.status === 'PENDING' ? 'task_alt' : 'inbox', title: state.status === 'PENDING' ? 'Không còn bài đăng nào chờ duyệt.' : 'Chưa có bài đăng nào.' });
    } else {
      $('postList').innerHTML = state.items.map(itemHtml).join('');
    }
    renderPagination($('pager'), page, {
      onPage: (p) => { state.page = p; load(); },
      onSize: (s) => { state.size = s; state.page = 0; load(); }
    });
  } catch (err) {
    if (err instanceof ApiError && err.status === 401) return;
    $('pager').innerHTML = '';
    showState({ icon: 'cloud_off', title: err instanceof ApiError ? err.message : 'Không thể tải danh sách bài đăng.', retry: true });
  }
}

function reload() {
  state.page = 0;
  load();
}

async function approve(postId, button) {
  button.disabled = true;
  button.classList.add('is-busy');
  try {
    const res = await API.academicPosts.approve(postId);
    showToast(res.message, 'success');
    closeDetail();
    loadSummary();
    load();
  } catch (err) {
    button.disabled = false;
    button.classList.remove('is-busy');
    showToast(err instanceof ApiError ? err.message : 'Không thể duyệt bài đăng.', 'error');
    if (err instanceof ApiError && err.status === 409) { closeDetail(); loadSummary(); load(); }
  }
}

function openDialog(mode, postId) {
  const d = DIALOGS[mode];
  const item = state.items.find((p) => p.postId === postId);
  state.dialog = { mode, postId };
  $('rejectTitle').textContent = d.title;
  $('rejectHint').textContent = d.hint(item ? item.tutorName : '');
  $('rejectReason').placeholder = d.placeholder;
  $('rejectReason').value = '';
  $('rejectConfirm').textContent = d.confirm;
  $('rejectConfirm').className = `px-4 py-2.5 rounded-lg text-white text-label-md hover:opacity-90 disabled:opacity-60 ${d.confirmClass}`;
  $('rejectError').classList.add('hidden');
  $('rejectModal').classList.remove('hidden');
  $('rejectReason').focus();
}

function closeDialog() {
  state.dialog = null;
  $('rejectModal').classList.add('hidden');
}

async function confirmDialog() {
  if (!state.dialog) return;
  const d = DIALOGS[state.dialog.mode];
  const text = $('rejectReason').value.trim();
  if (!text) {
    $('rejectError').textContent = d.empty;
    $('rejectError').classList.remove('hidden');
    return;
  }
  $('rejectConfirm').disabled = true;
  $('rejectConfirm').classList.add('is-busy');
  try {
    const res = await d.call(state.dialog.postId, text);
    showToast(res.message, 'success');
    closeDialog();
    closeDetail();
    loadSummary();
    load();
  } catch (err) {
    $('rejectError').textContent = err instanceof ApiError ? err.message : 'Không thể thực hiện thao tác.';
    $('rejectError').classList.remove('hidden');
  } finally {
    $('rejectConfirm').disabled = false;
    $('rejectConfirm').classList.remove('is-busy');
  }
}

mountAcademicLayout('posts', 'Duyệt bài đăng');

document.addEventListener('DOMContentLoaded', async () => {
  renderTabs();
  $('statusTabs').addEventListener('click', (e) => {
    const tab = e.target.closest('.status-tab');
    if (!tab || tab.dataset.status === state.status) return;
    state.status = tab.dataset.status;
    renderTabs();
    reload();
  });
  $('keywordInput').addEventListener('input', debounce(reload, 300));
  ['levelSelect', 'sortSelect', 'fromInput', 'toInput'].forEach((id) => $(id).addEventListener('change', reload));
  $('toggleDateButton').addEventListener('click', () => $('dateRow').classList.toggle('hidden'));
  $('clearFiltersButton').addEventListener('click', () => {
    $('keywordInput').value = '';
    $('levelSelect').value = '';
    $('fromInput').value = '';
    $('toInput').value = '';
    reload();
  });
  $('filterForm').addEventListener('submit', (e) => { e.preventDefault(); reload(); });
  $('retryButton').addEventListener('click', load);
  $('postList').addEventListener('click', (e) => {
    const detailBtn = e.target.closest('[data-detail]');
    if (detailBtn) openDetail(detailBtn.dataset.detail);
  });
  $('detailActions').addEventListener('click', (e) => {
    const approveBtn = e.target.closest('[data-approve]');
    if (approveBtn) return approve(approveBtn.dataset.approve, approveBtn);
    const dialogBtn = e.target.closest('[data-dialog]');
    if (dialogBtn) openDialog(dialogBtn.dataset.dialog, dialogBtn.dataset.id);
  });
  $('detailClose').addEventListener('click', closeDetail);
  $('detailModal').addEventListener('click', (e) => { if (e.target.id === 'detailModal') closeDetail(); });
  $('rejectCancel').addEventListener('click', closeDialog);
  $('rejectConfirm').addEventListener('click', confirmDialog);
  // Esc: đóng hộp thoại nhập lý do trước, rồi mới đóng chi tiết
  document.addEventListener('keydown', (e) => {
    if (e.key !== 'Escape') return;
    if (state.dialog) closeDialog(); else closeDetail();
  });
  // Không còn bài chờ duyệt thì mở tab "Tất cả"; còn bài chờ thì giữ tab "Chờ duyệt" như cũ
  const pending = await loadSummary();
  if (pending === 0) {
    state.status = 'ALL';
    renderTabs();
  }
  load();
});
