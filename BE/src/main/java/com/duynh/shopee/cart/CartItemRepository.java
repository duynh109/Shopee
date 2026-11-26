package com.duynh.shopee.cart;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Mọi câu đọc dòng giỏ đều JOIN FETCH phân loại và sản phẩm: JOIN FETCH là INNER JOIN, nên dòng trỏ tới phân loại hay
 * sản phẩm đã xoá mềm rơi khỏi kết quả thay vì để lại một proxy ném EntityNotFoundException → 500 (API_SPEC §7.6).
 */
public interface CartItemRepository extends JpaRepository<CartItem, Long> {
        @Query("""
                        SELECT ci FROM CartItem ci
                        JOIN FETCH ci.variant v
                        JOIN FETCH v.product p
                        JOIN FETCH p.category
                        WHERE ci.user.id = :userId
                        ORDER BY ci.createdAt DESC
                        """)
        List<CartItem> findAllByUserId(@Param("userId") Long userId);

        Optional<CartItem> findByUserIdAndVariantId(Long userId, Long variantId);

        @Query("""
                        SELECT ci FROM CartItem ci
                        JOIN FETCH ci.variant v
                        JOIN FETCH v.product p
                        JOIN FETCH p.category
                        WHERE ci.id = :id AND ci.user.id = :userId
                        """)
        Optional<CartItem> findByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

        @Modifying(clearAutomatically = true)
        @Query("DELETE FROM CartItem c WHERE c.id IN :ids AND c.user.id = :userId")
        int deleteByIdInAndUserId(@Param("ids") List<Long> ids, @Param("userId") Long userId);

        /**
         * Lấy các dòng giỏ hàng mà user đã tick chọn để đặt hàng. Dùng ở OrderService.placeOrder.
         *
         * Chỉ trả về những dòng:
         *   - có id nằm trong danh sách user gửi lên, VÀ
         *   - thuộc giỏ hàng của chính user này (id của người khác bị loại ngay trong câu query), VÀ
         *   - trỏ tới phân loại và sản phẩm còn đang bán (một trong hai đã xoá mềm thì dòng đó bị bỏ qua).
         *
         * Vì vậy: số dòng trả về ít hơn số id gửi lên = có id không hợp lệ.
         *
         * Nạp kèm phân loại và sản phẩm của mỗi dòng, vì lúc tạo đơn cần chép tên, giá, ảnh của chúng.
         *
         * Sắp theo (product id, variant id): đây là thứ tự trừ kho. Mỗi dòng khoá một phân loại rồi một sản phẩm,
         * nên phải sắp theo sản phẩm trước — sắp theo phân loại thôi thì hai đơn mua chéo hai sản phẩm vẫn khoá
         * hai dòng sản phẩm theo thứ tự ngược nhau và deadlock (DATABASE_DESIGN.md §5).
         */
        @Query("""
                        SELECT ci FROM CartItem ci
                        JOIN FETCH ci.variant v
                        JOIN FETCH v.product p
                        WHERE ci.id IN :ids AND ci.user.id = :userId
                        ORDER BY p.id, v.id
                        """)
        List<CartItem> findAllForCheckout(@Param("ids") List<Long> ids, @Param("userId") Long userId);

        /**
         * Xoá mọi dòng giỏ có phân loại thuộc sản phẩm này, của mọi user. JPQL không cho join trong DELETE hàng
         * loạt (không viết được ci.variant.product.id), nên lọc bằng câu con trên ProductVariant.
         */
        @Modifying
        @Query("""
                        DELETE FROM CartItem ci
                        WHERE ci.variant.id IN (SELECT v.id FROM ProductVariant v WHERE v.product.id = :productId)
                        """)
        int deleteByProductId(@Param("productId") Long productId);

        /** Xoá mọi dòng giỏ trỏ tới các phân loại vừa bị admin bỏ, của mọi user (API_SPEC §5.5). */
        @Modifying
        @Query("DELETE FROM CartItem ci WHERE ci.variant.id IN :variantIds")
        int deleteByVariantIdIn(@Param("variantIds") List<Long> variantIds);
}
