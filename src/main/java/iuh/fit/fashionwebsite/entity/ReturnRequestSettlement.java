package iuh.fit.fashionwebsite.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Entity đại diện cho hồ sơ thanh toán &amp; quyết toán hoàn tiền của một phiếu trả hàng
 * (bảng {@code return_request_settlements}, quan hệ 1–1).
 * <p>
 * Tách riêng toàn bộ số liệu tiền hoàn, cước phí GHN, tài khoản ngân hàng nhận tiền,
 * mã giao dịch, ảnh chứng từ chuyển khoản và dấu vết kế toán Bước 5 khỏi bảng chính {@code return_requests}.
 */
@Entity
@Table(
        name = "return_request_settlements",
        indexes = {
                @Index(name = "idx_return_settlements_txn_code", columnList = "refund_transaction_code")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "returnRequest")
public class ReturnRequestSettlement extends BaseEntity {

    // Khóa chính tự tăng của bản ghi quyết toán hoàn tiền.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Phiếu trả hàng cha sở hữu thông tin hoàn tiền này (ràng buộc duy nhất 1-1).
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_request_id", nullable = false, unique = true)
    private ReturnRequest returnRequest;

    // Tổng tiền hàng được chấp nhận hoàn lại trước khi trừ phí.
    @Column(name = "items_refund_amount", precision = 15, scale = 2)
    private BigDecimal itemsRefundAmount;

    // Phí vận chuyển gửi trả hàng mà khách phải chịu (nếu có).
    @Column(name = "return_shipping_fee", precision = 15, scale = 2)
    private BigDecimal returnShippingFee;

    // Cước vận chuyển thực tế từ GHN ở Bước 2 (lưu cho cả đơn lỗi/giao sai để kế thừa nếu Bước 4 chuyển diện Đổi ý).
    @Column(name = "ghn_shipping_fee", precision = 15, scale = 2)
    private BigDecimal ghnShippingFee;

    // Số tiền thực tế cuối cùng hoàn cho khách (itemsRefundAmount - returnShippingFee, luôn >= 0).
    @Column(name = "refund_amount", precision = 15, scale = 2)
    private BigDecimal refundAmount;

    // Tên ngân hàng nhận tiền hoàn của khách hàng.
    @Column(name = "bank_name", length = 100)
    private String bankName;

    // Số tài khoản ngân hàng nhận tiền hoàn.
    @Column(name = "account_number", length = 50)
    private String accountNumber;

    // Tên chủ tài khoản ngân hàng nhận tiền hoàn.
    @Column(name = "account_holder_name", length = 100)
    private String accountHolderName;

    // Mã giao dịch chuyển khoản / ủy nhiệm chi do hệ thống tự sinh sau khi hoàn tiền thật.
    @Column(name = "refund_transaction_code", length = 100)
    private String refundTransactionCode;

    // Đường dẫn ảnh chứng từ/biên lai chuyển khoản hoàn tiền.
    @Column(name = "refund_proof_image_url", length = 255)
    private String refundProofImageUrl;

    // Thời điểm phiếu đủ điều kiện chuyển sang chờ hoàn tiền (WAITING_REFUND).
    @Column(name = "refund_eligible_at")
    private LocalDateTime refundEligibleAt;

    // Thời điểm thực hiện hoàn tiền thành công cho khách hàng (Bước 5).
    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;

    // Mã nhân viên/kế toán thực hiện xác nhận hoàn tiền thật (Bước 5).
    @Column(name = "refunded_by")
    private Long refundedBy;
}
