package iuh.fit.fashionwebsite.dto.response.checkout;

import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Builder
public class OrderResponse {

    private Long id;
    private String orderCode;
    private Long userId;
    private String shippingRecipientName;
    private String shippingPhone;
    private String shippingAddress;
    private BigDecimal subtotal;
    private BigDecimal shippingFee;
    private BigDecimal discountAmount;
    private String discountType;
    private String discountCode;
    private BigDecimal totalAmount;
    private OrderStatus orderStatus;
    private LocalDateTime deliveredAt;
    private LocalDateTime expectedDeliveryTime;
    private PaymentStatus paymentStatus;
    private String notes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<OrderItemResponse> orderItems;
    private String paymentUrl;
    private String trackingCode;
    private Boolean returnEligible;
    private LocalDateTime returnDeadlineAt;
}
