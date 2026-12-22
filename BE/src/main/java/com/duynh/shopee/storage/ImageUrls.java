package com.duynh.shopee.storage;

import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ImageUrls {
    private static final Pattern KEY = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png)");

    private final String publicUrl;

    public ImageUrls(@Value("${app.storage.public-url}") String publicUrl) {
        this.publicUrl = publicUrl;
    }

    public String urlOf(String key) {
        return key == null ? null : publicUrl + key;
    }

    public boolean isStoredUrl(String url) {
        return url.startsWith(publicUrl) && KEY.matcher(url.substring(publicUrl.length())).matches();
    }

    public String keyOf(String url) {
        if (url == null) {
            return null;
        }
        // V3 giữ nguyên tên file cũ. Kiểm tra mẫu UUID ở DTO khi nhận URL từ client.
        if (!url.startsWith(publicUrl)) {
            throw new IllegalArgumentException("URL ảnh không khớp kho ảnh cấu hình");
        }
        return url.substring(publicUrl.length());
    }
}
