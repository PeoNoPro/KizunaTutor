package com.kizuna.features.practice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.storage.PracticeFileStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Types;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * FE-13: Ngân hàng đề của cán bộ học vụ — tạo đề từ Excel, xem/sửa câu, tải file nghe (phát cả file khi thi theo đề), đăng/ẩn.
 * Quyền ROLE_ACADEMIC_OFFICER do SecurityConfig kiểm (đường dẫn /api/academic/practice/**).
 * Tải file (ảnh, file nghe tới 200 MB) luôn làm xong TRƯỚC khi mở transaction, rồi mới mở một transaction ngắn để ghi DB:
 * không giữ kết nối DB và khóa dòng đề trong lúc chờ mạng. Ghi DB lỗi thì xóa file vừa tải để không để lại tệp mồ côi.
 */
@Service
@RequiredArgsConstructor
public class PracticeAdminService {
    static final Map<String, String> STATUS_LABELS = Map.of("DRAFT", "Nháp", "PUBLISHED", "Đã đăng", "HIDDEN", "Đã ẩn");
    private static final Set<String> AUDIO_TYPES = Set.of("audio/mpeg", "audio/mp3", "audio/mp4", "audio/x-m4a", "audio/aac", "audio/wav", "audio/x-wav", "audio/ogg", "audio/webm");
    private static final Map<String, String> IMAGE_TYPES = Map.of("image/png", "png", "image/jpeg", "jpg", "image/webp", "webp");
    private static final long MAX_AUDIO = 200_000_000L, MAX_IMAGE = 5_000_000L, MAX_EXCEL = 25_000_000L;   // Excel có thể chứa ảnh dán

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PracticeFileStorage storage;
    private final PracticeMediaTokens tokens;
    private final PlatformTransactionManager transactions;
    private final PracticeImageDownloader downloader;
    private static final int MAX_LINKED_IMAGES = 100;
    private static final int IMAGE_THREADS = 5;
    private static final String FILE_INSERT = "INSERT INTO practice_files(file_id,exam_id,kind,storage_key,original_name,content_type,size_bytes,created_by) VALUES (?,?,?,?,?,?,?,?)";
    private static final int[] FILE_TYPES = {Types.OTHER, Types.OTHER, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.BIGINT, Types.OTHER};
    private static final java.time.Duration MAX_DOWNLOAD_TIME = java.time.Duration.ofSeconds(90);
    private static final String USED_LOCK = "Đề đã có học viên làm nên chỉ sửa được phần Giải thích. Cần đổi nội dung khác thì hãy tạo đề mới.";

    /** File đã lưu vào kho, chờ ghi vào practice_files. */
    private record Staged(UUID fileId, String key, String name, String contentType, long size) { }

    private TransactionTemplate tx() { return new TransactionTemplate(transactions); }

    /** Chạy phần ghi DB; lỗi thì xóa các file đã lưu trước đó rồi báo lỗi như cũ. */
    private void writeOrDiscard(Collection<Staged> files, Runnable work) {
        try { tx().executeWithoutResult(status -> work.run()); }
        catch (RuntimeException exception) { files.forEach(f -> storage.delete(f.key())); throw exception; }
    }

    // ------------------------------------------------------------------ danh sách / chi tiết

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String level, String status) {
        var sql = new StringBuilder("""
            SELECT e.exam_id,e.title,e.level,e.exam_month,e.status,e.updated_at,e.published_at,e.audio_file_id IS NOT NULL AS has_audio,
                   (SELECT count(*) FROM practice_questions q WHERE q.exam_id=e.exam_id) AS questions,
                   (SELECT count(*) FROM practice_questions q JOIN practice_mondai m ON m.mondai_id=q.mondai_id WHERE q.exam_id=e.exam_id AND m.section='LISTENING') AS listening,
                   (SELECT count(*) FROM practice_attempt_answers a JOIN practice_questions q ON q.question_id=a.question_id WHERE q.exam_id=e.exam_id) AS answers
            FROM practice_exams e WHERE true""");
        var args = new ArrayList<Object>();
        if (level != null && !level.isBlank()) { sql.append(" AND e.level=?"); args.add(level(level)); }
        if (status != null && !status.isBlank()) { if (!STATUS_LABELS.containsKey(status)) throw BusinessException.invalid(); sql.append(" AND e.status=?"); args.add(status); }
        sql.append(" ORDER BY e.level DESC, e.exam_month DESC NULLS LAST, e.title");
        return jdbc.queryForList(sql.toString(), args.toArray()).stream().map(r -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("examId", r.get("exam_id")); out.put("title", r.get("title")); out.put("level", r.get("level"));
            out.put("examMonth", month(r.get("exam_month"))); out.put("status", r.get("status")); out.put("statusLabel", STATUS_LABELS.get(r.get("status")));
            out.put("questionCount", r.get("questions")); out.put("listeningCount", r.get("listening"));
            out.put("hasAudio", r.get("has_audio")); out.put("used", ((Number) r.get("answers")).longValue() > 0); out.put("updatedAt", r.get("updated_at"));
            return (Map<String, Object>) out;
        }).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(UUID examId) {
        var e = exam(examId, false);
        var out = new LinkedHashMap<String, Object>();
        out.put("examId", examId); out.put("title", e.get("title")); out.put("level", e.get("level")); out.put("examMonth", month(e.get("exam_month")));
        out.put("source", e.get("source")); out.put("minutesVocab", e.get("minutes_vocab")); out.put("minutesGrammar", e.get("minutes_grammar"));
        out.put("minutesListening", e.get("minutes_listening")); out.put("status", e.get("status")); out.put("statusLabel", STATUS_LABELS.get(e.get("status")));
        out.put("version", e.get("version")); out.put("publishedAt", e.get("published_at"));
        out.put("used", used(examId));
        var audio = (UUID) e.get("audio_file_id");
        out.put("audio", audio == null ? null : fileView(audio));
        out.put("mondai", PracticeContent.load(jdbc, json, tokens, examId, null, true));
        return out;
    }

    // ------------------------------------------------------------------ tạo / nhập lại

    // ------------------------------------------------------------------ tên đề không trùng

    /** Câu báo khi tên đề đã có (dùng cho tạo đề, nhập lại đề và sửa tên đề). */
    static String duplicateTitleMessage(String title) { return "Đã có đề \"" + title.strip() + "\". Vui lòng đặt tên khác."; }

    /**
     * Tên đề không được trùng đề khác (kể cả đề đang Ẩn); so không phân biệt hoa/thường, bỏ khoảng trắng thừa.
     * {@code lock}: gọi trong transaction ghi thì khóa theo tên (pg_advisory_xact_lock) để hai người tạo cùng tên một lúc không lọt.
     */
    void requireUniqueTitle(String title, UUID exceptExamId, boolean lock) {
        if (title == null || title.isBlank()) return;
        if (lock) jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext('practice-title:' || lower(regexp_replace(btrim(?), '\\s+', ' ', 'g'))))::text",
                String.class, title);
        Boolean taken = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM practice_exams
                               WHERE lower(regexp_replace(btrim(title), '\\s+', ' ', 'g')) = lower(regexp_replace(btrim(?), '\\s+', ' ', 'g'))
                                 AND (?::uuid IS NULL OR exam_id <> ?::uuid))""", Boolean.class, title, exceptExamId, exceptExamId);
        if (Boolean.TRUE.equals(taken)) throw new BusinessException(400, duplicateTitleMessage(title));
    }

    public Map<String, Object> create(UUID actor, MultipartFile excel) {
        var parsed = parse(excel);
        requireUniqueTitle(parsed.title(), null, false);   // báo sớm, trước khi tải ảnh
        UUID examId = UUID.randomUUID();
        var staged = stageImages(examId, parsed);   // tải và lưu ảnh trước, ngoài transaction
        writeOrDiscard(staged.values(), () -> {
            requireUniqueTitle(parsed.title(), null, true);   // kiểm lại khi đã khóa theo tên
            jdbc.update("""
                INSERT INTO practice_exams(exam_id,title,level,exam_month,source,minutes_vocab,minutes_grammar,minutes_listening,status,created_by)
                VALUES (?,?,?,?,?,?,?,?,'DRAFT',?)""", examId, parsed.title(), parsed.level(), parsed.examMonth(), parsed.source(),
                    parsed.minutesVocab(), parsed.minutesGrammar(), parsed.minutesListening(), actor);
            saveContent(actor, examId, parsed, staged);
        });
        return detail(examId);
    }

    /** Nhập lại nội dung cho đề còn Nháp và chưa có ai làm: thay toàn bộ câu hỏi và ảnh (giữ file nghe). */
    public Map<String, Object> reimport(UUID actor, UUID examId, MultipartFile excel) {
        requireReimportable(exam(examId, false), examId);   // báo sớm, trước khi tải ảnh
        var parsed = parse(excel);
        requireUniqueTitle(parsed.title(), examId, false);
        var staged = stageImages(examId, parsed);
        writeOrDiscard(staged.values(), () -> {
            requireReimportable(exam(examId, true), examId);   // kiểm lại khi đã khóa dòng đề
            requireUniqueTitle(parsed.title(), examId, true);
            var oldImages = jdbc.queryForList("SELECT storage_key FROM practice_files WHERE exam_id=? AND kind='IMAGE'", String.class, examId);
            jdbc.update("DELETE FROM practice_questions WHERE exam_id=?", examId);
            jdbc.update("DELETE FROM practice_groups WHERE mondai_id IN (SELECT mondai_id FROM practice_mondai WHERE exam_id=?)", examId);
            jdbc.update("DELETE FROM practice_mondai WHERE exam_id=?", examId);
            jdbc.update("DELETE FROM practice_files WHERE exam_id=? AND kind='IMAGE'", examId);
            afterCommit(() -> oldImages.forEach(storage::delete));
            jdbc.update("""
                UPDATE practice_exams SET title=?,level=?,exam_month=?,source=?,minutes_vocab=?,minutes_grammar=?,minutes_listening=?,updated_at=now(),version=version+1
                WHERE exam_id=?""", parsed.title(), parsed.level(), parsed.examMonth(), parsed.source(), parsed.minutesVocab(), parsed.minutesGrammar(), parsed.minutesListening(), examId);
            saveContent(actor, examId, parsed, staged);
        });
        return detail(examId);
    }

    private void requireReimportable(Map<String, Object> e, UUID examId) {
        if (!"DRAFT".equals(e.get("status")) || used(examId)) throw new BusinessException(409, "Chỉ nhập lại được đề đang Nháp và chưa có học viên làm.");
    }

    private PracticeExcel.Exam parse(MultipartFile excel) {
        if (excel == null || excel.isEmpty()) throw new BusinessException(400, "Vui lòng chọn tệp Excel đề.");
        if (excel.getSize() > MAX_EXCEL) throw new BusinessException(413, "Tệp Excel tối đa 25 MB.");
        try (InputStream in = excel.getInputStream()) {
            return PracticeExcel.read(in);
        } catch (PracticeExcel.InvalidFile invalid) {
            throw new InvalidExam(invalid.problems);
        } catch (IOException exception) {
            throw new BusinessException(400, "Không đọc được tệp Excel.");
        }
    }

    /** Lỗi tệp đề theo từng dòng: controller trả danh sách để trang hiện cho học vụ sửa. */
    public static final class InvalidExam extends RuntimeException {
        public final List<PracticeExcel.Problem> problems;
        InvalidExam(List<PracticeExcel.Problem> problems) { super("Tệp đề còn lỗi."); this.problems = problems; }
    }

    /**
     * Cột "Ảnh nhóm" / "Ảnh câu" là ảnh dán trong tệp hoặc link https (tải về): lưu từng ảnh vào kho (ngoài transaction).
     * Gom lỗi theo dòng Excel; còn lỗi thì xóa các ảnh đã lưu và không tạo đề.
     */
    private Map<String, Staged> stageImages(UUID examId, PracticeExcel.Exam parsed) {
        var links = parsed.imageNames();
        var rows = imageRows(parsed);
        var problems = new ArrayList<PracticeExcel.Problem>();
        for (String link : links)
            if (!parsed.embedded().containsKey(link) && !PracticeImageDownloader.isLink(link))
                problems.add(new PracticeExcel.Problem(rows.getOrDefault(link, 0), "Cột ảnh phải là ảnh dán vào ô hoặc đường link bắt đầu bằng https:// (đang ghi \"" + limit(link, 80) + "\")."));
        if (links.size() > MAX_LINKED_IMAGES) problems.add(new PracticeExcel.Problem(0, "Mỗi đề tối đa " + MAX_LINKED_IMAGES + " ảnh."));
        if (!problems.isEmpty()) throw new InvalidExam(problems);

        return stageInParallel(examId, parsed, links, rows);
    }

    /** Kết quả lưu một ảnh: đúng một trong ba trường khác null, hoặc cả ba null nếu bỏ qua vì đã có lỗi hệ thống. */
    private record ImageResult(Staged staged, PracticeExcel.Problem problem, Throwable error) { }

    /**
     * Lưu tối đa {@value #IMAGE_THREADS} ảnh cùng lúc. Luôn chờ mọi luồng xong rồi mới quyết định, để khi có lỗi
     * thì xóa được hết ảnh đã lưu, không sót tệp của luồng còn đang chạy.
     */
    private Map<String, Staged> stageInParallel(UUID examId, PracticeExcel.Exam parsed, Set<String> links, Map<String, Integer> rows) {
        if (links.isEmpty()) return Map.of();
        long deadline = System.nanoTime() + MAX_DOWNLOAD_TIME.toNanos();
        var aborted = new AtomicBoolean();   // lỗi hệ thống (kho lưu trữ hỏng...) thì không làm tiếp các ảnh chưa bắt đầu
        var tooSlow = new PracticeExcel.Problem(0, "Tải ảnh quá lâu. Hãy dùng nơi chứa ảnh nhanh hơn hoặc giảm dung lượng ảnh.");
        var pending = new LinkedHashMap<String, CompletableFuture<ImageResult>>();
        var pool = Executors.newFixedThreadPool(Math.min(IMAGE_THREADS, links.size()));
        try {
            for (String link : links)
                pending.put(link, CompletableFuture.supplyAsync(() -> {
                    if (aborted.get()) return new ImageResult(null, null, null);
                    if (System.nanoTime() > deadline) return new ImageResult(null, tooSlow, null);
                    try { return new ImageResult(stageExcelImage(examId, link, parsed.embedded().get(link)), null, null); }
                    catch (PracticeImageDownloader.Failed failed) { return new ImageResult(null, new PracticeExcel.Problem(rows.getOrDefault(link, 0), failed.getMessage()), null); }
                    catch (Throwable error) { aborted.set(true); return new ImageResult(null, null, error); }
                }, pool));
        } finally {
            pool.shutdown();   // không nhận thêm việc; các việc đã giao vẫn chạy xong
        }

        var staged = new LinkedHashMap<String, Staged>();
        var problems = new LinkedHashSet<PracticeExcel.Problem>();   // theo thứ tự ảnh trong đề; lỗi quá thời gian chỉ ghi một lần
        Throwable error = null;
        for (var entry : pending.entrySet()) {
            var result = entry.getValue().join();
            if (result.staged() != null) staged.put(entry.getKey(), result.staged());
            if (result.problem() != null) problems.add(result.problem());
            if (error == null) error = result.error();
        }
        if (error == null && problems.isEmpty()) return staged;
        staged.values().forEach(f -> storage.delete(f.key()));
        if (error instanceof Error fatal) throw fatal;
        if (error != null) throw (RuntimeException) error;   // stageExcelImage không khai báo lỗi kiểm tra
        throw new InvalidExam(new ArrayList<>(problems));
    }

    /** {@code pasted} là ảnh dán trong tệp Excel; null thì {@code reference} là link cần tải về. */
    private Staged stageExcelImage(UUID examId, String reference, PracticeImageDownloader.Image pasted) {
        var image = pasted != null ? pasted : downloader.download(reference, MAX_IMAGE);
        String name = pasted != null ? "anh-" + reference.substring(reference.indexOf(':') + 1) + "." + image.extension()
                : PracticeImageDownloader.fileName(reference, image.extension());
        UUID fileId = UUID.randomUUID();
        String key = "exam/" + examId + "/" + fileId + "." + image.extension();
        long size = storage.save(key, new java.io.ByteArrayInputStream(image.bytes()), MAX_IMAGE);
        return new Staged(fileId, key, limit(name, 255), image.contentType(), size);
    }

    /** Dòng Excel đầu tiên nhắc tới mỗi ảnh (ảnh nhóm tính theo dòng của câu đầu trong nhóm). */
    private static Map<String, Integer> imageRows(PracticeExcel.Exam parsed) {
        var rows = new HashMap<String, Integer>();
        for (var m : parsed.mondai()) {
            for (var g : m.groups())
                if (g.imageName() != null) m.questions().stream().filter(q -> g.code().equals(q.groupCode())).findFirst()
                        .ifPresent(q -> rows.putIfAbsent(g.imageName(), q.row()));
            for (var q : m.questions()) if (q.imageName() != null) rows.putIfAbsent(q.imageName(), q.row());
        }
        return rows;
    }

    /** Ghi theo lô: mỗi bảng một lượt gửi tới DB thay vì mỗi dòng một lượt. Thứ tự các lô phải theo khóa ngoại. */
    private void saveContent(UUID actor, UUID examId, PracticeExcel.Exam parsed, Map<String, Staged> staged) {
        var files = new ArrayList<Object[]>();
        var imageIds = new HashMap<String, UUID>();
        for (var entry : staged.entrySet()) {
            var f = entry.getValue();
            files.add(fileRow(actor, examId, "IMAGE", f));
            imageIds.put(entry.getKey(), f.fileId());
        }

        var mondaiRows = new ArrayList<Object[]>();
        var groupRows = new ArrayList<Object[]>();
        var questionRows = new ArrayList<Object[]>();
        int mondaiOrder = 0, questionOrder = 0;
        for (var m : parsed.mondai()) {
            UUID mondaiId = UUID.randomUUID();
            mondaiRows.add(new Object[]{mondaiId, examId, m.section(), m.number(), m.instruction(), mondaiOrder++});
            var groupIds = new HashMap<String, UUID>();
            int groupOrder = 0;
            for (var g : m.groups()) {
                UUID groupId = UUID.randomUUID(); groupIds.put(g.code(), groupId);
                groupRows.add(new Object[]{groupId, mondaiId, g.code(), g.passage(), g.imageName() == null ? null : imageIds.get(g.imageName()), groupOrder++});
            }
            for (var q : m.questions()) {
                questionRows.add(new Object[]{UUID.randomUUID(), examId, mondaiId,
                        q.groupCode() == null ? null : groupIds.get(q.groupCode()), q.number(), q.stem(), toJson(q.options()), q.correct(),
                        q.explanation(), q.script(), q.imageName() == null ? null : imageIds.get(q.imageName()), questionOrder++});
            }
        }

        insertAll(FILE_INSERT, files, FILE_TYPES);
        insertAll("INSERT INTO practice_mondai(mondai_id,exam_id,section,number,instruction,sort_order) VALUES (?,?,?,?,?,?)",
                mondaiRows, new int[]{Types.OTHER, Types.OTHER, Types.VARCHAR, Types.INTEGER, Types.VARCHAR, Types.INTEGER});
        insertAll("INSERT INTO practice_groups(group_id,mondai_id,code,passage,image_file_id,sort_order) VALUES (?,?,?,?,?,?)",
                groupRows, new int[]{Types.OTHER, Types.OTHER, Types.VARCHAR, Types.VARCHAR, Types.OTHER, Types.INTEGER});
        insertAll("""
                INSERT INTO practice_questions(question_id,exam_id,mondai_id,group_id,number,stem,options,correct,explanation,script,image_file_id,sort_order)
                VALUES (?,?,?,?,?,?,CAST(? AS jsonb),?,?,?,?,?)""",
                questionRows, new int[]{Types.OTHER, Types.OTHER, Types.OTHER, Types.OTHER, Types.INTEGER, Types.VARCHAR, Types.VARCHAR, Types.INTEGER,
                        Types.VARCHAR, Types.VARCHAR, Types.OTHER, Types.INTEGER});
    }

    /** Khai báo kiểu cột để ô trống (null) không khiến driver phải hỏi DB kiểu của từng tham số. */
    private void insertAll(String sql, List<Object[]> rows, int[] types) {
        if (!rows.isEmpty()) jdbc.batchUpdate(sql, rows, types);
    }

    /** Kiểm tra ảnh (loại khai báo, dung lượng, chữ ký đầu tệp) rồi lưu vào kho. Không ghi DB. */
    private Staged stageImage(UUID examId, MultipartFile file) {
        String type = String.valueOf(file.getContentType()).toLowerCase(Locale.ROOT);
        String ext = IMAGE_TYPES.get(type);
        if (ext == null) throw new BusinessException(400, "Ảnh \"" + file.getOriginalFilename() + "\" phải là PNG, JPG hoặc WEBP.");
        if (file.getSize() > MAX_IMAGE) throw new BusinessException(413, "Ảnh \"" + file.getOriginalFilename() + "\" tối đa 5 MB.");
        UUID fileId = UUID.randomUUID();
        String key = "exam/" + examId + "/" + fileId + "." + ext;
        try (var in = new java.io.BufferedInputStream(file.getInputStream())) {
            if (!PracticeFileTypes.image(ext, PracticeFileTypes.head(in)))
                throw new BusinessException(400, "Ảnh \"" + file.getOriginalFilename() + "\" không đúng định dạng " + ext.toUpperCase(Locale.ROOT) + ".");
            return new Staged(fileId, key, limit(file.getOriginalFilename(), 255), type, storage.save(key, in, MAX_IMAGE));
        } catch (IOException exception) {
            throw new BusinessException(400, "Không đọc được ảnh \"" + file.getOriginalFilename() + "\".");
        }
    }

    private UUID recordFile(UUID actor, UUID examId, String kind, Staged f) {
        jdbc.update(FILE_INSERT, fileRow(actor, examId, kind, f));
        return f.fileId();
    }

    private static Object[] fileRow(UUID actor, UUID examId, String kind, Staged f) {
        return new Object[]{f.fileId(), examId, kind, f.key(), f.name(), f.contentType(), f.size(), actor};
    }

    // ------------------------------------------------------------------ sửa

    @Transactional
    public Map<String, Object> updateInfo(UUID examId, Map<String, Object> body) {
        var e = exam(examId, true);
        expectVersion(e, body);
        String title = text(body.get("title"), 200, true, "tên đề");
        requireUniqueTitle(title, examId, true);
        String level = level(String.valueOf(body.get("level")));
        if (!level.equals(e.get("level")) && used(examId)) throw new BusinessException(409, "Đề đã có học viên làm nên không đổi cấp độ được.");
        LocalDate month = null;
        Object m = body.get("examMonth");
        if (m != null && !String.valueOf(m).isBlank()) {
            try { month = java.time.YearMonth.parse(String.valueOf(m)).atDay(1); } catch (Exception ex) { throw new BusinessException(400, "Tháng thi ghi dạng YYYY-MM."); }
            String monthError = PracticeExcel.examMonthError(month);
            if (monthError != null) throw new BusinessException(400, monthError);
        }
        jdbc.update("UPDATE practice_exams SET title=?,level=?,exam_month=?,source=?,minutes_vocab=?,minutes_grammar=?,minutes_listening=?,updated_at=now(),version=version+1 WHERE exam_id=?",
                title, level, month, text(body.get("source"), 300, false, "nguồn đề"), minutes(body.get("minutesVocab")), minutes(body.get("minutesGrammar")),
                minutes(body.get("minutesListening")), examId);
        return detail(examId);
    }

    /**
     * Sửa một câu. Phải gửi phiên bản đề đang xem (hai người sửa cùng lúc thì người sau nhận 409).
     * Đề đã có học viên làm: chỉ sửa được phần Giải thích; câu hỏi, lựa chọn, đáp án đúng, lời thoại và ảnh giữ nguyên
     * để bài đã nộp vẫn khớp với đề mà học viên đã làm.
     */
    @Transactional
    public Map<String, Object> updateQuestion(UUID examId, UUID questionId, Map<String, Object> body) {
        expectVersion(exam(examId, true), body);
        var rows = jdbc.queryForList("SELECT question_id,correct,stem,script,options::text AS options FROM practice_questions WHERE question_id=? AND exam_id=? FOR UPDATE", questionId, examId);
        if (rows.isEmpty()) throw BusinessException.missing();
        String stem = text(body.get("stem"), 5000, false, "câu hỏi");
        @SuppressWarnings("unchecked") var raw = body.get("options") instanceof List<?> list ? (List<Object>) list : List.of();
        var options = raw.stream().map(o -> o == null ? "" : String.valueOf(o).strip()).toList();
        if (options.size() < 2 || options.size() > 4 || options.stream().anyMatch(String::isEmpty)) throw new BusinessException(400, "Mỗi câu cần 2–4 lựa chọn, không để trống lựa chọn nào.");
        if (options.stream().anyMatch(o -> o.codePointCount(0, o.length()) > PracticeExcel.MAX_OPTION)) throw new BusinessException(400, "Mỗi lựa chọn tối đa " + PracticeExcel.MAX_OPTION + " ký tự.");
        String duplicate = PracticeExcel.duplicateOptionError(options);
        if (duplicate != null) throw new BusinessException(400, duplicate);
        int correct = body.get("correct") instanceof Number n ? n.intValue() : -1;
        if (correct < 1 || correct > options.size()) throw new BusinessException(400, "Đáp án phải là số thứ tự của một lựa chọn.");
        var current = rows.get(0);
        String explanation = text(body.get("explanation"), 5000, false, "giải thích"), script = text(body.get("script"), 10000, false, "lời thoại");
        if (used(examId) && (correct != ((Number) current.get("correct")).intValue() || !options.equals(storedOptions(current.get("options")))
                || !Objects.equals(stem, current.get("stem")) || !Objects.equals(script, current.get("script"))))
            throw new BusinessException(409, USED_LOCK);
        for (String value : concat(stem, explanation, script, options)) {
            String error = PracticeExcel.markup(value);
            if (error != null) throw new BusinessException(400, "Sai cú pháp: " + error);
        }
        jdbc.update("UPDATE practice_questions SET stem=?,options=CAST(? AS jsonb),correct=?,explanation=?,script=? WHERE question_id=?",
                stem, toJson(options), correct, explanation, script, questionId);
        touch(examId);
        return detail(examId);
    }

    /**
     * Đổi / bỏ ảnh của một câu ({@code target=question}) hoặc ảnh dùng chung của đoạn đọc chứa câu đó ({@code target=group}).
     * {@code file == null} là bỏ ảnh. Đề đã có học viên làm thì không đổi được ảnh.
     */
    public Map<String, Object> setImage(UUID actor, UUID examId, UUID questionId, String target, MultipartFile file) {
        if (!"group".equals(target) && !"question".equals(target)) throw BusinessException.invalid();
        exam(examId, false);
        requireUnused(examId);
        Staged next = file == null || file.isEmpty() ? null : stageImage(examId, file);   // lưu ảnh trước, ngoài transaction
        writeOrDiscard(next == null ? List.of() : List.of(next), () -> replaceImage(actor, examId, questionId, "group".equals(target), next));
        return detail(examId);
    }

    private void replaceImage(UUID actor, UUID examId, UUID questionId, boolean group, Staged staged) {
        exam(examId, true);
        requireUnused(examId);   // kiểm lại khi đã khóa dòng đề
        var rows = jdbc.queryForList("SELECT group_id,image_file_id FROM practice_questions WHERE question_id=? AND exam_id=? FOR UPDATE", questionId, examId);
        if (rows.isEmpty()) throw BusinessException.missing();
        UUID groupId = (UUID) rows.get(0).get("group_id");
        if (group && groupId == null) throw new BusinessException(400, "Câu này không thuộc đoạn đọc nào.");
        UUID previous = group ? jdbc.queryForObject("SELECT image_file_id FROM practice_groups WHERE group_id=?", UUID.class, groupId) : (UUID) rows.get(0).get("image_file_id");
        UUID next = staged == null ? null : recordFile(actor, examId, "IMAGE", staged);
        if (group) jdbc.update("UPDATE practice_groups SET image_file_id=? WHERE group_id=?", next, groupId);
        else jdbc.update("UPDATE practice_questions SET image_file_id=? WHERE question_id=?", next, questionId);
        if (previous != null) {
            String oldKey = jdbc.queryForObject("SELECT storage_key FROM practice_files WHERE file_id=?", String.class, previous);
            jdbc.update("DELETE FROM practice_files WHERE file_id=? AND NOT EXISTS (SELECT 1 FROM practice_questions WHERE image_file_id=?) AND NOT EXISTS (SELECT 1 FROM practice_groups WHERE image_file_id=?)",
                    previous, previous, previous);
            afterCommit(() -> { if (jdbc.queryForList("SELECT 1 FROM practice_files WHERE file_id=?", previous).isEmpty()) storage.delete(oldKey); });
        }
        touch(examId);
    }

    /**
     * Tải file nghe theo luồng (không qua multipart nên không vướng giới hạn tải tệp chung của hệ thống).
     * Lưu file vào kho trước, ngoài transaction (có thể mất vài phút với file 200 MB); xong mới khóa dòng đề và ghi DB.
     */
    public Map<String, Object> uploadAudio(UUID actor, UUID examId, String contentType, String fileName, InputStream body) {
        exam(examId, false);
        String type = contentType == null ? "" : contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (!AUDIO_TYPES.contains(type)) throw new BusinessException(400, "File nghe phải là MP3, M4A, WAV hoặc OGG.");
        UUID fileId = UUID.randomUUID();
        String ext = switch (type) { case "audio/wav", "audio/x-wav" -> "wav"; case "audio/ogg" -> "ogg"; case "audio/webm" -> "webm"; case "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"; default -> "mp3"; };
        String key = "exam/" + examId + "/" + fileId + "." + ext;
        var in = new java.io.BufferedInputStream(body);
        try {
            if (!PracticeFileTypes.audio(ext, PracticeFileTypes.head(in))) throw new BusinessException(400, "Nội dung tệp không phải file nghe " + ext.toUpperCase(Locale.ROOT) + ".");
        } catch (IOException exception) { throw new BusinessException(400, "Không đọc được file nghe."); }
        var staged = new Staged(fileId, key, limit(fileName == null || fileName.isBlank() ? "nghe." + ext : fileName, 255), type, storage.save(key, in, MAX_AUDIO));
        writeOrDiscard(List.of(staged), () -> {
            var e = exam(examId, true);
            recordFile(actor, examId, "AUDIO", staged);
            UUID previous = (UUID) e.get("audio_file_id");
            jdbc.update("UPDATE practice_exams SET audio_file_id=?,updated_at=now(),version=version+1 WHERE exam_id=?", fileId, examId);
            // File cũ chỉ xóa khi đề chưa ai làm (lượt cũ có thể đang nghe file đó).
            if (previous != null && !used(examId)) {
                String oldKey = jdbc.queryForObject("SELECT storage_key FROM practice_files WHERE file_id=?", String.class, previous);
                jdbc.update("DELETE FROM practice_files WHERE file_id=?", previous);
                afterCommit(() -> storage.delete(oldKey));
            }
        });
        return detail(examId);
    }

    @Transactional
    public Map<String, Object> publish(UUID examId) {
        exam(examId, true);
        long questions = count("SELECT count(*) FROM practice_questions WHERE exam_id=?", examId);
        if (questions == 0) throw new BusinessException(409, "Đề chưa có câu hỏi nào.");
        long listening = count("SELECT count(*) FROM practice_questions q JOIN practice_mondai m ON m.mondai_id=q.mondai_id WHERE q.exam_id=? AND m.section='LISTENING'", examId);
        Object audio = jdbc.queryForObject("SELECT audio_file_id FROM practice_exams WHERE exam_id=?", Object.class, examId);
        if (listening > 0 && audio == null) throw new BusinessException(409, "Đề có phần Nghe nhưng chưa tải file nghe.");
        jdbc.update("UPDATE practice_exams SET status='PUBLISHED',published_at=coalesce(published_at,now()),updated_at=now(),version=version+1 WHERE exam_id=?", examId);
        return detail(examId);
    }

    @Transactional
    public Map<String, Object> hide(UUID examId) {
        exam(examId, true);
        jdbc.update("UPDATE practice_exams SET status='HIDDEN',updated_at=now(),version=version+1 WHERE exam_id=?", examId);
        return detail(examId);
    }

    /** Chỉ xóa được đề Nháp chưa từng đăng và chưa có ai làm. */
    @Transactional
    public void delete(UUID examId) {
        var e = exam(examId, true);
        if (!"DRAFT".equals(e.get("status")) || e.get("published_at") != null || used(examId))
            throw new BusinessException(409, "Chỉ xóa được đề Nháp chưa từng đăng. Đề đã đăng thì hãy Ẩn.");
        var keys = jdbc.queryForList("SELECT storage_key FROM practice_files WHERE exam_id=?", String.class, examId);
        jdbc.update("DELETE FROM practice_questions WHERE exam_id=?", examId);
        jdbc.update("DELETE FROM practice_groups WHERE mondai_id IN (SELECT mondai_id FROM practice_mondai WHERE exam_id=?)", examId);
        jdbc.update("DELETE FROM practice_mondai WHERE exam_id=?", examId);
        jdbc.update("UPDATE practice_exams SET audio_file_id=NULL WHERE exam_id=?", examId);
        jdbc.update("DELETE FROM practice_files WHERE exam_id=?", examId);
        jdbc.update("DELETE FROM practice_exams WHERE exam_id=?", examId);
        afterCommit(() -> keys.forEach(storage::delete));
    }

    // ------------------------------------------------------------------ tiện ích

    private Map<String, Object> exam(UUID examId, boolean lock) {
        var rows = jdbc.queryForList("SELECT * FROM practice_exams WHERE exam_id=?" + (lock ? " FOR UPDATE" : ""), examId);
        if (rows.isEmpty()) throw BusinessException.missing();
        return rows.get(0);
    }

    private boolean used(UUID examId) {
        return count("SELECT count(*) FROM practice_attempt_answers a JOIN practice_questions q ON q.question_id=a.question_id WHERE q.exam_id=?", examId) > 0;
    }

    private void requireUnused(UUID examId) { if (used(examId)) throw new BusinessException(409, USED_LOCK); }

    private List<?> storedOptions(Object value) {
        try { return json.readValue(String.valueOf(value), List.class); }
        catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
    }

    private long count(String sql,Object... args) { Long n = jdbc.queryForObject(sql, Long.class, args); return n == null ? 0 : n; }

    private void touch(UUID examId) { jdbc.update("UPDATE practice_exams SET updated_at=now(),version=version+1 WHERE exam_id=?", examId); }

    private Map<String, Object> fileView(UUID fileId) {
        var rows = jdbc.queryForList("SELECT original_name,size_bytes,content_type FROM practice_files WHERE file_id=?", fileId);
        if (rows.isEmpty()) return null;
        var out = new LinkedHashMap<String, Object>(); var r = rows.get(0);
        out.put("fileId", fileId); out.put("name", r.get("original_name")); out.put("sizeBytes", r.get("size_bytes")); out.put("url", tokens.path(fileId));
        return out;
    }

    private void expectVersion(Map<String, Object> exam, Map<String, Object> body) {
        if (!(body.get("version") instanceof Number n) || n.longValue() != ((Number) exam.get("version")).longValue()) throw BusinessException.conflict();
    }

    private static String level(String value) {
        String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!PracticeExcel.DEFAULT_MINUTES.containsKey(v)) throw new BusinessException(400, "Cấp độ phải là N5, N4, N3, N2 hoặc N1.");
        return v;
    }

    private static int minutes(Object value) {
        int n = value instanceof Number number ? number.intValue() : -1;
        if (n < 0 || n > 300) throw new BusinessException(400, "Số phút phải từ 0 đến 300.");
        return n;
    }

    private static String text(Object value, int max, boolean required) { return text(value, max, required, null); }

    /** Chữ đã bỏ khoảng trắng đầu/cuối; {@code name} (ví dụ "tên đề") để câu báo lỗi nói rõ ô nào. */
    private static String text(Object value, int max, boolean required, String name) {
        String v = value == null ? null : String.valueOf(value).strip();
        if (v == null || v.isEmpty()) {
            if (required) throw new BusinessException(400, name == null ? "Vui lòng nhập đủ thông tin bắt buộc." : "Vui lòng nhập " + name + ".");
            return null;
        }
        if (v.codePointCount(0, v.length()) > max)
            throw new BusinessException(400, (name == null ? "Nội dung" : Character.toUpperCase(name.charAt(0)) + name.substring(1)) + " tối đa " + max + " ký tự.");
        return v;
    }

    private static List<String> concat(String a, String b, String c, List<String> rest) {
        var all = new ArrayList<String>(); all.add(a); all.add(b); all.add(c); all.addAll(rest); return all;
    }

    private String toJson(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    static String month(Object value) { return value == null ? null : value.toString().substring(0, 7); }

    private static String limit(String value, int max) { return value == null ? null : value.length() <= max ? value : value.substring(0, max); }

    private void afterCommit(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { task.run(); return; }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { task.run(); }
        });
    }
}
