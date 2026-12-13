package com.kizuna.features.verification;

import com.kizuna.features.storage.R2FileStore;
import com.kizuna.features.verification.entity.TutorCredential;
import com.kizuna.features.verification.service.VerificationDocumentStorage;
import com.kizuna.features.verification.service.VerificationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của VerificationDocumentStorage (lưu giấy tờ xác minh trên R2). */
class VerificationDocumentStorageUnitTest {

    static final int MAX = (int) VerificationDocumentStorage.MAX_FILE_SIZE;

    @TempDir
    Path tempDir;
    R2FileStore r2;
    VerificationDocumentStorage storage;

    @BeforeEach
    void setUp() {
        r2 = mock(R2FileStore.class);
        storage = new VerificationDocumentStorage(tempDir.toString(), r2);
    }

    static byte[] pdf() {
        return "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
    }

    static byte[] pdfOfSize(int size) {
        byte[] c = new byte[size];
        Arrays.fill(c, (byte) ' ');
        byte[] head = "%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII);
        byte[] tail = "\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(head, 0, c, 0, head.length);
        System.arraycopy(tail, 0, c, size - tail.length, tail.length);
        return c;
    }

    static byte[] image(String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }

    static TutorCredential credential(String key) {
        return TutorCredential.builder().credentialId(UUID.randomUUID()).title("Giấy tờ").storageKey(key).build();
    }

    TutorCredential onDisk(String ext, byte[] content) throws IOException {
        String key = UUID.randomUUID() + "." + ext;
        Files.write(tempDir.resolve(key), content);
        return credential(key);
    }

    void invalid(MockMultipartFile file) {
        assertEquals("INVALID_FILE", assertThrows(VerificationException.class, () -> storage.validate(file)).getCode());
    }

    @Nested
    class Validate {

        @Test
        void pdfAccepted() throws IOException {
            var d = storage.validate(new MockMultipartFile("file", "bang.pdf", "application/pdf", pdf()));
            assertTrue(VerificationDocumentStorage.isManagedKey(d.key()));
            assertFalse(d.key().contains("bang"));
            try (var files = Files.list(tempDir)) {
                assertEquals(0, files.count());
            }
        }

        @Test
        void imagesAccepted() throws IOException {
            assertTrue(storage.validate(new MockMultipartFile("file", "anh.PNG", "image/png", image("png"))).key().endsWith(".png"));
            assertTrue(storage.validate(new MockMultipartFile("file", "cccd.jpeg", "image/jpeg", image("jpg"))).key().endsWith(".jpg"));
        }

        @Test
        void exactlyTenMb() {
            assertEquals(MAX, storage.validate(new MockMultipartFile("file", "a.pdf", "application/pdf", pdfOfSize(MAX))).content().length);
        }

        @Test
        void overTenMb() {
            invalid(new MockMultipartFile("file", "a.pdf", "application/pdf", pdfOfSize(MAX + 1)));
        }

        @Test
        void missingFile() {
            assertEquals("INVALID_FILE", assertThrows(VerificationException.class, () -> storage.validate(null)).getCode());
        }

        @Test
        void contentMismatch() throws IOException {
            invalid(new MockMultipartFile("file", "anh.jpg", "image/jpeg", image("png")));
            invalid(new MockMultipartFile("file", "virus.pdf", "application/pdf", new byte[]{'M', 'Z', (byte) 0x90, 0, 3, 0}));
        }

        @Test
        void unsupportedOrBroken() {
            invalid(new MockMultipartFile("file", "cv.docx", "application/msword", pdf()));
            invalid(new MockMultipartFile("file", "hong.pdf", "application/pdf", "%PDF-1.4\n1 0 obj\n".getBytes(StandardCharsets.US_ASCII)));
        }
    }

    @Nested
    class FindIdentical {

        @Test
        void sameBytesFound() throws IOException {
            byte[] png = image("png");
            TutorCredential other = onDisk("pdf", pdf());
            TutorCredential same = onDisk("png", png);
            assertEquals(same, storage.findIdentical(List.of(other, same), png.clone()).orElseThrow());
        }

        @Test
        void oneByteDifferent() throws IOException {
            byte[] a = pdf();
            byte[] b = a.clone();
            b[10]++;
            assertTrue(storage.findIdentical(List.of(onDisk("pdf", a)), b).isEmpty());
        }

        @Test
        void emptyList() throws IOException {
            assertTrue(storage.findIdentical(List.of(), image("png")).isEmpty());
        }

        @Test
        void emptyContent() throws IOException {
            assertTrue(storage.findIdentical(List.of(onDisk("pdf", pdf())), new byte[0]).isEmpty());
        }

        @Test
        void missingFile() throws IOException {
            assertTrue(storage.findIdentical(List.of(credential(UUID.randomUUID() + ".png")), image("png")).isEmpty());
        }

        @Test
        @SuppressWarnings("unchecked")
        void onlySameSizeDownloaded() throws IOException {
            byte[] png = image("png");
            TutorCredential bigger = credential(UUID.randomUUID() + ".pdf");
            TutorCredential same = credential(UUID.randomUUID() + ".png");
            S3Client s3 = mock(S3Client.class);
            ObjectProvider<S3Client> provider = mock(ObjectProvider.class);
            when(provider.getIfAvailable()).thenReturn(s3);
            ReflectionTestUtils.setField(storage, "s3Provider", provider);
            ReflectionTestUtils.setField(storage, "bucket", "kizuna");
            when(r2.enabled()).thenReturn(true);
            when(s3.headObject(any(HeadObjectRequest.class))).thenAnswer(inv -> HeadObjectResponse.builder()
                    .contentLength(((HeadObjectRequest) inv.getArgument(0)).key().endsWith(same.getStorageKey()) ? png.length : png.length + 500L)
                    .build());
            when(r2.read(isNull(), eq("verification/" + same.getStorageKey()))).thenReturn(png.clone());
            assertEquals(same, storage.findIdentical(List.of(bigger, same), png).orElseThrow());
            verify(r2, never()).read(any(), eq("verification/" + bigger.getStorageKey()));
        }
    }

    @Nested
    class SaveContent {

        @Test
        void uploadsPdf() {
            when(r2.enabled()).thenReturn(true);
            String key = UUID.randomUUID() + ".pdf";
            storage.saveContent(UUID.randomUUID(), key, pdf());
            verify(r2).put("verification/" + key, pdf(), "application/pdf");
        }

        @Test
        void uploadsPng() throws IOException {
            when(r2.enabled()).thenReturn(true);
            String key = UUID.randomUUID() + ".png";
            storage.saveContent(UUID.randomUUID(), key, image("png"));
            verify(r2).put(eq("verification/" + key), any(), eq("image/png"));
        }

        @Test
        void uploadsJpg() throws IOException {
            when(r2.enabled()).thenReturn(true);
            String key = UUID.randomUUID() + ".jpg";
            storage.saveContent(UUID.randomUUID(), key, image("jpg"));
            verify(r2).put(eq("verification/" + key), any(), eq("image/jpeg"));
        }

        @Test
        void r2Disabled() {
            when(r2.enabled()).thenReturn(false);
            assertThrows(IllegalStateException.class, () -> storage.saveContent(UUID.randomUUID(), UUID.randomUUID() + ".pdf", pdf()));
            verify(r2, never()).put(any(), any(), any());
        }

        @Test
        void uploadError() {
            when(r2.enabled()).thenReturn(true);
            when(r2.put(any(), any(), any())).thenThrow(new IllegalStateException("R2 lỗi"));
            assertThrows(IllegalStateException.class, () -> storage.saveContent(UUID.randomUUID(), UUID.randomUUID() + ".pdf", pdf()));
        }
    }

    @Nested
    class Load {

        @Test
        void fromR2() {
            TutorCredential c = credential(UUID.randomUUID() + ".pdf");
            when(r2.read(null, "verification/" + c.getStorageKey())).thenReturn(pdf());
            assertArrayEquals(pdf(), storage.load(c).orElseThrow());
        }

        @Test
        void fromLegacyFolder() throws IOException {
            TutorCredential c = onDisk("pdf", pdf());
            assertArrayEquals(pdf(), storage.load(c).orElseThrow());
        }

        @Test
        void emptyR2FallsBack() throws IOException {
            TutorCredential c = onDisk("pdf", pdf());
            when(r2.read(any(), any())).thenReturn(new byte[0]);
            assertArrayEquals(pdf(), storage.load(c).orElseThrow());
        }

        @Test
        void missing() {
            assertTrue(storage.load(credential(UUID.randomUUID() + ".pdf")).isEmpty());
        }

        @Test
        void unmanagedKey() {
            assertTrue(storage.load(credential("../secret.pdf")).isEmpty());
            verify(r2, never()).read(any(), any());
        }
    }

    @Nested
    class AvailableIds {

        @Test
        void managedKeysOnR2() {
            when(r2.enabled()).thenReturn(true);
            TutorCredential a = credential(UUID.randomUUID() + ".pdf");
            TutorCredential b = credential(UUID.randomUUID() + ".png");
            assertEquals(Set.of(a.getCredentialId(), b.getCredentialId()), storage.availableIds(List.of(a, b, credential("tai-lieu.docx"))));
            verify(r2, never()).read(any(), any());
        }

        @Test
        void legacyFolder() throws IOException {
            TutorCredential onDisk = onDisk("pdf", pdf());
            assertEquals(Set.of(onDisk.getCredentialId()), storage.availableIds(List.of(onDisk, credential(UUID.randomUUID() + ".pdf"))));
        }

        @Test
        void emptyList() {
            assertTrue(storage.availableIds(List.of()).isEmpty());
        }

        @Test
        void noId() {
            when(r2.enabled()).thenReturn(true);
            TutorCredential c = TutorCredential.builder().storageKey(UUID.randomUUID() + ".pdf").build();
            assertTrue(storage.availableIds(List.of(c)).isEmpty());
        }

        @Test
        void nothingAvailable() {
            assertTrue(storage.availableIds(List.of(credential(UUID.randomUUID() + ".pdf"))).isEmpty());
        }
    }
}
