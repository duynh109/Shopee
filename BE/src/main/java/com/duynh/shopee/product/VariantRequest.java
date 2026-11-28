package com.duynh.shopee.product;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * Một phần tử của variants[] trong body tạo/sửa sản phẩm (API_SPEC §5.5, bảng rule ở §9).
 * Rule trên từng field nằm ở đây; rule giữa các phần tử (tên trùng, '' chỉ khi có một phần tử) do ProductService
 * kiểm, vì annotation chỉ nhìn được một phần tử.
 */
public record VariantRequest(
        /** Chỉ có nghĩa ở PUT: id của phân loại cần sửa. POST bỏ qua. */
        Long id,

        /** null hay toàn dấu cách đều thành '' — phân loại mặc định. */
        @Size(max = 50, message = "Tên phân loại không được quá 50 kí tự") String name,

        @NotNull(message = "Giá là bắt buộc") @Positive(message = "Giá phải lớn hơn 0") Long price,

        @Positive(message = "Giá gốc phải lớn hơn 0") Long priceBeforeDiscount,

        @NotNull(message = "Số lượng là bắt buộc") @PositiveOrZero(message = "Số lượng không được âm") Integer quantity,

        @Size(max = 255, message = "Đường dẫn ảnh không được quá 255 kí tự") String image) {

    public String trimmedName() {
        return name == null ? "" : name.strip();
    }
}
