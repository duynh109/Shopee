-- Dữ liệu mẫu cho phân loại hàng. Chỉ chạy ở profile "demo", ngay sau V2 (V2 đã cho mỗi sản phẩm một phân loại
-- mặc định tên ''). Ở đây biến 4 sản phẩm có sẵn thành sản phẩm có nhiều phân loại, chọn sao cho khớp ảnh thật:
--   2  Áo thun gaming     → theo size (S…XXL), XXL đắt hơn
--   13 iPhone 13 Pro      → theo dung lượng, bản 512GB hết hàng (quantity 0)
--   21 Ốp lưng iPhone 12  → theo đời máy
--   39 Giày cao gót       → màu × size; mỗi màu có ảnh riêng (màu Đen mượn ảnh của sản phẩm 38 — cùng mẫu, màu đen)
--
-- Phân loại mặc định của mỗi sản phẩm được đổi tên thành phân loại đầu tiên, không xoá: dòng giỏ mẫu đang trỏ tới nó
-- (cart_items id 14 → sản phẩm 13, id 15 → sản phẩm 21) vẫn hợp lệ. Phân loại mới không ghi id, để AUTO_INCREMENT cấp.
-- products.price / price_before_discount luôn bằng phân loại rẻ nhất (hoà giá thì sort_order nhỏ hơn), như
-- Product.refreshPriceFromVariants() làm khi admin lưu. Đã chạy rồi thì không sửa file này.

-- 2: Áo thun — size.
UPDATE `product_variants` SET `name` = 'S', `quantity` = 30, `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `product_id` = 2 AND `name` = '';
INSERT INTO `product_variants` (`product_id`, `name`, `price`, `price_before_discount`, `quantity`, `image`, `sort_order`, `created_at`, `updated_at`) VALUES
(2, 'M',   189000, 249000, 60, NULL, 1, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(2, 'L',   189000, 249000, 55, NULL, 2, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(2, 'XL',  189000, 249000, 40, NULL, 3, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(2, 'XXL', 209000, 269000, 15, NULL, 4, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000');

-- 13: iPhone — dung lượng. Tên sản phẩm bỏ "128GB" vì giờ đó là phân loại.
UPDATE `products` SET `name` = 'Điện Thoại iPhone 13 Pro Chính Hãng VN/A', `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `id` = 13;
UPDATE `product_variants` SET `name` = '128GB', `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `product_id` = 13 AND `name` = '';
INSERT INTO `product_variants` (`product_id`, `name`, `price`, `price_before_discount`, `quantity`, `image`, `sort_order`, `created_at`, `updated_at`) VALUES
(13, '256GB', 21490000, 27990000, 12, NULL, 1, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(13, '512GB', 26990000, 33990000,  0, NULL, 2, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000');

-- 21: Ốp lưng — đời máy. Phân loại mặc định thành "iPhone 12 / 12 Pro" (đứng giữa, sort_order 1).
UPDATE `products` SET `name` = 'Ốp Lưng iPhone 12 Series Silicone MagSafe Màu Mận', `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `id` = 21;
UPDATE `product_variants` SET `name` = 'iPhone 12 / 12 Pro', `sort_order` = 1, `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `product_id` = 21 AND `name` = '';
INSERT INTO `product_variants` (`product_id`, `name`, `price`, `price_before_discount`, `quantity`, `image`, `sort_order`, `created_at`, `updated_at`) VALUES
(21, 'iPhone 12 mini',    390000, 590000, 40, NULL, 0, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(21, 'iPhone 12 Pro Max', 450000, 650000, 35, NULL, 2, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000');

-- 39: Giày cao gót — màu × size, mỗi màu một ảnh. Màu Đen rẻ hơn nên giá sản phẩm đổi theo nó (499.000 → 459.000).
UPDATE `products` SET `name` = 'Giày Cao Gót Nữ Mũi Nhọn Da Bóng', `price` = 459000, `price_before_discount` = 690000,
  `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `id` = 39;
UPDATE `product_variants` SET `name` = 'Đỏ, 35', `quantity` = 4,
  `image` = '${image-base-url}5144345e-df07-482a-baa1-63858c0cc977.jpg', `updated_at` = '2026-11-20 09:00:00.000000'
WHERE `product_id` = 39 AND `name` = '';
INSERT INTO `product_variants` (`product_id`, `name`, `price`, `price_before_discount`, `quantity`, `image`, `sort_order`, `created_at`, `updated_at`) VALUES
(39, 'Đỏ, 36', 499000, 690000, 8, '${image-base-url}5144345e-df07-482a-baa1-63858c0cc977.jpg', 1, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(39, 'Đỏ, 37', 499000, 690000, 9, '${image-base-url}5144345e-df07-482a-baa1-63858c0cc977.jpg', 2, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(39, 'Đỏ, 38', 499000, 690000, 5, '${image-base-url}5144345e-df07-482a-baa1-63858c0cc977.jpg', 3, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(39, 'Đen, 35', 459000, 690000, 3, '${image-base-url}e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg', 4, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(39, 'Đen, 36', 459000, 690000, 7, '${image-base-url}e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg', 5, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(39, 'Đen, 37', 459000, 690000, 6, '${image-base-url}e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg', 6, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000'),
(39, 'Đen, 38', 459000, 690000, 4, '${image-base-url}e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg', 7, '2026-11-20 09:00:00.000000', '2026-11-20 09:00:00.000000');
