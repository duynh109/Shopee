package com.duynh.shopee.product;

/** Một phân loại trong response — phần tử của variants[] ở chi tiết sản phẩm và field variant ở dòng giỏ (§2.3). */
public record VariantResponse(
        String id,
        String name,
        Long price,
        Long priceBeforeDiscount,
        int quantity,
        String image) {
    public static VariantResponse from(ProductVariant variant) {
        return new VariantResponse(
                variant.getId().toString(),
                variant.getName(),
                variant.getPrice(),
                variant.getPriceBeforeDiscount(),
                variant.getQuantity(),
                variant.getImage());
    }
}
