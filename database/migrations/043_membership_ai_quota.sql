-- 043 (FE-18, Hân): lượt AI mỗi ngày theo gói hội viên.
-- membership_plans thêm 2 cột (NULL = không giới hạn, 0 = gói không có AI):
--   tutor_daily_ai_limit   : lượt AI chấm bài / ngày của gia sư có gói
--   learner_daily_ai_limit : lượt AI / ngày của mỗi học viên học gia sư có gói
-- ai_feature_quotas (đã có trong DatabasePgAdmin4.txt): số lượt đã dùng trong ngày (giờ Việt Nam) của mỗi người dùng.
-- Chạy lại nhiều lần vẫn an toàn. Không xóa dữ liệu. Không sửa bảng nào khác.

ALTER TABLE membership_plans ADD COLUMN IF NOT EXISTS tutor_daily_ai_limit INTEGER;
ALTER TABLE membership_plans ADD COLUMN IF NOT EXISTS learner_daily_ai_limit INTEGER;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_membership_plans_tutor_ai_limit') THEN
        ALTER TABLE membership_plans ADD CONSTRAINT chk_membership_plans_tutor_ai_limit
            CHECK (tutor_daily_ai_limit IS NULL OR tutor_daily_ai_limit BETWEEN 0 AND 10000);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_membership_plans_learner_ai_limit') THEN
        ALTER TABLE membership_plans ADD CONSTRAINT chk_membership_plans_learner_ai_limit
            CHECK (learner_daily_ai_limit IS NULL OR learner_daily_ai_limit BETWEEN 0 AND 10000);
    END IF;
END $$;

-- Giá trị khởi tạo cho 3 gói mặc định (chỉ khi chưa đặt; Quản lý sửa lại được trên trang Gói hội viên gia sư).
UPDATE membership_plans SET tutor_daily_ai_limit = 20, learner_daily_ai_limit = 10
WHERE plan_id = '00000000-0000-0000-0001-000000000001' AND tutor_daily_ai_limit IS NULL AND learner_daily_ai_limit IS NULL;
UPDATE membership_plans SET tutor_daily_ai_limit = 50, learner_daily_ai_limit = 20
WHERE plan_id = '00000000-0000-0000-0001-000000000002' AND tutor_daily_ai_limit IS NULL AND learner_daily_ai_limit IS NULL;
UPDATE membership_plans SET tutor_daily_ai_limit = 100, learner_daily_ai_limit = 30
WHERE plan_id = '00000000-0000-0000-0001-000000000003' AND tutor_daily_ai_limit IS NULL AND learner_daily_ai_limit IS NULL;

CREATE TABLE IF NOT EXISTS ai_feature_quotas (
    quota_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    daily_ai_drawing_limit INTEGER NOT NULL DEFAULT 0 CHECK (daily_ai_drawing_limit >= 0), -- cột cũ, không dùng
    used_today INTEGER NOT NULL DEFAULT 0 CHECK (used_today >= 0),
    reset_date DATE NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
