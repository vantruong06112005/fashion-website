package iuh.fit.fashionwebsite.dto.voucher;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ValidateVoucherRequest {

    @NotBlank(message = "Mã voucher không được để trống")
    private String code;

    @NotNull(message = "Tổng tiền hàng không được để trống")
    @DecimalMin(value = "0.0", inclusive = false, message = "Tổng tiền hàng phải lớn hơn 0")
    private BigDecimal subtotal;
}
