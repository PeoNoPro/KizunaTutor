package com.kizuna.features.progress.service.impl;

import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.AssignmentSummaryResponse;
import com.kizuna.features.progress.dto.ExerciseDtos.ExerciseSummary;
import com.kizuna.features.progress.dto.HomeworkClassResponse;
import com.kizuna.features.progress.service.AssignmentService;
import com.kizuna.features.progress.service.HomeworkOverviewService;
import com.kizuna.features.progress.service.OnlineExerciseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bài tập của mọi lớp đã mở trong MỘT lần gọi. Lấy dữ liệu của mọi lớp cùng một lượt (AssignmentService.listForSpaces /
 * OnlineExerciseService.listForSpaces: mỗi loại dữ liệu một truy vấn cho tất cả các lớp), không chạy lần lượt từng lớp.
 * Cùng hàm tóm tắt với API theo lớp nên quyền và cách lọc giống hệt. Một phần lỗi (bài nộp tệp hoặc đề online)
 * chỉ đánh dấu error cho các lớp, phần còn lại vẫn trả về.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HomeworkOverviewServiceImpl implements HomeworkOverviewService {

    static final String CLASS_LOAD_ERROR = "Không tải được bài tập của lớp này. Vui lòng thử lại.";

    private final ClassroomService classroomService;
    private final AssignmentService assignmentService;
    private final OnlineExerciseService exerciseService;

    @Override
    public List<HomeworkClassResponse> listAll(CurrentActor actor) {
        List<LearningSpace> spaces = classroomService.openedSpaces(actor);
        if (spaces.isEmpty()) return List.of();
        String error = null;
        Map<UUID, List<AssignmentSummaryResponse>> files = Map.of();
        Map<UUID, List<ExerciseSummary>> online = Map.of();
        try {
            files = assignmentService.listForSpaces(actor, spaces);
        } catch (RuntimeException e) {
            log.warn("Không tải được bài nộp tệp của các lớp", e);
            error = CLASS_LOAD_ERROR;
        }
        try {
            online = exerciseService.listForSpaces(actor, spaces);
        } catch (RuntimeException e) {
            log.warn("Không tải được đề làm trực tiếp của các lớp", e);
            error = CLASS_LOAD_ERROR;
        }
        List<HomeworkClassResponse> result = new java.util.ArrayList<>();
        for (LearningSpace space : spaces) {
            UUID id = space.getSpaceId();
            result.add(new HomeworkClassResponse(id, files.getOrDefault(id, List.of()), online.getOrDefault(id, List.of()), error));
        }
        return result;
    }
}
