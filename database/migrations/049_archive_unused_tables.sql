-- Rút database còn 71 bảng, bước 2/2: chuyển 14 bảng không còn dùng sang schema archive (không xóa dữ liệu).
-- CHỈ CHẠY KHI mọi máy và bản deploy đã dùng code mới, và đã chạy lại 048 ngay trước đó.
-- Quay lại: ALTER TABLE archive.<bảng> SET SCHEMA public; thêm lại minigame_sessions.folder_id (cột này đang rỗng).
BEGIN;
SET LOCAL lock_timeout = '10s';

LOCK TABLE staff_account_audit_events, system_setting_audit_events, payment_processing_logs, ticket_internal_notes
    IN ACCESS EXCLUSIVE MODE;

DO $$
DECLARE missing bigint;
BEGIN
    SELECT (SELECT count(*) FROM staff_account_audit_events o WHERE NOT EXISTS (SELECT 1 FROM system_audit_logs l WHERE l.log_id = o.event_id))
         + (SELECT count(*) FROM system_setting_audit_events o WHERE NOT EXISTS (SELECT 1 FROM system_audit_logs l WHERE l.log_id = o.event_id))
         + (SELECT count(*) FROM payment_processing_logs o WHERE NOT EXISTS (SELECT 1 FROM system_audit_logs l WHERE l.log_id = o.log_id))
         + (SELECT count(*) FROM ticket_internal_notes o WHERE NOT EXISTS (SELECT 1 FROM ticket_audit_events e WHERE e.event_id = o.note_id))
    INTO missing;
    IF missing > 0 THEN
        RAISE EXCEPTION 'Còn % dòng chưa chép. Có máy vẫn chạy code cũ? Chạy lại 048 rồi thử lại.', missing;
    END IF;
    IF EXISTS (SELECT 1 FROM minigame_sessions WHERE folder_id IS NOT NULL) THEN
        RAISE EXCEPTION 'minigame_sessions.folder_id đang có dữ liệu, dừng lại để kiểm tra.';
    END IF;
END $$;

ALTER TABLE minigame_sessions DROP COLUMN folder_id;

CREATE SCHEMA IF NOT EXISTS archive;
REVOKE ALL ON SCHEMA archive FROM PUBLIC;

ALTER TABLE kanji_practice_submissions     SET SCHEMA archive;
ALTER TABLE assignment_kanji_items         SET SCHEMA archive;
ALTER TABLE learning_progress_records      SET SCHEMA archive;
ALTER TABLE user_account_moderation_events SET SCHEMA archive;
ALTER TABLE kanji_folder_items             SET SCHEMA archive;
ALTER TABLE kanji_folders                  SET SCHEMA archive;
ALTER TABLE topic_vocabularies             SET SCHEMA archive;
ALTER TABLE topics                         SET SCHEMA archive;
ALTER TABLE vocabulary_kanjis              SET SCHEMA archive;
ALTER TABLE kanjis                         SET SCHEMA archive;
ALTER TABLE ticket_internal_notes          SET SCHEMA archive;
ALTER TABLE payment_processing_logs        SET SCHEMA archive;
ALTER TABLE staff_account_audit_events     SET SCHEMA archive;
ALTER TABLE system_setting_audit_events    SET SCHEMA archive;

COMMIT;
