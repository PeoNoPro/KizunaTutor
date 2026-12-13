package com.kizuna.features.learning_content.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Một lần nhập thật trong lịch sử (lưu ở system_audit_logs). Các số là số liệu lúc nhập;
 * remaining (FE-19) = số mục do lần nhập này thêm và hiện còn trong kho (giảm khi cán bộ xóa mục).
 */
public record ImportHistoryResponse(UUID id, OffsetDateTime createdAt, String actorName, String actorEmail,
                                    String type, String typeLabel, String fileName, int totalRows, int created,
                                    int skippedExisting, int duplicatesInFile, int invalidRows,
                                    long remaining) {
}
