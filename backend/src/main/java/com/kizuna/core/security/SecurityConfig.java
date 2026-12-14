package com.kizuna.core.security;

import com.kizuna.features.auth.security.GoogleOAuth2AuthorizationRequestResolver;
import com.kizuna.features.auth.security.GoogleOAuth2FailureHandler;
import com.kizuna.features.auth.security.GoogleOAuth2SuccessHandler;
import org.springframework.beans.factory.ObjectProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Cấu hình Spring Security.
 * Cho phép truy cập công khai không cần đăng nhập đối với danh mục tìm kiếm gia sư và xác thực (Report 3 - Non-functional Security).
 * Khu vực vận hành hệ thống (FE-11), Hỗ trợ (FE-10), Thông báo (FE-12) và Chính sách dùng chung chuỗi này, yêu cầu đăng nhập bằng JWT.
 * Các route của FE-03 (xác minh gia sư) yêu cầu đăng nhập bằng JWT và đúng vai trò.
 */
@Slf4j
@Configuration
@EnableWebSecurity
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
public class SecurityConfig {

    /**
     * Quản trị vận hành (FE-11), Hỗ trợ (FE-10), Thông báo (FE-12), Chính sách: đi chung chuỗi bảo mật với cả hệ thống,
     * bắt buộc đăng nhập. Riêng các route này còn giữ mã CSRF cho thao tác ghi (frontend lấy mã ở các endpoint /csrf).
     */
    private static final String[] OPERATIONS_PATHS = {
        "/api/admin/operations/**", "/api/policies", "/api/policies/**", "/api/v1/tickets", "/api/v1/tickets/**",
        "/api/v1/notifications", "/api/v1/notifications/**"
    };
    private static final RequestMatcher OPERATIONS_WRITES = request -> {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method) || "TRACE".equals(method)) return false;
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return Arrays.stream(OPERATIONS_PATHS).anyMatch(pattern -> new AntPathMatcher().match(pattern, path));
    };

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Filter JWT chỉ chạy trong chuỗi bảo mật, không đăng ký thêm lần nữa như servlet filter thường.
     */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration(JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationFilter jwtAuthenticationFilter,
                                                   RestAuthErrorHandlers restAuthErrorHandlers,
                                                   ObjectProvider<ClientRegistrationRepository> clientRegistrationRepositoryProvider,
                                                   ObjectProvider<GoogleOAuth2SuccessHandler> oauth2SuccessHandlerProvider,
                                                   ObjectProvider<GoogleOAuth2FailureHandler> oauth2FailureHandlerProvider,
                                                   @Value("${app.frontend-origins:http://localhost:3000,http://127.0.0.1:3000}") String origins) throws Exception {
        http
            // CSRF chỉ bật cho thao tác ghi của các route vận hành/hỗ trợ/thông báo; route khác giữ như cũ (không CSRF).
            .csrf(csrf -> csrf.requireCsrfProtectionMatcher(OPERATIONS_WRITES))
            .cors(cors -> cors.configurationSource(corsConfigurationSource(origins)))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(restAuthErrorHandlers.authenticationEntryPoint())
                .accessDeniedHandler(restAuthErrorHandlers.accessDeniedHandler())
            )
            .authorizeHttpRequests(auth -> auth
                // FE-10/11/12 + Chính sách: phải đăng nhập (vai trò kiểm trong service); tài khoản bị khóa nhận 401 ACCOUNT_BLOCKED.
                .requestMatchers(OPERATIONS_PATHS).authenticated()
                .requestMatchers("/api/tutor/verification/**").hasAuthority("ROLE_TUTOR")
                .requestMatchers("/api/academic/verifications/**", "/api/academic/reviews/**", "/api/academic/reviews",
                        "/api/academic/profile/**", "/api/academic/profile",
                        "/api/academic/posts/**", "/api/academic/posts",
                        "/api/academic/content-imports/**").hasAuthority("ROLE_ACADEMIC_OFFICER")
                // FE-13 (thêm 2026-11-17): Luyện đề JLPT — học vụ quản lý ngân hàng đề, học viên luyện đề.
                // File nghe/ảnh (/api/practice/media/**) dùng đường dẫn ký tạm thời nên không cần đăng nhập.
                .requestMatchers("/api/academic/practice/**").hasAuthority("ROLE_ACADEMIC_OFFICER")
                .requestMatchers("/api/learner/practice/**").hasAuthority("ROLE_LEARNER")
                // Bài đăng gia sư (sau khi mua gói)
                .requestMatchers("/api/tutor/post/**", "/api/tutor/post").hasAuthority("ROLE_TUTOR")
                // FE-05: Đặt lịch học thử & Quản lý lịch rảnh gia sư
                .requestMatchers(HttpMethod.POST, "/api/v1/trial-bookings", "/api/trial-bookings").hasAuthority("ROLE_LEARNER")
                .requestMatchers("/api/v1/trial-bookings/*/respond", "/api/trial-bookings/*/respond").hasAuthority("ROLE_TUTOR")
                .requestMatchers("/api/v1/tutor/availability/**", "/api/tutor/availability/**").hasAuthority("ROLE_TUTOR")
                // Kết nối gia sư trực tiếp (không cần học thử)
                .requestMatchers(HttpMethod.POST, "/api/v1/connection-requests", "/api/connection-requests").hasAuthority("ROLE_LEARNER")
                .requestMatchers("/api/v1/connection-requests/*/respond", "/api/connection-requests/*/respond").hasAuthority("ROLE_TUTOR")
                .requestMatchers("/api/v1/connection-requests/*/cancel", "/api/connection-requests/*/cancel").hasAuthority("ROLE_LEARNER")
                .requestMatchers("/api/v1/connection-requests/**", "/api/connection-requests/**").authenticated()
                // FE-09: gói hội viên và thanh toán
                .requestMatchers("/api/payments/vnpay/ipn").permitAll()
                .requestMatchers("/api/tutor/memberships/**").hasAuthority("ROLE_TUTOR")
                // 2026-11-23: cấu hình gói hội viên chuyển từ Quản trị viên sang Quản lý (nhóm Doanh thu & giao dịch).
                .requestMatchers("/api/manager/membership-plans/**").hasAuthority("ROLE_MANAGER")
                .requestMatchers("/api/manager/tutor-memberships/**").hasAuthority("ROLE_MANAGER")
                // FE-14: Quản lý vận hành xem và đổi trạng thái tài khoản gia sư, học viên (UC-12, UC-20, UC-21)
                .requestMatchers("/api/manager/users", "/api/manager/users/**").hasAuthority("ROLE_MANAGER")
                .requestMatchers("/api/tutors/**").permitAll()
                .requestMatchers("/api/auth/**").permitAll()
                .anyRequest().permitAll()
            );

        ClientRegistrationRepository clientRegistrationRepository = clientRegistrationRepositoryProvider.getIfAvailable();
        GoogleOAuth2SuccessHandler oauth2SuccessHandler = oauth2SuccessHandlerProvider.getIfAvailable();
        GoogleOAuth2FailureHandler oauth2FailureHandler = oauth2FailureHandlerProvider.getIfAvailable();
        if (clientRegistrationRepository != null && oauth2SuccessHandler != null && oauth2FailureHandler != null) {
            http.oauth2Login(oauth2 -> oauth2
                .authorizationEndpoint(auth -> auth
                    .authorizationRequestResolver(new GoogleOAuth2AuthorizationRequestResolver(clientRegistrationRepository))
                )
                .successHandler(oauth2SuccessHandler)
                .failureHandler(oauth2FailureHandler)
            );
        }

        return http.build();
    }

    private CorsConfigurationSource corsConfigurationSource(String origins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-CSRF-TOKEN"));
        config.setAllowCredentials(true);
        config.setMaxAge(600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

}
