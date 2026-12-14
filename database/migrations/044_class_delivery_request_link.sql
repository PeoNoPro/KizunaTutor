-- 044 (FE-09): đề nghị đổi hình thức học giờ có cả chiều trực tiếp → online (học viên phải đồng ý),
-- nên đề nghị cần lưu link phòng học gia sư gửi kèm. Chạy lại nhiều lần vẫn an toàn. Không sửa bảng nào khác.

ALTER TABLE class_delivery_requests ADD COLUMN IF NOT EXISTS meeting_link VARCHAR(500);
