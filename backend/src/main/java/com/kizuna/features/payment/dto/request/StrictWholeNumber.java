package com.kizuna.features.payment.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * Gói hội viên (FE-09 / FE-18): đọc trường số nguyên trong JSON đúng nghĩa "số nguyên" — số tháng, giá gói, lượt AI mỗi ngày.
 * <p>
 * Mặc định Jackson tự cắt số lẻ (2.5 → 2) và nhận cả chuỗi ("5"), nên API lưu giá trị sai mà không báo lỗi.
 * Hai bộ đọc dưới đây chỉ nhận số nguyên JSON; số lẻ, chuỗi, số vượt kiểu… được đọc thành {@link #INVALID} (-1)
 * để ràng buộc khoảng giá trị sẵn có (@Min, kiểm tra trong service) báo lỗi của chính trường đó thay vì lỗi đọc
 * JSON chung. Chỉ dùng cho trường có giá trị hợp lệ không âm. {@code null} vẫn đọc là {@code null}.
 * <p>
 * Dùng: {@code @JsonDeserialize(using = StrictWholeNumber.IntDeserializer.class) Integer field}.
 */
public final class StrictWholeNumber {

    /** Giá trị đánh dấu dữ liệu gửi lên không phải số nguyên hợp lệ; luôn nằm ngoài khoảng cho phép. */
    public static final int INVALID = -1;

    private StrictWholeNumber() {
    }

    public static class IntDeserializer extends JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() == JsonToken.VALUE_NUMBER_INT && p.getNumberType() == JsonParser.NumberType.INT) {
                return p.getIntValue();
            }
            p.skipChildren();
            return INVALID;
        }
    }

    public static class LongDeserializer extends JsonDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() == JsonToken.VALUE_NUMBER_INT
                    && (p.getNumberType() == JsonParser.NumberType.INT || p.getNumberType() == JsonParser.NumberType.LONG)) {
                return p.getLongValue();
            }
            p.skipChildren();
            return (long) INVALID;
        }
    }
}
