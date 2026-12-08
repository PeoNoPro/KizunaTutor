# Quickstart: FE-18

## 1. Chạy migration (người phụ trách, DBeaver)

1. Mở `database/migrations/043_membership_ai_quota.sql`, chạy trên DB Supabase.
2. Kiểm tra:

```sql
SELECT plan_name, tutor_daily_ai_limit, learner_daily_ai_limit FROM membership_plans ORDER BY duration_months;
SELECT COUNT(*) FROM ai_feature_quotas;
```

Gói có cả 2 cột NULL (ngoài 3 gói mặc định) đang là "Không giới hạn": Quản lý nên vào trang Gói hội viên gia sư để đặt số.

## 2. Kiểm tra thủ công

1. Quản lý → Gói hội viên gia sư: cột "Lượt AI / ngày"; sửa một gói, thử để trống / số âm / "Không giới hạn".
2. Gia sư → Gói hội viên: mỗi thẻ gói có 2 dòng lượt AI.
3. Gia sư (có gói) → lớp → bài làm trực tiếp → tab "Bài làm của học viên" → mở một lượt đã nộp có câu tự luận:
   - Thấy thanh "Nhờ AI gợi ý chấm" + "Còn X/Y lượt AI hôm nay".
   - Bấm → câu chuyển "AI đang chấm", số lượt giảm 1; vài giây sau có gợi ý.
   - Bấm lại / mở tab thứ hai bấm cùng lúc → không trừ thêm.
4. Hết lượt: đặt lượt gia sư của gói = 1, bấm ở 2 lượt làm bài khác nhau → lần 2 báo hết lượt, nút bị khóa.
5. `GET /api/ai-quota/me` bằng tài khoản học viên đang học gia sư có gói → `dailyLimit` theo gói của gia sư.

## 3. Kiểm tra tự động

```powershell
cd backend; .\mvnw.cmd test -Dtest="AiQuotaServiceImplTest,MembershipPlanAiLimitsTest,ExerciseAiReviewServiceImplTest,MembershipServicesTest"
cd ..; node --test frontend/tests/*.test.mjs
```
