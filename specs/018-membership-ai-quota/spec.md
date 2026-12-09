# Feature Specification: FE-18 — Hạn mức lượt AI theo gói hội viên & AI chấm bài theo yêu cầu của gia sư

**Feature Branch**: `han` (thư mục đặc tả `specs/018-membership-ai-quota`)

**Created**: 2026-12-08

**Status**: Draft — đã làm rõ với người phụ trách (phiên 2026-12-08)

**Input**: Bản thiết kế "Giới hạn Gói Hội Viên & Hạn mức Sử dụng AI" (2026-12-06) do người phụ trách (Hân) gửi, và các quyết định trong phiên thảo luận 2026-12-08.

**Nguồn nghiệp vụ**:

| Nguồn | Nội dung dùng |
| --- | --- |
| SRS UC-99, UC-100 (FE-09, quản lý gói hội viên) | Quản lý thêm / sửa gói: tên, thời hạn, giá, quyền lợi. Bổ sung 2 thông số lượt AI. |
| SRS UC-67 + `specs/015-ai-exercise-grading` (FE-15) | AI gợi ý chấm câu tự gõ; gia sư luôn là người lưu điểm. |
| `.agents/AGENTS.md` luật 8 | AI chỉ gợi ý; thanh toán chỉ cho gói hội viên gia sư. |
| `backend/BACKEND_RULES.md` mục 8.4 | AI lỗi hoặc hết hạn mức: báo tiếng Việt thân thiện, gia sư chấm tay được. |

## Phạm vi

**Trong phạm vi**:
1. Mỗi gói hội viên có 2 thông số Quản lý cấu hình được: **lượt AI của gia sư / ngày** và **lượt AI của mỗi học viên / ngày** (số cụ thể, `0` = gói không có AI, hoặc "Không giới hạn").
2. Hạn mức lượt AI theo ngày, làm mới lúc 00:00 giờ Việt Nam, cho gia sư và học viên; API xem lượt còn lại của chính mình; dịch vụ trừ / hoàn lượt dùng chung cho các tính năng AI.
3. FE-15 đổi sang **gia sư bấm mới chấm**: bỏ việc tự chấm sau khi học viên nộp; mỗi lần bấm "Nhờ AI gợi ý chấm" (hoặc "Chấm lại bằng AI") trừ 1 lượt AI của gia sư.
4. Hiển thị 2 thông số trên thẻ gói ở trang Gói hội viên của gia sư và trong bảng / biểu mẫu Quản lý gói; hiển thị lượt AI còn lại ở màn chấm bài.

**Ngoài phạm vi** (để sau):
- Trừ lượt ở AI Chữa câu và AI Đọc hiểu của học viên, banner lượt còn lại ở 2 trang đó — mã của Hoàng (`learning_support`); người phụ trách sẽ báo Hoàng dùng dịch vụ hạn mức của feature này.
- Giới hạn số học viên tối đa của gia sư (`max_students`) và các chỗ chặn ở kết nối / học thử / tạo lớp / tìm kiếm.
- Mua thêm lượt lẻ, gói cho học viên, báo cáo lịch sử dùng AI.

## Clarifications

### Session 2026-12-08

- Q: FE-15 chấm lúc nào? → A: **Chỉ khi gia sư bấm.** Bỏ hẳn việc tự chấm sau khi học viên nộp bài.
- Q: Một lần bấm tính mấy lượt? → A: **1 lượt cho cả bài** (mọi câu tự gõ chờ chấm của lượt làm bài). Bấm lại khi AI đang chấm không bị trừ thêm.
- Q: Giới hạn 7 ngày cũ? → A: Bỏ; bài nộp lâu hơn vẫn nhờ AI chấm được.
- Q: Lượt AI của gia sư tính theo gì? → A: Theo gói hội viên gia sư đang có; Quản lý cấu hình trên từng gói.
- Q: Lượt AI của học viên tính theo gì? → A: Theo gói của gia sư đang dạy học viên đó; học nhiều gia sư thì lấy mức cao nhất.
- Q: Lượt AI của gia sư dùng cho tính năng nào? → A: Chỉ AI chấm bài (gia sư không có trang AI Chữa câu / Đọc hiểu).
- Q: Giới hạn số học viên? → A: Tạm thời không làm.

## User Scenarios & Testing *(mandatory)*

### User Story 1 — Quản lý cấu hình lượt AI cho từng gói (Priority: P1)

**Independent Test**: sửa gói "Tiêu Chuẩn" thành 60 lượt gia sư / 25 lượt học viên; danh sách gói và trang gói của gia sư hiện đúng số mới.

**Acceptance Scenarios**:

1. **Given** Quản lý mở biểu mẫu thêm / sửa gói, **Then** có 2 ô "Lượt AI của gia sư / ngày" và "Lượt AI của mỗi học viên / ngày", mỗi ô có lựa chọn "Không giới hạn".
2. **When** nhập số nguyên 0–10.000 rồi lưu, **Then** gói lưu đúng số; chọn "Không giới hạn" thì lưu là không giới hạn.
3. **When** để trống ô (không chọn "Không giới hạn"), nhập số âm, số lẻ hoặc lớn hơn 10.000, **Then** báo lỗi tại ô, không lưu.
4. **Given** bảng danh sách gói, **Then** có cột "Lượt AI / ngày" hiển thị "Gia sư: X · Học viên: Y" (hoặc "Không giới hạn", "Không có AI").
5. **Given** gói đang có gia sư dùng, **When** Quản lý đổi số lượt, **Then** số mới áp dụng ngay cho lần dùng AI tiếp theo; lượt đã dùng trong ngày giữ nguyên.

### User Story 2 — Gia sư thấy lượt AI của từng gói trước khi mua (Priority: P2)

1. **Given** gia sư mở trang Gói hội viên, **Then** mỗi thẻ gói hiện 2 dòng ngay dưới giá: "X lượt AI chấm bài / ngày" và "X lượt AI cho mỗi học viên / ngày" (hoặc "Không giới hạn…", "Không bao gồm AI…").

### User Story 3 — Gia sư bấm nhờ AI gợi ý chấm (Priority: P1)

**Independent Test**: lượt đã nộp có 2 câu tự luận chờ chấm; gia sư bấm "Nhờ AI gợi ý chấm"; lượt AI của gia sư giảm 1; hai câu chuyển "AI đang chấm" rồi có gợi ý.

**Acceptance Scenarios**:

1. **Given** lượt làm bài đã nộp, chưa có điểm cuối, có câu tự gõ chờ chấm chưa có gợi ý, **Then** màn chấm hiện thanh "Nhờ AI gợi ý chấm" kèm "Còn X/Y lượt AI hôm nay · làm mới lúc 00:00".
2. **When** gia sư bấm, **Then** hệ thống trừ đúng 1 lượt, đánh dấu các câu đó "AI đang chấm", trả về ngay; AI chấm ở nền và màn tự cập nhật.
3. **Given** câu học viên để trống hoặc khớp đáp án gia sư nhập, **Then** có gợi ý ngay không gọi AI; nếu cả bài chỉ có các câu như vậy thì **không trừ lượt**.
4. **Given** gia sư bấm lần nữa khi AI đang chấm (hoặc bấm đúp), **Then** không trừ thêm lượt, không gọi AI trùng.
5. **Given** AI không chấm được câu nào của lần bấm đó (lỗi, quá thời gian, sai định dạng), **Then** lượt được hoàn lại; câu ở trạng thái "AI chưa chấm được", có nút "Chấm lại bằng AI".
6. **When** bấm "Chấm lại bằng AI", **Then** các câu chưa chấm được / bị treo được chấm lại, trừ 1 lượt theo đúng quy tắc trên.
7. **Given** hết lượt trong ngày, **Then** nút bị khóa, hiện "Bạn đã dùng hết Y lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai."; gọi thẳng API trả lỗi tương ứng, không trừ, không gọi AI.
8. **Given** gia sư không có gói còn hạn, hoặc gói có 0 lượt, **Then** nút bị khóa kèm lý do tiếng Việt.
9. **Given** chưa cấu hình AI trong trang Quản trị, **When** bấm, **Then** báo "Chức năng AI chấm bài chưa sẵn sàng…", không trừ lượt.
10. **Given** lượt đã có điểm cuối hoặc chưa nộp, **Then** không có nút; gọi API trả lỗi trạng thái, không trừ lượt.
11. **When** AI chấm xong mọi câu của lần bấm, **Then** gia sư nhận một thông báo "AI đã gợi ý điểm bài làm" như FE-15 hiện có.

### User Story 4 — Xem lượt AI còn lại của mình (Priority: P2)

1. **When** người dùng đã đăng nhập gọi xem hạn mức, **Then** nhận: gói đang áp dụng, giới hạn / ngày, đã dùng, còn lại, có phải không giới hạn, thời điểm làm mới, lý do khi không được dùng.
2. Tài khoản vận hành (Quản trị viên, Quản lý, Cán bộ học vụ, Chăm sóc khách hàng): không giới hạn.
3. Học viên: không học lớp nào (đang học / tạm dừng) với gia sư còn gói → 0 lượt, lý do "Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI."

### Edge Cases

- Qua 00:00 giờ Việt Nam: lượt đã dùng tính lại từ 0 mà không cần tác vụ nền.
- Hai lần bấm cùng lúc ở hai tab: chỉ một lần trừ lượt và gọi AI cho mỗi câu.
- Hết lượt đúng lúc bấm: không lưu dòng "đang chấm" nào (trừ lượt và giữ chỗ cùng thành công hoặc cùng hủy).
- Máy chủ khởi động lại khi AI đang chấm: câu "đang chấm" quá 15 phút không tiến triển hiện "AI chưa chấm được", chấm lại được (trừ 1 lượt).
- Nâng cấp gói (gói mới nối tiếp): áp dụng gói cao nhất còn hiệu lực (gói thời hạn dài hơn), như quy tắc hiện có của FE-09.
- Quản lý giảm lượt xuống dưới số đã dùng hôm nay: còn lại = 0 tới 00:00.
- Gói tạo trước tính năng này (ngoài 3 gói mặc định): 2 thông số để "Không giới hạn" cho tới khi Quản lý sửa.
- Chưa chạy migration: trang quản lý / gói của gia sư vẫn mở được (không hiện thông số); xem hạn mức và nhờ AI chấm báo "chưa sẵn sàng", không trừ lượt.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: Gói hội viên có `tutorDailyAiLimit` và `learnerDailyAiLimit`: số nguyên 0–10.000 hoặc không giới hạn. Ba gói mặc định khởi tạo: Khởi Đầu 20 / 10, Tiêu Chuẩn 50 / 20, Chuyên Nghiệp 100 / 30 (gia sư / học viên).
- **FR-002**: API Quản lý thêm / sửa gói nhận và kiểm tra 2 trường; danh sách gói của Quản lý và của gia sư trả 2 trường.
- **FR-003**: Hạn mức ngày của gia sư = thông số của gói cao nhất còn hiệu lực; không có gói → 0.
- **FR-004**: Hạn mức ngày của học viên = mức cao nhất trong gói cao nhất còn hiệu lực của các gia sư có lớp đang học / tạm dừng với học viên; có gói "không giới hạn" → không giới hạn; không có → 0.
- **FR-005**: Tài khoản vận hành không giới hạn.
- **FR-006**: Ngày tính theo giờ Việt Nam; số đã dùng về 0 khi sang ngày mới. Trừ lượt là thao tác nguyên tử, không vượt giới hạn khi gọi đồng thời.
- **FR-007**: Hoàn 1 lượt khi lần dùng đó không ra kết quả AI nào. Không trừ lượt khi đầu vào không cần gọi AI hoặc AI chưa được cấu hình.
- **FR-008**: `GET /api/ai-quota/me` trả hạn mức của người đang đăng nhập.
- **FR-009**: FE-15: bỏ tự chấm nền và giới hạn 7 ngày; thêm `POST .../ai-reviews/request`; `POST .../retry` chấm lại ngay và tính lượt như `request`. Chỉ gia sư được chấm điểm lớp đó.
- **FR-010**: Lỗi hết lượt / không có quyền dùng AI trả thông điệp tiếng Việt đúng mã (429 / 403), không thành lỗi hệ thống.
- **FR-011**: Giao diện: biểu mẫu + bảng Quản lý gói, thẻ gói của gia sư, thanh nhờ AI chấm có lượt còn lại. Tiếng Việt, không in hoa toàn bộ, không lộ mã.

### Key Entities

- **MembershipPlan** (`membership_plans`, thêm 2 cột): `tutor_daily_ai_limit`, `learner_daily_ai_limit` (NULL = không giới hạn).
- **AiFeatureQuota** (`ai_feature_quotas`, đã có trong schema): mỗi người dùng một dòng — `used_today`, `reset_date`.
- **ExerciseAiReview** (`exercise_ai_reviews`, FE-15, không đổi cấu trúc).

## Success Criteria *(mandatory)*

- **SC-001**: 0 trường hợp số lượt đã dùng trong ngày vượt giới hạn khi gọi đồng thời (unit test câu lệnh nguyên tử + kiểm tra thủ công 2 tab).
- **SC-002**: Mỗi lần bấm nhờ AI chấm trừ tối đa 1 lượt; lần bấm không có kết quả AI nào được hoàn lượt (unit test).
- **SC-003**: Không có lời gọi AI nào cho lượt làm bài khi gia sư chưa bấm (unit test: không còn bộ chấm nền).
- **SC-004**: Quản lý đổi thông số → lần kiểm tra hạn mức kế tiếp dùng số mới (unit test).
- **SC-005**: Gia sư thấy lượt còn lại ngay trên màn chấm, không phải mở trang khác.

## Assumptions

- Số lượt mặc định của 3 gói theo bảng đề xuất trong phiên 2026-12-08; Quản lý chỉnh lại được bất kỳ lúc nào.
- Bảng `ai_feature_quotas` đã có trên DB (seed cũ có dữ liệu); migration tạo nếu chưa có. Cột `daily_ai_drawing_limit` cũ giữ nguyên, không dùng.
- Một khóa AI dùng chung toàn hệ thống: AI chấm bài chạy tối đa 2 luồng song song.
