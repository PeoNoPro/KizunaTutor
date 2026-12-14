-- 043: học viên đánh giá gia sư sau khóa học, mỗi lớp (space_id) tối đa 1 đánh giá.
-- Đánh giá cũ không gắn lớp (space_id NULL) không bị ảnh hưởng. Chạy lại nhiều lần vẫn an toàn.
CREATE UNIQUE INDEX IF NOT EXISTS uq_tutor_reviews_space ON tutor_reviews(space_id);
