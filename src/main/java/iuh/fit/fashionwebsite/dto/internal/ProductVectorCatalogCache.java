package iuh.fit.fashionwebsite.dto.internal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * DTO bọc danh sách Vector sản phẩm đang mở bán để lưu trữ gọn nhẹ trên Redis Cache.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductVectorCatalogCache implements Serializable {
    private List<ProductVectorCacheItem> items;
}
