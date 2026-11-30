package iuh.fit.fashionwebsite.service.checkout;

import iuh.fit.fashionwebsite.dto.response.checkout.OrderItemResponse;
import iuh.fit.fashionwebsite.dto.response.checkout.OrderResponse;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.OrderItem;
import iuh.fit.fashionwebsite.entity.ReturnRequest;
import iuh.fit.fashionwebsite.entity.ReturnRequestItem;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.exception.order.OrderNotFoundException;
import iuh.fit.fashionwebsite.mapper.OrderItemMapper;
import iuh.fit.fashionwebsite.mapper.OrderMapper;
import iuh.fit.fashionwebsite.repository.*;
import iuh.fit.fashionwebsite.service.cart.CartService;
import iuh.fit.fashionwebsite.service.product.ProductPricingService;
import iuh.fit.fashionwebsite.service.returns.ReturnRefundCalculator;
import iuh.fit.fashionwebsite.service.shipping.GhnOrderCodeGenerator;
import iuh.fit.fashionwebsite.service.shipping.GhnService;
import iuh.fit.fashionwebsite.service.user.UserService;
import iuh.fit.fashionwebsite.service.voucher.VoucherService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * Kiểm thử API lấy chi tiết 1 đơn hàng của khách ({@code getMyOrderById})
 * kèm hạn 7 ngày trả hàng và số lượng đã trả / còn lại có thể trả cho từng món.
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceReturnEligibilityTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private UserAddressRepository userAddressRepository;
    @Mock private ProductVariantRepository productVariantRepository;
    @Mock private UserService userService;
    @Mock private PaymentMethodRepository paymentMethodRepository;
    @Mock private GhnOrderCodeGenerator ghnOrderCodeGenerator;
    @Mock private GhnService ghnService;
    @Mock private SpecialOfferRepository specialOfferRepository;
    @Mock private ProductPricingService productPricingService;
    @Mock private ApplicationEventPublisher events;
    @Mock private PaymentTransactionRepository paymentTransactionRepository;
    @Mock private VNPayService vnPayService;
    @Mock private CartService cartService;
    @Mock private VoucherService voucherService;
    @Mock private VoucherUsageRepository voucherUsageRepository;
    @Mock private ReturnRequestItemRepository returnRequestItemRepository;

    private OrderService orderService;
    private User customer;
    private Order order;
    private OrderItem itemA;
    private OrderItem itemB;

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-11-26T03:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));

    @BeforeEach
    void setUp() {
        OrderItemMapper orderItemMapper = Mappers.getMapper(OrderItemMapper.class);
        OrderMapper orderMapper = Mappers.getMapper(OrderMapper.class);
        ReflectionTestUtils.setField(orderMapper, "orderItemMapper", orderItemMapper);

        orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                userAddressRepository,
                productVariantRepository,
                orderMapper,
                userService,
                paymentMethodRepository,
                ghnOrderCodeGenerator,
                ghnService,
                specialOfferRepository,
                productPricingService,
                events,
                paymentTransactionRepository,
                vnPayService,
                cartService,
                voucherService,
                voucherUsageRepository,
                returnRequestItemRepository,
                new ReturnRefundCalculator(),
                FIXED_CLOCK
        );

        customer = User.builder().id(7L).email("khach@example.com").build();
        when(userService.getCurrentUserEntity()).thenReturn(customer);

        itemA = OrderItem.builder()
                .id(101L)
                .productName("Áo thun")
                .variantInfo("Đen / M")
                .quantity(3)
                .unitPrice(new BigDecimal("100000"))
                .totalPrice(new BigDecimal("300000"))
                .build();
        itemB = OrderItem.builder()
                .id(102L)
                .productName("Quần jeans")
                .variantInfo("Xanh / L")
                .quantity(2)
                .unitPrice(new BigDecimal("200000"))
                .totalPrice(new BigDecimal("400000"))
                .build();

        LocalDateTime deliveredAt = LocalDateTime.now(FIXED_CLOCK).minusDays(2);
        order = Order.builder()
                .id(10L)
                .orderCode("ORD-10")
                .user(customer)
                .orderStatus(OrderStatus.DELIVERED)
                .deliveredAt(deliveredAt)
                .orderItems(List.of(itemA, itemB))
                .build();
        itemA.setOrder(order);
        itemB.setOrder(order);
    }

    @Test
    void getMyOrderByIdComputesReturnDeadlineEligibilityAndRemainingQuantities() {
        when(orderRepository.findOwnedOrderForReturn(10L, 7L)).thenReturn(Optional.of(order));
        when(returnRequestItemRepository.findAllByOrderIdWithReturnRequest(10L)).thenReturn(List.of(
                ReturnRequestItem.builder()
                        .orderItem(itemA)
                        .quantity(1)
                        .acceptedQuantity(1)
                        .returnRequest(ReturnRequest.builder().id(1L).status(ReturnRequestStatus.REFUNDED).build())
                        .build(),
                ReturnRequestItem.builder()
                        .orderItem(itemA)
                        .quantity(1)
                        .returnRequest(ReturnRequest.builder().id(2L).status(ReturnRequestStatus.PENDING_APPROVAL).build())
                        .build(),
                ReturnRequestItem.builder()
                        .orderItem(itemB)
                        .quantity(2)
                        .acceptedQuantity(0)
                        .returnRequest(ReturnRequest.builder().id(3L).status(ReturnRequestStatus.CANCELLED).build())
                        .build()
        ));

        OrderResponse response = orderService.getMyOrderById(10L);
        assertEquals(order.getDeliveredAt().plusDays(7), response.getReturnDeadlineAt());
        assertTrue(Boolean.TRUE.equals(response.getReturnEligible()));

        OrderItemResponse resA = response.getOrderItems().stream()
                .filter(i -> i.getId().equals(101L)).findFirst().orElseThrow();
        assertEquals(2, resA.getReturnedQuantity());
        assertEquals(1, resA.getRemainingReturnableQuantity());

        OrderItemResponse resB = response.getOrderItems().stream()
                .filter(i -> i.getId().equals(102L)).findFirst().orElseThrow();
        assertEquals(0, resB.getReturnedQuantity());
        assertEquals(2, resB.getRemainingReturnableQuantity());
    }

    @Test
    void getMyOrderByIdThrowsOrderNotFoundWhenNotOwned() {
        when(orderRepository.findOwnedOrderForReturn(999L, 7L)).thenReturn(Optional.empty());
        assertThrows(OrderNotFoundException.class, () -> orderService.getMyOrderById(999L));
    }
}
