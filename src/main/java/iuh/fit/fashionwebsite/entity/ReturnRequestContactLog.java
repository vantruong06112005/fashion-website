package iuh.fit.fashionwebsite.entity;

import jakarta.persistence.*;
import lombok.*;

/**
 * Entity đại diện cho một dòng nhật ký liên hệ CSKH / vận hành gắn với phiếu trả hàng
 * (bảng {@code return_request_contact_logs}, quan hệ 1–N).
 * <p>
 * Thay thế cho cột nối chuỗi {@code staff_contact_log VARCHAR(4000)} trước đây để lưu trữ
 * lịch sử gọi điện, niêm phong lưu kho, gia hạn bàn giao và giải trình SLA không giới hạn số dòng.
 */
@Entity
@Table(
        name = "return_request_contact_logs",
        indexes = {
                @Index(name = "idx_return_contact_logs_request_id", columnList = "return_request_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "returnRequest")
public class ReturnRequestContactLog extends BaseEntity {

    // Khóa chính tự tăng của dòng nhật ký CSKH/vận hành.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Phiếu trả hàng cha sở hữu dòng nhật ký này.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_request_id", nullable = false)
    private ReturnRequest returnRequest;

    // Mã ID nhân viên/quản trị viên thực hiện ghi nhật ký (có thể null với ghi chú tự động từ webhook/hệ thống).
    @Column(name = "staff_id")
    private Long staffId;

    // Phân loại hành động phát sinh nhật ký (ví dụ: STAFF_CONTACT, Bàn giao vận chuyển, Gia hạn bàn giao...).
    @Column(name = "action_type", length = 100)
    private String actionType;

    // Nội dung dòng nhật ký đã định dạng thời gian và thông tin xử lý.
    @Column(name = "content", length = 1000, nullable = false)
    private String content;
}
