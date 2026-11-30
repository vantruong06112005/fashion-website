package iuh.fit.fashionwebsite.entity;

import iuh.fit.fashionwebsite.enums.ShippingProvider;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Entity đại diện cho thông tin vận chuyển chiều hoàn, địa chỉ thu gom cố định (snapshot)
 * và quá trình bàn giao/tiếp nhận kiện hàng hoàn trả (bảng {@code return_request_shipments}, quan hệ 1–1).
 * <p>
 * Giúp tách toàn bộ dữ liệu logistics Bước 2–3 ra khỏi bảng chính {@code return_requests};
 * các phiếu tự mang hàng tới cửa hàng hoặc hủy sớm không cần sinh bản ghi rỗng trong bảng này.
 */
@Entity
@Table(
        name = "return_request_shipments",
        indexes = {
                @Index(name = "idx_return_shipments_tracking_code", columnList = "return_tracking_code")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "returnRequest")
public class ReturnRequestShipment extends BaseEntity {

    // Khóa chính tự tăng của bản ghi vận chuyển chiều hoàn.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Phiếu trả hàng cha sở hữu thông tin vận chuyển này (ràng buộc duy nhất 1-1).
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_request_id", nullable = false, unique = true)
    private ReturnRequest returnRequest;

    // Đơn vị vận chuyển chiều hoàn hàng về kho (do hệ thống/nhân viên gán ở Bước 2-3, khách không tự nhập).
    @Enumerated(EnumType.STRING)
    @Column(name = "return_shipping_provider", length = 50)
    private ShippingProvider returnShippingProvider;

    // Mã vận đơn chiều hoàn hàng về kho (phục vụ theo dõi hành trình và đối soát webhook vận chuyển).
    @Column(name = "return_tracking_code", length = 100)
    private String returnTrackingCode;

    // Tên người liên hệ bàn giao kiện hàng trả cho shipper (mặc định chép từ người nhận của đơn hàng gốc).
    @Column(name = "pickup_contact_name", length = 100)
    private String pickupContactName;

    // Số điện thoại người bàn giao kiện hàng trả cho shipper (mặc định chép từ SĐT của đơn hàng gốc).
    @Column(name = "pickup_phone", length = 20)
    private String pickupPhone;

    // Địa chỉ chi tiết nơi shipper đến thu gom hàng trả (snapshot từ sổ địa chỉ đã chọn hoặc từ đơn hàng gốc).
    @Column(name = "pickup_address", length = 500)
    private String pickupAddress;

    // Tên Tỉnh/Thành phố nơi lấy hàng trả, tách riêng theo chuẩn GHN.
    @Column(name = "pickup_province_name", length = 100)
    private String pickupProvinceName;

    // Tên Phường/Xã nơi lấy hàng trả, tách riêng theo chuẩn GHN.
    @Column(name = "pickup_ward_name", length = 100)
    private String pickupWardName;

    // Hạn chót khách hàng/shipper phải bàn giao hàng trả (Bước 3).
    @Column(name = "handover_deadline")
    private LocalDateTime handoverDeadline;

    // Hạn bàn giao cũ trước khi được gia hạn thêm (bảo toàn lịch sử theo Tình huống 16 & 30).
    @Column(name = "previous_handover_deadline")
    private LocalDateTime previousHandoverDeadline;

    // Lý do gia hạn thời hạn bàn giao hàng trả.
    @Column(name = "extension_reason", length = 500)
    private String extensionReason;

    // Thời điểm hàng trả đã bàn giao cho shipper (sau mốc này khách không thể tự hủy).
    @Column(name = "handed_over_at")
    private LocalDateTime handedOverAt;

    // Ghi chú khi bàn giao kiện hàng trả cho đơn vị vận chuyển/shipper (Bước 3).
    @Column(name = "handover_note", length = 500)
    private String handoverNote;

    // Ghi chú khi kho tiếp nhận kiện hàng hoàn trả (Bước 4).
    @Column(name = "receive_note", length = 500)
    private String receiveNote;
}
