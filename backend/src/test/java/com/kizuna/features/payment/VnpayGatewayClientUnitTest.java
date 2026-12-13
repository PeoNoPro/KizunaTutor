package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.features.payment.config.VnpayProperties;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.entity.PaymentTransaction;
import com.kizuna.features.payment.entity.PaymentTransactionStatus;
import com.kizuna.features.payment.service.VnpayGatewayClient;
import com.kizuna.features.payment.service.VnpaySigner;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Report 5.1 – Unit test theo từng hàm của VnpayGatewayClient (đường dẫn thanh toán và tra cứu querydr của VNPay). */
class VnpayGatewayClientUnitTest {


    final ObjectMapper mapper = new ObjectMapper();
    HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    static PaymentTransaction tx() {
        return PaymentTransaction.builder().transactionId(UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e"))
                .user(User.builder().userId(UUID.randomUUID()).build())
                .plan(MembershipPlan.builder().planId(UUID.randomUUID()).planName("Gói 1 tháng").build())
                .amount(new BigDecimal("199000.00")).status(PaymentTransactionStatus.PENDING)
                .transactionTime(OffsetDateTime.of(2026, 12, 13, 3, 0, 0, 0, ZoneOffset.UTC)).build();
    }

    VnpayGatewayClient client(VnpayProperties p) {
        return new VnpayGatewayClient(p, new VnpaySigner(p), mapper);
    }

    VnpayGatewayClient client() {
        return client(PaymentTestData.properties(PaymentTestData.SECRET));
    }

    /** Máy chủ giả trả JSON querydr; signed = có ký đúng bằng khóa test hay không. */
    VnpayGatewayClient clientWithServer(int status, String body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/querydr", ex -> {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
        return client(PaymentTestData.properties(PaymentTestData.SECRET, "http://127.0.0.1:" + server.getAddress().getPort() + "/querydr"));
    }

    String queryReply(String code, String txStatus, boolean sign) throws Exception {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("vnp_ResponseId", "r1");
        d.put("vnp_Command", "querydr");
        d.put("vnp_ResponseCode", code);
        d.put("vnp_Message", "OK");
        d.put("vnp_TmnCode", "TESTCODE");
        d.put("vnp_TxnRef", tx().getTxnRef());
        d.put("vnp_Amount", "19900000");
        d.put("vnp_BankCode", "NCB");
        d.put("vnp_PayDate", "20261213100500");
        d.put("vnp_TransactionNo", "14123456");
        d.put("vnp_TransactionType", "01");
        d.put("vnp_TransactionStatus", txStatus);
        d.put("vnp_OrderInfo", "Tra cuu");
        d.put("vnp_PromotionCode", "");
        d.put("vnp_PromotionAmount", "");
        String data = String.join("|", d.values());
        d.put("vnp_SecureHash", sign ? new VnpaySigner(PaymentTestData.properties(PaymentTestData.SECRET)).hmacSha512(data) : "sai");
        return mapper.writeValueAsString(d);
    }

    @Nested
    class PaymentParams {

        @Test
        void basic() {
            Map<String, String> p = client().paymentParams(tx(), "1.2.3.4");
            assertEquals("19900000", p.get("vnp_Amount"));
            assertEquals("VND", p.get("vnp_CurrCode"));
            assertEquals("pay", p.get("vnp_Command"));
            assertEquals("0f8fad5bd9cb469fa16570867728950e", p.get("vnp_TxnRef"));
        }

        @Test
        void times() {
            Map<String, String> p = client().paymentParams(tx(), null);
            assertEquals("20261213100000", p.get("vnp_CreateDate"));
            assertEquals("20261213101500", p.get("vnp_ExpireDate"));
        }

        @Test
        void returnUrl() {
            Map<String, String> p = client().paymentParams(tx(), null);
            assertEquals("http://localhost:3000/tutor/membership/result", p.get("vnp_ReturnUrl"));
            assertEquals("TESTCODE", p.get("vnp_TmnCode"));
        }

        @Test
        void ip() {
            assertEquals("5.6.7.8", client().paymentParams(tx(), "5.6.7.8, 10.0.0.1").get("vnp_IpAddr"));
            assertEquals("127.0.0.1", client().paymentParams(tx(), "::1").get("vnp_IpAddr"));
            assertEquals("127.0.0.1", client().paymentParams(tx(), null).get("vnp_IpAddr"));
        }

        @Test
        void fractionalAmount() {
            PaymentTransaction t = tx();
            t.setAmount(new BigDecimal("199000.50"));
            assertThrows(ArithmeticException.class, () -> client().paymentParams(t, null));
        }
    }

    @Nested
    class BuildPaymentUrl {

        @Test
        void prefix() {
            assertTrue(client().buildPaymentUrl(client().paymentParams(tx(), null)).startsWith("https://pay.test/vpcpay.html?"));
        }

        @Test
        void signed() {
            assertTrue(client().buildPaymentUrl(client().paymentParams(tx(), null)).contains("&vnp_SecureHash="));
        }

        @Test
        void verifiable() {
            String url = client().buildPaymentUrl(client().paymentParams(tx(), null));
            Map<String, String> back = new LinkedHashMap<>();
            for (String pair : url.substring(url.indexOf('?') + 1).split("&")) {
                String[] kv = pair.split("=", 2);
                back.put(kv[0], java.net.URLDecoder.decode(kv[1], StandardCharsets.US_ASCII));
            }
            assertTrue(new VnpaySigner(PaymentTestData.properties(PaymentTestData.SECRET)).verify(back));
        }

        @Test
        void empty() {
            assertTrue(client().buildPaymentUrl(new LinkedHashMap<>()).startsWith("https://pay.test/vpcpay.html?&vnp_SecureHash="));
        }

        @Test
        void notConfigured() {
            assertThrows(ServiceUnavailableException.class, () -> client(PaymentTestData.properties("")).buildPaymentUrl(Map.of()));
        }
    }

    @Nested
    class QueryTransaction {

        @Test
        void paid() throws Exception {
            VnpayGatewayClient.QueryOutcome o = clientWithServer(200, queryReply("00", "00", true)).queryTransaction(tx(), null);
            assertTrue(o.verified());
            assertTrue(o.result().isSuccess());
            assertEquals(19_900_000L, o.result().amountTimes100());
            assertEquals("14123456", o.result().transactionNo());
        }

        @Test
        void pending() throws Exception {
            assertTrue(clientWithServer(200, queryReply("00", "01", true)).queryTransaction(tx(), null).result().isStillPending());
        }

        @Test
        void requestBody() throws Exception {
            VnpayGatewayClient.QueryOutcome o = clientWithServer(200, queryReply("00", "00", true)).queryTransaction(tx(), null);
            assertEquals("querydr", o.requestBody().get("vnp_Command"));
            assertNotNull(o.requestBody().get("vnp_SecureHash"));
        }

        @Test
        void badSignature() throws Exception {
            assertFalse(clientWithServer(200, queryReply("00", "00", false)).queryTransaction(tx(), null).verified());
        }

        @Test
        void notJson() throws Exception {
            VnpayGatewayClient.QueryOutcome o = clientWithServer(500, "<html>error</html>").queryTransaction(tx(), null);
            assertFalse(o.verified());
            assertEquals(500, o.httpStatus());
            assertNull(o.result());
        }

        @Test
        void unreachable() throws Exception {
            HttpServer tmp = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            int port = tmp.getAddress().getPort();
            tmp.stop(0);
            VnpayGatewayClient c = client(PaymentTestData.properties(PaymentTestData.SECRET, "http://127.0.0.1:" + port + "/querydr"));
            assertThrows(ServiceUnavailableException.class, () -> c.queryTransaction(tx(), null));
        }
    }
}
