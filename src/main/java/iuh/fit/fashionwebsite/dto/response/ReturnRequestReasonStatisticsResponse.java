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
 * DTO Response thống kê cơ cấu lý do trả hàng (lỗi sản phẩm, giao sai, đổi ý)
 * và mức độ chênh lệch giữa lý do khách khai báo với kết quả kiểm định thực tế tại kho.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReturnRequestReasonStatisticsResponse {

    // Ngày bắt đầu kỳ thống kê (bao gồm).
    private LocalDate from;

    // Ngày kết thúc kỳ thống kê (bao gồm).
    private LocalDate to;

    // Tổng số phiếu trả hàng được tạo trong kỳ thống kê.
    private Long totalRequests;

    // Số phiếu kho kiểm định không thấy lỗi và đang đề xuất chuyển sang diện Đổi ý (proposedChangeOfMind = true).
    private Long pendingReclassifyToChangeOfMindCount;

    // Số phiếu bị từ chối sau khi hàng đã về kho kiểm định (REJECTED và có inspectedAt).
    private Long rejectedAfterInspectionCount;

    // Số phiếu bị từ chối ngay ở bước duyệt hoặc quá hạn bàn giao trước kiểm định (REJECTED và chưa có inspectedAt).
    private Long rejectedBeforeInspectionCount;

    // Số phiếu chỉ được kho chấp nhận hoàn trả một phần số lượng khách yêu cầu.
    private Long partialAcceptanceCount;

    // Bảng phân tích chi tiết số lượng, tỷ trọng và tiền hoàn theo từng mã lý do trả hàng.
    private List<ReasonBreakdownItem> reasons;

    /**
     * Thống kê chi tiết cho một nhóm lý do trả hàng cụ thể.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ReasonBreakdownItem {

        // Mã lý do chuẩn trong hệ thống (DEFECTIVE, WRONG_ITEM, CHANGE_OF_MIND...).
        private String reasonCode;

        // Tên hiển thị tiếng Việt thân thiện của lý do trả hàng.
        private String reasonDisplayName;

        // Số lượng phiếu mang lý do này trong kỳ.
        private Long requestCount;

        // Tỷ trọng (%) của lý do này trên tổng số phiếu trong kỳ.
        private Double percentage;

        // Số lượng phiếu mang lý do này đã hoàn tiền thành công (REFUNDED).
        private Long refundedCount;

        // Tổng số tiền thực chi hoàn trả của các phiếu thuộc lý do này.
        private BigDecimal totalRefundAmount;
    }
}
