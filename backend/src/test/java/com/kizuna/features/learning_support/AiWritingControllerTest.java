package com.kizuna.features.learning_support;

import com.kizuna.core.entity.User;
import com.kizuna.features.learning_support.controller.AiWritingController;
import com.kizuna.features.learning_support.dto.AiWritingCheckRequest;
import com.kizuna.features.learning_support.dto.AiWritingCheckResponse;
import com.kizuna.features.learning_support.service.AiWritingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("AI Writing Controller Unit Tests")
class AiWritingControllerTest {

    private AiWritingService aiWritingService;
    private AiWritingController controller;

    @BeforeEach
    void setUp() {
        aiWritingService = Mockito.mock(AiWritingService.class);
        controller = new AiWritingController(aiWritingService);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Người dùng đã đăng nhập trong SecurityContext -> Gọi checkWriting(request, user)")
    void checkWriting_withAuthenticatedUser_shouldPassUserToService() {
        User user = User.builder().userId(UUID.randomUUID()).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        AiWritingCheckRequest req = AiWritingCheckRequest.builder().text("私は学生です。").build();
        AiWritingCheckResponse mockResponse = AiWritingCheckResponse.builder().score(90).build();
        when(aiWritingService.checkWriting(req, user)).thenReturn(mockResponse);

        ResponseEntity<AiWritingCheckResponse> resp = controller.checkWriting(req);

        assertEquals(HttpStatus.OK, resp.getStatusCode());
        verify(aiWritingService).checkWriting(req, user);
    }

    @Test
    @DisplayName("UTCID01 (Normal): Kiểm tra bài viết tiếng Nhật hợp lệ -> Trả về HTTP 200 và kết quả phân tích sửa câu")
    void checkWriting_validText_shouldReturnOkWithFeedback() {
        AiWritingCheckRequest req = AiWritingCheckRequest.builder()
                .text("わたしは学校に行きます。")
                .jlptLevel("N5")
                .formality("POLITE")
                .build();

        AiWritingCheckResponse mockResponse = AiWritingCheckResponse.builder()
                .originalText(req.getText())
                .correctedText("私は学校へ行きます。")
                .score(95)
                .overallComment("Câu diễn đạt rất tự nhiên.")
                .errors(List.of())
                .build();

        when(aiWritingService.checkWriting(any(AiWritingCheckRequest.class))).thenReturn(mockResponse);

        ResponseEntity<AiWritingCheckResponse> resp = controller.checkWriting(req);

        assertNotNull(resp);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertNotNull(resp.getBody());
        assertEquals(95, resp.getBody().getScore());
        assertEquals("私は学校へ行きます。", resp.getBody().getCorrectedText());
        verify(aiWritingService, times(1)).checkWriting(any(AiWritingCheckRequest.class));
    }

    @Test
    @DisplayName("UTCID02 (Boundary): Kiểm tra bài viết có text = null -> Controller ghi nhận length = 0 và xử lý an toàn")
    void checkWriting_nullText_shouldHandleSafelyWithoutNpe() {
        AiWritingCheckRequest req = AiWritingCheckRequest.builder()
                .text(null)
                .jlptLevel("N5")
                .build();

        AiWritingCheckResponse emptyResponse = AiWritingCheckResponse.builder()
                .originalText("")
                .score(0)
                .overallComment("Vui lòng nhập nội dung bài viết.")
                .errors(List.of())
                .build();

        when(aiWritingService.checkWriting(any(AiWritingCheckRequest.class))).thenReturn(emptyResponse);

        ResponseEntity<AiWritingCheckResponse> resp = controller.checkWriting(req);

        assertNotNull(resp);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertNotNull(resp.getBody());
        assertEquals(0, resp.getBody().getScore());
        verify(aiWritingService, times(1)).checkWriting(any(AiWritingCheckRequest.class));
    }
}
