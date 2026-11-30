package com.kizuna.features.booking;

import com.kizuna.features.tutor_post.entity.PostPriceItem;
import com.kizuna.features.tutor_post.entity.TutorPost;
import com.kizuna.features.tutor_post.repository.TutorPostRepository;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Bài đăng giả cho test dựng ConnectionRequestServiceImpl bằng tay: gia sư dạy JLPT N3, mỗi buổi 90 phút. */
final class TestTutorPosts {
    static final String SUBJECT = "JLPT_N3";

    private TestTutorPosts() {
    }

    static void attachN3(Object connectionService) {
        TutorPostRepository posts = mock(TutorPostRepository.class);
        lenient().when(posts.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(any(), any()))
                .thenReturn(Optional.of(TutorPost.builder()
                        .priceItems(List.of(new PostPriceItem(SUBJECT, BigDecimal.valueOf(200_000), 90, BigDecimal.valueOf(300_000))))
                        .build()));
        ReflectionTestUtils.setField(connectionService, "tutorPostRepository", posts);
    }
}
