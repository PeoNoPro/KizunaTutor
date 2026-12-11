package com.kizuna.features.payment;

import com.kizuna.features.payment.service.PaymentMessages;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Cụm tên gói trong câu thông báo không bị lặp chữ "Gói Gói". */
class PaymentMessagesTest {

    @Test
    void planNameStartingWithGoiIsNotPrefixedAgain() {
        assertEquals("Gói 1 tháng", PaymentMessages.planPhrase("Gói 1 tháng", true));
        assertEquals("Gói 1 tháng", PaymentMessages.planPhrase("Gói 1 tháng", false));
        assertEquals("Thanh toán thành công. Gói 6 tháng có hiệu lực đến 09/07/2027.",
                String.format(PaymentMessages.MSG31_SUCCESS, PaymentMessages.planPhrase("Gói 6 tháng", true), "09/07/2027"));
    }

    @Test
    void otherPlanNamesGetTheWordGoi() {
        assertEquals("Gói Tiêu Chuẩn", PaymentMessages.planPhrase("Tiêu Chuẩn", true));
        assertEquals("gói Tiêu Chuẩn", PaymentMessages.planPhrase(" Tiêu Chuẩn ", false));
        assertEquals("gói hội viên", PaymentMessages.planPhrase(null, false));
    }
}
