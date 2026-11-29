package com.kizuna.features.ticket.unit;

import com.kizuna.features.ticket.repository.SupportTicketRepository.Page;
import com.kizuna.features.ticket.repository.TicketInternalNoteRepository;
import com.kizuna.features.ticket.service.SupportTicketProjection;
import com.kizuna.features.ticket.service.TicketAttachmentValidator;
import com.kizuna.features.ticket.service.impl.SupportTicketServiceImpl;

import java.time.OffsetDateTime;
import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Dùng chung cho unit test các hàm xem của FE-10 trong SupportTicketServiceImpl (danh sách, chi tiết, tổng quan, lịch sử…).
 * Repository là mock; quy tắc quyền (SupportTicketAccessPolicy) và chuyển nhãn (SupportTicketProjection) dùng bản thật.
 */
abstract class TicketServiceTestBase extends TicketUnitTestBase {
    final TicketInternalNoteRepository notes = mock(TicketInternalNoteRepository.class);
    final SupportTicketProjection projection = new SupportTicketProjection(policy);
    final TicketAttachmentValidator validator = mock(TicketAttachmentValidator.class);
    final SupportTicketServiceImpl service = new SupportTicketServiceImpl(notes, tickets, messages, attachments, audit, actors, policy,
            projection, contexts, executor, validator);

    /** Tham số câu lọc danh sách đã gửi xuống kho dữ liệu (where, args). */
    String lastWhere;
    List<Object> lastArgs;

    {
        when(tickets.listWithTotal(anyString(), anyList(), anyInt(), anyInt(), anyBoolean(), anyBoolean())).thenAnswer(call -> {
            lastWhere = call.getArgument(0); lastArgs = call.getArgument(1);
            return new Page(List.of(), 0);
        });
    }

    /** Một dòng yêu cầu như kho dữ liệu trả về. */
    static Map<String, Object> row(String status, String priority, OffsetDateTime waitingSince) {
        var r = new HashMap<String, Object>();
        r.put("ticket_id", TICKET); r.put("subject", "Không vào được lớp học"); r.put("category", "ACCOUNT"); r.put("priority", priority);
        r.put("status", status); r.put("user_id", OWNER); r.put("assigned_to", CS); r.put("escalated_to", null); r.put("version", VERSION);
        r.put("waiting_since", waitingSince); r.put("description_preview", "Tôi nhập đúng mật khẩu nhưng…");
        r.put("requester_name", "Học viên A"); r.put("requester_role", "ROLE_LEARNER"); r.put("assignee_name", "Nhân viên hỗ trợ");
        return r;
    }

    /** Kho dữ liệu trả về đúng các dòng này cho danh sách. */
    void rows(Map<String, Object>... rows) {
        when(tickets.listWithTotal(anyString(), anyList(), anyInt(), anyInt(), anyBoolean(), anyBoolean())).thenAnswer(call -> {
            lastWhere = call.getArgument(0); lastArgs = call.getArgument(1);
            return new Page(List.of(rows), rows.length);
        });
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> items(Map<String, Object> page) { return (List<Map<String, Object>>) page.get("items"); }
}
