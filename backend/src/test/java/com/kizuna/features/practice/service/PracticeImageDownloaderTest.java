package com.kizuna.features.practice.service;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** FE-13: tải ảnh theo link trong tệp Excel đề — chặn địa chỉ nội bộ, kiểm nội dung ảnh. Không gọi ra mạng. */
class PracticeImageDownloaderTest {

    @Test
    void onlyPublicHttpsAddressesAreOpened() {
        for (String link : List.of("http://8.8.8.8/a.png", "file:///etc/passwd", "https://127.0.0.1/a.png", "https://localhost/a.png",
                "https://10.0.0.5/a.png", "https://192.168.1.1/a.png", "https://172.16.0.1/a.png", "https://169.254.169.254/latest",
                "https://100.64.0.1/a.png", "https://0.0.0.0/a.png", "https://[::1]/a.png", "https://[fd00::1]/a.png",
                "https://user@8.8.8.8/a.png", "https://8.8.8.8:8085/a.png"))
            assertThrows(PracticeImageDownloader.Failed.class, () -> PracticeImageDownloader.requirePublicHttps(URI.create(link)), link);
        assertDoesNotThrow(() -> PracticeImageDownloader.requirePublicHttps(URI.create("https://8.8.8.8/a.png")));
    }

    @Test
    void imageTypeComesFromContentAndSizeIsLimited() {
        byte[] jpg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        assertEquals("image/jpeg", PracticeImageDownloader.image(jpg, 100).contentType());
        assertThrows(PracticeImageDownloader.Failed.class, () -> PracticeImageDownloader.image("<html></html>".getBytes(), 100));
        assertThrows(PracticeImageDownloader.Failed.class, () -> PracticeImageDownloader.image(jpg, 3));
    }

    @Test
    void googleDriveShareLinksBecomeDirectDownloads() {
        String direct = "https://drive.google.com/uc?export=download&id=abc_1-X";
        assertEquals(direct, PracticeImageDownloader.directLink("https://drive.google.com/file/d/abc_1-X/view?usp=sharing"));
        assertEquals(direct, PracticeImageDownloader.directLink("https://drive.google.com/open?id=abc_1-X"));
        assertEquals("https://example.com/a.png", PracticeImageDownloader.directLink("https://example.com/a.png"));
        assertEquals("a.png", PracticeImageDownloader.fileName("https://example.com/x/a.png?v=2", "png"));
        assertEquals("anh.jpg", PracticeImageDownloader.fileName(direct, "jpg"));
    }
}
