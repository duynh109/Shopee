package com.duynh.shopee.storage;

import java.util.Map;

public record UploadImageResponse(String uploadUrl, Map<String, String> headers, String url) {
}
