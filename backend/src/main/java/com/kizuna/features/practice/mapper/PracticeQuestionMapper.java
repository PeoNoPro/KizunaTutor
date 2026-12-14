package com.kizuna.features.practice.mapper;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.features.practice.util.PracticeExcel;
import com.kizuna.features.practice.util.PracticeMediaTokens;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Chuyển dòng câu hỏi (kèm mondai, đoạn văn/ảnh nhóm và đoạn âm thanh) thành dữ liệu trả về — dùng chung cho trang
 * xem trước của học vụ và bài làm của học viên. {@code answers=false} thì không trả đáp án, giải thích hay lời thoại.
 */
@Component
@RequiredArgsConstructor
public class PracticeQuestionMapper {
    private final ObjectMapper json;
    private final PracticeMediaTokens tokens;

    /** Toàn bộ đề gom theo mondai, giữ thứ tự dòng truyền vào. */
    public List<Map<String, Object>> byMondai(List<Map<String, Object>> rows, boolean answers) {
        var mondai = new LinkedHashMap<UUID, Map<String, Object>>();
        for (var r : rows) {
            var m = mondai.computeIfAbsent((UUID) r.get("mondai_id"), id -> mondaiView(id, r));
            @SuppressWarnings("unchecked") var list = (List<Map<String, Object>>) m.get("questions");
            list.add(view(r, answers));
        }
        return List.copyOf(mondai.values());
    }

    /** Các câu theo đúng thứ tự mã truyền vào. */
    public List<Map<String, Object>> inOrder(List<UUID> ids, List<Map<String, Object>> rows, boolean answers) {
        var byId = new HashMap<UUID, Map<String, Object>>();
        for (var r : rows) byId.put((UUID) r.get("question_id"), view(r, answers));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    private static Map<String, Object> mondaiView(UUID id, Map<String, Object> r) {
        var out = new LinkedHashMap<String, Object>();
        out.put("mondaiId", id); out.put("section", r.get("section")); out.put("sectionLabel", PracticeExcel.SECTION_LABELS.get(r.get("section")));
        out.put("number", r.get("mondai_number")); out.put("instruction", r.get("instruction")); out.put("questions", new ArrayList<Map<String, Object>>());
        return out;
    }

    private Map<String, Object> view(Map<String, Object> r, boolean answers) {
        var q = new LinkedHashMap<String, Object>();
        q.put("questionId", r.get("question_id")); q.put("examId", r.get("exam_id")); q.put("examTitle", r.get("exam_title"));
        q.put("section", r.get("section")); q.put("sectionLabel", PracticeExcel.SECTION_LABELS.get(r.get("section")));
        q.put("mondaiId", r.get("mondai_id")); q.put("mondaiNumber", r.get("mondai_number")); q.put("instruction", r.get("instruction"));
        q.put("groupId", r.get("group_id")); q.put("passage", r.get("passage")); q.put("groupImageUrl", tokens.path((UUID) r.get("group_image")));
        q.put("number", r.get("number")); q.put("stem", r.get("stem")); q.put("options", options(r.get("options")));
        q.put("imageUrl", tokens.path((UUID) r.get("image_file_id")));
        if ("LISTENING".equals(r.get("section")) && r.get("audio_file_id") != null) {
            var audio = new LinkedHashMap<String, Object>();
            audio.put("url", tokens.path((UUID) r.get("audio_file_id")));
            q.put("audio", audio);
        }
        if (answers) { q.put("correct", r.get("correct")); q.put("explanation", r.get("explanation")); q.put("script", r.get("script")); }
        return q;
    }

    private List<String> options(Object value) {
        try { return json.readValue(String.valueOf(value), new TypeReference<List<String>>() {}); }
        catch (Exception exception) { return List.of(); }
    }
}
