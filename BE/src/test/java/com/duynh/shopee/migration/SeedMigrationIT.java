package com.duynh.shopee.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.duynh.shopee.support.IntegrationTest;
import com.duynh.shopee.support.TestApi;

import tools.jackson.databind.JsonNode;

/**
 * Bật profile demo trên một DB trống: Flyway chạy schema (1), dữ liệu mẫu (1.1), chuyển sang phân loại hàng (2), rồi
 * dữ liệu mẫu cho phân loại (2.1), đổi URL ảnh thành key (3), và dữ liệu đó dùng được thật.
 * Đổi profile nên lớp này có context riêng, container riêng — dữ liệu mẫu không lẫn với dữ liệu của test khác.
 */
@ActiveProfiles("demo")
@TestPropertySource(properties = "app.storage.public-url=https://images.example.test/")
class SeedMigrationIT extends IntegrationTest {

    @Test
    void chayDuSchemaVaDuLieuMau() {
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank",
                String.class)).containsExactly("1", "1.1", "2", "2.1", "3");
    }

    @Test
    void soDongDungNhuDuLieuMau() {
        Map<String, Integer> expected = Map.of("users", 4, "categories", 12, "products", 69, "product_variants", 84,
                "product_images", 207, "orders", 8, "order_items", 13, "cart_items", 5);
        expected.forEach((table, rows) -> assertThat(
                jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).as(table).isEqualTo(rows));
    }

    @Test
    void giaSanPhamBangGiaPhanLoaiReNhat() {
        // Phân loại rẻ nhất = giá thấp nhất, hoà giá thì sort_order nhỏ hơn (Product.refreshPriceFromVariants).
        // INNER JOIN nên sản phẩm không còn phân loại nào cũng làm số đếm hụt.
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM products p
                JOIN product_variants v ON v.id = (
                    SELECT v2.id FROM product_variants v2
                    WHERE v2.product_id = p.id AND v2.deleted_at IS NULL
                    ORDER BY v2.price, v2.sort_order LIMIT 1)
                WHERE p.price = v.price AND p.price_before_discount <=> v.price_before_discount
                """, Integer.class)).isEqualTo(69);
    }

    @Test
    void sanPhamCoPhanLoaiMau_docDuocQuaApi() {
        JsonNode heels = api.get("/api/products/39", null).expect(200).body();
        assertThat(heels.get("price").asLong()).isEqualTo(459_000);
        JsonNode variants = heels.get("variants");
        assertThat(variants.size()).isEqualTo(8);
        assertThat(variants.get(0).get("name").asString()).isEqualTo("Đỏ, 35");
        assertThat(variants.get(4).get("name").asString()).isEqualTo("Đen, 35");
        assertThat(variants.get(4).get("image").asString())
                .isEqualTo("https://images.example.test/e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg");

        JsonNode iphone = api.get("/api/products/13", null).expect(200).body().get("variants");
        assertThat(iphone.get(2).get("name").asString()).isEqualTo("512GB");
        assertThat(iphone.get(2).get("quantity").asInt()).isZero();
    }

    @Test
    void taiKhoanMauDangNhapDuoc_vaAdminCoQuyenAdmin() {
        api.login("an.nguyen@gmail.com", TestApi.PASSWORD);
        TestApi.Session admin = api.login("admin@shopeeclone.vn", TestApi.PASSWORD);
        assertThat(api.get("/api/admin/users", admin).expect(200).body().get("totalItems").asInt()).isEqualTo(4);
    }

    @Test
    void apiGhepDiaChiKhoAnhVaoKeyCuaAnhMau() {
        String url = api.get("/api/products?limit=1", null).expect(200).body().get("items").get(0).get("image").asString();
        assertThat(url).matches("https://images\\.example\\.test/[0-9a-f-]{36}\\.jpg");
    }
}
