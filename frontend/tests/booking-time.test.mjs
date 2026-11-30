import test from 'node:test';
import assert from 'node:assert/strict';
import {
  connectStartTimes, learnerSlotStatus, pendingTrialClashes, toMinutes, toHHMM
} from '../js/booking-time.js';

// Thứ 1 = Chủ nhật ... 7 = Thứ bảy → Thứ ba = 3. 08/12/2026 là Thứ ba.
const TUE = 3;
const TODAY = '2026-11-30';
const at = (hhmm) => toMinutes(hhmm);

/** Lịch học viên: lớp cố định Thứ ba 10:00–13:00. */
const classTue = {
  weekly: [{ dayOfWeek: TUE, startTime: '10:00', endTime: '13:00', kind: 'CLASS', label: 'lớp Toán với thầy A' }],
  trials: []
};

/** Các giờ bắt đầu (bước 30 phút, 06:00–20:00) bị xám khi chọn ca kết nối dài `minutes` phút. */
function grayStarts(schedule, minutes) {
  const out = [];
  for (let t = at('06:00'); t <= at('20:00'); t += 30) {
    const st = learnerSlotStatus(schedule, { dow: TUE, start: t, minutes, todayIso: TODAY });
    if (st && st.blocked) out.push(toHHMM(t));
  }
  return out;
}

test('Test 11: ô xám theo độ dài ca đang chọn (lớp 10:00–13:00)', () => {
  assert.deepEqual(grayStarts(classTue, 30), ['10:00', '10:30', '11:00', '11:30', '12:00', '12:30']);
  assert.deepEqual(grayStarts(classTue, 60), ['09:30', '10:00', '10:30', '11:00', '11:30', '12:00', '12:30']);
  // Ca 90 phút: 08:30 (kết thúc 10:00) và 13:00 chọn được, 09:00–12:30 xám
  assert.deepEqual(grayStarts(classTue, 90),
    ['09:00', '09:30', '10:00', '10:30', '11:00', '11:30', '12:00', '12:30']);
});

test('Ô xám kèm lý do ngắn gọn', () => {
  const st = learnerSlotStatus(classTue, { dow: TUE, start: at('09:00'), minutes: 90, todayIso: TODAY });
  assert.equal(st.blocked, 'Bận: lớp Toán với thầy A (10:00–13:00)');
  // Thứ khác thì trống
  assert.equal(learnerSlotStatus(classTue, { dow: 4, start: at('10:00'), minutes: 90, todayIso: TODAY }), null);
});

test('Ca gia sư khác đã đồng ý (chưa mở lớp) chặn cả học thử lẫn kết nối', () => {
  const held = { weekly: [{ dayOfWeek: TUE, startTime: '10:00', endTime: '11:30', kind: 'CONNECTION', label: 'ca đã kết nối với cô B' }], trials: [] };
  assert.match(learnerSlotStatus(held, { dow: TUE, start: at('10:00'), minutes: 90, todayIso: TODAY }).blocked, /ca đã kết nối với cô B/);
  assert.match(learnerSlotStatus(held, { date: '2026-12-08', start: at('11:00'), minutes: 30 }).blocked, /ca đã kết nối với cô B/);
});

test('Học thử đang chờ chặn học thử khác đè giờ; nối tiếp thì không', () => {
  const pending = { weekly: [], trials: [{ date: '2026-12-08', startTime: '10:00', endTime: '10:30', status: 'PENDING', tutorName: 'cô X' }] };
  const st = learnerSlotStatus(pending, { date: '2026-12-08', start: at('10:15'), minutes: 30 });
  assert.equal(st.blocked, 'Bận: học thử với cô X ngày 08/12 (10:00–10:30)');
  assert.equal(learnerSlotStatus(pending, { date: '2026-12-08', start: at('10:30'), minutes: 30 }), null);
  assert.equal(learnerSlotStatus(pending, { date: '2026-12-09', start: at('10:15'), minutes: 30 }), null);
});

test('Học thử lẻ KHÔNG làm xám ca kết nối, chỉ ghi chú (chấm vàng)', () => {
  const sched = {
    weekly: [],
    trials: [
      { date: '2026-12-08', startTime: '10:00', endTime: '10:30', status: 'CONFIRMED', tutorName: 'cô X' },
      { date: '2026-11-24', startTime: '10:00', endTime: '10:30', status: 'CONFIRMED', tutorName: 'cô Y' } // đã qua
    ]
  };
  const st = learnerSlotStatus(sched, { dow: TUE, start: at('10:00'), minutes: 90, todayIso: TODAY });
  assert.equal(st.blocked, undefined);
  assert.equal(st.note, 'Bạn có học thử ngày 08/12, lớp sẽ bắt đầu từ tuần sau');
});

test('Cảnh báo trước khi gửi: chỉ học thử ĐANG CHỜ trùng ca kết nối', () => {
  const sched = {
    weekly: [],
    trials: [
      { date: '2026-12-08', startTime: '10:00', endTime: '10:30', status: 'PENDING', tutorName: 'cô X' },
      { date: '2026-12-08', startTime: '15:00', endTime: '15:30', status: 'PENDING', tutorName: 'cô Z' },
      { date: '2026-12-15', startTime: '10:00', endTime: '10:30', status: 'CONFIRMED', tutorName: 'cô Y' }
    ]
  };
  const clashes = pendingTrialClashes(sched, [{ dayOfWeek: TUE, startTime: '10:00' }], 90, TODAY);
  assert.deepEqual(clashes.map(t => t.tutorName), ['cô X']);
  assert.deepEqual(pendingTrialClashes(sched, [{ dayOfWeek: TUE, startTime: '11:30' }], 90, TODAY), []);
  assert.deepEqual(pendingTrialClashes(null, [{ dayOfWeek: TUE, startTime: '10:00' }], 90, TODAY), []);
});

test('Lịch gia sư: cả ca không được đè lên lịch bận của gia sư (giờ 12:00 mất khi 12:30 đã có người)', () => {
  const tutor = {
    availabilities: [{ dayOfWeek: 2, startTime: '10:30', endTime: '20:30' }],
    classSchedules: [],
    lockedSlots: [
      { dayOfWeek: 2, startTime: '12:30', endTime: '14:00' },
      { dayOfWeek: 2, startTime: '20:00', endTime: '21:30' }
    ]
  };
  const starts = connectStartTimes(tutor, 2, 90).map(toHHMM);
  assert.deepEqual(starts, ['10:30', '11:00', '14:00', '14:30', '15:00', '15:30', '16:00', '16:30', '17:00', '17:30', '18:00', '18:30']);
  // Ca 30 phút: 12:00 (kết thúc 12:30, nối tiếp) chọn được
  assert.ok(connectStartTimes(tutor, 2, 30).map(toHHMM).includes('12:00'));
  assert.ok(!connectStartTimes(tutor, 2, 30).map(toHHMM).includes('12:30'));
});
