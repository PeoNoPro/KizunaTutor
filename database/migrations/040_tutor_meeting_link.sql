-- FE-02: Link phòng học trực tuyến mặc định của gia sư (Hồ sơ cá nhân → tự điền khi tạo lớp / chấp nhận học thử).
-- Idempotent: chạy lại nhiều lần không gây lỗi. Chạy TRƯỚC khi khởi động backend có thực thể Tutor.meetingLink.

ALTER TABLE tutors ADD COLUMN IF NOT EXISTS meeting_link VARCHAR(500);
