package com.kizuna.features.tutor_search.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit test FE-05 - TutorSearchServiceImpl.getAvailableLocations(): danh sách tỉnh / thành cho bộ lọc và hồ sơ gia sư.
 */
class AvailableLocationsTest extends TutorSearchUnitTestBase {

    @Test @DisplayName("UTCID01: Trả đủ 34 tỉnh / thành, không trùng, có Hà Nội và TP. Hồ Chí Minh")
    void utcid01_allProvinces() {
        List<String> locations = service.getAvailableLocations();
        assertEquals(34, locations.size());
        assertEquals(34, new HashSet<>(locations).size());
        assertTrue(locations.containsAll(List.of("Hà Nội", "TP. Hồ Chí Minh")));
    }
}
