-- Năm cột ảnh lưu key (tên file trong bucket) thay cho URL đầy đủ (DATABASE_DESIGN.md §3.10): URL = app.storage.public-url
-- + key, ghép lúc đọc, nên đổi domain ảnh chỉ là đổi cấu hình. Thứ tự và lý do ở DATABASE_DESIGN.md mục 9 "Migration V3".
--
-- Chỉ cắt ô mang ĐÚNG tiền tố mà BE cũ dùng để phục vụ ảnh. Ô lạ (URL trang ngoài) để nguyên, CHECK ngay sau đó
-- sẽ từ chối và migration dừng: người chạy phải tự xem ô đó, thay vì nó bị cắt thành một key không có thật.
-- MySQL tự commit sau mỗi ALTER: hỏng ở bảng thứ ba thì hai bảng đầu đã đổi xong. Backup DB dev trước khi chạy.

UPDATE users SET avatar = SUBSTRING(avatar, LENGTH('http://localhost:8081/images/') + 1)
WHERE avatar LIKE 'http://localhost:8081/images/%';
ALTER TABLE users ADD CONSTRAINT ck_user_avatar_key CHECK (avatar NOT LIKE '%/%');

UPDATE products SET image = SUBSTRING(image, LENGTH('http://localhost:8081/images/') + 1)
WHERE image LIKE 'http://localhost:8081/images/%';
ALTER TABLE products ADD CONSTRAINT ck_product_image_key CHECK (image NOT LIKE '%/%');

UPDATE product_images SET url = SUBSTRING(url, LENGTH('http://localhost:8081/images/') + 1)
WHERE url LIKE 'http://localhost:8081/images/%';
ALTER TABLE product_images ADD CONSTRAINT ck_image_url_key CHECK (url NOT LIKE '%/%');

UPDATE product_variants SET image = SUBSTRING(image, LENGTH('http://localhost:8081/images/') + 1)
WHERE image LIKE 'http://localhost:8081/images/%';
ALTER TABLE product_variants ADD CONSTRAINT ck_variant_image_key CHECK (image NOT LIKE '%/%');

UPDATE order_items SET product_image = SUBSTRING(product_image, LENGTH('http://localhost:8081/images/') + 1)
WHERE product_image LIKE 'http://localhost:8081/images/%';
ALTER TABLE order_items ADD CONSTRAINT ck_item_product_image_key CHECK (product_image NOT LIKE '%/%');
