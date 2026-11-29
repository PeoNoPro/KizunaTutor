-- Hồ sơ học viên: thêm Phường/Xã cho địa chỉ (Tỉnh/Thành phố → Phường/Xã → địa chỉ chi tiết).
-- Theo địa giới sau 01/07/2025 (34 tỉnh, không còn cấp quận/huyện); danh mục ở frontend/js/vn-address-data.js.
-- Idempotent: chạy lại nhiều lần không gây lỗi.
-- Phụ thuộc: 030_learner_address.sql (cột province, address).

ALTER TABLE learners ADD COLUMN IF NOT EXISTS ward VARCHAR(100);
