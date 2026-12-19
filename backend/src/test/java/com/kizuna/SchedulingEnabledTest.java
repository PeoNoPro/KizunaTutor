package com.kizuna;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.EnableScheduling;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SchedulingEnabledTest {

    @Test
    void scheduledJobsAreEnabled() {
        assertTrue(KizunaBackendApplication.class.isAnnotationPresent(EnableScheduling.class));
    }
}
