package iuh.fit.fashionwebsite.service.product;

import iuh.fit.fashionwebsite.dto.request.ProductCreationRequest;
import iuh.fit.fashionwebsite.dto.request.ProductUpdateRequest;
import iuh.fit.fashionwebsite.dto.request.ProductFilterRequest;
import iuh.fit.fashionwebsite.dto.response.ProductResponse;
import iuh.fit.fashionwebsite.entity.Category;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.entity.ProductImage;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.mapper.ProductMapper;
import iuh.fit.fashionwebsite.repository.CategoryRepository;
import iuh.fit.fashionwebsite.repository.ProductRepository;
import iuh.fit.fashionwebsite.service.ai.ProductCatalogCache;
import iuh.fit.fashionwebsite.service.ai.UserUnderstandingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageImpl;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
// [Khang] SẢN PHẨM - nghiệp vụ sản phẩm (FR-06, FR-07, FR-09); @Transactional ở trên áp dụng cho cả class
public class ProductServiceImpl implements ProductService {
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ProductMapper mapper;
    private final UserUnderstandingService userUnderstandingService;
    private final ProductCatalogCache productCatalogCache;
    private final ProductPricingService pricing;
    private final ProductAssetUpdateService assetUpdates;


    @Override
    // [Khang] THÊM SẢN PHẨM - tạo sản phẩm + biến thể + ảnh trong CÙNG 1 transaction
    public ProductResponse create(ProductCreationRequest request) {
        // [Khang] TRÙNG SLUG SẢN PHẨM - slug đã dùng (kể cả bản đã xóa mềm) => 409
        checkSlug(request.getSlug(), null);
        // [Khang] THÊM SẢN PHẨM - danh mục phải tồn tại và đang bật
        Category category = getActiveCategory(request.getCategoryId());
        // [Khang] MAPSTRUCT - chuyển DTO request sang entity
        Product product = mapper.toEntity(request);
        product.setCategory(category);
        product.setIsActive(request.getIsActive() == null || request.getIsActive());
        product.setAverageRating(java.math.BigDecimal.ZERO);
        product.setReviewCount(0);
        if (request.getVariants() != null) {
            // [Khang] CHỐNG TRÙNG BIẾN THỂ - HashSet lưu khóa màu:size đã gặp
            var combinations = new HashSet<String>();
            for (var input : request.getVariants()) {
                String color = input.getColor().trim();
                String size = input.getSize().trim().toUpperCase(Locale.ROOT);
                // [Khang] CHỐNG TRÙNG BIẾN THỂ - coi 2XL và XXL là một
                if (size.equals("2XL")) size = "XXL";
                // [Khang] CHỐNG TRÙNG BIẾN THỂ - add trả false nghĩa là màu/size đã có => báo lỗi
                if (!combinations.add(color.toLowerCase(Locale.ROOT) + ":" + size))
                    throw new AppException("Biến thể màu/size bị trùng");
                product.getVariants().add(ProductVariant.builder()
                        // [Khang] SINH SKU TỰ ĐỘNG - SKU- + UUID nên luôn duy nhất
                        .product(product).sku("SKU-" + UUID.randomUUID())
                        .color(color).size(size).price(input.getPrice()).stockQuantity(input.getStockQuantity())
                        .isActive(input.getIsActive() == null || input.getIsActive()).packageWeight(input.getPackageWeight()).packageLength(input.getPackageLength())
                        .packageWidth(input.getPackageWidth()).packageHeight(input.getPackageHeight()).build());
            }
        }
        if (request.getImages() != null) {
            for (int i = 0; i < request.getImages().size(); i++) {
                var input = request.getImages().get(i);
                Integer index = input.getVariantIndex();
                // [Khang] ẢNH GẮN BIẾN THỂ - variantIndex phải trỏ đúng biến thể trong request
                if (index != null && (index < 0 || index >= product.getVariants().size()))
                    throw new AppException("Ảnh tham chiếu biến thể không tồn tại");
                product.getImages().add(ProductImage.builder()
                        // [Khang] ẢNH CHÍNH - ảnh đầu tiên (i == 0) là ảnh chính
                        .product(product).imageUrl(input.getImageUrl()).displayOrder(i).isMain(i == 0)
                        .productVariant(index == null ? null : product.getVariants().get(index)).build());
            }
        }
        // [Khang] LƯU SẢN PHẨM - cascade ALL nên lưu luôn biến thể và ảnh
        Product savedProduct = productRepository.save(product);
        // build vector cho sản phẩm vừa thêm vào
        userUnderstandingService.syncProductEmbedding(savedProduct.getId());
        productCatalogCache.refreshAfterCommit();
        return mapper.toResponse(savedProduct);
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] DANH SÁCH SẢN PHẨM - quản lý thấy cả sản phẩm ẩn, khách chỉ thấy sản phẩm đang bán
    public List<ProductResponse> getAll(Long categoryId) {
        List<Product> products = isManager()
                ? (categoryId == null ? productRepository.findAll() : productRepository.findAllByCategoryId(categoryId))
                : (categoryId == null ? productRepository.findAllByIsActiveTrueAndCategoryIsActiveTrue()
                : productRepository.findAllByCategoryIdAndIsActiveTrueAndCategoryIsActiveTrue(categoryId));
        var responses = products.stream().map(mapper::toResponse).toList();
        pricing.enrich(responses);
        return responses;
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] TÌM KIẾM SẢN PHẨM (khách) - lọc không phân trang
    public List<ProductResponse> search(ProductFilterRequest filter) {
        return queryProducts(filter, Pageable.unpaged()).getContent();
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] PHÂN TRANG SẢN PHẨM - kiểm tra page >= 0, 1 <= pageSize <= 100, sai => 400
    public Page<ProductResponse> searchPage(ProductFilterRequest filter, int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new AppException(ErrorCode.INVALID_PRODUCT_FILTER);
        return queryProducts(filter, PageRequest.of(page, size));
    }

    // [Khang] BỘ LỌC SẢN PHẨM - hàm chung cho tìm kiếm, phân trang và hàng mới
    private Page<ProductResponse> queryProducts(ProductFilterRequest filter, Pageable pageable) {
        String order = ProductSpecifications.hasText(filter.getSort()) ? filter.getSort() : "newest";
        // [Khang] KIỂM TRA BỘ LỌC - id danh mục, số ngày hàng mới 1-365, giá âm, giá từ > giá đến, sort lạ => 400 INVALID_PRODUCT_FILTER
        if ((filter.getCategoryId() != null && filter.getCategoryId() < 1)
                || (filter.getNewWithinDays() != null && (filter.getNewWithinDays() < 1 || filter.getNewWithinDays() > 365))
                || (filter.getCategoryIds() != null && filter.getCategoryIds().stream().anyMatch(id -> id == null || id < 1))
                || (filter.getMinPrice() != null && filter.getMinPrice().signum() < 0)
                || (filter.getMaxPrice() != null && filter.getMaxPrice().signum() < 0)
                || (filter.getMinPrice() != null && filter.getMaxPrice() != null
                    && filter.getMinPrice().compareTo(filter.getMaxPrice()) > 0)
                || !Set.of("newest", "price-asc", "price-desc", "name").contains(order)) {
            throw new AppException(ErrorCode.INVALID_PRODUCT_FILTER);
        }
        // [Khang] LỌC THEO DANH MỤC CON - chọn danh mục cha thì lấy cả các danh mục con
        Set<Long> categoryIds = null;
        boolean manager = isManager();
        if (filter.getCategoryId() != null || (filter.getCategoryIds() != null && !filter.getCategoryIds().isEmpty())) {
            categoryIds = new HashSet<>();
            if (filter.getCategoryId() != null) categoryIds.add(filter.getCategoryId());
            if (filter.getCategoryIds() != null) categoryIds.addAll(filter.getCategoryIds());
            var categories = manager ? categoryRepository.findAll() : categoryRepository.findAllByIsActiveTrue();
            boolean added;
            // [Khang] LỌC THEO DANH MỤC CON - lặp đến khi không thêm được id con nào nữa (hỗ trợ nhiều cấp)
            do {
                added = false;
                for (Category category : categories) {
                    if (category.getParentCategory() != null && categoryIds.contains(category.getParentCategory().getId())) {
                        added |= categoryIds.add(category.getId());
                    }
                }
            } while (added);
        }
        // [Khang] SẮP XẾP SẢN PHẨM - newest / price-asc / price-desc / name
        Sort sort = switch (order) {
            case "price-asc" -> Sort.by("basePrice").ascending();
            case "price-desc" -> Sort.by("basePrice").descending();
            case "name" -> Sort.by("name").ascending();
            default -> Sort.by("createdAt").descending();
        };
        // [Khang] SẮP XẾP ỔN ĐỊNH - thêm id làm khóa phụ để chuyển trang không lặp/mất sản phẩm
        sort = sort.and(Sort.by("id").descending());
        // [Khang] BỘ LỌC SẢN PHẨM - ghép điều kiện động bằng JPA Specification
        var spec = ProductSpecifications.matching(filter, categoryIds, manager);
        if (pageable.isUnpaged()) {
            var responses = productRepository.findAll(spec, sort).stream().map(mapper::toResponse).toList();
            pricing.enrich(responses);
            return new PageImpl<>(responses);
        }
        // [Khang] PHÂN TRANG TRONG DATABASE - PageRequest => LIMIT/OFFSET + COUNT
        var result = productRepository.findAll(spec, PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(), sort)).map(mapper::toResponse);
        // [Khang] GIÁ ƯU ĐÃI - gắn bestOffer/discountedPrice cho cả trang bằng 1 lần truy vấn ưu đãi
        pricing.enrich(result.getContent());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] HÀNG MỚI VỀ - đặt newWithinDays = days rồi dùng chung bộ lọc
    public List<ProductResponse> getNew(ProductFilterRequest filter, int days) {
        filter.setNewWithinDays(days);
        return search(filter);
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] CHI TIẾT SẢN PHẨM - khách xem sản phẩm/danh mục đang ẩn => 404 (coi như không tồn tại)
    public ProductResponse getById(Long id) {
        Product product = getProduct(id);
        if (!isManager() && (!Boolean.TRUE.equals(product.getIsActive())
                || product.getCategory() == null || !Boolean.TRUE.equals(product.getCategory().getIsActive()))) {
            throw new AppException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        var response = mapper.toResponse(product);
        pricing.enrich(List.of(response));
        return response;
    }

    @Override
    // [Khang] SỬA SẢN PHẨM - sửa thông tin, biến thể, ảnh trong cùng transaction
    public ProductResponse update(Long id, ProductUpdateRequest request) {
        Product product = getProduct(id);
        checkSlug(request.getSlug(), id);
        if (request.getCategoryId() != null) {
            product.setCategory(getActiveCategory(request.getCategoryId()));
        }
        // [Khang] SỬA BIẾN THỂ VÀ ẢNH - xem ProductAssetUpdateService (có khóa tồn kho)
        assetUpdates.apply(product, request);
        mapper.update(product, request);
        Product savedProduct = productRepository.save(product);
        // build lại vector cho sản phẩm vừa cập nhật
        userUnderstandingService.syncProductEmbedding(savedProduct.getId());
        productCatalogCache.refreshAfterCommit();
        return mapper.toResponse(savedProduct);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<String, List<String>> getOptions() { return assetUpdates.options(); }

    @Override
    // [Khang] XÓA MỀM SẢN PHẨM - không xóa bản ghi, chỉ đặt deletedAt và tắt isActive để giữ đơn hàng cũ
    public void delete(Long id) {
        Product product = getProduct(id);
        product.setDeletedAt(LocalDateTime.now());
        product.setIsActive(false);
        productRepository.save(product);
        productCatalogCache.refreshAfterCommit();
    }

    // [Khang] TÌM SẢN PHẨM - không có => 404 PRODUCT_NOT_FOUND
    private Product getProduct(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));
    }

    // [Khang] DANH MỤC ĐANG BẬT - không có => 404, đang tắt => 400 CATEGORY_INACTIVE
    private Category getActiveCategory(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND));
        if (!Boolean.TRUE.equals(category.getIsActive())) {
            throw new AppException(ErrorCode.CATEGORY_INACTIVE);
        }
        return category;
    }

    // [Khang] TRÙNG SLUG SẢN PHẨM - dùng native query đếm cả bản đã xóa mềm (vì cột slug unique) => 409
    private void checkSlug(String slug, Long id) {
        if (slug != null && (id == null ? productRepository.countAllBySlugIncludingDeleted(slug) > 0
                : productRepository.countAllBySlugAndIdNotIncludingDeleted(slug, id) > 0)) {
            throw new AppException(ErrorCode.PRODUCT_SLUG_DUPLICATE);
        }
    }

    // [Khang] KIỂM TRA ADMIN/STAFF - đọc quyền ROLE_ADMIN/ROLE_STAFF từ SecurityContext
    private boolean isManager() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN") || a.getAuthority().equals("ROLE_STAFF"));
    }
}
