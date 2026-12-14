package com.kizuna.features.classroom.unit;

import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.impl.LearnerClassMembershipServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * Unit test - LearnerClassMembershipServiceImpl.countOpenClasses(learnerUserId): số lớp đang học, dùng để mở khóa công cụ học.
 */
class OpenClassCountTest {

    private final LearningSpaceRepository spaces = mock(LearningSpaceRepository.class);
    private final LearnerClassMembershipServiceImpl service = new LearnerClassMembershipServiceImpl(spaces);
    private final UUID userId = UUID.randomUUID();

    @Test @DisplayName("UTCID01: Học viên có 2 lớp đang học -> 2, chỉ đếm trạng thái ACTIVE")
    void utcid01_countsActiveOnly() {
        when(spaces.countByLearner_User_UserIdAndStatusIn(userId, Set.of(LearningSpaceStatus.ACTIVE))).thenReturn(2L);
        assertEquals(2, service.countOpenClasses(userId));
    }

    @Test @DisplayName("UTCID02: Học viên không có lớp đang học -> 0")
    void utcid02_none() {
        assertEquals(0, service.countOpenClasses(userId));
        verify(spaces).countByLearner_User_UserIdAndStatusIn(userId, Set.of(LearningSpaceStatus.ACTIVE));
    }

    @Test @DisplayName("UTCID03: Không có mã người dùng (null) -> 0, không truy vấn DB")
    void utcid03_nullUser() {
        assertEquals(0, service.countOpenClasses(null));
        verifyNoInteractions(spaces);
    }
}
