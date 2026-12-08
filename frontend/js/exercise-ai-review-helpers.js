/**
 * KizunaTutor - FE-15: hiển thị gợi ý chấm của AI cho câu tự luận (hàm thuần, dùng chung giao diện + test).
 * AI chỉ gợi ý; điểm chính thức do gia sư lưu bằng nút "Lưu điểm" của FE-07.
 */

/** Câu học viên tự gõ (điền khuyết, tự luận): AI gợi ý, gia sư duyệt điểm. */
export const TYPED_QUESTION_TYPES = ['FILL_BLANK', 'WRITTEN'];

/**
 * Câu có khối gợi ý AI: câu FE-07 đánh dấu chờ chấm (needsManualGrading — tự luận, điền khuyết có ô không đáp án
 * hoặc học viên điền khác đáp án). Câu điền khuyết máy đã chấm xong (khớp đáp án / bỏ trống) không cần AI.
 */
export function isTypedQuestion(question) {
  return Boolean(question && question.needsManualGrading
    && (!question.type || TYPED_QUESTION_TYPES.includes(question.type)));
}

/** Gợi ý theo câu: Map questionId → review. */
export function reviewsByQuestion(reviews) {
  const map = new Map();
  (Array.isArray(reviews) ? reviews : []).forEach((r) => {
    if (r && r.questionId) map.set(r.questionId, r);
  });
  return map;
}

function formatPoints(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return '0';
  return String(Math.round(n * 100) / 100).replace('.', ',');
}

/**
 * Cách hiển thị khối AI của một câu.
 * - question: câu trong lượt (FE-07): { questionId, type, points, needsManualGrading, score }
 * - review: gợi ý từ API hoặc undefined (chưa tới lượt AI chấm)
 * - attemptStatus: trạng thái lượt (IN_PROGRESS / SUBMITTED / GRADED)
 * Trả null nếu câu không cần khối AI.
 * FE-18: AI chỉ chấm khi gia sư bấm "Nhờ AI gợi ý chấm"; câu chưa nhờ AI ở trạng thái "idle".
 */
export function aiSuggestionView(question, review, attemptStatus) {
  if (!question || !isTypedQuestion(question) || attemptStatus === 'IN_PROGRESS') return null;
  if (!review) {
    // Lượt đã có điểm cuối, hoặc gia sư đã tự chấm câu này → không cần AI
    if (attemptStatus === 'GRADED') return null;
    if (question.needsManualGrading && question.score !== null && question.score !== undefined) return null;
    return { state: 'idle', tone: 'info', text: 'Chưa nhờ AI gợi ý chấm câu này.', canApply: false };
  }
  if (review.status === 'DONE') {
    const score = Number(review.suggestedScore);
    const max = Number(question.points);
    const safeScore = Number.isFinite(score) ? Math.min(Math.max(score, 0), Number.isFinite(max) ? max : score) : 0;
    return {
      state: 'done',
      tone: 'ai',
      title: `AI gợi ý: ${formatPoints(safeScore)} / ${formatPoints(question.points)} điểm`,
      text: review.feedback || '',
      canApply: true,
      score: safeScore,
      comment: review.feedback || ''
    };
  }
  if (review.status === 'FAILED') {
    return {
      state: 'failed',
      tone: 'warn',
      text: 'AI chưa chấm được câu này. Bạn có thể chấm tay hoặc chấm lại bằng AI.',
      canApply: false
    };
  }
  return { state: 'pending', tone: 'info', text: 'AI đang chấm câu này…', canApply: false };
}

/** Còn câu AI đang chấm → trang nên tự tải lại. */
export function shouldPoll(views) {
  return (views || []).some((v) => v && v.state === 'pending');
}

/** FE-18: có câu chưa nhờ AI chấm → hiện nút "Nhờ AI gợi ý chấm". */
export function canRequest(views) {
  return (views || []).some((v) => v && v.state === 'idle');
}

/**
 * FE-18: dòng lượt AI hôm nay trên thanh nhờ AI chấm (dữ liệu GET /api/ai-quota/me).
 * blocked = khóa nút (hết lượt hoặc không được dùng AI). Chưa tải được lượt thì không khóa: backend vẫn kiểm tra.
 */
export function quotaLine(quota) {
  if (!quota) return { text: '', blocked: false };
  if (quota.unlimited) return { text: 'Không giới hạn lượt AI hôm nay.', blocked: false };
  const limit = Number(quota.dailyLimit) || 0;
  const remaining = Math.max(0, Number(quota.remaining) || 0);
  if (limit <= 0) {
    return { text: quota.reason || 'Tài khoản của bạn chưa được dùng tính năng AI.', blocked: true };
  }
  if (remaining === 0) {
    return { text: `Bạn đã dùng hết ${limit} lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai.`, blocked: true };
  }
  return { text: `Còn ${remaining}/${limit} lượt AI hôm nay · làm mới lúc 00:00`, blocked: false };
}

/** Có câu AI chưa chấm được → hiện nút "Chấm lại bằng AI". */
export function canRetry(views) {
  return (views || []).some((v) => v && v.state === 'failed');
}

/**
 * Giá trị điền vào ô khi bấm "Áp dụng gợi ý": luôn điền điểm; chỉ điền nhận xét khi ô nhận xét đang trống
 * (không ghi đè nhận xét gia sư đã viết).
 */
export function applyValues(view, currentComment) {
  if (!view || !view.canApply) return null;
  const keepComment = typeof currentComment === 'string' && currentComment.trim() !== '';
  return {
    score: String(view.score),
    comment: keepComment ? currentComment : (view.comment || '').slice(0, 5000)
  };
}

/**
 * FE-18: số liệu cho thanh "đã dùng" (Tổng quan gia sư). null khi chưa tải được lượt.
 * kind: 'unlimited' (không vẽ thanh) | 'none' (không được dùng AI, có reason) | 'bar'.
 */
export function quotaUsage(quota) {
  if (!quota) return null;
  if (quota.unlimited) return { kind: 'unlimited', text: 'Không giới hạn lượt AI' };
  const limit = Number(quota.dailyLimit) || 0;
  if (limit <= 0) return { kind: 'none', text: quota.reason || 'Tài khoản của bạn chưa được dùng tính năng AI.' };
  const used = Math.min(limit, Math.max(0, Number(quota.usedToday) || 0));
  const percent = Math.round((used / limit) * 100);
  return {
    kind: 'bar', used, limit, percent, full: used >= limit,
    detail: `Đã dùng ${used}/${limit} lượt · làm mới lúc 00:00`
  };
}
