package iuh.fit.fashionwebsite.dto.internal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * DTO đệm thông tin Vector 768 chiều và phong cách của một sản phẩm trong Redis Cache.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductVectorCacheItem implements Serializable {
    private Long productId;
    private String detectedStyle;
    private String embeddingVector;
}
