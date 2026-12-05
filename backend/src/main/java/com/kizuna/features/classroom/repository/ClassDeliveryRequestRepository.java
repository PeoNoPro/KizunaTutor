package com.kizuna.features.classroom.repository;

import com.kizuna.features.classroom.entity.ClassDeliveryRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ClassDeliveryRequestRepository extends JpaRepository<ClassDeliveryRequest, UUID> {

    /** Đề nghị mới nhất của lớp (mọi trạng thái). */
    Optional<ClassDeliveryRequest> findFirstBySpace_SpaceIdOrderByCreatedAtDesc(UUID spaceId);

    Optional<ClassDeliveryRequest> findFirstBySpace_SpaceIdAndStatus(UUID spaceId, String status);

    /** Đề nghị mới nhất của từng lớp trong danh sách (một câu truy vấn cho trang danh sách lớp). */
    @Query("""
            SELECT r FROM ClassDeliveryRequest r JOIN FETCH r.space s
            WHERE s.spaceId IN :spaceIds AND r.createdAt = (
                SELECT MAX(r2.createdAt) FROM ClassDeliveryRequest r2 WHERE r2.space.spaceId = s.spaceId)
            """)
    List<ClassDeliveryRequest> findLatestBySpaceIds(@Param("spaceIds") Collection<UUID> spaceIds);

    /** Đề nghị còn chờ đã quá hạn trả lời. */
    @Query("SELECT r FROM ClassDeliveryRequest r JOIN FETCH r.space WHERE r.status = 'PENDING' AND r.expiresAt < :now")
    List<ClassDeliveryRequest> findPendingExpiredBefore(@Param("now") OffsetDateTime now);

    /** Đề nghị còn chờ của lớp đã không còn hoạt động (kết thúc / đóng / tạm dừng). */
    @Query("""
            SELECT r FROM ClassDeliveryRequest r JOIN FETCH r.space s
            WHERE r.status = 'PENDING' AND s.status <> :active
            """)
    List<ClassDeliveryRequest> findPendingOfInactiveSpaces(
            @Param("active") com.kizuna.features.classroom.entity.LearningSpaceStatus active);
}
