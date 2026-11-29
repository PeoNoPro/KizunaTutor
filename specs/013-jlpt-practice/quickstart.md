# Quickstart: FE-13 — Luyện đề JLPT

Kiểm chứng thủ công theo từng bước. **Không chạy trên DB dùng chung khi chưa hỏi nhóm** — dùng DB cục bộ/kiểm thử.

## 0. Chuẩn bị

1. Áp dụng `database/seeds/fe13_jlpt_practice.sql` rồi `database/migrations/032_practice_exam_mode_only.sql` (đều chạy lại được).
2. (Tùy chọn) đặt `app.practice.storage-dir`, `app.practice.media-secret`; chưa cấu hình thì dùng thư mục mặc định `~/kizuna-data/practice-files`.
3. Tài khoản: 1 cán bộ học vụ; 1 học viên **đã được gia sư thêm vào lớp** (nếu không, công cụ bị khóa).
4. Mẫu đề: các tệp Excel mẫu N5/N4 T7-2024 của nhóm (`PracticeSampleFilesTest` kiểm tra chúng hợp lệ).

## 1. Học vụ (`/academic/practice`)

1. Tải **tệp mẫu**; tạo đề từ tệp mẫu đã điền + ảnh → đề **Nháp**.
2. Cố ý làm lỗi (trùng số câu, đáp án = 5, thiếu ảnh) → thấy danh sách lỗi theo dòng, danh sách đề không đổi.
3. Mở chi tiết: xem trước có đáp án; sửa một câu; đổi ảnh; tải file nghe (MP3 hợp lệ) và thử file sai định dạng.
4. **Đăng** (thử đăng khi thiếu file nghe → bị từ chối); sau đó **Ẩn**, **Đăng lại**.
5. Xóa một đề Nháp chưa đăng → được; xóa đề đã đăng → bị từ chối.

## 2. Học viên (`/learner/practice`)

1. Chọn cấp độ → đề → "Làm bài mới" → "Tất cả": kiểm đồng hồ, chọn đáp án, gắn cờ, tải lại trang vẫn giữ đáp án.
2. Phần Nghe: phát liền mạch, tua; lời thoại **chưa** hiện.
3. Nộp: thấy số câu đúng từng phần, đáp án, giải thích, lời thoại.
4. Làm lại: "Làm lại câu sai" → chỉ còn câu sai, không có đồng hồ. **[Không làm được trên giao diện hiện tại; chỉ gọi API với `wrongOnly:true`. Trang kết quả có nút "Chỉ xem câu sai".]**
5. Để quá hạn (đề test đặt số phút nhỏ) rồi mở lại bài → bài tự nộp.
6. `/learner/practice/history`: có lượt vừa làm, mở lại xem được.

## 3. Phân quyền / an toàn

- Học viên gọi `/api/academic/practice/**` → 403; học vụ gọi `/api/learner/practice/**` → 403.
- Học viên B mở `attempts/{id}` của học viên A → 404.
- Sửa đáp án đúng của đề đã có người làm → 409.
- Đường dẫn media đã đổi chữ ký hoặc hết hạn → 403.

## 4. Test tự động

```
cd backend
mvnw test -Dtest="Practice*Test,R2PracticeFileStorageTest"
```

Gồm: `PracticeExcelTest`, `PracticeSampleFilesTest`, `PracticeReviewFixesTest`, `R2PracticeFileStorageTest`. Chưa có test tích hợp cho API học viên/học vụ (xem `tasks.md`).
