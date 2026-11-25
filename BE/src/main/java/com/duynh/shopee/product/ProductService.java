package com.duynh.shopee.product;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.duynh.shopee.category.Category;
import com.duynh.shopee.category.CategoryService;
import com.duynh.shopee.common.PagedResponse;
import com.duynh.shopee.exception.ConflictException;
import com.duynh.shopee.exception.FieldValidationException;
import com.duynh.shopee.exception.NotFoundException;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductVariantRepository variantRepository;
    private final CategoryService categoryService;

    private final ApplicationEventPublisher eventPublisher;

    public ProductService(ProductRepository productRepository, ProductVariantRepository variantRepository,
            CategoryService categoryService, ApplicationEventPublisher eventPublisher) {
        this.productRepository = productRepository;
        this.variantRepository = variantRepository;
        this.categoryService = categoryService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public PagedResponse<ProductSummaryResponse> getProducts(ProductQuery q) {
        q.validate();
        Sort.Direction direction = Sort.Direction.fromString(q.order());
        Sort sort = Sort.by(direction, q.sortBy());
        Pageable pageable = PageRequest.of(q.page() - 1, q.limit(), sort);
        Page<Product> page = productRepository.findAll(ProductSpecifications.withFilter(q), pageable);
        Page<ProductSummaryResponse> pageResponse = page.map(ProductSummaryResponse::from);
        return PagedResponse.from(pageResponse);
    }

    @Transactional
    public ProductResponse getProductById(Long id) {
        productRepository.increaseView(id);
        return ProductResponse.from(getEntityById(id));
    }

    @Transactional
    public ProductResponse createProduct(ProductRequest request) {
        validateVariantNames(request.variants());
        Category category = categoryService.getEntityById(request.categoryId());

        Product product = new Product(request.name(), request.description(), category);
        product.setImage(request.image());
        product.replaceImages(request.images());
        for (int i = 0; i < request.variants().size(); i++) {
            ProductVariant variant = new ProductVariant();
            applyVariant(variant, request.variants().get(i), i);
            product.addVariant(variant); // cascade = ALL: lưu sản phẩm là lưu luôn các phân loại
        }
        product.refreshPriceFromVariants();

        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional
    public ProductResponse updateProduct(Long id, ProductRequest request) {
        validateVariantNames(request.variants());
        Product product = getEntityById(id);
        Category category = categoryService.getEntityById(request.categoryId());

        product.setName(request.name());
        product.setDescription(request.description());
        product.setImage(request.image());
        product.setCategory(category);
        product.replaceImages(request.images());
        updateVariants(product, request.variants());
        product.refreshPriceFromVariants();

        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    /**
     * PUT ghép phân loại theo id (§5.5). Mới làm nhánh "có id → sửa".
     * shortcut: thêm phân loại mới, bỏ phân loại, dựng lại phân loại đã gỡ đang trả 422 — làm ở bước T5 của 2.2.
     */
    private void updateVariants(Product product, List<VariantRequest> requests) {
        Map<Long, ProductVariant> live = product.getVariants().stream()
                .collect(Collectors.toMap(ProductVariant::getId, Function.identity()));
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < requests.size(); i++) {
            VariantRequest request = requests.get(i);
            String key = "variants[%d].id".formatted(i);
            if (request.id() == null) {
                throw new FieldValidationException(key, "Chưa hỗ trợ thêm phân loại mới khi sửa sản phẩm");
            }
            ProductVariant variant = live.get(request.id());
            // Id của phân loại khác sản phẩm, đã gỡ, hay không tồn tại đều không có trong `live` — cùng một lỗi.
            if (variant == null || !seen.add(request.id())) {
                throw new FieldValidationException(key, "Phân loại không thuộc sản phẩm này");
            }
            applyVariant(variant, request, i);
        }
        if (seen.size() != live.size()) {
            throw new FieldValidationException("variants", "Chưa hỗ trợ bỏ phân loại khi sửa sản phẩm");
        }
        // @OrderBy chỉ sắp lúc nạp từ DB; list trong bộ nhớ vẫn theo thứ tự cũ, response dựng từ nó thì sai thứ tự.
        product.getVariants().sort(Comparator.comparingInt(ProductVariant::getSortOrder));
    }

    private static void applyVariant(ProductVariant variant, VariantRequest request, int sortOrder) {
        variant.setName(request.trimmedName());
        variant.setPrice(request.price());
        variant.setPriceBeforeDiscount(request.priceBeforeDiscount());
        variant.setQuantity(request.quantity());
        variant.setImage(request.image());
        variant.setSortOrder(sortOrder);
    }

    /**
     * Rule giữa các phần tử (bảng ở API_SPEC §9): tên '' chỉ khi có đúng một phân loại, và không trùng tên (không
     * phân biệt hoa thường). DB cũng chặn trùng bằng uq_variant_product_name, nhưng ở đó lỗi thành 409 "thử lại"
     * — sai dữ liệu thì phải là 422 chỉ đúng phần tử.
     * shortcut: collation của DB (utf8mb4_0900_ai_ci) còn coi "Xanh lá" trùng "Xanh la"; ở đây không bắt được ca
     * đó nên nó ra 409. Bắt nếu admin thật sự gặp.
     */
    private static void validateVariantNames(List<VariantRequest> variants) {
        Map<String, String> errors = new HashMap<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < variants.size(); i++) {
            String name = variants.get(i).trimmedName();
            String key = "variants[%d].name".formatted(i);
            if (name.isEmpty() && variants.size() > 1) {
                errors.put(key, "Sản phẩm có nhiều phân loại thì phân loại nào cũng phải có tên");
            } else if (!names.add(name.toLowerCase(Locale.ROOT))) {
                errors.put(key, "Tên phân loại bị trùng");
            }
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
    }

    /**
     * Admin gỡ sản phẩm: chỉ đánh dấu deleted_at (xoá mềm, đơn hàng cũ vẫn giữ
     * snapshot),
     * rồi báo cho các module khác biết để tự dọn phần của mình (hiện có: giỏ hàng).
     */
    @Transactional
    public void deleteProduct(Long id) {
        Product product = getEntityById(id);
        product.setDeletedAt(Instant.now());
        eventPublisher.publishEvent(new ProductDeletedEvent(id));
    }

    public Product getEntityById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm id: " + id));
    }

    /** Phân loại còn bán, kèm sản phẩm còn bán và danh mục của nó. Một trong hai đã gỡ → 404. */
    public ProductVariant getVariantById(Long variantId) {
        return variantRepository.findWithProductById(variantId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy phân loại id: " + variantId));
    }

    /**
     * Trừ kho của phân loại, cộng số đã bán của sản phẩm — hai câu UPDATE trong transaction đặt hàng.
     * Mỗi câu trả 0 dòng đều phải là lỗi: phân loại không đủ hàng hay vừa bị gỡ, hoặc sản phẩm vừa bị gỡ.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void decreaseStock(ProductVariant variant, int quantity) {
        if (variantRepository.decreaseStock(variant.getId(), quantity) == 0) {
            throw new ConflictException("Sản phẩm %s không đủ số lượng".formatted(variant.displayName()));
        }
        if (productRepository.increaseSold(variant.getProduct().getId(), quantity) == 0) {
            throw new ConflictException("Sản phẩm %s vừa ngừng bán".formatted(variant.displayName()));
        }
    }

    /**
     * Trả lại kho khi huỷ đơn. Phân loại hay sản phẩm đã gỡ thì câu UPDATE sửa 0 dòng — bỏ qua, không phải lỗi:
     * huỷ đơn vẫn phải được dù hàng đã ngừng bán.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void increaseStock(Long variantId, Long productId, int quantity) {
        variantRepository.increaseStock(variantId, quantity);
        productRepository.decreaseSold(productId, quantity);
    }
}
