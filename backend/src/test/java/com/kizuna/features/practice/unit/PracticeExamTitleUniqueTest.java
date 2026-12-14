package com.kizuna.features.practice.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.service.*;
import com.kizuna.features.practice.service.impl.PracticeAdminServiceImpl;
import com.kizuna.features.practice.util.PracticeExcel;
import com.kizuna.features.practice.util.PracticeImageDownloader;
import com.kizuna.features.practice.service.PracticeFileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: tên đề không được trùng đề khác (kể cả đề đang Ẩn), so không phân biệt hoa/thường
 * và bỏ khoảng trắng thừa. Áp dụng khi tạo đề từ Excel, nhập lại đề và sửa thông tin đề; trùng thì 400 (để trang chi tiết đề hiện đúng câu báo, 409 dành cho "người khác vừa sửa"), không ghi gì.
 */
class PracticeExamTitleUniqueTest extends PracticeAdminTestBase {
    private static final String CHECK = "SELECT EXISTS (SELECT 1 FROM practice_exams";

    private static MockMultipartFile template() {
        return new MockMultipartFile("file", "de.xlsx", "application/octet-stream", PracticeExcel.template());
    }

    /** Có (true) hoặc chưa có (false) đề khác cùng tên. */
    private void titleTaken(JdbcTemplate db, boolean taken) {
        when(db.queryForObject(startsWith(CHECK), eq(Boolean.class), any(), any(), any())).thenReturn(taken);
    }

    private Map<String, Object> infoBody(String title) {
        var body = new HashMap<String, Object>();
        body.put("version", VERSION); body.put("title", title); body.put("level", "N3");
        body.put("minutesVocab", 30); body.put("minutesGrammar", 70); body.put("minutesListening", 40);
        return body;
    }

    @BeforeEach
    void draftExam() { exam("DRAFT", null); }

    // ---------- Sửa thông tin đề ----------

    @Test @DisplayName("Sửa tên đề trùng đề khác -> 409 \"Đã có đề ...\", không ghi gì")
    void updateInfoDuplicate() {
        titleTaken(jdbc, true);
        var error = fails(400, () -> service.updateInfo(EXAM, infoBody("JLPT N4 – Tháng 7/2024")));
        assertEquals("Đã có đề \"JLPT N4 – Tháng 7/2024\". Vui lòng đặt tên khác.", error.getMessage());
        nothingWritten();
    }

    @Test @DisplayName("Sửa đề mà giữ nguyên tên của chính nó -> không tính là trùng (loại trừ chính đề đang sửa)")
    void updateInfoExcludesItself() {
        titleTaken(jdbc, false);
        service.updateInfo(EXAM, infoBody("Đề N3 tháng 12/2024"));
        verify(jdbc).queryForObject(startsWith(CHECK), eq(Boolean.class), eq("Đề N3 tháng 12/2024"), eq(EXAM), eq(EXAM));
        assertEquals("Đề N3 tháng 12/2024", written("UPDATE practice_exams SET title=?").get(0));
    }

    // ---------- Nhập lại đề ----------

    @Test @DisplayName("Nhập lại đề bằng tệp có tên trùng đề khác -> 400, báo trước khi tải ảnh, không ghi gì")
    void reimportDuplicate() {
        titleTaken(jdbc, true);
        var error = fails(400, () -> service.reimport(UUID.randomUUID(), EXAM, template()));
        assertTrue(error.getMessage().startsWith("Đã có đề \""), error.getMessage());
        nothingWritten();
        verifyNoInteractions(storage);
    }

    // ---------- Tạo đề ----------

    /** Tạo đề cần transaction thật (mock) nên dùng service riêng như PracticeImportTest. */
    private final JdbcTemplate createJdbc = mock(JdbcTemplate.class);
    private final PracticeFileStorage createStorage = mock(PracticeFileStorage.class);
    private final PracticeAdminServiceImpl creator = spy(PracticeAdminTestBase.newService(createJdbc, createStorage,
            mock(PlatformTransactionManager.class), mock(PracticeImageDownloader.class)));
    { doReturn(Map.<String, Object>of()).when(creator).detail(any()); }

    @Test @DisplayName("Tạo đề từ Excel có tên trùng đề đã có -> 400, không tạo đề, không lưu ảnh")
    void createDuplicate() {
        titleTaken(createJdbc, true);
        var error = assertThrows(BusinessException.class, () -> creator.create(UUID.randomUUID(), template()));
        assertEquals(400, error.status());
        verify(createJdbc, never()).update(contains("INSERT INTO practice_exams("), any(Object[].class));
        verifyNoInteractions(createStorage);
    }

    @Test @DisplayName("Tạo đề tên chưa có -> kiểm lại trong transaction có khóa theo tên rồi mới thêm đề")
    void createUniqueLocksThenInserts() {
        titleTaken(createJdbc, false);
        creator.create(UUID.randomUUID(), template());
        var order = inOrder(createJdbc);
        order.verify(createJdbc).queryForObject(contains("pg_advisory_xact_lock"), eq(String.class), any(Object[].class));
        order.verify(createJdbc).update(contains("INSERT INTO practice_exams("), any(Object[].class));
    }
}
