package com.kizuna.features.learning_content;

import com.kizuna.core.dto.PageResponse;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.learning_content.dto.ContentImportResponse;
import com.kizuna.features.learning_content.dto.ContentSummaryResponse;
import com.kizuna.features.learning_content.dto.ImportHistoryDetailResponse;
import com.kizuna.features.learning_content.dto.ImportHistoryResponse;
import com.kizuna.features.learning_content.repository.ContentImportHistoryRepository;
import com.kizuna.features.learning_content.repository.LearningContentRepository;
import com.kizuna.features.learning_content.service.ContentType;
import com.kizuna.features.learning_content.service.LearningContentService;
import com.kizuna.features.learning_content.service.impl.LearningContentServiceImpl;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của LearningContentService (FE-08 kho học liệu, FE-19 sửa / xóa mục). */
class LearningContentServiceUnitTest {

    static final String[] KANJI_HEADER = {"Kanji", "Nghĩa tiếng Việt", "Số nét"};

    LearningContentRepository store;
    ContentImportHistoryRepository browse;
    LearningContentServiceImpl service;
    final UUID officer = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        store = mock(LearningContentRepository.class);
        browse = mock(ContentImportHistoryRepository.class);
        service = new LearningContentServiceImpl(store, browse, mock(PlatformTransactionManager.class));
    }

    static byte[] xlsx(String[]... rows) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Sheet1");
            for (int r = 0; r < rows.length; r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < rows[r].length; c++) {
                    if (rows[r][c] != null) row.createCell(c).setCellValue(rows[r][c]);
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    static MockMultipartFile excel(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content);
    }

    static MockMultipartFile excelOfSize(byte[] content, long size) {
        return new MockMultipartFile("file", "kanji.xlsx", "application/octet-stream", content) {
            @Override
            public long getSize() {
                return size;
            }
        };
    }

    static Map<String, String> vocab(String word, String reading, String meaning) {
        Map<String, String> m = new HashMap<>();
        m.put("word", word);
        m.put("reading", reading);
        m.put("meaning", meaning);
        return m;
    }

    static Map<String, String> kanji(String ch, String strokes, boolean strokeData) {
        Map<String, String> m = new HashMap<>();
        m.put("character", ch);
        m.put("meaning", "Gặp");
        m.put("strokes", strokes);
        m.put("hasStrokeData", String.valueOf(strokeData));
        return m;
    }

    static int status(Throwable e) {
        return ((BusinessException) e).status();
    }

    static <T> PageResponse<T> page(List<T> items) {
        return new PageResponse<>(items, 0, 10, items.size(), 1);
    }

    // =====================================================================================

    @Nested
    class Summary {

        @Test
        void counts() {
            when(store.count(ContentType.KANJI)).thenReturn(120L);
            when(store.count(ContentType.VOCABULARY)).thenReturn(300L);
            when(store.count(ContentType.GRAMMAR)).thenReturn(40L);
            ContentSummaryResponse s = service.summary();
            assertEquals(List.of("Kanji", "Từ vựng", "Ngữ pháp"), s.types().stream().map(t -> t.label()).toList());
            assertEquals(List.of(120L, 300L, 40L), s.types().stream().map(t -> t.total()).toList());
        }

        @Test
        void requiredColumns() {
            assertTrue(service.summary().types().get(0).requiredColumns().containsAll(List.of("Kanji", "Nghĩa tiếng Việt")));
        }

        @Test
        void maxSize() {
            assertEquals(15L * 1024 * 1024, service.summary().maxFileSizeBytes());
        }

        @Test
        void empty() {
            assertTrue(service.summary().types().stream().allMatch(t -> t.total() == 0));
        }

        @Test
        void optionalColumns() {
            var kanji = service.summary().types().get(0);
            assertTrue(kanji.optionalColumns().stream().noneMatch(kanji.requiredColumns()::contains));
        }
    }

    @Nested
    class ListItems {

        @Test
        void vocabulary() {
            service.listItems("vocabulary", null, null, null, 0, 10);
            verify(browse).listItems(ContentType.VOCABULARY, null, null, null, 0, 10);
        }

        @Test
        void filters() {
            service.listItems("kanji", "  愛 ", "n5", "az", 0, 20);
            verify(browse).listItems(ContentType.KANJI, "愛", "N5", "az", 0, 20);
        }

        @Test
        void pageNormalised() {
            service.listItems("kanji", null, "ALL", null, -1, 7);
            verify(browse).listItems(ContentType.KANJI, null, null, null, 0, 10);
        }

        @Test
        void keywordTooLong() {
            assertEquals("Từ khóa tối đa 100 ký tự.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.listItems("kanji", "k".repeat(101), null, null, 0, 10))).getMessage());
            verifyNoInteractions(browse);
        }

        @Test
        void badLevel() {
            assertEquals(400, assertThrows(BusinessException.class, () -> service.listItems("kanji", null, "N6", null, 0, 10)).status());
        }

        @Test
        void badType() {
            assertEquals("Loại học liệu không hợp lệ.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.listItems("radicals", null, null, null, 0, 10))).getMessage());
        }
    }

    @Nested
    class ImportFile {

        @Test
        void imports() throws Exception {
            when(store.loadExisting(ContentType.KANJI)).thenReturn(new HashMap<>(Map.of("憎", Map.of("character", "憎"))));
            byte[] content = xlsx(KANJI_HEADER, new String[]{"憎", "Ghét", "14"}, new String[]{"愛", "Yêu", "13"},
                    new String[]{"愛", "Yêu", "13"}, new String[]{"馮", "Cưỡi ngựa", "12"}, new String[]{"恋", "Yêu đương", null},
                    new String[]{"AB", "Sai", "1"});
            ContentImportResponse r = service.importFile("kanji", excel("kanji.xlsx", content), false, officer, "hv@kizuna.test");
            assertEquals(6, r.totalRows());
            assertEquals(2, r.created());
            assertEquals(1, r.skippedExisting());
            assertEquals(1, r.duplicatesInFile());
            assertEquals(2, r.invalidRows());
            verify(browse).logImport(eq(officer), eq(ContentType.KANJI), same(r), argThat(items -> items.size() == 2));
        }

        @Test
        void dryRun() throws Exception {
            ContentImportResponse r = service.importFile("kanji", excel("kanji.xlsx", xlsx(KANJI_HEADER, new String[]{"愛", "Yêu", "13"})),
                    true, officer, "hv@kizuna.test");
            assertEquals("Kiểm tra xong: sẽ thêm 1 mục mới.", r.message());
            verify(store, never()).insert(any(), any());
            verifyNoInteractions(browse);
        }

        @Test
        void exactly15Mb() throws Exception {
            byte[] content = xlsx(KANJI_HEADER, new String[]{"愛", "Yêu", "13"});
            assertEquals(1, service.importFile("kanji", excelOfSize(content, LearningContentService.MAX_FILE_BYTES), true, officer, "x").totalRows());
        }

        @Test
        void over15Mb() throws Exception {
            byte[] content = xlsx(KANJI_HEADER, new String[]{"愛", "Yêu", "13"});
            assertEquals("Tệp vượt quá 15 MB. Vui lòng tách nhỏ tệp rồi nhập từng phần.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.importFile("kanji", excelOfSize(content, LearningContentService.MAX_FILE_BYTES + 1), true, officer, "x"))).getMessage());
        }

        @Test
        void wrongFile() {
            assertEquals("Chỉ nhận tệp Excel định dạng .xlsx.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.importFile("kanji", excel("kanji.csv", new byte[]{1, 2}), true, officer, "x"))).getMessage());
            assertEquals("Vui lòng chọn tệp Excel cần nhập.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.importFile("kanji", null, true, officer, "x"))).getMessage());
            verifyNoInteractions(store);
        }

        @Test
        void headerNotFound() throws Exception {
            byte[] content = xlsx(new String[]{"1"}, new String[]{"2"}, new String[]{"3"}, new String[]{"4"}, new String[]{"5"},
                    KANJI_HEADER, new String[]{"愛", "Yêu", "13"});
            assertTrue(withStatus(400, assertThrows(BusinessException.class, () -> service.importFile("kanji", excel("kanji.xlsx", content), true, officer, "x")))
                    .getMessage().startsWith("Không tìm thấy dòng tiêu đề phù hợp."));
        }

        @Test
        void insertFails() throws Exception {
            doThrow(new IllegalStateException("db")).when(store).insert(any(), any());
            assertThrows(IllegalStateException.class, () -> service.importFile("kanji",
                    excel("kanji.xlsx", xlsx(KANJI_HEADER, new String[]{"愛", "Yêu", "13"})), false, officer, "x"));
            verify(browse, never()).logImport(any(), any(), any(), any());
        }
    }

    @Nested
    class History {

        @Test
        void all() {
            service.history("ALL", 0, 20);
            verify(browse).history(null, 0, 20);
        }

        @Test
        void byType() {
            service.history("grammar", 0, 10);
            verify(browse).history(ContentType.GRAMMAR, 0, 10);
        }

        @Test
        void returnsPage() {
            PageResponse<ImportHistoryResponse> p = page(List.of(mock(ImportHistoryResponse.class), mock(ImportHistoryResponse.class)));
            when(browse.history(null, 0, 10)).thenReturn(p);
            assertSame(p, service.history(null, 0, 10));
        }

        @Test
        void normalised() {
            service.history("", -5, 100);
            verify(browse).history(null, 0, 10);
        }

        @Test
        void badType() {
            withStatus(400, assertThrows(BusinessException.class, () -> service.history("audio", 0, 10)));
            verifyNoInteractions(browse);
        }
    }

    @Nested
    class HistoryDetail {

        @Test
        void found() {
            UUID id = UUID.randomUUID();
            ImportHistoryDetailResponse d = new ImportHistoryDetailResponse(mock(ImportHistoryResponse.class), List.of("愛", "馮"), false);
            when(browse.historyDetail(id)).thenReturn(Optional.of(d));
            assertEquals(List.of("愛", "馮"), service.historyDetail(id).addedItems());
        }

        @Test
        void truncated() {
            UUID id = UUID.randomUUID();
            when(browse.historyDetail(id)).thenReturn(Optional.of(new ImportHistoryDetailResponse(null, List.of("a"), true)));
            assertTrue(service.historyDetail(id).addedTruncated());
        }

        @Test
        void nothingAdded() {
            UUID id = UUID.randomUUID();
            when(browse.historyDetail(id)).thenReturn(Optional.of(new ImportHistoryDetailResponse(null, List.of(), false)));
            assertTrue(service.historyDetail(id).addedItems().isEmpty());
        }

        @Test
        void missing() {
            assertEquals(404, assertThrows(BusinessException.class, () -> service.historyDetail(UUID.randomUUID())).status());
        }

        @Test
        void nullId() {
            assertEquals(404, assertThrows(BusinessException.class, () -> service.historyDetail(null)).status());
        }
    }

    @Nested
    class UpdateItem {

        @Test
        void vocabulary() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));
            when(browse.findItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(Map.of("meaning", "Gặp gỡ")));
            Map<String, Object> item = service.updateItem("vocabulary", "7",
                    Map.of("word", " 会う ", "reading", "あう", "meaning", "Gặp gỡ", "jlpt", "n5", "unknown", "x"), officer);
            verify(store).update(eq(ContentType.VOCABULARY), eq(7L), argThat(v -> "会う".equals(v.get("word")) && "N5".equals(v.get("jlpt"))
                    && !v.containsKey("unknown")));
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_UPDATE"), eq(ContentType.VOCABULARY), isNull(),
                    argThat(d -> d.containsKey("before") && d.containsKey("after")));
            assertEquals("Gặp gỡ", item.get("meaning"));
        }

        @Test
        void kanjiOtherFields() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", true)));
            when(browse.findItem(any(), any())).thenReturn(Optional.of(Map.of()));
            service.updateItem("kanji", id.toString(), Map.of("meaning", "Gặp gỡ, hội", "strokes", "6"), officer);
            verify(store).update(eq(ContentType.KANJI), eq(id), argThat(v -> "会".equals(v.get("character"))));
        }

        @Test
        void strokesFixed() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", true)));
            assertEquals("Chữ này có dữ liệu nét viết nên không đổi được số nét.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.updateItem("kanji", id.toString(), Map.of("meaning", "Gặp", "strokes", "7"), officer))).getMessage());
        }

        @Test
        void characterFixed() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", false)));
            assertEquals("Không đổi được chữ Kanji. Hãy xóa và nhập lại chữ đúng.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.updateItem("kanji", id.toString(), Map.of("character", "合", "meaning", "Gặp", "strokes", "6"), officer))).getMessage());
        }

        @Test
        void requiredField() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));
            assertEquals("Thiếu Nghĩa tiếng Việt.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.updateItem("vocabulary", "7", Map.of("word", "会う", "meaning", "  "), officer))).getMessage());
            verify(store, never()).update(any(), any(), any());
        }

        @Test
        void duplicate() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));
            when(store.vocabularyExists("見る", "みる", 7L)).thenReturn(true);
            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.updateItem("vocabulary", "7", Map.of("word", "見る", "reading", "みる", "meaning", "Nhìn"), officer));
            assertEquals(409, e.status());
            assertEquals("Từ 見る (みる) đã có trong kho học liệu.", e.getMessage());
        }

        @Test
        void notFound() {
            when(store.lockItem(ContentType.VOCABULARY, 9L)).thenReturn(Optional.empty());
            assertEquals(404, status(assertThrows(BusinessException.class,
                    () -> service.updateItem("vocabulary", "9", Map.of("word", "a", "meaning", "b"), officer))));
            assertEquals(404, status(assertThrows(BusinessException.class, () -> service.updateItem("kanji", "abc", Map.of(), officer))));
        }
    }

    @Nested
    class DeleteItem {

        @Test
        void vocabulary() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));
            assertEquals("会う (あう)", service.deleteItem("vocabulary", "7", officer));
            verify(store).delete(ContentType.VOCABULARY, 7L);
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_DELETE"), eq(ContentType.VOCABULARY), isNull(),
                    argThat(d -> !d.containsKey("after")));
        }

        @Test
        void kanjiWithStrokes() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", true)));
            assertEquals("会", service.deleteItem("kanji", id.toString(), officer));
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_DELETE"), eq(ContentType.KANJI), eq(id),
                    argThat(d -> Boolean.TRUE.equals(d.get("hadStrokeData"))));
        }

        @Test
        void grammar() {
            when(store.lockItem(ContentType.GRAMMAR, 3L)).thenReturn(Optional.of(new HashMap<>(Map.of("code", "N5-01", "pattern", "〜です"))));
            assertEquals("N5-01 · 〜です", service.deleteItem("grammar", "3", officer));
        }

        @Test
        void kanjiWithoutStrokes() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("丆", "2", false)));
            service.deleteItem("kanji", id.toString(), officer);
            verify(browse).logChange(any(), any(), any(), any(), argThat(d -> !d.containsKey("hadStrokeData")));
        }

        @Test
        void alreadyDeleted() {
            assertEquals(404, status(assertThrows(BusinessException.class, () -> service.deleteItem("grammar", "3", officer))));
            verify(store, never()).delete(any(), any());
        }

        @Test
        void badType() {
            assertEquals("Loại học liệu không hợp lệ.", withStatus(400, assertThrows(BusinessException.class, () -> service.deleteItem("other", "1", officer))).getMessage());
        }
    }

    @Nested
    class HistoryItems {

        @Test
        void found() {
            UUID log = UUID.randomUUID();
            PageResponse<Map<String, Object>> p = page(List.of(Map.of("id", 1L)));
            when(browse.importItems(log, 0, 10)).thenReturn(Optional.of(p));
            assertSame(p, service.historyItems(log, 0, 10));
        }

        @Test
        void size50() {
            UUID log = UUID.randomUUID();
            when(browse.importItems(log, 0, 50)).thenReturn(Optional.of(page(List.of())));
            service.historyItems(log, 0, 50);
            verify(browse).importItems(log, 0, 50);
        }

        @Test
        void normalised() {
            UUID log = UUID.randomUUID();
            when(browse.importItems(log, 0, 10)).thenReturn(Optional.of(page(List.of())));
            service.historyItems(log, -1, 7);
            verify(browse).importItems(log, 0, 10);
        }

        @Test
        void allDeleted() {
            UUID log = UUID.randomUUID();
            when(browse.importItems(log, 0, 10)).thenReturn(Optional.of(page(List.of())));
            assertTrue(service.historyItems(log, 0, 10).items().isEmpty());
        }

        @Test
        void missing() {
            assertEquals(404, assertThrows(BusinessException.class, () -> service.historyItems(UUID.randomUUID(), 0, 10)).status());
        }
    }

    /** Kiểm tra HTTP status của BusinessException rồi trả lại chính lỗi đó để kiểm tra tiếp. */
    static BusinessException withStatus(int status, BusinessException e) {
        assertEquals(status, e.status());
        return e;
    }
}
