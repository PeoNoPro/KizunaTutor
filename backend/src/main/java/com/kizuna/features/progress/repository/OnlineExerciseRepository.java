package com.kizuna.features.progress.repository;

import com.kizuna.features.progress.entity.OnlineExercise;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bài làm trực tiếp (FE-07, migration 017). */
@Repository
public interface OnlineExerciseRepository extends JpaRepository<OnlineExercise, UUID> {

    List<OnlineExercise> findBySpace_SpaceIdOrderByCreatedAtDesc(UUID spaceId);

    /** Đề của nhiều lớp trong MỘT truy vấn (trang tổng hợp mọi lớp), mới nhất trước. */
    List<OnlineExercise> findBySpace_SpaceIdInOrderByCreatedAtDesc(java.util.Collection<UUID> spaceIds);

    Optional<OnlineExercise> findByExerciseIdAndSpace_SpaceId(UUID exerciseId, UUID spaceId);

    /**
     * Đề đã giao, hẹn giờ mở đã tới giờ mở (trong khoảng [since, now]) của lớp đang hoạt động mà chưa gửi thông báo
     * "Có bài làm trực tiếp mới" (đọc bảng notification_dispatches theo mã sự kiện, chỉ đọc).
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT e.* FROM online_exercises e
            JOIN learning_spaces s ON s.space_id = e.space_id
            WHERE e.status = 'PUBLISHED' AND e.opens_at IS NOT NULL AND e.opens_at <= :now AND e.opens_at > :since
              AND s.status = 'ACTIVE'
              AND NOT EXISTS (SELECT 1 FROM notification_dispatches d
                              WHERE d.event_key = 'exercise:' || e.exercise_id || ':published')
            """, nativeQuery = true)
    List<OnlineExercise> findOpenedWithoutNotice(
            @org.springframework.data.repository.query.Param("now") java.time.OffsetDateTime now,
            @org.springframework.data.repository.query.Param("since") java.time.OffsetDateTime since);
}
