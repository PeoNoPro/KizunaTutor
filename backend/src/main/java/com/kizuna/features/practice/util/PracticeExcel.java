package com.kizuna.features.practice.util;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.dto.PracticeImportProblem;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellAddress;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/**
 * Đọc và tạo tệp Excel đề luyện thi (FE-13). Hai sheet:
 * <ul>
 *   <li>{@code De}: cột A là nhãn, cột B là giá trị (tên đề, cấp độ, tháng thi, nguồn, số phút từng phần).</li>
 *   <li>{@code CauHoi}: dòng 1 là tiêu đề, mỗi dòng sau là một câu theo đúng thứ tự cột {@link #COLUMNS}.</li>
 * </ul>
 * Cú pháp trong chữ: furigana {@code {来月|らいげつ}}, gạch chân {@code __工事__}.
 * Mọi lỗi được gom lại theo dòng; còn lỗi thì không lưu gì.
 */
public final class PracticeExcel {
    private PracticeExcel() {}

    public static final List<String> COLUMNS = List.of("Phần thi", "Mondai", "Hướng dẫn mondai", "Mã nhóm", "Đoạn văn nhóm", "Ảnh nhóm",
            "Câu số", "Câu hỏi", "Lựa chọn 1", "Lựa chọn 2", "Lựa chọn 3", "Lựa chọn 4", "Đáp án", "Giải thích", "Lời thoại", "Ảnh câu");
    public static final Map<String, String> SECTION_LABELS = Map.of("VOCAB", "Từ vựng", "GRAMMAR_READING", "Ngữ pháp – Đọc hiểu", "LISTENING", "Nghe");
    public static final List<String> SECTION_ORDER = List.of("VOCAB", "GRAMMAR_READING", "LISTENING");
    /** Thời gian mặc định theo JLPT (phút): Từ vựng, Ngữ pháp – Đọc hiểu, Nghe. N1/N2 gộp hai phần đầu. */
    public static final Map<String, int[]> DEFAULT_MINUTES = Map.of("N5", new int[]{20, 40, 30}, "N4", new int[]{25, 55, 35},
            "N3", new int[]{30, 70, 40}, "N2", new int[]{105, 0, 50}, "N1", new int[]{110, 0, 55});

    public record Question(int row, String groupCode, int number, String stem, List<String> options, int correct,
                           String explanation, String script, String imageName) {}
    public record Group(String code, String passage, String imageName) {}
    public record Mondai(String section, int number, String instruction, List<Group> groups, List<Question> questions) {}
    public record Exam(String title, String level, LocalDate examMonth, String source, int minutesVocab, int minutesGrammar,
                       int minutesListening, List<Mondai> mondai, Map<String, PracticeImageDownloader.Image> embedded) {
        public int questionCount() { return mondai.stream().mapToInt(m -> m.questions().size()).sum(); }
        public Set<String> imageNames() {
            var names = new LinkedHashSet<String>();
            mondai.forEach(m -> { m.groups().forEach(g -> { if (g.imageName() != null) names.add(g.imageName()); });
                m.questions().forEach(q -> { if (q.imageName() != null) names.add(q.imageName()); }); });
            return names;
        }
    }
    public static final class InvalidFile extends RuntimeException {
        public final List<PracticeImportProblem> problems;
        InvalidFile(List<PracticeImportProblem> problems) { super("Tệp đề còn lỗi."); this.problems = problems; }
    }

    // ------------------------------------------------------------------ đọc tệp

    public static Exam read(InputStream input) {
        Workbook book;
        try { book = new XSSFWorkbook(input); }
        catch (Exception exception) { throw new BusinessException(400, "Không đọc được tệp. Vui lòng dùng tệp .xlsx theo mẫu."); }
        try (book) {
            var problems = new ArrayList<PracticeImportProblem>();
            Sheet info = book.getSheet("De"), rows = book.getSheet("CauHoi");
            if (info == null || rows == null) throw new BusinessException(400, "Tệp thiếu sheet \"De\" hoặc \"CauHoi\". Vui lòng dùng tệp mẫu.");
            var formatter = new DataFormatter();
            var meta = new HashMap<String, String>();
            for (Row row : info) {
                String label = text(formatter, row.getCell(0)), value = text(formatter, row.getCell(1));
                if (label != null) meta.put(normalize(label), value);
            }
            String title = find(meta, "ten de"), level = upper(find(meta, "cap do")), source = find(meta, "nguon");
            if (title == null || title.length() > 200) problems.add(new PracticeImportProblem(0, "Sheet De: tên đề bắt buộc, tối đa 200 ký tự."));
            if (level == null || !DEFAULT_MINUTES.containsKey(level)) problems.add(new PracticeImportProblem(0, "Sheet De: cấp độ phải là N5, N4, N3, N2 hoặc N1."));
            if (source != null && source.length() > 300) problems.add(new PracticeImportProblem(0, "Sheet De: nguồn tối đa 300 ký tự."));
            LocalDate month = null;
            String monthText = find(meta, "thang thi");
            if (monthText != null) {
                try { month = YearMonth.parse(monthText.trim().replace('/', '-')).atDay(1); }
                catch (Exception exception) { problems.add(new PracticeImportProblem(0, "Sheet De: tháng thi ghi dạng YYYY-MM, ví dụ 2024-07.")); }
                String monthError = examMonthError(month);
                if (monthError != null) problems.add(new PracticeImportProblem(0, "Sheet De: " + monthError));
            }
            int[] defaults = DEFAULT_MINUTES.getOrDefault(level, new int[]{0, 0, 0});
            int vocab = minutes(meta, "phut tu vung", defaults[0], problems), grammar = minutes(meta, "phut ngu phap", defaults[1], problems),
                    listening = minutes(meta, "phut nghe", defaults[2], problems);

            Row header = rows.getRow(0);
            if (header == null || !"Phần thi".equals(text(formatter, header.getCell(0))) || !"Ảnh câu".equals(text(formatter, header.getCell(15))))
                throw new BusinessException(400, "Sheet CauHoi không đúng mẫu (dòng 1 phải là tiêu đề cột từ \"Phần thi\" đến \"Ảnh câu\").");

            var pictures = pictures(rows, problems);
            var embedded = new LinkedHashMap<String, PracticeImageDownloader.Image>();
            int lastRow = Math.max(rows.getLastRowNum(), pictures.keySet().stream().mapToInt(CellAddress::getRow).max().orElse(0));
            var mondai = new LinkedHashMap<String, MondaiBuilder>();
            for (int r = 1; r <= lastRow; r++) {
                Row row = rows.getRow(r);
                String[] c = new String[COLUMNS.size()];
                boolean empty = true;
                if (row != null)
                    for (int i = 0; i < c.length; i++) { c[i] = isImageColumn(i) ? link(formatter, row.getCell(i)) : text(formatter, row.getCell(i)); if (c[i] != null) empty = false; }
                for (int i : IMAGE_COLUMNS) if (pictures.containsKey(new CellAddress(r, i))) empty = false;
                if (empty) continue;
                int line = r + 1, before = problems.size();
                for (int i : IMAGE_COLUMNS) c[i] = imageCell(new CellAddress(r, i), c[i], pictures, embedded, problems);
                String section = section(c[0]);
                if (section == null) problems.add(new PracticeImportProblem(line, "Phần thi phải là \"Từ vựng\", \"Ngữ pháp – Đọc hiểu\" hoặc \"Nghe\"."));
                Integer mondaiNo = integer(c[1]), number = integer(c[6]), correct = integer(c[12]);
                if (mondaiNo == null || mondaiNo < 1 || mondaiNo > 20) problems.add(new PracticeImportProblem(line, "Mondai phải là số từ 1 đến 20."));
                if (number == null || number < 1 || number > 200) problems.add(new PracticeImportProblem(line, "Câu số phải là số từ 1 đến 200."));
                var options = new ArrayList<String>();
                for (int i = 8; i <= 11; i++) {
                    if (c[i] == null) { for (int j = i + 1; j <= 11; j++) if (c[j] != null) { problems.add(new PracticeImportProblem(line, "Các lựa chọn phải điền liền nhau từ Lựa chọn 1.")); break; } break; }
                    options.add(c[i]);
                }
                if (options.size() < 2) problems.add(new PracticeImportProblem(line, "Mỗi câu cần ít nhất 2 lựa chọn."));
                else if (section != null) {
                    String countError = optionCountError(section, options.size());
                    if (countError != null) problems.add(new PracticeImportProblem(line, countError));
                }
                String japanese = japaneseContentError(section, c[7], options);
                if (japanese != null) problems.add(new PracticeImportProblem(line, japanese));
                String duplicate = duplicateOptionError(options);
                if (duplicate != null) problems.add(new PracticeImportProblem(line, duplicate));
                if (correct == null || correct < 1 || correct > options.size()) problems.add(new PracticeImportProblem(line, "Đáp án phải là số thứ tự của một lựa chọn đã điền (1–" + Math.max(2, options.size()) + ")."));
                for (int i : new int[]{2, 4, 7, 8, 9, 10, 11, 13, 14}) {
                    String error = markup(c[i]);
                    if (error != null) problems.add(new PracticeImportProblem(line, COLUMNS.get(i) + ": " + error));
                }
                if (c[7] == null && c[14] == null && !"LISTENING".equals(section)) problems.add(new PracticeImportProblem(line, "Câu hỏi không được để trống."));
                // Cùng giới hạn như khi sửa câu trên web, để đề nhập vào luôn sửa lại được.
                for (int i : new int[]{7, 8, 9, 10, 11, 13, 14}) {
                    int max = i == 14 ? MAX_SCRIPT : i == 7 || i == 13 ? MAX_TEXT : MAX_OPTION;
                    if (c[i] != null && c[i].codePointCount(0, c[i].length()) > max) problems.add(new PracticeImportProblem(line, COLUMNS.get(i) + ": tối đa " + max + " ký tự."));
                }
                if (problems.size() > before) continue;
                String key = section + "#" + mondaiNo;
                var builder = mondai.computeIfAbsent(key, k -> new MondaiBuilder(section, mondaiNo));
                if (c[2] != null) {
                    if (builder.instruction != null && !builder.instruction.equals(c[2])) problems.add(new PracticeImportProblem(line, "Hướng dẫn mondai khác với dòng trước của cùng mondai; chỉ cần ghi ở dòng đầu."));
                    else builder.instruction = c[2];
                }
                if (c[3] != null) {
                    var group = builder.groups.computeIfAbsent(c[3], code -> new String[2]);
                    if (c[4] != null) { if (group[0] != null && !group[0].equals(c[4])) problems.add(new PracticeImportProblem(line, "Đoạn văn của nhóm \"" + c[3] + "\" khác dòng trước; chỉ cần ghi ở dòng đầu của nhóm.")); else group[0] = c[4]; }
                    if (c[5] != null) { if (group[1] != null && !group[1].equals(c[5])) problems.add(new PracticeImportProblem(line, "Nhóm \"" + c[3] + "\" đã có ảnh ở dòng trước; mỗi nhóm chỉ một ảnh.")); else group[1] = c[5]; }
                } else if (c[4] != null || c[5] != null) problems.add(new PracticeImportProblem(line, "Có đoạn văn hoặc ảnh nhóm thì phải ghi Mã nhóm."));
                if (builder.numbers.contains(number)) problems.add(new PracticeImportProblem(line, "Trùng câu số " + number + " trong cùng mondai."));
                builder.numbers.add(number);
                builder.questions.add(new Question(line, c[3], number, c[7], List.copyOf(options), correct, c[13], c[14], c[15]));
            }
            if (mondai.isEmpty() && problems.isEmpty()) problems.add(new PracticeImportProblem(0, "Sheet CauHoi chưa có câu hỏi nào."));
            if (!problems.isEmpty()) throw new InvalidFile(problems.size() > 200 ? problems.subList(0, 200) : problems);
            var result = mondai.values().stream()
                    .sorted(Comparator.comparingInt((MondaiBuilder m) -> SECTION_ORDER.indexOf(m.section)).thenComparingInt(m -> m.number))
                    .map(m -> new Mondai(m.section, m.number, m.instruction,
                            m.groups.entrySet().stream().map(e -> new Group(e.getKey(), e.getValue()[0], e.getValue()[1])).toList(), List.copyOf(m.questions)))
                    .toList();
            return new Exam(title, level, month, source, vocab, grammar, listening, result, embedded);
        } catch (IOException exception) {
            throw new BusinessException(400, "Không đọc được tệp.");
        }
    }

    // ------------------------------------------------------------------ ảnh dán trong tệp

    private static final int[] IMAGE_COLUMNS = {5, 15};
    private static final long MAX_PICTURE = 5_000_000L;
    public static final int MAX_TEXT = 5000, MAX_SCRIPT = 10000, MAX_OPTION = 1000;

    /** Tháng thi sớm nhất được nhận; muộn nhất là tháng hiện tại (giờ Việt Nam). */
    static final YearMonth FIRST_EXAM_MONTH = YearMonth.of(2000, 1);

    /** Lỗi tháng thi nằm ngoài khoảng 2000-01 … tháng hiện tại; null nếu hợp lệ hoặc để trống. */
    public static String examMonthError(LocalDate month) {
        if (month == null) return null;
        var value = YearMonth.from(month);
        var now = YearMonth.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        if (value.isBefore(FIRST_EXAM_MONTH) || value.isAfter(now))
            return "Tháng thi phải từ " + FIRST_EXAM_MONTH + " đến tháng hiện tại (" + now + ").";
        return null;
    }

    /**
     * Lỗi khi có hai lựa chọn giống nhau (không phân biệt hoa/thường, bỏ khoảng trắng thừa); null nếu không trùng.
     * Ví dụ: "Lựa chọn 2 trùng với Lựa chọn 1."
     */
    public static String duplicateOptionError(List<String> options) {
        var seen = new HashMap<String, Integer>();
        for (int i = 0; i < options.size(); i++) {
            String value = options.get(i);
            if (value == null || value.isBlank()) continue;
            Integer first = seen.putIfAbsent(value.strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT), i + 1);
            if (first != null) return "Lựa chọn " + (i + 1) + " trùng với Lựa chọn " + first + ".";
        }
        return null;
    }

    /**
     * Số lựa chọn theo phần thi, như đề JLPT thật: Từ vựng, Ngữ pháp – Đọc hiểu luôn đủ 4;
     * Nghe được 3 hoặc 4 (dạng Trả lời nhanh 即時応答 chỉ có 3). Trả về câu báo lỗi hoặc null.
     */
    public static String optionCountError(String section, int count) {
        if ("LISTENING".equals(section)) return count < 3 ? "Câu phần Nghe cần 3 hoặc 4 lựa chọn." : null;
        return count != 4 ? "Câu phần Từ vựng và Ngữ pháp – Đọc hiểu cần đủ 4 lựa chọn." : null;
    }

    /**
     * Câu điền vào đoạn văn (文章の文法): câu hỏi chỉ ghi số chỗ trống, ví dụ "（ 41 ）" hoặc "(41)";
     * nội dung tiếng Nhật nằm ở đoạn văn chung của nhóm nên câu hỏi được phép không có chữ Nhật.
     */
    private static final java.util.regex.Pattern BLANK_NUMBER = java.util.regex.Pattern.compile("[（(]\\s*[0-9０-９]{1,3}\\s*[）)]");   // nhận cả chữ số toàn khổ "（１８）"

    /** Dạng Tìm thông tin (情報検索): lựa chọn là số khoanh tròn ①–⑳ trỏ tới các mục trong tờ thông tin. */
    private static final java.util.regex.Pattern CIRCLED_NUMBERS = java.util.regex.Pattern.compile("[①-⑳]+");

    /** Có ít nhất một chữ Nhật (hiragana, katakana, kanji) – chặn câu hỏi / lựa chọn chỉ gồm số hay chữ khác. */
    public static boolean hasJapanese(String value) {
        return value != null && value.codePoints().anyMatch(ch -> (ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x3400 && ch <= 0x4DBF)
                || (ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0xFF66 && ch <= 0xFF9F) || ch == 0x3005);
    }

    /**
     * Phần Từ vựng, Ngữ pháp – Đọc hiểu: câu hỏi và mọi lựa chọn phải có chữ Nhật (trừ câu hỏi "（ 41 ）" của câu điền đoạn văn
     * và lựa chọn ①②③④ của dạng Tìm thông tin). Phần Nghe được để lựa chọn là 1, 2, 3, 4
     * (lựa chọn bằng tranh) nên không kiểm. Trả về câu báo lỗi đầu tiên hoặc null.
     */
    public static String japaneseContentError(String section, String stem, List<String> options) {
        if (section == null || "LISTENING".equals(section)) return null;
        if (stem != null && !stem.isBlank() && !hasJapanese(stem) && !BLANK_NUMBER.matcher(stem.strip()).matches()) return "Câu hỏi phải viết bằng tiếng Nhật (có hiragana, katakana hoặc kanji).";
        for (int i = 0; i < options.size(); i++)
            if (!hasJapanese(options.get(i)) && !CIRCLED_NUMBERS.matcher(options.get(i).strip()).matches()) return "Lựa chọn " + (i + 1) + " phải viết bằng tiếng Nhật (có hiragana, katakana hoặc kanji).";
        return null;
    }

    private static boolean isImageColumn(int column) { return column == 5 || column == 15; }

    /** Ảnh nổi trong sheet, gom theo ô chứa góc trên trái. Ảnh đặt ngoài hai cột ảnh thì báo lỗi để không bị bỏ sót. */
    private static Map<CellAddress, List<byte[]>> pictures(Sheet sheet, List<PracticeImportProblem> problems) {
        var found = new HashMap<CellAddress, List<byte[]>>();
        if (!(sheet.getDrawingPatriarch() instanceof XSSFDrawing drawing)) return found;
        for (var shape : drawing.getShapes()) {
            if (!(shape instanceof XSSFPicture picture) || picture.getPictureData() == null) continue;
            var anchor = picture.getClientAnchor();
            if (anchor == null) continue;
            var cell = new CellAddress(anchor.getRow1(), anchor.getCol1());
            if (cell.getRow() == 0 || !isImageColumn(cell.getColumn()))
                problems.add(new PracticeImportProblem(cell.getRow() + 1, "Có ảnh ở ô " + cell.formatAsString() + ". Góc trên bên trái của ảnh phải nằm trong cột \"Ảnh nhóm\" hoặc \"Ảnh câu\"."));
            else found.computeIfAbsent(cell, key -> new ArrayList<>()).add(picture.getPictureData().getData());
        }
        return found;
    }

    /** Giá trị của một ô ảnh: link ghi trong ô, hoặc mã "embedded:P4" nếu ô có ảnh dán. */
    private static String imageCell(CellAddress cell, String value, Map<CellAddress, List<byte[]>> pictures,
                                    Map<String, PracticeImageDownloader.Image> embedded, List<PracticeImportProblem> problems) {
        int line = cell.getRow() + 1;
        var found = pictures.get(cell);
        // "Chèn ảnh vào trong ô" của Excel (#VALUE!) hay WPS (DISPIMG) lưu ảnh theo kiểu riêng, hệ thống không đọc được.
        if (value != null && (value.contains("DISPIMG(") || value.startsWith("#VALUE"))) {
            problems.add(new PracticeImportProblem(line, "Ô " + cell.formatAsString() + " dùng kiểu \"ảnh trong ô\". Hãy chèn ảnh dạng nổi trên ô (Place over Cells / Floating)."));
            return null;
        }
        if (found == null) return value;
        if (found.size() > 1 || value != null) {
            problems.add(new PracticeImportProblem(line, "Ô " + cell.formatAsString() + " chỉ được có một ảnh dán hoặc một link."));
            return null;
        }
        String key = "embedded:" + cell.formatAsString();
        try { embedded.put(key, PracticeImageDownloader.image(found.get(0), MAX_PICTURE)); }
        catch (PracticeImageDownloader.Failed failed) {
            problems.add(new PracticeImportProblem(line, "Ảnh ở ô " + cell.formatAsString() + " phải là PNG, JPG hoặc WEBP và tối đa 5 MB."));
            return null;
        }
        return key;
    }

    private static final class MondaiBuilder {
        final String section; final int number; String instruction;
        final Map<String, String[]> groups = new LinkedHashMap<>(); final List<Question> questions = new ArrayList<>(); final Set<Integer> numbers = new HashSet<>();
        MondaiBuilder(String section, int number) { this.section = section; this.number = number; }
    }

    /** Kiểm cú pháp furigana {chữ|cách đọc} và gạch chân __...__; trả về mô tả lỗi hoặc null. */
    public static String markup(String value) {
        if (value == null) return null;
        int depth = 0; boolean bar = false;
        for (char ch : value.toCharArray()) {
            if (ch == '{') { if (depth > 0) return "furigana không được lồng nhau."; depth = 1; bar = false; }
            else if (ch == '|' && depth == 1) bar = true;
            else if (ch == '}') { if (depth == 0) return "thừa dấu }."; if (!bar) return "furigana phải có dạng {chữ|cách đọc}."; depth = 0; }
        }
        if (depth != 0) return "thiếu dấu } của furigana.";
        int marks = 0; for (int i = value.indexOf("__"); i >= 0; i = value.indexOf("__", i + 2)) marks++;
        return marks % 2 == 0 ? null : "thiếu một cặp __ của phần gạch chân.";
    }

    private static String section(String value) {
        if (value == null) return null;
        String v = normalize(value);
        if (v.equals("tu vung") || v.equals("vocab") || v.contains("文字") || v.contains("語彙")) return "VOCAB";
        if (v.startsWith("ngu phap") || v.equals("grammar_reading") || v.contains("文法") || v.contains("読解")) return "GRAMMAR_READING";
        if (v.equals("nghe") || v.equals("listening") || v.contains("聴解")) return "LISTENING";
        return null;
    }

    private static int minutes(Map<String, String> meta, String key, int fallback, List<PracticeImportProblem> problems) {
        String value = find(meta, key);
        if (value == null) return fallback;
        Integer number = integer(value);
        if (number == null || number < 0 || number > 300) { problems.add(new PracticeImportProblem(0, "Sheet De: số phút phải từ 0 đến 300.")); return fallback; }
        return number;
    }

    private static String find(Map<String, String> meta, String prefix) {
        return meta.entrySet().stream().filter(e -> e.getKey().startsWith(prefix)).map(Map.Entry::getValue).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** Ô ảnh: nếu chèn siêu liên kết thì lấy địa chỉ của liên kết (chữ hiển thị có thể khác link). */
    private static String link(DataFormatter formatter, Cell cell) {
        var hyperlink = cell == null ? null : cell.getHyperlink();
        String address = hyperlink == null ? null : hyperlink.getAddress();
        return address != null && address.startsWith("http") ? address.strip() : text(formatter, cell);
    }

    private static String text(DataFormatter formatter, Cell cell) {
        if (cell == null) return null;
        String value = formatter.formatCellValue(cell);
        if (value == null) return null;
        value = value.replace("\r\n", "\n").strip();
        return value.isEmpty() ? null : value;
    }

    private static Integer integer(String value) {
        if (value == null) return null;
        try { double d = Double.parseDouble(value.trim()); return d == Math.rint(d) ? (int) d : null; } catch (NumberFormatException e) { return null; }
    }

    private static String upper(String value) { return value == null ? null : value.trim().toUpperCase(Locale.ROOT); }

    /** Bỏ dấu tiếng Việt, gộp khoảng trắng và gạch ngang để so nhãn linh hoạt. */
    static String normalize(String value) {
        String plain = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
        return plain.replaceAll("[–—-]", " ").replaceAll("[():]", " ").replaceAll("\\s+", " ").strip();
    }

    // ------------------------------------------------------------------ tệp mẫu

    public static byte[] template() {
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var bold = book.createFont(); bold.setBold(true);
            var head = book.createCellStyle(); head.setFont(bold); head.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex()); head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var wrap = book.createCellStyle(); wrap.setWrapText(true); wrap.setVerticalAlignment(VerticalAlignment.TOP);

            Sheet info = book.createSheet("De");
            String[][] meta = {{"Tên đề", "JLPT N5 – Tháng 7/2024"}, {"Cấp độ", "N5"}, {"Tháng thi (YYYY-MM)", "2024-07"}, {"Nguồn (không bắt buộc)", ""},
                    {"Phút Từ vựng", "20"}, {"Phút Ngữ pháp – Đọc hiểu", "40"}, {"Phút Nghe", "30"}};
            for (int i = 0; i < meta.length; i++) { Row row = info.createRow(i); row.createCell(0).setCellValue(meta[i][0]); row.getCell(0).setCellStyle(head); row.createCell(1).setCellValue(meta[i][1]); }
            info.setColumnWidth(0, 30 * 256); info.setColumnWidth(1, 40 * 256);

            Sheet rows = book.createSheet("CauHoi");
            Row header = rows.createRow(0);
            for (int i = 0; i < COLUMNS.size(); i++) { header.createCell(i).setCellValue(COLUMNS.get(i)); header.getCell(i).setCellStyle(head); rows.setColumnWidth(i, (i == 2 || i == 4 || i == 7 || i >= 13 ? 40 : 14) * 256); }
            String[][] samples = {
                    {"Từ vựng", "1", "＿＿＿の ことばは ひらがなで どう かきますか。１・２・３・４から いちばん いい ものを ひとつ えらんで ください。", "", "", "",
                            "1", "いえの {前|まえ}で __工事__を して います。", "こうじ", "こうごと", "こじ", "ここと", "1", "工事「こうじ」", "", ""},
                    {"Ngữ pháp – Đọc hiểu", "4", "つぎの （１）から（３）の ぶんしょうを よんで、しつもんに こたえて ください。", "D1", "（ここに đoạn văn đọc hiểu）", "",
                            "22", "メールを 読んで、何を しなければ なりませんか。", "しりょうを おくる", "かいぎしつを よやくする", "でんわを かける", "メールに へんじを する", "3", "", "", ""},
                    {"Nghe", "1", "もんだい１では、はじめに しつもんを きいて ください。", "", "", "", "1", "", "1", "2", "3", "4", "2", "",
                            "レストランで女の人と店の人が話しています。…", ""}};
            for (int r = 0; r < samples.length; r++) { Row row = rows.createRow(r + 1); for (int i = 0; i < samples[r].length; i++) { row.createCell(i).setCellValue(samples[r][i]); row.getCell(i).setCellStyle(wrap); } }
            rows.createFreezePane(0, 1);

            Sheet guide = book.createSheet("HuongDan");
            String[] lines = {"Cách điền tệp đề luyện thi KizunaTutor",
                    "• Sheet De: tên đề, cấp độ (N5–N1), tháng thi YYYY-MM, nguồn (không bắt buộc), số phút từng phần (để trống = theo JLPT).",
                    "• Sheet CauHoi: mỗi dòng một câu. Phần thi: Từ vựng / Ngữ pháp – Đọc hiểu / Nghe. Câu số đánh như trong đề (không trùng trong một mondai).",
                    "• Hướng dẫn mondai chỉ cần ghi ở dòng đầu của mondai.",
                    "• Đọc hiểu: các câu dùng chung một đoạn văn thì ghi cùng Mã nhóm (ví dụ D1); đoạn văn chỉ cần ghi ở dòng đầu của nhóm.",
                    "• Furigana: {来月|らいげつ}. Gạch chân: __工事__. Chỗ trống（　）và ★ ghi như trong đề.",
                    "• Lựa chọn: điền liền nhau từ Lựa chọn 1. Từ vựng, Ngữ pháp – Đọc hiểu cần đủ 4 lựa chọn; Nghe cần 3 hoặc 4. Đáp án: số thứ tự lựa chọn đúng.",
                    "• Từ vựng, Ngữ pháp – Đọc hiểu: câu hỏi và lựa chọn phải viết bằng tiếng Nhật (có hiragana, katakana hoặc kanji).",
                    "• Nghe: Câu hỏi có thể để trống nếu chỉ nghe; ghi Lời thoại (script) để học viên xem sau khi nộp. Lựa chọn là tranh thì ghi 1, 2, 3, 4 và dán link ảnh tranh vào cột Ảnh câu.",
                    "• Ảnh nhóm / Ảnh câu, cách 1 (dễ nhất): bấm vào ô rồi dán ảnh (Ctrl+V) hoặc dùng Insert > Pictures. Góc trên bên trái của ảnh phải nằm trong ô đó; thu nhỏ ảnh cho gọn cũng được. Chọn ảnh nổi trên ô (Place over Cells), KHÔNG chọn chèn vào trong ô (Place in Cell).",
                    "• Cách 2: ghi vào ô đường link ảnh bắt đầu bằng https://. Mỗi ô một ảnh; ảnh PNG, JPG hoặc WEBP, tối đa 5 MB mỗi ảnh; cả tệp Excel tối đa 25 MB.",
                    "• Link phải mở được mà không cần đăng nhập. Ảnh trên Google Drive: đặt quyền \"Bất kỳ ai có đường liên kết\" rồi dán link chia sẻ."};
            for (int i = 0; i < lines.length; i++) guide.createRow(i).createCell(0).setCellValue(lines[i]);
            guide.setColumnWidth(0, 150 * 256);
            book.write(out);
            return out.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Không tạo được tệp mẫu.", exception);
        }
    }
}
