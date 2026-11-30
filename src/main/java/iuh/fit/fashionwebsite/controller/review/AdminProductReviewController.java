package iuh.fit.fashionwebsite.controller.review;

import iuh.fit.fashionwebsite.dto.request.review.HandleReviewRequest;
import iuh.fit.fashionwebsite.dto.response.ApiResponse;
import iuh.fit.fashionwebsite.dto.response.review.ProductReviewResponse;
import iuh.fit.fashionwebsite.service.review.ProductReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/product-reviews")
@Validated
@RequiredArgsConstructor
public class AdminProductReviewController {

    private final ProductReviewService productReviewService;

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<ProductReviewResponse> getById(@PathVariable Long id) {
        return ApiResponse.<ProductReviewResponse>builder()
                .code(200)
                .message("Fetched admin product review detail successfully")
                .data(productReviewService.getAdminReviewDetail(id))
                .build();
    }

    @PostMapping("/{id}/handle")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<ProductReviewResponse> handle(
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
