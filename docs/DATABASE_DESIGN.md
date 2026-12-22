# Thiết kế Database — Ecommerce (Shopee Clone)

> Tài liệu này chốt schema hiện tại (9 bảng) và vạch lộ trình nâng cấp tiếp.
> Nguyên tắc: làm nhỏ nhưng làm đúng — những quyết định khó sửa về sau (kiểu dữ liệu tiền, snapshot dữ liệu
> giao dịch, ranh giới giữa giỏ hàng và đơn hàng) thì làm chuẩn ngay từ đầu; những thứ dễ thêm sau
> (đánh giá, voucher, nhiều shop) thì để dành.

---

## 1. Phạm vi từng phiên bản

| Phiên bản | Gồm gì |
|---|---|
| **v1 — đã có** | 8 bảng: `users`, `categories`, `products`, `product_images`, `cart_items`, `orders`, `order_items`, `refresh_tokens` |
| **v2 — đã có** | `product_variants` (phân loại hàng, mục 3.9): giá và tồn kho chuyển từ `products` xuống đây |
| **v2 — sắp tới** | `addresses`, `reviews`, `vouchers` (mục 7) |
| **v3 — mô hình sàn** | `shops`, `payments`, `shipments`, `inventory_logs`, `notifications` |

---

## 2. ERD

```
┌──────────────┐
│  categories  │
├──────────────┤
│ id (PK)      │
│ name         │
└──────┬───────┘
       │ 1
       │ n
┌──────▼───────────────┐        ┌────────────────┐
│      products        │──1:n──►│ product_images │
├──────────────────────┤        ├────────────────┤
│ id (PK)              │        │ id (PK)        │
│ category_id (FK)     │        │ product_id (FK)│
│ name, description    │        │ url            │
│ price ┐ chép từ phân │        │ sort_order     │
│ price_before_discount│        └────────────────┘
│       ┘ loại rẻ nhất │
│ sold, view, rating   │
│ image, deleted_at    │
└──────────┬───────────┘
           │ 1
           │ n
┌──────────▼───────────┐
│   product_variants   │
├──────────────────────┤
│ id (PK)              │
│ product_id (FK)      │
│ name ('' = mặc định) │
│ price                │
│ price_before_discount│
│ quantity  ← tồn kho  │
│ image, sort_order    │
│ deleted_at           │
│ UNIQUE(product_id,   │
│        name)         │
└───┬──────────────┬───┘
    │ 1            │ 1
    │ n            │ n
┌───▼────────────┐ │        ┌──────────────────────┐
│   cart_items   │ │        │        users         │        ┌──────────────────┐
├────────────────┤ │        ├──────────────────────┤        │  refresh_tokens  │
│ id (PK)        │ │   1:n  │ id (PK)              │  1:n   ├──────────────────┤
│ user_id (FK)   │◄┼────────┤ email (UNIQUE)       ├───────►│ id (PK)          │
│ variant_id (FK)│ │        │ password, name       │        │ user_id (FK)     │
│ quantity       │ │        │ phone, address       │        │ token_hash UNIQUE│
│                │ │        │ avatar, role         │        │ expires_at       │
│ UNIQUE(user_id,│ │        └──────────┬───────────┘        │ revoked_at       │
│       variant) │ │                   │ 1                  └──────────────────┘
└────────────────┘ │                   │ n
                   │        ┌──────────▼───────────┐
                   │        │        orders        │
                   │        ├──────────────────────┤
                   │        │ id (PK)              │
                   │        │ user_id (FK)         │
                   │        │ order_code (UNIQUE)  │
                   │        │ status               │
                   │        │ subtotal             │
                   │        │ shipping_fee         │
                   │        │ total_amount         │
                   │        │ recipient_name   ┐   │
                   │        │ recipient_phone  ├ snapshot
                   │        │ shipping_address ┘   │
                   │        │ payment_method       │
                   │        │ payment_status       │
                   │        └──────────┬───────────┘
                   │                   │ 1
                   │                   │ n
                   │        ┌──────────▼───────────┐
                   │   n    │     order_items      │
                   └───────►├──────────────────────┤
                            │ id (PK)              │
                            │ order_id (FK)        │
                            │ product_id (FK)      │
                            │ variant_id (FK)      │
                            │ product_name     ┐   │
                            │ variant_name     │   │
                            │ product_image    ├ snapshot
                            │ price            │   │
                            │ price_before_disc┘   │
                            │ quantity             │
                            └──────────────────────┘
```

Giỏ hàng và đơn hàng trỏ tới **phân loại** (`variant_id`), vì giá và tồn kho nằm ở đó. `order_items` giữ thêm
`product_id` làm đường dẫn quay về trang sản phẩm (mục 3.7); `cart_items` thì không, sản phẩm lấy qua phân loại
(mục 3.5).

Hai nhánh cần phân biệt rõ ngay từ đầu:

- **`cart_items`** — giỏ hàng. Dữ liệu tạm, thay đổi liên tục, **không lưu giá** (luôn hiển thị giá hiện
  tại của sản phẩm).
- **`orders` + `order_items`** — đơn hàng. Dữ liệu giao dịch, **bất biến sau khi tạo**, chụp lại mọi thứ
  tại thời điểm đặt.

### Vì sao `cart_items` và `orders` không nối với nhau?

Đơn hàng được tạo **từ** giỏ hàng, nhưng giữa hai bảng **cố ý không có khoá ngoại**. Cần phân biệt hai
loại quan hệ:

| Loại | Ví dụ | Có lưu vào DB không? |
|---|---|---|
| **Quan hệ cấu trúc** — đúng lâu dài | `orders → users`, `order_items → orders` | Có, bằng khoá ngoại |
| **Quan hệ quy trình** — chỉ tồn tại trong một khoảnh khắc | `cart_items → orders` | Không |

Lý do rất cụ thể: **sau khi đặt hàng xong, các dòng giỏ hàng bị xoá** (bước 7, mục 6). Nếu đặt khoá ngoại
`cart_items.order_id` thì ngay sau khi đơn được tạo, những dòng mang khoá ngoại đó đã biến mất — một cột
không bao giờ có dữ liệu để đọc. Khoá ngoại dùng để mô tả sự thật **bền vững**, còn giỏ hàng chỉ là
nguyên liệu đầu vào của một quy trình.

Lưu ý thêm: cả hai bảng đều trỏ tới `users`, nhưng **cùng có chung một cha không tạo thành quan hệ giữa
hai con**. Join chúng qua `user_id` sẽ cho ra tích của mọi dòng giỏ hàng với mọi đơn hàng của người đó —
kết quả vô nghĩa. Chúng là quan hệ anh em, không phải cha–con.

Tách rời như vậy còn mang lại hai lợi ích:

1. **Đơn hàng tự đứng vững một mình.** Nhờ snapshot (mục 4.1), `order_items` đã chép sẵn tên, ảnh, giá —
   đơn hàng không cần biết nó sinh ra từ đâu, cũng không phụ thuộc vào việc sản phẩm sau này còn tồn tại
   hay không.
2. **Giỏ hàng không nhất thiết là nguồn duy nhất.** Luồng đặt hàng thẳng từ trang sản phẩm, không qua giỏ, là
   chuyện thường ở các sàn. Nếu `orders` bị buộc chặt vào `cart_items` thì luồng đó không làm được, hoặc phải
   tạo dòng giỏ hàng giả rồi xoá ngay. (Nút "Mua ngay" của FE hiện vẫn đi qua giỏ: thêm vào giỏ rồi sang trang
   đặt hàng chỉ với dòng vừa thêm, vì `POST /api/orders` nhận `cartItemIds`. Schema không chặn đường thêm luồng
   đặt thẳng.)

Ví von: giỏ hàng như cái rổ nhựa trong siêu thị, đơn hàng như tờ hoá đơn in ở quầy. Hàng chuyển từ rổ sang
hoá đơn, rồi rổ được trả về chỗ cũ. Tờ hoá đơn không có dòng nào ghi "hàng này lấy từ rổ số 7" — tự nó
đã đầy đủ thông tin.

---

## 3. Chi tiết từng bảng

> **SQL trong mục này là bản thiết kế, viết cho dễ đọc; schema thật do Flyway dựng** từ
> các file trong `BE/src/main/resources/db/migration` (mục 9): `V1__baseline.sql` dựng tám bảng đầu, `V2__product_variants.sql`
> thêm phân loại hàng và sửa ba bảng liên quan, `V3__image_keys.sql` đổi năm cột ảnh từ URL sang key (mục 3.10). Tên ràng buộc và index trong migration trùng với tên
> trong SQL dưới đây (`fk_cart_user`, `uq_cart_variant`, `idx_order_created`…). Ràng buộc nào ở đây viết gọn không
> tên thì V1 đặt tên: `uq_user_email`, `uq_category_name`, `uq_order_code`, `ck_order_status`,
> `ck_order_payment_method`, `ck_order_payment_status`. Khác biệt về hình thức:
>
> - Cột thời gian là `DATETIME(6)` (tới micro-giây), không phải `DATETIME`.
> - Không có `DEFAULT` nào ở tầng DB. Giá trị ban đầu (`role = 'USER'`, `sold = 0`, `payment_status =
>   'UNPAID'`…) do code gán lúc tạo entity.
> - MySQL bắt mỗi khoá ngoại phải có một index bắt đầu bằng cột của nó. Chỗ nào SQL dưới đây chưa có, migration
>   khai thêm: `idx_cart_variant`, `idx_item_product`, `idx_item_variant`, `idx_refresh_user`.
> - `products` mới có `idx_product_category`; các index còn lại của bảng đó chưa tạo (§3.3).
> - Mọi bảng `ENGINE = InnoDB`, bảng mã `utf8mb4` / `utf8mb4_0900_ai_ci` (phép tính byte ở §3.3 dựa vào đó).
>
> Khác biệt về **hành vi** thì chỉ có một, ghi ngay tại bảng đó: khoá ngoại `product_images.product_id`
> không có `ON DELETE CASCADE` (§3.4).

### 3.1. `users`

```sql
CREATE TABLE users (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password      VARCHAR(100) NOT NULL,
    name          VARCHAR(255)     NULL,
    phone         VARCHAR(20)      NULL,
    address       VARCHAR(255)     NULL,
    date_of_birth DATE             NULL,
    avatar        VARCHAR(255)     NULL,   -- key ảnh, không phải URL (mục 3.10)
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at    DATETIME     NOT NULL,
    updated_at    DATETIME     NOT NULL,

    CONSTRAINT ck_user_avatar_key CHECK (avatar NOT LIKE '%/%')
);
```

| Cột | Ghi chú |
|---|---|
| `email` | `UNIQUE` ở tầng DB, **không chỉ** kiểm tra ở tầng code. Hai request đăng ký cùng lúc cùng email có thể cùng vượt qua bước `findByEmail()` — chỉ ràng buộc DB mới chặn được triệt để. Độ dài `255` vì RFC 5321 cho phép địa chỉ tới 254 kí tự — cắt ngắn hơn là từ chối email hợp lệ |
| `password` | Lưu **hash BCrypt**, luôn dài đúng 60 ký tự. `VARCHAR(100)` cho dư. Cột này không bao giờ chứa dữ liệu người dùng nhập nên không áp mặc định 255 |
| `role` | v1 dùng 1 role/user. Khi cần nhiều role → tách bảng `roles` + `user_roles` (n-n) |
| `address` | Địa chỉ mặc định, dạng chuỗi đơn giản. Sổ địa chỉ nhiều mục là v2 |
| `name`, `phone`... | Cho `NULL` vì lúc đăng ký chỉ có email + password |

**Quy ước độ dài cột:** không ghi `length` trong entity khi giá trị bằng mặc định của JPA (255) —
ghi lại chỉ thêm một con số phải giữ đồng bộ với `@Size` ở DTO. Cột nào có con số riêng
(`password VARCHAR(100)`, `phone VARCHAR(20)`, `role VARCHAR(20)`) thì ghi tường minh.

> `length` **không phải là validate**: nó chỉ sinh ra `VARCHAR(n)`. Vượt quá thì MySQL ném
> `ERROR 1406 Data too long`, qua Spring thành `DataIntegrityViolationException` → `500` chứ không
> phải `422`. Ràng buộc DB là *lớp chặn cuối*, không thay được `@Size` ở tầng DTO.

**Giới hạn 72 byte của BCrypt — không liên quan tới độ dài cột.** `BCryptPasswordEncoder` ném
`IllegalArgumentException: password cannot be more than 72 bytes`, tức `500` nếu không chặn từ
tầng validate (đo được: 72 kí tự ASCII → `201`, 73 kí tự → lỗi). Vì thế luật độ dài mật khẩu phải
tính theo **byte**: `@Size` đếm kí tự nên một mật khẩu 25 kí tự tiếng Việt có dấu (3 byte/kí tự =
75 byte) vẫn lọt qua `@Size(max = 72)`. Dùng annotation riêng `@MaxBytes(72)` ở
`BE/.../validation/` cho đúng đơn vị.

### 3.2. `categories`

```sql
CREATE TABLE categories (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    name       VARCHAR(255) NOT NULL UNIQUE,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL
);
```

`name` để `UNIQUE`: hai danh mục trùng tên là lỗi dữ liệu — không có cách nào phân biệt chúng khi
hiển thị hay khi lọc. Tầng service vẫn kiểm tra trước để trả lỗi thân thiện, nhưng ràng buộc DB mới
chặn được hai request tạo cùng lúc — đúng nguyên tắc mục 4.6.

Danh mục một cấp. Muốn nhiều cấp (Thời trang nam → Áo → Áo thun) thì thêm
`parent_id BIGINT NULL REFERENCES categories(id)` — bảng tự tham chiếu chính nó.

### 3.3. `products`

```sql
CREATE TABLE products (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    category_id           BIGINT       NOT NULL,
    name                  VARCHAR(255) NOT NULL,
    description           TEXT             NULL,
    price                 BIGINT       NOT NULL,   -- chép từ phân loại rẻ nhất (mục 3.9)
    price_before_discount BIGINT           NULL,   -- của chính phân loại đó
    sold                  INT          NOT NULL DEFAULT 0,
    view                  INT          NOT NULL DEFAULT 0,
    rating                DECIMAL(2,1) NOT NULL DEFAULT 0,
    image                 VARCHAR(255)     NULL,   -- key ảnh (mục 3.10)
    deleted_at            DATETIME         NULL,
    created_at            DATETIME     NOT NULL,
    updated_at            DATETIME     NOT NULL,

    CONSTRAINT fk_product_category FOREIGN KEY (category_id) REFERENCES categories(id),
    CONSTRAINT ck_product_image_key CHECK (image NOT LIKE '%/%'),
    INDEX idx_product_category (category_id),
    INDEX idx_product_price (price),
    INDEX idx_product_created (created_at),
    FULLTEXT INDEX ft_product_name (name)
);
```

| Cột | Ghi chú |
|---|---|
| `description` | `TEXT` chứa tối đa **65.535 byte** — có giới hạn, chỉ là lớn. `ProductRequest` chặn ở `@Size(max = 10000)`. `@Size` đếm bằng `String.length()` của Java: kí tự có dấu như `ệ` tính 1 (3 byte UTF-8), emoji tính 2 (4 byte), nên 10.000 đơn vị tối đa 30.000 byte, luôn vừa cột. Đã đo: không có `@Size` thì mô tả 65.538 byte → MySQL `Data too long` → `500`; có thì `422`, còn 10.000 kí tự có dấu hay 5.000 emoji đều `201` |
| `price`, `price_before_discount` | **`BIGINT`, đơn vị VND**, không dùng `DOUBLE`/`FLOAT` — xem mục 4.4. Giá thật nằm ở từng phân loại (mục 3.9); hai cột này **chép lại** giá của phân loại rẻ nhất trong các phân loại chưa bị gỡ (hết hàng vẫn tính: nếu tính theo "còn hàng" thì mỗi lần có người mua hết một phân loại, giá trên `products` phải đổi theo, và nó thành thứ nhiều người ghi), để danh sách sản phẩm lọc, sắp xếp và hiển thị "từ ₫…" mà không phải join. Xem mục 4.2 |
| Tồn kho | **Không có cột nào ở đây.** Tồn kho chỉ nằm ở `product_variants.quantity` — xem mục 3.9 vì sao không lưu dư tổng tồn kho như `sold` |
| `sold`, `view`, `rating` | **Cố tình phi chuẩn hoá** — xem mục 4.2. `sold` là tổng đã bán của mọi phân loại |
| `deleted_at` | **Soft delete** — xem mục 4.3 |
| `image` | Ảnh bìa, lặp lại một key trong `product_images`. Chấp nhận trùng để danh sách sản phẩm khỏi phải nạp bảng ảnh — danh sách chỉ trả `image`, album chỉ có ở trang chi tiết (`API_SPEC.md` §2.3). Đồng thời tách "ảnh bìa" khỏi thứ tự album: đổi `sort_order` không làm đổi bìa |

**Về các index:** mỗi index giúp đọc nhanh nhưng làm ghi chậm hơn (mỗi lần INSERT/UPDATE phải cập nhật
thêm index) và tốn dung lượng. Chỉ đánh index cho cột thực sự hay xuất hiện trong `WHERE` / `ORDER BY`.
Ở đây: `category_id` (lọc theo danh mục), `price` (lọc khoảng giá + sắp xếp theo giá),
`created_at` (sắp xếp mới nhất), và full-text cho ô tìm kiếm.

**Trạng thái thực tế:** mới có `idx_product_category`. Hai index `price` và `created_at` chưa tạo, vì
dữ liệu còn nhỏ nên chưa đo được khác biệt; khi cần thì thêm bằng một migration. `FULLTEXT` hiện **chưa có
câu nào dùng tới**: ô tìm kiếm ở `API_SPEC.md` §5.1 làm bằng `LIKE '%từ khoá%'`, mà câu đó không tận dụng
được full-text. Chỉ tạo khi đổi sang `MATCH ... AGAINST`.

> **Vì sao cần FULLTEXT cho tìm kiếm:** câu `WHERE name LIKE '%áo thun%'` **không dùng được index**
> vì có dấu `%` ở đầu — MySQL buộc phải quét toàn bộ bảng. Vài nghìn dòng thì không sao, vài trăm nghìn
> dòng là chậm thấy rõ. `FULLTEXT` + `MATCH ... AGAINST` giải quyết được ở mức vừa; quy mô lớn hơn nữa
> thì dùng Elasticsearch (xem `SYSTEM_DESIGN.md`).

### 3.4. `product_images`

```sql
CREATE TABLE product_images (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT       NOT NULL,
    url        VARCHAR(255) NOT NULL,   -- tên cột giữ từ v1, nội dung là key (mục 3.10)
    sort_order INT          NOT NULL DEFAULT 0,

    CONSTRAINT fk_image_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
    CONSTRAINT ck_image_url_key CHECK (url NOT LIKE '%/%'),
    INDEX idx_image_product (product_id)
);
```

**Khoá ngoại thật (V1) không có `ON DELETE CASCADE`** như SQL trên, và `ProductImage.product` cũng không mang
`@OnDelete`. Không ảnh hưởng gì — sản phẩm chỉ bị xoá mềm nên dòng
`products` không bao giờ bị `DELETE`, còn ảnh bị gỡ khỏi album thì `orphanRemoval` xoá từng dòng
(`API_SPEC.md` §5.4).

Cột tên `url` nhưng chứa **key** ảnh (mục 3.10); đổi tên cột chỉ thêm việc mà không thêm thông tin. Mỗi phần tử
`images[]` trong `ProductRequest` được kiểm **từng** phần tử bằng annotation đặt trong dấu `< >`: phải là URL ảnh
đúng dạng `API_SPEC.md` §1.8, nên key bên trong luôn ngắn hơn cột. Thiếu annotation thì URL lạ đi thẳng xuống
MySQL và bị `ck_image_url_key` chặn → `500`; có nó thì `422 errors.images[i]`.

Vì sao phải tách bảng riêng thay vì nhét mảng URL vào một cột? Quy tắc chuẩn hoá cơ bản: **một ô không
chứa nhiều giá trị**. Nhét `"url1,url2,url3"` vào một cột `VARCHAR` sẽ khiến bạn không thể sắp xếp,
không thể đếm, không thể xoá một ảnh mà không phải đọc-sửa-ghi lại cả chuỗi.

> JPA có `@ElementCollection` để map thẳng sang `List<String>` mà không cần tạo entity riêng — bản chất
> Hibernate vẫn tạo ra một bảng phụ y như trên. Ở đây tạo entity riêng vì còn có thêm cột `sort_order`.

### 3.5. `cart_items` — giỏ hàng

```sql
CREATE TABLE cart_items (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT   NOT NULL,
    variant_id BIGINT   NOT NULL,
    quantity   INT      NOT NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,

    CONSTRAINT fk_cart_user    FOREIGN KEY (user_id)    REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_cart_variant FOREIGN KEY (variant_id) REFERENCES product_variants(id),
    CONSTRAINT uq_cart_variant UNIQUE (user_id, variant_id)
);
```

Bảng đơn giản nhất hệ thống, nhưng có bảy điểm đáng chú ý:

**Trỏ tới phân loại, không trỏ tới sản phẩm.** Áo đỏ size M và áo xanh size L là hai món khác giá, khác kho,
nên là hai dòng giỏ. Sản phẩm lấy qua `variant.product`. Không giữ thêm cột `product_id`: hai cột cùng nói
"món này là gì" thì có ngày chúng nói khác nhau (dòng giỏ trỏ sản phẩm A nhưng phân loại của sản phẩm B), và
không ràng buộc đơn giản nào chặn được chuyện đó.

**`UNIQUE(user_id, variant_id)`** — mỗi user chỉ có tối đa một dòng cho mỗi phân loại. Thêm phân loại đã
có trong giỏ thì **cộng dồn** `quantity` vào dòng cũ chứ không tạo dòng mới. Ràng buộc đặt ở tầng DB nên
kể cả hai request thêm cùng lúc cũng không tạo ra hai dòng trùng.

**Không có cột giá.** Giỏ hàng luôn hiển thị **giá hiện tại** của sản phẩm — đúng như Shopee thật: sản
phẩm giảm giá trong lúc còn nằm trong giỏ thì khách được hưởng giá mới. Giá chỉ đóng băng tại thời điểm
đặt hàng (xem `order_items`). Đây chính là lý do `cart_items` và `order_items` phải là hai bảng khác nhau
dù nhìn qua khá giống.

**Không trừ tồn kho.** Thêm vào giỏ không giữ chỗ hàng. Có kiểm tra `quantity <= variant.quantity` để báo
sớm cho người dùng, nhưng tồn kho chỉ thực sự bị trừ khi đặt hàng.

**`ON DELETE CASCADE` trên `user_id`** — xoá user thì giỏ hàng biến mất theo, hợp lý vì giỏ hàng là dữ
liệu tạm. Ngược lại, khoá ngoại từ `orders` tới `users` **không** cascade: đơn hàng là dữ liệu giao dịch,
phải giữ lại.

Mệnh đề này nằm trong V1. Thiếu nó thì xoá user bị MySQL chặn vì còn dòng giỏ hàng tham chiếu. Entity ghi
lại cùng hành vi bằng annotation riêng của Hibernate (JPA thuần không có cách khai):

```java
@ManyToOne(fetch = FetchType.LAZY, optional = false)
@JoinColumn(name = "user_id", nullable = false)
@OnDelete(action = OnDeleteAction.CASCADE)     // org.hibernate.annotations
private User user;
```

Schema do Flyway dựng, nên annotation này không tạo ra hay sửa được khoá ngoại nào: muốn đổi hành vi cascade
thì viết migration `ALTER TABLE`, rồi sửa annotation cho khớp.

**Không cần index riêng cho `user_id`.** Truy vấn hay chạy nhất là `WHERE user_id = ?` (lấy cả giỏ), và
nó đã được `uq_cart_variant (user_id, variant_id)` phục vụ: index tổng hợp dùng được cho mọi truy vấn lọc
theo **tiền tố trái** của nó — `(user_id)` và `(user_id, variant_id)`, nhưng không phải `(variant_id)`
một mình. Thêm `INDEX idx_cart_user (user_id)` nữa chỉ tốn chỗ và làm chậm mọi lệnh ghi. Khoá ngoại
`fk_cart_user` cũng dựa vào chính index này — hệ quả ở mục 9: migration phải tạo `uq_cart_variant` **trước**
khi bỏ `uq_cart_item` cũ.

**Khoá ngoại `variant_id` không cascade — có cascade cũng vô ích, và đó là một cái bẫy.** Sản phẩm và phân
loại đều xoá mềm, nên không dòng nào bị `DELETE` thật — `ON DELETE CASCADE` ở đây sẽ không bao giờ kích hoạt.
Nhưng `@SQLRestriction("deleted_at IS NULL")` khiến Hibernate coi sản phẩm hay phân loại đã gỡ như không tồn
tại, trong khi `cart_items.variant_id` vẫn trỏ tới nó; nạp dòng giỏ hàng ấy qua `@ManyToOne(optional = false)`
sẽ ném `EntityNotFoundException`. Vì vậy việc dọn nằm ở code, cho cả hai trường hợp, trong cùng transaction với
lệnh gỡ:

- gỡ cả sản phẩm → `ProductDeletedEvent` → xoá mọi dòng giỏ có phân loại thuộc sản phẩm đó (câu `DELETE` đi qua
  `product_variants`, `API_SPEC.md` §5.3);
- admin bỏ một phân loại khỏi sản phẩm → xoá các dòng giỏ của riêng phân loại đó.

Câu đọc giỏ vẫn dùng `JOIN FETCH` (qua phân loại tới sản phẩm) để dòng nào lọt lưới cũng tự rơi khỏi kết quả
([`API_SPEC.md` §7.6](API_SPEC.md)).

### 3.6. `orders` — đơn hàng

```sql
CREATE TABLE orders (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id           BIGINT       NOT NULL,
    order_code        VARCHAR(32)  NOT NULL UNIQUE,
    status            VARCHAR(20)  NOT NULL,
    subtotal          BIGINT       NOT NULL,
    shipping_fee      BIGINT       NOT NULL DEFAULT 0,
    discount          BIGINT       NOT NULL DEFAULT 0,
    total_amount      BIGINT       NOT NULL,
    recipient_name    VARCHAR(255) NOT NULL,
    recipient_phone   VARCHAR(20)  NOT NULL,
    shipping_address  VARCHAR(255) NOT NULL,
    payment_method    VARCHAR(20)  NOT NULL,
    payment_status    VARCHAR(20)  NOT NULL DEFAULT 'UNPAID',
    note              VARCHAR(500)     NULL,
    cancelled_reason  VARCHAR(255)     NULL,
    created_at        DATETIME     NOT NULL,
    updated_at        DATETIME     NOT NULL,

    CONSTRAINT fk_order_user FOREIGN KEY (user_id) REFERENCES users(id),
    CHECK (status         IN ('PENDING','CONFIRMED','SHIPPING','DELIVERED','CANCELLED')),
    CHECK (payment_method IN ('COD','BANK_TRANSFER')),
    CHECK (payment_status IN ('UNPAID','PAID','REFUNDED')),
    INDEX idx_order_user_status (user_id, status),
    INDEX idx_order_created (created_at)
);
```

| Cột | Ghi chú |
|---|---|
| `order_code` | Mã đơn cho người dùng đọc và tra cứu, ví dụ `SP20260916000123`. `UNIQUE` |
| `subtotal` | Tổng tiền hàng, bằng tổng `price × quantity` của các `order_items` |
| `total_amount` | `subtotal + shipping_fee - discount`. Lưu sẵn để khỏi tính lại và để đối chiếu về sau |
| `recipient_*`, `shipping_address` | **Snapshot** thông tin nhận hàng — xem mục 4.1 |
| `recipient_name` | `VARCHAR(255)`, bằng `users.name`. Cột snapshot phải rộng **ít nhất bằng** cột nguồn: hẹp hơn thì user có tên dài không đặt hàng được (`Data too long` → `500`) |
| `payment_method` | v1 chỉ hỗ trợ `COD` |
| `payment_status` | `UNPAID` / `PAID` / `REFUNDED` |
| `discount` | v1 luôn bằng 0, chỉ có ý nghĩa khi làm voucher ở v2 |

**Index tổ hợp `(user_id, status)`** phục vụ đúng câu truy vấn hay dùng nhất: "lấy đơn của tôi ở trạng
thái X". Thứ tự cột trong index tổ hợp có ý nghĩa: index `(user_id, status)` dùng được cho truy vấn chỉ
lọc `user_id`, nhưng **không** dùng được cho truy vấn chỉ lọc `status`. Nguyên tắc: cột lọc trước đặt trước.

Index này **không tốn thêm gì**: khoá ngoại `user_id` đằng nào cũng cần một index có `user_id` đứng
đầu, và MySQL dùng luôn `(user_id, status)` cho việc đó thay vì tự tạo thêm index `(user_id)` — đã
kiểm bằng `information_schema.STATISTICS`, bảng `orders` chỉ có `PRIMARY`, `UNIQUE(order_code)`,
`idx_order_user_status` và `idx_order_created` (ngay dưới), không có index `(user_id)` nào khác.

**`idx_order_created (created_at)`** khai trong V1 (và ghi lại ở `@Table(indexes = ...)` của `Order`). Câu duy
nhất cần nó là admin xem mọi đơn (`API_SPEC.md` §9.2): `ORDER BY created_at DESC, id DESC LIMIT ?` mà
không có `WHERE`. Đo bằng `EXPLAIN`:

| Câu truy vấn | Kế hoạch MySQL chọn |
|---|---|
| Không lọc, bảng ở DB dev lúc đo, **169 dòng** | `ALL` + `Using filesort` — **bỏ qua index** |
| Như trên, ép `FORCE INDEX (idx_order_created)` | `index`, `Backward index scan`, đọc 10 dòng, không filesort |
| Không lọc, bảng nháp **50.000 dòng** (tạo `LIKE orders`, đo xong xoá) | Tự chọn `idx_order_created`, `Backward index scan`, đọc 10 dòng |
| Bảng nháp 50.000 dòng, bỏ index đi | `ALL`, 49.742 dòng, `Using filesort` |
| Lọc `status = 'CANCELLED'`, bảng ở DB dev lúc đo | `idx_order_created` + `Using where` — đọc theo thời gian từ mới về cũ, lọc dần tới khi đủ 10 |

Hai điều rút ra:

- **Index một cột vẫn phục vụ được sắp xếp hai cột.** InnoDB lưu khoá chính ở cuối mỗi mục của index
  phụ, nên `(created_at)` thực chất được sắp theo `(created_at, id)` — đúng thứ tự `ORDER BY` cần, không
  phải sắp lại. "Backward index scan" là MySQL 8 đọc index từ cuối lên cho `DESC`.
- **Bảng nhỏ thì optimizer có thể bỏ qua index, và đó không phải lỗi.** Với 169 dòng (vài trang dữ liệu),
  quét cả bảng rồi sắp trong bộ nhớ rẻ hơn đi theo index rồi nhảy về bảng chính cho từng dòng. `EXPLAIN`
  trên dữ liệu thử ít ỏi không nói được gì về lúc có nhiều dữ liệu — phải đo trên bảng đủ lớn.

Đơn của **một** user (`WHERE user_id = ? ORDER BY created_at DESC`) đi qua `idx_order_user_status` rồi
vẫn `Using filesort`, vì index đó không chứa `created_at`. Chấp nhận được: filesort ở đây chỉ trên số đơn
của một người.

**Trạng thái đơn hàng** (`status`):

| Giá trị | Ý nghĩa | Chuyển tiếp được sang |
|---|---|---|
| `PENDING` | Chờ xác nhận | `CONFIRMED`, `CANCELLED` |
| `CONFIRMED` | Đã xác nhận, chờ lấy hàng | `SHIPPING`, `CANCELLED` |
| `SHIPPING` | Đang giao | `DELIVERED` |
| `DELIVERED` | Đã giao — **trạng thái cuối** | — |
| `CANCELLED` | Đã huỷ — **trạng thái cuối** | — |

Khách chỉ được tự huỷ khi đơn còn ở `PENDING` hoặc `CONFIRMED`; đã bàn giao cho đơn vị vận chuyển thì
không. Khi huỷ phải **hoàn lại tồn kho** đã trừ và trừ lại `sold`.

> **Vì sao lưu trạng thái dạng chuỗi chứ không phải số?**
> Trong JPA, `@Enumerated(EnumType.STRING)` lưu `"PENDING"`, còn `EnumType.ORDINAL` lưu `0, 1, 2...`
> theo **thứ tự khai báo trong enum**. Dùng ORDINAL rất nguy hiểm: chỉ cần chèn thêm một giá trị vào
> giữa enum là toàn bộ dữ liệu cũ bị hiểu sai ý nghĩa, mà không có lỗi nào báo ra cả.
> Chuỗi tốn thêm vài byte nhưng nhìn thẳng vào DB là hiểu, và an toàn khi enum thay đổi.
> **Luôn dùng `EnumType.STRING`.**

**Kiểu cột: phải ép về `VARCHAR`.** Trên MySQL, Hibernate 7 map `@Enumerated(EnumType.STRING)`
sang kiểu **`ENUM` gốc của MySQL** chứ không phải `VARCHAR` — đo được khi bỏ thử annotation ở một cột:
`payment_status enum ('PAID','REFUNDED','UNPAID') not null`. Nên cả ba cột enum của `orders` mang
thêm `@JdbcTypeCode(SqlTypes.VARCHAR)`:

```java
@Enumerated(EnumType.STRING)
@JdbcTypeCode(SqlTypes.VARCHAR)   // org.hibernate.annotations / org.hibernate.type
@Column(nullable = false, length = 20)
private OrderStatus status;
```

Cột là `VARCHAR(20)` **kèm** một ràng buộc `CHECK (status IN (...))` liệt kê đủ các giá trị của enum (V1,
tên `ck_order_status`). DB tự chặn giá trị lạ, kể cả khi sửa tay bằng SQL — thử
`INSERT ... status = 'CANCELED'` (sai chính tả) nhận ngay `ERROR 3819 Check constraint 'ck_order_status'
is violated`. Cả `ENUM` lẫn `VARCHAR + CHECK` đều khoá danh sách giá trị ở tầng DB; chọn cái sau vì
nó là SQL chuẩn và đúng với schema ở trên.

> **Cái bẫy khi thêm giá trị enum:** thêm một hằng mới vào `OrderStatus` thì phải kèm một migration
> `ALTER TABLE orders DROP CHECK ck_order_status` rồi `ADD CONSTRAINT ck_order_status CHECK (...)` với danh
> sách mới. Quên thì app vẫn khởi động (`ddl-auto=validate` chỉ kiểm bảng, cột và kiểu, không kiểm `CHECK`),
> và lần đầu ghi giá trị mới xuống nhận đúng `ERROR 3819` như trên, qua Spring thành `500`.

### 3.7. `order_items` — chi tiết đơn hàng

```sql
CREATE TABLE order_items (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id              BIGINT       NOT NULL,
    product_id            BIGINT       NOT NULL,
    variant_id            BIGINT       NOT NULL,
    product_name          VARCHAR(255) NOT NULL,
    variant_name          VARCHAR(50)      NULL,   -- NULL = sản phẩm không có phân loại
    product_image         VARCHAR(255)     NULL,   -- key ảnh (mục 3.10)
    price                 BIGINT       NOT NULL,
    price_before_discount BIGINT           NULL,
    quantity              INT          NOT NULL,
    created_at            DATETIME     NOT NULL,

    CONSTRAINT fk_item_order   FOREIGN KEY (order_id)   REFERENCES orders(id) ON DELETE CASCADE,
    CONSTRAINT ck_item_product_image_key CHECK (product_image NOT LIKE '%/%'),
    CONSTRAINT fk_item_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT fk_item_variant FOREIGN KEY (variant_id) REFERENCES product_variants(id),
    INDEX idx_item_order (order_id)
);
```

`product_name`, `variant_name`, `product_image`, `price` đều là **bản sao tại thời điểm đặt hàng**, không phải
tham chiếu sang `products` hay `product_variants`. Khi hiển thị đơn hàng thì đọc từ các cột snapshot.

Hai khoá ngoại tới hàng hoá, mỗi cái một việc:

- **`variant_id`** — đúng món đã bán. Huỷ đơn thì cộng trả kho vào phân loại này (mục 6).
- **`product_id`** — đường dẫn quay về trang sản phẩm. Lấy được qua phân loại, nhưng đơn hàng là dữ liệu bất
  biến (mục 4.1) và một phân loại không bao giờ đổi sang sản phẩm khác, nên lưu thẳng không có nguy cơ lệch như
  ở giỏ hàng; đổi lại trang đơn hàng khỏi phải join thêm một bảng.

`product_image` chép ảnh của phân loại nếu có, không thì ảnh bìa sản phẩm — đúng cái ảnh người mua đã thấy.

**Trong entity, `product` và `variant` vẫn là `@ManyToOne(fetch = LAZY)` — nhưng chỉ được gọi `getId()` trên
chúng.** Giữ quan hệ cho khớp khoá ngoại `fk_item_product` của cột đó. Với `LAZY`, field đó là một proxy
đã biết sẵn id, nên `getProduct().getId()` không chạy câu `SELECT` nào. Mọi getter khác (`getName()`,
`getPrice()`...) buộc proxy xuống DB, và nếu sản phẩm hay phân loại đã bị xoá mềm thì `@SQLRestriction` giấu nó đi →
`EntityNotFoundException` → `500` — đúng cái bẫy ở [`API_SPEC.md` §7.6](API_SPEC.md). Snapshot tồn tại
chính là để không bao giờ cần đi đường đó.

**Index và cascade nằm trong migration:** `idx_item_order (order_id)`, `idx_item_product (product_id)` (V1) và
`idx_item_variant (variant_id)` (V2) khai tường minh. `ON DELETE CASCADE` trên `order_id` cũng ở V1; `@OnDelete(action = OnDeleteAction.CASCADE)` trên
`OrderItem.order` chỉ ghi lại cùng hành vi cho người đọc entity, như `cart_items.user_id` (mục 3.5). Đã kiểm:
xoá một đơn thì dòng `order_items` của nó biến mất theo.

Không lưu thành tiền từng dòng vì tính được ngay (`price × quantity`) và kết quả không đổi theo thời gian.
Chỉ lưu sẵn những giá trị mà việc tính lại sau này sẽ cho ra kết quả **khác đi**.

### 3.8. `refresh_tokens` — phiên đăng nhập

```sql
CREATE TABLE refresh_tokens (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT      NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at DATETIME    NOT NULL,
    revoked_at DATETIME        NULL,
    created_at DATETIME    NOT NULL,

    CONSTRAINT uq_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
```

Mỗi lần đăng nhập hoặc đăng ký sinh **một** bản ghi: mỗi thiết bị là một phiên riêng, đăng xuất máy này
không làm máy kia bị đăng xuất theo.

| Cột | Ý nghĩa |
|---|---|
| `token_hash` | SHA-256 của refresh token, viết hex (64 kí tự). Chuỗi gốc chỉ client giữ — DB bị lộ (file backup, SQL injection) thì kẻ gian cũng chỉ có bản băm, không đổi được ra access token. `UNIQUE` vì mọi lần tra đều tra theo cột này |
| `expires_at` | 7 ngày sau lúc phát (`jwt.refresh-expiration-seconds`) |
| `revoked_at` | `NULL` = còn dùng được. Thu hồi thì ghi thời điểm vào đây chứ **không xoá bản ghi**: còn bản ghi thì mới nhận ra một token đã đổi rồi mà vẫn bị gửi lại — dấu hiệu token bị lộ (`API_SPEC.md` §3.4). Bản ghi chỉ bị xoá khi đã quá `expires_at` (bên dưới) |

**Chuỗi gốc là 32 byte ngẫu nhiên, không phải JWT.** Lấy từ `SecureRandom` (độ ngẫu nhiên của hệ điều
hành; `java.util.Random` thì đoán được số tiếp theo), đổi sang Base64url không padding → 43 kí tự
`A–Z a–z 0–9 - _`. Điểm mạnh của JWT là kiểm được mà không cần DB, nhưng refresh token **phải** tra DB mới
thu hồi được — dùng JWT ở đây không được lợi gì, chỉ dài hơn và để lộ nội dung.

**Băm bằng SHA-256, không dùng BCrypt như mật khẩu.** Đo bằng cùng một token:

| | BCrypt (cost 10) | SHA-256 |
|---|---|---|
| Băm 2 lần cùng một chuỗi | 2 kết quả **khác nhau** (mỗi lần trộn một salt ngẫu nhiên) | 2 kết quả **giống hệt** |
| Thời gian một lần băm | ~133 ms | ~0,001 ms |

BCrypt cố ý chậm vì mật khẩu do người đặt nên đoán được (`123456`…), mỗi lần thử phải tốn thời gian. Token
256 bit ngẫu nhiên thì không có gì để đoán, nên băm nhanh là đủ. Và vì salt làm kết quả đổi mỗi lần, với
BCrypt không thể viết `WHERE token_hash = ?` — mà đó lại là cách duy nhất để tìm một refresh token.

Đã kiểm: dump toàn bộ DB không chứa chuỗi gốc của token nào, chỉ có bản băm.

**Dọn bản ghi quá hạn — và vì sao `expires_at` chưa có index.** Mỗi ngày lúc 3h sáng, một job xoá các bản
ghi có `expires_at < now` (`API_SPEC.md` §3.4). Cột này không có index nên câu xoá quét cả bảng (`EXPLAIN`:
`type: ALL`), và trong lúc quét InnoDB khoá mọi dòng nó đi qua — kể cả khi không xoá dòng nào. Đo bằng cách
giữ câu xoá đó trong một transaction chưa commit:

| | `EXPLAIN` câu xoá | Đăng nhập (cần `INSERT` vào bảng này) trong lúc đó |
|---|---|---|
| Không index | `type: ALL`, đọc cả bảng | **Phải chờ** tới khi transaction kết thúc (3,5 giây) |
| Có `INDEX (expires_at)` | `type: range`, chỉ đọc dòng quá hạn | Không chờ (0,1 giây) |

Trong job thật, transaction chỉ kéo dài bằng thời gian câu `DELETE` — với vài nghìn bản ghi là vài mili giây,
lại chạy lúc 3h sáng — nên chưa thêm index: index nào cũng làm mỗi lần `INSERT`/`DELETE` tốn thêm một chút.
Bảng lên tới hàng triệu bản ghi thì thêm `INDEX (expires_at)` và xoá từng lô nhỏ.

### 3.9. `product_variants` — phân loại hàng

Sản phẩm thật hầu như luôn có phân loại: áo có màu và size, ốp lưng có đời máy. Mỗi phân loại có **giá và tồn
kho riêng** — "Đỏ / M" có thể còn 3 cái giá 199.000, "Đen / XL" hết hàng giá 219.000.

```sql
CREATE TABLE product_variants (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id            BIGINT       NOT NULL,
    name                  VARCHAR(50)  NOT NULL,   -- '' = phân loại mặc định của sản phẩm không có phân loại
    price                 BIGINT       NOT NULL,
    price_before_discount BIGINT           NULL,
    quantity              INT          NOT NULL,   -- tồn kho
    image                 VARCHAR(255)     NULL,   -- key ảnh (mục 3.10); NULL = dùng ảnh bìa sản phẩm
    sort_order            INT          NOT NULL,
    deleted_at            DATETIME         NULL,
    created_at            DATETIME     NOT NULL,
    updated_at            DATETIME     NOT NULL,

    CONSTRAINT fk_variant_product      FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT uq_variant_product_name UNIQUE (product_id, name),
    CONSTRAINT ck_variant_quantity     CHECK (quantity >= 0),
    CONSTRAINT ck_variant_price        CHECK (price > 0),
    CONSTRAINT ck_variant_image_key    CHECK (image NOT LIKE '%/%')
);
```

**Một tầng, tên ghép.** Shopee thật cho tối đa hai tầng (màu × size) và tự sinh mọi tổ hợp; làm đúng như vậy
cần thêm bảng tầng, bảng giá trị của tầng và bảng nối tổ hợp — bốn bảng thay vì một. Ở đây mỗi phân loại là
một dòng, tên ghép sẵn ("Đỏ / M"). Người mua thấy một hàng nút để chọn thay vì hai hàng; giá và kho theo từng tổ
hợp vẫn đúng. Nâng lên hai tầng sau này chỉ thêm bảng, không phải chuyển lại dữ liệu kho.

**Phân loại mặc định ẩn.** Sản phẩm không có phân loại (một cuốn sách) vẫn có đúng **một** dòng ở đây, tên là
chuỗi rỗng `''`. Nhờ vậy giỏ hàng, đơn hàng và câu trừ kho chỉ có một đường đi — luôn qua `variant_id` — thay vì
phải rẽ nhánh "có phân loại thì trỏ phân loại, không thì trỏ sản phẩm" ở mọi chỗ. API và giao diện thấy tên
rỗng thì không hiện ô chọn phân loại.

Chọn chuỗi rỗng chứ không chọn `NULL` vì `UNIQUE`: MySQL coi hai `NULL` là **khác nhau**, nên
`UNIQUE(product_id, name)` sẽ để lọt hai dòng mặc định của cùng một sản phẩm; hai chuỗi `''` thì bị chặn.

**Luật nào ở DB, luật nào ở code:**

| Luật | Ở đâu |
|---|---|
| Tên phân loại không trùng trong một sản phẩm (kể cả hai dòng mặc định) | DB: `uq_variant_product_name` |
| Tồn kho không âm | DB: `ck_variant_quantity` — lưới an toàn cuối: câu trừ kho có bug thì nhận lỗi `500` thay vì bán vượt |
| Giá lớn hơn 0 | DB: `ck_variant_price`, cùng `@Positive` ở request |
| Sản phẩm còn bán có ít nhất một phân loại còn bán | Code (`ProductService`) — luật trên **nhiều dòng**, `CHECK` chỉ nhìn được một dòng |
| Phân loại mặc định `''` thì phải là phân loại duy nhất của sản phẩm | Code, cùng lý do |

**Xoá mềm, giống sản phẩm.** `order_items.variant_id` là khoá ngoại, nên phân loại đã có người mua không xoá
thật được (mục 4.3). Admin bỏ một phân loại khỏi sản phẩm thì `deleted_at` được ghi; entity mang
`@SQLRestriction("deleted_at IS NULL")` và kéo theo đúng cái bẫy của sản phẩm (mục 3.5, 3.7). Một hệ quả của
`UNIQUE` tính cả dòng đã xoá: admin bỏ "Đỏ" rồi thêm lại "Đỏ" thì code **dựng lại dòng cũ** (xoá `deleted_at`,
ghi giá và kho mới) thay vì chèn dòng mới — dòng mới sẽ đụng `UNIQUE`. Câu tìm dòng cũ phải là native SQL, vì
`@SQLRestriction` giấu nó khỏi JPQL (cùng lối thoát ở mục 4.3).

`UNIQUE` còn được kiểm ở **từng câu lệnh**, không đợi cuối transaction. Admin đổi chéo "Đỏ"↔"Xanh" trong một lần lưu
thì câu `UPDATE` đầu tiên đã tạo ra hai dòng cùng tên "Xanh" → lỗi, dù sau câu thứ hai mọi thứ lại hợp lệ. Nên
`ProductService` ghi hai nhịp: đổi các dòng cần nhường tên sang tên tạm (kí tự U+0001 + id, không thể trùng) rồi
flush, sau đó mới ghi tên thật (`API_SPEC.md` §5.5).

**Không có cột `sold` ở đây.** Trang sản phẩm và việc sắp theo "bán chạy" chỉ cần tổng của cả sản phẩm, nên
`sold` ở lại `products` (mục 4.2). Chưa màn nào cần số đã bán theo từng phân loại.

**Vì sao `products` chép giá nhưng không chép tồn kho.** Cả hai đều có thể lưu dư trên `products` để danh sách
khỏi phải join. Điều quyết định là **ai ghi và ghi lúc nào**:

| | Ai ghi | Lưu dư lên `products`? |
|---|---|---|
| Giá | Chỉ admin, khi sửa sản phẩm — một transaction, không tranh chấp | **Có** (`price`, `price_before_discount` của phân loại rẻ nhất), tính lại mỗi lần admin lưu |
| Tồn kho | Mọi người mua, cùng lúc, mỗi đơn | **Không**. Thêm một tổng nữa thì mỗi đơn phải sửa đúng hai con số trong cùng transaction, và ngày nào một đường ghi quên một chỗ thì tổng lệch với từng phân loại mà không ai hay |

Hệ quả cho bộ lọc: `priceMin`/`priceMax` và sắp xếp theo giá ở `GET /api/products` dùng **giá thấp nhất** của
sản phẩm — đúng như Shopee hiển thị "₫199.000 - ₫219.000" và lọc theo đầu dưới.

**Index:** câu hay chạy nhất là "mọi phân loại của sản phẩm X" (`WHERE product_id = ?`), đã được
`uq_variant_product_name (product_id, name)` phục vụ theo tiền tố trái (mục 3.5); khoá ngoại `fk_variant_product`
cũng dùng chung index đó. Không cần index riêng.

**Vì sao chuyển sang phân loại tốn ít công.** Ba việc làm từ v1 trả lãi ở đây:

- Mọi lệnh trừ/cộng kho đi qua **một chỗ**: `ProductService.decreaseStock()` / `increaseStock()`. Kho chuyển
  bảng thì chỉ hai method đó đổi câu SQL.
- API không trả entity, luôn qua DTO: giá lấy từ đâu chỉ sửa chỗ map.
- Schema do Flyway quản lý: việc chuyển là một file migration đọc được, chạy giống nhau ở mọi DB (mục 9).

### 3.10. Năm cột ảnh lưu key, không lưu URL

| Bảng | Cột | Ràng buộc |
|---|---|---|
| `users` | `avatar` | `ck_user_avatar_key` |
| `products` | `image` | `ck_product_image_key` |
| `product_images` | `url` | `ck_image_url_key` |
| `product_variants` | `image` | `ck_variant_image_key` |
| `order_items` | `product_image` | `ck_item_product_image_key` |

Ảnh nằm trên S3 (`API_SPEC.md` §9.4). **Key** là tên của file trong bucket, dạng
`82d308f4-89c6-41ad-af00-7a7608583d1f.jpg`. URL mà API trả ra = `app.storage.public-url` + key, ghép lúc đọc.

**Vì sao không lưu URL đầy đủ.** URL chứa domain, mà domain là cấu hình của môi trường, không phải dữ liệu. Lưu
URL thì đổi domain ảnh (đổi distribution CloudFront, gắn domain riêng, chuyển sang nhà cung cấp khác) là `UPDATE` mọi
ô ở năm bảng — kể cả `order_items`, dữ liệu giao dịch mà mục 4.1 coi là bất biến. Lưu key thì đổi một dòng cấu hình.
Dữ liệu đang lưu URL đầy đủ `http://localhost:8081/images/<key>` được chuyển sang key bằng migration V3 (mục 9).

**Entity giữ URL, cột giữ key.** Một `AttributeConverter` của JPA (`ImageUrlConverter`, gắn `@Convert` trên năm field)
bỏ tiền tố `public-url` lúc ghi và ghép lại lúc đọc. Service, DTO, việc chép ảnh vào đơn hàng (`variant.image` →
`order_items.product_image`) vẫn làm việc với URL như trước, không biết tới key. Converter không đoán: giá trị không
mang đúng tiền tố thì để nguyên, và ràng buộc dưới đây chặn.

**`CHECK (cột NOT LIKE '%/%')`** — key không bao giờ có `/`, URL thì luôn có. Đây là lưới an toàn cuối: code quên kiểm
URL ở request, hay ai đó `UPDATE` tay một URL, thì DB từ chối (`500`) thay vì lặng lẽ lưu một giá trị làm hỏng ảnh
lúc đổi domain. Lớp chặn thân thiện nằm ở request: annotation kiểm URL đúng dạng `API_SPEC.md` §1.8 → `422`.
`NULL NOT LIKE '%/%'` cho ra `UNKNOWN`, mà `CHECK` chỉ từ chối `FALSE`, nên bốn cột cho phép `NULL` vẫn nhận `NULL`.

---

## 4. Sáu nguyên tắc thiết kế DB cho ecommerce

### 4.1. Snapshot: đơn hàng phải "đóng băng" dữ liệu tại thời điểm mua

Đây là khái niệm **quan trọng nhất** của cả tài liệu.

Sai lầm thường gặp: `order_items` chỉ lưu `product_id`, khi hiển thị đơn hàng thì join sang `products`
để lấy tên và giá. Hậu quả: hôm nay shop đổi giá áo từ 79.000 lên 99.000, thì **toàn bộ đơn hàng cũ trong
lịch sử đột nhiên hiển thị giá mới** — hoá đơn của khách sai, doanh thu thống kê sai. Tệ hơn nữa: sản
phẩm bị đổi tên hoặc gỡ bán thì đơn cũ hiển thị sai hoặc trống.

Vì vậy `order_items` chép lại `product_name`, `variant_name`, `product_image`, `price`, `price_before_discount`.
Tương tự, `orders` chép lại `recipient_name`, `recipient_phone`, `shipping_address` — khách đổi địa chỉ
mặc định sau khi đặt thì đơn cũ vẫn phải giữ địa chỉ lúc đặt.

Ngược lại, `cart_items` **không** snapshot gì cả, vì giỏ hàng là dữ liệu tạm, luôn phản ánh trạng thái
hiện tại.

> Quy tắc chung: **dữ liệu giao dịch phải bất biến**. Cái gì ảnh hưởng đến tiền bạc, hợp đồng, nghĩa vụ
> pháp lý thì chép lại; cái gì chỉ là trạng thái tạm thời thì tham chiếu.

### 4.2. Phi chuẩn hoá có chủ đích: `sold`, `rating`, `view`, giá trên `products`

Theo lý thuyết chuẩn hoá, `sold` (đã bán) không nên tồn tại — nó tính được bằng cách cộng `quantity` của
các `order_items` thuộc đơn đã hoàn tất. Tương tự, `rating` tính được từ trung bình bảng reviews.

Nhưng trang chủ hiển thị 20 sản phẩm, mỗi sản phẩm phải chạy một câu SUM trên bảng `order_items` (bảng lớn
nhất hệ thống) → rất chậm. Nên ta **cố ý lưu dư** giá trị đã tính sẵn vào `products`.

Cái giá phải trả: mỗi lần có đơn hàng mới, phải nhớ cập nhật `sold`. Nếu quên một chỗ → số liệu lệch.
Đây là đánh đổi kinh điển: **đọc nhanh hơn, đổi lại ghi phức tạp hơn và có nguy cơ sai lệch dữ liệu**.

Quy tắc: chỉ phi chuẩn hoá khi (1) dữ liệu đọc nhiều hơn ghi rất nhiều lần, và (2) sai lệch nhỏ không
gây hậu quả nghiêm trọng. `sold` lệch vài đơn không chết ai; **số dư tài khoản** thì tuyệt đối không được
phi chuẩn hoá kiểu này.

`products.price` và `price_before_discount` cũng là giá trị lưu dư — chép từ phân loại rẻ nhất (mục 3.9). Lý do
giống `sold`: danh sách sản phẩm lọc và sắp theo giá trên từng trang, không nên join sang `product_variants` mỗi
lần. Nguy cơ lệch thấp hơn `sold` nhiều vì chỉ một đường ghi duy nhất (admin lưu sản phẩm) phải nhớ tính lại.
Tồn kho thì không lưu dư — lý do ở mục 3.9.

### 4.3. Soft delete: không bao giờ xoá thật sản phẩm

Nếu `DELETE FROM products WHERE id = 12` trong khi sản phẩm đó đang được tham chiếu bởi `order_items`:
- Có khoá ngoại → DB từ chối xoá, API văng lỗi 500.
- Không có khoá ngoại → đơn hàng cũ trỏ vào sản phẩm không tồn tại.

Giải pháp: cột `deleted_at DATETIME NULL`. "Xoá" nghĩa là `UPDATE products SET deleted_at = NOW()`.
Mọi truy vấn hiển thị đều thêm điều kiện `WHERE deleted_at IS NULL`.

Nhờ có snapshot ở `order_items`, đơn hàng cũ vẫn hiển thị đầy đủ tên và giá sản phẩm kể cả khi sản phẩm
đã bị gỡ bán — hai nguyên tắc này bổ trợ cho nhau. `product_variants` theo đúng nguyên tắc này, vì cùng bị
`order_items` tham chiếu (mục 3.9).

> Entity `Product` (và `ProductVariant`) mang `@SQLRestriction("deleted_at IS NULL")`, nên Hibernate tự thêm điều kiện đó vào mọi
> câu JPQL/Criteria của nó — không phải nhớ viết tay ở từng câu query.

**Cái bẫy kèm theo:** `@SQLRestriction` áp cho **mọi** câu query của entity, kể cả những câu hỏi
không nên bị lọc. Ví dụ "danh mục này còn sản phẩm không?" — dùng để chặn xoá danh mục — phải đếm cả
sản phẩm đã gỡ bán, vì chúng vẫn là dòng thật đang giữ khoá ngoại. Bị lọc mất thì câu trả lời thành
"rỗng", lệnh `DELETE` chạy, và khoá ngoại ở tầng DB mới chặn lại bằng một lỗi `500` khó hiểu. Lối
thoát: cho riêng câu đếm ấy chạy **native SQL**, vì `@SQLRestriction` chỉ can thiệp vào JPQL/Criteria.
Xem `API_SPEC.md` §5.3.

### 4.4. Tiền luôn là số nguyên

`DOUBLE` và `FLOAT` lưu số theo hệ nhị phân, không biểu diễn chính xác được số thập phân hệ 10.
Kinh điển: `0.1 + 0.2 = 0.30000000000000004`. Cộng dồn hàng nghìn dòng đơn hàng là lệch tiền thật.

VND không có đơn vị nhỏ hơn 1 đồng → dùng `BIGINT` là gọn nhất. Nếu làm hệ thống đa tiền tệ (USD có cent)
thì quy ước lưu theo **đơn vị nhỏ nhất** (lưu cent thay vì dollar), vẫn là số nguyên. Hoặc dùng `DECIMAL`.

### 4.5. Bảng chính đều có `created_at` / `updated_at`

Nghe thừa nhưng cực kỳ hữu ích khi debug ("đơn này tạo lúc nào?", "ai sửa giá sản phẩm hôm qua?").
Spring Data JPA có sẵn: `@CreatedDate`, `@LastModifiedDate` + `@EnableJpaAuditing` — khai báo một lần, tự động điền.

Ngoại lệ: `order_items` chỉ có `created_at` vì không bao giờ bị sửa sau khi tạo; `refresh_tokens` cũng chỉ có
`created_at`, vì lần sửa duy nhất là thu hồi và `revoked_at` đã ghi luôn thời điểm đó; `product_images` không
có cột thời gian nào.

### 4.6. Ràng buộc đặt ở tầng DB, không chỉ ở tầng code

Tầng code kiểm tra là để báo lỗi thân thiện cho người dùng. Tầng DB ràng buộc là để **đảm bảo dữ liệu
không bao giờ sai**, kể cả khi có bug, có race condition, hay khi ai đó sửa tay bằng SQL.

Cụ thể trong schema này: `UNIQUE` trên `users.email`, `categories.name` và `orders.order_code`,
`UNIQUE(user_id, variant_id)` trên `cart_items`, `UNIQUE(product_id, name)` trên `product_variants`, `CHECK` trên
ba cột enum của `orders` (mục 3.6), `CHECK` tồn kho không âm và giá dương trên `product_variants` (mục 3.9), `CHECK` năm cột ảnh chỉ chứa key (mục 3.10),
`NOT NULL` trên mọi cột bắt buộc, và `FOREIGN KEY` giữa các bảng.

Với `UNIQUE`, câu kiểm tra ở tầng code ("email này có chưa?") chỉ chặn được request đến **sau**. Hai
request đến **cùng lúc** đều nghe "chưa", đều `INSERT`, và DB chỉ cho một cái qua. Request bị từ chối nhận
`409` "thử lại" — không phải `500`, vì không có gì hỏng: lần thử lại sẽ gặp câu kiểm tra và nhận lỗi rõ
ràng như bình thường. Cách phân biệt "trùng UNIQUE" với các vi phạm khác (vẫn là `500`) ở `API_SPEC.md` §1.6.

> Một dấu hiệu nhận biết thiết kế tốt: **ràng buộc viết ra rất tự nhiên**. Nếu thấy mình phải bịa ra thủ
> thuật vòng vo để né một ràng buộc lẽ ra đơn giản, thường là do đang nhét hai khái niệm khác nhau vào
> chung một bảng.

---

## 5. Xử lý tranh chấp tồn kho (race condition)

Tình huống: sản phẩm còn **1** cái. Hai người bấm "Đặt hàng" cùng lúc.

```
Thời điểm   Request A                      Request B
   T1       đọc quantity = 1
   T2                                      đọc quantity = 1
   T3       kiểm tra 1 >= 1 → OK
   T4                                      kiểm tra 1 >= 1 → OK
   T5       ghi quantity = 0
   T6                                      ghi quantity = 0   ← bán mất 2 cái!
```

Cả hai đều thấy còn hàng vì đọc trước khi bên kia kịp ghi. `@Transactional` **không** giải quyết được
chuyện này — transaction đảm bảo "được ăn cả ngã về không", chứ không ngăn hai transaction cùng đọc một
giá trị cũ.

Có ba cách xử lý:

### Cách 1 — Trừ kho bằng một câu UPDATE có điều kiện (đang dùng)

```sql
UPDATE product_variants
SET quantity = quantity - :quantity
WHERE id = :variantId AND quantity >= :quantity;      -- 0 dòng → không đủ hàng

UPDATE products
SET sold = sold + :quantity
WHERE id = :productId;                                -- 0 dòng → sản phẩm vừa bị gỡ
```

Câu đầu **đọc và ghi trong cùng một thao tác nguyên tử** — DB tự khoá dòng trong lúc thực thi.
Kiểm tra số dòng bị ảnh hưởng: trả về `0` nghĩa là không đủ hàng → ném lỗi, rollback cả đơn. Kho nằm ở phân
loại, còn `sold` là tổng của sản phẩm (mục 3.9), nên mỗi dòng đơn cần hai câu, trong cùng transaction.

Ưu điểm: không cần cấu hình gì thêm, hiệu năng tốt. Nhược điểm: logic nằm trong câu SQL nên khó diễn đạt
các quy tắc nghiệp vụ phức tạp.

**Đang dùng ở:** `ProductService.decreaseStock`, gọi hai câu JPQL `@Modifying` ở repository của phân loại và
của sản phẩm. Các hệ quả cần nhớ:

- **`@SQLRestriction` cũng áp vào câu `UPDATE` hàng loạt.** Hibernate tự nối thêm
  `and (deleted_at IS NULL)` vào cả hai câu. Phân loại bị gỡ đúng lúc đang đặt hàng thì câu trừ kho sửa `0` dòng
  → `409`. Sản phẩm bị gỡ (phân loại vẫn còn) thì câu cộng `sold` sửa `0` dòng — câu đó cũng là chốt chặn, phải
  ném `409` chứ không được bỏ qua, nếu không sẽ tạo đơn cho hàng đã gỡ. Nhưng điều ngược lại cũng đúng:
  các câu **cộng trả** khi huỷ đơn sẽ không đụng được vào sản phẩm hay phân loại đã xoá mềm — không được coi `0`
  dòng ở đó là lỗi.
- **Câu `UPDATE` hàng loạt đi thẳng xuống DB, bỏ qua entity.** `Product` đang nằm trong bộ nhớ vẫn giữ
  `quantity` cũ; gọi setter của nó trong cùng transaction thì lúc commit Hibernate ghi đè số cũ lên số
  đúng. `@LastModifiedDate` cũng không chạy — `products.updated_at` giữ nguyên khi có người mua, đúng ý:
  cột đó phản ánh lúc **thông tin** sản phẩm bị sửa.
- **Trừ kho theo thứ tự `(product_id, variant_id)` tăng dần** (câu đọc giỏ có `ORDER BY p.id, v.id`). Đơn X mua
  [A, B] và đơn Y mua [B, A] cùng lúc: nếu mỗi đơn khoá theo thứ tự riêng, X giữ A chờ B, Y giữ B chờ A —
  deadlock, MySQL giết một bên (lỗi 1213 → `500`). Cùng một thứ tự thì Y chỉ phải chờ X, không có vòng tròn.

  Sắp theo `variant_id` thôi là **chưa đủ**, vì mỗi dòng đơn khoá hai dòng: phân loại rồi sản phẩm. X mua
  A1 (id 1) và B1 (id 2), Y mua B2 (id 3) và A2 (id 4). Sắp theo id phân loại, X khoá A1 → A → B1 → B, còn Y khoá
  B2 → B → A2 → A: hai bên vẫn khoá hai dòng **sản phẩm** theo thứ tự ngược nhau. Sắp theo sản phẩm trước thì
  mọi đơn khoá sản phẩm theo cùng một thứ tự; phân loại thì luôn thuộc đúng một sản phẩm nên tự theo thứ tự đó.

### Cách 2 — Khoá lạc quan (optimistic locking)

Thêm cột `version INT` vào `products` và đánh dấu `@Version` trong JPA. Mỗi lần update, Hibernate tự thêm
`WHERE version = :versionCũ` và tăng version lên 1. Nếu có người khác ghi trước, điều kiện không khớp →
ném `OptimisticLockException` → bắt lỗi rồi thử lại.

Hợp khi **ít khi đụng độ**. Nếu đụng độ liên tục (flash sale) thì retry hoài rất tốn.

### Cách 3 — Khoá bi quan (pessimistic locking)

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
Optional<Product> findById(Long id);
```
Sinh ra `SELECT ... FOR UPDATE`, khoá hẳn dòng đó lại; request khác phải xếp hàng chờ.

Chắc chắn nhất nhưng tốn kém nhất — giữ khoá càng lâu thì càng nhiều request bị chặn, và dễ gây deadlock
nếu khoá nhiều dòng theo thứ tự khác nhau.

**Đang dùng ở:** huỷ đơn — `OrderRepository.findByIdAndUserIdForUpdate` khoá **một** dòng `orders`
(`... for update of o1_0`) trong một transaction ngắn. Admin đổi trạng thái đơn khoá cùng dòng đó qua
`findByIdForUpdate` (không lọc `user_id`), nên hai thao tác này luôn chạy lần lượt. Không dùng cho tồn kho: trừ kho là một điều kiện
gọn trong một câu `UPDATE` (cách 1), còn khoá bi quan trên `product_variants` sẽ bắt mọi đơn cùng mua một món
phải xếp hàng suốt cả transaction đặt hàng.

> **Chọn gì ở đâu:** tồn kho dùng **cách 1**; huỷ đơn và đổi trạng thái đơn dùng **cách 3**. Bảng đo ngay
> dưới cho thấy mỗi chỗ làm sai thì hỏng thế nào — đó là bài học đáng giá nhất về concurrency của dự án.

### Đã đo: bắn request song song vào code thật

Bốn kịch bản dưới đây là test `BE/src/test/java/com/duynh/shopee/order/StockConcurrencyIT.java`, chạy mỗi lần
`./mvnw verify` và trên CI. Các request được giữ ở một vạch xuất phát chung (`CountDownLatch`, xem
`support/Concurrently.java`) rồi cùng gửi đi. Cột "Tạm làm sai" là kết quả khi sửa code cho sai rồi chạy lại,
khôi phục ngay sau đó: đó là bằng chứng test bắt được lỗi, không chỉ chạy qua.

| Kịch bản | Cơ chế bảo vệ | Code thật | Tạm làm sai |
|---|---|---|---|
| 20 người, mỗi người mua 1 món, kho còn **5** | `UPDATE product_variants … WHERE quantity >= ?` (cách 1) | 5 × `201`, 15 × `409`. Kho `0`, `sold 5` | Đổi thành đọc → kiểm bằng Java → ghi đè: **20 × `201`, bán vượt 15 món**, kho vẫn báo còn `3`, `sold 20` |
| Một user gửi cùng lúc 2 request đặt đúng một dòng giỏ | đếm số dòng `DELETE` ở bước 7 (mục 6) | 1 × `201`, 1 × `409 Giỏ hàng vừa thay đổi`. 1 đơn, kho trừ 2 | Bỏ câu kiểm: **2 × `201`, một dòng giỏ thành 2 đơn**, kho trừ 4. Log: request sau `DELETE` được `0/1` dòng |
| Gửi cùng lúc 5 request huỷ một đơn 2 món | `SELECT … FOR UPDATE` (cách 3) | 1 × `200`, 4 × `409 Đơn hàng đã được hủy trước đó`. Kho `+2` | Bỏ `@Lock`: **5 × `200`, kho `+10`, `sold = -8`** |
| Admin chuyển `SHIPPING` cùng lúc khách huỷ, 10 lượt | cả hai API cùng `SELECT … FOR UPDATE` một dòng `orders` | Luôn 1 × `200` + 1 × `409`; kho chỉ đổi khi phía huỷ thắng | Chỉ admin bỏ khoá: **8/10 lượt cả hai `200`**, đơn `SHIPPING` mà kho đã `+2`. Chi tiết ở `API_SPEC.md` §9.1 |

Bật log SQL mức `DEBUG` (có tên luồng và mốc mili-giây) trong lúc đo cho thấy cách khoá làm việc: ở kịch bản 2, request
sau gửi câu `update products` cùng mili-giây với request trước, nhưng câu tiếp theo của nó chỉ tới sau
~19 ms — chính là lúc nó đứng chờ khoá. Ở kịch bản 3, cả 5 request gửi `select … for update` cùng lúc;
chỉ một request đi tiếp tới `update products`, 4 request kia đọc được `CANCELLED` và dừng ở `409`.
Không có deadlock nào trong mọi lần chạy.

---

## 6. Luồng đặt hàng — các bước ghi DB

Đây là nghiệp vụ phức tạp nhất hệ thống, cần `@Transactional` bao toàn bộ:

```
POST /api/orders
{ cartItemIds: [1, 3], recipientName, recipientPhone, shippingAddress, paymentMethod }

 1. Đọc các cart_items theo id       → kiểm tra thuộc về user đang đăng nhập
 2. Đọc phân loại + sản phẩm         → kiểm tra cả hai chưa bị xoá (deleted_at IS NULL)
 3. Với từng dòng, theo thứ tự (product_id, variant_id):
    UPDATE product_variants SET quantity = quantity - n
    WHERE id = ? AND quantity >= n  → 0 dòng → ném lỗi, rollback tất cả
    UPDATE products SET sold = sold + n WHERE id = ?
 4. Tính subtotal, shipping_fee, total_amount   (giá lấy từ phân loại)
 5. INSERT orders                    → sinh order_code
 6. INSERT order_items               → chép tên sản phẩm, tên phân loại, ảnh, giá
 7. DELETE các cart_items đã đặt     → chỉ xoá dòng được chọn, dòng khác vẫn nằm trong giỏ
```

Bước 3 phải đặt **trước** bước 5: nếu hết hàng thì dừng sớm, khỏi tạo đơn rồi lại phải xoá.

Nếu bất kỳ bước nào lỗi → rollback toàn bộ. Không được để tình trạng đã trừ kho mà chưa tạo đơn, hoặc
đã tạo đơn mà giỏ hàng vẫn còn.

**Bước 7 còn là chốt chặn "bấm Đặt hàng hai lần".** Hai request giống hệt nhau cùng đọc thấy các dòng
giỏ ở bước 1 (request này chưa commit thì request kia không thấy thay đổi). Request xong trước xoá được
các dòng và commit. Request tới sau chờ khoá ở bước 3, chạy tiếp, rồi tới bước 7 thì câu `DELETE` — vốn
luôn nhìn dữ liệu mới nhất đã commit, khác `SELECT` thường — chỉ xoá được **0** dòng. Số dòng xoá được
khác số id → `409` → request sau rollback toàn bộ, kể cả kho đã trừ. Nếu request sau tới muộn hơn, khi
request trước đã commit hẳn, thì nó bị chặn sớm ở bước 1 (không thấy dòng nào → `404`).

Vì `DELETE` này có `@Modifying(clearAutomatically = true)`, Hibernate xoá sạch persistence context ngay
sau nó: bước 7 phải là thao tác DB cuối cùng; response dựng từ các object đã có sẵn trong bộ nhớ.

**Sinh `order_code`:** `"SP"` + ngày **theo giờ Việt Nam** (`yyyyMMdd`) + 6 chữ số ngẫu nhiên có đệm 0,
ví dụ `SP20260927004817` — luôn đúng 16 kí tự. Sinh xong kiểm `existsByOrderCode`, trùng thì sinh lại;
hai request cùng sinh ra một mã trong khoảnh khắc giữa lúc kiểm và lúc `INSERT` thì `UNIQUE` ở DB chặn, request
sau nhận `409` "thử lại" (`API_SPEC.md` §1.6).
Hai cách bị loại:

| Cách | Vì sao không dùng |
|---|---|
| `"SP" + ngày + (số đơn hôm nay + 1)` | Hai request đếm cùng lúc ra cùng một số → trùng mã |
| `"SP" + ngày + id` | Với `IDENTITY`, id chỉ có **sau** `INSERT` mà `order_code` lại `NOT NULL` → phải chèn giá trị tạm rồi `UPDATE` |

Ngày lấy theo `Asia/Ho_Chi_Minh` chứ không theo UTC: đơn đặt lúc 6 giờ sáng ở Việt Nam là 23 giờ hôm trước
theo UTC, khách không nên thấy mã đơn mang ngày hôm qua. 6 chữ số cho 1 triệu mã mỗi ngày.

**Luồng huỷ đơn** là luồng ngược lại, cũng cần `@Transactional`:

```
PUT /api/orders/{id}/cancel   { cancelledReason }

 1. SELECT orders ... FOR UPDATE      → khoá dòng đơn; request huỷ thứ hai phải chờ ở đây
 2. kiểm status ∈ {PENDING, CONFIRMED} → không thì 409, chưa đụng vào kho
 3. Với từng dòng:
    UPDATE product_variants SET quantity = quantity + n WHERE id = ?
    UPDATE products SET sold = sold - n WHERE id = ?
                                      → phân loại/sản phẩm đã xoá mềm: 0 dòng, bỏ qua (không phải lỗi)
 4. UPDATE orders SET status = 'CANCELLED', cancelled_reason = ?
```

Chi tiết và lý do từng bước: [`API_SPEC.md` §8.4](API_SPEC.md).

---

## 7. Lộ trình nâng cấp schema

Các bảng v2 còn lại, chưa làm. `product_variants` đã làm, ở mục 3.9.

### `addresses` (sổ địa chỉ)

```
addresses: id, user_id, recipient_name, phone, province, district, ward, street, is_default
```
Một user có nhiều địa chỉ, chọn một cái khi đặt hàng. v1 đang để `address` là một chuỗi trên `users`.

Lưu ý: dù có bảng này, `orders` **vẫn phải snapshot** địa chỉ vào các cột `recipient_*` chứ không chỉ lưu
`address_id` — theo đúng nguyên tắc 4.1.

### `reviews`

```
reviews: id, user_id, product_id, order_item_id, rating (1-5), comment, images, created_at
```
Ràng buộc nghiệp vụ quan trọng: chỉ cho đánh giá khi **đã mua và đã nhận hàng** (`order_item_id` phải trỏ
tới một dòng thuộc đơn `status = DELIVERED`), và mỗi order_item chỉ đánh giá một lần → `UNIQUE(order_item_id)`.

Khi có bảng này thì `products.rating` trở thành giá trị tính sẵn từ đây (xem 4.2).

### `vouchers`

```
vouchers: id, code (UNIQUE), discount_type (PERCENT|FIXED), discount_value, min_order_amount,
          max_discount_amount, usage_limit, used_count, valid_from, valid_to, is_active
voucher_usages: id, voucher_id, user_id, order_id, used_at
```
Bảng `voucher_usages` để chặn một người dùng nhiều lần một mã. Việc trừ `used_count` cũng gặp đúng bài
toán race condition ở mục 5 — xử lý y hệt. Khi có voucher, cột `discount` trên `orders` mới thực sự
được dùng đến.

### v3 — Mô hình sàn thương mại điện tử

| Bảng | Vai trò |
|---|---|
| `shops` | Shopee là **sàn**: sản phẩm thuộc về shop, không thuộc về sàn. `products` thêm `shop_id` |
| `payments` | Bản ghi giao dịch thanh toán (cổng thanh toán, mã giao dịch, trạng thái, số tiền) |
| `shipments` | Vận đơn: đơn vị vận chuyển, mã vận đơn, lịch sử trạng thái |
| `inventory_logs` | Nhật ký biến động kho — mỗi lần cộng/trừ ghi một dòng, để đối soát khi số liệu lệch |
| `notifications` | Thông báo cho user |

Khi có `shops`, một "đơn hàng" của khách mua từ 3 shop khác nhau thực chất phải tách thành 3 đơn con
(vì mỗi shop giao riêng) → sinh ra khái niệm đơn cha/đơn con. Đây là lúc mô hình bắt đầu thật sự phức tạp.

---

## 8. Những thứ Shopee có mà dự án cố tình bỏ

Liệt kê để biết mình đang đứng ở đâu so với hệ thống thật, **không phải** để làm ngay:

| Bỏ qua | Vì sao |
|---|---|
| Nhiều shop / người bán | Cần toàn bộ khu vực quản lý dành cho người bán |
| Phân loại hai tầng (màu × size, tự sinh tổ hợp) | Một tầng tên ghép đủ cho giá và kho theo từng tổ hợp; xem mục 3.9 |
| Thanh toán online | Cần tích hợp cổng thanh toán, sandbox, webhook |
| Tính phí ship theo khu vực | Cần tích hợp API đơn vị vận chuyển. v1 để phí cố định |
| Chat người mua – người bán | Cần WebSocket, là một hệ thống riêng |
| Flash sale / đấu giá | Bài toán concurrency ở mức cao |
| Gợi ý sản phẩm | Cần hệ thống recommendation |
| Ví ShopeePay | Hệ thống tài chính — yêu cầu độ chính xác tuyệt đối |

---

## 9. Chốt lại

Chín bảng ở mục 3, tuân thủ sáu nguyên tắc ở mục 4, xử lý tồn kho theo cách 1 ở mục 5, và luồng đặt hàng
theo đúng thứ tự ở mục 6.

### Schema do Flyway quản lý

Mỗi thay đổi schema là một file SQL đánh số trong `BE/src/main/resources/db/migration`. Lúc app khởi động,
Flyway chạy những file mà DB đó chưa chạy, theo thứ tự version, và ghi lại từng file đã chạy (kèm checksum)
vào bảng `flyway_schema_history`. Nhờ vậy mọi DB — máy dev, container của `docker-compose.yml` — đi qua đúng cùng một chuỗi thay đổi.

- **`V1__baseline.sql`** là schema v1: tám bảng đầu ở mục 3, kèm tên tường minh cho mọi ràng buộc. Không để
  Hibernate tự sinh schema (`ddl-auto=update`): cách đó không có lịch sử thay đổi và không sửa được thứ đã tạo
  (khoá ngoại, `CHECK`, tên ràng buộc).
- **`V2__product_variants.sql`** thêm phân loại hàng **trên DB đã có dữ liệu** — xem "Migration V2" ngay dưới.
- **`V3__image_keys.sql`** đổi năm cột ảnh từ URL đầy đủ sang key (mục 3.10) — xem "Migration V3" dưới.
- **Giữ nguyên file đã chạy.** Checksum lệch thì Flyway từ chối khởi động. Khi đổi schema, thêm migration với số version tiếp theo.
- **Hibernate chỉ kiểm, không tạo** (`ddl-auto=validate`): entity lệch bảng hay cột thì app không khởi động.
  Nó không kiểm index hay `CHECK` (bẫy ở mục 3.6).
- **Dữ liệu mẫu tách khỏi schema**, nằm ở `db/seed` (`V1_1__demo_data.sql`: tài khoản, danh mục, sản phẩm, đơn
  ở đủ trạng thái) và `V2_1__demo_variants.sql` (biến 4 sản phẩm có sẵn thành sản phẩm nhiều phân loại: size áo, dung lượng điện
  thoại có bản hết hàng, đời máy của ốp lưng, màu × size giày với ảnh riêng từng màu). Chỉ profile `demo` thêm
  thư mục đó vào `spring.flyway.locations`, nên môi trường không bật profile chỉ có schema. Version xen kẽ: seed của schema V1 là 1.1, của V2 là 2.1.
  `V1_1` và `V2_1` ghi `${image-base-url}` trước tên file ảnh; profile `demo` đặt placeholder này cố định là
  `http://localhost:8081/images/` — đúng dạng dữ liệu thật lúc hai file được viết — để dữ liệu mẫu đi qua đúng đường
  chuyển của V3 như DB đang chạy. Seed viết sau V3 ghi thẳng key. 207 file ảnh của dữ liệu mẫu nằm ở
  `BE/src/main/resources/seed/images`, tên file chính là key; chúng được nạp lên bucket một lần bằng `aws s3 sync`
  (xem [hướng dẫn AWS](../README.md#dựng-kho-ảnh-aws-bằng-cli)), nên DB vừa dựng có ảnh ngay. `./mvnw spring-boot:run`
  tự bật `demo` (thuộc tính `spring-boot.run.profiles` trong `pom.xml`), `docker-compose.yml`
  cũng đặt `SPRING_PROFILES_ACTIVE=demo`.

### Migration V2: chuyển dữ liệu đang có sang phân loại

Flyway chạy theo version: `1` → `1.1` (seed) → `2` → `2.1` (seed). Nên ở DB demo, V2 phải **chuyển cả dữ liệu
mẫu** của 1.1 — 69 sản phẩm, giỏ hàng và đơn hàng — sang dạng mới, rồi 2.1 mới biến vài sản phẩm trong số đó thành sản phẩm nhiều phân loại. Ở DB
không có seed, V2 chạy trên bảng rỗng, các câu chuyển dữ liệu không đụng dòng nào.

Thứ tự trong file, mỗi bước dựa vào bước trước:

1. `CREATE TABLE product_variants`.
2. Mỗi sản phẩm → một phân loại mặc định: `INSERT INTO product_variants (product_id, name, price, …, quantity)
   SELECT id, '', price, …, quantity FROM products`. **Kể cả sản phẩm đã xoá mềm** (`deleted_at` chép theo): đơn
   cũ vẫn trỏ tới chúng, và bước 4 cần một phân loại cho mọi dòng đơn.
3. `cart_items`: thêm `variant_id` (tạm cho `NULL`), điền bằng `UPDATE … JOIN product_variants`, rồi đặt
   `NOT NULL` và khoá ngoại. Tạo `uq_cart_variant` **trước** khi bỏ `uq_cart_item`: khoá ngoại `fk_cart_user` đang
   dựa vào index của `uq_cart_item` (mục 3.5), MySQL không cho bỏ index đó khi chưa có index khác thay. Sau đó bỏ
   `fk_cart_product`, `idx_cart_product` và cột `product_id`.
4. `order_items`: thêm `variant_id` và `variant_name` (`NULL` cho mọi đơn cũ — chúng mua sản phẩm không có phân
   loại), điền `variant_id` như bước 3, đặt `NOT NULL`, khoá ngoại và index.
5. `products`: bỏ cột `quantity` — sau bước 2 kho đã nằm ở phân loại.

**MySQL không rollback được lệnh DDL** (`CREATE`, `ALTER`, `DROP` tự commit ngay). Migration hỏng giữa chừng thì
DB nằm ở trạng thái nửa vời, Flyway ghi lần chạy là lỗi và không tự gỡ — phải sửa tay rồi `flyway repair`. Vì
vậy file V2 được chạy thử trên DB dùng một lần (test Testcontainers) trước khi đụng DB dev, và DB dev được
backup trước lần chạy đầu.

### Migration V3: URL ảnh thành key

Thứ tự ở DB demo: `1` → `1.1` → `2` → `2.1` → `3`. Lúc V3 chạy, năm cột ảnh đang chứa URL đầy đủ
`http://localhost:8081/images/<key>`: dữ liệu mẫu, hoặc ảnh admin và người dùng đã upload khi ảnh còn lưu trên đĩa của
BE. Ở DB không có seed và chưa ai upload, các câu chuyển không đụng dòng nào.

Với từng cột, theo thứ tự:

1. `UPDATE <bảng> SET <cột> = SUBSTRING(<cột>, LENGTH('http://localhost:8081/images/') + 1)
   WHERE <cột> LIKE 'http://localhost:8081/images/%'` — bỏ đúng tiền tố đó.
2. `ALTER TABLE <bảng> ADD CONSTRAINT ck_… CHECK (<cột> NOT LIKE '%/%')`.

**Chỉ đổi ô mang đúng tiền tố**, không cắt mọi thứ có `/`. Một ô lạ — URL trang ngoài admin từng dán vào, khi API
còn nhận URL bất kỳ — mà bị cắt thì thành một key không có thật, ảnh hỏng lặng lẽ. Để nguyên thì bước 2 thất bại,
migration dừng, và người chạy phải tận mắt xem ô đó rồi quyết. Tiền tố là hằng số vì mọi môi trường từng chạy
(`./mvnw`, `docker compose`, CI) đều phục vụ ảnh ở đúng địa chỉ này.

`ImageKeyMigrationIT` chạy Flyway tới version 2.1, chèn dữ liệu, rồi chạy V3: mọi ô thành key; có một ô
`https://ngoai.vn/a.jpg` thì migration lỗi.

Như V2, **DDL không rollback được**: hỏng ở cột thứ ba thì hai cột đầu đã đổi xong và đã có `CHECK`. Nên DB dev được
backup trước lần chạy đầu.
