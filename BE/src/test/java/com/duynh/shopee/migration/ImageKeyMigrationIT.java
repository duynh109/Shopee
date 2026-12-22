package com.duynh.shopee.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Migration V3 đổi năm cột ảnh từ URL đầy đủ sang key và thêm CHECK chặn URL (DATABASE_DESIGN.md §3.10, mục 9).
 *
 * Tự gọi Flyway và đọc bằng SQL như VariantMigrationIT: cần dừng ở 2.1 để chụp dữ liệu cũ. Hai container: V3 hỏng
 * giữa chừng thì DB nằm ở trạng thái nửa vời (DDL của MySQL không rollback), không dùng chung được với ca chạy đúng.
 */
@Testcontainers
class ImageKeyMigrationIT {

    static final String OLD_PREFIX = "http://localhost:8081/images/";

    /** bảng → cột ảnh, đúng năm ô của §3.10. */
    static final Map<String, String> IMAGE_COLUMNS = new LinkedHashMap<>();
    static {
        IMAGE_COLUMNS.put("users", "avatar");
        IMAGE_COLUMNS.put("products", "image");
        IMAGE_COLUMNS.put("product_images", "url");
        IMAGE_COLUMNS.put("product_variants", "image");
        IMAGE_COLUMNS.put("order_items", "product_image");
    }

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @Container
    static final MySQLContainer MYSQL_FOREIGN_URL = new MySQLContainer("mysql:8.4");

    static JdbcTemplate jdbc;

    /** bảng → (id → giá trị cột ảnh ở 2.1), chỉ các ô khác NULL. */
    static final Map<String, Map<Long, String>> before = new LinkedHashMap<>();

    @BeforeAll
    static void migrateTu2_1Len3() {
        jdbc = jdbcOf(MYSQL);
        migrate(MYSQL, "2.1");
        // Dữ liệu mẫu không ai có avatar. DB dev thì có thể đã có (avatar upload khi ảnh còn trên đĩa BE): tạo một ô.
        assertThat(jdbc.update("UPDATE users SET avatar = ? WHERE id = 2", OLD_PREFIX + "avatar-cu.png")).isEqualTo(1);

        IMAGE_COLUMNS.forEach((table, column) -> before.put(table, valuesOf(jdbc, table, column)));
        migrate(MYSQL, "3");
    }

    @Test
    void chayDenVersion3() {
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank",
                String.class)).containsExactly("1", "1.1", "2", "2.1", "3");
    }

    @Test
    void moiOAnh_mangTienToCu_thanhKey() {
        IMAGE_COLUMNS.forEach((table, column) -> {
            Map<Long, String> old = before.get(table);
            // Cột nào không có ô nào thì test không chứng minh được gì cho cột đó.
            assertThat(old).as(table).isNotEmpty();
            assertThat(old.values()).as(table).allMatch(v -> v.startsWith(OLD_PREFIX));

            Map<Long, String> expected = new LinkedHashMap<>();
            old.forEach((id, url) -> expected.put(id, url.substring(OLD_PREFIX.length())));
            assertThat(valuesOf(jdbc, table, column)).as(table).isEqualTo(expected);
        });
        assertThat(before.get("product_images")).hasSize(207);
    }

    @Test
    void sauV3_ghiUrlVaoCotAnh_biCheckChan() {
        Map<String, String> constraint = Map.of("users", "ck_user_avatar_key", "products", "ck_product_image_key",
                "product_images", "ck_image_url_key", "product_variants", "ck_variant_image_key",
                "order_items", "ck_item_product_image_key");
        IMAGE_COLUMNS.forEach((table, column) -> {
            Map.Entry<Long, String> first = before.get(table).entrySet().iterator().next();
            long id = first.getKey();
            String update = "UPDATE " + table + " SET " + column + " = ? WHERE id = ?";

            assertThatThrownBy(() -> jdbc.update(update, "https://d111111abcdef8.cloudfront.net/a.jpg", id))
                    .as(table).isInstanceOf(DataAccessException.class).hasMessageContaining(constraint.get(table));
            // Key thì qua. Ghi lại đúng key đang có để không làm lệch test so dữ liệu (JUnit không hứa thứ tự test).
            jdbc.update(update, first.getValue().substring(OLD_PREFIX.length()), id);
        });
    }

    @Test
    void oLaKhongMangTienToCu_migrationDung_vaOdoGiuNguyen() {
        JdbcTemplate other = jdbcOf(MYSQL_FOREIGN_URL);
        migrate(MYSQL_FOREIGN_URL, "2.1");
        long id = other.queryForObject("SELECT MIN(id) FROM product_images", Long.class);
        other.update("UPDATE product_images SET url = 'https://ngoai.vn/a.jpg' WHERE id = ?", id);

        assertThatThrownBy(() -> migrate(MYSQL_FOREIGN_URL, "3"))
                .isInstanceOf(FlywayException.class).hasMessageContaining("ck_image_url_key");
        // Không bị cắt thành một key bịa ra: người chạy thấy đúng giá trị gốc mà quyết.
        assertThat(other.queryForObject("SELECT url FROM product_images WHERE id = ?", String.class, id))
                .isEqualTo("https://ngoai.vn/a.jpg");
    }

    private static void migrate(MySQLContainer mysql, String version) {
        Flyway.configure()
                .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                .locations("classpath:db/migration", "classpath:db/seed")
                .placeholders(Map.of("image-base-url", OLD_PREFIX))
                .target(version)
                .load()
                .migrate();
    }

    private static JdbcTemplate jdbcOf(MySQLContainer mysql) {
        return new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
    }

    private static Map<Long, String> valuesOf(JdbcTemplate jdbc, String table, String column) {
        Map<Long, String> values = new LinkedHashMap<>();
        jdbc.query("SELECT id, " + column + " FROM " + table + " WHERE " + column + " IS NOT NULL ORDER BY id",
                rs -> { values.put(rs.getLong(1), rs.getString(2)); });
        return values;
    }
}
