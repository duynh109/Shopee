package com.duynh.shopee.product;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, Long> {

    /**
     * Phân loại kèm sản phẩm và danh mục, cho việc thêm vào giỏ (response cần cả ba).
     * JOIN FETCH là INNER JOIN, và @SQLRestriction của Product được chèn vào điều kiện join: sản phẩm đã gỡ thì
     * không có dòng nào → 404, dù bản thân phân loại chưa bị xoá mềm.
     */
    @Query("""
            SELECT v FROM ProductVariant v
            JOIN FETCH v.product p
            JOIN FETCH p.category
            WHERE v.id = :id
            """)
    Optional<ProductVariant> findWithProductById(@Param("id") Long id);

    /**
     * Phân loại đã gỡ của sản phẩm, để admin thêm lại cùng tên thì dựng lại dòng cũ (API_SPEC §5.5). Phải là native
     * SQL: câu JPQL nào trên ProductVariant cũng bị @SQLRestriction chèn "deleted_at IS NULL" nên không bao giờ thấy chúng.
     */
    @Query(value = "SELECT * FROM product_variants WHERE product_id = :productId AND deleted_at IS NOT NULL",
            nativeQuery = true)
    List<ProductVariant> findDeletedByProductId(@Param("productId") Long productId);

    /** Đọc và ghi trong một câu nguyên tử; trả 0 = không đủ hàng, hoặc phân loại vừa bị gỡ (§5 cách 1). */
    @Modifying
    @Query("""
            UPDATE ProductVariant v
            SET v.quantity = v.quantity - :qty
            WHERE v.id = :id AND v.quantity >= :qty
            """)
    int decreaseStock(@Param("id") Long id, @Param("qty") int qty);

    @Modifying
    @Query("UPDATE ProductVariant v SET v.quantity = v.quantity + :qty WHERE v.id = :id")
    int increaseStock(@Param("id") Long id, @Param("qty") int qty);
}
