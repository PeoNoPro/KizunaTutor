-- Rút database còn 71 bảng, bước 1/2: CHÉP nhật ký và ghi chú nội bộ sang bảng dùng chung.
-- Chưa xóa hay đổi bảng nào nên code cũ vẫn chạy. Chạy lại nhiều lần không bị trùng (giữ nguyên mã dòng cũ).
BEGIN;

-- Nhật ký nhân sự: action_type = STAFF_ + hành động cũ.
INSERT INTO system_audit_logs (log_id, actor_user_id, action_type, target_entity, target_id, details, created_at)
SELECT event_id, actor_user_id, 'STAFF_' || action, 'users', target_user_id,
       jsonb_build_object('reason', reason), occurred_at
FROM staff_account_audit_events
ON CONFLICT (log_id) DO NOTHING;

-- Lịch sử cấu hình. Số dòng theo settingKey cũng là số phiên bản chặn ghi đè, nên phải chép đủ.
INSERT INTO system_audit_logs (log_id, actor_user_id, action_type, target_entity, details, created_at)
SELECT event_id, actor_user_id, 'SYSTEM_SETTING_CHANGE', 'system_configurations',
       jsonb_build_object('settingKey', setting_key, 'before', before_value, 'after', after_value, 'reason', reason), occurred_at
FROM system_setting_audit_events
ON CONFLICT (log_id) DO NOTHING;

-- Nhật ký VNPay: target_id = mã giao dịch.
INSERT INTO system_audit_logs (log_id, action_type, target_entity, target_id, details, created_at)
SELECT log_id,
       CASE request_payload->>'type'
            WHEN 'CREATE_PAYMENT_URL' THEN 'VNPAY_CREATE'
            WHEN 'QUERYDR' THEN 'VNPAY_QUERY'
            ELSE 'VNPAY_' || coalesce(request_payload->>'type', 'OTHER') END,
       'payment_transactions', transaction_id,
       jsonb_build_object('request', request_payload - 'type', 'response', response_payload, 'httpStatus', http_status_code), logged_at
FROM payment_processing_logs
ON CONFLICT (log_id) DO NOTHING;

-- Ghi chú nội bộ của yêu cầu hỗ trợ.
INSERT INTO ticket_audit_events (event_id, ticket_id, actor_user_id, event_type, occurred_at, ticket_version, before_values, after_values, note)
SELECT n.note_id, n.ticket_id, n.author_id, 'INTERNAL_NOTE', n.created_at, t.version, '{}'::jsonb, '{}'::jsonb, n.note_text
FROM ticket_internal_notes n JOIN support_tickets t ON t.ticket_id = n.ticket_id
ON CONFLICT (event_id) DO NOTHING;

COMMIT;
