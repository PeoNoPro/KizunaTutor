package com.kizuna.core.repository;

import com.kizuna.core.entity.User;
import com.kizuna.core.entity.UserAccountStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    long countByAccountStatus(UserAccountStatus status);

    /**
     * Có tài khoản khác (chưa xóa) đang dùng số này không. So theo số đã chuẩn hóa như PhoneNumbers.normalize:
     * bỏ ký tự không phải số, "84" + 9 số → "0" + 9 số (nên "+84 838 445 533" trùng "0838445533").
     * Dùng qua com.kizuna.core.util.PhoneNumbers, không gọi trực tiếp.
     */
    @Query(value = """
            SELECT EXISTS (
              SELECT 1 FROM users u
              WHERE u.deleted_at IS NULL
                AND u.phone IS NOT NULL
                AND u.user_id <> :excludeUserId
                AND regexp_replace(regexp_replace(u.phone, '[^0-9]', '', 'g'), '^84([0-9]{9})$', '0\\1') = :normalizedPhone)
            """, nativeQuery = true)
    boolean existsOtherActiveUserWithPhone(@Param("normalizedPhone") String normalizedPhone,
                                           @Param("excludeUserId") UUID excludeUserId);
}
