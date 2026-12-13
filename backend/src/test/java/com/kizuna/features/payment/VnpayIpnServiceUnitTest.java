package com.kizuna.features.payment;

import com.kizuna.features.payment.repository.PaymentTransactionRepository;
import com.kizuna.features.payment.service.*;
import com.kizuna.features.payment.service.PaymentResultProcessor.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của VnpayIpnService (IPN từ VNPay). */
class VnpayIpnServiceUnitTest {


    VnpaySigner signer;
    PaymentResultProcessor processor;
    PaymentTransactionRepository transactionRepository;
    PaymentAudit audit;
    VnpayIpnService service;
    final UUID txId = UUID.randomUUID();
    Map<String, String> params;

    @BeforeEach
    void setUp() {
        signer = mock(VnpaySigner.class);
        processor = mock(PaymentResultProcessor.class);
        transactionRepository = mock(PaymentTransactionRepository.class);
        audit = mock(PaymentAudit.class);
        service = new VnpayIpnService(signer, processor, transactionRepository, audit);
        params = Map.of("vnp_TxnRef", txId.toString().replace("-", ""), "vnp_ResponseCode", "00",
                "vnp_TransactionStatus", "00", "vnp_Amount", "19900000", "vnp_TransactionNo", "14123456");
        when(transactionRepository.existsById(txId)).thenReturn(true);
        when(signer.verify(any())).thenReturn(true);
    }

    VnpayIpnService.IpnReply processed(Outcome outcome) {
        when(processor.process(any())).thenReturn(outcome);
        return service.handle(params);
    }

    @Nested
    class Handle {

        @Test
        void activated() {
            VnpayIpnService.IpnReply r = processed(Outcome.ACTIVATED);
            assertEquals("00", r.RspCode());
            verify(audit).log(eq(txId), eq(PaymentLogWriter.TYPE_IPN), eq(params), argThat(m -> "ACTIVATED".equals(((Map<?, ?>) m).get("outcome"))), eq(200));
        }

        @Test
        void failed() {
            assertEquals("00", processed(Outcome.FAILED).RspCode());
        }

        @Test
        void alreadyProcessed() {
            VnpayIpnService.IpnReply r = processed(Outcome.ALREADY_PROCESSED);
            assertEquals("02", r.RspCode());
            assertEquals("Order already confirmed", r.Message());
        }

        @Test
        void amountMismatch() {
            assertEquals("04", processed(Outcome.AMOUNT_MISMATCH).RspCode());
        }

        @Test
        void notFound() {
            when(transactionRepository.existsById(txId)).thenReturn(false);
            assertEquals("01", processed(Outcome.NOT_FOUND).RspCode());
            verifyNoInteractions(audit);
        }

        @Test
        void badSignature() {
            when(signer.verify(any())).thenReturn(false);
            assertEquals("97", service.handle(params).RspCode());
            verifyNoInteractions(processor);
            verify(audit).log(eq(txId), eq(PaymentLogWriter.TYPE_IPN), any(), argThat(m -> "INVALID_SIGNATURE".equals(((Map<?, ?>) m).get("outcome"))), eq(200));
        }

        @Test
        void error() {
            when(processor.process(any())).thenThrow(new IllegalStateException("DB"));
            assertEquals("99", service.handle(params).RspCode());
        }
    }
}
