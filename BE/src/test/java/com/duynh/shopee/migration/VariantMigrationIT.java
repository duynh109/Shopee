package com.duynh.shopee.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Migration V2 chuyển dữ liệu có sẵn sang phân loại hàng mà không mất gì (DATABASE_DESIGN.md mục 9).
 *
 * Không dựng app Spring như các IT khác: cần dừng ở 1.1 để chụp dữ liệu cũ rồi mới chạy 2, còn Spring luôn migrate
 * thẳng tới bản mới nhất. Nên test tự gọi Flyway và đọc bằng SQL. Viết SQL thẳng ở đây là có chủ ý (khác quy ước
 * dùng TestApi): thứ được kiểm chính là bảng, và ở 1.1 chưa có API nào của schema mới để gọi.
 */
@Testcontainers
class VariantMigrationIT {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    static JdbcTemplate jdbc;

    // Dữ liệu ở 1.1, chụp trước khi chạy V2.
    static List<Map<String, Object>> productsBefore;
    static List<Map<String, Object>> cartBefore;
    static List<Map<String, Object>> orderItemsBefore;

    @BeforeAll
    static void migrateTu1_1Len2() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));

        migrateTo("1.1");
        // Dữ liệu mẫu không có sản phẩm nào đã xoá mềm. Tự xoá mềm một sản phẩm đã có người mua để kiểm nhánh
        // "kể cả sản phẩm đã xoá mềm" của bước 2: thiếu nhánh đó thì dòng đơn của nó không có phân loại để trỏ.
        assertThat(jdbc.update("""
                UPDATE products SET deleted_at = '2026-01-01 00:00:00'
                WHERE id = (SELECT MIN(product_id) FROM order_items)""")).isEqualTo(1);

        productsBefore = jdbc.queryForList(
                "SELECT id, price, price_before_discount, quantity, deleted_at FROM products ORDER BY id");
        cartBefore = jdbc.queryForList("SELECT id, user_id, product_id, quantity FROM cart_items ORDER BY id");
        orderItemsBefore = jdbc.queryForList("SELECT id, product_id FROM order_items ORDER BY id");

        migrateTo("2");
    }

    private static void migrateTo(String version) {
        Flyway.configure()
                .dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration", "classpath:db/seed")
                .placeholders(Map.of("image-base-url", "http://localhost:8081/images/"))
                .target(version)
                .load()
                .migrate();
    }

    @Test
    void chayDuBaVersion() {
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank",
                String.class)).containsExactly("1", "1.1", "2");
    }

    @Test
    void moiSanPham_coDungMotPhanLoaiMacDinh_mangDungGiaVaKhoCu() {
        assertThat(productsBefore).hasSize(69);
        List<Map<String, Object>> variants = jdbc.queryForList("""
                SELECT product_id AS id, price, price_before_discount, quantity, deleted_at
                FROM product_variants WHERE name = '' AND sort_order = 0 ORDER BY product_id""");

        // So từng dòng: cùng sản phẩm, cùng giá, giá gốc (kể cả NULL), tồn kho, và trạng thái xoá mềm.
        assertThat(variants).isEqualTo(productsBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_variants", Integer.class)).isEqualTo(69);
    }

    @Test
    void moiDongGio_troToiPhanLoaiCuaDungSanPhamCu() {
        assertThat(cartBefore).isNotEmpty();
        List<Map<String, Object>> after = jdbc.queryForList("""
                SELECT ci.id, ci.user_id, v.product_id, ci.quantity
                FROM cart_items ci JOIN product_variants v ON v.id = ci.variant_id ORDER BY ci.id""");

        assertThat(after).isEqualTo(cartBefore);
    }

    @Test
    void moiDongDon_troToiPhanLoaiCuaDungSanPham_keCaSanPhamDaXoaMem() {
        assertThat(orderItemsBefore).isNotEmpty();
        List<Map<String, Object>> after = jdbc.queryForList("""
                SELECT oi.id, v.product_id FROM order_items oi
                JOIN product_variants v ON v.id = oi.variant_id AND v.product_id = oi.product_id ORDER BY oi.id""");

        assertThat(after).isEqualTo(orderItemsBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_items WHERE variant_name IS NOT NULL", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM order_items oi JOIN products p ON p.id = oi.product_id
                WHERE p.deleted_at IS NOT NULL""", Integer.class)).isPositive();
    }

    @Test
    void cotCuDaBo() {
        assertThat(columns("products")).doesNotContain("quantity");
        assertThat(columns("cart_items")).doesNotContain("product_id").contains("variant_id");
        assertThat(columns("order_items")).contains("product_id", "variant_id", "variant_name");
    }

    @Test
    void indexDungNhuThietKe_khongThuaIndexNaoMySqlTuTao() {
        // MySQL tự tạo index cho khoá ngoại chưa có index phù hợp, đặt tên theo khoá ngoại (fk_...). Không thấy tên
        // fk_ nào ở đây nghĩa là mọi khoá ngoại đều dùng một index đã khai tường minh.
        assertThat(indexes("cart_items")).containsExactlyInAnyOrder("PRIMARY", "uq_cart_variant", "idx_cart_variant");
        assertThat(indexes("order_items"))
                .containsExactlyInAnyOrder("PRIMARY", "idx_item_order", "idx_item_product", "idx_item_variant");
        assertThat(indexes("product_variants")).containsExactlyInAnyOrder("PRIMARY", "uq_variant_product_name");
    }

    @Test
    void rangBuocCuaBangMoi_chanDuLieuSai() {
        long productId = (Long) productsBefore.get(1).get("id");
        String insert = """
                INSERT INTO product_variants (product_id, name, price, quantity, sort_order, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, NOW(6), NOW(6))""";

        // Kiểm theo tên ràng buộc trong thông báo lỗi. Lớp ngoại lệ thì không: Spring xếp lỗi UNIQUE vào
        // DataIntegrityViolationException nhưng lỗi CHECK của MySQL (mã 3819) chỉ vào UncategorizedSQLException.
        // Phân loại mặc định thứ hai của cùng sản phẩm: '' trùng '' → uq_variant_product_name chặn.
        assertThatThrownBy(() -> jdbc.update(insert, productId, "", 1000, 1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uq_variant_product_name");
        assertThatThrownBy(() -> jdbc.update(insert, productId, "Âm kho", 1000, -1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("ck_variant_quantity");
        assertThatThrownBy(() -> jdbc.update(insert, productId, "Giá 0", 0, 1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("ck_variant_price");
    }

    private static List<String> columns(String table) {
        return jdbc.queryForList("""
                SELECT COLUMN_NAME FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?""", String.class, table);
    }

    private static List<String> indexes(String table) {
        return jdbc.queryForList("""
                SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?""", String.class, table);
    }
}
