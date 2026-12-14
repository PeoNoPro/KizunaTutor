-- ==========================================================================================
-- KIZUNATUTOR - SCRIPT TẠO DATABASE TỪ ĐẦU (71 BẢNG)
-- PostgreSQL 13 trở lên / Supabase. Đã gộp DatabasePgAdmin4.txt, các file fe10-fe13 và migration 01 đến 051,
-- nên KHÔNG chạy lại các migration đó sau script này.
--
-- CÁCH CHẠY (pgAdmin 4)
--   1. Tạo một database MỚI, TRỐNG.
--   2. Mở Query Tool của database đó, dán toàn bộ file này, bấm Execute (F5).
--   3. Nạp học liệu, chạy lần lượt trong database/seeds/:
--        kanji_dictionary_seed.sql, vocabularies_seed.sql, grammars_seed.sql
--
-- AN TOÀN
--   - Script không có lệnh DROP. Nếu database đã có bảng, script dừng ngay và không thay đổi gì.
--   - Tất cả nằm trong một transaction: lỗi ở đâu thì hoàn tác toàn bộ.
--   - Phần cuối tạo 6 tài khoản mẫu có mật khẩu đơn giản: chỉ dùng cho máy dev / demo.
-- ==========================================================================================

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE') THEN
        RAISE EXCEPTION 'Database nay da co bang. Script chi chay tren database trong, khong co gi bi thay doi.';
    END IF;
END $$;

-- Cần cho ràng buộc chống trùng lịch của schedule_entries
CREATE EXTENSION IF NOT EXISTS btree_gist;
-- Cần cho tìm kiếm gần đúng từ vựng, ngữ pháp
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ==========================================================================================
-- KIỂU ENUM, SEQUENCE, HÀM DÙNG CHUNG
-- ==========================================================================================

CREATE TYPE user_account_status_enum AS ENUM ('PENDING', 'ACTIVE', 'SUSPENDED', 'BANNED');
CREATE TYPE tutor_verification_status_enum AS ENUM ('UNVERIFIED', 'PENDING', 'APPROVED', 'REJECTED', 'ADDITIONAL_INFO_REQUIRED');
CREATE TYPE tutor_membership_status_enum AS ENUM ('FREE', 'STANDARD', 'PREMIUM', 'EXPIRED');
CREATE TYPE tutor_credential_status_enum AS ENUM ('PENDING', 'VERIFIED', 'REJECTED');
CREATE TYPE tutor_verif_action_enum AS ENUM ('SUBMIT', 'APPROVE', 'REJECT', 'REQUEST_INFO');
CREATE TYPE connection_request_status_enum AS ENUM ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED', 'EXPIRED', 'AWAITING_LEARNER', 'RESCHEDULE_REQUESTED', 'COMPLETED');
CREATE TYPE trial_booking_status_enum AS ENUM ('PENDING', 'CONFIRMED', 'COMPLETED', 'CANCELLED', 'RESCHEDULED', 'DECLINED', 'EXPIRED');
CREATE TYPE learning_space_status_enum AS ENUM ('ACTIVE', 'PAUSED', 'COMPLETED', 'CLOSED', 'PENDING_CONFIRM');
CREATE TYPE assignment_submission_status_enum AS ENUM ('SUBMITTED', 'GRADING', 'AI_EVALUATED', 'GRADED', 'FINALIZED');
CREATE TYPE jlpt_level_enum AS ENUM ('N5', 'N4', 'N3', 'N2', 'N1');
CREATE TYPE tutor_membership_state_enum AS ENUM ('ACTIVE', 'EXPIRED', 'CANCELLED');
CREATE TYPE payment_transaction_status_enum AS ENUM ('PENDING', 'SUCCESS', 'FAILED', 'REFUNDED');
CREATE TYPE support_ticket_category_enum AS ENUM ('ACCOUNT', 'BILLING', 'TUTOR', 'BOOKING', 'MEMBERSHIP', 'TECHNICAL', 'OTHER');
CREATE TYPE support_ticket_priority_enum AS ENUM ('LOW', 'MEDIUM', 'HIGH', 'URGENT');
CREATE TYPE support_ticket_status_enum AS ENUM ('OPEN', 'IN_PROGRESS', 'ESCALATED', 'RESOLVED', 'CLOSED');
CREATE TYPE notification_type_enum AS ENUM ('SYSTEM', 'TRIAL', 'ASSIGNMENT', 'PAYMENT', 'TICKET', 'CONNECTION');
CREATE TYPE tutor_post_status_enum AS ENUM ('PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'NEEDS_REVISION');

-- Mã gia sư, bắt đầu từ 10001
CREATE SEQUENCE tutor_code_seq START WITH 10001 MINVALUE 10001;

-- Tự cập nhật cột updated_at
CREATE FUNCTION update_timestamp_column() RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- ==========================================================================================
-- 1. TÀI KHOẢN VÀ PHÂN QUYỀN
-- ==========================================================================================

-- 1. Vai trò
CREATE TABLE roles (
    role_id SMALLSERIAL PRIMARY KEY,
    role_name VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

-- 2. Tài khoản người dùng
CREATE TABLE users (
    user_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    role_id SMALLINT NOT NULL REFERENCES roles(role_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    phone VARCHAR(20),
    avatar_url VARCHAR(500),
    account_status user_account_status_enum NOT NULL DEFAULT 'ACTIVE',
    must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    failed_login_attempts INTEGER NOT NULL DEFAULT 0,   -- sai 5 lần thì khóa tạm 3 phút
    locked_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMPTZ DEFAULT NULL
);
CREATE INDEX idx_users_email ON users(email);
CREATE INDEX idx_users_role_id ON users(role_id);
CREATE INDEX idx_users_status ON users(account_status);
CREATE TRIGGER trg_users_updated_at BEFORE UPDATE ON users FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 3. Hồ sơ học viên
CREATE TABLE learners (
    learner_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    current_level VARCHAR(10),
    target_level VARCHAR(10),
    learning_goals TEXT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    province VARCHAR(100),
    address VARCHAR(255),
    ward VARCHAR(100)
);
CREATE TRIGGER trg_learners_updated_at BEFORE UPDATE ON learners FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 4. Lần đăng nhập gần nhất
CREATE TABLE user_login_activity (
    user_id UUID PRIMARY KEY REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    last_login_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_user_login_activity_time ON user_login_activity(last_login_at);

-- 5. Trạng thái gửi email cấp tài khoản nhân viên
CREATE TABLE staff_credential_emails (
    user_id UUID PRIMARY KEY REFERENCES users(user_id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','SENT','FAILED')),
    requested_by UUID NOT NULL REFERENCES users(user_id),
    attempts INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL,
    sent_at TIMESTAMPTZ
);
CREATE INDEX idx_staff_credential_emails_status ON staff_credential_emails(status, updated_at);

-- ==========================================================================================
-- 2. HỒ SƠ VÀ XÁC MINH GIA SƯ
-- ==========================================================================================

-- 6. Hồ sơ gia sư
CREATE TABLE tutors (
    tutor_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    headline VARCHAR(200),
    bio TEXT,
    experience_years SMALLINT NOT NULL DEFAULT 0 CHECK (experience_years >= 0),
    hourly_rate NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    highest_jlpt_level VARCHAR(10),
    avg_rating NUMERIC(3, 2) NOT NULL DEFAULT 0.00 CHECK (avg_rating BETWEEN 0.00 AND 5.00),
    total_reviews INTEGER NOT NULL DEFAULT 0 CHECK (total_reviews >= 0),
    verification_status tutor_verification_status_enum NOT NULL DEFAULT 'UNVERIFIED',
    membership_status tutor_membership_status_enum NOT NULL DEFAULT 'FREE',
    is_featured BOOLEAN NOT NULL DEFAULT FALSE,
    tutor_state VARCHAR(30) NOT NULL DEFAULT 'DRAFT_PROFILE',
    phone VARCHAR(20),
    date_of_birth DATE,
    address VARCHAR(255),
    certificate_urls TEXT,
    verification_feedback TEXT,
    submitted_at TIMESTAMPTZ,
    verified_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    tutor_code BIGINT NOT NULL DEFAULT nextval('tutor_code_seq'),
    meeting_link VARCHAR(500),
    CONSTRAINT uq_tutors_tutor_code UNIQUE (tutor_code)
);
CREATE INDEX idx_tutors_verif_status ON tutors(verification_status);
CREATE INDEX idx_tutors_rating ON tutors(avg_rating);
CREATE INDEX idx_tutors_hourly_rate ON tutors(hourly_rate);
CREATE INDEX idx_tutors_is_featured ON tutors(is_featured);
CREATE INDEX idx_tutors_tutor_code ON tutors(tutor_code);
CREATE TRIGGER trg_tutors_updated_at BEFORE UPDATE ON tutors FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 7. Bằng cấp, chứng chỉ
CREATE TABLE tutor_credentials (
    credential_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    credential_type VARCHAR(50) NOT NULL,
    title VARCHAR(150) NOT NULL,
    file_url VARCHAR(500) NOT NULL,
    verified_status tutor_credential_status_enum NOT NULL DEFAULT 'PENDING',
    rejection_reason TEXT,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    file_data BYTEA
);
CREATE INDEX idx_credentials_tutor_id ON tutor_credentials(tutor_id);
CREATE INDEX idx_credentials_status ON tutor_credentials(verified_status);

-- 8. Lịch sử xét duyệt gia sư
CREATE TABLE tutor_verification_histories (
    history_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    officer_id UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    action tutor_verif_action_enum NOT NULL,
    notes TEXT,
    feedback TEXT,
    reason_code VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_verif_hist_tutor ON tutor_verification_histories(tutor_id);
CREATE INDEX idx_verif_hist_officer ON tutor_verification_histories(officer_id);
CREATE INDEX idx_verif_hist_action_created ON tutor_verification_histories(action, created_at DESC);

-- 9. Ca rảnh hằng tuần (1 = Chủ nhật ... 7 = Thứ bảy)
CREATE TABLE tutor_availabilities (
    availability_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    day_of_week SMALLINT NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_avail_time CHECK (start_time < end_time)
);
CREATE INDEX idx_avail_tutor_day ON tutor_availabilities(tutor_id, day_of_week);

-- 10. Bài đăng giới thiệu và bảng học phí
CREATE TABLE tutor_posts (
    post_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE,
    title VARCHAR(150) NOT NULL,
    content TEXT NOT NULL,
    status tutor_post_status_enum NOT NULL DEFAULT 'PENDING_REVIEW',
    rejection_reason TEXT,
    reviewed_by UUID REFERENCES users(user_id) ON DELETE SET NULL,
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    specialties VARCHAR(255),
    teaching_format VARCHAR(20),
    hourly_rate NUMERIC(12, 2),                 -- học phí thấp nhất trong bảng giá
    price_items JSONB,                          -- bảng học phí theo môn: cấp độ, số phút, giá mỗi buổi
    CONSTRAINT chk_tutor_posts_teaching_format CHECK (teaching_format IS NULL OR teaching_format IN ('ONLINE', 'OFFLINE', 'BOTH'))
);
CREATE INDEX idx_tutor_posts_tutor_id ON tutor_posts(tutor_id);
CREATE INDEX idx_tutor_posts_status ON tutor_posts(status, created_at);
CREATE INDEX idx_tutor_posts_tutor_status ON tutor_posts(tutor_id, status, reviewed_at DESC);

-- ==========================================================================================
-- 3. KẾT NỐI, HỌC THỬ VÀ LỊCH
-- ==========================================================================================

-- 11. Các phiên bản quy định đặt học thử
CREATE TABLE booking_policy_revisions (
    revision_id UUID PRIMARY KEY,
    revision_number BIGINT NOT NULL UNIQUE,
    duration_minutes INTEGER NOT NULL CHECK (duration_minutes BETWEEN 15 AND 120),
    min_advance_hours INTEGER NOT NULL CHECK (min_advance_hours BETWEEN 0 AND 168),
    effective_at TIMESTAMPTZ NOT NULL,
    changed_by UUID REFERENCES users(user_id),
    change_reason VARCHAR(2000),
    provenance VARCHAR(20) NOT NULL CHECK (provenance IN ('BASELINE', 'ADMIN')),
    CHECK ((provenance = 'BASELINE' AND changed_by IS NULL) OR
           (provenance = 'ADMIN' AND changed_by IS NOT NULL AND length(btrim(change_reason)) BETWEEN 1 AND 2000))
);

-- 12. Phiên bản quy định đang áp dụng
CREATE TABLE booking_policy_states (
    state_id UUID PRIMARY KEY CHECK (state_id = '00000000-0000-0000-0000-000000000011'),
    current_revision_id UUID NOT NULL REFERENCES booking_policy_revisions(revision_id),
    version BIGINT NOT NULL DEFAULT 0
);

-- 13. Nhật ký sửa quy định đặt lịch
CREATE TABLE configuration_audit_events (
    event_id UUID PRIMARY KEY,
    revision_id UUID NOT NULL REFERENCES booking_policy_revisions(revision_id),
    before_revision_id UUID NOT NULL REFERENCES booking_policy_revisions(revision_id),
    actor_id UUID NOT NULL REFERENCES users(user_id),
    occurred_at TIMESTAMPTZ NOT NULL,
    reason VARCHAR(2000) NOT NULL CHECK (length(btrim(reason)) BETWEEN 1 AND 2000)
);

-- 14. Yêu cầu học thử (TRIAL) hoặc kết nối (DIRECT)
CREATE TABLE connection_requests (
    request_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    learner_id UUID NOT NULL REFERENCES learners(learner_id) ON DELETE CASCADE ON UPDATE CASCADE,
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    initial_message TEXT,
    status connection_request_status_enum NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    responded_at TIMESTAMPTZ DEFAULT NULL,
    request_type VARCHAR(20) NOT NULL DEFAULT 'TRIAL',
    response_message TEXT,
    subject_level VARCHAR(30),
    contact_email VARCHAR(255),
    contact_phone VARCHAR(20),
    contact_consent_at TIMESTAMPTZ,
    learning_mode VARCHAR(20) NOT NULL DEFAULT 'ONLINE',
    location_details TEXT,
    CONSTRAINT chk_connection_request_type CHECK (request_type IN ('TRIAL', 'DIRECT')),
    CONSTRAINT chk_connection_requests_learning_mode CHECK (learning_mode IN ('ONLINE', 'OFFLINE'))
);
CREATE INDEX idx_conn_learner ON connection_requests(learner_id);
CREATE INDEX idx_conn_tutor ON connection_requests(tutor_id);
CREATE INDEX idx_conn_status ON connection_requests(status);
CREATE INDEX idx_conn_type_tutor_status ON connection_requests(tutor_id, request_type, status);
CREATE UNIQUE INDEX uq_conn_direct_pending ON connection_requests(learner_id, tutor_id) WHERE request_type = 'DIRECT' AND status = 'PENDING';

-- 15. Ca hằng tuần của yêu cầu kết nối
CREATE TABLE connection_request_slots (
    slot_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id UUID NOT NULL REFERENCES connection_requests(request_id) ON DELETE CASCADE ON UPDATE CASCADE,
    day_of_week INTEGER NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME,
    CONSTRAINT chk_conn_slot_dow CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT chk_conn_slot_time CHECK (start_time < end_time)
);
CREATE INDEX idx_conn_slots_request ON connection_request_slots(request_id);

-- 16. Buổi có ngày cụ thể của yêu cầu kiểu cũ (code chỉ còn đọc)
CREATE TABLE connection_request_sessions (
    session_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id UUID NOT NULL REFERENCES connection_requests(request_id) ON DELETE CASCADE ON UPDATE CASCADE,
    session_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    CONSTRAINT chk_conn_session_time CHECK (start_time < end_time)
);
CREATE INDEX idx_conn_sessions_request ON connection_request_sessions(request_id);
CREATE INDEX idx_conn_sessions_date ON connection_request_sessions(session_date);

-- 17. Buổi học thử
CREATE TABLE trial_bookings (
    booking_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id UUID REFERENCES connection_requests(request_id) ON DELETE SET NULL ON UPDATE CASCADE,
    learner_id UUID NOT NULL REFERENCES learners(learner_id) ON DELETE CASCADE ON UPDATE CASCADE,
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    scheduled_start_time TIMESTAMPTZ NOT NULL,
    scheduled_end_time TIMESTAMPTZ NOT NULL,
    meeting_link VARCHAR(500),
    booking_status trial_booking_status_enum NOT NULL DEFAULT 'PENDING',
    learner_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    tutor_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    official_arrangement_agreed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_trial_time CHECK (scheduled_start_time < scheduled_end_time),
    policy_revision_id UUID REFERENCES booking_policy_revisions(revision_id),
    policy_duration_minutes INTEGER CHECK (policy_duration_minutes BETWEEN 15 AND 120),
    policy_min_advance_hours INTEGER CHECK (policy_min_advance_hours BETWEEN 0 AND 168),
    learning_mode VARCHAR(20) DEFAULT 'ONLINE',
    location_details TEXT,
    is_off_schedule BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT chk_fe11_booking_snapshot CHECK (
        (policy_revision_id IS NULL AND policy_duration_minutes IS NULL AND policy_min_advance_hours IS NULL) OR
        (policy_revision_id IS NOT NULL AND policy_duration_minutes IS NOT NULL AND policy_min_advance_hours IS NOT NULL))
);
CREATE INDEX idx_trial_learner ON trial_bookings(learner_id);
CREATE INDEX idx_trial_tutor ON trial_bookings(tutor_id);
CREATE INDEX idx_trial_status ON trial_bookings(booking_status);
CREATE INDEX idx_trial_time ON trial_bookings(scheduled_start_time, scheduled_end_time);
CREATE INDEX idx_trial_off_schedule_learner_tutor ON trial_bookings(learner_id, tutor_id, created_at) WHERE is_off_schedule;
CREATE TRIGGER trg_trial_bookings_updated_at BEFORE UPDATE ON trial_bookings FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 18. Lịch sử đổi trạng thái học thử
CREATE TABLE trial_booking_histories (
    history_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id UUID NOT NULL REFERENCES trial_bookings(booking_id) ON DELETE CASCADE ON UPDATE CASCADE,
    changed_by_user_id UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    previous_status trial_booking_status_enum,
    new_status trial_booking_status_enum NOT NULL,
    change_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_trial_hist_booking ON trial_booking_histories(booking_id);

-- 19. Lịch bận chung, trigger tự đồng bộ để chống trùng giờ
CREATE TABLE schedule_entries (
    entry_id    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind        VARCHAR(10) NOT NULL CHECK (kind IN ('TRIAL', 'COURSE')),
    -- TRIAL: trial_bookings.booking_id; COURSE: connection_request_sessions.session_id
    source_id   UUID NOT NULL,
    tutor_id    UUID NOT NULL,
    learner_id  UUID,
    time_range  TSTZRANGE NOT NULL,
    status      VARCHAR(10) NOT NULL CHECK (status IN ('HOLD', 'CONFIRMED', 'RELEASED')),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_schedule_entries_source UNIQUE (kind, source_id),
    CONSTRAINT ex_schedule_entries_tutor_overlap
        EXCLUDE USING gist (tutor_id WITH =, time_range WITH &&) WHERE (status IN ('HOLD', 'CONFIRMED')),
    CONSTRAINT ex_schedule_entries_learner_overlap
        EXCLUDE USING gist (learner_id WITH =, time_range WITH &&)
        WHERE (status IN ('HOLD', 'CONFIRMED') AND learner_id IS NOT NULL)
);

-- ==========================================================================================
-- 4. LỚP HỌC VÀ TÀI LIỆU
-- ==========================================================================================

-- 20. Lớp học chính thức
CREATE TABLE learning_spaces (
    space_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    learner_id UUID NOT NULL REFERENCES learners(learner_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    trial_booking_id UUID REFERENCES trial_bookings(booking_id) ON DELETE SET NULL,
    title VARCHAR(150) NOT NULL,
    status learning_space_status_enum NOT NULL DEFAULT 'ACTIVE',
    course_start_date DATE,                     -- FE-06 (migration 016): ngày bắt đầu khóa
    total_sessions INTEGER,                     -- FE-06 (migration 016): tổng số buổi; NULL = lớp cũ, lịch lặp hằng tuần
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_learning_space_total_sessions CHECK (total_sessions IS NULL OR total_sessions BETWEEN 1 AND 500),
    learning_mode VARCHAR(20) NOT NULL DEFAULT 'ONLINE',
    meeting_link VARCHAR(500),
    location_details TEXT,
    status_note TEXT,
    CONSTRAINT chk_learning_spaces_learning_mode CHECK (learning_mode IN ('ONLINE', 'OFFLINE'))
);
CREATE INDEX idx_spaces_tutor_learner ON learning_spaces(tutor_id, learner_id);
CREATE INDEX idx_learning_spaces_learner_status ON learning_spaces(learner_id, status);
CREATE TRIGGER trg_spaces_updated_at BEFORE UPDATE ON learning_spaces FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 21. Lịch học hằng tuần (1 = Thứ hai ... 7 = Chủ nhật)
CREATE TABLE class_schedules (
    schedule_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    day_of_week SMALLINT NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    active_from TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,  -- migration 016: bắt đầu hiệu lực
    active_until TIMESTAMPTZ,                                      -- migration 016: NULL = đang hiệu lực
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_class_schedule_time CHECK (start_time < end_time)
);
CREATE INDEX idx_class_schedules_space ON class_schedules(space_id);
CREATE INDEX idx_class_schedules_space_active ON class_schedules(space_id) WHERE active_until IS NULL;
CREATE TRIGGER trg_class_schedules_updated_at BEFORE UPDATE ON class_schedules FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 22. Dời hoặc hủy một buổi
CREATE TABLE class_session_changes (
    change_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    schedule_id UUID NOT NULL REFERENCES class_schedules(schedule_id) ON DELETE CASCADE ON UPDATE CASCADE,
    original_date DATE NOT NULL,
    new_date DATE,
    start_time TIME,
    end_time TIME,
    cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_class_session_change_time CHECK (
        cancelled OR (new_date IS NOT NULL AND start_time IS NOT NULL AND end_time IS NOT NULL AND start_time < end_time)
    ),
    CONSTRAINT uq_class_session_change UNIQUE (schedule_id, original_date)
);
CREATE INDEX idx_class_session_changes_new_date ON class_session_changes(new_date);
CREATE TRIGGER trg_class_session_changes_updated_at BEFORE UPDATE ON class_session_changes FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 23. Buổi học thêm
CREATE TABLE class_extra_sessions (
    extra_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    session_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_class_extra_session_time CHECK (start_time < end_time)
);
CREATE INDEX idx_class_extra_sessions_space_date ON class_extra_sessions(space_id, session_date);
CREATE TRIGGER trg_class_extra_sessions_updated_at BEFORE UPDATE ON class_extra_sessions FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 24. Đề nghị đổi hình thức học / địa điểm
CREATE TABLE class_delivery_requests (
    request_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    learning_mode VARCHAR(20) NOT NULL CHECK (learning_mode IN ('ONLINE', 'OFFLINE')),
    location_details VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'WITHDRAWN', 'CANCELLED')),
    decline_reason VARCHAR(1000),
    expires_at TIMESTAMPTZ NOT NULL,
    responded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    meeting_link VARCHAR(500)
);
CREATE UNIQUE INDEX uq_class_delivery_requests_pending ON class_delivery_requests(space_id) WHERE status = 'PENDING';
CREATE INDEX idx_class_delivery_requests_space ON class_delivery_requests(space_id, created_at DESC);
CREATE INDEX idx_class_delivery_requests_due ON class_delivery_requests(status, expires_at);
CREATE TRIGGER trg_class_delivery_requests_updated_at BEFORE UPDATE ON class_delivery_requests FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 25. Tài liệu học tập
CREATE TABLE learning_materials (
    material_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    title VARCHAR(150) NOT NULL,
    description TEXT,
    file_url VARCHAR(500) NOT NULL,
    file_type VARCHAR(50),
    file_data BYTEA,
    uploaded_by UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_materials_space ON learning_materials(space_id);

-- 26. Tệp của tài liệu
CREATE TABLE learning_material_files (
    file_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    material_id UUID NOT NULL REFERENCES learning_materials(material_id) ON DELETE CASCADE ON UPDATE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    file_data BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_learning_material_files_material ON learning_material_files(material_id);

-- ==========================================================================================
-- 5. BÀI TẬP
-- ==========================================================================================

-- 27. Bài tập nộp tệp
CREATE TABLE assignments (
    assignment_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    title VARCHAR(150) NOT NULL,
    description TEXT,
    due_date TIMESTAMPTZ,
    total_points NUMERIC(5, 2) NOT NULL DEFAULT 100.00,
    attachment_url VARCHAR(500),
    file_data BYTEA,
    opens_at TIMESTAMPTZ,                       -- FE-07 (migration 017): thời gian mở bài; NULL = mở ngay
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    allow_late BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_assignments_space_id ON assignments(space_id);
CREATE TRIGGER trg_assignments_updated_at BEFORE UPDATE ON assignments FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 28. Tệp đề bài
CREATE TABLE assignment_files (
    file_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    assignment_id UUID NOT NULL REFERENCES assignments(assignment_id) ON DELETE CASCADE ON UPDATE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    file_data BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_assignment_files_assignment ON assignment_files(assignment_id);

-- 29. Bài nộp
CREATE TABLE assignment_submissions (
    submission_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    assignment_id UUID NOT NULL REFERENCES assignments(assignment_id) ON DELETE CASCADE ON UPDATE CASCADE,
    learner_id UUID NOT NULL REFERENCES learners(learner_id) ON DELETE CASCADE ON UPDATE CASCADE,
    attempt_number SMALLINT NOT NULL DEFAULT 1 CHECK (attempt_number > 0),
    submission_content TEXT,
    attachment_url VARCHAR(500),
    file_data BYTEA,
    ai_score NUMERIC(5, 2),
    ai_feedback TEXT,
    grade NUMERIC(5, 2),
    tutor_feedback TEXT,
    is_finalized BOOLEAN NOT NULL DEFAULT FALSE,
    status assignment_submission_status_enum NOT NULL DEFAULT 'SUBMITTED',
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    graded_at TIMESTAMPTZ DEFAULT NULL
);
CREATE INDEX idx_submissions_assign_learner ON assignment_submissions(assignment_id, learner_id);

-- 30. Tệp bài nộp
CREATE TABLE submission_files (
    file_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    submission_id UUID NOT NULL REFERENCES assignment_submissions(submission_id) ON DELETE CASCADE ON UPDATE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    file_data BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_submission_files_submission ON submission_files(submission_id);

-- 31. Bài làm trực tiếp
CREATE TABLE online_exercises (
    exercise_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    title VARCHAR(150) NOT NULL,
    instructions TEXT,
    opens_at TIMESTAMPTZ,                       -- NULL = mở ngay khi giao
    closes_at TIMESTAMPTZ,                      -- NULL = không đóng đề
    time_limit_minutes INTEGER,                 -- NULL = không giới hạn thời gian làm bài
    max_attempts INTEGER NOT NULL DEFAULT 1,
    grading_mode VARCHAR(10) NOT NULL DEFAULT 'AUTO',     -- AUTO = hệ thống chấm tự động, TUTOR = gia sư chấm
    show_answers BOOLEAN NOT NULL DEFAULT TRUE,           -- cho học viên xem đáp án đúng sau khi nộp
    status VARCHAR(10) NOT NULL DEFAULT 'DRAFT',          -- DRAFT = nháp (học viên không thấy), PUBLISHED = đã giao
    published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_online_exercise_attempts CHECK (max_attempts BETWEEN 1 AND 20),
    CONSTRAINT chk_online_exercise_time_limit CHECK (time_limit_minutes IS NULL OR time_limit_minutes BETWEEN 1 AND 600),
    CONSTRAINT chk_online_exercise_mode CHECK (grading_mode IN ('AUTO', 'TUTOR')),
    CONSTRAINT chk_online_exercise_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    CONSTRAINT chk_online_exercise_window CHECK (opens_at IS NULL OR closes_at IS NULL OR opens_at < closes_at)
);
CREATE INDEX idx_online_exercises_space ON online_exercises(space_id);
CREATE TRIGGER trg_online_exercises_updated_at BEFORE UPDATE ON online_exercises FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 32. Câu hỏi
CREATE TABLE exercise_questions (
    question_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exercise_id UUID NOT NULL REFERENCES online_exercises(exercise_id) ON DELETE CASCADE ON UPDATE CASCADE,
    position INTEGER NOT NULL,
    question_type VARCHAR(20) NOT NULL,
    prompt TEXT,
    data TEXT NOT NULL,                          -- JSON: lựa chọn, đáp án đúng, chỗ trống, cặp nối...
    points NUMERIC(6, 2) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_exercise_question_points CHECK (points > 0),
    CONSTRAINT chk_exercise_question_type CHECK (question_type IN
        ('SINGLE_CHOICE', 'MULTI_CHOICE', 'TRUE_FALSE', 'FILL_BLANK', 'WORD_BANK', 'MATCHING', 'ORDERING', 'WRITTEN'))
);
CREATE INDEX idx_exercise_questions_exercise ON exercise_questions(exercise_id, position);
CREATE TRIGGER trg_exercise_questions_updated_at BEFORE UPDATE ON exercise_questions FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 33. Lượt làm bài
CREATE TABLE exercise_attempts (
    attempt_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exercise_id UUID NOT NULL REFERENCES online_exercises(exercise_id) ON DELETE CASCADE ON UPDATE CASCADE,
    learner_id UUID NOT NULL REFERENCES learners(learner_id) ON DELETE CASCADE ON UPDATE CASCADE,
    attempt_number INTEGER NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    deadline_at TIMESTAMPTZ,                     -- started_at + thời gian làm bài; NULL = không giới hạn
    submitted_at TIMESTAMPTZ,
    submit_reason VARCHAR(10),                   -- MANUAL = học viên nộp, TIMEOUT = hết giờ, CLOSED = đóng đề
    status VARCHAR(12) NOT NULL DEFAULT 'IN_PROGRESS',   -- IN_PROGRESS, SUBMITTED (chờ chấm), GRADED
    late BOOLEAN NOT NULL DEFAULT FALSE,         -- nộp sau giờ đóng đề
    auto_score NUMERIC(8, 2),
    final_score NUMERIC(8, 2),
    max_score NUMERIC(8, 2) NOT NULL,
    graded_at TIMESTAMPTZ,                       -- lần đầu có điểm cuối; hạn sửa điểm 3 ngày tính từ đây
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_exercise_attempt_status CHECK (status IN ('IN_PROGRESS', 'SUBMITTED', 'GRADED')),
    CONSTRAINT uq_exercise_attempt_number UNIQUE (exercise_id, learner_id, attempt_number)
);
CREATE INDEX idx_exercise_attempts_exercise ON exercise_attempts(exercise_id, learner_id);
CREATE TRIGGER trg_exercise_attempts_updated_at BEFORE UPDATE ON exercise_attempts FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 34. Câu trả lời
CREATE TABLE exercise_answers (
    answer_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exercise_attempts(attempt_id) ON DELETE CASCADE ON UPDATE CASCADE,
    question_id UUID NOT NULL REFERENCES exercise_questions(question_id) ON DELETE CASCADE ON UPDATE CASCADE,
    response TEXT,                               -- JSON câu trả lời của học viên
    correct BOOLEAN,                             -- NULL = câu tự luận chờ gia sư chấm
    auto_score NUMERIC(6, 2),
    tutor_score NUMERIC(6, 2),                   -- điểm gia sư chấm / sửa (ưu tiên hơn điểm máy)
    tutor_comment TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_exercise_answer UNIQUE (attempt_id, question_id)
);
CREATE TRIGGER trg_exercise_answers_updated_at BEFORE UPDATE ON exercise_answers FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 35. Gợi ý chấm của AI
CREATE TABLE exercise_ai_reviews (
    review_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exercise_attempts(attempt_id) ON DELETE CASCADE ON UPDATE CASCADE,
    question_id UUID NOT NULL REFERENCES exercise_questions(question_id) ON DELETE CASCADE ON UPDATE CASCADE,
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING',      -- PENDING = AI đang chấm, DONE = đã có gợi ý, FAILED = AI chưa chấm được
    suggested_score NUMERIC(6, 2),                       -- điểm gợi ý (chỉ khi DONE)
    feedback TEXT,                                       -- nhận xét gợi ý (tiếng Việt, tối đa 1.000 ký tự)
    model VARCHAR(100),                                  -- model AI đã dùng (NULL khi không gọi AI, ví dụ câu bỏ trống)
    error_message VARCHAR(300),                          -- lỗi nội bộ ngắn, không hiện cho người dùng
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_exercise_ai_review UNIQUE (attempt_id, question_id),
    CONSTRAINT chk_exercise_ai_review_status CHECK (status IN ('PENDING', 'DONE', 'FAILED')),
    CONSTRAINT chk_exercise_ai_review_score CHECK (suggested_score IS NULL OR suggested_score >= 0)
);
CREATE INDEX idx_exercise_ai_reviews_question ON exercise_ai_reviews(question_id);

-- 36. Tệp nghe
CREATE TABLE exercise_audio (
    audio_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    exercise_id UUID REFERENCES online_exercises(exercise_id) ON DELETE SET NULL ON UPDATE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    storage_key VARCHAR(500) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_exercise_audio_space ON exercise_audio(space_id);
CREATE INDEX idx_exercise_audio_exercise ON exercise_audio(exercise_id);

-- 37. Ảnh câu hỏi
CREATE TABLE exercise_image (
    image_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES learning_spaces(space_id) ON DELETE CASCADE ON UPDATE CASCADE,
    exercise_id UUID REFERENCES online_exercises(exercise_id) ON DELETE SET NULL ON UPDATE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    image_data BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_exercise_image_space ON exercise_image(space_id);
CREATE INDEX idx_exercise_image_exercise ON exercise_image(exercise_id);

-- 38. Số lần nghe
CREATE TABLE exercise_listen_counts (
    attempt_id UUID NOT NULL REFERENCES exercise_attempts(attempt_id) ON DELETE CASCADE ON UPDATE CASCADE,
    question_id UUID NOT NULL,
    plays INT NOT NULL DEFAULT 0 CHECK (plays >= 0),
    resumes INT NOT NULL DEFAULT 0 CHECK (resumes >= 0),
    last_played_at TIMESTAMPTZ,
    PRIMARY KEY (attempt_id, question_id)
);

-- ==========================================================================================
-- 6. KANJI, TỪ VỰNG, NGỮ PHÁP VÀ CÔNG CỤ HỌC
-- ==========================================================================================

-- 39. Từ điển Kanji (bảng ứng dụng đang tra cứu)
CREATE TABLE kanji_dictionary (
    kanji_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kanji_character CHAR(1) NOT NULL UNIQUE,
    unicode_hex CHAR(5) NOT NULL UNIQUE,
    radical VARCHAR(4),
    stroke_count SMALLINT NOT NULL CHECK (stroke_count >= 0),
    han_viet VARCHAR(50),
    onyomi VARCHAR(150),
    kunyomi VARCHAR(300),
    meaning VARCHAR(200),
    jlpt_level jlpt_level_enum,
    svg_data TEXT,
    stroke_order_svg_url VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_kanji_char ON kanji_dictionary(kanji_character);
CREATE INDEX idx_kanji_jlpt ON kanji_dictionary(jlpt_level);
CREATE INDEX idx_kanji_han_viet ON kanji_dictionary(han_viet);
CREATE TRIGGER trg_kanji_updated_at BEFORE UPDATE ON kanji_dictionary FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 40. Từ vựng
CREATE TABLE vocabularies (
    id BIGSERIAL PRIMARY KEY,
    jmdict_id VARCHAR(50),
    jlpt_level VARCHAR(5),
    word VARCHAR(255) NOT NULL,
    reading VARCHAR(255) NOT NULL,
    romaji VARCHAR(255),
    han_viet VARCHAR(255),
    part_of_speech VARCHAR(100),
    meaning TEXT NOT NULL,
    example_sentence TEXT,
    example_furigana TEXT,
    example_meaning TEXT,
    created_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_vocab_word ON vocabularies(word);
CREATE INDEX idx_vocab_reading ON vocabularies(reading);
CREATE INDEX idx_vocab_jlpt ON vocabularies(jlpt_level);
CREATE INDEX idx_vocab_jmdict_id ON vocabularies(jmdict_id);
CREATE INDEX idx_vocab_word_trgm ON vocabularies USING gin (word gin_trgm_ops);
CREATE INDEX idx_vocab_reading_trgm ON vocabularies USING gin (reading gin_trgm_ops);

-- 41. Ngữ pháp
CREATE TABLE grammars (
    id BIGSERIAL PRIMARY KEY,
    grammar_code VARCHAR(50) UNIQUE,            -- grammars_seed.sql dùng ON CONFLICT (grammar_code)
    jlpt_level VARCHAR(5),
    pattern VARCHAR(255) NOT NULL,
    romaji VARCHAR(255),
    meaning TEXT NOT NULL,
    formation TEXT,
    notes TEXT,
    example_sentence TEXT,
    example_furigana TEXT,
    example_meaning TEXT,
    extended_examples TEXT,
    tags VARCHAR(255),
    created_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_grammar_jlpt ON grammars(jlpt_level);
CREATE INDEX idx_grammar_pattern ON grammars(pattern);
CREATE INDEX idx_grammar_pattern_trgm ON grammars USING gin (pattern gin_trgm_ops);

-- 42. Lượt chơi minigame
CREATE TABLE minigame_sessions (
    session_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    folder_name VARCHAR(100),
    duration_seconds INTEGER NOT NULL,
    target_duration_seconds INTEGER,
    words_typed_count INTEGER NOT NULL,
    total_mistakes INTEGER NOT NULL DEFAULT 0,
    accuracy NUMERIC(5, 2) NOT NULL,
    score INTEGER NOT NULL DEFAULT 0,
    is_won BOOLEAN NOT NULL,
    failed_kanji_id UUID REFERENCES kanji_dictionary(kanji_id) ON DELETE SET NULL ON UPDATE CASCADE,
    failed_kanji_character VARCHAR(10),
    played_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_minigame_sessions_user ON minigame_sessions(user_id);
CREATE INDEX idx_minigame_sessions_played ON minigame_sessions(played_at DESC);

-- 43. Lỗi gõ trong minigame
CREATE TABLE minigame_mistake_logs (
    log_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES minigame_sessions(session_id) ON DELETE CASCADE ON UPDATE CASCADE,
    kanji_id UUID REFERENCES kanji_dictionary(kanji_id) ON DELETE SET NULL ON UPDATE CASCADE,
    kanji_character VARCHAR(10) NOT NULL,
    reading VARCHAR(50),
    mistake_count INTEGER NOT NULL DEFAULT 1,
    typed_input VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_minigame_mistakes_session ON minigame_mistake_logs(session_id);

-- 44. Bộ flashcard
CREATE TABLE learner_flashcard_decks (
    id VARCHAR(120) PRIMARY KEY,
    owner_key VARCHAR(255) NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    color VARCHAR(50) DEFAULT 'blue',
    cards_json TEXT NOT NULL DEFAULT '[]',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 45. Ghi nhớ của trợ lý AI
CREATE TABLE learner_agent_memories (
    id BIGSERIAL PRIMARY KEY,
    user_key VARCHAR(255) NOT NULL,
    feature VARCHAR(64) NOT NULL,
    target_char VARCHAR(64),
    score INTEGER DEFAULT 0,
    feedback TEXT,
    context_json TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ==========================================================================================
-- 7. LUYỆN ĐỀ JLPT
-- ==========================================================================================

-- 46. Đề thi
CREATE TABLE practice_exams (
    exam_id            UUID PRIMARY KEY,
    title              VARCHAR(200) NOT NULL,
    level              VARCHAR(2)   NOT NULL CHECK (level IN ('N1','N2','N3','N4','N5')),
    exam_month         DATE,
    source             VARCHAR(300),
    minutes_vocab      SMALLINT NOT NULL DEFAULT 0 CHECK (minutes_vocab BETWEEN 0 AND 300),
    minutes_grammar    SMALLINT NOT NULL DEFAULT 0 CHECK (minutes_grammar BETWEEN 0 AND 300),
    minutes_listening  SMALLINT NOT NULL DEFAULT 0 CHECK (minutes_listening BETWEEN 0 AND 300),
    status             VARCHAR(12)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','PUBLISHED','HIDDEN')),
    audio_file_id      UUID,
    created_by         UUID NOT NULL REFERENCES users(user_id),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at       TIMESTAMPTZ,
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_practice_exams_level ON practice_exams(level, status);

-- 47. Tệp nghe, ảnh của đề
CREATE TABLE practice_files (
    file_id        UUID PRIMARY KEY,
    exam_id        UUID NOT NULL REFERENCES practice_exams(exam_id),
    kind           VARCHAR(8)   NOT NULL CHECK (kind IN ('AUDIO','IMAGE')),
    storage_key    VARCHAR(300) NOT NULL UNIQUE,
    original_name  VARCHAR(255) NOT NULL,
    content_type   VARCHAR(80)  NOT NULL,
    size_bytes     BIGINT NOT NULL CHECK (size_bytes > 0),
    created_by     UUID NOT NULL REFERENCES users(user_id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_practice_files_exam ON practice_files(exam_id, kind);
ALTER TABLE practice_exams ADD CONSTRAINT fk_practice_exams_audio FOREIGN KEY (audio_file_id) REFERENCES practice_files(file_id);

-- 48. Phần (mondai) của đề
CREATE TABLE practice_mondai (
    mondai_id    UUID PRIMARY KEY,
    exam_id      UUID NOT NULL REFERENCES practice_exams(exam_id),
    section      VARCHAR(16) NOT NULL CHECK (section IN ('VOCAB','GRAMMAR_READING','LISTENING')),
    number       SMALLINT NOT NULL CHECK (number BETWEEN 1 AND 20),
    instruction  TEXT,
    sort_order   INT NOT NULL,
    UNIQUE (exam_id, section, number)
);

-- 49. Nhóm câu chung đoạn văn / ảnh
CREATE TABLE practice_groups (
    group_id       UUID PRIMARY KEY,
    mondai_id      UUID NOT NULL REFERENCES practice_mondai(mondai_id),
    code           VARCHAR(40) NOT NULL,
    passage        TEXT,
    image_file_id  UUID REFERENCES practice_files(file_id),
    sort_order     INT NOT NULL,
    UNIQUE (mondai_id, code)
);

-- 50. Câu hỏi
CREATE TABLE practice_questions (
    question_id     UUID PRIMARY KEY,
    exam_id         UUID NOT NULL REFERENCES practice_exams(exam_id),
    mondai_id       UUID NOT NULL REFERENCES practice_mondai(mondai_id),
    group_id        UUID REFERENCES practice_groups(group_id),
    number          SMALLINT NOT NULL CHECK (number BETWEEN 1 AND 200),
    stem            TEXT,
    options         JSONB NOT NULL,
    correct         SMALLINT NOT NULL CHECK (correct BETWEEN 1 AND 4),
    explanation     TEXT,
    script          TEXT,
    image_file_id   UUID REFERENCES practice_files(file_id),
    audio_start_ms  INT CHECK (audio_start_ms >= 0),
    audio_end_ms    INT CHECK (audio_end_ms IS NULL OR audio_end_ms > audio_start_ms),
    sort_order      INT NOT NULL,
    UNIQUE (mondai_id, number)
);
CREATE INDEX idx_practice_questions_exam ON practice_questions(exam_id, sort_order);

-- 51. Lượt làm đề
CREATE TABLE practice_attempts (
    attempt_id      UUID PRIMARY KEY,
    learner_id      UUID NOT NULL REFERENCES users(user_id),
    level           VARCHAR(2) NOT NULL CHECK (level IN ('N1','N2','N3','N4','N5')),
    mode            VARCHAR(8) NOT NULL CONSTRAINT practice_attempts_mode_check CHECK (mode = 'EXAM'),
    exam_id         UUID REFERENCES practice_exams(exam_id),
    sections        TEXT NOT NULL,
    wrong_only      BOOLEAN NOT NULL DEFAULT false,
    question_count  INT NOT NULL CHECK (question_count > 0),
    started_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deadline_at     TIMESTAMPTZ,
    submitted_at    TIMESTAMPTZ,
    correct_count   INT
);
CREATE INDEX idx_practice_attempts_learner ON practice_attempts(learner_id, started_at DESC);

-- 52. Câu trả lời
CREATE TABLE practice_attempt_answers (
    attempt_id   UUID NOT NULL REFERENCES practice_attempts(attempt_id),
    question_id  UUID NOT NULL REFERENCES practice_questions(question_id),
    position     INT NOT NULL,
    chosen       SMALLINT CHECK (chosen BETWEEN 1 AND 4),
    flagged      BOOLEAN NOT NULL DEFAULT false,
    is_correct   BOOLEAN,
    answered_at  TIMESTAMPTZ,
    PRIMARY KEY (attempt_id, question_id)
);
CREATE INDEX idx_practice_answers_question ON practice_attempt_answers(question_id);

-- ==========================================================================================
-- 8. ĐÁNH GIÁ, GÓI THÀNH VIÊN VÀ THANH TOÁN
-- ==========================================================================================

-- 53. Đánh giá gia sư (mỗi học viên 1 đánh giá / gia sư)
CREATE TABLE tutor_reviews (
    review_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    learner_id UUID NOT NULL REFERENCES learners(learner_id) ON DELETE CASCADE ON UPDATE CASCADE,
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    space_id UUID REFERENCES learning_spaces(space_id) ON DELETE SET NULL ON UPDATE CASCADE,
    rating NUMERIC(2, 1) NOT NULL CHECK (rating BETWEEN 1.0 AND 5.0),
    comment TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_reviews_tutor_id ON tutor_reviews(tutor_id);
CREATE UNIQUE INDEX uq_tutor_reviews_learner_tutor ON tutor_reviews(learner_id, tutor_id);

-- 54. Gói thành viên
CREATE TABLE membership_plans (
    plan_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    plan_name VARCHAR(100) NOT NULL,
    duration_months INTEGER NOT NULL CHECK (duration_months > 0),
    price NUMERIC(12, 2) NOT NULL,
    features_json JSONB,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    tutor_daily_ai_limit INTEGER,
    learner_daily_ai_limit INTEGER,
    CONSTRAINT chk_membership_plans_tutor_ai_limit CHECK (tutor_daily_ai_limit IS NULL OR tutor_daily_ai_limit BETWEEN 0 AND 10000),
    CONSTRAINT chk_membership_plans_learner_ai_limit CHECK (learner_daily_ai_limit IS NULL OR learner_daily_ai_limit BETWEEN 0 AND 10000)
);

-- 55. Gói gia sư đã mua
CREATE TABLE tutor_memberships (
    membership_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id UUID NOT NULL REFERENCES tutors(tutor_id) ON DELETE CASCADE ON UPDATE CASCADE,
    plan_id UUID NOT NULL REFERENCES membership_plans(plan_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status tutor_membership_state_enum NOT NULL DEFAULT 'ACTIVE',
    amount NUMERIC(12, 2),
    transaction_ref VARCHAR(100),
    payment_status VARCHAR(30) DEFAULT 'PENDING',
    payment_gateway VARCHAR(50) DEFAULT 'VNPay',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_membership_tutor ON tutor_memberships(tutor_id, status);

-- 56. Giao dịch thanh toán
CREATE TABLE payment_transactions (
    transaction_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    plan_id UUID REFERENCES membership_plans(plan_id) ON DELETE SET NULL ON UPDATE CASCADE,
    booking_id UUID REFERENCES trial_bookings(booking_id) ON DELETE SET NULL ON UPDATE CASCADE,
    amount NUMERIC(12, 2) NOT NULL,
    payment_gateway VARCHAR(50) NOT NULL DEFAULT 'VNPay',
    gateway_transaction_id VARCHAR(100),
    status payment_transaction_status_enum NOT NULL DEFAULT 'PENDING',
    transaction_time TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_payment_user ON payment_transactions(user_id);
CREATE INDEX idx_payment_status ON payment_transactions(status);
CREATE INDEX idx_payment_gateway_ref ON payment_transactions(gateway_transaction_id);

-- 57. Số lượt AI đã dùng trong ngày
CREATE TABLE ai_feature_quotas (
    quota_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    daily_ai_drawing_limit INTEGER NOT NULL DEFAULT 50 CHECK (daily_ai_drawing_limit >= 0),
    used_today INTEGER NOT NULL DEFAULT 0 CHECK (used_today >= 0),
    reset_date DATE NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TRIGGER trg_quotas_updated_at BEFORE UPDATE ON ai_feature_quotas FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- ==========================================================================================
-- 9. HỖ TRỢ KHÁCH HÀNG
-- ==========================================================================================

-- 58. Yêu cầu hỗ trợ
CREATE TABLE support_tickets (
    ticket_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    assigned_to UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    escalated_to UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    is_escalated BOOLEAN NOT NULL DEFAULT FALSE,
    escalation_notes TEXT,
    category support_ticket_category_enum NOT NULL,
    subject VARCHAR(200) NOT NULL,
    priority support_ticket_priority_enum NOT NULL DEFAULT 'MEDIUM',
    status support_ticket_status_enum NOT NULL DEFAULT 'OPEN',
    related_transaction_id UUID REFERENCES payment_transactions(transaction_id) ON DELETE SET NULL,
    related_booking_id UUID REFERENCES trial_bookings(booking_id) ON DELETE SET NULL,
    related_membership_id UUID REFERENCES tutor_memberships(membership_id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_tickets_user ON support_tickets(user_id);
CREATE INDEX idx_tickets_assigned ON support_tickets(assigned_to);
CREATE INDEX idx_tickets_escalated ON support_tickets(escalated_to);
CREATE INDEX idx_tickets_status ON support_tickets(status);
CREATE INDEX idx_support_tickets_owner_time ON support_tickets(user_id,updated_at DESC,ticket_id DESC);
CREATE INDEX idx_support_tickets_assignee_status ON support_tickets(assigned_to,status,updated_at DESC);
CREATE INDEX idx_support_tickets_recipient_time ON support_tickets(escalated_to,updated_at DESC);
CREATE INDEX idx_support_tickets_queue ON support_tickets(status,category,priority,updated_at DESC);
CREATE TRIGGER trg_tickets_updated_at BEFORE UPDATE ON support_tickets FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 59. Tin nhắn trong yêu cầu
CREATE TABLE ticket_messages (
    message_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_id UUID NOT NULL REFERENCES support_tickets(ticket_id) ON DELETE CASCADE ON UPDATE CASCADE,
    sender_id UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    message_text TEXT NOT NULL,
    attachment_url VARCHAR(500),
    sent_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sequence_no BIGINT NOT NULL
);
CREATE UNIQUE INDEX uq_ticket_messages_sequence ON ticket_messages(ticket_id,sequence_no);
CREATE UNIQUE INDEX uq_ticket_messages_identity ON ticket_messages(ticket_id,message_id);

-- 60. Tệp đính kèm
CREATE TABLE ticket_attachments (
 attachment_id uuid PRIMARY KEY,ticket_id uuid NOT NULL REFERENCES support_tickets(ticket_id),message_id uuid NOT NULL,
 uploaded_by uuid NOT NULL REFERENCES users(user_id),original_name varchar(255) NOT NULL,
 content_type varchar(80) NOT NULL CHECK(content_type IN ('image/jpeg','image/png','application/pdf')),
 size_bytes bigint NOT NULL CHECK(size_bytes BETWEEN 1 AND 10000000),created_at timestamptz NOT NULL DEFAULT now(),content bytea,
 CONSTRAINT fk_ticket_attachments_message FOREIGN KEY(ticket_id,message_id) REFERENCES ticket_messages(ticket_id,message_id),
 CONSTRAINT ck_ticket_attachments_size CHECK(octet_length(content)=size_bytes)
);
CREATE INDEX idx_ticket_attachments_message ON ticket_attachments(message_id);

-- 61. Chuyển yêu cầu lên Quản lý
CREATE TABLE ticket_escalations (
 escalation_id uuid PRIMARY KEY, ticket_id uuid NOT NULL REFERENCES support_tickets(ticket_id),
 referred_by uuid NOT NULL REFERENCES users(user_id), current_manager_id uuid NOT NULL REFERENCES users(user_id),
 reason text NOT NULL CHECK(char_length(btrim(reason)) BETWEEN 1 AND 10000),
 handling_summary text NOT NULL CHECK(char_length(btrim(handling_summary)) BETWEEN 1 AND 10000),
 created_at timestamptz NOT NULL DEFAULT now(), returned_at timestamptz,
 pending boolean NOT NULL DEFAULT true, recipient_revision bigint NOT NULL DEFAULT 0 CHECK(recipient_revision>=0),
 decision_text text CHECK(decision_text IS NULL OR char_length(btrim(decision_text)) BETWEEN 1 AND 10000),
 decision_by uuid REFERENCES users(user_id), decision_revision bigint, decided_at timestamptz
);
CREATE UNIQUE INDEX uq_ticket_escalations_pending ON ticket_escalations(ticket_id) WHERE pending;
CREATE INDEX idx_ticket_escalations_created ON ticket_escalations(ticket_id,created_at DESC);

-- 62. Nhật ký xử lý
CREATE TABLE ticket_audit_events (
 event_id uuid PRIMARY KEY, ticket_id uuid NOT NULL REFERENCES support_tickets(ticket_id),
 actor_user_id uuid NOT NULL REFERENCES users(user_id), event_type varchar(40) NOT NULL,
 occurred_at timestamptz NOT NULL DEFAULT now(), ticket_version bigint NOT NULL,
 before_values jsonb NOT NULL, after_values jsonb NOT NULL, note text
);
CREATE INDEX idx_ticket_audit_events_time ON ticket_audit_events(ticket_id,occurred_at,event_id);

-- ==========================================================================================
-- 10. THÔNG BÁO
-- ==========================================================================================

-- 63. Nội dung thông báo
CREATE TABLE notifications (
    notification_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(150) NOT NULL,
    content TEXT NOT NULL,
    notification_type notification_type_enum NOT NULL DEFAULT 'SYSTEM',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    action_path VARCHAR(300),
    CONSTRAINT ck_notification_action_path CHECK (action_path IS NULL OR action_path ~ '^/([A-Za-z0-9_.~%=&?#+-][A-Za-z0-9/_.~%=&?#+-]*)?$')
);

-- 64. Thông báo của từng người
CREATE TABLE user_notifications (
    user_notification_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    notification_id UUID NOT NULL REFERENCES notifications(notification_id) ON DELETE CASCADE ON UPDATE CASCADE,
    user_id UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    read_at TIMESTAMPTZ DEFAULT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT uq_user_notifications_recipient UNIQUE (notification_id, user_id)
);
CREATE INDEX idx_user_notif_unread ON user_notifications(user_id, is_read);
CREATE INDEX idx_user_notif_inbox ON user_notifications(user_id, received_at DESC, user_notification_id DESC) WHERE deleted_at IS NULL;
CREATE INDEX idx_user_notif_unread_live ON user_notifications(user_id) WHERE deleted_at IS NULL AND is_read = false;

-- 65. Phiên bản cài đặt thông báo
CREATE TABLE notification_preference_state (
    user_id UUID PRIMARY KEY REFERENCES users(user_id) ON DELETE CASCADE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 66. Cài đặt nhận thông báo
CREATE TABLE notification_preferences (
    user_id UUID NOT NULL REFERENCES notification_preference_state(user_id) ON DELETE CASCADE,
    notification_type notification_type_enum NOT NULL,
    in_app_enabled BOOLEAN NOT NULL,
    email_enabled BOOLEAN NOT NULL,
    PRIMARY KEY (user_id, notification_type)
);

-- 67. Đợt gửi thông báo
CREATE TABLE notification_dispatches (
    dispatch_id UUID PRIMARY KEY,
    origin VARCHAR(10) NOT NULL CHECK (origin IN ('ADMIN','EVENT')),
    creator_id UUID REFERENCES users(user_id),
    submission_key UUID,
    event_key VARCHAR(255),
    notification_type notification_type_enum NOT NULL,
    title VARCHAR(150) NOT NULL CHECK (btrim(title) <> ''),
    content TEXT NOT NULL CHECK (btrim(content) <> '' AND char_length(content) <= 10000),
    urgent BOOLEAN NOT NULL DEFAULT false,
    target_mode VARCHAR(10) NOT NULL CHECK (target_mode IN ('ROLES','ALL','EXPLICIT')),
    target_roles TEXT[] NOT NULL DEFAULT '{}',
    channels TEXT[] NOT NULL CHECK (cardinality(channels) > 0 AND channels <@ ARRAY['IN_APP','EMAIL']),
    scheduled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    frozen_at TIMESTAMPTZ,
    notification_id UUID REFERENCES notifications(notification_id),
    preview_count INTEGER,
    recipient_count INTEGER,
    status VARCHAR(20) NOT NULL CHECK (status IN ('SCHEDULED','QUEUED','SENDING','COMPLETED','PARTIAL','FAILED','NO_RECIPIENTS','NEEDS_REVIEW','CANCELLED')),
    CHECK (NOT urgent OR (target_mode = 'ALL' AND scheduled_at IS NULL AND 'IN_APP' = ANY(channels))),
    CHECK (origin <> 'ADMIN' OR (creator_id IS NOT NULL AND submission_key IS NOT NULL)),
    CHECK (origin <> 'EVENT' OR event_key IS NOT NULL),
    action_path VARCHAR(300),
    cancelled_at TIMESTAMPTZ,
    cancelled_by UUID REFERENCES users(user_id),
    CONSTRAINT ck_notification_dispatch_action_path CHECK (action_path IS NULL OR action_path ~ '^/([A-Za-z0-9_.~%=&?#+-][A-Za-z0-9/_.~%=&?#+-]*)?$'),
    CONSTRAINT ck_notification_dispatch_cancelled CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL) AND (cancelled_at IS NULL OR (frozen_at IS NULL AND cancelled_by IS NOT NULL)))
);
CREATE UNIQUE INDEX uq_notification_dispatch_submission ON notification_dispatches(creator_id, submission_key) WHERE submission_key IS NOT NULL;
CREATE UNIQUE INDEX uq_notification_dispatch_event ON notification_dispatches(event_key) WHERE event_key IS NOT NULL;
CREATE INDEX idx_notification_dispatch_due ON notification_dispatches(scheduled_at) WHERE status = 'SCHEDULED';
CREATE INDEX idx_notification_dispatch_history ON notification_dispatches(created_at DESC, dispatch_id DESC);

-- 68. Kết quả gửi từng người
CREATE TABLE notification_deliveries (
    delivery_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dispatch_id UUID NOT NULL REFERENCES notification_dispatches(dispatch_id),
    user_id UUID NOT NULL REFERENCES users(user_id),
    channel VARCHAR(10) NOT NULL CHECK (channel IN ('IN_APP','EMAIL')),
    state VARCHAR(20) NOT NULL CHECK (state IN ('IN_APP_AVAILABLE','PENDING','SENDING','EMAIL_ACCEPTED','FAILED','SKIPPED','UNKNOWN')),
    reason VARCHAR(30),
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (dispatch_id, user_id, channel)
);
CREATE INDEX idx_notification_delivery_work ON notification_deliveries(next_attempt_at) WHERE state IN ('PENDING','SENDING');

-- ==========================================================================================
-- 11. HỆ THỐNG
-- ==========================================================================================

-- 69. Cấu hình hệ thống
CREATE TABLE system_configurations (
    config_key VARCHAR(100) PRIMARY KEY,
    config_value TEXT NOT NULL,
    data_type VARCHAR(20) NOT NULL DEFAULT 'STRING',
    description VARCHAR(255),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TRIGGER trg_config_updated_at BEFORE UPDATE ON system_configurations FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();

-- 70. Nhật ký hệ thống
CREATE TABLE system_audit_logs (
    log_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id UUID REFERENCES users(user_id) ON DELETE SET NULL ON UPDATE CASCADE,
    action_type VARCHAR(100) NOT NULL,
    target_entity VARCHAR(100),
    target_id UUID,
    ip_address VARCHAR(45),
    details JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_audit_actor ON system_audit_logs(actor_user_id);
CREATE INDEX idx_audit_action ON system_audit_logs(action_type);
CREATE INDEX idx_audit_time ON system_audit_logs(created_at);

-- 71. Điều khoản, chính sách
CREATE TABLE policy_document_versions (
    document_version_id UUID PRIMARY KEY,
    document_type VARCHAR(30) NOT NULL CHECK (document_type IN ('terms', 'usage-policy', 'regulations')),
    title VARCHAR(200) NOT NULL CHECK (length(btrim(title)) > 0),
    version_label VARCHAR(100) NOT NULL CHECK (length(btrim(version_label)) > 0),
    approved_content TEXT NOT NULL CHECK (length(btrim(approved_content)) > 0),
    publication_state VARCHAR(20) NOT NULL CHECK (publication_state IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    effective_from TIMESTAMPTZ NOT NULL,
    effective_to TIMESTAMPTZ,
    source_reference TEXT NOT NULL CHECK (length(btrim(source_reference)) > 0),
    approved_at TIMESTAMPTZ NOT NULL,
    CHECK (effective_to IS NULL OR effective_to > effective_from),
    UNIQUE (document_type, version_label)
);
CREATE INDEX idx_policy_effective ON policy_document_versions(document_type, publication_state, effective_from);

-- ==========================================================================================
-- TRIGGER ĐỒNG BỘ LỊCH BẬN (schedule_entries)
-- Chỉ lịch gia sư đã nhận mới giữ chỗ; yêu cầu đang chờ không giữ chỗ.
-- ==========================================================================================

CREATE FUNCTION schedule_status_of_trial(s TEXT) RETURNS VARCHAR AS $$
    SELECT CASE WHEN s IN ('CONFIRMED', 'RESCHEDULED') THEN 'CONFIRMED'
                ELSE 'RELEASED' END;
$$ LANGUAGE sql IMMUTABLE;

CREATE FUNCTION schedule_status_of_connection(request_type TEXT, s TEXT) RETURNS VARCHAR AS $$
    SELECT CASE WHEN request_type = 'DIRECT' AND s = 'ACCEPTED' THEN 'CONFIRMED'
                ELSE 'RELEASED' END;
$$ LANGUAGE sql IMMUTABLE;

CREATE FUNCTION trg_schedule_sync_trial() RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        DELETE FROM schedule_entries WHERE kind = 'TRIAL' AND source_id = OLD.booking_id;
        RETURN OLD;
    END IF;
    INSERT INTO schedule_entries (kind, source_id, tutor_id, learner_id, time_range, status, updated_at)
    VALUES ('TRIAL', NEW.booking_id, NEW.tutor_id, NEW.learner_id,
            tstzrange(NEW.scheduled_start_time, NEW.scheduled_end_time),
            schedule_status_of_trial(NEW.booking_status::text), now())
    ON CONFLICT (kind, source_id) DO UPDATE
        SET tutor_id = EXCLUDED.tutor_id, learner_id = EXCLUDED.learner_id,
            time_range = EXCLUDED.time_range, status = EXCLUDED.status, updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION trg_schedule_sync_session() RETURNS TRIGGER AS $$
DECLARE
    cr RECORD;
BEGIN
    IF TG_OP = 'DELETE' THEN
        DELETE FROM schedule_entries WHERE kind = 'COURSE' AND source_id = OLD.session_id;
        RETURN OLD;
    END IF;
    SELECT tutor_id, learner_id, request_type::text AS request_type, status::text AS status
      INTO cr FROM connection_requests WHERE request_id = NEW.request_id;
    INSERT INTO schedule_entries (kind, source_id, tutor_id, learner_id, time_range, status, updated_at)
    VALUES ('COURSE', NEW.session_id, cr.tutor_id, cr.learner_id,
            tstzrange((NEW.session_date + NEW.start_time) AT TIME ZONE 'Asia/Ho_Chi_Minh',
                      (NEW.session_date + NEW.end_time) AT TIME ZONE 'Asia/Ho_Chi_Minh'),
            schedule_status_of_connection(cr.request_type, cr.status), now())
    ON CONFLICT (kind, source_id) DO UPDATE
        SET time_range = EXCLUDED.time_range, status = EXCLUDED.status, updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION trg_schedule_sync_connection() RETURNS TRIGGER AS $$
BEGIN
    UPDATE schedule_entries e
       SET status = schedule_status_of_connection(NEW.request_type::text, NEW.status::text), updated_at = now()
      FROM connection_request_sessions s
     WHERE s.request_id = NEW.request_id AND e.kind = 'COURSE' AND e.source_id = s.session_id;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER schedule_sync_trial AFTER INSERT OR UPDATE OF booking_status, scheduled_start_time, scheduled_end_time, tutor_id, learner_id OR DELETE ON trial_bookings FOR EACH ROW EXECUTE FUNCTION trg_schedule_sync_trial();

CREATE TRIGGER schedule_sync_session AFTER INSERT OR UPDATE OF session_date, start_time, end_time OR DELETE ON connection_request_sessions FOR EACH ROW EXECUTE FUNCTION trg_schedule_sync_session();

CREATE TRIGGER schedule_sync_connection AFTER UPDATE OF status ON connection_requests FOR EACH ROW EXECUTE FUNCTION trg_schedule_sync_connection();

-- ==========================================================================================
-- DỮ LIỆU BAN ĐẦU
-- ==========================================================================================

-- Vai trò (bắt buộc)
INSERT INTO roles (role_id, role_name, description, is_active) VALUES
(1, 'ROLE_ADMIN', 'Quản trị viên toàn quyền điều hành hệ thống kỹ thuật', TRUE),
(2, 'ROLE_MANAGER', 'Quản lý vận hành kinh doanh, báo cáo tài chính và gói hội viên', TRUE),
(3, 'ROLE_ACADEMIC_OFFICER', 'Cán bộ học vụ thẩm định bằng cấp gia sư và chuẩn hóa nội dung', TRUE),
(4, 'ROLE_CS_STAFF', 'Nhân viên chăm sóc khách hàng và giải quyết khiếu nại hỗ trợ', TRUE),
(5, 'ROLE_TUTOR', 'Gia sư giảng dạy tiếng Nhật và hướng dẫn học viên', TRUE),
(6, 'ROLE_LEARNER', 'Học viên học tiếng Nhật và thực hành luyện viết Kanji AI', TRUE);
SELECT setval(pg_get_serial_sequence('roles', 'role_id'), 6);

-- Cấu hình hệ thống
INSERT INTO system_configurations (config_key, config_value, data_type, description) VALUES
('FREE_TIER_DAILY_AI_LIMIT', '30', 'NUMBER', 'Số lượt AI phân tích nét vẽ miễn phí mỗi ngày cho tài khoản học viên thông thường'),
('PRO_TIER_DAILY_AI_LIMIT', '200', 'NUMBER', 'Số lượt AI phân tích nét vẽ cho tài khoản gia sư hoặc học viên cao cấp'),
('TRIAL_DEFAULT_DURATION_MINUTES', '45', 'NUMBER', 'Thời lượng tiêu chuẩn cho một buổi học thử (phút)'),
('BOOKING_MIN_HOURS_IN_ADVANCE', '12', 'NUMBER', 'Thời gian tối thiểu đặt lịch học thử trước giờ bắt đầu (giờ)'),
('SYSTEM_SUPPORT_EMAIL', 'support@kizuna-nihongo.vn', 'STRING', 'Email tiếp nhận khiếu nại và phản hồi chính thức');

-- Quy định đặt học thử ban đầu (bắt buộc), khớp với 2 cấu hình TRIAL_DEFAULT_DURATION_MINUTES và BOOKING_MIN_HOURS_IN_ADVANCE ở trên
INSERT INTO booking_policy_revisions (revision_id, revision_number, duration_minutes, min_advance_hours, effective_at, provenance) VALUES
('00000000-0000-0000-0000-000000000012', 1, 45, 12, CURRENT_TIMESTAMP, 'BASELINE');
INSERT INTO booking_policy_states (state_id, current_revision_id) VALUES
('00000000-0000-0000-0000-000000000011', '00000000-0000-0000-0000-000000000012');

-- Gói thành viên
INSERT INTO membership_plans (plan_id, plan_name, duration_months, price, features_json, is_active, tutor_daily_ai_limit, learner_daily_ai_limit) VALUES
('00000000-0000-0000-0001-000000000001', 'Gói Khởi Đầu (1 Tháng)', 1, 199000.00, '["Mở khóa phòng học kèm 1:1", "Tối đa 5 học viên cùng lúc", "Sử dụng kho từ điển 6.700 chữ Kanji"]'::jsonb, TRUE, 20, 10),
('00000000-0000-0000-0001-000000000002', 'Gói Tiêu Chuẩn (3 Tháng)', 3, 499000.00, '["Mở khóa phòng học kèm 1:1", "Tối đa 15 học viên cùng lúc", "Sử dụng kho từ điển 6.700 chữ Kanji", "Tạo bài tập chấm điểm nét vẽ AI", "Hỗ trợ ưu tiên từ CSKH"]'::jsonb, TRUE, 50, 20),
('00000000-0000-0000-0001-000000000003', 'Gói Chuyên Nghiệp (6 Tháng)', 6, 899000.00, '["Mở khóa phòng học kèm 1:1", "Không giới hạn số lượng học viên", "Toàn bộ tính năng Kanji Shodo Canvas AI", "Gắn huy hiệu Gia sư Uy tín trên trang tìm kiếm", "Hỗ trợ kỹ thuật 24/7"]'::jsonb, TRUE, 100, 30);

-- 6 tài khoản mẫu: admin@kizuna.vn mật khẩu admin123, 5 tài khoản còn lại mật khẩu 123456
INSERT INTO users (user_id, role_id, email, password_hash, full_name, phone, account_status, must_change_password) VALUES
('00000000-0000-0000-0000-000000000001', 1, 'admin@kizuna.vn', '$2a$10$NjgLtSW/2mPbuxZx6yMwZ.7TxxRSeRzOzVCkj.2aKB8j.C6BP82Ky', 'System Administrator', '0901234567', 'ACTIVE', FALSE),
('00000000-0000-0000-0000-000000000002', 2, 'manager@kizuna.vn', '$2a$10$x0xl4z2EEPhuOlEoTRzZUOo5gwdjlItWLUaWKgrbIbIaKQUTa7Kiq', 'Trần Thị Quản Lý', '0902234567', 'ACTIVE', FALSE),
('00000000-0000-0000-0000-000000000003', 3, 'academic@kizuna.vn', '$2a$10$x0xl4z2EEPhuOlEoTRzZUOo5gwdjlItWLUaWKgrbIbIaKQUTa7Kiq', 'Phạm Cán Bộ Học Vụ', '0904234567', 'ACTIVE', FALSE),
('00000000-0000-0000-0000-000000000004', 4, 'cs@kizuna.vn', '$2a$10$x0xl4z2EEPhuOlEoTRzZUOo5gwdjlItWLUaWKgrbIbIaKQUTa7Kiq', 'Lê Chăm Sóc Khách Hàng', '0903234567', 'ACTIVE', FALSE),
('00000000-0000-0000-0000-000000000005', 5, 'tutor@kizuna.vn', '$2a$10$x0xl4z2EEPhuOlEoTRzZUOo5gwdjlItWLUaWKgrbIbIaKQUTa7Kiq', 'Yamada Kenji (Gia Sư)', '0905234567', 'ACTIVE', FALSE),
('00000000-0000-0000-0000-000000000006', 6, 'learner@kizuna.vn', '$2a$10$x0xl4z2EEPhuOlEoTRzZUOo5gwdjlItWLUaWKgrbIbIaKQUTa7Kiq', 'Nguyễn Văn An (Học Viên)', '0906234567', 'ACTIVE', FALSE);

-- Hồ sơ gia sư và học viên mẫu
INSERT INTO tutors (tutor_id, user_id, headline, bio, experience_years, hourly_rate, highest_jlpt_level, avg_rating, total_reviews, verification_status, membership_status, is_featured, tutor_state, phone) VALUES
('00000000-0000-0000-0002-000000000001', '00000000-0000-0000-0000-000000000005', 'Gia sư tiếng Nhật JLPT N1 - 5 năm kinh nghiệm Tokyo', 'Nhiệt tình, chú trọng phương pháp trực quan và luyện chữ Hán chuẩn nét.', 5, 250000.00, 'N1', 5.00, 18, 'APPROVED', 'PREMIUM', TRUE, 'ACTIVE_PAID', '0905234567');
INSERT INTO learners (learner_id, user_id, current_level, target_level, learning_goals) VALUES
('00000000-0000-0000-0003-000000000001', '00000000-0000-0000-0000-000000000006', 'N4', 'N2', 'Chinh phục JLPT N2 và luyện viết nét Shodo chuyên sâu');
INSERT INTO tutor_memberships (membership_id, tutor_id, plan_id, start_date, end_date, status, amount, transaction_ref, payment_status, payment_gateway) VALUES
('00000000-0000-0000-0004-000000000001', '00000000-0000-0000-0002-000000000001', '00000000-0000-0000-0001-000000000002', CURRENT_DATE, CURRENT_DATE + INTERVAL '90 days', 'ACTIVE', 499000.00, 'KZ_INIT_MEMBERSHIP', 'SUCCESS', 'VNPay');

COMMIT;

-- Kiểm tra: kết quả phải là 71
SELECT count(*) AS so_bang FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE';
