package iuh.fit.fashionwebsite.controller.voucher;

import iuh.fit.fashionwebsite.dto.response.ApiResponse;
import iuh.fit.fashionwebsite.dto.voucher.CreateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.UpdateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.ValidateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.VoucherCalculationResult;
import iuh.fit.fashionwebsite.dto.voucher.VoucherResponse;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.service.user.UserService;
import iuh.fit.fashionwebsite.service.voucher.VoucherService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/vouchers")
@RequiredArgsConstructor
public class VoucherController {

    private final VoucherService voucherService;
    private final UserService userService;

    /**
     * 1. Kiểm tra mã voucher và tính số tiền giảm tạm tính cho Giỏ hàng / Checkout
     */
    @PostMapping("/validate")
    public ApiResponse<VoucherCalculationResult> validateVoucher(@RequestBody @Valid ValidateVoucherRequest request) {
        User currentUser = userService.getCurrentUserEntity();
        Long userId = currentUser != null ? currentUser.getId() : null;

        VoucherCalculationResult result = voucherService.calculateDiscount(request, userId);
        return ApiResponse.<VoucherCalculationResult>builder()
                .code(200)
                .message("Áp dụng mã giảm giá thành công")
                .data(result)
                .build();
    }

    /**
     * 2. Lấy danh sách voucher công khai đang có hiệu lực (kèm số lượt dùng còn lại của tài khoản)
     */
    @GetMapping("/available")
    public ApiResponse<List<VoucherResponse>> getAvailableVouchers() {
        Long userId = null;
        try {
            User currentUser = userService.getCurrentUserEntity();
            if (currentUser != null) {
                userId = currentUser.getId();
            }
        } catch (Exception ignored) {
        }
        return ApiResponse.<List<VoucherResponse>>builder()
                .code(200)
                .message("Lấy danh sách voucher thành công")
                .data(voucherService.getAvailableVouchers(userId))
                .build();
    }

    /**
     * 3. Admin: Tạo mới Voucher
     */
    @PostMapping("/admin")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<VoucherResponse> createVoucher(@RequestBody @Valid CreateVoucherRequest request) {
        return ApiResponse.<VoucherResponse>builder()
                .code(201)
                .message("Tạo voucher thành công")
                .data(voucherService.createVoucher(request))
                .build();
    }

    /**
     * 4. Admin: Lấy danh sách voucher phân trang
     */
    @GetMapping("/admin")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<Page<VoucherResponse>> getAllVouchers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        Pageable pageable = PageRequest.of(page, size);
        return ApiResponse.<Page<VoucherResponse>>builder()
                .code(200)
                .message("Lấy danh sách voucher thành công")
                .data(voucherService.getAllVouchers(pageable))
                .build();
    }

    /**
     * 5. Admin: Bật/Tắt trạng thái hoạt động của voucher
     */
    @PatchMapping("/admin/{id}/toggle")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<VoucherResponse> toggleVoucherStatus(@PathVariable Long id) {
        return ApiResponse.<VoucherResponse>builder()
                .code(200)
                .message("Cập nhật trạng thái voucher thành công")
                .data(voucherService.toggleVoucherStatus(id))
                .build();
    }

    /**
     * 6. Admin: Cập nhật thông tin voucher
     */
    @PutMapping("/admin/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<VoucherResponse> updateVoucher(
            @PathVariable Long id,
            @RequestBody @Valid UpdateVoucherRequest request
    ) {
        return ApiResponse.<VoucherResponse>builder()
                .code(200)
                .message("Cập nhật voucher thành công")
                .data(voucherService.updateVoucher(id, request))
                .build();
    }

    /**
     * 7. Admin: Xóa voucher
     */
    @DeleteMapping("/admin/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ApiResponse<Void> deleteVoucher(@PathVariable Long id) {
        voucherService.deleteVoucher(id);
        return ApiResponse.<Void>builder()
                .code(200)
                .message("Xóa voucher thành công")
                .build();
    }
}
