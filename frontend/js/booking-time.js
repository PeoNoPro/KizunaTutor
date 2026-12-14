/**
 * Hàm thời gian thuần cho lịch chọn giờ (không đụng DOM nên test được bằng node --test).
 * Quy ước: phút tính từ 00:00; thứ 1 = Chủ nhật ... 7 = Thứ bảy; ngày "YYYY-MM-DD" giờ Việt Nam.
 */

export const pad = (n) => String(n).padStart(2, '0');
export const toMinutes = (hhmm) => {
  const [h, m] = String(hhmm).split(':').map(Number);
  return h * 60 + m;
};
export const toHHMM = (minutes) => `${pad(Math.floor(minutes / 60))}:${pad(minutes % 60)}`;
export const fmtDM = (iso) => { const [, mo, d] = String(iso).split('-'); return `${d}/${mo}`; };
export const fmtDMY = (iso) => { const [y, mo, d] = String(iso).split('-'); return `${d}/${mo}/${y}`; };
export const todayIsoVN = () => new Date(Date.now() + 7 * 3600 * 1000).toISOString().slice(0, 10);
export const overlaps = (aStart, aEnd, bStart, bEnd) => aStart < bEnd && aEnd > bStart;

/** Các giờ bắt đầu (bước 30 phút) đủ chỗ cho một ca dài `duration` phút trong các khoảng trống cho trước. */
export function startTimesFrom(ranges, duration) {
  const starts = [];
  ranges.forEach(r => {
    for (let t = Math.ceil(r.start / 30) * 30; t + duration <= r.end && t + duration < 24 * 60; t += 30) {
      starts.push(t);
    }
  });
  return [...new Set(starts)].sort((a, b) => a - b);
}

// ---------------------------------------------------------------- Luật trùng giờ (dùng chung, test được)
// So CẢ khoảng thời gian: trùng khi bắt_đầu_mới < kết_thúc_cũ VÀ kết_thúc_mới > bắt_đầu_cũ; nối tiếp nhau không tính.

/** Giờ kết thúc dạng "HH:MM" → phút; "00:00" sau giờ bắt đầu nghĩa là nửa đêm (24:00). */
const endMinutes = (start, end) => { const e = toMinutes(end); return e <= start ? 24 * 60 : e; };
const dowOfIso = (iso) => { const [y, mo, d] = String(iso).split('-').map(Number); return new Date(Date.UTC(y, mo - 1, d)).getUTCDay() + 1; };

/**
 * Giờ bắt đầu chọn được cho ca kết nối dài `minutes` phút vào thứ `dow` (1 = Chủ nhật ... 7 = Thứ bảy):
 * giờ bắt đầu nằm trong lịch rảnh (còn ít nhất 30 phút rảnh) và CẢ CA không đè lên lịch bận của gia sư
 * (lịch lớp chính thức, ca đã nhận cho học viên khác), kết thúc trước nửa đêm.
 */
export function connectStartTimes(tutor, dow, minutes) {
  const ofDay = (list) => (list || []).filter(x => Number(x.dayOfWeek) === dow && x.startTime && x.endTime);
  const busy = [...ofDay(tutor.classSchedules), ...ofDay(tutor.lockedSlots)].map(b => {
    const start = toMinutes(b.startTime);
    return { start, end: endMinutes(start, b.endTime) };
  });
  const free = ofDay(tutor.availabilities).map(a => {
    const start = toMinutes(a.startTime);
    return { start, end: endMinutes(start, a.endTime) };
  });
  return startTimesFrom(free, 30)
    .filter(t => t + minutes < 24 * 60 && !busy.some(b => overlaps(t, t + minutes, b.start, b.end)));
}

/**
 * Một khung giờ (ca kết nối hằng tuần, hoặc buổi học thử vào `date`) so với lịch bận của học viên:
 *  - { blocked: lý do } nếu đè lên lớp đang mở / ca đã được gia sư đồng ý chưa mở lớp, hoặc (khi đặt học thử)
 *    học thử đang chờ / đã chốt cùng ngày;
 *  - { note: ghi chú } khi chọn ca kết nối đè lên một buổi học thử lẻ (không chặn: lớp bắt đầu sau buổi đó);
 *  - null nếu trống.
 * schedule: dữ liệu API connectionRequests.mySchedule(); date: "YYYY-MM-DD" khi đặt học thử, null khi chọn ca kết nối.
 */
export function learnerSlotStatus(schedule, { date = null, dow, start, minutes, todayIso = todayIsoVN() }) {
  if (!schedule) return null;
  const end = start + minutes;
  const day = date ? dowOfIso(date) : dow;
  const hit = (s, e) => { const bs = toMinutes(s); return overlaps(start, end, bs, endMinutes(bs, e)); };
  const weekly = (schedule.weekly || []).find(w => Number(w.dayOfWeek) === day && hit(w.startTime, w.endTime));
  if (weekly) return { blocked: `Bận: ${weekly.label} (${weekly.startTime}–${weekly.endTime})` };
  const trials = schedule.trials || [];
  if (date) {
    const t = trials.find(x => x.date === date && hit(x.startTime, x.endTime));
    return t ? { blocked: `Bận: học thử với ${t.tutorName} ngày ${fmtDM(t.date)} (${t.startTime}–${t.endTime})` } : null;
  }
  const clashes = trials.filter(x => x.date >= todayIso && dowOfIso(x.date) === day && hit(x.startTime, x.endTime));
  if (!clashes.length) return null;
  return {
    note: clashes.map(x => x.status === 'PENDING'
      ? `Bạn có học thử đang chờ với ${x.tutorName} ngày ${fmtDM(x.date)}; nếu gia sư này đồng ý, buổi học thử đó sẽ bị huỷ`
      : `Bạn có học thử ngày ${fmtDM(x.date)}, lớp sẽ bắt đầu từ tuần sau`).join('. ')
  };
}

/**
 * Buổi học thử ĐANG CHỜ DUYỆT của học viên rơi vào các ca kết nối sắp gửi (sẽ tự huỷ nếu gia sư đồng ý).
 * slots: [{ dayOfWeek, startTime: "HH:MM" }], minutes: thời lượng mỗi ca.
 */
export function pendingTrialClashes(schedule, slots, minutes, todayIso = todayIsoVN()) {
  if (!schedule) return [];
  return (schedule.trials || []).filter(t => t.status === 'PENDING' && t.date >= todayIso && (slots || []).some(s => {
    const start = toMinutes(s.startTime);
    const ts = toMinutes(t.startTime);
    return Number(s.dayOfWeek) === dowOfIso(t.date) && overlaps(start, start + minutes, ts, endMinutes(ts, t.endTime));
  }));
}
