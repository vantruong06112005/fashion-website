package iuh.fit.fashionwebsite.controller.review;

import iuh.fit.fashionwebsite.dto.request.ProductReviewCreationRequest;
import iuh.fit.fashionwebsite.dto.request.ProductReviewUpdateRequest;
import iuh.fit.fashionwebsite.dto.request.review.AdminReviewAiSummaryRequest;
import iuh.fit.fashionwebsite.dto.request.review.HandleReviewRequest;
import iuh.fit.fashionwebsite.dto.request.review.ReportReviewRequest;
import iuh.fit.fashionwebsite.dto.response.ApiResponse;
import iuh.fit.fashionwebsite.dto.response.review.AdminReviewStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.review.ProductReviewResponse;
import iuh.fit.fashionwebsite.dto.response.review.ReviewSummaryResponse;
import iuh.fit.fashionwebsite.dto.response.review.ReviewableOrderItemResponse;
import iuh.fit.fashionwebsite.service.review.ProductReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/product-reviews")
@Validated
@RequiredArgsConstructor
@Slf4j
public class ProductReviewController {
    private final ProductReviewService productReviewService;

    // Lấy danh sách đánh giá sản phẩm (hỗ trợ lọc từ ngày - đến ngày cho Admin)
    @GetMapping
    public ApiResponse<List<ProductReviewResponse>> getAll(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime to
    ) {
        return ApiResponse.<List<ProductReviewResponse>>builder()
                .code(200)
                .message("Fetched product reviews successfully")
                .data(productReviewService.getAll(from, to))
                .build();
    }

    // Endpoint thống kê số liệu đánh giá cho Admin
    @GetMapping("/admin/statistics")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<AdminReviewStatisticsResponse> getAdminStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime to
    ) {
        return ApiResponse.<AdminReviewStatisticsResponse>builder()
                .code(200)
                .message("Fetched admin review statistics successfully")
                .data(productReviewService.getAdminStatistics(from, to))
                .build();
    }

    // Endpoint phân tích & tóm tắt đánh giá bằng AI cho Quản trị viên
    @PostMapping("/admin/ai-summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<String> generateAiSummary(
            @RequestBody @Valid AdminReviewAiSummaryRequest request
    ) {
        return ApiResponse.<String>builder()
                .code(200)
                .message("Generated AI review summary successfully")
                .data(productReviewService.generateAiReviewSummary(request.getPrompt()))
                .build();
    }

    // Lấy chi tiết 1 đánh giá theo ID
    @GetMapping("/{id}")
    public ApiResponse<ProductReviewResponse> getById(@PathVariable Long id) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(200)
                .message("Fetched product review detail successfully")
                .data(productReviewService.findById(id))
                .build();
    }

    // Tạo đánh giá mới (nhận DTO ProductReviewCreationRequest chuẩn kiến trúc)
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF', 'CUSTOMER')")
    public ApiResponse<ProductReviewResponse> create(
            @RequestBody @Valid ProductReviewCreationRequest request
    ) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(201)
                .message("Product review has been created successfully")
                .data(productReviewService.create(request))
                .build();
    }

    // Cập nhật đánh giá theo ID (nhận DTO ProductReviewUpdateRequest chuẩn kiến trúc)
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF', 'CUSTOMER')")
    public ApiResponse<ProductReviewResponse> update(
            @PathVariable Long id,
            @RequestBody @Valid ProductReviewUpdateRequest request
    ) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(200)
                .message("Product review has been updated successfully")
                .data(productReviewService.update(id, request))
                .build();
    }

    // Xóa đánh giá theo ID
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF', 'CUSTOMER')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        productReviewService.delete(id);
        return ApiResponse.<Void>builder()
                .code(200)
                .message("Product review has been deleted successfully")
                .build();
    }

    // Lấy đánh giá của một sản phẩm, có phân trang (mặc định 10 đánh giá mỗi trang, mới nhất trước)
    // và có thể lọc theo số sao bằng tham số ?rating=...
    @GetMapping("/product/{productId}")
    public ApiResponse<Page<ProductReviewResponse>> getByProduct(
            @PathVariable Long productId,
            @RequestParam(required = false) Integer rating,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.<Page<ProductReviewResponse>>builder()
                .code(200)
                .message("Fetched product reviews successfully")
                .data(productReviewService.getByProduct(productId, rating, pageable))
                .build();
    }

    // Lấy thống kê đánh giá của một sản phẩm: điểm trung bình, tổng số lượt và số lượt theo từng mức sao
    @GetMapping("/product/{productId}/summary")
    public ApiResponse<ReviewSummaryResponse> getSummary(@PathVariable Long productId) {
        return ApiResponse.<ReviewSummaryResponse>builder()
                .code(200)
                .message("Fetched review summary successfully")
                .data(productReviewService.getSummary(productId))
                .build();
    }

    // Lấy danh sách đánh giá của người dùng đang đăng nhập
    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF', 'CUSTOMER')")
    public ApiResponse<List<ProductReviewResponse>> getMyReviews() {
        return ApiResponse.<List<ProductReviewResponse>>builder()
                .code(200)
                .message("Fetched my reviews successfully")
                .data(productReviewService.getMyReviews())
                .build();
    }

    // Lấy danh sách các dòng sản phẩm thuộc đơn hàng đã giao thành công (DELIVERED) của người dùng hiện tại
    // kèm trạng thái đã/chưa đánh giá (có thể lọc theo ?orderId=...)
    @GetMapping("/my-order-items")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF', 'CUSTOMER')")
    public ApiResponse<List<ReviewableOrderItemResponse>> getMyReviewableOrderItems(
            @RequestParam(required = false) Long orderId
    ) {
        return ApiResponse.<List<ReviewableOrderItemResponse>>builder()
                .code(200)
                .message("Fetched reviewable order items successfully")
                .data(productReviewService.getMyReviewableOrderItems(orderId))
                .build();
    }

    // Bước 1: Người dùng báo cáo đánh giá vi phạm
    @PostMapping("/{id}/report")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<ProductReviewResponse> reportReview(
            @PathVariable Long id,
            @RequestBody @Valid ReportReviewRequest request
    ) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(200)
                .message("Đã gửi báo cáo đánh giá thành công")
                .data(productReviewService.reportReview(id, request))
                .build();
    }

    // Bước 2: Admin và Staff lấy chi tiết 1 đánh giá để xử lý báo cáo
    @GetMapping("/admin/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<ProductReviewResponse> getAdminReviewDetail(@PathVariable Long id) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(200)
                .message("Fetched admin product review detail successfully")
                .data(productReviewService.getAdminReviewDetail(id))
                .build();
    }

    // Bước 2: Admin và Staff xử lý đánh giá (DISMISS | HIDE | DELETE)
    @PostMapping("/admin/{id}/handle")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<ProductReviewResponse> handleReview(
            @PathVariable Long id,
            @RequestBody @Valid HandleReviewRequest request
    ) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(200)
                .message("Đã xử lý đánh giá thành công")
                .data(productReviewService.handleReview(id, request))
                .build();
    }
}
