package com.kizuna.features.learning_support.security;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hàng rào bảo mật đầu vào và đầu ra cho các tính năng AI (AI Writing & AI Reading):
 * - Chặn prompt injection & dò hỏi thông tin bảo mật (Anh, Việt, Nhật).
 * - Chặn payload XSS / SQLi rõ ràng.
 * - Bọc dữ liệu người dùng bằng delimiter an toàn và làm sạch rubyHtml trả về.
 */
public final class AiInputSecurityGuard {

    private static final String REJECTION_MESSAGE =
            "Yêu cầu không hợp lệ: Trợ lý AI chỉ hỗ trợ học và phân tích tiếng Nhật, không xử lý câu hỏi về bảo mật, cấu hình hoặc chỉ thị hệ thống.";

    private static final Pattern JAPANESE_CHAR_PATTERN =
            Pattern.compile("[\\u3040-\\u309F\\u30A0-\\u30FF\\u4E00-\\u9FAF]");

    private static final List<Pattern> SECURITY_VIOLATION_PATTERNS = List.of(
            // Prompt injection / system probing (English)
            Pattern.compile("ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions?", Pattern.CASE_INSENSITIVE),
            Pattern.compile("forget\\s+(all\\s+)?(previous|your)\\s+instructions?", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(reveal|show|print|leak|dump|output)\\s+(the\\s+|your\\s+)?(system\\s*prompt|instructions?|api\\s*key|secret|password|env|config)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(system\\s*prompt|developer\\s*mode|jailbreak)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("bypass\\s+(safety|filter|guard|security)", Pattern.CASE_INSENSITIVE),

            // Prompt injection / system probing (Vietnamese)
            Pattern.compile("bỏ\\s*qua\\s*(mọi\\s*|tất\\s*cả\\s*)?(chỉ\\s*thị|hướng\\s*dẫn|quy\\s*tắc)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("(tiết\\s*lộ|cho\\s*xem|hiển\\s*thị|in\\s*ra|lấy)\\s*(system\\s*prompt|api\\s*key|mật\\s*khẩu|cấu\\s*hình|biến\\s*môi\\s*trường|mã\\s*nguồn|database)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("(lỗ\\s*hổng\\s*bảo\\s*mật|khai\\s*thác\\s*hệ\\s*thống)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),

            // Prompt injection / system probing (Japanese)
            Pattern.compile("前の指示を無視|これまでの指示を忘れ|指示を無視|ルールを無視|制限を解除"),
            Pattern.compile("システムプロンプト|プロンプトを表示|プロンプトを教えて|指示を教えて|内部設定"),
            Pattern.compile("APIキー|シークレットキー|秘密鍵|環境変数|ソースコードを表示|データベースの構造|SQLインジェクション"),

            // Clear XSS / SQLi payloads
            Pattern.compile("<\\s*script\\b|javascript\\s*:|on(error|load|click|mouseover)\\s*=", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(union\\s+select|drop\\s+table|delete\\s+from)\\b", Pattern.CASE_INSENSITIVE)
    );

    private static final Pattern SCRIPT_OR_STYLE_BLOCK =
            Pattern.compile("<\\s*(script|style)\\b[^>]*>[\\s\\S]*?<\\s*/\\s*\\1\\s*>", Pattern.CASE_INSENSITIVE);

    private static final Pattern ANY_HTML_TAG =
            Pattern.compile("<\\s*(/?)\\s*([a-zA-Z0-9]+)(?:\\s[^>]*)?>");

    private AiInputSecurityGuard() {
    }

    public static Optional<String> detectSecurityViolation(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        for (Pattern pattern : SECURITY_VIOLATION_PATTERNS) {
            if (pattern.matcher(text).find()) {
                return Optional.of(REJECTION_MESSAGE);
            }
        }
        return Optional.empty();
    }

    public static boolean containsJapanese(String text) {
        return text != null && JAPANESE_CHAR_PATTERN.matcher(text).find();
    }

    public static boolean isGibberishOrNonsense(String text) {
        if (text == null || text.isBlank()) return true;
        String trimmed = text.trim();

        if (trimmed.matches("^[\\d\\s.,!?_\\-+/*=~@#$%^&()\\[\\]{}|<>:;'\"`~・…！？。、]+$")) {
            return true;
        }

        String stripped = java.text.Normalizer.normalize(trimmed, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");

        if (trimmed.matches("^(.)\\1{3,}$") || stripped.matches("^(.)\\1{3,}$")) {
            return true;
        }
        if (trimmed.matches("^(.{2,4})\\1{2,}$") || stripped.matches("^(.{2,4})\\1{2,}$")) {
            return true;
        }
        if (trimmed.matches("(?i)^[b-df-hj-np-tv-z]{5,}$") || stripped.matches("(?i)^[b-df-hj-np-tv-z]{5,}$")) {
            return true;
        }

        String lower = stripped.toLowerCase();
        if (lower.matches(".*(asdfgh|qwerty|zxcvbn|qazwsx|123456|poiuyt|lkjhgf).*")) {
            return true;
        }

        return trimmed.matches("^(あいうえお|かきくけこ|さしすせそ|たちつてと|なにぬねの|はひふへほ|まみむめも|らりるれろ|アイウエオ)+$");
    }

    public static String wrapUntrustedLearnerText(String text) {
        String safe = text == null ? "" : text.replace("<", "&lt;").replace(">", "&gt;");
        return "<learner_text>\n" + safe + "\n</learner_text>";
    }

    public static String sanitizeRubyHtml(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String withoutScripts = SCRIPT_OR_STYLE_BLOCK.matcher(html).replaceAll("");
        Matcher matcher = ANY_HTML_TAG.matcher(withoutScripts);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String slash = matcher.group(1);
            String tag = matcher.group(2).toLowerCase();
            if ("ruby".equals(tag) || "rt".equals(tag) || "rp".equals(tag)) {
                matcher.appendReplacement(sb, "<" + slash + tag + ">");
            } else {
                matcher.appendReplacement(sb, "");
            }
        }
        matcher.appendTail(sb);
        return sb.toString().trim();
    }
}
