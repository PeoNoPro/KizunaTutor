package com.kizuna.features.practice.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.dto.PracticeImportProblem;
import com.kizuna.features.practice.mapper.PracticeQuestionMapper;
import com.kizuna.features.practice.repository.PracticeExamRepository;
import com.kizuna.features.practice.repository.PracticeFileRepository;
import com.kizuna.features.practice.repository.PracticeQuestionRepository;
import com.kizuna.features.practice.service.PracticeAdminService;
import com.kizuna.features.practice.service.PracticeFileStorage;
import com.kizuna.features.practice.util.PracticeExcel;
import com.kizuna.features.practice.util.PracticeFileTypes;
import com.kizuna.features.practice.util.PracticeImageDownloader;
import com.kizuna.features.practice.util.PracticeMediaTokens;
import com.kizuna.features.practice.util.PracticeValues;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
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
public class PracticeAdminServiceImpl implements PracticeAdminService {
    private static final Map<String, String> STATUS_LABELS = Map.of("DRAFT", "Nháp", "PUBLISHED", "Đã đăng", "HIDDEN", "Đã ẩn");
    private static final Set<String> AUDIO_TYPES = Set.of("audio/mpeg", "audio/mp3", "audio/mp4", "audio/x-m4a", "audio/aac", "audio/wav", "audio/x-wav", "audio/ogg", "audio/webm");
    private static final Map<String, String> IMAGE_TYPES = Map.of("image/png", "png", "image/jpeg", "jpg", "image/webp", "webp");
    private static final long MAX_AUDIO = 200_000_000L, MAX_IMAGE = 5_000_000L, MAX_EXCEL = 25_000_000L;   // Excel có thể chứa ảnh dán

    private final PracticeExamRepository exams;
    private final PracticeQuestionRepository questions;
    private final PracticeFileRepository files;
    private final PracticeQuestionMapper questionMapper;
    private final ObjectMapper json;
    private final PracticeFileStorage storage;
    private final PracticeMediaTokens tokens;
    private final PlatformTransactionManager transactions;
    private final PracticeImageDownloader downloader;
    private static final int MAX_LINKED_IMAGES = 100;
    private static final int IMAGE_THREADS = 5;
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

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String level, String status) {
        String wantedLevel = level == null || level.isBlank() ? null : level(level);
        String wantedStatus = status == null || status.isBlank() ? null : status;
        if (wantedStatus != null && !STATUS_LABELS.containsKey(wantedStatus)) throw BusinessException.invalid();
        return exams.findAll(wantedLevel, wantedStatus).stream().map(PracticeAdminServiceImpl::listItem).toList();
    }

    private static Map<String, Object> listItem(Map<String, Object> r) {
        var out = new LinkedHashMap<String, Object>();
        out.put("examId", r.get("exam_id")); out.put("title", r.get("title")); out.put("level", r.get("level"));
        out.put("examMonth", PracticeValues.month(r.get("exam_month"))); out.put("status", r.get("status")); out.put("statusLabel", STATUS_LABELS.get(r.get("status")));
        out.put("questionCount", r.get("questions")); out.put("listeningCount", r.get("listening"));
        out.put("hasAudio", r.get("has_audio")); out.put("used", ((Number) r.get("answers")).longValue() > 0); out.put("updatedAt", r.get("updated_at"));
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> detail(UUID examId) {
        var e = exam(examId, false);
        var out = new LinkedHashMap<String, Object>();
        out.put("examId", examId); out.put("title", e.get("title")); out.put("level", e.get("level")); out.put("examMonth", PracticeValues.month(e.get("exam_month")));
        out.put("source", e.get("source")); out.put("minutesVocab", e.get("minutes_vocab")); out.put("minutesGrammar", e.get("minutes_grammar"));
        out.put("minutesListening", e.get("minutes_listening")); out.put("status", e.get("status")); out.put("statusLabel", STATUS_LABELS.get(e.get("status")));
        out.put("version", e.get("version")); out.put("publishedAt", e.get("published_at"));
        out.put("used", used(examId));
        var audio = (UUID) e.get("audio_file_id");
        out.put("audio", audio == null ? null : fileView(audio));
        out.put("mondai", questionMapper.byMondai(questions.findByExam(examId), true));
        return out;
    }

    // ------------------------------------------------------------------ tạo / nhập lại

    /** Câu báo khi tên đề đã có (dùng cho tạo đề, nhập lại đề và sửa tên đề). */
    private static String duplicateTitleMessage(String title) { return "Đã có đề \"" + title.strip() + "\". Vui lòng đặt tên khác."; }

    /**
     * Tên đề không được trùng đề khác (kể cả đề đang Ẩn).
     * {@code lock}: gọi trong transaction ghi thì khóa theo tên để hai người tạo cùng tên một lúc không lọt.
     */
    private void requireUniqueTitle(String title, UUID exceptExamId, boolean lock) {
        if (title == null || title.isBlank()) return;
        if (lock) exams.lockTitle(title);
        if (exams.titleExists(title, exceptExamId)) throw new BusinessException(400, duplicateTitleMessage(title));
    }

    private static PracticeExamRepository.Info info(PracticeExcel.Exam e) {
        return new PracticeExamRepository.Info(e.title(), e.level(), e.examMonth(), e.source(), e.minutesVocab(), e.minutesGrammar(), e.minutesListening());
    }

    @Override
    public Map<String, Object> create(UUID actor, MultipartFile excel) {
        var parsed = parse(excel);
        requireUniqueTitle(parsed.title(), null, false);   // báo sớm, trước khi tải ảnh
        UUID examId = UUID.randomUUID();
        var staged = stageImages(examId, parsed);   // tải và lưu ảnh trước, ngoài transaction
        writeOrDiscard(staged.values(), () -> {
            requireUniqueTitle(parsed.title(), null, true);   // kiểm lại khi đã khóa theo tên
            exams.insertDraft(examId, info(parsed), actor);
            saveContent(actor, examId, parsed, staged);
        });
        return detail(examId);
    }

    @Override
    public Map<String, Object> reimport(UUID actor, UUID examId, MultipartFile excel) {
        requireReimportable(exam(examId, false), examId);   // báo sớm, trước khi tải ảnh
        var parsed = parse(excel);
        requireUniqueTitle(parsed.title(), examId, false);
        var staged = stageImages(examId, parsed);
        writeOrDiscard(staged.values(), () -> {
            requireReimportable(exam(examId, true), examId);   // kiểm lại khi đã khóa dòng đề
            requireUniqueTitle(parsed.title(), examId, true);
            var oldImages = files.imageKeys(examId);
            questions.deleteByExam(examId);
            files.deleteImages(examId);
            afterCommit(() -> oldImages.forEach(storage::delete));
            exams.updateInfo(examId, info(parsed));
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

    /**
     * Cột "Ảnh nhóm" / "Ảnh câu" là ảnh dán trong tệp hoặc link https (tải về): lưu từng ảnh vào kho (ngoài transaction).
     * Gom lỗi theo dòng Excel; còn lỗi thì xóa các ảnh đã lưu và không tạo đề.
     */
    private Map<String, Staged> stageImages(UUID examId, PracticeExcel.Exam parsed) {
        var links = parsed.imageNames();
        var rows = imageRows(parsed);
        var problems = new ArrayList<PracticeImportProblem>();
        for (String link : links)
            if (!parsed.embedded().containsKey(link) && !PracticeImageDownloader.isLink(link))
                problems.add(new PracticeImportProblem(rows.getOrDefault(link, 0), "Cột ảnh phải là ảnh dán vào ô hoặc đường link bắt đầu bằng https:// (đang ghi \"" + limit(link, 80) + "\")."));
        if (links.size() > MAX_LINKED_IMAGES) problems.add(new PracticeImportProblem(0, "Mỗi đề tối đa " + MAX_LINKED_IMAGES + " ảnh."));
        if (!problems.isEmpty()) throw new InvalidExam(problems);

        return stageInParallel(examId, parsed, links, rows);
    }

    /** Kết quả lưu một ảnh: đúng một trong ba trường khác null, hoặc cả ba null nếu bỏ qua vì đã có lỗi hệ thống. */
    private record ImageResult(Staged staged, PracticeImportProblem problem, Throwable error) { }

    /**
     * Lưu tối đa {@value #IMAGE_THREADS} ảnh cùng lúc. Luôn chờ mọi luồng xong rồi mới quyết định, để khi có lỗi
     * thì xóa được hết ảnh đã lưu, không sót tệp của luồng còn đang chạy.
     */
    private Map<String, Staged> stageInParallel(UUID examId, PracticeExcel.Exam parsed, Set<String> links, Map<String, Integer> rows) {
        if (links.isEmpty()) return Map.of();
        long deadline = System.nanoTime() + MAX_DOWNLOAD_TIME.toNanos();
        var aborted = new AtomicBoolean();   // lỗi hệ thống (kho lưu trữ hỏng...) thì không làm tiếp các ảnh chưa bắt đầu
        var tooSlow = new PracticeImportProblem(0, "Tải ảnh quá lâu. Hãy dùng nơi chứa ảnh nhanh hơn hoặc giảm dung lượng ảnh.");
        var pending = new LinkedHashMap<String, CompletableFuture<ImageResult>>();
        var pool = Executors.newFixedThreadPool(Math.min(IMAGE_THREADS, links.size()));
        try {
            for (String link : links)
                pending.put(link, CompletableFuture.supplyAsync(() -> {
                    if (aborted.get()) return new ImageResult(null, null, null);
                    if (System.nanoTime() > deadline) return new ImageResult(null, tooSlow, null);
                    try { return new ImageResult(stageExcelImage(examId, link, parsed.embedded().get(link)), null, null); }
                    catch (PracticeImageDownloader.Failed failed) { return new ImageResult(null, new PracticeImportProblem(rows.getOrDefault(link, 0), failed.getMessage()), null); }
                    catch (Throwable error) { aborted.set(true); return new ImageResult(null, null, error); }
                }, pool));
        } finally {
            pool.shutdown();   // không nhận thêm việc; các việc đã giao vẫn chạy xong
        }

        var staged = new LinkedHashMap<String, Staged>();
        var problems = new LinkedHashSet<PracticeImportProblem>();   // theo thứ tự ảnh trong đề; lỗi quá thời gian chỉ ghi một lần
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
        var fileRows = new ArrayList<Object[]>();
        var imageIds = new HashMap<String, UUID>();
        for (var entry : staged.entrySet()) {
            var f = entry.getValue();
            fileRows.add(fileRow(actor, examId, "IMAGE", f));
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

        files.insertAll(fileRows);
        questions.insertMondai(mondaiRows);
        questions.insertGroups(groupRows);
        questions.insertQuestions(questionRows);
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
        files.insert(fileRow(actor, examId, kind, f));
        return f.fileId();
    }

    private static Object[] fileRow(UUID actor, UUID examId, String kind, Staged f) {
        return new Object[]{f.fileId(), examId, kind, f.key(), f.name(), f.contentType(), f.size(), actor};
    }

    // ------------------------------------------------------------------ sửa

    @Override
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
        exams.updateInfo(examId, new PracticeExamRepository.Info(title, level, month, text(body.get("source"), 300, false, "nguồn đề"),
                minutes(body.get("minutesVocab")), minutes(body.get("minutesGrammar")), minutes(body.get("minutesListening"))));
        return detail(examId);
    }

    /**
     * Sửa một câu. Phải gửi phiên bản đề đang xem (hai người sửa cùng lúc thì người sau nhận 409).
     * Đề đã có học viên làm: chỉ sửa được phần Giải thích; câu hỏi, lựa chọn, đáp án đúng, lời thoại và ảnh giữ nguyên
     * để bài đã nộp vẫn khớp với đề mà học viên đã làm.
     */
    @Override
    @Transactional
    public Map<String, Object> updateQuestion(UUID examId, UUID questionId, Map<String, Object> body) {
        expectVersion(exam(examId, true), body);
        var current = questions.findForUpdate(examId, questionId).orElseThrow(BusinessException::missing);
        String stem = text(body.get("stem"), 5000, false, "câu hỏi");
        @SuppressWarnings("unchecked") var raw = body.get("options") instanceof List<?> list ? (List<Object>) list : List.of();
        var options = raw.stream().map(o -> o == null ? "" : String.valueOf(o).strip()).toList();
        if (options.size() < 2 || options.size() > 4 || options.stream().anyMatch(String::isEmpty)) throw new BusinessException(400, "Mỗi câu cần 2–4 lựa chọn, không để trống lựa chọn nào.");
        if (options.stream().anyMatch(o -> o.codePointCount(0, o.length()) > PracticeExcel.MAX_OPTION)) throw new BusinessException(400, "Mỗi lựa chọn tối đa " + PracticeExcel.MAX_OPTION + " ký tự.");
        String duplicate = PracticeExcel.duplicateOptionError(options);
        if (duplicate != null) throw new BusinessException(400, duplicate);
        int correct = body.get("correct") instanceof Number n ? n.intValue() : -1;
        if (correct < 1 || correct > options.size()) throw new BusinessException(400, "Đáp án phải là số thứ tự của một lựa chọn.");
        String explanation = text(body.get("explanation"), 5000, false, "giải thích"), script = text(body.get("script"), 10000, false, "lời thoại");
        boolean used = used(examId);
        // Số lựa chọn theo phần thi và nội dung tiếng Nhật: chỉ kiểm khi còn sửa được nội dung
        // (đề đã có người làm thì nội dung giữ nguyên như lúc học viên làm, kể cả dữ liệu cũ nhập trước khi có luật này).
        if (!used) {
            String section = (String) current.get("section");
            String rule = PracticeExcel.optionCountError(section, options.size());
            if (rule == null) rule = PracticeExcel.japaneseContentError(section, stem, options);
            if (rule != null) throw new BusinessException(400, rule);
        }
        if (used && (correct != ((Number) current.get("correct")).intValue() || !options.equals(storedOptions(current.get("options")))
                || !Objects.equals(stem, current.get("stem")) || !Objects.equals(script, current.get("script"))))
            throw new BusinessException(409, USED_LOCK);
        for (String value : concat(stem, explanation, script, options)) {
            String error = PracticeExcel.markup(value);
            if (error != null) throw new BusinessException(400, "Sai cú pháp: " + error);
        }
        questions.updateQuestion(questionId, stem, toJson(options), correct, explanation, script);
        touch(examId);
        return detail(examId);
    }

    /**
     * Đổi / bỏ ảnh của một câu ({@code target=question}) hoặc ảnh dùng chung của đoạn đọc chứa câu đó ({@code target=group}).
     * {@code file == null} là bỏ ảnh. Đề đã có học viên làm thì không đổi được ảnh.
     */
    @Override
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
        var question = questions.findImagesForUpdate(examId, questionId).orElseThrow(BusinessException::missing);
        UUID groupId = (UUID) question.get("group_id");
        if (group && groupId == null) throw new BusinessException(400, "Câu này không thuộc đoạn đọc nào.");
        UUID previous = group ? questions.groupImage(groupId) : (UUID) question.get("image_file_id");
        UUID next = staged == null ? null : recordFile(actor, examId, "IMAGE", staged);
        if (group) questions.setGroupImage(groupId, next);
        else questions.setQuestionImage(questionId, next);
        if (previous != null) removeUnusedImage(previous);
        touch(examId);
    }

    private void removeUnusedImage(UUID fileId) {
        String oldKey = files.storageKey(fileId);
        files.deleteIfUnused(fileId);
        afterCommit(() -> { if (!files.exists(fileId)) storage.delete(oldKey); });
    }

    /**
     * Tải file nghe theo luồng (không qua multipart nên không vướng giới hạn tải tệp chung của hệ thống).
     * Lưu file vào kho trước, ngoài transaction (có thể mất vài phút với file 200 MB); xong mới khóa dòng đề và ghi DB.
     */
    @Override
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
            exams.setAudio(examId, fileId);
            // File cũ chỉ xóa khi đề chưa ai làm (lượt cũ có thể đang nghe file đó).
            if (previous != null && !used(examId)) {
                String oldKey = files.storageKey(previous);
                files.delete(previous);
                afterCommit(() -> storage.delete(oldKey));
            }
        });
        return detail(examId);
    }

    @Override
    @Transactional
    public Map<String, Object> publish(UUID examId) {
        exam(examId, true);
        if (questions.countByExam(examId) == 0) throw new BusinessException(409, "Đề chưa có câu hỏi nào.");
        long listening = questions.countListening(examId);
        Object audio = exams.audioFileId(examId);
        if (listening > 0 && audio == null) throw new BusinessException(409, "Đề có phần Nghe nhưng chưa tải file nghe.");
        exams.publish(examId);
        return detail(examId);
    }

    @Override
    @Transactional
    public Map<String, Object> hide(UUID examId) {
        exam(examId, true);
        exams.hide(examId);
        return detail(examId);
    }

    @Override
    @Transactional
    public void delete(UUID examId) {
        exam(examId, true);   // khóa dòng đề: học viên đang bắt đầu bài phải đợi
        // Xóa được ở mọi trạng thái nếu chưa học viên nào làm; đã có người làm thì phải giữ lịch sử, chỉ được Ẩn.
        if (used(examId))
            throw new BusinessException(409, "Đề đã có học viên làm nên không xóa được (để giữ lịch sử và điểm của học viên). Hãy Ẩn đề.");
        var keys = files.allKeys(examId);
        questions.deleteByExam(examId);
        exams.clearAudio(examId);
        files.deleteByExam(examId);
        exams.delete(examId);
        afterCommit(() -> keys.forEach(storage::delete));
    }

    // ------------------------------------------------------------------ tiện ích

    private Map<String, Object> exam(UUID examId, boolean lock) {
        return exams.findById(examId, lock).orElseThrow(BusinessException::missing);
    }

    private boolean used(UUID examId) { return exams.countAnswers(examId) > 0; }

    private void requireUnused(UUID examId) { if (used(examId)) throw new BusinessException(409, USED_LOCK); }

    private List<?> storedOptions(Object value) {
        try { return json.readValue(String.valueOf(value), List.class); }
        catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
    }

    private void touch(UUID examId) { exams.touch(examId); }

    private Map<String, Object> fileView(UUID fileId) {
        var found = files.findInfo(fileId);
        if (found.isEmpty()) return null;
        var out = new LinkedHashMap<String, Object>(); var r = found.get();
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

    private static String limit(String value, int max) { return value == null ? null : value.length() <= max ? value : value.substring(0, max); }

    private void afterCommit(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { task.run(); return; }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { task.run(); }
        });
    }
}
