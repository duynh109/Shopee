package com.duynh.shopee.product;

import static com.duynh.shopee.support.TestApi.variant;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.duynh.shopee.support.IntegrationTest;
import com.duynh.shopee.support.TestApi.Response;
import com.duynh.shopee.support.TestApi.Session;

import tools.jackson.databind.JsonNode;

/**
 * Admin sửa phân loại qua PUT /api/admin/products/{id} (API_SPEC §5.5): thêm, sửa, bỏ, dựng lại, đổi tên chéo.
 * Mọi sản phẩm tạo ở đây có phân loại giá 100.000₫ (TestApi.createProduct).
 */
class ProductVariantIT extends IntegrationTest {

    @Test
    void themPhanLoaiMoi_giaSanPhamTheoPhanLoaiReNhat() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 5, "Đỏ");
        long red = api.variantIds(product).get(0);

        JsonNode body = api.putVariants(admin, product, List.of(
                variant(red, "Đỏ", 100_000, 5),
                variant(null, "Xanh", 80_000, 3))).expect(200).body();

        assertThat(names(body)).containsExactly("Đỏ", "Xanh");
        assertThat(body.get("variants").get(0).get("id").asString()).isEqualTo(String.valueOf(red));
        assertThat(body.get("price").asLong()).isEqualTo(80_000);
    }

    @Test
    void boPhanLoai_gioCuaMoiNguoiMatDongDo_donCuVanHienDu() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 10, "Đỏ", "Xanh");
        long red = api.variantIds(product).get(0);
        long blue = api.variantIds(product).get(1);
        Session buyer = api.register();
        long order = api.buyVariant(buyer, blue, 1);
        Session other = api.register();
        api.addVariantToCart(other, red, 1);
        api.addVariantToCart(other, blue, 2);

        JsonNode body = api.putVariants(admin, product, List.of(variant(red, "Đỏ", 100_000, 10))).expect(200).body();

        assertThat(names(body)).containsExactly("Đỏ");
        JsonNode cart = api.get("/api/cart", other).expect(200).body();
        assertThat(cart.size()).isEqualTo(1);
        assertThat(cart.get(0).get("variant").get("id").asString()).isEqualTo(String.valueOf(red));
        // Đơn đã mua phân loại bị bỏ vẫn đọc được, tên phân loại lấy từ cột snapshot.
        JsonNode item = api.get("/api/orders/" + order, buyer).expect(200).body().get("items").get(0);
        assertThat(item.get("variantName").asString()).isEqualTo("Xanh");
        assertThat(item.get("variantId").asString()).isEqualTo(String.valueOf(blue));
        // Phân loại đã bỏ không thêm vào giỏ được nữa.
        assertThat(api.post("/api/cart/items", Map.of("variantId", blue, "quantity", 1), other).status())
                .isEqualTo(404);

        // Dòng giỏ phải bị xoá thật, không chỉ bị giấu: GET /api/cart lọc dòng của phân loại đã gỡ (JOIN FETCH), nên
        // dòng còn sót thì nhìn giỏ không thấy gì lạ — cho tới khi admin dựng lại "Xanh" và nó hiện lại trong giỏ.
        api.putVariants(admin, product, List.of(
                variant(red, "Đỏ", 100_000, 10),
                variant(null, "Xanh", 100_000, 10))).expect(200);
        assertThat(api.get("/api/cart", other).expect(200).body().size()).isEqualTo(1);
    }

    @Test
    void themLaiCungTenPhanLoaiDaBo_dungLaiDongCu_khong409() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 5, "Đỏ", "Xanh");
        long red = api.variantIds(product).get(0);
        long blue = api.variantIds(product).get(1);
        api.putVariants(admin, product, List.of(variant(red, "Đỏ", 100_000, 5))).expect(200);

        JsonNode body = api.putVariants(admin, product, List.of(
                variant(red, "Đỏ", 100_000, 5),
                variant(null, "Xanh", 120_000, 7))).expect(200).body();

        JsonNode revived = body.get("variants").get(1);
        assertThat(revived.get("id").asString()).isEqualTo(String.valueOf(blue));
        assertThat(revived.get("price").asLong()).isEqualTo(120_000);
        assertThat(revived.get("quantity").asInt()).isEqualTo(7);
    }

    @Test
    void doiTenCheoHaiPhanLoai_trongMotLanLuu() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 5, "Đỏ", "Xanh");
        long red = api.variantIds(product).get(0);
        long blue = api.variantIds(product).get(1);

        JsonNode body = api.putVariants(admin, product, List.of(
                variant(red, "Xanh", 100_000, 5),
                variant(blue, "Đỏ", 100_000, 5))).expect(200).body();

        assertThat(names(body)).containsExactly("Xanh", "Đỏ");
        assertThat(body.get("variants").get(0).get("id").asString()).isEqualTo(String.valueOf(red));
    }

    @Test
    void doiTenSangTenCuaPhanLoaiDaBo() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 5, "Đỏ", "Xanh");
        long red = api.variantIds(product).get(0);
        // Bỏ "Xanh" (xoá mềm, dòng vẫn còn dưới DB với tên "Xanh").
        api.putVariants(admin, product, List.of(variant(red, "Đỏ", 100_000, 5))).expect(200);

        JsonNode body = api.putVariants(admin, product, List.of(variant(red, "Xanh", 100_000, 5))).expect(200).body();

        assertThat(names(body)).containsExactly("Xanh");
        assertThat(body.get("variants").get(0).get("id").asString()).isEqualTo(String.valueOf(red));
    }

    @Test
    void sanPhamKhongPhanLoai_chuyenSangNhieuPhanLoai_gioCuaPhanLoaiMacDinhBiDon() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 5);
        Session buyer = api.register();
        api.addToCart(buyer, product, 1);

        JsonNode body = api.putVariants(admin, product, List.of(
                variant(null, "S", 90_000, 4),
                variant(null, "M", 95_000, 4))).expect(200).body();

        assertThat(names(body)).containsExactly("S", "M");
        assertThat(body.get("price").asLong()).isEqualTo(90_000);
        assertThat(api.get("/api/cart", buyer).expect(200).body().size()).isZero();
    }

    @Test
    void idCuaPhanLoaiDaBo_422() {
        Session admin = api.admin();
        long product = api.createProduct(admin, 5, "Đỏ", "Xanh");
        long red = api.variantIds(product).get(0);
        long blue = api.variantIds(product).get(1);
        api.putVariants(admin, product, List.of(variant(red, "Đỏ", 100_000, 5))).expect(200);

        Response r = api.putVariants(admin, product, List.of(variant(blue, "Xanh", 100_000, 5)));

        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("errors").get("variants[0].id").asString()).isEqualTo("Phân loại không thuộc sản phẩm này");
    }

    private static List<String> names(JsonNode product) {
        List<String> names = new ArrayList<>();
        product.get("variants").forEach(v -> names.add(v.get("name").asString()));
        return names;
    }
}
