package com.kizuna.features.tutor_post;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.core.repository.TutorRepository;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.features.payment.service.TutorMembershipService;
import com.kizuna.features.tutor_post.dto.TutorPostDtos.*;
import com.kizuna.features.tutor_post.entity.TutorPost;
import com.kizuna.features.tutor_post.entity.TutorPostStatus;
import com.kizuna.features.tutor_post.repository.TutorPostRepository;
import com.kizuna.features.tutor_post.service.TutorPostMailService;
import com.kizuna.features.tutor_post.service.TutorPostService;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của TutorPostService (FE-05 bài đăng gia sư, FE-16). */
class TutorPostServiceUnitTest {


    TutorPostRepository postRepository;
    TutorRepository tutorRepository;
    TutorMembershipService membershipService;
    UserRepository userRepository;
    TutorPostMailService mail;
    TutorPostService service;
    User user;
    User officer;
    Tutor tutor;

    @BeforeEach
    void setUp() {
        postRepository = mock(TutorPostRepository.class);
        tutorRepository = mock(TutorRepository.class);
        membershipService = mock(TutorMembershipService.class);
        userRepository = mock(UserRepository.class);
        mail = mock(TutorPostMailService.class);
        service = new TutorPostService(postRepository, tutorRepository, membershipService, userRepository);
        ReflectionTestUtils.setField(service, "mailService", mail);
        user = User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư A").build();
        officer = User.builder().userId(UUID.randomUUID()).fullName("Cán bộ B").build();
        tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user).highestJlptLevel("N2")
                .verificationStatus(TutorVerificationStatus.APPROVED).build();
        when(tutorRepository.findByUser_UserId(user.getUserId())).thenReturn(Optional.of(tutor));
        when(membershipService.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(true);
        when(membershipService.activeMembershipEndDate(eq(tutor.getTutorId()), any())).thenReturn(Optional.of(LocalDate.now().plusDays(30)));
        when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(Optional.empty());
        when(postRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(any(), any())).thenReturn(Optional.empty());
        when(userRepository.getReferenceById(officer.getUserId())).thenReturn(officer);
        when(postRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(postRepository.search(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
    }

    static SubmitPostRequest request(String title, String description, String format, List<PriceItemRequest> prices) {
        return new SubmitPostRequest(title, description, "JLPT N3, Kaiwa", format, prices);
    }

    static SubmitPostRequest valid() {
        return request("Luyện thi JLPT N3 cấp tốc", "Giới thiệu ".repeat(10), "online",
                List.of(new PriceItemRequest("JLPT_N3", 90, new BigDecimal("250000"))));
    }

    TutorPost post(TutorPostStatus status) {
        return TutorPost.builder().postId(UUID.randomUUID()).tutor(tutor).status(status)
                .title("Luyện thi JLPT N3 cấp tốc").content("Giới thiệu ".repeat(10))
                .specialties("JLPT N3").teachingFormat("ONLINE").hourlyRate(new BigDecimal("250000")).build();
    }

    void latest(TutorPost p) {
        when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(Optional.of(p));
    }

    void published(TutorPost p) {
        when(postRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(tutor.getTutorId(), TutorPostStatus.PUBLISHED))
                .thenReturn(Optional.of(p));
    }

    TutorPost pendingForReview() {
        TutorPost p = post(TutorPostStatus.PENDING_REVIEW);
        when(postRepository.findLockedById(p.getPostId())).thenReturn(Optional.of(p));
        return p;
    }

    TutorPost savedPost() {
        ArgumentCaptor<TutorPost> c = ArgumentCaptor.forClass(TutorPost.class);
        verify(postRepository).saveAndFlush(c.capture());
        return c.getValue();
    }

    // =====================================================================================

    @Nested
    class GetMine {

        @Test
        void noPostYet() {
            MyPostView v = service.getMine(user);
            assertTrue(v.canPost());
            assertTrue(v.editable());
            assertNull(v.post());
            assertNotNull(v.membershipExpiresOn());
        }

        @Test
        void pendingPost() {
            latest(post(TutorPostStatus.PENDING_REVIEW));
            MyPostView v = service.getMine(user);
            assertEquals("PENDING", v.post().reviewStatus());
            assertFalse(v.editable());
        }

        @Test
        void noMembership() {
            when(membershipService.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(false);
            MyPostView v = service.getMine(user);
            assertFalse(v.canPost());
            assertEquals(TutorPostService.MSG_NEED_MEMBERSHIP, v.blockedReason());
        }

        @Test
        void rejectedInsideCooldown() {
            TutorPost r = post(TutorPostStatus.REJECTED);
            r.setReviewedAt(OffsetDateTime.now().minusDays(1));
            latest(r);
            MyPostView v = service.getMine(user);
            assertFalse(v.editable());
            assertEquals(r.getReviewedAt().plus(TutorPostService.RESUBMIT_COOLDOWN), v.resubmitAvailableAt());
        }

        @Test
        void rejectedAfterCooldown() {
            TutorPost r = post(TutorPostStatus.REJECTED);
            r.setReviewedAt(OffsetDateTime.now().minus(Duration.ofDays(3).plusMinutes(1)));
            latest(r);
            assertTrue(service.getMine(user).editable());
        }

        @Test
        void noTutorProfile() {
            User other = User.builder().userId(UUID.randomUUID()).build();
            assertThrows(ResourceNotFoundException.class, () -> service.getMine(other));
        }
    }

    @Nested
    class Submit {

        @Test
        void firstPost() {
            service.submit(user, valid());
            TutorPost p = savedPost();
            assertEquals(TutorPostStatus.PENDING_REVIEW, p.getStatus());
            assertEquals("ONLINE", p.getTeachingFormat());
            assertEquals(new BigDecimal("166667"), p.getHourlyRate());
        }

        @Test
        void updatePublished() {
            TutorPost pub = post(TutorPostStatus.PUBLISHED);
            latest(pub);
            published(pub);
            service.submit(user, valid());
            assertNotSame(pub, savedPost());
            assertEquals(TutorPostStatus.PUBLISHED, pub.getStatus());
        }

        @Test
        void shortTitle() {
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user,
                    request("a".repeat(9), "Giới thiệu ".repeat(10), "ONLINE", valid().prices())));
            assertTrue(e.getMessage().contains("Tiêu đề từ 10 đến 150 ký tự"));
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void priceBelowMinimum() {
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user,
                    request("Luyện thi JLPT N3 cấp tốc", "Giới thiệu ".repeat(10), "ONLINE",
                            List.of(new PriceItemRequest("JLPT_N3", 60, new BigDecimal("9999"))))));
            assertTrue(e.getMessage().contains("Học phí mỗi buổi là số nguyên"));
        }

        @Test
        void duplicateLevel() {
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user,
                    request("Luyện thi JLPT N3 cấp tốc", "Giới thiệu ".repeat(10), "ONLINE", List.of(
                            new PriceItemRequest("JLPT_N3", 60, new BigDecimal("200000")),
                            new PriceItemRequest("JLPT_N3", 45, new BigDecimal("200000"))))));
            assertTrue(e.getMessage().contains("Mỗi môn học hoặc cấp độ chỉ được đặt một mức học phí"));
        }

        @Test
        void whilePending() {
            latest(post(TutorPostStatus.PENDING_REVIEW));
            assertEquals(TutorPostService.MSG_NOT_EDITABLE,
                    assertThrows(ConflictException.class, () -> service.submit(user, valid())).getMessage());
        }

        @Test
        void notApproved() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            assertEquals(TutorPostService.MSG_NEED_APPROVED,
                    assertThrows(ConflictException.class, () -> service.submit(user, valid())).getMessage());
        }
    }

    @Nested
    class Summary {

        TutorPostRepository.StatusCount row(TutorPostStatus s, Long total) {
            TutorPostRepository.StatusCount r = mock(TutorPostRepository.StatusCount.class);
            when(r.getStatus()).thenReturn(s);
            when(r.getTotal()).thenReturn(total);
            return r;
        }

        @Test
        void allCounts() {
            var rows = List.of(row(TutorPostStatus.PENDING_REVIEW, 3L),
                    row(TutorPostStatus.NEEDS_REVISION, 1L), row(TutorPostStatus.PUBLISHED, 5L), row(TutorPostStatus.REJECTED, 2L));
            when(postRepository.countGroupByStatus()).thenReturn(rows);
            assertEquals(new ReviewSummaryView(3, 1, 5, 2), service.summary());
        }

        @Test
        void onlyPending() {
            var rows = List.of(row(TutorPostStatus.PENDING_REVIEW, 4L));
            when(postRepository.countGroupByStatus()).thenReturn(rows);
            assertEquals(new ReviewSummaryView(4, 0, 0, 0), service.summary());
        }

        @Test
        void empty() {
            assertEquals(new ReviewSummaryView(0, 0, 0, 0), service.summary());
        }

        @Test
        void nullTotal() {
            var rows = List.of(row(TutorPostStatus.PUBLISHED, null));
            when(postRepository.countGroupByStatus()).thenReturn(rows);
            assertEquals(0, service.summary().approvedCount());
        }

        @Test
        void nullStatus() {
            var rows = List.of(row(null, 7L));
            when(postRepository.countGroupByStatus()).thenReturn(rows);
            assertEquals(new ReviewSummaryView(0, 0, 0, 0), service.summary());
        }
    }

    @Nested
    class ListPosts {

        Pageable searchedPage() {
            ArgumentCaptor<Pageable> p = ArgumentCaptor.forClass(Pageable.class);
            verify(postRepository).search(any(), any(), any(), any(), any(), p.capture());
            return p.getValue();
        }

        @Test
        void defaultPending() {
            when(postRepository.search(any(), any(), any(), any(), any(), any()))
                    .thenReturn(new PageImpl<>(List.of(post(TutorPostStatus.PENDING_REVIEW))));
            ReviewItemView row = service.list(null, null, 0, 10).getContent().get(0);
            assertEquals("Gia sư A", row.tutorName());
            assertEquals("PENDING", row.reviewStatus());
            assertEquals(Sort.Direction.DESC, searchedPage().getSort().getOrderFor("updatedAt").getDirection());
        }

        @Test
        void filters() {
            service.list("ALL", null, "n2", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5), "oldest", 0, 10);
            verify(postRepository).search(any(), any(), eq("N2"), any(), any(), any());
        }

        @Test
        void keyword100() {
            service.list("ALL", "k".repeat(100), 0, 500);
            assertEquals(50, searchedPage().getPageSize());
        }

        @Test
        void keyword101() {
            assertEquals("Từ khóa tìm kiếm tối đa 100 ký tự.",
                    assertThrows(BadRequestException.class, () -> service.list("ALL", "k".repeat(101), 0, 10)).getMessage());
        }

        @Test
        void badStatus() {
            assertEquals("Trạng thái lọc không hợp lệ.",
                    assertThrows(BadRequestException.class, () -> service.list("DRAFT", null, 0, 10)).getMessage());
        }

        @Test
        void badLevelOrDates() {
            assertThrows(BadRequestException.class, () -> service.list("ALL", null, "N6", null, null, null, 0, 10));
            assertThrows(BadRequestException.class, () -> service.list("ALL", null, null,
                    LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1), null, 0, 10));
            verify(postRepository, never()).search(any(), any(), any(), any(), any(), any());
        }
    }

    @Nested
    class Approve {

        @Test
        void approves() {
            TutorPost p = pendingForReview();
            ReviewItemView v = service.approve(p.getPostId(), officer);
            assertEquals("APPROVED", v.reviewStatus());
            assertEquals("Cán bộ B", v.reviewerName());
            verify(mail).approvedAfterCommit("gs@kizuna.test", "Gia sư A", p.getTitle());
        }

        @Test
        void syncsTutor() {
            TutorPost p = pendingForReview();
            service.approve(p.getPostId(), officer);
            assertEquals(new BigDecimal("250000"), tutor.getHourlyRate());
            assertEquals("JLPT N3", tutor.getHeadline());
            verify(tutorRepository).save(tutor);
        }

        @Test
        void longSpecialties() {
            TutorPost p = pendingForReview();
            p.setSpecialties("s".repeat(250));
            service.approve(p.getPostId(), officer);
            assertEquals(200, tutor.getHeadline().length());
        }

        @Test
        void alreadyReviewed() {
            TutorPost p = post(TutorPostStatus.PUBLISHED);
            when(postRepository.findLockedById(p.getPostId())).thenReturn(Optional.of(p));
            assertEquals(TutorPostService.MSG_ALREADY_REVIEWED,
                    assertThrows(ConflictException.class, () -> service.approve(p.getPostId(), officer)).getMessage());
            verifyNoInteractions(mail);
        }

        @Test
        void unknownPost() {
            assertThrows(ResourceNotFoundException.class, () -> service.approve(UUID.randomUUID(), officer));
        }
    }

    @Nested
    class Reject {

        @Test
        void firstPostRejected() {
            TutorPost p = pendingForReview();
            ReviewItemView v = service.reject(p.getPostId(), officer, new RejectPostRequest("Thiếu lộ trình"));
            assertEquals("REJECTED", v.reviewStatus());
            assertEquals("Thiếu lộ trình", v.reviewFeedback());
            verify(mail).rejectedAfterCommit(eq("gs@kizuna.test"), eq("Gia sư A"), eq(p.getTitle()), eq("Thiếu lộ trình"),
                    eq(p.getReviewedAt().plus(TutorPostService.RESUBMIT_COOLDOWN)));
        }

        @Test
        void updateRejected() {
            TutorPost p = pendingForReview();
            published(post(TutorPostStatus.PUBLISHED));
            service.reject(p.getPostId(), officer, new RejectPostRequest("Sai học phí"));
            verify(mail).rejectedAfterCommit(any(), any(), any(), eq("Sai học phí"), isNull());
        }

        @Test
        void reasonRequired() {
            TutorPost p = pendingForReview();
            assertEquals("Vui lòng nhập lý do từ chối.", assertThrows(BadRequestException.class,
                    () -> service.reject(p.getPostId(), officer, new RejectPostRequest("  "))).getMessage());
        }

        @Test
        void reason2000() {
            TutorPost p = pendingForReview();
            service.reject(p.getPostId(), officer, new RejectPostRequest("r".repeat(2000)));
            assertEquals(TutorPostStatus.REJECTED, p.getStatus());
        }

        @Test
        void reason2001() {
            TutorPost p = pendingForReview();
            assertEquals("Lý do từ chối tối đa 2.000 ký tự.", assertThrows(BadRequestException.class,
                    () -> service.reject(p.getPostId(), officer, new RejectPostRequest("r".repeat(2001)))).getMessage());
            assertEquals(TutorPostStatus.PENDING_REVIEW, p.getStatus());
        }

        @Test
        void alreadyReviewed() {
            TutorPost p = post(TutorPostStatus.REJECTED);
            when(postRepository.findLockedById(p.getPostId())).thenReturn(Optional.of(p));
            assertThrows(ConflictException.class, () -> service.reject(p.getPostId(), officer, new RejectPostRequest("x")));
        }
    }

    @Nested
    class RequestInfo {

        @Test
        void requests() {
            TutorPost p = pendingForReview();
            ReviewItemView v = service.requestInfo(p.getPostId(), officer, new RejectPostRequest("Bổ sung lộ trình"));
            assertEquals("NEEDS_INFO", v.reviewStatus());
            verify(mail).revisionRequestedAfterCommit("gs@kizuna.test", "Gia sư A", p.getTitle(), "Bổ sung lộ trình");
        }

        @Test
        void tutorCanResubmit() {
            TutorPost p = pendingForReview();
            service.requestInfo(p.getPostId(), officer, new RejectPostRequest("Bổ sung lộ trình"));
            latest(p);
            service.submit(user, valid());
            assertSame(p, savedPost());
            assertEquals(TutorPostStatus.PENDING_REVIEW, p.getStatus());
        }

        @Test
        void messageRequired() {
            TutorPost p = pendingForReview();
            assertEquals("Vui lòng nêu rõ thông tin gia sư cần bổ sung.", assertThrows(BadRequestException.class,
                    () -> service.requestInfo(p.getPostId(), officer, new RejectPostRequest(null))).getMessage());
        }

        @Test
        void message2001() {
            TutorPost p = pendingForReview();
            assertEquals("Nội dung yêu cầu tối đa 2.000 ký tự.", assertThrows(BadRequestException.class,
                    () -> service.requestInfo(p.getPostId(), officer, new RejectPostRequest("m".repeat(2001)))).getMessage());
        }

        @Test
        void alreadyReviewed() {
            TutorPost p = post(TutorPostStatus.NEEDS_REVISION);
            when(postRepository.findLockedById(p.getPostId())).thenReturn(Optional.of(p));
            assertThrows(ConflictException.class, () -> service.requestInfo(p.getPostId(), officer, new RejectPostRequest("x")));
        }
    }

    @Nested
    class HasActiveMembership {

        @Test
        void active() {
            assertTrue(service.hasActiveMembership(tutor.getTutorId(), LocalDate.now()));
        }

        @Test
        void expired() {
            when(membershipService.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(false);
            assertFalse(service.hasActiveMembership(tutor.getTutorId(), LocalDate.now()));
        }

        @Test
        void delegates() {
            LocalDate d = LocalDate.of(2026, 12, 13);
            service.hasActiveMembership(tutor.getTutorId(), d);
            verify(membershipService).hasActiveMembership(tutor.getTutorId(), d);
        }

        @Test
        void endsToday() {
            LocalDate today = LocalDate.now();
            when(membershipService.hasActiveMembership(tutor.getTutorId(), today)).thenReturn(true);
            assertTrue(service.hasActiveMembership(tutor.getTutorId(), today));
        }

        @Test
        void unknownTutor() {
            assertFalse(service.hasActiveMembership(UUID.randomUUID(), LocalDate.now()));
        }
    }

    @Nested
    class PublishedPost {

        @Test
        void found() {
            TutorPost p = post(TutorPostStatus.PUBLISHED);
            published(p);
            assertSame(p, service.publishedPost(tutor.getTutorId()).orElseThrow());
        }

        @Test
        void pendingUpdateNotShown() {
            TutorPost p = post(TutorPostStatus.PUBLISHED);
            published(p);
            latest(post(TutorPostStatus.PENDING_REVIEW));
            assertEquals(TutorPostStatus.PUBLISHED, service.publishedPost(tutor.getTutorId()).orElseThrow().getStatus());
        }

        @Test
        void queryStatus() {
            service.publishedPost(tutor.getTutorId());
            verify(postRepository).findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(tutor.getTutorId(), TutorPostStatus.PUBLISHED);
        }

        @Test
        void none() {
            assertTrue(service.publishedPost(tutor.getTutorId()).isEmpty());
        }

        @Test
        void onlyRejected() {
            latest(post(TutorPostStatus.REJECTED));
            assertTrue(service.publishedPost(tutor.getTutorId()).isEmpty());
        }
    }

    @Nested
    class PublishedPosts {

        TutorPost publishedOf(Tutor t, OffsetDateTime reviewedAt) {
            return TutorPost.builder().postId(UUID.randomUUID()).tutor(t).status(TutorPostStatus.PUBLISHED).reviewedAt(reviewedAt).build();
        }

        @Test
        void twoTutors() {
            Tutor other = Tutor.builder().tutorId(UUID.randomUUID()).user(user).build();
            when(postRepository.findByTutorTutorIdInAndStatus(any(), eq(TutorPostStatus.PUBLISHED))).thenReturn(List.of(
                    publishedOf(tutor, OffsetDateTime.now()), publishedOf(other, OffsetDateTime.now())));
            assertEquals(2, service.publishedPosts(List.of(tutor.getTutorId(), other.getTutorId())).size());
        }

        @Test
        void newestReviewedWins() {
            TutorPost older = publishedOf(tutor, OffsetDateTime.now().minusDays(5));
            TutorPost newer = publishedOf(tutor, OffsetDateTime.now());
            when(postRepository.findByTutorTutorIdInAndStatus(any(), any())).thenReturn(List.of(newer, older));
            assertSame(newer, service.publishedPosts(List.of(tutor.getTutorId())).get(tutor.getTutorId()));
        }

        @Test
        void nullReviewedAt() {
            TutorPost old = publishedOf(tutor, null);
            TutorPost dated = publishedOf(tutor, OffsetDateTime.now());
            when(postRepository.findByTutorTutorIdInAndStatus(any(), any())).thenReturn(List.of(dated, old));
            assertSame(dated, service.publishedPosts(List.of(tutor.getTutorId())).get(tutor.getTutorId()));
        }

        @Test
        void emptyInput() {
            assertTrue(service.publishedPosts(List.of()).isEmpty());
            assertTrue(service.publishedPosts(null).isEmpty());
            verify(postRepository, never()).findByTutorTutorIdInAndStatus(any(), any());
        }

        @Test
        void notPublished() {
            Map<UUID, TutorPost> m = service.publishedPosts(List.of(tutor.getTutorId()));
            assertFalse(m.containsKey(tutor.getTutorId()));
        }
    }
}
