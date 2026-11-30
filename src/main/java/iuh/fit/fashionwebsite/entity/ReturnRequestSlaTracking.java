package iuh.fit.fashionwebsite.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Entity đại diện cho dữ liệu giám sát cam kết SLA 2 ngày làm việc và các mốc gửi nhắc nhở tự động
 * của một phiếu trả hàng (bảng {@code return_request_sla_trackings}, quan hệ 1–1).
 * <p>
 * Giúp các Scheduler theo dõi trễ hạn, nhắc bàn giao 24h và theo dõi khách im lặng 3/30 ngày
 * độc lập với bảng dữ liệu nghiệp vụ cốt lõi {@code return_requests}.
 */
@Entity
@Table(name = "return_request_sla_trackings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "returnRequest")
public class ReturnRequestSlaTracking extends BaseEntity {

    // Khóa chính tự tăng của bản ghi theo dõi SLA.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Phiếu trả hàng cha được giám sát SLA (ràng buộc duy nhất 1-1).
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_request_id", nullable = false, unique = true)
    private ReturnRequest returnRequest;

    // Cờ đánh dấu phiếu đang bị trễ hạn SLA 2 ngày làm việc.
    @Column(name = "is_overdue", nullable = false)
    @Builder.Default
    private Boolean isOverdue = false;

    // Lý do giải trình khi xử lý quá hạn SLA.
    @Column(name = "overdue_reason", length = 500)
    private String overdueReason;

    // Thời gian dự kiến xử lý xong mới khi phiếu bị quá hạn.
    @Column(name = "estimated_completion_at")
    private LocalDateTime estimatedCompletionAt;

    // Thời điểm hệ thống đã gửi thông báo nhắc nhở bàn giao kiện hàng trước hạn chót 1 ngày (Tình huống 17).
    @Column(name = "handover_reminder_sent_at")
    private LocalDateTime handoverReminderSentAt;

    // Thời điểm gửi thông báo kết quả kiểm định cho khách hàng (hạn 17:00 ngày làm việc kế tiếp).
    @Column(name = "inspection_result_sent_at")
    private LocalDateTime inspectionResultSentAt;

    // Thời điểm hệ thống đã gửi nhắc nhở khi khách chưa phản hồi quá 3 ngày làm việc (Mục 4 - Phần V).
    @Column(name = "feedback_reminder_sent_at")
    private LocalDateTime feedbackReminderSentAt;

    // Thời điểm đánh dấu mốc 30 ngày để Quản lý rà soát hồ sơ đang lưu kho riêng (Tình huống 21).
    @Column(name = "dormant_review_notified_at")
    private LocalDateTime dormantReviewNotifiedAt;
}
