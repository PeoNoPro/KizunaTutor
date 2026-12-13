package com.kizuna.features.learning_content;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.learning_content.service.ContentImportPlanner;
import com.kizuna.features.learning_content.service.ContentTemplate;
import com.kizuna.features.learning_content.service.ContentType;
import com.kizuna.features.learning_content.service.ContentWorkbookReader;
import com.kizuna.features.learning_content.service.ContentWorkbookReader.ContentRow;
import com.kizuna.features.learning_content.service.ContentWorkbookReader.ParsedWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Report 5.1 – Unit test các hàm hỗ trợ nhập học liệu: đọc tệp Excel, kiểm tra dòng, lập kế hoạch thêm mới, tệp mẫu. */
class ContentImportHelpersUnitTest {

    static final String[] KANJI = {"Kanji", "Nghĩa tiếng Việt", "Số nét"};

    /** sheets: tên sheet → các dòng. */
    static ParsedWorkbook read(ContentType type, Map<String, String[][]> sheets) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            sheets.forEach((name, rows) -> {
                Sheet s = wb.createSheet(name);
                for (int r = 0; r < rows.length; r++) {
                    Row row = s.createRow(r);
                    for (int c = 0; c < rows[r].length; c++) if (rows[r][c] != null) row.createCell(c).setCellValue(rows[r][c]);
                }
            });
            wb.write(out);
            return ContentWorkbookReader.read(type, new ByteArrayInputStream(out.toByteArray()));
        }
    }

    static Map<String, String[][]> one(String[]... rows) {
        Map<String, String[][]> m = new LinkedHashMap<>();
        m.put("Sheet1", rows);
        return m;
    }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    static ContentRow row(int r, String... kv) {
        return new ContentRow("Sheet1", r, map(kv));
    }

    @Nested
    class Read {

        @Test
        void byHeaderName() throws Exception {
            ParsedWorkbook p = read(ContentType.KANJI, one(new String[]{"Nghĩa tiếng Việt", "Số nét", "Kanji"}, new String[]{"Yêu", "13", "愛"}));
            assertEquals(1, p.rows().size());
            assertEquals("愛", p.rows().get(0).values().get("character"));
            assertEquals("13", p.rows().get(0).values().get("strokes"));
        }

        @Test
        void sheets() throws Exception {
            Map<String, String[][]> m = new LinkedHashMap<>();
            m.put("N5", new String[][]{KANJI, {"日", "Mặt trời", "4"}});
            m.put("N4", new String[][]{KANJI, {"会", "Gặp", "6"}});
            m.put("Ghi chú", new String[][]{{"Chỉ là ghi chú"}});
            assertEquals(List.of("N5", "N4"), read(ContentType.KANJI, m).sheets());
        }

        @Test
        void errorsAndEmpty() throws Exception {
            ParsedWorkbook p = read(ContentType.KANJI, one(KANJI, new String[]{"愛", "Yêu", "13"}, new String[]{}, new String[]{"AB", "Sai", "1"}));
            assertEquals(1, p.rows().size());
            assertEquals(2, p.totalRows());
            assertEquals(4, p.issues().get(0).row());
        }

        @Test
        void headerRow5() throws Exception {
            assertEquals(1, read(ContentType.KANJI, one(new String[]{"Kho"}, new String[]{"x"}, new String[]{}, new String[]{"y"},
                    KANJI, new String[]{"愛", "Yêu", "13"})).rows().size());
        }

        @Test
        void headerRow6() {
            assertTrue(withStatus(400, assertThrows(BusinessException.class, () -> read(ContentType.KANJI, one(new String[]{"1"}, new String[]{"2"},
                    new String[]{"3"}, new String[]{"4"}, new String[]{"5"}, KANJI, new String[]{"愛", "Yêu", "13"}))))
                    .getMessage().startsWith("Không tìm thấy dòng tiêu đề phù hợp."));
        }

        @Test
        void notExcel() {
            withStatus(400, assertThrows(BusinessException.class, () -> ContentWorkbookReader.read(ContentType.KANJI, new ByteArrayInputStream("abc".getBytes()))));
            withStatus(400, assertThrows(BusinessException.class, () -> read(ContentType.KANJI, one(new String[]{"Từ vựng", "Nghĩa tiếng Việt"}, new String[]{"会う", "Gặp"}))));
        }
    }

    @Nested
    class Validate {

        @Test
        void kanji() {
            Map<String, String> v = map("character", "愛", "meaning", "Yêu", "strokes", "13.0", "jlpt", "n 3");
            assertNull(ContentWorkbookReader.validate(ContentType.KANJI, v));
            assertEquals("13", v.get("strokes"));
            assertEquals("N3", v.get("jlpt"));
        }

        @Test
        void vocabularyReading() {
            Map<String, String> v = map("word", "あう", "meaning", "Gặp");
            assertNull(ContentWorkbookReader.validate(ContentType.VOCABULARY, v));
            assertEquals("あう", v.get("reading"));
        }

        @Test
        void strokesLimit() {
            assertNull(ContentWorkbookReader.validate(ContentType.KANJI, map("character", "愛", "meaning", "Yêu", "strokes", "84")));
            assertEquals("Số nét phải từ 1 đến 84.", ContentWorkbookReader.validate(ContentType.KANJI, map("character", "愛", "meaning", "Yêu", "strokes", "85")));
        }

        @Test
        void tooLong() {
            assertEquals("Nghĩa tiếng Việt dài quá 200 ký tự.",
                    ContentWorkbookReader.validate(ContentType.KANJI, map("character", "愛", "meaning", "a".repeat(201))));
        }

        @Test
        void missing() {
            assertEquals("Thiếu Mẫu cấu trúc ngữ pháp.", ContentWorkbookReader.validate(ContentType.GRAMMAR, map("code", "N5-01", "meaning", "Là")));
        }

        @Test
        void invalid() {
            assertTrue(ContentWorkbookReader.validate(ContentType.KANJI, map("character", "AB", "meaning", "x")).startsWith("Cột Kanji phải là đúng một chữ Hán"));
            assertTrue(ContentWorkbookReader.validate(ContentType.KANJI, map("character", "愛", "meaning", "x", "jlpt", "N6")).contains("chỉ nhận N1 – N5"));
            assertEquals("Số nét \"abc\" không phải là số.", ContentWorkbookReader.validate(ContentType.KANJI, map("character", "愛", "meaning", "x", "strokes", "abc")));
        }
    }

    @Nested
    class Plan {

        @Test
        void existingKept() {
            var p = ContentImportPlanner.plan(ContentType.KANJI, List.of(row(2, "character", "憎", "meaning", "Ghét", "strokes", "14"),
                    row(3, "character", "愛", "meaning", "Yêu", "strokes", "13")), Map.of("憎", Map.of("character", "憎")));
            assertEquals(1, p.inserts().size());
            assertEquals("愛", p.inserts().get(0).get("character"));
            assertEquals(1, p.skippedExisting());
        }

        @Test
        void sameDuplicate() {
            var p = ContentImportPlanner.plan(ContentType.KANJI, List.of(row(2, "character", "愛", "meaning", "Yêu", "strokes", "13"),
                    row(3, "character", "愛", "meaning", "Yêu", "strokes", "13")), Map.of());
            assertEquals(1, p.inserts().size());
            assertEquals(1, p.duplicatesInFile());
            assertTrue(p.issues().isEmpty());
        }

        @Test
        void differentDuplicate() {
            var p = ContentImportPlanner.plan(ContentType.KANJI, List.of(row(2, "character", "愛", "meaning", "Yêu", "strokes", "13"),
                    row(3, "character", "愛", "meaning", "Thương", "strokes", "13")), Map.of());
            assertEquals("Yêu", p.inserts().get(0).get("meaning"));
            assertEquals("WARNING", p.issues().get(0).level());
        }

        @Test
        void empty() {
            var p = ContentImportPlanner.plan(ContentType.KANJI, List.of(), Map.of());
            assertTrue(p.inserts().isEmpty());
            assertEquals(0, p.skippedExisting() + p.duplicatesInFile() + p.invalidRows());
        }

        @Test
        void kanjiNeedsStrokes() {
            var p = ContentImportPlanner.plan(ContentType.KANJI, List.of(row(2, "character", "恋", "meaning", "Yêu đương")), Map.of());
            assertEquals(1, p.invalidRows());
            assertEquals("Chữ 恋 chưa có trong hệ thống nên cần cột Số nét.", p.issues().get(0).message());
        }

        @Test
        void grammarPatternOwned() {
            var p = ContentImportPlanner.plan(ContentType.GRAMMAR, List.of(row(2, "code", "N5-99", "pattern", "〜です", "meaning", "Là")),
                    Map.of("n5-01", Map.of("code", "N5-01", "pattern", "〜です")));
            assertTrue(p.inserts().isEmpty());
            assertEquals("Mẫu \"〜です\" đã có với mã N5-01.", p.issues().get(0).message());
        }
    }

    @Nested
    class Build {

        static XSSFWorkbook open(ContentType type) throws Exception {
            return new XSSFWorkbook(new ByteArrayInputStream(ContentTemplate.build(type)));
        }

        @Test
        void kanji() throws Exception {
            try (XSSFWorkbook wb = open(ContentType.KANJI)) {
                assertEquals("Kanji", wb.getSheetName(0));
                assertEquals("HuongDan", wb.getSheetName(1));
                assertEquals("Kanji", wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
            }
        }

        @Test
        void vocabulary() throws Exception {
            try (XSSFWorkbook wb = open(ContentType.VOCABULARY)) {
                assertEquals("TuVung", wb.getSheetName(0));
                assertEquals(ContentType.VOCABULARY.fields().size(), wb.getSheetAt(0).getRow(0).getPhysicalNumberOfCells());
            }
        }

        @Test
        void readableBack() throws Exception {
            try (XSSFWorkbook wb = open(ContentType.GRAMMAR); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                Row r = wb.getSheetAt(0).createRow(1);
                List<String> headers = ContentType.GRAMMAR.fields().stream().map(f -> f.name()).toList();
                r.createCell(headers.indexOf("code")).setCellValue("N5-01");
                r.createCell(headers.indexOf("pattern")).setCellValue("〜です");
                r.createCell(headers.indexOf("meaning")).setCellValue("Là");
                wb.write(out);
                assertEquals(1, ContentWorkbookReader.read(ContentType.GRAMMAR, new ByteArrayInputStream(out.toByteArray())).rows().size());
            }
        }

        @Test
        void noData() throws Exception {
            assertEquals(0, ContentWorkbookReader.read(ContentType.KANJI, new ByteArrayInputStream(ContentTemplate.build(ContentType.KANJI))).totalRows());
        }

        @Test
        void requiredColumnsColored() throws Exception {
            try (XSSFWorkbook wb = open(ContentType.KANJI)) {
                Row header = wb.getSheetAt(0).getRow(0);
                assertEquals(org.apache.poi.ss.usermodel.IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex(),
                        header.getCell(0).getCellStyle().getFillForegroundColor());
                assertEquals(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex(),
                        header.getCell(1).getCellStyle().getFillForegroundColor());
                assertEquals("• Cột tô xanh là cột bắt buộc: Kanji, Nghĩa tiếng Việt. Các cột tô xám có thể để trống.",
                        wb.getSheet("HuongDan").getRow(2).getCell(0).getStringCellValue());
            }
        }
    }

    /** Kiểm tra HTTP status của BusinessException rồi trả lại chính lỗi đó để kiểm tra tiếp. */
    static BusinessException withStatus(int status, BusinessException e) {
        assertEquals(status, e.status());
        return e;
    }
}
