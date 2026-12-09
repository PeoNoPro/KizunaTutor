import test from 'node:test';
import assert from 'node:assert/strict';
import { formatAiQuotaBannerState, formatResetHourVn } from '../js/ai-quota-banner.js';

test('formatResetHourVn formats ISO offset timestamp in Vietnam time', () => {
  assert.equal(formatResetHourVn('2026-12-10T00:00:00+07:00'), '00:00');
  assert.equal(formatResetHourVn('2026-12-09T17:00:00Z'), '00:00');
  assert.equal(formatResetHourVn(null), '00:00');
});

test('formatAiQuotaBannerState handles unlimited accounts', () => {
  assert.deepEqual(formatAiQuotaBannerState({ unlimited: true }), {
    blocked: false,
    tone: 'unlimited',
    text: 'Không giới hạn số lần sử dụng chức năng này.',
  });
});

test('formatAiQuotaBannerState shows remaining count when quota available', () => {
  assert.deepEqual(
    formatAiQuotaBannerState({
      unlimited: false,
      dailyLimit: 20,
      remaining: 7,
      resetAt: '2026-12-10T00:00:00+07:00',
    }),
    {
      blocked: false,
      tone: 'info',
      text: 'Bạn còn 7 lần sử dụng chức năng này.',
    }
  );
});

test('formatAiQuotaBannerState blocks and shows reset time when quota exhausted', () => {
  assert.deepEqual(
    formatAiQuotaBannerState({
      unlimited: false,
      dailyLimit: 20,
      remaining: 0,
      resetAt: '2026-12-10T00:00:00+07:00',
    }),
    {
      blocked: true,
      tone: 'warning',
      text: 'Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc 00:00.',
    }
  );
});

test('formatAiQuotaBannerState blocks with reason when learner has no eligible plan', () => {
  const reason = 'Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI.';
  assert.deepEqual(
    formatAiQuotaBannerState({
      unlimited: false,
      dailyLimit: 0,
      remaining: 0,
      reason,
    }),
    {
      blocked: true,
      tone: 'warning',
      text: reason,
    }
  );
});
