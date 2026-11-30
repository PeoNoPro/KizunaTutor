package com.kizuna.features.practice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Các lỗi nhóm chỉ ra khi review PR #27 (FE-13): đường dẫn tệp có chữ ký, kiểm tra nội dung tệp.
 * Ba ca về lưu đáp án khi hết giờ và sửa đáp án đề đã có người làm đã chuyển sang practice/unit (PracticeAnswerTest, PracticeQuestionEditTest).
 */
class PracticeReviewFixesTest {
    private static final UUID LEARNER = UUID.randomUUID(), ATTEMPT = UUID.randomUUID(), QUESTION = UUID.randomUUID();

    @Test
    void mediaLinksStayValidAfterRestartWhenASecretIsConfigured() {
        UUID file = UUID.randomUUID();
        String path = new PracticeMediaTokens("same-server-secret").path(file);
        var query = path.substring(path.indexOf('?') + 1).split("&");
        long exp = Long.parseLong(query[0].substring(4));
        String sig = query[1].substring(4);
        // "Khởi động lại": tạo bộ ký mới với cùng khóa cấu hình.
        assertTrue(new PracticeMediaTokens("same-server-secret").valid(file, exp, sig));
        assertFalse(new PracticeMediaTokens("another-secret").valid(file, exp, sig));
    }

    @Test
    void fileSignaturesAreCheckedNotOnlyTheDeclaredType() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        byte[] jpg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] mp3 = {'I', 'D', '3', 4, 0};
        byte[] text = "<html>not an image</html>".getBytes();
        assertTrue(PracticeFileTypes.image("png", png));
        assertTrue(PracticeFileTypes.image("jpg", jpg));
        assertFalse(PracticeFileTypes.image("png", text));
        assertFalse(PracticeFileTypes.image("png", jpg), "đuôi PNG nhưng nội dung là JPG");
        assertTrue(PracticeFileTypes.audio("mp3", mp3));
        assertFalse(PracticeFileTypes.audio("mp3", text));

        // Đọc trước 16 byte nhưng không làm mất dữ liệu khi lưu.
        var in = new BufferedInputStream(new ByteArrayInputStream(png));
        PracticeFileTypes.head(in);
        assertArrayEquals(png, in.readAllBytes());
    }

}
