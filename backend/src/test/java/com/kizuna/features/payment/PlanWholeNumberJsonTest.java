package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.kizuna.features.payment.dto.request.MembershipRequests;
import com.kizuna.features.payment.dto.request.StrictWholeNumber;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Số tháng và giá gói lẻ bị từ chối thay vì bị Jackson cắt thành số nguyên. */
class PlanWholeNumberJsonTest {

    final ObjectMapper json = new ObjectMapper().registerModule(new Jdk8Module());
    final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private <T> Set<String> messages(T bean) {
        return validator.validate(bean).stream().map(ConstraintViolation::getMessage).collect(Collectors.toSet());
    }

    @Test
    void fractionalPlanMonthsIsRejectedNotTruncated() throws Exception {
        var req = json.readValue("{\"planName\":\"A\",\"durationMonths\":2.5,\"price\":300000}", MembershipRequests.CreatePlanRequest.class);
        assertTrue(messages(req).contains("Số tháng phải là số nguyên từ 1 đến 36."));
        var ok = json.readValue("{\"planName\":\"A\",\"durationMonths\":2,\"price\":300000}", MembershipRequests.CreatePlanRequest.class);
        assertEquals(2, ok.durationMonths());
        assertEquals(300000L, ok.price());
    }

    @Test
    void fractionalPlanPriceBecomesOutOfRangeInsteadOfTruncated() throws Exception {
        var create = json.readValue("{\"planName\":\"A\",\"durationMonths\":2,\"price\":199000.5}", MembershipRequests.CreatePlanRequest.class);
        var update = json.readValue("{\"planName\":\"A\",\"price\":199000.5}", MembershipRequests.UpdatePlanRequest.class);
        assertEquals(StrictWholeNumber.INVALID, create.price()); // service báo MSG36 "Giá gói phải từ 10.000 đ…"
        assertEquals(StrictWholeNumber.INVALID, update.price());
        assertEquals(1490000L, json.readValue("{\"planName\":\"A\",\"price\":1490000}", MembershipRequests.UpdatePlanRequest.class).price());
    }
}
