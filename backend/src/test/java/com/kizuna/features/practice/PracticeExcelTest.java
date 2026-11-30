package com.kizuna.features.practice;

import com.kizuna.features.practice.service.PracticeExcel;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class PracticeExcelTest {

    @Test
    void templateReadsBackWithSectionsGroupsAndImages() {
        var exam = PracticeExcel.read(new ByteArrayInputStream(PracticeExcel.template()));
        assertEquals("N5", exam.level());
        assertEquals("2024-07-01", exam.examMonth().toString());
        assertEquals(3, exam.questionCount());
        assertEquals(java.util.List.of("VOCAB", "GRAMMAR_READING", "LISTENING"), exam.mondai().stream().map(PracticeExcel.Mondai::section).toList());
        assertEquals("D1", exam.mondai().get(1).groups().get(0).code());
        assertTrue(exam.imageNames().isEmpty(), "tệp mẫu tải về nhập được ngay, không cần ảnh");
        assertEquals(20, exam.minutesVocab());
    }

    @Test
    void reportsEveryBadRowWithoutSaving() throws Exception {
        byte[] bytes;
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(PracticeExcel.template())); var out = new ByteArrayOutputStream()) {
            Row row = book.getSheet("CauHoi").getRow(1);
            row.getCell(12).setCellValue("5");                 // đáp án ngoài số lựa chọn
            row.getCell(7).setCellValue("{来月|らいげつ を");     // furigana thiếu }
            book.getSheet("CauHoi").getRow(2).getCell(0).setCellValue("Kanji"); // phần thi sai
            book.write(out); bytes = out.toByteArray();
        }
        var error = assertThrows(PracticeExcel.InvalidFile.class, () -> PracticeExcel.read(new ByteArrayInputStream(bytes)));
        assertTrue(error.problems.stream().anyMatch(p -> p.row() == 2 && p.message().contains("Đáp án")));
        assertTrue(error.problems.stream().anyMatch(p -> p.row() == 2 && p.message().contains("furigana")));
        assertTrue(error.problems.stream().anyMatch(p -> p.row() == 3 && p.message().contains("Phần thi")));
    }

    @Test
    void imageCellsReadTheLinkTextOrTheHyperlinkAddress() throws Exception {
        byte[] bytes;
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(PracticeExcel.template())); var out = new ByteArrayOutputStream()) {
            var sheet = book.getSheet("CauHoi");
            sheet.getRow(1).getCell(15).setCellValue("https://example.com/cau-1.png");
            var cell = sheet.getRow(3).getCell(15);
            cell.setCellValue("Ảnh câu nghe");
            var hyperlink = book.getCreationHelper().createHyperlink(org.apache.poi.common.usermodel.HyperlinkType.URL);
            hyperlink.setAddress("https://example.com/nghe.jpg");
            cell.setHyperlink(hyperlink);
            book.write(out); bytes = out.toByteArray();
        }
        var exam = PracticeExcel.read(new ByteArrayInputStream(bytes));
        assertEquals(java.util.Set.of("https://example.com/cau-1.png", "https://example.com/nghe.jpg"), exam.imageNames());
    }

    /** Dán một ảnh nổi có góc trên trái ở ô (row, column) của sheet CauHoi. */
    private static void paste(XSSFWorkbook book, int row, int column, byte[] data) {
        var sheet = book.getSheet("CauHoi");
        var drawing = sheet.getDrawingPatriarch() != null ? sheet.getDrawingPatriarch() : sheet.createDrawingPatriarch();
        var anchor = book.getCreationHelper().createClientAnchor();
        anchor.setRow1(row); anchor.setCol1(column); anchor.setRow2(row + 3); anchor.setCol2(column + 2);
        drawing.createPicture(anchor, book.addPicture(data, org.apache.poi.ss.usermodel.Workbook.PICTURE_TYPE_PNG));
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    private static byte[] templateWith(java.util.function.Consumer<XSSFWorkbook> change) throws Exception {
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(PracticeExcel.template())); var out = new ByteArrayOutputStream()) {
            change.accept(book);
            book.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void picturesPastedIntoImageColumnsAreRead() throws Exception {
        byte[] bytes = templateWith(book -> { paste(book, 1, 15, PNG); paste(book, 2, 5, PNG); });
        var exam = PracticeExcel.read(new ByteArrayInputStream(bytes));
        assertEquals(java.util.Set.of("embedded:P2", "embedded:F3"), exam.imageNames());
        assertEquals("embedded:F3", exam.mondai().get(1).groups().get(0).imageName());
        assertArrayEquals(PNG, exam.embedded().get("embedded:P2").bytes());
    }

    @Test
    void misplacedOrConflictingPicturesAreReportedByRow() throws Exception {
        byte[] bytes = templateWith(book -> {
            paste(book, 1, 7, PNG);                                                    // sai cột
            paste(book, 2, 15, PNG); paste(book, 2, 15, PNG);                          // hai ảnh một ô
            paste(book, 3, 15, "khong phai anh".getBytes());                           // không phải ảnh
            paste(book, 6, 15, PNG);                                                   // dòng chỉ có ảnh
        });
        var problems = assertThrows(PracticeExcel.InvalidFile.class, () -> PracticeExcel.read(new ByteArrayInputStream(bytes))).problems;
        for (int row : new int[]{2, 3, 4, 7}) assertTrue(problems.stream().anyMatch(p -> p.row() == row), "dòng " + row);
        assertTrue(problems.stream().anyMatch(p -> p.message().contains("H2")));
    }

    @Test
    void markupRules() {
        assertNull(PracticeExcel.markup("いえの {前|まえ}で __工事__を"));
        assertNotNull(PracticeExcel.markup("{前まえ}"));
        assertNotNull(PracticeExcel.markup("__工事"));
        assertNotNull(PracticeExcel.markup("前|まえ}"));
    }
}
