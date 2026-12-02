package iuh.fit.fashionwebsite.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import iuh.fit.fashionwebsite.enums.ReviewReportReason;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "product_reviews")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = {"images"})
@SQLDelete(sql = "UPDATE product_reviews SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class ProductReview extends BaseEntity {

    // Khóa chính tự tăng của bài đánh giá
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Khách hàng viết đánh giá (N-1, tải LAZY)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // Sản phẩm được đánh giá (N-1, tải LAZY)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    // Dòng sản phẩm trong đơn hàng đã mua để xác minh Verified Purchase (1 OrderItem chỉ review 1 lần)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_item_id")
    private OrderItem orderItem;

    // Số sao đánh giá (từ 1 đến 5)
    @Column(name = "rating", nullable = false)
    private Integer rating;

    // Nội dung nhận xét chi tiết của khách hàng
    @Column(name = "comment", columnDefinition = "TEXT")
    private String comment;

    // Chiều cao người mặc (cm) để người mua sau tham khảo chọn size
    @Column(name = "user_height")
    private Integer userHeight;

    // Cân nặng người mặc (kg) để người mua sau tham khảo chọn size
    @Column(name = "user_weight")
    private Integer userWeight;

    // Điểm đánh giá độ vừa vặn của trang phục (từ 1 đến 5)
    @Column(name = "fit_rating")
    private Integer fitRating;

    // Số lần đánh giá này bị người dùng khác báo cáo vi phạm (mặc định 0)
    @Builder.Default
    @Column(name = "report_count", nullable = false, columnDefinition = "int not null default 0")
    private Integer reportCount = 0;

    // Lý do báo cáo vi phạm gần nhất (enum lưu dạng chuỗi)
    @Enumerated(EnumType.STRING)
    @Column(name = "report_reason", length = 30)
    private ReviewReportReason reportReason;

    // Ghi chú chi tiết của người báo cáo (bắt buộc khi lý do là OTHER)
    @Column(name = "report_note", length = 500)
    private String reportNote;

    // Thời điểm bị báo cáo gần nhất
    @Column(name = "reported_at")
    private LocalDateTime reportedAt;

    // Cờ ẩn đánh giá khỏi trang sản phẩm do vi phạm (cột is_hidden trong DB, mặc định false)
    @Builder.Default
    @Column(name = "is_hidden", nullable = false, columnDefinition = "boolean not null default false")
    private boolean hidden = false;

    // ID của Admin/Staff đã xử lý báo cáo đánh giá này
    @Column(name = "handled_by")
    private Long handledBy;

    // Ghi chú lý do xử lý của Admin/Staff (khi ẩn, khôi phục hoặc xóa)
    @Column(name = "handle_note", length = 500)
    private String handleNote;

    // Thời điểm xóa mềm (null = chưa xóa, dùng cùng @SQLDelete và @SQLRestriction)
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    // Ảnh luôn trả về theo thứ tự hiển thị; BatchSize gom truy vấn ảnh của nhiều đánh giá trong 1 trang
    // thành vài câu IN (...) thay vì mỗi đánh giá một câu (tránh N+1 khi danh sách đánh giá nhúng ảnh)
    @JsonIgnore
    @OneToMany(mappedBy = "productReview", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder ASC, id ASC")
    @BatchSize(size = 50)
    @Builder.Default
    private List<ProductReviewImage> images = new ArrayList<>();
}
