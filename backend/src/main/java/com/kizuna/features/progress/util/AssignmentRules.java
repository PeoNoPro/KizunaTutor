package com.kizuna.features.progress.util;

import com.kizuna.features.progress.dto.SubmissionState;
import com.kizuna.features.progress.entity.AssignmentSubmission;

import java.time.OffsetDateTime;

/**
 * Quy tắc nộp bài / chấm điểm FE-07 (hàm thuần, đã thống nhất với người phụ trách):
 * - Mỗi học viên có MỘT bài nộp cho mỗi bài tập (nội dung + nhiều tệp).
 * - Chưa nộp: được nộp khi còn hạn.
 * - Đã nộp: được SỬA bài nộp (thêm/xóa/thay tệp, sửa nội dung) khi còn hạn và chưa được chấm;
 *   bài không có hạn: sửa được tới khi được chấm. Đã chấm thì khóa.
 * - Quá hạn: gia sư chọn cho mỗi bài tập (allowLate, mặc định bật):
 *   bật → vẫn nộp / sửa được tới khi được chấm, bài nộp sau hạn mang nhãn "Nộp muộn";
 *   tắt → không nộp, không sửa được nữa.
 * - Gia sư chấm sau khi hết hạn (bài không có hạn: chấm lúc nào cũng được); sửa điểm trong REGRADE_DAYS ngày.
 */
public final class AssignmentRules {

    private AssignmentRules() {
    }

    /** Bài đã tới thời gian mở chưa (opensAt null = mở ngay). */
    public static boolean isOpen(OffsetDateTime opensAt, OffsetDateTime now) {
        return opensAt == null || !now.isBefore(opensAt);
    }

    public static boolean dueOver(OffsetDateTime dueDate, OffsetDateTime now) {
        return dueDate != null && now.isAfter(dueDate);
    }

    public static boolean onTime(OffsetDateTime dueDate, OffsetDateTime submittedAt) {
        return dueDate == null || submittedAt == null || !submittedAt.isAfter(dueDate);
    }

    /** Còn nhận bài lúc này không: còn hạn / không có hạn, hoặc quá hạn nhưng gia sư cho nộp muộn. */
    public static boolean acceptsWork(OffsetDateTime dueDate, OffsetDateTime now, boolean allowLate) {
        return allowLate || !dueOver(dueDate, now);
    }

    /**
     * Như trên, có xét lớp đã hoàn thành: khóa học kết thúc thì học viên chỉ còn nộp / sửa bài trong hạn nộp
     * (không nhận nộp muộn nữa, bài không đặt hạn thì đóng luôn) — để bài không mở mãi sau khi khóa đã xong.
     */
    public static boolean acceptsWork(OffsetDateTime dueDate, OffsetDateTime now, boolean allowLate, boolean classCompleted) {
        if (classCompleted) return dueDate != null && !dueOver(dueDate, now);
        return acceptsWork(dueDate, now, allowLate);
    }

    /** Học viên còn nộp / sửa bài được ở lớp này lúc này không (lớp đang học, hoặc đã hoàn thành mà bài còn hạn). */
    public static boolean learnerCanWork(OffsetDateTime dueDate, OffsetDateTime now, boolean allowLate,
                                         boolean readOnly, boolean classCompleted) {
        if (classCompleted) return acceptsWork(dueDate, now, allowLate, true);
        return !readOnly && acceptsWork(dueDate, now, allowLate);
    }

    /** Nộp lần đầu: chưa có bài nộp, chưa chấm, và còn nhận bài (quá hạn chỉ khi cho nộp muộn). */
    public static boolean canSubmit(OffsetDateTime dueDate, OffsetDateTime now, int attempts, boolean graded,
                                    boolean readOnly, boolean allowLate) {
        return !graded && !readOnly && attempts == 0 && acceptsWork(dueDate, now, allowLate);
    }

    /** Như trên với bài cho nộp muộn (mặc định). */
    public static boolean canSubmit(OffsetDateTime dueDate, OffsetDateTime now, int attempts, boolean graded,
                                    boolean readOnly) {
        return canSubmit(dueDate, now, attempts, graded, readOnly, true);
    }

    /** Sửa bài đã nộp: chưa được chấm, và còn hạn (quá hạn vẫn sửa được nếu cho nộp muộn – bài thành "Nộp muộn"). */
    public static boolean canEditSubmission(OffsetDateTime dueDate, OffsetDateTime now, boolean hasSubmission,
                                            boolean graded, boolean readOnly, boolean allowLate) {
        return hasSubmission && !graded && !readOnly && acceptsWork(dueDate, now, allowLate);
    }

    /** Như trên với bài KHÔNG cho nộp muộn (giữ hành vi cũ: quá hạn thì khóa). */
    public static boolean canEditSubmission(OffsetDateTime dueDate, OffsetDateTime now, boolean hasSubmission,
                                            boolean graded, boolean readOnly) {
        return canEditSubmission(dueDate, now, hasSubmission, graded, readOnly, false);
    }

    public static boolean canGrade(OffsetDateTime dueDate, OffsetDateTime now, boolean hasSubmission, boolean graded,
                                   boolean readOnly) {
        if (graded || readOnly || !hasSubmission) return false;
        return dueDate == null || dueOver(dueDate, now);
    }

    /**
     * Mốc cuối cho giờ mở / hạn nộp / giờ đóng đề: hết ngày học buổi cuối của khóa (23:59:59 giờ Việt Nam).
     * courseEnd null (khóa không giới hạn số buổi) → không giới hạn.
     */
    public static OffsetDateTime courseDeadline(java.time.LocalDate courseEnd) {
        return courseEnd == null ? null
                : courseEnd.atTime(23, 59, 59).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime();
    }

    /** time nằm sau ngày kết thúc khóa (null = không đặt / khóa không giới hạn → không vi phạm). */
    public static boolean afterCourseEnd(OffsetDateTime time, java.time.LocalDate courseEnd) {
        return time != null && courseEnd != null && time.isAfter(courseDeadline(courseEnd));
    }

    public static String courseEndLabel(java.time.LocalDate courseEnd) {
        return courseEnd.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    /** Gia sư được sửa điểm bài đã chấm trong chừng này ngày kể từ lần chấm đầu (kể cả khi khóa đã hoàn thành). */
    public static final int REGRADE_DAYS = 3;

    /** Hạn sửa điểm: lần chấm đầu + {@value #REGRADE_DAYS} ngày; null nếu chưa chấm. */
    public static OffsetDateTime regradeDeadline(OffsetDateTime gradedAt) {
        return gradedAt == null ? null : gradedAt.plusDays(REGRADE_DAYS);
    }

    /** Sửa điểm: bài đã chấm, còn trong hạn sửa điểm và lớp còn cho chấm (đang học hoặc đã hoàn thành). */
    public static boolean canRegrade(OffsetDateTime gradedAt, OffsetDateTime now, boolean graded, boolean gradeLocked) {
        return graded && !gradeLocked && gradedAt != null && regradeDeadline(gradedAt).isAfter(now);
    }

    public static SubmissionState state(OffsetDateTime dueDate, OffsetDateTime now, AssignmentSubmission latest) {
        if (latest == null) {
            return dueOver(dueDate, now) ? SubmissionState.OVERDUE_NOT_SUBMITTED : SubmissionState.NOT_SUBMITTED;
        }
        if (latest.isFinalized()) return SubmissionState.GRADED;
        return onTime(dueDate, latest.getSubmittedAt()) ? SubmissionState.ON_TIME : SubmissionState.LATE;
    }
}
