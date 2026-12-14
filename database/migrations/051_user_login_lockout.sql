-- Thêm cột đếm số lần đăng nhập sai và thời điểm mở khóa tạm thời (3 phút sau 5 lần sai)
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS failed_login_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS locked_until TIMESTAMPTZ;
