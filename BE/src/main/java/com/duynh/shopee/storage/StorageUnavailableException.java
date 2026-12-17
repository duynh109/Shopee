package com.duynh.shopee.storage;

public class StorageUnavailableException extends RuntimeException {
    public StorageUnavailableException(Throwable cause) {
        super("Kho ảnh tạm thời không dùng được, vui lòng thử lại sau", cause);
    }
}
