# Thiết kế: Chọn vai trò Học viên / Gia sư cho tài khoản Gmail mới (Google OAuth2)

## 1. Mục tiêu & Lý do
- **Vấn đề:** Khi người dùng đăng nhập hoặc đăng ký lần đầu bằng Google (đặc biệt từ `/login`, modal đăng nhập nhanh ở header, hoặc bấm nhanh nút Google ở `/register`), hệ thống tự tạo ngay tài khoản `ROLE_LEARNER` mà không hỏi người dùng muốn làm **Học viên** hay **Gia sư**.
- **Mục tiêu:** Đảm bảo 100% Gmail mới đều được chọn rõ ràng giữa **Học viên (`ROLE_LEARNER`)** và **Gia sư (`ROLE_TUTOR`)** sau khi Google xác thực xong, trong khi Gmail đã có tài khoản vẫn đăng nhập thẳng vào dashboard đúng vai trò cũ mà không bị làm phiền.
- **Không nằm trong phạm vi (Non-goals):** Không tự động đổi vai trò của tài khoản đã tồn tại trong DB; không cho phép chọn vai trò nội bộ (`ROLE_ADMIN`, `ROLE_MANAGER`, `ROLE_CS_STAFF`, `ROLE_ACADEMIC_OFFICER`).
- **Anti-goals:** Không cấp JWT hợp lệ trước khi hoàn tất chọn vai trò; không để lộ token tạm dùng như Bearer access token; không âm thầm fallback về `ROLE_LEARNER` nếu client gửi vai trò không hợp lệ.

## 2. Phương án đã cân nhắc & Lựa chọn
- **Cách 1 (Đã chọn):** Hỏi chọn vai trò **sau** khi Google xác thực thành công, **chỉ áp dụng cho Gmail mới**.
  - *Lý do chọn:* Người dùng đã có tài khoản đăng nhập một chạm không bị gián đoạn; người dùng mới từ mọi điểm vào (`/login`, `/register`, modal header) đều không bao giờ bị tạo nhầm thành Học viên.
  - *Đánh đổi:* Thêm một lưu trữ phiên chờ ngắn hạn (in-memory có TTL 10 phút) và 2 endpoint công khai trong `/api/auth/oauth2/*` + modal chọn vai trò ở `/login`.
- **Cách 2 (Không chọn):** Thêm bộ chọn vai trò **trước** khi redirect sang Google ở `/login` và modal header.
  - *Đánh đổi:* Người đã có tài khoản vẫn phải nhìn/bấm qua bước chọn vai trò mỗi lần đăng nhập lại, và người mới vẫn dễ bấm nhầm mặc định.

## 3. Luồng hoạt động chi tiết

### 3.1. Gmail đã có tài khoản
1. Google callback về `GoogleOAuth2SuccessHandler`.
2. Backend tìm thấy user theo email:
   - Nếu tài khoản bị khóa/xóa mềm → redirect `/login?error=account_blocked`.
   - Nếu đang hoạt động → cập nhật avatar nếu đang trống, ghi lịch sử đăng nhập, cấp JWT + cookie `access_token`, redirect `/login?token=...&role=...&email=...&name=...` (giữ nguyên như hiện tại).

### 3.2. Gmail mới (chưa có trong DB)
1. `GoogleOAuth2SuccessHandler` **không tạo User ngay**. Thay vào đó gọi `GoogleOAuthPendingStore` tạo một **opaque random token** (32 byte Base64URL, TTL 10 phút, dùng 1 lần) lưu `(email, fullName, avatarUrl, suggestedRole)`.
   - `suggestedRole`: chỉ được gán nếu người dùng đi từ nguồn có chọn rõ (ví dụ `/register` chọn `ROLE_TUTOR` hoặc `ROLE_LEARNER` tường minh); đi từ `/login` hoặc modal header thì `suggestedRole = null`.
2. Redirect tương đối về `/login?oauthPending=<pendingToken>` (không cấp cookie `access_token`).
3. Trên trang `/login`, `login.js` phát hiện `oauthPending`:
   - Gọi `GET /api/auth/oauth2/pending?token=<pendingToken>` để xác thực phiên tạm còn hiệu lực và lấy `suggestedRole` (nếu hết hạn/không tồn tại → hiện thông báo lỗi rõ ràng để đăng nhập lại bằng Google).
   - Mở **Modal chọn vai trò** tối giản theo đúng yêu cầu giao diện:
     - Tiêu đề duy nhất: **"Tôi là ?"** (không hiển thị thêm tên/email hay mô tả phụ).
     - 2 lựa chọn tối giản chỉ gồm nhãn: **Học viên** và **Gia sư** (không có dòng mô tả bên dưới).
     - Nếu `suggestedRole` là `null` thì chưa chọn sẵn và nút xác nhận ở trạng thái disable cho đến khi người dùng bấm chọn; nếu có `suggestedRole` (ví dụ đi từ `/register` chọn Gia sư) thì highlight sẵn nhưng vẫn cho đổi trước khi xác nhận.
4. Người dùng chọn vai trò và bấm **"Hoàn tất đăng ký"**:
   - Gọi `POST /api/auth/oauth2/complete` với `{ pendingToken, role }`.
   - Backend kiểm tra chặt: `role` bắt buộc là `ROLE_LEARNER` hoặc `ROLE_TUTOR` (nếu khác → trả `400 BadRequestException`, không fallback).
   - Kiểm tra token hợp lệ & chưa hết hạn, thu hồi (consume) token một lần.
   - Kiểm tra trùng email (phòng trường hợp đua lệnh đăng ký song song → trả `400`).
   - Tạo `User` + hồ sơ `Learner` hoặc `Tutor` (`UNVERIFIED`, `FREE`), ghi lịch sử đăng nhập, đặt cookie `access_token` HttpOnly, trả `LoginResponse`.
5. Frontend lưu session (`setAuthSession`), xóa query `oauthPending` khỏi URL (`history.replaceState`), rồi chuyển hướng về `/tutor/dashboard` (Gia sư) hoặc `/pages/home/` (Học viên).

## 4. Ràng buộc & Thành phần ảnh hưởng
- **Backend:**
  - Thêm `GoogleOAuthPendingStore` (in-memory `ConcurrentHashMap` + `SecureRandom`, cùng mô hình với `OtpServiceImpl`, dọn mục hết hạn tự động).
  - Bổ sung `AuthService`: `findExistingGoogleUserOrEmpty` / `loginExistingGoogleUser` và `completeGoogleRegistration(pendingToken, role)` (giữ tương thích hoặc cập nhật rõ ràng các test hiện có).
  - Cập nhật `GoogleOAuth2AuthorizationRequestResolver` (chỉ lưu `SESSION_SELECTED_ROLE` khi query `role` hợp lệ được truyền tường minh, không mặc định gán `ROLE_LEARNER` khi thiếu `role`) và `GoogleOAuth2SuccessHandler` (rẽ nhánh user cũ vs user mới).
  - Bổ sung 2 endpoint trong `AuthController` (đã nằm dưới `/api/auth/**` `permitAll()`): `GET /api/auth/oauth2/pending` và `POST /api/auth/oauth2/complete`.
- **Frontend:**
  - `frontend/js/auth-oauth-helpers.js`: thêm helper kiểm tra role chọn tay & thông báo lỗi `oauth_pending_expired`.
  - `frontend/pages/login/index.html` & `frontend/pages/login/login.js`: thêm Modal chọn vai trò (khớp phong cách giao diện hiện tại của trang login) và luồng gọi `/api/auth/oauth2/pending` → `/api/auth/oauth2/complete`.
- **Kiểm thử (TDD):**
  - Viết test thất bại trước cho từng thành phần (Backend: `GoogleOAuthPendingStoreTest`, `GoogleOAuth2HandlersTest`, `AuthServiceImplTest`, `AuthControllerOAuthCompleteTest`; Frontend: `frontend/tests/google-oauth-role.test.mjs`).
