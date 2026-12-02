package iuh.fit.fashionwebsite.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "cart_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
// [Khang] ENTITY DÒNG GIỎ - 1 biến thể + số lượng trong 1 giỏ
public class CartItem extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @ManyToOne(fetch = FetchType.EAGER)
    // [Khang] QUAN HỆ DÒNG GIỎ - GIỎ
    @JoinColumn(name = "cart_id", nullable = false)
    private Cart cart;

    @ManyToOne(fetch = FetchType.EAGER)
    // [Khang] QUAN HỆ DÒNG GIỎ - BIẾN THỂ (lưu biến thể, không lưu giá: giá tính lại mỗi lần)
    @JoinColumn(name = "variant_id", nullable = false)
    private ProductVariant productVariant;
}
