package iuh.fit.fashionwebsite.service.returns.impl;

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
import iuh.fit.fashionwebsite.service.returns.ReturnRefundCalculator;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestStatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Service triển khai toàn bộ logic tổng hợp số liệu thống kê cho module Trả hàng &amp; Hoàn tiền.
 * Toàn bộ hàm chạy ở chế độ {@code @Transactional(readOnly = true)}, tận dụng trực tiếp các trường
 * tài chính, trạng thái, tồn kho và mốc SLA đã lưu sẵn trong {@code return_requests} và {@code return_request_items}.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReturnRequestStatisticsServiceImpl implements ReturnRequestStatisticsService {

    // Bao gồm cả OrderStatus.RETURNED vì đơn đã giao thành công khi hoàn đủ 100% ở GĐ 5 sẽ được chuyển sang RETURNED;
    // nếu chỉ lọc DELIVERED sẽ làm thiếu mẫu số tổng đơn đã giao và doanh thu giao hàng gộp.
    private static final List<OrderStatus> DELIVERED_ORDER_STATUSES = List.of(
            OrderStatus.DELIVERED,
            OrderStatus.RETURNED
    );

    // Các trạng thái kết thúc vòng đời phiếu dùng để loại trừ khi đếm backlog quá hạn đang tồn đọng.
    private static final List<ReturnRequestStatus> TERMINAL_STATUSES = List.of(
            ReturnRequestStatus.REFUNDED,
            ReturnRequestStatus.REJECTED,
            ReturnRequestStatus.CANCELLED
    );

    // Chuẩn hóa nhãn hiển thị tiếng Việt theo đúng 3 mã lý do quy định trong hệ thống.
    private static final Map<String, String> REASON_DISPLAY_NAMES = Map.of(
            "DEFECTIVE", "Sản phẩm lỗi",
            "WRONG_ITEM", "Giao sai sản phẩm",
            "CHANGE_OF_MIND", "Khách đổi ý"
    );

    private static final List<String> STANDARD_REASON_ORDER = List.of(
            "DEFECTIVE",
            "WRONG_ITEM",
            "CHANGE_OF_MIND"
    );

    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnRequestItemRepository returnRequestItemRepository;
    private final ReturnRequestHolidayRepository returnRequestHolidayRepository;
    private final OrderRepository orderRepository;
    private final ReturnRefundCalculator returnRefundCalculator;
    private final Clock returnRequestClock;

    /**
     * Chức năng: Tính toán các KPI tổng quan trong kỳ và bức tranh tồn đọng vận hành thời gian thực toàn hệ thống.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestOverviewStatisticsResponse} chứa KPI kỳ và backlog 5 hàng đợi xử lý.
     */
    @Override
    public ReturnRequestOverviewStatisticsResponse getOverviewStatistics(LocalDate from, LocalDate to) {
        DateRange range = resolveDateRange(from, to);

        List<ReturnRequest> requestsInPeriod = returnRequestRepository.findByCreatedAtRangeWithDetails(
                range.start(), range.endExclusive());
        List<Order> deliveredOrdersInPeriod = getDeliveredOrdersInRange(range);
        List<ReturnRequest> refundedInPeriod = returnRequestRepository.findRefundedInRange(
                ReturnRequestStatus.REFUNDED, range.start(), range.endExclusive());

        long totalReturnRequests = requestsInPeriod.size();
        long deliveredOrderCount = deliveredOrdersInPeriod.size();

        // Đếm theo từng đơn hàng gốc duy nhất (DISTINCT orderId) và bỏ qua phiếu đã hủy/từ chối để tránh thổi phồng tỷ lệ trả hàng.
        long returnedOrderCount = requestsInPeriod.stream()
                .filter(r -> r.getOrder() != null && r.getOrder().getId() != null)
                .filter(r -> r.getStatus() != ReturnRequestStatus.CANCELLED
                        && r.getStatus() != ReturnRequestStatus.REJECTED)
                .map(r -> r.getOrder().getId())
                .distinct()
                .count();

        double orderReturnRate = calculatePercentage(returnedOrderCount, deliveredOrderCount);
        long refundedRequestCount = refundedInPeriod.size();
        BigDecimal totalRefundedAmount = refundedInPeriod.stream()
                .map(r -> nonNullAmount(r.getRefundAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Snapshot backlog hiện tại toàn hệ thống giúp nhân viên điều phối công việc ngay trong ngày.
        Map<ReturnRequestStatus, Long> liveStatusCounts = loadLiveStatusCounts();
        long activeOverdueCount = returnRequestRepository.countActiveOverdueRequests(TERMINAL_STATUSES);
        long dormantOver30DaysCount = returnRequestRepository.countDormantReviewRequests();

        return ReturnRequestOverviewStatisticsResponse.builder()
                .from(range.from())
                .to(range.to())
                .totalReturnRequests(totalReturnRequests)
                .deliveredOrderCount(deliveredOrderCount)
                .returnedOrderCount(returnedOrderCount)
                .orderReturnRate(orderReturnRate)
                .refundedRequestCount(refundedRequestCount)
                .totalRefundedAmount(totalRefundedAmount)
                .pendingApprovalCount(liveStatusCounts.getOrDefault(ReturnRequestStatus.PENDING_APPROVAL, 0L))
                .waitingDeliveryCount(liveStatusCounts.getOrDefault(ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY, 0L))
                .inspectingCount(liveStatusCounts.getOrDefault(ReturnRequestStatus.INSPECTING, 0L))
                .waitingCustomerFeedbackCount(liveStatusCounts.getOrDefault(ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK, 0L))
                .waitingRefundCount(liveStatusCounts.getOrDefault(ReturnRequestStatus.WAITING_REFUND, 0L))
                .activeOverdueCount(activeOverdueCount)
                .dormantOver30DaysCount(dormantOver30DaysCount)
                .build();
    }

    /**
     * Chức năng: Thống kê dòng tiền hoàn trả, phí ship khấu trừ từ khách đổi ý, chi phí cước GHN chiều về Shop bù lỗ
     * và tỷ lệ thất thoát doanh thu theo chuỗi thời gian ({@code day}, {@code week}, {@code month}).
     *
     * @param period Đầu vào: Chu kỳ gom nhóm dữ liệu biểu đồ ({@code day}, {@code week}, {@code month}).
     * @param from   Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to     Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestFinancialStatisticsResponse} kèm mảng điểm biểu đồ đã điền đủ mốc 0đ.
     */
    @Override
    public ReturnRequestFinancialStatisticsResponse getFinancialStatistics(
            String period,
            LocalDate from,
            LocalDate to
    ) {
        String normalizedPeriod = normalizePeriod(period);
        DateRange range = resolveDateRange(from, to);

        // Khởi tạo sẵn toàn bộ các mốc thời gian từ from -> to để biểu đồ Frontend không bị đứt đoạn vào ngày không phát sinh giao dịch.
        Map<String, MutableFinancialPoint> timeline = initFinancialTimeline(range.from(), range.to(), normalizedPeriod);

        List<ReturnRequest> refundedRequests = returnRequestRepository.findRefundedInRange(
                ReturnRequestStatus.REFUNDED, range.start(), range.endExclusive());
        List<Order> deliveredOrders = getDeliveredOrdersInRange(range);

        long totalRefundedRequests = 0L;
        BigDecimal totalItemsRefundAmount = BigDecimal.ZERO;
        BigDecimal totalRefundAmount = BigDecimal.ZERO;
        BigDecimal totalCustomerShippingFeeDeducted = BigDecimal.ZERO;
        BigDecimal totalGhnReturnShippingFee = BigDecimal.ZERO;
        BigDecimal totalShopSubsidizedShippingFee = BigDecimal.ZERO;

        for (ReturnRequest r : refundedRequests) {
            BigDecimal itemsRefund = nonNullAmount(r.getItemsRefundAmount());
            BigDecimal refundAmt = nonNullAmount(r.getRefundAmount());
            BigDecimal customerShipFee = nonNullAmount(r.getReturnShippingFee());
            BigDecimal ghnFee = nonNullAmount(r.getGhnShippingFee());
            // Công thức Reverse Logistics Loss: Shop chỉ bù lỗ phần cước GHN thực trả vượt quá khoản thu lại từ khách;
            // chặn tối thiểu 0đ để tránh số âm nếu nhân viên từng nhập phí thỏa thuận cao hơn cước GHN.
            BigDecimal shopSubsidy = ghnFee.subtract(customerShipFee).max(BigDecimal.ZERO);

            totalRefundedRequests++;
            totalItemsRefundAmount = totalItemsRefundAmount.add(itemsRefund);
            totalRefundAmount = totalRefundAmount.add(refundAmt);
            totalCustomerShippingFeeDeducted = totalCustomerShippingFeeDeducted.add(customerShipFee);
            totalGhnReturnShippingFee = totalGhnReturnShippingFee.add(ghnFee);
            totalShopSubsidizedShippingFee = totalShopSubsidizedShippingFee.add(shopSubsidy);

            LocalDateTime effectiveTime = r.getRefundedAt() != null ? r.getRefundedAt() : r.getCreatedAt();
            if (effectiveTime != null) {
                String key = toPeriodKey(effectiveTime.toLocalDate(), normalizedPeriod);
                MutableFinancialPoint point = timeline.get(key);
                if (point != null) {
                    point.refundedRequestCount++;
                    point.itemsRefundAmount = point.itemsRefundAmount.add(itemsRefund);
                    point.refundAmount = point.refundAmount.add(refundAmt);
                    point.customerShippingFeeDeducted = point.customerShippingFeeDeducted.add(customerShipFee);
                    point.shopSubsidizedShippingFee = point.shopSubsidizedShippingFee.add(shopSubsidy);
                }
            }
        }

        BigDecimal grossDeliveredRevenue = BigDecimal.ZERO;
        for (Order order : deliveredOrders) {
            BigDecimal orderTotal = nonNullAmount(order.getTotalAmount());
            grossDeliveredRevenue = grossDeliveredRevenue.add(orderTotal);

            if (order.getDeliveredAt() != null) {
                String key = toPeriodKey(order.getDeliveredAt().toLocalDate(), normalizedPeriod);
                MutableFinancialPoint point = timeline.get(key);
                if (point != null) {
                    point.grossDeliveredRevenue = point.grossDeliveredRevenue.add(orderTotal);
                }
            }
        }

        BigDecimal netRevenueAfterRefund = grossDeliveredRevenue.subtract(totalRefundAmount).max(BigDecimal.ZERO);
        double refundToRevenueRatio = calculateBigDecimalPercentage(totalRefundAmount, grossDeliveredRevenue);

        List<ReturnRequestFinancialStatisticsResponse.FinancialPoint> points = timeline.values().stream()
                .map(MutableFinancialPoint::toDto)
                .toList();

        return ReturnRequestFinancialStatisticsResponse.builder()
                .period(normalizedPeriod)
                .from(range.from())
                .to(range.to())
                .totalRefundedRequests(totalRefundedRequests)
                .totalItemsRefundAmount(totalItemsRefundAmount)
                .totalRefundAmount(totalRefundAmount)
                .totalCustomerShippingFeeDeducted(totalCustomerShippingFeeDeducted)
                .totalGhnReturnShippingFee(totalGhnReturnShippingFee)
                .totalShopSubsidizedShippingFee(totalShopSubsidizedShippingFee)
                .grossDeliveredRevenue(grossDeliveredRevenue)
                .netRevenueAfterRefund(netRevenueAfterRefund)
                .refundToRevenueRatio(refundToRevenueRatio)
                .points(points)
                .build();
    }

    /**
     * Chức năng: Thống kê cơ cấu các nhóm lý do trả hàng và mức độ chênh lệch giữa khai báo ban đầu của khách
     * với kết quả kiểm định thực tế tại kho.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestReasonStatisticsResponse} chứa phân tích từng lý do và độ lệch kiểm định.
     */
    @Override
    public ReturnRequestReasonStatisticsResponse getReasonStatistics(LocalDate from, LocalDate to) {
        DateRange range = resolveDateRange(from, to);
        List<ReturnRequest> requests = returnRequestRepository.findByCreatedAtRangeWithDetails(
                range.start(), range.endExclusive());

        long totalRequests = requests.size();
        long pendingReclassifyCount = 0L;
        long rejectedAfterInspectionCount = 0L;
        long rejectedBeforeInspectionCount = 0L;
        long partialAcceptanceCount = 0L;

        // Khởi tạo trước 3 mã lý do chuẩn theo thứ tự cố định để dữ liệu biểu đồ tròn luôn ổn định ngay cả khi có mã 0 phiếu.
        Map<String, MutableReasonStats> grouped = new LinkedHashMap<>();
        for (String standardCode : STANDARD_REASON_ORDER) {
            grouped.put(standardCode, new MutableReasonStats(standardCode, resolveReasonDisplayName(standardCode)));
        }

        for (ReturnRequest r : requests) {
            String reasonCode = normalizeReasonCode(r.getReason());
            MutableReasonStats bucket = grouped.computeIfAbsent(
                    reasonCode,
                    code -> new MutableReasonStats(code, resolveReasonDisplayName(code))
            );
            bucket.requestCount++;
            if (r.getStatus() == ReturnRequestStatus.REFUNDED) {
                bucket.refundedCount++;
                bucket.totalRefundAmount = bucket.totalRefundAmount.add(nonNullAmount(r.getRefundAmount()));
            }

            if (Boolean.TRUE.equals(r.getProposedChangeOfMind())) {
                pendingReclassifyCount++;
            }
            if (r.getStatus() == ReturnRequestStatus.REJECTED) {
                if (r.getInspectedAt() != null) {
                    rejectedAfterInspectionCount++;
                } else {
                    rejectedBeforeInspectionCount++;
                }
            } else if (r.getInspectedAt() != null && isPartialAcceptance(r)) {
                partialAcceptanceCount++;
            }
        }

        List<ReturnRequestReasonStatisticsResponse.ReasonBreakdownItem> reasonItems = grouped.values().stream()
                .map(stat -> ReturnRequestReasonStatisticsResponse.ReasonBreakdownItem.builder()
                        .reasonCode(stat.reasonCode)
                        .reasonDisplayName(stat.reasonDisplayName)
                        .requestCount(stat.requestCount)
                        .percentage(calculatePercentage(stat.requestCount, totalRequests))
                        .refundedCount(stat.refundedCount)
                        .totalRefundAmount(stat.totalRefundAmount)
                        .build())
                .toList();

        return ReturnRequestReasonStatisticsResponse.builder()
                .from(range.from())
                .to(range.to())
                .totalRequests(totalRequests)
                .pendingReclassifyToChangeOfMindCount(pendingReclassifyCount)
                .rejectedAfterInspectionCount(rejectedAfterInspectionCount)
                .rejectedBeforeInspectionCount(rejectedBeforeInspectionCount)
                .partialAcceptanceCount(partialAcceptanceCount)
                .reasons(reasonItems)
                .build();
    }

    /**
     * Chức năng: Thống kê Top biến thể (màu sắc, kích cỡ) bị trả nhiều nhất trong kỳ
     * và đo lường hiệu quả thu hồi hàng đạt chuẩn nhập lại kho (Restock vs. Write-off).
     *
     * @param topLimit Đầu vào: Số lượng biến thể đứng đầu tối đa cần trả về (mặc định 10).
     * @param from     Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to       Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestProductStatisticsResponse} chứa tổng hợp thu hồi kho và danh sách biến thể.
     */
    @Override
    public ReturnRequestProductStatisticsResponse getProductStatistics(
            Integer topLimit,
            LocalDate from,
            LocalDate to
    ) {
        int effectiveLimit = (topLimit == null || topLimit < 1) ? 10 : topLimit;
        DateRange range = resolveDateRange(from, to);

        List<ReturnRequestItem> items = returnRequestItemRepository.findItemsForProductStatistics(
                range.start(), range.endExclusive(), ReturnRequestStatus.CANCELLED);

        long totalRequestedUnits = 0L;
        long totalAcceptedUnits = 0L;
        long totalRestockedUnits = 0L;
        long confirmedWriteOffUnits = 0L;
        long pendingRestockUnits = 0L;
        BigDecimal estimatedWriteOffValue = BigDecimal.ZERO;

        Map<Long, MutableVariantStats> byVariantId = new HashMap<>();

        for (ReturnRequestItem item : items) {
            ReturnRequest parent = item.getReturnRequest();
            int requestedQty = item.getQuantity() == null ? 0 : Math.max(0, item.getQuantity());
            totalRequestedUnits += requestedQty;

            if (parent.getInspectedAt() != null
                    && parent.getStatus() != ReturnRequestStatus.REJECTED
                    && item.getAcceptedQuantity() != null) {
                int acceptedQty = Math.max(0, item.getAcceptedQuantity());
                int rawRestocked = item.getRestockedQuantity() == null ? 0 : Math.max(0, item.getRestockedQuantity());
                int safeRestocked = Math.min(rawRestocked, acceptedQty);
                int unrestockedQty = Math.max(0, acceptedQty - safeRestocked);

                totalAcceptedUnits += acceptedQty;
                totalRestockedUnits += safeRestocked;

                // Chỉ tính là hàng hỏng/mất giá trị bán lại (write-off) sau khi kho đã xác nhận chốt restockedAt;
                // trước mốc đó phần chênh lệch được tách riêng thành pendingRestockUnits để tránh báo lỗ nhầm khi kho chưa nhập xong.
                if (parent.getRestockedAt() != null) {
                    confirmedWriteOffUnits += unrestockedQty;
                    if (unrestockedQty > 0 && acceptedQty > 0 && item.getItemRefundAmount() != null) {
                        BigDecimal writeOffPart = item.getItemRefundAmount()
                                .multiply(BigDecimal.valueOf(unrestockedQty))
                                .divide(BigDecimal.valueOf(acceptedQty), 0, RoundingMode.HALF_UP);
                        estimatedWriteOffValue = estimatedWriteOffValue.add(writeOffPart);
                    }
                } else {
                    pendingRestockUnits += unrestockedQty;
                }
            }

            OrderItem orderItem = item.getOrderItem();
            ProductVariant variant = item.getOldVariant() != null
                    ? item.getOldVariant()
                    : (orderItem != null ? orderItem.getProductVariant() : null);
            if (variant == null || variant.getId() == null) {
                continue;
            }

            MutableVariantStats stats = byVariantId.computeIfAbsent(
                    variant.getId(),
                    id -> createVariantStats(variant, orderItem)
            );
            if (parent.getId() != null) {
                stats.requestIds.add(parent.getId());
            }
            stats.returnedUnits += requestedQty;

            String reasonCode = normalizeReasonCode(parent.getReason());
            stats.reasonUnits.merge(reasonCode, (long) requestedQty, Long::sum);

            if (parent.getInspectedAt() != null
                    && parent.getStatus() != ReturnRequestStatus.REJECTED
                    && item.getItemRefundAmount() != null) {
                stats.totalItemRefundAmount = stats.totalItemRefundAmount.add(item.getItemRefundAmount());
            }
        }

        List<MutableVariantStats> topVariants = byVariantId.values().stream()
                .sorted(Comparator
                        .comparingLong((MutableVariantStats v) -> v.returnedUnits).reversed()
                        .thenComparing(Comparator.comparingInt((MutableVariantStats v) -> v.requestIds.size()).reversed())
                        .thenComparingLong(v -> v.variantId))
                .limit(effectiveLimit)
                .toList();

        // Chỉ truy vấn sản lượng đã giao trong kỳ cho đúng nhóm Top biến thể thay vì toàn bộ bảng order_items.
        Map<Long, Long> soldUnitsByVariant = loadSoldUnitsForVariants(topVariants, range);

        List<ReturnRequestProductStatisticsResponse.ReturnedVariantItem> topDtos = topVariants.stream()
                .map(v -> {
                    long soldUnits = soldUnitsByVariant.getOrDefault(v.variantId, 0L);
                    return ReturnRequestProductStatisticsResponse.ReturnedVariantItem.builder()
                            .productId(v.productId)
                            .productName(v.productName)
                            .variantId(v.variantId)
                            .sku(v.sku)
                            .color(v.color)
                            .size(v.size)
                            .returnRequestCount((long) v.requestIds.size())
                            .returnedUnits(v.returnedUnits)
                            .soldUnitsInPeriod(soldUnits)
                            .variantReturnRate(calculatePercentage(v.returnedUnits, soldUnits))
                            .topReason(resolveTopReason(v.reasonUnits))
                            .totalItemRefundAmount(v.totalItemRefundAmount)
                            .build();
                })
                .toList();

        double restockRecoveryRate = calculatePercentage(totalRestockedUnits, totalAcceptedUnits);

        return ReturnRequestProductStatisticsResponse.builder()
                .from(range.from())
                .to(range.to())
                .topLimit(effectiveLimit)
                .totalRequestedUnits(totalRequestedUnits)
                .totalAcceptedUnits(totalAcceptedUnits)
                .totalRestockedUnits(totalRestockedUnits)
                .confirmedWriteOffUnits(confirmedWriteOffUnits)
                .pendingRestockUnits(pendingRestockUnits)
                .estimatedWriteOffValue(estimatedWriteOffValue)
                .restockRecoveryRate(restockRecoveryRate)
                .topReturnedVariants(topDtos)
                .build();
    }

    /**
     * Chức năng: Thống kê phễu 8 trạng thái, thời gian xử lý trung bình qua từng khâu (giờ)
     * và tỷ lệ tuân thủ SLA 2 ngày làm việc (có loại trừ cuối tuần và ngày nghỉ lễ Việt Nam).
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestSlaStatisticsResponse} phục vụ theo dõi hiệu suất CSKH, Kho và Kế toán.
     */
    @Override
    public ReturnRequestSlaStatisticsResponse getSlaPerformanceStatistics(LocalDate from, LocalDate to) {
        DateRange range = resolveDateRange(from, to);
        List<ReturnRequest> requests = returnRequestRepository.findByCreatedAtRangeWithDetails(
                range.start(), range.endExclusive());

        // Mở rộng cửa sổ đọc ngày lễ để tính chính xác SLA cho các phiếu tạo sát đầu/cuối kỳ lọc.
        Set<LocalDate> extraHolidays = loadExtraHolidays(range.from().minusDays(15), range.to().plusDays(30));

        Map<ReturnRequestStatus, Long> statusCounts = new EnumMap<>(ReturnRequestStatus.class);
        for (ReturnRequestStatus status : ReturnRequestStatus.values()) {
            statusCounts.put(status, 0L);
        }

        DurationAccumulator approvalDuration = new DurationAccumulator();
        DurationAccumulator deliveryDuration = new DurationAccumulator();
        DurationAccumulator inspectionDuration = new DurationAccumulator();
        DurationAccumulator refundDuration = new DurationAccumulator();
        DurationAccumulator endToEndDuration = new DurationAccumulator();

        long currentlyOverdueCount = 0L;
        long breachedApprovalSlaCount = 0L;
        long breachedInspectionSlaCount = 0L;
        long breachedRefundSlaCount = 0L;
        long totalSlaBreachedRequests = 0L;
        long handoverExtendedCount = 0L;

        for (ReturnRequest r : requests) {
            if (r.getStatus() != null) {
                statusCounts.merge(r.getStatus(), 1L, Long::sum);
            }
            if (Boolean.TRUE.equals(r.getIsOverdue())) {
                currentlyOverdueCount++;
            }
            if (r.getPreviousHandoverDeadline() != null) {
                handoverExtendedCount++;
            }

            // Mốc kết thúc khâu duyệt có thể là approvedAt hoặc resolvedAt nếu bị từ chối ngay lúc PENDING_APPROVAL.
            LocalDateTime approvalCompletedAt = r.getApprovedAt() != null
                    ? r.getApprovedAt()
                    : (r.getStatus() == ReturnRequestStatus.REJECTED && r.getInspectedAt() == null ? r.getResolvedAt() : null);

            approvalDuration.add(r.getCreatedAt(), approvalCompletedAt);
            deliveryDuration.add(r.getHandedOverAt(), r.getReceivedAt());
            inspectionDuration.add(r.getReceivedAt(), r.getInspectedAt());
            refundDuration.add(r.getRefundEligibleAt(), r.getRefundedAt());
            endToEndDuration.add(r.getCreatedAt(), r.getCompletedAt());

            // Kiểm tra trễ hạn lịch sử trên từng chặng dựa vào hạn 17:00 ngày làm việc thứ 2 do ReturnRefundCalculator tính,
            // vì cờ isOverdue hiện tại trên phiếu sẽ bị reset mỗi khi phiếu chuyển sang bước tiếp theo.
            boolean breachedApproval = isSlaBreachedForStep(
                    r.getCreatedAt(),
                    approvalCompletedAt,
                    r.getStatus() == ReturnRequestStatus.PENDING_APPROVAL && Boolean.TRUE.equals(r.getIsOverdue()),
                    extraHolidays
            );
            boolean breachedInspection = isSlaBreachedForStep(
                    r.getReceivedAt(),
                    r.getInspectedAt(),
                    r.getStatus() == ReturnRequestStatus.INSPECTING && Boolean.TRUE.equals(r.getIsOverdue()),
                    extraHolidays
            );
            boolean breachedRefund = isSlaBreachedForStep(
                    r.getRefundEligibleAt(),
                    r.getRefundedAt(),
                    r.getStatus() == ReturnRequestStatus.WAITING_REFUND && Boolean.TRUE.equals(r.getIsOverdue()),
                    extraHolidays
            );

            if (breachedApproval) {
                breachedApprovalSlaCount++;
            }
            if (breachedInspection) {
                breachedInspectionSlaCount++;
            }
            if (breachedRefund) {
                breachedRefundSlaCount++;
            }

            boolean hasOverdueExplanation = r.getOverdueReason() != null && !r.getOverdueReason().isBlank();
            if (breachedApproval || breachedInspection || breachedRefund
                    || Boolean.TRUE.equals(r.getIsOverdue()) || hasOverdueExplanation) {
                totalSlaBreachedRequests++;
            }
        }

        long totalRequests = requests.size();
        List<ReturnRequestSlaStatisticsResponse.StatusDistributionItem> statusBreakdown = new ArrayList<>();
        for (ReturnRequestStatus status : ReturnRequestStatus.values()) {
            long count = statusCounts.getOrDefault(status, 0L);
            statusBreakdown.add(ReturnRequestSlaStatisticsResponse.StatusDistributionItem.builder()
                    .status(status)
                    .displayName(status.getDisplayName())
                    .count(count)
                    .percentage(calculatePercentage(count, totalRequests))
                    .build());
        }

        double slaComplianceRate = totalRequests == 0
                ? 100.0
                : calculatePercentage(totalRequests - totalSlaBreachedRequests, totalRequests);

        return ReturnRequestSlaStatisticsResponse.builder()
                .from(range.from())
                .to(range.to())
                .totalRequests(totalRequests)
                .statusCounts(statusCounts)
                .statusBreakdown(statusBreakdown)
                .avgApprovalHours(approvalDuration.averageHours())
                .avgReturnDeliveryHours(deliveryDuration.averageHours())
                .avgInspectionHours(inspectionDuration.averageHours())
                .avgRefundExecutionHours(refundDuration.averageHours())
                .avgEndToEndResolutionHours(endToEndDuration.averageHours())
                .currentlyOverdueCount(currentlyOverdueCount)
                .breachedApprovalSlaCount(breachedApprovalSlaCount)
                .breachedInspectionSlaCount(breachedInspectionSlaCount)
                .breachedRefundSlaCount(breachedRefundSlaCount)
                .totalSlaBreachedRequests(totalSlaBreachedRequests)
                .slaComplianceRate(slaComplianceRate)
                .handoverExtendedCount(handoverExtendedCount)
                .build();
    }

    /**
     * Chức năng: Thống kê các tài khoản khách hàng phát sinh nhiều phiếu trả hàng hoặc có dấu hiệu sai lệch kiểm định
     * vượt ngưỡng trong kỳ (chỉ dành cho {@code ADMIN}).
     *
     * @param minReturns Đầu vào: Ngưỡng số phiếu trả tối thiểu trong kỳ (mặc định 2).
     * @param topLimit   Đầu vào: Số lượng khách hàng tối đa trả về (mặc định 10).
     * @param from       Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to         Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestCustomerRiskStatisticsResponse} chứa danh sách khách hàng cần rà soát.
     */
    @Override
    public ReturnRequestCustomerRiskStatisticsResponse getCustomerRiskStatistics(
            Integer minReturns,
            Integer topLimit,
            LocalDate from,
            LocalDate to
    ) {
        int effectiveMinReturns = (minReturns == null || minReturns < 1) ? 2 : minReturns;
        int effectiveLimit = (topLimit == null || topLimit < 1) ? 10 : topLimit;
        DateRange range = resolveDateRange(from, to);

        List<ReturnRequest> requests = returnRequestRepository.findByCreatedAtRangeWithDetails(
                range.start(), range.endExclusive());

        Map<Long, MutableCustomerRisk> byUserId = new HashMap<>();
        for (ReturnRequest r : requests) {
            User user = r.getUser();
            if (user == null || user.getId() == null) {
                continue;
            }
            MutableCustomerRisk risk = byUserId.computeIfAbsent(user.getId(), id -> new MutableCustomerRisk(user));
            risk.totalReturnRequests++;

            if (r.getStatus() == ReturnRequestStatus.REFUNDED) {
                risk.refundedRequestCount++;
                risk.totalRefundedAmount = risk.totalRefundedAmount.add(nonNullAmount(r.getRefundAmount()));
            } else if (r.getStatus() == ReturnRequestStatus.REJECTED) {
                risk.rejectedRequestCount++;
            } else if (r.getStatus() == ReturnRequestStatus.CANCELLED) {
                risk.cancelledRequestCount++;
            }

            // Đánh dấu độ lệch nếu kho đang đề xuất chuyển diện Đổi ý (proposedChangeOfMind)
            // hoặc phiếu đã từng được đánh dấu lý do chuyển diện sang CHANGE_OF_MIND sau kiểm định.
            if (Boolean.TRUE.equals(r.getProposedChangeOfMind())) {
                risk.discrepancyCount++;
            }
        }

        List<MutableCustomerRisk> flagged = byUserId.values().stream()
                .filter(c -> c.totalReturnRequests >= effectiveMinReturns)
                .toList();
        long flaggedCustomerCount = flagged.size();

        if (flagged.isEmpty()) {
            return ReturnRequestCustomerRiskStatisticsResponse.builder()
                    .from(range.from())
                    .to(range.to())
                    .minReturns(effectiveMinReturns)
                    .topLimit(effectiveLimit)
                    .flaggedCustomerCount(0L)
                    .customers(List.of())
                    .build();
        }

        List<Long> flaggedUserIds = flagged.stream().map(c -> c.userId).toList();
        Map<Long, Long> deliveredInRange = toLongCountMap(returnRequestRepository.countDeliveredOrdersByUserIdsInRange(
                flaggedUserIds, DELIVERED_ORDER_STATUSES, range.start(), range.endExclusive()));
        Map<Long, Long> deliveredAllTime = toLongCountMap(returnRequestRepository.countAllTimeDeliveredOrdersByUserIds(
                flaggedUserIds, DELIVERED_ORDER_STATUSES));

        List<ReturnRequestCustomerRiskStatisticsResponse.CustomerRiskItem> rankedCustomers = flagged.stream()
                .sorted(Comparator
                        .comparingLong((MutableCustomerRisk c) -> c.totalReturnRequests).reversed()
                        .thenComparing(Comparator.comparingLong((MutableCustomerRisk c) -> c.discrepancyCount).reversed())
                        .thenComparing(Comparator.comparingLong((MutableCustomerRisk c) -> c.rejectedRequestCount).reversed())
                        .thenComparing(Comparator.comparing((MutableCustomerRisk c) -> c.totalRefundedAmount).reversed())
                        .thenComparingLong(c -> c.userId))
                .limit(effectiveLimit)
                .map(c -> {
                    // Ưu tiên số đơn giao trong kỳ; nếu khách mua ở kỳ trước mới gửi trả trong kỳ này thì lấy tổng đơn đã giao toàn thời gian.
                    long inRangeCount = deliveredInRange.getOrDefault(c.userId, 0L);
                    long denominator = inRangeCount > 0 ? inRangeCount : deliveredAllTime.getOrDefault(c.userId, 0L);
                    return ReturnRequestCustomerRiskStatisticsResponse.CustomerRiskItem.builder()
                            .userId(c.userId)
                            .username(c.username)
                            .fullName(c.fullName)
                            .email(c.email)
                            .phone(c.phone)
                            .deliveredOrderCount(denominator)
                            .totalReturnRequests(c.totalReturnRequests)
                            .refundedRequestCount(c.refundedRequestCount)
                            .rejectedRequestCount(c.rejectedRequestCount)
                            .cancelledRequestCount(c.cancelledRequestCount)
                            .discrepancyCount(c.discrepancyCount)
                            .personalReturnRate(calculatePercentage(c.totalReturnRequests, denominator))
                            .totalRefundedAmount(c.totalRefundedAmount)
                            .build();
                })
                .toList();

        return ReturnRequestCustomerRiskStatisticsResponse.builder()
                .from(range.from())
                .to(range.to())
                .minReturns(effectiveMinReturns)
                .topLimit(effectiveLimit)
                .flaggedCustomerCount(flaggedCustomerCount)
                .customers(rankedCustomers)
                .build();
    }

    /**
     * Chức năng: Chuẩn hóa và kiểm tra hợp lệ khoảng ngày thống kê {@code [from, to]} theo múi giờ Việt Nam.
     *
     * @param from Đầu vào: Ngày bắt đầu (nếu null mặc định lùi 29 ngày từ {@code to}, tức cửa sổ 30 ngày).
     * @param to   Đầu vào: Ngày kết thúc (nếu null mặc định là ngày hôm nay).
     * @return Đầu ra: {@link DateRange} chứa {@code from}, {@code to}, {@code start} và {@code endExclusive}.
     */
    private DateRange resolveDateRange(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(returnRequestClock);
        LocalDate effectiveTo = (to != null) ? to : today;
        LocalDate effectiveFrom = (from != null) ? from : effectiveTo.minusDays(29);

        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new AppException(ReturnRequestErrorCode.INVALID_STATISTICS_DATE_RANGE);
        }
        if (effectiveTo.isAfter(today)) {
            throw new AppException(ReturnRequestErrorCode.FUTURE_STATISTICS_DATE_NOT_ALLOWED);
        }
        return new DateRange(
                effectiveFrom,
                effectiveTo,
                effectiveFrom.atStartOfDay(),
                effectiveTo.plusDays(1).atStartOfDay()
        );
    }

    /**
     * Chức năng: Kiểm tra và chuẩn hóa tham số chu kỳ biểu đồ tài chính ({@code day}, {@code week}, {@code month}).
     *
     * @param period Đầu vào: Chuỗi chu kỳ client gửi lên.
     * @return Đầu ra: Chuỗi chu kỳ chữ thường hợp lệ.
     */
    private String normalizePeriod(String period) {
        String normalized = (period == null || period.isBlank())
                ? "day"
                : period.trim().toLowerCase(Locale.ROOT);
        if (!"day".equals(normalized) && !"week".equals(normalized) && !"month".equals(normalized)) {
            throw new AppException(ReturnRequestErrorCode.INVALID_STATISTICS_PERIOD);
        }
        return normalized;
    }

    /**
     * Chức năng: Lấy danh sách đơn hàng đã giao thành công trong khoảng thời gian thống kê (lọc theo {@code deliveredAt}).
     *
     * @param range Đầu vào: Khoảng thời gian thống kê chuẩn hóa.
     * @return Đầu ra: Danh sách {@link Order} có trạng thái {@code DELIVERED} hoặc {@code RETURNED}.
     */
    private List<Order> getDeliveredOrdersInRange(DateRange range) {
        List<Order> orders = orderRepository.findByDeliveredAtGreaterThanEqualAndDeliveredAtLessThan(
                range.start(), range.endExclusive());
        if (orders == null || orders.isEmpty()) {
            return List.of();
        }
        return orders.stream()
                .filter(o -> o.getOrderStatus() != null && DELIVERED_ORDER_STATUSES.contains(o.getOrderStatus()))
                .toList();
    }

    /**
     * Chức năng: Đọc bản đồ đếm số phiếu theo từng trạng thái hiện hành trên toàn hệ thống.
     *
     * @return Đầu ra: {@link Map} ánh xạ {@link ReturnRequestStatus} sang số lượng phiếu.
     */
    private Map<ReturnRequestStatus, Long> loadLiveStatusCounts() {
        Map<ReturnRequestStatus, Long> result = new EnumMap<>(ReturnRequestStatus.class);
        List<Object[]> rows = returnRequestRepository.countByStatusGroup();
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof ReturnRequestStatus status && row[1] instanceof Number num) {
                    result.put(status, num.longValue());
                }
            }
        }
        return result;
    }

    /**
     * Chức năng: Khởi tạo sẵn toàn bộ các mốc thời gian liên tục từ {@code from} đến {@code to} với giá trị 0đ.
     *
     * @param from   Đầu vào: Ngày bắt đầu.
     * @param to     Đầu vào: Ngày kết thúc.
     * @param period Đầu vào: Chu kỳ ({@code day}, {@code week}, {@code month}).
     * @return Đầu ra: {@link LinkedHashMap} giữ đúng thứ tự thời gian tăng dần của các nhãn mốc.
     */
    private Map<String, MutableFinancialPoint> initFinancialTimeline(LocalDate from, LocalDate to, String period) {
        Map<String, MutableFinancialPoint> timeline = new LinkedHashMap<>();
        LocalDate cursor = switch (period) {
            case "week" -> from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "month" -> from.withDayOfMonth(1);
            default -> from;
        };
        while (!cursor.isAfter(to)) {
            String key = toPeriodKey(cursor, period);
            timeline.putIfAbsent(key, new MutableFinancialPoint(key));
            cursor = switch (period) {
                case "week" -> cursor.plusWeeks(1);
                case "month" -> cursor.plusMonths(1).withDayOfMonth(1);
                default -> cursor.plusDays(1);
            };
        }
        return timeline;
    }

    /**
     * Chức năng: Quy đổi một ngày dương lịch sang nhãn khóa nhóm thời gian tương ứng với chu kỳ biểu đồ.
     *
     * @param date   Đầu vào: Ngày cần quy đổi.
     * @param period Đầu vào: Chu kỳ ({@code day}, {@code week}, {@code month}).
     * @return Đầu ra: Nhãn chuỗi mốc thời gian.
     */
    private String toPeriodKey(LocalDate date, String period) {
        return switch (period) {
            case "week" -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
            case "month" -> YearMonth.from(date).toString();
            default -> date.toString();
        };
    }

    /**
     * Chức năng: Kiểm tra một phiếu trả hàng có phải trường hợp kho chỉ chấp nhận hoàn trả một phần số lượng hay không.
     *
     * @param returnRequest Đầu vào: Phiếu trả hàng đã nạp danh sách {@code items}.
     * @return Đầu ra: {@code true} nếu tổng số lượng chấp nhận dương nhưng có ít nhất một dòng bị giảm số lượng.
     */
    private boolean isPartialAcceptance(ReturnRequest returnRequest) {
        if (returnRequest.getItems() == null || returnRequest.getItems().isEmpty()) {
            return false;
        }
        int totalAccepted = 0;
        boolean hasReducedLine = false;
        for (ReturnRequestItem item : returnRequest.getItems()) {
            int requested = item.getQuantity() == null ? 0 : item.getQuantity();
            int accepted = item.getAcceptedQuantity() == null ? 0 : item.getAcceptedQuantity();
            totalAccepted += accepted;
            if (accepted < requested) {
                hasReducedLine = true;
            }
        }
        return totalAccepted > 0 && hasReducedLine;
    }

    /**
     * Chức năng: Kiểm tra một bước xử lý có bị trễ hạn SLA 2 ngày làm việc hay không.
     *
     * @param stepStartAt        Đầu vào: Mốc thời gian bắt đầu tính SLA của bước.
     * @param stepCompletedAt    Đầu vào: Mốc hoàn thành bước (null nếu bước chưa xong).
     * @param activeStepOverdue  Đầu vào: {@code true} nếu bước này đang hiện hành và cờ {@code isOverdue} đang bật.
     * @param extraHolidays      Đầu vào: Tập ngày lễ mở rộng lấy từ CSDL.
     * @return Đầu ra: {@code true} nếu bước bị vi phạm SLA 2 ngày làm việc.
     */
    private boolean isSlaBreachedForStep(
            LocalDateTime stepStartAt,
            LocalDateTime stepCompletedAt,
            boolean activeStepOverdue,
            Set<LocalDate> extraHolidays
    ) {
        if (activeStepOverdue) {
            return true;
        }
        if (stepStartAt == null || stepCompletedAt == null) {
            return false;
        }
        LocalDateTime deadline = returnRefundCalculator.calculateTwoWorkingDaysDeadline(stepStartAt, extraHolidays);
        return deadline != null && stepCompletedAt.isAfter(deadline);
    }

    /**
     * Chức năng: Tải tập ngày lễ mở rộng từ bảng {@code return_request_holidays} để tính SLA chính xác.
     *
     * @param from Đầu vào: Ngày bắt đầu dải tra cứu ngày lễ.
     * @param to   Đầu vào: Ngày kết thúc dải tra cứu ngày lễ.
     * @return Đầu ra: Tập {@link LocalDate} các ngày lễ bổ sung trong CSDL.
     */
    private Set<LocalDate> loadExtraHolidays(LocalDate from, LocalDate to) {
        List<ReturnRequestHoliday> holidays = returnRequestHolidayRepository
                .findAllByHolidayDateBetweenOrderByHolidayDateAsc(from, to);
        Set<LocalDate> result = new HashSet<>();
        if (holidays != null) {
            for (ReturnRequestHoliday holiday : holidays) {
                if (holiday.getHolidayDate() != null) {
                    result.add(holiday.getHolidayDate());
                }
            }
        }
        return result;
    }

    /**
     * Chức năng: Truy vấn sản lượng bán (đã giao thành công) trong kỳ của danh sách Top biến thể bị trả hàng.
     *
     * @param topVariants Đầu vào: Danh sách Top biến thể cần tính tỷ lệ trả hàng.
     * @param range       Đầu vào: Khoảng thời gian thống kê.
     * @return Đầu ra: {@link Map} ánh xạ {@code variantId -> soldUnitsInPeriod}.
     */
    private Map<Long, Long> loadSoldUnitsForVariants(List<MutableVariantStats> topVariants, DateRange range) {
        if (topVariants.isEmpty()) {
            return Map.of();
        }
        List<Long> variantIds = topVariants.stream().map(v -> v.variantId).toList();
        return toLongCountMap(returnRequestItemRepository.sumDeliveredUnitsByVariantIdsInRange(
                variantIds, DELIVERED_ORDER_STATUSES, range.start(), range.endExclusive()));
    }

    /**
     * Chức năng: Chuyển đổi kết quả truy vấn tổng hợp dạng {@code [Long id, Number count]} sang {@link Map}.
     *
     * @param rows Đầu vào: Danh sách hàng kết quả từ JPQL {@code GROUP BY}.
     * @return Đầu ra: {@link Map} ánh xạ ID sang giá trị {@code Long}.
     */
    private Map<Long, Long> toLongCountMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Number id && row[1] instanceof Number count) {
                    map.put(id.longValue(), count.longValue());
                }
            }
        }
        return map;
    }

    /**
     * Chức năng: Khởi tạo bản ghi thống kê tạm cho một biến thể sản phẩm, xử lý an toàn khi sản phẩm cha bị xóa mềm.
     *
     * @param variant   Đầu vào: Biến thể sản phẩm.
     * @param orderItem Đầu vào: Dòng đơn hàng gốc chứa tên sản phẩm snapshot.
     * @return Đầu ra: Đối tượng {@link MutableVariantStats}.
     */
    private MutableVariantStats createVariantStats(ProductVariant variant, OrderItem orderItem) {
        Product product = variant.getProduct();
        Long productId = product != null ? product.getId() : null;
        String productName = (product != null && product.getName() != null && !product.getName().isBlank())
                ? product.getName()
                : (orderItem != null && orderItem.getProductName() != null ? orderItem.getProductName() : "Sản phẩm");
        return new MutableVariantStats(
                productId,
                productName,
                variant.getId(),
                variant.getSku(),
                variant.getColor(),
                variant.getSize()
        );
    }

    /**
     * Chức năng: Tìm mã lý do xuất hiện nhiều nhất cho một biến thể bị trả hàng.
     *
     * @param reasonUnits Đầu vào: Bản đồ đếm số lượng chiếc trả theo từng mã lý do.
     * @return Đầu ra: Mã lý do chiếm đa số (ưu tiên theo thứ tự chuẩn nếu bằng nhau).
     */
    private String resolveTopReason(Map<String, Long> reasonUnits) {
        return reasonUnits.entrySet().stream()
                .max(Comparator
                        .<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue)
                        .thenComparing(e -> -standardReasonRank(e.getKey())))
                .map(Map.Entry::getKey)
                .orElse("UNKNOWN");
    }

    private int standardReasonRank(String code) {
        int idx = STANDARD_REASON_ORDER.indexOf(code);
        return idx >= 0 ? idx : STANDARD_REASON_ORDER.size();
    }

    private String normalizeReasonCode(String reason) {
        return (reason == null || reason.isBlank()) ? "UNKNOWN" : reason.trim().toUpperCase(Locale.ROOT);
    }

    private String resolveReasonDisplayName(String reasonCode) {
        return REASON_DISPLAY_NAMES.getOrDefault(reasonCode, reasonCode);
    }

    private BigDecimal nonNullAmount(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    /**
     * Chức năng: Tính tỷ lệ phần trăm {@code (numerator * 100 / denominator)} làm tròn 2 chữ số thập phân.
     * Trả về {@code 0.0} khi mẫu số bằng 0 để tránh chia cho 0 hoặc {@code NaN}.
     */
    private double calculatePercentage(long numerator, long denominator) {
        if (denominator <= 0 || numerator <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * Chức năng: Tính tỷ lệ phần trăm giữa hai số tiền {@link BigDecimal} làm tròn 2 chữ số thập phân.
     */
    private double calculateBigDecimalPercentage(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || denominator == null || denominator.signum() <= 0 || numerator.signum() <= 0) {
            return 0.0;
        }
        return numerator.multiply(BigDecimal.valueOf(100))
                .divide(denominator, 2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private record DateRange(LocalDate from, LocalDate to, LocalDateTime start, LocalDateTime endExclusive) {}

    private static final class MutableFinancialPoint {
        private final String label;
        private long refundedRequestCount = 0L;
        private BigDecimal itemsRefundAmount = BigDecimal.ZERO;
        private BigDecimal refundAmount = BigDecimal.ZERO;
        private BigDecimal customerShippingFeeDeducted = BigDecimal.ZERO;
        private BigDecimal shopSubsidizedShippingFee = BigDecimal.ZERO;
        private BigDecimal grossDeliveredRevenue = BigDecimal.ZERO;

        private MutableFinancialPoint(String label) {
            this.label = label;
        }

        private ReturnRequestFinancialStatisticsResponse.FinancialPoint toDto() {
            return ReturnRequestFinancialStatisticsResponse.FinancialPoint.builder()
                    .label(label)
                    .refundedRequestCount(refundedRequestCount)
                    .itemsRefundAmount(itemsRefundAmount)
                    .refundAmount(refundAmount)
                    .customerShippingFeeDeducted(customerShippingFeeDeducted)
                    .shopSubsidizedShippingFee(shopSubsidizedShippingFee)
                    .grossDeliveredRevenue(grossDeliveredRevenue)
                    .build();
        }
    }

    private static final class MutableReasonStats {
        private final String reasonCode;
        private final String reasonDisplayName;
        private long requestCount = 0L;
        private long refundedCount = 0L;
        private BigDecimal totalRefundAmount = BigDecimal.ZERO;

        private MutableReasonStats(String reasonCode, String reasonDisplayName) {
            this.reasonCode = reasonCode;
            this.reasonDisplayName = reasonDisplayName;
        }
    }

    private static final class MutableVariantStats {
        private final Long productId;
        private final String productName;
        private final Long variantId;
        private final String sku;
        private final String color;
        private final String size;
        private final Set<Long> requestIds = new HashSet<>();
        private final Map<String, Long> reasonUnits = new HashMap<>();
        private long returnedUnits = 0L;
        private BigDecimal totalItemRefundAmount = BigDecimal.ZERO;

        private MutableVariantStats(
                Long productId,
                String productName,
                Long variantId,
                String sku,
                String color,
                String size
        ) {
            this.productId = productId;
            this.productName = productName;
            this.variantId = variantId;
            this.sku = sku;
            this.color = color;
            this.size = size;
        }
    }

    private static final class MutableCustomerRisk {
        private final Long userId;
        private final String username;
        private final String fullName;
        private final String email;
        private final String phone;
        private long totalReturnRequests = 0L;
        private long refundedRequestCount = 0L;
        private long rejectedRequestCount = 0L;
        private long cancelledRequestCount = 0L;
        private long discrepancyCount = 0L;
        private BigDecimal totalRefundedAmount = BigDecimal.ZERO;

        private MutableCustomerRisk(User user) {
            this.userId = user.getId();
            this.username = user.getUsername();
            this.fullName = user.getFullname();
            this.email = user.getEmail();
            this.phone = user.getPhone();
        }
    }

    private static final class DurationAccumulator {
        private long totalMinutes = 0L;
        private long count = 0L;

        private void add(LocalDateTime start, LocalDateTime end) {
            if (start == null || end == null || end.isBefore(start)) {
                return;
            }
            totalMinutes += Duration.between(start, end).toMinutes();
            count++;
        }

        private double averageHours() {
            if (count == 0L) {
                return 0.0;
            }
            return BigDecimal.valueOf(totalMinutes)
                    .divide(BigDecimal.valueOf(count * 60L), 2, RoundingMode.HALF_UP)
                    .doubleValue();
        }
    }
}
