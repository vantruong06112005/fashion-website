package iuh.fit.fashionwebsite.dto.response.checkout;

import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record OrderStatisticsResponse(
        long totalOrders,
        BigDecimal totalRevenue,
        long completedOrders,
        long processingOrders,
        long cancelledOrders) {

    public record RevenueResponse(
            String period,
            LocalDate from,
            LocalDate to,
            BigDecimal totalRevenue,
            long totalOrders,
            List<RevenuePoint> points) {
        public record RevenuePoint(
                String label,
                BigDecimal revenue,
                long orderCount) {}
    }

    public record NetRevenueResponse(
            String period,
            LocalDate from,
            LocalDate to,
            BigDecimal totalInvoiceRevenue,
            BigDecimal collectedRevenue,
            BigDecimal cancelledRevenue,
            BigDecimal refundedAmount,
            BigDecimal netRevenue,
            long totalOrders,
            List<NetRevenuePoint> points) {
        public record NetRevenuePoint(
                String label,
                BigDecimal totalInvoiceRevenue,
                BigDecimal collectedRevenue,
                BigDecimal cancelledRevenue,
                BigDecimal refundedAmount,
                BigDecimal netRevenue,
                long orderCount) {}
    }

    public record StatusResponse(
            long totalOrders,
            Map<OrderStatus, Long> counts) {}

    public record PaymentStatusResponse(
            long totalOrders,
            Map<PaymentStatus, Long> paymentStatuses,
            PaymentMethodCounts paymentMethods) {
        public record PaymentMethodCounts(
                long cod,
                long vnPay) {}
    }

    public record CancellationRateResponse(
            long totalOrders,
            long cancelledOrders,
            double cancellationRate) {}

    public record AverageOrderValueResponse(
            long eligibleOrders,
            BigDecimal averageOrderValue) {}
}
