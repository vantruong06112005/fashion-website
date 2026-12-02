package iuh.fit.fashionwebsite.service.cart;

import iuh.fit.fashionwebsite.dto.request.CartItemAddRequest;
import iuh.fit.fashionwebsite.dto.request.CartItemUpdateRequest;
import iuh.fit.fashionwebsite.dto.response.CartItemResponse;
import iuh.fit.fashionwebsite.dto.response.CartResponse;
import iuh.fit.fashionwebsite.entity.Cart;
import iuh.fit.fashionwebsite.entity.CartItem;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.BehaviorType;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.mapper.CartItemMapper;
import iuh.fit.fashionwebsite.repository.CartItemRepository;
import iuh.fit.fashionwebsite.repository.CartRepository;
import iuh.fit.fashionwebsite.repository.ProductVariantRepository;
import iuh.fit.fashionwebsite.service.user.UserBehaviorService;
import iuh.fit.fashionwebsite.service.user.UserService;
import iuh.fit.fashionwebsite.service.product.ProductPricingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
// [Khang] TRANSACTION GIỎ HÀNG - đặt ở tầng Service cho cả class: mỗi method là 1 giao dịch, lỗi giữa chừng thì rollback hết
@Transactional
@Slf4j
// [Khang] GIỎ HÀNG - nghiệp vụ chính của giỏ (UC002 thêm vào giỏ, FR-10)
public class CartServiceImpl implements CartService {
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductVariantRepository variantRepository;
    private final UserService userService;
    private final CartItemMapper itemMapper;
    private final UserBehaviorService behaviorService;
    private final ProductPricingService pricingService;

    @Override
    // [Khang] readOnly = true: chỉ đọc nên Hibernate không cần kiểm tra thay đổi, nhẹ hơn
    @Transactional(readOnly = true)
    // [Khang] XEM GIỎ HÀNG - lấy giỏ theo user trong JWT; chưa có giỏ thì trả giỏ rỗng, KHÔNG tạo bản ghi
    public CartResponse getMyCart() {
        User user = userService.getCurrentUserEntity();
        return cartRepository.findByUserId(user.getId())
                .map(this::toResponse)
                .orElseGet(this::emptyCart);
    }

    @Override
    // [Khang] THÊM VÀO GIỎ (UC002) - bắt đầu luồng thêm biến thể vào giỏ
    public CartResponse addItem(CartItemAddRequest request) {
        // [Khang] THÊM VÀO GIỎ - B1: lấy khách đang đăng nhập từ JWT (không nhận userId từ client)
        User user = userService.getCurrentUserEntity();
        // [Khang] THÊM VÀO GIỎ - B2: tìm biến thể, không có => 404 PRODUCT_VARIANT_NOT_FOUND
        ProductVariant variant = variantRepository.findById(request.getVariantId())
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_VARIANT_NOT_FOUND));
        // [Khang] THÊM VÀO GIỎ - B3: biến thể/sản phẩm/danh mục phải đang bán, chưa xóa mềm
        checkAvailable(variant);

        // [Khang] THÊM VÀO GIỎ - B4: lấy giỏ của khách, chưa có thì tạo mới
        Cart cart = cartRepository.findByUserId(user.getId()).orElseGet(() ->
                cartRepository.save(Cart.builder().user(user).build()));
        // [Khang] GỘP DÒNG GIỎ - B5: đã có biến thể này trong giỏ thì dùng lại dòng cũ, chưa có thì tạo dòng số lượng 0
        CartItem item = cartItemRepository.findByCartIdAndProductVariantId(cart.getId(), variant.getId())
                .orElseGet(() -> CartItem.builder().cart(cart).productVariant(variant).quantity(0).build());
        // [Khang] GỘP DÒNG GIỎ - B6: cộng số lượng cũ + mới; dùng long để không tràn số int
        long newQuantity = (long) item.getQuantity() + request.getQuantity();
        // [Khang] KIỂM TRA TỒN KHO - B7: tổng số lượng không vượt tồn kho, vượt => 400 INSUFFICIENT_STOCK
        checkStock(variant, newQuantity);
        item.setQuantity((int) newQuantity);
        // [Khang] THÊM VÀO GIỎ - B8: lưu dòng giỏ
        cartItemRepository.save(item);
        // [Khang] GHI HÀNH VI - phục vụ gợi ý sản phẩm, lỗi ở đây không làm hỏng thêm giỏ
        trackBehavior(user.getId(), variant, BehaviorType.ADD_TO_CART);
        // [Khang] THÊM VÀO GIỎ - B9: trả lại cả giỏ, giá tính ở backend
        return toResponse(cart);
    }

    @Override
    // [Khang] SỬA SỐ LƯỢNG GIỎ - đặt lại số lượng (không cộng dồn)
    public CartResponse updateItem(Long itemId, CartItemUpdateRequest request) {
        User user = userService.getCurrentUserEntity();
        Cart cart = getCart(user.getId());
        // [Khang] CHẶN SỬA GIỎ NGƯỜI KHÁC - tìm dòng theo itemId + cartId của chính khách
        CartItem item = getItem(cart.getId(), itemId);
        checkAvailable(item.getProductVariant());
        // [Khang] KIỂM TRA TỒN KHO khi sửa số lượng
        checkStock(item.getProductVariant(), request.getQuantity());
        item.setQuantity(request.getQuantity());
        cartItemRepository.save(item);
        return toResponse(cart);
    }

    @Override
    // [Khang] XÓA 1 DÒNG GIỎ - dòng ngừng bán vẫn xóa được
    public CartResponse removeItem(Long itemId) {
        User user = userService.getCurrentUserEntity();
        Cart cart = getCart(user.getId());
        CartItem item = getItem(cart.getId(), itemId);
        ProductVariant removedVariant = item.getProductVariant();
        cartItemRepository.delete(item);
        cartItemRepository.flush();
        trackBehavior(user.getId(), removedVariant, BehaviorType.REMOVE_FROM_CART);
        return toResponse(cart);
    }

    @Transactional
    // [Khang] XÓA TOÀN BỘ GIỎ - xóa hết dòng của giỏ hiện tại
    public CartResponse clear() {
        User user = userService.getCurrentUserEntity();
        return cartRepository.findByUserId(user.getId())
                .map(cart -> {
                    cartItemRepository.deleteAllByCartId(cart.getId());
                    cart.getItems().clear();
                    return toResponse(cart);
                })
                .orElseGet(this::emptyCart);
    }

    @Transactional
    // [Khang] XÓA MÓN ĐÃ MUA KHỎI GIỎ - gọi sau khi đặt hàng thành công (chỉ xóa đúng các món đã chọn)
    public void removePurchasedItems(java.util.Collection<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return;
        }
        User user = userService.getCurrentUserEntity();
        Cart cart = getCart(user.getId());
        for (Long itemId : itemIds) {
            cartItemRepository.findByIdAndCartId(itemId, cart.getId()).ifPresent(item -> {
                cart.getItems().removeIf(existing -> existing.getId().equals(item.getId()));
                cartItemRepository.delete(item);
            });
        }
        cartItemRepository.flush();
    }

    // Lấy các dòng giỏ được chọn để mua; không truyền id thì lấy toàn bộ giỏ
    // [Khang] CHECKBOX GIỎ HÀNG (backend) - lấy các dòng được tick để thanh toán; không gửi id thì lấy cả giỏ
    public java.util.List<CartItem> selectItems(User user, java.util.Collection<Long> itemIds) {
        if (user.getCart() == null || user.getCart().getItems().isEmpty()) {
            throw new AppException(ErrorCode.CART_ITEM_NOT_FOUND);
        }
        java.util.List<CartItem> all = user.getCart().getItems();
        if (itemIds == null || itemIds.isEmpty()) {
            return new java.util.ArrayList<>(all);
        }
        java.util.Set<Long> wanted = new java.util.HashSet<>(itemIds);
        java.util.List<CartItem> selected = all.stream()
                .filter(item -> wanted.contains(item.getId()))
                .collect(java.util.stream.Collectors.toList());
        // [Khang] CHECKBOX GIỎ HÀNG - có id không thuộc giỏ của khách => 404, chặn mua hộ giỏ người khác
        if (selected.size() != wanted.size()) {
            throw new AppException(ErrorCode.CART_ITEM_NOT_FOUND);
        }
        return selected;
    }

    // Ghi hành vi giỏ hàng; lỗi theo dõi không được làm hỏng nghiệp vụ giỏ hàng
    // [Khang] GHI HÀNH VI - bọc try/catch: lỗi phụ chỉ log, không rollback nghiệp vụ giỏ
    private void trackBehavior(Long userId, ProductVariant variant, BehaviorType type) {
        try {
            if (variant != null && variant.getProduct() != null) {
                behaviorService.track(userId, variant.getProduct().getId(), variant.getId(), type);
            }
        } catch (RuntimeException e) {
            log.warn("Không ghi được hành vi {} của user {}", type, userId, e);
        }
    }

    // [Khang] LẤY GIỎ CỦA KHÁCH - không có giỏ => 404 CART_ITEM_NOT_FOUND
    private Cart getCart(Long userId) {
        return cartRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.CART_ITEM_NOT_FOUND));
    }

    // [Khang] CHẶN SỬA GIỎ NGƯỜI KHÁC - findByIdAndCartId: id dòng của người khác => 404 (không lộ là có tồn tại)
    private CartItem getItem(Long cartId, Long itemId) {
        return cartItemRepository.findByIdAndCartId(itemId, cartId)
                .orElseThrow(() -> new AppException(ErrorCode.CART_ITEM_NOT_FOUND));
    }

    // [Khang] KIỂM TRA CÒN BÁN - biến thể, sản phẩm, danh mục đều active và sản phẩm chưa xóa mềm, sai => 400 PRODUCT_VARIANT_UNAVAILABLE
    private void checkAvailable(ProductVariant variant) {
        Product product = variant.getProduct();
        if (!Boolean.TRUE.equals(variant.getIsActive()) || product == null
                || !Boolean.TRUE.equals(product.getIsActive()) || product.getDeletedAt() != null
                || product.getCategory() == null || !Boolean.TRUE.equals(product.getCategory().getIsActive())) {
            throw new AppException(ErrorCode.PRODUCT_VARIANT_UNAVAILABLE);
        }
    }

    // [Khang] KIỂM TRA TỒN KHO - số lượng phải >= 1 và <= stockQuantity, sai => 400 INSUFFICIENT_STOCK
    private void checkStock(ProductVariant variant, long quantity) {
        if (quantity < 1 || variant.getStockQuantity() == null || quantity > variant.getStockQuantity()) {
            throw new AppException(ErrorCode.INSUFFICIENT_STOCK);
        }
    }

    // [Khang] TÍNH TIỀN GIỎ HÀNG - đổi entity sang DTO rồi áp giá ưu đãi; tổng tiền tính ở backend, không tin giá frontend
    private CartResponse toResponse(Cart cart) {
        List<CartItemResponse> items = cartItemRepository.findAllByCartId(cart.getId()).stream()
                .map(itemMapper::toResponse).toList();
        // [Khang] GIÁ ƯU ĐÃI TRONG GIỎ - unitPrice = giá sau ưu đãi PRODUCT tốt nhất của đúng biến thể
        pricingService.enrichCart(items);
        int totalQuantity = items.stream().mapToInt(CartItemResponse::getQuantity).sum();
        BigDecimal totalPrice = items.stream().map(CartItemResponse::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return CartResponse.builder()
                .items(items).totalQuantity(totalQuantity).totalPrice(totalPrice).build();
    }

    // [Khang] GIỎ RỖNG - trả về khi khách chưa có giỏ
    private CartResponse emptyCart() {
        return CartResponse.builder().items(List.of())
                .totalQuantity(0).totalPrice(BigDecimal.ZERO).build();
    }
}
