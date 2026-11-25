package com.duynh.shopee.cart;

import java.time.Instant;

import com.duynh.shopee.product.ProductSummaryResponse;
import com.duynh.shopee.product.VariantResponse;

public record CartItemResponse(
        String id,
        int quantity,
        ProductSummaryResponse product,
        VariantResponse variant,
        Instant createdAt,
        Instant updatedAt) {
    public static CartItemResponse from(CartItem cartItem) {
        return new CartItemResponse(
                cartItem.getId().toString(),
                cartItem.getQuantity(),
                ProductSummaryResponse.from(cartItem.getVariant().getProduct()),
                VariantResponse.from(cartItem.getVariant()),
                cartItem.getCreatedAt(),
                cartItem.getUpdatedAt());
    }
}
