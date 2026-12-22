package com.duynh.shopee.storage;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Entity dùng URL, cột trong MySQL chỉ giữ key. */
@Converter
public class ImageUrlConverter implements AttributeConverter<String, String> {
    private final ImageUrls imageUrls;

    public ImageUrlConverter(ImageUrls imageUrls) {
        this.imageUrls = imageUrls;
    }

    @Override
    public String convertToDatabaseColumn(String url) {
        return imageUrls.keyOf(url);
    }

    @Override
    public String convertToEntityAttribute(String key) {
        return imageUrls.urlOf(key);
    }
}
