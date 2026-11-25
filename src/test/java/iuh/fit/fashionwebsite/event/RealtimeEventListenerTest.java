package iuh.fit.fashionwebsite.event;

import iuh.fit.fashionwebsite.dto.response.NotificationResponse;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.NotificationType;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.enums.RoleUser;
import iuh.fit.fashionwebsite.enums.StatusUser;
import iuh.fit.fashionwebsite.repository.UserRepository;
import iuh.fit.fashionwebsite.service.notification.NotificationService;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestCreatedEvent;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestStatusChangedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RealtimeEventListenerTest {

    @Mock
    private NotificationService notificationService;

    @Mock
    private SimpMessagingTemplate template;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private RealtimeEventListener listener;

    private User buildUser(Long id, String username, RoleUser role) {
        return User.builder()
                .id(id)
                .username(username)
                .role(role)
                .status(StatusUser.ACTIVE)
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CUSTOMER_CONTACT_LOG_RECORDED",
            "CUSTOMER_CANCELLED",
            "CUSTOMER_BANK_ACCOUNT_UPDATED",
            "CUSTOMER_PLAN_CONFIRMED",
            "CUSTOMER_PLAN_REJECTED"
    })
    void onReturnRequestStatusChanged_internalActionsDoNotNotifyCustomer(String action) {
        User admin = buildUser(1L, "admin01", RoleUser.ADMIN);
        User staff = buildUser(2L, "staff01", RoleUser.STAFF);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 17, 1);

        when(userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                List.of(RoleUser.ADMIN, RoleUser.STAFF),
                StatusUser.ACTIVE
        )).thenReturn(List.of(admin, staff));

        ReturnRequestStatusChangedEvent event = new ReturnRequestStatusChangedEvent(
                99L,
                500L,
                "RET-20261123-01",
                ReturnRequestStatus.PENDING_APPROVAL,
                action,
                "Nội dung cảnh báo nội bộ",
                now
        );

        listener.onReturnRequestStatusChanged(event);

        verify(userRepository, never()).findById(any());
        verify(notificationService, never()).push(eq("customer01"), any(), any(), any(), any());
        verify(notificationService).push(
                eq("admin01"),
                eq(NotificationType.RETURN_REQUEST),
                any(),
                eq("Nội dung cảnh báo nội bộ"),
                eq(500L)
        );
        verify(notificationService).push(
                eq("staff01"),
                eq(NotificationType.RETURN_REQUEST),
                any(),
                eq("Nội dung cảnh báo nội bộ"),
                eq(500L)
        );

        ArgumentCaptor<NotificationResponse> topicCaptor = ArgumentCaptor.forClass(NotificationResponse.class);
        verify(template).convertAndSend(eq("/topic/admin/returns"), topicCaptor.capture());
        assertEquals(NotificationType.RETURN_REQUEST, topicCaptor.getValue().type());
        assertEquals(500L, topicCaptor.getValue().referenceId());
        assertEquals(now, topicCaptor.getValue().createdAt());
    }

    @Test
    void onReturnRequestStatusChanged_thirtyDayReviewNotifiesOnlyAdmin() {
        User admin = buildUser(1L, "manager01", RoleUser.ADMIN);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 17, 5);

        when(userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                List.of(RoleUser.ADMIN),
                StatusUser.ACTIVE
        )).thenReturn(List.of(admin));

        ReturnRequestStatusChangedEvent event = new ReturnRequestStatusChangedEvent(
                99L,
                501L,
                "RET-20261123-02",
                ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK,
                "CUSTOMER_NO_RESPONSE_30_DAY_REVIEW",
                "Hồ sơ quá 30 ngày cần quản lý rà soát",
                now
        );

        listener.onReturnRequestStatusChanged(event);

        verify(userRepository, never()).findById(any());
        verify(userRepository).findByRoleInAndStatusAndDeletedAtIsNull(List.of(RoleUser.ADMIN), StatusUser.ACTIVE);
        verify(notificationService).push(
                eq("manager01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("[Nội bộ] Cần rà soát lưu kho 30 ngày phiếu #RET-20261123-02"),
                eq("Hồ sơ quá 30 ngày cần quản lý rà soát"),
                eq(501L)
        );
        verify(template).convertAndSend(eq("/topic/admin/returns"), any(NotificationResponse.class));
    }

    @Test
    void onReturnRequestStatusChanged_customerActionNotifiesOnlyCustomerWithVietnameseTitle() {
        User customer = buildUser(99L, "customer01", RoleUser.CUSTOMER);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 17, 10);

        when(userRepository.findById(99L)).thenReturn(Optional.of(customer));

        ReturnRequestStatusChangedEvent event = new ReturnRequestStatusChangedEvent(
                99L,
                502L,
                "RET-20261123-03",
                ReturnRequestStatus.REFUNDED,
                "REFUNDED",
                "Hoàn tiền thành công. Mã giao dịch: REFUND-123",
                now
        );

        listener.onReturnRequestStatusChanged(event);

        verify(notificationService).push(
                eq("customer01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("Phiếu trả hàng #RET-20261123-03 đã hoàn tiền thành công"),
                eq("Hoàn tiền thành công. Mã giao dịch: REFUND-123"),
                eq(502L)
        );
        verify(userRepository, never()).findByRoleInAndStatusAndDeletedAtIsNull(any(), any());
        verify(template, never()).convertAndSend(eq("/topic/admin/returns"), any(Object.class));
    }

    @Test
    void onReturnRequestStatusChanged_threeDayReminderSplitsCustomerAndInternalMessages() {
        User customer = buildUser(99L, "customer01", RoleUser.CUSTOMER);
        User staff = buildUser(2L, "staff01", RoleUser.STAFF);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 17, 5);

        when(userRepository.findById(99L)).thenReturn(Optional.of(customer));
        when(userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                List.of(RoleUser.ADMIN, RoleUser.STAFF),
                StatusUser.ACTIVE
        )).thenReturn(List.of(staff));

        ReturnRequestStatusChangedEvent event = new ReturnRequestStatusChangedEvent(
                99L,
                503L,
                "RET-20261123-04",
                ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK,
                "CUSTOMER_FEEDBACK_3_DAY_REMINDER",
                "Đã quá 3 ngày làm việc kể từ thông báo kết quả kiểm tra nhưng khách chưa phản hồi. Đề nghị CSKH gọi điện liên hệ.",
                now
        );

        listener.onReturnRequestStatusChanged(event);

        ArgumentCaptor<String> customerContentCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).push(
                eq("customer01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("Nhắc nhở phản hồi kết quả kiểm tra phiếu #RET-20261123-04"),
                customerContentCaptor.capture(),
                eq(503L)
        );
        assertFalse(customerContentCaptor.getValue().contains("CSKH"));

        verify(notificationService).push(
                eq("staff01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("[Nội bộ] Nhắc CSKH gọi khách phiếu #RET-20261123-04"),
                eq(event.detailMessage()),
                eq(503L)
        );
        verify(template).convertAndSend(eq("/topic/admin/returns"), any(NotificationResponse.class));
    }

    @Test
    void onReturnRequestCreated_notifiesBothCustomerAndStaff() {
        User customer = buildUser(99L, "customer01", RoleUser.CUSTOMER);
        User staff = buildUser(2L, "staff01", RoleUser.STAFF);

        when(userRepository.findById(99L)).thenReturn(Optional.of(customer));
        when(userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                List.of(RoleUser.ADMIN, RoleUser.STAFF),
                StatusUser.ACTIVE
        )).thenReturn(List.of(staff));

        ReturnRequestCreatedEvent event = new ReturnRequestCreatedEvent(99L, 504L, "RET-20261123-05");

        listener.onReturnRequestCreated(event);

        verify(notificationService).push(
                eq("customer01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("Yêu cầu trả hàng #RET-20261123-05 đã được ghi nhận"),
                eq("Hệ thống đã tiếp nhận phiếu trả hàng và đang chờ nhân viên thẩm định."),
                eq(504L)
        );
        verify(notificationService).push(
                eq("staff01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("[Nội bộ] Yêu cầu trả hàng mới #RET-20261123-05"),
                eq("Khách hàng vừa gửi yêu cầu trả hàng mới, vui lòng vào thẩm định."),
                eq(504L)
        );

        ArgumentCaptor<NotificationResponse> topicCaptor = ArgumentCaptor.forClass(NotificationResponse.class);
        verify(template).convertAndSend(eq("/topic/admin/returns"), topicCaptor.capture());
        assertTrue(topicCaptor.getValue().title().contains("RET-20261123-05"));
    }

    @Test
    void onReturnRequestStatusChanged_unknownActionUsesVietnameseStatusDisplayName() {
        User customer = buildUser(99L, "customer01", RoleUser.CUSTOMER);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 17, 30);

        when(userRepository.findById(99L)).thenReturn(Optional.of(customer));

        ReturnRequestStatusChangedEvent event = new ReturnRequestStatusChangedEvent(
                99L,
                505L,
                "RET-20261123-06",
                ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY,
                "CUSTOM_OTHER_ACTION",
                "Cập nhật vận đơn chiều về",
                now
        );

        listener.onReturnRequestStatusChanged(event);

        verify(notificationService).push(
                eq("customer01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("Phiếu trả hàng #RET-20261123-06 đã cập nhật: Chờ nhận hàng trả"),
                eq("Cập nhật vận đơn chiều về"),
                eq(505L)
        );
    }

    @Test
    void onReturnRequestStatusChanged_overdueAlertAndNoteNotifyBothCustomerAndStaff() {
        User customer = buildUser(99L, "customer01", RoleUser.CUSTOMER);
        User staff = buildUser(2L, "staff01", RoleUser.STAFF);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 17, 5);

        when(userRepository.findById(99L)).thenReturn(Optional.of(customer));
        when(userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                List.of(RoleUser.ADMIN, RoleUser.STAFF),
                StatusUser.ACTIVE
        )).thenReturn(List.of(staff));

        ReturnRequestStatusChangedEvent alertEvent = new ReturnRequestStatusChangedEvent(
                99L, 506L, "RET-20261123-07", ReturnRequestStatus.PENDING_APPROVAL,
                "OVERDUE_SLA_ALERT", "[Cảnh báo nội bộ] Quá hạn SLA Bước 2", now
        );
        listener.onReturnRequestStatusChanged(alertEvent);

        verify(notificationService).push(
                eq("customer01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("Phiếu trả hàng #RET-20261123-07 đang trễ hạn xử lý"),
                org.mockito.ArgumentMatchers.contains("quá hạn xử lý 2 ngày làm việc"),
                eq(506L)
        );
        verify(notificationService).push(
                eq("staff01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("[Nội bộ] Cảnh báo quá hạn SLA phiếu #RET-20261123-07"),
                eq("[Cảnh báo nội bộ] Quá hạn SLA Bước 2"),
                eq(506L)
        );

        ReturnRequestStatusChangedEvent notedEvent = new ReturnRequestStatusChangedEvent(
                99L, 507L, "RET-20261123-08", ReturnRequestStatus.INSPECTING,
                "OVERDUE_NOTED", "Lý do chậm xử lý: Quá tải kho. Dự kiến hoàn tất trước: 25/11/2026 17:00.", now
        );
        listener.onReturnRequestStatusChanged(notedEvent);

        verify(notificationService).push(
                eq("customer01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("Cập nhật tiến độ & thời gian dự kiến hoàn tất phiếu #RET-20261123-08"),
                eq("Lý do chậm xử lý: Quá tải kho. Dự kiến hoàn tất trước: 25/11/2026 17:00."),
                eq(507L)
        );
        verify(notificationService).push(
                eq("staff01"),
                eq(NotificationType.RETURN_REQUEST),
                eq("[Nội bộ] Đã ghi nhận lý do quá hạn phiếu #RET-20261123-08"),
                eq("Lý do chậm xử lý: Quá tải kho. Dự kiến hoàn tất trước: 25/11/2026 17:00."),
                eq(507L)
        );
    }
}
