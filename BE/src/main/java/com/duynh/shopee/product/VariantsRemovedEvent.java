package com.duynh.shopee.product;

import java.util.List;

/**
 * "Admin vừa bỏ các phân loại này khỏi sản phẩm" (xoá mềm, API_SPEC §5.5). ProductService phát ra, CartService nghe
 * để xoá mọi dòng giỏ trỏ tới chúng — cùng lối như ProductDeletedEvent, vì CartService đã phụ thuộc ProductService,
 * gọi ngược lại thì thành vòng tròn.
 */
public record VariantsRemovedEvent(List<Long> variantIds) {
}
