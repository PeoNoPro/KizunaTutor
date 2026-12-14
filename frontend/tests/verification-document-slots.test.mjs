import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  REQUIRED_SLOTS, OPTIONAL_TYPES, REQUIRED_PROFILE_FIELDS, MSG_WARD_REQUIRED, documentsForSlot, otherIdentityDocuments,
  optionalDocuments, slotSatisfied, slotAcceptsUpload, nextDocumentTitle, slotDocumentTitle, optionalDocumentTitle,
  shortProvinceName, provinceOptions, wardOptions, addressLabel, addressFromChoice, choiceFromAddress
} from '../js/verification-document-slots.js';
import { VN_PROVINCES } from '../js/vn-address-data.js';

const front = REQUIRED_SLOTS.find((s) => s.key === 'identityFront');
const back = REQUIRED_SLOTS.find((s) => s.key === 'identityBack');
const japanese = REQUIRED_SLOTS.find((s) => s.key === 'japanese');
const doc = (type, title, extra = {}) => ({ id: title, type, title, status: 'PENDING', fileAvailable: true, ...extra });

test('mục bắt buộc: CCCD mặt trước, mặt sau, chứng chỉ tiếng Nhật; không bắt buộc chọn được 3 loại', () => {
  assert.deepEqual(REQUIRED_SLOTS.map((s) => s.key), ['identityFront', 'identityBack', 'japanese']);
  assert.deepEqual(OPTIONAL_TYPES.map(([t]) => t), ['DEGREE', 'TEACHING_CERTIFICATE', 'OTHER']);
  assert.equal(front.type, 'IDENTITY_DOCUMENT');
  assert.equal(back.type, 'IDENTITY_DOCUMENT');
  assert.notEqual(front.title, back.title);
});

test('trường bắt buộc khớp điều kiện nộp hồ sơ của máy chủ, không gồm số năm kinh nghiệm', () => {
  assert.deepEqual([...REQUIRED_PROFILE_FIELDS], ['fullName', 'phone', 'dateOfBirth', 'address', 'highestJlptLevel', 'bio']);
});

test('mặt trước / mặt sau nhận theo đúng tên; giấy tờ tùy thân tên khác nằm riêng', () => {
  const docs = [doc('IDENTITY_DOCUMENT', front.title), doc('IDENTITY_DOCUMENT', 'CCCD'), doc('JLPT_CERTIFICATE', 'N2')];
  assert.deepEqual(documentsForSlot(front, docs).map((d) => d.title), [front.title]);
  assert.deepEqual(documentsForSlot(back, docs), []);
  assert.deepEqual(otherIdentityDocuments(docs).map((d) => d.title), ['CCCD']);
  assert.equal(slotSatisfied(front, docs), true);
  assert.equal(slotSatisfied(back, docs), false);
});

test('mỗi mặt CCCD chỉ một tệp: có rồi thì không tải thêm, bị từ chối thì tải lại được', () => {
  assert.equal(slotAcceptsUpload(front, []), true);
  assert.equal(slotAcceptsUpload(front, [doc('IDENTITY_DOCUMENT', front.title)]), false);
  assert.equal(slotAcceptsUpload(front, [doc('IDENTITY_DOCUMENT', front.title, { status: 'REJECTED' })]), true);
  assert.equal(slotAcceptsUpload(japanese, [doc('JLPT_CERTIFICATE', japanese.title)]), true);
  assert.equal(slotDocumentTitle(front, [doc('IDENTITY_DOCUMENT', front.title, { status: 'REJECTED' })]), front.title);
});

test('chứng chỉ tiếng Nhật khác JLPT nằm trong mục chứng chỉ và được tính đủ', () => {
  const docs = [doc('OTHER_JAPANESE_CERTIFICATE', 'NAT-TEST')];
  assert.equal(documentsForSlot(japanese, docs).length, 1);
  assert.equal(slotSatisfied(japanese, docs), true);
});

test('giấy tờ bị từ chối hoặc mất tệp không tính đủ', () => {
  assert.equal(slotSatisfied(japanese, [doc('JLPT_CERTIFICATE', 'a', { status: 'REJECTED' })]), false);
  assert.equal(slotSatisfied(japanese, [doc('JLPT_CERTIFICATE', 'a', { fileAvailable: false })]), false);
  assert.equal(slotSatisfied(japanese, [doc('JLPT_CERTIFICATE', 'a', { status: 'VERIFIED' })]), true);
});

test('tên tự đặt: chứng chỉ đánh số, giấy tờ không bắt buộc theo loại đã chọn', () => {
  assert.equal(slotDocumentTitle(japanese, []), 'Chứng chỉ năng lực tiếng Nhật');
  assert.equal(slotDocumentTitle(japanese, [doc('JLPT_CERTIFICATE', 'Chứng chỉ năng lực tiếng Nhật')]), 'Chứng chỉ năng lực tiếng Nhật (2)');
  assert.equal(nextDocumentTitle('Bằng cấp', ['DEGREE'], [doc('DEGREE', 'Bằng cấp'), doc('DEGREE', 'Bằng cấp (2)')]), 'Bằng cấp (3)');
  assert.equal(optionalDocumentTitle('TEACHING_CERTIFICATE', []), 'Chứng chỉ sư phạm');
  assert.equal(optionalDocumentTitle('', []), null);
  assert.equal(optionalDocumentTitle('IDENTITY_DOCUMENT', []), null);
  assert.deepEqual(optionalDocuments([doc('DEGREE', 'x'), doc('IDENTITY_DOCUMENT', 'y'), doc('OTHER', 'z')]).map((d) => d.type), ['DEGREE', 'OTHER']);
});

test('danh sách tỉnh tên ngắn, phường theo đúng tỉnh, chữ hiện trong một ô', () => {
  assert.equal(shortProvinceName('Thành phố Hà Nội'), 'Hà Nội');
  assert.equal(shortProvinceName('Tỉnh Bắc Ninh'), 'Bắc Ninh');
  assert.equal(provinceOptions(VN_PROVINCES).length, 34);
  const wards = wardOptions(VN_PROVINCES, 'Hà Nội');
  assert.equal(wards.length, 126);
  assert.ok(wards.includes('Phường Hai Bà Trưng'));
  assert.deepEqual(wardOptions(VN_PROVINCES, ''), []);
  assert.equal(addressLabel('Hà Nội', 'Phường Hai Bà Trưng'), 'Phường Hai Bà Trưng, Hà Nội');
  assert.equal(addressLabel('Hà Nội', ''), 'Hà Nội');
  assert.equal(addressLabel('', ''), '');
});

test('ghép địa chỉ từ lựa chọn: đủ thì lưu, thiếu phường thì báo lỗi, bỏ trống thì lưu rỗng', () => {
  assert.deepEqual(addressFromChoice(VN_PROVINCES, 'Hà Nội', 'Phường Hai Bà Trưng'),
    { value: 'Phường Hai Bà Trưng, Thành phố Hà Nội', error: null });
  assert.deepEqual(addressFromChoice(VN_PROVINCES, 'Hà Nội', ''), { value: '', error: MSG_WARD_REQUIRED });
  assert.equal(addressFromChoice(VN_PROVINCES, 'Hà Nội', 'Phường Không Có').error, MSG_WARD_REQUIRED);
  assert.deepEqual(addressFromChoice(VN_PROVINCES, '', ''), { value: '', error: null });
});

test('tách địa chỉ đã lưu: khớp thì chọn sẵn, gõ tự do hoặc có số nhà thì nhắc chọn lại', () => {
  assert.deepEqual(choiceFromAddress(VN_PROVINCES, 'Phường Hai Bà Trưng, Thành phố Hà Nội'),
    { province: 'Hà Nội', ward: 'Phường Hai Bà Trưng', needsReview: false });
  assert.deepEqual(choiceFromAddress(VN_PROVINCES, ''), { province: '', ward: '', needsReview: false });
  const onlyProvince = choiceFromAddress(VN_PROVINCES, 'Hà Nội');
  assert.equal(onlyProvince.province, 'Hà Nội');
  assert.equal(onlyProvince.needsReview, true);
  assert.equal(choiceFromAddress(VN_PROVINCES, 'Số 12 Phố Huế, Phường Hai Bà Trưng, Thành phố Hà Nội').needsReview, true);
  assert.equal(choiceFromAddress(VN_PROVINCES, '123 abc xyz').needsReview, true);
  const { value } = addressFromChoice(VN_PROVINCES, 'Hà Nội', 'Phường Bạch Mai');
  assert.deepEqual(choiceFromAddress(VN_PROVINCES, value), { province: 'Hà Nội', ward: 'Phường Bạch Mai', needsReview: false });
});

import { profileStepErrors, missingRequiredSlots, UPDATE_UPLOAD_CHOICES, uploadTarget } from '../js/verification-document-slots.js';

const fullProfile = { fullName: 'Nguyễn Văn A', phone: '0905123456', dateOfBirth: '1995-05-01',
  address: 'Phường Hai Bà Trưng, Thành phố Hà Nội', highestJlptLevel: 'N2', bio: 'Giáo viên tiếng Nhật nhiều năm kinh nghiệm.' };

test('bước 1: đủ thông tin thì không lỗi; thiếu từng trường thì báo đúng câu của máy chủ', () => {
  assert.deepEqual(profileStepErrors(fullProfile, '2026-11-30'), {});
  const e = profileStepErrors({}, '2026-11-30');
  assert.deepEqual(Object.keys(e).sort(), ['address', 'bio', 'dateOfBirth', 'fullName', 'highestJlptLevel', 'phone']);
  assert.equal(e.address, 'Vui lòng chọn địa chỉ.');
  assert.equal(profileStepErrors({ ...fullProfile, phone: '12345' }, '2026-11-30').phone, 'Số điện thoại gồm 10 chữ số và bắt đầu bằng số 0.');
  assert.equal(profileStepErrors({ ...fullProfile, bio: 'a'.repeat(19) }, '2026-11-30').bio, 'Vui lòng viết phần giới thiệu tối thiểu 20 ký tự.');
});

test('bước 1: đủ 18 tuổi tính đúng ngày sinh nhật', () => {
  assert.equal(profileStepErrors({ ...fullProfile, dateOfBirth: '2008-11-30' }, '2026-11-30').dateOfBirth, undefined);
  assert.equal(profileStepErrors({ ...fullProfile, dateOfBirth: '2008-12-01' }, '2026-11-30').dateOfBirth, 'Gia sư cần đủ 18 tuổi trở lên.');
});

test('bước 2: liệt kê mục bắt buộc còn thiếu', () => {
  assert.deepEqual(missingRequiredSlots([]), ['Căn cước công dân - mặt trước', 'Căn cước công dân - mặt sau', 'Chứng chỉ năng lực tiếng Nhật']);
  const docs = [doc('IDENTITY_DOCUMENT', front.title), doc('IDENTITY_DOCUMENT', back.title), doc('JLPT_CERTIFICATE', 'x')];
  assert.deepEqual(missingRequiredSlots(docs), []);
});

test('yêu cầu cập nhật: chọn loại → loại và tên gửi lên', () => {
  assert.equal(UPDATE_UPLOAD_CHOICES.length, 6);
  assert.deepEqual(uploadTarget('japanese', []), { type: 'JLPT_CERTIFICATE', title: 'Chứng chỉ năng lực tiếng Nhật' });
  assert.deepEqual(uploadTarget('identityBack', []), { type: 'IDENTITY_DOCUMENT', title: 'Căn cước công dân - mặt sau' });
  assert.deepEqual(uploadTarget('DEGREE', [doc('DEGREE', 'Bằng cấp')]), { type: 'DEGREE', title: 'Bằng cấp (2)' });
  assert.equal(uploadTarget('', []), null);
});

import { resumeStep } from '../js/verification-document-slots.js';

test('vào lại trang: mở đúng bước đang dở theo dữ liệu đã lưu', () => {
  const allDocs = [doc('IDENTITY_DOCUMENT', front.title), doc('IDENTITY_DOCUMENT', back.title), doc('JLPT_CERTIFICATE', 'x')];
  assert.equal(resumeStep({ profile: {}, documents: [] }, '2026-11-30'), 1);
  assert.equal(resumeStep({ profile: { ...fullProfile, bio: 'ngắn' }, documents: allDocs }, '2026-11-30'), 1);
  assert.equal(resumeStep({ profile: fullProfile, documents: [] }, '2026-11-30'), 2);
  assert.equal(resumeStep({ profile: fullProfile, documents: allDocs.slice(0, 2) }, '2026-11-30'), 2);
  assert.equal(resumeStep({ profile: fullProfile, documents: allDocs }, '2026-11-30'), 3);
});

import { normalizeProfileAddress } from '../js/verification-document-slots.js';

test('địa chỉ lưu từ trang Hồ sơ cá nhân ("Tỉnh - Khu vực") được đọc chung', () => {
  assert.equal(normalizeProfileAddress('Hà Nội - Cầu Giấy'), 'Cầu Giấy, Hà Nội');
  assert.equal(normalizeProfileAddress('Thành phố Hà Nội - Phường Tây Hồ'), 'Phường Tây Hồ, Thành phố Hà Nội');
  assert.equal(normalizeProfileAddress('Phường Tây Hồ, Thành phố Hà Nội'), 'Phường Tây Hồ, Thành phố Hà Nội');
  assert.equal(normalizeProfileAddress(''), '');
  // Khu vực trùng tên phường → chọn sẵn cả tỉnh và phường
  assert.deepEqual(choiceFromAddress(VN_PROVINCES, 'Hà Nội - Cầu Giấy'), { province: 'Hà Nội', ward: 'Phường Cầu Giấy', needsReview: false });
  assert.deepEqual(choiceFromAddress(VN_PROVINCES, 'Thành phố Hà Nội - Phường Tây Hồ'), { province: 'Hà Nội', ward: 'Phường Tây Hồ', needsReview: false });
  // Chỉ có tỉnh → chọn sẵn tỉnh, nhắc chọn phường
  const onlyProvince = choiceFromAddress(VN_PROVINCES, 'Hà Nội');
  assert.equal(onlyProvince.province, 'Hà Nội');
  assert.equal(onlyProvince.needsReview, true);
});

import { startStep } from '../js/verification-document-slots.js';

test('vào lại trang: mở bước đang đứng lúc rời trang, không vượt quá bước dữ liệu cho phép', () => {
  assert.equal(startStep(1, 3), 1, 'đang ở bước 1 thì vẫn mở bước 1 dù thông tin đã đủ');
  assert.equal(startStep(2, 3), 2);
  assert.equal(startStep(3, 2), 2, 'nhớ bước 3 nhưng thiếu giấy tờ thì lùi về bước 2');
  assert.equal(startStep(null, 2), 2, 'chưa nhớ bước nào thì theo dữ liệu');
  assert.equal(startStep('x', 3), 3);
  assert.equal(startStep(5, 3), 3);
});

// FE-17: chặn tải trùng nội dung tệp
import { duplicateDocumentMessage } from '../js/verification-document-slots.js';

test('duplicateDocumentMessage: CCCD mặt sau trùng mặt trước, file trùng giấy tờ khác, thay tệp không so với chính nó', () => {
  const docs = [
    { id: 'a', title: 'Căn cước công dân - mặt trước' },
    { id: 'b', title: 'Chứng chỉ năng lực tiếng Nhật' }
  ];
  const hashes = new Map([['a', 'H1'], ['b', 'H2']]);
  assert.match(duplicateDocumentMessage('H1', 'Căn cước công dân - mặt sau', docs, hashes), /mặt sau trùng với ảnh mặt trước/);
  assert.match(duplicateDocumentMessage('H2', 'Bằng cấp', docs, hashes), /trùng với giấy tờ "Chứng chỉ năng lực tiếng Nhật"/);
  assert.equal(duplicateDocumentMessage('H3', 'Bằng cấp', docs, hashes), '');
  assert.equal(duplicateDocumentMessage('H1', 'Căn cước công dân - mặt trước', docs, hashes, 'a'), '');
  assert.equal(duplicateDocumentMessage(null, 'Bằng cấp', docs, hashes), '');
});

// FE-17: họ tên chỉ chữ cái, tối đa 80 tuổi, kinh nghiệm ≤ tuổi − 18
import { profileStepErrors as stepErrors, experienceError, MSG_NAME_LETTERS, MSG_TOO_OLD } from '../js/verification-document-slots.js';

test('profileStepErrors: họ tên có số / ký tự đặc biệt, quá 80 tuổi, kinh nghiệm vượt tuổi − 18', () => {
  const ok = { fullName: 'Nguyễn Đức Hân', phone: '0905123456', dateOfBirth: '2000-01-15', address: 'Phường Tây Hồ, Thành phố Hà Nội',
    highestJlptLevel: 'N2', bio: 'Giáo viên tiếng Nhật nhiều năm kinh nghiệm.', experienceYears: 3 };
  const today = '2026-12-01';
  assert.deepEqual(stepErrors(ok, today), {});
  assert.equal(stepErrors({ ...ok, fullName: 'Nguyen123' }, today).fullName, MSG_NAME_LETTERS);
  assert.equal(stepErrors({ ...ok, fullName: 'Hân @@' }, today).fullName, MSG_NAME_LETTERS);
  assert.equal(stepErrors({ ...ok, dateOfBirth: '1940-01-01' }, today).dateOfBirth, MSG_TOO_OLD);
  assert.match(stepErrors({ ...ok, experienceYears: 9 }, today).experienceYears, /tối đa 8 năm/);
  assert.equal(stepErrors({ ...ok, experienceYears: 8 }, today).experienceYears, undefined);
});

test('experienceError: chưa có ngày sinh hoặc số năm thì không báo', () => {
  assert.equal(experienceError(null, 5, '2026-12-01'), '');
  assert.equal(experienceError('2000-01-01', null, '2026-12-01'), '');
  assert.equal(experienceError('2007-01-01', 1, '2026-12-01'), '');
  assert.match(experienceError('2008-06-01', 1, '2026-12-01'), /tối đa 0 năm/);
});

test('experienceError: số năm lẻ báo lỗi (2.5 từng bị lưu thành 2)', () => {
  assert.equal(experienceError('2000-01-01', 2.5, '2026-12-01'), 'Số năm kinh nghiệm phải là số nguyên từ 0 đến 60.');
  assert.equal(experienceError(null, '1.5', '2026-12-01'), 'Số năm kinh nghiệm phải là số nguyên từ 0 đến 60.');
  assert.equal(experienceError('2000-01-01', 3, '2026-12-01'), '');
});
