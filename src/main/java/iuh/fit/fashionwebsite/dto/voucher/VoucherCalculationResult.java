package iuh.fit.fashionwebsite.dto.voucher;

import iuh.fit.fashionwebsite.enums.DiscountType;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VoucherCalculationResult {
    private Long voucherId;
    private String code;
    private String name;
    private DiscountType discountType;
    private BigDecimal discountValue;
    private BigDecimal discountAmount;
    private BigDecimal subtotal;
    private BigDecimal finalAmount;
    private Integer maxUsesPerUser;
    private Integer userUsedCount;
    private Integer remainingUserUses;
    private Boolean newlyClaimed;
}
