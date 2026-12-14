import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  reviewsByQuestion, aiSuggestionView, shouldPoll, canRetry, canRequest, applyValues, quotaLine, quotaUsage
} from '../js/exercise-ai-review-helpers.js';

const manual = { questionId: 'q1', points: 5, needsManualGrading: true, score: null };

test('chỉ câu tự luận chờ gia sư chấm mới có khối AI', () => {
  assert.equal(aiSuggestionView({ ...manual, needsManualGrading: false }, undefined, 'SUBMITTED'), null);
  assert.equal(aiSuggestionView(manual, undefined, 'IN_PROGRESS'), null);
  assert.equal(aiSuggestionView(null, undefined, 'SUBMITTED'), null);
});

test('chưa có gợi ý: chờ gia sư bấm nhờ AI (kể cả bài nộp lâu); gia sư đã chấm hoặc lượt đã có điểm thì không hiện', () => {
  assert.equal(aiSuggestionView(manual, undefined, 'SUBMITTED').state, 'idle');
  assert.equal(aiSuggestionView({ ...manual, score: 3 }, undefined, 'GRADED'), null);
  assert.equal(aiSuggestionView({ ...manual, score: 3 }, undefined, 'SUBMITTED'), null);
});

test('AI đã gợi ý: hiện điểm / điểm tối đa và cho áp dụng', () => {
  const view = aiSuggestionView(manual, { status: 'DONE', suggestedScore: 3.5, feedback: 'Tốt' }, 'SUBMITTED');
  assert.equal(view.state, 'done');
  assert.equal(view.title, 'AI gợi ý: 3,5 / 5 điểm');
  assert.equal(view.canApply, true);
  assert.equal(view.score, 3.5);
});

test('điểm gợi ý được kẹp trong 0…điểm câu', () => {
  assert.equal(aiSuggestionView(manual, { status: 'DONE', suggestedScore: 9 }, 'SUBMITTED').score, 5);
  assert.equal(aiSuggestionView(manual, { status: 'DONE', suggestedScore: -1 }, 'SUBMITTED').score, 0);
});

test('AI chưa chấm được / đang chấm', () => {
  const failed = aiSuggestionView(manual, { status: 'FAILED' }, 'SUBMITTED');
  assert.equal(failed.state, 'failed');
  assert.match(failed.text, /chấm tay/);
  assert.equal(aiSuggestionView(manual, { status: 'PENDING' }, 'SUBMITTED').state, 'pending');
});

test('tự tải lại khi còn câu AI đang chấm; nút nhờ AI khi có câu chưa nhờ; nút chấm lại khi có câu lỗi', () => {
  assert.equal(shouldPoll([{ state: 'done' }, { state: 'pending' }]), true);
  assert.equal(shouldPoll([{ state: 'done' }, { state: 'idle' }]), false, 'không tự gọi AI khi gia sư chưa bấm');
  assert.equal(shouldPoll([{ state: 'done' }, { state: 'failed' }]), false);
  assert.equal(canRequest([{ state: 'done' }, { state: 'idle' }]), true);
  assert.equal(canRequest([{ state: 'pending' }]), false);
  assert.equal(canRetry([{ state: 'done' }, { state: 'failed' }]), true);
  assert.equal(canRetry([{ state: 'pending' }]), false);
});

test('áp dụng gợi ý không ghi đè nhận xét gia sư đã viết', () => {
  const view = aiSuggestionView(manual, { status: 'DONE', suggestedScore: 4, feedback: 'Nhận xét AI' }, 'SUBMITTED');
  assert.deepEqual(applyValues(view, ''), { score: '4', comment: 'Nhận xét AI' });
  assert.deepEqual(applyValues(view, 'Của gia sư'), { score: '4', comment: 'Của gia sư' });
  assert.equal(applyValues(aiSuggestionView(manual, { status: 'FAILED' }, 'SUBMITTED'), ''), null);
});

test('gom gợi ý theo câu, bỏ phần tử hỏng', () => {
  const map = reviewsByQuestion([{ questionId: 'a', status: 'DONE' }, null, {}]);
  assert.equal(map.size, 1);
  assert.equal(map.get('a').status, 'DONE');
  assert.equal(reviewsByQuestion(null).size, 0);
});

test('dòng lượt AI hôm nay: còn lượt, hết lượt, không được dùng, không giới hạn', () => {
  assert.deepEqual(quotaLine({ dailyLimit: 20, remaining: 12, unlimited: false }),
    { text: 'Còn 12/20 lượt AI hôm nay · làm mới lúc 00:00', blocked: false });
  assert.deepEqual(quotaLine({ dailyLimit: 20, remaining: 0, unlimited: false }),
    { text: 'Bạn đã dùng hết 20 lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai.', blocked: true });
  const none = quotaLine({ dailyLimit: 0, remaining: 0, unlimited: false, reason: 'Bạn cần đăng ký gói hội viên để sử dụng tính năng AI.' });
  assert.equal(none.blocked, true);
  assert.match(none.text, /đăng ký gói hội viên/);
  assert.deepEqual(quotaLine({ unlimited: true }), { text: 'Không giới hạn lượt AI hôm nay.', blocked: false });
  assert.deepEqual(quotaLine(null), { text: '', blocked: false }, 'chưa tải được lượt thì để backend kiểm tra');
});

test('câu điền khuyết đang chờ chấm có khối AI; câu máy đã chấm xong và câu trắc nghiệm thì không', () => {
  const blank = { questionId: 'q2', type: 'FILL_BLANK', points: 3, needsManualGrading: true, score: null, autoScore: 0 };
  assert.equal(aiSuggestionView({ ...blank, needsManualGrading: false, score: 3 }, undefined, 'SUBMITTED'), null,
    'điền khuyết khớp đáp án đã chốt điểm');
  assert.equal(aiSuggestionView(blank, undefined, 'SUBMITTED').state, 'idle');
  assert.equal(aiSuggestionView(blank, { status: 'DONE', suggestedScore: 3, feedback: 'ok' }, 'SUBMITTED').title,
    'AI gợi ý: 3 / 3 điểm');
  assert.equal(aiSuggestionView(blank, undefined, 'GRADED'), null, 'lượt cũ đã có điểm cuối');
  assert.equal(aiSuggestionView({ ...blank, type: 'SINGLE_CHOICE' }, undefined, 'SUBMITTED'), null);
});

test('thanh đã dùng lượt AI: phần trăm, đầy, không giới hạn, không được dùng', () => {
  assert.deepEqual(quotaUsage({ dailyLimit: 50, usedToday: 32, unlimited: false }),
    { kind: 'bar', used: 32, limit: 50, percent: 64, full: false, detail: 'Đã dùng 32/50 lượt · làm mới lúc 00:00' });
  const full = quotaUsage({ dailyLimit: 20, usedToday: 25, unlimited: false });
  assert.equal(full.percent, 100, 'Quản lý giảm lượt xuống dưới số đã dùng thì vẫn chỉ 100%');
  assert.equal(full.full, true);
  assert.equal(quotaUsage({ unlimited: true }).kind, 'unlimited');
  assert.equal(quotaUsage({ dailyLimit: 0, unlimited: false, reason: 'Gói hội viên hiện tại chưa bao gồm tính năng AI.' }).text,
    'Gói hội viên hiện tại chưa bao gồm tính năng AI.');
  assert.equal(quotaUsage(null), null);
});
