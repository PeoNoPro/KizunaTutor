package com.kizuna.features.profile.unit;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.features.profile.dto.request.UpdateTutorProfileRequest;
import com.kizuna.features.profile.service.impl.TutorProfileServiceImpl;
import com.kizuna.features.tutor_search.service.TutorSearchService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-02 / UC-02.04 Update Tutor Profile - TutorProfileServiceImpl.updateMyProfile(email, request)
 * và ràng buộc dữ liệu trên UpdateTutorProfileRequest.
 */
class TutorProfileUpdateTest extends ProfileUnitTestBase {
    private static final String COARSE = "Địa chỉ công khai chỉ nên ghi Quận/Huyện hoặc khu vực chung, không ghi số nhà, tên đường hay tọa độ chi tiết.";
    private final TutorSearchService search = mock(TutorSearchService.class);
    private final TutorProfileServiceImpl service = new TutorProfileServiceImpl(users, tutors, avatars, search);

    {
        when(search.getAvailableLocations()).thenReturn(List.of("Hà Nội", "TP. Hồ Chí Minh"));
        when(tutors.saveAndFlush(any(Tutor.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static UpdateTutorProfileRequest req(String headline, String bio, Integer years, String rate,
                                                 String jlpt, String province, String area) {
        return new UpdateTutorProfileRequest("Tran Thi C", "0912345678", NEW_AVATAR, headline, bio, years,
                rate == null ? null : new BigDecimal(rate), jlpt, province, area);
    }

    private static UpdateTutorProfileRequest valid() {
        return req("JLPT N1 teacher", "Bio", 3, "200000", "N1", "Hà Nội", "Cầu Giấy");
    }

    private Tutor existingTutor(User u) {
        Tutor t = Tutor.builder().user(u).build();
        when(tutors.findByUser_UserId(USER_ID)).thenReturn(Optional.of(t));
        return t;
    }

    // ---- Logic trong service ----

    @Test @DisplayName("UTCID01: Cập nhật hợp lệ -> lưu user và tutor, địa chỉ Tỉnh - Khu vực, xóa ảnh cũ")
    void utcid01_validUpdate() {
        // Cập nhật hợp lệ -> lưu user và tutor, địa chỉ = 'Tỉnh - Khu vực'
        {
            User u = loggedIn("ROLE_TUTOR");
            Tutor t = existingTutor(u);
            phoneTaken(false);

            var dto = service.updateMyProfile(EMAIL, valid());

            assertEquals("Tran Thi C", u.getFullName());
            assertEquals("JLPT N1 teacher", t.getHeadline());
            assertEquals((short) 3, t.getExperienceYears());
            assertEquals(0, new BigDecimal("200000").compareTo(t.getHourlyRate()));
            assertEquals("N1", t.getHighestJlptLevel());
            assertEquals("Hà Nội - Cầu Giấy", t.getAddress());
            verify(users).saveAndFlush(u);
            verify(tutors).saveAndFlush(t);
            assertEquals("Hà Nội", dto.province());
        }
        clearInvocations(avatars);
        // Đổi ảnh đại diện -> sau khi lưu gọi xóa ảnh cũ
        {
            User u = loggedIn("ROLE_TUTOR");
            existingTutor(u);
            phoneTaken(false);

            service.updateMyProfile(EMAIL, valid());

            verify(avatars).requireOwnAvatar(NEW_AVATAR, OLD_AVATAR, USER_ID);
            verify(avatars).deleteReplaced(OLD_AVATAR, NEW_AVATAR);
        }
    }

    @Test @DisplayName("UTCID02: Tỉnh ngoài danh sách / khu vực ghi số nhà hoặc tọa độ -> 400, không lưu")
    void utcid02_invalidAddress() {
        // Tỉnh không thuộc danh sách hỗ trợ -> 400 'Tỉnh/Thành phố không nằm trong danh sách hỗ trợ.'
        {
            loggedIn("ROLE_TUTOR");
            var ex = assertThrows(BadRequestException.class,
                    () -> service.updateMyProfile(EMAIL, req("H", null, 1, "1", "N1", "Paris", null)));
            assertEquals("Tỉnh/Thành phố không nằm trong danh sách hỗ trợ.", ex.getMessage());
            verify(search).getAvailableLocations();
            verify(users, never()).saveAndFlush(any());
        }
        // Khu vực có số nhà và tên đường '12 Nguyễn Trãi' -> 400 địa chỉ quá chi tiết
        {
            loggedIn("ROLE_TUTOR");
            var ex = assertThrows(BadRequestException.class,
                    () -> service.updateMyProfile(EMAIL, req("H", null, 1, "1", "N1", "Hà Nội", "12 Nguyễn Trãi")));
            assertEquals(COARSE, ex.getMessage());
            verify(users, never()).saveAndFlush(any());
        }
        // Khu vực là tọa độ GPS -> 400 địa chỉ quá chi tiết
        {
            loggedIn("ROLE_TUTOR");
            var ex = assertThrows(BadRequestException.class,
                    () -> service.updateMyProfile(EMAIL, req("H", null, 1, "1", "N1", "Hà Nội", "21.0285, 105.8542")));
            assertEquals(COARSE, ex.getMessage());
        }
    }

    @Test @DisplayName("UTCID03: SĐT đã thuộc tài khoản khác -> 409, không lưu")
    void utcid03_phoneTaken() {
        loggedIn("ROLE_TUTOR");
        phoneTaken(true);
        var ex = assertThrows(ConflictException.class, () -> service.updateMyProfile(EMAIL, valid()));
        assertEquals("Số điện thoại này đã được liên kết với một tài khoản khác trong hệ thống.", ex.getMessage());
        verify(tutors, never()).saveAndFlush(any());
    }

    // ---- Ràng buộc dữ liệu (Bean Validation) ----

    @Test @DisplayName("UTCID04: Tiêu đề bắt buộc, tối đa 200 ký tự; giới thiệu tối đa 3000 ký tự")
    void utcid04_textRules() {
        // Dữ liệu hợp lệ -> không có lỗi
        {
            assertTrue(violations(valid()).isEmpty());
        }
        // Tiêu đề trống -> 'Vui lòng nhập tiêu đề giảng dạy.'
        {
            assertTrue(hasError(req(" ", null, 1, "1", "N1", "Hà Nội", null), "headline", "Vui lòng nhập tiêu đề giảng dạy."));
        }
        // Tiêu đề 200 ký tự (biên) -> hợp lệ
        {
            assertTrue(violations(req(chars(200), null, 1, "1", "N1", "Hà Nội", null)).isEmpty());
        }
        // Tiêu đề 201 ký tự -> 'Tiêu đề giảng dạy tối đa 200 ký tự.'
        {
            assertTrue(hasError(req(chars(201), null, 1, "1", "N1", "Hà Nội", null), "headline", "Tiêu đề giảng dạy tối đa 200 ký tự."));
        }
        // Giới thiệu 3000 ký tự (biên) -> hợp lệ
        {
            assertTrue(violations(req("H", chars(3000), 1, "1", "N1", "Hà Nội", null)).isEmpty());
        }
        // Giới thiệu 3001 ký tự -> 'Giới thiệu bản thân tối đa 3000 ký tự.'
        {
            assertTrue(hasError(req("H", chars(3001), 1, "1", "N1", "Hà Nội", null), "bio", "Giới thiệu bản thân tối đa 3000 ký tự."));
        }
    }

    @Test @DisplayName("UTCID05: Kinh nghiệm 0 / 50 năm -> hợp lệ; -1 / 51 năm -> lỗi")
    void utcid05_experienceRules() {
        // Kinh nghiệm 0 năm (biên dưới) -> hợp lệ
        {
            assertTrue(violations(req("H", null, 0, "1", "N1", "Hà Nội", null)).isEmpty());
        }
        // Kinh nghiệm 50 năm (biên trên) -> hợp lệ
        {
            assertTrue(violations(req("H", null, 50, "1", "N1", "Hà Nội", null)).isEmpty());
        }
        // Kinh nghiệm -1 năm -> 'Số năm kinh nghiệm phải từ 0 đến 50 năm.'
        {
            assertTrue(hasError(req("H", null, -1, "1", "N1", "Hà Nội", null), "experienceYears", "Số năm kinh nghiệm phải từ 0 đến 50 năm."));
        }
        // Kinh nghiệm 51 năm -> 'Số năm kinh nghiệm phải từ 0 đến 50 năm.'
        {
            assertTrue(hasError(req("H", null, 51, "1", "N1", "Hà Nội", null), "experienceYears", "Số năm kinh nghiệm phải từ 0 đến 50 năm."));
        }
    }

    @Test @DisplayName("UTCID06: Học phí 0 / 50.000.000 -> hợp lệ; 50.000.001 -> lỗi")
    void utcid06_rateRules() {
        // Học phí 0 VND (biên dưới) -> hợp lệ
        {
            assertTrue(violations(req("H", null, 1, "0", "N1", "Hà Nội", null)).isEmpty());
        }
        // Học phí 50.000.000 VND (biên trên) -> hợp lệ
        {
            assertTrue(violations(req("H", null, 1, "50000000", "N1", "Hà Nội", null)).isEmpty());
        }
        // Học phí 50.000.001 VND -> 'Học phí vượt quá giới hạn cho phép.'
        {
            assertTrue(hasError(req("H", null, 1, "50000001", "N1", "Hà Nội", null), "hourlyRate", "Học phí vượt quá giới hạn cho phép."));
        }
    }

    @Test @DisplayName("UTCID07: Chưa chọn JLPT / khu vực 151 ký tự -> lỗi")
    void utcid07_jlptAndAreaRules() {
        // Chưa chọn trình độ JLPT -> 'Vui lòng chọn trình độ JLPT cao nhất.'
        {
            assertTrue(hasError(req("H", null, 1, "1", "", "Hà Nội", null), "highestJlptLevel", "Vui lòng chọn trình độ JLPT cao nhất."));
        }
        // Khu vực 151 ký tự -> 'Quận/Huyện hoặc khu vực tối đa 150 ký tự.'
        {
            assertTrue(hasError(req("H", null, 1, "1", "N1", "Hà Nội", chars(151)), "addressDetail", "Quận/Huyện hoặc khu vực tối đa 150 ký tự."));
        }
    }
}
