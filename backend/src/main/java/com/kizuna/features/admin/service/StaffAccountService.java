package com.kizuna.features.admin.service;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.dto.StaffAccountRequests.*;
import com.kizuna.features.admin.repository.StaffAccountRepository;
import com.kizuna.features.admin.repository.StaffAccountRepository.Account;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service @RequiredArgsConstructor
public class StaffAccountService {
    private final StaffAccountRepository staff;
    private final OperationsActorResolver actors;
    private final OperationsCommandExecutor locks;
    private final StaffCredentialService credentials;
    private final com.kizuna.features.admin.repository.StaffCredentialRepository emails;
    private static final Map<String,String> EMAIL_STATES=Map.of("PENDING","Email đang chờ gửi","SENT","Đã gửi email","FAILED","Gửi email thất bại");
    private final Clock operationsClock;
    private final com.kizuna.core.repository.UserRepository users;
    static final Map<String,String> ROLES=Map.of("ROLE_ADMIN","Quản trị viên hệ thống","ROLE_MANAGER","Quản lý vận hành","ROLE_ACADEMIC_OFFICER","Cán bộ học vụ","ROLE_CS_STAFF","Chăm sóc khách hàng","ROLE_LEARNER","Học viên","ROLE_TUTOR","Gia sư");
    // Admin gán vai trò lúc tạo hoặc đổi khi sửa thông tin, chỉ trong ba vai trò nội bộ này; không cấp quyền Admin.
    private static final Set<String> CREATABLE_ROLES=Set.of("ROLE_MANAGER","ROLE_ACADEMIC_OFFICER","ROLE_CS_STAFF");
    private static final Map<String,String> STATES=Map.of("ACTIVE","Đang hoạt động","SUSPENDED","Tạm khóa","PENDING","Chờ kích hoạt","BANNED","Đã bị khóa","INACTIVE","Ngừng hoạt động");
    // Theo mô tả vai trò trong RoleEnum và quyền đang thực thi; thay đổi quyền thì cập nhật cùng lúc.
    private static final Map<String,List<String>> DUTIES=Map.of(
        "ROLE_ADMIN",List.of("Quản trị tài khoản nhân viên: tạo, nhập Excel, sửa thông tin, khóa và mở khóa","Gán và đổi vai trò nhân viên nội bộ","Cấu hình hệ thống và quản lý sự cố kỹ thuật","Xem thống kê, nhật ký, báo cáo và doanh thu"),
        "ROLE_MANAGER",List.of("Điều hành kinh doanh: xem doanh thu, gói hội viên và báo cáo tổng hợp","Quản lý người dùng: xem, tạm khóa và mở lại tài khoản học viên, gia sư","Xử lý yêu cầu hỗ trợ được chuyển lên","Không tạo, khóa tài khoản và không sửa cấu hình"),
        "ROLE_CS_STAFF",List.of("Tiếp nhận và giải quyết yêu cầu hỗ trợ, khiếu nại của học viên và gia sư","Hỏi thêm thông tin, hướng dẫn và ghi kết quả xử lý","Chuyển yêu cầu vượt thẩm quyền lên Quản lý"),
        "ROLE_ACADEMIC_OFFICER",List.of("Thẩm định hồ sơ, bằng cấp và chứng chỉ JLPT của gia sư","Kiểm duyệt, chuẩn hóa từ điển Kanji"),
        "ROLE_TUTOR",List.of("Quản lý hồ sơ, lịch dạy và lớp học trực tuyến","Nhận yêu cầu kết nối, dạy học thử","Giao và theo dõi bài tập của học viên","Đăng ký gói hội viên gia sư"),
        "ROLE_LEARNER",List.of("Tìm gia sư, gửi yêu cầu kết nối và đặt lịch học thử","Tham gia lớp học, làm bài tập","Luyện viết Kanji và học từ vựng, ngữ pháp","Gửi yêu cầu hỗ trợ khi cần"));
    public static final Map<String,String> ACTION_LABELS=Map.of("CREATE","Tạo nhân viên","UPDATE","Sửa thông tin","ROLE","Đổi vai trò","STATUS","Đổi trạng thái tài khoản","DELETE","Xóa tài khoản");
    static final String LOCKED_EMAIL_MESSAGE="Email này thuộc tài khoản nhân viên đang bị khóa. Hãy mở lại tài khoản đó thay vì tạo mới.";
    OffsetDateTime now() { return OffsetDateTime.now(operationsClock).truncatedTo(ChronoUnit.MICROS); }
    OffsetDateTime nextTime(Account account) { var time=now();return time.isAfter(account.updatedAt())?time:account.updatedAt().plusNanos(1000); }
    private Map<String,Object> view(Account a,UUID actor) {
        var result=new LinkedHashMap<String,Object>();
        result.put("userId",a.id());result.put("fullName",a.name());result.put("email",a.email());result.put("phone",a.phone());
        result.put("roleId",a.roleId());result.put("roleLabel",ROLES.get(a.role()));result.put("status",a.status());
        result.put("statusLabel",STATES.getOrDefault(a.status(),"Cần kiểm tra trạng thái"));result.put("updatedAt",a.updatedAt().toString());result.put("self",actor.equals(a.id()));result.put("deletable",!actor.equals(a.id())&&!a.role().equals("ROLE_ADMIN"));result.put("mustChangePassword",a.mustChangePassword());result.put("emailStatus",a.emailStatus());result.put("emailStatusLabel",a.emailStatus()==null?null:EMAIL_STATES.get(a.emailStatus()));result.put("emailSentAt",a.emailSentAt());return result;
    }
    @Transactional(readOnly=true,timeout=3)
    public Map<String,Object> list(String q,int page,int size) {
        var actor=actors.requireAdmin();int offset=OperationsValidation.page(page,size);
        if(q==null)q="";if(q.length()>200)throw BusinessException.invalid();
        return Map.of("items",staff.list(q.trim(),offset,size).stream().map(a->view(a,actor.userId())).toList(),"page",page,"size",size,"totalElements",staff.count(q.trim()),"emailCounts",emails.counts());
    }
    @Transactional(readOnly=true,timeout=3)
    public List<Map<String,Object>> roles() {
        actors.requireAdmin();return staff.roles().stream().map(r->Map.<String,Object>of("roleId",r[0],"label",ROLES.get((String)r[1]),"active",r[2],"staffAssignable",CREATABLE_ROLES.contains((String)r[1]),"internal",CREATABLE_ROLES.contains((String)r[1])||"ROLE_ADMIN".equals(r[1]),"accountCount",r[3],
            "capabilities",DUTIES.get((String)r[1]))).toList();
    }
    UUID beginWrite() {
        staff.serializeWrites();var actor=actors.requireAdmin();locks.lockAdmin(actor.userId());return actor.userId();
    }
    Account checked(UUID id,OffsetDateTime expected) {
        var a=staff.get(id,true);
        if(!a.updatedAt().toInstant().equals(expected.toInstant()))throw new BusinessException(409,"Tài khoản đã thay đổi. Vui lòng tải lại trước khi lưu.");return a;
    }
    private void uniqueEmail(String email,UUID id) {
        if(!staff.emailExists(email,id))return;
        if(staff.lockedStaffEmails(List.of(email)).contains(email))throw new BusinessException(400,LOCKED_EMAIL_MESSAGE);
        throw new BusinessException(400,"Email này đã được sử dụng. Vui lòng chọn email khác.");
    }
    /** Số điện thoại không được trùng tài khoản khác (quy tắc chung PhoneNumbers); id = tài khoản đang sửa hoặc id mới khi tạo. */
    void uniquePhone(String phone,UUID id) {
        if(phoneTaken(phone,id))throw new BusinessException(400,com.kizuna.core.util.PhoneNumbers.TAKEN_MESSAGE);
    }
    /** Nhập Excel báo lỗi theo dòng thay vì ném lỗi; id = null khi tài khoản chưa tạo. */
    boolean phoneTaken(String phone,UUID id) {
        return com.kizuna.core.util.PhoneNumbers.isUsedByOther(users,phone,id);
    }
    @Transactional(timeout=5)
    public Map<String,Object> create(Create r) {
        UUID actor=beginWrite(),id=UUID.randomUUID();String email=r.email().trim().toLowerCase(Locale.ROOT);uniqueEmail(email,id);uniquePhone(r.phone(),id);String createdRole=staff.activeRole(r.roleId());if(!CREATABLE_ROLES.contains(createdRole))throw new BusinessException(400,"Không cấp quyền Quản trị viên khi tạo tài khoản.");
        boolean manager=createdRole.equals("ROLE_MANAGER");String appointment=r.appointmentReason()==null?"":r.appointmentReason().trim();
        if(manager&&appointment.isEmpty())throw new BusinessException(400,"Vui lòng nhập lý do hoặc căn cứ bổ nhiệm Quản lý.");
        var time=now();
        // Mật khẩu tạm ghi cùng lúc với tài khoản; luồng gửi thư không sửa users nữa nên updated_at trả về vẫn đúng.
        var issued=credentials.prepare();
        staff.create(id,r.fullName().trim(),email,r.phone()==null?null:r.phone().trim(),r.roleId(),issued.hash(),time);
        staff.audit(actor,id,"CREATE",manager?"Tạo tài khoản Quản lý. Căn cứ: "+appointment:"Tạo tài khoản nhân viên",time);credentials.enqueue(id,actor,time,issued);return view(staff.get(id,false),actor);
    }
    @Transactional(timeout=5)
    public Map<String,Object> update(UUID id,Update r) {
        UUID actor=beginWrite();var a=checked(id,r.expectedUpdatedAt());String email=r.email().trim().toLowerCase(Locale.ROOT);
        if(actor.equals(id)&&!a.email().equalsIgnoreCase(email))throw new BusinessException(400,"Không đổi email của tài khoản đang sử dụng trong màn hình này.");
        uniqueEmail(email,id);uniquePhone(r.phone(),id);var time=nextTime(a);
        boolean roleChanged=r.roleId()!=null&&r.roleId()!=a.roleId();
        if(roleChanged){
            protect(a,actor,true);
            if(!CREATABLE_ROLES.contains(a.role()))throw new BusinessException(400,"Chỉ đổi vai trò cho nhân viên Quản lý, Cán bộ học vụ hoặc Chăm sóc khách hàng.");
            if(!CREATABLE_ROLES.contains(staff.activeRole(r.roleId())))throw new BusinessException(400,"Không cấp quyền Quản trị viên và chỉ chọn vai trò nhân viên nội bộ.");
        }
        staff.update(id,r.fullName().trim(),email,r.phone()==null?null:r.phone().trim(),time);
        if(roleChanged)staff.changeRole(id,r.roleId(),time);
        staff.audit(actor,id,roleChanged?"ROLE":"UPDATE",r.reason().trim(),time);return view(staff.get(id,false),actor);
    }
    /**
     * Cấp lại mật khẩu tạm qua email của chính nhân viên (Admin không thấy mật khẩu) và buộc đổi ở lần đăng nhập tới.
     * Nhân viên đã đổi mật khẩu (quên mật khẩu, không tự lấy lại được ở trang Đăng nhập) cũng được cấp lại, nhưng bắt buộc lý do.
     */
    @Transactional(timeout=5)
    public Map<String,Object> resendCredentials(UUID id,Resend r) {
        UUID actor=beginWrite();var a=checked(id,r.expectedUpdatedAt());
        if(actor.equals(id))throw new BusinessException(400,"Không cấp lại mật khẩu cho tài khoản đang sử dụng.");
        String reason=r.reason()==null?"":r.reason().trim();
        if(!a.mustChangePassword()&&reason.isEmpty())throw new BusinessException(400,"Vui lòng nhập lý do cấp lại mật khẩu.");
        if(!a.status().equals("ACTIVE"))throw new BusinessException(409,"Chỉ cấp lại cho tài khoản đang hoạt động.");
        var time=nextTime(a);var issued=credentials.prepare();
        staff.resetPassword(id,issued.hash(),time);staff.audit(actor,id,"UPDATE",a.mustChangePassword()?"Cấp lại mật khẩu tạm qua email":"Cấp lại mật khẩu tạm qua email (nhân viên quên mật khẩu): "+reason,time);
        credentials.enqueue(id,actor,time,issued);
        return view(staff.get(id,false),actor);
    }
    private void protect(Account a,UUID actor,boolean removesAdmin) {
        if(actor.equals(a.id()))throw new BusinessException(400,"Không thay đổi vai trò hoặc khóa chính tài khoản đang sử dụng.");
        if(removesAdmin&&a.role().equals("ROLE_ADMIN")&&a.status().equals("ACTIVE")&&a.roleActive()&&staff.activeAdmins()<=1)
            throw new BusinessException(400,"Cần giữ ít nhất một quản trị viên đang hoạt động.");
    }
    @Transactional(timeout=5)
    public Map<String,Object> status(UUID id,Command r) {
        UUID actor=beginWrite();var a=checked(id,r.expectedUpdatedAt());
        if(!Set.of("ACTIVE","SUSPENDED").contains(r.status()==null?"":r.status())||!Set.of("ACTIVE","SUSPENDED").contains(a.status()))throw BusinessException.invalid();
        protect(a,actor,!r.status().equals("ACTIVE"));if(r.status().equals("ACTIVE"))staff.activeRole(a.roleId());
        var time=nextTime(a);staff.changeStatus(id,r.status(),time);staff.audit(actor,id,"STATUS",r.reason().trim(),time);return view(staff.get(id,false),actor);
    }
    /**
     * Xóa mềm: ẩn khỏi danh sách, chặn đăng nhập (deleted_at + Tạm khóa), giữ nguyên lịch sử, yêu cầu hỗ trợ, nhật ký, giao dịch.
     * Không xóa chính mình và tài khoản Quản trị viên.
     * Nhật ký dùng hành động DELETE (database/seeds/fe11_fe12_review_fixes.sql). Phiên đăng nhập cũ bị từ chối ngay ở request kế tiếp
     * vì mỗi request đều đọc lại deleted_at và trạng thái tài khoản từ DB (JwtAuthenticationFilter, OperationsIdentityRepository).
     * Yêu cầu hỗ trợ đang dở của CS bị xóa sẽ hiện ở nhóm "Cần bàn giao" của Quản lý (FE-10 FR-022).
     */
    @Transactional(timeout=5)
    public Map<String,Object> delete(UUID id,Delete r) {
        UUID actor=beginWrite();var a=checked(id,r.expectedUpdatedAt());
        if(actor.equals(id))throw new BusinessException(400,"Không xóa chính tài khoản đang sử dụng.");
        if(a.role().equals("ROLE_ADMIN"))throw new BusinessException(400,"Không xóa tài khoản Quản trị viên.");
        var time=nextTime(a);
        staff.softDelete(id,time);
        staff.audit(actor,id,"DELETE",r.reason().trim(),time);
        return Map.of("userId",id,"deleted",true);
    }
    @Transactional(readOnly=true,timeout=3)
    public Map<String,Object> history(int page,int size) {
        actors.requireAdmin();int offset=OperationsValidation.page(page,size);
        return Map.of("items",staff.history(offset,size).stream().map(r->Map.of("actorName",r[0],"targetName",r[1],"actionLabel",ACTION_LABELS.get(r[2]),"reason",r[3],"occurredAt",r[4])).toList(),"page",page,"size",size,"totalElements",staff.historyCount());
    }
}
