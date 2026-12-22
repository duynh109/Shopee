package com.duynh.shopee.storage;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record UploadImageRequest(
        @NotNull(message = "Chỉ nhận ảnh PNG hoặc JPEG")
        @Pattern(regexp = "image/(png|jpeg)", message = "Chỉ nhận ảnh PNG hoặc JPEG") String contentType,

        @NotNull(message = "Vui lòng chọn ảnh") @Positive(message = "Vui lòng chọn ảnh")
        @Max(value = MAX_SIZE, message = "Ảnh tải lên tối đa 1MB") Long size) {
    static final long MAX_SIZE = 1024 * 1024;
}
