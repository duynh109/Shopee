package com.duynh.shopee.cart;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

// Thêm theo phân loại, không theo sản phẩm (§7.2). Sản phẩm không có phân loại: FE gửi id phân loại mặc định.
public record AddToCartRequest(@NotNull(message = "Vui lòng chọn phân loại hàng") Long variantId,
        @NotNull(message = "Số lượng là bắt buộc") @Positive(message = "Số lượng phải lớn hơn 0") Integer quantity) {

}
