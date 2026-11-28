package iuh.fit.fashionwebsite.service.ai;

import iuh.fit.fashionwebsite.dto.response.ProductOfferResponse;
import iuh.fit.fashionwebsite.dto.response.ai.AiSuggestedProductResponse;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductImage;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.repository.ProductImageRepository;
import iuh.fit.fashionwebsite.repository.ProductRepository;
import iuh.fit.fashionwebsite.service.product.ProductPricingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Bộ nhớ đệm (In-Memory Cache) lưu trữ dữ liệu sản phẩm phục vụ AI Stylist:
 * 1. `catalog`: Chuỗi văn bản mô tả toàn bộ sản phẩm đang bán để nhúng vào System Prompt của Gemini.
 * 2. `productCardMap`: Map ánh xạ từ `productId -> AiSuggestedProductResponse` (chứa ảnh, giá KM, màu, size)
 *    giúp trích xuất nhanh danh sách thẻ sản phẩm đính kèm dưới tin nhắn chat mà không cần truy vấn lại DB mỗi lần chat.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductCatalogCache {

    /**
     * Regex bắt thẻ đánh dấu sản phẩm do System Prompt yêu cầu AI chèn vào câu trả lời.
     * Ví dụ: "Áo sơ mi trắng [[ID:12]]" hoặc "[[PRODUCT_ID:12]]".
     */
    private static final Pattern EXPLICIT_TAG_PATTERN =
            Pattern.compile("\\[\\[(?:PRODUCT_)?ID\\s*:\\s*(\\d+)\\]\\]", Pattern.CASE_INSENSITIVE);

    /**
     * Regex dự phòng trường hợp AI không dùng thẻ [[ID:x]] mà viết dạng tự nhiên như "Mã: 12", "Mã SP: 12", "ID: 12".
     */
    private static final Pattern INLINE_CODE_PATTERN =
            Pattern.compile("(?:Mã(?:\\s+SP|\\s+sản\\s+phẩm)?|ID)\\s*[:#]?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final ProductPricingService productPricingService;

    /** Chuỗi catalog dạng text nhúng vào prompt cho Gemini đọc */
    private volatile String catalog;

    /** Map lưu thông tin thẻ sản phẩm rút gọn theo ID để đính kèm vào response trả về cho Frontend */
    private volatile Map<Long, AiSuggestedProductResponse> productCardMap = Map.of();

    @EventListener(ApplicationReadyEvent.class)
    public void loadOnStartup() {
        refresh();
    }

    public String getCatalog() {
        String currentCatalog = catalog;
        if (currentCatalog == null) {
            throw new IllegalStateException("Product catalog cache has not been loaded");
        }
        return currentCatalog;
    }

    /**
     * Trích xuất danh sách các sản phẩm được AI nhắc tới trong câu trả lời (`rawAnswer`).
     * Áp dụng chiến lược khớp 3 tầng theo thứ tự ưu tiên để đảm bảo luôn lấy được thẻ sản phẩm:
     * - Tầng 1: Bắt theo thẻ chuẩn `[[ID:123]]` mà System Prompt đã hướng dẫn AI gắn sau tên sản phẩm.
     * - Tầng 2: Bắt theo cú pháp `Mã: 123` / `ID: 123` nếu AI viết mã sản phẩm theo dạng thông thường.
     * - Tầng 3: So khớp tên sản phẩm xuất hiện trong văn bản trả lời (sắp xếp theo vị trí xuất hiện đầu tiên).
     *
     * Lưu ý: Giới hạn tối đa 4 sản phẩm mỗi lượt trả lời để khung chat Frontend luôn gọn gàng.
     */
    public List<AiSuggestedProductResponse> extractMentionedProducts(String rawAnswer) {
        if (rawAnswer == null || rawAnswer.isBlank() || productCardMap.isEmpty()) {
            return List.of();
        }

        LinkedHashMap<Long, AiSuggestedProductResponse> matched = new LinkedHashMap<>();

        // 1. Bắt theo tag [[ID:123]] được AI chèn theo hướng dẫn trong System Prompt
        Matcher tagMatcher = EXPLICIT_TAG_PATTERN.matcher(rawAnswer);
        while (tagMatcher.find()) {
            try {
                Long id = Long.parseLong(tagMatcher.group(1));
                AiSuggestedProductResponse item = productCardMap.get(id);
                if (item != null) {
                    matched.putIfAbsent(id, item);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // 2. Bắt theo mẫu "Mã: 123" hoặc "ID: 123" trong câu trả lời
        Matcher codeMatcher = INLINE_CODE_PATTERN.matcher(rawAnswer);
        while (codeMatcher.find()) {
            try {
                Long id = Long.parseLong(codeMatcher.group(1));
                AiSuggestedProductResponse item = productCardMap.get(id);
                if (item != null) {
                    matched.putIfAbsent(id, item);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // 3. Đối chiếu theo tên sản phẩm xuất hiện trong văn bản trả lời (dự phòng khi AI quên gắn mã ID)
        String lowerAnswer = rawAnswer.toLowerCase(Locale.ROOT);
        List<Map.Entry<Integer, AiSuggestedProductResponse>> nameMatches = new ArrayList<>();
        for (AiSuggestedProductResponse item : productCardMap.values()) {
            if (matched.containsKey(item.getId()) || item.getName() == null) {
                continue;
            }
            String cleanName = item.getName().trim().toLowerCase(Locale.ROOT);
            if (cleanName.length() < 3) {
                continue;
            }
            int idx = lowerAnswer.indexOf(cleanName);
            if (idx >= 0) {
                nameMatches.add(Map.entry(idx, item));
            }
        }
        // Sắp xếp theo thứ tự sản phẩm được AI nhắc tới trước trong câu trả lời
        nameMatches.sort(Comparator.comparingInt(Map.Entry::getKey));
        for (Map.Entry<Integer, AiSuggestedProductResponse> entry : nameMatches) {
            matched.putIfAbsent(entry.getValue().getId(), entry.getValue());
        }

        return matched.values().stream().limit(4).toList();
    }

    /**
     * Làm sạch các thẻ đánh dấu kỹ thuật (`[[ID:123]]`, `(Mã: 123)`) khỏi văn bản trả lời của AI
     * trước khi hiển thị cho khách hàng trên giao diện chat.
     */
    public String cleanAnswerText(String rawAnswer) {
        if (rawAnswer == null) {
            return "";
        }
        return EXPLICIT_TAG_PATTERN.matcher(rawAnswer)
                .replaceAll("")
                .replaceAll("\\(\\s*Mã\\s*:\\s*\\d+\\s*\\)", "")
                .replaceAll("\\[\\s*Mã\\s*:\\s*\\d+\\s*\\]", "")
                .replaceAll("(?m)[ \\t]{2,}", " ")
                .trim();
    }

    public void refreshAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            refresh();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    refresh();
                } catch (RuntimeException e) {
                    log.error("Không thể cập nhật cache catalog sau khi sản phẩm thay đổi", e);
                }
            }
        });
    }

    /**
     * Làm mới đồng thời cả chuỗi catalog (cho prompt AI) và map thẻ sản phẩm (cho UI chat)
     * mỗi khi ứng dụng khởi động hoặc khi Admin thêm/sửa/xóa sản phẩm.
     */
    private void refresh() {
        List<Product> products = productRepository.findAllActiveForAiCatalog();
        String refreshedCatalog = products.isEmpty()
                ? "Hiện không có sản phẩm đang bán."
                : products.stream()
                        .map(this::formatProduct)
                        .collect(Collectors.joining("\n"));
        catalog = refreshedCatalog;

        Map<Long, AiSuggestedProductResponse> nextMap = new LinkedHashMap<>();
        for (Product product : products) {
            if (product.getId() != null) {
                nextMap.put(product.getId(), buildSuggestedCard(product));
            }
        }
        productCardMap = Collections.unmodifiableMap(nextMap);
        log.info("Đã nạp cache catalog AI với {} sản phẩm", products.size());
    }

    /**
     * Xây dựng dữ liệu thẻ sản phẩm thu gọn (`AiSuggestedProductResponse`) từ Entity `Product`:
     * - Lấy ảnh chính (ưu tiên ảnh có `isMain = true`, sau đó theo `displayOrder` tăng dần).
     * - Lọc danh sách màu sắc và kích cỡ từ các biến thể (`ProductVariant`) đang hoạt động và còn tồn kho.
     * - Tính giá sau khuyến mãi (`discountedPrice`) thông qua `ProductPricingService` (kiểm tra cả KM cấp sản phẩm và biến thể).
     */
    private AiSuggestedProductResponse buildSuggestedCard(Product product) {
        String mainImageUrl = null;
        try {
            List<ProductImage> images = productImageRepository.findAllByProductId((product.getId()));
            if (images != null && !images.isEmpty()) {
                mainImageUrl = images.stream()
                        .sorted(Comparator
                                .comparing((ProductImage img) -> !Boolean.TRUE.equals(img.getIsMain()))
                                .thenComparing(img -> img.getDisplayOrder() == null ? Integer.MAX_VALUE : img.getDisplayOrder()))
                        .map(ProductImage::getImageUrl)
                        .filter(url -> url != null && !url.isBlank())
                        .findFirst()
                        .orElse(null);
            }
        } catch (RuntimeException ignored) {
        }

        // Chỉ lấy các biến thể đang bật (isActive) và còn hàng (stockQuantity > 0)
        List<ProductVariant> activeVariants = product.getVariants() == null
                ? List.of()
                : product.getVariants().stream()
                        .filter(v -> Boolean.TRUE.equals(v.getIsActive())
                                && (v.getStockQuantity() == null || v.getStockQuantity() > 0))
                        .toList();

        List<String> colors = activeVariants.stream()
                .map(ProductVariant::getColor)
                .filter(c -> c != null && !c.isBlank())
                .distinct()
                .limit(5)
                .toList();

        List<String> sizes = activeVariants.stream()
                .map(ProductVariant::getSize)
                .filter(s -> s != null && !s.isBlank())
                .distinct()
                .limit(6)
                .toList();

        BigDecimal basePrice = product.getBasePrice() != null ? product.getBasePrice() : BigDecimal.ZERO;
        BigDecimal discountedPrice = null;
        try {
            // Kiểm tra khuyến mãi áp dụng chung cho toàn sản phẩm trước (variantId = null)
            ProductOfferResponse offer = productPricingService.getBestProductOffer(product.getId(), null, basePrice);
            // Nếu không có KM toàn sản phẩm, kiểm tra tiếp KM trên từng biến thể còn hàng để lấy mức giảm tốt nhất
            if (offer == null && !activeVariants.isEmpty()) {
                for (ProductVariant v : activeVariants) {
                    BigDecimal vPrice = v.getPrice() != null ? v.getPrice() : basePrice;
                    ProductOfferResponse vOffer = productPricingService.getBestProductOffer(product.getId(), v.getId(), vPrice);
                    if (vOffer != null && (offer == null || vOffer.getDiscountAmount().compareTo(offer.getDiscountAmount()) > 0)) {
                        offer = vOffer;
                    }
                }
            }
            if (offer != null && offer.getDiscountedPrice() != null
                    && offer.getDiscountedPrice().compareTo(basePrice) < 0) {
                discountedPrice = offer.getDiscountedPrice();
            }
        } catch (RuntimeException ignored) {
        }

        return AiSuggestedProductResponse.builder()
                .id(product.getId())
                .name(product.getName())
                .slug(product.getSlug())
                .categoryName(product.getCategory() != null ? product.getCategory().getName() : null)
                .imageUrl(mainImageUrl)
                .basePrice(basePrice)
                .discountedPrice(discountedPrice)
                .availableColors(colors)
                .availableSizes(sizes)
                .build();
    }

    private String formatProduct(Product product) {
        StringBuilder text = new StringBuilder("- ")
                .append(product.getName())
                .append(" | Mã: ").append(product.getId())
                .append(" | Giá niêm yết: ")
                .append(product.getBasePrice() == null ? "Chưa có giá" : product.getBasePrice().toPlainString())
                .append(" VNĐ");

        if (product.getDescription() != null && !product.getDescription().isBlank()) {
            text.append(" | Mô tả: ").append(product.getDescription().trim());
        }
        if (product.getCategory() != null) {
            text.append(" | Danh mục: ").append(product.getCategory().getName());
        }

        List<ProductVariant> activeVariants = product.getVariants() == null
                ? List.of()
                : product.getVariants().stream()
                        .filter(variant -> Boolean.TRUE.equals(variant.getIsActive()))
                        .toList();
        if (activeVariants.isEmpty()) {
            return text.append(" | Không có biến thể đang hoạt động.").toString();
        }

        String variantDetails = activeVariants.stream()
                .map(variant -> String.format("%s, size %s, giá %s VNĐ, tồn kho %d",
                        variant.getColor(),
                        variant.getSize(),
                        variant.getPrice() == null ? "chưa có giá" : variant.getPrice().toPlainString(),
                        variant.getStockQuantity() == null ? 0 : variant.getStockQuantity()))
                .collect(Collectors.joining("; "));
        return text.append(" | Biến thể: ").append(variantDetails).toString();
    }
}

