package com.duynh.shopee.product;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
import com.duynh.shopee.storage.ImageStorageService;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductVariantRepository variantRepository;
    private final CategoryService categoryService;
    private final ImageStorageService imageStorage;

    private final ApplicationEventPublisher eventPublisher;

    public ProductService(ProductRepository productRepository, ProductVariantRepository variantRepository,
            CategoryService categoryService, ImageStorageService imageStorage, ApplicationEventPublisher eventPublisher) {
        this.productRepository = productRepository;
        this.variantRepository = variantRepository;
        this.categoryService = categoryService;
        this.imageStorage = imageStorage;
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
        Set<String> pendingImages = verifyNewImages(product, request);
        product.setImage(request.image());
        product.replaceImages(request.images());
        for (int i = 0; i < request.variants().size(); i++) {
            ProductVariant variant = new ProductVariant();
            applyVariant(variant, request.variants().get(i), i);
            product.addVariant(variant); // cascade = ALL: lưu sản phẩm là lưu luôn các phân loại
        }
        product.refreshPriceFromVariants();

        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        imageStorage.markAttached(pendingImages);
        return response;
    }

    @Transactional
    public ProductResponse updateProduct(Long id, ProductRequest request) {
        validateVariantNames(request.variants());
        Product product = getEntityById(id);
        Category category = categoryService.getEntityById(request.categoryId());
        Set<String> pendingImages = verifyNewImages(product, request);

        product.setName(request.name());
        product.setDescription(request.description());
        product.setImage(request.image());
        product.setCategory(category);
        product.replaceImages(request.images());
        updateVariants(product, request.variants());
        product.refreshPriceFromVariants();

        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        imageStorage.markAttached(pendingImages);
        return response;
    }

    private Set<String> verifyNewImages(Product product, ProductRequest request) {
        Set<String> knownImages = new HashSet<>();
        knownImages.add(product.getImage());
        product.getImages().forEach(image -> knownImages.add(image.getUrl()));
        product.getVariants().forEach(variant -> knownImages.add(variant.getImage()));

        Set<String> pendingImages = new LinkedHashSet<>();
        verifyNewImage(request.image(), "image", knownImages, pendingImages);
        if (request.images() != null) {
            for (int i = 0; i < request.images().size(); i++) {
                verifyNewImage(request.images().get(i), "images[%d]".formatted(i), knownImages, pendingImages);
            }
        }
        for (int i = 0; i < request.variants().size(); i++) {
            verifyNewImage(request.variants().get(i).image(), "variants[%d].image".formatted(i), knownImages, pendingImages);
        }
        return pendingImages;
    }

    private void verifyNewImage(String url, String field, Set<String> knownImages, Set<String> pendingImages) {
        if (url != null && knownImages.add(url) && imageStorage.verify(url, field)) {
            pendingImages.add(url);
        }
    }

    /**
     * PUT thay toàn bộ phân loại, ghép theo id (API_SPEC §5.5):
     * - phần tử có id → sửa phân loại đó;
     * - phần tử không có id → dựng lại phân loại đã gỡ cùng tên nếu có, không thì thêm mới;
     * - phân loại còn sống mà không có mặt trong mảng → gỡ (xoá mềm), giỏ hàng trỏ tới nó bị dọn.
     *
     * Ghi làm hai nhịp, vì MySQL kiểm UNIQUE(product_id, name) ngay ở từng câu UPDATE/INSERT chứ không đợi cuối
     * transaction. Ví dụ đổi chéo "Đỏ"↔"Xanh": câu UPDATE đầu tiên đổi "Đỏ" thành "Xanh" trong khi dòng kia vẫn tên
     * "Xanh" → trùng → 409. Nên:
     * 1. Nhường tên: dòng sắp đổi tên, và dòng không còn dùng nữa mà đang giữ một tên sắp được dùng, đổi sang tên tạm
     *    (không trùng được vì chứa id) rồi flush xuống DB.
     * 2. Ghi giá trị thật.
     */
    private void updateVariants(Product product, List<VariantRequest> requests) {
        Map<Long, ProductVariant> live = product.getVariants().stream()
                .collect(Collectors.toMap(ProductVariant::getId, Function.identity()));
        // Dòng đã gỡ chỉ đọc được bằng native SQL: @SQLRestriction giấu chúng khỏi mọi câu JPQL.
        Map<String, ProductVariant> deletedByName = variantRepository.findDeletedByProductId(product.getId()).stream()
                .collect(Collectors.toMap(v -> nameKey(v.getName()), Function.identity()));

        // Mỗi phần tử ứng với dòng nào; null = thêm dòng mới.
        List<ProductVariant> targets = new ArrayList<>();
        Set<Long> kept = new HashSet<>();
        for (int i = 0; i < requests.size(); i++) {
            VariantRequest request = requests.get(i);
            if (request.id() == null) {
                targets.add(deletedByName.remove(nameKey(request.trimmedName())));
                continue;
            }
            ProductVariant variant = live.get(request.id());
            // Id của phân loại khác sản phẩm, đã gỡ, hay không tồn tại đều không có trong `live` — cùng một lỗi.
            if (variant == null || !kept.add(request.id())) {
                throw new FieldValidationException("variants[%d].id".formatted(i), "Phân loại không thuộc sản phẩm này");
            }
            targets.add(variant);
        }
        List<ProductVariant> removed = live.values().stream().filter(v -> !kept.contains(v.getId())).toList();

        // Nhịp 1: nhường tên.
        Set<String> finalNames = requests.stream().map(r -> nameKey(r.trimmedName())).collect(Collectors.toSet());
        boolean renamed = false;
        for (int i = 0; i < requests.size(); i++) {
            ProductVariant target = targets.get(i);
            if (target != null && !target.getName().equals(requests.get(i).trimmedName())) {
                target.setName(temporaryName(target));
                renamed = true;
            }
        }
        for (ProductVariant unused : concat(removed, deletedByName.values())) {
            if (finalNames.contains(nameKey(unused.getName()))) {
                // Dòng đã gỡ bị đổi sang tên tạm thì về sau không còn được dựng lại theo tên nữa — chấp nhận được:
                // đơn cũ hiện tên phân loại từ cột snapshot variant_name, không đọc từ dòng này.
                unused.setName(temporaryName(unused));
                renamed = true;
            }
        }
        if (renamed) {
            productRepository.flush();
        }

        // Nhịp 2: ghi giá trị thật.
        Instant now = Instant.now();
        for (ProductVariant variant : removed) {
            variant.setDeletedAt(now);
            product.getVariants().remove(variant); // response không được có nó; dòng vẫn còn dưới DB
        }
        for (int i = 0; i < requests.size(); i++) {
            ProductVariant target = targets.get(i);
            if (target == null) {
                target = new ProductVariant();
                product.addVariant(target);
            } else if (target.getDeletedAt() != null) {
                target.setDeletedAt(null); // dựng lại: giữ id cũ, ghi giá và kho mới ở applyVariant
                product.addVariant(target);
            }
            applyVariant(target, requests.get(i), i);
        }
        // @OrderBy chỉ sắp lúc nạp từ DB; list trong bộ nhớ vẫn theo thứ tự cũ, response dựng từ nó thì sai thứ tự.
        product.getVariants().sort(Comparator.comparingInt(ProductVariant::getSortOrder));

        if (!removed.isEmpty()) {
            eventPublisher.publishEvent(new VariantsRemovedEvent(removed.stream().map(ProductVariant::getId).toList()));
        }
    }

    private static String nameKey(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Tên tạm: kí tự điều khiển U+0001 (không gõ được từ bàn phím) + id của chính dòng, nên không trùng tên nào. */
    private static String temporaryName(ProductVariant variant) {
        return "\u0001" + variant.getId();
    }

    private static List<ProductVariant> concat(List<ProductVariant> a, Collection<ProductVariant> b) {
        List<ProductVariant> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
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
