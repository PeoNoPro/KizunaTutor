package com.kizuna.features.ticket.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.ticket.service.TicketAttachmentValidator;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit test FE-10: Kiểm tra tệp đính kèm - TicketAttachmentValidator.validate(files).
 * Dùng khi gửi yêu cầu và khi trao đổi. Quy tắc: tối đa 5 tệp; mỗi tệp 1 byte – 10 MB; chỉ JPG, PNG, PDF;
 * đuôi tệp khớp loại tệp; ảnh tối đa 20 triệu điểm ảnh; PDF tối đa 100 trang, không mã hóa.
 * Việc đọc nội dung tệp chạy trong tiến trình riêng của Windows nên test này cần chạy trên Windows.
 */
class TicketAttachmentTest {
    private static final String TOO_MANY = "Mỗi lần gửi chỉ được đính kèm tối đa 5 tệp.";
    private static final String SIZE = "Mỗi tệp phải có dung lượng từ 1 byte đến 10 MB.";
    private static final String TYPE = "Chỉ hỗ trợ tệp JPG, PNG và PDF.";
    private static final String MISMATCH = "Định dạng tệp không khớp. Vui lòng chọn lại tệp gốc.";
    private static final String UNVERIFIED = "Không xác minh được tệp hoặc tệp vượt giới hạn xử lý. Vui lòng chọn ảnh hay PDF hợp lệ, không mã hóa.";

    private final TicketAttachmentValidator validator = new TicketAttachmentValidator();

    // ---------- Dữ liệu mẫu ----------

    private static byte[] image(int width, int height, String format) throws Exception {
        var out = new ByteArrayOutputStream();
        var bitmap = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        ImageIO.write(bitmap, format, out);
        bitmap.flush();
        return out.toByteArray();
    }

    private static byte[] pdf(int pages) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var doc = new PDDocument()) { for (int i = 0; i < pages; i++) doc.addPage(new PDPage()); doc.save(out); }
        return out.toByteArray();
    }

    private static MockMultipartFile file(String name, String type, byte[] bytes) { return new MockMultipartFile("files", name, type, bytes); }

    private void rejected(String message, List<MultipartFile> files) {
        var error = assertThrows(BusinessException.class, () -> validator.validate(files));
        assertEquals(400, error.status());
        assertEquals(message, error.getMessage());
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Không đính kèm tệp nào -> trả danh sách rỗng")
    void utcid01_noFiles() {
        assertTrue(validator.validate(List.of()).isEmpty());
        assertTrue(validator.validate(null).isEmpty());
    }

    @Test @DisplayName("UTCID02: 1 ảnh PNG và 1 PDF hợp lệ -> nhận cả 2, tên tệp bỏ phần đường dẫn, giữ nguyên nội dung")
    void utcid02_pngAndPdf() throws Exception {
        byte[] png = image(24, 24, "png");
        var accepted = validator.validate(List.of(file("../../ảnh.png", "image/png", png), file("hướng dẫn.pdf", "application/pdf", pdf(1))));
        assertEquals(2, accepted.size());
        assertEquals("ảnh.png", accepted.get(0).name());
        assertEquals("image/png", accepted.get(0).mime());
        assertArrayEquals(png, accepted.get(0).bytes());
        assertEquals("hướng dẫn.pdf", accepted.get(1).name());
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID03: 6 tệp (vượt biên số lượng) -> 400 'Mỗi lần gửi chỉ được đính kèm tối đa 5 tệp.'")
    void utcid03_sixFiles() {
        rejected(TOO_MANY, Collections.nCopies(6, file("a.png", "image/png", new byte[]{1})));
    }

    @Test @DisplayName("UTCID04: Tệp 10.000.001 byte (vượt biên dung lượng) -> 400")
    void utcid04_overTenMegabytes() {
        rejected(SIZE, List.of(file("a.png", "image/png", new byte[10_000_001])));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID05: Tệp không phải JPG/PNG/PDF (.docx) -> 400 'Chỉ hỗ trợ tệp JPG, PNG và PDF.'")
    void utcid05_unsupportedType() {
        rejected(TYPE, List.of(file("bao-cao.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", new byte[]{1})));
    }

    @Test @DisplayName("UTCID06: Đuôi .png nhưng khai báo là PDF (đổi đuôi tệp) -> 400 'Định dạng tệp không khớp…'")
    void utcid06_extensionMismatch() {
        rejected(MISMATCH, List.of(file("a.png", "application/pdf", new byte[]{1})));
    }

    @Test @DisplayName("UTCID07: PDF có đặt mật khẩu -> 400")
    void utcid07_encryptedPdf() throws Exception {
        var out = new ByteArrayOutputStream();
        try (var doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.protect(new StandardProtectionPolicy("owner-test", "reader-test", new AccessPermission()));
            doc.save(out);
        }
        rejected(UNVERIFIED, List.of(file("a.pdf", "application/pdf", out.toByteArray())));
    }

    @Test @DisplayName("UTCID08: Bộ kiểm tra tệp không chạy được -> 400 (từ chối chứ không cho qua), xóa sạch tệp tạm")
    void utcid08_checkerUnavailableFailsClosed() throws Exception {
        byte[] png = image(8, 8, "png");
        var setting = TicketAttachmentValidator.class.getDeclaredField("configuredClasspath");
        setting.setAccessible(true);
        setting.set(validator, "missing-worker-classpath");
        Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
        Set<Path> before;
        try (var files = Files.list(tmp)) { before = files.filter(p -> p.getFileName().toString().startsWith("kzt-ticket-")).collect(Collectors.toSet()); }

        rejected(UNVERIFIED, List.of(file("valid.png", "image/png", png)));

        try (var files = Files.list(tmp)) { assertTrue(files.filter(p -> p.getFileName().toString().startsWith("kzt-ticket-")).allMatch(before::contains)); }
    }
}
