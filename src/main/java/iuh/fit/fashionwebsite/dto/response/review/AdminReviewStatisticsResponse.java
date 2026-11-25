package iuh.fit.fashionwebsite.dto.response.review;

import lombok.*;

import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminReviewStatisticsResponse {
    private Double averageRating;
    private Long totalReviews;
    private Long verifiedCount;
    private Long withImagesCount;
    private Long positiveCount;  // 4-5 sao
    private Long neutralCount;   // 3 sao
    private Long negativeCount;  // 1-2 sao
    private Map<Integer, Long> countByStar; // 1 -> count, 2 -> count, ...
    private String aiSummary;    // Tóm tắt từ AI (nếu có yêu cầu hoặc được sinh)
}
