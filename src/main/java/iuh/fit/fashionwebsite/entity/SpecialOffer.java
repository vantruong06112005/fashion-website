package iuh.fit.fashionwebsite.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "special_offers")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = {"products"})
@SQLDelete(sql = "UPDATE special_offers SET deleted_at = CURRENT_TIMESTAMP, is_active = false WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class SpecialOffer extends BaseEntity {

    // Khóa chính tự tăng của chương trình khuyến mãi
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Tên/tiêu đề chương trình khuyến mãi hiển thị cho người dùng
    @Column(name = "title", length = 200, nullable = false)
    private String title;

    // Phần trăm giảm giá (1-100%), để null nếu giảm theo số tiền cố định
    @Column(name = "discount_percent")
    private Integer discountPercent;

    // Số tiền giảm cố định (VNĐ), để null nếu giảm theo phần trăm
    @Column(name = "discount_amount")
    private BigDecimal discountAmount;

    // Loại khuyến mãi: PRODUCT (giảm trực tiếp trên sản phẩm) hoặc ORDER (giảm trên tổng hóa đơn)
    @Column(name = "offer_type", length = 50, nullable = false)
    private String offerType;

    // Giá trị đơn hàng tối thiểu để được áp dụng khuyến mãi (nếu có)
    @Column(name = "min_order_amount")
    private BigDecimal minOrderAmount;

    // Mức giảm tối đa (VNĐ) khi giảm theo phần trăm
    @Column(name = "max_discount_amount")
    private BigDecimal maxDiscountAmount;

    // Thời điểm bắt đầu có hiệu lực của khuyến mãi
    @Column(name = "start_date", nullable = false)
    private LocalDateTime startDate;

    // Thời điểm kết thúc hiệu lực của khuyến mãi
    @Column(name = "end_date", nullable = false)
    private LocalDateTime endDate;

    // Cờ bật/tắt khuyến mãi (false = tạm ngưng, khách hàng không xem/dùng được)
    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    // Thời điểm xóa mềm (null = chưa xóa, dùng cùng @SQLDelete và @SQLRestriction)
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    // Danh sách sản phẩm/biến thể được gán vào chương trình khuyến mãi (1-N, tải LAZY)
    @JsonIgnore
    @OneToMany(mappedBy = "specialOffer", fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    @Builder.Default
    private List<SpecialOfferProduct> products = new ArrayList<>();
}
