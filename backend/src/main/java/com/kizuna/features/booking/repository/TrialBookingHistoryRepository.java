package com.kizuna.features.booking.repository;

import com.kizuna.features.booking.entity.TrialBookingHistory;
import com.kizuna.features.booking.entity.TrialBookingStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface TrialBookingHistoryRepository extends JpaRepository<TrialBookingHistory, UUID> {

    List<TrialBookingHistory> findByTrialBookingBookingIdOrderByCreatedAtDesc(UUID bookingId);

    /**
     * Học viên đã TỰ hủy một buổi học thử với gia sư này mà gia sư từng đồng ý (CONFIRMED / RESCHEDULED),
     * kể cả khi học viên đổi giờ cho buổi quay về chờ duyệt rồi mới hủy: coi như đã dùng lượt học thử.
     */
    @Query("""
            SELECT COUNT(h) > 0 FROM TrialBookingHistory h
            WHERE h.trialBooking.learner.learnerId = :learnerId
              AND h.trialBooking.tutor.tutorId = :tutorId
              AND h.newStatus = :cancelled
              AND h.changedByUser = h.trialBooking.learner.user
              AND EXISTS (SELECT 1 FROM TrialBookingHistory a
                          WHERE a.trialBooking = h.trialBooking AND a.newStatus IN :accepted)
            """)
    boolean existsLearnerCancelAfterAccepted(@Param("learnerId") UUID learnerId,
                                             @Param("tutorId") UUID tutorId,
                                             @Param("cancelled") TrialBookingStatus cancelled,
                                             @Param("accepted") Collection<TrialBookingStatus> accepted);
}

