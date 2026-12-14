/**
 * KizunaTutor - FE-17 Biểu mẫu xác minh gia sư: mục giấy tờ cố định và trường địa chỉ chọn tỉnh → phường / xã.
 * Hàm thuần, không đụng DOM (có test ở tests/verification-document-slots.test.mjs).
 */

import { composeAddress, parseAddress } from './address-helpers.js';

/**
 * Mục giấy tờ bắt buộc, theo thứ tự. Căn cước công dân tách mặt trước / mặt sau (mỗi mặt một tệp, nhận theo tên);
 * chứng chỉ tiếng Nhật nhận cả loại "chứng chỉ tiếng Nhật khác" (giống VerificationViewAssembler.check).
 */
export const REQUIRED_SLOTS = Object.freeze([
  {
    key: 'identityFront', type: 'IDENTITY_DOCUMENT', types: ['IDENTITY_DOCUMENT'], single: true,
    title: 'Căn cước công dân - mặt trước', label: 'Căn cước công dân - mặt trước',
    hint: 'Ảnh chụp rõ mặt trước, đủ 4 góc.'
  },
  {
    key: 'identityBack', type: 'IDENTITY_DOCUMENT', types: ['IDENTITY_DOCUMENT'], single: true,
    title: 'Căn cước công dân - mặt sau', label: 'Căn cước công dân - mặt sau',
    hint: 'Ảnh chụp rõ mặt sau, đủ 4 góc.'
  },
  {
    key: 'japanese', type: 'JLPT_CERTIFICATE', types: ['JLPT_CERTIFICATE', 'OTHER_JAPANESE_CERTIFICATE'], single: false,
    title: 'Chứng chỉ năng lực tiếng Nhật', label: 'Chứng chỉ năng lực tiếng Nhật',
    hint: 'Chứng chỉ JLPT hoặc chứng chỉ tiếng Nhật tương đương.'
  }
]);

/** Loại giấy tờ không bắt buộc — gia sư chọn trong ô "Loại giấy tờ" rồi tải lên. */
export const OPTIONAL_TYPES = Object.freeze([
  ['DEGREE', 'Bằng cấp'],
  ['TEACHING_CERTIFICATE', 'Chứng chỉ sư phạm'],
  ['OTHER', 'Giấy tờ khác']
]);

/** Trường thông tin bắt buộc khi nộp hồ sơ (khớp VerificationViewAssembler.check). */
export const REQUIRED_PROFILE_FIELDS = Object.freeze(['fullName', 'phone', 'dateOfBirth', 'address', 'highestJlptLevel', 'bio']);

export const MSG_WARD_REQUIRED = 'Vui lòng chọn phường / xã.';

const usable = (d) => d.status !== 'REJECTED' && d.fileAvailable !== false;
const titleOf = (d) => String(d.title || '').trim();

/** Giấy tờ thuộc mục bắt buộc: mặt CCCD nhận theo đúng tên; chứng chỉ nhận theo loại. Giữ thứ tự tải lên. */
export function documentsForSlot(slot, documents) {
  return (documents || []).filter((d) => slot.types.includes(d.type) && (!slot.single || titleOf(d) === slot.title));
}

/** Giấy tờ tùy thân không phải mặt trước / mặt sau (tải trước FE-17, ví dụ "CCCD", "Hộ chiếu"). */
export function otherIdentityDocuments(documents) {
  const sideTitles = REQUIRED_SLOTS.filter((s) => s.single).map((s) => s.title);
  return (documents || []).filter((d) => d.type === 'IDENTITY_DOCUMENT' && !sideTitles.includes(titleOf(d)));
}

/** Giấy tờ không bắt buộc (bằng cấp, chứng chỉ sư phạm, khác). */
export function optionalDocuments(documents) {
  const types = OPTIONAL_TYPES.map(([type]) => type);
  return (documents || []).filter((d) => types.includes(d.type));
}

/** Mục đã đủ: có giấy tờ chưa bị từ chối và còn xem được tệp. */
export function slotSatisfied(slot, documents) {
  return documentsForSlot(slot, documents).some(usable);
}

/** Mục một tệp (mặt CCCD) còn được tải thêm không: chưa có giấy tờ dùng được. */
export function slotAcceptsUpload(slot, documents) {
  return !slot.single || !slotSatisfied(slot, documents);
}

/** Tên tự đặt cho giấy tờ mới: tên gốc, trùng thì thêm "(2)", "(3)"… trong cùng các loại. */
export function nextDocumentTitle(baseTitle, types, documents) {
  const titles = new Set((documents || []).filter((d) => types.includes(d.type)).map(titleOf));
  if (!titles.has(baseTitle)) return baseTitle;
  let n = 2;
  while (titles.has(`${baseTitle} (${n})`)) n += 1;
  return `${baseTitle} (${n})`;
}

/** Tên giấy tờ mới của mục bắt buộc: mặt CCCD luôn đúng tên mặt (để nhận lại được); chứng chỉ đánh số. */
export function slotDocumentTitle(slot, documents) {
  return slot.single ? slot.title : nextDocumentTitle(slot.title, slot.types, documents);
}

/** Tên giấy tờ không bắt buộc theo loại đã chọn; loại không hợp lệ → null. */
export function optionalDocumentTitle(type, documents) {
  const entry = OPTIONAL_TYPES.find(([value]) => value === type);
  return entry ? nextDocumentTitle(entry[1], [type], documents) : null;
}

/** "Thành phố Hà Nội" → "Hà Nội", "Tỉnh Bắc Ninh" → "Bắc Ninh". */
export function shortProvinceName(name) {
  return String(name || '').replace(/^(Tỉnh|Thành phố)\s+/, '');
}

/** Tên ngắn các tỉnh / thành phố theo danh mục [mã, tên, [[mã, tên phường]]]. */
export function provinceOptions(provinces) {
  return (provinces || []).map((p) => shortProvinceName(p[1]));
}

function findProvince(provinces, provinceShort) {
  return (provinces || []).find((p) => shortProvinceName(p[1]) === provinceShort) || null;
}

/** Tên phường / xã của tỉnh đã chọn; chưa chọn tỉnh → rỗng. */
export function wardOptions(provinces, provinceShort) {
  const p = findProvince(provinces, provinceShort);
  return p ? p[2].map((w) => w[1]) : [];
}

/** Chữ hiện trong ô địa chỉ: "Phường Hai Bà Trưng, Hà Nội"; chỉ có tỉnh → "Hà Nội"; chưa chọn → rỗng. */
export function addressLabel(provinceShort, ward) {
  return [ward, provinceShort].filter(Boolean).join(', ');
}

/**
 * Ghép lựa chọn thành chuỗi lưu: "Phường Hai Bà Trưng, Thành phố Hà Nội".
 * @returns {{value: string, error: string|null}} chưa chọn gì → value rỗng;
 *   chọn tỉnh mà chưa chọn phường (hoặc phường không thuộc tỉnh) → error.
 */
export function addressFromChoice(provinces, provinceShort, ward) {
  if (!provinceShort && !ward) return { value: '', error: null };
  const p = findProvince(provinces, provinceShort);
  if (!p) return { value: '', error: 'Vui lòng chọn tỉnh / thành phố.' };
  if (!ward || !p[2].some((w) => w[1] === ward)) return { value: '', error: MSG_WARD_REQUIRED };
  return { value: composeAddress({ ward, province: p[1] }), error: null };
}

/**
 * Trang Hồ sơ cá nhân (FE-02) lưu cùng cột địa chỉ theo dạng "Tỉnh - Khu vực" (ví dụ "Hà Nội - Cầu Giấy");
 * đổi về dạng "Khu vực, Tỉnh" để đọc chung một cách với địa chỉ của trang xác minh.
 */
export function normalizeProfileAddress(text) {
  const raw = String(text || '').trim();
  if (!raw || raw.includes(',') || !/\s-\s/.test(raw)) return raw;
  const [province, ...rest] = raw.split(/\s+-\s+/);
  const detail = rest.join(' - ').trim();
  return detail ? `${detail}, ${province.trim()}` : province.trim();
}

/**
 * Tách địa chỉ đã lưu để chọn sẵn. needsReview = có địa chỉ cũ nhưng không khớp đúng "phường, tỉnh"
 * (gõ tự do trước đây, hoặc có thêm số nhà) — giao diện nhắc gia sư chọn lại.
 */
export function choiceFromAddress(provinces, text) {
  const raw = normalizeProfileAddress(text);
  if (!raw) return { province: '', ward: '', needsReview: false };
  const parsed = parseAddress(raw, provinces);
  const p = parsed.provinceCode != null ? (provinces || []).find((x) => x[0] === parsed.provinceCode) : null;
  const w = p && parsed.wardCode != null ? p[2].find((x) => x[0] === parsed.wardCode) : null;
  return {
    province: p ? shortProvinceName(p[1]) : '',
    ward: w ? w[1] : '',
    needsReview: !parsed.recognized || Boolean(parsed.detail)
  };
}

// -------------------------------------------------------------------------
// FE-17 phương án A (các bước): kiểm tra bước 1, giấy tờ còn thiếu ở bước 2, chọn loại khi cập nhật
// -------------------------------------------------------------------------

/** Tuổi tròn tính đến ngày `today` (chuỗi yyyy-MM-dd). */
function ageOn(dateOfBirth, today) {
  const [y, m, d] = String(dateOfBirth).split('-').map(Number);
  const [ty, tm, td] = String(today).split('-').map(Number);
  return ty - y - ((tm < m || (tm === m && td < d)) ? 1 : 0);
}

// FE-17: cùng quy tắc với VerificationViewAssembler (máy chủ)
const MAX_AGE = 80;
const NAME_PATTERN = /^[\p{L}\p{M}]+(\s+[\p{L}\p{M}]+)*$/u;
export const MSG_NAME_LETTERS = 'Họ tên chỉ gồm chữ cái và khoảng trắng.';
export const MSG_TOO_OLD = 'Ngày sinh không hợp lệ. Gia sư tối đa 80 tuổi.';

/**
 * Số năm kinh nghiệm không vượt quá số năm kể từ khi đủ 18 tuổi. Chưa có ngày sinh / số năm thì không báo.
 * @returns {string} câu báo lỗi, '' nếu hợp lệ
 */
export function experienceError(dateOfBirth, experienceYears, today) {
  if (experienceYears === null || experienceYears === undefined || experienceYears === '') return '';
  // 2026-12-10: 2.5 năm từng bị máy chủ cắt thành 2 mà không báo
  if (!Number.isInteger(Number(experienceYears))) return 'Số năm kinh nghiệm phải là số nguyên từ 0 đến 60.';
  if (!dateOfBirth) return '';
  const max = Math.max(0, ageOn(dateOfBirth, today) - 18);
  return Number(experienceYears) > max
    ? `Số năm kinh nghiệm không được vượt quá số năm kể từ khi đủ 18 tuổi (tối đa ${max} năm).` : '';
}

/**
 * Lỗi bước 1 "Thông tin cá nhân" trước khi sang bước giấy tờ — cùng câu chữ với điều kiện nộp của máy chủ.
 * @param {{fullName, phone, dateOfBirth, address, highestJlptLevel, bio}} v  address = chuỗi đã ghép ('' nếu chưa chọn)
 * @param {string} today yyyy-MM-dd
 * @returns {Object<string,string>} lỗi theo trường, rỗng nếu hợp lệ
 */
export function profileStepErrors(v, today) {
  const e = {};
  const text = (x) => String(x || '').trim();
  if (text(v.fullName).length < 2) e.fullName = 'Vui lòng nhập họ tên.';
  else if (!NAME_PATTERN.test(text(v.fullName))) e.fullName = MSG_NAME_LETTERS;
  if (!text(v.phone)) e.phone = 'Vui lòng nhập số điện thoại.';
  else if (!/^0\d{9}$/.test(text(v.phone))) e.phone = 'Số điện thoại gồm 10 chữ số và bắt đầu bằng số 0.';
  if (!v.dateOfBirth) e.dateOfBirth = 'Vui lòng nhập ngày sinh.';
  else if (ageOn(v.dateOfBirth, today) < 18) e.dateOfBirth = 'Gia sư cần đủ 18 tuổi trở lên.';
  else if (ageOn(v.dateOfBirth, today) > MAX_AGE) e.dateOfBirth = MSG_TOO_OLD;
  else {
    const experience = experienceError(v.dateOfBirth, v.experienceYears, today);
    if (experience) e.experienceYears = experience;
  }
  if (!text(v.address)) e.address = 'Vui lòng chọn địa chỉ.';
  if (!text(v.highestJlptLevel)) e.highestJlptLevel = 'Vui lòng chọn trình độ JLPT cao nhất.';
  if (text(v.bio).length < 20) e.bio = 'Vui lòng viết phần giới thiệu tối thiểu 20 ký tự.';
  return e;
}

/** Tên các mục giấy tờ bắt buộc còn thiếu (bước 2). */
export function missingRequiredSlots(documents) {
  return REQUIRED_SLOTS.filter((s) => !slotSatisfied(s, documents)).map((s) => s.label);
}

/** Lựa chọn trong ô "Loại giấy tờ" khi gửi yêu cầu cập nhật hồ sơ đã phê duyệt. */
export const UPDATE_UPLOAD_CHOICES = Object.freeze([
  ...REQUIRED_SLOTS.map((s) => [s.key, s.label]),
  ...OPTIONAL_TYPES.map(([type, label]) => [type, label])
]);

/** Loại và tên gửi lên cho lựa chọn ở UPDATE_UPLOAD_CHOICES; không hợp lệ → null. */
export function uploadTarget(choice, documents) {
  const slot = REQUIRED_SLOTS.find((s) => s.key === choice);
  if (slot) return { type: slot.type, title: slotDocumentTitle(slot, documents) };
  const title = optionalDocumentTitle(choice, documents);
  return title ? { type: choice, title } : null;
}

/**
 * Bước mở đầu khi vào lại trang (giữ tiến trình): thông tin chưa đủ → 1; đủ thông tin nhưng thiếu giấy tờ
 * bắt buộc → 2; đủ cả hai → 3. Dựa trên dữ liệu đã lưu ở máy chủ.
 * @param {{profile?: object, documents?: Array}} data phản hồi GET /api/tutor/verification
 * @param {string} today yyyy-MM-dd
 */
export function resumeStep(data, today) {
  const p = (data && data.profile) || {};
  if (Object.keys(profileStepErrors(p, today)).length) return 1;
  return missingRequiredSlots((data && data.documents) || []).length ? 2 : 3;
}

/**
 * Bước mở khi vào lại trang: ưu tiên bước gia sư đang đứng lúc rời trang (lưu ở trình duyệt), nhưng không vượt
 * quá bước dữ liệu cho phép (resumeStep). Chưa có bước đã nhớ → dùng resumeStep.
 * @param {number|null} rememberedStep 1..3 hoặc null
 * @param {number} allowedStep kết quả resumeStep
 */
export function startStep(rememberedStep, allowedStep) {
  const n = Number(rememberedStep);
  if (!Number.isInteger(n) || n < 1 || n > 3) return allowedStep;
  return Math.min(n, allowedStep);
}

/**
 * FE-17: tìm giấy tờ đã tải lên có cùng nội dung tệp với tệp vừa chọn (so mã SHA-256 tính trên trình duyệt).
 * @param {string} newHash mã của tệp vừa chọn
 * @param {string} newTitle tên giấy tờ sẽ lưu (vd "Căn cước công dân - mặt sau")
 * @param {Array<{id,title}>} documents giấy tờ đang có trong hồ sơ
 * @param {Map<string,string>} hashes mã nội dung theo id giấy tờ (giấy tờ không đọc được tệp thì không có)
 * @param {string|null} excludeId giấy tờ đang được thay tệp (không so với chính nó)
 * @returns {string} câu báo lỗi, '' nếu không trùng
 */
export function duplicateDocumentMessage(newHash, newTitle, documents, hashes, excludeId = null) {
  if (!newHash || !hashes) return '';
  const same = (documents || []).find((d) => d.id !== excludeId && hashes.get(d.id) === newHash);
  if (!same) return '';
  const [front, back] = [REQUIRED_SLOTS[0].title, REQUIRED_SLOTS[1].title];
  const a = titleOf({ title: newTitle });
  const b = titleOf(same);
  if ((a === back && b === front) || (a === front && b === back)) {
    return a === back ? 'Ảnh mặt sau trùng với ảnh mặt trước. Vui lòng chọn đúng ảnh mặt sau của căn cước công dân.'
      : 'Ảnh mặt trước trùng với ảnh mặt sau. Vui lòng chọn đúng ảnh mặt trước của căn cước công dân.';
  }
  return `Tệp này trùng với giấy tờ "${b}" đã tải lên. Vui lòng chọn tệp khác.`;
}
