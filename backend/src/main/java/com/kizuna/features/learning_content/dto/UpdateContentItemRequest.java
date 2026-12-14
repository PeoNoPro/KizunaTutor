package com.kizuna.features.learning_content.dto;

import jakarta.validation.constraints.NotNull;

import java.util.Map;

/**
 * FE-19: giá trị mới của một mục học liệu. Tên trường như phần tử danh sách của FE-13
 * (ví dụ meaning, hanViet, jlpt); trường thiếu hoặc rỗng = để trống, trường không thuộc loại bị bỏ qua.
 */
public record UpdateContentItemRequest(
        @NotNull(message = "Vui lòng nhập thông tin cần sửa.") Map<String, String> fields) {
}
