package iuh.fit.fashionwebsite.dto.internal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DTO đệm hồ sơ AI và User Vector trong Redis Cache cho Tầng 3.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserAiProfileCache implements Serializable {
    private Long userId;
    private String personaText;
    private String topStyles;
    private String topCategories;
    private String preferredColors;
    private String preferredSizes;
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
    private String embeddingVector;
    private LocalDateTime lastCalculatedAt;
}
