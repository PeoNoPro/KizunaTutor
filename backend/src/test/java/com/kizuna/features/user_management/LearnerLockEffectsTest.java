package com.kizuna.features.user_management;

import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.user_management.repository.ManagedUserRepository;
import com.kizuna.features.user_management.repository.ManagedUserRepository.LearnerClass;
import com.kizuna.features.user_management.repository.ManagedUserRepository.LearnerRequest;
import com.kizuna.features.user_management.repository.ManagedUserRepository.LearnerTrial;
import com.kizuna.features.user_management.service.LearnerLockEffects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** FE-14: khóa học viên thì hủy học thử / yêu cầu kết nối đang chờ và báo gia sư; lớp giữ nguyên, chỉ báo gia sư. */
class LearnerLockEffectsTest {

    private static final UUID LEARNER = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000003");
    private static final UUID MANAGER = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
    private static final UUID TUTOR = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID CHANGE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000004");
    private static final UUID BOOKING = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final UUID REQUEST = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");
    private static final UUID SPACE = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000003");

    private ManagedUserRepository repository;
    private NotificationEvents notifications;
    private LearnerLockEffects effects;

    @BeforeEach
    void setUp() {
        repository = mock(ManagedUserRepository.class);
        notifications = mock(NotificationEvents.class);
        effects = new LearnerLockEffects(repository, notifications, Runnable::run);
        when(repository.openTrialsOfLearner(LEARNER)).thenReturn(List.of());
        when(repository.pendingRequestsOfLearner(LEARNER)).thenReturn(List.of());
        when(repository.openClassesOfLearner(LEARNER)).thenReturn(List.of());
    }

    @Test
    void tamKhoa_huyHocThu_vaBaoGiaSuTheoGioViet() {
        var trial = new LearnerTrial(BOOKING, "CONFIRMED", REQUEST, OffsetDateTime.parse("2026-12-20T02:00:00Z"), TUTOR);
        when(repository.openTrialsOfLearner(LEARNER)).thenReturn(List.of(trial));
        when(repository.cancelTrial(any(), eq(MANAGER), anyString())).thenReturn(true);

        effects.apply(LEARNER, "Nguyễn Văn An", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);

        var content = ArgumentCaptor.forClass(String.class);
        verify(notifications).publish(eq("learner-lock:" + CHANGE + ":trial:" + BOOKING), eq("TRIAL"), eq("Buổi học thử đã bị hủy"),
                content.capture(), eq("/tutor/connections"), eq(List.of(TUTOR)));
        assertThat(content.getValue()).contains("Nguyễn Văn An").contains("09:00 ngày 20/12/2026").contains("tạm ngưng");
    }

    @Test
    void tamKhoa_hocThuDaBiDoiTruoc_khongBao() {
        var trial = new LearnerTrial(BOOKING, "PENDING", null, OffsetDateTime.parse("2026-12-20T02:00:00Z"), TUTOR);
        when(repository.openTrialsOfLearner(LEARNER)).thenReturn(List.of(trial));
        when(repository.cancelTrial(any(), any(), anyString())).thenReturn(false);

        effects.apply(LEARNER, "An", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);

        verify(notifications, never()).publish(anyString(), eq("TRIAL"), anyString(), anyString(), anyString(), any());
    }

    @Test
    void tamKhoa_baoGiaSuLopTamNgung_vaHuyYeuCauKetNoi() {
        when(repository.pendingRequestsOfLearner(LEARNER)).thenReturn(List.of(new LearnerRequest(REQUEST, TUTOR)));
        when(repository.cancelPendingRequest(REQUEST)).thenReturn(true);
        when(repository.openClassesOfLearner(LEARNER)).thenReturn(List.of(new LearnerClass(SPACE, "N3 buổi tối", TUTOR)));

        effects.apply(LEARNER, "An", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);

        verify(notifications).publish(eq("learner-lock:" + CHANGE + ":request:" + REQUEST), eq("CONNECTION"), eq("Yêu cầu kết nối đã bị hủy"),
                anyString(), eq("/tutor/connections?tab=direct"), eq(List.of(TUTOR)));
        var content = ArgumentCaptor.forClass(String.class);
        verify(notifications).publish(eq("learner-lock:" + CHANGE + ":class:" + SPACE), eq("CONNECTION"), eq("Lớp học tạm ngưng"),
                content.capture(), eq("/tutor/classrooms"), eq(List.of(TUTOR)));
        assertThat(content.getValue()).contains("An").contains("N3 buổi tối");
    }

    @Test
    void camVinhVien_baoLopKhongTheTiepTuc() {
        when(repository.openClassesOfLearner(LEARNER)).thenReturn(List.of(new LearnerClass(SPACE, "N3 buổi tối", TUTOR)));

        effects.apply(LEARNER, "An", "ACTIVE", "BANNED", MANAGER, CHANGE);

        verify(notifications).publish(anyString(), eq("CONNECTION"), eq("Lớp học không thể tiếp tục"), anyString(), eq("/tutor/classrooms"), eq(List.of(TUTOR)));
    }

    @Test
    void moLaiTuTamKhoa_baoGiaSuLopHocTiep_khongHuyGi() {
        when(repository.openClassesOfLearner(LEARNER)).thenReturn(List.of(new LearnerClass(SPACE, "N3 buổi tối", TUTOR)));

        effects.apply(LEARNER, "An", "SUSPENDED", "ACTIVE", MANAGER, CHANGE);

        verify(notifications).publish(eq("learner-reopen:" + CHANGE + ":class:" + SPACE), eq("CONNECTION"), eq("Lớp học tiếp tục"),
                anyString(), eq("/tutor/classrooms"), eq(List.of(TUTOR)));
        verify(repository, never()).openTrialsOfLearner(any());
        verify(repository, never()).cancelPendingRequest(any());
    }

    @Test
    void moLaiTuCam_khongBao() {
        effects.apply(LEARNER, "An", "BANNED", "ACTIVE", MANAGER, CHANGE);
        verifyNoInteractions(notifications);
    }
}
