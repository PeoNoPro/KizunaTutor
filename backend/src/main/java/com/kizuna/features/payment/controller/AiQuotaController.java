package com.kizuna.features.payment.controller;

import com.kizuna.core.dto.ApiResponse;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.service.AiQuotaService;
import com.kizuna.features.payment.service.CurrentUserAccessor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * FE-18: lượt AI hôm nay của người đang đăng nhập (contracts/membership-ai-quota-api.md mục 1). Mọi vai trò.
 */
@RestController
@RequestMapping("/api/ai-quota")
@CrossOrigin(origins = {"http://localhost:3000", "http://127.0.0.1:3000"})
public class AiQuotaController {

    private final AiQuotaService service;
    private final CurrentUserAccessor currentUser;

    public AiQuotaController(AiQuotaService service, CurrentUserAccessor currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<MembershipViews.AiQuotaView>> me() {
        return ResponseEntity.ok(ApiResponse.ok(service.getQuota(currentUser.requireLoggedIn())));
    }
}
