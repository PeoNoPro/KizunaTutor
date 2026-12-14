package com.kizuna.features.progress;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.ExerciseDtos.AudioInfo;
import com.kizuna.features.progress.dto.ExerciseDtos.AudioUrl;
import com.kizuna.features.progress.entity.ExerciseAudio;
import com.kizuna.features.progress.entity.OnlineExercise;
import com.kizuna.features.progress.repository.ExerciseAudioRepository;
import com.kizuna.features.progress.repository.OnlineExerciseRepository;
import com.kizuna.features.progress.service.ExerciseListenService;
import com.kizuna.features.progress.service.impl.ExerciseAudioServiceImpl;
import com.kizuna.features.storage.R2StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.progress.ProgressTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** File nghe của câu hỏi bài làm trực tiếp lưu trên Cloudflare R2 (R2 giả lập): tải lên, quyền nghe, dọn file cũ. */
@SuppressWarnings("unchecked")
class ExerciseAudioServiceImplTest {

    private static final byte[] MP3 = {0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01};

    private ClassroomService classrooms;
    private ExerciseAudioRepository audios;
    private OnlineExerciseRepository exercises;
    private R2StorageService r2;
    private S3Client s3;
    private ObjectProvider<R2StorageService> r2Provider;
    private ObjectProvider<S3Client> s3Provider;
    private ExerciseAudioServiceImpl service;
    private LearningSpace space;
    private CurrentActor tutorActor;
    private CurrentActor learnerActor;

    @BeforeEach
    void setUp() {
        classrooms = mock(ClassroomService.class);
        audios = mock(ExerciseAudioRepository.class);
        exercises = mock(OnlineExerciseRepository.class);
        r2 = mock(R2StorageService.class);
        s3 = mock(S3Client.class);
        r2Provider = mock(ObjectProvider.class);
        s3Provider = mock(ObjectProvider.class);
        when(r2Provider.getIfAvailable()).thenReturn(r2);
        when(s3Provider.getIfAvailable()).thenReturn(s3);
        when(audios.save(any(ExerciseAudio.class))).thenAnswer(inv -> inv.getArgument(0));
        service = new ExerciseAudioServiceImpl(classrooms, audios, exercises, r2Provider, s3Provider,
                "kizunatutor-storage", 900, CLOCK);
        Tutor tutor = tutor();
        Learner learner = learner();
        space = space(tutor, learner);
        tutorActor = asTutor(tutor);
        learnerActor = asLearner(learner);
        when(classrooms.loadManageableSpace(eq(tutorActor), eq(space.getSpaceId()))).thenReturn(space);
        when(classrooms.loadAccessibleSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .extracting(e -> ((ClassroomException) e).getStatus()).isEqualTo(status);
    }

    private MockMultipartFile mp3(String name) {
        return new MockMultipartFile("file", name, "audio/mpeg", MP3);
    }

    private ExerciseAudio stored(UUID exerciseId) {
        return ExerciseAudio.builder().audioId(UUID.randomUUID()).spaceId(space.getSpaceId()).exerciseId(exerciseId)
                .fileName("nghe.mp3").fileSize((long) MP3.length).contentType("audio/mpeg")
                .storageKey("audio/" + UUID.randomUUID() + ".mp3").build();
    }

    @Test
    void fileThatIsNotReallyAudioIsRejectedBeforeUploading() {
        MockMultipartFile fake = new MockMultipartFile("file", "bai.mp3", "audio/mpeg", "<html>not audio</html>".getBytes());
        assertThatThrownBy(() -> service.upload(tutorActor, space.getSpaceId(), fake))
                .isInstanceOfSatisfying(ClassroomException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getFieldErrors()).containsKey("file");
                });
        verify(r2, never()).uploadAudio(any());
        verify(audios, never()).save(any());
    }

}
