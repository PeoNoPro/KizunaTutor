package com.kizuna.features.practice.util;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * FE-13: tải ảnh từ đường link ghi trong tệp Excel đề, để lưu vào kho như ảnh tải lên (link hỏng về sau không làm mất ảnh).
 * Máy chủ tự mở link do người dùng nhập nên chỉ cho https tới địa chỉ công khai: không mở được máy nội bộ (chống SSRF),
 * kiểm lại ở từng lần chuyển hướng, giới hạn dung lượng, thời gian và chỉ nhận nội dung thật sự là PNG/JPG/WEBP.
 */
@Component
public class PracticeImageDownloader {
    private static final int MAX_REDIRECTS = 5;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    /** Link "chia sẻ" của Google Drive chỉ mở trang xem; đổi sang link tải thẳng. */
    private static final Pattern DRIVE_FILE = Pattern.compile("^https://drive\\.google\\.com/(?:file/d/([\\w-]+)|open\\?id=([\\w-]+))", Pattern.CASE_INSENSITIVE);
    private static final String CANNOT_OPEN = "Không mở được link ảnh. Kiểm tra link còn hoạt động và ảnh đã được chia sẻ công khai.";

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();

    public record Image(byte[] bytes, String extension, String contentType) { }

    /** Lỗi do link hoặc nội dung ảnh; thông báo hiện cho cán bộ học vụ theo dòng trong tệp Excel. */
    public static final class Failed extends RuntimeException {
        Failed(String message) { super(message); }
    }

    public static boolean isLink(String value) { return value != null && value.regionMatches(true, 0, "https://", 0, 8); }

    static String directLink(String link) {
        var drive = DRIVE_FILE.matcher(link);
        if (!drive.find()) return link;
        return "https://drive.google.com/uc?export=download&id=" + (drive.group(1) != null ? drive.group(1) : drive.group(2));
    }

    public Image download(String link, long maxBytes) {
        URI uri = parse(directLink(link.strip()));
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            requirePublicHttps(uri);
            var response = send(uri);
            try (InputStream body = response.body()) {
                if (REDIRECTS.contains(response.statusCode())) {
                    String location = response.headers().firstValue("location").orElseThrow(() -> new Failed(CANNOT_OPEN));
                    uri = uri.resolve(parse(location));
                    continue;
                }
                if (response.statusCode() != 200) throw new Failed(CANNOT_OPEN);
                return image(read(body, maxBytes), maxBytes);
            } catch (IOException exception) {
                throw new Failed(CANNOT_OPEN);
            }
        }
        throw new Failed(CANNOT_OPEN);
    }

    private HttpResponse<InputStream> send(URI uri) {
        var request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("User-Agent", "KizunaTutor").GET().build();
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException exception) {
            throw new Failed(CANNOT_OPEN);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new Failed(CANNOT_OPEN);
        }
    }

    /** timeout của request chỉ tính tới khi nhận phần đầu; đóng luồng nếu nội dung gửi quá chậm. */
    private static byte[] read(InputStream body, long maxBytes) throws IOException {
        var watchdog = CompletableFuture.runAsync(() -> { try { body.close(); } catch (IOException ignored) { /* đã đóng */ } },
                CompletableFuture.delayedExecutor(TIMEOUT.toSeconds(), TimeUnit.SECONDS));
        try { return body.readNBytes(Math.toIntExact(maxBytes + 1)); }
        finally { watchdog.cancel(false); }
    }

    /** Loại ảnh xác định theo nội dung thật (nhiều nơi chứa ảnh gửi sai Content-Type). */
    static Image image(byte[] bytes, long maxBytes) {
        if (bytes.length > maxBytes) throw new Failed("Ảnh tối đa " + maxBytes / 1_000_000 + " MB.");
        for (String extension : List.of("png", "jpg", "webp"))
            if (PracticeFileTypes.image(extension, bytes))
                return new Image(bytes, extension, "image/" + (extension.equals("jpg") ? "jpeg" : extension));
        throw new Failed("Link không trỏ thẳng tới ảnh PNG, JPG hoặc WEBP.");
    }

    private static URI parse(String value) {
        try { return URI.create(value.replace(" ", "%20")); }
        catch (IllegalArgumentException exception) { throw new Failed("Link ảnh không hợp lệ."); }
    }

    static void requirePublicHttps(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443))
            throw new Failed("Link ảnh phải bắt đầu bằng https://.");
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost()))
                if (!isPublic(address)) throw new Failed("Link ảnh phải trỏ tới địa chỉ công khai trên Internet.");
        } catch (UnknownHostException exception) {
            throw new Failed(CANNOT_OPEN);
        }
    }

    private static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] b = address.getAddress();
        int first = b[0] & 0xFF, second = b[1] & 0xFF;
        if (address instanceof Inet6Address) return (first & 0xFE) != 0xFC;          // fc00::/7 mạng riêng
        return first != 0 && !(first == 100 && second >= 64 && second < 128);        // 0.0.0.0/8 và 100.64.0.0/10
    }

    /** Tên tệp hiển thị lấy từ đoạn cuối của link. */
    public static String fileName(String link, String extension) {
        String path = link.split("[?#]", 2)[0];
        String name = path.substring(path.lastIndexOf('/') + 1).strip();
        return name.toLowerCase(Locale.ROOT).matches(".+\\.(png|jpe?g|webp)") ? name : "anh." + extension;
    }
}
