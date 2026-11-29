package com.kizuna.features.ticket.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.ticket.dto.SupportTicketActor;
import com.kizuna.features.ticket.dto.SupportTicketRequests.Create;
import com.kizuna.features.ticket.dto.SupportTicketRequests.Message;
import com.kizuna.features.ticket.repository.SupportTicketIdentityRepository;
import com.kizuna.features.ticket.repository.TicketInternalNoteRepository;
import com.kizuna.features.ticket.service.SupportTicketActorResolver;
import com.kizuna.features.ticket.service.SupportTicketCommandExecutor;
import com.kizuna.features.ticket.service.SupportTicketProjection;
import com.kizuna.features.ticket.service.TicketAttachmentValidator;
import com.kizuna.features.ticket.service.impl.SupportTicketServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Kiểm quyền chung - SupportTicketActorResolver (current, recipient, candidates) và lớp điều phối
 * SupportTicketServiceImpl (create, message, command, me, contexts, context).
 * Spec 010 FR-017: chỉ học viên, gia sư, nhân viên hỗ trợ, Quản lý dùng được yêu cầu hỗ trợ; người nhận chuyển cấp phải còn hoạt động
 * và là Quản lý; kiểm quyền trước khi đọc tệp đính kèm (người không có quyền không bị kiểm tra / lưu tệp).
 */
class TicketAccessTest extends TicketUnitTestBase {
    private static final String RECIPIENT_INVALID = "Người nhận không còn hoạt động hoặc không phù hợp.";
    private static final Map<String, Object> DETAIL = Map.of("ticketId", TICKET);

    private final SupportTicketIdentityRepository identities = mock(SupportTicketIdentityRepository.class);
    private final SupportTicketActorResolver resolver = new SupportTicketActorResolver(identities);
    private final SupportTicketCommandExecutor commands = mock(SupportTicketCommandExecutor.class);
    private final TicketAttachmentValidator files = mock(TicketAttachmentValidator.class);
    private final SupportTicketServiceImpl service = spy(new SupportTicketServiceImpl(mock(TicketInternalNoteRepository.class), tickets, messages,
            attachments, audit, actors, policy, new SupportTicketProjection(policy), contexts, commands, files));
    private final List<MultipartFile> upload = List.of(new MockMultipartFile("files", "a.png", "image/png", new byte[]{1}));

    { doReturn(DETAIL).when(service).detail(TICKET); }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private void signedInAs(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("user@test.invalid", null, AuthorityUtils.NO_AUTHORITIES));
        when(identities.find("user@test.invalid", null, false)).thenReturn(new SupportTicketActor(OWNER, role, "Người dùng"));
    }

    // ---------- Xác định người thao tác và người nhận (SupportTicketActorResolver) ----------

    @Test @DisplayName("UTCID01: Học viên đã đăng nhập -> nhận diện là người gửi yêu cầu")
    void utcid01_learner() {
        signedInAs("ROLE_LEARNER");
        var actor = resolver.current(false);
        assertTrue(actor.requester());
        assertEquals("learner", actor.viewRole());
    }

    @Test @DisplayName("UTCID02: Chưa đăng nhập -> 401 'Vui lòng đăng nhập để tiếp tục.'")
    void utcid02_notLoggedIn() {
        assertEquals("Vui lòng đăng nhập để tiếp tục.", fails(401, () -> resolver.current(false)).getMessage());
    }

    @Test @DisplayName("UTCID03: Tài khoản Quản trị viên / Cán bộ học vụ -> 403, không dùng được chức năng hỗ trợ")
    void utcid03_otherRole() {
        signedInAs("ROLE_ADMIN");
        assertEquals("Tài khoản của bạn không thuộc bộ phận hỗ trợ hoặc người gửi yêu cầu.", fails(403, () -> resolver.current(false)).getMessage());
    }

    @Test @DisplayName("UTCID04: Người nhận chuyển cấp là Quản lý còn hoạt động -> hợp lệ")
    void utcid04_validRecipient() {
        when(identities.find(null, MANAGER, true)).thenReturn(new SupportTicketActor(MANAGER, "ROLE_MANAGER", "Quản lý A"));
        assertDoesNotThrow(() -> resolver.recipient(MANAGER, "ROLE_MANAGER"));
    }

    @Test @DisplayName("UTCID05: Người nhận không phải Quản lý -> 400 'Người nhận không còn hoạt động hoặc không phù hợp.'")
    void utcid05_wrongRole() {
        when(identities.find(null, MANAGER, true)).thenReturn(new SupportTicketActor(MANAGER, "ROLE_CS_STAFF", "Nhân viên"));
        assertEquals(RECIPIENT_INVALID, fails(400, () -> resolver.recipient(MANAGER, "ROLE_MANAGER")).getMessage());
    }

    @Test @DisplayName("UTCID06: Người nhận đã bị khóa (kho dữ liệu báo 403) -> 400")
    void utcid06_lockedRecipient() {
        when(identities.find(null, MANAGER, true)).thenThrow(new BusinessException(403, "Tài khoản đã bị khóa."));
        assertEquals(RECIPIENT_INVALID, fails(400, () -> resolver.recipient(MANAGER, "ROLE_MANAGER")).getMessage());
    }

    @Test @DisplayName("UTCID07: Nhân viên hỗ trợ lấy danh sách Quản lý để chuyển cấp -> trả danh sách")
    void utcid07_csListsManagers() {
        signedInAs("ROLE_CS_STAFF");
        when(identities.candidates("ROLE_MANAGER")).thenReturn(List.of(Map.of("full_name", "Quản lý A")));
        assertEquals(1, resolver.candidates(true).size());
    }

    @Test @DisplayName("UTCID08: Quản lý lấy danh sách Quản lý -> 403 'Bạn không có quyền xem danh sách này.'")
    void utcid08_managerListsManagers() {
        signedInAs("ROLE_MANAGER");
        assertEquals("Bạn không có quyền xem danh sách này.", fails(403, () -> resolver.candidates(true)).getMessage());
    }

    // ---------- Điều phối thao tác từ giao diện (SupportTicketServiceImpl) ----------

    @Test @DisplayName("UTCID09: Học viên gửi yêu cầu kèm tệp -> kiểm tra tệp, tạo yêu cầu, trả chi tiết yêu cầu mới")
    void utcid09_create() {
        as(LEARNER_ACTOR);
        var r = new Create("Tiêu đề", "ACCOUNT", "Nội dung", null, null, null);
        when(commands.create(eq(r), any())).thenReturn(TICKET);
        assertEquals(DETAIL, service.create(r, upload));
        verify(files).validate(upload);
    }

    @Test @DisplayName("UTCID10: Nhân viên hỗ trợ gửi yêu cầu -> 403 ngay, không kiểm tra tệp")
    void utcid10_staffCreate() {
        as(CS_ACTOR);
        assertEquals("Chỉ học viên và gia sư được gửi yêu cầu hỗ trợ.",
                fails(403, () -> service.create(new Create("T", "ACCOUNT", "N", null, null, null), upload)).getMessage());
        verifyNoInteractions(files, commands);
    }

    @Test @DisplayName("UTCID11: Quản lý gửi trao đổi công khai kèm tệp -> 403, không kiểm tra / lưu tệp")
    void utcid11_managerMessage() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        assertEquals(NO_PERMISSION, fails(403, () -> service.message(TICKET, new Message(VERSION, "Nội dung"), upload)).getMessage());
        verifyNoInteractions(files, commands);
    }

    @Test @DisplayName("UTCID12: Thao tác xử lý (nhận, giải quyết…) -> chạy nghiệp vụ rồi trả chi tiết mới nhất")
    void utcid12_command() {
        var cmd = cmd(VERSION);
        assertEquals(DETAIL, service.command(TICKET, "claim", cmd));
        verify(commands).command(TICKET, "claim", cmd);
    }

    @Test @DisplayName("UTCID13: Lấy vai trò hiển thị của Quản lý -> chỉ được quyết định, không gửi / không xử lý")
    void utcid13_me() {
        as(MANAGER_ACTOR);
        var me = service.me();
        assertEquals("manager", me.get("viewRole"));
        assertEquals(true, me.get("canDecide"));
        assertEquals(false, me.get("canCreate"));
        assertEquals(false, me.get("canHandle"));
    }

    @Test @DisplayName("UTCID14: Gia sư lấy danh sách gói hội viên của mình để gắn vào yêu cầu -> trả danh sách")
    void utcid14_tutorContexts() {
        as(TUTOR_ACTOR);
        when(contexts.candidates("membership", OWNER, 0, 20)).thenReturn(Map.of("items", List.of()));
        assertEquals(Map.of("items", List.of()), service.contexts("membership", 0, 20));
    }

    @Test @DisplayName("UTCID15: Nhân viên lấy danh sách thông tin để gắn -> 403 'Chỉ người gửi được chọn thông tin liên quan.'")
    void utcid15_staffContexts() {
        as(CS_ACTOR);
        assertEquals("Chỉ người gửi được chọn thông tin liên quan.", fails(403, () -> service.contexts("booking", 0, 20)).getMessage());
    }

    @Test @DisplayName("UTCID16: Nhân viên xem thông tin liên quan đã gắn của yêu cầu -> trả danh sách")
    void utcid16_context() {
        as(CS_ACTOR);
        var t = ticket("IN_PROGRESS", CS, null);
        when(contexts.detail(t)).thenReturn(List.of(Map.of("type", "booking")));
        assertEquals(1, service.context(TICKET).size());
    }
}
