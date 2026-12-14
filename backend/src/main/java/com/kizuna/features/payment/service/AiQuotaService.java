package com.kizuna.features.payment.service;

import com.kizuna.core.entity.User;
import com.kizuna.features.payment.dto.response.MembershipViews;

import java.time.LocalDate;
import java.util.UUID;

/**
 * FE-18: lượt AI mỗi ngày theo gói hội viên, làm mới lúc 00:00 giờ Việt Nam.
 * Gia sư: theo gói cao nhất còn hiệu lực của mình. Học viên: mức cao nhất trong gói của các gia sư đang dạy mình.
 * Tài khoản vận hành không giới hạn. Các tính năng AI gọi consumeOne trước khi gọi AI và refundOne khi AI không ra kết quả.
 */
public interface AiQuotaService {

    String MSG_UNAVAILABLE = "Chức năng AI chưa sẵn sàng. Vui lòng thử lại sau.";

    /** Lượt AI hôm nay của người dùng. Lỗi 503 khi DB chưa sẵn sàng (chưa chạy migration 043). */
    MembershipViews.AiQuotaView getQuota(User user);

    /**
     * Trừ 1 lượt (tham gia giao dịch đang mở nếu có). Trả ngày đã trừ để hoàn lượt đúng ngày;
     * null khi người dùng không giới hạn (không đếm lượt nên không có gì để hoàn).
     * Lỗi BusinessException: 403 khi không được dùng AI, 429 khi hết lượt, 503 khi DB chưa sẵn sàng.
     */
    LocalDate consumeOne(User user);

    /** Hoàn 1 lượt đã trừ ngày chargedDate. Gọi ngoài giao dịch chờ AI; lỗi chỉ ghi log. */
    void refundOne(UUID userId, LocalDate chargedDate);
}
