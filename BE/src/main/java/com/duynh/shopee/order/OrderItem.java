package com.duynh.shopee.order;

import java.time.Instant;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import com.duynh.shopee.product.Product;
import com.duynh.shopee.product.ProductVariant;
import com.duynh.shopee.storage.ImageUrlConverter;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.AccessLevel;

@Getter
@Entity
@Table(name = "order_items")
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Order order;

    // Hai quan hệ dưới chỉ được gọi getId() (proxy đã biết sẵn id, không chạy SELECT). Getter khác buộc proxy xuống
    // DB, và hàng đã gỡ thì bị @SQLRestriction giấu → EntityNotFoundException. Hiển thị đọc từ cột snapshot.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "variant_id", nullable = false)
    private ProductVariant variant;

    @Column(nullable = false)
    private int quantity;

    // snapshot tại thời điểm đặt hàng
    @Column(nullable = false)
    private String productName;

    /** null = phân loại mặc định (sản phẩm không có phân loại), khác với tên '' ở product_variants. */
    private String variantName;

    @Convert(converter = ImageUrlConverter.class)
    private String productImage;

    @Column(nullable = false)
    private long price;

    private Long priceBeforeDiscount;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** Chép tên, ảnh, giá ngay lúc đặt. Giá lấy từ phân loại — product.price chỉ là giá thấp nhất của sản phẩm. */
    public OrderItem(ProductVariant variant, int quantity) {
        Product product = variant.getProduct();
        this.product = product;
        this.variant = variant;
        this.quantity = quantity;
        this.productName = product.getName();
        this.variantName = variant.isDefault() ? null : variant.getName();
        // Ảnh riêng của phân loại nếu có: đúng cái ảnh người mua thấy lúc chọn (§2.6).
        this.productImage = variant.getImage() != null ? variant.getImage() : product.getImage();
        this.price = variant.getPrice();
        this.priceBeforeDiscount = variant.getPriceBeforeDiscount();
    }
}
