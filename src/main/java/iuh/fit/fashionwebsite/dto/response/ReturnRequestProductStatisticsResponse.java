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
 * DTO Response thống kê sản phẩm/biến thể (màu sắc, kích cỡ) bị trả nhiều nhất
 * và hiệu quả thu hồi tồn kho bán lại sau kiểm định (Restock vs. Write-off).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReturnRequestProductStatisticsResponse {

    // Ngày bắt đầu kỳ thống kê (bao gồm).
    private LocalDate from;

    // Ngày kết thúc kỳ thống kê (bao gồm).
    private LocalDate to;

    // Giới hạn số lượng biến thể đứng đầu trả về trong danh sách xếp hạng.
    private Integer topLimit;

    // Tổng số lượng sản phẩm (chiếc/món) khách hàng yêu cầu trả trong kỳ (loại trừ phiếu đã hủy).
    private Long totalRequestedUnits;

    // Tổng số lượng sản phẩm đạt điều kiện chấp nhận hoàn sau kiểm định (không tính phiếu bị từ chối).
    private Long totalAcceptedUnits;

    // Tổng số lượng sản phẩm đạt chuẩn đã được kho nhập lại tồn kho bán tiếp.
    private Long totalRestockedUnits;

    // Tổng số lượng sản phẩm trên các phiếu đã chốt nhập kho (restockedAt != null) nhưng không bán lại được (hàng hỏng/hao hụt).
    private Long confirmedWriteOffUnits;

    // Tổng số lượng sản phẩm đã được chấp nhận hoàn nhưng đang chờ kho thao tác phân loại nhập kho.
    private Long pendingRestockUnits;

    // Giá trị tiền hoàn ước tính của phần hàng hỏng không thể nhập kho bán lại (thiệt hại giá trị hàng hóa).
    private BigDecimal estimatedWriteOffValue;

    // Tỷ lệ thu hồi hàng đạt chuẩn nhập lại kho (%) = totalRestockedUnits * 100 / totalAcceptedUnits.
    private Double restockRecoveryRate;

    // Danh sách Top biến thể sản phẩm bị khách yêu cầu trả hàng nhiều nhất trong kỳ.
    private List<ReturnedVariantItem> topReturnedVariants;

    /**
     * Thông tin chi tiết tỷ lệ trả hàng và lý do phổ biến của một biến thể sản phẩm cụ thể.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ReturnedVariantItem {

        // Mã ID sản phẩm cha (có thể null nếu sản phẩm đã bị xóa cứng).
        private Long productId;

        // Tên sản phẩm tại thời điểm thống kê (ưu tiên Product.name, dự phòng OrderItem.productName).
        private String productName;

        // Mã ID biến thể sản phẩm (ProductVariant).
        private Long variantId;

        // Mã SKU định danh của biến thể.
        private String sku;

        // Màu sắc của biến thể bị trả.
        private String color;

        // Kích cỡ (Size) của biến thể bị trả.
        private String size;

        // Số lượng phiếu trả hàng có chứa biến thể này.
        private Long returnRequestCount;

        // Tổng số chiếc của biến thể bị yêu cầu trả trong kỳ (trên các phiếu không bị hủy).
        private Long returnedUnits;

        // Tổng số chiếc của biến thể đã giao thành công cho khách trong cùng kỳ.
        private Long soldUnitsInPeriod;

        // Tỷ lệ trả hàng riêng của biến thể (%) = returnedUnits * 100 / soldUnitsInPeriod.
        private Double variantReturnRate;

        // Mã lý do trả hàng xuất hiện nhiều nhất đối với biến thể này.
        private String topReason;

        // Tổng số tiền hàng được ghi nhận hoàn lại cho biến thể này (trên phiếu hợp lệ).
        private BigDecimal totalItemRefundAmount;
    }
}
