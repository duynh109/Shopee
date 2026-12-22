package com.duynh.shopee.storage;

import static com.duynh.shopee.support.S3TestConfig.BUCKET;
import static com.duynh.shopee.support.S3TestConfig.PUBLIC_URL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;

import com.duynh.shopee.support.IntegrationTest;
import com.duynh.shopee.support.S3TestConfig;
import com.duynh.shopee.support.TestApi;
import com.duynh.shopee.support.TestApi.SignedUpload;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.Tag;

@Import(S3TestConfig.class)
@TestPropertySource(properties = {"app.storage.bucket=" + BUCKET, "app.storage.public-url=" + PUBLIC_URL})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UploadIT extends IntegrationTest {
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aR5sAAAAASUVORK5CYII=");
    private static final int MAX_BYTES = 1024 * 1024;

    @Autowired
    private S3Client s3;

    @Autowired
    private S3TestConfig.EmulatorConnection emulator;

    @BeforeAll
    void taoBucketTest() {
        s3.createBucket(request -> request.bucket(BUCKET));
    }

    @Test
    void adminUploadGanAnhVaDonHangDeuLuuKey() throws Exception {
        var admin = api.admin();
        byte[] jpeg = new ClassPathResource("seed/images/e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg")
                .getContentAsByteArray();
        var upload = TestApi.signedUpload(api.requestProductUpload(admin, "image/jpeg", jpeg.length));
        String key = keyOf(upload);
        String url = upload.url();
        assertThat(url).startsWith(PUBLIC_URL).endsWith(".jpg");
        assertThat(URI.create(upload.uploadUrl()).getRawQuery()).contains("X-Amz-Expires=300");

        var wrongHeaders = new HashMap<>(upload.headers());
        wrongHeaders.put("Content-Type", "image/png");
        assertThat(emulator.putFile(upload.uploadUrl(), wrongHeaders, jpeg)).isEqualTo(403);
        assertObjectMissing(key);

        putFile(upload, jpeg);
        assertThat(tags(key)).singleElement().satisfies(tag -> {
            assertThat(tag.key()).isEqualTo("status");
            assertThat(tag.value()).isEqualTo("pending");
        });

        long productId = TestApi.id(api.createProductWithImages(admin, url, List.of(url), url).expect(201));
        var product = api.get("/api/products/" + productId, null).expect(200).body();
        var variant = product.path("variants").get(0);
        assertThat(product.path("image").asString()).isEqualTo(url);
        assertThat(product.path("images").get(0).asString()).isEqualTo(url);
        assertThat(variant.path("image").asString()).isEqualTo(url);
        assertThat(api.productImageKey(productId)).isEqualTo(key);
        assertThat(api.albumImageKey(productId)).isEqualTo(key);
        assertThat(api.variantImageKey(variant.path("id").asLong())).isEqualTo(key);
        assertThat(tags(key)).isEmpty();

        var buyer = api.register();
        long orderId = api.buy(buyer, productId, 1);
        var order = api.get("/api/orders/" + orderId, buyer).expect(200).body();
        assertThat(order.path("items").get(0).path("productImage").asString()).isEqualTo(url);
        assertThat(api.orderImageKey(orderId)).isEqualTo(key);
    }

    @Test
    void userUploadVaGanAvatar() throws Exception {
        var user = api.register();
        var upload = TestApi.signedUpload(api.requestAvatarUpload(user, "image/png", PNG.length));
        putFile(upload, PNG);
        assertThat(api.avatarKey(user)).isNull();

        api.attachAvatar(user, upload.url()).expect(200);
        assertThat(api.get("/api/users/me", user).expect(200).body().path("avatar").asString()).isEqualTo(upload.url());
        assertThat(api.avatarKey(user)).isEqualTo(keyOf(upload));
        assertThat(tags(keyOf(upload))).isEmpty();
    }

    @Test
    void tuChoiVaXoaFileSaiDinhDang() throws Exception {
        var user = api.register();
        byte[] content = "Dữ liệu thử nghiệm".getBytes(StandardCharsets.UTF_8);
        var upload = TestApi.signedUpload(api.requestAvatarUpload(user, "image/png", content.length));
        putFile(upload, content);

        assertThat(api.attachAvatar(user, upload.url()).expect(422).fieldError("avatar"))
                .isEqualTo("Chỉ nhận ảnh PNG hoặc JPEG");
        assertObjectMissing(keyOf(upload));
        assertThat(api.avatarKey(user)).isNull();
    }

    @Test
    void tuChoiVaXoaFileQuaLonDuKichThuocKhaiBaoHopLe() throws Exception {
        var user = api.register();
        var upload = TestApi.signedUpload(api.requestAvatarUpload(user, "image/png", PNG.length));
        putFile(upload, Arrays.copyOf(PNG, MAX_BYTES + 1));

        assertThat(api.attachAvatar(user, upload.url()).expect(422).fieldError("avatar"))
                .isEqualTo("Ảnh tải lên tối đa 1MB");
        assertObjectMissing(keyOf(upload));
        assertThat(api.avatarKey(user)).isNull();
    }

    @Test
    void tuChoiKeyChuaUploadVaChiRoViTriLoi() {
        var admin = api.admin();
        var upload = TestApi.signedUpload(api.requestProductUpload(admin, "image/png", PNG.length));
        assertThat(api.createProductWithImages(admin, null, List.of(), upload.url())
                .expect(422).fieldError("variants[0].image"))
                .isEqualTo("Ảnh chưa được tải lên hoặc đã hết hạn");
    }

    @Test
    void tuChoiUrlNgoaiKhoAnh() {
        String externalUrl = "https://outside.example.test/43b94864-6a4d-4e6f-8888-fa052744d0f6.png";
        var user = api.register();
        assertThat(api.attachAvatar(user, externalUrl).expect(422).fieldError("avatar"))
                .isEqualTo("Ảnh không hợp lệ, vui lòng tải ảnh lên lại");
        assertThat(api.createProductWithImages(api.admin(), null, List.of(externalUrl), null)
                .expect(422).fieldError("images[0]"))
                .isEqualTo("Ảnh không hợp lệ, vui lòng tải ảnh lên lại");
    }

    @Test
    void xinUrlKiemQuyenVaDuLieuDauVao() {
        api.requestAvatarUpload(null, "image/png", PNG.length).expect(401);
        var user = api.register();
        api.requestProductUpload(user, "image/png", PNG.length).expect(403);
        var invalid = api.requestAvatarUpload(user, "text/plain", MAX_BYTES + 1).expect(422);
        assertThat(invalid.fieldError("contentType")).isEqualTo("Chỉ nhận ảnh PNG hoặc JPEG");
        assertThat(invalid.fieldError("size")).isEqualTo("Ảnh tải lên tối đa 1MB");
    }

    private void putFile(SignedUpload upload, byte[] body) throws Exception {
        assertThat(emulator.putFile(upload.uploadUrl(), upload.headers(), body)).isEqualTo(200);
    }

    private List<Tag> tags(String key) {
        return s3.getObjectTagging(request -> request.bucket(BUCKET).key(key)).tagSet();
    }

    private void assertObjectMissing(String key) {
        assertThatThrownBy(() -> s3.headObject(request -> request.bucket(BUCKET).key(key)))
                .isInstanceOfSatisfying(S3Exception.class, ex -> assertThat(ex.statusCode()).isEqualTo(404));
    }

    private static String keyOf(SignedUpload upload) {
        return URI.create(upload.url()).getPath().substring(1);
    }
}
