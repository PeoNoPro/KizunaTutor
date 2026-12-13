# API Contract: FE-07 Assignments

Base: `/api/classrooms/{spaceId}/assignments`. Header `Authorization: Bearer <token>`. Phản hồi `{success, message, data, timestamp}` như FE-06; lỗi 400/401/403/404/409/413 với message tiếng Việt.

## GET /
Gia sư/học viên của lớp. Sắp xếp `createdAt` giảm dần.
```json
{"data":[{"assignmentId":"uuid","title":"…","description":"…","dueDate":"…|null","totalPoints":100.00,
  "attachments":[{"fileId":"uuid","fileName":"de-bai.pdf","fileType":"PDF|DOC|DOCX|PNG|JPG|MP3","fileSize":123456}],"createdAt":"…","dueOver":false,"submissionState":"NOT_SUBMITTED|ON_TIME|LATE|OVERDUE_NOT_SUBMITTED|GRADED",
  "attemptCount":0,"grade":null,"canSubmit":true,"canEditSubmission":false,"canGrade":false,"canEdit":true}]}
```
`submissionState` là mã nội bộ; UI ánh xạ sang nhãn tiếng Việt.

## POST /  *(gia sư — giao bài tập, MỘT lần gửi)*
`multipart/form-data`: `title`, `description`, `dueDate` (ISO, tùy chọn, vd `2026-11-10T16:59:00Z`), `totalPoints` (tùy chọn, mặc định 100), nhiều phần `file` (tệp đề bài, tối đa 5).
Kiểm tra tất cả: tiêu đề; **nội dung hoặc ≥ 1 tệp**; hạn nộp ở tương lai; điểm 1–999,99; từng tệp (định dạng, nội dung khớp đuôi, ≤ 25 MB).
**Lỗi bất kỳ (kể cả một tệp) → không lưu gì**; lỗi tệp ghi rõ tên tệp: `Tệp "x.docx": …` (`fieldErrors.file`). → 201 AssignmentSummary.

## GET /{assignmentId}
`data` = AssignmentSummary + `submissions: [{submissionId, attemptNumber, content, files:[{fileId, fileName, fileType, fileSize}], submittedAt, onTime, grade, tutorFeedback, graded, gradedAt}]`.
Mỗi học viên **một** bài nộp cho mỗi bài tập: mảng có 0 hoặc 1 phần tử (dữ liệu cũ nhiều lần nộp → trả lần mới nhất).

## PUT /{assignmentId}  *(gia sư — sửa bài tập, MỘT lần gửi)*
`multipart/form-data` như POST + `removeFileIds` (lặp lại, id tệp đề bài cần gỡ). Thay tệp = gỡ + thêm trong cùng lần gửi.
Chỉ kiểm tra **kết quả cuối** (≤ 5 tệp; nội dung hoặc ≥ 1 tệp); lỗi bất kỳ → bài tập giữ nguyên như trước. → 200, "Cập nhật bài tập thành công." 409 nếu đã có bài được chấm.

## DELETE /{assignmentId}  *(gia sư — xóa bài tập chưa ai nộp)*
→ 200, message "Đã xóa bài tập." Xóa luôn tệp đề bài (R2, sau khi lưu xong). Nếu học viên đã thấy bài (đã mở) → thông báo "Bài tập đã bị gỡ".
409 "Học viên đã nộp bài này nên không thể xóa." nếu đã có bài nộp; 403 không phải gia sư của lớp; lớp phải đang học (ACTIVE).

## Thông báo bài mới / đề mới (gửi lúc MỞ, không phải lúc tạo)
- Bài tập / đề online có giờ mở (`opensAt`) ở tương lai: học viên **chưa** nhận thông báo khi gia sư tạo; đúng giờ mở (bộ hẹn giờ quét mỗi 1 phút, nhìn lại 7 ngày) mới gửi "bài mới / đề mới". Mỗi bài chỉ báo một lần (khóa `assignment:<id>:published` / `exercise:<id>:published`).
- Sửa bài khi chưa mở: không báo; sửa làm bài mở ngay: báo "bài mới"; sửa bài đã mở: báo "cập nhật" như cũ.
- Thông báo chấm điểm / sửa điểm **không kèm điểm**: `Lớp "L": bài "X" đã được chấm. Vào lớp để xem điểm.` / `Lớp "L": bài "X" được sửa điểm. Vào lớp để xem điểm mới.` (đề làm trực tiếp: `… lượt N đã được chấm…`; gia sư sửa đáp án làm lượt đã có điểm đổi điểm → `… được chấm lại do gia sư sửa đáp án…`).
- Mọi thông báo bài tập / đề mở đầu bằng `Lớp "<tên lớp>": …` rồi tới việc và ngày giờ, để khung chuông (2 dòng) đọc đủ ý chính. Gia sư nhận `Lớp "L": học viên vừa nộp bài "X"` (+ `, chấm được sau hạn nộp.` khi chưa hết hạn).

## Hạn sửa điểm đề làm trực tiếp (migration `050_exercise_attempt_graded_at.sql`)
`exercise_attempts.graded_at` = lúc lượt làm có điểm lần đầu (trở lại chờ chấm thì xóa). Gia sư sửa điểm được trong **3 ngày** kể từ `graded_at`; quá hạn → 409 "Đã quá 3 ngày kể từ lúc lượt làm bài có điểm nên không thể sửa điểm nữa."
AttemptView có thêm `regradeDeadline` (ISO, `null` nếu chưa có điểm). Màn chấm bài ghi "Sửa điểm được đến …" và khóa nút Lưu điểm khi quá hạn.

## Tệp đề bài — `assignment_files` (migration `013_fe07_multi_files.sql`)
Lưu cùng lúc với POST/PUT bài tập (không còn API thêm/gỡ tệp riêng). Định dạng PDF, DOC, DOCX, PNG, JPG, MP3; mỗi tệp ≤ 25 MB; ≤ 5 tệp; mỗi lần gửi ≤ 100 MB (413 nếu vượt).
- `GET /{assignmentId}/files/{fileId}` *(gia sư/học viên của lớp)* → nội dung tệp (`inline`; tệp Word trình duyệt tải về).

## POST /{assignmentId}/submissions  *(học viên — nộp lần đầu)*
`multipart/form-data`: `content` (tùy chọn), nhiều phần `file` (tùy chọn, ≤ 5 tệp); cần nội dung hoặc ít nhất một tệp. → 201, message "Nộp bài tập thành công."
Còn hạn, hoặc quá hạn nhưng chưa nộp lần nào (nộp muộn 1 lần). 409 nếu đã nộp (phải sửa bài nộp), đã chấm, lớp chỉ xem.

## PUT /{assignmentId}/submissions/{submissionId}  *(học viên — sửa bài đã nộp)*
`multipart/form-data`: `content` (nội dung mới), `removeFileIds` (lặp lại, id tệp cần gỡ), nhiều phần `file` (tệp thêm). → 200, message "Cập nhật bài nộp thành công.", `submittedAt` cập nhật.
Chỉ khi còn hạn (bài không có hạn: tới khi được chấm) và chưa được chấm. Sau khi sửa vẫn phải còn nội dung hoặc ≥ 1 tệp; tổng ≤ 5 tệp.
Lỗi: 400 dữ liệu/tệp; 403 không phải bài nộp hiện tại của mình; 404 tệp cần gỡ không thuộc bài nộp; 409 quá hạn / đã chấm / lớp chỉ xem.

**Lớp đã hoàn thành (COMPLETED):** học viên vẫn nộp / sửa bài và làm đề online đã giao cho đến hết hạn của từng bài: bài tập nộp được tới `dueDate` (không nhận nộp muộn nữa dù `allowLate = true`; bài không đặt hạn thì đóng); đề online làm được tới `closesAt` (đề không đặt giờ đóng thì đóng). Ngoài hạn → 409 "Khóa học đã kết thúc và bài tập này đã hết hạn nộp…". Gia sư không giao / sửa bài và đề ở lớp đã hoàn thành; chấm và sửa điểm như cũ. Lớp CLOSED vẫn chỉ xem hoàn toàn.

## GET /{assignmentId}/submissions/{submissionId}/files/{fileId}
Gia sư/học viên của lớp → nội dung tệp bài làm (`inline`), lỗi trả JSON. Lưu ở bảng `submission_files`.

## PUT /{assignmentId}/submissions/{submissionId}/grade  *(gia sư)*
`{"grade": 85.5, "feedback": "…"}` → 200, message "Đã gửi điểm và nhận xét." 409 nếu chưa hết hạn / đã chấm / không phải bài nộp hiện tại.

## GET `/api/classrooms/homework`  *(gia sư / học viên — bài tập của mọi lớp, MỘT lần gọi)*
Dùng cho trang tổng hợp (gia sư: "Quản lý bài tập"; học viên: "Bài tập của tôi") thay cho gọi `GET /{spaceId}/assignments`
và `GET /{spaceId}/exercises` riêng từng lớp. Chỉ lớp đã mở (`ACTIVE`, `COMPLETED`) của người gọi; lớp chờ xác nhận / đã đóng không có.
Mỗi phần tử giống hệt phản hồi của hai API theo lớp (cùng quyền, cùng lọc: học viên chỉ thấy bài đã mở / đề đã giao).
```json
{"data":[{"spaceId":"uuid",
  "assignments":[ /* AssignmentSummary như GET /{spaceId}/assignments */ ],
  "exercises":[ /* ExerciseSummary như GET /{spaceId}/exercises */ ],
  "error":null}]}
```
Một lớp lỗi không làm hỏng cả phản hồi: lớp đó có `assignments: []`, `exercises: []`, `error` = thông báo tiếng Việt; các lớp khác vẫn đủ.
401 nếu chưa đăng nhập.

## Ảnh của câu hỏi đề làm trực tiếp
- Lưu bài (lưu nháp hoặc giao): ảnh gia sư bỏ khỏi câu bị **xóa luôn** (DB và R2 sau khi commit). Xóa bài → xóa luôn ảnh của bài.
- Ảnh đã tải lên nhưng bài không được lưu: vẫn dọn sau 1 ngày khi gia sư của lớp tải ảnh mới.

## Câu tự luận của đề cũ còn đáp án (`accepted`)
Viết khớp đáp án → đúng; viết khác → chờ chấm (AI gợi ý, gia sư duyệt) như điền khuyết, không còn cho 0 điểm tự động; bỏ trống → 0 điểm.

## Giờ mở / hạn nộp / giờ đóng đề không quá ngày kết thúc khóa
- Bài nộp file (`opensAt`, `dueDate`) và đề làm trực tiếp (`opensAt`, `closesAt`): không được sau 23:59 ngày học buổi cuối của khóa (`courseEndDate`). Vi phạm → 400, `fieldErrors.<ô>` = "… không được sau ngày kết thúc khóa học (dd/MM/yyyy)." Khóa không giới hạn số buổi → không giới hạn.
- Chỉ kiểm tra ô vừa đổi: khóa bị kéo kết thúc sớm sau khi đã giao thì bài cũ giữ nguyên hạn (học viên vẫn nộp tới hạn), sửa phần khác vẫn được.
- Xóa đề làm trực tiếp học viên đã thấy (đã giao, đã tới giờ mở) → thông báo "Bài làm trực tiếp đã bị gỡ".
- Không có hạn chấm cho gia sư; chỉ có hạn sửa điểm 3 ngày.
