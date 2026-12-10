package com.kizuna.features.payment.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * FE-18 (UC 12.11 AF-2): đọc số lượt AI mỗi ngày đúng nghĩa "số nguyên".
 * Mặc định Jackson tự cắt 2.5 thành 2 (và nhận cả chuỗi "5"), khiến API lưu giá trị sai mà không báo lỗi.
 * Ở đây chỉ nhận số nguyên JSON; số lẻ, chuỗi, số vượt kiểu int… được đọc thành {@link #INVALID} để bước kiểm tra
 * 0–10.000 ở service báo MSG-175 (thay vì lỗi đọc JSON chung). {@code null} vẫn là "không giới hạn".
 */
public class StrictAiLimitDeserializer extends JsonDeserializer<Integer> {

    /** Giá trị ngoài khoảng 0–10.000, đánh dấu dữ liệu gửi lên không phải số nguyên hợp lệ. */
    public static final int INVALID = -1;

    @Override
    public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.currentToken() == JsonToken.VALUE_NUMBER_INT && p.getNumberType() == JsonParser.NumberType.INT) {
            return p.getIntValue();
        }
        p.skipChildren(); // bỏ qua mảng / đối tượng nếu gửi nhầm kiểu
        return INVALID;
    }
}
