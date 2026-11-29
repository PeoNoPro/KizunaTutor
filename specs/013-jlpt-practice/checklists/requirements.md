# Specification Quality Checklist: FE-13 — Luyện đề JLPT

**Purpose**: Kiểm tra độ đầy đủ của đặc tả (viết bổ sung sau mã)
**Created**: 2026-11-22
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] Tập trung vào giá trị người dùng (học vụ đưa đề, học viên luyện đề)
- [x] Các mục bắt buộc đã đủ (scenarios, FR, SC, assumptions)
- [ ] Không còn chi tiết cài đặt trong spec (FR-004/FR-017 nhắc kích thước, 302/Range để khớp mã — chấp nhận vì đặc tả suy ngược)

## Requirement Completeness

- [x] Không còn `[NEEDS CLARIFICATION]`; các quyết định lấy từ `plan.md`
- [x] Yêu cầu kiểm chứng được (mã lỗi, giới hạn cụ thể)
- [x] Edge cases đã nêu
- [x] Phạm vi và ngoài phạm vi rõ
- [ ] Tiêu chí thành công đã **đo thật** (SC-001..006 chưa có số liệu — xem `tasks.md` T025)

## Feature Readiness

- [x] Hợp đồng API khớp controller hiện có (`contracts/practice-api.md`)
- [x] Mô hình dữ liệu khớp SQL (`data-model.md`)
- [x] Giao diện làm bài khớp US3.8 (đồng hồ riêng từng phần) — đã đối chiếu `practice-attempt.js` (T019)
- [ ] Có test tích hợp API (T023, T024)

## Notes

- Spec viết **sau** mã (sai thứ tự Spec Kit) vào 2026-11-22; mọi mục "đã làm" cần nghiệm thu thật trước khi tuyên bố hoàn thành.
- Chưa có UC trong SRS; nhóm cần thêm (T027).
