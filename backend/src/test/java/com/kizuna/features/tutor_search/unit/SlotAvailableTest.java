package com.kizuna.features.tutor_search.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-06 - TutorScheduleServiceImpl.isSlotAvailable(tutorId, dayOfWeek, start, end): giờ học nằm trọn trong ca rảnh đang bật.
 * Điều kiện "nằm trọn" do truy vấn isWithinActiveAvailability quyết định (repository là mock).
 */
class SlotAvailableTest extends AvailabilityUnitTestBase {

    @Test @DisplayName("UTCID01: Giờ học trong ca rảnh đang bật -> true; ngoài ca -> false")
    void utcid01_slotAvailable() {
        // Giờ học nằm trong ca rảnh đang bật -> true, truyền đúng gia sư, thứ và giờ
        {
            when(slots.isWithinActiveAvailability(TUTOR_ID, 2, LocalTime.of(18, 0), LocalTime.of(19, 30))).thenReturn(true);
            assertTrue(service.isSlotAvailable(TUTOR_ID, 2, LocalTime.of(18, 0), LocalTime.of(19, 30)));
        }
        // Giờ học ngoài ca rảnh -> false
        {
            when(slots.isWithinActiveAvailability(TUTOR_ID, 2, LocalTime.of(21, 0), LocalTime.of(22, 0))).thenReturn(false);
            assertFalse(service.isSlotAvailable(TUTOR_ID, 2, LocalTime.of(21, 0), LocalTime.of(22, 0)));
            verify(slots).isWithinActiveAvailability(TUTOR_ID, 2, LocalTime.of(21, 0), LocalTime.of(22, 0));
        }
    }
}
