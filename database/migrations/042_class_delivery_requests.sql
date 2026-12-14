-- 042 (FE-06/FE-09): gia sư đề nghị đổi hình thức học / địa điểm của lớp, học viên đồng ý hoặc từ chối.
-- Chỉ dùng khi chuyển sang học trực tiếp hoặc đổi địa điểm (đổi sang online / đổi link áp dụng ngay, không cần đề nghị).
-- status: PENDING (chờ học viên, hạn 24 giờ) → ACCEPTED / DECLINED (kèm lý do) / EXPIRED (quá hạn) /
--         WITHDRAWN (gia sư rút hoặc đổi sang online) / CANCELLED (lớp không còn hoạt động).
-- Mỗi lớp tối đa 1 đề nghị PENDING. Chạy lại nhiều lần vẫn an toàn. Không sửa bảng nào khác.

CREATE TABLE IF NOT EXISTS class_delivery_requests (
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
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_class_delivery_requests_pending
    ON class_delivery_requests(space_id) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_class_delivery_requests_space ON class_delivery_requests(space_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_class_delivery_requests_due ON class_delivery_requests(status, expires_at);

DROP TRIGGER IF EXISTS trg_class_delivery_requests_updated_at ON class_delivery_requests;
CREATE TRIGGER trg_class_delivery_requests_updated_at BEFORE UPDATE ON class_delivery_requests
    FOR EACH ROW EXECUTE FUNCTION update_timestamp_column();
