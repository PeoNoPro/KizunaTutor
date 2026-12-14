package com.kizuna.features.verification;

import com.kizuna.features.storage.R2FileStore;
import com.kizuna.features.verification.entity.TutorCredential;
import com.kizuna.features.verification.service.VerificationDocumentStorage;
import com.kizuna.features.verification.service.VerificationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class VerificationDocumentStorageTest {

    @TempDir
    Path tempDir;

    private R2FileStore r2;
    private VerificationDocumentStorage storage;

    @BeforeEach
    void setUp() {
        r2 = mock(R2FileStore.class);
        storage = new VerificationDocumentStorage(tempDir.toString(), r2);
    }

    private static byte[] validPdf() {
        return "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] image(String format) throws IOException {
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    private static TutorCredential credential(String key) {
        return TutorCredential.builder().credentialId(UUID.randomUUID()).title("Giấy tờ").storageKey(key).build();
    }

    private void assertInvalid(MockMultipartFile file) {
        VerificationException ex = assertThrows(VerificationException.class, () -> storage.validate(file));
        assertEquals("INVALID_FILE", ex.getCode());
    }

    @Test
    void validatesPdfPngAndJpegWithRandomKeysAndWritesNothingToDisk() throws IOException {
        var pdf = storage.validate(new MockMultipartFile("file", "bang.pdf", "application/pdf", validPdf()));
        var png = storage.validate(new MockMultipartFile("file", "anh.PNG", "image/png", image("png")));
        var jpg = storage.validate(new MockMultipartFile("file", "cccd.jpeg", "image/jpeg", image("jpg")));

        assertTrue(pdf.key().endsWith(".pdf"));
        assertTrue(png.key().endsWith(".png"));
        assertTrue(jpg.key().endsWith(".jpg"));
        assertFalse(pdf.key().contains("bang"));
        assertTrue(VerificationDocumentStorage.isManagedKey(pdf.key()));
        assertArrayEquals(validPdf(), pdf.content());
        assertEquals("application/pdf", storage.contentType(pdf.key()));
        assertEquals("image/jpeg", storage.contentType(jpg.key()));
        try (var files = Files.list(tempDir)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void rejectsFileLargerThanTenMegabytes() {
        byte[] big = new byte[(int) VerificationDocumentStorage.MAX_FILE_SIZE + 1];
        System.arraycopy(validPdf(), 0, big, 0, validPdf().length);
        assertInvalid(new MockMultipartFile("file", "lon.pdf", "application/pdf", big));
    }

    /** PDF hợp lệ có đúng {@code size} byte: phần đầu "%PDF-", phần cuối "%%EOF", ở giữa là khoảng trắng. */
    private static byte[] pdfOfSize(int size) {
        byte[] content = new byte[size];
        java.util.Arrays.fill(content, (byte) ' ');
        byte[] head = "%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII);
        byte[] tail = "\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(head, 0, content, 0, head.length);
        System.arraycopy(tail, 0, content, size - tail.length, tail.length);
        return content;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 0})
    void req02_pdfJustUnderOrExactlyTenMegabytesIsAccepted(int bytesBelowLimit) {
        int size = (int) VerificationDocumentStorage.MAX_FILE_SIZE - bytesBelowLimit;

        var document = storage.validate(new MockMultipartFile("file", "dung-han.pdf", "application/pdf", pdfOfSize(size)));

        assertEquals(size, document.content().length);
        assertTrue(document.key().endsWith(".pdf"));
    }

    @Test
    void req02_pdfOneByteOverTenMegabytesIsRejected() {
        assertInvalid(new MockMultipartFile("file", "qua-han.pdf", "application/pdf",
                pdfOfSize((int) VerificationDocumentStorage.MAX_FILE_SIZE + 1)));
    }

    @Test
    void req02_missingFileIsRejected() {
        assertEquals("INVALID_FILE", assertThrows(VerificationException.class, () -> storage.validate(null)).getCode());
    }

    @Test
    void req02_contentMustMatchExtensionNotJustTheFileName() throws IOException {
        assertInvalid(new MockMultipartFile("file", "anh.jpg", "image/jpeg", image("png")));
        assertInvalid(new MockMultipartFile("file", "anh.png", "image/png", image("jpg")));
        assertInvalid(new MockMultipartFile("file", "anh.pdf", "application/pdf", image("png")));
        assertInvalid(new MockMultipartFile("file", "giay-to.png", "image/png", validPdf()));
    }

    @Test
    void rejectsExecutableRenamedToPdf() {
        byte[] exe = new byte[]{'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0};
        assertInvalid(new MockMultipartFile("file", "virus.pdf", "application/pdf", exe));
    }

    @Test
    void rejectsPdfWithoutEofMarker() {
        byte[] truncated = "%PDF-1.4\n1 0 obj\n<<>>\n".getBytes(StandardCharsets.US_ASCII);
        assertInvalid(new MockMultipartFile("file", "hong.pdf", "application/pdf", truncated));
    }

    @Test
    void saveContentUploadsToR2UnderVerificationPrefix() {
        when(r2.enabled()).thenReturn(true);
        String key = UUID.randomUUID() + ".pdf";

        storage.saveContent(UUID.randomUUID(), key, validPdf());

        verify(r2).put("verification/" + key, validPdf(), "application/pdf");
    }

    @Test
    void saveContentFailsWhenR2IsNotConfigured() {
        when(r2.enabled()).thenReturn(false);

        assertThrows(IllegalStateException.class,
                () -> storage.saveContent(UUID.randomUUID(), UUID.randomUUID() + ".pdf", validPdf()));
        verify(r2, never()).put(any(), any(), any());
    }

    @Test
    void saveContentPropagatesR2UploadError() {
        when(r2.enabled()).thenReturn(true);
        when(r2.put(any(), any(), any())).thenThrow(new IllegalStateException("R2 lỗi"));

        assertThrows(IllegalStateException.class,
                () -> storage.saveContent(UUID.randomUUID(), UUID.randomUUID() + ".png", validPdf()));
    }

    @Test
    void loadReadsFileFromR2() {
        TutorCredential c = credential(UUID.randomUUID() + ".pdf");
        when(r2.read(null, "verification/" + c.getStorageKey())).thenReturn(validPdf());

        assertArrayEquals(validPdf(), storage.load(c).orElseThrow());
    }

    @Test
    void loadFallsBackToLegacyDiskFileWhenR2HasNoFile() throws IOException {
        String key = UUID.randomUUID() + ".pdf";
        Files.write(tempDir.resolve(key), validPdf());
        TutorCredential c = credential(key);
        when(r2.read(any(), any())).thenReturn(null);

        assertArrayEquals(validPdf(), storage.load(c).orElseThrow());
    }

    @Test
    void loadIsEmptyWhenNeitherR2NorDiskHasTheFile() {
        TutorCredential c = credential(UUID.randomUUID() + ".pdf");
        assertTrue(storage.load(c).isEmpty());
    }

    @Test
    void availableIdsWithR2EnabledCountsEveryManagedKey() {
        when(r2.enabled()).thenReturn(true);
        TutorCredential pdf = credential(UUID.randomUUID() + ".pdf");
        TutorCredential png = credential(UUID.randomUUID() + ".png");
        TutorCredential invalid = credential("tai-lieu.docx");

        Set<UUID> available = storage.availableIds(List.of(pdf, png, invalid));

        assertEquals(Set.of(pdf.getCredentialId(), png.getCredentialId()), available);
        verify(r2, never()).read(any(), any());
    }

    @Test
    void availableIdsOfEmptyListIsEmpty() {
        assertTrue(storage.availableIds(List.of()).isEmpty());
    }

    // ===== FE-17 (FR-028): tệp trùng nội dung =====

    private TutorCredential storedLocally(String ext, byte[] content) throws IOException {
        String key = UUID.randomUUID() + "." + ext;
        Files.write(tempDir.resolve(key), content);
        return credential(key);
    }

    @Test
    void findIdenticalReturnsDocumentWithSameBytes() throws IOException {
        byte[] png = image("png");
        TutorCredential other = storedLocally("pdf", validPdf());
        TutorCredential same = storedLocally("png", png);

        assertEquals(same, storage.findIdentical(List.of(other, same), png.clone()).orElseThrow());
    }

    @Test
    void sameSizeButDifferentBytesIsNotDuplicate() throws IOException {
        byte[] a = validPdf();
        byte[] b = a.clone();
        b[10] = (byte) (b[10] + 1);
        TutorCredential stored = storedLocally("pdf", a);

        assertTrue(storage.findIdentical(List.of(stored), b).isEmpty());
    }

    @Test
    void emptyListOrMissingFileIsNotDuplicate() throws IOException {
        byte[] png = image("png");
        assertTrue(storage.findIdentical(List.of(), png).isEmpty());
        assertTrue(storage.findIdentical(List.of(credential(UUID.randomUUID() + ".png")), png).isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void onR2OnlyDocumentsWithSameSizeAreDownloaded() throws IOException {
        byte[] png = image("png");
        TutorCredential bigger = credential(UUID.randomUUID() + ".pdf");
        TutorCredential same = credential(UUID.randomUUID() + ".png");
        S3Client s3 = mock(S3Client.class);
        ObjectProvider<S3Client> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(s3);
        ReflectionTestUtils.setField(storage, "s3Provider", provider);
        ReflectionTestUtils.setField(storage, "bucket", "kizuna");
        when(r2.enabled()).thenReturn(true);
        when(s3.headObject(any(HeadObjectRequest.class))).thenAnswer(inv -> {
            String key = ((HeadObjectRequest) inv.getArgument(0)).key();
            long length = key.endsWith(same.getStorageKey()) ? png.length : png.length + 500;
            return HeadObjectResponse.builder().contentLength(length).build();
        });
        when(r2.read(isNull(), eq("verification/" + same.getStorageKey()))).thenReturn(png.clone());

        assertEquals(same, storage.findIdentical(List.of(bigger, same), png).orElseThrow());
        // Tệp khác dung lượng không bị tải về (chỉ đọc dung lượng bằng HEAD)
        verify(r2, never()).read(any(), eq("verification/" + bigger.getStorageKey()));
    }
}
