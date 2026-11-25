package iuh.fit.fashionwebsite.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DTO Response trả về số liệu thống kê tổng quan và tình trạng tồn đọng vận hành hiện tại
 * của module Trả hàng &amp; Hoàn tiền (dành cho Dashboard KPIs của Quản trị viên / Nhân viên).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReturnRequestOverviewStatisticsResponse {

    // Ngày bắt đầu kỳ thống kê được áp dụng (bao gồm).
    private LocalDate from;

    // Ngày kết thúc kỳ thống kê được áp dụng (bao gồm).
    private LocalDate to;

    // Tổng số phiếu trả hàng được khách hàng tạo trong kỳ thống kê.
    private Long totalReturnRequests;

    // Tổng số đơn hàng đã giao thành công trong kỳ (bao gồm cả đơn đã chuyển sang RETURNED do hoàn trả 100%).
    private Long deliveredOrderCount;

    // Số đơn hàng duy nhất phát sinh ít nhất một phiếu trả hàng hợp lệ (không tính CANCELLED/REJECTED) trong kỳ.
    private Long returnedOrderCount;

    // Tỷ lệ đơn hàng phát sinh trả hàng (%) so với tổng số đơn giao thành công trong kỳ (làm tròn 2 chữ số).
    private Double orderReturnRate;

    // Số lượng phiếu đã hoàn tiền thành công (REFUNDED) ghi nhận trong kỳ.
    private Long refundedRequestCount;

    // Tổng số tiền thực tế đã chuyển khoản hoàn trả cho khách hàng trong kỳ.
    private BigDecimal totalRefundedAmount;

    // --- Tồn đọng vận hành hiện tại toàn hệ thống (Live Backlog Snapshot) ---

    // Số phiếu hiện đang chờ CSKH thẩm định phê duyệt (PENDING_APPROVAL).
    private Long pendingApprovalCount;

    // Số phiếu đã duyệt và đang chờ khách bàn giao/vận chuyển hàng về kho (WAITING_FOR_RETURN_DELIVERY).
    private Long waitingDeliveryCount;

    // Số kiện hàng đã về kho và đang chờ kiểm định chất lượng (INSPECTING).
    private Long inspectingCount;

    // Số phiếu đang chờ khách hàng bổ sung STK hoặc xác nhận phương án xử lý (WAITING_CUSTOMER_FEEDBACK).
    private Long waitingCustomerFeedbackCount;

    // Số phiếu đã đủ điều kiện và đang chờ Kế toán chuyển khoản hoàn tiền (WAITING_REFUND).
    private Long waitingRefundCount;

    // Số phiếu đang xử lý nhưng đã bị gắn cờ quá hạn SLA 2 ngày làm việc (isOverdue = true).
    private Long activeOverdueCount;

    // Số hồ sơ khách chưa phản hồi đã chạm mốc 30 ngày lưu kho riêng cần Quản lý rà soát.
    private Long dormantOver30DaysCount;
}
