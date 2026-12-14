package com.kizuna.features.payment.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Dữ liệu gửi lên của API FE-09. Mã định danh nhận dạng chuỗi để lỗi định dạng trả 400 thân thiện thay vì lỗi hệ thống.
 */
public final class MembershipRequests {

    private MembershipRequests() {
    }

    public record CreatePaymentRequest(
            @NotBlank(message = "Vui lòng chọn gói hội viên.") String planId) {
    }

    public record CreatePlanRequest(
            @NotBlank(message = "Vui lòng nhập tên gói.")
            @Size(max = 100, message = "Tên gói tối đa 100 ký tự.") String planName,
            @NotNull(message = "Vui lòng nhập số tháng.")
            @Min(value = 1, message = "Số tháng phải là số nguyên từ 1 đến 36.")
            @Max(value = 36, message = "Số tháng phải là số nguyên từ 1 đến 36.")
            @JsonDeserialize(using = StrictWholeNumber.IntDeserializer.class) Integer durationMonths,
            @NotNull(message = "Vui lòng nhập giá gói.")
            @JsonDeserialize(using = StrictWholeNumber.LongDeserializer.class) Long price,
            List<String> benefits,
            /* FE-18: lượt AI / ngày; null = không giới hạn, 0 = không có AI. Kiểm tra 0–10.000 ở service. */
            @JsonDeserialize(using = StrictWholeNumber.IntDeserializer.class) Integer tutorDailyAiLimit,
            @JsonDeserialize(using = StrictWholeNumber.IntDeserializer.class) Integer learnerDailyAiLimit) {
    }

    /**
     * Sửa gói. Ghi nhận trường lượt AI nào thật sự có trong JSON (record không phân biệt được "không gửi" với "gửi null"):
     * không gửi = giữ nguyên số cũ (accessor trả null); gửi null = không giới hạn (Optional rỗng); gửi số = số đó.
     */
    public static final class UpdatePlanRequest {
        @NotBlank(message = "Vui lòng nhập tên gói.")
        @Size(max = 100, message = "Tên gói tối đa 100 ký tự.")
        @JsonProperty("planName")
        private String planName;
        @NotNull(message = "Vui lòng nhập giá gói.")
        @JsonProperty("price")
        @JsonDeserialize(using = StrictWholeNumber.LongDeserializer.class)
        private Long price;
        @JsonProperty("benefits")
        private List<String> benefits;
        private Integer tutorDailyAiLimit;
        private Integer learnerDailyAiLimit;
        private boolean tutorAiSent;
        private boolean learnerAiSent;

        public UpdatePlanRequest() {
        }

        /** Dùng trong test: tham số Optional null = không gửi trường đó. */
        public UpdatePlanRequest(String planName, Long price, List<String> benefits,
                                 java.util.Optional<Integer> tutorDailyAiLimit, java.util.Optional<Integer> learnerDailyAiLimit) {
            this.planName = planName;
            this.price = price;
            this.benefits = benefits;
            if (tutorDailyAiLimit != null) setTutorDailyAiLimit(tutorDailyAiLimit.orElse(null));
            if (learnerDailyAiLimit != null) setLearnerDailyAiLimit(learnerDailyAiLimit.orElse(null));
        }

        @JsonSetter("tutorDailyAiLimit")
        @JsonDeserialize(using = StrictWholeNumber.IntDeserializer.class)
        public void setTutorDailyAiLimit(Integer value) {
            this.tutorDailyAiLimit = value;
            this.tutorAiSent = true;
        }

        @JsonSetter("learnerDailyAiLimit")
        @JsonDeserialize(using = StrictWholeNumber.IntDeserializer.class)
        public void setLearnerDailyAiLimit(Integer value) {
            this.learnerDailyAiLimit = value;
            this.learnerAiSent = true;
        }

        public String planName() { return planName; }
        public Long price() { return price; }
        public List<String> benefits() { return benefits; }
        public java.util.Optional<Integer> tutorDailyAiLimit() { return tutorAiSent ? java.util.Optional.ofNullable(tutorDailyAiLimit) : null; }
        public java.util.Optional<Integer> learnerDailyAiLimit() { return learnerAiSent ? java.util.Optional.ofNullable(learnerDailyAiLimit) : null; }
    }
}
