package com.kizuna.features.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.kizuna.features.verification.dto.request.UpdateVerificationProfileRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Số năm kinh nghiệm lẻ (2.5) bị từ chối thay vì bị Jackson cắt thành 2. */
class ExperienceYearsJsonTest {

    final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<String> messages(UpdateVerificationProfileRequest req) {
        return validator.validate(req).stream().map(ConstraintViolation::getMessage).collect(Collectors.toSet());
    }

    @Test
    void fractionalOrTextExperienceYearsIsRejectedNotTruncated() throws Exception {
        for (String bad : new String[]{"2.5", "\"3\"", "true"}) {
            var req = json.readValue("{\"experienceYears\":" + bad + "}", UpdateVerificationProfileRequest.class);
            assertNotEquals(2, req.getExperienceYears(), bad);
            assertTrue(messages(req).contains("Số năm kinh nghiệm phải là số nguyên từ 0 đến 60."), bad);
        }
    }

    @Test
    void wholeNumberAndNullStillWork() throws Exception {
        var ok = json.readValue("{\"experienceYears\":3}", UpdateVerificationProfileRequest.class);
        assertEquals(3, ok.getExperienceYears());
        assertTrue(messages(ok).isEmpty());
        assertNull(json.readValue("{\"experienceYears\":null}", UpdateVerificationProfileRequest.class).getExperienceYears());
    }
}
