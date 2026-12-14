package com.kizuna.features.classroom.unit;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.features.classroom.dto.TutorReviewsResponse;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.impl.ClassroomServiceImpl;
import com.kizuna.features.classroom.util.CurrentActor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit test - ClassroomServiceImpl.myReviews(actor): gia sư xem đánh giá học viên dành cho mình.
 */
class TutorReviewsTest {

    private static final Instant AT = Instant.parse("2026-12-12T10:00:00Z");

    private final LearningSpaceRepository spaces = mock(LearningSpaceRepository.class);
    // myReviews chỉ dùng LearningSpaceRepository
    private final ClassroomServiceImpl service = new ClassroomServiceImpl(spaces, null, null, null, null, null);
    private final User user = User.builder().userId(UUID.randomUUID()).build();
    private final Tutor tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user).build();

    private static Object[] row(String name, String rating, String comment) {
        return new Object[]{name, "/avatar.png", "Lớp N3", new BigDecimal(rating), comment, AT};
    }

    private TutorReviewsResponse reviews(Object[]... rows) {
        when(spaces.findReviewsOfTutor(tutor.getTutorId())).thenReturn(List.of(rows));
        return service.myReviews(new CurrentActor(user, tutor, null));
    }

    @Test @DisplayName("UTCID01: Có đánh giá -> trả đủ thông tin, giữ thứ tự mới nhất trước của truy vấn")
    void utcid01_items() {
        var r = reviews(row("Hoc Vien A", "5", "Dạy dễ hiểu"), row("Hoc Vien B", "4", null));
        assertEquals(2, r.totalReviews());
        assertEquals(new BigDecimal("4.5"), r.avgRating());
        assertEquals(new TutorReviewsResponse.Item("Hoc Vien A", "/avatar.png", "Lớp N3", new BigDecimal("5"), "Dạy dễ hiểu", AT),
                r.items().get(0));
        assertEquals("Hoc Vien B", r.items().get(1).learnerName());
        assertNull(r.items().get(1).comment());
    }

    @Test @DisplayName("UTCID02: Điểm trung bình lẻ (5, 5, 4 = 4,67) -> làm tròn 1 chữ số: 4.7")
    void utcid02_roundsAverage() {
        assertEquals(new BigDecimal("4.7"), reviews(row("A", "5", null), row("B", "5", null), row("C", "4", null)).avgRating());
    }

    @Test @DisplayName("UTCID03: Chưa có đánh giá -> điểm trung bình null, tổng 0, danh sách rỗng (không chia cho 0)")
    void utcid03_empty() {
        var r = reviews();
        assertNull(r.avgRating());
        assertEquals(0, r.totalReviews());
        assertTrue(r.items().isEmpty());
    }

    @Test @DisplayName("UTCID04: Học viên gọi -> 403 'Chức năng này chỉ dành cho gia sư.'")
    void utcid04_learnerForbidden() {
        Learner learner = Learner.builder().learnerId(UUID.randomUUID()).user(user).build();
        var ex = assertThrows(ClassroomException.class, () -> service.myReviews(new CurrentActor(user, null, learner)));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("Chức năng này chỉ dành cho gia sư.", ex.getMessage());
        verifyNoInteractions(spaces);
    }
}
