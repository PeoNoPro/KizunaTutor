package com.kizuna.core.exception;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.time.OffsetDateTime;
import java.util.Map;
/**
 * Xử lý lỗi dùng chung cho mọi controller: chỉ trả thông điệp tiếng Việt, không lộ tên exception.
 * Thứ tự HIGHEST_PRECEDENCE + 1 để handler riêng của feature (vd VerificationExceptionHandler, chỉ áp cho
 * controller của nó, khai báo HIGHEST_PRECEDENCE) được ưu tiên; nếu bằng nhau, handler Exception.class ở đây
 * sẽ nuốt lỗi nghiệp vụ của feature thành 503.
 */
@Slf4j
@RestControllerAdvice @Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class GlobalExceptionHandler {
    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<?> conflictException(ConflictException e) {
        return error(409, e.getMessage() != null ? e.getMessage() : "Xung đột dữ liệu hoặc trùng lặp yêu cầu");
    }
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<?> uploadLimit(Exception e) { return error(413,"Tệp đính kèm vượt dung lượng cho phép. Mỗi tệp tối đa 10 MB, tối đa 5 tệp mỗi lần gửi."); }
    @ExceptionHandler(BusinessException.class) public ResponseEntity<?> business(BusinessException e) { return error(e.status(),e.getMessage()); }
    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<?> badRequest(BadRequestException e) { return error(400,e.getMessage()!=null?e.getMessage():"Yêu cầu không hợp lệ"); }
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<?> notFound(ResourceNotFoundException e) { return error(404,e.getMessage()!=null?e.getMessage():"Không tìm thấy dữ liệu yêu cầu"); }
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<?> badCredentials(BadCredentialsException e) { return error(401,"Email hoặc mật khẩu không chính xác"); }
    /**
     * @PreAuthorize từ chối: người chưa đăng nhập (không token / token hết hạn) hoặc tài khoản bị khóa → 401,
     * giống route do SecurityConfig bảo vệ (RestAuthErrorHandlers); đã đăng nhập mà không đủ quyền → 403.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<?> forbidden(AccessDeniedException e, jakarta.servlet.http.HttpServletRequest request) {
        if (com.kizuna.core.security.JwtAuthenticationFilter.isBlockedAccount(request)) {
            return ResponseEntity.status(401).body(Map.of(
                    "success", false,
                    "code", "ACCOUNT_BLOCKED",
                    "message", com.kizuna.core.security.JwtAuthenticationFilter.BLOCKED_ACCOUNT_MESSAGE,
                    "timestamp", OffsetDateTime.now()));
        }
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()
                || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return error(401, "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
        }
        return error(403,"Bạn không có quyền thực hiện thao tác này.");
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ResponseEntity<?> input(Exception e) { return error(400,"Vui lòng kiểm tra thông tin đã nhập."); }
    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    public ResponseEntity<?> validation(org.springframework.web.bind.MethodArgumentNotValidException e) {
        var fields=e.getBindingResult().getFieldErrors().stream().map(f->Map.of("field",f.getField(),"message",f.getDefaultMessage()==null?"Thông tin chưa hợp lệ.":f.getDefaultMessage())).toList();
        // Trang đăng nhập/đăng ký hiển thị trực tiếp "message" nên trả lỗi của trường đầu tiên.
        String message=fields.isEmpty()?"Vui lòng kiểm tra thông tin đã nhập.":fields.get(0).get("message");
        return ResponseEntity.badRequest().body(Map.of("success",false,"message",message,"fieldErrors",fields,"timestamp",OffsetDateTime.now()));
    }
    @ExceptionHandler({OptimisticLockingFailureException.class,CannotAcquireLockException.class})
    public ResponseEntity<?> conflict(Exception e) { return error(409,"Dữ liệu đang được thay đổi. Vui lòng tải lại trước khi lưu."); }
    @ExceptionHandler(Exception.class) public ResponseEntity<?> unavailable(Exception e) {
        // Ràng buộc chống trùng lịch trong database (schedule_entries, migration 025) bị vi phạm: báo 409 dễ hiểu
        String overlap=scheduleOverlapMessage(e);
        if (overlap!=null) return error(409,overlap);
        // Lỗi chuẩn của Spring MVC (sai đường dẫn, sai phương thức…) giữ đúng mã trạng thái.
        if (e instanceof ErrorResponse framework && framework.getStatusCode().is4xxClientError()) {
            int status=framework.getStatusCode().value();
            return error(status,status==404?"Không tìm thấy nội dung bạn yêu cầu.":"Vui lòng kiểm tra thông tin đã nhập.");
        }
        log.error("Lỗi không xử lý được", e);
        return error(503,"Tạm thời chưa tải được dữ liệu. Vui lòng thử lại sau.");
    }
    @ExceptionHandler(ServiceUnavailableException.class)
    public ResponseEntity<?> serviceUnavailable(ServiceUnavailableException e) {
        return error(503,e.getMessage()!=null?e.getMessage():"Dịch vụ đang tạm thời không khả dụng. Vui lòng thử lại sau.");
    }
    /**
     * Lỗi do ràng buộc EXCLUDE của bảng schedule_entries (SQLSTATE 23P01): hai buổi học chồng lên nhau.
     * Trả câu thông báo cho người dùng, hoặc null nếu không phải lỗi này.
     */
    static String scheduleOverlapMessage(Throwable e) {
        for (Throwable t=e; t!=null; t=t.getCause()==t?null:t.getCause()) {
            if (t instanceof java.sql.SQLException sql && "23P01".equals(sql.getSQLState())) {
                String text=String.valueOf(sql.getMessage());
                if (text.contains("ex_schedule_entries_learner_overlap")) {
                    return "Bạn đã có một buổi học khác trùng giờ này. Vui lòng chọn giờ khác.";
                }
                return "Giờ này vừa có lịch khác. Vui lòng tải lại lịch và chọn giờ khác.";
            }
        }
        return null;
    }
    private ResponseEntity<?> error(int status,String message) {
        return ResponseEntity.status(status).body(Map.of("success",false,"message",message,"timestamp",OffsetDateTime.now()));
    }
}
