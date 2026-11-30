package iuh.fit.fashionwebsite.service.checkout;

import iuh.fit.fashionwebsite.dto.request.checkout.OrderCreationRequest;
import iuh.fit.fashionwebsite.dto.response.checkout.OrderItemResponse;
import iuh.fit.fashionwebsite.dto.response.checkout.OrderResponse;
import iuh.fit.fashionwebsite.dto.response.checkout.OrderStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ProductOfferResponse;
import iuh.fit.fashionwebsite.dto.response.shipping.GhnOrderResponse;
import iuh.fit.fashionwebsite.entity.*;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.enums.ShippingProvider;
import iuh.fit.fashionwebsite.enums.TransactionStatus;
import iuh.fit.fashionwebsite.event.OrderStatusChangedEvent;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.exception.order.OrderNotFoundException;
import iuh.fit.fashionwebsite.exception.order.PaymentMethodNotFoundException;
import iuh.fit.fashionwebsite.exception.review.SpecialOfferNotFoundException;
import iuh.fit.fashionwebsite.exception.user.UserAddressNotFoundException;
import iuh.fit.fashionwebsite.mapper.OrderMapper;
import iuh.fit.fashionwebsite.repository.*;
import iuh.fit.fashionwebsite.service.cart.CartService;
import iuh.fit.fashionwebsite.service.product.ProductPricingService;
import iuh.fit.fashionwebsite.service.returns.ReturnRefundCalculator;
import iuh.fit.fashionwebsite.service.shipping.GhnOrderCodeGenerator;
import iuh.fit.fashionwebsite.service.shipping.GhnService;
import iuh.fit.fashionwebsite.service.user.UserService;
import iuh.fit.fashionwebsite.service.voucher.VoucherService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;


@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class OrderService {
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final UserAddressRepository userAddressRepository;
    private final ProductVariantRepository productVariantRepository;
    private final OrderMapper orderMapper;
    private final UserService userService;
    private final PaymentMethodRepository paymentMethodRepository;
    private final GhnOrderCodeGenerator ghnOrderCodeGenerator;
    private final GhnService ghnService;
    private final SpecialOfferRepository specialOfferRepository;
    private final ProductPricingService productPricingService;
    private final ApplicationEventPublisher events;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final VNPayService vnPayService;
    private final CartService cartService;
    private final VoucherService voucherService;
    private final VoucherUsageRepository voucherUsageRepository;
    private final ReturnRequestItemRepository returnRequestItemRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnRefundCalculator returnRefundCalculator;
    private final Clock returnRequestClock;

    private static final int ORDER_PAGE_SIZE = 10;

    @Transactional(readOnly = true)
    public OrderStatisticsResponse getOrderOverview(LocalDate from, LocalDate to) {
        List<Order> orders = getOrdersInRange(from, to);
        long completed = orders.stream().filter(o -> o.getOrderStatus() == OrderStatus.DELIVERED).count();
        long processing = orders.stream().filter(o ->
                o.getOrderStatus() == OrderStatus.PROCESSING
                        || o.getOrderStatus() == OrderStatus.SHIPPING).count();
        long cancelled = orders.stream().filter(o -> o.getOrderStatus() == OrderStatus.CANCELLED).count();
        BigDecimal revenue = getDeliveredRevenue(orders);
        return new OrderStatisticsResponse(orders.size(), revenue, completed, processing, cancelled);
    }

    @Transactional(readOnly = true)
    public OrderStatisticsResponse.RevenueResponse getRevenueStatistics(
            String period, LocalDate from, LocalDate to) {
        Range range = resolveRange(from, to);
        String normalizedPeriod = normalizeRevenuePeriod(period);
        List<Order> orders = getOrdersInRange(range.from, range.to);
        Map<String, RevenueAccumulator> grouped = initializeRevenueTimeline(range, normalizedPeriod);
        for (Order order : orders) {
            LocalDate orderDate = order.getCreatedAt().toLocalDate();
            RevenueAccumulator point = grouped.get(revenueKey(orderDate, normalizedPeriod));
            point.revenue = point.revenue.add(order.getTotalAmount());
            point.orderCount++;
        }

        List<OrderStatisticsResponse.RevenueResponse.RevenuePoint> points = grouped.entrySet().stream()
                .map(entry -> new OrderStatisticsResponse.RevenueResponse.RevenuePoint(
                        entry.getKey(), entry.getValue().revenue, entry.getValue().orderCount))
                .toList();
        BigDecimal revenue = orders.stream()
                .map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrderStatisticsResponse.RevenueResponse(
                normalizedPeriod, range.from, range.to, revenue, orders.size(), points);
    }

    @Transactional(readOnly = true)
    public OrderStatisticsResponse.NetRevenueResponse getNetRevenueStatistics(
            String period, LocalDate from, LocalDate to) {
        Range range = resolveRange(from, to);
        String normalizedPeriod = normalizeRevenuePeriod(period);
        List<Order> orders = getOrdersInRange(range.from, range.to);
        List<Order> collectedOrders = orders.stream()
                .filter(order -> order.getOrderStatus() != OrderStatus.CANCELLED)
                .filter(order -> order.getPaymentStatus() == PaymentStatus.PAID
                        || order.getPaymentStatus() == PaymentStatus.REFUNDED)
                .toList();
        Set<Long> collectedOrderIds = collectedOrders.stream()
                .map(Order::getId)
                .collect(Collectors.toCollection(HashSet::new));

        List<ReturnRequest> refundedRequests = collectedOrderIds.isEmpty()
                ? List.of()
                : returnRequestRepository.findByOrderIdInAndStatus(
                        collectedOrderIds, ReturnRequestStatus.REFUNDED);
        Map<Long, BigDecimal> refundsByOrderId = new HashMap<>();
        for (ReturnRequest request : refundedRequests) {
            Long orderId = request.getOrder().getId();
            refundsByOrderId.merge(orderId, nonNullAmount(request.getRefundAmount()), BigDecimal::add);
        }

        Map<String, NetRevenueAccumulator> grouped = initializeNetRevenueTimeline(range, normalizedPeriod);
        BigDecimal totalInvoiceRevenue = BigDecimal.ZERO;
        BigDecimal collectedRevenue = BigDecimal.ZERO;
        BigDecimal cancelledRevenue = BigDecimal.ZERO;
        BigDecimal refundedAmount = BigDecimal.ZERO;
        for (Order order : orders) {
            LocalDate orderDate = order.getCreatedAt().toLocalDate();
            NetRevenueAccumulator point = grouped.get(revenueKey(orderDate, normalizedPeriod));
            BigDecimal orderAmount = order.getTotalAmount();
            totalInvoiceRevenue = totalInvoiceRevenue.add(orderAmount);
            point.totalInvoiceRevenue = point.totalInvoiceRevenue.add(orderAmount);
            point.orderCount++;

            if (order.getOrderStatus() == OrderStatus.CANCELLED) {
                cancelledRevenue = cancelledRevenue.add(orderAmount);
                point.cancelledRevenue = point.cancelledRevenue.add(orderAmount);
            }

            if (collectedOrderIds.contains(order.getId())) {
                BigDecimal orderRefund = refundsByOrderId.getOrDefault(order.getId(), BigDecimal.ZERO);
                collectedRevenue = collectedRevenue.add(orderAmount);
                refundedAmount = refundedAmount.add(orderRefund);
                point.collectedRevenue = point.collectedRevenue.add(orderAmount);
                point.refundedAmount = point.refundedAmount.add(orderRefund);
                point.netRevenue = point.netRevenue.add(orderAmount).subtract(orderRefund);
            }
        }

        List<OrderStatisticsResponse.NetRevenueResponse.NetRevenuePoint> points = grouped.entrySet().stream()
                .map(entry -> {
                    NetRevenueAccumulator point = entry.getValue();
                    return new OrderStatisticsResponse.NetRevenueResponse.NetRevenuePoint(
                            entry.getKey(),
                            point.totalInvoiceRevenue,
                            point.collectedRevenue,
                            point.cancelledRevenue,
                            point.refundedAmount,
                            point.netRevenue.max(BigDecimal.ZERO),
                            point.orderCount);
                })
                .toList();
        return new OrderStatisticsResponse.NetRevenueResponse(
                normalizedPeriod,
                range.from,
                range.to,
                totalInvoiceRevenue,
                collectedRevenue,
                cancelledRevenue,
                refundedAmount,
                collectedRevenue.subtract(refundedAmount).max(BigDecimal.ZERO),
                orders.size(),
                points);
    }

    @Transactional(readOnly = true)
    public OrderStatisticsResponse.StatusResponse getOrderStatusStatistics(
            LocalDate from, LocalDate to) {
        List<Order> orders = getOrdersInRange(from, to);
        Map<OrderStatus, Long> counts = new HashMap<>();
        for (OrderStatus status : OrderStatus.values()) {
            counts.put(status, orders.stream()
                    .filter(order -> order.getOrderStatus() == status).count());
        }
        return new OrderStatisticsResponse.StatusResponse(orders.size(), counts);
    }

    @Transactional(readOnly = true)
    public OrderStatisticsResponse.PaymentStatusResponse getPaymentStatusStatistics(
            LocalDate from, LocalDate to) {
        List<Order> orders = getOrdersInRange(from, to);
        Map<PaymentStatus, Long> counts = new HashMap<>();
        for (PaymentStatus status : PaymentStatus.values()) {
            counts.put(status, orders.stream()
                    .filter(order -> order.getPaymentStatus() == status).count());
        }
        long cod = 0;
        long vnPay = 0;
        for (PaymentTransaction transaction : paymentTransactionRepository.findAll()) {
            if (transaction.getOrder() == null || !orders.contains(transaction.getOrder())) {
                continue;
            }
            if (transaction.getPaymentMethod() == null) {
                continue;
            }
            if ("FWDEMO1_COD".equals(transaction.getPaymentMethod().getCode())) {
                cod++;
            } else if ("FWDEMO1_VNPAY".equals(transaction.getPaymentMethod().getCode())) {
                vnPay++;
            }
        }
        return new OrderStatisticsResponse.PaymentStatusResponse(
                orders.size(), counts,
                new OrderStatisticsResponse.PaymentStatusResponse.PaymentMethodCounts(cod, vnPay));
    }

    @Transactional(readOnly = true)
    public OrderStatisticsResponse.CancellationRateResponse getCancellationRate(
            LocalDate from, LocalDate to) {
        List<Order> orders = getOrdersInRange(from, to);
        long cancelled = orders.stream()
                .filter(order -> order.getOrderStatus() == OrderStatus.CANCELLED).count();
        double rate = orders.isEmpty() ? 0.0
                : (cancelled * 100.0) / orders.size();
        return new OrderStatisticsResponse.CancellationRateResponse(
                orders.size(), cancelled, Math.round(rate * 100.0) / 100.0);
    }

    @Transactional(readOnly = true)
    public OrderStatisticsResponse.AverageOrderValueResponse getAverageOrderValue(
            LocalDate from, LocalDate to) {
        List<Order> orders = getOrdersInRange(from, to).stream()
                .filter(order -> order.getOrderStatus() == OrderStatus.DELIVERED)
                .toList();
        BigDecimal total = getDeliveredRevenue(orders);
        BigDecimal average = orders.isEmpty() ? BigDecimal.ZERO
                : total.divide(BigDecimal.valueOf(orders.size()), 2, RoundingMode.HALF_UP);
        return new OrderStatisticsResponse.AverageOrderValueResponse(orders.size(), average);
    }

    private List<Order> getOrdersInRange(LocalDate from, LocalDate to) {
        Range range = resolveRange(from, to);
        return orderRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                range.from.atStartOfDay(), range.to.plusDays(1).atStartOfDay());
    }

    private BigDecimal getDeliveredRevenue(List<Order> orders) {
        return orders.stream()
                .filter(order -> order.getOrderStatus() == OrderStatus.DELIVERED)
                .map(Order::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String normalizeRevenuePeriod(String period) {
        String normalizedPeriod = period == null ? "day" : period.toLowerCase();
        if (!normalizedPeriod.matches("day|month|year")) {
            throw new IllegalArgumentException("Period phải là day, month hoặc year.");
        }
        return normalizedPeriod;
    }

    private Map<String, RevenueAccumulator> initializeRevenueTimeline(Range range, String period) {
        Map<String, RevenueAccumulator> grouped = new java.util.TreeMap<>();
        LocalDate cursor = firstRevenueDate(range.from, period);
        while (!cursor.isAfter(range.to)) {
            grouped.put(revenueKey(cursor, period), new RevenueAccumulator());
            cursor = nextRevenueCursor(cursor, period);
        }
        return grouped;
    }

    private Map<String, NetRevenueAccumulator> initializeNetRevenueTimeline(Range range, String period) {
        Map<String, NetRevenueAccumulator> grouped = new java.util.TreeMap<>();
        LocalDate cursor = firstRevenueDate(range.from, period);
        while (!cursor.isAfter(range.to)) {
            grouped.put(revenueKey(cursor, period), new NetRevenueAccumulator());
            cursor = nextRevenueCursor(cursor, period);
        }
        return grouped;
    }

    private LocalDate firstRevenueDate(LocalDate from, String period) {
        return switch (period) {
            case "month" -> from.withDayOfMonth(1);
            case "year" -> from.withDayOfYear(1);
            default -> from;
        };
    }

    private BigDecimal nonNullAmount(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private static class RevenueAccumulator {
        private BigDecimal revenue = BigDecimal.ZERO;
        private long orderCount;
    }

    private static class NetRevenueAccumulator {
        private BigDecimal totalInvoiceRevenue = BigDecimal.ZERO;
        private BigDecimal collectedRevenue = BigDecimal.ZERO;
        private BigDecimal cancelledRevenue = BigDecimal.ZERO;
        private BigDecimal refundedAmount = BigDecimal.ZERO;
        private BigDecimal netRevenue = BigDecimal.ZERO;
        private long orderCount;
    }

    private Range resolveRange(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        LocalDate effectiveTo = to == null ? today : to;
        LocalDate effectiveFrom = from == null ? effectiveTo.minusDays(29) : from;
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new IllegalArgumentException("Từ ngày phải trước hoặc bằng đến ngày.");
        }
        if (effectiveTo.isAfter(today)) {
            throw new IllegalArgumentException("Không chọn ngày trong tương lai.");
        }
        return new Range(effectiveFrom, effectiveTo);
    }

    private String revenueKey(LocalDate date, String period) {
        return switch (period) {
            case "month" -> YearMonth.from(date).toString();
            case "year" -> String.valueOf(date.getYear());
            default -> date.toString();
        };
    }

    private LocalDate nextRevenueCursor(LocalDate cursor, String period) {
        return switch (period) {
            case "month" -> cursor.plusMonths(1).withDayOfMonth(1);
            case "year" -> cursor.plusYears(1).withDayOfYear(1);
            default -> cursor.plusDays(1);
        };
    }

    private record Range(LocalDate from, LocalDate to) {}

    @Transactional(readOnly = true)
    public Page<OrderResponse> getAllOrders(
            Long userId,
            String orderCode,
            LocalDate createdAt,
            OrderStatus orderStatus,
            PaymentStatus paymentStatus,
            int page
    ) {
        Specification<Order> specification = (root, query, criteriaBuilder) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();

            if (userId != null) {
                predicates.add(criteriaBuilder.equal(root.get("user").get("id"), userId));
            }
            if (orderCode != null && !orderCode.isBlank()) {
                predicates.add(criteriaBuilder.equal(root.get("orderCode"), orderCode.trim()));
            }
            if (createdAt != null) {
                LocalDateTime startOfDay = createdAt.atStartOfDay();
                LocalDateTime startOfNextDay = createdAt.plusDays(1).atStartOfDay();
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get("createdAt"), startOfDay));
                predicates.add(criteriaBuilder.lessThan(root.get("createdAt"), startOfNextDay));
            }
            if (orderStatus != null) {
                predicates.add(criteriaBuilder.equal(root.get("orderStatus"), orderStatus));
            }
            if (paymentStatus != null) {
                predicates.add(criteriaBuilder.equal(root.get("paymentStatus"), paymentStatus));
            }

            return criteriaBuilder.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };

        return orderRepository.findAll(
                        specification,
                        PageRequest.of(page, ORDER_PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt")))
                .map(this::toEnrichedOrderResponse);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getMyOrders() {
        User user = userService.getCurrentUserEntity();
        return orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(this::toEnrichedOrderResponse)
                .toList();
    }

    /**
     * Lấy chi tiết 1 đơn hàng thuộc về chính khách hàng đang đăng nhập, kèm hạn 7 ngày trả hàng
     * và số lượng đã trả / còn lại có thể trả của từng món.
     */
    @Transactional(readOnly = true)
    public OrderResponse getMyOrderById(Long id) {
        User user = userService.getCurrentUserEntity();
        Order order = orderRepository.findOwnedOrderForReturn(id, user.getId())
                .orElseThrow(OrderNotFoundException::new);
        OrderResponse response = toEnrichedOrderResponse(order);
        enrichReturnEligibility(order, response);
        return response;
    }

    private OrderResponse toEnrichedOrderResponse(Order order) {
        OrderResponse response = orderMapper.toOrderResponse(order);
        enrichDiscountInfo(order, response);
        return response;
    }

    private void enrichDiscountInfo(Order order, OrderResponse response) {
        if (order == null || response == null) {
            return;
        }
        if (response.getDiscountType() != null && !response.getDiscountType().isBlank()) {
            return;
        }
        BigDecimal disc = order.getDiscountAmount();
        if (disc == null || disc.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        if (order.getId() != null) {
            List<VoucherUsage> usages = voucherUsageRepository.findByOrderId(order.getId());
            if (usages != null && !usages.isEmpty()) {
                Voucher v = usages.get(0).getVoucher();
                response.setDiscountType("VOUCHER");
                if (v != null && v.getCode() != null) {
                    response.setDiscountCode(v.getCode());
                }
                return;
            }
        }
        response.setDiscountType("OFFER");
    }

    private void enrichReturnEligibility(Order order, OrderResponse response) {
        if (order == null || response == null) {
            return;
        }
        LocalDateTime deliveredAt = order.getDeliveredAt();
        response.setReturnDeadlineAt(deliveredAt == null ? null : deliveredAt.plusDays(7));

        boolean withinWindow = false;
        if (order.getOrderStatus() == OrderStatus.DELIVERED && deliveredAt != null) {
            Instant deliveredInstant = deliveredAt.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
            Instant now = returnRequestClock.instant();
            withinWindow = !deliveredInstant.isAfter(now)
                    && !now.isAfter(deliveredInstant.plus(Duration.ofDays(7)));
        }

        List<ReturnRequestItem> allReturnItems =
                returnRequestItemRepository.findAllByOrderIdWithReturnRequest(order.getId());
        Map<Long, List<ReturnRequestItem>> historyByOrderItemId = new HashMap<>();
        for (ReturnRequestItem item : allReturnItems) {
            if (item.getOrderItem() != null && item.getOrderItem().getId() != null) {
                historyByOrderItemId
                        .computeIfAbsent(item.getOrderItem().getId(), ignored -> new ArrayList<>())
                        .add(item);
            }
        }

        Map<Long, OrderItem> orderItemById = new HashMap<>();
        if (order.getOrderItems() != null) {
            for (OrderItem orderItem : order.getOrderItems()) {
                if (orderItem.getId() != null) {
                    orderItemById.put(orderItem.getId(), orderItem);
                }
            }
        }

        boolean hasRemainingItem = false;
        if (response.getOrderItems() != null) {
            for (OrderItemResponse itemResponse : response.getOrderItems()) {
                OrderItem orderItem = orderItemById.get(itemResponse.getId());
                if (orderItem == null || orderItem.getQuantity() == null || orderItem.getQuantity() < 1) {
                    itemResponse.setReturnedQuantity(0);
                    itemResponse.setRemainingReturnableQuantity(0);
                    continue;
                }
                List<ReturnRequestItem> history = historyByOrderItemId.getOrDefault(orderItem.getId(), List.of());
                long used = returnRefundCalculator.calculateUsedQuantity(orderItem, history, null);
                int returnedQty = (int) Math.min(orderItem.getQuantity(), Math.max(0L, used));
                int remainingQty = Math.max(0, orderItem.getQuantity() - returnedQty);
                itemResponse.setReturnedQuantity(returnedQty);
                itemResponse.setRemainingReturnableQuantity(remainingQty);
                if (remainingQty > 0) {
                    hasRemainingItem = true;
                }
            }
        }
        response.setReturnEligible(withinWindow && hasRemainingItem);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long id) {
        return toEnrichedOrderResponse(orderRepository.findById(id).orElseThrow(OrderNotFoundException::new));
    }

    public void deleteOrder(Long id) {
        if (!orderRepository.existsById(id)) {
            throw new OrderNotFoundException();
        }
        orderRepository.deleteById(id);
    }

    /**
     * Đặt hàng từ giỏ hàng hiện tại, trừ tồn kho từng ProductVariant và phát sự kiện realtime:
     * - StockChangedEvent cho từng biến thể sản phẩm
     * - OrderStatusChangedEvent cho chủ đơn hàng
     */
    public OrderResponse createOrder(OrderCreationRequest request, HttpServletRequest httpRequest) {
        User user = userService.getCurrentUserEntity();
        Long addressId = request.getUserAddressId();
        UserAddress userAddress = userAddressRepository.findByIdAndUserId(addressId, user.getId()).orElseThrow((UserAddressNotFoundException::new));
        PaymentMethod paymentMethod = paymentMethodRepository.findById(request.getPaymentMethodId()).orElseThrow(PaymentMethodNotFoundException::new);
        if (!Boolean.TRUE.equals(paymentMethod.getIsActive())) {
            throw new AppException("The selected payment method is inactive.");
        }
        boolean isCod = "FWDEMO1_COD".equals(paymentMethod.getCode());
        boolean isVnPay = "FWDEMO1_VNPAY".equals(paymentMethod.getCode());
        if (!isCod && !isVnPay) {
            throw new AppException("The selected payment method is not supported for checkout.");
        }

        // Get cart items from the user's cart
        if (user.getCart() == null || user.getCart().getItems().isEmpty()) {
            throw new AppException(ErrorCode.CART_ITEM_NOT_FOUND);
        }
        // Get subtotal
        List<CartItem> cartItems = user.getCart().getItems();
        Map<Long, BigDecimal> pricedItemTotals = new HashMap<>();
        Map<Long, BigDecimal> pricedItemUnitPrices = new HashMap<>();
        BigDecimal originalSubtotal = BigDecimal.ZERO;
        BigDecimal subtotal = BigDecimal.ZERO;

        for (CartItem item : cartItems) {
            ProductVariant variant = item.getProductVariant();
            BigDecimal originalPrice = variant.getPrice();
            ProductOfferResponse offer = productPricingService.getBestProductOffer(
                    variant.getProduct().getId(),
                    variant.getId(),
                    originalPrice
            );
            BigDecimal unitPrice = offer == null
                    ? originalPrice
                    : offer.getDiscountedPrice();
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(item.getQuantity()));

            pricedItemUnitPrices.put(item.getId(), unitPrice);
            pricedItemTotals.put(item.getId(), lineTotal);
            originalSubtotal = originalSubtotal.add(
                    originalPrice.multiply(BigDecimal.valueOf(item.getQuantity())));
            subtotal = subtotal.add(lineTotal);
        }
        decreaseStock(cartItems);

        // Tính tiền giảm giá: Nếu có cả Khuyến mãi (SpecialOffer) và Voucher thì chỉ lấy 1 mức giảm cao hơn
        boolean hasVoucherCode = request.getVoucherCode() != null && !request.getVoucherCode().trim().isEmpty();
        BigDecimal voucherDiscount = BigDecimal.ZERO;
        if (hasVoucherCode) {
            voucherDiscount = voucherService.calculateDiscount(
                    iuh.fit.fashionwebsite.dto.voucher.ValidateVoucherRequest.builder()
                            .code(request.getVoucherCode().trim())
                            .subtotal(subtotal)
                            .build(),
                    user.getId()
            ).getDiscountAmount();
        }
        BigDecimal offerDiscount = request.getSpecialOfferId() != null
                ? calculateOrderOfferDiscount(request.getSpecialOfferId(), subtotal)
                : BigDecimal.ZERO;

        boolean useVoucher = hasVoucherCode
                && voucherDiscount.compareTo(offerDiscount) >= 0
                && voucherDiscount.compareTo(BigDecimal.ZERO) > 0;
        BigDecimal discountAmount = useVoucher ? voucherDiscount : offerDiscount;

        String resolvedDiscountType = null;
        String resolvedDiscountCode = null;
        if (useVoucher) {
            resolvedDiscountType = "VOUCHER";
            resolvedDiscountCode = request.getVoucherCode().trim().toUpperCase();
        } else if (offerDiscount.compareTo(BigDecimal.ZERO) > 0 && request.getSpecialOfferId() != null) {
            resolvedDiscountType = "OFFER";
            resolvedDiscountCode = specialOfferRepository.findById(request.getSpecialOfferId())
                    .map(SpecialOffer::getTitle)
                    .orElse(null);
        }

        BigDecimal productDiscountAmount =
                originalSubtotal.subtract(subtotal).max(BigDecimal.ZERO);

        String orderCode = ghnOrderCodeGenerator.generate();
        BigDecimal shippingFee;
        String trackingCode = null;
        LocalDateTime expectedDeliveryTime = null;
        if (isCod) {
            try {
                GhnOrderResponse ghnResponse = ghnService.createGhnOrder(
                        request,
                        orderCode,
                        discountAmount.add(productDiscountAmount)
                );
                if (ghnResponse == null
                        || ghnResponse.orderCode() == null
                        || ghnResponse.orderCode().isBlank()) {
                    throw new AppException(ErrorCode.CREATE_ORDER_GHN_ERROR);
                }
                shippingFee = BigDecimal.valueOf(ghnResponse.totalFee());
                trackingCode = ghnResponse.orderCode();
                if (ghnResponse.expectedDeliveryTime() != null) {
                    expectedDeliveryTime = ghnResponse.expectedDeliveryTime()
                            .atZone(ZoneId.of("Asia/Ho_Chi_Minh"))
                            .toLocalDateTime();
                }
            } catch (AppException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                log.error("Failed to create GHN order for COD checkout", exception);
                throw new AppException(ErrorCode.CREATE_ORDER_GHN_ERROR);
            }
        } else {
            shippingFee = BigDecimal.valueOf(ghnService.getGhnOrderPreview(request).totalFee());
        }

        BigDecimal totalAmount = subtotal
                .add(shippingFee)
                .subtract(discountAmount);

        // Create a new order entity and set its properties
        Order order = Order.builder()
                .discountAmount(discountAmount)
                .discountType(resolvedDiscountType)
                .discountCode(resolvedDiscountCode)
                .orderCode(orderCode)
                .notes(request.getNotes())
                .orderStatus(isCod ? OrderStatus.PROCESSING : OrderStatus.PENDING_PAYMENT)
                .paymentStatus(isCod ? PaymentStatus.PENDING_COD : PaymentStatus.PENDING)
                .shippingFee(shippingFee)
                .shippingPhone(user.getPhone())
                .shippingProvider(ShippingProvider.GHN)
                .shippingRecipientName(user.getFullname())
                .subtotal(subtotal)
                .totalAmount(totalAmount)
                .trackingCode(trackingCode)
                .expectedDeliveryTime(expectedDeliveryTime)
                .user(user)
                .shippingAddress(userAddress.getFullAddress())
                .shippingProvinceName(userAddress.getProvinceName())
                .shippingWardName(userAddress.getWardName())
                .build();
        // Save the order to the database
        Order savedOrder = orderRepository.save(order);

        // Create order items for each cart item and save them to the database
        List<OrderItem> orderItems = new ArrayList<>();
        for(CartItem item : cartItems) {
            BigDecimal itemTotal = pricedItemTotals.get(item.getId());
            BigDecimal unitPrice = pricedItemUnitPrices.get(item.getId());

            OrderItem orderItem = OrderItem.builder()
                    .order(savedOrder)
                    .quantity(item.getQuantity())
                    .productName(item.getProductVariant().getProduct().getName())
                    .productVariant(item.getProductVariant())
                    .variantInfo(item.getProductVariant().getColor() + " / " + item.getProductVariant().getSize())
                    .originalPrice(item.getProductVariant().getPrice())
                    .unitPrice(unitPrice)
                    .totalPrice(itemTotal)
                    .build();

            orderItems.add(orderItemRepository.save(orderItem));
        }
        savedOrder.setOrderItems(orderItems);

        String transactionCode = (isVnPay ? "VNPAY-" : "FWPT1-") + savedOrder.getId();
        String requestId = isVnPay
                ? savedOrder.getId() + "_" + System.currentTimeMillis()
                : null;
        PaymentTransaction paymentTransaction = PaymentTransaction.builder()
                .amount(totalAmount)
                .order(savedOrder)
                .paymentMethod(paymentMethod)
                .transactionCode(transactionCode)
                .status(TransactionStatus.PENDING)
                .gatewayResponse(null)
                .paidAt(null)
                .requestId(requestId)
                .payUrl(null)
                .build();

        if (isVnPay) {
            paymentTransaction.setPayUrl(
                    vnPayService.createVnPayPayment(savedOrder, paymentTransaction, httpRequest));
            paymentTransactionRepository.save(paymentTransaction);
        } else {
            paymentTransactionRepository.save(paymentTransaction);
            cartService.clear();
        }

        // Chỉ áp dụng và trừ lượt Voucher khi Voucher là nguồn giảm giá cao hơn được chọn
        if (useVoucher) {
            voucherService.applyVoucherForOrder(request.getVoucherCode().trim(), user, savedOrder, subtotal, isCod);
        }

        OrderResponse response = toEnrichedOrderResponse(savedOrder);
        response.setPaymentUrl(paymentTransaction.getPayUrl());
        return response;
    }

    private BigDecimal calculateOrderOfferDiscount(Long offerId, BigDecimal subtotal) {
        if (offerId == null) {
            return BigDecimal.ZERO;
        }

        SpecialOffer offer = specialOfferRepository.findById(offerId)
                .orElseThrow(SpecialOfferNotFoundException::new);
        if (!"ORDER".equalsIgnoreCase(offer.getOfferType())) {
            throw new AppException("Only ORDER type offers can be applied during checkout.");
        }

        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        if (!Boolean.TRUE.equals(offer.getIsActive())
                || offer.getStartDate() == null
                || offer.getEndDate() == null
                || now.isBefore(offer.getStartDate())
                || now.isAfter(offer.getEndDate())) {
            throw new AppException("The selected offer is inactive or outside its validity period.");
        }

        if (offer.getMinOrderAmount() != null
                && subtotal.compareTo(offer.getMinOrderAmount()) < 0) {
            throw new AppException("The order subtotal does not meet the minimum amount for this offer.");
        }

        BigDecimal discountAmount = offer.getDiscountAmount();
        if (discountAmount == null || discountAmount.compareTo(BigDecimal.ZERO) <= 0) {
            Integer discountPercent = offer.getDiscountPercent();
            if (discountPercent == null || discountPercent <= 0) {
                throw new AppException("The selected offer has no valid discount configured.");
            }
            discountAmount = subtotal
                    .multiply(BigDecimal.valueOf(discountPercent))
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }

        if (offer.getMaxDiscountAmount() != null) {
            discountAmount = discountAmount.min(offer.getMaxDiscountAmount());
        }

        return discountAmount.max(BigDecimal.ZERO).min(subtotal);
    }

    private void decreaseStock(List<CartItem> cartItems) {
        Map<Long, Integer> quantitiesByVariant = new HashMap<>();

        for (CartItem item : cartItems) {
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new AppException(ErrorCode.INSUFFICIENT_STOCK);
            }

            Long variantId = item.getProductVariant().getId();
            quantitiesByVariant.merge(variantId, item.getQuantity(), Integer::sum);
        }

        List<ProductVariant> lockedVariants =
                productVariantRepository.findAllByIdInForUpdate(quantitiesByVariant.keySet());

        Map<Long, ProductVariant> variantsById = lockedVariants.stream()
                .collect(Collectors.toMap(ProductVariant::getId, variant -> variant));

        for (Map.Entry<Long, Integer> entry : quantitiesByVariant.entrySet()) {
            ProductVariant variant = variantsById.get(entry.getKey());
            if (variant == null) {
                throw new AppException(ErrorCode.PRODUCT_VARIANT_NOT_FOUND);
            }

            Integer stock = variant.getStockQuantity();
            if (stock == null || stock < entry.getValue()) {
                throw new AppException(ErrorCode.INSUFFICIENT_STOCK);
            }
        }

        for (Map.Entry<Long, Integer> entry : quantitiesByVariant.entrySet()) {
            ProductVariant variant = variantsById.get(entry.getKey());
            variant.setStockQuantity(variant.getStockQuantity() - entry.getValue());
        }
    }

    /**
     * Cập nhật trạng thái đơn hàng và phát sự kiện OrderStatusChangedEvent để gửi thông báo realtime.
     */
    public OrderResponse updateStatus(Long orderId, OrderStatus status) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(OrderNotFoundException::new);

        validateOrderStatusTransition(order, status);

        if (status == OrderStatus.CANCELLED) {
            cancelOrder(order);
        } else if (status == OrderStatus.DELIVERED
                && order.getPaymentStatus() == PaymentStatus.PENDING_COD) {
            PaymentTransaction transaction = paymentTransactionRepository
                    .findFirstByOrderIdAndPaymentMethodCode(orderId, "FWDEMO1_COD")
                    .orElseThrow(() -> new IllegalStateException(
                            "Không tìm thấy giao dịch COD của đơn hàng " + order.getOrderCode()));

            order.setPaymentStatus(PaymentStatus.PAID);
            order.setOrderStatus(OrderStatus.DELIVERED);

            // Xác nhận thanh toán thành công cho đơn COD: Chính thức tính lượt dùng voucher
            voucherService.confirmVoucherPayment(order);

            if (transaction.getStatus() == TransactionStatus.PENDING) {
                transaction.setStatus(TransactionStatus.SUCCESS);
                transaction.setPaidAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
                paymentTransactionRepository.save(transaction);
            }
        } else {
            order.setOrderStatus(status);
        }
        Order saved = orderRepository.save(order);

        if (saved.getUser() != null && saved.getUser().getUsername() != null) {
            events.publishEvent(new OrderStatusChangedEvent(
                    saved.getId(),
                    saved.getUser().getUsername(),
                    status.name()
            ));
        }

        return orderMapper.toOrderResponse(saved);
    }

    private void validateOrderStatusTransition(Order order, OrderStatus targetStatus) {
        OrderStatus currentStatus = order.getOrderStatus();

        if (targetStatus == currentStatus) {
            throw new AppException(ErrorCode.ORDER_STATUS_NOT_CHANGED);
        }

        if (currentStatus == OrderStatus.PENDING_PAYMENT) {
            throw new AppException(ErrorCode.ORDER_PENDING_PAYMENT_CANNOT_BE_UPDATED);
        }

        if (currentStatus == OrderStatus.DELIVERED
                || currentStatus == OrderStatus.CANCELLED
                || currentStatus == OrderStatus.RETURNED) {
            throw new AppException(ErrorCode.ORDER_ALREADY_FINISHED);
        }

        if (targetStatus == OrderStatus.PROCESSING
                || targetStatus == OrderStatus.PENDING_PAYMENT
                || targetStatus == OrderStatus.RETURNED) {
            throw new AppException(ErrorCode.ORDER_STATUS_TARGET_NOT_ALLOWED);
        }

        if (targetStatus == OrderStatus.SHIPPING) {
            if (currentStatus != OrderStatus.PROCESSING) {
                throw new AppException(ErrorCode.ORDER_CANNOT_SHIPPING);
            }
            if (order.getPaymentStatus() != PaymentStatus.PAID
                    && order.getPaymentStatus() != PaymentStatus.PENDING_COD) {
                throw new AppException(ErrorCode.ORDER_PAYMENT_NOT_READY_FOR_SHIPPING);
            }
            return;
        }

        if (targetStatus == OrderStatus.DELIVERED) {
            if (currentStatus != OrderStatus.SHIPPING) {
                throw new AppException(ErrorCode.ORDER_CANNOT_DELIVERED);
            }
            if (order.getPaymentStatus() != PaymentStatus.PAID
                    && order.getPaymentStatus() != PaymentStatus.PENDING_COD) {
                throw new AppException(ErrorCode.ORDER_PAYMENT_NOT_READY_FOR_DELIVERY);
            }
            return;
        }

        if (targetStatus == OrderStatus.CANCELLED) {
            boolean isCod = order.getPaymentStatus() == PaymentStatus.PENDING_COD;
            if (!isCod) {
                throw new AppException(ErrorCode.ORDER_CANCEL_ONLY_COD);
            }
            if (currentStatus != OrderStatus.PROCESSING) {
                throw new AppException(ErrorCode.ORDER_COD_CANCEL_ONLY_PROCESSING);
            }
        }
    }

    private void cancelOrder(Order order) {
        List<OrderItem> orderItems = orderItemRepository.findAllByOrderId(order.getId());
        for (OrderItem item : orderItems) {
            ProductVariant variant = productVariantRepository.findById(
                            item.getProductVariant().getId())
                    .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_VARIANT_NOT_FOUND));
            variant.setStockQuantity(variant.getStockQuantity() + item.getQuantity());
        }

        PaymentTransaction transaction = paymentTransactionRepository
                .findFirstByOrderIdAndPaymentMethodCode(order.getId(), "FWDEMO1_COD")
                .orElseThrow(() -> new IllegalStateException(
                        "Không tìm thấy giao dịch COD của đơn hàng " + order.getOrderCode()));

        transaction.setStatus(TransactionStatus.FAILED);
        paymentTransactionRepository.save(transaction);

        // Rollback hoàn lại lượt dùng voucher (nếu đơn có áp dụng voucher)
        voucherService.rollbackVoucher(order);
        order.setPaymentStatus(PaymentStatus.FAILED);
        order.setOrderStatus(OrderStatus.CANCELLED);
    }
}
