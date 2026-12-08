# API Contract: FE-18

Phản hồi theo chuẩn chung (`ApiResponse`: `success`, `message`, `data`) cho API `payment`; API FE-15 dùng `ClassroomApiResponse` như hiện có.

## 1. `GET /api/ai-quota/me` — lượt AI của tôi

Cần đăng nhập (chưa đăng nhập → 401 "Vui lòng đăng nhập để tiếp tục.").

```json
{
  "success": true,
  "data": {
    "planName": "Gói Tiêu Chuẩn (3 Tháng)",
    "dailyLimit": 50,
    "usedToday": 7,
    "remaining": 43,
    "unlimited": false,
    "resetAt": "2026-12-09T00:00:00+07:00",
    "reason": null
  }
}
```

- `unlimited = true` → `dailyLimit`, `remaining` là `null`.
- Không được dùng AI → `dailyLimit = 0`, `remaining = 0`, `reason` là câu tiếng Việt.
- Chưa chạy migration → 503 "Chức năng AI chưa sẵn sàng. Vui lòng thử lại sau."

## 2. Gói hội viên — trường mới `aiLimits`

`GET /api/tutor/memberships/plans` (`PlanView`) và `GET/POST/PUT /api/manager/membership-plans...` (`PlanManagerView`) thêm:

```json
"aiLimits": { "tutorDailyLimit": 50, "learnerDailyLimit": 20 }
```

- Trong `aiLimits`: `null` = không giới hạn, `0` = không có AI.
- `aiLimits = null` = chưa đọc được thông số (DB chưa chạy migration) → giao diện không hiện thông số.

`POST /api/manager/membership-plans` và `PUT /api/manager/membership-plans/{planId}` nhận thêm:

| Trường | Kiểu | Quy tắc |
| --- | --- | --- |
| `tutorDailyAiLimit` | số nguyên hoặc `null` | `null` = không giới hạn; khác `null` thì 0–10.000 |
| `learnerDailyAiLimit` | số nguyên hoặc `null` | như trên |

Sai → 400 "Số lượt AI mỗi ngày phải là số nguyên từ 0 đến 10.000.". DB chưa chạy migration 043 → gói vẫn lưu, 2 trường bị bỏ qua.

## 3. FE-15 — `POST /api/classrooms/{spaceId}/exercises/{exerciseId}/attempts/{attemptId}/ai-reviews/request` (mới)

Gia sư được chấm điểm lớp. Trả danh sách gợi ý như `GET .../ai-reviews` (các câu vừa giữ chỗ ở `PENDING`), message "Đã gửi cho AI chấm. Kết quả sẽ có trong ít phút.".

| Tình huống | Mã | Thông điệp |
| --- | --- | --- |
| Lượt chưa nộp | 409 | "Học viên chưa nộp lượt làm bài này." |
| Lượt đã có điểm cuối | 409 | "Lượt làm bài này đã có điểm cuối nên không cần AI gợi ý chấm." |
| Chưa cấu hình AI / chưa có bảng | 503 | "Chức năng AI chấm bài chưa sẵn sàng. Vui lòng thử lại sau." |
| Không có gói / gói 0 lượt | 403 | lý do từ hạn mức |
| Hết lượt | 429 | "Bạn đã dùng hết N lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai." |
| Không còn câu nào cần chấm | 200 | trả danh sách hiện có, không trừ lượt |

## 4. FE-15 — `POST .../ai-reviews/retry` (đổi hành vi)

Xóa câu "chưa chấm được" và câu treo rồi xử lý giống `request` (trừ lượt, chấm ngay ở nền). Message giữ "Đã gửi lại cho AI chấm. Kết quả sẽ có trong ít phút.".
