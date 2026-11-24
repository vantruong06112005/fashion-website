package iuh.fit.fashionwebsite.dto.voucher;

import iuh.fit.fashionwebsite.enums.DiscountType;
import iuh.fit.fashionwebsite.enums.VoucherStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateVoucherRequest {

    @NotBlank(message = "Mã voucher không được để trống")
    private String code;

    @NotBlank(message = "Tên voucher không được để trống")
    private String name;

    private String description;

    @NotNull(message = "Loại giảm giá không được để trống")
    private DiscountType discountType;

    @NotNull(message = "Giá trị giảm không được để trống")
    @DecimalMin(value = "0.0", inclusive = false, message = "Giá trị giảm phải lớn hơn 0")
    private BigDecimal discountValue;

    private BigDecimal maxDiscountAmount;

    @Builder.Default
    private BigDecimal minOrderAmount = BigDecimal.ZERO;

    @NotNull(message = "Tổng số lượng voucher không được để trống")
    @Min(value = 1, message = "Tổng số lượng phải ít nhất là 1")
    private Integer totalQuantity;

    @Builder.Default
    @NotNull(message = "Số lượt dùng mỗi tài khoản không được để trống")
    @Min(value = 1, message = "Số lượt dùng mỗi tài khoản phải ít nhất là 1")
    private Integer maxUsesPerUser = 1;

    @NotNull(message = "Thời gian bắt đầu không được để trống")
    private LocalDateTime startDate;

    @NotNull(message = "Thời gian kết thúc không được để trống")
    private LocalDateTime endDate;

    @Builder.Default
    private VoucherStatus status = VoucherStatus.ACTIVE;
}
