-- FE-10: Gia sư chọn cho mỗi bài tập nộp tệp có nhận nộp muộn hay không.
-- TRUE (mặc định): quá hạn vẫn nộp / sửa được tới khi gia sư chấm, bài nộp sau hạn mang nhãn "Nộp muộn".
-- FALSE: quá hạn thì không nộp, không sửa được nữa.
-- Bài tập đã có trước đó nhận giá trị TRUE (giữ hành vi cho nộp muộn).
-- Idempotent: chạy lại nhiều lần không gây lỗi. Chạy TRƯỚC khi khởi động backend có thực thể Assignment.allowLate.

ALTER TABLE assignments ADD COLUMN IF NOT EXISTS allow_late BOOLEAN NOT NULL DEFAULT TRUE;
