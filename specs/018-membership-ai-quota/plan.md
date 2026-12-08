# Implementation Plan: FE-18 — Hạn mức lượt AI theo gói hội viên & AI chấm bài theo yêu cầu

**Branch**: `han` | **Date**: 2026-12-08 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/018-membership-ai-quota/spec.md`

## Summary

Thêm 2 cột lượt AI / ngày vào `membership_plans` (Quản lý cấu hình trên trang quản lý gói, gia sư thấy trên thẻ gói), một dịch vụ hạn mức `AiQuotaService` trong feature `payment` (tính hạn mức theo gói, trừ / hoàn lượt nguyên tử trên bảng `ai_feature_quotas` có sẵn, làm mới theo ngày giờ Việt Nam) và API `GET /api/ai-quota/me`. FE-15 bỏ bộ chấm nền: gia sư bấm `POST .../ai-reviews/request` (hoặc `retry`), hệ thống giữ chỗ các câu và trừ 1 lượt trong cùng một giao dịch, sau đó chấm ở nền bằng một bộ thực thi 2 luồng; lần bấm không ra gợi ý nào thì hoàn lượt.

## Technical Context

**Language/Version**: Java 17 (Spring Boot 3.3.4); JavaScript ES6+ module.

**Primary Dependencies**: Spring Web, Spring JDBC (`JdbcTemplate`), Spring Tx (`TransactionTemplate`), `ThreadPoolTaskExecutor`. Dùng lại: `ClassroomService` (quyền chấm lớp), `SystemSettingService.aiChoice()` (cấu hình AI), `NotificationEvents`. Không thêm thư viện.

**Storage**: PostgreSQL Supabase dùng chung (pooler cổng 6543, Hikari 5 kết nối). Migration `043_membership_ai_quota.sql` ([data-model.md](data-model.md)); người phụ trách tự chạy bằng DBeaver.

**Testing**: JUnit 5 + Mockito: `AiQuotaServiceImplTest`, `MembershipPlanAiLimitsTest`, `ExerciseAiReviewServiceImplTest` (viết lại phần nền thành phần bấm chấm). `node --test` cho helper giao diện. Không test chạm DB.

**Performance Goals**: Bấm "Nhờ AI gợi ý chấm" trả về < 1 giây (AI chấm ở nền). Trừ lượt: tối đa 2 câu SQL (~110 ms mỗi câu).

**Constraints**:
- Không giữ giao dịch DB khi chờ AI; không dùng `REQUIRES_NEW` (Hikari chỉ 5 kết nối).
- Khóa tư vấn `pg_advisory_xact_lock` chỉ gọi bên trong giao dịch (pooler chế độ transaction).
- Không sửa entity `MembershipPlan` (của Hải): đọc / ghi 2 cột mới bằng `JdbcTemplate` trong `payment/repository`.
- Không sửa `core/` và `ClassroomExceptionHandler` (Linh): FE-15 đổi lỗi hạn mức thành `ClassroomException` cùng mã.

**Scale/Scope**: 1 migration, 1 endpoint mới (hạn mức) + 1 endpoint mới FE-15, 2 trường mới trong API gói, 3 màn giao diện.

## Constitution Check

| Nguyên tắc | Đánh giá |
| --- | --- |
| Nghiệp vụ theo SRS / spec | UC-99/100 + FE-15 + quyết định người phụ trách 2026-12-08 (spec Clarifications) |
| Chỉ sửa phần của mình | `payment` (FE-09), `progress` phần FE-15, trang Quản lý gói, Gói hội viên gia sư, `exercise-ai-review*.js` — đều của Hân. Không sửa `learning_support`, `classroom`, `core`, entity của Hải |
| Service interface + Impl | `AiQuotaService` / `AiQuotaServiceImpl`; `ExerciseAiReviewService` thêm `request` |
| Feature khác qua Service công khai | `progress` → `payment.AiQuotaService`; Hoàng sẽ dùng cùng dịch vụ |
| Không dữ liệu giả | Số lượt đọc từ DB; chưa chạy migration thì ẩn thông số, báo "chưa sẵn sàng" |
| Test đi cùng mã | Có |
| Lỗi tiếng Việt, đúng mã | 403 / 429 / 503 với câu tiếng Việt |

## Project Structure

```text
database/migrations/043_membership_ai_quota.sql                                  (mới)
backend/src/main/java/com/kizuna/features/payment/
├── controller/AiQuotaController.java                                            (mới, GET /api/ai-quota/me)
├── dto/request/MembershipRequests.java                                          (thêm 2 trường vào Create/UpdatePlanRequest)
├── dto/response/MembershipViews.java                                            (thêm AiLimitsView, AiQuotaView; PlanView, PlanManagerView có aiLimits)
├── repository/AiQuotaRepository.java                                            (mới, JdbcTemplate: lượt AI, thông số gói)
├── service/AiQuotaService.java                                                  (mới, interface)
├── service/impl/AiQuotaServiceImpl.java                                         (mới)
├── service/MembershipViewMapper.java                                            (plan / planManager nhận thông số)
├── service/impl/MembershipPlanManagerServiceImpl.java                           (kiểm tra + lưu thông số)
└── service/TutorMembershipService.java (impl: TutorMembershipServiceImpl)       (danh sách gói kèm thông số)
backend/src/main/java/com/kizuna/features/progress/
├── controller/ExerciseAiReviewController.java                                   (thêm POST /request)
├── repository/ExerciseAiReviewRepository.java                                   (bỏ cửa sổ 7 ngày, khóa theo lượt, nhịp tim)
├── service/ExerciseAiReviewService.java                                         (bỏ processPending, thêm request)
├── service/impl/ExerciseAiReviewServiceImpl.java                                (bấm mới chấm, trừ / hoàn lượt)
└── service/impl/ExerciseAiGradingWorker.java                                    (xóa)
frontend/js/api.js                                                               (API.aiQuota.me, API.exerciseAiReviews.request)
frontend/js/exercise-ai-review.js, exercise-ai-review-helpers.js                 (thanh "Nhờ AI gợi ý chấm", bỏ 7 ngày)
frontend/pages/manager-membership-plans/{index.html, manager-membership-plans.js}
frontend/pages/tutor-membership/tutor-membership.js
frontend/tests/exercise-ai-review-helpers.test.mjs, membership-ai-limits.test.mjs (mới)
```

## Complexity Tracking

| Lệch | Vì sao | Phương án đơn giản hơn bị loại vì |
| --- | --- | --- |
| `AiQuotaService` đặt trong `payment` thay vì package mới `ai_quota` như bản thiết kế | Hạn mức tính từ gói hội viên; `payment` không phụ thuộc `progress` / `learning_support` nên không có vòng phụ thuộc | Package mới là thêm một "feature" ngoài danh sách 12 feature của AGENTS.md |
| Đọc / ghi 2 cột mới bằng `JdbcTemplate` thay vì thêm trường vào entity `MembershipPlan` | Entity do Hải tạo; thêm trường vào entity làm mọi truy vấn gói lỗi khi DB chưa chạy migration | Sửa entity buộc mọi máy chạy migration trước khi chạy backend |
| `AiQuotaRepository` đọc `learning_spaces`, `tutors`, `learners` bằng SQL chỉ đọc | Tính hạn mức học viên bằng 1 câu SQL (pooler ~110 ms / câu) | `LearnerClassMembershipService` (Linh) chỉ đếm lớp, không trả gia sư; thêm hàm là sửa mã người khác |
| Không thêm handler vào `ClassroomExceptionHandler`, không thêm exception vào `core/` (khác bản thiết kế và đề xuất của Linh) | FE-15 bắt `BusinessException` của dịch vụ hạn mức và ném lại `ClassroomException` cùng mã + thông điệp, handler sẵn có trả đúng `ClassroomApiResponse` | Thêm handler / exception là sửa mã của Linh và `core/` mà không cần thiết |
| Bộ thực thi riêng 2 luồng cho AI chấm bài, tạo bên trong `ExerciseAiReviewServiceImpl` (không phải bean) | Một khóa AI dùng chung; tránh dồn yêu cầu gây lỗi 429. Đăng ký một bean `Executor` sẽ làm Spring Boot bỏ bộ thực thi `@Async` mặc định của cả hệ thống | Pool mặc định của `@EnableAsync` 8 luồng; bean `ExerciseAiExecutorConfig` như bản đầu của plan |
| Xóa `ExerciseAiGradingWorker` thay vì giữ làm bộ dọn dẹp | Câu "đang chấm" quá hạn đã được hiển thị là "chưa chấm được" khi đọc và xóa khi chấm lại | Bộ dọn dẹp định kỳ chiếm luồng `@Scheduled` dùng chung mà không thêm hành vi nào |

## Ghi chú triển khai

2026-12-08:

- Backend: `payment` thêm `AiQuotaRepository`, `AiQuotaService(Impl)`, `AiQuotaController`; `MembershipViewMapper` / `MembershipPlanManagerServiceImpl` nhận repository qua setter không bắt buộc (test FE-09 dựng tay vẫn chạy). Trước khi đọc / ghi 2 cột mới, repository hỏi `information_schema` một lần (ghi nhớ khi đã có) để câu lỗi "thiếu cột" không làm hỏng giao dịch của API gói khi DB chưa chạy migration 043.
- FE-15: xóa `ExerciseAiGradingWorker` và `processPending`; thêm `request`; `retry` chấm ngay; `ExerciseAiClient.isConfigured()`; ngưỡng treo 15 phút; nhịp tim sau mỗi câu.
- Frontend: `exercise-ai-review*.js` (thanh "Nhờ AI gợi ý chấm" + lượt còn lại), `api.js` (`API.aiQuota`, `API.exerciseAiReviews.request`), `membership-format.js` (định dạng / đọc ô lượt AI), trang Quản lý gói (cột + 2 ô, ẩn khi DB chưa có thông số), thẻ gói của gia sư.
- Kiểm tra: `AiQuotaServiceImplTest` 16, `MembershipPlanAiLimitsTest` 7, `ExerciseAiReviewServiceImplTest` 38 xanh; toàn bộ backend 2071 test, 0 failure, 80 error cũ (test tích hợp cần DB riêng, test xuất Excel đọc file trên máy người khác); frontend 266/266.
- Rà quy tắc (2026-12-08): `consumeOne` trả `null` cho tài khoản không giới hạn để không "hoàn lượt" nhầm; trang Quản lý gói hiện 2 ô lượt AI cả khi chưa có gói nào. Backend khởi động được, `GET /api/ai-quota/me` khi chưa đăng nhập trả 401 tiếng Việt.
- 2026-12-09: Tổng quan gia sư hiện "Còn X/Y lượt AI hôm nay · làm mới lúc 00:00" trong khối Gói hội viên của tôi (gọi `GET /api/ai-quota/me` song song, lỗi thì ẩn dòng). Đã thử thật: bấm "Nhờ AI gợi ý chấm" trừ đúng 1 lượt (`ai_feature_quotas.used_today` = 1).
- Chưa xác minh: chạy thật với DB (cần chạy migration 043) và có khóa AI — làm theo [quickstart.md](quickstart.md) mục 2. Chưa mở trang trên trình duyệt.
