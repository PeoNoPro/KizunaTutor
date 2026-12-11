package com.kizuna.features.learning_content.repository;

import com.kizuna.features.learning_content.service.ContentType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;
import java.util.function.Function;

/**
 * Đọc / thêm học liệu trên các bảng đã có sẵn (kanji_dictionary, vocabularies, grammars).
 * Không tạo bảng mới. Nhập Excel không sửa bản ghi đã có; FE-19 sửa / xóa từng mục theo yêu cầu cán bộ học vụ. Tên trường trong map trùng với {@link ContentType.Field#name()}.
 */
@Repository
@RequiredArgsConstructor
public class LearningContentRepository {

    private static final int BATCH = 500;

    private final JdbcTemplate jdbc;

    public long count(ContentType type) {
        String table = switch (type) {
            case KANJI -> "kanji_dictionary";
            case VOCABULARY -> "vocabularies";
            case GRAMMAR -> "grammars";
        };
        Long n = jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
        return n == null ? 0 : n;
    }

    /** Khóa giao dịch: hai lượt nhập cùng loại không chạy chồng lên nhau. */
    public void lock(ContentType type) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", rs -> null, "content-import:" + type.name());
    }

    /** Khóa của bản ghi hiện có (theo {@link ContentType#keyOf}); ngữ pháp kèm mẫu câu để chặn mẫu trùng mã khác. */
    public Map<String, Map<String, String>> loadExisting(ContentType type) {
        Map<String, Map<String, String>> result = new HashMap<>();
        switch (type) {
            case KANJI -> jdbc.query("SELECT kanji_character FROM kanji_dictionary", rs -> {
                Map<String, String> m = Map.of("character", rs.getString(1).trim());
                result.put(type.keyOf(m), m);
            });
            case VOCABULARY -> jdbc.query("SELECT word, reading FROM vocabularies", rs -> {
                Map<String, String> m = Map.of("word", rs.getString(1), "reading", rs.getString(2));
                result.put(type.keyOf(m), m);
            });
            case GRAMMAR -> jdbc.query("SELECT grammar_code, pattern FROM grammars WHERE grammar_code IS NOT NULL", rs -> {
                Map<String, String> m = Map.of("code", rs.getString(1), "pattern", rs.getString(2));
                result.put(type.keyOf(m), m);
            });
        }
        return result;
    }

    public void insert(ContentType type, List<Map<String, String>> rows) {
        if (rows.isEmpty()) return;
        switch (type) {
            case KANJI -> insertKanji(rows);
            case VOCABULARY -> insertVocabulary(rows);
            case GRAMMAR -> insertGrammar(rows);
        }
    }

    // ===== Kanji: kanji_dictionary (tra cứu, luyện viết) =====

    private void insertKanji(List<Map<String, String>> rows) {
        batch("INSERT INTO kanji_dictionary (kanji_character, unicode_hex, stroke_count, han_viet, onyomi, kunyomi, "
                        + "meaning, jlpt_level) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jlpt_level_enum)",
                rows, v -> new Object[]{v.get("character"), unicodeHex(v.get("character")),
                        Short.valueOf(v.get("strokes")), v.get("hanViet"), v.get("onyomi"), v.get("kunyomi"),
                        v.get("meaning"), v.get("jlpt")});
    }

    static String unicodeHex(String character) {
        return String.format(Locale.ROOT, "%05x", character.codePointAt(0));
    }

    // ===== Từ vựng: vocabularies =====

    private void insertVocabulary(List<Map<String, String>> rows) {
        batch("INSERT INTO vocabularies (jmdict_id, jlpt_level, word, reading, romaji, han_viet, part_of_speech, "
                        + "meaning, example_sentence, example_furigana, example_meaning) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rows, v -> new Object[]{v.get("jmdictId"), v.get("jlpt"), v.get("word"), v.get("reading"),
                        v.get("romaji"), v.get("hanViet"), v.get("partOfSpeech"), v.get("meaning"),
                        v.get("exampleSentence"), v.get("exampleFurigana"), v.get("exampleMeaning")});
    }

    // ===== Ngữ pháp: grammars (khóa grammar_code) =====

    private void insertGrammar(List<Map<String, String>> rows) {
        batch("INSERT INTO grammars (grammar_code, jlpt_level, pattern, romaji, meaning, formation, notes, "
                        + "example_sentence, example_furigana, example_meaning, extended_examples, tags) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rows, v -> new Object[]{v.get("code"), v.get("jlpt"), v.get("pattern"), v.get("romaji"),
                        v.get("meaning"), v.get("formation"), v.get("notes"), v.get("exampleSentence"),
                        v.get("exampleFurigana"), v.get("exampleMeaning"), v.get("extendedExamples"), v.get("tags")});
    }

    // ===== FE-19: sửa / xóa từng mục =====

    /** Mục hiện tại theo khóa chính, khóa dòng tới hết giao dịch. Giá trị theo tên trường của ContentType; Kanji kèm "hasStrokeData". */
    public Optional<Map<String, String>> lockItem(ContentType type, Object id) {
        String sql = switch (type) {
            case KANJI -> "SELECT kanji_character AS \"character\", han_viet AS \"hanViet\", onyomi, kunyomi, meaning, "
                    + "jlpt_level::text AS jlpt, stroke_count::text AS strokes, "
                    + "(svg_data IS NOT NULL OR stroke_order_svg_url IS NOT NULL)::text AS \"hasStrokeData\" "
                    + "FROM kanji_dictionary WHERE kanji_id = ? FOR UPDATE";
            case VOCABULARY -> "SELECT word, reading, romaji, han_viet AS \"hanViet\", part_of_speech AS \"partOfSpeech\", meaning, "
                    + "example_sentence AS \"exampleSentence\", example_furigana AS \"exampleFurigana\", "
                    + "example_meaning AS \"exampleMeaning\", jmdict_id AS \"jmdictId\", jlpt_level AS jlpt "
                    + "FROM vocabularies WHERE id = ? FOR UPDATE";
            case GRAMMAR -> "SELECT grammar_code AS code, pattern, romaji, meaning, formation, notes, "
                    + "example_sentence AS \"exampleSentence\", example_furigana AS \"exampleFurigana\", "
                    + "example_meaning AS \"exampleMeaning\", extended_examples AS \"extendedExamples\", tags, jlpt_level AS jlpt "
                    + "FROM grammars WHERE id = ? FOR UPDATE";
        };
        return jdbc.query(sql, (rs, i) -> {
            Map<String, String> row = new LinkedHashMap<>();
            var meta = rs.getMetaData();
            for (int c = 1; c <= meta.getColumnCount(); c++) {
                String value = rs.getString(c);
                row.put(meta.getColumnLabel(c), value == null ? null : value.strip());
            }
            return row;
        }, id).stream().findFirst();
    }

    /** values: đã kiểm tra và chuẩn hóa (ContentWorkbookReader.validate). Kanji không đổi chữ. */
    public void update(ContentType type, Object id, Map<String, String> v) {
        switch (type) {
            case KANJI -> jdbc.update("UPDATE kanji_dictionary SET han_viet = ?, onyomi = ?, kunyomi = ?, meaning = ?, "
                            + "jlpt_level = ?::jlpt_level_enum, stroke_count = ?, updated_at = now() WHERE kanji_id = ?",
                    v.get("hanViet"), v.get("onyomi"), v.get("kunyomi"), v.get("meaning"), v.get("jlpt"),
                    Short.valueOf(v.get("strokes")), id);
            case VOCABULARY -> jdbc.update("UPDATE vocabularies SET jmdict_id = ?, jlpt_level = ?, word = ?, reading = ?, "
                            + "romaji = ?, han_viet = ?, part_of_speech = ?, meaning = ?, example_sentence = ?, "
                            + "example_furigana = ?, example_meaning = ?, updated_at = now() WHERE id = ?",
                    v.get("jmdictId"), v.get("jlpt"), v.get("word"), v.get("reading"), v.get("romaji"), v.get("hanViet"),
                    v.get("partOfSpeech"), v.get("meaning"), v.get("exampleSentence"), v.get("exampleFurigana"),
                    v.get("exampleMeaning"), id);
            case GRAMMAR -> jdbc.update("UPDATE grammars SET grammar_code = ?, jlpt_level = ?, pattern = ?, romaji = ?, "
                            + "meaning = ?, formation = ?, notes = ?, example_sentence = ?, example_furigana = ?, "
                            + "example_meaning = ?, extended_examples = ?, tags = ?, updated_at = now() WHERE id = ?",
                    v.get("code"), v.get("jlpt"), v.get("pattern"), v.get("romaji"), v.get("meaning"), v.get("formation"),
                    v.get("notes"), v.get("exampleSentence"), v.get("exampleFurigana"), v.get("exampleMeaning"),
                    v.get("extendedExamples"), v.get("tags"), id);
        }
    }

    public void delete(ContentType type, Object id) {
        String table = switch (type) {
            case KANJI -> "kanji_dictionary WHERE kanji_id = ?";
            case VOCABULARY -> "vocabularies WHERE id = ?";
            case GRAMMAR -> "grammars WHERE id = ?";
        };
        jdbc.update("DELETE FROM " + table, id);
    }

    /** Từ vựng khác (không phải excludeId) đã có cùng từ và cách đọc — cùng khóa với lúc nhập (ContentType.keyOf). */
    public boolean vocabularyExists(String word, String reading, long excludeId) {
        Boolean found = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM vocabularies WHERE word = ? AND reading = ? AND id <> ?)",
                Boolean.class, word, reading, excludeId);
        return Boolean.TRUE.equals(found);
    }

    /** Ngữ pháp khác đã có mã này (không phân biệt hoa thường, như lúc nhập). */
    public boolean grammarCodeExists(String code, long excludeId) {
        Boolean found = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM grammars WHERE lower(grammar_code) = lower(?) AND id <> ?)",
                Boolean.class, code, excludeId);
        return Boolean.TRUE.equals(found);
    }

    private void batch(String sql, List<Map<String, String>> rows, Function<Map<String, String>, Object[]> args) {
        List<Object[]> buffer = new ArrayList<>(BATCH);
        for (Map<String, String> row : rows) {
            buffer.add(args.apply(row));
            if (buffer.size() == BATCH) {
                jdbc.batchUpdate(sql, buffer);
                buffer.clear();
            }
        }
        if (!buffer.isEmpty()) jdbc.batchUpdate(sql, buffer);
    }
}
