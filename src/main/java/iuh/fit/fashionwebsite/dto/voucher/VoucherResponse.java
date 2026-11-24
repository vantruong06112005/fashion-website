package iuh.fit.fashionwebsite.dto.voucher;

import iuh.fit.fashionwebsite.enums.DiscountType;
import iuh.fit.fashionwebsite.enums.VoucherStatus;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VoucherResponse {
    private Long id;
    private String code;
    private String name;
    private String description;
    private DiscountType discountType;
    private BigDecimal discountValue;
    private BigDecimal maxDiscountAmount;
    private BigDecimal minOrderAmount;
    private Integer totalQuantity;
    private Integer usedQuantity;
    private Integer remainingQuantity;
    private Integer maxUsesPerUser;
    private Integer userUsedCount;
    private Integer remainingUserUses;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private VoucherStatus status;
    private boolean isValid;
    private LocalDateTime createdAt;
}
