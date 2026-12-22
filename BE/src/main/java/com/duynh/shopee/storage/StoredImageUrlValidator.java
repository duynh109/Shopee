package com.duynh.shopee.storage;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class StoredImageUrlValidator implements ConstraintValidator<StoredImageUrl, String> {
    private final ImageUrls imageUrls;

    public StoredImageUrlValidator(ImageUrls imageUrls) {
        this.imageUrls = imageUrls;
    }

    @Override
    public boolean isValid(String url, ConstraintValidatorContext context) {
        return url == null || imageUrls.isStoredUrl(url);
    }
}
