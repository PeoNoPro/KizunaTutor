package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.features.payment.service.PaymentLogWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Nhật ký VNPay ghi vào system_audit_logs: đúng loại, đúng giao dịch, không lộ chữ ký. */
class PaymentLogWriterTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PaymentLogWriter writer = new PaymentLogWriter(jdbc, new ObjectMapper());
    private final UUID transactionId = UUID.randomUUID();

    @Test
    void writesMaskedRequestAndResponse() throws Exception {
        String hash = "abcdef0123456789";
        writer.write(transactionId, PaymentLogWriter.TYPE_IPN,
                Map.of("vnp_TxnRef", "T1", "vnp_SecureHash", hash), Map.of("RspCode", "00"), 200);

        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(contains("INSERT INTO system_audit_logs"), eq("VNPAY_IPN"), eq(transactionId), details.capture());
        assertFalse(details.getValue().contains(hash));
        JsonNode json = new ObjectMapper().readTree(details.getValue());
        assertEquals("T1", json.at("/request/vnp_TxnRef").asText());
        assertEquals("00", json.at("/response/RspCode").asText());
        assertEquals(200, json.get("httpStatus").asInt());
    }

    @Test
    void databaseErrorDoesNotReachPaymentFlow() {
        when(jdbc.update(anyString(), any(), any(), any())).thenThrow(new IllegalStateException("db"));
        assertDoesNotThrow(() -> writer.write(transactionId, PaymentLogWriter.TYPE_RETURN, Map.of(), null, null));
    }
}
