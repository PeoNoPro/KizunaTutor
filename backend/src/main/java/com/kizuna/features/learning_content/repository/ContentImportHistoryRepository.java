package com.kizuna.features.learning_content.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.dto.PageResponse;
import com.kizuna.features.learning_content.dto.*;
import com.kizuna.features.learning_content.service.ContentType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Xem kho học liệu và lịch sử nhập.
 * Lịch sử dùng bảng có sẵn system_audit_logs (action_type = LEARNING_CONTENT_IMPORT, chi tiết trong cột details JSONB),
 * không tạo bảng mới.
 */
@Repository
@RequiredArgsConstructor
public class ContentImportHistoryRepository {

    public static final String ACTION = "LEARNING_CONTENT_IMPORT";
    public static final int MAX_LOGGED_ITEMS = 2000;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    // ===== Danh sách học liệu =====

    /** Bảng, cột trả về và thứ tự mặc định của từng loại (dùng chung cho danh sách, một mục, mục theo lần nhập). */
    record ItemQuery(String table, String select, String[] searchColumns, String levelOrder, String jlptColumn) {
    }

    static ItemQuery itemQuery(ContentType type) {
        return switch (type) {
            // FE-19: Kanji trả thêm id và cờ có dữ liệu nét viết (KanjiVG) để giao diện khóa nút Xóa
            case KANJI -> new ItemQuery("kanji_dictionary",
                    "kanji_id AS id, kanji_character AS \"character\",han_viet AS \"hanViet\", onyomi, kunyomi, meaning, "
                            + "jlpt_level::text AS jlpt, stroke_count AS strokes, "
                            + "(svg_data IS NOT NULL OR stroke_order_svg_url IS NOT NULL) AS \"hasStrokeData\", "
                            + "created_at AS \"createdAt\"",
                    new String[]{"kanji_character", "han_viet", "onyomi", "kunyomi", "meaning"},
                    "jlpt_level NULLS LAST, stroke_count, kanji_character", "jlpt_level::text");
            case VOCABULARY -> new ItemQuery("vocabularies",
                    "id, word, reading, romaji, han_viet AS \"hanViet\", part_of_speech AS \"partOfSpeech\", meaning, "
                            + "example_sentence AS \"exampleSentence\", example_furigana AS \"exampleFurigana\", "
                            + "example_meaning AS \"exampleMeaning\", jmdict_id AS \"jmdictId\", jlpt_level AS jlpt, "
                            + "created_at AS \"createdAt\"",
                    new String[]{"word", "reading", "romaji", "han_viet", "meaning"},
                    "jlpt_level DESC NULLS LAST, id", "jlpt_level");
            case GRAMMAR -> new ItemQuery("grammars",
                    "id, grammar_code AS code, pattern, romaji, meaning, formation, notes, "
                            + "example_sentence AS \"exampleSentence\", example_furigana AS \"exampleFurigana\", "
                            + "example_meaning AS \"exampleMeaning\", extended_examples AS \"extendedExamples\", tags, "
                            + "jlpt_level AS jlpt, created_at AS \"createdAt\"",
                    new String[]{"grammar_code", "pattern", "romaji", "meaning", "tags"},
                    "jlpt_level DESC NULLS LAST, id", "jlpt_level");
        };
    }

    /** Cột khóa chính của bảng (Kanji: UUID; từ vựng, ngữ pháp: số). */
    static String idColumn(ContentType type) {
        return type == ContentType.KANJI ? "kanji_id" : "id";
    }

    /** sort: LEVEL (N5 → N1) | NEWEST (mới thêm gần đây). jlpt: N1..N5 hoặc trống. */
    public PageResponse<Map<String, Object>> listItems(ContentType type, String keyword, String jlpt, String sort,
                                                     int page, int size) {
        ItemQuery q = itemQuery(type);
        String table = q.table();
        String select = q.select();
        String[] searchColumns = q.searchColumns();
        String levelOrder = q.levelOrder();
        String jlptColumn = q.jlptColumn();

        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + escapeLike(keyword.trim()) + "%";
            where.append(" AND (");
            for (int i = 0; i < searchColumns.length; i++) {
                where.append(i > 0 ? " OR " : "").append(searchColumns[i]).append(" ILIKE ? ESCAPE '\\'");
                args.add(like);
            }
            where.append(")");
        }
        if (jlpt != null && !jlpt.isBlank()) {
            where.append(" AND ").append(jlptColumn).append(" = ?");
            args.add(jlpt);
        }

        Long total = jdbc.queryForObject("SELECT count(*) FROM " + table + where, Long.class, args.toArray());
        String order = "NEWEST".equalsIgnoreCase(sort) ? "created_at DESC NULLS LAST, " + levelOrder : levelOrder;
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<Map<String, Object>> items = jdbc.query("SELECT " + select + " FROM " + table + where
                + " ORDER BY " + order + " LIMIT ? OFFSET ?", (rs, i) -> rowToMap(rs), pageArgs.toArray());
        return page(items, page, size, total == null ? 0 : total);
    }

    /** FE-19: một mục theo khóa chính (cùng dạng một phần tử của danh sách). */
    public Optional<Map<String, Object>> findItem(ContentType type, Object id) {
        ItemQuery q = itemQuery(type);
        return jdbc.query("SELECT " + q.select() + " FROM " + q.table() + " WHERE " + idColumn(type) + " = ?",
                (rs, i) -> rowToMap(rs), id).stream().findFirst();
    }

    /**
     * FE-19: các mục do một lần nhập thêm vào và còn trong kho. Mục mới và dòng lịch sử được ghi trong cùng giao dịch
     * nên created_at trùng đúng nhau (research R-1). Không phải lần nhập → Optional.empty().
     */
    public Optional<PageResponse<Map<String, Object>>> importItems(UUID logId, int page, int size) {
        List<String> types = jdbc.query("SELECT details->>'type' FROM system_audit_logs WHERE log_id = ? AND action_type = ?",
                (rs, i) -> rs.getString(1), logId, ACTION);
        if (types.isEmpty()) return Optional.empty();
        ContentType type = Arrays.stream(ContentType.values()).filter(t -> t.name().equals(types.get(0))).findFirst().orElse(null);
        if (type == null) return Optional.of(page(List.of(), page, size, 0));
        ItemQuery q = itemQuery(type);
        String where = " WHERE created_at = (SELECT created_at FROM system_audit_logs WHERE log_id = ?)";
        Long total = jdbc.queryForObject("SELECT count(*) FROM " + q.table() + where, Long.class, logId);
        List<Map<String, Object>> items = jdbc.query("SELECT " + q.select() + " FROM " + q.table() + where
                + " ORDER BY " + q.levelOrder() + " LIMIT ? OFFSET ?", (rs, i) -> rowToMap(rs), logId, size, (long) page * size);
        return Optional.of(page(items, page, size, total == null ? 0 : total));
    }

    /** FE-19: nhật ký sửa / xóa một mục (bảng nhật ký dùng chung). targetId: kanji_id với Kanji, null với loại khác. */
    public void logChange(UUID actorId, String action, ContentType type, UUID targetId, Map<String, Object> details) {
        String json;
        try {
            json = mapper.writeValueAsString(details);
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được nhật ký học liệu", e);
        }
        jdbc.update("INSERT INTO system_audit_logs (actor_user_id, action_type, target_entity, target_id, details) "
                + "VALUES (?, ?, ?, ?, ?::jsonb)", actorId, action, tableOf(type), targetId, json);
    }

    private static Map<String, Object> rowToMap(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        var meta = rs.getMetaData();
        for (int c = 1; c <= meta.getColumnCount(); c++) {
            Object value = rs.getObject(c);
            if (value instanceof Timestamp ts) value = ts.toInstant().atOffset(ZoneOffset.UTC);
            if (value instanceof String s) value = s.strip();
            row.put(meta.getColumnLabel(c), value);
        }
        return row;
    }

    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    // ===== Lịch sử nhập =====

    /** Ghi một lần nhập thật. Gọi trong cùng giao dịch với lệnh thêm dữ liệu. */
    public void logImport(UUID actorId, ContentType type, ContentImportResponse report, List<String> addedItems) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", type.name());
        details.put("fileName", report.fileName());
        details.put("sheets", report.sheets());
        details.put("totalRows", report.totalRows());
        details.put("created", report.created());
        details.put("skippedExisting", report.skippedExisting());
        details.put("duplicatesInFile", report.duplicatesInFile());
        details.put("invalidRows", report.invalidRows());
        details.put("addedItems", addedItems.size() > MAX_LOGGED_ITEMS ? addedItems.subList(0, MAX_LOGGED_ITEMS) : addedItems);
        details.put("addedTruncated", addedItems.size() > MAX_LOGGED_ITEMS);
        String json;
        try {
            json = mapper.writeValueAsString(details);
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được lịch sử nhập", e);
        }
        jdbc.update("INSERT INTO system_audit_logs (actor_user_id, action_type, target_entity, details) "
                + "VALUES (?, ?, ?, ?::jsonb)", actorId, ACTION, tableOf(type), json);
    }

    public PageResponse<ImportHistoryResponse> history(ContentType type, int page, int size) {
        String where = " WHERE l.action_type = ?" + (type == null ? "" : " AND l.details->>'type' = ?");
        List<Object> args = new ArrayList<>(List.of(ACTION));
        if (type != null) args.add(type.name());
        Long total = jdbc.queryForObject("SELECT count(*) FROM system_audit_logs l" + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) page * size);
        List<ImportHistoryResponse> items = jdbc.query(HISTORY_SELECT + where + " ORDER BY l.created_at DESC LIMIT ? OFFSET ?",
                (rs, i) -> toHistory(rs).item(), args.toArray());
        return page(items, page, size, total == null ? 0 : total);
    }

    public Optional<ImportHistoryDetailResponse> historyDetail(UUID logId) {
        List<ImportHistoryDetailResponse> rows = jdbc.query(HISTORY_SELECT + " WHERE l.action_type = ? AND l.log_id = ?",
                (rs, i) -> toHistory(rs), ACTION, logId);
        return rows.stream().findFirst();
    }

    /** remaining (FE-19): mục của lần nhập còn trong kho — dòng có created_at trùng lần nhập (cùng giao dịch, research R-1). */
    private static final String HISTORY_SELECT = "SELECT l.log_id, l.created_at, l.details::text AS details, "
            + "u.full_name, u.email, CASE l.details->>'type' "
            + "WHEN 'KANJI' THEN (SELECT count(*) FROM kanji_dictionary k WHERE k.created_at = l.created_at) "
            + "WHEN 'VOCABULARY' THEN (SELECT count(*) FROM vocabularies v WHERE v.created_at = l.created_at) "
            + "WHEN 'GRAMMAR' THEN (SELECT count(*) FROM grammars g WHERE g.created_at = l.created_at) ELSE 0 END AS remaining "
            + "FROM system_audit_logs l LEFT JOIN users u ON u.user_id = l.actor_user_id";

    private ImportHistoryDetailResponse toHistory(ResultSet rs) throws SQLException {
        Map<String, Object> d;
        try {
            d = mapper.readValue(rs.getString("details"), new TypeReference<>() { });
        } catch (Exception e) {
            d = Map.of();
        }
        String typeName = String.valueOf(d.getOrDefault("type", ""));
        String label = Arrays.stream(ContentType.values()).filter(t -> t.name().equals(typeName))
                .map(ContentType::label).findFirst().orElse(typeName);
        Timestamp created = rs.getTimestamp("created_at");
        ImportHistoryResponse item = new ImportHistoryResponse(
                rs.getObject("log_id", UUID.class),
                created == null ? null : created.toInstant().atOffset(ZoneOffset.UTC),
                rs.getString("full_name"), rs.getString("email"), typeName, label,
                (String) d.get("fileName"), num(d, "totalRows"), num(d, "created"), num(d, "skippedExisting"),
                num(d, "duplicatesInFile"), num(d, "invalidRows"), rs.getLong("remaining"));
        @SuppressWarnings("unchecked")
        List<String> added = d.get("addedItems") instanceof List<?> l ? (List<String>) l : List.of();
        return new ImportHistoryDetailResponse(item, added, Boolean.TRUE.equals(d.get("addedTruncated")));
    }

    private static <T> PageResponse<T> page(List<T> items, int page, int size, long total) {
        return new PageResponse<>(items, page, size, total, Math.max(1, (total + size - 1) / size));
    }

    private static int num(Map<String, Object> d, String key) {
        return d.get(key) instanceof Number n ? n.intValue() : 0;
    }

    private static String tableOf(ContentType type) {
        return switch (type) {
            case KANJI -> "kanji_dictionary";
            case VOCABULARY -> "vocabularies";
            case GRAMMAR -> "grammars";
        };
    }
}
