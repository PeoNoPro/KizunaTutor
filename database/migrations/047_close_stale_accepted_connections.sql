-- Mỗi cặp học viên - gia sư chỉ có MỘT kết nối trực tiếp đang hiệu lực.
-- Trước đây: lớp của kết nối bị đóng → học viên gửi yêu cầu mới được, nhưng kết nối cũ vẫn "Đã kết nối" mãi
-- (hai thẻ "Đã kết nối" cho một cặp; gia sư từ chối yêu cầu mới vẫn tạo lớp được nhờ kết nối cũ).
-- Từ nay backend tự chuyển kết nối cũ sang "Đã kết thúc" khi học viên gửi yêu cầu mới / gia sư đồng ý yêu cầu mới
-- (ConnectionRequestRepository.completeOtherAcceptedOfPair). Migration này dọn dữ liệu đã có theo cùng luật:
-- kết nối "Đã kết nối" mà sau lúc đồng ý học viên đã gửi yêu cầu khác tới cùng gia sư → "Đã kết thúc".
-- Cần migration 046 (giá trị enum COMPLETED).

UPDATE connection_requests cr SET status = 'COMPLETED'
WHERE cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
  AND EXISTS (SELECT 1 FROM connection_requests n
              WHERE n.learner_id = cr.learner_id AND n.tutor_id = cr.tutor_id
                AND n.request_type = 'DIRECT' AND n.request_id <> cr.request_id
                AND n.created_at > COALESCE(cr.responded_at, cr.created_at));
