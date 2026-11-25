package iuh.fit.fashionwebsite.service.returns;

import iuh.fit.fashionwebsite.dto.response.ReturnRequestCustomerRiskStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestFinancialStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestOverviewStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestProductStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestReasonStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestSlaStatisticsResponse;

import java.time.LocalDate;

/**
 * Interface dịch vụ cung cấp các báo cáo thống kê cho module Trả hàng &amp; Hoàn tiền phía Nhân viên / Quản trị viên.
 * Bao gồm 6 góc nhìn: Tổng quan vận hành, Tài chính &amp; Reverse Logistics, Lý do &amp; Độ lệch kiểm định,
 * Sản phẩm/Biến thể &amp; Tồn kho, Hiệu suất SLA 2 ngày làm việc và Cảnh báo rủi ro khách hàng.
 */
public interface ReturnRequestStatisticsService {

    /**
     * Chức năng: Thống kê tổng quan KPI trả hàng trong kỳ lọc và tình trạng tồn đọng vận hành hiện hành toàn hệ thống.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn; mặc định 30 ngày gần nhất tính tới {@code to}).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn; mặc định ngày hiện tại theo múi giờ Việt Nam).
     * @return Đầu ra: {@link ReturnRequestOverviewStatisticsResponse} chứa số liệu kỳ và backlog thời gian thực.
     */
    ReturnRequestOverviewStatisticsResponse getOverviewStatistics(LocalDate from, LocalDate to);

    /**
     * Chức năng: Thống kê dòng tiền hoàn trả, phí ship khấu trừ từ khách, chi phí ship chiều về cửa hàng phải bù lỗ
     * và tỷ lệ thất thoát doanh thu theo chuỗi thời gian (ngày, tuần hoặc tháng).
     *
     * @param period Đầu vào: Chu kỳ gom nhóm dữ liệu biểu đồ ({@code day}, {@code week} hoặc {@code month}; mặc định {@code day}).
     * @param from   Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to     Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestFinancialStatisticsResponse} chứa tổng hợp kỳ và mảng điểm vẽ biểu đồ.
     */
    ReturnRequestFinancialStatisticsResponse getFinancialStatistics(String period, LocalDate from, LocalDate to);

    /**
     * Chức năng: Thống kê cơ cấu nhóm lý do trả hàng và mức độ chênh lệch giữa lý do khách khai báo với kết quả kiểm kho.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestReasonStatisticsResponse} chứa phân tích từng lý do và độ lệch kiểm định.
     */
    ReturnRequestReasonStatisticsResponse getReasonStatistics(LocalDate from, LocalDate to);

    /**
     * Chức năng: Thống kê Top biến thể (màu sắc, kích cỡ) bị trả hàng nhiều nhất và hiệu quả thu hồi hàng bán lại (Restock vs. Write-off).
     *
     * @param topLimit Đầu vào: Số lượng biến thể đứng đầu tối đa cần trả về (mặc định 10).
     * @param from     Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to       Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestProductStatisticsResponse} chứa chỉ số thu hồi tồn kho và danh sách Top biến thể.
     */
    ReturnRequestProductStatisticsResponse getProductStatistics(Integer topLimit, LocalDate from, LocalDate to);

    /**
     * Chức năng: Thống kê phân bổ 8 trạng thái phiếu trả hàng, thời gian xử lý trung bình từng chặng
     * và tỷ lệ tuân thủ cam kết SLA 2 ngày làm việc.
     *
     * @param from Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to   Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestSlaStatisticsResponse} chứa phễu trạng thái, thời gian trung bình và thống kê SLA.
     */
    ReturnRequestSlaStatisticsResponse getSlaPerformanceStatistics(LocalDate from, LocalDate to);

    /**
     * Chức năng: Thống kê danh sách khách hàng có tần suất trả hàng cao hoặc dấu hiệu bất thường trong kỳ (dành riêng cho ADMIN).
     *
     * @param minReturns Đầu vào: Ngưỡng số lượng phiếu trả tối thiểu trong kỳ để đưa vào danh sách cảnh báo (mặc định 2).
     * @param topLimit   Đầu vào: Số lượng khách hàng tối đa trả về (mặc định 10).
     * @param from       Đầu vào: Ngày bắt đầu kỳ thống kê (tùy chọn).
     * @param to         Đầu vào: Ngày kết thúc kỳ thống kê (tùy chọn).
     * @return Đầu ra: {@link ReturnRequestCustomerRiskStatisticsResponse} chứa danh sách khách hàng cần rà soát.
     */
    ReturnRequestCustomerRiskStatisticsResponse getCustomerRiskStatistics(
            Integer minReturns,
            Integer topLimit,
            LocalDate from,
            LocalDate to
    );
}
