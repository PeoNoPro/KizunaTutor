package com.kizuna.features.verification.service.impl;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.features.verification.dto.request.SubmitVerificationRequest;
import com.kizuna.features.verification.dto.request.UpdateVerificationProfileRequest;
import com.kizuna.features.verification.dto.response.TutorVerificationResponse;
import com.kizuna.features.verification.dto.response.VerificationDocumentResponse;
import com.kizuna.features.verification.entity.CredentialType;
import com.kizuna.features.verification.entity.TutorCredential;
import com.kizuna.features.verification.entity.TutorCredentialStatus;
import com.kizuna.features.verification.repository.TutorCredentialRepository;
import com.kizuna.features.verification.repository.VerificationTutorRepository;
import com.kizuna.features.verification.service.CurrentUserProvider;
import com.kizuna.features.verification.service.DocumentFile;
import com.kizuna.features.verification.service.TutorVerificationService;
import com.kizuna.features.verification.service.VerificationDocumentStorage;
import com.kizuna.features.verification.service.VerificationException;
import com.kizuna.features.verification.service.VerificationStateMachine;
import com.kizuna.features.verification.service.VerificationViewAssembler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.kizuna.features.verification.dto.request.SubmitProfileUpdateRequest;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import com.kizuna.features.verification.repository.TutorVerificationHistoryRepository;
import com.kizuna.features.verification.service.ProfileUpdateTimeline;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TutorVerificationServiceImpl implements TutorVerificationService {

    public static final String MSG_SAVED = "Đã cập nhật thông tin xác minh. Vui lòng nộp hồ sơ khi đã sẵn sàng.";
    public static final String MSG_SUBMITTED =
            "Đã nộp hồ sơ xác minh thành công. Cán bộ học vụ sẽ thẩm định và phản hồi cho bạn qua email.";
    public static final String MSG_APPROVED_SAVED = "Đã lưu thông tin hồ sơ.";
    public static final String MSG_UPDATE_SUBMITTED =
            "Đã gửi yêu cầu cập nhật hồ sơ. Hồ sơ vẫn giữ trạng thái đã phê duyệt trong lúc cán bộ học vụ thẩm định.";
    public static final String MSG_NO_CHANGES =
            "Chưa có thay đổi cần thẩm định. Hãy chọn trình độ JLPT mới, tải lên giấy tờ mới hoặc chọn giấy tờ cần gỡ.";
    public static final String MSG_REMOVE_ONLY_VERIFIED =
            "Chỉ giấy tờ đã xác minh mới cần gửi đề nghị gỡ; giấy tờ mới bạn có thể gỡ trực tiếp.";
    public static final String MSG_REMOVE_KEEPS_REQUIRED =
            "Hồ sơ cần giữ đủ căn cước công dân (mặt trước và mặt sau) và ít nhất một chứng chỉ năng lực tiếng Nhật. "
                    + "Hãy tải lên giấy tờ thay thế trước khi gỡ.";
    public static final String MSG_PHONE_INVALID = "Số điện thoại không hợp lệ (ví dụ 0912345678).";
    private static final int MAX_TITLE_LENGTH = 150;
    private static final int MAX_NOTE_LENGTH = 1000;

    private final VerificationTutorRepository tutorRepository;
    private final TutorCredentialRepository credentialRepository;
    private final VerificationDocumentStorage storage;
    private final VerificationStateMachine stateMachine;
    private final VerificationViewAssembler assembler;
    private final CurrentUserProvider currentUserProvider;
    private final TutorVerificationHistoryRepository historyRepository;

    /** FE-12 (thêm 2026-11-13): thông báo tự động trong ứng dụng. Không bắt buộc, nên test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.notification.service.NotificationEvents notificationEvents;

    /** FE-17: chặn số điện thoại đã thuộc tài khoản khác (quy tắc chung PhoneNumbers). Không bắt buộc để test dựng tay vẫn chạy. */
    private com.kizuna.core.repository.UserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setUserRepository(com.kizuna.core.repository.UserRepository userRepository) {
        this.userRepository = userRepository;
    }


    @Override
    @Transactional(readOnly = true)
    public TutorVerificationResponse getMyVerification() {
        Tutor tutor = tutorRepository.findWithUserByUserId(currentUserId())
                .orElseThrow(VerificationException::notFound);
        return assembler.build(tutor, false);
    }

    /**
     * Ghi đè toàn bộ thông tin xác minh theo biểu mẫu; giá trị trống được lưu là trống.
     * Họ tên trống được giữ nguyên vì tài khoản luôn phải có họ tên.
     */
    @Override
    @Transactional
    public TutorVerificationResponse updateProfile(UpdateVerificationProfileRequest request) {
        Tutor tutor = lockTutorForProfile();
        if (isApproved(tutor)) {
            return updateApprovedProfile(tutor, request);
        }
        if (request.getDateOfBirth() != null && !VerificationViewAssembler.isAdult(request.getDateOfBirth())) {
            throw VerificationException.validation(null, Map.of("dateOfBirth", "Gia sư cần đủ 18 tuổi trở lên."));
        }
        // FE-17: ngày sinh hợp lý và số năm kinh nghiệm không vượt quá số năm kể từ khi đủ 18 tuổi
        if (VerificationViewAssembler.isTooOld(request.getDateOfBirth())) {
            throw VerificationException.validation(null, Map.of("dateOfBirth", VerificationViewAssembler.MSG_TOO_OLD));
        }
        requireExperienceFitsAge(request.getDateOfBirth(), request.getExperienceYears());
        String fullName = trimToNull(request.getFullName());
        if (fullName != null) {
            if (fullName.length() < 2) {
                throw VerificationException.validation(null, Map.of("fullName", "Họ tên cần tối thiểu 2 ký tự."));
            }
            if (!VerificationViewAssembler.isLettersOnlyName(fullName)) {
                throw VerificationException.validation(null, Map.of("fullName", VerificationViewAssembler.MSG_NAME_LETTERS));
            }
            tutor.getUser().setFullName(fullName);
        }
        String phone = trimToNull(request.getPhone());
        validatePhone(tutor, phone);
        tutor.setPhone(phone);
        tutor.setDateOfBirth(request.getDateOfBirth());
        tutor.setAddress(trimToNull(request.getAddress()));
        tutor.setBio(trimToNull(request.getBio()));
        tutor.setExperienceYears(request.getExperienceYears() != null ? request.getExperienceYears().shortValue() : (short) 0);
        tutor.setHighestJlptLevel(trimToNull(request.getHighestJlptLevel()));
        tutorRepository.save(tutor);
        return assembler.build(tutor, false).toBuilder().message(MSG_SAVED).build();
    }

    /**
     * Hồ sơ đã phê duyệt: chỉ sửa phần chuyên môn — giới thiệu, số năm kinh nghiệm — và lưu ngay, không cần thẩm định lại.
     * FE-17: thông tin cá nhân (họ tên, ngày sinh, số điện thoại, địa chỉ) giữ nguyên; đổi JLPT, giấy tờ phải gửi yêu cầu cập nhật.
     */
    private TutorVerificationResponse updateApprovedProfile(Tutor tutor, UpdateVerificationProfileRequest request) {
        String bio = trimToNull(request.getBio());
        if (bio == null || bio.length() < VerificationViewAssembler.MIN_BIO_LENGTH) {
            throw VerificationException.validation(null, Map.of("bio", "Vui lòng viết phần giới thiệu tối thiểu 20 ký tự."));
        }
        requireExperienceFitsAge(tutor.getDateOfBirth(), request.getExperienceYears());
        tutor.setBio(bio);
        tutor.setExperienceYears(request.getExperienceYears() != null ? request.getExperienceYears().shortValue() : (short) 0);
        tutorRepository.save(tutor);
        return assembler.build(tutor, false).toBuilder().message(MSG_APPROVED_SAVED).build();
    }

    /**
     * Gia sư đã phê duyệt gửi yêu cầu cập nhật: trình độ JLPT mới và/hoặc giấy tờ mới tải lên (đang "Chờ thẩm định").
     * Hồ sơ vẫn giữ "Đã phê duyệt"; cán bộ học vụ chấp nhận thì JLPT mới và giấy tờ mới mới có hiệu lực.
     */
    @Override
    @Transactional
    public TutorVerificationResponse submitProfileUpdate(SubmitProfileUpdateRequest request) {
        Tutor tutor = tutorRepository.findLockedByUserId(currentUserId())
                .orElseThrow(VerificationException::notFound);
        if (!isApproved(tutor)) {
            throw VerificationException.locked();
        }
        if (hasPendingUpdate(tutor)) {
            throw VerificationException.updatePending();
        }
        String jlpt = trimToNull(request == null ? null : request.getHighestJlptLevel());
        if (jlpt != null) {
            jlpt = jlpt.toUpperCase(Locale.ROOT);
            if (!jlpt.matches("N[1-5]")) {
                throw VerificationException.validation(null, Map.of("highestJlptLevel", "Trình độ JLPT không hợp lệ."));
            }
        }
        String note = trimToNull(request == null ? null : request.getNote());
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            throw VerificationException.validation(null, Map.of("note", "Ghi chú tối đa 1.000 ký tự."));
        }
        boolean jlptChanged = jlpt != null && !jlpt.equalsIgnoreCase(tutor.getHighestJlptLevel());
        List<TutorCredential> credentials = credentialRepository.findByTutor_TutorIdOrderByUploadedAtAsc(tutor.getTutorId());
        List<TutorCredential> removed = removedDocuments(credentials,
                request == null ? null : request.getRemovedDocumentIds());
        if (!jlptChanged && countNewDocuments(tutor) == 0 && removed.isEmpty()) {
            throw VerificationException.validation(MSG_NO_CHANGES, Map.of("highestJlptLevel", MSG_NO_CHANGES));
        }
        if (!removed.isEmpty()) {
            requireRequiredDocumentsAfterRemoval(credentials, removed);
        }
        stateMachine.submitProfileUpdate(tutor, jlptChanged ? jlpt : null, note, removed.stream()
                .map(c -> new ProfileUpdateTimeline.RemovedDocument(c.getCredentialId(), c.getTitle())).toList());
        return assembler.build(tutor, false).toBuilder().message(MSG_UPDATE_SUBMITTED).build();
    }

    /**
     * Giấy tờ gia sư đề nghị gỡ: phải thuộc hồ sơ và đã được xác minh
     * (giấy tờ mới hoặc không được chấp nhận thì gỡ trực tiếp, không cần thẩm định).
     */
    private static List<TutorCredential> removedDocuments(List<TutorCredential> credentials, List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, TutorCredential> byId = new LinkedHashMap<>();
        credentials.forEach(c -> byId.put(c.getCredentialId(), c));
        List<TutorCredential> removed = new java.util.ArrayList<>();
        for (UUID id : new java.util.LinkedHashSet<>(ids)) {
            TutorCredential credential = id == null ? null : byId.get(id);
            if (credential == null) {
                throw VerificationException.notFound();
            }
            if (credential.getVerifiedStatus() != TutorCredentialStatus.VERIFIED) {
                throw VerificationException.validation(MSG_REMOVE_ONLY_VERIFIED,
                        Map.of("removedDocumentIds", MSG_REMOVE_ONLY_VERIFIED));
            }
            removed.add(credential);
        }
        return removed;
    }

    /**
     * Sau khi gỡ, hồ sơ (giấy tờ đã xác minh còn lại + giấy tờ mới gửi kèm) vẫn phải có
     * giấy tờ tùy thân và chứng chỉ năng lực tiếng Nhật.
     * 2026-12-10: nếu đề nghị gỡ có giấy tờ tùy thân thì phải còn đủ mặt trước + mặt sau
     * (ít nhất {@link VerificationViewAssembler#MIN_IDENTITY_DOCUMENTS}, như điều kiện nộp hồ sơ). Không gỡ giấy tờ
     * tùy thân thì chỉ cần còn ít nhất một, để hồ sơ duyệt trước FE-17 (CCCD một tệp) vẫn gỡ được giấy tờ khác.
     */
    private void requireRequiredDocumentsAfterRemoval(List<TutorCredential> credentials, List<TutorCredential> removed) {
        Set<UUID> available = storage.availableIds(credentials);
        Set<UUID> removedIds = new java.util.HashSet<>();
        removed.forEach(c -> removedIds.add(c.getCredentialId()));
        List<TutorCredential> remaining = credentials.stream()
                .filter(c -> !removedIds.contains(c.getCredentialId()))
                .filter(c -> c.getVerifiedStatus() == TutorCredentialStatus.VERIFIED
                        || c.getVerifiedStatus() == TutorCredentialStatus.PENDING)
                .filter(c -> available.contains(c.getCredentialId()))
                .toList();
        boolean removingIdentity = removed.stream()
                .anyMatch(c -> c.getCredentialType() != null && c.getCredentialType().isIdentity());
        long identityLeft = remaining.stream()
                .filter(c -> c.getCredentialType() != null && c.getCredentialType().isIdentity())
                .count();
        boolean hasIdentity = identityLeft >= (removingIdentity ? VerificationViewAssembler.MIN_IDENTITY_DOCUMENTS : 1);
        boolean hasJapanese = remaining.stream()
                .anyMatch(c -> c.getCredentialType() != null && c.getCredentialType().isJapaneseProficiency());
        if (!hasIdentity || !hasJapanese) {
            throw VerificationException.validation(MSG_REMOVE_KEEPS_REQUIRED,
                    Map.of("removedDocumentIds", MSG_REMOVE_KEEPS_REQUIRED));
        }
    }

    /** Giấy tờ mới (đang "Chờ thẩm định") còn xem được tệp. */
    private long countNewDocuments(Tutor tutor) {
        List<TutorCredential> credentials = credentialRepository.findByTutor_TutorIdOrderByUploadedAtAsc(tutor.getTutorId());
        Set<UUID> available = storage.availableIds(credentials);
        return credentials.stream()
                .filter(c -> c.getVerifiedStatus() == TutorCredentialStatus.PENDING && available.contains(c.getCredentialId()))
                .count();
    }

    @Override
    @Transactional
    public VerificationDocumentResponse addDocument(String type, String title, MultipartFile file) {
        Tutor tutor = lockTutorForDocuments();
        CredentialType credentialType = parseType(type, true);
        String cleanTitle = validTitle(title, true);
        VerificationDocumentStorage.ValidatedDocument document = storage.validate(file);
        rejectDuplicate(tutor, null, cleanTitle, document.content());
        TutorCredential credential = TutorCredential.builder()
                .tutor(tutor)
                .credentialType(credentialType)
                .title(cleanTitle)
                .storageKey(document.key())
                .verifiedStatus(TutorCredentialStatus.PENDING)
                .uploadedAt(OffsetDateTime.now())
                .build();
        TutorCredential saved = credentialRepository.save(credential);
        storage.saveContent(saved.getCredentialId(), document.key(), document.content());
        return assembler.document(saved);
    }

    @Override
    @Transactional
    public VerificationDocumentResponse updateDocument(UUID documentId, String type, String title, MultipartFile file) {
        Tutor tutor = lockTutorForDocuments();
        TutorCredential credential = credentialRepository.findByCredentialIdAndTutor_TutorId(documentId, tutor.getTutorId())
                .orElseThrow(VerificationException::notFound);
        requireChangeableDocument(tutor, credential);
        CredentialType credentialType = parseType(type, false);
        if (credentialType != null) {
            credential.setCredentialType(credentialType);
        }
        String cleanTitle = validTitle(title, false);
        if (cleanTitle != null) {
            credential.setTitle(cleanTitle);
        }
        VerificationDocumentStorage.ValidatedDocument document = null;
        if (file != null && !file.isEmpty()) {
            document = storage.validate(file);
            rejectDuplicate(tutor, credential.getCredentialId(), credential.getTitle(), document.content());
            storage.deleteLegacyAfterCommit(credential.getStorageKey());
            credential.setStorageKey(document.key());
            credential.setVerifiedStatus(TutorCredentialStatus.PENDING);
            credential.setRejectionReason(null);
            credential.setUploadedAt(OffsetDateTime.now());
        }
        TutorCredential saved = credentialRepository.save(credential);
        if (document != null) {
            storage.saveContent(saved.getCredentialId(), document.key(), document.content());
        }
        return assembler.document(saved);
    }

    /**
     * FE-17 (FR-028): chặn tệp trùng nội dung với giấy tờ khác của chính hồ sơ này (trình duyệt cũng kiểm tra,
     * đây là lớp chặn khi gọi thẳng API). excludeId = giấy tờ đang được thay tệp.
     */
    private void rejectDuplicate(Tutor tutor, UUID excludeId, String newTitle, byte[] content) {
        List<TutorCredential> others = credentialRepository.findByTutor_TutorIdOrderByUploadedAtAsc(tutor.getTutorId())
                .stream()
                .filter(c -> excludeId == null || !excludeId.equals(c.getCredentialId()))
                .toList();
        storage.findIdentical(others, content).ifPresent(same -> {
            throw VerificationException.duplicateFile(newTitle, same.getTitle());
        });
    }

    @Override
    @Transactional
    public void removeDocument(UUID documentId) {
        Tutor tutor = lockTutorForDocuments();
        TutorCredential credential = credentialRepository.findByCredentialIdAndTutor_TutorId(documentId, tutor.getTutorId())
                .orElseThrow(VerificationException::notFound);
        requireChangeableDocument(tutor, credential);
        credentialRepository.delete(credential);
        storage.deleteLegacyAfterCommit(credential.getStorageKey());
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentFile loadMyDocumentFile(UUID documentId) {
        Tutor tutor = tutorRepository.findWithUserByUserId(currentUserId())
                .orElseThrow(VerificationException::notFound);
        TutorCredential credential = credentialRepository.findByCredentialIdAndTutor_TutorId(documentId, tutor.getTutorId())
                .orElseThrow(VerificationException::notFound);
        return toDocumentFile(credential, storage);
    }

    @Override
    @Transactional
    public TutorVerificationResponse submit(SubmitVerificationRequest request) {
        Tutor tutor = tutorRepository.findLockedByUserId(currentUserId())
                .orElseThrow(VerificationException::notFound);
        // FE-16: hồ sơ bị từ chối được nộp lại khi đã hết thời gian chờ 3 ngày
        OffsetDateTime resubmitAvailableAt = VerificationStateMachine.resubmitAvailableAt(tutor, historyRepository);
        OffsetDateTime now = OffsetDateTime.now();
        VerificationStateMachine.requireEditable(tutor, resubmitAvailableAt, now);
        if (request == null || !Boolean.TRUE.equals(request.getCommitment())) {
            throw VerificationException.commitmentRequired();
        }
        VerificationViewAssembler.SubmissionCheck check = assembler.check(tutor);
        if (!check.isComplete()) {
            throw VerificationException.incomplete(check.fields(), check.missingDocuments());
        }
        // FE-17: số có thể đã bị tài khoản khác dùng sau lần lưu trước
        validatePhone(tutor, tutor.getPhone());
        boolean resubmitted = tutor.getSubmittedAt() != null;
        stateMachine.submit(tutor, resubmitAvailableAt, now);
        tutorRepository.save(tutor);
        if (notificationEvents != null) {
            notificationEvents.publishToRole("verification:" + tutor.getTutorId() + ":submitted:" + tutor.getSubmittedAt(), "SYSTEM",
                    resubmitted ? "Hồ sơ gia sư được nộp lại" : "Có hồ sơ gia sư mới chờ duyệt",
                    "Gia sư " + tutor.getUser().getFullName() + (resubmitted ? " vừa nộp lại hồ sơ xác minh." : " vừa nộp hồ sơ xác minh.") + " Hồ sơ đang chờ cán bộ học vụ xét duyệt.",
                    "/academic/verifications", "ROLE_ACADEMIC_OFFICER");
        }
        return assembler.build(tutor, false).toBuilder().message(MSG_SUBMITTED).build();
    }

    static DocumentFile toDocumentFile(TutorCredential credential, VerificationDocumentStorage storage) {
        return storage.load(credential)
                .map(content -> new DocumentFile(content, storage.contentType(credential.getStorageKey()),
                        VerificationViewAssembler.displayFileName(credential)))
                .orElseThrow(VerificationException::notFound);
    }

    /**
     * FE-17: số điện thoại đúng định dạng (0 hoặc +84, 10–11 số) và chưa thuộc tài khoản khác
     * hay hồ sơ xác minh của gia sư khác. Số trống để bước nộp hồ sơ báo thiếu.
     */
    private void validatePhone(Tutor tutor, String phone) {
        if (phone == null) return;
        String compact = phone.replaceAll("[\\s.-]", "");
        if (!compact.matches("^(\\+84|0)\\d{9,10}$")) {
            throw VerificationException.validation(null, Map.of("phone", MSG_PHONE_INVALID));
        }
        String normalized = com.kizuna.core.util.PhoneNumbers.normalize(phone);
        UUID ownUserId = tutor.getUser() != null ? tutor.getUser().getUserId() : null;
        boolean takenByAccount = userRepository != null
                && com.kizuna.core.util.PhoneNumbers.isUsedByOther(userRepository, phone, ownUserId);
        if (takenByAccount || tutorRepository.existsOtherTutorWithPhone(normalized, tutor.getTutorId())) {
            throw VerificationException.validation(null, Map.of("phone", com.kizuna.core.util.PhoneNumbers.TAKEN_MESSAGE));
        }
    }

    private static void requireExperienceFitsAge(java.time.LocalDate dateOfBirth, Integer experienceYears) {
        String error = VerificationViewAssembler.experienceError(dateOfBirth, experienceYears);
        if (error != null) {
            throw VerificationException.validation(null, Map.of("experienceYears", error));
        }
    }

    private boolean hasPendingUpdate(Tutor tutor) {
        return ProfileUpdateTimeline.hasPending(historyRepository.findTimeline(tutor.getTutorId()));
    }

    private static boolean isApproved(Tutor tutor) {
        return VerificationStateMachine.currentStatus(tutor) == TutorVerificationStatus.APPROVED;
    }

    /** Sửa thông tin: hồ sơ chưa nộp / cần bổ sung, hoặc hồ sơ đã phê duyệt (chỉ các trường được phép). */
    private Tutor lockTutorForProfile() {
        Tutor tutor = tutorRepository.findLockedByUserId(currentUserId())
                .orElseThrow(VerificationException::notFound);
        if (!isApproved(tutor)) {
            // FE-16: hồ sơ bị từ chối mở lại sau 3 ngày
            VerificationStateMachine.requireEditable(tutor,
                    VerificationStateMachine.resubmitAvailableAt(tutor, historyRepository), OffsetDateTime.now());
        }
        return tutor;
    }

    /** Thêm / sửa / gỡ giấy tờ: hồ sơ đã phê duyệt chỉ được khi không có yêu cầu cập nhật đang chờ. */
    private Tutor lockTutorForDocuments() {
        Tutor tutor = lockTutorForProfile();
        if (isApproved(tutor)
                && hasPendingUpdate(tutor)) {
            throw VerificationException.updatePending();
        }
        return tutor;
    }

    /** Hồ sơ đã phê duyệt: giấy tờ đã xác minh giữ nguyên; chỉ sửa / gỡ giấy tờ mới hoặc không được chấp nhận. */
    private static void requireChangeableDocument(Tutor tutor, TutorCredential credential) {
        if (isApproved(tutor) && credential.getVerifiedStatus() == TutorCredentialStatus.VERIFIED) {
            throw VerificationException.verifiedDocumentLocked();
        }
    }

    private UUID currentUserId() {
        User user = currentUserProvider.requireCurrentUser();
        return user.getUserId();
    }

    private static CredentialType parseType(String type, boolean required) {
        if (type == null || type.isBlank()) {
            if (required) {
                throw VerificationException.validation(null, Map.of("type", "Vui lòng chọn loại giấy tờ."));
            }
            return null;
        }
        try {
            return CredentialType.valueOf(type.trim());
        } catch (IllegalArgumentException e) {
            throw VerificationException.validation(null, Map.of("type", "Vui lòng chọn loại giấy tờ."));
        }
    }

    private static String validTitle(String title, boolean required) {
        String clean = trimToNull(title);
        if (clean == null) {
            if (required) {
                throw VerificationException.validation(null, Map.of("title", "Vui lòng nhập tên giấy tờ."));
            }
            return null;
        }
        if (clean.length() > MAX_TITLE_LENGTH) {
            throw VerificationException.validation(null, Map.of("title", "Tên giấy tờ tối đa 150 ký tự."));
        }
        return clean;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
