# Data Model: FE-18

Migration: `database/migrations/043_membership_ai_quota.sql` (chạy lại an toàn).

## membership_plans (thêm cột)

| Cột | Kiểu | Ý nghĩa |
| --- | --- | --- |
| `tutor_daily_ai_limit` | `INTEGER NULL`, `CHECK (NULL OR 0..10000)` | Lượt AI / ngày của gia sư có gói này. NULL = không giới hạn, 0 = gói không có AI |
| `learner_daily_ai_limit` | `INTEGER NULL`, `CHECK (NULL OR 0..10000)` | Lượt AI / ngày của mỗi học viên học gia sư có gói này |

Giá trị khởi tạo (chỉ khi cột đang NULL, theo mã gói mặc định):

| Gói | `plan_id` | Gia sư | Học viên |
| --- | --- | --- | --- |
| Khởi Đầu (1 tháng) | `00000000-0000-0000-0001-000000000001` | 20 | 10 |
| Tiêu Chuẩn (3 tháng) | `00000000-0000-0000-0001-000000000002` | 50 | 20 |
| Chuyên Nghiệp (6 tháng) | `00000000-0000-0000-0001-000000000003` | 100 | 30 |

Gói khác giữ NULL (không giới hạn) cho tới khi Quản lý sửa.

## ai_feature_quotas (đã có trong schema; `CREATE TABLE IF NOT EXISTS`)

| Cột | Dùng |
| --- | --- |
| `quota_id` UUID PK | — |
| `user_id` UUID UNIQUE → `users` | Chủ lượt |
| `daily_ai_drawing_limit` | Cột cũ, không dùng (giữ để tương thích) |
| `used_today` INTEGER ≥ 0 | Số lượt đã dùng trong `reset_date` |
| `reset_date` DATE | Ngày (giờ Việt Nam) của `used_today` |
| `updated_at` | Thời điểm cập nhật |

Trừ lượt (nguyên tử):

```sql
UPDATE ai_feature_quotas
SET used_today = CASE WHEN reset_date < :today THEN 1 ELSE used_today + 1 END,
    reset_date = :today, updated_at = CURRENT_TIMESTAMP
WHERE user_id = :userId AND (reset_date < :today OR used_today < :limit)
```

0 dòng cập nhật = hết lượt. Hoàn lượt: `used_today = GREATEST(used_today - 1, 0)` khi `reset_date = ngày đã trừ`.

## exercise_ai_reviews (FE-15, không đổi cấu trúc)

Trạng thái giữ nguyên `PENDING` / `DONE` / `FAILED`. Dòng `PENDING` chỉ được tạo khi gia sư bấm; `updated_at` được làm mới sau mỗi câu chấm xong của cùng lượt (nhịp tim), quá 15 phút không đổi = treo.
