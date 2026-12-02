package iuh.fit.fashionwebsite.service.product;

import iuh.fit.fashionwebsite.dto.request.ProductFilterRequest;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.time.LocalDateTime;

final class ProductSpecifications {
    private ProductSpecifications() {}

    // [Khang] BỘ LỌC SẢN PHẨM (Specification) - mỗi điều kiện là 1 Predicate, cuối cùng nối bằng AND
    static Specification<Product> matching(ProductFilterRequest filter, Set<Long> categoryIds, boolean manager) {
        LocalDateTime now = LocalDateTime.now();
        return (root, query, cb) -> {
            var conditions = new ArrayList<Predicate>();
            // [Khang] LỌC CHO KHÁCH - chỉ sản phẩm và danh mục đang bật
            if (!manager || filter.getNewWithinDays() != null) {
                conditions.add(cb.isTrue(root.get("isActive")));
                conditions.add(cb.isTrue(root.get("category").get("isActive")));
            }
            // [Khang] HÀNG MỚI VỀ - createdAt trong [bây giờ - số ngày, bây giờ]
            if (filter.getNewWithinDays() != null) {
                conditions.add(cb.greaterThanOrEqualTo(root.get("createdAt"), now.minusDays(filter.getNewWithinDays())));
                conditions.add(cb.lessThanOrEqualTo(root.get("createdAt"), now));
            }
            // [Khang] LỌC TRẠNG THÁI (quản lý) - đang bán / đang ẩn
            if (manager && filter.getIsActive() != null) conditions.add(cb.equal(root.get("isActive"), filter.getIsActive()));
            // [Khang] LỌC CÒN HÀNG - EXISTS biến thể đang bật có tồn > 0
            if (filter.getInStock() != null) {
                var stocks = query.subquery(Long.class);
                var v = stocks.from(ProductVariant.class);
                stocks.select(v.get("id")).where(cb.equal(v.get("product"), root),
                        cb.isTrue(v.get("isActive")), cb.gt(v.get("stockQuantity"), 0));
                conditions.add(filter.getInStock() ? cb.exists(stocks) : cb.not(cb.exists(stocks)));
            }
            // [Khang] LỌC THEO DANH MỤC - category.id IN (danh mục + các danh mục con)
            if (categoryIds != null) conditions.add(root.get("category").get("id").in(categoryIds));
            // [Khang] TÌM THEO TỪ KHÓA - LIKE trên tên hoặc slug, không phân biệt hoa thường
            if (hasText(filter.getKeyword())) {
                String keyword = filter.getKeyword().trim().toLowerCase(Locale.ROOT)
                        // [Khang] ESCAPE KÝ TỰ % _ - người dùng gõ % không bị hiểu là ký tự đại diện của LIKE
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
                conditions.add(cb.or(cb.like(cb.lower(root.get("name")), "%" + keyword + "%", '\\'),
                        cb.like(cb.lower(root.get("slug")), "%" + keyword + "%", '\\')));
            }
            // Catalog cards display basePrice, so price filtering uses the same value.
            // [Khang] LỌC THEO GIÁ - so với basePrice (giá hiển thị trên thẻ), gồm hai đầu
            if (filter.getMinPrice() != null) conditions.add(cb.ge(root.get("basePrice"), filter.getMinPrice()));
            if (filter.getMaxPrice() != null) conditions.add(cb.le(root.get("basePrice"), filter.getMaxPrice()));
            // [Khang] LỌC MÀU VÀ SIZE - dùng subquery EXISTS để màu và size khớp CÙNG MỘT biến thể
            if (hasText(filter.getSize()) || hasText(filter.getColor())) {
                var subquery = query.subquery(Long.class);
                var variant = subquery.from(ProductVariant.class);
                var variantConditions = new ArrayList<Predicate>();
                variantConditions.add(cb.equal(variant.get("product"), root));
                variantConditions.add(cb.isTrue(variant.get("isActive")));
                // [Khang] LỌC MÀU/SIZE CHO KHÁCH - chỉ tính biến thể còn hàng; quản lý thấy cả biến thể hết hàng
                if (!manager || Boolean.TRUE.equals(filter.getInStock()))
                    variantConditions.add(cb.gt(variant.get("stockQuantity"), 0));
                if (hasText(filter.getSize())) {
                    String size = filter.getSize().trim().toUpperCase(Locale.ROOT);
                    // [Khang] SIZE XXL = 2XL khi lọc
                    if (size.equals("XXL") || size.equals("2XL")) {
                        variantConditions.add(cb.upper(cb.trim(variant.get("size"))).in("XXL", "2XL"));
                    } else variantConditions.add(cb.equal(cb.upper(cb.trim(variant.get("size"))), size));
                }
                if (hasText(filter.getColor())) variantConditions.add(cb.equal(
                        cb.lower(cb.trim(variant.get("color"))), filter.getColor().trim().toLowerCase(Locale.ROOT)));
                subquery.select(variant.get("id")).where(variantConditions.toArray(Predicate[]::new));
                // [Khang] LỌC MÀU VÀ SIZE - thêm điều kiện EXISTS vào câu truy vấn
                conditions.add(cb.exists(subquery));
            }
            return cb.and(conditions.toArray(Predicate[]::new));
        };
    }

    static boolean hasText(String value) { return value != null && !value.isBlank(); }
}
