package com.kizuna.features.payment.repository;

import com.kizuna.features.payment.entity.PaymentTransaction;
import com.kizuna.features.payment.entity.PaymentTransactionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Giao dịch thanh toán gói hội viên.
 * Mọi thay đổi trạng thái PHẢI đi qua findLockedById (SELECT ... FOR UPDATE) để kết quả từ cổng chỉ được xử lý một lần.
 */
@Repository
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID>,
        JpaSpecificationExecutor<PaymentTransaction> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PaymentTransaction t JOIN FETCH t.user JOIN FETCH t.plan WHERE t.transactionId = :id")
    Optional<PaymentTransaction> findLockedById(@Param("id") UUID id);

    @Query("SELECT t FROM PaymentTransaction t JOIN FETCH t.user LEFT JOIN FETCH t.plan WHERE t.transactionId = :id")
    Optional<PaymentTransaction> findWithDetailsById(@Param("id") UUID id);

    /**
     * Lịch sử thanh toán của gia sư. 2026-12-12: bỏ giao dịch còn chờ đã có giao dịch mới hơn cùng gói — "Tiếp tục thanh toán"
     * phải tạo giao dịch mới (VNPay không mở lại mã cũ) nên hai dòng là một lần thanh toán; chỉ hiện giao dịch tiếp tục.
     * Giao dịch Thất bại thật (hủy ở VNPay) vẫn hiện. Bản ghi trong DB giữ nguyên.
     */
    default Page<PaymentTransaction> findHistoryByUser(UUID userId, Pageable pageable) {
        return findHistoryWithoutContinued(userId, PaymentTransactionStatus.PENDING, pageable);
    }

    /** Trạng thái truyền bằng tham số: viết thẳng hằng enum trong JPQL bị Hibernate ép sang kiểu không có trong PostgreSQL. */
    @EntityGraph(attributePaths = {"plan"})
    @Query(value = "SELECT t FROM PaymentTransaction t WHERE t.user.userId = :userId AND t.plan IS NOT NULL" + WITHOUT_CONTINUED,
            countQuery = "SELECT count(t) FROM PaymentTransaction t WHERE t.user.userId = :userId AND t.plan IS NOT NULL" + WITHOUT_CONTINUED)
    Page<PaymentTransaction> findHistoryWithoutContinued(@Param("userId") UUID userId,
                                                         @Param("pending") PaymentTransactionStatus pending, Pageable pageable);

    String WITHOUT_CONTINUED = " AND NOT (t.status = :pending"
            + " AND EXISTS (SELECT n.transactionId FROM PaymentTransaction n"
            + " WHERE n.user = t.user AND n.plan = t.plan AND n.transactionTime > t.transactionTime))";

    @EntityGraph(attributePaths = {"plan"})
    List<PaymentTransaction> findByUserUserIdAndPlanIsNotNullOrderByTransactionTimeDesc(UUID userId);

    /** Gia sư đã tạo giao dịch mới hơn cho cùng gói chưa (chỉ giao dịch mới nhất của gói được tiếp tục thanh toán). */
    boolean existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(UUID userId, UUID planId, java.time.OffsetDateTime time);
}
