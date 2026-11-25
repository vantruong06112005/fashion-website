package iuh.fit.fashionwebsite.dto.response;

import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * DTO Response thống kê phễu 8 trạng thái phiếu trả hàng, thời gian xử lý trung bình từng khâu
 * và tỷ lệ tuân thủ cam kết SLA 2 ngày làm việc.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReturnRequestSlaStatisticsResponse {

    // Ngày bắt đầu kỳ thống kê (bao gồm).
    private LocalDate from;

    // Ngày kết thúc kỳ thống kê (bao gồm).
    private LocalDate to;

    // Tổng số phiếu trả hàng được tạo trong kỳ thống kê.
    private Long totalRequests;

    // Bản đồ đếm số lượng phiếu theo từng trạng thái trong 8 trạng thái chuẩn.
    private Map<ReturnRequestStatus, Long> statusCounts;

    // Danh sách phân bổ đầy đủ 8 trạng thái kèm tên hiển thị tiếng Việt và tỷ trọng (%).
    private List<StatusDistributionItem> statusBreakdown;

    // Thời gian trung bình CSKH thẩm định duyệt/từ chối đơn ban đầu (giờ).
    private Double avgApprovalHours;

    // Thời gian trung bình vận chuyển chiều về từ lúc bàn giao shipper đến lúc kho nhận kiện (giờ).
    private Double avgReturnDeliveryHours;

    // Thời gian trung bình kho kiểm định hàng từ lúc nhận kiện đến khi ghi kết quả kiểm tra (giờ).
    private Double avgInspectionHours;

    // Thời gian trung bình Kế toán thực hiện hoàn tiền từ lúc đủ điều kiện đến lúc chuyển khoản xong (giờ).
    private Double avgRefundExecutionHours;

    // Thời gian trung bình khép kín toàn bộ vòng đời phiếu từ lúc tạo đến khi đóng hồ sơ (giờ).
    private Double avgEndToEndResolutionHours;

    // Số phiếu tạo trong kỳ hiện tại vẫn đang bị gắn cờ quá hạn SLA (isOverdue = true).
    private Long currentlyOverdueCount;

    // Số phiếu phát hiện trễ hạn SLA 2 ngày làm việc ở khâu CSKH duyệt đơn.
    private Long breachedApprovalSlaCount;

    // Số phiếu phát hiện trễ hạn SLA 2 ngày làm việc ở khâu kho kiểm định hàng trả.
    private Long breachedInspectionSlaCount;

    // Số phiếu phát hiện trễ hạn SLA 2 ngày làm việc ở khâu Kế toán hoàn tiền.
    private Long breachedRefundSlaCount;

    // Tổng số phiếu duy nhất bị vi phạm ít nhất một mốc SLA 2 ngày làm việc hoặc có giải trình quá hạn.
    private Long totalSlaBreachedRequests;

    // Tỷ lệ tuân thủ SLA (%) = (totalRequests - totalSlaBreachedRequests) * 100 / totalRequests.
    private Double slaComplianceRate;

    // Số phiếu trong kỳ từng phải gia hạn hạn chót bàn giao hàng cho khách.
    private Long handoverExtendedCount;

    /**
     * Chi tiết số lượng và tỷ lệ của một trạng thái phiếu trả hàng.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class StatusDistributionItem {

        // Giá trị enum trạng thái của phiếu trả hàng.
        private ReturnRequestStatus status;

        // Tên hiển thị tiếng Việt của trạng thái.
        private String displayName;

        // Số lượng phiếu đang ở trạng thái này trong kỳ.
        private Long count;

        // Tỷ trọng (%) của trạng thái này trên tổng số phiếu trong kỳ.
        private Double percentage;
    }
}
