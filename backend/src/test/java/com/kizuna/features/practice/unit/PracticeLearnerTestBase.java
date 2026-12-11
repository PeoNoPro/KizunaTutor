package com.kizuna.features.practice.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.mapper.PracticeQuestionMapper;
import com.kizuna.features.practice.repository.PracticeAttemptRepository;
import com.kizuna.features.practice.repository.PracticeExamRepository;
import com.kizuna.features.practice.repository.PracticeQuestionRepository;
import com.kizuna.features.practice.service.impl.PracticeLearnerServiceImpl;
import com.kizuna.features.practice.util.PracticeMediaTokens;
import org.junit.jupiter.api.function.Executable;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Dữ liệu và mock dùng chung cho unit test luyện đề JLPT phía học viên (PracticeLearnerServiceImpl).
 * JdbcTemplate là mock nên không chạm DB thật; mỗi lệnh ghi được ghi lại để kiểm tra.
 * Việc chấm điểm (đếm câu đúng) chạy bằng câu SQL nên ở đây chỉ kiểm tra hệ thống có gọi bước chấm hay không;
 * số câu đúng thật được kiểm tra ở integration test với DB.
 */
abstract class PracticeLearnerTestBase {
    static final UUID LEARNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID OTHER_LEARNER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final UUID ATTEMPT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID EXAM = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    static final UUID Q1 = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    static final UUID Q2 = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    static final UUID Q3 = UUID.fromString("00000000-0000-0000-0000-0000000000c3");

    static final String INVALID = "Vui lòng kiểm tra thông tin đã nhập.";
    static final String ATTEMPT_MISSING = "Không tìm thấy bài làm.";

    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final PracticeLearnerServiceImpl service = spy(new PracticeLearnerServiceImpl(new PracticeAttemptRepository(jdbc), new PracticeExamRepository(jdbc),
            new PracticeQuestionRepository(jdbc), new PracticeQuestionMapper(new ObjectMapper(), new PracticeMediaTokens("test-secret"))));

    /** Mọi lệnh jdbc.update(sql, args...) đã chạy, theo thứ tự. */
    final List<Object[]> updates = new ArrayList<>();

    {
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> { updates.add(call.getArguments()); return 1; });
        examOpen(true);
    }

    /** Đề EXAM đang mở (PUBLISHED) hay đã bị học vụ ẩn. */
    void examOpen(boolean open) {
        when(jdbc.queryForObject(contains("status='PUBLISHED')"), eq(Boolean.class), eq(EXAM))).thenReturn(open);
    }

    static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }

    /** Bài làm ATTEMPT của owner, hạn nộp deadline (null = không tính giờ), đã nộp lúc submittedAt (null = chưa nộp). */
    void attempt(UUID owner, OffsetDateTime deadline, OffsetDateTime submittedAt) {
        var a = new HashMap<String, Object>();
        a.put("attempt_id", ATTEMPT); a.put("learner_id", owner); a.put("level", "N3"); a.put("mode", "EXAM");
        a.put("exam_id", EXAM); a.put("sections", "VOCAB"); a.put("wrong_only", false); a.put("question_count", 3);
        a.put("deadline_at", deadline); a.put("submitted_at", submittedAt);
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_attempts WHERE attempt_id=?"), eq(ATTEMPT))).thenReturn(List.of(a));
    }

    /** Bài làm không tồn tại. */
    void noAttempt() {
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_attempts WHERE attempt_id=?"), eq(ATTEMPT))).thenReturn(List.of());
    }

    /** Các lệnh ghi có câu SQL bắt đầu bằng prefix. */
    List<Object[]> updates(String prefix) {
        return updates.stream().filter(u -> u[0].toString().strip().startsWith(prefix)).toList();
    }

    /** Hệ thống đã chạy bước chấm điểm cho ATTEMPT (đánh dấu đúng/sai từng câu rồi ghi thời điểm nộp). */
    void graded() {
        verify(jdbc).update(contains("SET is_correct="), eq(ATTEMPT));
        verify(jdbc).update(contains("SET submitted_at=now()"), eq(ATTEMPT), eq(ATTEMPT));
    }

    void notGraded() { verify(jdbc, never()).update(contains("SET submitted_at=now()"), any(Object[].class)); }

    static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }
}
