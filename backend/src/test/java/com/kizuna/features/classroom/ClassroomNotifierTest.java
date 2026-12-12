package com.kizuna.features.classroom;

import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.service.ClassroomNotifier;
import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.payment.entity.TutorMembershipStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.kizuna.features.classroom.ClassroomTestData.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Nội dung và người nhận các thông báo lớp học: đổi tên lớp, đổi tệp tài liệu, lớp kết thúc. */
class ClassroomNotifierTest {

    private final NotificationEvents events = mock(NotificationEvents.class);
    private final ClassroomNotifier notifier = new ClassroomNotifier(events);
    private final LearningSpace space = space(tutor(TutorMembershipStatus.PREMIUM), learner(), LearningSpaceStatus.ACTIVE);

    private UUID learnerUser() { return space.getLearner().getUser().getUserId(); }

    private UUID tutorUser() { return space.getTutor().getUser().getUserId(); }

    @Test
    void classCompletedTellsLearnerAndTutorSeparately() {
        notifier.classCompleted(space, 24);

        String key = "classroom:" + space.getSpaceId() + ":completed";
        verify(events).publish(eq(key + ":learner"), eq("CONNECTION"), eq("Khóa học đã kết thúc"),
                argThat((String c) -> c.contains("24/24 buổi") && c.contains("vẫn nộp được đến hết hạn")),
                eq("/learner/my-courses"), eq(List.of(learnerUser())));
        verify(events).publish(eq(key + ":tutor"), eq("CONNECTION"), eq("Khóa học đã kết thúc"),
                argThat((String c) -> c.contains("24/24 buổi") && c.contains("vẫn chấm được")),
                eq("/tutor/classrooms"), eq(List.of(tutorUser())));
    }

    @Test
    void renameMentionsOldAndNewTitle() {
        notifier.classRenamed(space, "Lớp N4", "Lớp N3 buổi tối");

        verify(events).publish(startsWith("classroom:" + space.getSpaceId() + ":renamed:"), eq("CONNECTION"),
                eq("Lớp học được đổi tên"), argThat((String c) -> c.contains("\"Lớp N4\"") && c.contains("\"Lớp N3 buổi tối\"")),
                eq("/learner/my-courses"), eq(List.of(learnerUser())));
    }

    @Test
    void materialFileChangeUsesFileStateInKeySoEachChangeIsNotifiedOnce() {
        UUID materialId = UUID.randomUUID();
        notifier.materialFilesChanged(space, materialId, "Ngữ pháp", "abc");
        notifier.materialFilesChanged(space, materialId, "Ngữ pháp", "def");

        verify(events).publish(eq("classroom:" + space.getSpaceId() + ":material:" + materialId + ":files:abc"),
                eq("CONNECTION"), eq("Tài liệu học tập được cập nhật"), contains("\"Ngữ pháp\""), any(), any());
        verify(events).publish(endsWith(":files:def"), any(), any(), any(), any(), any());
    }
}
