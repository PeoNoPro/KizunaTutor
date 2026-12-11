package com.kizuna.features.learning_content.service;

import com.kizuna.core.dto.PageResponse;
import com.kizuna.features.learning_content.dto.ContentImportResponse;
import com.kizuna.features.learning_content.dto.ContentSummaryResponse;
import com.kizuna.features.learning_content.dto.ImportHistoryDetailResponse;
import com.kizuna.features.learning_content.dto.ImportHistoryResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.UUID;

/**
 * FE-13: cán bộ học vụ xem kho học liệu (Kanji, từ vựng, ngữ pháp), nhập mục mới từ Excel và xem lịch sử nhập.
 * typePath: kanji | vocabulary | grammar. Mục đã có trong kho luôn giữ nguyên.
 */
public interface LearningContentService {

    long MAX_FILE_BYTES = 15L * 1024 * 1024;

    /** Số mục hiện có và cột cần có của từng loại. */
    ContentSummaryResponse summary();

    /** sort: LEVEL (N5 → N1) | NEWEST; jlpt: N1..N5 hoặc trống. */
    PageResponse<Map<String, Object>> listItems(String typePath, String keyword, String jlpt, String sort,
                                                int page, int size);

    /** dryRun = true chỉ kiểm tra, không ghi; false thì thêm mục mới và ghi lịch sử trong một giao dịch. */
    ContentImportResponse importFile(String typePath, MultipartFile file, boolean dryRun, UUID officerId,
                                     String officerEmail);

    /** typePath trống / ALL = mọi loại. */
    PageResponse<ImportHistoryResponse> history(String typePath, int page, int size);

    ImportHistoryDetailResponse historyDetail(UUID id);

    // ===== FE-19: sửa / xóa từng mục (specs/019-learning-content-edit) =====

    /** Sửa một mục; trả mục sau khi lưu (cùng dạng phần tử danh sách). */
    Map<String, Object> updateItem(String typePath, String id, Map<String, String> fields, UUID officerId);

    /** Xóa một mục; trả tên hiển thị của mục đã xóa. Kanji có dữ liệu nét viết cũng xóa được (giao diện cảnh báo trước). */
    String deleteItem(String typePath, String id, UUID officerId);

    /** Các mục do một lần nhập thêm vào và còn trong kho. */
    PageResponse<Map<String, Object>> historyItems(UUID historyId, int page, int size);
}
