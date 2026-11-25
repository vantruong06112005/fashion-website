package iuh.fit.fashionwebsite.event;

import iuh.fit.fashionwebsite.dto.response.NotificationResponse;
import iuh.fit.fashionwebsite.dto.response.StockUpdateResponse;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.NotificationType;
import iuh.fit.fashionwebsite.enums.RoleUser;
import iuh.fit.fashionwebsite.enums.StatusUser;
import iuh.fit.fashionwebsite.repository.UserRepository;
import iuh.fit.fashionwebsite.service.notification.NotificationService;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestCreatedEvent;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class RealtimeEventListener {

    private static final String ADMIN_RETURNS_TOPIC = "/topic/admin/returns";
    private static final String ACTION_3_DAY_REMINDER = "CUSTOMER_FEEDBACK_3_DAY_REMINDER";
    private static final String ACTION_30_DAY_REVIEW = "CUSTOMER_NO_RESPONSE_30_DAY_REVIEW";
    private static final String ACTION_OVERDUE_SLA_ALERT = "OVERDUE_SLA_ALERT";
    private static final String ACTION_OVERDUE_NOTED = "OVERDUE_NOTED";
    private static final Set<String> INTERNAL_RETURN_ACTIONS = Set.of(
            "CUSTOMER_CONTACT_LOG_RECORDED",
            ACTION_30_DAY_REVIEW,
            "CUSTOMER_CANCELLED",
            "CUSTOMER_BANK_ACCOUNT_UPDATED",
            "CUSTOMER_PLAN_CONFIRMED",
            "CUSTOMER_PLAN_REJECTED"
    );

    private final NotificationService notificationService;
    private final SimpMessagingTemplate template;
    private final UserRepository userRepository;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderStatus(OrderStatusChangedEvent e) {
        if (e.username() == null || e.username().isBlank()) {
            return;
        }
        notificationService.push(
                e.username(),
                NotificationType.ORDER_STATUS,
                "Đơn hàng #" + e.orderId() + " đã được cập nhật",
                "Trạng thái mới: " + e.newStatus(),
                e.orderId()
        );
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStock(StockChangedEvent e) {
        template.convertAndSend(
                "/topic/products/" + e.productId() + "/stock",
                new StockUpdateResponse(e.productId(), e.variantId(), e.newStock())
        );
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onReturnRequestCreated(ReturnRequestCreatedEvent e) {
        if (e.recipientId() != null) {
            userRepository.findById(e.recipientId()).ifPresent(user ->
                    notificationService.push(
                            user.getUsername(),
                            NotificationType.RETURN_REQUEST,
                            "Yêu cầu trả hàng #" + e.returnCode() + " đã được ghi nhận",
                            "Hệ thống đã tiếp nhận phiếu trả hàng và đang chờ nhân viên thẩm định.",
                            e.referenceId()
                    )
            );
        }

        dispatchToStaffAndAdmin(
                List.of(RoleUser.ADMIN, RoleUser.STAFF),
                "[Nội bộ] Yêu cầu trả hàng mới #" + e.returnCode(),
                "Khách hàng vừa gửi yêu cầu trả hàng mới, vui lòng vào thẩm định.",
                e.referenceId(),
                LocalDateTime.now()
        );
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onReturnRequestStatusChanged(ReturnRequestStatusChangedEvent e) {
        // Không đẩy các sự kiện cảnh báo/ghi chú nội bộ về chuông thông báo của khách hàng.
        if (e.action() != null && INTERNAL_RETURN_ACTIONS.contains(e.action())) {
            pushInternalReturnNotification(e);
            return;
        }

        String customerContent;
        if (ACTION_3_DAY_REMINDER.equals(e.action())) {
            customerContent = "Phiếu trả hàng #" + e.returnCode()
                    + " đã quá 3 ngày làm việc kể từ thông báo kết quả kiểm tra. Vui lòng phản hồi sớm để cửa hàng tiếp tục xử lý.";
        } else if (ACTION_OVERDUE_SLA_ALERT.equals(e.action())) {
            customerContent = "Phiếu trả hàng #" + e.returnCode()
                    + " đang quá hạn xử lý 2 ngày làm việc ở bước hiện tại. Cửa hàng đang đôn đốc bộ phận phụ trách và sẽ sớm cập nhật thời gian hoàn tất dự kiến cho bạn.";
        } else {
            customerContent = e.detailMessage();
        }

        if (e.recipientId() != null) {
            userRepository.findById(e.recipientId()).ifPresent(user ->
                    notificationService.push(
                            user.getUsername(),
                            NotificationType.RETURN_REQUEST,
                            buildCustomerTitle(e),
                            customerContent,
                            e.referenceId()
                    )
            );
        }

        // Các mốc cần thông báo song song cho cả khách hàng và nhân sự nội bộ vận hành.
        if (ACTION_3_DAY_REMINDER.equals(e.action())
                || ACTION_OVERDUE_SLA_ALERT.equals(e.action())
                || ACTION_OVERDUE_NOTED.equals(e.action())) {
            pushInternalReturnNotification(e);
        }
    }

    /**
     * Chức năng: Chuyển tiếp các sự kiện nội bộ của phiếu trả hàng tới đúng nhóm nhân sự quản lý/vận hành
     * (riêng mốc rà soát 30 ngày chỉ gửi Quản trị viên) thay vì gửi về tài khoản khách hàng.
     *
     * @param e Sự kiện thay đổi trạng thái/tiến độ phiếu trả hàng vừa phát sinh.
     */
    private void pushInternalReturnNotification(ReturnRequestStatusChangedEvent e) {
        List<RoleUser> targetRoles = ACTION_30_DAY_REVIEW.equals(e.action())
                ? List.of(RoleUser.ADMIN)
                : List.of(RoleUser.ADMIN, RoleUser.STAFF);

        dispatchToStaffAndAdmin(
                targetRoles,
                buildInternalTitle(e),
                e.detailMessage(),
                e.referenceId(),
                e.occurredAt()
        );
    }

    /**
     * Chức năng: Lưu thông báo vào CSDL và đẩy realtime tới chuông cá nhân của từng nhân viên/quản trị viên
     * đang hoạt động theo nhóm vai trò chỉ định, đồng thời phát lên kênh WebSocket quản trị chung.
     *
     * @param targetRoles Danh sách vai trò nội bộ được nhận thông báo ({@code ADMIN}, {@code STAFF}).
     * @param title       Tiêu đề thông báo nội bộ.
     * @param content     Nội dung chi tiết của thông báo.
     * @param referenceId ID phiếu trả hàng liên quan để điều hướng giao diện.
     * @param occurredAt  Thời điểm phát sinh sự kiện (mặc định lấy thời gian hiện tại nếu {@code null}).
     */
    private void dispatchToStaffAndAdmin(
            List<RoleUser> targetRoles,
            String title,
            String content,
            Long referenceId,
            LocalDateTime occurredAt
    ) {
        List<User> recipients = userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                targetRoles,
                StatusUser.ACTIVE
        );
        if (recipients != null) {
            for (User recipient : recipients) {
                if (recipient.getUsername() == null || recipient.getUsername().isBlank()) {
                    continue;
                }
                notificationService.push(
                        recipient.getUsername(),
                        NotificationType.RETURN_REQUEST,
                        title,
                        content,
                        referenceId
                );
            }
        }

        LocalDateTime timestamp = occurredAt != null ? occurredAt : LocalDateTime.now();
        template.convertAndSend(
                ADMIN_RETURNS_TOPIC,
                new NotificationResponse(
                        null,
                        NotificationType.RETURN_REQUEST,
                        title,
                        content,
                        referenceId,
                        false,
                        timestamp
                )
        );
    }

    /**
     * Chức năng: Sinh tiêu đề thông báo tiếng Việt thân thiện cho khách hàng dựa trên mã hành động nghiệp vụ
     * (hoặc tên hiển thị tiếng Việt của trạng thái phiếu nếu hành động chưa được liệt kê riêng).
     *
     * @param e Sự kiện thay đổi trạng thái phiếu trả hàng.
     * @return Chuỗi tiêu đề tiếng Việt hoàn chỉnh hiển thị trên chuông thông báo của khách hàng.
     */
    private String buildCustomerTitle(ReturnRequestStatusChangedEvent e) {
        if (e.action() == null) {
            return "Phiếu trả hàng #" + e.returnCode() + " đã được cập nhật";
        }
        return switch (e.action()) {
            case "APPROVED" -> "Yêu cầu trả hàng #" + e.returnCode() + " đã được duyệt";
            case "REJECTED" -> "Yêu cầu trả hàng #" + e.returnCode() + " bị từ chối";
            case "HANDED_OVER" -> "Phiếu trả hàng #" + e.returnCode() + " đã bàn giao vận chuyển";
            case "HANDOVER_EXTENDED" -> "Phiếu trả hàng #" + e.returnCode() + " đã được gia hạn gửi hàng";
            case "RECEIVED_AT_WAREHOUSE" -> "Kho đã nhận được hàng hoàn của phiếu #" + e.returnCode();
            case "INSPECTED" -> "Phiếu trả hàng #" + e.returnCode() + " đã có kết quả kiểm định";
            case "INSPECTED_REJECTED" -> "Phiếu trả hàng #" + e.returnCode() + " không đạt kiểm định";
            case "REFUNDED" -> "Phiếu trả hàng #" + e.returnCode() + " đã hoàn tiền thành công";
            case "HANDOVER_DEADLINE_REMINDER" -> "Nhắc nhở gửi hàng cho phiếu trả hàng #" + e.returnCode();
            case ACTION_3_DAY_REMINDER -> "Nhắc nhở phản hồi kết quả kiểm tra phiếu #" + e.returnCode();
            case ACTION_OVERDUE_SLA_ALERT -> "Phiếu trả hàng #" + e.returnCode() + " đang trễ hạn xử lý";
            case ACTION_OVERDUE_NOTED -> "Cập nhật tiến độ & thời gian dự kiến hoàn tất phiếu #" + e.returnCode();
            default -> e.status() != null
                    ? "Phiếu trả hàng #" + e.returnCode() + " đã cập nhật: " + e.status().getDisplayName()
                    : "Phiếu trả hàng #" + e.returnCode() + " đã được cập nhật";
        };
    }

    /**
     * Chức năng: Sinh tiêu đề thông báo nội bộ có tiền tố {@code [Nội bộ]} tương ứng với từng hành động
     * để nhân viên, kế toán hoặc quản trị viên nhận diện nhanh loại việc cần xử lý.
     *
     * @param e Sự kiện thay đổi trạng thái/cảnh báo phiếu trả hàng.
     * @return Chuỗi tiêu đề tiếng Việt dành riêng cho kênh nội bộ.
     */
    private String buildInternalTitle(ReturnRequestStatusChangedEvent e) {
        if (e.action() == null) {
            return "[Nội bộ] Cập nhật phiếu trả hàng #" + e.returnCode();
        }
        return switch (e.action()) {
            case "OVERDUE_SLA_ALERT" -> "[Nội bộ] Cảnh báo quá hạn SLA phiếu #" + e.returnCode();
            case "OVERDUE_NOTED" -> "[Nội bộ] Đã ghi nhận lý do quá hạn phiếu #" + e.returnCode();
            case "CUSTOMER_CONTACT_LOG_RECORDED" -> "[Nội bộ] Nhật ký CSKH phiếu #" + e.returnCode();
            case ACTION_30_DAY_REVIEW -> "[Nội bộ] Cần rà soát lưu kho 30 ngày phiếu #" + e.returnCode();
            case ACTION_3_DAY_REMINDER -> "[Nội bộ] Nhắc CSKH gọi khách phiếu #" + e.returnCode();
            case "CUSTOMER_CANCELLED" -> "[Nội bộ] Khách hàng đã hủy phiếu #" + e.returnCode();
            case "CUSTOMER_BANK_ACCOUNT_UPDATED" -> "[Nội bộ] Khách đã cập nhật STK phiếu #" + e.returnCode();
            case "CUSTOMER_PLAN_CONFIRMED" -> "[Nội bộ] Khách đã đồng ý phương án phiếu #" + e.returnCode();
            case "CUSTOMER_PLAN_REJECTED" -> "[Nội bộ] Khách không đồng ý phương án phiếu #" + e.returnCode();
            default -> "[Nội bộ] Phiếu trả hàng #" + e.returnCode() + " - " + e.action();
        };
    }
}
