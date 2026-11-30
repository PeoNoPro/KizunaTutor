package com.kizuna.features.practice.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.service.PracticeAdminService;
import com.kizuna.features.practice.service.PracticeExcel;
import com.kizuna.features.practice.service.PracticeImageDownloader;
import com.kizuna.features.practice.service.PracticeMediaTokens;
import com.kizuna.features.practice.storage.PracticeFileStorage;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: Tạo đề từ Excel - PracticeAdminService.create(actor, excel).
 * Kiểm tra ghi DB theo lô (đúng thứ tự khóa ngoại), lưu ảnh song song và dọn ảnh khi có lỗi.
 */
class PracticeImportTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PracticeFileStorage storage = mock(PracticeFileStorage.class);
    private final PracticeAdminService service = spy(new PracticeAdminService(jdbc, new ObjectMapper(), storage,
            new PracticeMediaTokens("test-secret"), mock(PlatformTransactionManager.class), mock(PracticeImageDownloader.class)));

    /** Khóa các ảnh đã lưu thành công và đã bị xóa. */
    private final Set<String> saved = ConcurrentHashMap.newKeySet(), deleted = ConcurrentHashMap.newKeySet();

    {
        doReturn(Map.<String, Object>of()).when(service).detail(any());
        doAnswer(call -> { deleted.add(call.getArgument(0)); return null; }).when(storage).delete(anyString());
    }

    /** Tệp mẫu, dán thêm ảnh vào cột "Ảnh câu" của {@code pictures} dòng đầu (tối đa 3 dòng câu hỏi) và 2 ô ảnh nhóm. */
    private static MockMultipartFile excel(int pictures) throws Exception {
        var png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", png);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(PracticeExcel.template())); var out = new ByteArrayOutputStream()) {
            var sheet = book.getSheet("CauHoi");
            var drawing = sheet.createDrawingPatriarch();
            int index = book.addPicture(png.toByteArray(), XSSFWorkbook.PICTURE_TYPE_PNG);
            for (int i = 0; i < pictures; i++) {
                var anchor = book.getCreationHelper().createClientAnchor();
                anchor.setRow1(i % 3 + 1); anchor.setCol1(i < 3 ? 15 : 5);
                anchor.setRow2(i % 3 + 2); anchor.setCol2(i < 3 ? 16 : 6);
                if (i >= 3) { anchor.setRow1(2); anchor.setRow2(3); }   // ảnh nhóm của đoạn đọc D1
                drawing.createPicture(anchor, index);
            }
            book.write(out);
            return new MockMultipartFile("file", "de.xlsx", "application/octet-stream", out.toByteArray());
        }
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> batch(String table) {
        ArgumentCaptor<List<Object[]>> rows = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<int[]> types = ArgumentCaptor.forClass(int[].class);
        verify(jdbc).batchUpdate(contains("INSERT INTO " + table + "("), rows.capture(), types.capture());
        rows.getValue().forEach(row -> assertEquals(types.getValue().length, row.length, "Số kiểu phải khớp số cột của " + table));
        return rows.getValue();
    }

    @Test
    void writesEachTableInOneBatchInForeignKeyOrder() throws Exception {
        service.create(UUID.randomUUID(), excel(4));

        var order = inOrder(jdbc);
        order.verify(jdbc).update(contains("INSERT INTO practice_exams("), any(Object[].class));
        for (String table : List.of("practice_files", "practice_mondai", "practice_groups", "practice_questions"))
            order.verify(jdbc).batchUpdate(contains("INSERT INTO " + table + "("), anyList(), any(int[].class));

        var files = batch("practice_files");
        var mondai = batch("practice_mondai");
        var groups = batch("practice_groups");
        var questions = batch("practice_questions");
        assertEquals(4, files.size());
        assertEquals(3, mondai.size());
        assertEquals(1, groups.size());
        assertEquals(3, questions.size());

        var fileIds = files.stream().map(row -> row[0]).toList();
        var mondaiIds = mondai.stream().map(row -> row[0]).toList();
        assertTrue(fileIds.contains(groups.get(0)[4]), "ảnh nhóm trỏ tới tệp đã ghi");
        for (var question : questions) {
            assertTrue(mondaiIds.contains(question[2]));
            assertTrue(fileIds.contains(question[10]), "ảnh câu trỏ tới tệp đã ghi");
        }
        assertEquals(List.of(0, 1, 2), questions.stream().map(row -> row[11]).toList());
        assertEquals(groups.get(0)[0], questions.get(1)[3]);
        assertTrue(deleted.isEmpty());
    }

    @Test
    void examWithoutImagesSkipsTheFileBatch() throws Exception {
        service.create(UUID.randomUUID(), excel(0));
        verify(jdbc, never()).batchUpdate(contains("INSERT INTO practice_files("), anyList(), any(int[].class));
        assertEquals(3, batch("practice_questions").size());
        verifyNoInteractions(storage);
    }

    @Test
    void savesImagesAtTheSameTime() throws Exception {
        var together = new CyclicBarrier(4);   // chỉ qua được khi 4 ảnh đang được lưu cùng lúc
        when(storage.save(anyString(), any(), anyLong())).thenAnswer(call -> { together.await(10, TimeUnit.SECONDS); return 10L; });
        service.create(UUID.randomUUID(), excel(4));
        assertEquals(4, batch("practice_files").size());
    }

    @Test
    void storageFailureDeletesEveryImageAlreadySavedAndWritesNothing() throws Exception {
        var together = new CyclicBarrier(4);
        var failedOne = new java.util.concurrent.atomic.AtomicBoolean();
        when(storage.save(anyString(), any(), anyLong())).thenAnswer(call -> {
            together.await(10, TimeUnit.SECONDS);
            if (failedOne.compareAndSet(false, true)) throw new BusinessException(503, "Chưa lưu được tệp lên kho lưu trữ. Vui lòng thử lại sau.");
            Thread.sleep(200);                  // lưu xong sau khi ảnh kia đã lỗi: vẫn phải được dọn
            saved.add(call.getArgument(0));
            return 10L;
        });
        var file = excel(4);
        var error = assertThrows(BusinessException.class, () -> service.create(UUID.randomUUID(), file));
        assertEquals(503, error.status());
        assertEquals(3, saved.size());
        assertEquals(saved, deleted);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(jdbc, never()).batchUpdate(anyString(), anyList(), any(int[].class));
    }

    @Test
    void databaseFailureDeletesTheSavedImages() throws Exception {
        when(storage.save(anyString(), any(), anyLong())).thenAnswer(call -> { saved.add(call.getArgument(0)); return 10L; });
        when(jdbc.batchUpdate(contains("INSERT INTO practice_questions("), anyList(), any(int[].class))).thenThrow(new IllegalStateException("db"));
        var file = excel(4);
        assertThrows(IllegalStateException.class, () -> service.create(UUID.randomUUID(), file));
        assertEquals(4, saved.size());
        assertEquals(saved, deleted);
    }
}
