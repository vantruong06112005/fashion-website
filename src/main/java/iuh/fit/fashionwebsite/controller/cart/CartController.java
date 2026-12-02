package iuh.fit.fashionwebsite.controller.cart;

import iuh.fit.fashionwebsite.dto.request.CartItemAddRequest;
import iuh.fit.fashionwebsite.dto.request.CartItemUpdateRequest;
import iuh.fit.fashionwebsite.dto.response.ApiResponse;
import iuh.fit.fashionwebsite.dto.response.CartResponse;
import iuh.fit.fashionwebsite.service.cart.CartService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
// [Khang] GIỎ HÀNG - API: base /api/v1/cart (context-path /api/v1 trong application.properties)
@RequestMapping("/cart")
@RequiredArgsConstructor
// [Khang] PHÂN QUYỀN GIỎ HÀNG - cả class chỉ cho CUSTOMER; ADMIN/STAFF gọi => 403, chưa đăng nhập => 401
@PreAuthorize("hasRole('CUSTOMER')")
public class CartController {
    // [Khang] Controller chỉ nhận request và gọi Service (phân tầng Controller - Service - Repository)
    private final CartService cartService;

    @GetMapping
    // [Khang] XEM GIỎ HÀNG - GET /cart, trả DTO CartResponse (không trả entity)
    public ApiResponse<CartResponse> getMyCart() {
        return ApiResponse.<CartResponse>builder().code(200)
                .data(cartService.getMyCart()).build();
    }

    @PostMapping("/items")
    // [Khang] THÊM VÀO GIỎ - POST /cart/items; @Valid kiểm tra variantId, quantity >= 1 trước khi vào service
    public ApiResponse<CartResponse> addItem(@Valid @RequestBody CartItemAddRequest request) {
        return ApiResponse.<CartResponse>builder().code(200)
                .message("Item added to cart successfully").data(cartService.addItem(request)).build();
    }

    @PutMapping("/items/{id}")
    // [Khang] SỬA SỐ LƯỢNG GIỎ - PUT /cart/items/{id}
    public ApiResponse<CartResponse> updateItem(@PathVariable Long id,
            @Valid @RequestBody CartItemUpdateRequest request) {
        return ApiResponse.<CartResponse>builder().code(200)
                .message("Cart item updated successfully").data(cartService.updateItem(id, request)).build();
    }

    @DeleteMapping("/items/{id}")
    // [Khang] XÓA 1 DÒNG GIỎ - DELETE /cart/items/{id}
    public ApiResponse<CartResponse> removeItem(@PathVariable Long id) {
        return ApiResponse.<CartResponse>builder().code(200)
                .message("Cart item removed successfully").data(cartService.removeItem(id)).build();
    }

    @DeleteMapping("/items")
    // [Khang] XÓA TOÀN BỘ GIỎ - DELETE /cart/items
    public ApiResponse<CartResponse> clear() {
        return ApiResponse.<CartResponse>builder().code(200)
                .message("Cart cleared successfully").data(cartService.clear()).build();
    }
}
