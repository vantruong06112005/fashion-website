package iuh.fit.fashionwebsite.dto.response.review;

import iuh.fit.fashionwebsite.enums.ReviewReportReason;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductReviewResponse {
    private Long id;
    private Long productId;
    private String productName;
    private Long userId;
    private String userName;
    private String fullName;
    private Long orderItemId;
    private String variantInfo;
    private Boolean verifiedPurchase;
    private Integer rating;
    private String comment;
    private String fitRating;
    private List<ProductReviewImageResponse> images;
    private Integer reportCount;
    private ReviewReportReason reportReason;
    private String reportNote;
    private LocalDateTime reportedAt;
    private boolean hidden;
    private Long handledBy;
    private String handledByName;
    private String handleNote;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

