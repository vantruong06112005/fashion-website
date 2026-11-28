package iuh.fit.fashionwebsite.dto.response.ai;

import lombok.*;

import java.util.List;

/**
 * Kết quả trả về từ API tư vấn AI Stylist (POST /api/v1/ai/advise).
 * Bao gồm văn bản trả lời đã được làm sạch mã kỹ thuật và danh sách thẻ sản phẩm được AI nhắc tới.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiAdviseResponse {
    /** Nội dung tư vấn của AI (đã loại bỏ các thẻ đánh dấu kỹ thuật như [[ID:123]]) */
    private String answer;

    /** Danh sách sản phẩm được AI gợi ý trong câu trả lời (tối đa 4 sản phẩm) để hiển thị thẻ hình ảnh + link */
    private List<AiSuggestedProductResponse> suggestedProducts;
}
