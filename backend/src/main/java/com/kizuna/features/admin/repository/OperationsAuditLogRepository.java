package com.kizuna.features.admin.repository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import java.time.OffsetDateTime;
import java.util.*;
/**
 * Hợp nhất các nguồn lịch sử chỉ đọc (cấu hình, nhân sự, lịch ca CS, thông báo, người dùng); chỉ chọn cột đã làm sạch, không lấy nội dung điều tra hay giá trị bí mật.
 * Nhóm "Người dùng": các lần khóa/mở/cấm tài khoản học viên, gia sư ghi trong system_audit_logs
 * (USER_ACCOUNT_STATUS_CHANGE của trang Quản lý người dùng: fromStatus/toStatus; USER_STATUS_CHANGE của trang hồ sơ: previousStatus/newStatus).
 * Nhóm "Nhân sự" (STAFF_*) và "Cấu hình" (SYSTEM_SETTING_CHANGE) cũng nằm trong system_audit_logs.
 */
@Repository @RequiredArgsConstructor
public class OperationsAuditLogRepository {
    private static final String EVENTS="""
        SELECT 'CONFIG' AS source,e.event_id,e.occurred_at,e.actor_id,a.full_name AS actor_name,'UPDATE' AS action,'Cấu hình đặt học thử' AS target,e.reason,
               'Thời lượng '||b.duration_minutes||' → '||r.duration_minutes||' phút, đặt trước '||b.min_advance_hours||' → '||r.min_advance_hours||' giờ' AS result,NULL::text AS state,NULL::uuid AS incident_id
        FROM configuration_audit_events e JOIN users a ON a.user_id=e.actor_id
        JOIN booking_policy_revisions b ON b.revision_id=e.before_revision_id JOIN booking_policy_revisions r ON r.revision_id=e.revision_id
        UNION ALL
        SELECT 'STAFF',e.log_id,e.created_at,e.actor_user_id,a.full_name,substr(e.action_type,7),t.full_name,e.details->>'reason',NULL,NULL,NULL
        FROM system_audit_logs e JOIN users a ON a.user_id=e.actor_user_id JOIN users t ON t.user_id=e.target_id
        WHERE e.action_type IN ('STAFF_CREATE','STAFF_UPDATE','STAFF_ROLE','STAFF_STATUS','STAFF_DELETE')
        UNION ALL
        SELECT 'CONFIG',e.log_id,e.created_at,e.actor_user_id,a.full_name,'UPDATE',CASE e.details->>'settingKey' WHEN 'STAFF_MAIL_SENDER_EMAIL' THEN 'Tài khoản email gửi thư hệ thống' WHEN 'AI_PROVIDER_MODEL' THEN 'AI hỗ trợ học tập' ELSE 'Lưu trữ đám mây' END,e.details->>'reason',(e.details->>'before')||' → '||(e.details->>'after'),NULL,NULL
        FROM system_audit_logs e JOIN users a ON a.user_id=e.actor_user_id
        WHERE e.action_type='SYSTEM_SETTING_CHANGE' AND e.details->>'settingKey' IN ('STAFF_MAIL_SENDER_EMAIL','AI_PROVIDER_MODEL','CLOUD_STORAGE')
        UNION ALL
        SELECT 'USER',l.log_id,l.created_at,l.actor_user_id,a.full_name,
               CASE coalesce(l.details->>'toStatus',l.details->>'newStatus') WHEN 'SUSPENDED' THEN 'SUSPEND' WHEN 'ACTIVE' THEN 'REACTIVATE' WHEN 'BANNED' THEN 'BAN' ELSE 'STATUS' END,
               t.full_name||' ('||t.email||')',l.details->>'reason',
               coalesce(l.details->>'fromStatus',l.details->>'previousStatus')||'>'||coalesce(l.details->>'toStatus',l.details->>'newStatus'),NULL,NULL
        FROM system_audit_logs l JOIN users a ON a.user_id=l.actor_user_id JOIN users t ON t.user_id=l.target_id
        WHERE l.action_type IN ('USER_ACCOUNT_STATUS_CHANGE','USER_STATUS_CHANGE')
        UNION ALL
        SELECT 'NOTIFY',d.dispatch_id,d.created_at,d.creator_id,a.full_name,
               CASE WHEN d.urgent THEN 'URGENT' WHEN d.scheduled_at IS NOT NULL THEN 'SCHEDULE' ELSE 'SEND' END,d.title,NULL,
               CASE d.target_mode WHEN 'ALL' THEN 'Toàn hệ thống' ELSE 'Theo vai trò' END||' · '||replace(replace(array_to_string(d.channels,', '),'IN_APP','Trong ứng dụng'),'EMAIL','Email'),NULL,NULL
        FROM notification_dispatches d JOIN users a ON a.user_id=d.creator_id WHERE d.origin='ADMIN'
        UNION ALL
        SELECT 'NOTIFY',md5(d.dispatch_id::text||':cancel')::uuid,d.cancelled_at,d.cancelled_by,a.full_name,'CANCEL',d.title,NULL,'Đã hủy, không gửi',NULL,NULL
        FROM notification_dispatches d JOIN users a ON a.user_id=d.cancelled_by WHERE d.cancelled_at IS NOT NULL
        """;
    private final EntityManager em;
    public record Filter(String source,UUID actor,OffsetDateTime from,OffsetDateTime toExclusive) {
        String where() {
            var parts=new ArrayList<String>();
            if(source!=null)parts.add("source=:source");
            if(actor!=null)parts.add("actor_id=:actor");
            if(from!=null)parts.add("occurred_at>=:from");
            if(toExclusive!=null)parts.add("occurred_at<:to");
            return parts.isEmpty()?"":" WHERE "+String.join(" AND ",parts);
        }
        void bind(jakarta.persistence.Query query) {
            if(source!=null)query.setParameter("source",source);
            if(actor!=null)query.setParameter("actor",actor);
            if(from!=null)query.setParameter("from",from);
            if(toExclusive!=null)query.setParameter("to",toExclusive);
        }
    }
    @SuppressWarnings("unchecked")
    public List<Object[]> list(Filter filter,int offset,int size) {
        var query=em.createNativeQuery("SELECT source,event_id,occurred_at,actor_name,action,target,reason,result,state,incident_id FROM ("+EVENTS+") log"+filter.where()+" ORDER BY occurred_at DESC,event_id DESC");
        filter.bind(query);return query.setFirstResult(offset).setMaxResults(size).getResultList();
    }
    public long count(Filter filter) {
        var query=em.createNativeQuery("SELECT count(*) FROM ("+EVENTS+") log"+filter.where());
        filter.bind(query);return ((Number)query.getSingleResult()).longValue();
    }
}
