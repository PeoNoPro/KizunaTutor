package com.kizuna.features.payment.service.impl;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.features.payment.config.VnpayProperties;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.entity.PaymentTransaction;
import com.kizuna.features.payment.entity.PaymentTransactionStatus;
import com.kizuna.features.payment.entity.TutorMembership;
import com.kizuna.features.payment.entity.TutorMembershipState;
import com.kizuna.features.payment.repository.MembershipPlanRepository;
import com.kizuna.features.payment.repository.MembershipQuerySpecification;
import com.kizuna.features.payment.repository.MembershipTutorRepository;
import com.kizuna.features.payment.repository.PaymentTransactionRepository;
import com.kizuna.features.payment.repository.TutorMembershipRepository;
import com.kizuna.features.payment.service.GatewayResult;
import com.kizuna.features.payment.service.MembershipExpiryService;
import com.kizuna.features.payment.service.MembershipLabels;
import com.kizuna.features.payment.service.MembershipViewMapper;
import com.kizuna.features.payment.service.PaymentAudit;
import com.kizuna.features.payment.service.PaymentLogWriter;
import com.kizuna.features.payment.service.PaymentMessages;
import com.kizuna.features.payment.service.PaymentResultProcessor;
import com.kizuna.features.payment.service.TutorMembershipService;
import com.kizuna.features.payment.service.VnpayGatewayClient;
import com.kizuna.features.payment.service.VnpaySigner;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Không đặt @Transactional ở mức lớp: mỗi bước (lưu giao dịch, xử lý kết quả, ghi nhật ký) chạy transaction riêng,
 * để nhật ký không bao giờ ghi trong lúc giữ khóa dòng giao dịch.
 */
@Slf4j
@Service
public class TutorMembershipServiceImpl implements TutorMembershipService {

    private final MembershipPlanRepository planRepository;
    private final PaymentTransactionRepository transactionRepository;
    private final TutorMembershipRepository membershipRepository;
    private final MembershipTutorRepository tutorRepository;
    private final MembershipExpiryService expiryService;
    private final PaymentResultProcessor processor;
    private final VnpayGatewayClient gatewayClient;
    private final VnpaySigner signer;
    private final VnpayProperties properties;
    private final MembershipViewMapper mapper;
    private final PaymentAudit audit;

    public TutorMembershipServiceImpl(MembershipPlanRepository planRepository,
                                      PaymentTransactionRepository transactionRepository,
                                      TutorMembershipRepository membershipRepository,
                                      MembershipTutorRepository tutorRepository,
                                      MembershipExpiryService expiryService,
                                      PaymentResultProcessor processor,
                                      VnpayGatewayClient gatewayClient,
                                      VnpaySigner signer,
                                      VnpayProperties properties,
                                      MembershipViewMapper mapper,
                                      PaymentAudit audit) {
        this.planRepository = planRepository;
        this.transactionRepository = transactionRepository;
        this.membershipRepository = membershipRepository;
        this.tutorRepository = tutorRepository;
        this.expiryService = expiryService;
        this.processor = processor;
        this.gatewayClient = gatewayClient;
        this.signer = signer;
        this.properties = properties;
        this.mapper = mapper;
        this.audit = audit;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveMembership(UUID tutorId, LocalDate today) {
        return membershipRepository.countValidOn(tutorId, TutorMembershipState.ACTIVE, today) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<LocalDate> activeMembershipEndDate(UUID tutorId, LocalDate today) {
        return membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutorId).stream()
                .filter(m -> m.getStatus() == TutorMembershipState.ACTIVE && !m.getEndDate().isBefore(today))
                .map(TutorMembership::getEndDate)
                .max(LocalDate::compareTo);
    }

    @Override
    public List<MembershipViews.PlanView> listPlans() {
        return mapper.plans(planRepository.findByIsActiveTrueOrderByDurationMonthsAscPriceAsc());
    }

    /** Hạng gói theo thời hạn: gói dài hơn là gói cao hơn; cùng thời hạn là cùng hạng. */
    private static final Comparator<MembershipPlan> PLAN_TIER =
            Comparator.comparing((MembershipPlan p) -> p.getDurationMonths() == null ? 0 : p.getDurationMonths());

    /** Gói cao nhất trong các gói còn hiệu lực hoặc đã gia hạn nối tiếp; null nếu chưa có gói nào còn hạn. */
    private MembershipPlan highestOwnedPlan(UUID tutorId) {
        return highestOwnedPlan(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutorId), today());
    }

    private static MembershipPlan highestOwnedPlan(List<TutorMembership> records, LocalDate today) {
        return records.stream()
                .filter(m -> m.getStatus() == TutorMembershipState.ACTIVE && !m.getEndDate().isBefore(today))
                .map(TutorMembership::getPlan)
                .max(PLAN_TIER)
                .orElse(null);
    }

    @Override
    public MembershipViews.MyMembershipView getMyMembership(User user) {
        // Trang này được gọi trên mọi trang gia sư: chỉ tải gia sư và danh sách gói một lần,
        // chỉ cập nhật hết hạn (và tải lại) khi dữ liệu cho thấy có gói vừa hết hạn.
        Tutor tutor = requireTutor(user);
        LocalDate today = today();
        List<TutorMembership> records = membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId());
        if (MembershipExpiryService.needsRefresh(tutor, records, today)) {
            expiryService.refresh(tutor.getTutorId(), today);
            tutor = requireTutor(user);
            records = membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId());
        }

        MembershipViews.MembershipItemView current = null;
        LocalDate expiresOn = null;
        java.util.ArrayList<MembershipViews.MembershipItemView> upcoming = new java.util.ArrayList<>();
        for (TutorMembership m : records) {
            if (m.getStatus() != TutorMembershipState.ACTIVE || m.getEndDate().isBefore(today)) {
                continue;
            }
            if (expiresOn == null || m.getEndDate().isAfter(expiresOn)) {
                expiresOn = m.getEndDate();
            }
            if (m.getStartDate().isAfter(today)) {
                upcoming.add(mapper.membership(m, today));
            } else {
                current = mapper.membership(m, today);
            }
        }
        upcoming.sort(Comparator.comparing(MembershipViews.MembershipItemView::startDate));
        List<MembershipViews.MembershipItemView> history = records.stream().map(m -> mapper.membership(m, today)).toList();

        boolean eligible = tutor.getVerificationStatus() == TutorVerificationStatus.APPROVED;
        return new MembershipViews.MyMembershipView(eligible, eligible ? null : PaymentMessages.MSG34_NOT_APPROVED,
                tutor.getTutorState() == null ? null : tutor.getTutorState().name(),
                MembershipLabels.tutorState(tutor.getTutorState()),
                current, upcoming, expiresOn, history, ownedDuration(records, today), ownedPlanId(records, today));
    }

    private static UUID ownedPlanId(List<TutorMembership> records, LocalDate today) {
        MembershipPlan owned = highestOwnedPlan(records, today);
        return owned == null ? null : owned.getPlanId();
    }

    private static Integer ownedDuration(List<TutorMembership> records, LocalDate today) {
        MembershipPlan owned = highestOwnedPlan(records, today);
        return owned == null ? null : owned.getDurationMonths();
    }

    @Override
    public MembershipViews.PaymentCreatedView createPayment(User user, String planIdText, String clientIp) {
        if (!properties.isConfigured()) {
            throw new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE);
        }
        UUID planId = parseId(planIdText, PaymentMessages.PLAN_NOT_FOUND);
        Tutor tutor = requireTutor(user);
        if (tutor.getVerificationStatus() != TutorVerificationStatus.APPROVED) {
            throw new ConflictException(PaymentMessages.MSG34_NOT_APPROVED);
        }
        MembershipPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new ResourceNotFoundException(PaymentMessages.PLAN_NOT_FOUND));
        if (!Boolean.TRUE.equals(plan.getIsActive())) {
            throw new ConflictException(PaymentMessages.MSG35_PLAN_INACTIVE);
        }
        // Chỉ cho nâng cấp: không mua lại gói đang có hoặc gói thấp hơn khi gói hiện tại còn hạn
        MembershipPlan owned = highestOwnedPlan(tutor.getTutorId());
        if (owned != null && PLAN_TIER.compare(plan, owned) <= 0) {
            throw new ConflictException(PaymentMessages.PLAN_NOT_UPGRADE);
        }

        PaymentTransaction tx = transactionRepository.save(PaymentTransaction.builder()
                .user(tutor.getUser())
                .plan(plan)
                .amount(plan.getPrice())
                .paymentGateway("VNPay")
                .status(PaymentTransactionStatus.PENDING)
                .transactionTime(OffsetDateTime.now(VnpayGatewayClient.VIETNAM).truncatedTo(ChronoUnit.SECONDS))
                .build());

        Map<String, String> params = gatewayClient.paymentParams(tx, clientIp);
        String paymentUrl = gatewayClient.buildPaymentUrl(params);
        audit.log(tx.getTransactionId(), PaymentLogWriter.TYPE_CREATE, params, Map.of("outcome", "URL_CREATED"), null);

        return new MembershipViews.PaymentCreatedView(tx.getTransactionId(), MembershipViewMapper.money(tx.getAmount()),
                plan.getPlanName(), paymentUrl, tx.getTransactionTime().plusMinutes(properties.getExpireMinutes()));
    }

    @Override
    public MembershipViews.PaymentResultView handleReturn(User user, Map<String, String> params, String clientIp) {
        if (!signer.verify(params)) {
            throw new BadRequestException(PaymentMessages.INVALID_RESULT);
        }
        UUID transactionId = MembershipQuerySpecification.parseTransactionKeyword(params.get("vnp_TxnRef"));
        if (transactionId == null) {
            throw new ResourceNotFoundException(PaymentMessages.TRANSACTION_NOT_FOUND);
        }
        PaymentTransaction tx = requireOwnTransaction(user, transactionId);
        audit.log(transactionId, PaymentLogWriter.TYPE_RETURN, params, null, null);

        if (tx.getStatus() == PaymentTransactionStatus.PENDING) {
            GatewayResult result = GatewayResult.fromParams(params);
            try {
                VnpayGatewayClient.QueryOutcome query = gatewayClient.queryTransaction(tx, clientIp);
                audit.log(transactionId, PaymentLogWriter.TYPE_QUERY, query.requestBody(),
                        queryResponse(query), query.httpStatus());
                if (query.verified() && "00".equals(query.queryResponseCode()) && query.result() != null) {
                    result = query.result();
                }
            } catch (ServiceUnavailableException e) {
                log.info("Không tra cứu được giao dịch {}; dùng kết quả trả về đã xác thực chữ ký", tx.getTxnRef());
            }
            try {
                PaymentResultProcessor.Outcome outcome = processor.process(result);
                log.info("Trang kết quả: giao dịch {} → {}", tx.getTxnRef(), outcome);
            } catch (Exception e) {
                log.error("Lỗi xử lý kết quả trả về cho giao dịch {}; giao dịch giữ nguyên", tx.getTxnRef(), e);
            }
            tx = requireOwnTransaction(user, transactionId);
        }
        return resultView(tx);
    }

    @Override
    public MembershipViews.PageView<MembershipViews.PaymentView> listMyPayments(User user, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 50);
        Page<PaymentTransaction> result = transactionRepository.findHistoryByUser(user.getUserId(),
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "transactionTime")));
        OffsetDateTime now = OffsetDateTime.now(VnpayGatewayClient.VIETNAM);
        // Câu truy vấn đã bỏ giao dịch còn chờ được tiếp tục bằng giao dịch mới hơn cùng gói (2026-12-12).
        // Phần dưới là chốt chặn thêm: nếu vẫn gặp dòng như vậy thì không cho "Tiếp tục thanh toán" và hiện "Thất bại".
        Set<UUID> planWithNewer = new HashSet<>();
        List<MembershipViews.PaymentView> items = new ArrayList<>();
        for (PaymentTransaction tx : result.getContent()) {
            UUID planId = tx.getPlan() == null ? null : tx.getPlan().getPlanId();
            items.add(mapper.payment(tx, now, isSuperseded(tx, planWithNewer, now)));
            if (planId != null) planWithNewer.add(planId);
        }
        return new MembershipViews.PageView<>(items,
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Override
    public MembershipViews.PaymentCreatedView resumePayment(User user, String transactionIdText, String clientIp) {
        if (!properties.isConfigured()) {
            throw new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE);
        }
        UUID transactionId = parseId(transactionIdText, PaymentMessages.TRANSACTION_NOT_FOUND);
        PaymentTransaction tx = requireOwnTransaction(user, transactionId);
        // 2026-12-10: giao dịch đã có kết quả (Thành công / Thất bại) báo MSG-133; chỉ giao dịch còn chờ mà quá 15 phút
        // mới báo hết hạn (MSG-132). Trước đây cả hai đều báo hết hạn.
        if (tx.getStatus() != PaymentTransactionStatus.PENDING) {
            throw new ConflictException(PaymentMessages.PAYMENT_ALREADY_FINISHED);
        }
        if (mapper.isStale(tx, OffsetDateTime.now(VnpayGatewayClient.VIETNAM))) {
            throw new ConflictException(PaymentMessages.PAYMENT_EXPIRED);
        }
        // VNPay không cho mở lại một mã đơn đã từng mở ("Giao dịch đang được xử lý hoặc đã quá thời gian thanh toán"),
        // nên không dựng lại URL cũ. Trước hết hỏi cổng xem giao dịch cũ đã có kết quả chưa (tránh thu tiền hai lần);
        // còn chờ thì tạo giao dịch mới cùng gói. Giao dịch cũ giữ PENDING để nếu vẫn được trả ở tab cũ thì IPN/trang
        // kết quả vẫn ghi nhận được; quá 15 phút nó tự hiện "Thất bại".
        settleFromGateway(tx, clientIp);
        if (requireOwnTransaction(user, transactionId).getStatus() != PaymentTransactionStatus.PENDING) {
            throw new ConflictException(PaymentMessages.PAYMENT_ALREADY_FINISHED);
        }
        // 2026-12-10: chỉ giao dịch mới nhất của gói được tiếp tục (trước đây chỉ giao diện ẩn nút, gọi thẳng API vẫn tạo thêm giao dịch)
        if (tx.getPlan() != null && transactionRepository.existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(
                user.getUserId(), tx.getPlan().getPlanId(), tx.getTransactionTime())) {
            throw new ConflictException(PaymentMessages.PAYMENT_SUPERSEDED);
        }
        return createPayment(user, tx.getPlan().getPlanId().toString(), clientIp);
    }

    /**
     * Giao dịch còn chờ đã có giao dịch mới hơn cho cùng gói (gia sư bấm "Tiếp tục thanh toán" hoặc mua lại).
     * planWithNewer: các gói đã gặp ở dòng mới hơn trong cùng danh sách; ngoài ra hỏi DB (dòng mới hơn ở trang trước).
     */
    private boolean isSuperseded(PaymentTransaction tx, Set<UUID> planWithNewer, OffsetDateTime now) {
        if (tx.getStatus() != PaymentTransactionStatus.PENDING || tx.getPlan() == null) {
            return false;
        }
        if (planWithNewer.contains(tx.getPlan().getPlanId())) {
            return true;
        }
        return !mapper.isStale(tx, now) && tx.getTransactionTime() != null
                && transactionRepository.existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(
                        tx.getUser().getUserId(), tx.getPlan().getPlanId(), tx.getTransactionTime());
    }

    /** Tra cứu giao dịch với cổng; kết quả có chữ ký hợp lệ thì xử lý như trang kết quả. Cổng lỗi thì bỏ qua. */
    private void settleFromGateway(PaymentTransaction tx, String clientIp) {
        try {
            VnpayGatewayClient.QueryOutcome query = gatewayClient.queryTransaction(tx, clientIp);
            Map<String, Object> response = queryResponse(query);
            response.put("requestedBy", "TUTOR_RESUME");
            audit.log(tx.getTransactionId(), PaymentLogWriter.TYPE_QUERY, query.requestBody(), response, query.httpStatus());
            if (query.verified() && "00".equals(query.queryResponseCode()) && query.result() != null) {
                processor.process(query.result());
            }
        } catch (ServiceUnavailableException e) {
            log.info("Không tra cứu được giao dịch {} trước khi tạo lại; tạo giao dịch mới", tx.getTxnRef());
        } catch (Exception e) {
            log.error("Lỗi xử lý kết quả tra cứu cho giao dịch {}; giao dịch giữ nguyên", tx.getTxnRef(), e);
        }
    }

    private MembershipViews.PaymentResultView resultView(PaymentTransaction tx) {
        String planName = tx.getPlan() == null ? null : tx.getPlan().getPlanName();
        MembershipViews.PeriodView period = membershipRepository.findFirstByTransactionRef(tx.getTransactionId().toString())
                .map(m -> new MembershipViews.PeriodView(m.getStartDate(), m.getEndDate()))
                .orElse(null);
        String message = switch (tx.getStatus()) {
            case SUCCESS -> period == null
                    ? PaymentMessages.MSG33_PENDING
                    : String.format(PaymentMessages.MSG31_SUCCESS, PaymentMessages.planPhrase(planName, true), period.endDate().format(MembershipLabels.DATE_VN));
            case FAILED, REFUNDED -> PaymentMessages.MSG32_FAILED;
            case PENDING -> PaymentMessages.MSG33_PENDING;
        };
        OffsetDateTime now = OffsetDateTime.now(VnpayGatewayClient.VIETNAM);
        boolean superseded = isSuperseded(tx, Set.of(), now);
        boolean abandoned = mapper.isAbandoned(tx, now, superseded);
        if (abandoned) {
            message = PaymentMessages.MSG32_FAILED; // quá 15 phút hoặc đã có giao dịch mới hơn: hiển thị như thất bại
        }
        return new MembershipViews.PaymentResultView(tx.getTransactionId(), mapper.displayStatus(tx, now, superseded),
                MembershipLabels.transactionStatus(tx.getStatus(), abandoned), message, planName,
                MembershipViewMapper.money(tx.getAmount()), period);
    }

    private PaymentTransaction requireOwnTransaction(User user, UUID transactionId) {
        return transactionRepository.findWithDetailsById(transactionId)
                .filter(tx -> tx.getUser().getUserId().equals(user.getUserId()) && tx.getPlan() != null)
                .orElseThrow(() -> new ResourceNotFoundException(PaymentMessages.TRANSACTION_NOT_FOUND));
    }

    private Tutor requireTutor(User user) {
        return tutorRepository.findWithUserByUserId(user.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException(PaymentMessages.TUTOR_PROFILE_MISSING));
    }

    static Map<String, Object> queryResponse(VnpayGatewayClient.QueryOutcome query) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("verified", query.verified());
        map.put("vnp_ResponseCode", query.queryResponseCode());
        map.put("vnp_Message", query.message());
        if (query.result() != null) {
            map.put("vnp_TransactionStatus", query.result().transactionStatus());
            map.put("vnp_TransactionNo", query.result().transactionNo());
        }
        if (!query.verified()) {
            map.put("outcome", "UNVERIFIED");
        }
        return map;
    }

    static UUID parseId(String value, String notFoundMessage) {
        try {
            return UUID.fromString(value == null ? "" : value.trim());
        } catch (IllegalArgumentException e) {
            throw new ResourceNotFoundException(notFoundMessage);
        }
    }

    private static LocalDate today() {
        return LocalDate.now(VnpayGatewayClient.VIETNAM);
    }
}
