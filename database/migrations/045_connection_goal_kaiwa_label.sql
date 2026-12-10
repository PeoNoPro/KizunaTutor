-- 045: chuẩn hóa tên môn của các yêu cầu kết nối cũ (tạo bởi bộ test Postman ngày 27/11/2026, gửi môn dạng chữ tự do
-- "Học giao tiếp hằng tuần") về đúng tên môn của gia sư "Giao tiếp (Kaiwa)" (PriceLevel.KAIWA), để trang gia sư và
-- ô lọc môn học hiện đúng tên như trang hồ sơ. Chạy lại nhiều lần vẫn an toàn.
UPDATE connection_requests
SET initial_message = replace(initial_message, '[Mục tiêu: Học giao tiếp hằng tuần]', '[Mục tiêu: Giao tiếp (Kaiwa)]')
WHERE initial_message LIKE '%[Mục tiêu: Học giao tiếp hằng tuần]%';
