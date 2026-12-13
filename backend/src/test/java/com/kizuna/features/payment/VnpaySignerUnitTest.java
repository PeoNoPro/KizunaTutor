package com.kizuna.features.payment;

import com.kizuna.features.payment.service.VnpaySigner;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Report 5.1 – Unit test theo từng hàm của VnpaySigner (ký và kiểm chữ ký HMAC-SHA512 của VNPay). */
class VnpaySignerUnitTest {


    final VnpaySigner signer = new VnpaySigner(PaymentTestData.properties(PaymentTestData.SECRET));

    static String hmac(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(PaymentTestData.SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    }

    static Map<String, String> params() {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("vnp_TxnRef", "abc");
        p.put("vnp_Amount", "19900000");
        p.put("vnp_OrderInfo", "Thanh toan goi");
        return p;
    }

    Map<String, String> signed() {
        Map<String, String> p = params();
        p.put(VnpaySigner.SECURE_HASH, signer.hmacSha512(signer.hashData(p)));
        return p;
    }

    @Nested
    class Verify {

        @Test
        void valid() {
            assertTrue(signer.verify(signed()));
        }

        @Test
        void upperCase() {
            Map<String, String> p = signed();
            p.put(VnpaySigner.SECURE_HASH, p.get(VnpaySigner.SECURE_HASH).toUpperCase());
            p.put(VnpaySigner.SECURE_HASH_TYPE, "HmacSHA512");
            assertTrue(signer.verify(p));
        }

        @Test
        void emptyValueIgnored() {
            Map<String, String> p = signed();
            p.put("vnp_BankCode", "");
            assertTrue(signer.verify(p));
        }

        @Test
        void tampered() {
            Map<String, String> p = signed();
            p.put("vnp_Amount", "1");
            assertFalse(signer.verify(p));
        }

        @Test
        void missingHash() {
            assertFalse(signer.verify(params()));
            assertFalse(signer.verify(null));
        }

        @Test
        void notConfigured() {
            assertFalse(new VnpaySigner(PaymentTestData.properties("")).verify(signed()));
        }
    }

    @Nested
    class SignedQuery {

        @Test
        void sorted() {
            String q = signer.signedQuery(params());
            assertTrue(q.startsWith("vnp_Amount=19900000&vnp_OrderInfo=Thanh+toan+goi&vnp_TxnRef=abc&vnp_SecureHash="));
        }

        @Test
        void hash() throws Exception {
            String q = signer.signedQuery(params());
            assertTrue(q.endsWith("vnp_SecureHash=" + hmac("vnp_Amount=19900000&vnp_OrderInfo=Thanh+toan+goi&vnp_TxnRef=abc")));
        }

        @Test
        void roundTrip() {
            Map<String, String> back = new LinkedHashMap<>();
            for (String pair : signer.signedQuery(params()).split("&")) {
                String[] kv = pair.split("=", 2);
                back.put(kv[0], java.net.URLDecoder.decode(kv[1], StandardCharsets.US_ASCII));
            }
            assertTrue(signer.verify(back));
        }

        @Test
        void emptySkipped() {
            Map<String, String> p = params();
            p.put("vnp_BankCode", "");
            assertFalse(signer.signedQuery(p).contains("vnp_BankCode"));
        }

        @Test
        void oldHashIgnored() {
            Map<String, String> p = params();
            p.put(VnpaySigner.SECURE_HASH, "old");
            String q = signer.signedQuery(p);
            assertEquals(1, q.split("vnp_SecureHash=").length - 1);
            assertFalse(q.contains("=old"));
        }
    }
}
