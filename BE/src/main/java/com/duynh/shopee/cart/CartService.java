package com.duynh.shopee.cart;

import java.util.List;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.duynh.shopee.exception.ConflictException;
import com.duynh.shopee.exception.FieldValidationException;
import com.duynh.shopee.exception.NotFoundException;
import com.duynh.shopee.product.ProductDeletedEvent;
import com.duynh.shopee.product.ProductService;
import com.duynh.shopee.product.ProductVariant;
import com.duynh.shopee.product.VariantsRemovedEvent;
import com.duynh.shopee.user.User;
import com.duynh.shopee.user.UserService;

@Service
public class CartService {
    private final CartItemRepository cartItemRepository;
    private final UserService userService;
    private final ProductService productService;

    public CartService(CartItemRepository cartItemRepository, UserService userService, ProductService productService) {
        this.cartItemRepository = cartItemRepository;
        this.userService = userService;
        this.productService = productService;
    }

    // Get /api/cart
    @Transactional(readOnly = true)
    public List<CartItemResponse> getMyCart(String email) {
        User user = userService.getEntityByEmail(email);
        List<CartItem> cartItems = cartItemRepository.findAllByUserId(user.getId());
        return cartItems.stream().map(CartItemResponse::from).toList();
    }

    // POST /api/cart/items - có thì cộng dồn chưa có thì tạo mới
    @Transactional
    public CartItemResponse addToCart(String email, AddToCartRequest request) {
        User user = userService.getEntityByEmail(email);
        ProductVariant variant = productService.getVariantById(request.variantId());
        CartItem item = cartItemRepository.findByUserIdAndVariantId(user.getId(), variant.getId())
                .orElseGet(() -> new CartItem(user, variant, 0));

        long total = (long) item.getQuantity() + request.quantity();
        validateStock(variant, total);
        item.addQuantity(request.quantity());
        return CartItemResponse.from(cartItemRepository.saveAndFlush(item));
    }

    // PUT /api/cart/items/{id}
    @Transactional
    public CartItemResponse updateQuantity(Long id, String email, UpdateCartItemRequest request) {
        User user = userService.getEntityByEmail(email);
        CartItem item = findOwnedOrThrow(id, user.getId());
        validateStock(item.getVariant(), request.quantity());
        item.setQuantity(request.quantity());
        return CartItemResponse.from(cartItemRepository.saveAndFlush(item));
    }

    // DELETE /api/cart/items/{id}
    @Transactional
    public void deleteItem(Long id, String email) {
        User user = userService.getEntityByEmail(email);
        CartItem item = findOwnedOrThrow(id, user.getId());
        cartItemRepository.delete(item);
    }

    // DELETE /api/cart/items?ids=1,2,3
    @Transactional
    public void deleteItems(List<Long> ids, String email) {
        if (ids == null || ids.isEmpty()) {
            throw new FieldValidationException("ids", "Danh sách id không được để trống");
        }
        User user = userService.getEntityByEmail(email);
        cartItemRepository.deleteByIdInAndUserId(ids, user.getId());
    }

    private CartItem findOwnedOrThrow(Long id, Long userId) {
        return cartItemRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm trong giỏ hàng"));
    }

    private void validateStock(ProductVariant variant, long wanted) {
        if (wanted > variant.getQuantity()) {
            throw new FieldValidationException("quantity", "Số lượng vượt quá số lượng sản phẩm trong kho");
        }
    }

    public List<CartItem> getItemsForCheckout(List<Long> ids, Long userId) {
        List<CartItem> items = cartItemRepository.findAllForCheckout(ids, userId);
        if (items.size() != ids.size()) {
            throw new NotFoundException("Một số sản phẩm trong giỏ hàng không tồn tại hoặc đã bị xóa");
        }
        return items;
    }

    /**
     * Xoá các dòng giỏ vừa được đặt hàng. Chỉ gọi được bên trong transaction đặt hàng (MANDATORY).
     *
     * Chặn việc bấm "Đặt hàng" hai lần: hai request cùng đọc thấy giỏ hàng và cùng đi tới đây.
     * Request xong trước xoá được các dòng. Request tới sau thấy các dòng đã mất, xoá được
     * ít dòng hơn số id → ném 409 → request sau bị huỷ toàn bộ (kho trả lại, không có đơn thứ hai).
     *
     * Sau câu DELETE này Hibernate xoá sạch bộ nhớ đệm (clearAutomatically) — người gọi
     * không được làm thêm thao tác DB nào sau nó.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeCheckedoutItems(List<Long> ids, Long userId) {
        int deleted = cartItemRepository.deleteByIdInAndUserId(ids, userId);
        if (deleted != ids.size()) {
            throw new ConflictException("Giỏ hàng vừa thay đổi vui lòng thử lại");
        }
    }

    // Không ai gọi trực tiếp: Spring tự gọi khi ProductService.deleteProduct phát ProductDeletedEvent,
    // ngay trong transaction của nó — xoá giỏ lỗi thì việc gỡ sản phẩm cũng bị huỷ theo.
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onProductDeleted(ProductDeletedEvent event) {
        cartItemRepository.deleteByProductId(event.productId());
    }

    // Như onProductDeleted: Spring gọi khi ProductService.updateProduct bỏ phân loại, cùng transaction với việc sửa
    // sản phẩm. Không bật clearAutomatically ở câu DELETE: nó xoá persistence context trước khi các thay đổi của
    // sản phẩm (deleted_at của phân loại, giá mới...) kịp ghi xuống DB.
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onVariantsRemoved(VariantsRemovedEvent event) {
        cartItemRepository.deleteByVariantIdIn(event.variantIds());
    }
}
