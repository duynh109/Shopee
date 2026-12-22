package com.duynh.shopee.storage;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = StoredImageUrlValidator.class)
public @interface StoredImageUrl {
    String message() default "Ảnh không hợp lệ, vui lòng tải ảnh lên lại";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
