# API Contract: FE-06 Classrooms

Base: `http://localhost:8085/api`. Mọi endpoint yêu cầu `Authorization: Bearer <token>`.
Response bọc theo chuẩn dự án: `{ "success": bool, "message": string, "data": any, "timestamp": string }`. `message` luôn tiếng Việt.

| Mã | Khi nào |
|---|---|
| 400 | Dữ liệu/tệp không hợp lệ (kèm `data.fieldErrors` nếu là lỗi trường) |
| 401 | Thiếu/sai/hết hạn token |
| 403 | Sai vai trò hoặc không thuộc lớp |
| 404 | Lớp/tài liệu không tồn tại (hoặc không thuộc lớp) |
| 409 | Trùng lớp đang hoạt động; trùng lịch học; lớp ở chế độ chỉ xem |
| 413 | Tệp vượt 25 MB hoặc một lần tải vượt 100 MB |
| 503 | Kho lưu trữ chưa cấu hình/không phản hồi |

## GET /classrooms

Gia sư → lớp của mình; học viên → lớp mình tham gia. Sắp xếp `createdAt` giảm dần.

```json
{ "data": [ { "spaceId": "uuid", "title": "N4 cấp tốc", "status": "ACTIVE",
  "tutorId": "uuid", "tutorName": "…", "learnerId": "uuid", "learnerName": "…",
  "createdAt": "2026-11-03T10:00:00Z", "readOnly": false, "materialCount": 3,
  "schedules": [ { "scheduleId": "uuid", "dayOfWeek": 1, "startTime": "19:00", "endTime": "20:30" } ] } ] }
```
`dayOfWeek`: 1 = Thứ Hai … 7 = Chủ nhật. `schedules` sắp theo thứ rồi giờ bắt đầu.

## GET /classrooms/eligible-learners  *(chỉ gia sư)*

```json
{ "data": [ { "learnerId": "uuid", "fullName": "…", "email": "…", "avatarUrl": null,
  "learningMode": "ONLINE|OFFLINE|null", "locationDetails": "string|null",
  "slots": [ { "dayOfWeek": 2, "startTime": "19:00", "endTime": "20:00" } ],
  "allowedModes": ["ONLINE"] } ] }
```
`learningMode` / `locationDetails` / `slots`: theo yêu cầu kết nối khóa học (DIRECT, ACCEPTED) được nhận gần nhất.
`allowedModes`: hình thức gia sư được chọn khi tạo lớp. Có `learningMode` → chỉ đúng hình thức đó (khóa như lịch học).
Kết nối kiểu cũ (không có `learningMode`) → theo `teaching_format` bài đăng đang hiển thị của gia sư
(`ONLINE` → `["ONLINE"]`, `OFFLINE` → `["OFFLINE"]`, `BOTH` hoặc chưa có bài đăng → `["ONLINE","OFFLINE"]`).
`lastUnconfirmedAt`: thời điểm lớp gần nhất với học viên này tự đóng vì quá hạn xác nhận (null nếu lớp gần nhất không phải vậy);
form tạo lớp nhắc gia sư liên hệ học viên trước khi tạo lại. Lớp đã đóng không chặn việc tạo lại lớp.

## POST /classrooms  *(chỉ gia sư)*

Tạo lớp = chọn học viên đã kết nối + tên lớp + lịch học hằng tuần. Chấp nhận kết nối KHÔNG tự tạo lớp.
Body `{ "learnerId": "uuid", "title": "string 1–150", "schedules": [ { "dayOfWeek": 1, "startTime": "19:00", "endTime": "20:30" } ] }` → 201, message "Tạo lớp học thành công.", `data` = ClassroomSummary.
Quy tắc lịch: 1–14 buổi/tuần; mỗi buổi 60 – 120 phút, giờ bắt đầu < giờ kết thúc; không trùng giờ nhau, không trùng lịch các lớp ACTIVE/PAUSED của gia sư hoặc của học viên (không lộ tên lớp của gia sư khác); không trùng buổi học thử `CONFIRMED`/`RESCHEDULED` chưa diễn ra của gia sư hoặc học viên (đọc `trial_bookings`, giờ Việt Nam).
Hình thức học (body thêm `learningMode`, `meetingLink`, `locationDetails`, không bắt buộc): khóa như lịch học.
Học viên đã chọn hình thức khi kết nối → lớp theo đúng hình thức đó (để trống = lấy theo kết nối; `locationDetails` để trống = địa điểm học viên ghi);
gửi hình thức khác → 400 `fieldErrors.learningMode` "Hình thức học phải theo đúng hình thức học viên đã chọn khi kết nối (…)".
Kết nối kiểu cũ → phải nằm trong `allowedModes` theo bài đăng, ngoài phạm vi → 400 `fieldErrors.learningMode`.
Gia sư chỉ nhập link (online) hoặc địa điểm (trực tiếp). Đổi hình thức sau khi lớp hoạt động: `PUT /classrooms/{spaceId}/delivery`.
Lỗi: 400 tên lớp / lịch không hợp lệ (`fieldErrors.schedules`); 400 hình thức học (`fieldErrors.learningMode`); 403 học viên chưa kết nối; 409 đã có lớp đang hoạt động; 409 trùng lịch; 409 hội viên hết hạn.

## GET /classrooms/schedules/me
Thời khóa biểu của người đang đăng nhập (gia sư hoặc học viên): lịch hằng tuần của mọi lớp `ACTIVE`/`PAUSED`, sắp theo thứ rồi giờ. Dùng cho lưới tuần "Lịch giảng dạy" (FE-05).
```json
{ "data": [ { "scheduleId": "uuid", "spaceId": "uuid", "classTitle": "Lớp N4", "partnerName": "Trần Minh Anh",
  "classStatus": "ACTIVE", "dayOfWeek": 1, "startTime": "19:00", "endTime": "20:30", "classStartedAt": "2026-11-08T09:00:00Z" } ] }
```
`partnerName` = tên học viên khi người xem là gia sư, tên gia sư khi người xem là học viên. Giao diện chỉ vẽ buổi học từ tuần mở lớp (`classStartedAt`) trở đi.

## Mở sẵn hộp thoại Tạo lớp
Trang `/tutor/classrooms?taoLop=1&learnerId={learnerId}` tự mở hộp thoại Tạo lớp và chọn sẵn học viên (dùng cho nút "Tạo lớp học" của trang Yêu cầu kết nối / Lịch giảng dạy). Học viên chưa đủ điều kiện thì hiện thông báo dưới ô chọn học viên.

## GET /classrooms/{spaceId}/schedules
Gia sư/học viên của lớp → danh sách buổi học.

## POST /classrooms/{spaceId}/schedules  *(gia sư của lớp)*
Body `{ "dayOfWeek": 3, "startTime": "18:00", "endTime": "19:30" }` → 201, message "Thêm buổi học thành công.". Quy tắc như trên; 409 nếu đủ 14 buổi, trùng lịch, lớp chỉ xem.

## PUT /classrooms/{spaceId}/schedules/{scheduleId}  *(gia sư của lớp)*
Body như POST → 200, message "Cập nhật lịch học thành công.". 404 nếu buổi học không thuộc lớp; 403 nếu không phải gia sư của lớp; 409 trùng lịch / lớp chỉ xem.

## DELETE /classrooms/{spaceId}/schedules/{scheduleId}  *(gia sư của lớp)*
Xóa một buổi học → 200, message "Xóa buổi học thành công.". 409 (`fieldErrors.schedules`) nếu đó là buổi cuối cùng của lớp (lớp luôn cần ít nhất 1 buổi/tuần); 404 nếu buổi học không thuộc lớp; 403/409 như PUT.
Lưu trữ: bảng `class_schedules` — migration `database/migrations/012_fe06_class_schedules.sql`.

## GET /classrooms/{spaceId}

Gia sư/học viên của lớp. `data` = ClassroomSummary + `canManage: bool` (chỉ true với gia sư khi không readOnly).

## GET /classrooms/{spaceId}/materials

```json
{ "data": [ { "materialId": "uuid", "title": "…", "description": "…", "fileType": "PDF",
  "files": [ { "fileId": "uuid", "fileName": "bai-1.pdf", "fileType": "PDF", "fileSize": 123456 } ],
  "createdAt": "…", "uploadedByName": "…" } ] }
```
Không trả `file_url` (đường dẫn nội bộ).

## POST /classrooms/{spaceId}/materials  *(gia sư của lớp)*

Một tài liệu = tiêu đề (bắt buộc, 1–150) + mô tả (tùy chọn) + **1–5 tệp** (PDF, DOC, DOCX, PNG, JPG, MP3; mỗi tệp ≤ 25 MB; mỗi lần ≤ 100 MB).
`multipart/form-data`: `title`, `description`, nhiều phần `file` → 201, `data` = LearningMaterial
`{materialId, title, description, fileType, files:[{fileId, fileName, fileType, fileSize}], createdAt, uploadedByName}`.
Tệp không hợp lệ ở bất kỳ tệp nào → 400, không lưu gì. Tệp lưu ở bảng `learning_material_files` (migration `014_fe06_learning_material_files.sql`).

## PUT /classrooms/{spaceId}/materials/{materialId}  *(gia sư của lớp)*

`multipart/form-data`: `title`, `description`, `removeFileIds` (lặp lại, id tệp cần gỡ), nhiều phần `file` (tệp thêm). Thay tệp = gỡ tệp cũ + thêm tệp mới.
Sau khi sửa phải còn 1–5 tệp → 200, `data` = LearningMaterial. 404 tệp cần gỡ không thuộc tài liệu.

## GET /classrooms/{spaceId}/materials/{materialId}/files/{fileId}

Gia sư/học viên của lớp → **nội dung một tệp** (không bọc JSON): `Content-Type` theo loại tệp, `Content-Disposition: inline; filename*=UTF-8''<tên tệp>`, `Cache-Control: private, no-store`; tệp Word trình duyệt tải về. Lỗi vẫn trả JSON chuẩn (401/403/404).

## DELETE /classrooms/{spaceId}/materials/{materialId}  *(gia sư của lớp — Delete Learning Material)*

Không có body. → 200, `data` = `null`, `message` = "Xóa tài liệu thành công.".
Lỗi: 403 không phải gia sư của lớp; 404 tài liệu không thuộc lớp; 409 lớp không hoạt động hoặc hội viên hết hạn (chỉ xem).

## PUT /classrooms/{spaceId}/delivery  *(gia sư của lớp)*
Body `{ "learningMode": "ONLINE|OFFLINE", "meetingLink": "https://…|null", "locationDetails": "string ≤ 500|null" }`.
- Sang **online** / đổi link: áp dụng ngay, báo học viên. Đề nghị học trực tiếp đang chờ (nếu có) tự rút → message "Cập nhật hình thức học thành công.".
- Sang **học trực tiếp** / đổi **địa điểm**: KHÔNG đổi lớp ngay, tạo đề nghị chờ học viên trả lời trong 24 giờ (bảng `class_delivery_requests`, migration `042`) → message "Đã gửi đề nghị cho học viên. Lớp giữ hình thức học hiện tại tới khi học viên đồng ý.".
- Gửi lại đúng địa điểm đang học: không thay đổi gì.
Lỗi: 400 `fieldErrors.meetingLink` / `fieldErrors.locationDetails`; 409 lớp đã có đề nghị đang chờ (rút trước rồi gửi lại), lớp chỉ xem.

ClassroomSummary có thêm `deliveryChange` (null nếu không có):
`{ "requestId", "learningMode": "OFFLINE", "locationDetails", "status": "PENDING|DECLINED|EXPIRED", "declineReason", "expiresAt", "respondedAt", "createdAt" }`.
PENDING: cả hai bên thấy. DECLINED / EXPIRED trong 7 ngày gần đây: chỉ gia sư thấy. Lớp không ACTIVE: luôn null.

## POST /classrooms/{spaceId}/delivery-request/accept  *(học viên của lớp)*
Không body → 200, message "Đã đồng ý đổi hình thức học. Áp dụng từ buổi học tiếp theo.", `data` = ClassroomSummary (đã đổi hình thức / địa điểm). Báo gia sư.
Lỗi: 403 không phải học viên của lớp; 409 lớp không hoạt động / không có đề nghị đang chờ / đề nghị đã quá hạn.

## POST /classrooms/{spaceId}/delivery-request/decline  *(học viên của lớp)*
Body `{ "reason": "string 1–1000" }` → 200, message "Đã từ chối đề nghị. Lớp giữ hình thức học hiện tại.". Báo gia sư kèm lý do.
Lỗi: 400 `fieldErrors.reason`; 403/409 như accept.

## DELETE /classrooms/{spaceId}/delivery-request  *(gia sư của lớp)*
Rút đề nghị đang chờ → 200, message "Đã rút đề nghị đổi hình thức học.". Báo học viên. 409 nếu không có đề nghị đang chờ.

Tác vụ nền (mỗi 5 phút, `ClassConfirmExpiryScheduler`): đề nghị quá 24 giờ → `EXPIRED`, báo gia sư; lớp không còn ACTIVE → `CANCELLED`.

## Hạn xác nhận lớp (PENDING_CONFIRM)
Học viên có 24 giờ (`confirmDeadline` = `createdAt` + 24 giờ) để Đồng ý / Từ chối lớp gia sư vừa tạo.
Quá hạn → lớp `CLOSED`, `statusNote` = "Học viên chưa xác nhận trong 24 giờ". Lớp được đóng ngay khi có người mở
`GET /classrooms`, `GET /classrooms/{spaceId}` hoặc `GET /classrooms/eligible-learners` (không chờ tác vụ nền);
tác vụ nền 5 phút (`ClassConfirmExpiryScheduler`) vẫn đóng các lớp không ai mở trang.
Khi đóng, cả gia sư (`classroom:{spaceId}:expired`) và học viên (`classroom:{spaceId}:expired-learner`) nhận thông báo, mỗi lớp một lần.
Đồng ý / Từ chối sau hạn → 409 "Đã quá hạn xác nhận lớp học. Hãy liên hệ gia sư để tạo lại lớp.".
Giao diện: quá hạn thì ẩn nút Đồng ý / Từ chối / Hủy lớp; trang đang mở tự tải lại đúng lúc hết hạn.

## PUT /classrooms/{spaceId}/decline  *(học viên của lớp, lớp PENDING_CONFIRM)*
Body `{ "type": "ADJUST|STOP", "reason": "string ≤ 1000" }` → 200, message "Đã từ chối lớp học.", `data` = ClassroomSummary (`CLOSED`).
- `ADJUST` (mặc định khi thiếu `type`): muốn điều chỉnh lớp; `reason` bắt buộc; `statusNote` = lý do. Gia sư nhận
  "Học viên từ chối lớp học … Bạn có thể tạo lại lớp…"; học viên vẫn ở `eligible-learners`.
- `STOP`: không muốn học với gia sư này nữa; `reason` không bắt buộc; `statusNote` = "Học viên không muốn tiếp tục học"
  (+ ". Lý do: …"). Gia sư nhận "Học viên không muốn tiếp tục học". Học viên bị loại khỏi `GET /classrooms/eligible-learners`
  và `POST /classrooms` trả 409 cho tới khi gia sư chấp nhận một yêu cầu kết nối MỚI của học viên (sau lúc từ chối).
Lỗi: 400 `fieldErrors.reason` (ADJUST thiếu lý do, quá 1000 ký tự) / `fieldErrors.type` (kiểu không hợp lệ);
403 không phải học viên của lớp; 409 lớp không còn chờ xác nhận / đã quá hạn xác nhận.

