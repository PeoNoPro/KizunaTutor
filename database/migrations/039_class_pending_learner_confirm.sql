-- 039 (FE-06): lớp mới tạo phải chờ học viên xác nhận (thời lượng ca, số buổi do gia sư chốt) trong 24 giờ.
-- PENDING_CONFIRM: đã tạo, chờ học viên đồng ý → ACTIVE. Học viên từ chối / quá hạn → CLOSED, lý do lưu ở status_note.
-- Chạy lại nhiều lần vẫn an toàn. Không sửa bảng nào khác.

ALTER TYPE learning_space_status_enum ADD VALUE IF NOT EXISTS 'PENDING_CONFIRM';

ALTER TABLE learning_spaces ADD COLUMN IF NOT EXISTS status_note TEXT;
