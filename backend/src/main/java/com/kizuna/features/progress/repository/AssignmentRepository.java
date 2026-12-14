package com.kizuna.features.progress.repository;

import com.kizuna.features.progress.entity.Assignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AssignmentRepository extends JpaRepository<Assignment, UUID> {

    List<Assignment> findBySpace_SpaceIdOrderByCreatedAtDesc(UUID spaceId);

    /** Bài tập của nhiều lớp trong MỘT truy vấn (trang tổng hợp mọi lớp), mới nhất trước. */
    List<Assignment> findBySpace_SpaceIdInOrderByCreatedAtDesc(java.util.Collection<UUID> spaceIds);

    Optional<Assignment> findByAssignmentIdAndSpace_SpaceId(UUID assignmentId, UUID spaceId);

    /*
     * Nội dung tệp đề bài (cột file_data BYTEA) không ánh xạ vào entity; chỉ đọc/ghi qua hai truy vấn dưới đây.
     */

    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE assignments SET file_data = :data WHERE assignment_id = :assignmentId", nativeQuery = true)
    int updateFileData(@Param("assignmentId") UUID assignmentId, @Param("data") byte[] data);

    @Query(value = "SELECT file_data FROM assignments WHERE assignment_id = :assignmentId", nativeQuery = true)
    byte[] findFileData(@Param("assignmentId") UUID assignmentId);

    /**
     * Bài tập hẹn giờ mở đã tới giờ mở (trong khoảng [since, now]) của lớp đang hoạt động mà chưa gửi thông báo
     * "Có bài tập mới" (đọc bảng notification_dispatches theo mã sự kiện, chỉ đọc).
     */
    @Query(value = """
            SELECT a.* FROM assignments a
            JOIN learning_spaces s ON s.space_id = a.space_id
            WHERE a.opens_at IS NOT NULL AND a.opens_at <= :now AND a.opens_at > :since
              AND s.status = 'ACTIVE'
              AND NOT EXISTS (SELECT 1 FROM notification_dispatches d
                              WHERE d.event_key = 'assignment:' || a.assignment_id || ':published')
            """, nativeQuery = true)
    List<Assignment> findOpenedWithoutNotice(@Param("now") java.time.OffsetDateTime now,
                                             @Param("since") java.time.OffsetDateTime since);
}
