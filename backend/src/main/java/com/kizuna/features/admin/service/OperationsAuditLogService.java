package com.kizuna.features.admin.service;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.repository.OperationsAuditLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
@Service @RequiredArgsConstructor
public class OperationsAuditLogService {
    private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Map<String,String> SOURCES=Map.of("CONFIG","Cấu hình","STAFF","Nhân sự","NOTIFY","Thông báo","USER","Người dùng");
    /** FE-12: Admin/Quản lý gửi thông báo (gồm gửi khẩn toàn hệ thống) và hủy thông báo hẹn giờ. */
    /** Nhãn các lần khóa / mở / cấm tài khoản học viên, gia sư (ghi trong system_audit_logs). */
    private static final Map<String,String> USER_ACTIONS = Map.of("SUSPEND", "Tạm khóa tài khoản", "REACTIVATE", "Mở lại tài khoản", "BAN", "Cấm tài khoản", "STATUS", "Đổi trạng thái tài khoản");
    private static final Map<String,String> ACCOUNT_STATUSES = Map.of("PENDING", "Chờ kích hoạt", "ACTIVE", "Đang hoạt động", "SUSPENDED", "Tạm khóa", "BANNED", "Bị cấm");
    /** "SUSPENDED>ACTIVE" → "Tạm khóa → Đang hoạt động"; dữ liệu thiếu thì chỉ ghi "Đã lưu". */
    static String statusChange(String raw) {
        if(raw==null||!raw.contains(">"))return "Đã lưu";
        var parts=raw.split(">",2);
        return ACCOUNT_STATUSES.getOrDefault(parts[0],parts[0])+" → "+ACCOUNT_STATUSES.getOrDefault(parts[1],parts[1]);
    }
    private static final Map<String,String> NOTIFY_ACTIONS=Map.of("SEND","Gửi thông báo","SCHEDULE","Hẹn giờ gửi thông báo","URGENT","Gửi thông báo khẩn toàn hệ thống","CANCEL","Hủy thông báo hẹn giờ");
    private final OperationsAuditLogRepository logs;
    private final OperationsActorResolver actors;
    @Transactional(readOnly=true,timeout=3)
    public Map<String,Object> list(String source,UUID actor,LocalDate from,LocalDate to,int page,int size) {
        actors.requireAdmin();int offset=OperationsValidation.page(page,size);
        if(source!=null)OperationsValidation.member(source,SOURCES.keySet());
        if(from!=null&&to!=null&&from.isAfter(to))throw BusinessException.invalid();
        var filter=new OperationsAuditLogRepository.Filter(source,actor,from==null?null:from.atStartOfDay(ZONE).toOffsetDateTime(),to==null?null:to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
        return Map.of("items",logs.list(filter,offset,size).stream().map(this::view).toList(),"page",page,"size",size,"totalElements",logs.count(filter));
    }
    private Map<String,Object> view(Object[] r) {
        String source=(String)r[0],action=(String)r[4];var item=new LinkedHashMap<String,Object>();
        item.put("eventId",r[1]);item.put("occurredAt",r[2]);item.put("actorDisplayName",r[3]);item.put("sourceLabel",SOURCES.get(source));
        item.put("actionLabel",switch(source){case "CONFIG"->"Cập nhật cấu hình";case "STAFF"->StaffAccountService.ACTION_LABELS.get(action);case "NOTIFY"->NOTIFY_ACTIONS.get(action);case "USER"->USER_ACTIONS.get(action);default->action;});
        item.put("targetLabel",r[5]);item.put("reason",r[6]);
        item.put("resultLabel",switch(source){case "CONFIG","NOTIFY"->(String)r[7];case "USER"->statusChange((String)r[7]);default->"Đã lưu";});
        return item;
    }
}
