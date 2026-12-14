package com.kizuna.features.profile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.features.profile.dto.request.UpdateTutorProfileRequest;
import com.kizuna.features.profile.dto.response.TutorProfileDetailDto;
import com.kizuna.features.profile.mapper.TutorProfileMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** FE-02: link phòng học trực tuyến mặc định trong hồ sơ gia sư. */
class TutorProfileMeetingLinkTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private static final String LINK = "https://meet.google.com/abc-defg-hij";

    private static UpdateTutorProfileRequest request(String meetingLink) {
        return new UpdateTutorProfileRequest("Nguyễn Gia Sư", "0912345678", null, "Gia sư tiếng Nhật", "Giới thiệu",
                3, new BigDecimal("200000"), "N2", "Hà Nội", "Cầu Giấy", meetingLink);
    }

    private static Set<String> violated(UpdateTutorProfileRequest r) {
        return VALIDATOR.validate(r).stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    private static Tutor tutor(String link) {
        Tutor t = new Tutor();
        t.setMeetingLink(link);
        return t;
    }

    @Test
    @DisplayName("Link hợp lệ / để trống thì qua kiểm tra; sai đầu, có khoảng trắng hoặc quá 500 ký tự thì báo lỗi ở meetingLink")
    void validatesMeetingLink() {
        assertTrue(violated(request(LINK)).isEmpty());
        assertTrue(violated(request("")).isEmpty());
        assertTrue(violated(request(null)).isEmpty());
        assertEquals(Set.of("meetingLink"), violated(request("meet.google.com/abc")));
        assertEquals(Set.of("meetingLink"), violated(request("https://meet.google.com/a b")));
        assertEquals(Set.of("meetingLink"), violated(request("https://x.vn/" + "a".repeat(490))));
    }

    @Test
    @DisplayName("Lưu link mới; chuỗi rỗng thì xóa; không gửi (client cũ) thì giữ nguyên")
    void applyUpdatesClearsOrKeepsLink() {
        Tutor t = tutor("https://meet.google.com/old-link-xyz");
        TutorProfileMapper.apply(request(" " + LINK + " "), new User(), t);
        assertEquals(LINK, t.getMeetingLink());

        TutorProfileMapper.apply(request("  "), new User(), t);
        assertNull(t.getMeetingLink());

        t.setMeetingLink(LINK);
        UpdateTutorProfileRequest legacy = new UpdateTutorProfileRequest("Nguyễn Gia Sư", "0912345678", null,
                "Gia sư tiếng Nhật", "Giới thiệu", 3, new BigDecimal("200000"), "N2", "Hà Nội", "Cầu Giấy");
        assertNull(legacy.meetingLink());
        TutorProfileMapper.apply(legacy, new User(), t);
        assertEquals(LINK, t.getMeetingLink());
    }

    @Test
    @DisplayName("Phản hồi hồ sơ trả về link mặc định")
    void responseCarriesMeetingLink() {
        TutorProfileDetailDto dto = TutorProfileMapper.toResponse(new User(), tutor(LINK));
        assertEquals(LINK, dto.meetingLink());
        assertNull(TutorProfileMapper.toResponse(new User(), null).meetingLink());
    }

    @Test
    @DisplayName("JSON gửi lên đọc đúng meetingLink; thiếu trường thì null (giữ nguyên)")
    void jsonBindsMeetingLink() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String base = "\"fullName\":\"A B\",\"headline\":\"H\",\"experienceYears\":1,\"hourlyRate\":1000,"
                + "\"highestJlptLevel\":\"N2\",\"province\":\"Hà Nội\"";
        assertEquals(LINK, mapper.readValue("{" + base + ",\"meetingLink\":\"" + LINK + "\"}",
                UpdateTutorProfileRequest.class).meetingLink());
        assertNull(mapper.readValue("{" + base + "}", UpdateTutorProfileRequest.class).meetingLink());
    }
}
