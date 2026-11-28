package iuh.fit.fashionwebsite.dto.response.ai;

import lombok.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * DTO chứa thông tin tóm tắt của một sản phẩm được AI Stylist gợi ý trong khung chat.
 * Dùng để Frontend render thẻ sản phẩm thu gọn (Compact Product Card) kèm hình ảnh,
 * giá bán/giá khuyến mãi, màu sắc/kích cỡ còn hàng và đường dẫn tới trang chi tiết (/products/{id}).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiSuggestedProductResponse {
    /** ID sản phẩm dùng để tạo đường dẫn /products/{id} */
    private Long id;

    /** Tên hiển thị của sản phẩm */
    private String name;

    /** Slug URL của sản phẩm (dự phòng nếu điều hướng theo slug) */
    private String slug;

    /** Tên danh mục sản phẩm (hiển thị phụ khi sản phẩm không chia màu/size) */
    private String categoryName;

    /** URL ảnh đại diện chính (isMain = true hoặc ảnh có displayOrder nhỏ nhất) */
    private String imageUrl;

    /** Giá gốc niêm yết của sản phẩm (VNĐ) */
    private BigDecimal basePrice;

    /** Giá sau khi áp dụng chương trình khuyến mãi sản phẩm tốt nhất (null nếu không giảm giá) */
    private BigDecimal discountedPrice;

    /** Danh sách các màu sắc đang còn hàng (tối đa 5 màu để hiển thị gọn trên thẻ chat) */
    private List<String> availableColors;

    /** Danh sách các kích cỡ đang còn hàng (tối đa 6 size để hiển thị gọn trên thẻ chat) */
    private List<String> availableSizes;
}
