package com.kizuna.features.progress;

import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.AssignmentSummaryResponse;
import com.kizuna.features.progress.dto.HomeworkClassResponse;
import com.kizuna.features.progress.service.AssignmentService;
import com.kizuna.features.progress.service.OnlineExerciseService;
import com.kizuna.features.progress.service.impl.HomeworkOverviewServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.kizuna.features.progress.ProgressTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** GET /api/classrooms/homework: bài tập của mọi lớp đã mở trong một lần gọi, lấy cùng một lượt cho mọi lớp. */
class HomeworkOverviewServiceImplTest {

    private ClassroomService classrooms;
    private AssignmentService assignments;
    private OnlineExerciseService exercises;
    private HomeworkOverviewServiceImpl service;
    private CurrentActor tutorActor;
    private LearningSpace first;
    private LearningSpace second;

    @BeforeEach
    void setUp() {
        classrooms = mock(ClassroomService.class);
        assignments = mock(AssignmentService.class);
        exercises = mock(OnlineExerciseService.class);
        service = new HomeworkOverviewServiceImpl(classrooms, assignments, exercises);
        var tutor = tutor();
        tutorActor = asTutor(tutor);
        first = space(tutor, learner());
        second = space(tutor, learner());
    }

    @Test
    void loadsEveryClassInOneBatchAndKeepsClassOrder() {
        AssignmentSummaryResponse a = mock(AssignmentSummaryResponse.class);
        when(classrooms.openedSpaces(tutorActor)).thenReturn(List.of(first, second));
        when(assignments.listForSpaces(tutorActor, List.of(first, second))).thenReturn(Map.of(first.getSpaceId(), List.of(a)));
        when(exercises.listForSpaces(tutorActor, List.of(first, second))).thenReturn(Map.of());

        List<HomeworkClassResponse> result = service.listAll(tutorActor);

        assertThat(result).extracting(HomeworkClassResponse::spaceId).containsExactly(first.getSpaceId(), second.getSpaceId());
        assertThat(result.get(0).assignments()).containsExactly(a);
        assertThat(result.get(1).assignments()).isEmpty();
        assertThat(result).allSatisfy(r -> assertThat(r.error()).isNull());
        // Một lượt cho mọi lớp, không gọi API theo từng lớp
        verify(assignments, times(1)).listForSpaces(any(), any());
        verify(exercises, times(1)).listForSpaces(any(), any());
        verify(assignments, never()).list(any(), any());
        verify(exercises, never()).list(any(), any());
    }

    @Test
    void failurePartIsFlaggedOtherPartStillReturned() {
        AssignmentSummaryResponse a = mock(AssignmentSummaryResponse.class);
        when(classrooms.openedSpaces(tutorActor)).thenReturn(List.of(first));
        when(assignments.listForSpaces(any(), any())).thenReturn(Map.of(first.getSpaceId(), List.of(a)));
        when(exercises.listForSpaces(any(), any())).thenThrow(new IllegalStateException("db"));

        HomeworkClassResponse r = service.listAll(tutorActor).get(0);

        assertThat(r.assignments()).containsExactly(a);
        assertThat(r.exercises()).isEmpty();
        // Lỗi không lường trước: không lộ chi tiết, báo câu chung
        assertThat(r.error()).startsWith("Không tải được bài tập của lớp này");
    }

    @Test
    void noOpenedClassReturnsEmptyList() {
        when(classrooms.openedSpaces(tutorActor)).thenReturn(List.of());
        assertThat(service.listAll(tutorActor)).isEmpty();
        verifyNoInteractions(assignments, exercises);
    }
}
