package com.kizuna.features.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Ràng buộc mật khẩu thống nhất cho các luồng xác thực:
 * 8–72 ký tự (tối đa 72 bytes UTF-8 theo giới hạn BCrypt), không chứa khoảng trắng,
 * phải có ít nhất 1 chữ hoa, 1 chữ thường, 1 chữ số và 1 ký tự đặc biệt.
 */
@Documented
@Constraint(validatedBy = PasswordConstraintValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidPassword {

    String message() default "Mật khẩu phải dài 8–72 ký tự (tối đa 72 bytes), không chứa khoảng trắng, gồm chữ hoa, chữ thường, chữ số và ký tự đặc biệt.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
