package iuh.fit.fashionwebsite.service.category;

import iuh.fit.fashionwebsite.dto.request.CategoryCreationRequest;
import iuh.fit.fashionwebsite.dto.request.CategoryUpdateRequest;
import iuh.fit.fashionwebsite.dto.response.CategoryResponse;
import iuh.fit.fashionwebsite.entity.Category;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.mapper.CategoryMapper;
import iuh.fit.fashionwebsite.repository.CategoryRepository;
import iuh.fit.fashionwebsite.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional
// [Khang] DANH MỤC - nghiệp vụ danh mục cha/con (FR-08)
public class CategoryServiceImpl implements CategoryService {
    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final CategoryMapper mapper;

    @Override
    // [Khang] THÊM DANH MỤC - kiểm trùng slug, gán danh mục cha nếu có
    public CategoryResponse create(CategoryCreationRequest request) {
        checkSlug(request.getSlug(), null);
        Category category = mapper.toEntity(request);
        // [Khang] THÊM DANH MỤC - không gửi isActive thì mặc định đang bật
        category.setIsActive(request.getIsActive() == null || request.getIsActive());
        if (request.getParentId() != null) {
            category.setParentCategory(getCategory(request.getParentId()));
        }
        return mapper.toResponse(categoryRepository.save(category));
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] DANH SÁCH DANH MỤC - quản lý thấy cả danh mục ẩn, khách chỉ thấy danh mục đang bật
    public List<CategoryResponse> getAll() {
        List<Category> categories = isManager() ? categoryRepository.findAll()
                : categoryRepository.findAllByIsActiveTrue();
        return categories.stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    // [Khang] CHI TIẾT DANH MỤC - khách xem danh mục ẩn => 404
    public CategoryResponse getById(Long id) {
        Category category = getCategory(id);
        if (!isManager() && !Boolean.TRUE.equals(category.getIsActive())) {
            throw new AppException(ErrorCode.CATEGORY_NOT_FOUND);
        }
        return mapper.toResponse(category);
    }

    @Override
    // [Khang] SỬA DANH MỤC - đổi tên, slug, danh mục cha
    public CategoryResponse update(Long id, CategoryUpdateRequest request) {
        Category category = getCategory(id);
        checkSlug(request.getSlug(), id);
        if (request.getParentId() != null) {
            Category parent = getCategory(request.getParentId());
            // [Khang] CHỐNG VÒNG LẶP DANH MỤC CHA - đi ngược lên cha, gặp chính nó => 400 CATEGORY_PARENT_INVALID
            for (Category current = parent; current != null; current = current.getParentCategory()) {
                if (current.getId().equals(id)) {
                    throw new AppException(ErrorCode.CATEGORY_PARENT_INVALID);
                }
            }
            category.setParentCategory(parent);
        }
        mapper.update(category, request);
        return mapper.toResponse(categoryRepository.save(category));
    }

    @Override
    // [Khang] XÓA DANH MỤC - xóa mềm
    public void delete(Long id) {
        Category category = getCategory(id);
        // [Khang] CHẶN XÓA DANH MỤC - còn danh mục con hoặc sản phẩm (kể cả đã xóa) => 409 CATEGORY_HAS_CHILDREN_OR_PRODUCTS
        if (categoryRepository.existsByParentCategoryId(id)
                || productRepository.countAllByCategoryIdIncludingDeleted(id) > 0) {
            throw new AppException(ErrorCode.CATEGORY_HAS_CHILDREN_OR_PRODUCTS);
        }
        // [Khang] XÓA MỀM DANH MỤC - đặt deletedAt và tắt isActive, không DELETE bản ghi
        category.setDeletedAt(LocalDateTime.now());
        category.setIsActive(false);
        categoryRepository.save(category);
    }

    // [Khang] TÌM DANH MỤC - không có => 404 CATEGORY_NOT_FOUND
    private Category getCategory(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND));
    }

    // [Khang] TRÙNG SLUG DANH MỤC - đếm cả bản đã xóa mềm => 409 CATEGORY_SLUG_DUPLICATE
    private void checkSlug(String slug, Long id) {
        if (slug != null && (id == null ? categoryRepository.countAllBySlugIncludingDeleted(slug) > 0
                : categoryRepository.countAllBySlugAndIdNotIncludingDeleted(slug, id) > 0)) {
            throw new AppException(ErrorCode.CATEGORY_SLUG_DUPLICATE);
        }
    }

    private boolean isManager() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN") || a.getAuthority().equals("ROLE_STAFF"));
    }
}
