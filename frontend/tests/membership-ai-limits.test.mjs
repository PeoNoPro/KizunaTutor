import { test } from 'node:test';
import assert from 'node:assert/strict';
import { aiLimitLines, aiLimitSummary, parseAiLimit } from '../js/membership-format.js';

test('thẻ gói: số lượt, không giới hạn, không có AI', () => {
  assert.deepEqual(aiLimitLines({ tutorDailyLimit: 50, learnerDailyLimit: 20 }), {
    tutor: '50 lượt AI chấm bài mỗi ngày',
    learner: '20 lượt AI mỗi ngày cho mỗi học viên'
  });
  assert.deepEqual(aiLimitLines({ tutorDailyLimit: null, learnerDailyLimit: 0 }), {
    tutor: 'Không giới hạn lượt AI chấm bài',
    learner: 'Không có lượt AI cho học viên'
  });
  assert.equal(aiLimitLines(null), null, 'chưa có thông số thì không hiện');
  assert.equal(aiLimitLines({ tutorDailyLimit: 1000, learnerDailyLimit: 1 }).tutor, '1.000 lượt AI chấm bài mỗi ngày');
});

test('bảng Quản lý gói: một dòng gọn', () => {
  assert.equal(aiLimitSummary({ tutorDailyLimit: 20, learnerDailyLimit: 10 }), 'Gia sư: 20 · Học viên: 10');
  assert.equal(aiLimitSummary({ tutorDailyLimit: null, learnerDailyLimit: 0 }), 'Gia sư: Không giới hạn · Học viên: Không có AI');
  assert.equal(aiLimitSummary(null), '—');
});

test('ô lượt AI của biểu mẫu: 0–10.000 hoặc không giới hạn', () => {
  assert.deepEqual(parseAiLimit('50', false), { value: 50 });
  assert.deepEqual(parseAiLimit(' 0 ', false), { value: 0 });
  assert.deepEqual(parseAiLimit('10.000', false), { value: 10000 });
  assert.deepEqual(parseAiLimit('', true), { value: null });
  assert.deepEqual(parseAiLimit('1.000', false), { value: 1000 });
  // số lẻ không được bỏ dấu chấm thành số khác (15.5 từng bị lưu thành 155)
  for (const bad of ['', '-1', '2,5', 'abc', '10001', '15.5', '1.5', '2.50', '15.', '.5', '10.0000', '10.001']) {
    assert.ok(parseAiLimit(bad, false).error, `"${bad}" phải báo lỗi`);
  }
});

test('giá gói gõ tay: số nguyên đồng, dấu chấm chỉ ngăn hàng nghìn', async () => {
  const { parseVndAmount } = await import('../js/membership-format.js');
  assert.equal(parseVndAmount('199000'), 199000);
  assert.equal(parseVndAmount(' 199.000 '), 199000);
  assert.equal(parseVndAmount('1.490.000'), 1490000);
  for (const bad of ['199000.5', '199.5', '1.99.000', '', 'abc', '-199000']) {
    assert.ok(Number.isNaN(parseVndAmount(bad)), `"${bad}" phải không hợp lệ`);
  }
});
