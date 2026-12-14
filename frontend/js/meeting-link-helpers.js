/**
 * KizunaTutor - FE-02 Link phòng học trực tuyến mặc định của gia sư: kiểm tra và quyết định tự điền.
 * Hàm thuần, không đụng DOM / API (có test ở tests/meeting-link-helpers.test.mjs).
 */

export const MAX_MEETING_LINK_LENGTH = 500;
export const MSG_MEETING_LINK_FORMAT = 'Link phòng học phải bắt đầu bằng http:// hoặc https://';
export const MSG_MEETING_LINK_LENGTH = 'Link phòng học tối đa 500 ký tự.';

/** Lỗi của ô link (rỗng là hợp lệ — không bắt buộc); hợp lệ → ''. Khớp kiểm tra của máy chủ. */
export function meetingLinkError(value) {
  const link = String(value ?? '').trim();
  if (!link) return '';
  if (link.length > MAX_MEETING_LINK_LENGTH) return MSG_MEETING_LINK_LENGTH;
  return /^https?:\/\/\S+$/i.test(link) ? '' : MSG_MEETING_LINK_FORMAT;
}

/** Link sẽ điền vào ô: chỉ khi ô đang trống và có link mặc định hợp lệ; ngược lại null (giữ nguyên ô). */
export function linkToPrefill(currentValue, defaultLink) {
  if (String(currentValue ?? '').trim()) return null;
  const link = String(defaultLink ?? '').trim();
  return link && !meetingLinkError(link) ? link : null;
}
