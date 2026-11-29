package com.kizuna.features.classroom;

import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.util.MaterialFileValidator;
import com.kizuna.features.classroom.util.MaterialFileValidator.MaterialFileType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MaterialFileValidatorTest {

    private final MaterialFileValidator validator = new MaterialFileValidator();

    static final byte[] PDF = bytes(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31);
    static final byte[] PNG = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0);
    static final byte[] JPG = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0);
    static final byte[] MP3_ID3 = bytes(0x49, 0x44, 0x33, 0x03, 0);
    static final byte[] MP3_FRAME = bytes(0xFF, 0xFB, 0x90, 0x64);
    static final byte[] EXE = bytes(0x4D, 0x5A, 0x90, 0x00);
    static final byte[] DOC = bytes(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1, 0, 0);
    static final byte[] DOCX = bytes(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00);

    static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    private void assertRejected(MockMultipartFile f, HttpStatus status) {
        assertThatThrownBy(() -> validator.validate(f)).isInstanceOf(ClassroomException.class)
                .extracting(e -> ((ClassroomException) e).getStatus()).isEqualTo(status);
    }

    @Test
    void rejectsSpoofedContent() {
        assertRejected(file("gia.pdf", EXE), HttpStatus.BAD_REQUEST);
        assertRejected(file("anh.png", JPG), HttpStatus.BAD_REQUEST);
        assertRejected(file("tai.mp3", PDF), HttpStatus.BAD_REQUEST);
    }
}
