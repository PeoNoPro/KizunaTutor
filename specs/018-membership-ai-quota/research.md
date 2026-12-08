# Research: FE-18 — Hạn mức lượt AI theo gói hội viên

## R1. Lưu lượt đã dùng

- **Quyết định**: dùng bảng `ai_feature_quotas` có sẵn (mỗi người dùng một dòng: `used_today`, `reset_date`), làm mới "lười": khi `reset_date` < hôm nay thì coi `used_today` = 0.
- **Lý do**: không cần tác vụ nền lúc 00:00; một câu `UPDATE` có điều kiện vừa làm mới vừa trừ, nguyên tử, không vượt giới hạn khi gọi đồng thời.
- **Loại**: bảng log từng lần gọi (`ai_usage_logs`) — phải `COUNT(*)` mỗi lần và khó khóa nguyên tử; chưa cần báo cáo lịch sử.

## R2. Giới hạn lưu ở đâu

- **Quyết định**: 2 cột số trên `membership_plans` (NULL = không giới hạn, 0 = không có AI). Hạn mức luôn tính từ gói hiện hành, không chép vào `ai_feature_quotas` (cột `daily_ai_drawing_limit` cũ bỏ qua).
- **Lý do**: Quản lý đổi số hoặc gia sư nâng cấp gói thì áp dụng ngay.
- **Loại**: ghi giới hạn vào `features_json` — phá định dạng mảng chuỗi đang dùng.

## R3. Gói nào áp dụng

- Gia sư: gói cao nhất (thời hạn dài nhất) trong các gói `ACTIVE` có `end_date >= hôm nay` — giống `highestOwnedPlan` của FE-09 (gói nối tiếp cũng tính, để nâng cấp có hiệu lực ngay).
- Học viên: với mỗi gia sư có lớp `ACTIVE` / `PAUSED` với học viên, lấy gói cao nhất của gia sư đó; hạn mức học viên = lớn nhất trong các gói này (có gói NULL → không giới hạn).

## R4. Giao dịch và kết nối

- Trừ lượt (`consumeOne`) là `@Transactional` mặc định (REQUIRED): khi FE-15 gọi trong giao dịch giữ chỗ, cả hai cùng thành công hoặc cùng hủy và chỉ dùng 1 kết nối.
- Gọi AI luôn ngoài giao dịch; hoàn lượt (`refundOne`) chạy sau khi AI xong.
- Không dùng `REQUIRES_NEW` (Hikari 5 kết nối, dễ kẹt).

## R5. FE-15 bấm mới chấm

- **Quyết định**: `request` khóa theo lượt (`pg_advisory_xact_lock(hashtext('exercise-ai'), hashtext(attemptId))`), giữ chỗ câu bằng `INSERT ... ON CONFLICT DO NOTHING`, trừ lượt, commit, rồi đẩy việc chấm sang bộ thực thi 2 luồng. Trong lúc chấm, sau mỗi câu cập nhật `updated_at` của các câu còn "đang chấm" (nhịp tim) để không bị coi là treo.
- **Câu treo**: "đang chấm" không cập nhật quá 15 phút → hiển thị "chưa chấm được", chấm lại được (thay ngưỡng 10 phút cũ vì bài nhiều câu chấm lâu hơn).
- **Hoàn lượt**: chỉ khi lần bấm đó không có câu nào gọi AI thành công.
- **Loại**: giữ bộ quét 60 giây và chỉ dừng khi hết lượt — vẫn tự trừ lượt khi gia sư không bấm.

## R6. Trả lỗi hạn mức qua API lớp học

- `ExerciseAiReviewController` dùng `ClassroomExceptionHandler` (của Linh) chỉ bắt `ClassroomException`. FE-15 bắt `BusinessException` (403 / 429 / 503) từ `AiQuotaService` và ném lại `ClassroomException` cùng mã và thông điệp → không cần sửa handler của Linh hay `core/`.
