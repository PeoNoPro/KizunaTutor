# Implementation Readiness: FE-12 — Thông báo (T001)

**Ngày rà**: 2026-11-22 · Chỉ đọc mã và SQL, không chạy migration, không đụng DB, không có bí mật/PII trong tài liệu này.

## 1. Schema và migration

- `database/seeds/fe12_notification.sql`: thêm `received_at`, `deleted_at`, unique `(notification_id,user_id)` cho `user_notifications`; bảng `notification_preference_state`, `notification_preferences`, `notification_dispatches`, `notification_deliveries`; cột `action_path` + ràng buộc đường dẫn nội bộ. Chạy lại an toàn (`IF NOT EXISTS`).
- `database/seeds/fe11_fe12_review_fixes.sql`: thêm `cancelled_at/cancelled_by`, trạng thái hủy, siết ràng buộc `action_path`.
- Khác kế hoạch: không có `db/changes/fe12_001_*.sql`, không có bảng outbox/attempt/recipient riêng; người nhận chốt được lưu ở `notification_deliveries`.

## 2. Thành phần đã có (`backend/.../features/notification`)

| Thành phần | Vai trò |
| --- | --- |
| `NotificationController` (`/api/v1/notifications`) | danh sách, chi tiết, đếm chưa đọc, đọc, xóa, tùy chọn, CSRF |
| `NotificationInboxService` / `NotificationInboxRepository` | inbox theo chủ, lọc, phân trang, tùy chọn kèm phiên bản |
| `NotificationBroadcastController` (`/api/admin/operations/notification-broadcasts`) | xem trước, gửi, danh sách, chi tiết, hủy |
| `NotificationBroadcastService` | kiểm tra đợt, khẩn/toàn hệ thống, hẹn giờ, chống trùng theo mã thao tác |
| `NotificationDispatchWorker` | chu kỳ 5 giây: chốt đợt hẹn giờ đến hạn, gửi email, thử lại tối đa 4 lần (30 giây, 2 phút, 5 phút), UNKNOWN không gửi lại |
| `NotificationEvents` | điểm tiếp nhận sự kiện nghiệp vụ, ghi trong savepoint cùng giao dịch nghiệp vụ, khóa sự kiện chống trùng, kiểm đường dẫn nội bộ |

## 3. Nguồn sự kiện (FR-015)

| Nguồn | Mã gọi `publish` | Ghi chú |
| --- | --- | --- |
| Thanh toán/hội viên | `PaymentResultProcessor` (thành công, thất bại), `MembershipExpiryService`, `MembershipReminderScheduler` | commit point thật (xử lý kết quả thanh toán) |
| Học thử / kết nối | `TrialBookingServiceImpl`, `ConnectionRequestServiceImpl` | tạo, chấp nhận/từ chối, hủy, đổi lịch, đồng ý kết nối |
| Bài tập | `AssignmentServiceImpl`, `SubmissionServiceImpl`, `AssignmentReminderScheduler` | giao, cập nhật, nộp, chấm |
| Hỗ trợ | `SupportTicketNotifier` | tạo (gửi theo vai trò), phản hồi/giải quyết; không gửi ghi chú nội bộ |
| Khác | `ClassroomNotifier`, `TutorVerificationServiceImpl`, `VerificationReviewServiceImpl`, `TutorPostService`, `ManagedUserService` | ngoài bốn nguồn bắt buộc |

Chưa kiểm chứng từng nguồn bằng test tích hợp có DB; xem `validation.md`.

## 4. SMTP

`NotificationDispatchWorker` dùng `JavaMailSender` có sẵn của dự án (không đổi luồng OTP/thông báo xác minh/thanh toán vốn có riêng `PaymentNotificationService`, `VerificationNotificationService`). Cấu hình SMTP thật chưa được kiểm trong đợt rà này. Không ghi thông tin kết nối vào tài liệu.

## 5. Khác biệt so với kế hoạch ban đầu (đã chốt 2026-11-22: giữ thiết kế gọn)

1. **Không có outbox** (task T038): sự kiện ghi thẳng vào `notification_dispatches` cùng giao dịch nghiệp vụ. Lợi: đơn giản, vẫn chống trùng và rollback cùng nghiệp vụ. Hạn chế: không có hàng đợi sự kiện tách rời để phát lại.
2. **Không có lease/claim_token/attempt riêng** (T028): dùng `FOR UPDATE SKIP LOCKED` và `markInterrupted` cho một máy chủ. Chưa an toàn tuyệt đối khi chạy nhiều bản backend cùng lúc.
**Giới hạn đã chấp nhận**: chỉ chạy **một** bản backend; chạy nhiều bản có thể gửi email trùng (cần lease nếu mở rộng). Ghi giới hạn này trong báo cáo đồ án.

3. **Hạ tầng test**: chưa có `NOTIFICATION_TEST_DB_*`, SMTP giả, test PostgreSQL (T002).

## 6. Việc phụ thuộc

- Môi trường DB kiểm thử riêng và SMTP kiểm thử để chạy T032, T037, T047.
- 10 người thử cho SC-007.

## 7. Migration bắt buộc theo thứ tự (bổ sung 2026-11-22)

Thứ tự chạy SQL cho FE-12 trên một DB mới/đang có:

1. `database/seeds/fe12_notification.sql`
2. `database/migrations/023_notification_type_connection.sql` — thêm giá trị `CONNECTION` vào `notification_type_enum` (script gốc `DatabasePgAdmin4.txt` chỉ có `SYSTEM, TRIAL, ASSIGNMENT, PAYMENT, TICKET`)
3. `database/seeds/fe11_fe12_review_fixes.sql`

Bỏ bước 2 thì mọi thông báo nhóm `CONNECTION` (kết nối gia sư, lớp học, đồng ý kết nối sau học thử) sẽ lỗi khi ghi vào DB. Vì `NotificationEvents.publish` chỉ ghi cảnh báo vào log và không làm hỏng nghiệp vụ, lỗi này **không hiện ra cho người dùng** mà thông báo đơn giản không được tạo. Cả ba file chạy lại được. Chưa kiểm DB thật đã chạy bước 2 chưa.
