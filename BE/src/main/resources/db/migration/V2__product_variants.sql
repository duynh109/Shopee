-- Phân loại hàng (DATABASE_DESIGN.md §3.9): giá và tồn kho chuyển từ products xuống product_variants; giỏ hàng
-- và đơn hàng trỏ tới phân loại. Chạy trên DB đã có dữ liệu nên vừa đổi bảng vừa chuyển dữ liệu, thứ tự các bước
-- giải thích ở DATABASE_DESIGN.md mục 9 "Migration V2".
--
-- MySQL tự commit sau mỗi lệnh CREATE/ALTER/DROP: hỏng giữa chừng thì phần đã chạy KHÔNG được gỡ lại.
-- Đã chạy rồi thì không sửa file này (checksum), đổi gì thì thêm V3__...

-- 1. Bảng phân loại. Khoá ngoại product_id dùng chung index của uq_variant_product_name (product_id đứng đầu).
CREATE TABLE product_variants (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    product_id            BIGINT       NOT NULL,
    name                  VARCHAR(50)  NOT NULL,
    price                 BIGINT       NOT NULL,
    price_before_discount BIGINT       DEFAULT NULL,
    quantity              INT          NOT NULL,
    image                 VARCHAR(255) DEFAULT NULL,
    sort_order            INT          NOT NULL,
    deleted_at            DATETIME(6)  DEFAULT NULL,
    created_at            DATETIME(6)  NOT NULL,
    updated_at            DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_variant_product_name UNIQUE (product_id, name),
    CONSTRAINT fk_variant_product FOREIGN KEY (product_id) REFERENCES products (id),
    CONSTRAINT ck_variant_quantity CHECK (quantity >= 0),
    CONSTRAINT ck_variant_price CHECK (price > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 2. Mỗi sản phẩm có sẵn thành một phân loại mặc định (tên ''), mang theo giá và tồn kho của nó.
-- Kể cả sản phẩm đã xoá mềm: đơn cũ vẫn trỏ tới chúng, bước 4 cần một phân loại cho mọi dòng đơn.
-- Thời gian chép từ sản phẩm thay vì NOW(): NOW() theo múi giờ của MySQL, còn app ghi mọi cột thời gian theo UTC.
INSERT INTO product_variants (product_id, name, price, price_before_discount, quantity, image, sort_order,
                              deleted_at, created_at, updated_at)
SELECT id, '', price, price_before_discount, quantity, NULL, 0, deleted_at, created_at, updated_at
FROM products;

-- 3. Giỏ hàng: product_id → variant_id. Cột mới tạm cho NULL để thêm được vào bảng đang có dòng, điền xong mới
-- đặt NOT NULL (còn sót dòng NULL thì lệnh MODIFY báo lỗi, migration dừng ở đây).
ALTER TABLE cart_items ADD COLUMN variant_id BIGINT DEFAULT NULL;

UPDATE cart_items ci
JOIN product_variants v ON v.product_id = ci.product_id AND v.name = ''
SET ci.variant_id = v.id;

ALTER TABLE cart_items MODIFY variant_id BIGINT NOT NULL;

-- uq_cart_variant phải có TRƯỚC khi bỏ uq_cart_item: khoá ngoại fk_cart_user đang dựa vào index của uq_cart_item,
-- MySQL không cho bỏ nó khi chưa có index khác bắt đầu bằng user_id (lỗi 1553). uq_cart_variant gánh luôn
-- fk_cart_user, nên không cần index riêng cho user_id; variant_id đứng sau nên cần idx_cart_variant cho khoá ngoại.
ALTER TABLE cart_items
    ADD CONSTRAINT uq_cart_variant UNIQUE (user_id, variant_id),
    ADD INDEX idx_cart_variant (variant_id),
    ADD CONSTRAINT fk_cart_variant FOREIGN KEY (variant_id) REFERENCES product_variants (id);

ALTER TABLE cart_items DROP INDEX uq_cart_item;
ALTER TABLE cart_items DROP FOREIGN KEY fk_cart_product;
ALTER TABLE cart_items DROP INDEX idx_cart_product;
ALTER TABLE cart_items DROP COLUMN product_id;

-- 4. Dòng đơn hàng: giữ product_id (đơn vẫn mở được trang sản phẩm), thêm variant_id và bản sao tên phân loại.
-- variant_name để NULL cho đơn cũ: lúc đó chưa có phân loại.
ALTER TABLE order_items
    ADD COLUMN variant_id BIGINT DEFAULT NULL,
    ADD COLUMN variant_name VARCHAR(50) DEFAULT NULL;

UPDATE order_items oi
JOIN product_variants v ON v.product_id = oi.product_id AND v.name = ''
SET oi.variant_id = v.id;

ALTER TABLE order_items MODIFY variant_id BIGINT NOT NULL;

ALTER TABLE order_items
    ADD INDEX idx_item_variant (variant_id),
    ADD CONSTRAINT fk_item_variant FOREIGN KEY (variant_id) REFERENCES product_variants (id);

-- 5. Tồn kho giờ chỉ nằm ở product_variants. price và price_before_discount ở lại products: bản sao giá của
-- phân loại rẻ nhất, cho danh sách lọc và sắp theo giá mà không phải join.
ALTER TABLE products DROP COLUMN quantity;
