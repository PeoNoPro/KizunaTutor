package com.kizuna.features.auth;

import com.kizuna.features.auth.service.GoogleOAuthPendingStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("GoogleOAuthPendingStore Unit Tests")
class GoogleOAuthPendingStoreTest {

    private static Clock mutableClock(AtomicReference<Instant> nowRef) {
        return new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef.get();
            }
        };
    }

    @Test
    @DisplayName("create + peek chuẩn hóa email, giữ suggestedRole hợp lệ và không tiêu thụ token")
    void create_andPeek_returnsNormalizedUserWithoutConsuming() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-05T10:00:00Z"));
        GoogleOAuthPendingStore store = new GoogleOAuthPendingStore(mutableClock(now));

        String token = store.create("  New.Tutor@Gmail.COM ", "Trần Gia Sư", "https://pic.test/a.png", "ROLE_TUTOR");

        Optional<GoogleOAuthPendingStore.PendingGoogleOAuthUser> firstPeek = store.peek(token);
        Optional<GoogleOAuthPendingStore.PendingGoogleOAuthUser> secondPeek = store.peek(token);

        assertThat(firstPeek).isPresent();
        assertThat(firstPeek.get().email()).isEqualTo("new.tutor@gmail.com");
        assertThat(firstPeek.get().fullName()).isEqualTo("Trần Gia Sư");
        assertThat(firstPeek.get().avatarUrl()).isEqualTo("https://pic.test/a.png");
        assertThat(firstPeek.get().suggestedRole()).isEqualTo("ROLE_TUTOR");
        assertThat(firstPeek.get().expiresAt()).isEqualTo(Instant.parse("2026-12-05T10:10:00Z"));
        assertThat(secondPeek).isPresent();
    }

    @Test
    @DisplayName("suggestedRole ngoài whitelist (ROLE_ADMIN, rỗng, null) được chuẩn hóa thành null")
    void create_withDisallowedOrNullSuggestedRole_storesNullSuggestedRole() {
        GoogleOAuthPendingStore store = new GoogleOAuthPendingStore();

        String adminToken = store.create("a@gmail.com", "A", null, "ROLE_ADMIN");
        String blankToken = store.create("b@gmail.com", "B", null, "   ");
        String nullToken = store.create("c@gmail.com", "C", null, null);
        String learnerToken = store.create("d@gmail.com", "D", null, "ROLE_LEARNER");

        assertThat(store.peek(adminToken).orElseThrow().suggestedRole()).isNull();
        assertThat(store.peek(blankToken).orElseThrow().suggestedRole()).isNull();
        assertThat(store.peek(nullToken).orElseThrow().suggestedRole()).isNull();
        assertThat(store.peek(learnerToken).orElseThrow().suggestedRole()).isEqualTo("ROLE_LEARNER");
    }

    @Test
    @DisplayName("consume trả về dữ liệu đúng 1 lần duy nhất và xóa khỏi store")
    void consume_returnsEntryOnceAndRemovesIt() {
        GoogleOAuthPendingStore store = new GoogleOAuthPendingStore();
        String token = store.create("once@gmail.com", "Once User", null, null);

        Optional<GoogleOAuthPendingStore.PendingGoogleOAuthUser> consumed = store.consume(token);
        Optional<GoogleOAuthPendingStore.PendingGoogleOAuthUser> secondConsume = store.consume(token);
        Optional<GoogleOAuthPendingStore.PendingGoogleOAuthUser> afterPeek = store.peek(token);

        assertThat(consumed).isPresent();
        assertThat(consumed.get().email()).isEqualTo("once@gmail.com");
        assertThat(secondConsume).isEmpty();
        assertThat(afterPeek).isEmpty();
    }

    @Test
    @DisplayName("Sau TTL 10 phút -> peek và consume đều trả về empty")
    void peekAndConsume_afterTenMinutesTtl_returnsEmpty() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-05T10:00:00Z"));
        GoogleOAuthPendingStore store = new GoogleOAuthPendingStore(mutableClock(now));

        String token1 = store.create("expire1@gmail.com", "User 1", null, null);
        String token2 = store.create("expire2@gmail.com", "User 2", null, null);

        now.set(Instant.parse("2026-12-05T10:10:01Z"));

        assertThat(store.peek(token1)).isEmpty();
        assertThat(store.consume(token2)).isEmpty();
    }

    @Test
    @DisplayName("Token null/rỗng/không tồn tại trả empty; email rỗng khi create ném IllegalArgumentException")
    void invalidInputs_handledSafely() {
        GoogleOAuthPendingStore store = new GoogleOAuthPendingStore();

        assertThat(store.peek(null)).isEmpty();
        assertThat(store.peek("   ")).isEmpty();
        assertThat(store.peek("unknown-token")).isEmpty();
        assertThat(store.consume(null)).isEmpty();
        assertThat(store.consume("   ")).isEmpty();

        assertThatThrownBy(() -> store.create("  ", "Name", null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Mỗi lần create sinh token URL-safe ngẫu nhiên riêng biệt đủ độ dài bảo mật")
    void create_generatesDistinctUrlSafeTokens() {
        GoogleOAuthPendingStore store = new GoogleOAuthPendingStore();

        String t1 = store.create("same@gmail.com", "User", null, null);
        String t2 = store.create("same@gmail.com", "User", null, null);

        assertThat(t1).matches("^[A-Za-z0-9_-]{32,}$");
        assertThat(t2).matches("^[A-Za-z0-9_-]{32,}$");
        assertThat(t1).isNotEqualTo(t2);
    }
}
