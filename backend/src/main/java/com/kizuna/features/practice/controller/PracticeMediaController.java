package com.kizuna.features.practice.controller;

import com.kizuna.features.practice.service.PracticeMediaService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.UUID;

/**
 * FE-13: phát file nghe / ảnh cho thẻ &lt;audio&gt;/&lt;img&gt; bằng đường dẫn đã ký (không cần token đăng nhập).
 * Có kho đám mây thì chuyển hướng (302) tới đường dẫn ký sẵn của kho; chưa có thì trả Resource từ máy chủ (Spring tự hỗ trợ tua / HTTP Range).
 */
@RestController
@RequiredArgsConstructor
public class PracticeMediaController {
    private final PracticeMediaService service;

    @GetMapping("/api/practice/media/{fileId}")
    public ResponseEntity<Resource> media(@PathVariable UUID fileId, @RequestParam long exp, @RequestParam String sig) {
        var media = service.open(fileId, exp, sig);
        if (media.redirect() != null) {
            return ResponseEntity.status(HttpStatus.FOUND).location(media.redirect())
                    .cacheControl(CacheControl.maxAge(Duration.ofMinutes(30)).cachePrivate()).build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(media.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(media.content());
    }
}
