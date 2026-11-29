package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.service.NotificationInboxService.PreferenceGroup;
import com.kizuna.features.notification.service.NotificationInboxService.PreferenceUpdate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Lưu tùy chọn nhận thông báo - NotificationInboxService.savePreferences(PreferenceUpdate).
 * Phải gửi đủ 6 nhóm, mỗi nhóm đúng một lần, có giá trị cho cả 2 kênh; phiên bản cũ thì 409, không ghi đè.
 */
class NotificationPreferenceSaveTest extends InboxUnitTestBase {
    private static final String STALE = "Tùy chọn đã được thay đổi ở nơi khác. Vui lòng tải lại trước khi lưu.";
    private static final List<String> TYPES = List.of("SYSTEM", "TRIAL", "CONNECTION", "ASSIGNMENT", "PAYMENT", "TICKET");

    private static List<PreferenceGroup> allGroups() {
        return TYPES.stream().map(type -> new PreferenceGroup(type, true, "PAYMENT".equals(type))).toList();
    }

    private static List<PreferenceGroup> replace(int index, PreferenceGroup group) {
        var groups = new ArrayList<>(allGroups());
        groups.set(index, group);
        return groups;
    }

    private void neverLocked() { verify(inbox, never()).lockPreferenceVersion(any()); verify(inbox, never()).savePreferences(any(), any()); }

    @Test @DisplayName("UTCID01: Correct version, all 6 categories -> whole table saved once, new table returned")
    void utcid01_saveAll() {
        when(inbox.lockPreferenceVersion(OWNER)).thenReturn(2L);
        when(inbox.preferences(OWNER)).thenReturn(Map.of());
        when(inbox.preferenceVersion(OWNER)).thenReturn(3L);

        var view = service.savePreferences(new PreferenceUpdate(2L, allGroups()));

        verify(inbox).savePreferences(eq(OWNER), argThat(saved -> saved.size() == 6
                && saved.stream().anyMatch(p -> p.type().equals("PAYMENT") && p.inApp() && p.email())));
        assertEquals(3L, view.get("version"));
    }

    @Test @DisplayName("UTCID02: First save (version 0) with every channel turned off -> saved")
    void utcid02_firstSaveAllOff() {
        when(inbox.lockPreferenceVersion(OWNER)).thenReturn(0L);
        when(inbox.preferences(OWNER)).thenReturn(Map.of());
        var off = TYPES.stream().map(type -> new PreferenceGroup(type, false, false)).toList();
        service.savePreferences(new PreferenceUpdate(0L, off));
        verify(inbox).savePreferences(eq(OWNER), argThat(saved -> saved.size() == 6 && saved.stream().noneMatch(p -> p.inApp() || p.email())));
    }

    @Test @DisplayName("UTCID03: Only 5 categories sent (one missing, below boundary) -> 400")
    void utcid03_fiveGroups() {
        assertEquals(INVALID, fails(400, () -> service.savePreferences(new PreferenceUpdate(0L, allGroups().subList(0, 5)))).getMessage());
        neverLocked();
    }

    @Test @DisplayName("UTCID04: 7 categories sent (one extra, over boundary) -> 400")
    void utcid04_sevenGroups() {
        var groups = new ArrayList<>(allGroups());
        groups.add(new PreferenceGroup("SYSTEM", true, true));
        fails(400, () -> service.savePreferences(new PreferenceUpdate(0L, groups)));
        neverLocked();
    }

    @Test @DisplayName("UTCID05: Stale version (changed in another tab) -> 409, nothing overwritten")
    void utcid05_staleVersion() {
        when(inbox.lockPreferenceVersion(OWNER)).thenReturn(3L);
        assertEquals(STALE, fails(409, () -> service.savePreferences(new PreferenceUpdate(2L, allGroups()))).getMessage());
        verify(inbox, never()).savePreferences(any(), any());
    }

    @Test @DisplayName("UTCID06: A category sent twice (6 rows but another category missing) -> 400")
    void utcid06_duplicateGroup() {
        fails(400, () -> service.savePreferences(new PreferenceUpdate(0L, replace(4, new PreferenceGroup("SYSTEM", true, false)))));
        neverLocked();
    }

    @Test @DisplayName("UTCID07: Category not in the list ('CHAT') -> 400")
    void utcid07_unknownGroup() {
        fails(400, () -> service.savePreferences(new PreferenceUpdate(0L, replace(5, new PreferenceGroup("CHAT", true, false)))));
        neverLocked();
    }

    @Test @DisplayName("UTCID08: A channel value missing (Email = null) -> 400")
    void utcid08_missingChannelValue() {
        fails(400, () -> service.savePreferences(new PreferenceUpdate(0L, replace(0, new PreferenceGroup("SYSTEM", true, null)))));
        neverLocked();
    }

    @Test @DisplayName("UTCID09: Version not sent -> 400")
    void utcid09_missingVersion() {
        fails(400, () -> service.savePreferences(new PreferenceUpdate(null, allGroups())));
        neverLocked();
    }

    @Test @DisplayName("UTCID10: No request body -> 400")
    void utcid10_emptyRequest() {
        fails(400, () -> service.savePreferences(null));
        neverLocked();
    }

    @Test @DisplayName("UTCID11: Not logged in -> 401, nothing saved")
    void utcid11_notLoggedIn() {
        notLoggedIn();
        assertEquals(NOT_LOGGED_IN, fails(401, () -> service.savePreferences(new PreferenceUpdate(0L, allGroups()))).getMessage());
        neverLocked();
    }

    @Test @DisplayName("UTCID12: Database error while saving -> 503")
    void utcid12_databaseError() {
        when(inbox.lockPreferenceVersion(OWNER)).thenReturn(0L);
        doThrow(dbDown()).when(inbox).savePreferences(eq(OWNER), any());
        assertEquals(UNAVAILABLE, fails(503, () -> service.savePreferences(new PreferenceUpdate(0L, allGroups()))).getMessage());
    }
}
