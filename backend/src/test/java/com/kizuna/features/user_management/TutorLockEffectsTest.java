package com.kizuna.features.user_management;

import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.user_management.repository.ManagedUserRepository;
import com.kizuna.features.user_management.repository.ManagedUserRepository.OpenClass;
import com.kizuna.features.user_management.repository.ManagedUserRepository.OpenTrial;
import com.kizuna.features.user_management.repository.ManagedUserRepository.PendingRequest;
import com.kizuna.features.user_management.service.TutorLockEffects;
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

/** FE-14: khóa gia sư thì hủy yêu cầu học thử / kết nối đang chờ và báo học viên; lớp giữ nguyên, chỉ báo. */
class TutorLockEffectsTest {

    private static final UUID TUTOR = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
    private static final UUID LEARNER = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000003");
    private static final UUID CHANGE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000004");
    private static final UUID BOOKING = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final UUID REQUEST = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");
    private static final UUID SPACE = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000003");

    private ManagedUserRepository repository;
    private NotificationEvents notifications;
    private TutorLockEffects effects;

    @BeforeEach
    void setUp() {
        repository = mock(ManagedUserRepository.class);
        notifications = mock(NotificationEvents.class);
        effects = new TutorLockEffects(repository, notifications, Runnable::run);
        when(repository.openTrialsOfTutor(TUTOR)).thenReturn(List.of());
        when(repository.pendingRequestsOfTutor(TUTOR)).thenReturn(List.of());
        when(repository.openClassesOfTutor(TUTOR)).thenReturn(List.of());
    }

    @Test
    void tamKhoa_huyHocThuChoXacNhan_vaBaoHocVienTheoGioViet() {
        var trial = new OpenTrial(BOOKING, "PENDING", REQUEST, OffsetDateTime.parse("2026-12-20T02:00:00Z"), LEARNER);
        when(repository.openTrialsOfTutor(TUTOR)).thenReturn(List.of(trial));
        when(repository.cancelTrial(eq(trial), eq(MANAGER), anyString())).thenReturn(true);

        effects.apply(TUTOR, "Yamada", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);

        var content = ArgumentCaptor.forClass(String.class);
        verify(notifications).publish(eq("tutor-lock:" + CHANGE + ":trial:" + BOOKING), eq("TRIAL"), eq("Buổi học thử đã bị hủy"),
                content.capture(), eq("/pages/learner-requests/?tab=trial"), eq(List.of(LEARNER)));
        assertThat(content.getValue()).contains("Yamada").contains("09:00 ngày 20/12/2026").contains("tạm ngưng");
    }

    @Test
    void tamKhoa_hocThuDaBiNguoiKhacDoi_khongBao() {
        var trial = new OpenTrial(BOOKING, "PENDING", null, OffsetDateTime.parse("2026-12-20T02:00:00Z"), LEARNER);
        when(repository.openTrialsOfTutor(TUTOR)).thenReturn(List.of(trial));
        when(repository.cancelTrial(any(), any(), anyString())).thenReturn(false);

        effects.apply(TUTOR, "Yamada", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);

        verify(notifications, never()).publish(anyString(), eq("TRIAL"), anyString(), anyString(), anyString(), any());
    }

    @Test
    void camVinhVien_huyYeuCauKetNoi_vaBaoLopKhongTheTiepTuc() {
        when(repository.pendingRequestsOfTutor(TUTOR)).thenReturn(List.of(new PendingRequest(REQUEST, LEARNER)));
        when(repository.cancelPendingRequest(REQUEST)).thenReturn(true);
        when(repository.openClassesOfTutor(TUTOR)).thenReturn(List.of(new OpenClass(SPACE, "JLPT N3 - Long", LEARNER)));

        effects.apply(TUTOR, "Yamada", "ACTIVE", "BANNED", MANAGER, CHANGE);

        verify(notifications).publish(eq("tutor-lock:" + CHANGE + ":request:" + REQUEST), eq("CONNECTION"),
                eq("Yêu cầu kết nối đã bị hủy"), anyString(), eq("/pages/learner-requests/?tab=direct"), eq(List.of(LEARNER)));
        verify(notifications).publish(eq("tutor-lock:" + CHANGE + ":class:" + SPACE), eq("CONNECTION"),
                eq("Lớp học không thể tiếp tục"), anyString(), eq("/learner/connections"), eq(List.of(LEARNER)));
    }

    @Test
    void tamKhoa_lopDangHoc_chiBao_khongDoiTrangThaiLop() {
        when(repository.openClassesOfTutor(TUTOR)).thenReturn(List.of(new OpenClass(SPACE, "JLPT N3 - Long", LEARNER)));

        effects.apply(TUTOR, "Yamada", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);

        var content = ArgumentCaptor.forClass(String.class);
        verify(notifications).publish(eq("tutor-lock:" + CHANGE + ":class:" + SPACE), eq("CONNECTION"),
                eq("Lớp học tạm ngưng"), content.capture(), anyString(), eq(List.of(LEARNER)));
        assertThat(content.getValue()).contains("\"JLPT N3 - Long\"");
    }

    @Test
    void moLaiTuTamKhoa_baoLopHocTiep_khongHuyGi() {
        when(repository.openClassesOfTutor(TUTOR)).thenReturn(List.of(new OpenClass(SPACE, "JLPT N3 - Long", LEARNER)));

        effects.apply(TUTOR, "Yamada", "SUSPENDED", "ACTIVE", MANAGER, CHANGE);

        verify(repository, never()).openTrialsOfTutor(any());
        verify(repository, never()).pendingRequestsOfTutor(any());
        verify(notifications).publish(eq("tutor-reopen:" + CHANGE + ":class:" + SPACE), eq("CONNECTION"),
                eq("Lớp học tiếp tục"), anyString(), anyString(), eq(List.of(LEARNER)));
    }

    @Test
    void thongBaoChiGuiSauKhiCommit_rollbackThiKhongGui() {
        when(repository.openClassesOfTutor(TUTOR)).thenReturn(List.of(new OpenClass(SPACE, "JLPT N3 - Long", LEARNER)));
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            effects.apply(TUTOR, "Yamada", "ACTIVE", "SUSPENDED", MANAGER, CHANGE);
            verifyNoInteractions(notifications);
            var syncs = org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations();
            syncs.forEach(s -> s.afterCompletion(org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK));
            verifyNoInteractions(notifications);
            syncs.forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            verify(notifications).publish(eq("tutor-lock:" + CHANGE + ":class:" + SPACE), anyString(), anyString(), anyString(), anyString(), any());
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void moLaiTuCam_khongBaoGi() {
        effects.apply(TUTOR, "Yamada", "BANNED", "ACTIVE", MANAGER, CHANGE);

        verifyNoInteractions(notifications);
        verify(repository, never()).openClassesOfTutor(any());
    }
}
