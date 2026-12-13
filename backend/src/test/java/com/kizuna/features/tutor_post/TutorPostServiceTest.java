package com.kizuna.features.tutor_post;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.repository.TutorRepository;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.features.payment.service.TutorMembershipService;
import com.kizuna.features.tutor_post.dto.TutorPostDtos.MyPostView;
import com.kizuna.features.tutor_post.dto.TutorPostDtos.PriceItemRequest;
import com.kizuna.features.tutor_post.entity.PostPriceItem;
import com.kizuna.features.tutor_post.dto.TutorPostDtos.RejectPostRequest;
import com.kizuna.features.tutor_post.dto.TutorPostDtos.SubmitPostRequest;
import com.kizuna.features.tutor_post.entity.TutorPost;
import com.kizuna.features.tutor_post.entity.TutorPostStatus;
import com.kizuna.features.tutor_post.repository.TutorPostRepository;
import com.kizuna.features.tutor_post.service.TutorPostMailService;
import com.kizuna.features.tutor_post.service.TutorPostService;
import com.kizuna.features.notification.service.NotificationEvents;
import org.springframework.test.util.ReflectionTestUtils;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bài đăng gia sư: chỉ gửi khi có gói hội viên còn hạn và hồ sơ đã duyệt; gửi lại chỉ khi được yêu cầu bổ sung;
 * cán bộ học vụ duyệt / từ chối / yêu cầu bổ sung bài đang chờ duyệt.
 */
class TutorPostServiceTest {

    TutorPostRepository postRepository = mock(TutorPostRepository.class);
    TutorRepository tutorRepository = mock(TutorRepository.class);
    TutorMembershipService membershipService = mock(TutorMembershipService.class);
    UserRepository userRepository = mock(UserRepository.class);
    TutorPostService service = new TutorPostService(postRepository, tutorRepository, membershipService, userRepository);

    User user = User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư A").build();
    User officer = User.builder().userId(UUID.randomUUID()).email("hv@kizuna.test").fullName("Cán bộ B").build();
    Tutor tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user)
            .verificationStatus(TutorVerificationStatus.APPROVED).build();

    static SubmitPostRequest requestWith(List<PriceItemRequest> prices) {
        return new SubmitPostRequest("Luyện thi JLPT N3 cấp tốc", "Giới thiệu ".repeat(10),
                "JLPT N3, Kaiwa", "online", prices);
    }

    static SubmitPostRequest validRequest() {
        return requestWith(List.of(new PriceItemRequest("JLPT_N3", 90, new BigDecimal("250000"))));
    }

    TutorPost post(TutorPostStatus status) {
        return TutorPost.builder().postId(UUID.randomUUID()).tutor(tutor).status(status)
                .title("Luyện thi JLPT N3 cấp tốc").content("Giới thiệu ".repeat(10))
                .specialties("JLPT N3").teachingFormat("ONLINE").hourlyRate(new BigDecimal("250000")).build();
    }

    @BeforeEach
    void setUp() {
        when(tutorRepository.findByUser_UserId(user.getUserId())).thenReturn(Optional.of(tutor));
        when(membershipService.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(true);
        when(membershipService.activeMembershipEndDate(eq(tutor.getTutorId()), any())).thenReturn(Optional.of(LocalDate.now().plusDays(30)));
        when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(Optional.empty());
        when(postRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(any(), any())).thenReturn(Optional.empty());
        when(userRepository.getReferenceById(officer.getUserId())).thenReturn(officer);
        when(postRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Nested
    class TutorSide {

        @Test
        void tutorWithoutMembershipCannotPost() {
            when(membershipService.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(false);

            MyPostView mine = service.getMine(user);
            assertFalse(mine.canPost());
            assertFalse(mine.editable());
            assertEquals(TutorPostService.MSG_NEED_MEMBERSHIP, mine.blockedReason());

            assertEquals(TutorPostService.MSG_NEED_MEMBERSHIP,
                    assertThrows(ConflictException.class, () -> service.submit(user, validRequest())).getMessage());
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void unapprovedTutorCannotPost() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            assertEquals(TutorPostService.MSG_NEED_APPROVED,
                    assertThrows(ConflictException.class, () -> service.submit(user, validRequest())).getMessage());
        }

        @Test
        void firstSubmitCreatesPendingPostWithNormalizedFields() {
            assertTrue(service.getMine(user).editable());

            service.submit(user, validRequest());

            ArgumentCaptor<TutorPost> saved = ArgumentCaptor.forClass(TutorPost.class);
            verify(postRepository).saveAndFlush(saved.capture());
            assertEquals(TutorPostStatus.PENDING_REVIEW, saved.getValue().getStatus());
            assertEquals("ONLINE", saved.getValue().getTeachingFormat());
            assertSame(tutor, saved.getValue().getTutor());
        }

        @Test
        void invalidContentIsRejectedWithFriendlyMessage() {
            SubmitPostRequest bad = new SubmitPostRequest("Ngắn", "Ngắn", null, "",
                    List.of(new PriceItemRequest("JLPT_N3", 90, new BigDecimal("5000"))));
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user, bad));
            assertTrue(e.getMessage().contains("Tiêu đề từ 10 đến 150 ký tự"));
            assertTrue(e.getMessage().contains("Học phí mỗi buổi"));
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void fractionalPricePerSessionIsRejected() {
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user,
                    requestWith(List.of(new PriceItemRequest("JLPT_N3", 60, new BigDecimal("200000.5"))))));
            assertTrue(e.getMessage().contains("Học phí mỗi buổi là số nguyên từ 10.000 đ đến 10.000.000 đ"));
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void wholePriceWrittenWithDecimalZerosIsAccepted() {
            assertDoesNotThrow(() -> service.submit(user,
                    requestWith(List.of(new PriceItemRequest("JLPT_N3", 60, new BigDecimal("200000.00"))))));
        }

        // ----- Bảng học phí theo môn học / cấp độ -----

        @Test
        void savesPriceTableSortedAndUsesLowestAsHourlyRate() {
            service.submit(user, requestWith(List.of(
                    new PriceItemRequest("KAIWA", 60, new BigDecimal("180000")),
                    new PriceItemRequest("jlpt_n2", 120, new BigDecimal("300000")),
                    new PriceItemRequest("JLPT_N5", 90, new BigDecimal("150000")))));

            ArgumentCaptor<TutorPost> saved = ArgumentCaptor.forClass(TutorPost.class);
            verify(postRepository).saveAndFlush(saved.capture());
            List<PostPriceItem> items = saved.getValue().getPriceItems();
            assertEquals(List.of("JLPT_N5", "JLPT_N2", "KAIWA"), items.stream().map(PostPriceItem::level).toList());
            // Lưu đúng thời lượng + giá một buổi gia sư nhập; giá quy ra một giờ được tự tính
            assertEquals(90, items.get(0).sessionMinutes());
            assertEquals(new BigDecimal("150000"), items.get(0).pricePerSession());
            assertEquals(new BigDecimal("100000"), items.get(0).hourlyRate());
            assertEquals(new BigDecimal("150000"), items.get(1).hourlyRate());
            assertEquals(new BigDecimal("180000"), items.get(2).hourlyRate());
            // Cột hourly_rate = giá thấp nhất quy ra một giờ (trang Tìm gia sư lọc / sắp xếp theo cột này)
            assertEquals(new BigDecimal("100000"), saved.getValue().getHourlyRate());

            var views = TutorPostService.priceViews(saved.getValue());
            assertEquals("JLPT N5", views.get(0).levelLabel());
            assertEquals(90, views.get(0).sessionMinutes());
            assertEquals(new BigDecimal("150000"), views.get(0).pricePerSession());
            assertEquals("Giao tiếp (Kaiwa)", views.get(2).levelLabel());
        }

        @Test
        void rejectsMissingOrUnsupportedSessionMinutes() {
            BadRequestException missing = assertThrows(BadRequestException.class, () -> service.submit(user, requestWith(List.of(
                    new PriceItemRequest("JLPT_N3", null, new BigDecimal("200000"))))));
            assertTrue(missing.getMessage().contains("thời lượng mỗi buổi"));

            BadRequestException odd = assertThrows(BadRequestException.class, () -> service.submit(user, requestWith(List.of(
                    new PriceItemRequest("JLPT_N3", 100, new BigDecimal("200000"))))));
            assertTrue(odd.getMessage().contains("60, 90 hoặc 120 phút"));
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void myPostViewListsSessionMinutesOptions() {
            assertEquals(List.of(60, 90, 120), service.getMine(user).sessionMinutesOptions());
        }

        @Test
        void ejuIsNoLongerOfferedOrAccepted() {
            assertTrue(service.getMine(user).priceLevels().stream().noneMatch(o -> o.code().equals("EJU")));
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user,
                    requestWith(List.of(new PriceItemRequest("EJU", 90, new BigDecimal("250000"))))));
            assertTrue(e.getMessage().contains("Vui lòng chọn môn học hoặc cấp độ cho từng mức học phí"));
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void cannotSubmitWhilePending() {
            when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId()))
                    .thenReturn(Optional.of(post(TutorPostStatus.PENDING_REVIEW)));

            MyPostView mine = service.getMine(user);
            assertFalse(mine.editable());
            assertNull(mine.resubmitAvailableAt());
            assertEquals(TutorPostService.MSG_NOT_EDITABLE,
                    assertThrows(ConflictException.class, () -> service.submit(user, validRequest())).getMessage());
            verify(postRepository, never()).saveAndFlush(any());
        }

        /** FE-16: bài đầu tiên bị từ chối cách đây ... (chưa có bản đã duyệt). */
        TutorPost rejectedFirstPostAgo(java.time.Duration ago) {
            TutorPost rejected = post(TutorPostStatus.REJECTED);
            rejected.setReviewedAt(java.time.OffsetDateTime.now().minus(ago));
            when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(Optional.of(rejected));
            return rejected;
        }

        @Test
        void fe16_firstPostRejectedLessThanThreeDaysAgoIsLockedWithResubmitTime() {
            TutorPost rejected = rejectedFirstPostAgo(java.time.Duration.ofDays(3).minusMinutes(1));

            MyPostView mine = service.getMine(user);
            assertFalse(mine.editable());
            assertEquals(rejected.getReviewedAt().plusDays(3), mine.resubmitAvailableAt());
            String message = assertThrows(ConflictException.class, () -> service.submit(user, validRequest())).getMessage();
            assertEquals(TutorPostService.rejectedUntilMessage(rejected.getReviewedAt().plusDays(3)), message);
            assertTrue(message.startsWith("Bài đăng của bạn đã bị từ chối. Bạn có thể gửi bài đăng mới từ "), message);
            verify(postRepository, never()).saveAndFlush(any());
        }

        @Test
        void updatingApprovedPostCreatesNewPendingVersionAndKeepsPublishedOne() {
            TutorPost published = post(TutorPostStatus.PUBLISHED);
            when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(Optional.of(published));
            when(postRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(tutor.getTutorId(), TutorPostStatus.PUBLISHED))
                    .thenReturn(Optional.of(published));

            assertTrue(service.getMine(user).editable());
            service.submit(user, validRequest());

            ArgumentCaptor<TutorPost> saved = ArgumentCaptor.forClass(TutorPost.class);
            verify(postRepository).saveAndFlush(saved.capture());
            assertNotSame(published, saved.getValue(), "bản cập nhật là dòng mới");
            assertEquals(TutorPostStatus.PENDING_REVIEW, saved.getValue().getStatus());
            assertEquals(TutorPostStatus.PUBLISHED, published.getStatus(), "bản đang hiển thị giữ nguyên");
        }

        @Test
        void canUpdateAgainAfterUpdateRejectedWhilePublishedVersionRemains() {
            TutorPost published = post(TutorPostStatus.PUBLISHED);
            TutorPost rejectedUpdate = post(TutorPostStatus.REJECTED);
            rejectedUpdate.setReviewedAt(java.time.OffsetDateTime.now().minusMinutes(5)); // FE-16: vừa bị từ chối vẫn gửi được ngay
            when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId()))
                    .thenReturn(Optional.of(rejectedUpdate));
            when(postRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(tutor.getTutorId(), TutorPostStatus.PUBLISHED))
                    .thenReturn(Optional.of(published));

            MyPostView mine = service.getMine(user);
            assertTrue(mine.editable());
            assertNull(mine.resubmitAvailableAt());
            service.submit(user, validRequest());
            verify(postRepository).saveAndFlush(any());
        }

        @Test
        void submittedMessageDistinguishesFirstPostFromUpdate() {
            assertEquals(TutorPostService.MSG_SUBMITTED, TutorPostService.submittedMessage(null));
            when(postRepository.findFirstByTutorTutorIdOrderByCreatedAtDesc(tutor.getTutorId()))
                    .thenReturn(Optional.of(post(TutorPostStatus.PUBLISHED)));
            when(postRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(tutor.getTutorId(), TutorPostStatus.PUBLISHED))
                    .thenReturn(Optional.of(post(TutorPostStatus.PUBLISHED)));
            assertEquals(TutorPostService.MSG_UPDATE_SUBMITTED,
                    TutorPostService.submittedMessage(service.getMine(user).post()));
        }
    }

    /** UC-129, UC-130 (2026-11-24): mỗi quyết định luôn gửi gia sư cả email và thông báo trong ứng dụng. */
    @Nested
    class ReviewAlwaysSendsEmailAndInAppNotification {
        TutorPostMailService mail = mock(TutorPostMailService.class);
        NotificationEvents events = mock(NotificationEvents.class);
        TutorPost pending = post(TutorPostStatus.PENDING_REVIEW);

        @BeforeEach
        void wire() {
            ReflectionTestUtils.setField(service, "mailService", mail);
            ReflectionTestUtils.setField(service, "notificationEvents", events);
            when(postRepository.findLockedById(pending.getPostId())).thenReturn(Optional.of(pending));
        }

        private void verifyInApp(String title) {
            verify(events).publish(anyString(), eq("SYSTEM"), eq(title), anyString(), eq("/tutor/post"),
                    eq(List.of(user.getUserId())));
        }

        @Test
        void approve() {
            service.approve(pending.getPostId(), officer);
            verify(mail).approvedAfterCommit("gs@kizuna.test", "Gia sư A", "Luyện thi JLPT N3 cấp tốc");
            verifyInApp("Bài đăng đã được duyệt");
        }

        @Test
        void reject() {
            service.reject(pending.getPostId(), officer, new RejectPostRequest("Nội dung không phù hợp"));
            // FE-16: bài đầu tiên bị từ chối → email nêu thời điểm gửi bài mới = lúc từ chối + 3 ngày
            verify(mail).rejectedAfterCommit("gs@kizuna.test", "Gia sư A", "Luyện thi JLPT N3 cấp tốc", "Nội dung không phù hợp",
                    pending.getReviewedAt().plusDays(3));
            verifyInApp("Bài đăng không được duyệt");
        }
    }

    @Nested
    class OfficerSide {

        @Test
        void approvePublishesAndSyncsTutorSearchFields() {
            TutorPost pending = post(TutorPostStatus.PENDING_REVIEW);
            when(postRepository.findLockedById(pending.getPostId())).thenReturn(Optional.of(pending));

            service.approve(pending.getPostId(), officer);

            assertEquals(TutorPostStatus.PUBLISHED, pending.getStatus());
            assertSame(officer, pending.getReviewedBy());
            assertNotNull(pending.getReviewedAt());
            assertEquals(new BigDecimal("250000"), tutor.getHourlyRate());
            assertEquals("JLPT N3", tutor.getHeadline());
            verify(tutorRepository).save(tutor);
        }

        @Test
        void requestInfoNeedsMessageAndAllowsTutorToEdit() {
            TutorPost pending = post(TutorPostStatus.PENDING_REVIEW);
            when(postRepository.findLockedById(pending.getPostId())).thenReturn(Optional.of(pending));

            assertThrows(BadRequestException.class, () -> service.requestInfo(pending.getPostId(), officer, new RejectPostRequest("  ")));
            service.requestInfo(pending.getPostId(), officer, new RejectPostRequest("Bổ sung lộ trình học"));

            assertEquals(TutorPostStatus.NEEDS_REVISION, pending.getStatus());
            assertEquals("Bổ sung lộ trình học", pending.getRejectionReason());
        }

        @Test
        void rejectNeedsReasonAndIsFinal() {
            TutorPost pending = post(TutorPostStatus.PENDING_REVIEW);
            when(postRepository.findLockedById(pending.getPostId())).thenReturn(Optional.of(pending));

            assertThrows(BadRequestException.class, () -> service.reject(pending.getPostId(), officer, null));
            service.reject(pending.getPostId(), officer, new RejectPostRequest("Nội dung không phù hợp"));

            assertEquals(TutorPostStatus.REJECTED, pending.getStatus());
            assertEquals("Nội dung không phù hợp", pending.getRejectionReason());
        }

        @Test
        void onlyPendingPostsCanBeReviewed() {
            TutorPost published = post(TutorPostStatus.PUBLISHED);
            when(postRepository.findLockedById(published.getPostId())).thenReturn(Optional.of(published));

            assertEquals(TutorPostService.MSG_ALREADY_REVIEWED,
                    assertThrows(ConflictException.class, () -> service.approve(published.getPostId(), officer)).getMessage());
            assertEquals(TutorPostService.MSG_ALREADY_REVIEWED, assertThrows(ConflictException.class,
                    () -> service.requestInfo(published.getPostId(), officer, new RejectPostRequest("x"))).getMessage());
            verify(postRepository, never()).save(any());
        }

        @Test
        void unknownStatusFilterIsRejected() {
            assertThrows(BadRequestException.class, () -> service.list("KHONG_HOP_LE", null, 0, 10));
        }

        // ----- REQ-12: giá trị biên khi duyệt bài -----

        private TutorPost pendingPost() {
            TutorPost pending = post(TutorPostStatus.PENDING_REVIEW);
            when(postRepository.findLockedById(pending.getPostId())).thenReturn(Optional.of(pending));
            return pending;
        }

        @Test
        void req12_rejectReasonOf2000CharactersIsAccepted() {
            TutorPost pending = pendingPost();

            service.reject(pending.getPostId(), officer, new RejectPostRequest("r".repeat(2000)));

            assertEquals(TutorPostStatus.REJECTED, pending.getStatus());
            assertEquals("r".repeat(2000), pending.getRejectionReason());
        }

        @Test
        void req12_rejectReasonOf2001CharactersIsRejectedAndPostStaysPending() {
            TutorPost pending = pendingPost();

            BadRequestException e = assertThrows(BadRequestException.class,
                    () -> service.reject(pending.getPostId(), officer, new RejectPostRequest("r".repeat(2001))));

            assertEquals("Lý do từ chối tối đa 2.000 ký tự.", e.getMessage());
            assertEquals(TutorPostStatus.PENDING_REVIEW, pending.getStatus());
            verify(postRepository, never()).findLockedById(any());
            verify(postRepository, never()).save(any());
        }

        @Test
        void req12_searchKeywordOf100CharactersIsAccepted() {
            when(postRepository.search(any(), any(), any(), any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

            assertDoesNotThrow(() -> service.list(null, "k".repeat(100), 0, 10));
        }

        @Test
        void req12_searchKeywordOf101CharactersIsRejected() {
            BadRequestException e = assertThrows(BadRequestException.class,
                    () -> service.list(null, "k".repeat(101), 0, 10));

            assertEquals("Từ khóa tìm kiếm tối đa 100 ký tự.", e.getMessage());
            verify(postRepository, never()).search(any(), any(), any(), any(), any(), any());
        }

        // ----- Bộ lọc danh sách duyệt bài: trình độ, ngày gửi, thứ tự -----

        @Test
        void listDefaultsToNewestFirstWithoutDateOrLevelFilter() {
            when(postRepository.search(any(), any(), any(), any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

            service.list("PENDING", null, null, null, null, null, 0, 10);

            var pageable = org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
            var level = org.mockito.ArgumentCaptor.forClass(String.class);
            verify(postRepository).search(any(), any(), level.capture(), any(), any(), pageable.capture());
            assertEquals("", level.getValue());
            assertEquals(org.springframework.data.domain.Sort.Direction.DESC,
                    pageable.getValue().getSort().getOrderFor("updatedAt").getDirection());
        }

        @Test
        void listFiltersByLevelDateRangeAndOldestFirst() {
            when(postRepository.search(any(), any(), any(), any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

            service.list("ALL", null, "n2", java.time.LocalDate.of(2026, 11, 1), java.time.LocalDate.of(2026, 11, 30), "oldest", 0, 10);

            var from = org.mockito.ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
            var to = org.mockito.ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
            var pageable = org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
            verify(postRepository).search(any(), any(), eq("N2"), from.capture(), to.capture(), pageable.capture());
            assertEquals(java.time.LocalDate.of(2026, 11, 1), from.getValue().toLocalDate());
            // Đến hết ngày 30/11: mốc trên là 00:00 ngày 01/12 (không gồm)
            assertEquals(java.time.LocalDate.of(2026, 12, 1), to.getValue().toLocalDate());
            assertEquals(org.springframework.data.domain.Sort.Direction.ASC,
                    pageable.getValue().getSort().getOrderFor("updatedAt").getDirection());
        }

        @Test
        void listRejectsInvalidLevelAndReversedDateRange() {
            assertEquals("Trình độ JLPT không hợp lệ.", assertThrows(BadRequestException.class,
                    () -> service.list(null, null, "N6", null, null, null, 0, 10)).getMessage());
            assertEquals("Ngày kết thúc phải sau hoặc bằng ngày bắt đầu.", assertThrows(BadRequestException.class,
                    () -> service.list(null, null, null, java.time.LocalDate.of(2026, 11, 30),
                            java.time.LocalDate.of(2026, 11, 1), null, 0, 10)).getMessage());
            verify(postRepository, never()).search(any(), any(), any(), any(), any(), any());
        }
    }

    /** REQ-10: giá trị biên của nội dung bài đăng. */
    @Nested
    class ContentBoundaries {

        private static final String TITLE = "Luyện thi JLPT N3 cấp tốc";
        private static final String DESCRIPTION = "Giới thiệu ".repeat(10);
        private static final List<PriceItemRequest> PRICES =
                List.of(new PriceItemRequest("JLPT_N3", 90, new BigDecimal("250000")));

        private void assertAccepted(SubmitPostRequest request) {
            service.submit(user, request);
            ArgumentCaptor<TutorPost> saved = ArgumentCaptor.forClass(TutorPost.class);
            verify(postRepository).saveAndFlush(saved.capture());
            assertEquals(TutorPostStatus.PENDING_REVIEW, saved.getValue().getStatus());
        }

        private void assertRejected(SubmitPostRequest request, String expectedError) {
            BadRequestException e = assertThrows(BadRequestException.class, () -> service.submit(user, request));
            assertTrue(e.getMessage().contains(expectedError), e.getMessage());
            verify(postRepository, never()).saveAndFlush(any());
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(ints = {10, 11, 149, 150})
        void req10_titleWithinTenTo150CharactersIsAccepted(int length) {
            assertAccepted(new SubmitPostRequest("t".repeat(length), DESCRIPTION, null, "online", PRICES));
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(ints = {9, 151})
        void req10_titleOutsideTenTo150CharactersIsRejected(int length) {
            assertRejected(new SubmitPostRequest("t".repeat(length), DESCRIPTION, null, "online", PRICES),
                    "Tiêu đề từ 10 đến 150 ký tự");
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(ints = {50, 51, 2999, 3000})
        void req10_introductionWithin50To3000CharactersIsAccepted(int length) {
            assertAccepted(new SubmitPostRequest(TITLE, "d".repeat(length), null, "online", PRICES));
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(ints = {49, 3001})
        void req10_introductionOutside50To3000CharactersIsRejected(int length) {
            assertRejected(new SubmitPostRequest(TITLE, "d".repeat(length), null, "online", PRICES),
                    "Nội dung giới thiệu từ 50 đến 3.000 ký tự");
        }
    }
}
