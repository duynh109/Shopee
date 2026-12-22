# Shopee Clone

[![CI](https://github.com/duynh109/Shopee/actions/workflows/ci.yml/badge.svg)](https://github.com/duynh109/Shopee/actions/workflows/ci.yml)

Ứng dụng thương mại điện tử mô phỏng Shopee: backend REST API viết bằng Spring Boot và frontend React cho người
mua, chung một repo. Người mua đi được trọn luồng: đăng ký → tìm và xem sản phẩm → giỏ hàng → đặt và huỷ đơn →
hồ sơ và đổi mật khẩu; sản phẩm có phân loại hàng (size, màu, dung lượng…) với giá, tồn kho và ảnh riêng. Backend theo chuẩn REST thông dụng của hệ sinh thái Java (trả DTO trần, lỗi theo RFC 9457,
JWT kèm refresh token xoay vòng); thiết kế API và database ghi đầy đủ trong `docs/`.

Chạy cả hệ thống (MySQL, backend, frontend) bằng một lệnh `docker compose up` — xem [Chạy thử](#chạy-thử).

| Danh sách sản phẩm | Chi tiết sản phẩm |
|---|---|
| ![Danh sách sản phẩm: lọc theo danh mục, sắp xếp, phân trang](docs/screenshots/product-list.png) | ![Chi tiết sản phẩm: chọn phân loại (hết hàng thì mờ), giá và ảnh đổi theo phân loại](docs/screenshots/product-detail.png) |
| **Giỏ hàng** | **Đơn mua** |
| ![Giỏ hàng: tên phân loại từng món, tổng tiền và tiền tiết kiệm](docs/screenshots/cart.png) | ![Đơn mua: tab theo trạng thái đơn](docs/screenshots/orders.png) |

## Trạng thái

| | Trạng thái |
|---|---|
| **Backend** | **Đủ 29 endpoint** (bảng ở `docs/API_SPEC.md` mục 1.10). Có: đăng ký, đăng nhập, đăng xuất bằng JWT kèm refresh token (xoay vòng, phát hiện token bị lộ, tự dọn token quá hạn); phân quyền USER/ADMIN theo từng nhóm endpoint; xử lý lỗi theo RFC 9457; hồ sơ cá nhân; danh mục; sản phẩm có phân trang, lọc, sắp xếp, album ảnh, xoá mềm; phân loại hàng với giá và tồn kho riêng (admin thêm, bỏ, đổi tên phân loại; bỏ thì tự dọn khỏi giỏ); giỏ hàng; đặt hàng, xem đơn và huỷ đơn; admin xem mọi đơn, đổi trạng thái đơn theo máy trạng thái, xem danh sách người dùng; upload ảnh sản phẩm và avatar; gỡ sản phẩm thì tự dọn khỏi giỏ hàng của mọi người |
| **Frontend** | Xong phần người mua: danh sách và chi tiết sản phẩm (tìm kiếm, lọc, phân trang, chọn phân loại: hết hàng thì mờ, giá và ảnh đổi theo phân loại), đăng ký/đăng nhập với refresh token tự đổi, giỏ hàng, đặt hàng (từ giỏ hoặc "Mua ngay"), đơn mua (tab trạng thái, chi tiết, huỷ), hồ sơ kèm avatar, đổi mật khẩu. Cách nối với API ở `docs/API_SPEC.md` mục 12. Chưa có màn quản trị |
| **Đóng gói** | Schema quản lý bằng Flyway migration, dữ liệu mẫu là migration riêng bật theo profile. Mỗi nửa có Dockerfile; `docker-compose.yml` dựng cả hệ thống từ máy trống |
| **Kiểm thử** | Test tích hợp gọi HTTP thật vào app chạy trên MySQL thật (Testcontainers): xác thực, refresh token, phân quyền, máy trạng thái đơn, tồn kho khi nhiều người mua cùng lúc (kể cả mua chéo nhiều phân loại không deadlock), migration chuyển dữ liệu cũ sang phân loại. Test đơn vị cho FE (Vitest), một luồng end-to-end trên trình duyệt (Playwright). GitHub Actions chạy cả ba ở mỗi lần push — xem [Kiểm thử](#kiểm-thử) |

## Cấu trúc

```
docs/                Tài liệu thiết kế dùng chung cho cả hai nửa
BE/                  Spring Boot — REST API, port 8081
FE/                  React + Vite — port 3000
docker-compose.yml   MySQL + BE + FE
e2e/                 Test end-to-end bằng Playwright
.github/workflows/   CI trên GitHub Actions
```

## Kiến trúc

```mermaid
flowchart LR
    U["Trình duyệt"]
    subgraph compose["Docker Compose"]
        FE["fe — nginx<br/>file tĩnh của React<br/>:3000"]
        BE["be — Spring Boot<br/>REST /api/** · :8081"]
        DB[("db — MySQL<br/>shopee_db")]
        VD[/"volume db-data"/]
    end
    CF["CloudFront"]
    S3[("S3 · bucket riêng tư")]
    U -- "tải trang" --> FE
    U -- "gọi API và xin URL upload" --> BE
    BE -- "JPA / Hibernate<br/>Flyway migrate lúc khởi động" --> DB
    DB --- VD
    U -- "GET ảnh" --> CF
    CF -- "đọc origin qua OAC" --> S3
    U -- "PUT file bằng URL ký sẵn" --> S3
    BE -- "kiểm file khi lưu hồ sơ hoặc sản phẩm" --> S3
```

nginx phục vụ React ở cổng 3000. Trình duyệt gọi API ở cổng 8081, đọc ảnh qua CloudFront và ghi file thẳng lên S3
bằng URL ký sẵn. Backend kiểm tra file khi lưu hồ sơ hoặc sản phẩm, rồi ghi **key** ảnh vào MySQL. Flyway dựng
schema và seed cho DB trống, hoặc chạy các migration còn thiếu với DB đã có dữ liệu. Volume `db-data` giữ dữ liệu
MySQL qua các lần tạo lại container. [Luồng upload ảnh](docs/API_SPEC.md#94-upload-ảnh-post-apiadminimagesupload-url-và-post-apiusersmeavatarupload-url)

## Tech stack

**Backend** — Java 21 · Spring Boot 4.1 (Spring Framework 7, Spring Security 7) · Spring Data JPA /
Hibernate · MySQL · Flyway · JJWT 0.12 · Bean Validation · Maven

**Frontend** — React 18 · TypeScript 5 · Vite 5 · TailwindCSS 3 · TanStack Query 5 ·
React Hook Form + Yup · React Router 6 · Axios

**Đóng gói** — Docker (build nhiều giai đoạn) · Docker Compose · nginx

**Lưu ảnh** — AWS SDK for Java v2 · Amazon S3 · Amazon CloudFront

**Kiểm thử** — JUnit 5 · Testcontainers · Vitest · Playwright · GitHub Actions

## Tài liệu thiết kế

Toàn bộ thiết kế nằm trong `docs/` và khớp với code hiện tại:

| File | Nội dung |
|---|---|
| [`docs/API_SPEC.md`](docs/API_SPEC.md) | Contract API giữa hai nửa. Mục **1.10** là bảng tổng hợp cả 29 endpoint: ai gọi được (công khai / đã đăng nhập / ADMIN), đã làm chưa, và màn frontend nào gọi tới kèm route của màn đó |
| [`docs/DATABASE_DESIGN.md`](docs/DATABASE_DESIGN.md) | Schema 9 bảng, kèm lý do đằng sau từng quyết định (vì sao giỏ hàng không lưu giá, vì sao đơn hàng phải snapshot, vì sao phân loại hàng chỉ một tầng) |
| [`docs/SYSTEM_DESIGN.md`](docs/SYSTEM_DESIGN.md) | Lộ trình mở rộng khi lượng truy cập tăng — chưa cần cho phiên bản hiện tại |

Vài quyết định thiết kế đáng chú ý ở backend:

- **Response thành công trả DTO trần**, không bọc trong `{ message, data }`. Trạng thái nằm ở HTTP status.
- **Lỗi theo RFC 9457 Problem Details** (`type`, `title`, `status`, `instance`) với
  `Content-Type: application/problem+json`. `type` là chuỗi ổn định để client rẽ nhánh logic —
  ví dụ token hết hạn trả `/errors/token-expired` để frontend tự gọi refresh, khác với đăng nhập sai
  mật khẩu dù cả hai đều là `401`.
- **Lỗi phát sinh trong servlet filter cũng trả đúng định dạng đó.** `@RestControllerAdvice` không với
  tới được tầng filter, nên có `AuthenticationEntryPoint` và `AccessDeniedHandler` riêng.
- **Phân quyền hai tầng**: Spring Security trả lời "đã đăng nhập chưa, role gì"; còn "bản ghi này có
  thuộc về người đang gọi không" là việc của tầng service, và trả `404` chứ không phải `403` để không
  tiết lộ rằng bản ghi đó tồn tại.
- **Đơn hàng chụp lại (snapshot)** tên, giá, ảnh sản phẩm và thông tin nhận hàng tại lúc đặt. Sản phẩm
  đổi giá hay bị gỡ khỏi sàn thì đơn cũ vẫn hiển thị đúng như lúc mua.
- **Tồn kho đúng cả khi nhiều người mua cùng lúc.** Kiểm tra và trừ kho nằm trong cùng một câu `UPDATE`
  có điều kiện; bấm "Đặt hàng" hai lần không tạo ra hai đơn; huỷ đơn khoá dòng để kho không bị hoàn hai
  lần. Đã thử bằng request gửi song song: 20 người cùng mua 5 món cuối → đúng 5 đơn, 15 người nhận `409`
  (test `BE/src/test/java/com/duynh/shopee/order/StockConcurrencyIT.java`).
- **Hai request cùng lúc trùng ràng buộc `UNIQUE`** (email, tên danh mục, dòng giỏ, mã đơn) thì request đến
  sau nhận `409` thay vì `500`; dữ liệu dài quá cột bị chặn ở validation (`422`) trước khi xuống database.
- **Refresh token xoay vòng và tự phát hiện token bị lộ.** Access token chỉ sống 15 phút; mỗi lần đổi
  token thì token cũ bị thu hồi và cấp token mới. Một token đã đổi rồi mà vẫn bị gửi lên nghĩa là có hai
  người cùng cầm nó, nên mọi phiên đăng nhập của người đó bị thu hồi. Database chỉ lưu bản băm SHA-256 của
  refresh token, không lưu chuỗi gốc.

## Chạy thử

### Cách 1 — Docker (một lệnh)

**Cần có:** Docker có Compose v2.

```bash
cp BE/.env.example BE/.env    # rồi điền DB_PASSWORD (tuỳ ý) và JWT_SECRET — cách tạo secret ghi ngay trong file
docker compose --env-file BE/.env up --build
```

Mở `http://localhost:3000`, đăng nhập bằng `an.nguyen@gmail.com` / `123456` (các tài khoản khác ở
[dữ liệu mẫu](#schema-và-dữ-liệu-mẫu)). Lần đầu build mất vài phút vì phải tải thư viện; các lần sau dùng cache.
File `BE/.env` cung cấp `DB_PASSWORD` và `JWT_SECRET`. Compose mặc định xem ảnh mẫu qua CloudFront và trả `503`
khi xin URL upload nếu backend thiếu thông tin xác thực AWS. Để thử đổi avatar bằng tài khoản AWS của bạn, xem
[Dựng kho ảnh AWS bằng CLI](#dựng-kho-ảnh-aws-bằng-cli).

`docker compose --env-file BE/.env down` giữ volume MySQL. Cờ `-v` xoá volume này, nên lần khởi động sau sẽ dựng lại
DB demo. Các object ảnh vẫn nằm ở S3. [Docker Compose `down`](https://docs.docker.com/reference/cli/docker/compose/down/)

MySQL trong container không mở cổng ra máy, nên không đụng MySQL đã cài sẵn; cổng 3000 và 8081 thì phải trống.

### Cách 2 — chạy từng phần (để phát triển)

**Cần có:** JDK 21, MySQL 8, Node.js 22.

#### Backend

```bash
cd BE
cp .env.example .env    # rồi điền DB_PASSWORD và JWT_SECRET — cách tạo secret ghi ngay trong file
./mvnw spring-boot:run
```

Lần chạy đầu, app tự tạo database `shopee_db`, rồi **Flyway** dựng 9 bảng và nạp dữ liệu mẫu. Không cần chạy
câu SQL nào bằng tay.

Backend lấy `JWT_SECRET` và `DB_PASSWORD` từ biến môi trường hoặc `BE/.env`. Biến môi trường được ưu tiên. API chạy
ở `http://localhost:8081`. Địa chỉ ảnh ghép từ cấu hình CloudFront và key trong MySQL.

#### Schema và dữ liệu mẫu

Schema nằm trong các file migration ở `BE/src/main/resources/db/migration`, chạy lúc
app khởi động; Hibernate chỉ kiểm entity có khớp schema không (`docs/DATABASE_DESIGN.md` mục 9). Dữ liệu mẫu là
migration riêng ở `db/seed`, chỉ chạy khi bật profile `demo` — `./mvnw spring-boot:run` và `docker compose` tự
bật nó. Dữ liệu gồm 12 danh mục, 69 sản phẩm (4 sản phẩm có nhiều phân loại), 8 đơn và 5 dòng giỏ. 207 file ảnh gốc
có trong `BE/src/main/resources/seed/images`; bản demo đọc các object tương ứng qua CloudFront. Các tài khoản sau đều
dùng mật khẩu `123456`: `admin@shopeeclone.vn` (ADMIN), `an.nguyen@gmail.com`,
`linh.tran@gmail.com`, `minh.le@gmail.com`.

Khi nâng cấp một DB từng dùng ảnh trên đĩa, sao lưu DB và đưa các file đã upload lên S3 với đúng tên file trước
khi chạy V3. Flyway chuyển URL trong DB thành key, còn file được chuyển riêng vào bucket.

Thử nhanh:

```bash
curl -X POST http://localhost:8081/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"test@gmail.com","password":"123456"}'
```

Đăng ký luôn tạo tài khoản role `USER`; tài khoản ADMIN có sẵn trong dữ liệu mẫu.

#### Frontend

```bash
cd FE
npm install
npm run dev
```

Chạy ở `http://localhost:3000` — origin này đã được cấu hình CORS ở backend.

## Dựng kho ảnh AWS bằng CLI

Các bước này dựng một bucket và CloudFront riêng để chạy upload bằng tài khoản AWS của bạn. Bản Docker demo dùng
CloudFront đã cấu hình sẵn. Chạy các khối lệnh bên dưới trong cùng phiên Bash, từ gốc repo, với AWS CLI từ 2.32 và một
profile có quyền tạo S3, CloudFront và IAM. Dùng [đăng nhập AWS CLI bằng phiên Console](https://docs.aws.amazon.com/signin/latest/userguide/command-line-sign-in.html)
cho profile quản trị `shopee-admin`. Tài nguyên AWS có thể phát sinh chi phí theo
[bảng giá S3](https://aws.amazon.com/s3/pricing/) và [bảng giá CloudFront](https://aws.amazon.com/cloudfront/pricing/).

### 1. Tạo bucket riêng tư và tải ảnh mẫu

```bash
storage_region=ap-southeast-1
storage_bucket="shopee-images-$(date +%s)-$(openssl rand -hex 4)"
storage_user="$storage_bucket-be"
aws login --profile shopee-admin --region "$storage_region"
aws_admin=(aws --profile shopee-admin --region "$storage_region")
"${aws_admin[@]}" sts get-caller-identity

"${aws_admin[@]}" s3api create-bucket --bucket "$storage_bucket" \
  --create-bucket-configuration "LocationConstraint=$storage_region"
"${aws_admin[@]}" s3api put-bucket-tagging --bucket "$storage_bucket" \
  --tagging '{"TagSet":[{"Key":"Project","Value":"shopee-clone"}]}'
"${aws_admin[@]}" s3api put-public-access-block --bucket "$storage_bucket" \
  --public-access-block-configuration 'BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true'
"${aws_admin[@]}" s3api put-bucket-cors --bucket "$storage_bucket" \
  --cors-configuration '{"CORSRules":[{"AllowedOrigins":["http://localhost:3000"],"AllowedMethods":["PUT"],"AllowedHeaders":["content-type","x-amz-tagging"],"MaxAgeSeconds":3000}]}'
"${aws_admin[@]}" s3api put-bucket-lifecycle-configuration --bucket "$storage_bucket" \
  --lifecycle-configuration '{"Rules":[{"ID":"expire-pending-images","Status":"Enabled","Filter":{"Tag":{"Key":"status","Value":"pending"}},"Expiration":{"Days":1}}]}'
"${aws_admin[@]}" s3 sync BE/src/main/resources/seed/images/ "s3://$storage_bucket/" \
  --exclude '*' --include '*.jpg' --content-type image/jpeg
```

CORS cho phép trình duyệt ở `http://localhost:3000` gửi `PUT` với đúng hai header đã ký. Lifecycle dọn object còn tag
`status=pending` sau thời hạn một ngày theo lịch xử lý của S3. Các ảnh seed giữ nguyên tên file vì đó là key mà DB demo
tham chiếu. [CORS của S3](https://docs.aws.amazon.com/AmazonS3/latest/userguide/cors.html) ·
[Quy tắc vòng đời S3](https://docs.aws.amazon.com/AmazonS3/latest/userguide/intro-lifecycle-rules.html)

### 2. Tạo CloudFront và cấp quyền đọc bucket

Origin Access Control (OAC) để CloudFront ký request tới bucket riêng tư. Cache behavior phục vụ `GET` và `HEAD`,
chuyển HTTP sang HTTPS và gắn `X-Content-Type-Options: nosniff` qua `SecurityHeadersPolicy`. [Hướng dẫn OAC bằng CLI](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/get-started-cli-tutorial.html) ·
[Cache policy](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/using-managed-cache-policies.html) ·
[Response headers policy](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/using-managed-response-headers-policies.html)

```bash
oac_id=$("${aws_admin[@]}" cloudfront create-origin-access-control \
  --origin-access-control-config "Name=$storage_bucket,SigningProtocol=sigv4,SigningBehavior=always,OriginAccessControlOriginType=s3" \
  --query 'OriginAccessControl.Id' --output text)

distribution_config=$(cat <<JSON
{
  "CallerReference": "$storage_bucket",
  "Comment": "Shopee image delivery",
  "Enabled": true,
  "PriceClass": "PriceClass_200",
  "Origins": {
    "Quantity": 1,
    "Items": [{
      "Id": "shopee-images",
      "DomainName": "$storage_bucket.s3.$storage_region.amazonaws.com",
      "OriginAccessControlId": "$oac_id",
      "S3OriginConfig": {"OriginAccessIdentity": ""}
    }]
  },
  "DefaultCacheBehavior": {
    "TargetOriginId": "shopee-images",
    "ViewerProtocolPolicy": "redirect-to-https",
    "AllowedMethods": {"Quantity": 2, "Items": ["GET", "HEAD"]},
    "CachePolicyId": "658327ea-f89d-4fab-a63d-7e88639e58f6",
    "ResponseHeadersPolicyId": "67f7725c-6f97-4210-82d7-5512b31e9d03"
  }
}
JSON
)
distribution_id=$("${aws_admin[@]}" cloudfront create-distribution \
  --distribution-config "$distribution_config" --query 'Distribution.Id' --output text)
distribution_arn=$("${aws_admin[@]}" cloudfront get-distribution --id "$distribution_id" \
  --query 'Distribution.ARN' --output text)
image_domain=$("${aws_admin[@]}" cloudfront get-distribution --id "$distribution_id" \
  --query 'Distribution.DomainName' --output text)
"${aws_admin[@]}" cloudfront tag-resource --resource "$distribution_arn" \
  --tags '{"Items":[{"Key":"Project","Value":"shopee-clone"}]}'

bucket_policy=$(cat <<JSON
{
  "Version": "2012-10-17",
  "Statement": [{
    "Sid": "AllowShopeeCloudFrontRead",
    "Effect": "Allow",
    "Principal": {"Service": "cloudfront.amazonaws.com"},
    "Action": "s3:GetObject",
    "Resource": "arn:aws:s3:::$storage_bucket/*",
    "Condition": {"StringEquals": {"AWS:SourceArn": "$distribution_arn"}}
  }]
}
JSON
)
"${aws_admin[@]}" s3api put-bucket-policy --bucket "$storage_bucket" --policy "$bucket_policy"
"${aws_admin[@]}" cloudfront wait distribution-deployed --id "$distribution_id"

sample_key=e9d8ef75-f09f-4180-bd48-1e7019dfff2c.jpg
curl -sSI "https://$image_domain/$sample_key"                     # 200, image/jpeg, nosniff
curl -sSI "https://$storage_bucket.s3.$storage_region.amazonaws.com/$sample_key" # 403
```

`PriceClass_200` là cấu hình phạm vi phân phối lúc tạo. Nếu muốn dùng gói **Free** của CloudFront, mở distribution
trong Console và chọn gói giá phù hợp. Kiểm tra giá và cấu hình sau khi đổi gói. S3 có biểu giá riêng.
[Gói giá CloudFront](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/flat-rate-pricing-plan.html)

### 3. Cấp quyền cho backend và chạy thử

Tạo IAM user riêng cho backend local. Policy cho phép kiểm, ghi và dọn object trong đúng bucket. `s3:ListBucket`
giúp `HEAD` key chưa upload trả `404`, để API báo đúng lỗi cho field ảnh. [Quyền của S3 `HeadObject`](https://docs.aws.amazon.com/AmazonS3/latest/API/API_HeadObject.html)

```bash
"${aws_admin[@]}" iam create-user --user-name "$storage_user" --tags Key=Project,Value=shopee-clone
app_policy=$(cat <<JSON
{
  "Version": "2012-10-17",
  "Statement": [
    {"Effect": "Allow", "Action": "s3:ListBucket", "Resource": "arn:aws:s3:::$storage_bucket"},
    {
      "Effect": "Allow",
      "Action": ["s3:PutObject", "s3:GetObject", "s3:DeleteObject",
                 "s3:PutObjectTagging", "s3:GetObjectTagging", "s3:DeleteObjectTagging"],
      "Resource": "arn:aws:s3:::$storage_bucket/*"
    }
  ]
}
JSON
)
"${aws_admin[@]}" iam put-user-policy --user-name "$storage_user" \
  --policy-name shopee-images --policy-document "$app_policy"
```

Tạo access key cho IAM user `$storage_user` trong mục **Security credentials** của IAM Console, rồi nhập qua
`aws configure` vào profile cùng tên. Trên môi trường AWS, gắn policy tương ứng cho IAM role của workload. AWS SDK lấy credential từ
chuỗi mặc định. [AWS CLI `configure`](https://docs.aws.amazon.com/cli/latest/reference/configure/) ·
[Chuỗi credential của AWS SDK Java](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html)

```bash
aws configure --profile "$storage_user"
aws sts get-caller-identity --profile "$storage_user" --region "$storage_region"
(
  cd BE
  AWS_PROFILE="$storage_user" STORAGE_BUCKET="$storage_bucket" STORAGE_REGION="$storage_region" \
    STORAGE_PUBLIC_URL="https://$image_domain/" ./mvnw spring-boot:run
)
```

Giữ dấu `/` cuối `STORAGE_PUBLIC_URL`. Backend dùng `STORAGE_BUCKET` và `STORAGE_REGION` để cấp URL upload, rồi dùng
`STORAGE_PUBLIC_URL` để ghép địa chỉ ảnh. Đăng nhập ở `http://localhost:3000`, vào Hồ sơ, chọn ảnh JPEG/PNG và bấm
**Lưu** để kiểm tra. Với Docker, biến cấu hình và nguồn credential riêng cần được cấp cho container `be`.

## Kiểm thử

```bash
cd BE && ./mvnw verify       # cần Docker đang chạy; không cần MySQL cài sẵn
cd FE && npm test            # Vitest
cd FE && npm run lint        # ESLint, có cảnh báo cũng tính là hỏng
```

- **Backend.** Test tên `*Test` là test đơn vị, Maven chạy ở bước `test`. Test tên `*IT` là test tích hợp, chạy ở
  bước `verify`. Mỗi test tích hợp khởi động app thật, gọi HTTP thật vào nó, trên một MySQL riêng do
  Testcontainers dựng trong Docker rồi bỏ đi sau khi chạy xong. Flyway dựng schema từ đầu, nên test cũng kiểm luôn
  migration, và database `shopee_db` ở máy không bị đụng tới. Phần đặt hàng, đổi refresh token, huỷ đơn có test
  gửi request song song để bắt lỗi tranh chấp. Chạy riêng một lớp: `./mvnw verify -Dit.test=StockConcurrencyIT`.
- **Upload ảnh.** `./mvnw verify -Dit.test=UploadIT` chạy từ xin URL, PUT ảnh đến lúc ghi key và gỡ tag trên AWS Emulator.
  Testcontainers dựng emulator với cổng HTTPS cục bộ và thông tin xác thực do container sinh. Khi dựng image, Docker
  tải image nền và gói emulator đã ghim phiên bản cho kiến trúc `amd64` hoặc `arm64`.
- **Frontend.** Test hàm tiện ích, luật validate form, cache khi đăng xuất và API upload avatar.
- **End-to-end** (thư mục `e2e/`). Playwright mở Chromium, đăng nhập, kiểm tra ảnh sản phẩm tải được, chọn phân loại,
  đặt hàng và thấy đơn trong Đơn mua. Dùng project Compose riêng để tạo đơn vào DB thử nghiệm.

  ```bash
  e2e_project="shopee-e2e-$(date +%s)"
  docker compose --env-file BE/.env -p "$e2e_project" up -d --build
  (cd e2e && npm ci && npx playwright install chromium && npx playwright test)
  docker compose --env-file BE/.env -p "$e2e_project" down -v
  ```

GitHub Actions (`.github/workflows/ci.yml`) chạy backend và frontend song song ở mỗi lần push. Cả hai qua thì mới
dựng hệ thống bằng Docker Compose và chạy end-to-end.

## Những gì chưa làm

Liệt kê thẳng để khỏi phải đọc code mới biết:

- Ảnh từng gắn được giữ sau khi gỡ. Với ảnh sản phẩm, điều này giúp đơn cũ tiếp tục hiển thị ảnh chụp lúc mua.
  Lifecycle rule tự dọn ảnh tải lên mà chưa gắn.
- Chưa có màn quản trị ở frontend — các endpoint admin hiện gọi bằng curl hoặc Postman
- Test end-to-end mới có luồng mua hàng chính; các màn còn lại (giỏ hàng, hồ sơ, huỷ đơn) chưa có test trình duyệt
- Người dùng không xoá trống được tên, số điện thoại, địa chỉ đã nhập: backend hiểu `null` là "đừng đổi"
  (`docs/API_SPEC.md` §4.2)
- Mất response lúc đổi refresh token (mạng rớt đúng lúc) thì người dùng bị đăng xuất; backend chưa có thời gian
  ân hạn cho token vừa bị thu hồi (`docs/API_SPEC.md` §3.4)
- Access token không thu hồi được: đăng xuất và đổi mật khẩu thu hồi refresh token ngay, nhưng access
  token đang cầm vẫn dùng được tới khi hết hạn (tối đa 15 phút); đổi role trong database cũng cần tối đa
  chừng đó mới có hiệu lực
