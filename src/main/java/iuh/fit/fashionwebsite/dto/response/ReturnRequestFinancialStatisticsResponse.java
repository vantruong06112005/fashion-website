package iuh.fit.fashionwebsite.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DTO Response thống kê dòng tiền hoàn trả, phí vận chuyển chiều về khấu trừ từ khách,
 * chi phí Reverse Logistics cửa hàng phải bù lỗ và tỷ lệ thất thoát doanh thu theo chuỗi thời gian.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReturnRequestFinancialStatisticsResponse {

    // Chu kỳ gom nhóm biểu đồ đã sử dụng ("day", "week" hoặc "month").
    private String period;

    // Ngày bắt đầu kỳ thống kê (bao gồm).
    private LocalDate from;

    // Ngày kết thúc kỳ thống kê (bao gồm).
    private LocalDate to;

    // Tổng số phiếu đã hoàn tiền thành công (REFUNDED) trong kỳ.
    private Long totalRefundedRequests;

    // Tổng giá trị tiền hàng được chấp nhận hoàn lại trước khi trừ phí ship trả hàng (SUM itemsRefundAmount).
    private BigDecimal totalItemsRefundAmount;

    // Tổng số tiền thực tế đã chuyển khoản hoàn ra khỏi tài khoản cửa hàng (SUM refundAmount).
    private BigDecimal totalRefundAmount;

    // Tổng phí vận chuyển chiều về đã khấu trừ từ tiền hoàn của khách hàng đổi ý (SUM returnShippingFee).
    private BigDecimal totalCustomerShippingFeeDeducted;

    // Tổng cước vận chuyển chiều về thực tế phát sinh với đơn vị GHN (SUM ghnShippingFee).
    private BigDecimal totalGhnReturnShippingFee;

    // Tổng chi phí vận chuyển chiều về cửa hàng phải tự bỏ tiền bù lỗ (SUM max(0, ghnShippingFee - returnShippingFee)).
    private BigDecimal totalShopSubsidizedShippingFee;

    // Tổng doanh thu gộp từ các đơn hàng giao thành công trong kỳ (bao gồm đơn DELIVERED và RETURNED).
    private BigDecimal grossDeliveredRevenue;

    // Doanh thu ròng ước tính còn lại sau khi trừ tổng tiền đã hoàn trả (tối thiểu 0).
    private BigDecimal netRevenueAfterRefund;

    // Tỷ lệ thất thoát doanh thu do hoàn trả (%) = totalRefundAmount * 100 / grossDeliveredRevenue.
    private Double refundToRevenueRatio;

    // Chuỗi điểm dữ liệu theo từng mốc thời gian (đã điền đủ mốc 0đ) để vẽ biểu đồ.
    private List<FinancialPoint> points;

    /**
     * Dữ liệu tài chính hoàn trả tại một mốc thời gian (ngày, tuần hoặc tháng) trên biểu đồ.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class FinancialPoint {

        // Nhãn mốc thời gian ("YYYY-MM-DD" cho ngày/ngày đầu tuần, "YYYY-MM" cho tháng).
        private String label;

        // Số lượng phiếu đã hoàn tiền trong mốc thời gian này.
        private Long refundedRequestCount;

        // Tổng giá trị tiền hàng chấp nhận hoàn tại mốc này.
        private BigDecimal itemsRefundAmount;

        // Tổng tiền thực chi hoàn cho khách tại mốc này.
        private BigDecimal refundAmount;

        // Tổng phí ship trả hàng thu lại từ khách đổi ý tại mốc này.
        private BigDecimal customerShippingFeeDeducted;

        // Tổng chi phí ship chiều về cửa hàng phải bù lỗ tại mốc này.
        private BigDecimal shopSubsidizedShippingFee;

        // Tổng doanh thu đơn giao thành công phát sinh tại mốc này.
        private BigDecimal grossDeliveredRevenue;
    }
}
