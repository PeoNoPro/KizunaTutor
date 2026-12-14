package com.kizuna.features.ticket.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.ticket.dto.SupportTicketRequests.Create;
import com.kizuna.features.ticket.service.TicketAttachmentValidator.ValidatedFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Gửi yêu cầu hỗ trợ - SupportTicketCommandExecutor.create(Create, files).
 * Mỗi test là một cột UTCID trong bảng test case. Căn cứ: spec 010 FR-001, FR-002, FR-014, FR-020; quy tắc ưu tiên ban đầu.
 */
class TicketCreateTest extends TicketUnitTestBase {
    private static final UUID BOOKING = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(contexts.bookingStart(any())).thenReturn(Optional.empty());
        when(tickets.find(any(), eq(false))).thenReturn(new HashMap<>(Map.of("status", "OPEN")));
        when(messages.append(any(), any(), any())).thenReturn(UUID.randomUUID());
    }

    private static Create req(String subject, String category, String message) { return new Create(subject, category, message, null, null, null); }

    private void nothingCreated() {
        verify(tickets, never()).create(any(), any(), any(), any(), any(), any(), any(), any());
        verify(messages, never()).append(any(), any(), any());
        verifyNoInteractions(notifier);
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Learner, category Account, valid data -> ticket created with Medium priority, content saved, history logged, CS notified")
    void utcid01_learnerCreatesAccountTicket() {
        as(LEARNER_ACTOR);
        UUID id = executor.create(req("Không đăng nhập được", "ACCOUNT", "Tôi nhập đúng mật khẩu nhưng vẫn báo sai."), List.of());

        verify(tickets).create(eq(id), eq(OWNER), eq("Không đăng nhập được"), eq("ACCOUNT"), eq("MEDIUM"), isNull(), isNull(), isNull());
        verify(messages).append(id, OWNER, "Tôi nhập đúng mật khẩu nhưng vẫn báo sai.");
        verify(audit).append(eq(id), eq(OWNER), eq("CREATE"), eq(0L), any(), any(), isNull());
        verify(notifier).created(any());
    }

    @Test @DisplayName("UTCID02: Tutor, category Billing -> High priority")
    void utcid02_tutorBillingIsHigh() {
        as(TUTOR_ACTOR);
        executor.create(req("Bị trừ tiền hai lần", "BILLING", "Giao dịch mua gói bị trừ hai lần."), List.of());
        verify(tickets).create(any(), eq(OWNER), any(), eq("BILLING"), eq("HIGH"), any(), any(), any());
    }

    @Test @DisplayName("UTCID03: Linked trial booking starts within the next 24 hours, 1 file attached -> Urgent priority, attachment saved")
    void utcid03_bookingSoonIsUrgentWithAttachment() {
        as(LEARNER_ACTOR);
        when(contexts.bookingStart(BOOKING)).thenReturn(Optional.of(OffsetDateTime.now().plusHours(3)));
        var file = new ValidatedFile("anh.png", "image/png", new byte[]{1, 2, 3});

        executor.create(new Create("Gia sư chưa gửi link", "BOOKING", "Còn 3 tiếng nữa là học.", BOOKING, null, null), List.of(file));

        verify(tickets).create(any(), any(), any(), eq("BOOKING"), eq("URGENT"), eq(BOOKING), isNull(), isNull());
        verify(attachments).save(any(), any(), eq(OWNER), eq("anh.png"), eq("image/png"), any());
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Subject exactly 200 characters (upper boundary) -> created")
    void utcid04_subject200() {
        as(LEARNER_ACTOR);
        executor.create(req(chars(200), "OTHER", "Nội dung"), List.of());
        verify(tickets).create(any(), any(), eq(chars(200)), eq("OTHER"), eq("LOW"), any(), any(), any());
    }

    @Test @DisplayName("UTCID05: Subject 201 characters (over boundary) -> 400 'Vui lòng nhập nội dung hợp lệ và đúng độ dài cho phép.'")
    void utcid05_subject201() {
        as(LEARNER_ACTOR);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.create(req(chars(201), "ACCOUNT", "Nội dung"), List.of())).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID06: Message exactly 10,000 characters (upper boundary) -> created")
    void utcid06_message10000() {
        as(LEARNER_ACTOR);
        executor.create(req("Tiêu đề", "ACCOUNT", chars(10_000)), List.of());
        verify(messages).append(any(), eq(OWNER), eq(chars(10_000)));
    }

    @Test @DisplayName("UTCID07: Message 10,001 characters (over boundary) -> 400")
    void utcid07_message10001() {
        as(LEARNER_ACTOR);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.create(req("Tiêu đề", "ACCOUNT", chars(10_001)), List.of())).getMessage());
        nothingCreated();
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID08: Subject contains only spaces -> 400")
    void utcid08_blankSubject() {
        as(LEARNER_ACTOR);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.create(req("   ", "ACCOUNT", "Nội dung"), List.of())).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID09: Category not in the list -> 400 'Lựa chọn chưa hợp lệ. Vui lòng kiểm tra lại.'")
    void utcid09_unknownCategory() {
        as(LEARNER_ACTOR);
        assertEquals("Lựa chọn chưa hợp lệ. Vui lòng kiểm tra lại.",
                fails(400, () -> executor.create(req("Tiêu đề", "SHOPPING", "Nội dung"), List.of())).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID10: Support staff submits a ticket -> 403 'Chỉ học viên và gia sư được gửi yêu cầu hỗ trợ.'")
    void utcid10_staffCannotCreate() {
        as(CS_ACTOR);
        assertEquals("Chỉ học viên và gia sư được gửi yêu cầu hỗ trợ.",
                fails(403, () -> executor.create(req("Tiêu đề", "ACCOUNT", "Nội dung"), List.of())).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID11: Linked booking does not belong to the requester -> 400 'Thông tin liên quan không tồn tại hoặc không thuộc tài khoản của bạn.'")
    void utcid11_relatedBookingOfSomeoneElse() {
        as(LEARNER_ACTOR);
        var r = new Create("Tiêu đề", "BOOKING", "Nội dung", BOOKING, null, null);
        doThrow(new BusinessException(400, "Thông tin liên quan không tồn tại hoặc không thuộc tài khoản của bạn.")).when(contexts).validate(OWNER, r);
        assertEquals("Thông tin liên quan không tồn tại hoặc không thuộc tài khoản của bạn.", fails(400, () -> executor.create(r, List.of())).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID12: Not logged in -> 401 'Vui lòng đăng nhập để tiếp tục.'")
    void utcid12_notLoggedIn() {
        notLoggedIn();
        fails(401, () -> executor.create(req("Tiêu đề", "ACCOUNT", "Nội dung"), List.of()));
        nothingCreated();
    }

    // ---------- Bổ sung: biên thời gian của ưu tiên Khẩn cấp và nội dung chỉ có ký tự ẩn ----------

    @Test @DisplayName("UTCID13: Trial booking starts in more than 24 hours (just outside boundary) -> not urgent, category default (Medium)")
    void utcid13_bookingJustAfter24HoursIsNotUrgent() {
        as(LEARNER_ACTOR);
        when(contexts.bookingStart(BOOKING)).thenReturn(Optional.of(OffsetDateTime.now().plusHours(24).plusMinutes(1)));
        executor.create(new Create("Hỏi lịch học", "BOOKING", "Ngày mai học lúc mấy giờ?", BOOKING, null, null), List.of());
        verify(tickets).create(any(), any(), any(), eq("BOOKING"), eq("MEDIUM"), eq(BOOKING), isNull(), isNull());
    }

    // ---------- Bổ sung theo spec 010 FR-002 (đủ 7 nhóm vấn đề) và các ca riêng của gia sư ----------

    @Test @DisplayName("UTCID14: Tutor, category Technical issue -> High priority")
    void utcid14_tutorTechnicalIsHigh() {
        as(TUTOR_ACTOR);
        executor.create(req("Không mở được phòng học", "TECHNICAL", "Bấm vào lớp thì trang trắng."), List.of());
        verify(tickets).create(any(), eq(OWNER), any(), eq("TECHNICAL"), eq("HIGH"), isNull(), isNull(), isNull());
    }

    @Test @DisplayName("UTCID15: Tutor, category Membership, links own membership and payment -> Medium priority, related context saved")
    void utcid15_tutorMembershipWithContext() {
        as(TUTOR_ACTOR);
        UUID membership = UUID.randomUUID(), payment = UUID.randomUUID();
        var r = new Create("Gói chưa được kích hoạt", "MEMBERSHIP", "Đã thanh toán nhưng gói vẫn là Miễn phí.", null, membership, payment);
        executor.create(r, List.of());
        verify(contexts).validate(OWNER, r);
        verify(tickets).create(any(), eq(OWNER), any(), eq("MEMBERSHIP"), eq("MEDIUM"), isNull(), eq(membership), eq(payment));
    }

    @Test @DisplayName("UTCID16: Learner, category Tutor connection -> Medium priority")
    void utcid16_learnerTutorConnectionIsMedium() {
        as(LEARNER_ACTOR);
        executor.create(req("Không liên hệ được gia sư", "TUTOR", "Gửi yêu cầu kết nối 3 ngày chưa thấy trả lời."), List.of());
        verify(tickets).create(any(), eq(OWNER), any(), eq("TUTOR"), eq("MEDIUM"), any(), any(), any());
    }
}
