package com.kizuna.features.payment;

import com.kizuna.features.payment.config.VnpayProperties;

/** Dữ liệu dùng chung cho test thanh toán: cấu hình VNPay giả (không gọi cổng thật). */
final class PaymentTestData {

    static final String SECRET = "TESTSECRETKEY0123456789ABCDEFGHIJ";

    private PaymentTestData() {
    }

    static VnpayProperties properties(String secret) {
        return properties(secret, "https://api.test/querydr");
    }

    static VnpayProperties properties(String secret, String apiUrl) {
        return new VnpayProperties("TESTCODE", secret, "https://pay.test/vpcpay.html", apiUrl,
                "http://localhost:3000/tutor/membership/result", 15, 10);
    }
}
