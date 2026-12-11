package com.kizuna.features.classroom.repository;

import com.kizuna.features.classroom.entity.ClassSessionChange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ClassSessionChangeRepository extends JpaRepository<ClassSessionChange, UUID> {

    Optional<ClassSessionChange> findBySchedule_ScheduleIdAndOriginalDate(UUID scheduleId, LocalDate originalDate);

    /** Mọi thay đổi (dời / hủy) của các lớp — dùng để sinh lịch buổi học của khóa. Lấy kèm buổi hằng tuần và lớp (một câu truy vấn). */
    @Query("SELECT c FROM ClassSessionChange c JOIN FETCH c.schedule s JOIN FETCH s.space sp WHERE sp.spaceId IN :spaceIds")
    List<ClassSessionChange> findBySchedule_Space_SpaceIdIn(@Param("spaceIds") Collection<UUID> spaceIds);

    /**
     * Các lần dời / hủy riêng CHƯA tới của một buổi hằng tuần (ngày gốc hoặc ngày dời tới từ :from trở đi), theo ngày gốc.
     * Dùng khi gia sư đổi lịch cố định: các buổi này được giữ nguyên, lịch mới áp dụng từ tuần sau buổi cuối cùng.
     */
    @Query("""
            SELECT c FROM ClassSessionChange c
            WHERE c.schedule.scheduleId = :scheduleId AND (c.originalDate >= :from OR c.newDate >= :from)
            ORDER BY c.originalDate
            """)
    List<ClassSessionChange> findUpcomingOfSchedule(@Param("scheduleId") UUID scheduleId, @Param("from") LocalDate from);

    /** Bỏ các thay đổi chưa tới (theo ngày gốc) của một buổi hằng tuần — dùng khi gia sư xóa buổi đó. */
    long deleteBySchedule_ScheduleIdAndOriginalDateGreaterThanEqual(UUID scheduleId, LocalDate from);
}
