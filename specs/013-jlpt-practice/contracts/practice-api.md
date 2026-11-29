# API Contract: FE-13 — Luyện đề JLPT

Suy ngược từ `PracticeAdminController`, `PracticeLearnerController`, `PracticeMediaController`. Các endpoint trả JSON trực tiếp (không bọc `{success,data}`); lỗi nghiệp vụ qua `BusinessException` → `{ success:false, message, timestamp }`. Mã phần thi: `VOCAB`, `GRAMMAR_READING`, `LISTENING`.

## 1. Học vụ — `/api/academic/practice` (chỉ `ROLE_ACADEMIC_OFFICER`)

| Method & đường dẫn | Mô tả | Lỗi chính |
|---|---|---|
| `GET /template` | Tải `mau-de-luyen-thi.xlsx` | — |
| `GET /exams?level=&status=` | Danh sách đề (có `hasAudio`, số câu, trạng thái + nhãn) | 400 trạng thái lạ |
| `GET /exams/{id}` | Chi tiết + xem trước theo mondai, **kèm đáp án** | 404 |
| `POST /exams` (multipart: `file`=xlsx, `images`[]) | Tạo đề **Nháp** | 400 kèm `details:[{row,message}]` khi tệp lỗi; 413 >5 MB |
| `POST /exams/{id}/import` (multipart) | Nhập lại thay nội dung | 409 nếu không phải Nháp hoặc đã có người làm |
| `PUT /exams/{id}` | Sửa thông tin: `title, level, examMonth(YYYY-MM), source, minutes*, version` | 409 phiên bản cũ; 409 đổi cấp độ khi đã có người làm; 400 dữ liệu sai |
| `PUT /exams/{id}/questions/{qid}` | Sửa câu: `stem, options[2–4], correct, explanation, script` | 409 đổi đáp án/số lựa chọn khi đã có người làm; 400 cú pháp |
| `POST /exams/{id}/questions/{qid}/image?target=question\|group` | multipart `file`; không gửi `file` = bỏ ảnh | 400 định dạng; 413 >5 MB |
| `PUT /exams/{id}/audio?name=` | Thân yêu cầu = nội dung file nghe (stream), `Content-Type` MP3/M4A/WAV/OGG | 400 loại/chữ ký sai; quá 200 MB |
| `POST /exams/{id}/publish` | → Đã đăng (không nhận `version`) | 409 chưa có câu / thiếu file nghe |
| `POST /exams/{id}/hide` | → Ẩn (không nhận `version`; API cho phép cả đề Nháp) | 404 |
| `DELETE /exams/{id}` | Xóa (204) | 409 đề đã đăng/đã có người làm |

Lỗi tệp đề (400): `{ success:false, message:"Tệp đề còn N lỗi, chưa lưu gì...", details:[{row, message}] }` (`row=0` là lỗi ở sheet `De` hoặc ảnh thiếu).

## 2. Học viên — `/api/learner/practice` (chỉ `ROLE_LEARNER`, qua cổng mở khóa công cụ học)

| Method & đường dẫn | Body / query | Trả về |
|---|---|---|
| `GET /options` | — | `{ levels:[{level, exams:[{examId,title,examMonth,counts{section},minutes{section}}]}], sectionLabels }` (chỉ đề Đã đăng) |
| `POST /attempts` | `{ level, examId, sections:[...], wrongOnly:boolean }` | `{ attemptId }`; 400 thiếu cấp/đề/phần; 404 đề không còn mở; 409 không có câu phù hợp / chưa có câu sai | *(`wrongOnly:true` chưa được giao diện dùng.)*
| `GET /attempts?page=&size=` | `size` 1–50 | `{ items:[summary], page, size, totalElements }` |
| `GET /attempts/{id}` | — | `summary` + `questions[]`, `serverTime`, `minutes`; đã nộp thêm `isCorrect`, `correct`, `explanation`, `script`, `sectionScores[{section,label,total,correct}]`. Quá hạn → tự nộp. 404 nếu không phải chủ bài |
| `PUT /attempts/{id}/answers/{qid}` | `{ chosen:1..4\|null, flagged }` | `{saved:true}`; hết giờ → `{saved:false, expired:true, message}` (đã chấm); 409 đã nộp |
| `POST /attempts/{id}/submit` | — | như `GET /attempts/{id}` sau chấm |

`summary`: `attemptId, level, mode("EXAM"), modeLabel("Theo đề"), wrongOnly, sections[], sectionLabels[], examId, examTitle, questionCount, correctCount, startedAt, deadlineAt, submittedAt, submitted`.

`question` (bài chưa nộp không có `correct/explanation/script`): `questionId, examId, examTitle, section, sectionLabel, mondaiId, mondaiNumber, instruction, groupId, passage, groupImageUrl, number, stem, options[], imageUrl, audio{url}?, position, chosen, flagged`.

## 3. Media — `GET /api/practice/media/{fileId}?exp=&sig=` (không cần đăng nhập)

Đường dẫn ký HMAC có hạn **6 giờ** (`exp` là epoch giây); bài làm mở lại sau hơn 6 giờ phải tải lại trang để lấy đường dẫn mới. Hết hạn/sai chữ ký → 403; không có tệp → 404. Có R2 → `302` tới liên kết ký của kho; không → `200` nội dung, `X-Content-Type-Options: nosniff`, hỗ trợ Range.

## 4. Trang giao diện

| Đường dẫn | Trang | Vai trò |
|---|---|---|
| `/academic/practice` | `academic-practice` (Ngân hàng đề) | Học vụ |
| `/academic/practice/detail` | `academic-practice-detail` | Học vụ |
| `/learner/practice` | `practice` (hộp chọn) | Học viên |
| `/learner/practice/attempt` | `practice-attempt` (làm bài/kết quả) | Học viên |
| `/learner/practice/history` | `practice-history` | Học viên |
