package iuh.fit.fashionwebsite.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartItemAddRequest {

    // [Khang] VALIDATION THÊM VÀO GIỎ - thiếu variantId => 400
    @NotNull(message = "Product variant ID is required")
    private Long variantId;

    // [Khang] VALIDATION THÊM VÀO GIỎ - quantity bắt buộc và >= 1, sai => 400 (GlobalExceptionHandler)
    @NotNull(message = "Quantity is required")
    @Min(value = 1, message = "Quantity must be at least 1")
    private Integer quantity;
}
