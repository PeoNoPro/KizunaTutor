# Thiết kế: Gắn hạn mức lượt AI (FE-18) cho AI Đọc hiểu & AI Chữa câu

**Ngày:** 2026-12-09  
**Nhánh:** `hm` (đã merge `origin/dev` tại `f24cf88f`)

## 1. Mục tiêu & Lý do
Đồng bộ hai tính năng AI của học viên (`AI Đọc hiểu` và `AI Chữa câu`) với cấu hình hạn mức lượt AI theo gói hội viên từ PR #70 (`AiQuotaService` / `GET /api/ai-quota/me`), giúp học viên xem được số lượt đã dùng, số lượt còn lại, nhận thông báo rõ ràng trên màn hình khi hết lượt và tự động làm mới lượt lúc 00:00 giờ Việt Nam.

## 2. Phạm vi
- **Trong phạm vi:**
  - Trừ lượt (`consumeOne`) và hoàn lượt (`refundOne`) ở backend cho `AiWritingServiceImpl` và `ReadingAssistantServiceImpl`.
  - Hiển thị lượt đã dùng / còn lại / giờ làm mới `00:00`, khóa nút và báo lỗi rõ ràng trên màn hình `ai-writing` và `ai-reading` khi hết lượt hoặc chưa đủ điều kiện.
  - Unit test cho phần gọi `AiQuotaService` (trừ lượt, không trừ khi cache HIT / input lỗi, hoàn lượt khi AI lỗi) và helper frontend (nếu tách helper).
- **Ngoài phạm vi / Không làm:**
  - Không tạo bảng DB mới hay bộ đếm lượt riêng; dùng chung quỹ `used_today` trong `ai_feature_quotas` và quy tắc reset `00:00` giờ VN của `AiQuotaServiceImpl`.
  - Không thay đổi cấu hình gói hội viên của Quản lý hay màn chấm bài của gia sư.

## 3. Ràng buộc
- Chỉ trừ lượt **khi thực sự gọi AI**:
  - Đầu vào rỗng, vi phạm `AiInputSecurityGuard`, gibberish/không phải tiếng Nhật, chưa cấu hình API key AI (`settings.aiChoice()`), hoặc trúng `analysisCache` (ở AI Đọc hiểu) → **không trừ lượt**.
  - Gọi AI lỗi, timeout, trả về rỗng hoặc parse JSON thất bại → **hoàn lượt (`refundOne`)**.
- Tài khoản vận hành (`ROLE_ADMIN`, `ROLE_MANAGER`, `ROLE_ACADEMIC_OFFICER`, `ROLE_CS_STAFF`) không bị giới hạn lượt (`unlimited = true`).
- Lỗi hết lượt (`429`) hoặc không có quyền dùng AI (`403`) trả thông điệp tiếng Việt từ `AiQuotaService` qua `BusinessException`.

## 4. Hướng tiếp cận đã chọn
- **Hướng đã chọn:** Tích hợp trực tiếp `AiQuotaService` ở backend và `GET /api/ai-quota/me` ở frontend.
- **Các hướng khác đã loại bỏ:**
  - *Tạo bảng/API đếm lượt riêng trong `learning_support`:* gây lệch số liệu với setting gói hội viên của Quản lý ở PR #70.
  - *Chỉ kiểm tra lượt ở frontend:* dễ bị lách qua API và không trừ/hoàn lượt nguyên tử trên DB.

## 5. Thiết kế chi tiết

### Backend
- **`AiWritingController` & `ReadingAssistantController`:** Lấy `User` hiện tại từ `Authentication` (tương tự `LearningToolAccessController`) và truyền vào service.
- **`AiWritingServiceImpl` & `ReadingAssistantServiceImpl`:**
  - Inject `AiQuotaService` (tùy chọn hoặc bắt buộc qua constructor; lưu ý giữ tương thích test hiện có nếu cần).
  - Thứ tự xử lý trong `checkWriting(...)` và `analyzeReading(...)`:
    1. Validate đầu vào (rỗng, guard bảo mật, tiếng Nhật, gibberish) + kiểm tra `analysisCache` (bên Đọc hiểu).
    2. Kiểm tra `settings.aiChoice()` hợp lệ.
    3. Gọi `LocalDate chargedDate = aiQuotaService.consumeOne(user);` (trước khi gọi AI).
    4. Thực hiện gọi AI và parse kết quả; nếu có bất kỳ lỗi nào làm không ra kết quả (`ServiceUnavailableException`, lỗi HTTP, JSON rỗng/sai định dạng) thì gọi `aiQuotaService.refundOne(user.getUserId(), chargedDate)` trước khi ném lỗi.

### Frontend (`ai-writing` & `ai-reading`)
- Tạo helper dùng chung (ví dụ `frontend/js/ai-quota-banner.js` hoặc tương đương) gọi `GET /api/ai-quota/me` và chuẩn hóa thông điệp hiển thị ngay trên màn hình:
  - Khi còn lượt: hiển thị `"Bạn còn X lần sử dụng chức năng này."` (với `X = remaining`).
  - Khi không giới hạn (`unlimited: true`): hiển thị `"Không giới hạn số lần sử dụng chức năng này."` (hoặc ẩn giới hạn nếu là tài khoản vận hành).
  - Khi hết lượt (`remaining === 0`): **khóa nút bấm gửi** (`btnAnalyze` / nút chữa câu) và hiển thị `"Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc 00:00."` (giờ làm mới lấy từ `resetAt` theo giờ Việt Nam).
  - Khi chưa đủ điều kiện (`dailyLimit === 0` / chưa tham gia lớp có gia sư còn gói): **khóa nút bấm gửi** và hiển thị thông điệp `reason` từ `GET /api/ai-quota/me`.
- Sau mỗi lần gọi API phân tích / chữa câu (kể cả khi gặp lỗi 429/403 hoặc lỗi AI), gọi lại hàm cập nhật quota để đồng bộ số lượt hiển thị theo thời gian thực.

## 6. Phần để lại cho bước lập kế hoạch & triển khai
- Chi tiết vị trí đặt banner trên HTML của `ai-reading/index.html` và `ai-writing/index.html` sao cho hài hòa với layout hiện tại.
- Cập nhật/bổ sung unit test cho `AiWritingServiceImpl`, `ReadingAssistantServiceImpl` và test helper frontend.
