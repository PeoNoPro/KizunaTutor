package com.kizuna.features.admin.service;
import java.util.UUID;
/** Public service boundary consumed by booking; no cross-feature repository access. */
public interface BookingPolicySnapshotProvider {
    Snapshot lockCurrent();
    /** Như lockCurrent nhưng trả về rỗng (không ném lỗi) khi cấu hình thiếu hoặc lệch; phải gọi trong transaction có sẵn. */
    java.util.Optional<Snapshot> tryLockCurrent();
    /** Đọc cấu hình hiện hành (không khóa) cho trang công khai; rỗng khi cấu hình thiếu hoặc lệch. */
    java.util.Optional<Snapshot> current();
    record Snapshot(UUID revisionId,int durationMinutes,int minAdvanceHours) { }
}
