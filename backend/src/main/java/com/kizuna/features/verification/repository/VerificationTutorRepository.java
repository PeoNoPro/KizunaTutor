package com.kizuna.features.verification.repository;

import com.kizuna.core.entity.Tutor;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Truy cập hồ sơ gia sư phục vụ FE-03.
 * Mọi thao tác thay đổi hồ sơ xác minh PHẢI dùng các phương thức findLocked* để khóa dòng
 * (SELECT ... FOR UPDATE), bảo đảm GB-01 và "một hồ sơ đang chờ" khi có thao tác đồng thời.
 */
@Repository
public interface VerificationTutorRepository extends JpaRepository<Tutor, UUID>, JpaSpecificationExecutor<Tutor> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Tutor t JOIN FETCH t.user WHERE t.tutorId = :tutorId")
    Optional<Tutor> findLockedByTutorId(@Param("tutorId") UUID tutorId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Tutor t JOIN FETCH t.user u WHERE u.userId = :userId")
    Optional<Tutor> findLockedByUserId(@Param("userId") UUID userId);

    @Query("SELECT t FROM Tutor t JOIN FETCH t.user WHERE t.tutorId = :tutorId")
    Optional<Tutor> findWithUserByTutorId(@Param("tutorId") UUID tutorId);

    @Query("SELECT t FROM Tutor t JOIN FETCH t.user u WHERE u.userId = :userId")
    Optional<Tutor> findWithUserByUserId(@Param("userId") UUID userId);

    /**
     * FE-17: số điện thoại đã nằm trong hồ sơ xác minh của gia sư khác (tài khoản chưa xóa) chưa.
     * So theo số đã chuẩn hóa như PhoneNumbers.normalize ("+84 905 123 456" trùng "0905123456").
     */
    @Query(value = """
            SELECT EXISTS (
              SELECT 1 FROM tutors t JOIN users u ON u.user_id = t.user_id
              WHERE u.deleted_at IS NULL
                AND t.phone IS NOT NULL
                AND t.tutor_id <> :excludeTutorId
                AND regexp_replace(regexp_replace(t.phone, '[^0-9]', '', 'g'), '^84([0-9]{9})$', '0\\1') = :normalizedPhone)
            """, nativeQuery = true)
    boolean existsOtherTutorWithPhone(@Param("normalizedPhone") String normalizedPhone,
                                      @Param("excludeTutorId") UUID excludeTutorId);

    /** Số đếm của bảng tổng quan thẩm định; SUM trả null khi chưa có gia sư nào. */
    interface StatusCounts {
        Long getTotal();
        Long getUnverified();
        Long getPending();
        Long getPendingNewToday();
        Long getPendingOver24h();
        Long getNeedsInfo();
        Long getApproved();
        Long getRejected();
    }

    /**
     * Đếm gia sư theo trạng thái xác minh trong một câu truy vấn (trước đây 8 câu riêng,
     * mỗi câu tốn một lượt đi về cơ sở dữ liệu).
     */
    @Query("""
            SELECT COUNT(t) AS total,
              SUM(CASE WHEN t.verificationStatus = :unverified THEN 1 ELSE 0 END) AS unverified,
              SUM(CASE WHEN t.verificationStatus = :pending THEN 1 ELSE 0 END) AS pending,
              SUM(CASE WHEN t.verificationStatus = :pending AND t.submittedAt >= :startOfDay THEN 1 ELSE 0 END) AS pendingNewToday,
              SUM(CASE WHEN t.verificationStatus = :pending AND t.submittedAt < :over24hBefore THEN 1 ELSE 0 END) AS pendingOver24h,
              SUM(CASE WHEN t.verificationStatus = :needsInfo THEN 1 ELSE 0 END) AS needsInfo,
              SUM(CASE WHEN t.verificationStatus = :approved THEN 1 ELSE 0 END) AS approved,
              SUM(CASE WHEN t.verificationStatus = :rejected THEN 1 ELSE 0 END) AS rejected
            FROM Tutor t
            """)
    StatusCounts countSummary(@Param("unverified") TutorVerificationStatus unverified,
                              @Param("pending") TutorVerificationStatus pending,
                              @Param("needsInfo") TutorVerificationStatus needsInfo,
                              @Param("approved") TutorVerificationStatus approved,
                              @Param("rejected") TutorVerificationStatus rejected,
                              @Param("startOfDay") OffsetDateTime startOfDay,
                              @Param("over24hBefore") OffsetDateTime over24hBefore);
}
