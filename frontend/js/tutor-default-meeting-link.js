/**
 * KizunaTutor - FE-02 Tự điền link phòng học mặc định (lưu ở Hồ sơ cá nhân gia sư) vào ô link đang trống:
 * form Tạo lớp học, Sửa hình thức học, hộp Chấp nhận học thử. Lỗi tải hồ sơ → bỏ qua, ô giữ nguyên.
 */

import { API } from './api.js';
import { linkToPrefill } from './meeting-link-helpers.js';

let pending = null;

/** Link mặc định của gia sư đang đăng nhập ('' nếu chưa có / lỗi); tải một lần mỗi trang. */
export function loadDefaultMeetingLink() {
  if (!pending) {
    pending = API.profile.getTutorProfile()
      .then((p) => (p && p.meetingLink) || '')
      .catch(() => { pending = null; return ''; });
  }
  return pending;
}

/** Điền link mặc định vào ô nếu ô đang trống (không ghi đè link gia sư đã nhập / link riêng của lớp). */
export async function prefillMeetingLink(input) {
  if (!input) return;
  const link = linkToPrefill(input.value, await loadDefaultMeetingLink());
  if (link && !input.value.trim()) input.value = link;
}
