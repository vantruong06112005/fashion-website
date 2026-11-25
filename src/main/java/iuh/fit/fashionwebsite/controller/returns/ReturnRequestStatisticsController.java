package iuh.fit.fashionwebsite.controller.returns;

import iuh.fit.fashionwebsite.dto.response.ApiResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestCustomerRiskStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestFinancialStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestOverviewStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestProductStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestReasonStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestSlaStatisticsResponse;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestStatisticsService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Controller cung cấp bộ 6 API thống kê chuyên sâu cho module Trả hàng &amp; Hoàn tiền
 * ({@code /api/v1/admin/returns/statistics/...}).
 * Tách riêng khỏi {@link ReturnRequestAdminController} để giữ mã nguồn gọn gàng theo chuẩn phân lớp.
 */
@RestController
@RequestMapping("/admin/returns/statistics")
@Validated
@RequiredArgsConstructor
public class ReturnRequestStatisticsController {

    private final ReturnRequestStatisticsService returnRequestStatisticsService;

    /**
     * Chức năng: Lấy báo cáo tổng quan KPI trả hàng trong kỳ và bức tranh tồn đọng vận hành thời gian thực toàn hệ thống.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @return Đầu ra: {@link ResponseEntity} mã 200 OK kèm {@link ReturnRequestOverviewStatisticsResponse}.
     */
    @GetMapping("/overview")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<ApiResponse<ReturnRequestOverviewStatisticsResponse>> getOverviewStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReturnRequestOverviewStatisticsResponse response =
                returnRequestStatisticsService.getOverviewStatistics(from, to);
        return ResponseEntity.ok(ApiResponse.<ReturnRequestOverviewStatisticsResponse>builder()
                .code(HttpStatus.OK.value())
                .message("Lấy thống kê tổng quan trả hàng thành công.")
                .data(response)
                .build());
    }

    /**
     * Chức năng: Lấy thống kê tài chính hoàn tiền, phí ship khấu trừ từ khách, chi phí cước GHN Shop bù lỗ
     * và tỷ lệ thất thoát doanh thu theo chuỗi thời gian ({@code day}, {@code week} hoặc {@code month}).
     *
     * @param period Đầu vào: Chu kỳ gom nhóm dữ liệu biểu đồ ({@code day}, {@code week} hoặc {@code month}; mặc định {@code day}).
     * @param from   Đầu vào: Ngày bắt đầu kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @param to     Đầu vào: Ngày kết thúc kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @return Đầu ra: {@link ResponseEntity} mã 200 OK kèm {@link ReturnRequestFinancialStatisticsResponse}.
     */
    @GetMapping("/financial")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<ApiResponse<ReturnRequestFinancialStatisticsResponse>> getFinancialStatistics(
            @RequestParam(defaultValue = "day") String period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReturnRequestFinancialStatisticsResponse response =
                returnRequestStatisticsService.getFinancialStatistics(period, from, to);
        return ResponseEntity.ok(ApiResponse.<ReturnRequestFinancialStatisticsResponse>builder()
                .code(HttpStatus.OK.value())
                .message("Lấy thống kê tài chính hoàn tiền thành công.")
                .data(response)
                .build());
    }

    /**
     * Chức năng: Lấy thống kê cơ cấu lý do trả hàng (hàng lỗi, giao sai, đổi ý) và độ lệch kiểm định tại kho.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @return Đầu ra: {@link ResponseEntity} mã 200 OK kèm {@link ReturnRequestReasonStatisticsResponse}.
     */
    @GetMapping("/reasons")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<ApiResponse<ReturnRequestReasonStatisticsResponse>> getReasonStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReturnRequestReasonStatisticsResponse response =
                returnRequestStatisticsService.getReasonStatistics(from, to);
        return ResponseEntity.ok(ApiResponse.<ReturnRequestReasonStatisticsResponse>builder()
                .code(HttpStatus.OK.value())
                .message("Lấy thống kê lý do trả hàng thành công.")
                .data(response)
                .build());
    }

    /**
     * Chức năng: Lấy thống kê Top biến thể (màu sắc, kích cỡ) bị trả nhiều nhất và hiệu quả thu hồi tồn kho bán lại.
     *
     * @param topLimit Đầu vào: Số lượng biến thể đứng đầu tối đa cần trả về (từ 1 đến 100, mặc định 10).
     * @param from     Đầu vào: Ngày bắt đầu kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @param to       Đầu vào: Ngày kết thúc kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @return Đầu ra: {@link ResponseEntity} mã 200 OK kèm {@link ReturnRequestProductStatisticsResponse}.
     */
    @GetMapping("/products")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<ApiResponse<ReturnRequestProductStatisticsResponse>> getProductStatistics(
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "Số lượng biến thể tối đa phải ít nhất là 1.")
            @Max(value = 100, message = "Số lượng biến thể tối đa không được vượt quá 100.") Integer topLimit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReturnRequestProductStatisticsResponse response =
                returnRequestStatisticsService.getProductStatistics(topLimit, from, to);
        return ResponseEntity.ok(ApiResponse.<ReturnRequestProductStatisticsResponse>builder()
                .code(HttpStatus.OK.value())
                .message("Lấy thống kê sản phẩm trả hàng và tồn kho thành công.")
                .data(response)
                .build());
    }

    /**
     * Chức năng: Lấy thống kê phân bổ 8 trạng thái phiếu trả hàng, thời gian xử lý trung bình từng khâu
     * và tỷ lệ tuân thủ SLA 2 ngày làm việc.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @return Đầu ra: {@link ResponseEntity} mã 200 OK kèm {@link ReturnRequestSlaStatisticsResponse}.
     */
    @GetMapping("/sla-performance")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<ApiResponse<ReturnRequestSlaStatisticsResponse>> getSlaPerformanceStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReturnRequestSlaStatisticsResponse response =
                returnRequestStatisticsService.getSlaPerformanceStatistics(from, to);
        return ResponseEntity.ok(ApiResponse.<ReturnRequestSlaStatisticsResponse>builder()
                .code(HttpStatus.OK.value())
                .message("Lấy thống kê hiệu suất SLA trả hàng thành công.")
                .data(response)
                .build());
    }

    /**
     * Chức năng: Lấy danh sách cảnh báo khách hàng trả hàng bất thường trong kỳ (chỉ dành cho Quản trị viên {@code ADMIN}).
     *
     * @param minReturns Đầu vào: Ngưỡng số lượng phiếu trả tối thiểu trong kỳ để cảnh báo (ít nhất 1, mặc định 2).
     * @param topLimit   Đầu vào: Số lượng khách hàng tối đa trả về (từ 1 đến 100, mặc định 10).
     * @param from       Đầu vào: Ngày bắt đầu kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @param to         Đầu vào: Ngày kết thúc kỳ thống kê (ISO {@code YYYY-MM-DD}, tùy chọn).
     * @return Đầu ra: {@link ResponseEntity} mã 200 OK kèm {@link ReturnRequestCustomerRiskStatisticsResponse}.
     */
    @GetMapping("/customer-risks")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<ReturnRequestCustomerRiskStatisticsResponse>> getCustomerRiskStatistics(
            @RequestParam(defaultValue = "2")
            @Min(value = 1, message = "Ngưỡng số phiếu trả hàng tối thiểu phải ít nhất là 1.") Integer minReturns,
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "Số lượng khách hàng tối đa phải ít nhất là 1.")
            @Max(value = 100, message = "Số lượng khách hàng tối đa không được vượt quá 100.") Integer topLimit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReturnRequestCustomerRiskStatisticsResponse response =
                returnRequestStatisticsService.getCustomerRiskStatistics(minReturns, topLimit, from, to);
        return ResponseEntity.ok(ApiResponse.<ReturnRequestCustomerRiskStatisticsResponse>builder()
                .code(HttpStatus.OK.value())
                .message("Lấy thống kê cảnh báo rủi ro khách hàng trả hàng thành công.")
                .data(response)
                .build());
    }
}
