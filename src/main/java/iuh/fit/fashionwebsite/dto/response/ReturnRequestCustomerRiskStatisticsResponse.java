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
 * DTO Response thống kê danh sách khách hàng có tần suất trả hàng bất thường hoặc dấu hiệu rủi ro
 * (chỉ dành cho Quản trị viên {@code ADMIN}) nhằm hỗ trợ nhận diện lạm dụng chính sách hoàn trả.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReturnRequestCustomerRiskStatisticsResponse {

    // Ngày bắt đầu kỳ thống kê (bao gồm).
    private LocalDate from;

    // Ngày kết thúc kỳ thống kê (bao gồm).
    private LocalDate to;

    // Ngưỡng số lượng phiếu trả hàng tối thiểu trong kỳ để đưa khách hàng vào danh sách cảnh báo.
    private Integer minReturns;

    // Số lượng khách hàng tối đa trả về trong bảng xếp hạng cảnh báo.
    private Integer topLimit;

    // Tổng số khách hàng vượt ngưỡng minReturns trong kỳ (trước khi cắt theo topLimit).
    private Long flaggedCustomerCount;

    // Danh sách chi tiết khách hàng cần rà soát, sắp xếp theo mức độ rủi ro giảm dần.
    private List<CustomerRiskItem> customers;

    /**
     * Hồ sơ chỉ số trả hàng và dấu hiệu rủi ro của một khách hàng cụ thể.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CustomerRiskItem {

        // Mã ID tài khoản khách hàng.
        private Long userId;

        // Tên đăng nhập của khách hàng.
        private String username;

        // Họ tên hiển thị của khách hàng.
        private String fullName;

        // Email liên hệ của khách hàng.
        private String email;

        // Số điện thoại của khách hàng.
        private String phone;

        // Số đơn hàng đã giao thành công của khách (ưu tiên trong kỳ, dự phòng toàn thời gian nếu khách trả đơn kỳ trước).
        private Long deliveredOrderCount;

        // Tổng số phiếu trả hàng khách đã tạo trong kỳ thống kê.
        private Long totalReturnRequests;

        // Số phiếu của khách đã hoàn tiền thành công trong kỳ.
        private Long refundedRequestCount;

        // Số phiếu của khách bị từ chối trong kỳ (do không đạt điều kiện hoàn trả).
        private Long rejectedRequestCount;

        // Số phiếu khách tự hủy trong kỳ.
        private Long cancelledRequestCount;

        // Số lần khách khai báo hàng lỗi/giao sai nhưng kho kiểm tra đề xuất chuyển sang Đổi ý (hoặc đã từng phát hiện lệch).
        private Long discrepancyCount;

        // Tỷ lệ trả hàng cá nhân (%) = totalReturnRequests * 100 / deliveredOrderCount.
        private Double personalReturnRate;

        // Tổng số tiền đã hoàn trả cho tài khoản khách hàng này trong kỳ.
        private BigDecimal totalRefundedAmount;
    }
}
