package com.duynh.shopee.product;

import java.time.Instant;

import org.hibernate.annotations.SQLRestriction;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import com.duynh.shopee.storage.ImageUrlConverter;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Một phân loại hàng ("Đỏ / M"): giá và tồn kho riêng (DATABASE_DESIGN.md §3.9).
 * Sản phẩm không có phân loại vẫn có đúng một dòng, tên '' — giỏ, đơn, trừ kho luôn đi qua phân loại.
 * Xoá mềm như Product: phân loại đã có người mua không xoá thật được vì order_items trỏ khoá ngoại tới nó.
 */
@Getter
@Setter
@Entity
@SQLRestriction("deleted_at IS NULL")
@Table(name = "product_variants")
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class ProductVariant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false)
    private Long price;

    private Long priceBeforeDiscount;

    // setQuantity chỉ dành cho admin ghi giá trị tuyệt đối khi sửa sản phẩm. Mua và huỷ đơn KHÔNG đi qua setter:
    // trừ/cộng kho bằng câu UPDATE có điều kiện ở ProductVariantRepository (DATABASE_DESIGN.md mục 5).
    @Column(nullable = false)
    private int quantity;

    @Convert(converter = ImageUrlConverter.class)
    private String image;

    @Column(nullable = false)
    private int sortOrder;

    private Instant deletedAt;

    @CreatedDate
    @Setter(AccessLevel.NONE)
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Setter(AccessLevel.NONE)
    @Column(nullable = false)
    private Instant updatedAt;

    public boolean isDefault() {
        return name.isEmpty();
    }

    /** Tên để hiện trong câu báo lỗi: "Áo thun (Đỏ / M)", phân loại mặc định thì chỉ tên sản phẩm. */
    public String displayName() {
        return isDefault() ? product.getName() : "%s (%s)".formatted(product.getName(), name);
    }
}
