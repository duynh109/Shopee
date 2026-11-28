package com.duynh.shopee.product;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body của POST và PUT /api/admin/products — hai bên giống hệt nhau (§9) nên dùng chung.
 *
 * Vào là categoryId + mảng URL; ra là object category + mảng URL (§2.3). Hai chiều cố ý
 * không đối xứng: client chỉ cần biết id, còn response trả sẵn tên danh mục để FE khỏi
 * gọi thêm một API nữa mới hiển thị được.
 *
 * Giá và tồn kho nằm trong từng phần tử của variants (VariantRequest), không ở cấp sản phẩm (§5.5).
 */
public record ProductRequest(
                @NotBlank(message = "Tên sản phẩm không được để trống") @Size(max = 255, message = "Tên sản phẩm không được quá 255 kí tự") String name,

                /** Không bắt buộc, cột TEXT chứa tối đa 65.535 byte; một kí tự UTF-8 chiếm tối đa 4 byte, nên giới hạn ≤ 16.383 kí tự là luôn vừa. */
                @Size(max = 10000, message = "Mô tả sản phẩm không được quá 10000 kí tự") String description,

                /**
                 * @Valid làm Bean Validation kiểm tiếp vào từng VariantRequest; thiếu nó thì annotation bên trong
                 * record con bị bỏ qua. Lỗi trả về theo key "variants[1].price".
                 */
                @NotNull(message = "Phân loại là bắt buộc") @Size(min = 1, max = 50, message = "Sản phẩm phải có từ 1 tới 50 phân loại") List<@NotNull(message = "Phân loại không được để trống") @Valid VariantRequest> variants,

                @Size(max = 255, message = "Đường dẫn ảnh không được quá 255 kí tự") String image,

                /**
                 * Album ảnh. @NotBlank nằm BÊN TRONG dấu ngoặc nhọn nên nó kiểm từng phần tử;
                 * đặt bên ngoài thì thành kiểm cả List, vốn không có nghĩa gì.
                 */

                List<@Size(max = 255, message = "Đường dẫn ảnh không được quá 255 kí tự") @NotBlank(message = "Đường dẫn ảnh không được để trống") String> images,

                @NotNull(message = "Vui lòng chọn danh mục") Long categoryId) {
}
