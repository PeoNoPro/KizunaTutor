package com.kizuna.features.admin;
import com.kizuna.core.security.JwtTokenVerifier;
import org.springframework.context.annotation.*;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.mock;

@org.springframework.boot.test.context.TestConfiguration @EnableWebMvc @EnableTransactionManagement(proxyTargetClass=true)
@ComponentScan(basePackages={"com.kizuna.features.admin.service","com.kizuna.features.admin.repository","com.kizuna.features.admin.controller","com.kizuna.features.booking.service"})
// core.repository: StaffAccountService / PersonalProfileService kiểm tra trùng số điện thoại qua UserRepository (PhoneNumbers)
@EnableJpaRepositories(basePackages={"com.kizuna.features.admin.repository","com.kizuna.core.repository"})
@Import({com.kizuna.core.security.SecurityConfig.class,com.kizuna.features.admin.config.OperationsWebConfig.class,com.kizuna.core.exception.GlobalExceptionHandler.class,
    com.kizuna.features.tutor_search.service.impl.ConnectionActivityReportServiceImpl.class,com.kizuna.features.tutor_search.repository.ConnectionActivityReportRepository.class,
    com.kizuna.features.booking.repository.BookingActivityReportRepository.class,
    // FE-11 chỉ dùng 2 lớp này của gói đặt lịch; quét cả gói sẽ kéo theo toàn bộ nghiệp vụ đặt lịch không liên quan.
    com.kizuna.features.booking.service.impl.BookingActivityReportServiceImpl.class,com.kizuna.features.booking.service.BookingPolicyEvaluator.class,
    // Các service FE-11 / đặt lịch gửi thông báo qua FE-12: dùng bộ ghi thông báo thật trên DB test.
    com.kizuna.features.notification.service.NotificationEvents.class,com.kizuna.features.notification.service.NotificationEvents.Writer.class,
    com.kizuna.features.notification.repository.NotificationDispatchRepository.class})
public class OperationsIntegrationConfig {
    @Bean public DataSource dataSource() throws Exception {
        DataSource ds=OperationsTestEnvironment.dataSource();
        try(var c=ds.getConnection()) {
            // Dedicated test database was explicitly validated; only test-owned tables below.
            c.createStatement().execute("CREATE TABLE IF NOT EXISTS roles(role_id smallint PRIMARY KEY,role_name varchar(50),description varchar(255),is_active boolean NOT NULL DEFAULT true)");
            c.createStatement().execute("DO $$ BEGIN CREATE TYPE user_account_status_enum AS ENUM ('ACTIVE','INACTIVE','SUSPENDED','PENDING'); EXCEPTION WHEN duplicate_object THEN NULL; END $$");
            c.createStatement().execute("CREATE TABLE IF NOT EXISTS users(user_id uuid PRIMARY KEY,role_id smallint REFERENCES roles(role_id),email text,full_name text,password_hash text,phone text,avatar_url text,account_status user_account_status_enum NOT NULL DEFAULT 'ACTIVE',must_change_password boolean NOT NULL DEFAULT false,deleted_at timestamptz,created_at timestamptz NOT NULL DEFAULT now(),updated_at timestamptz NOT NULL DEFAULT now())");
            c.createStatement().execute("CREATE TABLE IF NOT EXISTS trial_bookings(booking_id uuid PRIMARY KEY)");
            c.createStatement().execute("CREATE TABLE IF NOT EXISTS tutors(tutor_id uuid PRIMARY KEY,user_id uuid REFERENCES users(user_id),tutor_state varchar(30) NOT NULL DEFAULT 'DRAFT_PROFILE')");
            c.createStatement().execute("CREATE TABLE IF NOT EXISTS system_configurations(config_key varchar(100) PRIMARY KEY,config_value text NOT NULL,data_type varchar(20) NOT NULL,description varchar(255),updated_at timestamptz NOT NULL DEFAULT now())");
            c.createStatement().execute("INSERT INTO system_configurations(config_key,config_value,data_type) VALUES ('TRIAL_DEFAULT_DURATION_MINUTES','45','NUMBER'),('BOOKING_MIN_HOURS_IN_ADVANCE','12','NUMBER') ON CONFLICT DO NOTHING");
            c.createStatement().execute(OperationsTestEnvironment.fe11Schema());
            c.createStatement().execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/seeds/fe12_notification.sql")));
            // Nhật ký vận hành đọc cả lịch sử khóa/mở tài khoản (Quản lý người dùng, FE-11).
            c.createStatement().execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/seeds/fe11_manager_user_management.sql")));
            c.createStatement().execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/seeds/fe11_fe12_review_fixes.sql")));
        }
        return ds;
    }
    @Bean public LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
        var f=new LocalContainerEntityManagerFactoryBean(); f.setDataSource(ds);
        f.setPackagesToScan("com.kizuna.core.entity","com.kizuna.features");
        f.setJpaVendorAdapter(new HibernateJpaVendorAdapter()); f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","none","hibernate.jdbc.time_zone","UTC")); return f;
    }
    @Bean public JpaTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory f) { return new JpaTransactionManager(f); }
    @Bean("operationsIdentityJdbc") @Primary public JdbcTemplate identityJdbc(DataSource ds) { var j=new JdbcTemplate(ds); j.setQueryTimeout(2); return j; }
    /** Không gửi thư thật khi test; test đọc mật khẩu từ thư giả để chứng minh hash khớp. */
    @Bean public org.springframework.mail.javamail.JavaMailSender javaMailSender() {
        var sender=mock(org.springframework.mail.javamail.JavaMailSender.class);
        org.mockito.Mockito.when(sender.createMimeMessage()).thenAnswer(call->new jakarta.mail.internet.MimeMessage((jakarta.mail.Session)null));
        return sender;
    }
    @Bean("notificationJdbc") public JdbcTemplate notificationJdbc(DataSource ds) { return new JdbcTemplate(ds); }
    @Bean public Clock operationsClock() { return Clock.systemUTC(); }
    @Bean public JwtTokenVerifier jwtTokenVerifier() { return mock(JwtTokenVerifier.class); }
    // SecurityConfig chung cũng dựng bộ lọc JWT cho các trang ngoài FE-11; khi test chỉ cần đối tượng giả.
    @Bean public com.kizuna.core.security.JwtAuthenticationFilter jwtAuthenticationFilter() {
        return new com.kizuna.core.security.JwtAuthenticationFilter(mock(com.kizuna.core.security.JwtTokenProvider.class), mock(com.kizuna.core.repository.UserRepository.class));
    }
    @Bean public com.kizuna.core.security.RestAuthErrorHandlers restAuthErrorHandlers() {
        return new com.kizuna.core.security.RestAuthErrorHandlers(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
    }
}
