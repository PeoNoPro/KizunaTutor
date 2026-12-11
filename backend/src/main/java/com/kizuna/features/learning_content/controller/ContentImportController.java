package com.kizuna.features.learning_content.controller;

import com.kizuna.core.dto.ApiResponse;
import com.kizuna.core.dto.PageResponse;
import com.kizuna.core.entity.User;
import com.kizuna.features.learning_content.dto.ContentImportResponse;
import com.kizuna.features.learning_content.dto.ContentSummaryResponse;
import com.kizuna.features.learning_content.dto.ImportHistoryDetailResponse;
import com.kizuna.features.learning_content.dto.ImportHistoryResponse;
import com.kizuna.features.learning_content.dto.UpdateContentItemRequest;
import com.kizuna.features.learning_content.service.LearningContentService;
import jakarta.validation.Valid;
import com.kizuna.features.payment.service.CurrentUserAccessor;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.learning_content.service.ContentTemplate;
import com.kizuna.features.learning_content.service.ContentType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.UUID;

/**
 * FE-13: cán bộ học vụ xem kho học liệu, nhập từ Excel và xem lịch sử nhập. Chỉ ROLE_ACADEMIC_OFFICER (SecurityConfig).
 * Hợp đồng: specs/013-academic-content-import/contracts/content-import-api.md. Mọi phản hồi bọc ApiResponse.
 * type: kanji | vocabulary | grammar
 */
@RestController
@RequestMapping("/api/academic/content-imports")
@RequiredArgsConstructor
public class ContentImportController {

    private final LearningContentService service;
    private final CurrentUserAccessor currentUser;

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<ContentSummaryResponse>> summary() {
        return ResponseEntity.ok(ApiResponse.ok(service.summary()));
    }

    @GetMapping("/{type}/items")
    public ResponseEntity<ApiResponse<PageResponse<Map<String, Object>>>> items(
            @PathVariable String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String jlpt,
            @RequestParam(defaultValue = "LEVEL") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.listItems(type, keyword, jlpt, sort, page, size)));
    }

    /** Tệp Excel mẫu của một loại học liệu (tiêu đề đúng tên cột + dòng ví dụ + sheet hướng dẫn). */
    @GetMapping("/{type}/template")
    public ResponseEntity<byte[]> template(@PathVariable String type) {
        ContentType contentType = ContentType.fromPath(type)
                .orElseThrow(() -> new BusinessException(400, "Loại học liệu không hợp lệ."));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + ContentTemplate.fileName(contentType) + "\"")
                .body(ContentTemplate.build(contentType));
    }

    @PostMapping(value = "/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ContentImportResponse>> importFile(
            @PathVariable String type,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(defaultValue = "true") boolean dryRun) {
        User officer = currentUser.requireUser();
        ContentImportResponse result = service.importFile(type, file, dryRun, officer.getUserId(), officer.getEmail());
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<PageResponse<ImportHistoryResponse>>> history(
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.history(type, page, size)));
    }

    @GetMapping("/history/{id}")
    public ResponseEntity<ApiResponse<ImportHistoryDetailResponse>> historyDetail(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(service.historyDetail(id)));
    }

    // ===== FE-19: sửa / xóa từng mục (specs/019-learning-content-edit/contracts/content-edit-api.md) =====

    /** Các mục do một lần nhập thêm vào và còn trong kho. */
    @GetMapping("/history/{id}/items")
    public ResponseEntity<ApiResponse<PageResponse<Map<String, Object>>>> historyItems(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.historyItems(id, page, size)));
    }

    @PutMapping("/{type}/items/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateItem(
            @PathVariable String type, @PathVariable String id, @Valid @RequestBody UpdateContentItemRequest request) {
        User officer = currentUser.requireUser();
        Map<String, Object> item = service.updateItem(type, id, request.fields(), officer.getUserId());
        return ResponseEntity.ok(ApiResponse.ok("Đã lưu thay đổi.", item));
    }

    @DeleteMapping("/{type}/items/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteItem(@PathVariable String type, @PathVariable String id) {
        User officer = currentUser.requireUser();
        String label = service.deleteItem(type, id, officer.getUserId());
        return ResponseEntity.ok(ApiResponse.ok("Đã xóa " + label + " khỏi kho học liệu.", null));
    }
}
