---
description: "Danh sách công việc triển khai FE-18 — Hạn mức lượt AI theo gói hội viên & AI chấm bài theo yêu cầu"
---

# Tasks: FE-18 — Hạn mức lượt AI theo gói hội viên

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/membership-ai-quota-api.md](contracts/membership-ai-quota-api.md), [quickstart.md](quickstart.md).

**Tests**: Có. Unit test không chạm DB; migration do người phụ trách chạy bằng DBeaver.

## Format: `[ID] [P?] [Story] Description`

- Viết tắt: `PAY` = `backend/src/main/java/com/kizuna/features/payment`, `PRG` = `.../features/progress`, `BT` = `backend/src/test/java/com/kizuna/features`, `FE` = `frontend`.

---

## Phase 1: Setup

- [X] T001 Migration `database/migrations/043_membership_ai_quota.sql` (2 cột + CHECK, giá trị 3 gói mặc định, `CREATE TABLE IF NOT EXISTS ai_feature_quotas`)

## Phase 2: Foundational — dịch vụ hạn mức

- [X] T002 `PAY/repository/AiQuotaRepository.java` (`JdbcTemplate`): đọc / ghi thông số gói, gói của gia sư / gia sư của học viên, trừ / hoàn lượt nguyên tử
- [X] T003 `PAY/dto/response/MembershipViews.java`: `AiLimitsView`, `AiQuotaView`; `PlanView`, `PlanManagerView` thêm `aiLimits`
- [X] T004 `PAY/service/AiQuotaService.java` + `PAY/service/impl/AiQuotaServiceImpl.java` (hạn mức theo vai trò, ngày giờ Việt Nam, `consumeOne`, `refundOne`)
- [X] T005 [P] `BT/payment/AiQuotaServiceImplTest.java`

## Phase 3: User Story 1 + 2 — cấu hình và hiển thị thông số gói

- [X] T006 [US1] `MembershipRequests`: 2 trường mới; `MembershipPlanManagerServiceImpl`: kiểm tra 0–10.000 / null, lưu sau insert / update
- [X] T007 [US1] `MembershipViewMapper` + nơi gọi (`listPlans` của Quản lý và gia sư): gắn `aiLimits` (1 câu đọc cho cả danh sách)
- [X] T008 [US1] `BT/payment/MembershipPlanAiLimitsTest.java`; cập nhật test FE-09 bị ảnh hưởng do chữ ký record / constructor
- [X] T009 [US1] `FE/pages/manager-membership-plans`: 2 ô + "Không giới hạn", cột "Lượt AI / ngày", kiểm tra tại ô
- [X] T010 [US2] `FE/pages/tutor-membership/tutor-membership.js`: 2 dòng thông số trên thẻ gói
- [X] T011 [P] Helper định dạng thông số + `FE/tests/membership-ai-limits.test.mjs`

## Phase 4: User Story 3 — FE-15 bấm mới chấm

- [X] T012 [US3] Bộ thực thi 2 luồng, hàng đợi 100 — tạo trong `ExerciseAiReviewServiceImpl` (không đăng ký bean, xem plan.md)
- [X] T013 [US3] `PRG/repository/ExerciseAiReviewRepository.java`: bỏ cửa sổ thời gian, khóa theo lượt, kiểm tra còn `PENDING`, nhịp tim
- [X] T014 [US3] `ExerciseAiReviewService` / `Impl`: bỏ `processPending`, thêm `request`, `retry` chấm ngay; trừ lượt trong giao dịch giữ chỗ; chấm nền; hoàn lượt; thông báo
- [X] T015 [US3] Xóa `PRG/service/impl/ExerciseAiGradingWorker.java`; `ExerciseAiReviewController` thêm `POST /request`
- [X] T016 [US3] Viết lại `BT/progress/ExerciseAiReviewServiceImplTest.java` phần nền → phần bấm chấm
- [X] T017 [US3] `FE/js/api.js` (`API.aiQuota.me`, `API.exerciseAiReviews.request`), `FE/js/exercise-ai-review-helpers.js` (bỏ 7 ngày, trạng thái chờ bấm, câu thanh lượt AI), `FE/js/exercise-ai-review.js` (thanh "Nhờ AI gợi ý chấm") + test helper

## Phase 5: User Story 4 — API hạn mức

- [X] T018 [US4] `PAY/controller/AiQuotaController.java` (`GET /api/ai-quota/me`)

## Phase 6: Polish

- [X] T019 `test-compile`, test liên quan, `node --test`; rà chữ giao diện
- [X] T020 Cập nhật plan.md (ghi chú triển khai), ghi chú thay đổi FE-15 vào `specs/015-ai-exercise-grading/plan.md`
- [X] T021 [US4] `FE/pages/tutor-dashboard/tutor-dashboard.js`: dòng lượt AI chấm bài hôm nay trong khối "Gói hội viên của tôi" (yêu cầu bổ sung 2026-12-09)
