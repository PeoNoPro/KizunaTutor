/**
 * KizunaTutor - FE-07 Khối "Bài tập" trong trang chi tiết lớp của gia sư.
 * UC-63 View, UC-66 Create & Assign, UC-95 Update, UC-67 Grade. Dữ liệu từ /api/classrooms/{id}/assignments.
 * Giao / sửa bài tập gửi MỘT lần (thông tin + tệp đề bài thêm/gỡ, tối đa 5 tệp); lỗi bất kỳ thì không lưu gì.
 */

import { API } from '../../js/api.js';
import { createFileList } from '../../js/file-picker.js';
import {
  fileTypeLabel,
  formatFileSize,
  friendlyErrorMessage,
  escapeHtml,
  validateMaterialFiles,
  MATERIAL_ACCEPT_ATTR,
  MAX_FILES_PER_UPLOAD,
  FILE_RULES_TEXT,
  fileOpenAttrs,
  downloadBadgeHtml,
  openFileBlob
} from '../../js/classroom-helpers.js';
import {
  submissionStateLabel,
  submissionStateTone,
  formatDueDate,
  formatPoints,
  toDateTimeLocalValue,
  fromDateTimeLocalValue,
  validateAssignmentForm,
  validateGrade,
  parsePoints,
  courseEndLimit,
  isAfterCourseEnd
} from '../../js/assignment-helpers.js';
import {
  exerciseStateLabel,
  exerciseStateTone,
  formatDateTime,
  formatScore
} from '../../js/exercise-helpers.js';
import {
  groupByWeek,
  matchesKeyword,
  tutorStatus,
  tutorItemsSummary,
  countStatuses,
  TUTOR_STATUSES
} from '../../js/class-tabs-helpers.js';

const PAGE_SIZE = 10;

const $ = (id) => document.getElementById(id);

const ctx = {
  space: null,
  assignments: [],
  exercises: [],
  editing: null,
  detail: null,
  picker: null,
  toast: () => {},
  // Bộ lọc tab Bài tập: status null = chưa chọn (mặc định "Cần chấm" nếu có, ngược lại "Tất cả")
  filter: { status: null, kind: '', keyword: '' },
  limit: PAGE_SIZE,
  openGroups: new Set()
};

function setFieldError(id, message) {
  const el = $(id);
  if (!el) return;
  el.textContent = message || '';
  el.classList.toggle('hidden', !message);
}

function open(id) { $(id)?.classList.remove('hidden'); }
function close(id) { $(id)?.classList.add('hidden'); }

function busy(button, isBusy, text) {
  if (!button) return;
  if (isBusy) {
    button.dataset.label = button.textContent;
    button.textContent = text;
    button.disabled = true;
  } else {
    button.textContent = button.dataset.label || button.textContent;
    button.disabled = false;
  }
}

function stateBox(message, retry) {
  const box = $('assignmentsState');
  box.innerHTML = `<p>${escapeHtml(message)}</p>${retry ? '<button type="button" class="kz-btn mt-4" data-retry>Thử lại</button>' : ''}`;
  box.classList.remove('hidden');
  if (retry) box.querySelector('[data-retry]').addEventListener('click', retry);
}

/** Danh sách nút mở tệp (đề bài hoặc bài làm). dataAttr: tên thuộc tính data-* chứa fileId. */
function fileLinksHtml(files, dataAttr) {
  if (!files || !files.length) return '';
  return `<div class="flex flex-wrap gap-1.5">${files.map((f) => `
    <button type="button" class="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-surface-container-lowest text-primary font-semibold hover:underline text-left max-w-full" ${dataAttr}="${escapeHtml(f.fileId)}" ${fileOpenAttrs(f.fileName)} title="${escapeHtml(fileTypeLabel(f.fileType))} · ${escapeHtml(formatFileSize(f.fileSize))}">
      <span class="material-symbols-outlined text-[16px] shrink-0">attach_file</span><span class="min-w-0 [overflow-wrap:anywhere]">${escapeHtml(f.fileName)}</span>${downloadBadgeHtml(f.fileName)}
    </button>`).join('')}</div>`;
}

// ----------------------------------------------------------------------------
// Danh sách (UC-63)
// ----------------------------------------------------------------------------
export async function loadTutorAssignments(space) {
  const section = $('assignmentsSection');
  const list = $('assignmentsList');
  if (!section || !space) return;
  if (ctx.space?.spaceId !== space.spaceId || !ctx.filter) {
    ctx.filter = { status: null, kind: '', keyword: '' };
    ctx.limit = PAGE_SIZE;
    ctx.openGroups = new Set();
    if ($('assignmentSearch')) $('assignmentSearch').value = '';
    if ($('assignmentKindFilter')) $('assignmentKindFilter').value = '';
  }
  ctx.space = space;
  section.classList.remove('hidden');
  $('openAssignmentFormBtn').classList.toggle('hidden', !space.canManage);
  $('assignmentsState').classList.add('hidden');
  list.innerHTML = '<p class="text-on-surface-variant">Đang tải bài tập...</p>';
  try {
    const [assignments, exercises] = await Promise.all([
      API.assignments.list(space.spaceId),
      API.exercises.list(space.spaceId).catch(() => [])
    ]);
    ctx.assignments = assignments || [];
    ctx.exercises = exercises || [];
    render();
  } catch (err) {
    list.innerHTML = '';
    stateBox(friendlyErrorMessage(err), () => loadTutorAssignments(ctx.space));
  }
}

/** Mở form giao bài nộp tệp (từ hộp thoại "Giao bài tập" ở trang Quản lý bài tập), điền sẵn hạn nộp nếu có. */
export function openNewFileAssignment({ due = null } = {}) {
  if (!ctx.space?.canManage) return;
  openForm(null);
  if (due) $('assignmentDueInput').value = toDateTimeLocalValue(due);
}

/** Mở bảng bài nộp + chấm của một bài nộp tệp (từ tab "Cần chấm" ở trang Quản lý bài tập). */
export function openAssignmentSubmissions(assignmentId) {
  if (ctx.space && assignmentId) openSubmissions(assignmentId);
}

export function hideTutorAssignments() {
  $('assignmentsSection')?.classList.add('hidden');
}

/** Đường dẫn trang soạn / chấm bài làm trực tiếp. */
function exerciseEditorUrl(exerciseId = null, tab = null) {
  const q = new URLSearchParams({ space: ctx.space.spaceId });
  if (exerciseId) q.set('exercise', exerciseId);
  if (tab) q.set('tab', tab);
  return `/pages/exercise-editor/index.html?${q.toString()}`;
}

/** Viền trái theo trạng thái: cần chấm cam, đang mở xanh, nháp / đã xong xám. */
const STATUS_EDGE = { review: 'border-l-[#e8a35c]', open: 'border-l-primary', draft: 'border-l-outline-variant', done: 'border-l-outline-variant' };

function exerciseItemHtml(e) {
  const meta = [
    `${e.questionCount} câu · ${formatScore(e.maxScore)} điểm`,
    e.timeLimitMinutes ? `${e.timeLimitMinutes} phút` : 'Không giới hạn thời gian',
    `${e.maxAttempts} lượt`,
    e.opensAt ? `Mở ${formatDateTime(e.opensAt)}` : '',
    e.closesAt ? `Đóng ${formatDateTime(e.closesAt)}` : ''
  ].filter(Boolean).join(' · ');
  const progress = e.attemptsUsed
    ? `Học viên đã làm ${e.attemptsUsed} lượt${e.bestScore !== null && e.bestScore !== undefined ? ` · Điểm cao nhất: ${formatScore(e.bestScore)}` : ''}${e.pendingGrading ? ' · Có bài chờ chấm' : ''}`
    : 'Học viên chưa làm';
  return `
    <li class="kz-item border-l-4 ${STATUS_EDGE[tutorStatus({ kind: 'online', e })]} flex flex-col sm:flex-row sm:items-start gap-3" data-exercise="${escapeHtml(e.exerciseId)}">
      <div class="flex-1 min-w-0 space-y-1.5">
        <div class="flex flex-wrap items-center gap-2">
          <span class="kz-badge" data-tone="active"><span class="material-symbols-outlined text-[14px]">edit_note</span>Làm trực tiếp</span>
          <h3 class="font-title-sm text-title-sm text-on-surface min-w-0 [overflow-wrap:anywhere]">${escapeHtml(e.title)}</h3>
          <span class="kz-badge" data-tone="${exerciseStateTone(e.state)}">${escapeHtml(exerciseStateLabel(e.state))}</span>
        </div>
        <p class="font-caption text-caption text-on-surface-variant">${escapeHtml(meta)}</p>
        <p class="font-caption text-caption ${e.pendingGrading ? 'text-tertiary font-semibold' : 'text-on-surface-variant'}">${escapeHtml(progress)}</p>
      </div>
      <div class="flex gap-2 shrink-0">
        ${e.attemptsUsed ? `<a class="kz-btn" href="${exerciseEditorUrl(e.exerciseId, 'bai-lam')}">${e.pendingGrading ? 'Chấm bài' : 'Xem bài làm'}</a>` : ''}
        <a class="kz-btn" href="${exerciseEditorUrl(e.exerciseId)}">${e.state === 'DRAFT' ? 'Soạn tiếp' : 'Mở bài'}</a>
      </div>
    </li>`;
}

/** Bài nộp tệp + bài làm trực tiếp, mới nhất trước. */
function allItems() {
  return [
    ...ctx.assignments.map((a) => ({ kind: 'file', at: a.createdAt, a, title: a.title })),
    ...ctx.exercises.map((e) => ({ kind: 'online', at: e.createdAt, e, title: e.title }))
  ].sort((x, y) => String(y.at || '').localeCompare(String(x.at || '')));
}

const itemHtml = (it) => (it.kind === 'online' ? exerciseItemHtml(it.e) : fileItemHtml(it.a));

/** Số bài cần chấm trên tab "Bài tập" + thẻ "Bài tập mới nhất" ở tab Tổng quan. */
function renderOverview(items, counts) {
  const badge = $('tabBadgeAssignments');
  if (badge) {
    // Chỉ đếm bài đã giao; đề nháp (học viên chưa thấy) ghi riêng
    badge.textContent = tutorItemsSummary(items, counts.review).badge;
    badge.dataset.tone = counts.review ? 'paused' : '';
    badge.classList.toggle('hidden', !items.length);
  }
  const box = $('overviewAssignments');
  if (!box) return;
  $('overviewAssignmentsMore').textContent = tutorItemsSummary(items, counts.review).moreLabel;
  // Ưu tiên bài cần chấm, sau đó bài mới nhất
  const top = [...items.filter((it) => tutorStatus(it) === 'review'), ...items.filter((it) => tutorStatus(it) !== 'review')].slice(0, 3);
  box.innerHTML = top.length ? top.map((it) => {
    const status = tutorStatus(it);
    const isOnline = it.kind === 'online';
    const sub = isOnline
      ? `Làm trực tiếp · ${escapeHtml(exerciseStateLabel(it.e.state))}${it.e.closesAt ? ` · đóng ${escapeHtml(formatDateTime(it.e.closesAt))}` : ''}`
      : `Nộp tệp · hạn ${escapeHtml(formatDueDate(it.a.dueDate))}`;
    const action = isOnline
      ? `<a class="kz-btn ${status === 'review' ? 'kz-btn-primary' : ''} shrink-0" href="${exerciseEditorUrl(it.e.exerciseId, status === 'review' ? 'bai-lam' : null)}">${status === 'review' ? 'Chấm' : status === 'draft' ? 'Soạn tiếp' : 'Mở'}</a>`
      : `<button type="button" class="kz-btn ${status === 'review' ? 'kz-btn-primary' : ''} shrink-0" data-view-assignment="${escapeHtml(it.a.assignmentId)}">${status === 'review' ? 'Chấm' : 'Xem'}</button>`;
    return `
      <li class="kz-item flex items-center gap-3 py-3">
        <span class="material-symbols-outlined text-[22px] ${isOnline ? 'text-primary' : 'text-secondary'} shrink-0" aria-hidden="true">${isOnline ? (status === 'draft' ? 'edit_note' : 'quiz') : 'upload_file'}</span>
        <div class="flex-1 min-w-0">
          <p class="font-label-md text-label-md text-on-surface truncate">${escapeHtml(it.title)}</p>
          <p class="font-caption text-caption text-on-surface-variant truncate">${sub}</p>
        </div>
        ${status === 'review' ? '<span class="kz-badge" data-tone="paused">Cần chấm</span>' : ''}
        ${action}
      </li>`;
  }).join('') : '<li class="kz-item text-center text-on-surface-variant">Chưa có bài tập nào.</li>';
  bindFileItems(box);
}

function renderChips(counts) {
  const box = $('assignmentStatusChips');
  if (!box) return;
  box.innerHTML = TUTOR_STATUSES.filter((st) => st.key === 'all' || counts[st.key]).map((st) => `
    <button type="button" class="kz-chip" data-status="${st.key}" aria-pressed="${ctx.filter.status === st.key}">${st.label} · ${counts[st.key] || 0}</button>`).join('');
}

function render() {
  const list = $('assignmentsList');
  const items = allItems();
  const counts = countStatuses(items, tutorStatus);
  renderOverview(items, counts);
  if (ctx.filter.status === null || (ctx.filter.status !== 'all' && !counts[ctx.filter.status])) {
    ctx.filter.status = counts.review ? 'review' : 'all';
  }
  renderChips(counts);
  if (!items.length) {
    list.innerHTML = '';
    stateBox('Hiện chưa có bài tập nào trong lớp học này.');
    return;
  }
  const shown = items.filter((it) => (ctx.filter.status === 'all' || tutorStatus(it) === ctx.filter.status)
    && (!ctx.filter.kind || it.kind === ctx.filter.kind)
    && matchesKeyword(it.title, ctx.filter.keyword));
  if (!shown.length) {
    list.innerHTML = '';
    stateBox('Không có bài tập nào khớp bộ lọc.');
    return;
  }
  $('assignmentsState').classList.add('hidden');
  const visible = shown.slice(0, ctx.limit);
  const groups = groupByWeek(visible, (it) => it.at);
  list.innerHTML = groups.map((g, gi) => {
    const open = gi === 0 || ctx.openGroups.has(g.key) || ctx.filter.keyword.trim() !== '';
    return `
      <section>
        <button type="button" class="kz-group-head" data-agroup="${escapeHtml(g.key)}" aria-expanded="${open}">
          <span class="material-symbols-outlined text-[18px]" aria-hidden="true">${open ? 'expand_more' : 'chevron_right'}</span>${escapeHtml(g.label)}<span class="normal-case font-normal">· ${g.items.length} bài</span></button>
        <ul class="flex flex-col gap-3 mt-2 ${open ? '' : 'hidden'}">${g.items.map(itemHtml).join('')}</ul>
      </section>`;
  }).join('') + (shown.length > visible.length ? `
    <div class="flex justify-center"><button type="button" class="kz-btn" data-more-assignments>Xem thêm ${Math.min(PAGE_SIZE, shown.length - visible.length)} bài (còn ${shown.length - visible.length})</button></div>` : '');
  bindFileItems(list);
}

function fileItemHtml(a) {
  return `
    <li class="kz-item border-l-4 ${STATUS_EDGE[tutorStatus({ kind: 'file', a })]} flex flex-col sm:flex-row sm:items-start gap-3" data-assignment="${escapeHtml(a.assignmentId)}">
      <div class="flex-1 min-w-0 space-y-1.5">
        <div class="flex flex-wrap items-center gap-2">
          <span class="kz-badge"><span class="material-symbols-outlined text-[14px]">attach_file</span>Nộp tệp</span>
          <h3 class="font-title-sm text-title-sm text-on-surface min-w-0 [overflow-wrap:anywhere]">${escapeHtml(a.title)}</h3>
          ${a.opened === false
            ? `<span class="kz-badge" data-tone="paused">Chưa mở · mở lúc ${escapeHtml(formatDateTime(a.opensAt))}</span>`
            : `<span class="kz-badge" data-tone="${submissionStateTone(a.submissionState)}">${escapeHtml(submissionStateLabel(a.submissionState))}</span>`}
        </div>
        ${a.description ? `<p class="text-on-surface-variant whitespace-pre-line [overflow-wrap:anywhere]">${escapeHtml(a.description)}</p>` : ''}
        ${fileLinksHtml(a.attachments, 'data-open-attachment')}
        <p class="font-caption text-caption text-on-surface-variant">Hạn nộp: ${escapeHtml(formatDueDate(a.dueDate))} · Điểm tối đa: ${escapeHtml(formatPoints(a.totalPoints))}
          · ${Number(a.attemptCount) > 0 ? 'Học viên đã nộp' : 'Học viên chưa nộp'}${a.grade !== null && a.grade !== undefined ? ` · Điểm: ${escapeHtml(formatPoints(a.grade))}` : ''}</p>
      </div>
      <div class="flex gap-2 shrink-0">
        <button type="button" class="kz-btn" data-view-assignment="${escapeHtml(a.assignmentId)}">${a.canGrade ? 'Xem và chấm' : 'Xem bài nộp'}</button>
        ${a.canEdit ? `<button type="button" class="kz-btn" data-edit-assignment="${escapeHtml(a.assignmentId)}">Chỉnh sửa</button>` : ''}
        ${canDeleteAssignment(a) ? `<button type="button" class="kz-btn text-error" data-delete-assignment="${escapeHtml(a.assignmentId)}">Xóa</button>` : ''}
      </div>
    </li>`;
}

function bindFileItems(list) {
  list.querySelectorAll('[data-view-assignment]').forEach((btn) => {
    btn.addEventListener('click', () => openSubmissions(btn.dataset.viewAssignment));
  });
  list.querySelectorAll('[data-edit-assignment]').forEach((btn) => {
    btn.addEventListener('click', () => openForm(ctx.assignments.find((a) => a.assignmentId === btn.dataset.editAssignment)));
  });
  list.querySelectorAll('[data-delete-assignment]').forEach((btn) => {
    btn.addEventListener('click', () => deleteAssignment(ctx.assignments.find((a) => a.assignmentId === btn.dataset.deleteAssignment)));
  });
  list.querySelectorAll('[data-open-attachment]').forEach((btn) => {
    const assignmentId = btn.closest('[data-assignment]').dataset.assignment;
    btn.addEventListener('click', () => openBlob(
      () => API.assignments.attachmentFile(ctx.space.spaceId, assignmentId, btn.dataset.openAttachment), btn));
  });
}

/** Chỉ xóa được bài tập khi lớp còn sửa được và học viên chưa nộp bài (máy chủ cũng chặn). */
export function canDeleteAssignment(a) {
  return Boolean(a && a.canEdit && !(Number(a.attemptCount) > 0));
}

/** Hộp xác nhận xóa (cùng kiểu hộp "Xóa tài liệu" của trang, không dùng confirm() của trình duyệt). */
function deleteAssignment(a) {
  if (!a) return;
  ctx.deleting = a;
  $('deleteAssignmentName').textContent = `"${a.title}"`;
  $('deleteAssignmentNotice').textContent = a.opened !== false ? ' Học viên sẽ nhận thông báo bài đã bị gỡ.' : '';
  setFieldError('deleteAssignmentError', '');
  open('deleteAssignmentModal');
  $('deleteAssignmentConfirm').focus();
}

async function confirmDeleteAssignment() {
  const a = ctx.deleting;
  if (!a) return;
  const button = $('deleteAssignmentConfirm');
  busy(button, true, 'Đang xóa...');
  try {
    await API.assignments.remove(ctx.space.spaceId, a.assignmentId);
    close('deleteAssignmentModal');
    ctx.deleting = null;
    ctx.toast('Đã xóa bài tập.');
    await loadTutorAssignments(ctx.space);
  } catch (err) {
    setFieldError('deleteAssignmentError', friendlyErrorMessage(err));
  } finally {
    busy(button, false);
  }
}

// ----------------------------------------------------------------------------
// Giao / sửa bài tập (UC-66, UC-95) — nhiều tệp đề bài
// ----------------------------------------------------------------------------
function openForm(assignment = null) {
  ctx.editing = assignment;
  const isEdit = !!assignment;
  $('assignmentModalTitle').textContent = isEdit ? 'Chỉnh sửa bài tập' : 'Giao bài tập';
  $('assignmentSubmit').textContent = isEdit ? 'Lưu thay đổi' : 'Giao bài tập';
  $('assignmentTitleInput').value = assignment?.title || '';
  $('assignmentDescriptionInput').value = assignment?.description || '';
  $('assignmentDueInput').value = toDateTimeLocalValue(assignment?.dueDate);
  $('assignmentOpensInput').value = toDateTimeLocalValue(assignment?.opensAt);
  // Giờ mở và hạn nộp không quá ngày kết thúc khóa
  const limit = courseEndLimit(ctx.space?.courseEndDate);
  ['assignmentOpensInput', 'assignmentDueInput'].forEach((id) => { $(id).max = limit ? limit.max : ''; });
  $('assignmentCourseEndHint').textContent = limit ? `Giờ mở và hạn nộp không quá ${limit.label} (ngày kết thúc khóa học).` : '';
  $('assignmentCourseEndHint').classList.toggle('hidden', !limit);
  $('assignmentPointsInput').value = assignment ? formatPoints(assignment.totalPoints) : '';
  $('assignmentAllowLateInput').checked = assignment ? assignment.allowLate !== false : true;
  syncAllowLate();
  ctx.picker.reset(assignment?.attachments || [], { max: MAX_FILES_PER_UPLOAD });
  $('assignmentFileHint').textContent = isEdit && assignment.attachments?.length
    ? `Bấm "Thay" để đổi đúng tệp đó, "Xóa" để bỏ tệp, "＋ Thêm tệp đề bài" để bổ sung. ${FILE_RULES_TEXT}`
    : FILE_RULES_TEXT;
  ['assignmentTitleError', 'assignmentDescriptionError', 'assignmentDueError', 'assignmentPointsError', 'assignmentOpensError',
    'assignmentFileError', 'assignmentFormError'].forEach((id) => setFieldError(id, ''));
  open('assignmentModal');
  $('assignmentTitleInput').focus();
}

/** Ô "Cho phép nộp muộn" chỉ có ý nghĩa khi bài có hạn nộp: không có hạn thì làm mờ. */
function syncAllowLate() {
  const hasDue = Boolean($('assignmentDueInput').value);
  $('assignmentAllowLateInput').disabled = !hasDue;
  $('assignmentAllowLateBox').classList.toggle('opacity-50', !hasDue);
  $('assignmentAllowLateHint').textContent = !hasDue
    ? 'Bài không có hạn nộp: học viên nộp và sửa bài được tới khi bạn chấm.'
    : $('assignmentAllowLateInput').checked
      ? 'Quá hạn học viên vẫn nộp hoặc sửa bài được tới khi bạn chấm; bài nộp sau hạn mang nhãn "Nộp muộn".'
      : 'Quá hạn học viên không nộp, không sửa bài được nữa.';
}

async function submitForm(event) {
  event.preventDefault();
  const isEdit = !!ctx.editing;
  const form = {
    title: $('assignmentTitleInput').value,
    description: $('assignmentDescriptionInput').value,
    dueLocal: $('assignmentDueInput').value,
    totalPoints: $('assignmentPointsInput').value
  };
  const errors = validateAssignmentForm(form, { dueUnchangedIso: isEdit ? ctx.editing.dueDate : null });
  setFieldError('assignmentTitleError', errors.title);
  setFieldError('assignmentDescriptionError', errors.description);
  setFieldError('assignmentDueError', errors.dueDate);
  const opensLocal = $('assignmentOpensInput').value;
  if (opensLocal && form.dueLocal && !(new Date(opensLocal) < new Date(form.dueLocal))) {
    errors.opensAt = 'Thời gian mở bài phải trước hạn nộp.';
  }
  // Chỉ kiểm tra ô vừa đổi (khóa bị kéo kết thúc sớm sau khi giao thì bài cũ vẫn sửa được phần khác) — khớp máy chủ
  const endDate = ctx.space?.courseEndDate;
  const endLimit = courseEndLimit(endDate);
  if (endLimit) {
    const opensChanged = !isEdit || toDateTimeLocalValue(ctx.editing.opensAt) !== opensLocal;
    const dueChanged = !isEdit || toDateTimeLocalValue(ctx.editing.dueDate) !== form.dueLocal;
    if (!errors.opensAt && opensChanged && isAfterCourseEnd(opensLocal, endDate)) {
      errors.opensAt = `Thời gian mở bài không được sau ngày kết thúc khóa học (${endLimit.label}).`;
    }
    if (!errors.dueDate && dueChanged && isAfterCourseEnd(form.dueLocal, endDate)) {
      errors.dueDate = `Hạn nộp không được sau ngày kết thúc khóa học (${endLimit.label}).`;
      setFieldError('assignmentDueError', errors.dueDate);
    }
  }
  setFieldError('assignmentOpensError', errors.opensAt);
  setFieldError('assignmentPointsError', errors.totalPoints);
  setFieldError('assignmentFormError', '');

  const { newFiles, removeIds, keptCount } = ctx.picker.getChanges();
  const fileError = validateMaterialFiles(newFiles, { required: false, existing: keptCount });
  setFieldError('assignmentFileError', fileError);
  if (!errors.description && !form.description.trim() && keptCount + newFiles.length === 0) {
    errors.description = 'Vui lòng nhập nội dung bài tập hoặc tải lên tệp đề bài.';
    setFieldError('assignmentDescriptionError', errors.description);
  }
  if (Object.keys(errors).length || fileError) return;

  const unchangedDue = isEdit && ctx.editing.dueDate && toDateTimeLocalValue(ctx.editing.dueDate) === form.dueLocal;
  const payload = {
    title: form.title.trim(),
    description: form.description.trim(),
    dueDate: unchangedDue ? ctx.editing.dueDate : fromDateTimeLocalValue(form.dueLocal),
    totalPoints: parsePoints(form.totalPoints),
    opensAt: fromDateTimeLocalValue($('assignmentOpensInput').value),
    allowLate: $('assignmentAllowLateInput').checked
  };
  const button = $('assignmentSubmit');
  busy(button, true, newFiles.length
    ? `Đang ${isEdit ? 'lưu' : 'giao'} bài tập và tải ${newFiles.length} tệp...`
    : (isEdit ? 'Đang lưu...' : 'Đang giao...'));
  try {
    // MỘT lần gửi: thông tin bài tập + tệp thêm + tệp gỡ. Máy chủ kiểm tra hết; lỗi bất kỳ → không lưu gì.
    const body = { ...payload, files: newFiles, removeFileIds: removeIds };
    if (isEdit) await API.assignments.update(ctx.space.spaceId, ctx.editing.assignmentId, body);
    else await API.assignments.create(ctx.space.spaceId, body);
  } catch (err) {
    const fe = err.fieldErrors || {};
    if (fe.title || fe.description || fe.dueDate || fe.totalPoints || fe.file || fe.opensAt) {
      setFieldError('assignmentOpensError', fe.opensAt);
      setFieldError('assignmentTitleError', fe.title);
      setFieldError('assignmentDescriptionError', fe.description);
      setFieldError('assignmentDueError', fe.dueDate);
      setFieldError('assignmentPointsError', fe.totalPoints);
      setFieldError('assignmentFileError', fe.file);
    } else {
      setFieldError('assignmentFormError', friendlyErrorMessage(err));
    }
    busy(button, false);
    return;
  }
  busy(button, false);
  close('assignmentModal');
  ctx.toast(isEdit ? 'Cập nhật bài tập thành công.' : 'Giao bài tập thành công.');
  await loadTutorAssignments(ctx.space);
}

// ----------------------------------------------------------------------------
// Xem bài nộp & chấm điểm (UC-63, UC-67) — mỗi học viên một bài nộp
// ----------------------------------------------------------------------------
async function openSubmissions(assignmentId) {
  $('submissionsModalTitle').textContent = 'Đang tải...';
  $('submissionsMeta').textContent = '';
  $('submissionsDescription').classList.add('hidden');
  $('submissionsList').innerHTML = '';
  $('submissionsState').classList.add('hidden');
  $('gradeForm').classList.add('hidden');
  $('gradeLockedNote').classList.add('hidden');
  open('submissionsModal');
  try {
    ctx.detail = await API.assignments.detail(ctx.space.spaceId, assignmentId);
    renderSubmissions();
  } catch (err) {
    $('submissionsModalTitle').textContent = 'Bài tập';
    const box = $('submissionsState');
    box.textContent = friendlyErrorMessage(err);
    box.classList.remove('hidden');
  }
}

function currentSubmission() {
  const subs = ctx.detail?.submissions || [];
  return subs[subs.length - 1] || null;
}

function renderSubmissions() {
  const a = ctx.detail.assignment;
  const s = currentSubmission();
  $('submissionsModalTitle').textContent = a.title;
  $('submissionsMeta').textContent = `Hạn nộp: ${formatDueDate(a.dueDate)} · Điểm tối đa: ${formatPoints(a.totalPoints)} · Trạng thái: ${submissionStateLabel(a.submissionState)}`;
  const desc = $('submissionsDescription');
  desc.textContent = a.description || '';
  desc.classList.toggle('hidden', !a.description);

  const box = $('submissionsState');
  if (!s) {
    box.textContent = 'Học viên chưa nộp bài cho bài tập này.';
    box.classList.remove('hidden');
    $('submissionsList').innerHTML = '';
  } else {
    box.classList.add('hidden');
    $('submissionsList').innerHTML = `
      <li class="kz-item p-3 space-y-2">
        <div class="flex flex-wrap items-center gap-2">
          <strong>Bài nộp của học viên</strong>
          <span class="kz-badge" data-tone="${s.onTime ? 'active' : 'paused'}">${s.onTime ? 'Đã nộp' : 'Nộp muộn'}</span>
          ${s.graded ? '<span class="kz-badge" data-tone="active">Đã chấm</span>' : ''}
          <span class="font-caption text-caption text-on-surface-variant">Cập nhật lần cuối: ${escapeHtml(formatDueDate(s.submittedAt))}</span>
        </div>
        ${s.content ? `<p class="text-on-surface-variant whitespace-pre-line [overflow-wrap:anywhere]">${escapeHtml(s.content)}</p>` : ''}
        ${s.files?.length ? `<div class="space-y-1"><p class="font-caption text-caption text-on-surface-variant">Tệp bài làm (${s.files.length}):</p>${fileLinksHtml(s.files, 'data-open-submission-file')}</div>` : ''}
        ${s.graded ? `<p class="text-on-surface-variant"><strong>Điểm: ${escapeHtml(formatPoints(s.grade))}/${escapeHtml(formatPoints(a.totalPoints))}</strong></p>
        ${s.tutorFeedback ? `<p class="text-on-surface-variant whitespace-pre-line [overflow-wrap:anywhere]"><strong>Nhận xét:</strong> ${escapeHtml(s.tutorFeedback)}</p>` : ''}` : ''}
      </li>`;
    $('submissionsList').querySelectorAll('[data-open-submission-file]').forEach((btn) => {
      btn.addEventListener('click', () => openBlob(() => API.assignments.submissionFile(
        ctx.space.spaceId, a.assignmentId, s.submissionId, btn.dataset.openSubmissionFile), btn));
    });
  }

  const note = $('gradeLockedNote');
  const graded = a.submissionState === 'GRADED';
  // Sửa điểm: bài đã chấm, trong 3 ngày kể từ lần chấm đầu → form điền sẵn điểm và nhận xét hiện tại
  const regrading = !a.canGrade && a.canRegrade && s?.graded;
  if (a.canGrade || regrading) {
    $('gradeMaxLabel').textContent = `(từ 0 đến ${formatPoints(a.totalPoints)})`;
    $('gradeInput').value = regrading && s.grade != null ? String(Number(s.grade)) : '';
    $('feedbackInput').value = regrading ? (s.tutorFeedback || '') : '';
    ['gradeError', 'feedbackError', 'gradeFormError'].forEach((id) => setFieldError(id, ''));
    $('gradeSubmit').textContent = regrading ? 'Lưu điểm mới' : 'Gửi điểm và nhận xét';
    $('gradeForm').classList.remove('hidden');
    note.textContent = regrading
      ? `Bài tập đã được chấm điểm. Bạn có thể sửa điểm và nhận xét${a.regradeDeadline ? ` đến ${formatDueDate(a.regradeDeadline)}` : ' trong 3 ngày kể từ lần chấm đầu'}.`
      : '';
    note.classList.toggle('hidden', !regrading);
  } else {
    $('gradeForm').classList.add('hidden');
    let message = '';
    if (graded) message = 'Bài tập đã được chấm điểm (đã quá 3 ngày kể từ lần chấm đầu nên không thể sửa điểm).';
    else if (s && a.dueDate && !a.dueOver) message = 'Chưa hết hạn nộp bài nên chưa thể chấm điểm (học viên vẫn có thể sửa bài nộp).';
    note.textContent = message;
    note.classList.toggle('hidden', !message);
  }
}

/** Mở tệp (Blob có kiểm quyền bằng token): PDF / ảnh / MP3 xem trong tab mới, tệp Word tải thẳng về máy. */
function openBlob(load, button) {
  return openFileBlob(load, { button, fileName: button.dataset.fileName, onError: (err) => ctx.toast(friendlyErrorMessage(err), 'error') });
}

async function submitGrade(event) {
  event.preventDefault();
  const a = ctx.detail.assignment;
  const s = currentSubmission();
  const gradeValue = $('gradeInput').value;
  const feedback = $('feedbackInput').value;
  const gradeError = validateGrade(gradeValue, a.totalPoints);
  setFieldError('gradeError', gradeError);
  setFieldError('feedbackError', feedback.trim().length > 5000 ? 'Nhận xét tối đa 5000 ký tự.' : '');
  setFieldError('gradeFormError', '');
  if (gradeError || feedback.trim().length > 5000 || !s) return;

  const button = $('gradeSubmit');
  if (button.disabled) return;   // chặn gửi điểm hai lần (bấm nhanh / Enter)
  const regrading = Boolean(s.graded);
  busy(button, true, regrading ? 'Đang lưu...' : 'Đang gửi...');
  let saved = false;
  try {
    await API.assignments.grade(ctx.space.spaceId, a.assignmentId, s.submissionId, {
      grade: parsePoints(gradeValue),
      feedback: feedback.trim()
    });
    saved = true;
    ctx.toast(regrading ? 'Đã cập nhật điểm. Học viên đã được thông báo.' : 'Đã gửi điểm và nhận xét.');
    ctx.detail = await API.assignments.detail(ctx.space.spaceId, a.assignmentId);
    renderSubmissions();
    await loadTutorAssignments(ctx.space);
  } catch (err) {
    if (saved) {
      // Điểm đã lưu, chỉ bước tải lại lỗi: đóng hộp, không báo lỗi chấm (gửi lại sẽ bị từ chối)
      close('submissionsModal');
      ctx.toast('Đã lưu điểm. Chưa tải lại được danh sách, vui lòng tải lại trang.', 'error');
      loadTutorAssignments(ctx.space).catch(() => {});
      return;
    }
    const fe = err.fieldErrors || {};
    if (fe.grade || fe.feedback) {
      setFieldError('gradeError', fe.grade);
      setFieldError('feedbackError', fe.feedback);
    } else {
      setFieldError('gradeFormError', friendlyErrorMessage(err));
    }
  } finally {
    busy(button, false);
  }
}

// ----------------------------------------------------------------------------
export function initTutorAssignments({ showToast }) {
  ctx.toast = showToast || (() => {});
  ctx.picker = createFileList($('assignmentFileList'), { accept: MATERIAL_ACCEPT_ATTR, addLabel: 'Thêm tệp đề bài' });
  $('deleteAssignmentConfirm')?.addEventListener('click', confirmDeleteAssignment);
  // Giao bài tập: chọn loại bài (nộp tệp → hộp thoại hiện có; làm trực tiếp → trang soạn đề)
  $('openAssignmentFormBtn')?.addEventListener('click', () => open('assignmentTypeModal'));
  $('chooseFileAssignment')?.addEventListener('click', () => {
    close('assignmentTypeModal');
    openForm(null);
  });
  $('chooseOnlineExercise')?.addEventListener('click', () => {
    window.location.href = exerciseEditorUrl();
  });
  $('assignmentForm')?.addEventListener('submit', submitForm);
  $('assignmentDueInput')?.addEventListener('input', syncAllowLate);
  $('assignmentAllowLateInput')?.addEventListener('change', syncAllowLate);
  $('gradeForm')?.addEventListener('submit', submitGrade);
  // Bộ lọc tab Bài tập
  $('assignmentSearch')?.addEventListener('input', (e) => {
    ctx.filter.keyword = e.target.value;
    ctx.limit = PAGE_SIZE;
    render();
  });
  $('assignmentKindFilter')?.addEventListener('change', (e) => {
    ctx.filter.kind = e.target.value;
    ctx.limit = PAGE_SIZE;
    render();
  });
  $('assignmentStatusChips')?.addEventListener('click', (e) => {
    const chip = e.target.closest('[data-status]');
    if (!chip) return;
    ctx.filter.status = chip.dataset.status;
    ctx.limit = PAGE_SIZE;
    render();
  });
  $('assignmentsList')?.addEventListener('click', (e) => {
    if (e.target.closest('[data-more-assignments]')) {
      ctx.limit += PAGE_SIZE;
      render();
      return;
    }
    const head = e.target.closest('[data-agroup]');
    if (!head) return;
    const open = head.getAttribute('aria-expanded') === 'true';
    if (open) ctx.openGroups.delete(head.dataset.agroup); else ctx.openGroups.add(head.dataset.agroup);
    head.setAttribute('aria-expanded', String(!open));
    head.querySelector('.material-symbols-outlined').textContent = open ? 'chevron_right' : 'expand_more';
    head.nextElementSibling.classList.toggle('hidden', open);
  });
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
      close('assignmentModal');
      close('submissionsModal');
      close('assignmentTypeModal');
      // Hộp xóa bài: không đóng khi đang xóa
      if (!$('deleteAssignmentConfirm')?.disabled) close('deleteAssignmentModal');
    }
  });
}
