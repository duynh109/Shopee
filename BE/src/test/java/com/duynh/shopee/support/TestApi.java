package com.duynh.shopee.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;

/**
 * Gọi API của app đang chạy trong test, và dựng sẵn dữ liệu cho test (tài khoản, sản phẩm, giỏ, đơn).
 * - Mọi test dựng dữ liệu qua đây, không tự viết request: khi API đổi hình dạng (ví dụ thêm phân loại hàng) thì chỉ
 *   sửa class này, các test giữ nguyên.
 * - Mọi thứ tạo ra đều mang tên mới (email, tên danh mục có số thứ tự + chuỗi ngẫu nhiên), nên test không đụng dữ liệu
 *   của test khác dù dùng chung một DB.
 * - Response 4xx/5xx không ném exception: trả về {@link Response} để test tự kiểm status và `type`.
 */
public class TestApi {
    public static final String PASSWORD = "123456";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private final RestClient http;
    private final JdbcTemplate jdbc;

    public TestApi(String baseUrl, JdbcTemplate jdbc) {
        this.http = RestClient.builder().baseUrl(baseUrl).build();
        this.jdbc = jdbc;
    }

    /** Một response bất kỳ: status và body JSON (null nếu không có body, ví dụ 204). */
    public record Response(int status, JsonNode body) {
        /** `type` của ProblemDetail, ví dụ "/errors/conflict"; null nếu body không có. */
        public String type() {
            return body == null || body.get("type") == null ? null : body.get("type").asString();
        }

        public String fieldError(String field) {
            return body.path("errors").path(field).asString();
        }

        /** Đòi đúng status mong đợi; sai thì báo kèm body để biết vì sao. */
        public Response expect(int expectedStatus) {
            if (status != expectedStatus) {
                throw new AssertionError("Mong đợi " + expectedStatus + " nhưng nhận " + status + ": " + body);
            }
            return this;
        }
    }

    /** Một người đang đăng nhập: email và cặp token. */
    public record Session(String email, String accessToken, String refreshToken) {
    }

    public record SignedUpload(String uploadUrl, Map<String, String> headers, String url) {
    }

    // ---- HTTP thô ----

    public Response get(String path, Session who) {
        return send(http.get().uri(path), who);
    }

    public Response post(String path, Object body, Session who) {
        return send(http.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body), who);
    }

    public Response put(String path, Object body, Session who) {
        return send(http.put().uri(path).contentType(MediaType.APPLICATION_JSON).body(body), who);
    }

    public Response delete(String path, Session who) {
        return send(http.delete().uri(path), who);
    }

    private Response send(RestClient.RequestHeadersSpec<?> spec, Session who) {
        if (who != null) {
            spec.header("Authorization", "Bearer " + who.accessToken());
        }
        return spec.exchange((request, response) -> new Response(response.getStatusCode().value(),
                response.bodyTo(JsonNode.class)));
    }

    // ---- Tài khoản ----

    /** Email chưa ai dùng, ví dụ "u7-3f9a1c2e@test.vn". */
    public static String newEmail() {
        return "u" + SEQUENCE.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.vn";
    }

    /** Đăng ký một user mới (role USER), trả về phiên đăng nhập của user đó. */
    public Session register() {
        String email = newEmail();
        Response r = post("/api/auth/register", Map.of("email", email, "password", PASSWORD), null).expect(201);
        return session(email, r);
    }

    public Session login(String email, String password) {
        Response r = post("/api/auth/login", Map.of("email", email, "password", password), null).expect(200);
        return session(email, r);
    }

    /**
     * Một admin mới. Không có API nào cấp quyền ADMIN, nên nâng role bằng SQL như cách tạo admin thật, rồi đăng
     * nhập lại: role nằm trong access token, token phát lúc còn là USER thì vẫn mang USER.
     */
    public Session admin() {
        Session user = register();
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE email = ?", user.email());
        return login(user.email(), PASSWORD);
    }

    private static Session session(String email, Response r) {
        return new Session(email, r.body().get("accessToken").asString(), r.body().get("refreshToken").asString());
    }

    // ---- Ảnh ----

    public Response requestProductUpload(Session admin, String contentType, long size) {
        return post("/api/admin/images/upload-url", Map.of("contentType", contentType, "size", size), admin);
    }

    public Response requestAvatarUpload(Session user, String contentType, long size) {
        return post("/api/users/me/avatar/upload-url", Map.of("contentType", contentType, "size", size), user);
    }

    public static SignedUpload signedUpload(Response response) {
        JsonNode body = response.expect(200).body();
        Map<String, String> headers = new HashMap<>();
        body.get("headers").properties().forEach(header -> headers.put(header.getKey(), header.getValue().asString()));
        return new SignedUpload(body.get("uploadUrl").asString(), Map.copyOf(headers), body.get("url").asString());
    }

    public Response attachAvatar(Session user, String url) {
        return put("/api/users/me", Map.of("avatar", url), user);
    }

    public String avatarKey(Session user) {
        return jdbc.queryForObject("SELECT avatar FROM users WHERE email = ?", String.class, user.email());
    }

    public String productImageKey(long productId) {
        return jdbc.queryForObject("SELECT image FROM products WHERE id = ?", String.class, productId);
    }

    public String albumImageKey(long productId) {
        return jdbc.queryForObject("SELECT url FROM product_images WHERE product_id = ?", String.class, productId);
    }

    public String variantImageKey(long variantId) {
        return jdbc.queryForObject("SELECT image FROM product_variants WHERE id = ?", String.class, variantId);
    }

    public String orderImageKey(long orderId) {
        return jdbc.queryForObject("SELECT product_image FROM order_items WHERE order_id = ?", String.class, orderId);
    }

    // ---- Danh mục, sản phẩm, tồn kho ----

    public long createCategory(Session admin) {
        String name = "Danh mục " + SEQUENCE.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 8);
        return id(post("/api/admin/categories", Map.of("name", name), admin).expect(201));
    }

    /**
     * Một sản phẩm mới trong một danh mục mới, mỗi phân loại giá 100.000₫ và còn `stock` cái.
     * Không truyền tên phân loại → sản phẩm không có phân loại (một phân loại mặc định tên "", API_SPEC §5.5).
     */
    public long createProduct(Session admin, int stock, String... variantNames) {
        List<String> names = variantNames.length == 0 ? List.of("") : List.of(variantNames);
        List<Map<String, Object>> variants = new ArrayList<>();
        for (String name : names) {
            variants.add(Map.of("name", name, "price", 100_000, "quantity", stock));
        }
        return id(post("/api/admin/products", newProduct(admin, variants), admin).expect(201));
    }

    public Response createProductWithImages(Session admin, String image, List<String> album, String variantImage) {
        Map<String, Object> variant = variant(null, "", 100_000, 1);
        variant.put("image", variantImage);
        Map<String, Object> body = newProduct(admin, List.of(variant));
        body.put("image", image);
        body.put("images", album);
        return post("/api/admin/products", body, admin);
    }

    private Map<String, Object> newProduct(Session admin, List<Map<String, Object>> variants) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Sản phẩm test " + SEQUENCE.incrementAndGet());
        body.put("variants", variants);
        body.put("categoryId", createCategory(admin));
        return body;
    }

    /**
     * Một phần tử của variants[] trong body PUT sản phẩm. `id` null = thêm mới (hoặc dựng lại dòng đã gỡ cùng tên).
     * Dùng HashMap vì Map.of không nhận giá trị null.
     */
    public static Map<String, Object> variant(Long id, String name, int price, int quantity) {
        Map<String, Object> v = new HashMap<>();
        v.put("id", id);
        v.put("name", name);
        v.put("price", price);
        v.put("quantity", quantity);
        return v;
    }

    /**
     * Sửa sản phẩm, thay toàn bộ phân loại bằng `variants` (API_SPEC §5.5). Các field khác (tên, mô tả, ảnh, danh mục)
     * chép lại từ GET, vì PUT ghi đè cả sản phẩm: bỏ trống là xoá.
     */
    public Response putVariants(Session admin, long productId, List<Map<String, Object>> variants) {
        JsonNode product = get("/api/products/" + productId, null).expect(200).body();
        List<String> images = new ArrayList<>();
        product.get("images").forEach(url -> images.add(url.asString()));
        Map<String, Object> body = new HashMap<>();
        body.put("name", product.get("name").asString());
        body.put("description", product.get("description").isNull() ? null : product.get("description").asString());
        body.put("image", product.get("image").isNull() ? null : product.get("image").asString());
        body.put("images", images);
        body.put("categoryId", product.get("category").get("id").asString());
        body.put("variants", variants);
        return put("/api/admin/products/" + productId, body, admin);
    }

    /**
     * Thêm một phân loại (giá 100.000₫, còn `stock` cái) vào sản phẩm đã có, giữ nguyên các phân loại đang có; trả về
     * id phân loại mới. Dùng để có id phân loại xen kẽ giữa hai sản phẩm — điều kiện để thử thứ tự khoá ở
     * DATABASE_DESIGN.md §5.
     */
    public long addVariant(Session admin, long productId, String name, int stock) {
        List<Map<String, Object>> variants = new ArrayList<>();
        for (JsonNode v : get("/api/products/" + productId, null).expect(200).body().get("variants")) {
            variants.add(variant(Long.parseLong(v.get("id").asString()), v.get("name").asString(),
                    v.get("price").asInt(), v.get("quantity").asInt()));
        }
        variants.add(variant(null, name, 100_000, stock));
        for (JsonNode v : putVariants(admin, productId, variants).expect(200).body().get("variants")) {
            if (v.get("name").asString().equals(name)) {
                return Long.parseLong(v.get("id").asString());
            }
        }
        throw new AssertionError("Không thấy phân loại " + name + " trong response");
    }

    /** Id các phân loại còn bán của sản phẩm, theo thứ tự hiển thị. */
    public List<Long> variantIds(long productId) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode v : get("/api/products/" + productId, null).expect(200).body().get("variants")) {
            ids.add(Long.parseLong(v.get("id").asString()));
        }
        return ids;
    }

    /** Tổng tồn kho của mọi phân loại của sản phẩm, đọc qua API công khai. */
    public int stockOf(long productId) {
        int total = 0;
        for (JsonNode v : get("/api/products/" + productId, null).expect(200).body().get("variants")) {
            total += v.get("quantity").asInt();
        }
        return total;
    }

    /** Số đã bán của sản phẩm. */
    public int soldOf(long productId) {
        return get("/api/products/" + productId, null).expect(200).body().get("sold").asInt();
    }

    // ---- Giỏ hàng, đơn hàng ----

    /**
     * Thêm sản phẩm KHÔNG có phân loại vào giỏ (gửi id phân loại mặc định của nó), trả về id dòng giỏ.
     * Sản phẩm có nhiều phân loại thì báo lỗi ngay: test phải nói rõ phân loại nào, qua {@link #addVariantToCart}.
     */
    public long addToCart(Session user, long productId, int quantity) {
        List<Long> variants = variantIds(productId);
        if (variants.size() != 1) {
            throw new IllegalArgumentException("Sản phẩm " + productId + " có " + variants.size()
                    + " phân loại, dùng addVariantToCart");
        }
        return addVariantToCart(user, variants.get(0), quantity);
    }

    /** Thêm vào giỏ theo phân loại. Trả 200 chứ không 201: phân loại đã có trong giỏ thì cộng dồn (§7.2). */
    public long addVariantToCart(Session user, long variantId, int quantity) {
        return id(post("/api/cart/items", Map.of("variantId", variantId, "quantity", quantity), user).expect(200));
    }

    /** Đặt hàng (COD) với các dòng giỏ đã chọn; trả nguyên response để test tự kiểm 201 hay 409. */
    public Response placeOrder(Session user, List<Long> cartItemIds) {
        Map<String, Object> body = Map.of(
                "cartItemIds", cartItemIds,
                "recipientName", "Người Nhận Test",
                "recipientPhone", "0912345678",
                "shippingAddress", "1 Đường Test, Quận 1, TP.HCM",
                "paymentMethod", "COD");
        return post("/api/orders", body, user);
    }

    /** Mua `quantity` cái của sản phẩm không có phân loại: thêm vào giỏ rồi đặt ngay; trả về id đơn. */
    public long buy(Session user, long productId, int quantity) {
        long cartItemId = addToCart(user, productId, quantity);
        return id(placeOrder(user, List.of(cartItemId)).expect(201));
    }

    /** Như {@link #buy} nhưng theo phân loại. */
    public long buyVariant(Session user, long variantId, int quantity) {
        long cartItemId = addVariantToCart(user, variantId, quantity);
        return id(placeOrder(user, List.of(cartItemId)).expect(201));
    }

    /** Id trong body, API trả id dạng chuỗi (API_SPEC §1.3). */
    public static long id(Response r) {
        return Long.parseLong(r.body().get("id").asString());
    }
}
