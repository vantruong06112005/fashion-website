package iuh.fit.fashionwebsite.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import iuh.fit.fashionwebsite.dto.ProductSizeRange;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = {"variants", "images", "reviews"})
// [Khang] XÓA MỀM SẢN PHẨM - lệnh delete của JPA được đổi thành UPDATE deleted_at
@SQLDelete(sql = "UPDATE products SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
// [Khang] XÓA MỀM SẢN PHẨM - mọi truy vấn JPA tự bỏ qua sản phẩm đã xóa
@SQLRestriction("deleted_at IS NULL")
// [Khang] ENTITY SẢN PHẨM - bảng products; BaseEntity có createdAt/updatedAt
public class Product extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    // [Khang] SLUG SẢN PHẨM - unique trong database
    @Column(name = "slug", unique = true, length = 200)
    private String slug;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "size_guide")
    private List<ProductSizeRange> sizeGuide;

    @Column(name = "base_price", nullable = false)
    private BigDecimal basePrice;

    @Column(name = "average_rating", precision = 2, scale = 1)
    private BigDecimal averageRating;

    @Column(name = "review_count", columnDefinition = "int default 0")
    private Integer reviewCount;

    @Column(name = "is_active", columnDefinition = "boolean default true")
    private Boolean isActive;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    // [Khang] QUAN HỆ SẢN PHẨM - DANH MỤC: nhiều sản phẩm thuộc 1 danh mục, EAGER vì gần như luôn cần tên danh mục
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "category_id")
    private Category category;

    @JsonIgnore
    // [Khang] QUAN HỆ SẢN PHẨM - BIẾN THỂ: LAZY vì danh sách dài; cascade ALL để lưu sản phẩm là lưu luôn biến thể
    @OneToMany(mappedBy = "product", fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    @Builder.Default
    private List<ProductVariant> variants = new ArrayList<>();

    @JsonIgnore
    // [Khang] QUAN HỆ SẢN PHẨM - ẢNH: orphanRemoval = true, bỏ ảnh khỏi list là xóa ảnh
    @OneToMany(mappedBy = "product", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("isMain DESC, displayOrder ASC")
    @Builder.Default
    private List<ProductImage> images = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "product", fetch = FetchType.LAZY)
    @Builder.Default
    private List<ProductReview> reviews = new ArrayList<>();
}
