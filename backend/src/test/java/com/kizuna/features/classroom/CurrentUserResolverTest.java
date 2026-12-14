package com.kizuna.features.classroom;

import com.kizuna.core.entity.*;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.core.repository.TutorRepository;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.security.JwtTokenProvider;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.classroom.util.CurrentUserResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CurrentUserResolverTest {

    private JwtTokenProvider jwt;
    private UserRepository users;
    private TutorRepository tutors;
    private LearnerRepository learners;
    private CurrentUserResolver resolver;

    @BeforeEach
    void setUp() {
        jwt = mock(JwtTokenProvider.class);
        users = mock(UserRepository.class);
        tutors = mock(TutorRepository.class);
        learners = mock(LearnerRepository.class);
        resolver = new CurrentUserResolver(jwt, users, tutors, learners);
    }

    private User user(String role) {
        return User.builder().userId(UUID.randomUUID()).email("a@b.vn").fullName("A")
                .role(Role.builder().roleName(role).build()).build();
    }

    private void tokenFor(User u) {
        when(jwt.validateToken("tok")).thenReturn(true);
        when(jwt.getEmailFromToken("tok")).thenReturn(u.getEmail());
        when(users.findByEmail(u.getEmail())).thenReturn(Optional.of(u));
    }

    private void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .extracting(e -> ((ClassroomException) e).getStatus()).isEqualTo(status);
    }

    @Test
    void missingOrMalformedHeaderIsUnauthorized() {
        assertStatus(() -> resolver.resolve(null), HttpStatus.UNAUTHORIZED);
        assertStatus(() -> resolver.resolve("Basic abc"), HttpStatus.UNAUTHORIZED);
        assertStatus(() -> resolver.resolve("Bearer "), HttpStatus.UNAUTHORIZED);
    }

    /** NFR: tài khoản bị khóa / cấm / xóa giữa chừng → 401 kèm mã ACCOUNT_BLOCKED để giao diện đăng xuất kèm lý do. */
    @Test
    void blockedOrDeletedAccountIsUnauthorizedWithAccountBlockedCode() {
        for (UserAccountStatus status : new UserAccountStatus[]{
                UserAccountStatus.SUSPENDED, UserAccountStatus.BANNED, UserAccountStatus.LOCKED}) {
            User u = user("ROLE_LEARNER");
            u.setAccountStatus(status);
            tokenFor(u);
            assertBlocked(() -> resolver.resolve("Bearer tok"));
        }
        User deleted = user("ROLE_TUTOR");
        deleted.setAccountStatus(UserAccountStatus.ACTIVE);
        deleted.setDeletedAt(java.time.OffsetDateTime.now());
        tokenFor(deleted);
        assertBlocked(() -> resolver.resolve("Bearer tok"));
    }

    private void assertBlocked(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .satisfies(e -> {
                    ClassroomException ce = (ClassroomException) e;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(ce.getCode()).isEqualTo("ACCOUNT_BLOCKED");
                });
    }

}
