package com.kizuna.features.ticket.repository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ghi chú nội bộ của yêu cầu hỗ trợ (dòng ticket_audit_events có event_type = INTERNAL_NOTE).
 * Chỉ nhân viên hỗ trợ và Quản lý đọc/ghi; tách khỏi ticket_messages để không bao giờ lộ cho người gửi.
 */
@Repository
public class TicketInternalNoteRepository {
    /** Giới hạn số ghi chú trả về một lần (đủ cho một yêu cầu hỗ trợ). */
    public static final int MAX_NOTES = 300;

    private final JdbcTemplate jdbc;

    public TicketInternalNoteRepository(@Qualifier("ticketJdbc") JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Map<String, Object>> list(UUID ticket) {
        return jdbc.queryForList("SELECT n.event_id AS note_id,n.note AS note_text,n.occurred_at AS created_at,n.actor_user_id AS author_id,u.full_name AS author_name,r.role_name AS author_role"
                + " FROM ticket_audit_events n JOIN users u ON u.user_id=n.actor_user_id JOIN roles r ON r.role_id=u.role_id"
                + " WHERE n.ticket_id=? AND n.event_type='INTERNAL_NOTE' ORDER BY n.occurred_at,n.event_id LIMIT " + MAX_NOTES, ticket);
    }

    public UUID add(UUID ticket, UUID author, String text) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO ticket_audit_events(event_id,ticket_id,actor_user_id,event_type,ticket_version,before_values,after_values,note)"
                + " SELECT ?,ticket_id,?,'INTERNAL_NOTE',version,'{}'::jsonb,'{}'::jsonb,? FROM support_tickets WHERE ticket_id=?", id, author, text, ticket);
        return id;
    }
}
