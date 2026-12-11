-- 044: mỗi học viên chỉ có 1 đánh giá công khai cho mỗi gia sư (sửa lại được), thay cho "1 đánh giá / lớp" của 043.
-- Học viên học nhiều lớp với cùng gia sư: đánh giá lại thì ghi đè đánh giá cũ, không tạo thêm.
-- Chạy lại nhiều lần vẫn an toàn.

-- 1) Gộp đánh giá trùng có sẵn: giữ bản mới nhất của mỗi cặp học viên - gia sư
DELETE FROM tutor_reviews tr
USING (
    SELECT review_id,
           ROW_NUMBER() OVER (PARTITION BY learner_id, tutor_id ORDER BY created_at DESC, review_id) AS rn
    FROM tutor_reviews
) d
WHERE tr.review_id = d.review_id AND d.rn > 1;

-- 2) Bỏ giới hạn theo lớp (043), đặt giới hạn theo cặp học viên - gia sư
DROP INDEX IF EXISTS uq_tutor_reviews_space;
CREATE UNIQUE INDEX IF NOT EXISTS uq_tutor_reviews_learner_tutor ON tutor_reviews(learner_id, tutor_id);

-- 3) Tính lại điểm trung bình và số đánh giá của các gia sư có đánh giá (gia sư bị gộp vẫn còn ít nhất 1 đánh giá)
UPDATE tutors t
SET avg_rating = r.avg_rating, total_reviews = r.total
FROM (SELECT tutor_id, ROUND(AVG(rating), 2) AS avg_rating, COUNT(*) AS total
      FROM tutor_reviews GROUP BY tutor_id) r
WHERE t.tutor_id = r.tutor_id;
