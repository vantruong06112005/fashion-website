package iuh.fit.fashionwebsite.service.checkout;

import iuh.fit.fashionwebsite.dto.request.checkout.OrderCreationRequest;
import iuh.fit.fashionwebsite.dto.response.CartItemResponse;
import iuh.fit.fashionwebsite.dto.response.CartResponse;
import iuh.fit.fashionwebsite.dto.response.ProductOfferResponse;
import iuh.fit.fashionwebsite.dto.response.checkout.OrderResponse;
import iuh.fit.fashionwebsite.dto.response.shipping.GhnOrderResponse;
import iuh.fit.fashionwebsite.entity.*;
import iuh.fit.fashionwebsite.mapper.OrderMapper;
import iuh.fit.fashionwebsite.repository.*;
import iuh.fit.fashionwebsite.service.cart.CartService;
import iuh.fit.fashionwebsite.service.product.ProductPricingService;
import iuh.fit.fashionwebsite.service.shipping.GhnOrderCodeGenerator;
import iuh.fit.fashionwebsite.service.shipping.GhnService;
import iuh.fit.fashionwebsite.service.user.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderPricingTest {
    @Mock OrderRepository orders;
    @Mock OrderItemRepository orderItems;
    @Mock UserAddressRepository addresses;
    @Mock CartRepository carts;
    @Mock CartItemRepository cartItems;
    @Mock ProductVariantRepository variants;
    @Mock OrderMapper mapper;
    @Mock UserService users;
    @Mock PaymentMethodRepository methods;
    @Mock GhnOrderCodeGenerator codes;
    @Mock GhnService shipping;
    @Mock SpecialOfferRepository offers;
    @Mock CartService cartService;
    @Mock ProductPricingService productPricingService;
    @Mock ApplicationEventPublisher events;
    @Mock PaymentTransactionRepository transactions;
    @Mock VNPayService vnPay;
    @InjectMocks OrderService service;

    @Test
    void checkoutUsesDiscountedCartPriceForOrderPaymentAndCod() {
        var user = User.builder().id(1L).build();
        var product = Product.builder().id(1L).name("Shirt").build();
        var variant = ProductVariant.builder().id(2L).product(product).price(new BigDecimal("220000"))
                .stockQuantity(2).build();
        var item = CartItem.builder().id(3L).productVariant(variant).quantity(2).build();
        user.setCart(Cart.builder().items(List.of(item)).build());
        var request = OrderCreationRequest.builder().userAddressId(4L).paymentMethodId(5L).build();
        when(users.getCurrentUserEntity()).thenReturn(user);
        when(cartService.selectItems(any(), any())).thenReturn(List.of(item));
        when(addresses.findByIdAndUserId(4L, 1L)).thenReturn(Optional.of(new UserAddress()));
        when(methods.findById(5L)).thenReturn(Optional.of(PaymentMethod.builder()
                .code("FWDEMO1_COD").isActive(true).build()));
        when(productPricingService.getBestProductOffer(
                1L, 2L, new BigDecimal("220000")))
                .thenReturn(ProductOfferResponse.builder()
                        .discountAmount(new BigDecimal("44000"))
                        .originalPrice(new BigDecimal("220000"))
                        .discountedPrice(new BigDecimal("176000"))
                        .build());
        when(variants.findAllByIdInForUpdate(any())).thenReturn(List.of(variant));
        when(codes.generate()).thenReturn("TEST-ORDER");
        when(shipping.createGhnOrder(eq(request), eq("TEST-ORDER"), any()))
                .thenReturn(new GhnOrderResponse("GHN-TEST", 30000, null));
        when(orders.save(any())).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0); order.setId(6L); return order;
        });
        when(orderItems.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toOrderResponse(any())).thenReturn(new OrderResponse());

        service.createOrder(request, null);

        var order = ArgumentCaptor.forClass(Order.class);
        verify(orders).save(order.capture());
        assertEquals(0, new BigDecimal("352000").compareTo(order.getValue().getSubtotal()));
        assertEquals(0, new BigDecimal("382000").compareTo(order.getValue().getTotalAmount()));
        var line = ArgumentCaptor.forClass(OrderItem.class);
        verify(orderItems).save(line.capture());
        assertEquals(0, new BigDecimal("220000").compareTo(line.getValue().getOriginalPrice()));
        assertEquals(0, new BigDecimal("176000").compareTo(line.getValue().getUnitPrice()));
        assertEquals(0, new BigDecimal("352000").compareTo(line.getValue().getTotalPrice()));
        var payment = ArgumentCaptor.forClass(PaymentTransaction.class);
        verify(transactions).save(payment.capture());
        assertEquals(0, new BigDecimal("382000").compareTo(payment.getValue().getAmount()));
        var codDiscount = ArgumentCaptor.forClass(BigDecimal.class);
        verify(shipping).createGhnOrder(eq(request), eq("TEST-ORDER"), codDiscount.capture());
        assertEquals(0, new BigDecimal("88000").compareTo(codDiscount.getValue()));
        assertEquals(0, variant.getStockQuantity());
    }
}
