package iuh.fit.fashionwebsite.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDateTime;

@Entity
@Table(name = "special_offer_products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@SQLDelete(sql = "UPDATE special_offer_products SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class SpecialOfferProduct extends BaseEntity {

    // Khóa chính tự tăng của bản ghi liên kết khuyến mãi - sản phẩm
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Chương trình khuyến mãi được áp dụng (N-1, bắt buộc có)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "special_offer_id", nullable = false)
    private SpecialOffer specialOffer;

    // Sản phẩm được áp dụng khuyến mãi (N-1, tải LAZY)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    // Biến thể màu/size cụ thể được giảm giá (null = áp dụng cho toàn bộ biến thể của sản phẩm)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_variant_id")
    private ProductVariant productVariant;

    // Thời điểm xóa mềm liên kết này (hỗ trợ khôi phục lại nếu gán lại sản phẩm vào khuyến mãi)
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
