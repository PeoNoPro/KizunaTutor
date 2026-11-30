# Validation: FE-12 — Thông báo

**Cập nhật**: 2026-11-22. Nguyên tắc: chỉ ghi điều đã chạy; chưa chạy thì ghi "Chưa chạy", không suy đạt từ mã hay mock.

## 1. Đã chạy (2026-11-22)

Lệnh (từ thư mục dự án, chế độ offline): `mvnw.cmd -q -o test -Dtest='Notification*Test,BookingNotificationTest'`

| Lớp test | Số ca | Kết quả |
| --- | --- | --- |
| `NotificationInboxServiceTest` | 7 | Đạt |
| `NotificationBroadcastServiceTest` | 9 | Đạt |
| `NotificationEventsTest` | 5 | Đạt |
| `NotificationDispatchWorkerTest` | 5 | Đạt |
| `BookingNotificationTest` | 8 | Đạt |
| **Tổng** | **34** | **0 lỗi, 0 bỏ qua** |

Đây là **unit test dùng mock**, không dùng PostgreSQL thật, SMTP thật hay trình duyệt. Chúng chỉ chứng minh logic dịch vụ, không chứng minh SC nào đạt ở mức tích hợp.

## 2. Đối chiếu yêu cầu

| Yêu cầu | Bằng chứng hiện có | Trạng thái |
| --- | --- | --- |
| FR-001 (quyền) | `NotificationInboxServiceTest` (tài khoản khóa/lạ bị từ chối), `NotificationBroadcastServiceTest` (người gửi) | Một phần; chưa có test bảo mật HTTP/CSRF |
| FR-002–004 (inbox, đọc, xóa) | `NotificationInboxServiceTest` (thông báo của người khác/đã xóa trả 404, phân trang/lọc sai bị từ chối) | Một phần; chưa test đọc lặp/đa thiết bị trên DB thật |
| FR-005–006 (tùy chọn) | `NotificationInboxServiceTest` (mặc định trong ứng dụng bật, email tắt; phiên bản cũ bị từ chối; đủ các nhóm (code hiện có sáu nhóm)) | Một phần; chưa test tùy chọn đổi giữa lúc xếp hàng và lúc gửi |
| FR-007–010 (gửi nhóm, hẹn giờ, xem trước, chống trùng) | `NotificationBroadcastServiceTest` (kênh/người nhận/quá khứ, khẩn, trùng mã, hẹn giờ chưa chốt, hủy) | Một phần; chưa test restart/crash |
| FR-011–013 (kết quả từng kênh, trạng thái đợt, lịch sử) | `NotificationDispatchWorkerTest` (chấp nhận, bỏ qua, thử lại 4 lần, timeout = UNKNOWN) | Một phần; chưa kiểm số liệu lịch sử trên DB |
| FR-014 | `NotificationDispatchWorkerTest` (tài khoản khóa bị bỏ qua) | Một phần |
| FR-015 (bốn nguồn) | `NotificationEventsTest` (trùng sự kiện, lỗi lưu không phá nghiệp vụ, kênh ngoài bị từ chối, ticket đúng người/đường dẫn), `BookingNotificationTest` (học thử/kết nối) | Một phần; thanh toán và bài tập chưa có test riêng; chưa có E2E |
| FR-016 (tiếng Việt, không lộ dữ liệu) | Chưa kiểm | **Chưa chạy** |
| SC-001, SC-002, SC-004, SC-005 | Chỉ unit test như trên | **Chưa đạt/chưa đo** ở mức tích hợp |
| SC-003 (hẹn giờ ≤ 60 giây) | Không có đo | **Chưa chạy** |
| SC-006 (tải) | Không có `src/test/load/notifications.js` | **Chưa chạy** |
| SC-007 (10 người thử) | Chưa tổ chức | **Chưa chạy** |

## 3. Quan sát khi chạy

- Test `NotificationEventsTest.noRecipientsOrStorageErrorNeverBreaksTheBusinessAction` cố ý giả lỗi lưu, nên log có dòng `[NOTIFICATION] ... DataAccessResourceFailureException`; đó là hành vi mong đợi (cảnh báo, không phá nghiệp vụ), không phải lỗi.
- Cảnh báo "Sharing is only supported for boot loader classes" từ JVM: không liên quan.

## 4. Còn phải làm để đóng nghiệm thu

1. Môi trường PostgreSQL kiểm thử riêng + SMTP giả; chạy các bước ở `quickstart.md` (T016, T021, T032, T037).
2. Test bảo mật HTTP (đúng chủ, CSRF, vai trò) và test tích hợp từng nguồn thanh toán/học thử/bài tập/hỗ trợ (T043, T044).
3. Đo hiệu năng SC-006 (T046–T047) và thử với 10 người cho SC-007 (T045, T048).
4. Quyết định về outbox/lease theo `implementation-readiness.md` mục 5.
