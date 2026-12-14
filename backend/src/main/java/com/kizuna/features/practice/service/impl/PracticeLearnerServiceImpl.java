package com.kizuna.features.practice.service.impl;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.mapper.PracticeQuestionMapper;
import com.kizuna.features.practice.repository.PracticeAttemptRepository;
import com.kizuna.features.practice.repository.PracticeExamRepository;
import com.kizuna.features.practice.repository.PracticeQuestionRepository;
import com.kizuna.features.practice.service.PracticeLearnerService;
import com.kizuna.features.practice.util.PracticeExcel;
import com.kizuna.features.practice.util.PracticeValues;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * FE-13: Luyện đề của học viên — luôn làm theo một đề đã đăng (chế độ EXAM):
 * <ul>
 *   <li>Làm bài mới: toàn bộ câu của các phần đã chọn theo thứ tự trong đề; thời gian = tổng số phút các phần.</li>
 *   <li>Làm lại câu sai: chỉ câu của đề đó có lần trả lời gần nhất bị sai, không tính giờ.</li>
 * </ul>
 * Chỉ còn chế độ làm theo đề (EXAM); chế độ trộn ngẫu nhiên đã bỏ hẳn 2026-11-19 (cả nhãn và ràng buộc trong DB).
 * Đáp án, giải thích và lời thoại chỉ trả về sau khi nộp. Quá hạn (cộng 2 phút trễ mạng) thì tự nộp khi mở lại bài.
 */
@Service
@RequiredArgsConstructor
public class PracticeLearnerServiceImpl implements PracticeLearnerService {
    private static final int GRACE_SECONDS = 120;
    private static final String MODE = "EXAM";
    private final PracticeAttemptRepository attempts;
    private final PracticeExamRepository exams;
    private final PracticeQuestionRepository questionRows;
    private final PracticeQuestionMapper questionMapper;

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> options() {
        var levels = new LinkedHashMap<String, Map<String, Object>>();
        for (String level : List.of("N5", "N4", "N3", "N2", "N1")) {
            var entry = new LinkedHashMap<String, Object>(); entry.put("level", level); entry.put("exams", new ArrayList<Map<String, Object>>());
            levels.put(level, entry);
        }
        for (var r : exams.findPublishedOptions()) {
            var entry = levels.get(String.valueOf(r.get("level")));
            if (entry == null) continue;
            @SuppressWarnings("unchecked") var list = (List<Map<String, Object>>) entry.get("exams"); list.add(examOption(r));
        }
        return Map.of("levels", List.copyOf(levels.values()), "sectionLabels", PracticeExcel.SECTION_LABELS);
    }

    private static Map<String, Object> examOption(Map<String, Object> r) {
        var exam = new LinkedHashMap<String, Object>();
        exam.put("examId", r.get("exam_id")); exam.put("title", r.get("title")); exam.put("examMonth", PracticeValues.month(r.get("exam_month")));
        exam.put("counts", Map.of("VOCAB", r.get("vocab"), "GRAMMAR_READING", r.get("grammar"), "LISTENING", r.get("listening")));
        exam.put("minutes", minutesView(r));
        return exam;
    }

    private static Map<String, Object> minutesView(Map<String, Object> r) {
        return Map.of("VOCAB", r.get("minutes_vocab"), "GRAMMAR_READING", r.get("minutes_grammar"), "LISTENING", r.get("minutes_listening"));
    }

    // ------------------------------------------------------------------ bắt đầu

    @Override
    @Transactional
    public Map<String, Object> start(UUID learner, Map<String, Object> body) {
        String level = String.valueOf(body.get("level")).trim().toUpperCase(Locale.ROOT);
        if (!PracticeExcel.DEFAULT_MINUTES.containsKey(level)) throw new BusinessException(400, "Vui lòng chọn cấp độ.");
        boolean wrongOnly = Boolean.TRUE.equals(body.get("wrongOnly"));
        var sections = selectedSections(body.get("sections"));
        UUID examId = parseExamId(body.get("examId"));
        var exam = exams.findPublished(examId, level).orElseThrow(() -> new BusinessException(404, "Đề không còn mở cho học viên."));
        var ids = attempts.findQuestionIds(examId, sections, wrongOnly ? learner : null);
        if (ids.isEmpty()) throw new BusinessException(409, wrongOnly ? "Bạn chưa có câu sai nào ở lựa chọn này. Hãy làm bài mới trước." : "Chưa có câu hỏi phù hợp với lựa chọn này.");

        UUID attemptId = UUID.randomUUID();
        OffsetDateTime deadline = wrongOnly ? null : deadline(exam, sections);
        attempts.insert(new PracticeAttemptRepository.NewAttempt(attemptId, learner, level, MODE, examId, String.join(",", sections), wrongOnly, ids.size(), deadline));
        int position = 0;
        for (UUID id : ids) attempts.insertAnswer(attemptId, id, position++);
        return Map.of("attemptId", attemptId);
    }

    /** Các phần thi hợp lệ đã chọn, bỏ trùng và xếp theo thứ tự trong đề. */
    private static List<String> selectedSections(Object value) {
        var sections = new ArrayList<String>();
        if (value instanceof List<?> list)
            for (Object s : list) {
                String section = String.valueOf(s);
                if (PracticeExcel.SECTION_LABELS.containsKey(section) && !sections.contains(section)) sections.add(section);
            }
        if (sections.isEmpty()) throw new BusinessException(400, "Vui lòng chọn ít nhất một phần thi.");
        sections.sort(Comparator.comparingInt(PracticeExcel.SECTION_ORDER::indexOf));
        return sections;
    }

    private static UUID parseExamId(Object value) {
        try { return UUID.fromString(String.valueOf(value)); }
        catch (IllegalArgumentException exception) { throw new BusinessException(400, "Vui lòng chọn đề."); }
    }

    /** Hạn nộp = bây giờ + tổng số phút các phần đã chọn; đề không đặt phút thì không tính giờ. */
    private static OffsetDateTime deadline(Map<String, Object> exam, List<String> sections) {
        int minutes = 0;
        for (String s : sections) {
            String column = switch (s) { case "VOCAB" -> "minutes_vocab"; case "GRAMMAR_READING" -> "minutes_grammar"; default -> "minutes_listening"; };
            minutes += ((Number) exam.get(column)).intValue();
        }
        return minutes > 0 ? OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(minutes) : null;
    }

    // ------------------------------------------------------------------ làm bài

    @Override
    @Transactional
    public Map<String, Object> attempt(UUID learner, UUID attemptId) {
        var a = owned(learner, attemptId, true);
        // Hết giờ hoặc đề đã bị ẩn khi đang làm: chấm các câu đã chọn và nộp luôn, học viên chỉ còn xem lại kết quả.
        if (a.get("submitted_at") == null && (expired(a) || !examOpen(a))) { grade(attemptId); a = owned(learner, attemptId, false); }
        boolean submitted = a.get("submitted_at") != null;
        var out = summary(a);
        out.put("questions", attemptQuestions(attemptId, submitted));
        out.put("serverTime", OffsetDateTime.now(ZoneOffset.UTC));
        if (a.get("exam_id") != null) {
            var exam = exams.findTitleAndMinutes(a.get("exam_id"));
            if (exam.isPresent()) out.put("minutes", minutesView(exam.get()));
        }
        if (submitted) out.put("sectionScores", sectionScores(attemptId));
        return out;
    }

    /** Câu hỏi của bài làm kèm lựa chọn đã chọn; đã nộp mới trả đáp án và đúng/sai. */
    private List<Map<String, Object>> attemptQuestions(UUID attemptId, boolean submitted) {
        var answers = attempts.findAnswers(attemptId);
        var ids = answers.stream().map(r -> (UUID) r.get("question_id")).toList();
        if (ids.isEmpty()) return List.of();
        var questions = questionMapper.inOrder(ids, questionRows.findByIds(ids), submitted);
        var byId = new HashMap<UUID, Map<String, Object>>(); answers.forEach(r -> byId.put((UUID) r.get("question_id"), r));
        for (var q : questions) {
            var ans = byId.get((UUID) q.get("questionId"));
            q.put("position", ans.get("position")); q.put("chosen", ans.get("chosen")); q.put("flagged", ans.get("flagged"));
            if (submitted) q.put("isCorrect", ans.get("is_correct"));
        }
        return questions;
    }

    @Override
    @Transactional
    public Map<String, Object> answer(UUID learner, UUID attemptId, UUID questionId, Map<String, Object> body) {
        var a = owned(learner, attemptId, true);
        if (a.get("submitted_at") != null) throw new BusinessException(409, "Bài đã nộp, không sửa đáp án được nữa.");
        // Hết giờ: chấm và lưu ngay (không ném lỗi, nếu ném thì transaction bị hủy và mất kết quả chấm), báo trang tải lại bài.
        if (expired(a)) { grade(attemptId); return Map.of("saved", false, "expired", true, "message", "Đã hết giờ làm bài, hệ thống đã tự nộp."); }
        if (!examOpen(a)) { grade(attemptId); return Map.of("saved", false, "expired", true, "message", "Đề này đã bị ẩn nên không làm tiếp được, hệ thống đã nộp các câu bạn đã làm."); }
        Integer chosen = body.get("chosen") instanceof Number n ? n.intValue() : null;
        if (chosen != null && (chosen < 1 || chosen > 4)) throw BusinessException.invalid();
        boolean flagged = Boolean.TRUE.equals(body.get("flagged"));
        int changed = attempts.updateAnswer(attemptId, questionId, chosen, flagged);
        if (changed == 0) throw BusinessException.missing();
        return Map.of("saved", true);
    }

    @Override
    @Transactional
    public Map<String, Object> submit(UUID learner, UUID attemptId) {
        var a = owned(learner, attemptId, true);
        if (a.get("submitted_at") == null) grade(attemptId);
        return attempt(learner, attemptId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> history(UUID learner, int page, int size) {
        if (page < 0 || size < 1 || size > 50) throw BusinessException.invalid();
        var rows = attempts.findHistory(learner, size, page * size);
        return Map.of("items", rows.stream().map(this::summary).toList(), "page", page, "size", size, "totalElements", attempts.countByLearner(learner));
    }

    // ------------------------------------------------------------------ chấm điểm

    private void grade(UUID attemptId) {
        attempts.markCorrectness(attemptId);
        attempts.markSubmitted(attemptId);
    }

    private List<Map<String, Object>> sectionScores(UUID attemptId) {
        return attempts.sectionScores(attemptId).stream().map(r -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("section", r.get("section")); out.put("label", PracticeExcel.SECTION_LABELS.get(r.get("section")));
            out.put("total", r.get("total")); out.put("correct", r.get("correct"));
            return (Map<String, Object>) out;
        }).toList();
    }

    // ------------------------------------------------------------------ tiện ích

    private Map<String, Object> owned(UUID learner, UUID attemptId, boolean lock) {
        return attempts.findById(attemptId, lock).filter(a -> learner.equals(a.get("learner_id")))
                .orElseThrow(() -> new BusinessException(404, "Không tìm thấy bài làm."));
    }

    /** Bài làm theo đề mà đề đã bị ẩn thì không làm tiếp / luyện tiếp được nữa. */
    private boolean examOpen(Map<String, Object> a) {
        if (a.get("exam_id") == null) return true;
        if (a.containsKey("exam_open")) return Boolean.TRUE.equals(a.get("exam_open"));
        return exams.isPublished(a.get("exam_id"));
    }

    private static boolean expired(Map<String, Object> a) {
        Object deadline = a.get("deadline_at");
        if (deadline == null) return false;
        var time = deadline instanceof OffsetDateTime o ? o : ((java.sql.Timestamp) deadline).toInstant().atOffset(ZoneOffset.UTC);
        return OffsetDateTime.now(ZoneOffset.UTC).isAfter(time.plusSeconds(GRACE_SECONDS));
    }

    private Map<String, Object> summary(Map<String, Object> a) {
        var out = new LinkedHashMap<String, Object>();
        out.put("attemptId", a.get("attempt_id")); out.put("level", a.get("level")); out.put("mode", a.get("mode"));
        out.put("modeLabel", "Theo đề"); out.put("wrongOnly", a.get("wrong_only"));
        var sections = Arrays.stream(String.valueOf(a.get("sections")).split(",")).filter(s -> !s.isBlank()).toList();
        out.put("sections", sections); out.put("sectionLabels", sections.stream().map(PracticeExcel.SECTION_LABELS::get).toList());
        out.put("examId", a.get("exam_id"));
        // Danh sách lịch sử đã có sẵn tên đề; trang một bài thì đọc riêng.
        if (a.containsKey("exam_title")) out.put("examTitle", a.get("exam_title"));
        else if (a.get("exam_id") != null) out.put("examTitle", exams.findTitle(a.get("exam_id")));
        out.put("questionCount", a.get("question_count")); out.put("correctCount", a.get("correct_count"));
        out.put("startedAt", a.get("started_at")); out.put("deadlineAt", a.get("deadline_at")); out.put("submittedAt", a.get("submitted_at"));
        out.put("submitted", a.get("submitted_at") != null);
        out.put("examOpen", examOpen(a));
        return out;
    }
}
