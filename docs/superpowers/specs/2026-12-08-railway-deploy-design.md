# Thiết kế Deploy KizunaTutor lên Railway (Demo Hội Đồng)

**Ngày:** 2026-12-08  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục đích (Intent & Why)
Đưa `KizunaTutor` lên Railway (`https://railway.com/new`) để có đường dẫn HTTPS công khai, ổn định phục vụ buổi trình bày sản phẩm trước hội đồng.

## Mục tiêu & Giới hạn (Goals / Non-goals / Anti-goals)
- **Goals:** Deploy toàn bộ ứng dụng (Frontend + Backend) thành **1 service duy nhất** từ repo GitHub; giữ nguyên cách chạy dev local hiện tại.
- **Non-goals:** Không tạo PostgreSQL mới trên Railway (dùng Supabase DB qua `DB_URL`); không deploy VOICEVOX Docker lên Railway (dùng fallback Web Speech API đã có sẵn trong `frontend/js/voicevoxClient.js`); không tối ưu multi-instance/auto-scale.
- **Anti-goals:** Không sửa logic proxy `127.0.0.1` trong `frontend/server.js`; không commit file `.env` hay secret lên Git.

## Ràng buộc (Constraints)
- Railway chỉ cấp 1 cổng public qua biến môi trường `PORT` -> Frontend (`frontend/server.js`) nghe `PORT`, Backend (`backend`) chạy nội bộ ở `8085`.
- Ổ đĩa container trên Railway là ephemeral (mất khi redeploy) -> nên bật `R2_ENABLED=true` nếu cần giữ file upload lâu dài.
- Nếu demo Google OAuth2 hoặc VNPay trên Railway, cần cập nhật `GOOGLE_REDIRECT_URI` và `VNPAY_RETURN_URL` sang domain `https://<domain-railway>/...`.

## Các phương án đã cân nhắc (Approaches)
1. **Hướng 1 — Gộp 1 Service duy nhất (1 `Dockerfile` chạy cả Backend + Frontend) [ĐÃ CHỌN]:** Giữ nguyên proxy `127.0.0.1:8085` của `frontend/server.js`, không cần sửa code ứng dụng, chỉ quản lý 1 service và 1 domain trên Railway. Đánh đổi: build lần đầu lâu hơn (~2–4 phút) và dùng chung tài nguyên 1 container (đủ dùng cho demo hội đồng).
2. **Hướng 2 — Tách 2 Services trên Railway (Backend + Frontend):** Cần sửa `frontend/server.js` để đọc `BACKEND_HOST` thay vì `127.0.0.1` và cấu hình kết nối giữa 2 service. Phức tạp hơn không cần thiết cho mục tiêu demo.
3. *(Đã loại)* Deploy thêm service VOICEVOX Engine: nặng 2–4GB RAM, dễ quá tải gói Railway trong khi frontend đã có Web Speech API fallback.

## Thiết kế triển khai (Design)
- **`Dockerfile` (multi-stage ở root repo):**
  - Stage build: dùng Maven + JDK 17 build `backend` (`-DskipTests` để build nhanh trên Railway) ra file JAR.
  - Stage runtime: dùng JRE 17 + Node.js, copy JAR backend và thư mục `frontend/`.
- **`docker-entrypoint.sh`:** Chạy Spring Boot backend trên `8085` ở chế độ nền (kèm trap tắt tiến trình sạch khi container dừng) và chạy `node frontend/server.js` ở foreground nghe `$PORT`.
- **`.dockerignore`:** Loại trừ `.git`, `.env`, `backend/target`, `frontend/node_modules`, `kizuna-data`, `docs`, `specs` để image gọn và an toàn.
- **`railway.json`:** Khai báo `builder: DOCKERFILE` để `railway.com/new` nhận diện ngay không cần chỉnh tay.

## Phần giao cho bước lập kế hoạch / thực thi
- Chọn tag Docker image cụ thể (JDK 17 + Node LTS), viết 4 file cấu hình trên và hướng dẫn danh sách biến môi trường cần nhập trên Railway Dashboard.
