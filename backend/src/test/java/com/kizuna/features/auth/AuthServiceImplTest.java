package com.kizuna.features.auth;

import com.kizuna.core.entity.*;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.core.repository.RoleRepository;
import com.kizuna.core.repository.TutorRepository;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.security.JwtTokenProvider;
import com.kizuna.features.auth.dto.request.FirstTimePasswordChangeRequest;
import com.kizuna.features.auth.dto.request.LoginRequest;
import com.kizuna.features.auth.dto.request.RegisterRequest;
import com.kizuna.features.auth.dto.request.ResetPasswordRequest;
import com.kizuna.features.auth.dto.request.VerifyOtpRequest;
import com.kizuna.features.auth.dto.response.GoogleOAuthPendingInfoResponse;
import com.kizuna.features.auth.dto.response.LoginResponse;
import com.kizuna.features.auth.dto.response.PendingRegistration;
import com.kizuna.features.auth.dto.response.UserSummaryDto;
import com.kizuna.features.auth.service.EmailService;
import com.kizuna.features.auth.service.GoogleOAuthPendingStore;
import com.kizuna.features.auth.service.OtpService;
import com.kizuna.features.auth.service.impl.AuthServiceImpl;
import jakarta.mail.internet.MimeMessage;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit Test Suite for AuthServiceImpl.
 * Covers FEATURE 1: AUTHENTICATION & AUTHORIZATION (UC-01, UC-02, UC-02.OTP, UC-03, UC-04, UC-05).
 * Follows AAA (Arrange - Act - Assert) and Clean Code principles with 100% mocked dependencies.
 */
class AuthServiceImplTest {

    private UserRepository userRepository;
    private RoleRepository roleRepository;
    private LearnerRepository learnerRepository;
    private TutorRepository tutorRepository;
    private PasswordEncoder passwordEncoder;
    private JwtTokenProvider tokenProvider;
    private OtpService otpService;
    private EmailService emailService;
    private JavaMailSender mailSender;
    private GoogleOAuthPendingStore googleOAuthPendingStore;
    private HttpServletResponse httpServletResponse;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        userRepository = Mockito.mock(UserRepository.class);
        roleRepository = Mockito.mock(RoleRepository.class);
        learnerRepository = Mockito.mock(LearnerRepository.class);
        tutorRepository = Mockito.mock(TutorRepository.class);
        passwordEncoder = Mockito.mock(PasswordEncoder.class);
        tokenProvider = Mockito.mock(JwtTokenProvider.class);
        otpService = Mockito.mock(OtpService.class);
        emailService = Mockito.mock(EmailService.class);
        mailSender = Mockito.mock(JavaMailSender.class);
        googleOAuthPendingStore = new GoogleOAuthPendingStore();
        httpServletResponse = Mockito.mock(HttpServletResponse.class);

        authService = new AuthServiceImpl(
                userRepository,
                roleRepository,
                learnerRepository,
                tutorRepository,
                passwordEncoder,
                tokenProvider,
                otpService,
                emailService,
                mailSender,
                googleOAuthPendingStore
        );

        ReflectionTestUtils.setField(authService, "senderEmail", "kizunatutor@gmail.com");
        ReflectionTestUtils.setField(authService, "senderName", "KizunaTutor");
    }

    private User buildUser(String email, String roleName, UserAccountStatus status, boolean mustChangePassword) {
        Role role = Role.builder().roleName(roleName).build();
        return User.builder()
                .userId(java.util.UUID.randomUUID())
                .email(email)
                .fullName("Nguyen Van A")
                .passwordHash("$2a$10$hashedPassword")
                .role(role)
                .accountStatus(status)
                .mustChangePassword(mustChangePassword)
                .avatarUrl("https://kizuna.vn/avatar.png")
                .build();
    }

    // =========================================================================
    // UC-01: ĐĂNG NHẬP HỆ THỐNG (LOG IN)
    // =========================================================================
    @Nested
    @DisplayName("UC-01: Đăng nhập hệ thống (login)")
    class LoginTests {

        @ParameterizedTest(name = "Role {0} should redirect to {1}")
        @CsvSource({
                "ROLE_ADMIN, /admin/dashboard",
                "ROLE_MANAGER, /manager/dashboard",
                "ROLE_CS_STAFF, /cs/dashboard",
                "ROLE_ACADEMIC_OFFICER, /academic/dashboard",
                "ROLE_TUTOR, /tutor/dashboard",
                "ROLE_LEARNER, /pages/home/"
        })
        @DisplayName("Happy Path: Đăng nhập thành công với 6 vai trò và điều hướng Dashboard chính xác")
        void login_happyPath_shouldSucceedAndRedirectCorrectDashboard(String roleName, String expectedDashboard) {
            // [Arrange] Given a valid active user with role and matching password
            String email = "user." + roleName.toLowerCase() + "@kizuna.vn";
            String rawPassword = "Password123@";
            User user = buildUser(email, roleName, UserAccountStatus.ACTIVE, false);

            LoginRequest request = LoginRequest.builder()
                    .email(email)
                    .password(rawPassword)
                    .build();

            when(userRepository.findByEmail(email.toLowerCase())).thenReturn(Optional.of(user));
            when(passwordEncoder.matches(rawPassword, user.getPasswordHash())).thenReturn(true);
            when(tokenProvider.generateToken(user)).thenReturn("mocked.jwt.token." + roleName);

            // [Act] When calling login
            LoginResponse response = authService.login(request, httpServletResponse);

            // [Assert] Then login succeeds, returns JWT, sets HTTP-only cookie, and redirects to role dashboard
            assertNotNull(response);
            assertEquals("mocked.jwt.token." + roleName, response.getToken());
            assertEquals(expectedDashboard, response.getRedirectUrl());
            assertFalse(response.isMustChangePassword());
            assertEquals(email, response.getUser().getEmail());

            ArgumentCaptor<Cookie> cookieCaptor = ArgumentCaptor.forClass(Cookie.class);
            verify(httpServletResponse, times(1)).addCookie(cookieCaptor.capture());
            Cookie cookie = cookieCaptor.getValue();
            assertEquals("access_token", cookie.getName());
            assertEquals("mocked.jwt.token." + roleName, cookie.getValue());
            assertTrue(cookie.isHttpOnly());
            assertEquals("/", cookie.getPath());
        }

        @Test
        @DisplayName("Edge Case: Người dùng đăng nhập có cờ mustChangePassword = true (Kích hoạt flow đổi mật khẩu bắt buộc)")
        void login_whenMustChangePasswordIsTrue_shouldReturnFlagInResponse() {
            // [Arrange] Given user with mustChangePassword = true
            String email = "firsttime@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, true);
            LoginRequest request = LoginRequest.builder().email(email).password("Pass123").build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("Pass123", user.getPasswordHash())).thenReturn(true);
            when(tokenProvider.generateToken(user)).thenReturn("token.mustchange");

            // [Act] When calling login
            LoginResponse response = authService.login(request, httpServletResponse);

            // [Assert] Then mustChangePassword in response should be true
            assertNotNull(response);
            assertTrue(response.isMustChangePassword());
            assertTrue(response.getUser().isMustChangePassword());
        }

        @Test
        @DisplayName("Abnormal Case: Email không tồn tại trong hệ thống -> Ném BadRequestException")
        void login_whenEmailNotFound_shouldThrowBadRequestException() {
            // [Arrange] Given email not registered
            LoginRequest request = LoginRequest.builder()
                    .email("unknown@kizuna.vn")
                    .password("Password123")
                    .build();
            when(userRepository.findByEmail("unknown@kizuna.vn")).thenReturn(Optional.empty());

            // [Act & Assert] When calling login -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.login(request, httpServletResponse));
            assertEquals("Tài khoản hoặc mật khẩu không chính xác", ex.getMessage());
            verify(passwordEncoder, never()).matches(anyString(), anyString());
        }

        @Test
        @DisplayName("Abnormal Case: Mật khẩu nhập sai -> Ném BadRequestException")
        void login_whenPasswordMismatch_shouldThrowBadRequestException() {
            // [Arrange] Given valid user but incorrect password
            String email = "learner@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);
            LoginRequest request = LoginRequest.builder()
                    .email(email)
                    .password("WrongPassword999")
                    .build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("WrongPassword999", user.getPasswordHash())).thenReturn(false);

            // [Act & Assert] When calling login -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.login(request, httpServletResponse));
            assertEquals("Tài khoản hoặc mật khẩu không chính xác. Bạn còn 4 lần thử trước khi tài khoản bị tạm khóa 3 phút.", ex.getMessage());
            verify(tokenProvider, never()).generateToken(any());
        }

        @Test
        @DisplayName("Abnormal Case: Tài khoản bị khóa (BANNED/INACTIVE) -> Chặn đăng nhập với mã 403 Forbidden")
        void login_whenAccountNotActive_shouldThrowBusinessException() {
            // [Arrange] Given user with status BANNED
            String email = "banned@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.BANNED, false);
            LoginRequest request = LoginRequest.builder().email(email).password("Pass123").build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("Pass123", user.getPasswordHash())).thenReturn(true);

            // [Act & Assert] When calling login -> Throws BusinessException (403)
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.login(request, httpServletResponse));
            assertThat(ex.status()).isEqualTo(403);
            assertThat(ex.getMessage()).contains("Tài khoản của bạn hiện đang bị tạm khóa/cấm");
            verify(tokenProvider, never()).generateToken(any());
        }
    }

    // =========================================================================
    // UC-02: ĐĂNG KÝ TÀI KHOẢN (GỬI OTP)
    // =========================================================================
    @Nested
    @DisplayName("UC-02: Đăng ký tài khoản - Gửi OTP (initiateRegistration)")
    class RegistrationInitiateTests {

        @Test
        @DisplayName("Happy Path: Gửi OTP thành công cho email chưa đăng ký")
        void initiateRegistration_happyPath_shouldGenerateOtpAndSendEmail() {
            // [Arrange] Given valid RegisterRequest for new user
            RegisterRequest request = RegisterRequest.builder()
                    .fullName("Yamada Taro")
                    .email("taro@gmail.com")
                    .password("SecurePass123")
                    .role("ROLE_LEARNER")
                    .targetJlpt("N3")
                    .build();

            when(userRepository.findByEmail("taro@gmail.com")).thenReturn(Optional.empty());
            when(passwordEncoder.encode("SecurePass123")).thenReturn("hashed-pwd-taro");
            when(otpService.generateAndSaveOtp(eq("taro@gmail.com"), eq("Yamada Taro"), eq("hashed-pwd-taro"), eq("ROLE_LEARNER"), eq("N3")))
                    .thenReturn("654321");

            // [Act] When calling initiateRegistration
            assertDoesNotThrow(() -> authService.initiateRegistration(request));

            // [Assert] Then OTP is generated and emailService is called
            verify(emailService, times(1)).sendRegistrationOtpEmail("taro@gmail.com", "Yamada Taro", "654321");
        }

        @Test
        @DisplayName("Abnormal Case: Email đã được sử dụng trong hệ thống -> Báo lỗi BadRequestException")
        void initiateRegistration_whenEmailAlreadyExists_shouldThrowBadRequestException() {
            // [Arrange] Given email already exists
            RegisterRequest request = RegisterRequest.builder()
                    .fullName("Duplicate User")
                    .email("exist@gmail.com")
                    .password("Pass1234")
                    .role("ROLE_LEARNER")
                    .build();

            when(userRepository.findByEmail("exist@gmail.com")).thenReturn(Optional.of(buildUser("exist@gmail.com", "ROLE_LEARNER", UserAccountStatus.ACTIVE, false)));

            // [Act & Assert] When calling initiateRegistration -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.initiateRegistration(request));
            assertThat(ex.getMessage()).contains("Địa chỉ email này đã được đăng ký");
            verify(otpService, never()).generateAndSaveOtp(anyString(), anyString(), anyString(), anyString(), anyString());
            verify(emailService, never()).sendRegistrationOtpEmail(anyString(), anyString(), anyString());
        }

        @Test
        @DisplayName("UTCID02 (Normal): Đăng ký vai trò Gia sư (ROLE_TUTOR) với trình độ JLPT N1 thành công")
        void initiateRegistration_whenTutorRoleWithJlptN1_shouldGenerateOtp() {
            RegisterRequest request = RegisterRequest.builder()
                    .fullName("Nguyen Sensei")
                    .email("sensei@kizuna.vn")
                    .password("TutorPass123")
                    .role("ROLE_TUTOR")
                    .targetJlpt("N1")
                    .build();

            when(userRepository.findByEmail("sensei@kizuna.vn")).thenReturn(Optional.empty());
            when(passwordEncoder.encode("TutorPass123")).thenReturn("hashed-pwd-sensei");
            when(otpService.generateAndSaveOtp(eq("sensei@kizuna.vn"), eq("Nguyen Sensei"), eq("hashed-pwd-sensei"), eq("ROLE_TUTOR"), eq("N1")))
                    .thenReturn("987654");

            assertDoesNotThrow(() -> authService.initiateRegistration(request));
            verify(emailService, times(1)).sendRegistrationOtpEmail("sensei@kizuna.vn", "Nguyen Sensei", "987654");
        }
    }

    // =========================================================================
    // UC-02.OTP: XÁC THỰC OTP & KÍCH HOẠT TÀI KHOẢN (completeRegistration)
    // =========================================================================
    @Nested
    @DisplayName("UC-02.OTP: Xác thực OTP & Kích hoạt tài khoản (completeRegistration)")
    class CompleteRegistrationTests {

        @Test
        @DisplayName("Happy Path: Xác thực OTP thành công cho vai trò ROLE_LEARNER -> Tạo User & Learner profile")
        void completeRegistration_whenLearnerRole_shouldCreateUserAndLearnerProfile() {
            // [Arrange] Given valid VerifyOtpRequest and valid pending registration
            VerifyOtpRequest request = VerifyOtpRequest.builder()
                    .email("learner@gmail.com")
                    .otp("123456")
                    .build();

            PendingRegistration pending = PendingRegistration.builder()
                    .email("learner@gmail.com")
                    .fullName("Tran Van Hoc")
                    .passwordHash("hashed-pw-123")
                    .role("ROLE_LEARNER")
                    .targetJlpt("N2")
                    .build();

            Role learnerRole = Role.builder().roleName("ROLE_LEARNER").build();

            when(otpService.verifyOtp("learner@gmail.com", "123456")).thenReturn(pending);
            when(userRepository.findByEmail("learner@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_LEARNER")).thenReturn(Optional.of(learnerRole));
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User u = inv.getArgument(0);
                u.setUserId(java.util.UUID.randomUUID());
                return u;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt.token.learner");

            // [Act] When completeRegistration is executed
            LoginResponse response = authService.completeRegistration(request);

            // [Assert] Then user is saved, Learner entity created, JWT token generated
            assertNotNull(response);
            assertEquals("jwt.token.learner", response.getToken());
            assertEquals("/pages/home/", response.getRedirectUrl());
            verify(learnerRepository, times(1)).save(any(Learner.class));
            verify(tutorRepository, never()).save(any(Tutor.class));
        }

        @Test
        @DisplayName("Happy Path: Xác thực OTP thành công cho vai trò ROLE_TUTOR -> Tạo User & Tutor profile APPROVED")
        void completeRegistration_whenTutorRole_shouldCreateUserAndTutorProfile() {
            // [Arrange] Given valid VerifyOtpRequest for ROLE_TUTOR
            VerifyOtpRequest request = VerifyOtpRequest.builder()
                    .email("tutor@gmail.com")
                    .otp("888999")
                    .build();

            PendingRegistration pending = PendingRegistration.builder()
                    .email("tutor@gmail.com")
                    .fullName("Le Sensei")
                    .passwordHash("hashed-pw-sensei")
                    .role("ROLE_TUTOR")
                    .build();

            Role tutorRole = Role.builder().roleName("ROLE_TUTOR").build();

            when(otpService.verifyOtp("tutor@gmail.com", "888999")).thenReturn(pending);
            when(userRepository.findByEmail("tutor@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_TUTOR")).thenReturn(Optional.of(tutorRole));
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User u = inv.getArgument(0);
                u.setUserId(java.util.UUID.randomUUID());
                return u;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt.token.tutor");

            // [Act] When completeRegistration is called
            LoginResponse response = authService.completeRegistration(request);

            // [Assert] Then Tutor entity is created and saved
            assertNotNull(response);
            assertEquals("jwt.token.tutor", response.getToken());
            assertEquals("/tutor/dashboard", response.getRedirectUrl());
            verify(tutorRepository, times(1)).save(any(Tutor.class));
            verify(learnerRepository, never()).save(any(Learner.class));
        }

        @Test
        @DisplayName("Abnormal Case: Email đã được kích hoạt trước khi xác thực OTP -> Báo lỗi BadRequestException")
        void completeRegistration_whenEmailAlreadyRegistered_shouldThrowBadRequestException() {
            // [Arrange] Given user already present in DB
            VerifyOtpRequest request = VerifyOtpRequest.builder()
                    .email("existing@kizuna.vn")
                    .otp("112233")
                    .build();

            PendingRegistration pending = PendingRegistration.builder()
                    .email("existing@kizuna.vn")
                    .fullName("Existing User")
                    .role("ROLE_LEARNER")
                    .build();

            when(otpService.verifyOtp("existing@kizuna.vn", "112233")).thenReturn(pending);
            when(userRepository.findByEmail("existing@kizuna.vn")).thenReturn(Optional.of(buildUser("existing@kizuna.vn", "ROLE_LEARNER", UserAccountStatus.ACTIVE, false)));

            // [Act & Assert] When calling completeRegistration -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.completeRegistration(request));
            assertThat(ex.getMessage()).contains("Tài khoản đã được đăng ký trước đó");
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("UTCID03 (Abnormal): Phiên đăng ký không tồn tại hoặc đã hết hạn -> Ném BadRequestException")
        void completeRegistration_whenPendingNotFoundOrExpired_shouldThrowBadRequestException() {
            VerifyOtpRequest request = VerifyOtpRequest.builder()
                    .email("expired@kizuna.vn")
                    .otp("999999")
                    .build();

            when(otpService.verifyOtp("expired@kizuna.vn", "999999"))
                    .thenThrow(new BadRequestException("Yêu cầu xác thực không tồn tại hoặc đã hết hiệu lực"));

            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.completeRegistration(request));
            assertThat(ex.getMessage()).contains("Yêu cầu xác thực không tồn tại hoặc đã hết hiệu lực");
            verify(userRepository, never()).save(any());
        }
    }

    // =========================================================================
    // UC-03: ĐĂNG XUẤT (LOG OUT)
    // =========================================================================
    @Nested
    @DisplayName("UC-03: Đăng xuất hệ thống (logout)")
    class LogoutTests {

        @Test
        @DisplayName("Happy Path: Xóa Cookie access_token với maxAge = 0")
        void logout_happyPath_shouldClearAccessTokenCookie() {
            // [Arrange] HttpServletResponse is provided

            // [Act] When calling logout
            authService.logout(httpServletResponse);

            // [Assert] Then access_token cookie is expired with maxAge 0
            ArgumentCaptor<Cookie> cookieCaptor = ArgumentCaptor.forClass(Cookie.class);
            verify(httpServletResponse, times(1)).addCookie(cookieCaptor.capture());
            Cookie expiredCookie = cookieCaptor.getValue();
            assertEquals("access_token", expiredCookie.getName());
            assertEquals("", expiredCookie.getValue());
            assertEquals(0, expiredCookie.getMaxAge());
            assertEquals("/", expiredCookie.getPath());
        }

        @Test
        @DisplayName("Edge Case: Gọi logout với HttpServletResponse = null không gây NullPointerException")
        void logout_whenResponseIsNull_shouldNotThrow() {
            assertDoesNotThrow(() -> authService.logout(null));
        }
    }

    // =========================================================================
    // UC-04: ĐỔI MẬT KHẨU (CHANGE PASSWORD)
    // =========================================================================
    @Nested
    @DisplayName("UC-04: Đổi mật khẩu lần đầu (changePasswordFirstTime)")
    class ChangePasswordFirstTimeTests {

        @Test
        @DisplayName("Happy Path: Đổi mật khẩu lần đầu thành công -> Cập nhật hash mới và tắt mustChangePassword")
        void changePasswordFirstTime_happyPath_shouldUpdateHashAndClearFlag() {
            // [Arrange] Given user with mustChangePassword = true
            String email = "firsttime@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, true);

            FirstTimePasswordChangeRequest request = FirstTimePasswordChangeRequest.builder()
                    .currentPassword("TempPass123")
                    .newPassword("MyNewSecret999@")
                    .confirmPassword("MyNewSecret999@")
                    .build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("TempPass123", user.getPasswordHash())).thenReturn(true);
            when(passwordEncoder.encode("MyNewSecret999@")).thenReturn("hashed-new-secret");

            // [Act] When calling changePasswordFirstTime
            Map<String, Object> result = authService.changePasswordFirstTime(request, email);

            // [Assert] Then user mustChangePassword is false and passwordHash is updated
            assertNotNull(result);
            assertTrue((Boolean) result.get("success"));
            assertFalse(user.isMustChangePassword());
            assertEquals("hashed-new-secret", user.getPasswordHash());
            verify(userRepository, times(1)).save(user);
        }

        @Test
        @DisplayName("Abnormal Case: Mật khẩu mới và xác nhận mật khẩu không khớp -> Báo lỗi BadRequestException")
        void changePasswordFirstTime_whenNewPasswordMismatch_shouldThrowBadRequestException() {
            // [Arrange] Given request with mismatched confirm password
            FirstTimePasswordChangeRequest request = FirstTimePasswordChangeRequest.builder()
                    .currentPassword("TempPass123")
                    .newPassword("NewPass123")
                    .confirmPassword("MismatchPass456")
                    .build();

            // [Act & Assert] When calling changePasswordFirstTime -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.changePasswordFirstTime(request, "user@kizuna.vn"));
            assertThat(ex.getMessage()).contains("Mật khẩu mới và mật khẩu xác nhận không trùng khớp");
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("Abnormal Case: Mật khẩu tạm thời hiện tại nhập không chính xác -> Báo lỗi BadRequestException")
        void changePasswordFirstTime_whenCurrentPasswordWrong_shouldThrowBadRequestException() {
            // [Arrange] Given user and invalid current password
            String email = "learner@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, true);

            FirstTimePasswordChangeRequest request = FirstTimePasswordChangeRequest.builder()
                    .currentPassword("WrongTemp123")
                    .newPassword("ValidNewPass123")
                    .confirmPassword("ValidNewPass123")
                    .build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("WrongTemp123", user.getPasswordHash())).thenReturn(false);

            // [Act & Assert] When calling changePasswordFirstTime -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.changePasswordFirstTime(request, email));
            assertThat(ex.getMessage()).contains("Mật khẩu tạm thời hiện tại không chính xác");
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("UTCID04 (Abnormal): Tài khoản người dùng không tồn tại -> Ném ResourceNotFoundException")
        void changePasswordFirstTime_whenUserNotFound_shouldThrowResourceNotFoundException() {
            String email = "notfound@kizuna.vn";
            FirstTimePasswordChangeRequest request = FirstTimePasswordChangeRequest.builder()
                    .currentPassword("TempPass123")
                    .newPassword("ValidNewPass123")
                    .confirmPassword("ValidNewPass123")
                    .build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.empty());

            assertThrows(com.kizuna.core.exception.ResourceNotFoundException.class,
                    () -> authService.changePasswordFirstTime(request, email));
            verify(userRepository, never()).save(any());
        }
    }

    // =========================================================================
    // UC-05A: YÊU CẦU CẤP LẠI MẬT KHẨU TẠM QUA EMAIL (resetPasswordAndSendEmail)
    // =========================================================================
    @Nested
    @DisplayName("UC-05A: Yêu cầu cấp lại mật khẩu tạm qua email (resetPasswordAndSendEmail)")
    class ResetPasswordInitiateTests {

        @Test
        @DisplayName("UTCID01 (Normal): Cấp mật khẩu ngẫu nhiên và gửi email cho Học viên/Gia sư")
        void resetPasswordAndSendEmail_whenLearnerOrTutor_shouldGeneratePasswordAndSendEmail() {
            String email = "learner-reset@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.encode(anyString())).thenReturn("hashed-new-temp");
            when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((jakarta.mail.Session) null));

            assertDoesNotThrow(() -> authService.resetPasswordAndSendEmail(email));

            assertEquals("hashed-new-temp", user.getPasswordHash());
            verify(userRepository, times(1)).save(user);
            verify(mailSender, times(1)).send(any(MimeMessage.class));
        }

        @ParameterizedTest(name = "UTCID02 (Abnormal): Từ chối reset mật khẩu cho vai trò quản trị nội bộ {0} -> Ném BusinessException 403")
        @CsvSource({
                "ROLE_ADMIN",
                "ROLE_MANAGER",
                "ROLE_CS_STAFF",
                "ROLE_ACADEMIC_OFFICER"
        })
        void resetPasswordAndSendEmail_whenRestrictedStaffRole_shouldThrow403(String staffRole) {
            String email = "staff-" + staffRole.toLowerCase() + "@kizuna.vn";
            User staffUser = buildUser(email, staffRole, UserAccountStatus.ACTIVE, false);

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(staffUser));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.resetPasswordAndSendEmail(email));
            assertThat(ex.status()).isEqualTo(403);
            assertThat(ex.getMessage()).contains("không thể tự thực hiện quên mật khẩu");
            verify(mailSender, never()).send(any(MimeMessage.class));
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("UTCID03 (Normal - User Enumeration Prevention): Email không tồn tại -> Trả về bình thường không ném lỗi và không gửi email")
        void resetPasswordAndSendEmail_whenEmailNotExist_shouldReturnSilentlyWithoutSendingEmail() {
            String email = "notexist-reset@kizuna.vn";
            when(userRepository.findByEmail(email)).thenReturn(Optional.empty());

            assertDoesNotThrow(() -> authService.resetPasswordAndSendEmail(email));

            verify(mailSender, never()).send(any(MimeMessage.class));
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("UTCID04 (Boundary): Giới hạn tần suất trong 15 phút (tối đa 3 lần) -> Lần thứ 4 ném BusinessException 429")
        void resetPasswordAndSendEmail_whenRateLimitExceeded_shouldThrow429() {
            String email = "spam-reset@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.encode(anyString())).thenReturn("hashed-new-temp");
            when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((jakarta.mail.Session) null));

            // 3 lần đầu thực hiện bình thường (< 3 attempts)
            assertDoesNotThrow(() -> authService.resetPasswordAndSendEmail(email));
            assertDoesNotThrow(() -> authService.resetPasswordAndSendEmail(email));
            assertDoesNotThrow(() -> authService.resetPasswordAndSendEmail(email));

            // Lần thứ 4 (>= 3 attempts) -> Vượt rate limit ném 429
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.resetPasswordAndSendEmail(email));
            assertThat(ex.status()).isEqualTo(429);
            assertThat(ex.getMessage()).contains("quá nhiều lần");
        }
    }

    // =========================================================================
    // UC-05: ĐẶT LẠI MẬT KHẨU QUA MẬT KHẨU TẠM (resetPasswordWithTemporary)
    // =========================================================================
    @Nested
    @DisplayName("UC-05: Đặt lại mật khẩu với mật khẩu tạm (resetPasswordWithTemporary)")
    class ResetPasswordWithTemporaryTests {

        @Test
        @DisplayName("Happy Path: Khôi phục mật khẩu thành công bằng mật khẩu tạm cho Học viên/Gia sư")
        void resetPasswordWithTemporary_happyPath_shouldSucceed() {
            // [Arrange] Given valid request for learner
            String email = "learner@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);
            user.setPasswordHash("hashed-temp-pass");

            ResetPasswordRequest request = ResetPasswordRequest.builder()
                    .email(email)
                    .temporaryPassword("TempPass777")
                    .newPassword("BrandNewPass999")
                    .confirmPassword("BrandNewPass999")
                    .build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("TempPass777", "hashed-temp-pass")).thenReturn(true);
            when(passwordEncoder.encode("BrandNewPass999")).thenReturn("hashed-brand-new");

            // [Act] When calling resetPasswordWithTemporary
            assertDoesNotThrow(() -> authService.resetPasswordWithTemporary(request));

            // [Assert] Then user passwordHash is updated to hashed-brand-new
            assertEquals("hashed-brand-new", user.getPasswordHash());
            assertFalse(user.isMustChangePassword());
            verify(userRepository, times(1)).save(user);
        }

        @Test
        @DisplayName("Abnormal Case: Mật khẩu mới và mật khẩu xác nhận không khớp -> Ném BadRequestException")
        void resetPasswordWithTemporary_whenMismatchedPasswords_shouldThrowBadRequestException() {
            // [Arrange] Given mismatched new password
            ResetPasswordRequest request = ResetPasswordRequest.builder()
                    .email("learner@kizuna.vn")
                    .temporaryPassword("TempPass777")
                    .newPassword("PassA123")
                    .confirmPassword("PassB456")
                    .build();

            // [Act & Assert] When calling resetPasswordWithTemporary -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.resetPasswordWithTemporary(request));
            assertThat(ex.getMessage()).contains("Mật khẩu mới và mật khẩu xác minh không trùng khớp");
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("Abnormal Case: Mật khẩu tạm thời không khớp với hash lưu trong CSDL -> Ném BadRequestException")
        void resetPasswordWithTemporary_whenTemporaryPasswordIncorrect_shouldThrowBadRequestException() {
            // [Arrange] Given wrong temporary password
            String email = "learner@kizuna.vn";
            User user = buildUser(email, "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);

            ResetPasswordRequest request = ResetPasswordRequest.builder()
                    .email(email)
                    .temporaryPassword("WrongTemp")
                    .newPassword("ValidNewPass123")
                    .confirmPassword("ValidNewPass123")
                    .build();

            when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("WrongTemp", user.getPasswordHash())).thenReturn(false);

            // [Act & Assert] When calling resetPasswordWithTemporary -> Throws BadRequestException
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> authService.resetPasswordWithTemporary(request));
            assertThat(ex.getMessage()).contains("Email hoặc mật khẩu được cấp không chính xác");
            verify(userRepository, never()).save(any());
        }
    }

    // =========================================================================
    // UC-01.OAUTH2: ĐĂNG NHẬP / ĐĂNG KÝ BẰNG GOOGLE OAUTH2 THẬT
    // =========================================================================
    @Nested
    @DisplayName("UC-01.OAUTH2: Đăng nhập & tạo tài khoản qua Google (authenticateWithGoogle)")
    class GoogleOAuthTests {

        @Test
        @DisplayName("Normal Case: Tài khoản Gmail mới với ROLE_LEARNER -> Tạo User + Learner và trả JWT")
        void authenticateWithGoogle_newLearner_createsUserAndLearner() {
            Role learnerRole = Role.builder().roleName("ROLE_LEARNER").build();
            when(userRepository.findByEmail("new.learner@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_LEARNER")).thenReturn(Optional.of(learnerRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$randomEncoded");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User saved = inv.getArgument(0);
                saved.setUserId(java.util.UUID.randomUUID());
                return saved;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt-google-learner");

            LoginResponse result = authService.authenticateWithGoogle(
                    "New.Learner@gmail.com",
                    "Nguyễn Văn Học",
                    "https://lh3.googleusercontent.com/a/avatar.png",
                    "ROLE_LEARNER"
            );

            assertThat(result.getToken()).isEqualTo("jwt-google-learner");
            assertThat(result.getRedirectUrl()).isEqualTo("/pages/home/");
            assertThat(result.getUser().getEmail()).isEqualTo("new.learner@gmail.com");
            assertThat(result.getUser().getRole()).isEqualTo("ROLE_LEARNER");
            verify(learnerRepository, times(1)).save(any(Learner.class));
            verify(tutorRepository, never()).save(any(Tutor.class));
        }

        @Test
        @DisplayName("Normal Case: Tài khoản Gmail mới chọn ROLE_TUTOR -> Tạo User + Tutor (UNVERIFIED, FREE)")
        void authenticateWithGoogle_newTutor_createsUserAndTutor() {
            Role tutorRole = Role.builder().roleName("ROLE_TUTOR").build();
            when(userRepository.findByEmail("new.tutor@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_TUTOR")).thenReturn(Optional.of(tutorRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$randomEncoded");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User saved = inv.getArgument(0);
                saved.setUserId(java.util.UUID.randomUUID());
                return saved;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt-google-tutor");

            LoginResponse result = authService.authenticateWithGoogle(
                    "new.tutor@gmail.com",
                    "Trần Gia Sư",
                    "https://lh3.googleusercontent.com/a/tutor.png",
                    "ROLE_TUTOR"
            );

            assertThat(result.getToken()).isEqualTo("jwt-google-tutor");
            assertThat(result.getRedirectUrl()).isEqualTo("/tutor/dashboard");
            assertThat(result.getUser().getRole()).isEqualTo("ROLE_TUTOR");
            ArgumentCaptor<Tutor> tutorCaptor = ArgumentCaptor.forClass(Tutor.class);
            verify(tutorRepository, times(1)).save(tutorCaptor.capture());
            assertThat(tutorCaptor.getValue().getVerificationStatus())
                    .isEqualTo(com.kizuna.features.verification.entity.TutorVerificationStatus.UNVERIFIED);
            assertThat(tutorCaptor.getValue().getMembershipStatus())
                    .isEqualTo(com.kizuna.features.payment.entity.TutorMembershipStatus.FREE);
            verify(learnerRepository, never()).save(any(Learner.class));
        }

        @Test
        @DisplayName("Security Case: Truyền role ngoài whitelist (ROLE_ADMIN) -> Rơi về ROLE_LEARNER")
        void authenticateWithGoogle_disallowedRole_fallsBackToLearner() {
            Role learnerRole = Role.builder().roleName("ROLE_LEARNER").build();
            when(userRepository.findByEmail("attacker@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_LEARNER")).thenReturn(Optional.of(learnerRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$randomEncoded");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User saved = inv.getArgument(0);
                saved.setUserId(java.util.UUID.randomUUID());
                return saved;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt-safe");

            LoginResponse result = authService.authenticateWithGoogle(
                    "attacker@gmail.com",
                    "Attacker",
                    null,
                    "ROLE_ADMIN"
            );

            assertThat(result.getUser().getRole()).isEqualTo("ROLE_LEARNER");
            verify(roleRepository, never()).findByRoleName("ROLE_ADMIN");
            verify(learnerRepository, times(1)).save(any(Learner.class));
        }

        @Test
        @DisplayName("Normal Case: Email đã tồn tại (ROLE_TUTOR) -> Giữ nguyên role cũ và điền avatar nếu trống")
        void authenticateWithGoogle_existingUser_keepsExistingRoleAndFillsBlankAvatar() {
            User existingTutor = buildUser("existing.tutor@gmail.com", "ROLE_TUTOR", UserAccountStatus.ACTIVE, false);
            existingTutor.setAvatarUrl(null);
            when(userRepository.findByEmail("existing.tutor@gmail.com")).thenReturn(Optional.of(existingTutor));
            when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
            when(tokenProvider.generateToken(existingTutor)).thenReturn("jwt-existing");

            LoginResponse result = authService.authenticateWithGoogle(
                    "existing.tutor@gmail.com",
                    "Tên Mới Từ Google",
                    "https://lh3.googleusercontent.com/a/new-avatar.png",
                    "ROLE_LEARNER"
            );

            assertThat(result.getUser().getRole()).isEqualTo("ROLE_TUTOR");
            assertThat(result.getRedirectUrl()).isEqualTo("/tutor/dashboard");
            assertThat(existingTutor.getAvatarUrl()).isEqualTo("https://lh3.googleusercontent.com/a/new-avatar.png");
            verify(userRepository, times(1)).save(existingTutor);
            verify(learnerRepository, never()).save(any());
            verify(tutorRepository, never()).save(any());
        }

        @Test
        @DisplayName("Abnormal Case: Tài khoản đã bị khóa hoặc xóa mềm -> Ném BusinessException 403")
        void authenticateWithGoogle_blockedOrDeletedUser_throws403BusinessException() {
            User lockedUser = buildUser("locked@gmail.com", "ROLE_LEARNER", UserAccountStatus.LOCKED, false);
            when(userRepository.findByEmail("locked@gmail.com")).thenReturn(Optional.of(lockedUser));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.authenticateWithGoogle("locked@gmail.com", "Locked", null, "ROLE_LEARNER"));
            assertThat(ex.status()).isEqualTo(403);

            User deletedUser = buildUser("deleted@gmail.com", "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);
            deletedUser.setDeletedAt(java.time.OffsetDateTime.now());
            when(userRepository.findByEmail("deleted@gmail.com")).thenReturn(Optional.of(deletedUser));

            BusinessException deletedEx = assertThrows(BusinessException.class,
                    () -> authService.authenticateWithGoogle("deleted@gmail.com", "Deleted", null, "ROLE_LEARNER"));
            assertThat(deletedEx.status()).isEqualTo(403);
        }

        @Test
        @DisplayName("Boundary Case: Tên > 100 ký tự, avatar > 500 ký tự hoặc tên rỗng -> Cắt gọn an toàn theo cột DB")
        void authenticateWithGoogle_longNameAndAvatar_truncatesToColumnLimits() {
            Role learnerRole = Role.builder().roleName("ROLE_LEARNER").build();
            when(userRepository.findByEmail("boundary@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_LEARNER")).thenReturn(Optional.of(learnerRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$randomEncoded");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User saved = inv.getArgument(0);
                saved.setUserId(java.util.UUID.randomUUID());
                return saved;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt-boundary");

            String longName = "A".repeat(150);
            String longAvatar = "https://example.com/" + "x".repeat(600);

            authService.authenticateWithGoogle("boundary@gmail.com", longName, longAvatar, "ROLE_LEARNER");

            ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
            verify(userRepository, times(1)).save(userCaptor.capture());
            assertThat(userCaptor.getValue().getFullName().length()).isEqualTo(100);
            assertThat(userCaptor.getValue().getAvatarUrl().length()).isEqualTo(500);

            when(userRepository.findByEmail("blankname@gmail.com")).thenReturn(Optional.empty());
            authService.authenticateWithGoogle("blankname@gmail.com", "   ", null, "ROLE_LEARNER");
            verify(userRepository, times(2)).save(userCaptor.capture());
            assertThat(userCaptor.getValue().getFullName()).isEqualTo("Học Viên Kizuna");
        }
    }

    @Nested
    @DisplayName("Google OAuth2 Deferred Role Selection (Pending -> Complete)")
    class GoogleOAuthRoleSelectionTests {

        @Test
        @DisplayName("authenticateExistingGoogleUser: Gmail mới chưa có trong DB -> trả Optional.empty(), không tạo User/Learner/Tutor")
        void authenticateExistingGoogleUser_whenUserMissing_returnsEmptyWithoutCreatingUser() {
            when(userRepository.findByEmail("brandnew@gmail.com")).thenReturn(Optional.empty());

            Optional<LoginResponse> result = authService.authenticateExistingGoogleUser(
                    "BrandNew@Gmail.com", "https://lh3.googleusercontent.com/pic.png");

            assertThat(result).isEmpty();
            verify(userRepository, never()).save(any());
            verify(learnerRepository, never()).save(any());
            verify(tutorRepository, never()).save(any());
            verify(tokenProvider, never()).generateToken(any());
        }

        @Test
        @DisplayName("authenticateExistingGoogleUser: Gmail đã là ROLE_TUTOR -> đăng nhập thẳng và điền avatar nếu trống")
        void authenticateExistingGoogleUser_whenExistingTutorActive_returnsLoginResponseAndFillsBlankAvatar() {
            User existingTutor = buildUser("tutor.old@gmail.com", "ROLE_TUTOR", UserAccountStatus.ACTIVE, false);
            existingTutor.setAvatarUrl(null);
            when(userRepository.findByEmail("tutor.old@gmail.com")).thenReturn(Optional.of(existingTutor));
            when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
            when(tokenProvider.generateToken(existingTutor)).thenReturn("jwt-existing-tutor");

            Optional<LoginResponse> result = authService.authenticateExistingGoogleUser(
                    "tutor.old@gmail.com", "https://lh3.googleusercontent.com/new.png");

            assertThat(result).isPresent();
            assertThat(result.get().getToken()).isEqualTo("jwt-existing-tutor");
            assertThat(result.get().getUser().getRole()).isEqualTo("ROLE_TUTOR");
            assertThat(result.get().getRedirectUrl()).isEqualTo("/tutor/dashboard");
            assertThat(existingTutor.getAvatarUrl()).isEqualTo("https://lh3.googleusercontent.com/new.png");
            verify(userRepository, times(1)).save(existingTutor);
        }

        @Test
        @DisplayName("authenticateExistingGoogleUser: Tài khoản bị khóa/xóa mềm -> ném BusinessException 403")
        void authenticateExistingGoogleUser_whenBlockedOrDeleted_throws403BusinessException() {
            User lockedUser = buildUser("locked.oauth@gmail.com", "ROLE_LEARNER", UserAccountStatus.LOCKED, false);
            when(userRepository.findByEmail("locked.oauth@gmail.com")).thenReturn(Optional.of(lockedUser));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.authenticateExistingGoogleUser("locked.oauth@gmail.com", null));
            assertThat(ex.status()).isEqualTo(403);
        }

        @Test
        @DisplayName("getPendingGoogleRegistration: Token hợp lệ trả về valid=true và suggestedRole")
        void getPendingGoogleRegistration_whenValid_returnsSuggestedRole() {
            String tutorToken = googleOAuthPendingStore.create("t@gmail.com", "Tutor", null, "ROLE_TUTOR");
            String noneToken = googleOAuthPendingStore.create("n@gmail.com", "None", null, null);

            GoogleOAuthPendingInfoResponse tutorInfo = authService.getPendingGoogleRegistration(tutorToken);
            GoogleOAuthPendingInfoResponse noneInfo = authService.getPendingGoogleRegistration(noneToken);

            assertThat(tutorInfo.isValid()).isTrue();
            assertThat(tutorInfo.getSuggestedRole()).isEqualTo("ROLE_TUTOR");
            assertThat(noneInfo.isValid()).isTrue();
            assertThat(noneInfo.getSuggestedRole()).isNull();
        }

        @Test
        @DisplayName("getPendingGoogleRegistration: Token không tồn tại hoặc rỗng -> ném BadRequestException")
        void getPendingGoogleRegistration_whenExpiredOrUnknown_throwsBadRequestException() {
            assertThrows(BadRequestException.class, () -> authService.getPendingGoogleRegistration("invalid-token"));
            assertThrows(BadRequestException.class, () -> authService.getPendingGoogleRegistration(" "));
        }

        @Test
        @DisplayName("completeGoogleRegistration: Chọn ROLE_TUTOR -> tạo User + Tutor (UNVERIFIED, FREE) và tiêu thụ token (lần 2 lỗi 400)")
        void completeGoogleRegistration_withRoleTutor_createsUserAndTutorProfileAndConsumesToken() {
            String token = googleOAuthPendingStore.create(
                    "new.tutor.choice@gmail.com",
                    "Gia Sư Mới",
                    "https://lh3.googleusercontent.com/tutor.png",
                    null
            );
            Role tutorRole = Role.builder().roleName("ROLE_TUTOR").build();
            when(userRepository.findByEmail("new.tutor.choice@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_TUTOR")).thenReturn(Optional.of(tutorRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encoded");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User saved = inv.getArgument(0);
                saved.setUserId(java.util.UUID.randomUUID());
                return saved;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt-completed-tutor");

            LoginResponse response = authService.completeGoogleRegistration(token, "ROLE_TUTOR");

            assertThat(response.getToken()).isEqualTo("jwt-completed-tutor");
            assertThat(response.getUser().getRole()).isEqualTo("ROLE_TUTOR");
            assertThat(response.getRedirectUrl()).isEqualTo("/tutor/dashboard");
            ArgumentCaptor<Tutor> tutorCaptor = ArgumentCaptor.forClass(Tutor.class);
            verify(tutorRepository, times(1)).save(tutorCaptor.capture());
            assertThat(tutorCaptor.getValue().getVerificationStatus())
                    .isEqualTo(com.kizuna.features.verification.entity.TutorVerificationStatus.UNVERIFIED);
            assertThat(tutorCaptor.getValue().getMembershipStatus())
                    .isEqualTo(com.kizuna.features.payment.entity.TutorMembershipStatus.FREE);
            verify(learnerRepository, never()).save(any());

            assertThrows(BadRequestException.class,
                    () -> authService.completeGoogleRegistration(token, "ROLE_TUTOR"));
        }

        @Test
        @DisplayName("completeGoogleRegistration: Chọn ROLE_LEARNER -> tạo User + Learner và redirect /pages/home/")
        void completeGoogleRegistration_withRoleLearner_createsUserAndLearnerProfile() {
            String token = googleOAuthPendingStore.create("new.learner.choice@gmail.com", "Học Viên Mới", null, null);
            Role learnerRole = Role.builder().roleName("ROLE_LEARNER").build();
            when(userRepository.findByEmail("new.learner.choice@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_LEARNER")).thenReturn(Optional.of(learnerRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encoded");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User saved = inv.getArgument(0);
                saved.setUserId(java.util.UUID.randomUUID());
                return saved;
            });
            when(tokenProvider.generateToken(any(User.class))).thenReturn("jwt-completed-learner");

            LoginResponse response = authService.completeGoogleRegistration(token, "ROLE_LEARNER");

            assertThat(response.getToken()).isEqualTo("jwt-completed-learner");
            assertThat(response.getUser().getRole()).isEqualTo("ROLE_LEARNER");
            assertThat(response.getRedirectUrl()).isEqualTo("/pages/home/");
            verify(learnerRepository, times(1)).save(any(Learner.class));
            verify(tutorRepository, never()).save(any());
        }

        @Test
        @DisplayName("completeGoogleRegistration: Role ngoài whitelist (ROLE_ADMIN / rỗng) -> ném BadRequestException và KHÔNG đốt token")
        void completeGoogleRegistration_withDisallowedRole_throwsBadRequestWithoutConsumingToken() {
            String token = googleOAuthPendingStore.create("safe@gmail.com", "Safe User", null, null);

            assertThrows(BadRequestException.class,
                    () -> authService.completeGoogleRegistration(token, "ROLE_ADMIN"));
            assertThrows(BadRequestException.class,
                    () -> authService.completeGoogleRegistration(token, ""));
            assertThrows(BadRequestException.class,
                    () -> authService.completeGoogleRegistration(token, null));

            assertThat(googleOAuthPendingStore.peek(token)).isPresent();
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("completeGoogleRegistration: Email đã được đăng ký song song trước khi bấm xác nhận -> ném BadRequestException")
        void completeGoogleRegistration_whenEmailAlreadyRegisteredConcurrently_throwsBadRequestException() {
            String token = googleOAuthPendingStore.create("race@gmail.com", "Race User", null, null);
            User existing = buildUser("race@gmail.com", "ROLE_LEARNER", UserAccountStatus.ACTIVE, false);
            when(userRepository.findByEmail("race@gmail.com")).thenReturn(Optional.of(existing));

            assertThrows(BadRequestException.class,
                    () -> authService.completeGoogleRegistration(token, "ROLE_TUTOR"));
            verify(userRepository, never()).save(any());
            verify(tutorRepository, never()).save(any());
        }

        @Test
        @DisplayName("completeGoogleRegistration: DB thiếu ROLE_TUTOR -> ném IllegalStateException, KHÔNG âm thầm tạo ROLE_LEARNER")
        void completeGoogleRegistration_whenRoleTutorMissingInDb_throwsIllegalStateInsteadOfFallingBack() {
            String token = googleOAuthPendingStore.create("missingrole@gmail.com", "Tutor", null, null);
            Role learnerRole = Role.builder().roleName("ROLE_LEARNER").build();
            when(userRepository.findByEmail("missingrole@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_TUTOR")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_LEARNER")).thenReturn(Optional.of(learnerRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encoded");

            assertThrows(IllegalStateException.class,
                    () -> authService.completeGoogleRegistration(token, "ROLE_TUTOR"));
            verify(learnerRepository, never()).save(any());
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("completeGoogleRegistration: Vi phạm unique constraint do đua lệnh ghi DB -> chuyển thành BadRequestException (400)")
        void completeGoogleRegistration_whenConcurrentDbUniqueViolation_throwsBadRequestException() {
            String token = googleOAuthPendingStore.create("race.insert@gmail.com", "Race Insert", null, null);
            Role tutorRole = Role.builder().roleName("ROLE_TUTOR").build();
            when(userRepository.findByEmail("race.insert@gmail.com")).thenReturn(Optional.empty());
            when(roleRepository.findByRoleName("ROLE_TUTOR")).thenReturn(Optional.of(tutorRole));
            when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encoded");
            when(userRepository.save(any(User.class)))
                    .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key value violates unique constraint"));

            assertThrows(BadRequestException.class,
                    () -> authService.completeGoogleRegistration(token, "ROLE_TUTOR"));
        }
    }

    @Nested
    @DisplayName("Login Lockout (5 failed attempts -> 3 minute temporary lock)")
    class LoginLockoutTests {

        private User activeLearner(String email) {
            Role role = Role.builder().roleName("ROLE_LEARNER").build();
            return User.builder()
                    .userId(java.util.UUID.randomUUID())
                    .email(email)
                    .fullName("Learner Test")
                    .passwordHash("$2a$10$hash")
                    .role(role)
                    .accountStatus(UserAccountStatus.ACTIVE)
                    .failedLoginAttempts(0)
                    .build();
        }

        @Test
        @DisplayName("Sai mật khẩu 5 lần liên tiếp -> khóa tạm 3 phút (HTTP 423)")
        void login_whenWrongPassword5Times_locksAccountFor3Minutes() {
            User user = activeLearner("lock5@example.com");
            when(userRepository.findByEmail("lock5@example.com")).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("wrong", "$2a$10$hash")).thenReturn(false);
            when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

            LoginRequest req = LoginRequest.builder().email("lock5@example.com").password("wrong").build();

            for (int i = 1; i <= 4; i++) {
                BadRequestException badEx = assertThrows(BadRequestException.class,
                        () -> authService.login(req, httpServletResponse));
                assertTrue(badEx.getMessage().contains("còn " + (5 - i) + " lần"));
                assertEquals(i, user.getFailedLoginAttempts());
                assertNull(user.getLockedUntil());
            }

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.login(req, httpServletResponse));
            assertEquals(423, ex.status());
            assertEquals(5, user.getFailedLoginAttempts());
            assertNotNull(user.getLockedUntil());
            assertTrue(user.getLockedUntil().isAfter(java.time.OffsetDateTime.now().plusMinutes(2)));
        }

        @Test
        @DisplayName("Đang trong 3 phút khóa -> nhập đúng mật khẩu vẫn bị chặn (423)")
        void login_whenWithin3MinuteLockout_rejectsEvenWithCorrectPassword() {
            User user = activeLearner("locked@example.com");
            user.setFailedLoginAttempts(5);
            user.setLockedUntil(java.time.OffsetDateTime.now().plusMinutes(2));
            when(userRepository.findByEmail("locked@example.com")).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("correct", "$2a$10$hash")).thenReturn(true);

            LoginRequest req = LoginRequest.builder().email("locked@example.com").password("correct").build();

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.login(req, httpServletResponse));
            assertEquals(423, ex.status());
            verify(tokenProvider, never()).generateToken(any());
        }

        @Test
        @DisplayName("Sau 3 phút hết khóa -> nhập đúng mật khẩu đăng nhập thành công và reset bộ đếm")
        void login_whenAfter3MinuteLockout_allowsValidLoginAndResetsCounter() {
            User user = activeLearner("expired@example.com");
            user.setFailedLoginAttempts(5);
            user.setLockedUntil(java.time.OffsetDateTime.now().minusSeconds(1));
            when(userRepository.findByEmail("expired@example.com")).thenReturn(Optional.of(user));
            when(passwordEncoder.matches("correct", "$2a$10$hash")).thenReturn(true);
            when(tokenProvider.generateToken(user)).thenReturn("jwt-ok");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

            LoginRequest req = LoginRequest.builder().email("expired@example.com").password("correct").build();

            LoginResponse res = authService.login(req, httpServletResponse);
            assertEquals("jwt-ok", res.getToken());
            assertEquals(0, user.getFailedLoginAttempts());
            assertNull(user.getLockedUntil());
        }

        @Test
        @DisplayName("Đang trong 3 phút khóa -> đăng nhập bằng Google OAuth vẫn bị chặn (423)")
        void authenticateExistingGoogleUser_whenWithin3MinuteLockout_throws423() {
            User user = activeLearner("googlelocked@gmail.com");
            user.setFailedLoginAttempts(5);
            user.setLockedUntil(java.time.OffsetDateTime.now().plusMinutes(2));
            when(userRepository.findByEmail("googlelocked@gmail.com")).thenReturn(Optional.of(user));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> authService.authenticateExistingGoogleUser("googlelocked@gmail.com", null));
            assertEquals(423, ex.status());
            verify(tokenProvider, never()).generateToken(any());
        }
    }
}
