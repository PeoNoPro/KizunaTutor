package com.kizuna.features.progress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Tutor;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.entity.ExerciseQuestionType;
import com.kizuna.features.progress.service.impl.ExerciseImportServiceImpl;
import com.kizuna.features.progress.service.ExerciseImportService.ImportPreview;
import com.kizuna.features.progress.service.ExerciseImportService.ImportRow;
import com.kizuna.features.progress.util.ExerciseQuestionEngine;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static com.kizuna.features.progress.ProgressTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Nhập câu hỏi từ Excel: đọc đủ 8 dạng câu, báo lỗi đúng dòng, file mẫu đọc lại được. */
class ExerciseImportServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private ExerciseImportServiceImpl service;
    private LearningSpace space;
    private CurrentActor tutorActor;
    private CurrentActor learnerActor;

    @BeforeEach
    void setUp() {
        ClassroomService classrooms = mock(ClassroomService.class);
        service = new ExerciseImportServiceImpl(classrooms, new ExerciseQuestionEngine(mapper), mapper);
        Tutor tutor = tutor();
        space = space(tutor, learner());
        tutorActor = asTutor(tutor);
        learnerActor = asLearner(space.getLearner());
        when(classrooms.loadManageableSpace(eq(tutorActor), eq(space.getSpaceId()))).thenReturn(space);
        when(classrooms.loadAccessibleSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
    }

    private MockMultipartFile xlsx(String[][] rows) throws Exception {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("CauHoi");
            sheet.createRow(0).createCell(0).setCellValue("Loại câu");
            for (int i = 0; i < rows.length; i++) {
                Row row = sheet.createRow(i + 1);
                for (int j = 0; j < rows[i].length; j++) row.createCell(j).setCellValue(rows[i][j]);
            }
            book.write(out);
            return new MockMultipartFile("file", "cau-hoi.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        }
    }

    @Test
    void badRowsAreReportedWithRowNumberAndValidRowsStillCount() throws Exception {
        ImportPreview p = service.preview(tutorActor, space.getSpaceId(), xlsx(new String[][]{
                {"Trắc nghiệm 1 đáp án", "Câu 1", "a | b", "c", "2"},
                {"Trac nghiem", "Câu 2", "a | b", "a", "2"},
                {"Điền khuyết", "Không có chỗ trống", "", "x", "1"},
                {"Đúng / Sai", "Câu 4", "", "Có lẽ", "1"},
                {"Nối cột", "Câu 5", "chó - dog | mèo - cat", "", "1"},
                {"Tự luận", "Câu 6", "", "", "abc"},
                {"Đúng / Sai", "Câu 7", "", "Sai", "1"}
        }));

        assertThat(p.total()).isEqualTo(7);
        assertThat(p.valid()).isEqualTo(1);
        assertThat(p.invalid()).isEqualTo(6);
        assertThat(p.rows().get(0).error()).startsWith("Dòng 2:").contains("không có trong lựa chọn");
        assertThat(p.rows().get(1).error()).startsWith("Dòng 3:").contains("loại câu");
        assertThat(p.rows().get(2).error()).startsWith("Dòng 4:").contains("chỗ trống");
        assertThat(p.rows().get(3).error()).contains("Đúng\" hoặc \"Sai");
        assertThat(p.rows().get(4).error()).contains("vế trái = vế phải");
        assertThat(p.rows().get(5).error()).contains("không phải là số");
        assertThat(p.rows().get(6).ok()).isTrue();
    }

}
