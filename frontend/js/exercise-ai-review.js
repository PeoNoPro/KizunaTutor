/**
 * KizunaTutor - FE-15: chèn gợi ý chấm của AI vào màn chấm bài làm trực tiếp (tab "Bài làm của học viên", FE-07).
 * Trang FE-07 gọi attachAiSuggestions(...) ở cuối renderAttemptDetail; module này không đổi logic chấm của FE-07:
 * nút "Áp dụng gợi ý" chỉ điền ô điểm / nhận xét, gia sư vẫn phải bấm "Lưu điểm".
 * FE-18: AI chỉ chấm khi gia sư bấm "Nhờ AI gợi ý chấm" / "Chấm lại bằng AI"; mỗi lần bấm trừ 1 lượt AI của gia sư.
 */

import { API } from './api.js';
import { escapeHtml, friendlyErrorMessage } from './classroom-helpers.js';
import { reviewsByQuestion, aiSuggestionView, shouldPoll, canRetry, canRequest, applyValues, quotaLine, isTypedQuestion } from './exercise-ai-review-helpers.js';

const POLL_MS = 15000;
/** Tự tải lại tối đa 20 lần (khoảng 5 phút) mỗi lần mở lượt. */
const MAX_POLLS = 20;
const TONE_CLASS = {
  ai: 'border-primary/40 bg-primary-fixed/40',
  info: 'border-outline-variant bg-surface-container-low',
  warn: 'border-amber-300 bg-amber-50'
};

let pollTimer = null;

function blockHtml(view) {
  const cls = TONE_CLASS[view.tone] || TONE_CLASS.info;
  return `
    <div class="rounded-lg border ${cls} px-3 py-2 space-y-1" data-ai-block>
      <p class="flex flex-wrap items-center gap-2">
        <span class="material-symbols-outlined text-[18px] text-primary" aria-hidden="true">auto_awesome</span>
        <span class="font-semibold">${escapeHtml(view.title || 'AI gợi ý chấm')}</span>
        ${view.canApply ? '<button type="button" class="kz-btn px-2.5 py-1 ml-auto" data-ai-apply>Áp dụng gợi ý</button>' : ''}
      </p>
      ${view.text ? `<p class="whitespace-pre-line [overflow-wrap:anywhere] text-on-surface-variant">${escapeHtml(view.text)}</p>` : ''}
    </div>`;
}

/**
 * @param {HTMLElement} box     khối chi tiết lượt (#attemptDetail của FE-07)
 * @param {string} spaceId
 * @param {string} exerciseId
 * @param {object} attempt     lượt làm bài (AttemptView của FE-07)
 */
export async function attachAiSuggestions(box, spaceId, exerciseId, attempt, polls = 0) {
  clearTimeout(pollTimer);
  if (!box || !attempt || attempt.status === 'IN_PROGRESS') return;
  if (!(attempt.questions || []).some(isTypedQuestion)) return;

  let reviews;
  try {
    reviews = await API.exerciseAiReviews.list(spaceId, exerciseId, attempt.attemptId);
  } catch (err) {
    // Chức năng AI chưa sẵn sàng (chưa tạo bảng, mất kết nối): giữ nguyên màn chấm tay của FE-07
    console.debug('Không tải được gợi ý chấm của AI:', err);
    return;
  }
  if (!box.isConnected) return;
  render(box, spaceId, exerciseId, attempt, reviews, polls);
}

function render(box, spaceId, exerciseId, attempt, reviews, polls = 0) {
  box.querySelectorAll('[data-ai-block], [data-ai-retry-bar]').forEach((el) => el.remove());
  const byQuestion = reviewsByQuestion(reviews);
  const views = [];
  (attempt.questions || []).forEach((q) => {
    const view = aiSuggestionView(q, byQuestion.get(q.questionId), attempt.status);
    if (!view) return;
    views.push(view);
    const li = box.querySelector(`[data-grade="${CSS.escape(q.questionId)}"]`);
    const scoreGrid = li && li.querySelector('[data-score]')?.closest('div');
    if (!li || !scoreGrid) return;
    scoreGrid.insertAdjacentHTML('beforebegin', blockHtml(view));
    const applyBtn = li.querySelector('[data-ai-apply]');
    applyBtn?.addEventListener('click', () => {
      const commentInput = li.querySelector('[data-comment]');
      const values = applyValues(view, commentInput ? commentInput.value : '');
      if (!values) return;
      li.querySelector('[data-score]').value = values.score;
      if (commentInput) commentInput.value = values.comment;
      applyBtn.textContent = 'Đã áp dụng — bấm Lưu điểm để lưu';
      applyBtn.disabled = true;
    });
  });

  if (canRetry(views) || canRequest(views)) {
    renderRequestBar(box, spaceId, exerciseId, attempt, canRetry(views));
  }

  if (shouldPoll(views) && polls < MAX_POLLS) {
    pollTimer = setTimeout(() => {
      if (box.isConnected) attachAiSuggestions(box, spaceId, exerciseId, attempt, polls + 1);
    }, POLL_MS);
  }
}

/**
 * FE-18: thanh nhờ AI chấm. Có câu AI chưa chấm được thì nút là "Chấm lại bằng AI" (chấm lại cả câu chưa nhờ AI),
 * không thì "Nhờ AI gợi ý chấm". Kèm số lượt AI còn lại hôm nay; hết lượt thì khóa nút.
 */
function renderRequestBar(box, spaceId, exerciseId, attempt, retry) {
  const bar = document.createElement('div');
  bar.dataset.aiRetryBar = 'true';
  bar.className = 'kz-card p-4 flex flex-wrap items-center gap-3';
  bar.innerHTML = `
    <div class="flex-1 min-w-0">
      <p class="text-on-surface-variant">${retry ? 'Có câu tự gõ AI chưa chấm được.' : 'AI có thể gợi ý điểm và nhận xét cho các câu tự gõ của bài này.'}</p>
      <p class="text-sm text-on-surface-variant" data-ai-quota></p>
    </div>
    <button type="button" class="kz-btn" data-ai-request>${retry ? 'Chấm lại bằng AI' : 'Nhờ AI gợi ý chấm'}</button>
    <p class="field-error hidden w-full" data-ai-retry-error></p>`;
  const list = box.querySelector('ol');
  (list && list.parentNode ? list.parentNode : box).insertBefore(bar, list);

  const btn = bar.querySelector('[data-ai-request]');
  const quotaText = bar.querySelector('[data-ai-quota]');
  const showQuota = async () => {
    let quota = null;
    try {
      quota = await API.aiQuota.me();
    } catch (err) {
      console.debug('Không tải được lượt AI:', err);
    }
    const line = quotaLine(quota);
    quotaText.textContent = line.text;
    btn.disabled = line.blocked;
  };
  showQuota();

  btn.addEventListener('click', async () => {
    btn.disabled = true;
    btn.classList.add('is-busy');
    const error = bar.querySelector('[data-ai-retry-error]');
    error.classList.add('hidden');
    try {
      const call = retry ? API.exerciseAiReviews.retry : API.exerciseAiReviews.request;
      const updated = await call(spaceId, exerciseId, attempt.attemptId);
      if (box.isConnected) render(box, spaceId, exerciseId, attempt, updated, 0);
    } catch (err) {
      error.textContent = friendlyErrorMessage(err);
      error.classList.remove('hidden');
      btn.classList.remove('is-busy');
      await showQuota();
    }
  });
}
