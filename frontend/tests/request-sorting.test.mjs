import { test } from 'node:test';
import assert from 'node:assert/strict';
import { expireOverdueDirect, expireOverdueTrials } from '../js/request-sorting.js';

const now = Date.parse('2026-12-19T12:00:00Z');
const over = '2026-12-18T11:59:00Z';
const within = '2026-12-18T12:01:00Z';

test('kết nối trực tiếp: chỉ yêu cầu đang chờ quá 24 giờ thành hết hạn', () => {
  const statuses = expireOverdueDirect([
    { status: 'PENDING', createdAt: over },
    { status: 'PENDING', createdAt: within },
    { status: 'ACCEPTED', createdAt: over }
  ], now).map(r => r.status);
  assert.deepEqual(statuses, ['EXPIRED', 'PENDING', 'ACCEPTED']);
});

test('học thử: hết hạn khi quá 24 giờ hoặc đã tới giờ học', () => {
  const statuses = expireOverdueTrials([
    { bookingStatus: 'PENDING', createdAt: over, scheduledStartTime: '2026-12-25T00:00:00Z' },
    { bookingStatus: 'PENDING', createdAt: within, scheduledStartTime: '2026-12-19T11:00:00Z' },
    { bookingStatus: 'PENDING', createdAt: within, scheduledStartTime: '2026-12-25T00:00:00Z' },
    { bookingStatus: 'CONFIRMED', createdAt: over, scheduledStartTime: '2026-12-19T11:00:00Z' }
  ], now).map(b => b.bookingStatus);
  assert.deepEqual(statuses, ['EXPIRED', 'EXPIRED', 'PENDING', 'CONFIRMED']);
});
