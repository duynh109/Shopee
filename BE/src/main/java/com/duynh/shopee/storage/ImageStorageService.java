package com.duynh.shopee.storage;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.duynh.shopee.exception.FieldValidationException;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.Tag;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Service
public class ImageStorageService {
    private static final Duration UPLOAD_TTL = Duration.ofMinutes(5);
    private static final String TAGGING_HEADER = "x-amz-tagging";
    private static final Tag PENDING = Tag.builder().key("status").value("pending").build();
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private final S3Client s3;
    private final S3Presigner presigner;
    private final ImageUrls imageUrls;
    private final String bucket;

    public ImageStorageService(S3Client s3, S3Presigner presigner, ImageUrls imageUrls,
            @Value("${app.storage.bucket}") String bucket) {
        this.s3 = s3;
        this.presigner = presigner;
        this.imageUrls = imageUrls;
        this.bucket = bucket;
    }

    public UploadImageResponse presignUpload(UploadImageRequest request) {
        String contentType = request.contentType();
        String key = UUID.randomUUID() + (contentType.equals("image/png") ? ".png" : ".jpg");
        String tagging = PENDING.key() + "=" + PENDING.value();
        try {
            var signed = presigner.presignPutObject(p -> p.signatureDuration(UPLOAD_TTL)
                    .putObjectRequest(put -> put.bucket(bucket).key(key).contentType(contentType).tagging(tagging)));
            return new UploadImageResponse(signed.url().toString(),
                    Map.of("Content-Type", contentType, TAGGING_HEADER, tagging), imageUrls.urlOf(key));
        } catch (SdkException ex) {
            throw new StorageUnavailableException(ex);
        }
    }

    /** Kiểm ảnh mới và trả về true nếu còn tag pending cần gỡ sau khi ghi DB. */
    public boolean verify(String url, String field) {
        String key = imageUrls.keyOf(url);
        try {
            var metadata = s3.headObject(head -> head.bucket(bucket).key(key));
            if (metadata.contentLength() > UploadImageRequest.MAX_SIZE) {
                throw rejectPending(key, metadata.eTag(), field, "Ảnh tải lên tối đa 1MB");
            }

            if (metadata.contentLength() == 0) {
                throw rejectPending(key, metadata.eTag(), field, "Chỉ nhận ảnh PNG hoặc JPEG");
            }
            byte[] prefix = s3.getObjectAsBytes(get -> get.bucket(bucket).key(key)
                    .range("bytes=0-7").ifMatch(metadata.eTag())).asByteArray();
            if (!matchesImage(prefix, key, metadata.contentType())) {
                throw rejectPending(key, metadata.eTag(), field, "Chỉ nhận ảnh PNG hoặc JPEG");
            }
            return isPending(key);
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404 || ex.statusCode() == 412) {
                throw new FieldValidationException(field, "Ảnh chưa được tải lên hoặc đã hết hạn");
            }
            throw new StorageUnavailableException(ex);
        } catch (SdkException ex) {
            throw new StorageUnavailableException(ex);
        }
    }

    public void markAttached(Collection<String> urls) {
        // Gỡ tag sau khi flush thành công để lỗi DB không giữ lại ảnh chưa dùng trong bucket.
        try {
            for (String url : urls) {
                s3.deleteObjectTagging(delete -> delete.bucket(bucket).key(imageUrls.keyOf(url)));
            }
        } catch (SdkException ex) {
            throw new StorageUnavailableException(ex);
        }
    }

    private FieldValidationException rejectPending(String key, String eTag, String field, String message) {
        if (isPending(key)) {
            s3.deleteObject(delete -> delete.bucket(bucket).key(key).ifMatch(eTag));
        }
        return new FieldValidationException(field, message);
    }

    private boolean isPending(String key) {
        return s3.getObjectTagging(get -> get.bucket(bucket).key(key)).tagSet().contains(PENDING);
    }

    private static boolean matchesImage(byte[] prefix, String key, String contentType) {
        if (key.endsWith(".png") && "image/png".equals(contentType)) {
            return Arrays.equals(prefix, PNG_MAGIC);
        }
        return key.endsWith(".jpg") && "image/jpeg".equals(contentType) && prefix.length >= JPEG_MAGIC.length
                && Arrays.equals(prefix, 0, JPEG_MAGIC.length, JPEG_MAGIC, 0, JPEG_MAGIC.length);
    }
}
