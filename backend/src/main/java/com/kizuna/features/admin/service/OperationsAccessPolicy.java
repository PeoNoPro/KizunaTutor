package com.kizuna.features.admin.service;
import jakarta.servlet.http.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
/** Verify current identity before a controller can start a business-pool transaction. */
@Component @RequiredArgsConstructor
public class OperationsAccessPolicy implements HandlerInterceptor {
    private final OperationsActorResolver actors;
    @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) {
        String path=request.getRequestURI().substring(request.getContextPath().length());
        if(path.startsWith("/learner/policies")) actors.readerForShell("learner");
        else if(path.startsWith("/tutor/policies")) actors.readerForShell("tutor");
        else if(path.startsWith("/api/policies")) actors.requireReader();
        else if(path.equals("/api/admin/operations/management-report")) actors.requireReporter();
        else if(path.startsWith("/api/admin/operations/reports/business/") || path.equals("/api/admin/operations/dashboard/account-statistics")) actors.requireReporter();
        // FE-12: Admin và Quản lý gửi thông báo (service kiểm lại quyền).
        else if(path.equals("/api/admin/operations/notification-broadcasts") || path.startsWith("/api/admin/operations/notification-broadcasts/")) actors.requireBroadcaster();
        // Hồ sơ cá nhân (xem/sửa, lấy mã CSRF, đổi mật khẩu): mọi nhân viên nội bộ, không riêng Admin.
        else if(path.equals("/api/admin/operations/me") || path.equals("/api/admin/operations/profile")
                || path.startsWith("/api/admin/operations/profile/")) actors.requireStaff();
        else actors.requireAdmin();
        // Đổi mật khẩu (và lấy mã CSRF cho nó) vẫn mở khi tài khoản đang bị yêu cầu đổi mật khẩu.
        boolean passwordChange=path.equals("/api/admin/operations/profile/password") || path.equals("/api/admin/operations/profile/csrf");
        if(path.startsWith("/api/admin/operations/") && !passwordChange) actors.rejectPendingPasswordChange();
        return true;
    }
}
