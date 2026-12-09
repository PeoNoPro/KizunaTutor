package com.kizuna.features.classroom.entity;



import com.kizuna.core.entity.*;
import com.kizuna.core.entity.BaseEntity;
import com.kizuna.core.entity.User;
import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcType;
import org.hibernate.dialect.PostgreSQLEnumJdbcType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Entity Không Gian Học Tập (Learning Space) kết nối giữa Gia Sư và Học Viên.
 * Chỉ học viên nằm trong Learning Space có status = ACTIVE mới được mở khóa
 * phân hệ "Học tập & Luyện tập" chuyên sâu (Shodo Canvas, Bộ Thẻ, Minigame).
 */
@Entity
@Table(name = "learning_spaces")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LearningSpace extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "space_id", updatable = false, nullable = false)
    private UUID spaceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tutor_id", nullable = false)
    private Tutor tutor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "learner_id", nullable = false)
    private Learner learner;

    @Column(name = "title", length = 150, nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", columnDefinition = "learning_space_status_enum", nullable = false)
    @JdbcType(PostgreSQLEnumJdbcType.class)
    @Builder.Default
    private LearningSpaceStatus status = LearningSpaceStatus.ACTIVE;

    /** Migration 039: lý do lớp đóng khi chưa bắt đầu (học viên từ chối / quá hạn xác nhận). */
    @Column(name = "status_note", columnDefinition = "TEXT")
    private String statusNote;

    /** FE-06 (migration 016): ngày bắt đầu khóa học do gia sư chọn khi tạo lớp. */
    @Column(name = "course_start_date")
    private LocalDate courseStartDate;

    /** FE-06 (migration 016): tổng số buổi của khóa; null = lớp tạo trước đây, lịch lặp hằng tuần. */
    @Column(name = "total_sessions")
    private Integer totalSessions;

    /** Migration 029: hình thức học của cả lớp, ONLINE | OFFLINE. */
    @Column(name = "learning_mode", nullable = false, length = 20)
    @Builder.Default
    private String learningMode = "ONLINE";

    /** Link phòng học (lớp online), gia sư nhập. */
    @Column(name = "meeting_link", length = 500)
    private String meetingLink;

    /** Địa điểm học (lớp trực tiếp). */
    @Column(name = "location_details", columnDefinition = "TEXT")
    private String locationDetails;

    /** Số sao học viên của lớp đã chấm gia sư của lớp (1 đánh giá / học viên / gia sư, migration 044); null = chưa đánh giá. */
    @org.hibernate.annotations.Formula("(SELECT tr.rating FROM tutor_reviews tr WHERE tr.learner_id = learner_id AND tr.tutor_id = tutor_id)")
    private java.math.BigDecimal reviewRating;

    /** Nhận xét của đánh giá trên (để điền sẵn khi học viên sửa). */
    @org.hibernate.annotations.Formula("(SELECT tr.comment FROM tutor_reviews tr WHERE tr.learner_id = learner_id AND tr.tutor_id = tutor_id)")
    private String reviewComment;
}
