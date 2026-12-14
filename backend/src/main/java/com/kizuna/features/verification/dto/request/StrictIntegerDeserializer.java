package com.kizuna.features.verification.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * Hồ sơ xác minh: đọc số năm kinh nghiệm đúng nghĩa "số nguyên".
 * Mặc định Jackson tự cắt 2.5 thành 2 (và nhận cả chuỗi "3"), nên API lưu giá trị sai mà không báo lỗi.
 * Ở đây số lẻ, chuỗi, kiểu khác được đọc thành {@link #INVALID} (-1) để ràng buộc @Min của trường báo
 * "Số năm kinh nghiệm phải là số nguyên từ 0 đến 60.". {@code null} vẫn là {@code null}.
 */
public class StrictIntegerDeserializer extends JsonDeserializer<Integer> {

    /** Luôn nằm ngoài khoảng 0–60 để ràng buộc @Min báo lỗi. */
    public static final int INVALID = -1;

    @Override
    public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.currentToken() == JsonToken.VALUE_NUMBER_INT && p.getNumberType() == JsonParser.NumberType.INT) {
            return p.getIntValue();
        }
        p.skipChildren();
        return INVALID;
    }
}
