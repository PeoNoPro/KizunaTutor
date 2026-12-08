# Thiết kế Sửa CORS tập trung & Đường dẫn Deploy Railway

**Ngày:** 2026-12-09  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục đích (Intent & Why)
Khắc phục lỗi `403 Invalid CORS request` trên Railway khi gọi các API ghi (`POST`/`PUT`/`DELETE`) tới 21 controller đang gắn cứng `@CrossOrigin`, đồng thời dọn nốt các đường dẫn fallback còn trỏ `localhost`.

## Mục tiêu & Giới hạn (Goals / Non-goals / Anti-goals)
- **Goals:** Quản lý CORS tập trung hoàn toàn qua `SecurityConfig.corsConfigurationSource` (`APP_FRONTEND_ORIGINS`, mặc định local vẫn là `http://localhost:3000,http://127.0.0.1:3000`); sửa fallback `localhost:8085` trong `frontend/js/pages/tutors.js`; thêm `APP_FRONTEND_URL` trên Railway cho email cấp tài khoản nhân viên.
- **Non-goals:** Không thay đổi logic nghiệp vụ trong controller/service; không sửa `frontend/server.js`.
- **Anti-goals:** Không mở wildcard `*` cho CORS; vẫn kiểm soát chặt chẽ qua `APP_FRONTEND_ORIGINS`.

## Các phương án đã cân nhắc (Approaches)
1. **Hướng 1 — Gỡ `@CrossOrigin` ở 21 Controller Java [ĐÃ CHỌN]:** Xóa annotation trùng lặp để `SecurityConfig` xử lý CORS tập trung tại một chỗ duy nhất.
2. **Hướng 2 — Xử lý tại proxy `frontend/server.js`:** Chuẩn hóa header `Origin` tại proxy để tránh đụng file Java, nhưng không dọn được nợ kỹ thuật CORS ở backend.
3. *(Đã loại)* Đổi giá trị trong 21 annotation `@CrossOrigin`: vẫn giữ trùng lặp ở 21 file.

## Thiết kế triển khai (Design)
- Gỡ `@CrossOrigin(origins = {"http://localhost:3000", "http://127.0.0.1:3000"})` và import `org.springframework.web.bind.annotation.CrossOrigin` (nếu dư) khỏi 21 controller trong `backend/src/main/java`.
- Cập nhật fallback trong `frontend/js/pages/tutors.js` (dòng 88, 333) dùng `${window.location.origin}/api` khi không chạy từ `file://` hoặc Live Server `5500/5501`.
- Xác minh biên dịch / chạy test backend và kiểm tra không còn `@CrossOrigin` hardcode `localhost`.
- Bổ sung `APP_FRONTEND_URL=https://kizunatutor-production.up.railway.app` vào Railway Variables.
