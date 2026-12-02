package iuh.fit.fashionwebsite.service.product;

import iuh.fit.fashionwebsite.dto.response.*;
import iuh.fit.fashionwebsite.entity.SpecialOfferProduct;
import iuh.fit.fashionwebsite.repository.SpecialOfferProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service @RequiredArgsConstructor
// [Khang] GIÁ ƯU ĐÃI - chọn ưu đãi PRODUCT tốt nhất cho sản phẩm, biến thể và dòng giỏ
public class ProductPricingService {
    private final SpecialOfferProductRepository offers;

    // [Khang] GIÁ ƯU ĐÃI SẢN PHẨM - 1 truy vấn ưu đãi cho cả danh sách (tránh N+1)
    public void enrich(List<ProductResponse> products) {
        if (products.isEmpty()) return;
        var ids = products.stream().map(ProductResponse::getId).toList();
        var byProduct = offers.findActiveForProducts(ids, LocalDateTime.now()).stream()
                .collect(Collectors.groupingBy(s -> s.getProduct().getId()));
        for (var product : products) {
            var candidates = byProduct.getOrDefault(product.getId(), List.of());
            // Product-level price uses basePrice and only offers applying to the entire product.
            product.setBestOffer(best(product.getBasePrice(), null, candidates));
            product.setDiscountedPrice(product.getBestOffer() == null ? product.getBasePrice() : product.getBestOffer().getDiscountedPrice());
            if (product.getVariants() != null) for (var variant : product.getVariants()) {
                variant.setBestOffer(best(variant.getPrice(), variant.getId(), candidates));
                variant.setDiscountedPrice(variant.getBestOffer() == null ? variant.getPrice() : variant.getBestOffer().getDiscountedPrice());
                if (Boolean.TRUE.equals(variant.getIsActive()) && variant.getStockQuantity() != null && variant.getStockQuantity() > 0
                        && variant.getBestOffer() != null && (product.getBestOffer() == null ||
                        variant.getBestOffer().getDiscountAmount().compareTo(product.getBestOffer().getDiscountAmount()) > 0)) {
                    product.setBestOffer(variant.getBestOffer());
                    product.setDiscountedPrice(variant.getDiscountedPrice());
                }
            }
        }
    }

    // [Khang] GIÁ ƯU ĐÃI TRONG GIỎ - tính unitPrice và subtotal theo giá sau giảm
    public void enrichCart(List<CartItemResponse> items) {
        if (items.isEmpty()) return;
        var ids = items.stream().map(CartItemResponse::getProductId).distinct().toList();
        var byProduct = offers.findActiveForProducts(ids, LocalDateTime.now()).stream()
                .collect(Collectors.groupingBy(link -> link.getProduct().getId()));
        for (var item : items) {
            var original = item.getOriginalPrice();
            var offer = best(original, item.getVariantId(), byProduct.getOrDefault(item.getProductId(), List.of()));
            item.setUnitPrice(offer == null ? original : offer.getDiscountedPrice());
            item.setSubtotal(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
        }
    }

    public ProductOfferResponse getBestProductOffer(
            Long productId,
            Long variantId,
            BigDecimal originalPrice
    ) {
        if (productId == null || originalPrice == null) {
            return null;
        }

        var candidates = offers.findActiveByProductId(productId, LocalDateTime.now());
        return best(originalPrice, variantId, candidates);
    }

    // [Khang] CHỌN ƯU ĐÃI TỐT NHẤT - bỏ ưu đãi của biến thể khác, bỏ ưu đãi có điều kiện đơn tối thiểu, chỉ loại PRODUCT
    static ProductOfferResponse best(BigDecimal price, Long variantId, List<SpecialOfferProduct> candidates) {
        if (price == null || price.signum() <= 0) return null;
        ProductOfferResponse best = null;
        for (var link : candidates) {
            if (link.getProductVariant() != null && !Objects.equals(link.getProductVariant().getId(), variantId)) continue;
            var offer = link.getSpecialOffer();
            // Conditional basket/shipping offers must not be advertised as automatic unit discounts.
            if (offer.getMinOrderAmount() != null && offer.getMinOrderAmount().signum() > 0) continue;
            if (!"PRODUCT".equalsIgnoreCase(offer.getOfferType())) continue;
            BigDecimal amount = offer.getDiscountAmount();
            if (amount == null || amount.signum() <= 0) amount = price.multiply(BigDecimal.valueOf(
                    offer.getDiscountPercent() == null ? 0 : offer.getDiscountPercent())).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            // [Khang] GIỚI HẠN GIẢM TỐI ĐA - không giảm quá maxDiscountAmount và không quá giá
            if (offer.getMaxDiscountAmount() != null) amount = amount.min(offer.getMaxDiscountAmount());
            amount = amount.max(BigDecimal.ZERO).min(price).setScale(2, RoundingMode.HALF_UP);
            // [Khang] SO SÁNH ƯU ĐÃI - lấy số tiền giảm lớn nhất; bằng nhau thì lấy id ưu đãi nhỏ hơn
            if (amount.signum() > 0 && (best == null || amount.compareTo(best.getDiscountAmount()) > 0 ||
                    (amount.compareTo(best.getDiscountAmount()) == 0 && offer.getId().compareTo(best.getId()) < 0))) {
                best = ProductOfferResponse.builder().id(offer.getId()).variantId(variantId).title(offer.getTitle())
                        .discountAmount(amount).originalPrice(price).discountedPrice(price.subtract(amount))
                        .endDate(offer.getEndDate()).build();
            }
        }
        return best;
    }
}
