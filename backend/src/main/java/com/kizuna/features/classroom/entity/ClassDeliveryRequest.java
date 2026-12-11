package com.kizuna.features.classroom.entity;

import com.kizuna.core.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Đề nghị đổi hình thức học / địa điểm của gia sư, chờ học viên đồng ý (bảng class_delivery_requests, migration 042).
 * Tạo khi đổi online ↔ trực tiếp hoặc đổi địa điểm (đổi link lớp online thì áp dụng ngay); lớp giữ hình thức cũ tới khi học viên đồng ý.
 * status: PENDING → ACCEPTED / DECLINED / EXPIRED / WITHDRAWN / CANCELLED. Mỗi lớp tối đa 1 đề nghị PENDING.
 */
@Entity
@Table(name = "class_delivery_requests")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ClassDeliveryRequest extends BaseEntity {

    public static final String PENDING = "PENDING";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String DECLINED = "DECLINED";
    public static final String EXPIRED = "EXPIRED";
    public static final String WITHDRAWN = "WITHDRAWN";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "request_id", updatable = false, nullable = false)
    private UUID requestId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "space_id", nullable = false, updatable = false)
    private LearningSpace space;

    @Column(name = "learning_mode", nullable = false, length = 20)
    private String learningMode;

    /** Link phòng học khi đề nghị chuyển sang online (migration 044); null với đề nghị học trực tiếp. */
    @Column(name = "meeting_link", length = 500)
    private String meetingLink;

    @Column(name = "location_details", length = 500)
    private String locationDetails;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = PENDING;

    @Column(name = "decline_reason", length = 1000)
    private String declineReason;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "responded_at")
    private OffsetDateTime respondedAt;
}
