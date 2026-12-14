package com.kizuna.features.auth.service;

import com.kizuna.core.entity.RoleEnum;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lưu trữ tạm thời (in-memory, TTL 10 phút, dùng 1 lần) thông tin tài khoản Gmail mới
 * đang chờ người dùng chọn vai trò Học viên hoặc Gia sư sau bước xác thực Google OAuth2.
 */
@Component
public class GoogleOAuthPendingStore {

    private static final Duration PENDING_TTL = Duration.ofMinutes(10);
    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final int EVICTION_THRESHOLD = 1000;

    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, PendingGoogleOAuthUser> entries = new ConcurrentHashMap<>();

    public GoogleOAuthPendingStore() {
        this(Clock.systemUTC());
    }

    public GoogleOAuthPendingStore(Clock clock) {
        this.clock = clock;
    }

    public record PendingGoogleOAuthUser(
            String email,
            String fullName,
            String avatarUrl,
            String suggestedRole,
            Instant expiresAt
    ) {
    }

    public String create(String email, String fullName, String avatarUrl, String suggestedRole) {
        String cleanEmail = email == null ? "" : email.trim().toLowerCase();
        if (cleanEmail.isBlank()) {
            throw new IllegalArgumentException("Email không được để trống khi tạo phiên chờ Google OAuth.");
        }

        Instant now = Instant.now(clock);
        if (entries.size() >= EVICTION_THRESHOLD) {
            entries.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt()));
        }

        String token = generateOpaqueToken();
        PendingGoogleOAuthUser pending = new PendingGoogleOAuthUser(
                cleanEmail,
                fullName,
                avatarUrl,
                normalizeSuggestedRole(suggestedRole),
                now.plus(PENDING_TTL)
        );
        entries.put(token, pending);
        return token;
    }

    public Optional<PendingGoogleOAuthUser> peek(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String trimmed = token.trim();
        PendingGoogleOAuthUser entry = entries.get(trimmed);
        if (entry == null) {
            return Optional.empty();
        }
        if (Instant.now(clock).isAfter(entry.expiresAt())) {
            entries.remove(trimmed, entry);
            return Optional.empty();
        }
        return Optional.of(entry);
    }

    public Optional<PendingGoogleOAuthUser> consume(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        PendingGoogleOAuthUser entry = entries.remove(token.trim());
        if (entry == null || Instant.now(clock).isAfter(entry.expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(entry);
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String normalizeSuggestedRole(String role) {
        if (RoleEnum.ROLE_TUTOR.name().equals(role)) {
            return RoleEnum.ROLE_TUTOR.name();
        }
        if (RoleEnum.ROLE_LEARNER.name().equals(role)) {
            return RoleEnum.ROLE_LEARNER.name();
        }
        return null;
    }
}
