-- Kết nối trực tiếp "Đã kết thúc": khóa học của kết nối đã học xong thì kết nối đóng (COMPLETED),
-- không còn "Đã kết nối" + nút "Tạo lớp học" mãi; học tiếp thì học viên gửi yêu cầu kết nối mới.
-- Chạy từng câu (không bọc BEGIN): giá trị enum mới phải commit trước khi dùng.

ALTER TYPE connection_request_status_enum ADD VALUE IF NOT EXISTS 'COMPLETED';

-- Đóng các kết nối đang treo: đã có khóa học hoàn thành tạo sau lúc đồng ý và hai bên không còn lớp đang mở
-- (cùng điều kiện với LearningSpaceRepository.completeConnectionsOf).
UPDATE connection_requests cr SET status = 'COMPLETED'
WHERE cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
  AND EXISTS (SELECT 1 FROM learning_spaces ld
              WHERE ld.status = 'COMPLETED'
                AND ld.tutor_id = cr.tutor_id AND ld.learner_id = cr.learner_id
                AND ld.created_at >= COALESCE(cr.responded_at, cr.created_at))
  AND NOT EXISTS (SELECT 1 FROM learning_spaces lo
                  WHERE lo.tutor_id = cr.tutor_id AND lo.learner_id = cr.learner_id
                    AND lo.status IN ('ACTIVE', 'PAUSED', 'PENDING_CONFIRM'));
