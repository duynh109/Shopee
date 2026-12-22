package com.duynh.shopee.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.hibernate.annotations.SQLRestriction;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import com.duynh.shopee.category.Category;
import com.duynh.shopee.storage.ImageUrlConverter;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Entity
@SQLRestriction("deleted_at IS NULL") // soft delete: tự động thêm điều kiện WHERE deleted_at IS NULL cho mọi truy vấn
@Table(name = "products")
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Setter
    @Column(nullable = false)
    private String name;

    @Setter
    @Column(columnDefinition = "TEXT")
    private String description;

    // Bản sao giá của phân loại rẻ nhất, để danh sách lọc và sắp theo giá mà không phải join (§3.9).
    // Không có setter: chỉ đổi qua refreshPriceFromVariants().
    @Column(nullable = false)
    private Long price;

    private Long priceBeforeDiscount;

    @Column(nullable = false)
    private int sold = 0;

    @Column(nullable = false)
    private int view = 0;

    @Column(nullable = false, precision = 2, scale = 1)
    private BigDecimal rating = BigDecimal.ZERO;

    @Setter
    @Convert(converter = ImageUrlConverter.class)
    private String image;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<ProductImage> images = new ArrayList<>();

    // Không orphanRemoval: phân loại bị bỏ thì xoá mềm, không xoá dòng. @SQLRestriction của ProductVariant
    // cũng áp vào collection này, nên phân loại đã gỡ không được nạp vào đây.
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL)
    @OrderBy("sortOrder ASC")
    private List<ProductVariant> variants = new ArrayList<>();

    @Setter
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Setter
    private Instant deletedAt;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * Thay toàn bộ album ảnh. Không có setter cho `images` vì gán một List mới sẽ
     * làm hỏng
     * cơ chế orphanRemoval của Hibernate — nó theo dõi chính đối tượng collection
     * đang giữ.
     * clear() thì an toàn: Hibernate thấy các phần tử bị gỡ và tự phát câu DELETE
     * cho chúng.
     *
     * sortOrder lấy theo đúng vị trí trong mảng client gửi lên, nên thứ tự album do
     * client quyết.
     */
    public void replaceImages(List<String> urls) {
        images.clear();
        if (urls == null) {
            return;
        }
        for (int i = 0; i < urls.size(); i++) {
            ProductImage image = new ProductImage(urls.get(i), i);
            image.setProduct(this); // phía ManyToOne mới là bên giữ khoá ngoại
            images.add(image);
        }
    }

    public Product(String name, String description, Category category) {
        this.name = name;
        this.description = description;
        this.category = category;
    }

    public void addVariant(ProductVariant variant) {
        variant.setProduct(this); // phía ManyToOne mới là bên giữ khoá ngoại
        variants.add(variant);
    }

    /**
     * Chép giá của phân loại còn sống rẻ nhất lên sản phẩm (API_SPEC §5.5). Cùng giá thì lấy phân loại đứng trước
     * (sortOrder nhỏ hơn) — không dựa vào thứ tự của list, vì list giữ thứ tự lúc nạp, chưa theo sortOrder vừa sửa.
     */
    public void refreshPriceFromVariants() {
        ProductVariant cheapest = variants.stream()
                .filter(v -> v.getDeletedAt() == null)
                .min(Comparator.comparing(ProductVariant::getPrice).thenComparing(ProductVariant::getSortOrder))
                .orElseThrow(() -> new IllegalStateException("Sản phẩm phải có ít nhất một phân loại"));
        this.price = cheapest.getPrice();
        this.priceBeforeDiscount = cheapest.getPriceBeforeDiscount();
    }

}
