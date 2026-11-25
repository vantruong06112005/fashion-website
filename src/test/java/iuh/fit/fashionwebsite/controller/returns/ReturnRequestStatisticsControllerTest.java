package iuh.fit.fashionwebsite.controller.returns;

import iuh.fit.fashionwebsite.config.SecurityConfig;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestCustomerRiskStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestFinancialStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestOverviewStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestProductStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestReasonStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestSlaStatisticsResponse;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.GlobalExceptionHandler;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestErrorCode;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestExceptionHandler;
import iuh.fit.fashionwebsite.security.CustomJwtDecoder;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestStatisticsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lớp kiểm thử tầng WebMvc cho {@link ReturnRequestStatisticsController} (6 API thống kê trả hàng &amp; hoàn tiền).
 * Xác minh phân quyền ({@code 401}, {@code 403} cho {@code CUSTOMER} và {@code STAFF} ở endpoint rủi ro khách hàng),
 * validation tham số đầu vào và ánh xạ mã lỗi nghiệp vụ {@link ReturnRequestErrorCode}.
 */
@WebMvcTest(controllers = ReturnRequestStatisticsController.class,
        properties = "app.cors.allowed-origins=http://localhost")
@ContextConfiguration(classes = {
        ReturnRequestStatisticsController.class,
        SecurityConfig.class,
        GlobalExceptionHandler.class,
        ReturnRequestExceptionHandler.class
})
class ReturnRequestStatisticsControllerTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private ReturnRequestStatisticsService statisticsService;
    @MockitoBean private CustomJwtDecoder customJwtDecoder;

    @Test
    void anonymousIsUnauthorizedAndCustomerIsForbiddenOnAllStatisticsEndpoints() throws Exception {
        mvc.perform(get("/admin/returns/statistics/overview"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/admin/returns/statistics/overview")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Bạn không có quyền thực hiện thao tác trả hàng này."));

        mvc.perform(get("/admin/returns/statistics/financial")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isForbidden());

        // Nhân viên STAFF không được phép xem danh sách cảnh báo rủi ro khách hàng (chỉ ADMIN).
        mvc.perform(get("/admin/returns/statistics/customer-risks")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Bạn không có quyền thực hiện thao tác trả hàng này."));

        verifyNoInteractions(statisticsService);
    }

    @Test
    void staffCanAccessOperationalAndFinancialStatisticsEndpoints() throws Exception {
        when(statisticsService.getOverviewStatistics(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 25)))
                .thenReturn(ReturnRequestOverviewStatisticsResponse.builder()
                        .totalReturnRequests(12L)
                        .orderReturnRate(8.5)
                        .totalRefundedAmount(new BigDecimal("2400000"))
                        .build());

        when(statisticsService.getFinancialStatistics(eq("week"), any(), any()))
                .thenReturn(ReturnRequestFinancialStatisticsResponse.builder()
                        .period("week")
                        .totalRefundAmount(new BigDecimal("770000"))
                        .totalShopSubsidizedShippingFee(new BigDecimal("35000"))
                        .points(List.of())
                        .build());

        when(statisticsService.getReasonStatistics(any(), any()))
                .thenReturn(ReturnRequestReasonStatisticsResponse.builder()
                        .totalRequests(10L)
                        .pendingReclassifyToChangeOfMindCount(2L)
                        .reasons(List.of())
                        .build());

        when(statisticsService.getProductStatistics(eq(5), any(), any()))
                .thenReturn(ReturnRequestProductStatisticsResponse.builder()
                        .topLimit(5)
                        .restockRecoveryRate(80.0)
                        .topReturnedVariants(List.of())
                        .build());

        when(statisticsService.getSlaPerformanceStatistics(any(), any()))
                .thenReturn(ReturnRequestSlaStatisticsResponse.builder()
                        .totalRequests(10L)
                        .slaComplianceRate(90.0)
                        .build());

        mvc.perform(get("/admin/returns/statistics/overview")
                        .param("from", "2026-11-01")
                        .param("to", "2026-11-25")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalReturnRequests").value(12))
                .andExpect(jsonPath("$.data.orderReturnRate").value(8.5));

        mvc.perform(get("/admin/returns/statistics/financial")
                        .param("period", "week")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.period").value("week"))
                .andExpect(jsonPath("$.data.totalShopSubsidizedShippingFee").value(35000));

        mvc.perform(get("/admin/returns/statistics/reasons")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingReclassifyToChangeOfMindCount").value(2));

        mvc.perform(get("/admin/returns/statistics/products")
                        .param("topLimit", "5")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topLimit").value(5))
                .andExpect(jsonPath("$.data.restockRecoveryRate").value(80.0));

        mvc.perform(get("/admin/returns/statistics/sla-performance")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slaComplianceRate").value(90.0));
    }

    @Test
    void adminCanAccessCustomerRisksAndInvalidParametersReturn400() throws Exception {
        when(statisticsService.getCustomerRiskStatistics(eq(3), eq(10), any(), any()))
                .thenReturn(ReturnRequestCustomerRiskStatisticsResponse.builder()
                        .minReturns(3)
                        .topLimit(10)
                        .flaggedCustomerCount(1L)
                        .customers(List.of())
                        .build());

        mvc.perform(get("/admin/returns/statistics/customer-risks")
                        .param("minReturns", "3")
                        .param("topLimit", "10")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.flaggedCustomerCount").value(1));

        // topLimit = 0 vi phạm @Min(1) -> trả 400 Bad Request
        mvc.perform(get("/admin/returns/statistics/products")
                        .param("topLimit", "0")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isBadRequest());

        // Service báo lỗi INVALID_STATISTICS_PERIOD -> trả 400 Bad Request kèm message tiếng Việt
        when(statisticsService.getFinancialStatistics(eq("quarter"), any(), any()))
                .thenThrow(new AppException(ReturnRequestErrorCode.INVALID_STATISTICS_PERIOD));

        mvc.perform(get("/admin/returns/statistics/financial")
                        .param("period", "quarter")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("Chu kỳ thống kê không hợp lệ. Chỉ chấp nhận day, week hoặc month."));
    }
}
