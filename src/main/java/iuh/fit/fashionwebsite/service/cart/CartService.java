package iuh.fit.fashionwebsite.service.cart;

import iuh.fit.fashionwebsite.dto.request.CartItemAddRequest;
import iuh.fit.fashionwebsite.dto.request.CartItemUpdateRequest;
import iuh.fit.fashionwebsite.dto.response.CartResponse;

public interface CartService {
    CartResponse getMyCart();
    CartResponse addItem(CartItemAddRequest request);
    CartResponse updateItem(Long itemId, CartItemUpdateRequest request);
    CartResponse removeItem(Long itemId);
    CartResponse clear();
    void removePurchasedItems(java.util.Collection<Long> itemIds);
    java.util.List<iuh.fit.fashionwebsite.entity.CartItem> selectItems(iuh.fit.fashionwebsite.entity.User user, java.util.Collection<Long> itemIds);
}
