package com.kizuna.features.tutor_post;

import com.kizuna.core.repository.TutorRepository;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.features.payment.service.TutorMembershipService;
import com.kizuna.features.tutor_post.dto.TutorPostDtos.ReviewSummaryView;
import com.kizuna.features.tutor_post.entity.TutorPostStatus;
import com.kizuna.features.tutor_post.repository.TutorPostRepository;
import com.kizuna.features.tutor_post.service.TutorPostService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * REQ-28 (UC-31): số bài đăng giới thiệu theo trạng thái trên trang tổng quan của cán bộ học vụ.
 */
class TutorPostSummaryTest {

    TutorPostRepository postRepository = mock(TutorPostRepository.class);
    TutorPostService service = new TutorPostService(postRepository, mock(TutorRepository.class),
            mock(TutorMembershipService.class), mock(UserRepository.class));

    static TutorPostRepository.StatusCount row(TutorPostStatus status, long total) {
        return new TutorPostRepository.StatusCount() {
            public TutorPostStatus getStatus() { return status; }
            public Long getTotal() { return total; }
        };
    }

    @Test
    void summaryCountsPostsByReviewStatus() {
        when(postRepository.countGroupByStatus()).thenReturn(List.of(
                row(TutorPostStatus.PENDING_REVIEW, 7), row(TutorPostStatus.NEEDS_REVISION, 2),
                row(TutorPostStatus.PUBLISHED, 15), row(TutorPostStatus.REJECTED, 1)));

        ReviewSummaryView summary = service.summary();

        assertEquals(7, summary.pendingCount());
        assertEquals(2, summary.needsInfoCount());
        assertEquals(15, summary.approvedCount());
        assertEquals(1, summary.rejectedCount());
    }

    @Test
    void noPostShowsAllCountsAsZero() {
        ReviewSummaryView summary = service.summary();

        assertEquals(0, summary.pendingCount());
        assertEquals(0, summary.needsInfoCount());
        assertEquals(0, summary.approvedCount());
        assertEquals(0, summary.rejectedCount());
        // Một câu truy vấn cho mọi trạng thái (mỗi câu là một lượt đi về cơ sở dữ liệu)
        verify(postRepository, times(1)).countGroupByStatus();
    }

    @Test
    void statusWithoutPostsIsZeroWhileOthersAreCounted() {
        when(postRepository.countGroupByStatus()).thenReturn(List.of(row(TutorPostStatus.PENDING_REVIEW, 3)));

        ReviewSummaryView summary = service.summary();

        assertEquals(3, summary.pendingCount());
        assertEquals(0, summary.approvedCount());
    }
}
