package com.kizuna.features.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ghi nhật ký xử lý thanh toán (FR-011, UC-98) vào system_audit_logs trong transaction riêng, nên lỗi ghi log không ảnh hưởng nghiệp vụ.
 * target_id = mã giao dịch; details = {request, response, httpStatus}. Hệ thống ghi nên actor_user_id để trống.
 * Không bao giờ ghi khóa bí mật; vnp_SecureHash chỉ giữ 8 ký tự đầu.
 */
@Slf4j
@Component
public class PaymentLogWriter {

    public static final String TYPE_CREATE = "VNPAY_CREATE";
    public static final String TYPE_IPN = "VNPAY_IPN";
    public static final String TYPE_RETURN = "VNPAY_RETURN";
    public static final String TYPE_QUERY = "VNPAY_QUERY";

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public PaymentLogWriter(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(UUID transactionId, String type, Map<String, ?> request, Object response, Integer httpStatus) {
        try {
            Map<String, Object> masked = new LinkedHashMap<>();
            if (request != null) {
                request.forEach((key, value) -> masked.put(key, mask(key, value)));
            }
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("request", masked);
            details.put("response", response);
            details.put("httpStatus", httpStatus);
            jdbc.update("INSERT INTO system_audit_logs (action_type, target_entity, target_id, details) "
                            + "VALUES (?, 'payment_transactions', ?, ?::jsonb)",
                    type, transactionId, objectMapper.writeValueAsString(details));
        } catch (Exception e) {
            log.warn("Không ghi được nhật ký thanh toán {} cho giao dịch {}: {}", type, transactionId, e.getMessage());
        }
    }

    private static Object mask(String key, Object value) {
        if (value == null) {
            return null;
        }
        if (VnpaySigner.SECURE_HASH.equals(key)) {
            String text = String.valueOf(value);
            return text.length() <= 8 ? "***" : text.substring(0, 8) + "…";
        }
        return value;
    }
}
