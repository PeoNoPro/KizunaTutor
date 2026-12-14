package com.kizuna.features.learning_content.service.impl;

import com.kizuna.core.dto.PageResponse;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.learning_content.dto.*;
import com.kizuna.features.learning_content.repository.ContentImportHistoryRepository;
import com.kizuna.features.learning_content.repository.LearningContentRepository;
import com.kizuna.features.learning_content.service.ContentImportPlanner;
import com.kizuna.features.learning_content.service.ContentImportPlanner.Plan;
import com.kizuna.features.learning_content.service.ContentType;
import com.kizuna.features.learning_content.service.ContentWorkbookReader;
import com.kizuna.features.learning_content.service.LearningContentService;
import com.kizuna.features.learning_content.service.ContentType.Field;
import com.kizuna.features.learning_content.service.ContentWorkbookReader.ParsedWorkbook;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * Cán bộ học vụ nhập kho học liệu (Kanji, từ vựng, ngữ pháp) từ tệp Excel.
 * Mục đã có trong hệ thống luôn giữ nguyên; chỉ thêm mục mới.
 * Hai bước: kiểm tra (dryRun, không ghi gì) rồi nhập thật với cùng tệp.
 * Lượt nhập thật chạy trong một giao dịch: lỗi giữa chừng thì không ghi dòng nào.
 */
@Slf4j
@Service
public class LearningContentServiceImpl implements LearningContentService {

    static final int MAX_ISSUES = 300;

    private final LearningContentRepository store;
    private final ContentImportHistoryRepository browse;
    private final TransactionTemplate transaction;

    public LearningContentServiceImpl(LearningContentRepository store, ContentImportHistoryRepository browse,
                                PlatformTransactionManager transactionManager) {
        this.store = store;
        this.browse = browse;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public ContentSummaryResponse summary() {
        List<ContentTypeSummaryResponse> types = Arrays.stream(ContentType.values())
                .map(t -> new ContentTypeSummaryResponse(t.name(), t.label(), store.count(t),
                        t.fields().stream().filter(Field::required).map(Field::header).toList(),
                        t.fields().stream().filter(f -> !f.required()).map(Field::header).toList()))
                .toList();
        return new ContentSummaryResponse(types, MAX_FILE_BYTES);
    }

    // ===== Xem kho và lịch sử =====

    private static final Set<String> JLPT_LEVELS = Set.of("N1", "N2", "N3", "N4", "N5");
    private static final Set<Integer> PAGE_SIZES = Set.of(10, 20, 50);

    @Override
    public PageResponse<Map<String, Object>> listItems(String typePath, String keyword, String jlpt, String sort,
                                                     int page, int size) {
        ContentType type = requireType(typePath);
        String level = jlpt == null || jlpt.isBlank() || "ALL".equalsIgnoreCase(jlpt) ? null : jlpt.trim().toUpperCase(Locale.ROOT);
        if (level != null && !JLPT_LEVELS.contains(level)) throw BusinessException.invalid();
        String text = keyword == null ? null : keyword.strip();
        if (text != null && text.length() > 100) throw new BusinessException(400, "Từ khóa tối đa 100 ký tự.");
        return browse.listItems(type, text, level, sort, Math.max(0, page), pageSize(size));
    }

    @Override
    public PageResponse<ImportHistoryResponse> history(String typePath, int page, int size) {
        ContentType type = typePath == null || typePath.isBlank() || "ALL".equalsIgnoreCase(typePath)
                ? null : requireType(typePath);
        return browse.history(type, Math.max(0, page), pageSize(size));
    }

    @Override
    public ImportHistoryDetailResponse historyDetail(UUID id) {
        return browse.historyDetail(id).orElseThrow(BusinessException::missing);
    }

    // ===== FE-19: sửa / xóa từng mục (specs/019-learning-content-edit) =====

    static final String ACTION_UPDATE = "LEARNING_CONTENT_UPDATE";
    static final String ACTION_DELETE = "LEARNING_CONTENT_DELETE";
    static final String MSG_SAVED = "Đã lưu thay đổi.";
    static final String MSG_ITEM_NOT_FOUND = "Không tìm thấy mục học liệu này. Có thể mục đã bị xóa.";
    static final String MSG_KANJI_FIXED = "Không đổi được chữ Kanji. Hãy xóa và nhập lại chữ đúng.";
    static final String MSG_STROKES_FIXED = "Chữ này có dữ liệu nét viết nên không đổi được số nét.";
    static final String MSG_STROKES_REQUIRED = "Thiếu Số nét.";

    @Override
    public Map<String, Object> updateItem(String typePath, String idText, Map<String, String> fields, UUID officerId) {
        ContentType type = requireType(typePath);
        Object id = parseId(type, idText);
        Map<String, String> input = fields == null ? Map.of() : fields;
        transaction.executeWithoutResult(status -> {
            // Cùng khóa với lượt nhập Excel cùng loại: không chạy chồng nên không tạo trùng (FR-008)
            store.lock(type);
            Map<String, String> before = store.lockItem(type, id)
                    .orElseThrow(() -> new BusinessException(404, MSG_ITEM_NOT_FOUND));
            Map<String, String> values = new HashMap<>();
            for (Field field : type.fields()) {
                String value = ContentWorkbookReader.clean(input.get(field.name()));
                if (value != null) values.put(field.name(), value);
            }
            boolean strokeData = Boolean.parseBoolean(before.get("hasStrokeData"));
            if (type == ContentType.KANJI) {
                String sent = values.get("character");
                if (sent != null && !sent.equals(before.get("character"))) throw new BusinessException(400, MSG_KANJI_FIXED);
                values.put("character", before.get("character"));
            }
            // Cùng quy tắc với lúc nhập Excel (FR-001)
            String error = ContentWorkbookReader.validate(type, values);
            if (error != null) throw new BusinessException(400, error);
            switch (type) {
                case KANJI -> {
                    if (values.get("strokes") == null) throw new BusinessException(400, MSG_STROKES_REQUIRED);
                    if (strokeData && !values.get("strokes").equals(before.get("strokes"))) {
                        throw new BusinessException(400, MSG_STROKES_FIXED);
                    }
                }
                case VOCABULARY -> {
                    if (store.vocabularyExists(values.get("word"), values.get("reading"), (Long) id)) {
                        throw new BusinessException(409, "Từ " + label(type, values) + " đã có trong kho học liệu.");
                    }
                }
                case GRAMMAR -> {
                    if (store.grammarCodeExists(values.get("code"), (Long) id)) {
                        throw new BusinessException(409, "Mã ngữ pháp " + values.get("code") + " đã có trong kho học liệu.");
                    }
                }
            }
            store.update(type, id, values);
            Map<String, Object> details = changeDetails(type, id, label(type, values), before);
            details.put("after", new TreeMap<>(values));
            browse.logChange(officerId, ACTION_UPDATE, type, type == ContentType.KANJI ? (UUID) id : null, details);
        });
        return browse.findItem(type, id).orElseThrow(() -> new BusinessException(404, MSG_ITEM_NOT_FOUND));
    }

    @Override
    public String deleteItem(String typePath, String idText, UUID officerId) {
        ContentType type = requireType(typePath);
        Object id = parseId(type, idText);
        return transaction.execute(status -> {
            store.lock(type);
            Map<String, String> before = store.lockItem(type, id)
                    .orElseThrow(() -> new BusinessException(404, MSG_ITEM_NOT_FOUND));
            String label = label(type, before);
            // 2026-12-12: người phụ trách cho xóa cả Kanji có dữ liệu nét viết KanjiVG (giao diện cảnh báo trước khi xóa).
            // Nhật ký ghi rõ để biết cần khôi phục từ bản sao lưu / seeder nếu xóa nhầm.
            Map<String, Object> details = changeDetails(type, id, label, before);
            if (type == ContentType.KANJI && Boolean.parseBoolean(before.get("hasStrokeData"))) {
                details.put("hadStrokeData", true);
            }
            store.delete(type, id);
            browse.logChange(officerId, ACTION_DELETE, type, type == ContentType.KANJI ? (UUID) id : null, details);
            return label;
        });
    }

    @Override
    public PageResponse<Map<String, Object>> historyItems(UUID historyId, int page, int size) {
        return browse.importItems(historyId, Math.max(0, page), pageSize(size)).orElseThrow(BusinessException::missing);
    }

    /** Khóa chính theo loại: Kanji UUID, từ vựng / ngữ pháp số. Sai định dạng coi như không tìm thấy. */
    static Object parseId(ContentType type, String idText) {
        try {
            String text = idText == null ? "" : idText.trim();
            return type == ContentType.KANJI ? UUID.fromString(text) : (Object) Long.parseLong(text);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(404, MSG_ITEM_NOT_FOUND);
        }
    }

    /** Tên hiển thị của một mục: chữ Kanji; "từ (cách đọc)"; "mã · mẫu". */
    static String label(ContentType type, Map<String, String> v) {
        return switch (type) {
            case KANJI -> v.get("character");
            case VOCABULARY -> v.get("reading") == null || v.get("reading").equals(v.get("word"))
                    ? v.get("word") : v.get("word") + " (" + v.get("reading") + ")";
            case GRAMMAR -> v.get("code") + " · " + v.get("pattern");
        };
    }

    private static Map<String, Object> changeDetails(ContentType type, Object id, String label, Map<String, String> before) {
        Map<String, String> old = new TreeMap<>();
        before.forEach((k, v) -> { if (v != null && !"hasStrokeData".equals(k)) old.put(k, v); });
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", type.name());
        details.put("id", String.valueOf(id));
        details.put("item", label);
        details.put("before", old);
        return details;
    }

    private static int pageSize(int size) {
        return PAGE_SIZES.contains(size) ? size : 10;
    }

    private static ContentType requireType(String typePath) {
        return ContentType.fromPath(typePath)
                .orElseThrow(() -> new BusinessException(400, "Loại học liệu không hợp lệ."));
    }

    // ===== Nhập tệp =====

    @Override
    public ContentImportResponse importFile(String typePath, MultipartFile file, boolean dryRun, UUID officerId,
                                   String officerEmail) {
        ContentType type = requireType(typePath);
        String fileName = requireExcel(file);

        // Đọc tệp trước khi mở giao dịch để không giữ kết nối CSDL trong lúc phân tích
        ParsedWorkbook parsed;
        try (InputStream in = file.getInputStream()) {
            parsed = ContentWorkbookReader.read(type, in);
        } catch (IOException e) {
            throw new BusinessException(400, "Không đọc được tệp. Vui lòng chọn lại tệp.");
        }

        if (dryRun) {
            Plan plan = ContentImportPlanner.plan(type, parsed.rows(), store.loadExisting(type));
            return report(type, fileName, true, parsed, plan);
        }

        // Thêm dữ liệu và ghi lịch sử trong cùng một giao dịch
        ContentImportResponse result = transaction.execute(status -> {
            store.lock(type);
            Plan p = ContentImportPlanner.plan(type, parsed.rows(), store.loadExisting(type));
            store.insert(type, p.inserts());
            ContentImportResponse r = report(type, fileName, false, parsed, p);
            browse.logImport(officerId, type, r, p.inserts().stream().map(type::describeItem).toList());
            return r;
        });
        log.info("Nhập học liệu {} từ tệp '{}' bởi {}: thêm {}, đã có {}, lỗi {}",
                type, fileName, officerEmail, result.created(), result.skippedExisting(), result.invalidRows());
        return result;
    }

    static String requireExcel(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "Vui lòng chọn tệp Excel cần nhập.");
        }
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("").trim();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new BusinessException(400, "Chỉ nhận tệp Excel định dạng .xlsx.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BusinessException(400, "Tệp vượt quá 15 MB. Vui lòng tách nhỏ tệp rồi nhập từng phần.");
        }
        return name.replaceAll("^.*[\\\\/]", "");
    }

    static ContentImportResponse report(ContentType type, String fileName, boolean dryRun, ParsedWorkbook parsed, Plan plan) {
        List<ImportIssueResponse> issues = new ArrayList<>(parsed.issues());
        issues.addAll(plan.issues());
        issues.sort(Comparator.comparing((ImportIssueResponse i) -> "ERROR".equals(i.level()) ? 0 : 1)
                .thenComparing(i -> parsed.sheets().indexOf(i.sheet()))
                .thenComparingInt(ImportIssueResponse::row));
        boolean truncated = issues.size() > MAX_ISSUES;
        int created = plan.inserts().size();
        return new ContentImportResponse(type.name(), type.label(), fileName, dryRun, parsed.sheets(),
                parsed.totalRows(), created, plan.skippedExisting(), plan.duplicatesInFile(),
                parsed.invalidRows() + plan.invalidRows(),
                truncated ? issues.subList(0, MAX_ISSUES) : issues, truncated,
                message(dryRun, created));
    }

    private static String message(boolean dryRun, int created) {
        if (created == 0) {
            return dryRun ? "Tệp không có mục mới nào cần thêm." : "Không có mục mới nào được thêm.";
        }
        return dryRun ? "Kiểm tra xong: sẽ thêm " + created + " mục mới." : "Đã thêm " + created + " mục mới.";
    }
}
