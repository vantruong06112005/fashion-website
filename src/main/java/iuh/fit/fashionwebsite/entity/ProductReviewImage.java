package iuh.fit.fashionwebsite.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "product_review_images")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductReviewImage extends BaseEntity {

    // Khóa chính tự tăng của ảnh đánh giá
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Bài đánh giá sở hữu ảnh này (N-1, tải LAZY)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_review_id", nullable = false)
    private ProductReview productReview;

    // Đường dẫn URL ảnh (Cloudinary hoặc Data URL base64 dự phòng)
    @Column(name = "image_url", columnDefinition = "TEXT", nullable = false)
    private String imageUrl;

    // Loại media đính kèm (mặc định là IMAGE)
    @Column(name = "media_type", length = 20)
    private String mediaType;

    // Thứ tự hiển thị của ảnh trong bài đánh giá (sắp xếp tăng dần)
    @Column(name = "display_order")
    private Integer displayOrder;
}
