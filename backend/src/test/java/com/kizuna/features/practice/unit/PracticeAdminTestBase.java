package com.kizuna.features.practice.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.mapper.PracticeQuestionMapper;
import com.kizuna.features.practice.repository.PracticeExamRepository;
import com.kizuna.features.practice.repository.PracticeFileRepository;
import com.kizuna.features.practice.repository.PracticeQuestionRepository;
import com.kizuna.features.practice.service.impl.PracticeAdminServiceImpl;
import com.kizuna.features.practice.util.PracticeImageDownloader;
import com.kizuna.features.practice.util.PracticeMediaTokens;
import com.kizuna.features.practice.service.PracticeFileStorage;
import org.junit.jupiter.api.function.Executable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Dữ liệu và mock dùng chung cho unit test quản lý đề luyện thi của cán bộ học vụ (PracticeAdminServiceImpl).
 * JdbcTemplate và nơi lưu tệp là mock; trang chi tiết đề trả về sau khi sửa được giả lập để test chỉ kiểm tra nghiệp vụ.
 */
abstract class PracticeAdminTestBase {
    static final UUID EXAM = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    static final UUID QUESTION = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    static final long VERSION = 4L;
    static final Map<String, Object> DETAIL = Map.of("examId", EXAM);

    static final String MISSING = "Không tìm thấy nội dung bạn yêu cầu.";
    static final String CONFLICT = "Dữ liệu đã thay đổi. Vui lòng tải lại trước khi lưu.";

    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final PracticeFileStorage storage = mock(PracticeFileStorage.class);
    final PracticeAdminServiceImpl service = spy(newService(jdbc, storage, null, mock(PracticeImageDownloader.class)));

    /** Service thật, các repository chạy trên {@code jdbc} giả. */
    static PracticeAdminServiceImpl newService(JdbcTemplate jdbc, PracticeFileStorage storage, PlatformTransactionManager transactions,
                                               PracticeImageDownloader downloader) {
        var json = new ObjectMapper();
        var tokens = new PracticeMediaTokens("test-secret");
        return new PracticeAdminServiceImpl(new PracticeExamRepository(jdbc), new PracticeQuestionRepository(jdbc), new PracticeFileRepository(jdbc),
                new PracticeQuestionMapper(json, tokens), json, storage, tokens, transactions, downloader);
    }

    /** Mọi lệnh jdbc.update(sql, args...) đã chạy, theo thứ tự. */
    final List<Object[]> updates = new ArrayList<>();

    {
        doReturn(DETAIL).when(service).detail(EXAM);
        used(0);
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> { updates.add(call.getArguments()); return 1; });
    }

    /** Tham số (không gồm câu SQL) của lệnh ghi duy nhất có câu SQL bắt đầu bằng prefix. */
    List<Object> written(String prefix) {
        var rows = updates.stream().filter(u -> u[0].toString().strip().startsWith(prefix)).toList();
        assertEquals(1, rows.size(), "Số lệnh " + prefix);
        var args = rows.get(0);
        return Arrays.asList(args).subList(1, args.length);
    }

    /** Đề EXAM cấp N3 ở trạng thái status, phiên bản VERSION; publishedAt khác null nghĩa là đã từng đăng. */
    void exam(String status, OffsetDateTime publishedAt) {
        var e = new HashMap<String, Object>();
        e.put("exam_id", EXAM); e.put("title", "Đề N3 tháng 12/2024"); e.put("level", "N3"); e.put("status", status);
        e.put("version", VERSION); e.put("published_at", publishedAt);
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_exams WHERE exam_id=?"), eq(EXAM))).thenReturn(List.of(e));
    }

    void noExam() { when(jdbc.queryForList(startsWith("SELECT * FROM practice_exams WHERE exam_id=?"), eq(EXAM))).thenReturn(List.of()); }

    /** Số câu trả lời học viên đã làm trên đề (khác 0 nghĩa là đề đã có người làm). */
    void used(long answers) {
        when(jdbc.queryForObject(contains("FROM practice_attempt_answers"), eq(Long.class), eq(EXAM))).thenReturn(answers);
    }

    /** Không có lệnh ghi nào chạy. */
    void nothingWritten() { assertTrue(updates.isEmpty(), "Không được ghi gì"); }

    static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }
}
