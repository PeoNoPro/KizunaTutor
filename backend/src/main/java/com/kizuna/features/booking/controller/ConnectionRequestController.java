package com.kizuna.features.booking.controller;

import com.kizuna.core.dto.ApiResponse;
import com.kizuna.core.entity.User;
import com.kizuna.features.booking.dto.request.CreateConnectionRequestDTO;
import com.kizuna.features.booking.dto.request.RespondConnectionRequestDTO;
import com.kizuna.features.booking.dto.response.ConnectionRequestResponseDTO;
import com.kizuna.features.booking.service.ConnectionRequestService;
import com.kizuna.features.booking.service.TrialBookingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Kết nối gia sư trực tiếp (không cần học thử). */
@RestController
@RequestMapping({"/api/v1/connection-requests", "/api/connection-requests"})
@CrossOrigin(origins = {"http://localhost:3000", "http://127.0.0.1:3000"})
@RequiredArgsConstructor
public class ConnectionRequestController {

    private final ConnectionRequestService connectionRequestService;
    private final TrialBookingService trialBookingService;

    /**
     * Học viên còn đặt được học thử / gửi kết nối với gia sư này không, kèm lý do nếu không (trang gia sư khóa nút).
     * Cùng luật với lúc tạo: { trialBlockedReason, directBlockedReason }, null = được phép.
     */
    /** Lịch bận của học viên đang đăng nhập: { weekly: [...], trials: [...] } để lịch chọn giờ tô xám giờ bận. */
    @GetMapping("/my-schedule")
    @PreAuthorize("hasAuthority('ROLE_LEARNER')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> mySchedule() {
        return ResponseEntity.ok(ApiResponse.ok("OK", connectionRequestService.learnerSchedule(currentEmail())));
    }

    /** Trạng thái học viên với mọi gia sư có quan hệ (danh sách gia sư gắn nhãn): {tutorId: STUDYING | PENDING_DIRECT | TRIAL_OPEN}. */
    @GetMapping("/relations")
    @PreAuthorize("hasAuthority('ROLE_LEARNER')")
    public ResponseEntity<ApiResponse<Map<String, String>>> relations() {
        return ResponseEntity.ok(ApiResponse.ok("OK", connectionRequestService.relationsOfLearner(currentEmail())));
    }

    @GetMapping("/eligibility")
    @PreAuthorize("hasAuthority('ROLE_LEARNER')")
    public ResponseEntity<ApiResponse<Map<String, String>>> eligibility(@RequestParam UUID tutorId) {
        String email = currentEmail();
        Map<String, String> data = new LinkedHashMap<>();
        data.put("trialBlockedReason", trialBookingService.trialBlockReason(email, tutorId));
        data.put("directBlockedReason", connectionRequestService.directBlockReason(email, tutorId));
        data.put("status", connectionRequestService.relationStatus(email, tutorId));
        return ResponseEntity.ok(ApiResponse.ok("OK", data));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ROLE_LEARNER')")
    public ResponseEntity<ApiResponse<ConnectionRequestResponseDTO>> create(
            @Valid @RequestBody CreateConnectionRequestDTO request) {
        ConnectionRequestResponseDTO body = connectionRequestService.createDirectRequest(currentEmail(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Đã gửi yêu cầu kết nối. Vui lòng chờ gia sư phản hồi.", body));
    }

    @GetMapping("/my-requests")
    @PreAuthorize("hasAnyAuthority('ROLE_LEARNER', 'ROLE_TUTOR')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> myRequests(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<ConnectionRequestResponseDTO> result =
                connectionRequestService.getMyDirectRequests(currentEmail(), status, page, size);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", result.getContent());
        data.put("totalItems", result.getTotalElements());
        data.put("totalPages", result.getTotalPages());
        data.put("currentPage", result.getNumber());
        return ResponseEntity.ok(ApiResponse.ok("Lấy danh sách yêu cầu kết nối thành công", data));
    }

    @PutMapping("/{requestId}/respond")
    @PreAuthorize("hasAuthority('ROLE_TUTOR')")
    public ResponseEntity<ApiResponse<ConnectionRequestResponseDTO>> respond(
            @PathVariable UUID requestId,
            @Valid @RequestBody RespondConnectionRequestDTO request) {
        ConnectionRequestResponseDTO body = connectionRequestService.respond(currentEmail(), requestId, request);
        String message = switch (body.getStatus()) {
            case "ACCEPTED" -> "Đã đồng ý kết nối với học viên. Bạn có thể tạo lớp học chính thức.";
            case "RESCHEDULE_REQUESTED" -> "Đã gửi đề nghị đổi giờ cho học viên.";
            default -> "Đã từ chối yêu cầu kết nối.";
        };
        return ResponseEntity.ok(ApiResponse.ok(message, body));
    }

    @PutMapping("/{requestId}/cancel")
    @PreAuthorize("hasAuthority('ROLE_LEARNER')")
    public ResponseEntity<ApiResponse<ConnectionRequestResponseDTO>> cancel(@PathVariable UUID requestId) {
        ConnectionRequestResponseDTO body = connectionRequestService.cancel(currentEmail(), requestId);
        return ResponseEntity.ok(ApiResponse.ok("Đã hủy yêu cầu kết nối.", body));
    }

    private String currentEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            Object principal = auth.getPrincipal();
            if (principal instanceof User user && user.getEmail() != null) return user.getEmail();
            if (principal instanceof UserDetails details) return details.getUsername();
            if (principal instanceof String email && !email.isBlank() && !"anonymousUser".equals(email)) return email;
        }
        throw new InsufficientAuthenticationException("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
    }
}
