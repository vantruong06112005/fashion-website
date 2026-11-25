package iuh.fit.fashionwebsite.service.returns;

import iuh.fit.fashionwebsite.dto.response.ReturnRequestCustomerRiskStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestFinancialStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestOverviewStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestProductStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestReasonStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestSlaStatisticsResponse;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.OrderItem;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.entity.ReturnRequest;
import iuh.fit.fashionwebsite.entity.ReturnRequestHoliday;
import iuh.fit.fashionwebsite.entity.ReturnRequestItem;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestErrorCode;
import iuh.fit.fashionwebsite.repository.OrderRepository;
import iuh.fit.fashionwebsite.repository.ReturnRequestHolidayRepository;
import iuh.fit.fashionwebsite.repository.ReturnRequestItemRepository;
import iuh.fit.fashionwebsite.repository.ReturnRequestRepository;
import iuh.fit.fashionwebsite.service.returns.impl.ReturnRequestStatisticsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Lớp kiểm thử đơn vị (Unit Test) cho {@link ReturnRequestStatisticsServiceImpl}.
 * Xác minh độ chính xác của toàn bộ 6 góc nhìn thống kê trả hàng &amp; hoàn tiền:
 * tổng quan KPI &amp; backlog, tài chính &amp; Reverse Logistics, cơ cấu lý do &amp; độ lệch kiểm định,
 * top biến thể &amp; thu hồi tồn kho, hiệu suất SLA 2 ngày làm việc và cảnh báo rủi ro khách hàng.
 */
@ExtendWith(MockitoExtension.class)
class ReturnRequestStatisticsServiceTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    // Cố định đồng hồ tại 2026-11-25 17:00 giờ Việt Nam (10:00Z).
    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-11-25T10:00:00Z"),
            VN_ZONE
    );

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private ReturnRequestItemRepository returnRequestItemRepository;
    @Mock private ReturnRequestHolidayRepository returnRequestHolidayRepository;
    @Mock private OrderRepository orderRepository;

    private ReturnRefundCalculator returnRefundCalculator;
    private ReturnRequestStatisticsService service;

    @BeforeEach
    void setUp() {
        returnRefundCalculator = new ReturnRefundCalculator();
        service = new ReturnRequestStatisticsServiceImpl(
                returnRequestRepository,
                returnRequestItemRepository,
                returnRequestHolidayRepository,
                orderRepository,
                returnRefundCalculator,
                FIXED_CLOCK
        );
    }

    @Test
    void getOverviewStatisticsCalculatesReturnRateIncludingReturnedOrdersAndLiveBacklog() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 11, 25);

        Order order1 = Order.builder().id(101L).orderStatus(OrderStatus.RETURNED)
                .deliveredAt(LocalDateTime.of(2026, 11, 5, 10, 0)).totalAmount(new BigDecimal("500000")).build();
        Order order2 = Order.builder().id(102L).orderStatus(OrderStatus.DELIVERED)
                .deliveredAt(LocalDateTime.of(2026, 11, 10, 14, 0)).totalAmount(new BigDecimal("500000")).build();
        Order order3 = Order.builder().id(103L).orderStatus(OrderStatus.DELIVERED)
                .deliveredAt(LocalDateTime.of(2026, 11, 12, 9, 0)).totalAmount(new BigDecimal("500000")).build();
        Order order4 = Order.builder().id(104L).orderStatus(OrderStatus.DELIVERED)
                .deliveredAt(LocalDateTime.of(2026, 11, 15, 16, 0)).totalAmount(new BigDecimal("500000")).build();
        Order cancelledOrder = Order.builder().id(105L).orderStatus(OrderStatus.CANCELLED)
                .deliveredAt(LocalDateTime.of(2026, 11, 16, 16, 0)).totalAmount(new BigDecimal("500000")).build();

        ReturnRequest rr1a = ReturnRequest.builder().id(1L).order(order1).status(ReturnRequestStatus.REFUNDED)
                .refundAmount(new BigDecimal("300000")).build();
        ReturnRequest rr1b = ReturnRequest.builder().id(2L).order(order1).status(ReturnRequestStatus.INSPECTING).build();
        ReturnRequest rrCancelled = ReturnRequest.builder().id(3L).order(order2).status(ReturnRequestStatus.CANCELLED).build();
        ReturnRequest rrRejected = ReturnRequest.builder().id(4L).order(order3).status(ReturnRequestStatus.REJECTED).build();

        when(returnRequestRepository.findByCreatedAtRangeWithDetails(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(rr1a, rr1b, rrCancelled, rrRejected));
        when(orderRepository.findByDeliveredAtGreaterThanEqualAndDeliveredAtLessThan(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(order1, order2, order3, order4, cancelledOrder));
        when(returnRequestRepository.findRefundedInRange(
                eq(ReturnRequestStatus.REFUNDED), eq(from.atStartOfDay()), eq(to.plusDays(1).atStartOfDay())))
                .thenReturn(List.of(rr1a));
        when(returnRequestRepository.countByStatusGroup()).thenReturn(List.of(
                new Object[]{ReturnRequestStatus.PENDING_APPROVAL, 4L},
                new Object[]{ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY, 3L},
                new Object[]{ReturnRequestStatus.INSPECTING, 2L},
                new Object[]{ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK, 1L},
                new Object[]{ReturnRequestStatus.WAITING_REFUND, 5L}
        ));
        when(returnRequestRepository.countActiveOverdueRequests(any())).thenReturn(2L);
        when(returnRequestRepository.countDormantReviewRequests()).thenReturn(1L);

        ReturnRequestOverviewStatisticsResponse result = service.getOverviewStatistics(from, to);

        assertEquals(from, result.getFrom());
        assertEquals(to, result.getTo());
        assertEquals(4L, result.getTotalReturnRequests());
        // Chỉ order1, order2, order3, order4 là DELIVERED/RETURNED (bỏ cancelledOrder) -> 4 đơn.
        assertEquals(4L, result.getDeliveredOrderCount());
        // Chỉ order1 có phiếu hợp lệ (rr1a, rr1b đếm 1 đơn duy nhất; bỏ rrCancelled, rrRejected) -> 1/4 = 25.0%.
        assertEquals(1L, result.getReturnedOrderCount());
        assertEquals(25.0, result.getOrderReturnRate());
        assertEquals(1L, result.getRefundedRequestCount());
        assertEquals(new BigDecimal("300000"), result.getTotalRefundedAmount());

        assertEquals(4L, result.getPendingApprovalCount());
        assertEquals(3L, result.getWaitingDeliveryCount());
        assertEquals(2L, result.getInspectingCount());
        assertEquals(1L, result.getWaitingCustomerFeedbackCount());
        assertEquals(5L, result.getWaitingRefundCount());
        assertEquals(2L, result.getActiveOverdueCount());
        assertEquals(1L, result.getDormantOver30DaysCount());
    }

    @Test
    void getFinancialStatisticsComputesReverseLogisticsLossAndTimelineZeroFillAcrossPeriods() {
        LocalDate from = LocalDate.of(2026, 11, 23);
        LocalDate to = LocalDate.of(2026, 11, 25);

        // Phiếu 1 (Đổi ý): hàng 300k, GHN 30k, thu lại khách 30k -> hoàn 270k, Shop bù lỗ 0đ.
        ReturnRequest changeOfMind = ReturnRequest.builder()
                .id(1L)
                .status(ReturnRequestStatus.REFUNDED)
                .itemsRefundAmount(new BigDecimal("300000"))
                .returnShippingFee(new BigDecimal("30000"))
                .ghnShippingFee(new BigDecimal("30000"))
                .refundAmount(new BigDecimal("270000"))
                .refundedAt(LocalDateTime.of(2026, 11, 25, 9, 0))
                .build();

        // Phiếu 2 (Hàng lỗi): hàng 500k, GHN 35k, khách miễn phí ship 0đ -> hoàn 500k, Shop bù lỗ 35k.
        ReturnRequest defective = ReturnRequest.builder()
                .id(2L)
                .status(ReturnRequestStatus.REFUNDED)
                .itemsRefundAmount(new BigDecimal("500000"))
                .returnShippingFee(BigDecimal.ZERO)
                .ghnShippingFee(new BigDecimal("35000"))
                .refundAmount(new BigDecimal("500000"))
                .refundedAt(LocalDateTime.of(2026, 11, 25, 15, 0))
                .build();

        Order d1 = Order.builder().id(1L).orderStatus(OrderStatus.DELIVERED)
                .deliveredAt(LocalDateTime.of(2026, 11, 23, 12, 0)).totalAmount(new BigDecimal("4000000")).build();
        Order d2 = Order.builder().id(2L).orderStatus(OrderStatus.RETURNED)
                .deliveredAt(LocalDateTime.of(2026, 11, 25, 12, 0)).totalAmount(new BigDecimal("6000000")).build();

        when(returnRequestRepository.findRefundedInRange(
                eq(ReturnRequestStatus.REFUNDED), eq(from.atStartOfDay()), eq(to.plusDays(1).atStartOfDay())))
                .thenReturn(List.of(changeOfMind, defective));
        when(orderRepository.findByDeliveredAtGreaterThanEqualAndDeliveredAtLessThan(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(d1, d2));

        ReturnRequestFinancialStatisticsResponse dayResp = service.getFinancialStatistics("day", from, to);

        assertEquals("day", dayResp.getPeriod());
        assertEquals(2L, dayResp.getTotalRefundedRequests());
        assertEquals(new BigDecimal("800000"), dayResp.getTotalItemsRefundAmount());
        assertEquals(new BigDecimal("770000"), dayResp.getTotalRefundAmount());
        assertEquals(new BigDecimal("30000"), dayResp.getTotalCustomerShippingFeeDeducted());
        assertEquals(new BigDecimal("65000"), dayResp.getTotalGhnReturnShippingFee());
        assertEquals(new BigDecimal("35000"), dayResp.getTotalShopSubsidizedShippingFee());
        assertEquals(new BigDecimal("10000000"), dayResp.getGrossDeliveredRevenue());
        assertEquals(new BigDecimal("9230000"), dayResp.getNetRevenueAfterRefund());
        assertEquals(7.7, dayResp.getRefundToRevenueRatio());

        // Đủ 3 ngày: 2026-11-23, 2026-11-24 (0đ), 2026-11-25.
        assertEquals(3, dayResp.getPoints().size());
        assertEquals("2026-11-24", dayResp.getPoints().get(1).getLabel());
        assertEquals(0L, dayResp.getPoints().get(1).getRefundedRequestCount());
        assertEquals(BigDecimal.ZERO, dayResp.getPoints().get(1).getRefundAmount());
        assertEquals("2026-11-25", dayResp.getPoints().get(2).getLabel());
        assertEquals(new BigDecimal("35000"), dayResp.getPoints().get(2).getShopSubsidizedShippingFee());

        // Kiểm tra gom nhóm theo week và month trên cùng bộ dữ liệu.
        ReturnRequestFinancialStatisticsResponse weekResp = service.getFinancialStatistics("WEEK", from, to);
        assertEquals("week", weekResp.getPeriod());
        assertEquals(1, weekResp.getPoints().size());
        assertEquals("2026-11-23", weekResp.getPoints().get(0).getLabel());

        ReturnRequestFinancialStatisticsResponse monthResp = service.getFinancialStatistics("month", from, to);
        assertEquals("month", monthResp.getPeriod());
        assertEquals(1, monthResp.getPoints().size());
        assertEquals("2026-11", monthResp.getPoints().get(0).getLabel());
    }

    @Test
    void getReasonStatisticsCalculatesReasonBreakdownAndInspectionDiscrepancies() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 11, 25);

        ReturnRequest r1 = ReturnRequest.builder()
                .id(1L).reason("DEFECTIVE").status(ReturnRequestStatus.REFUNDED)
                .refundAmount(new BigDecimal("250000"))
                .inspectedAt(LocalDateTime.of(2026, 11, 10, 11, 0))
                .items(List.of(ReturnRequestItem.builder().quantity(2).acceptedQuantity(1).build()))
                .build();
        ReturnRequest r2 = ReturnRequest.builder()
                .id(2L).reason("WRONG_ITEM").status(ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK)
                .proposedChangeOfMind(true)
                .inspectedAt(LocalDateTime.of(2026, 11, 11, 11, 0))
                .items(List.of(ReturnRequestItem.builder().quantity(1).acceptedQuantity(1).build()))
                .build();
        ReturnRequest r3 = ReturnRequest.builder()
                .id(3L).reason("CHANGE_OF_MIND").status(ReturnRequestStatus.REJECTED)
                .inspectedAt(LocalDateTime.of(2026, 11, 12, 11, 0))
                .build();
        ReturnRequest r4 = ReturnRequest.builder()
                .id(4L).reason("DEFECTIVE").status(ReturnRequestStatus.REJECTED)
                .inspectedAt(null)
                .build();

        when(returnRequestRepository.findByCreatedAtRangeWithDetails(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(r1, r2, r3, r4));

        ReturnRequestReasonStatisticsResponse result = service.getReasonStatistics(from, to);

        assertEquals(4L, result.getTotalRequests());
        assertEquals(1L, result.getPendingReclassifyToChangeOfMindCount());
        assertEquals(1L, result.getRejectedAfterInspectionCount());
        assertEquals(1L, result.getRejectedBeforeInspectionCount());
        assertEquals(1L, result.getPartialAcceptanceCount());

        assertEquals(3, result.getReasons().size());
        assertEquals("DEFECTIVE", result.getReasons().get(0).getReasonCode());
        assertEquals(2L, result.getReasons().get(0).getRequestCount());
        assertEquals(50.0, result.getReasons().get(0).getPercentage());
        assertEquals(1L, result.getReasons().get(0).getRefundedCount());
        assertEquals(new BigDecimal("250000"), result.getReasons().get(0).getTotalRefundAmount());
    }

    @Test
    void getProductStatisticsRanksVariantsAndSeparatesWriteOffFromPendingRestock() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 11, 25);

        Product shirt = Product.builder().id(10L).name("Áo sơ mi Oxford").build();
        ProductVariant sizeXl = ProductVariant.builder().id(100L).product(shirt).sku("OXF-WHT-XL")
                .color("Trắng").size("XL").build();
        ProductVariant sizeM = ProductVariant.builder().id(101L).product(shirt).sku("OXF-WHT-M")
                .color("Trắng").size("M").build();

        OrderItem oiXl = OrderItem.builder().id(1000L).productVariant(sizeXl).productName("Áo sơ mi Oxford").build();
        OrderItem oiM = OrderItem.builder().id(1001L).productVariant(sizeM).productName("Áo sơ mi Oxford").build();

        // Phiếu 1 đã chốt nhập kho (restockedAt != null): nhận 4 chiếc hoàn 400k, chỉ bán lại được 3 chiếc -> 1 chiếc write-off (100k).
        ReturnRequest rrRestocked = ReturnRequest.builder()
                .id(1L).reason("DEFECTIVE").status(ReturnRequestStatus.REFUNDED)
                .inspectedAt(LocalDateTime.of(2026, 11, 10, 10, 0))
                .restockedAt(LocalDateTime.of(2026, 11, 11, 10, 0))
                .build();
        ReturnRequestItem item1 = ReturnRequestItem.builder()
                .id(11L).returnRequest(rrRestocked).orderItem(oiXl).oldVariant(sizeXl)
                .quantity(4).acceptedQuantity(4).restockedQuantity(3)
                .itemRefundAmount(new BigDecimal("400000")).build();

        // Phiếu 2 đã kiểm định xong (accepted 2) nhưng chưa nhập kho (restockedAt == null) -> pendingRestockUnits = 2.
        ReturnRequest rrPendingRestock = ReturnRequest.builder()
                .id(2L).reason("WRONG_ITEM").status(ReturnRequestStatus.WAITING_REFUND)
                .inspectedAt(LocalDateTime.of(2026, 11, 15, 10, 0))
                .restockedAt(null)
                .build();
        ReturnRequestItem item2 = ReturnRequestItem.builder()
                .id(12L).returnRequest(rrPendingRestock).orderItem(oiM).oldVariant(sizeM)
                .quantity(2).acceptedQuantity(2).restockedQuantity(0)
                .itemRefundAmount(new BigDecimal("200000")).build();

        when(returnRequestItemRepository.findItemsForProductStatistics(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay(), ReturnRequestStatus.CANCELLED))
                .thenReturn(List.of(item1, item2));
        when(returnRequestItemRepository.sumDeliveredUnitsByVariantIdsInRange(
                eq(List.of(100L, 101L)), any(), eq(from.atStartOfDay()), eq(to.plusDays(1).atStartOfDay())))
                .thenReturn(List.of(
                        new Object[]{100L, 20L},
                        new Object[]{101L, 50L}
                ));

        ReturnRequestProductStatisticsResponse result = service.getProductStatistics(10, from, to);

        assertEquals(6L, result.getTotalRequestedUnits());
        assertEquals(6L, result.getTotalAcceptedUnits());
        assertEquals(3L, result.getTotalRestockedUnits());
        assertEquals(1L, result.getConfirmedWriteOffUnits());
        assertEquals(2L, result.getPendingRestockUnits());
        assertEquals(new BigDecimal("100000"), result.getEstimatedWriteOffValue());
        assertEquals(50.0, result.getRestockRecoveryRate());

        assertEquals(2, result.getTopReturnedVariants().size());
        ReturnRequestProductStatisticsResponse.ReturnedVariantItem top1 = result.getTopReturnedVariants().get(0);
        assertEquals(100L, top1.getVariantId());
        assertEquals("XL", top1.getSize());
        assertEquals(4L, top1.getReturnedUnits());
        assertEquals(20L, top1.getSoldUnitsInPeriod());
        assertEquals(20.0, top1.getVariantReturnRate());
        assertEquals("DEFECTIVE", top1.getTopReason());
    }

    @Test
    void getSlaPerformanceStatisticsEvaluatesWorkingDayDeadlinesAndAverageTurnaroundHours() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 11, 25);

        // Thứ Hai 09/11/2026 10:00 -> Hạn 2 ngày làm việc là 17:00 ngày Thứ Tư 11/11/2026.
        // Nếu thêm ngày nghỉ lễ 11/11/2026 -> Hạn tự động dời sang 17:00 ngày Thứ Năm 12/11/2026.
        ReturnRequestHoliday extraHoliday = ReturnRequestHoliday.builder()
                .holidayDate(LocalDate.of(2026, 11, 11)).name("Ngày nghỉ nội bộ").build();

        // Phiếu 1: Đúng hạn nhờ có ngày nghỉ lễ 11/11 (duyệt lúc 12/11 16:00).
        ReturnRequest onTime = ReturnRequest.builder()
                .id(1L)
                .status(ReturnRequestStatus.REFUNDED)
                .approvedAt(LocalDateTime.of(2026, 11, 12, 16, 0)) // 78h
                .handedOverAt(LocalDateTime.of(2026, 11, 13, 10, 0))
                .receivedAt(LocalDateTime.of(2026, 11, 14, 10, 0)) // 24h
                .inspectedAt(LocalDateTime.of(2026, 11, 14, 14, 0)) // 4h (trong 2 ngày làm việc)
                .refundEligibleAt(LocalDateTime.of(2026, 11, 14, 14, 0))
                .refundedAt(LocalDateTime.of(2026, 11, 16, 14, 0)) // 48h (hạn là 17:00 18/11)
                .completedAt(LocalDateTime.of(2026, 11, 16, 14, 0)) // 172h
                .isOverdue(false)
                .build();
        onTime.setCreatedAt(LocalDateTime.of(2026, 11, 9, 10, 0));

        // Phiếu 2: Tạo 02/11 09:00, duyệt 05/11 10:00 (hạn là 04/11 17:00 -> trễ khâu duyệt dù hiện tại đã hết cờ isOverdue).
        ReturnRequest breachedApproval = ReturnRequest.builder()
                .id(2L)
                .status(ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY)
                .approvedAt(LocalDateTime.of(2026, 11, 5, 10, 0)) // 73h
                .previousHandoverDeadline(LocalDateTime.of(2026, 11, 12, 10, 0))
                .isOverdue(false)
                .build();
        breachedApproval.setCreatedAt(LocalDateTime.of(2026, 11, 2, 9, 0));

        when(returnRequestRepository.findByCreatedAtRangeWithDetails(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(onTime, breachedApproval));
        when(returnRequestHolidayRepository.findAllByHolidayDateBetweenOrderByHolidayDateAsc(
                from.minusDays(15), to.plusDays(30)))
                .thenReturn(List.of(extraHoliday));

        ReturnRequestSlaStatisticsResponse result = service.getSlaPerformanceStatistics(from, to);

        assertEquals(2L, result.getTotalRequests());
        assertEquals(8, result.getStatusBreakdown().size());
        assertEquals(1L, result.getStatusCounts().get(ReturnRequestStatus.REFUNDED));
        assertEquals(1L, result.getStatusCounts().get(ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY));
        assertEquals(75.5, result.getAvgApprovalHours()); // (78 + 73) / 2
        assertEquals(24.0, result.getAvgReturnDeliveryHours());
        assertEquals(4.0, result.getAvgInspectionHours());
        assertEquals(48.0, result.getAvgRefundExecutionHours());
        assertEquals(172.0, result.getAvgEndToEndResolutionHours());

        assertEquals(0L, result.getCurrentlyOverdueCount());
        assertEquals(1L, result.getBreachedApprovalSlaCount());
        assertEquals(0L, result.getBreachedInspectionSlaCount());
        assertEquals(0L, result.getBreachedRefundSlaCount());
        assertEquals(1L, result.getTotalSlaBreachedRequests());
        assertEquals(50.0, result.getSlaComplianceRate());
        assertEquals(1L, result.getHandoverExtendedCount());
    }

    @Test
    void getCustomerRiskStatisticsFlagsHighFrequencyCustomersAndUsesAllTimeDenominatorFallback() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 11, 25);

        User riskyUser = User.builder().id(77L).username("khach_hay_tra").fullname("Nguyễn Thị B")
                .email("b@example.com").phone("0909111222").build();
        User normalUser = User.builder().id(88L).username("khach_binh_thuong").build();

        ReturnRequest r1 = ReturnRequest.builder().id(1L).user(riskyUser).status(ReturnRequestStatus.REFUNDED)
                .refundAmount(new BigDecimal("450000")).proposedChangeOfMind(true).build();
        ReturnRequest r2 = ReturnRequest.builder().id(2L).user(riskyUser).status(ReturnRequestStatus.REJECTED).build();
        ReturnRequest r3 = ReturnRequest.builder().id(3L).user(normalUser).status(ReturnRequestStatus.REFUNDED)
                .refundAmount(new BigDecimal("100000")).build();

        when(returnRequestRepository.findByCreatedAtRangeWithDetails(
                from.atStartOfDay(), to.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(r1, r2, r3));
        // Khách mua đơn ở tháng trước (trong kỳ = 0), nhưng toàn thời gian đã giao 4 đơn -> fallback lấy 4.
        when(returnRequestRepository.countDeliveredOrdersByUserIdsInRange(
                eq(List.of(77L)), any(), eq(from.atStartOfDay()), eq(to.plusDays(1).atStartOfDay())))
                .thenReturn(List.of());
        when(returnRequestRepository.countAllTimeDeliveredOrdersByUserIds(eq(List.of(77L)), any()))
                .thenReturn(List.<Object[]>of(new Object[]{77L, 4L}));

        ReturnRequestCustomerRiskStatisticsResponse result = service.getCustomerRiskStatistics(2, 10, from, to);

        assertEquals(1L, result.getFlaggedCustomerCount());
        assertEquals(1, result.getCustomers().size());
        ReturnRequestCustomerRiskStatisticsResponse.CustomerRiskItem item = result.getCustomers().get(0);
        assertEquals(77L, item.getUserId());
        assertEquals(4L, item.getDeliveredOrderCount());
        assertEquals(2L, item.getTotalReturnRequests());
        assertEquals(1L, item.getRefundedRequestCount());
        assertEquals(1L, item.getRejectedRequestCount());
        assertEquals(1L, item.getDiscrepancyCount());
        assertEquals(50.0, item.getPersonalReturnRate());
        assertEquals(new BigDecimal("450000"), item.getTotalRefundedAmount());
    }

    @Test
    void throwsAppExceptionWhenDateRangeOrPeriodIsInvalid() {
        AppException invalidRange = assertThrows(AppException.class, () ->
                service.getOverviewStatistics(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 1)));
        assertEquals(ReturnRequestErrorCode.INVALID_STATISTICS_DATE_RANGE, invalidRange.getErrorCode());

        AppException futureDate = assertThrows(AppException.class, () ->
                service.getReasonStatistics(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 26)));
        assertEquals(ReturnRequestErrorCode.FUTURE_STATISTICS_DATE_NOT_ALLOWED, futureDate.getErrorCode());

        AppException invalidPeriod = assertThrows(AppException.class, () ->
                service.getFinancialStatistics("quarter", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 25)));
        assertEquals(ReturnRequestErrorCode.INVALID_STATISTICS_PERIOD, invalidPeriod.getErrorCode());
    }
}
