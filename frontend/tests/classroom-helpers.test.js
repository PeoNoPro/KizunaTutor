import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  classroomStatusLabel,
  fileTypeLabel,
  formatDateVi,
  fileExtension,
  validateMaterialFile,
  validateMaterialFields,
  validateClassroomTitle,
  friendlyErrorMessage,
  escapeHtml,
  MAX_MATERIAL_SIZE_BYTES,
  INVALID_FILE_MESSAGE,
  UNSUPPORTED_FORMAT_MESSAGE,
  isMembershipLockedError,
  notifyUnlessMembershipGate
} from '../js/classroom-helpers.js';

test('nhãn trạng thái lớp bằng tiếng Việt, không lộ enum', () => {
  assert.equal(classroomStatusLabel('ACTIVE'), 'Đang hoạt động');
  assert.equal(classroomStatusLabel('PAUSED'), 'Không xác định'); // nghiệp vụ không có lớp tạm dừng
  assert.equal(classroomStatusLabel('COMPLETED'), 'Đã hoàn thành');
  assert.equal(classroomStatusLabel('CLOSED'), 'Đã đóng');
  assert.equal(classroomStatusLabel('WHATEVER'), 'Không xác định');
  assert.equal(classroomStatusLabel(undefined), 'Không xác định');
});

test('nhãn loại tệp', () => {
  assert.equal(fileTypeLabel('PDF'), 'Tài liệu PDF');
  assert.equal(fileTypeLabel('MP3'), 'Âm thanh MP3');
  assert.equal(fileTypeLabel(null), 'Tệp tài liệu');
});

test('định dạng ngày vi-VN và an toàn với giá trị rỗng', () => {
  assert.equal(formatDateVi('2026-11-03T10:00:00Z'), '03/11/2026');
  assert.equal(formatDateVi(null), '');
  assert.equal(formatDateVi('không phải ngày'), '');
});

test('đuôi tệp', () => {
  assert.equal(fileExtension('Bai.PDF'), 'pdf');
  assert.equal(fileExtension('a.b.jpeg'), 'jpeg');
  assert.equal(fileExtension('khongduoi'), '');
  assert.equal(fileExtension('cham.'), '');
});

test('kiểm tệp phía trình duyệt', () => {
  assert.equal(validateMaterialFile({ name: 'a.pdf', size: 100 }), null);
  assert.equal(validateMaterialFile({ name: 'a.mp3', size: MAX_MATERIAL_SIZE_BYTES }), null);
  assert.equal(validateMaterialFile({ name: 'a.pdf', size: MAX_MATERIAL_SIZE_BYTES + 1 }), INVALID_FILE_MESSAGE);
  assert.equal(validateMaterialFile({ name: 'a.mp4', size: 100 }), UNSUPPORTED_FORMAT_MESSAGE);
  assert.match(validateMaterialFile({ name: 'a.pdf', size: 0 }), /không có nội dung/);
  assert.equal(validateMaterialFile(null), 'Vui lòng chọn tệp tài liệu.');
  assert.equal(validateMaterialFile(null, { required: false }), null);
});

test('kiểm trường tài liệu', () => {
  assert.deepEqual(validateMaterialFields({ title: 'Bài 1', description: '' }), {});
  assert.ok(validateMaterialFields({ title: '   ' }).title);
  assert.ok(validateMaterialFields({ title: 'a'.repeat(151) }).title);
  assert.equal(validateMaterialFields({ title: 'a'.repeat(150) }).title, undefined);
  assert.ok(validateMaterialFields({ title: 'x', description: 'a'.repeat(1001) }).description);
});

test('kiểm tên lớp', () => {
  assert.equal(validateClassroomTitle('Lớp N4'), null);
  assert.ok(validateClassroomTitle(''));
  assert.ok(validateClassroomTitle('a'.repeat(151)));
});

test('thông điệp lỗi thân thiện, không chứa mã HTTP', () => {
  assert.equal(friendlyErrorMessage({ userMessage: 'Lớp học không còn hoạt động.' }), 'Lớp học không còn hoạt động.');
  for (const status of [401, 403, 404, 500, undefined]) {
    const msg = friendlyErrorMessage({ status });
    assert.ok(msg.length > 0);
    assert.doesNotMatch(msg, /\d{3}|HTTP|error/i);
  }
  assert.ok(friendlyErrorMessage(new TypeError('Failed to fetch')).startsWith('Không thể kết nối'));
});

test('escape HTML chống chèn mã', () => {
  assert.equal(escapeHtml('<img src=x onerror="a">'), '&lt;img src=x onerror=&quot;a&quot;&gt;');
  assert.equal(escapeHtml(null), '');
});

import { decodeJwtPayload, resolveRole, roleDeniedHtml, CLASSROOM_HOME_BY_ROLE } from '../js/classroom-helpers.js';

function fakeJwt(payload) {
  const b64url = (obj) => Buffer.from(JSON.stringify(obj), 'utf8').toString('base64')
    .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `${b64url({ alg: 'HS256' })}.${b64url(payload)}.chu-ky`;
}

test('đọc vai trò từ token (kể cả tên tiếng Việt), dự phòng bằng kizuna_user', () => {
  const token = fakeJwt({ role: 'ROLE_TUTOR', fullName: 'Yamada Kenji (Gia Sư)' });
  assert.equal(decodeJwtPayload(token).fullName, 'Yamada Kenji (Gia Sư)');
  assert.equal(resolveRole(token, null), 'ROLE_TUTOR');
  assert.equal(resolveRole(fakeJwt({ sub: 'a' }), JSON.stringify({ role: 'ROLE_LEARNER' })), 'ROLE_LEARNER');
  assert.equal(resolveRole('khong-phai-token', '{hỏng'), null);
  assert.equal(resolveRole(null, null), null);
});

test('token ưu tiên hơn kizuna_user khi hai nguồn khác nhau', () => {
  const token = fakeJwt({ role: 'ROLE_LEARNER' });
  assert.equal(resolveRole(token, JSON.stringify({ role: 'ROLE_TUTOR' })), 'ROLE_LEARNER');
});

test('thông báo sai vai trò có nút về đúng trang, không lộ mã vai trò', () => {
  const html = roleDeniedHtml('Quản lý lớp học', 'gia sư', 'ROLE_LEARNER');
  assert.ok(html.includes(CLASSROOM_HOME_BY_ROLE.ROLE_LEARNER));
  assert.ok(html.includes('Lớp học của tôi'));
  assert.doesNotMatch(html, /ROLE_/);
  const adminHtml = roleDeniedHtml('Lớp học của tôi', 'học viên', 'ROLE_ADMIN');
  assert.ok(!adminHtml.includes('/pages/'));
  assert.ok(adminHtml.includes('Đăng nhập bằng tài khoản khác'));
});

import {
  dayOfWeekLabel,
  shortTime,
  durationLabel,
  sortSchedules,
  summarizeSchedules,
  validateScheduleSlot,
  sessionDurationError,
  minutesToTime,
  startTimeOptions,
  endTimeOptions,
  pickEndTime,
  validateScheduleList
} from '../js/classroom-helpers.js';

test('nhãn thứ và giờ của lịch học', () => {
  assert.equal(dayOfWeekLabel(1), 'Thứ Hai');
  assert.equal(dayOfWeekLabel(7), 'Chủ nhật');
  assert.equal(dayOfWeekLabel(9), '');
  assert.equal(shortTime('19:00:00'), '19:00');
  assert.equal(shortTime('7:05'), '07:05');
  assert.equal(durationLabel('19:00', '20:30'), '1 giờ 30 phút');
  assert.equal(durationLabel('19:00', '19:45'), '45 phút');
});

test('sắp xếp và tóm tắt lịch học theo thứ rồi giờ', () => {
  const list = [
    { dayOfWeek: 5, startTime: '18:00', endTime: '19:00' },
    { dayOfWeek: 1, startTime: '19:00', endTime: '20:30' }
  ];
  assert.deepEqual(sortSchedules(list).map((s) => s.dayOfWeek), [1, 5]);
  assert.equal(summarizeSchedules(list), 'T2 19:00–20:30 · T6 18:00–19:00');
  assert.equal(summarizeSchedules([]), '');
});

test('kiểm tra một buổi học khớp quy tắc máy chủ', () => {
  assert.equal(validateScheduleSlot({ dayOfWeek: 1, startTime: '19:00', endTime: '20:30' }), null);
  assert.match(validateScheduleSlot({ dayOfWeek: null, startTime: '19:00', endTime: '20:00' }), /chọn thứ/);
  assert.match(validateScheduleSlot({ dayOfWeek: 2, startTime: '', endTime: '20:00' }), /giờ bắt đầu/);
  assert.match(validateScheduleSlot({ dayOfWeek: 2, startTime: '20:00', endTime: '19:00' }), /sau giờ bắt đầu/);
  assert.match(validateScheduleSlot({ dayOfWeek: 2, startTime: '19:00', endTime: '19:55' }), /60 phút đến 120 phút/);
  assert.match(validateScheduleSlot({ dayOfWeek: 2, startTime: '08:00', endTime: '10:05' }), /60 phút đến 120 phút/);
  assert.equal(validateScheduleSlot({ dayOfWeek: 2, startTime: '08:00', endTime: '09:00' }), null);
  assert.equal(validateScheduleSlot({ dayOfWeek: 2, startTime: '08:00', endTime: '10:00' }), null);
});

test('chọn giờ: 24 giờ, nấc 30 phút, giờ kết thúc cách 60 – 120 phút', () => {
  assert.equal(minutesToTime(450), '07:30');
  const starts = startTimeOptions();
  assert.equal(starts[0], '06:00');
  assert.equal(starts.at(-1), '22:00');
  assert.ok(starts.includes('07:00') && starts.includes('07:30') && !starts.includes('07:15'));
  assert.ok(starts.every((t) => /^\d{2}:(00|30)$/.test(t)));
  // Giờ cũ lệch nấc vẫn được giữ để không bị đổi ngầm
  assert.ok(startTimeOptions('18:45').includes('18:45'));

  assert.deepEqual(endTimeOptions('19:00'), ['20:00', '20:30', '21:00']);
  assert.deepEqual(endTimeOptions('22:00'), ['23:00', '23:30']);
  assert.deepEqual(endTimeOptions(''), []);
  assert.deepEqual(endTimeOptions('18:00', '19:15'), ['19:00', '19:15', '19:30', '20:00']);
  assert.deepEqual(endTimeOptions('18:00', '18:45'), ['19:00', '19:30', '20:00']);

  assert.equal(pickEndTime('19:00'), '20:30');
  assert.equal(pickEndTime('20:00', '18:00', '20:00'), '22:00');
  assert.equal(pickEndTime('22:00'), '23:30');
});

test('thời lượng buổi khi dời / thêm buổi: 60 – 120 phút', () => {
  assert.equal(sessionDurationError('18:00', '19:30'), null);
  assert.equal(sessionDurationError('18:00', '19:00'), null);
  assert.equal(sessionDurationError('18:00', '20:00'), null);
  assert.match(sessionDurationError('18:00', '18:45'), /60 phút đến 120 phút/);
  assert.match(sessionDurationError('18:00', '20:30'), /60 phút đến 120 phút/);
  assert.equal(sessionDurationError('', '20:00'), null);
});

test('danh sách buổi học: bắt buộc có, không trùng giờ', () => {
  assert.match(validateScheduleList([]), /ít nhất một buổi/);
  assert.equal(validateScheduleList([
    { dayOfWeek: 3, startTime: '09:00', endTime: '10:00' },
    { dayOfWeek: 3, startTime: '10:00', endTime: '11:00' }
  ]), null);
  assert.match(validateScheduleList([
    { dayOfWeek: 3, startTime: '09:00', endTime: '10:00' },
    { dayOfWeek: 3, startTime: '09:30', endTime: '11:00' }
  ]), /trùng giờ/);
});

import { validateMaterialFiles, formatFileSize, MAX_FILES_PER_UPLOAD } from '../js/classroom-helpers.js';

test('nhiều tệp: tối đa 5, có DOC/DOCX, báo lỗi kèm tên tệp', () => {
  assert.equal(validateMaterialFiles([], { required: false }), null);
  assert.match(validateMaterialFiles([], { required: true }), /ít nhất một tệp/);
  assert.equal(validateMaterialFiles([{ name: 'a.docx', size: 100 }, { name: 'b.doc', size: 100 }, { name: 'c.pdf', size: 100 }]), null);
  const many = Array.from({ length: MAX_FILES_PER_UPLOAD + 1 }, (_, i) => ({ name: `f${i}.pdf`, size: 10 }));
  assert.match(validateMaterialFiles(many), /Tối đa 5 tệp/);
  assert.match(validateMaterialFiles([{ name: 'a.pdf', size: 10 }], { existing: 5 }), /Tối đa 5 tệp/);
  assert.match(validateMaterialFiles([{ name: 'virus.exe', size: 10 }]), /^Tệp "virus\.exe": /);
  // Báo MỌI tệp lỗi, mỗi tệp một dòng
  const many2 = validateMaterialFiles([{ name: 'ok.pdf', size: 10 }, { name: 'a.exe', size: 10 }, { name: 'to.docx', size: 26 * 1024 * 1024 }]);
  assert.deepEqual(many2.split('\n').map((l) => l.slice(0, 14)), ['Tệp "a.exe": Đ', 'Tệp "to.docx":']);
  assert.match(validateMaterialFiles([{ name: 'to.pdf', size: 26 * 1024 * 1024 }]), /25 MB/);
});

test('định dạng dung lượng tệp', () => {
  assert.equal(formatFileSize(512), '1 KB');
  assert.equal(formatFileSize(350 * 1024), '350 KB');
  assert.equal(formatFileSize(1.5 * 1024 * 1024), '1,5 MB');
});

import { courseCardLines } from '../js/classroom-helpers.js';

test('thẻ lớp: thời gian học theo ngày bắt đầu khóa, lớp cũ dùng ngày mở lớp', () => {
  const c = { courseStartDate: '2026-11-20', courseEndDate: '2027-01-15', totalSessions: 16, startedSessions: 3, createdAt: '2026-11-12T08:00:00Z' };
  assert.deepEqual(courseCardLines(c), { period: '20/11/2026 → dự kiến 15/01/2027', progress: 'Đã học 3/16 buổi' });
  assert.deepEqual(courseCardLines({ createdAt: '2026-11-12T08:00:00Z' }), { period: 'Bắt đầu 12/11/2026', progress: null });
  assert.equal(courseCardLines({ courseStartDate: '2026-11-20', totalSessions: 4 }).progress, 'Đã học 0/4 buổi');
});

const MEMBERSHIP_403 = { status: 403, message: 'Bạn cần đăng ký gói hội viên còn hiệu lực để sử dụng chức năng này.' };
const fakeDoc = (hasGate) => ({ querySelector: (sel) => (hasGate && sel === '[data-membership-gate]' ? {} : null) });
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

test('nhận đúng lỗi 403 "cần gói hội viên"; lỗi khác không tính', () => {
  assert.equal(isMembershipLockedError(MEMBERSHIP_403), true);
  assert.equal(isMembershipLockedError({ status: 403, message: 'Bạn không có quyền truy cập lớp học này.' }), false);
  assert.equal(isMembershipLockedError({ status: 409, message: 'Gói hội viên ...' }), false);
  assert.equal(isMembershipLockedError(null), false);
});

test('lỗi thường hiện thông báo ngay; lỗi gói hội viên chỉ hiện khi trang không có thẻ khóa', async () => {
  let shown = 0;
  notifyUnlessMembershipGate({ status: 500, message: 'Lỗi' }, () => shown++, { doc: fakeDoc(true), waitMs: 5 });
  assert.equal(shown, 1);

  notifyUnlessMembershipGate(MEMBERSHIP_403, () => shown++, { doc: fakeDoc(true), waitMs: 5 });
  await wait(20);
  assert.equal(shown, 1, 'đã có thẻ khóa thì không hiện toast trùng');

  notifyUnlessMembershipGate(MEMBERSHIP_403, () => shown++, { doc: fakeDoc(false), waitMs: 5 });
  await wait(20);
  assert.equal(shown, 2, 'không có thẻ khóa thì vẫn báo cho gia sư');
});

import { createModeOptions } from '../js/classroom-helpers.js';

test('tạo lớp: luôn cho cả hai hình thức, điền sẵn theo hình thức học viên chọn khi kết nối', () => {
  const offline = createModeOptions({ learningMode: 'OFFLINE', allowedModes: ['OFFLINE'] });
  assert.deepEqual(offline.modes, ['ONLINE', 'OFFLINE']);
  assert.equal(offline.mode, 'OFFLINE');
  assert.match(offline.note, /Học viên chọn học trực tiếp khi kết nối\. Bạn vẫn đổi được/);
  const online = createModeOptions({ learningMode: 'ONLINE' });
  assert.equal(online.mode, 'ONLINE');
  assert.match(online.note, /học online/);
});

test('tạo lớp: kết nối kiểu cũ → mặc định online, không ghi chú, không phụ thuộc bài đăng', () => {
  const legacy = createModeOptions({ learningMode: null, allowedModes: ['OFFLINE'] });
  assert.deepEqual(legacy.modes, ['ONLINE', 'OFFLINE']);
  assert.equal(legacy.mode, 'ONLINE');
  assert.equal(legacy.note, '');
  assert.equal(createModeOptions({}).mode, 'ONLINE');
  assert.equal(createModeOptions({ learningMode: 'XYZ' }).mode, 'ONLINE');
});

import { deliveryProposalPhrase, deliveryNeedsConsent } from '../js/classroom-helpers.js';

test('đề nghị đổi hình thức học nói đúng việc: sang online kèm link, sang trực tiếp, đổi địa điểm', () => {
  assert.equal(deliveryProposalPhrase({ learningMode: 'ONLINE', meetingLink: 'https://zoom.us/j/1' }, 'OFFLINE'),
    'chuyển sang học online, link phòng học: https://zoom.us/j/1');
  assert.equal(deliveryProposalPhrase({ learningMode: 'OFFLINE', locationDetails: 'Thư viện' }, 'ONLINE'),
    'chuyển sang học trực tiếp tại Thư viện');
  assert.equal(deliveryProposalPhrase({ learningMode: 'OFFLINE', locationDetails: 'Thư viện' }, 'OFFLINE'),
    'đổi địa điểm học sang Thư viện');
  assert.equal(deliveryProposalPhrase(null, 'ONLINE'), '');
});

test('sửa hình thức học: đổi online ↔ trực tiếp hoặc đổi địa điểm cần học viên đồng ý, chỉ đổi link thì không', () => {
  const online = { learningMode: 'ONLINE', meetingLink: 'https://a' };
  const offline = { learningMode: 'OFFLINE', locationDetails: 'Nhà học viên' };
  assert.equal(deliveryNeedsConsent(online, { learningMode: 'ONLINE' }), false);
  assert.equal(deliveryNeedsConsent(online, { learningMode: 'OFFLINE', locationDetails: 'X' }), true);
  assert.equal(deliveryNeedsConsent(offline, { learningMode: 'ONLINE' }), true);
  assert.equal(deliveryNeedsConsent(offline, { learningMode: 'OFFLINE', locationDetails: ' Nhà học viên ' }), false);
  assert.equal(deliveryNeedsConsent(offline, { learningMode: 'OFFLINE', locationDetails: 'Thư viện' }), true);
});

import { isConfirmExpired, msUntilNextConfirmDeadline, unconfirmedHintText } from '../js/classroom-helpers.js';

test('lớp chờ xác nhận quá hạn → coi là hết hạn, ẩn Đồng ý / Từ chối', () => {
  const now = Date.parse('2026-12-09T10:00:00Z');
  assert.equal(isConfirmExpired({ status: 'PENDING_CONFIRM', confirmDeadline: '2026-12-09T09:59:00Z' }, now), true);
  assert.equal(isConfirmExpired({ status: 'PENDING_CONFIRM', confirmDeadline: '2026-12-09T10:30:00Z' }, now), false);
  assert.equal(isConfirmExpired({ status: 'ACTIVE', confirmDeadline: '2026-12-09T09:00:00Z' }, now), false);
  assert.equal(isConfirmExpired({ status: 'PENDING_CONFIRM' }, now), false);
});

test('hẹn tải lại đúng hạn xác nhận gần nhất còn chưa qua', () => {
  const now = Date.parse('2026-12-09T10:00:00Z');
  const list = [
    { status: 'PENDING_CONFIRM', confirmDeadline: '2026-12-09T09:00:00Z' },
    { status: 'PENDING_CONFIRM', confirmDeadline: '2026-12-09T10:05:00Z' },
    { status: 'PENDING_CONFIRM', confirmDeadline: '2026-12-09T11:00:00Z' },
    { status: 'ACTIVE', confirmDeadline: '2026-12-09T10:01:00Z' }
  ];
  assert.equal(msUntilNextConfirmDeadline(list, now), 5 * 60 * 1000);
  assert.equal(msUntilNextConfirmDeadline([], now), null);
});

test('form tạo lớp nhắc khi lớp trước đã đóng do quá hạn xác nhận', () => {
  assert.equal(unconfirmedHintText({}), '');
  assert.match(unconfirmedHintText({ lastUnconfirmedAt: '2026-12-09T03:00:00Z' }), /đã đóng do quá hạn xác nhận \(09\/12\)/);
});

import { stoppedReason, STOPPED_NOTE } from '../js/classroom-helpers.js';

test('lớp bị từ chối kiểu "không muốn học nữa": nhận ra và tách lý do', () => {
  assert.equal(STOPPED_NOTE, 'Học viên không muốn tiếp tục học');
  assert.equal(stoppedReason('Học viên không muốn tiếp tục học'), '');
  assert.equal(stoppedReason('Học viên không muốn tiếp tục học. Lý do: Em đã tìm được lớp khác'), 'Em đã tìm được lớp khác');
  assert.equal(stoppedReason('Muốn mỗi buổi 60 phút'), null);
  assert.equal(stoppedReason(null), null);
});

import { scheduleLines, pendingCourseDetail } from '../js/classroom-helpers.js';

test('lịch hằng tuần: mỗi buổi một dòng, sắp theo thứ, có thể kèm thời lượng', () => {
  const list = [
    { dayOfWeek: 6, startTime: '15:00', endTime: '16:30' },
    { dayOfWeek: 2, startTime: '19:30', endTime: '21:00' }
  ];
  assert.deepEqual(scheduleLines(list), ['Thứ Ba · 19:30 – 21:00', 'Thứ Bảy · 15:00 – 16:30']);
  assert.match(scheduleLines(list, { withDuration: true })[0], /^Thứ Ba · 19:30 – 21:00 \(.+\)$/);
});

test('chi tiết lớp chờ xác nhận: đủ thông tin để học viên quyết định', () => {
  const rows = pendingCourseDetail({
    tutorName: 'Lê Hoàng Long', courseStartDate: '2026-12-09', courseEndDate: '2027-02-02', totalSessions: 24,
    schedules: [{ dayOfWeek: 2, startTime: '19:30', endTime: '21:00' }],
    learningMode: 'ONLINE', meetingLink: 'https://meet.google.com/x', confirmDeadline: '2026-12-10T16:39:00Z'
  });
  const byLabel = Object.fromEntries(rows.map((r) => [r.label, r.lines]));
  assert.deepEqual(byLabel['Gia sư'], ['Lê Hoàng Long']);
  assert.deepEqual(byLabel['Tổng số buổi'], ['24 buổi']);
  assert.equal(byLabel['Lịch học hằng tuần'].length, 1);
  assert.deepEqual(byLabel['Hình thức học'], ['Học online', 'Link phòng học: https://meet.google.com/x']);
  assert.ok(byLabel['Hạn xác nhận']);
  assert.ok(!('Tài liệu' in byLabel), 'không hiện tài liệu / tiến độ cho lớp chưa bắt đầu');
  const offline = Object.fromEntries(pendingCourseDetail({ learningMode: 'OFFLINE', locationDetails: '12 Lê Lợi' }).map((r) => [r.label, r.lines]));
  assert.deepEqual(offline['Hình thức học'], ['Học trực tiếp', 'Địa điểm: 12 Lê Lợi']);
  assert.deepEqual(pendingCourseDetail(null), []);
});

import { connectionChangeColumns } from '../js/classroom-helpers.js';

test('so sánh lịch: buổi bị bỏ / mới thêm được đánh dấu, buổi giữ nguyên thì không', () => {
  const col = connectionChangeColumns({
    field: 'Lịch học',
    requested: ['Thứ Ba 19:30–21:00', 'Thứ Sáu 10:30–12:00', 'Thứ Bảy 15:00–16:30'],
    actual: ['Thứ Sáu 10:30–12:00', 'Thứ Bảy 13:30–15:00']
  });
  assert.equal(col.field, 'Lịch học');
  assert.deepEqual(col.requested.map((x) => x.changed), [true, false, true]);
  assert.deepEqual(col.actual.map((x) => x.changed), [false, true]);
  assert.deepEqual(connectionChangeColumns(null), { field: '', requested: [], actual: [] });
});

import { ymdToVi, firstNewSessionDate, keptChangeLine } from '../js/classroom-helpers.js';

test('đổi lịch cố định: buổi đã dời / hủy được giữ, lịch mới áp dụng từ tuần sau', () => {
  assert.equal(ymdToVi('2026-12-14'), '14/12/2026');
  assert.equal(ymdToVi(''), '');
  // Tuần bắt đầu Thứ Hai 28/12/2026: Thứ Tư = 30/12, Chủ nhật = 03/01/2027
  assert.equal(firstNewSessionDate('2026-12-28', 3), '2026-12-30');
  assert.equal(firstNewSessionDate('2026-12-28', 7), '2027-01-03');
  assert.equal(firstNewSessionDate(null, 3), '');
  assert.equal(keptChangeLine({ originalDate: '2026-12-14', newDate: '2026-12-19', startTime: '19:00', endTime: '20:30', cancelled: false }),
    'Thứ Hai 14/12/2026: đã dời sang Thứ Bảy 19/12/2026, 19:00 – 20:30');
  assert.equal(keptChangeLine({ originalDate: '2026-12-21', cancelled: true }), 'Thứ Hai 21/12/2026: đã hủy');
  // Buổi hằng tuần chưa áp dụng ngay thì ghi rõ từ ngày nào
  assert.deepEqual(scheduleLines([{ dayOfWeek: 3, startTime: '19:00', endTime: '20:30', startsFrom: '2026-12-30' }]),
    ['Thứ Tư · 19:00 – 20:30 · từ 30/12/2026']);
});

import { isOpenedClass, sortClassesForList, defaultClassFilter, classListView } from '../js/classroom-helpers.js';

test('trang tổng hợp chỉ tính lớp đã mở (đang hoạt động / đã hoàn thành)', () => {
  assert.equal(isOpenedClass({ status: 'ACTIVE' }), true);
  assert.equal(isOpenedClass({ status: 'COMPLETED' }), true);
  // Học viên từ chối, gia sư hủy, quá hạn xác nhận, đang chờ xác nhận: chưa từng hoạt động
  assert.equal(isOpenedClass({ status: 'CLOSED' }), false);
  assert.equal(isOpenedClass({ status: 'PENDING_CONFIRM' }), false);
  assert.equal(isOpenedClass(null), false);
});

test('danh sách lớp: chờ xác nhận lên đầu, rồi đang hoạt động, đã hoàn thành, đã đóng (cùng nhóm giữ thứ tự)', () => {
  const list = [
    { id: 1, status: 'COMPLETED' }, { id: 2, status: 'ACTIVE' }, { id: 3, status: 'PENDING_CONFIRM' },
    { id: 4, status: 'ACTIVE' }, { id: 5, status: 'COMPLETED' }
  ];
  assert.deepEqual(sortClassesForList(list).map((c) => c.id), [3, 2, 4, 1, 5]);
  assert.deepEqual(sortClassesForList([{ id: 9, status: 'CLOSED' }, ...list]).map((c) => c.id), [3, 2, 4, 1, 5, 9]);
  assert.deepEqual(sortClassesForList(null), []);
});

test('danh sách lớp: mục mở sẵn khi vào trang', () => {
  const active = { status: 'ACTIVE' };
  const pending = { status: 'PENDING_CONFIRM' };
  const done = { status: 'COMPLETED' };
  assert.equal(defaultClassFilter([done, active, pending]), 'active');
  // Học viên có lớp chờ xác nhận: mở mục đó trước (chỉ có 24 giờ để trả lời)
  assert.equal(defaultClassFilter([done, active, pending], { preferPending: true }), 'pending');
  assert.equal(defaultClassFilter([done, active], { preferPending: true }), 'active');
  // Chưa có lớp đang hoạt động: "Tất cả" để không ra trang trống
  assert.equal(defaultClassFilter([done, pending]), 'all');
  assert.equal(defaultClassFilter([]), 'all');
});

test('danh sách lớp: tìm không dấu theo tên lớp / tên người, đếm theo kết quả tìm, 6 lớp mỗi trang', () => {
  const list = [
    ...Array.from({ length: 8 }, (_, i) => ({ title: `N${i}`, status: 'ACTIVE', learnerName: 'Nguyễn Văn An' })),
    { title: 'Luyện thi Đức', status: 'COMPLETED', learnerName: 'Trần Bình' },
    { title: 'N1', status: 'CLOSED', learnerName: 'Lê Đức' }
  ];
  const first = classListView(list, { status: 'active' });
  assert.deepEqual(first.counts, { all: 10, active: 8, pending: 0, completed: 1, closed: 1 });
  assert.equal(first.items.length, 6);
  assert.equal(first.totalPages, 2);
  const second = classListView(list, { status: 'active', page: 1 });
  assert.equal(second.items.length, 2);
  // Trang vượt quá số trang thì về trang cuối
  assert.equal(classListView(list, { status: 'active', page: 9 }).page, 1);
  // Tìm đúng chữ tiếng Việt: "Đức" khớp tên lớp "Luyện thi Đức" và học viên "Lê Đức"; "duc" không dấu thì không khớp
  const found = classListView(list, { status: 'all', keyword: 'đức' });
  assert.deepEqual(found.items.map((c) => c.title), ['Luyện thi Đức', 'N1']);
  assert.deepEqual(found.counts, { all: 2, active: 0, pending: 0, completed: 1, closed: 1 });
  assert.equal(classListView(list, { status: 'all', keyword: 'duc' }).total, 0);
  // "ăn" khớp "Văn"; "an" chỉ khớp "An", không khớp "Văn" hay "Hoàng"
  const people = [
    { title: 'JLPT N3 - Long', status: 'ACTIVE', learnerName: 'Nguyễn Hoàng Long' },
    { title: 'Kèm 1:1', status: 'ACTIVE', learnerName: 'Nguyễn Văn An' },
    { title: 'N5', status: 'ACTIVE', learnerName: 'Trần Văn Bình' }
  ];
  assert.deepEqual(classListView(people, { keyword: 'an' }).items.map((c) => c.learnerName), ['Nguyễn Văn An']);
  assert.deepEqual(classListView(people, { keyword: 'ăn' }).items.map((c) => c.learnerName), ['Nguyễn Văn An', 'Trần Văn Bình']);
  assert.equal(classListView(people, { keyword: 'NGUYỄN' }).total, 2);
  assert.equal(classListView(people, { keyword: 'n3' }).total, 1);
  // Học viên tìm theo tên gia sư
  assert.equal(classListView([{ title: 'A', status: 'ACTIVE', tutorName: 'Sensei Yamada' }], { keyword: 'yamada', nameOf: (c) => c.tutorName }).total, 1);
});

test('isTitleChanged: tên giống tên cũ (kể cả khác khoảng trắng đầu/cuối) thì không cho lưu', async () => {
  const { isTitleChanged } = await import('../js/classroom-helpers.js');
  assert.equal(isTitleChanged('Lớp N5', 'Lớp N5'), false);
  assert.equal(isTitleChanged('Lớp N5', '  Lớp N5 '), false);
  assert.equal(isTitleChanged('Lớp N5', 'Lớp N4'), true);
  assert.equal(isTitleChanged('Lớp N5', ''), true);
});

test('canViewInBrowser: PDF, ảnh, âm thanh xem được; tệp Word tải về', async () => {
  const { canViewInBrowser, downloadBadgeHtml } = await import('../js/classroom-helpers.js');
  for (const name of ['a.pdf', 'B.PNG', 'c.jpg', 'd.mp3', 'e.webp']) assert.equal(canViewInBrowser(name), true, name);
  for (const name of ['Lý thuyết JPD (1).docx', 'x.DOC']) assert.equal(canViewInBrowser(name), false, name);
  assert.equal(canViewInBrowser(''), true, 'không rõ tên → mở như cũ');
  assert.match(downloadBadgeHtml('a.docx'), />download</);
  assert.equal(downloadBadgeHtml('a.pdf'), '');
});
