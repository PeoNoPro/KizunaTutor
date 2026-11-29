-- 038 (FE-05): gia sư "Đề nghị đổi giờ" cho yêu cầu kết nối (kèm lý do). Yêu cầu đó đóng ở trạng thái
-- RESCHEDULE_REQUESTED; học viên chọn giờ khác bằng cách gửi yêu cầu mới (không bị thời gian chờ như khi bị từ chối).
-- Chạy lại nhiều lần vẫn an toàn. Không sửa bảng nào khác.

ALTER TYPE connection_request_status_enum ADD VALUE IF NOT EXISTS 'RESCHEDULE_REQUESTED';
