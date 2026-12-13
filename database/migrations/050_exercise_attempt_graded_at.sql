-- 050 (FE-10): hạn sửa điểm cho bài làm trực tiếp, giống bài nộp tệp (3 ngày kể từ lúc lượt có điểm lần đầu).
-- Thêm cột lưu lúc lượt làm bài có điểm cuối lần đầu. Chỉ thêm cột, không xóa dữ liệu. Chạy lại nhiều lần vẫn an toàn.
ALTER TABLE exercise_attempts ADD COLUMN IF NOT EXISTS graded_at TIMESTAMPTZ;

-- Lượt đã có điểm từ trước: lấy lúc nộp bài làm mốc (không biết chính xác lúc gia sư chấm).
UPDATE exercise_attempts SET graded_at = submitted_at
WHERE status = 'GRADED' AND graded_at IS NULL AND submitted_at IS NOT NULL;
