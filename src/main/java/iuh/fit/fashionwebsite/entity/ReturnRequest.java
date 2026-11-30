package iuh.fit.fashionwebsite.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestType;
import iuh.fit.fashionwebsite.enums.ShippingProvider;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestErrorCode;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Entity đại diện cho một phiếu yêu cầu trả hàng &amp; hoàn tiền (bảng {@code return_requests}).
 * <p>
 * Kiến trúc chuẩn hóa 3NF (Cách 2): Bảng {@code return_requests} được rút gọn còn đúng <b>23 cột cốt lõi</b>
 * (21 cột trên Entity + {@code created_at}, {@code updated_at} từ {@link BaseEntity}), tách các nhóm dữ liệu vệ tinh
 * sang 4 bảng riêng:
 * <ul>
 *     <li>{@link ReturnRequestShipment} ({@code return_request_shipments}, 1–1): vận chuyển GHN chiều hoàn, địa chỉ thu gom &amp; bàn giao.</li>
 *     <li>{@link ReturnRequestSettlement} ({@code return_request_settlements}, 1–1): tiền hoàn, phí ship, ngân hàng &amp; chứng từ giao dịch.</li>
 *     <li>{@link ReturnRequestSlaTracking} ({@code return_request_sla_trackings}, 1–1): cờ/lý do quá hạn SLA và các mốc nhắc nhở tự động.</li>
 *     <li>{@link ReturnRequestContactLog} ({@code return_request_contact_logs}, 1–N): từng dòng nhật ký liên hệ CSKH &amp; vận hành.</li>
 * </ul>
 * Giữ đầy đủ các delegate getters/setters và {@link ReturnRequestBuilder} tương thích ngược với toàn bộ tầng Service, Mapper và Test.
 * Hỗ trợ xóa mềm qua {@code @SQLDelete} và tự động lọc bản ghi chưa xóa qua {@code @SQLRestriction}.
 */
@Entity
@Table(name = "return_requests")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@ToString(exclude = {"shipment", "settlement", "slaTracking", "contactLogs", "items", "images"})
@SQLDelete(sql = "UPDATE return_requests SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class ReturnRequest extends BaseEntity {

    // Khóa chính tự tăng của phiếu trả hàng (JPA dùng FIELD access vì @Id đặt trên field).
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Mã phiếu trả hàng duy nhất (dạng RT + 28 ký tự).
    @Column(name = "return_code", length = 30, unique = true, nullable = false)
    private String returnCode;

    // Khách hàng tạo yêu cầu trả hàng.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // Đơn hàng gốc được yêu cầu trả.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    // Mã lý do trả hàng (CHANGE_OF_MIND, DEFECTIVE, WRONG_ITEM).
    @Column(name = "reason", length = 100, nullable = false)
    private String reason;

    // Mô tả chi tiết lý do trả hàng do khách nhập.
    @Column(name = "reason_detail", columnDefinition = "TEXT")
    private String reasonDetail;

    // Trạng thái hiện tại của phiếu trả hàng (8 trạng thái chuẩn).
    @Convert(converter = ReturnRequestStatusConverter.class)
    @Column(name = "status", length = 40, nullable = false, columnDefinition = "varchar(40)")
    private ReturnRequestStatus status;

    // --- Các mốc thời gian & kết quả cốt lõi qua các bước xử lý ---

    // Thời điểm Admin/Staff duyệt yêu cầu trả hàng (Bước 2).
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    // Mã nhân viên/quản trị viên thực hiện duyệt hoặc từ chối (Bước 2).
    @Column(name = "approved_by")
    private Long approvedBy;

    // Thời điểm kho ký nhận được hàng hoàn gửi về (Bước 4).
    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    // Thời điểm kho hoàn tất kiểm định chất lượng hàng trả (Bước 4).
    @Column(name = "inspected_at")
    private LocalDateTime inspectedAt;

    // Mã nhân viên/quản trị viên ghi nhận kết quả kiểm định tại kho (Bước 4).
    @Column(name = "inspected_by")
    private Long inspectedBy;

    // Lý do từ chối yêu cầu trả hàng hoặc ghi chú chung sau kiểm định.
    @Column(name = "rejection_reason", length = 1000)
    private String rejectionReason;

    // Cờ xác nhận khách hàng đã đồng ý phương án xử lý (trừ phí ship / hoàn một phần).
    @Column(name = "customer_confirmed_plan", nullable = false)
    private Boolean customerConfirmedPlan = false;

    // Cờ đánh dấu kho đề xuất chuyển từ hàng lỗi/giao sai sang Đổi ý (chờ khách xác nhận).
    @Column(name = "proposed_change_of_mind", nullable = false)
    private Boolean proposedChangeOfMind = false;

    // Thời điểm gần nhất khách hàng phản hồi (nhập STK hoặc xác nhận/từ chối phương án).
    @Column(name = "customer_responded_at")
    private LocalDateTime customerRespondedAt;

    // Ghi chú phản hồi của khách hàng khi xác nhận phương án xử lý.
    @Column(name = "customer_note", length = 1000)
    private String customerNote;

    // Thời điểm kho hoàn tất phân loại và nhập lại tồn kho bán lại (Bước 6).
    @Column(name = "restocked_at")
    private LocalDateTime restockedAt;

    // Mã nhân viên kho thực hiện phân loại và nhập lại tồn kho (Bước 6).
    @Column(name = "restocked_by")
    private Long restockedBy;

    // Thời điểm kết thúc hoàn toàn vòng đời phiếu cả hàng lẫn tiền (mốc đếm 5 năm lưu trữ).
    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    // Thời điểm xóa mềm bản ghi (dùng cho @SQLDelete và @SQLRestriction).
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    // --- Liên kết tới 4 bảng vệ tinh chuẩn hóa 3NF ---

    // Thông tin vận chuyển chiều hoàn & địa chỉ lấy hàng trả (1-1, chỉ tạo khi có dữ liệu giao vận/nhận hàng).
    @JsonIgnore
    @OneToOne(mappedBy = "returnRequest", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private ReturnRequestShipment shipment;

    // Thông tin tài chính hoàn tiền, phí ship, ngân hàng & chứng từ chuyển khoản (1-1, chỉ tạo khi có dữ liệu tài chính/bank).
    @JsonIgnore
    @OneToOne(mappedBy = "returnRequest", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private ReturnRequestSettlement settlement;

    // Thông tin giám sát SLA 2 ngày làm việc & các mốc gửi nhắc nhở tự động (1-1).
    @JsonIgnore
    @OneToOne(mappedBy = "returnRequest", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private ReturnRequestSlaTracking slaTracking = createDefaultSlaTracking();

    // Danh sách từng dòng nhật ký liên hệ CSKH & ghi chú vận hành (1-N, thay thế cột staff_contact_log).
    @JsonIgnore
    @OneToMany(mappedBy = "returnRequest", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    @BatchSize(size = 50)
    private List<ReturnRequestContactLog> contactLogs = new ArrayList<>();

    // --- Quan hệ 1-N tới bảng chi tiết món trả & ảnh minh chứng ---

    // Danh sách từng dòng sản phẩm xin trả trong phiếu.
    @JsonIgnore
    @OneToMany(mappedBy = "returnRequest", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReturnRequestItem> items = new ArrayList<>();

    // Danh sách ảnh minh chứng của phiếu trả hàng.
    @JsonIgnore
    @OneToMany(mappedBy = "returnRequest", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReturnRequestImage> images = new ArrayList<>();

    // =========================================================================
    // Helper khởi tạo & gắn quan hệ hai chiều an toàn cho 4 thực thể con
    // =========================================================================

    /**
     * Chức năng: Tạo bản ghi {@link ReturnRequestSlaTracking} mặc định gắn sẵn tham chiếu hai chiều tới phiếu hiện tại.
     *
     * @return Đối tượng {@link ReturnRequestSlaTracking} với {@code isOverdue = false}.
     */
    private ReturnRequestSlaTracking createDefaultSlaTracking() {
        ReturnRequestSlaTracking tracking = new ReturnRequestSlaTracking();
        tracking.setReturnRequest(this);
        tracking.setIsOverdue(false);
        return tracking;
    }

    /**
     * Chức năng: Gán thực thể {@link ReturnRequestShipment} cho phiếu và đồng bộ tham chiếu hai chiều.
     *
     * @param shipment Bản ghi vận chuyển chiều hoàn (có thể {@code null}).
     */
    public void setShipment(ReturnRequestShipment shipment) {
        this.shipment = shipment;
        if (shipment != null) {
            shipment.setReturnRequest(this);
        }
    }

    /**
     * Chức năng: Gán thực thể {@link ReturnRequestSettlement} cho phiếu và đồng bộ tham chiếu hai chiều.
     *
     * @param settlement Bản ghi quyết toán hoàn tiền (có thể {@code null}).
     */
    public void setSettlement(ReturnRequestSettlement settlement) {
        this.settlement = settlement;
        if (settlement != null) {
            settlement.setReturnRequest(this);
        }
    }

    /**
     * Chức năng: Gán thực thể {@link ReturnRequestSlaTracking} cho phiếu và đồng bộ tham chiếu hai chiều.
     *
     * @param slaTracking Bản ghi theo dõi SLA (có thể {@code null}).
     */
    public void setSlaTracking(ReturnRequestSlaTracking slaTracking) {
        this.slaTracking = slaTracking;
        if (slaTracking != null) {
            slaTracking.setReturnRequest(this);
        }
    }

    /**
     * Chức năng: Đảm bảo {@link ReturnRequestShipment} đã được khởi tạo và gắn quan hệ hai chiều trước khi ghi thuộc tính.
     *
     * @return Đối tượng {@link ReturnRequestShipment} khác {@code null}.
     */
    private ReturnRequestShipment ensureShipment() {
        if (this.shipment == null) {
            this.shipment = ReturnRequestShipment.builder()
                    .returnRequest(this)
                    .build();
        } else if (this.shipment.getReturnRequest() == null) {
            this.shipment.setReturnRequest(this);
        }
        return this.shipment;
    }

    /**
     * Chức năng: Đảm bảo {@link ReturnRequestSettlement} đã được khởi tạo và gắn quan hệ hai chiều trước khi ghi thuộc tính.
     *
     * @return Đối tượng {@link ReturnRequestSettlement} khác {@code null}.
     */
    private ReturnRequestSettlement ensureSettlement() {
        if (this.settlement == null) {
            this.settlement = ReturnRequestSettlement.builder()
                    .returnRequest(this)
                    .build();
        } else if (this.settlement.getReturnRequest() == null) {
            this.settlement.setReturnRequest(this);
        }
        return this.settlement;
    }

    /**
     * Chức năng: Đảm bảo {@link ReturnRequestSlaTracking} đã được khởi tạo và gắn quan hệ hai chiều trước khi ghi thuộc tính.
     *
     * @return Đối tượng {@link ReturnRequestSlaTracking} khác {@code null}.
     */
    private ReturnRequestSlaTracking ensureSlaTracking() {
        if (this.slaTracking == null) {
            this.slaTracking = createDefaultSlaTracking();
        } else if (this.slaTracking.getReturnRequest() == null) {
            this.slaTracking.setReturnRequest(this);
        }
        return this.slaTracking;
    }

    // =========================================================================
    // API nhật ký 1-N chuẩn 3NF & đồng bộ tương thích với staffContactLog
    // =========================================================================

    /**
     * Chức năng: Thêm một dòng nhật ký mới vào bảng {@code return_request_contact_logs} (1–N)
     * thay cho việc nối chuỗi trực tiếp trên bảng chính.
     *
     * @param staffId    Mã ID nhân viên thực hiện (có thể {@code null} nếu do hệ thống/webhook ghi).
     * @param actionType Phân loại thao tác (ví dụ: {@code STAFF_CONTACT}, {@code Bàn giao vận chuyển}...).
     * @param content    Nội dung dòng nhật ký đã định dạng sẵn.
     */
    public void appendContactLogEntry(Long staffId, String actionType, String content) {
        if (content == null || content.isBlank()) {
            return;
        }
        if (this.contactLogs == null) {
            this.contactLogs = new ArrayList<>();
        }
        this.contactLogs.add(ReturnRequestContactLog.builder()
                .returnRequest(this)
                .staffId(staffId)
                .actionType(actionType)
                .content(content.trim())
                .build());
    }

    /**
     * Chức năng: Tổng hợp toàn bộ các dòng trong {@code contactLogs} thành chuỗi nhiều dòng phân tách bằng {@code \n}
     * để tương thích với API response {@code staffContactLog}.
     *
     * @return Chuỗi nhật ký gộp, hoặc {@code null} nếu chưa có dòng nhật ký nào.
     */
    public String getStaffContactLog() {
        if (this.contactLogs == null || this.contactLogs.isEmpty()) {
            return null;
        }
        String joined = this.contactLogs.stream()
                .map(ReturnRequestContactLog::getContent)
                .filter(c -> c != null && !c.isBlank())
                .collect(Collectors.joining("\n"));
        return joined.isEmpty() ? null : joined;
    }

    /**
     * Chức năng: Đồng bộ từ chuỗi nhiều dòng {@code staffContactLog} sang danh sách {@link ReturnRequestContactLog},
     * bảo toàn các dòng prefix đã có sẵn (giữ nguyên {@code id}, {@code staffId}, {@code actionType})
     * và chỉ bổ sung phần dòng mới ở cuối.
     *
     * @param staffContactLog Chuỗi nhật ký cần đồng bộ (có thể {@code null} hoặc rỗng để xóa sạch log).
     */
    public void setStaffContactLog(String staffContactLog) {
        if (this.contactLogs == null) {
            this.contactLogs = new ArrayList<>();
        }
        if (staffContactLog == null || staffContactLog.isBlank()) {
            this.contactLogs.clear();
            return;
        }
        List<String> lines = Arrays.stream(staffContactLog.split("\\r?\\n"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        if (lines.isEmpty()) {
            this.contactLogs.clear();
            return;
        }

        // Bảo toàn các dòng đầu trùng khớp để không mất metadata của các bản ghi đã lưu trong DB.
        int matchedPrefix = 0;
        int limit = Math.min(this.contactLogs.size(), lines.size());
        while (matchedPrefix < limit
                && Objects.equals(this.contactLogs.get(matchedPrefix).getContent(), lines.get(matchedPrefix))) {
            matchedPrefix++;
        }
        while (this.contactLogs.size() > matchedPrefix) {
            this.contactLogs.removeLast();
        }
        for (int i = matchedPrefix; i < lines.size(); i++) {
            this.contactLogs.add(ReturnRequestContactLog.builder()
                    .returnRequest(this)
                    .actionType("NOTE")
                    .content(lines.get(i))
                    .build());
        }
    }

    // =========================================================================
    // Delegate Getters / Setters cho bảng return_request_shipments (1-1)
    // =========================================================================

    /**
     * Chức năng: Lấy đơn vị vận chuyển chiều hoàn hàng về kho.
     *
     * @return {@link ShippingProvider} chiều hoàn, hoặc {@code null} nếu chưa tạo vận đơn/tự mang tới cửa hàng.
     */
    public ShippingProvider getReturnShippingProvider() {
        return shipment != null ? shipment.getReturnShippingProvider() : null;
    }

    /**
     * Chức năng: Gán đơn vị vận chuyển chiều hoàn hàng về kho.
     *
     * @param returnShippingProvider Đơn vị vận chuyển chiều hoàn.
     */
    public void setReturnShippingProvider(ShippingProvider returnShippingProvider) {
        if (this.shipment == null && returnShippingProvider == null) {
            return;
        }
        ensureShipment().setReturnShippingProvider(returnShippingProvider);
    }

    /**
     * Chức năng: Lấy mã vận đơn chiều hoàn hàng về kho.
     *
     * @return Mã vận đơn chiều hoàn.
     */
    public String getReturnTrackingCode() {
        return shipment != null ? shipment.getReturnTrackingCode() : null;
    }

    /**
     * Chức năng: Gán mã vận đơn chiều hoàn hàng về kho.
     *
     * @param returnTrackingCode Mã vận đơn chiều hoàn.
     */
    public void setReturnTrackingCode(String returnTrackingCode) {
        if (this.shipment == null && returnTrackingCode == null) {
            return;
        }
        ensureShipment().setReturnTrackingCode(returnTrackingCode);
    }

    /**
     * Chức năng: Lấy tên người liên hệ bàn giao kiện hàng trả.
     *
     * @return Tên người bàn giao hàng trả.
     */
    public String getPickupContactName() {
        return shipment != null ? shipment.getPickupContactName() : null;
    }

    /**
     * Chức năng: Gán tên người liên hệ bàn giao kiện hàng trả.
     *
     * @param pickupContactName Tên người bàn giao hàng trả.
     */
    public void setPickupContactName(String pickupContactName) {
        if (this.shipment == null && pickupContactName == null) {
            return;
        }
        ensureShipment().setPickupContactName(pickupContactName);
    }

    /**
     * Chức năng: Lấy số điện thoại người bàn giao kiện hàng trả.
     *
     * @return Số điện thoại bàn giao hàng trả.
     */
    public String getPickupPhone() {
        return shipment != null ? shipment.getPickupPhone() : null;
    }

    /**
     * Chức năng: Gán số điện thoại người bàn giao kiện hàng trả.
     *
     * @param pickupPhone Số điện thoại bàn giao hàng trả.
     */
    public void setPickupPhone(String pickupPhone) {
        if (this.shipment == null && pickupPhone == null) {
            return;
        }
        ensureShipment().setPickupPhone(pickupPhone);
    }

    /**
     * Chức năng: Lấy địa chỉ chi tiết nơi shipper thu gom hàng trả.
     *
     * @return Địa chỉ thu gom hàng trả.
     */
    public String getPickupAddress() {
        return shipment != null ? shipment.getPickupAddress() : null;
    }

    /**
     * Chức năng: Gán địa chỉ chi tiết nơi shipper thu gom hàng trả.
     *
     * @param pickupAddress Địa chỉ thu gom hàng trả.
     */
    public void setPickupAddress(String pickupAddress) {
        if (this.shipment == null && pickupAddress == null) {
            return;
        }
        ensureShipment().setPickupAddress(pickupAddress);
    }

    /**
     * Chức năng: Lấy tên Tỉnh/Thành phố nơi lấy hàng trả theo chuẩn GHN.
     *
     * @return Tên Tỉnh/Thành phố lấy hàng.
     */
    public String getPickupProvinceName() {
        return shipment != null ? shipment.getPickupProvinceName() : null;
    }

    /**
     * Chức năng: Gán tên Tỉnh/Thành phố nơi lấy hàng trả theo chuẩn GHN.
     *
     * @param pickupProvinceName Tên Tỉnh/Thành phố lấy hàng.
     */
    public void setPickupProvinceName(String pickupProvinceName) {
        if (this.shipment == null && pickupProvinceName == null) {
            return;
        }
        ensureShipment().setPickupProvinceName(pickupProvinceName);
    }

    /**
     * Chức năng: Lấy tên Phường/Xã nơi lấy hàng trả theo chuẩn GHN.
     *
     * @return Tên Phường/Xã lấy hàng.
     */
    public String getPickupWardName() {
        return shipment != null ? shipment.getPickupWardName() : null;
    }

    /**
     * Chức năng: Gán tên Phường/Xã nơi lấy hàng trả theo chuẩn GHN.
     *
     * @param pickupWardName Tên Phường/Xã lấy hàng.
     */
    public void setPickupWardName(String pickupWardName) {
        if (this.shipment == null && pickupWardName == null) {
            return;
        }
        ensureShipment().setPickupWardName(pickupWardName);
    }

    /**
     * Chức năng: Lấy hạn chót bàn giao hàng trả cho shipper.
     *
     * @return Mốc thời gian hạn chót bàn giao.
     */
    public LocalDateTime getHandoverDeadline() {
        return shipment != null ? shipment.getHandoverDeadline() : null;
    }

    /**
     * Chức năng: Gán hạn chót bàn giao hàng trả cho shipper.
     *
     * @param handoverDeadline Mốc thời gian hạn chót bàn giao.
     */
    public void setHandoverDeadline(LocalDateTime handoverDeadline) {
        if (this.shipment == null && handoverDeadline == null) {
            return;
        }
        ensureShipment().setHandoverDeadline(handoverDeadline);
    }

    /**
     * Chức năng: Lấy hạn chót bàn giao cũ trước khi được gia hạn thêm.
     *
     * @return Mốc thời gian hạn bàn giao trước đó.
     */
    public LocalDateTime getPreviousHandoverDeadline() {
        return shipment != null ? shipment.getPreviousHandoverDeadline() : null;
    }

    /**
     * Chức năng: Lưu hạn chót bàn giao cũ trước khi gia hạn thêm.
     *
     * @param previousHandoverDeadline Mốc thời gian hạn bàn giao cũ.
     */
    public void setPreviousHandoverDeadline(LocalDateTime previousHandoverDeadline) {
        if (this.shipment == null && previousHandoverDeadline == null) {
            return;
        }
        ensureShipment().setPreviousHandoverDeadline(previousHandoverDeadline);
    }

    /**
     * Chức năng: Lấy lý do gia hạn thời hạn bàn giao hàng trả.
     *
     * @return Lý do gia hạn bàn giao.
     */
    public String getExtensionReason() {
        return shipment != null ? shipment.getExtensionReason() : null;
    }

    /**
     * Chức năng: Gán lý do gia hạn thời hạn bàn giao hàng trả.
     *
     * @param extensionReason Lý do gia hạn bàn giao.
     */
    public void setExtensionReason(String extensionReason) {
        if (this.shipment == null && extensionReason == null) {
            return;
        }
        ensureShipment().setExtensionReason(extensionReason);
    }

    /**
     * Chức năng: Lấy thời điểm kiện hàng đã được bàn giao cho shipper.
     *
     * @return Thời điểm bàn giao cho shipper, hoặc {@code null} nếu chưa bàn giao.
     */
    public LocalDateTime getHandedOverAt() {
        return shipment != null ? shipment.getHandedOverAt() : null;
    }

    /**
     * Chức năng: Ghi nhận thời điểm kiện hàng đã được bàn giao cho shipper.
     *
     * @param handedOverAt Thời điểm bàn giao hàng.
     */
    public void setHandedOverAt(LocalDateTime handedOverAt) {
        if (this.shipment == null && handedOverAt == null) {
            return;
        }
        ensureShipment().setHandedOverAt(handedOverAt);
    }

    /**
     * Chức năng: Lấy ghi chú khi bàn giao kiện hàng trả cho đơn vị vận chuyển.
     *
     * @return Ghi chú bàn giao.
     */
    public String getHandoverNote() {
        return shipment != null ? shipment.getHandoverNote() : null;
    }

    /**
     * Chức năng: Gán ghi chú khi bàn giao kiện hàng trả cho đơn vị vận chuyển.
     *
     * @param handoverNote Ghi chú bàn giao.
     */
    public void setHandoverNote(String handoverNote) {
        if (this.shipment == null && handoverNote == null) {
            return;
        }
        ensureShipment().setHandoverNote(handoverNote);
    }

    /**
     * Chức năng: Lấy ghi chú khi kho tiếp nhận kiện hàng hoàn trả.
     *
     * @return Ghi chú tiếp nhận tại kho.
     */
    public String getReceiveNote() {
        return shipment != null ? shipment.getReceiveNote() : null;
    }

    /**
     * Chức năng: Gán ghi chú khi kho tiếp nhận kiện hàng hoàn trả.
     *
     * @param receiveNote Ghi chú tiếp nhận tại kho.
     */
    public void setReceiveNote(String receiveNote) {
        if (this.shipment == null && receiveNote == null) {
            return;
        }
        ensureShipment().setReceiveNote(receiveNote);
    }

    // =========================================================================
    // Delegate Getters / Setters cho bảng return_request_settlements (1-1)
    // =========================================================================

    /**
     * Chức năng: Lấy tổng tiền hàng được chấp nhận hoàn lại trước khi trừ phí ship.
     *
     * @return Tổng tiền hàng được hoàn.
     */
    public BigDecimal getItemsRefundAmount() {
        return settlement != null ? settlement.getItemsRefundAmount() : null;
    }

    /**
     * Chức năng: Gán tổng tiền hàng được chấp nhận hoàn lại trước khi trừ phí ship.
     *
     * @param itemsRefundAmount Tổng tiền hàng được hoàn.
     */
    public void setItemsRefundAmount(BigDecimal itemsRefundAmount) {
        if (this.settlement == null && itemsRefundAmount == null) {
            return;
        }
        ensureSettlement().setItemsRefundAmount(itemsRefundAmount);
    }

    /**
     * Chức năng: Lấy phí vận chuyển chiều hoàn mà khách phải chịu.
     *
     * @return Phí ship chiều hoàn trừ vào tiền hoàn của khách.
     */
    public BigDecimal getReturnShippingFee() {
        return settlement != null ? settlement.getReturnShippingFee() : null;
    }

    /**
     * Chức năng: Gán phí vận chuyển chiều hoàn mà khách phải chịu.
     *
     * @param returnShippingFee Phí ship chiều hoàn.
     */
    public void setReturnShippingFee(BigDecimal returnShippingFee) {
        if (this.settlement == null && returnShippingFee == null) {
            return;
        }
        ensureSettlement().setReturnShippingFee(returnShippingFee);
    }

    /**
     * Chức năng: Lấy cước vận chuyển thực tế do GHN trả về ở Bước 2.
     *
     * @return Cước vận chuyển thực tế từ GHN.
     */
    public BigDecimal getGhnShippingFee() {
        return settlement != null ? settlement.getGhnShippingFee() : null;
    }

    /**
     * Chức năng: Gán cước vận chuyển thực tế do GHN trả về ở Bước 2.
     *
     * @param ghnShippingFee Cước vận chuyển thực tế từ GHN.
     */
    public void setGhnShippingFee(BigDecimal ghnShippingFee) {
        if (this.settlement == null && ghnShippingFee == null) {
            return;
        }
        ensureSettlement().setGhnShippingFee(ghnShippingFee);
    }

    /**
     * Chức năng: Lấy số tiền thực tế cuối cùng hoàn trả cho khách hàng.
     *
     * @return Số tiền hoàn cuối cùng.
     */
    public BigDecimal getRefundAmount() {
        return settlement != null ? settlement.getRefundAmount() : null;
    }

    /**
     * Chức năng: Gán số tiền thực tế cuối cùng hoàn trả cho khách hàng.
     *
     * @param refundAmount Số tiền hoàn cuối cùng.
     */
    public void setRefundAmount(BigDecimal refundAmount) {
        if (this.settlement == null && refundAmount == null) {
            return;
        }
        ensureSettlement().setRefundAmount(refundAmount);
    }

    /**
     * Chức năng: Lấy tên ngân hàng nhận tiền hoàn của khách hàng.
     *
     * @return Tên ngân hàng.
     */
    public String getBankName() {
        return settlement != null ? settlement.getBankName() : null;
    }

    /**
     * Chức năng: Gán tên ngân hàng nhận tiền hoàn của khách hàng.
     *
     * @param bankName Tên ngân hàng.
     */
    public void setBankName(String bankName) {
        if (this.settlement == null && bankName == null) {
            return;
        }
        ensureSettlement().setBankName(bankName);
    }

    /**
     * Chức năng: Lấy số tài khoản ngân hàng nhận tiền hoàn.
     *
     * @return Số tài khoản ngân hàng.
     */
    public String getAccountNumber() {
        return settlement != null ? settlement.getAccountNumber() : null;
    }

    /**
     * Chức năng: Gán số tài khoản ngân hàng nhận tiền hoàn.
     *
     * @param accountNumber Số tài khoản ngân hàng.
     */
    public void setAccountNumber(String accountNumber) {
        if (this.settlement == null && accountNumber == null) {
            return;
        }
        ensureSettlement().setAccountNumber(accountNumber);
    }

    /**
     * Chức năng: Lấy tên chủ tài khoản ngân hàng nhận tiền hoàn.
     *
     * @return Tên chủ tài khoản.
     */
    public String getAccountHolderName() {
        return settlement != null ? settlement.getAccountHolderName() : null;
    }

    /**
     * Chức năng: Gán tên chủ tài khoản ngân hàng nhận tiền hoàn.
     *
     * @param accountHolderName Tên chủ tài khoản.
     */
    public void setAccountHolderName(String accountHolderName) {
        if (this.settlement == null && accountHolderName == null) {
            return;
        }
        ensureSettlement().setAccountHolderName(accountHolderName);
    }

    /**
     * Chức năng: Lấy mã giao dịch hoàn tiền duy nhất do hệ thống sinh.
     *
     * @return Mã giao dịch hoàn tiền.
     */
    public String getRefundTransactionCode() {
        return settlement != null ? settlement.getRefundTransactionCode() : null;
    }

    /**
     * Chức năng: Gán mã giao dịch hoàn tiền duy nhất do hệ thống sinh.
     *
     * @param refundTransactionCode Mã giao dịch hoàn tiền.
     */
    public void setRefundTransactionCode(String refundTransactionCode) {
        if (this.settlement == null && refundTransactionCode == null) {
            return;
        }
        ensureSettlement().setRefundTransactionCode(refundTransactionCode);
    }

    /**
     * Chức năng: Lấy URL ảnh chứng từ/biên lai chuyển khoản hoàn tiền.
     *
     * @return URL ảnh chứng từ hoàn tiền.
     */
    public String getRefundProofImageUrl() {
        return settlement != null ? settlement.getRefundProofImageUrl() : null;
    }

    /**
     * Chức năng: Gán URL ảnh chứng từ/biên lai chuyển khoản hoàn tiền.
     *
     * @param refundProofImageUrl URL ảnh chứng từ hoàn tiền.
     */
    public void setRefundProofImageUrl(String refundProofImageUrl) {
        if (this.settlement == null && refundProofImageUrl == null) {
            return;
        }
        ensureSettlement().setRefundProofImageUrl(refundProofImageUrl);
    }

    /**
     * Chức năng: Lấy thời điểm phiếu đủ điều kiện chờ hoàn tiền (mốc bắt đầu SLA Bước 5).
     *
     * @return Thời điểm đủ điều kiện hoàn tiền.
     */
    public LocalDateTime getRefundEligibleAt() {
        return settlement != null ? settlement.getRefundEligibleAt() : null;
    }

    /**
     * Chức năng: Ghi nhận thời điểm phiếu đủ điều kiện chờ hoàn tiền (mốc bắt đầu SLA Bước 5).
     *
     * @param refundEligibleAt Thời điểm đủ điều kiện hoàn tiền.
     */
    public void setRefundEligibleAt(LocalDateTime refundEligibleAt) {
        if (this.settlement == null && refundEligibleAt == null) {
            return;
        }
        ensureSettlement().setRefundEligibleAt(refundEligibleAt);
    }

    /**
     * Chức năng: Lấy thời điểm kế toán xác nhận chuyển khoản hoàn tiền thành công.
     *
     * @return Thời điểm hoàn tiền thành công.
     */
    public LocalDateTime getRefundedAt() {
        return settlement != null ? settlement.getRefundedAt() : null;
    }

    /**
     * Chức năng: Ghi nhận thời điểm kế toán xác nhận chuyển khoản hoàn tiền thành công.
     *
     * @param refundedAt Thời điểm hoàn tiền thành công.
     */
    public void setRefundedAt(LocalDateTime refundedAt) {
        if (this.settlement == null && refundedAt == null) {
            return;
        }
        ensureSettlement().setRefundedAt(refundedAt);
    }

    /**
     * Chức năng: Lấy mã ID kế toán/nhân viên xác nhận hoàn tiền ở Bước 5.
     *
     * @return ID người hoàn tiền.
     */
    public Long getRefundedBy() {
        return settlement != null ? settlement.getRefundedBy() : null;
    }

    /**
     * Chức năng: Gán mã ID kế toán/nhân viên xác nhận hoàn tiền ở Bước 5.
     *
     * @param refundedBy ID người hoàn tiền.
     */
    public void setRefundedBy(Long refundedBy) {
        if (this.settlement == null && refundedBy == null) {
            return;
        }
        ensureSettlement().setRefundedBy(refundedBy);
    }

    // =========================================================================
    // Delegate Getters / Setters cho bảng return_request_sla_trackings (1-1)
    // =========================================================================

    /**
     * Chức năng: Kiểm tra phiếu hiện có đang bị gắn cờ trễ hạn SLA hay không.
     *
     * @return {@code true} nếu phiếu đang quá hạn SLA.
     */
    public Boolean getIsOverdue() {
        return slaTracking != null ? slaTracking.getIsOverdue() : null;
    }

    /**
     * Chức năng: Cập nhật cờ trễ hạn SLA 2 ngày làm việc.
     *
     * @param isOverdue Trạng thái quá hạn SLA.
     */
    public void setIsOverdue(Boolean isOverdue) {
        ensureSlaTracking().setIsOverdue(isOverdue);
    }

    /**
     * Chức năng: Lấy lý do giải trình khi phiếu bị quá hạn SLA.
     *
     * @return Lý do quá hạn SLA.
     */
    public String getOverdueReason() {
        return slaTracking != null ? slaTracking.getOverdueReason() : null;
    }

    /**
     * Chức năng: Gán lý do giải trình khi phiếu bị quá hạn SLA.
     *
     * @param overdueReason Lý do quá hạn SLA.
     */
    public void setOverdueReason(String overdueReason) {
        if (this.slaTracking == null && overdueReason == null) {
            return;
        }
        ensureSlaTracking().setOverdueReason(overdueReason);
    }

    /**
     * Chức năng: Lấy thời gian dự kiến xử lý xong mới khi phiếu bị quá hạn.
     *
     * @return Thời gian dự kiến hoàn tất.
     */
    public LocalDateTime getEstimatedCompletionAt() {
        return slaTracking != null ? slaTracking.getEstimatedCompletionAt() : null;
    }

    /**
     * Chức năng: Gán thời gian dự kiến xử lý xong mới khi phiếu bị quá hạn.
     *
     * @param estimatedCompletionAt Thời gian dự kiến hoàn tất.
     */
    public void setEstimatedCompletionAt(LocalDateTime estimatedCompletionAt) {
        if (this.slaTracking == null && estimatedCompletionAt == null) {
            return;
        }
        ensureSlaTracking().setEstimatedCompletionAt(estimatedCompletionAt);
    }

    /**
     * Chức năng: Lấy thời điểm đã gửi nhắc nhở bàn giao trước hạn 1 ngày.
     *
     * @return Thời điểm gửi nhắc nhở bàn giao.
     */
    public LocalDateTime getHandoverReminderSentAt() {
        return slaTracking != null ? slaTracking.getHandoverReminderSentAt() : null;
    }

    /**
     * Chức năng: Gán thời điểm đã gửi nhắc nhở bàn giao trước hạn 1 ngày.
     *
     * @param handoverReminderSentAt Thời điểm gửi nhắc nhở bàn giao.
     */
    public void setHandoverReminderSentAt(LocalDateTime handoverReminderSentAt) {
        if (this.slaTracking == null && handoverReminderSentAt == null) {
            return;
        }
        ensureSlaTracking().setHandoverReminderSentAt(handoverReminderSentAt);
    }

    /**
     * Chức năng: Lấy thời điểm shop gửi thông báo kết quả kiểm định cho khách hàng.
     *
     * @return Thời điểm gửi kết quả kiểm định.
     */
    public LocalDateTime getInspectionResultSentAt() {
        return slaTracking != null ? slaTracking.getInspectionResultSentAt() : null;
    }

    /**
     * Chức năng: Gán thời điểm shop gửi thông báo kết quả kiểm định cho khách hàng.
     *
     * @param inspectionResultSentAt Thời điểm gửi kết quả kiểm định.
     */
    public void setInspectionResultSentAt(LocalDateTime inspectionResultSentAt) {
        if (this.slaTracking == null && inspectionResultSentAt == null) {
            return;
        }
        ensureSlaTracking().setInspectionResultSentAt(inspectionResultSentAt);
    }

    /**
     * Chức năng: Lấy thời điểm đã gửi nhắc nhở khách chưa phản hồi quá 3 ngày làm việc.
     *
     * @return Thời điểm gửi nhắc nhở 3 ngày làm việc.
     */
    public LocalDateTime getFeedbackReminderSentAt() {
        return slaTracking != null ? slaTracking.getFeedbackReminderSentAt() : null;
    }

    /**
     * Chức năng: Gán thời điểm đã gửi nhắc nhở khách chưa phản hồi quá 3 ngày làm việc.
     *
     * @param feedbackReminderSentAt Thời điểm gửi nhắc nhở 3 ngày làm việc.
     */
    public void setFeedbackReminderSentAt(LocalDateTime feedbackReminderSentAt) {
        if (this.slaTracking == null && feedbackReminderSentAt == null) {
            return;
        }
        ensureSlaTracking().setFeedbackReminderSentAt(feedbackReminderSentAt);
    }

    /**
     * Chức năng: Lấy thời điểm đánh dấu mốc 30 ngày rà soát hồ sơ lưu kho riêng.
     *
     * @return Thời điểm thông báo rà soát 30 ngày.
     */
    public LocalDateTime getDormantReviewNotifiedAt() {
        return slaTracking != null ? slaTracking.getDormantReviewNotifiedAt() : null;
    }

    /**
     * Chức năng: Gán thời điểm đánh dấu mốc 30 ngày rà soát hồ sơ lưu kho riêng.
     *
     * @param dormantReviewNotifiedAt Thời điểm thông báo rà soát 30 ngày.
     */
    public void setDormantReviewNotifiedAt(LocalDateTime dormantReviewNotifiedAt) {
        if (this.slaTracking == null && dormantReviewNotifiedAt == null) {
            return;
        }
        ensureSlaTracking().setDormantReviewNotifiedAt(dormantReviewNotifiedAt);
    }

    // =========================================================================
    // Các hàm tương thích ngược (2 cột đã tỉa: requestType, resolvedAt & 3 alias)
    // =========================================================================

    /**
     * Chức năng: Trả về loại yêu cầu cố định là {@link ReturnRequestType#RETURN} do đã loại bỏ cột {@code request_type}.
     *
     * @return Luôn trả về {@link ReturnRequestType#RETURN}.
     */
    public ReturnRequestType getRequestType() {
        return ReturnRequestType.RETURN;
    }

    /**
     * Chức năng: Giữ setter tương thích ngược cho {@code requestType}; chỉ chấp nhận {@code null} hoặc {@link ReturnRequestType#RETURN}.
     *
     * @param requestType Loại yêu cầu truyền vào từ caller/mapper cũ.
     */
    public void setRequestType(ReturnRequestType requestType) {
        if (requestType != null && requestType != ReturnRequestType.RETURN) {
            throw new IllegalArgumentException("Nghiệp vụ hiện tại chỉ hỗ trợ RETURN");
        }
    }

    /**
     * Chức năng: Lấy mốc thời điểm phiếu được giải quyết xong, ủy quyền trực tiếp tới {@code completedAt}
     * sau khi gộp 2 cột trùng lặp {@code resolved_at} và {@code completed_at}.
     *
     * @return Thời điểm hoàn tất/giải quyết xong hồ sơ ({@code completedAt}).
     */
    public LocalDateTime getResolvedAt() {
        return this.completedAt;
    }

    /**
     * Chức năng: Gán mốc thời điểm giải quyết xong, đồng bộ trực tiếp vào {@code completedAt}.
     *
     * @param resolvedAt Thời điểm giải quyết xong phiếu trả hàng.
     */
    public void setResolvedAt(LocalDateTime resolvedAt) {
        this.completedAt = resolvedAt;
    }

    /**
     * Chức năng: Lấy thời điểm khách hàng đã bàn giao kiện hàng trả cho đơn vị vận chuyển/shipper.
     * (Getter alias tương thích ngược với tên trường {@code handedOverAt}).
     *
     * @return Thời điểm bàn giao cho shipper, hoặc {@code null} nếu chưa bàn giao.
     */
    public LocalDateTime getHandedOverToShipperAt() {
        return getHandedOverAt();
    }

    /**
     * Chức năng: Cập nhật thời điểm khách hàng đã bàn giao kiện hàng trả cho đơn vị vận chuyển/shipper.
     *
     * @param handedOverToShipperAt Thời điểm bàn giao hàng cho shipper.
     */
    public void setHandedOverToShipperAt(LocalDateTime handedOverToShipperAt) {
        setHandedOverAt(handedOverToShipperAt);
    }

    /**
     * Chức năng: Lấy số tài khoản ngân hàng nhận tiền hoàn của khách hàng.
     * (Getter alias tương thích với {@code accountNumber}).
     *
     * @return Số tài khoản ngân hàng.
     */
    public String getBankAccountNumber() {
        return getAccountNumber();
    }

    /**
     * Chức năng: Gán số tài khoản ngân hàng nhận tiền hoàn của khách hàng.
     *
     * @param bankAccountNumber Số tài khoản ngân hàng cần lưu.
     */
    public void setBankAccountNumber(String bankAccountNumber) {
        setAccountNumber(bankAccountNumber);
    }

    /**
     * Chức năng: Lấy tên chủ tài khoản ngân hàng nhận tiền hoàn.
     * (Getter alias tương thích với {@code accountHolderName}).
     *
     * @return Tên chủ tài khoản ngân hàng.
     */
    public String getBankAccountHolder() {
        return getAccountHolderName();
    }

    /**
     * Chức năng: Gán tên chủ tài khoản ngân hàng nhận tiền hoàn.
     *
     * @param bankAccountHolder Tên chủ tài khoản ngân hàng cần lưu.
     */
    public void setBankAccountHolder(String bankAccountHolder) {
        setAccountHolderName(bankAccountHolder);
    }

    // =========================================================================
    // Ràng buộc toàn vẹn Entity (@PrePersist / @PreUpdate)
    // =========================================================================

    /**
     * Chức năng: Tự động chuẩn hóa giá trị mặc định, đồng bộ liên kết hai chiều cho các thực thể con
     * và kiểm tra ràng buộc toàn vẹn trước khi lưu/cập nhật xuống CSDL, cấm số tiền hoàn âm.
     */
    @PrePersist
    @PreUpdate
    void requireReturnOnly() {
        if (this.customerConfirmedPlan == null) {
            this.customerConfirmedPlan = false;
        }
        if (this.proposedChangeOfMind == null) {
            this.proposedChangeOfMind = false;
        }
        ReturnRequestSlaTracking sla = ensureSlaTracking();
        if (sla.getIsOverdue() == null) {
            sla.setIsOverdue(false);
        }
        if (this.shipment != null) {
            this.shipment.setReturnRequest(this);
        }
        if (this.settlement != null) {
            this.settlement.setReturnRequest(this);
        }
        if (this.contactLogs != null) {
            for (ReturnRequestContactLog entry : this.contactLogs) {
                if (entry != null) {
                    entry.setReturnRequest(this);
                }
            }
        }

        // Chặn tuyệt đối refundAmount < 0 ở tầng Entity nhằm bảo vệ toàn vẹn dữ liệu tài chính trước khi ghi xuống DB.
        BigDecimal currentRefund = getRefundAmount();
        if (currentRefund != null && currentRefund.signum() < 0) {
            throw new AppException(ReturnRequestErrorCode.NEGATIVE_REFUND_NOT_ALLOWED);
        }
        // Kiểm tra thêm trường hợp phí ship trả hàng vượt quá hoặc bằng tổng tiền hàng nhưng kết quả tính ra vẫn bị âm.
        BigDecimal currentItemsRefund = getItemsRefundAmount();
        BigDecimal currentShippingFee = getReturnShippingFee();
        if (currentItemsRefund != null && currentShippingFee != null
                && currentShippingFee.signum() > 0
                && currentShippingFee.compareTo(currentItemsRefund) >= 0
                && currentRefund != null && currentRefund.signum() < 0) {
            throw new AppException(ReturnRequestErrorCode.NEGATIVE_REFUND_NOT_ALLOWED);
        }
    }

    // =========================================================================
    // Custom Builder hỗ trợ cả bảng con 3NF lẫn các tham số phẳng tương thích ngược
    // =========================================================================

    /**
     * Chức năng: Khởi tạo {@link ReturnRequestBuilder} hỗ trợ truyền trực tiếp các bảng con 3NF
     * lẫn từng thuộc tính phẳng (bao gồm các alias tương thích ngược).
     *
     * @return Đối tượng {@link ReturnRequestBuilder} mới.
     */
    public static ReturnRequestBuilder builder() {
        return new ReturnRequestBuilder();
    }

    /**
     * Lớp Builder tùy chỉnh cho {@link ReturnRequest} giúp giữ nguyên khả năng dựng đối tượng theo dạng phẳng
     * ở toàn bộ Service, Mapper và Unit Test sau khi tách sang 4 bảng 3NF.
     */
    public static class ReturnRequestBuilder {
        private Long id;
        private String returnCode;
        private User user;
        private Order order;
        private String reason;
        private String reasonDetail;
        private ReturnRequestStatus status;
        private LocalDateTime approvedAt;
        private Long approvedBy;
        private LocalDateTime receivedAt;
        private LocalDateTime inspectedAt;
        private Long inspectedBy;
        private String rejectionReason;
        private Boolean customerConfirmedPlan = false;
        private Boolean proposedChangeOfMind = false;
        private LocalDateTime customerRespondedAt;
        private String customerNote;
        private LocalDateTime restockedAt;
        private Long restockedBy;
        private LocalDateTime completedAt;
        private boolean completedAtExplicitlySet = false;
        private LocalDateTime deletedAt;

        private ReturnRequestShipment shipment;
        private ReturnRequestSettlement settlement;
        private ReturnRequestSlaTracking slaTracking = ReturnRequestSlaTracking.builder().isOverdue(false).build();
        private boolean slaTrackingExplicitlySetNull = false;
        private List<ReturnRequestContactLog> contactLogs = new ArrayList<>();
        private List<ReturnRequestItem> items = new ArrayList<>();
        private List<ReturnRequestImage> images = new ArrayList<>();

        private ReturnRequestShipment getOrCreateShipment() {
            if (this.shipment == null) {
                this.shipment = new ReturnRequestShipment();
            }
            return this.shipment;
        }

        private ReturnRequestSettlement getOrCreateSettlement() {
            if (this.settlement == null) {
                this.settlement = new ReturnRequestSettlement();
            }
            return this.settlement;
        }

        private ReturnRequestSlaTracking getOrCreateSlaTracking() {
            if (this.slaTracking == null) {
                this.slaTracking = ReturnRequestSlaTracking.builder().isOverdue(false).build();
                this.slaTrackingExplicitlySetNull = false;
            }
            return this.slaTracking;
        }

        public ReturnRequestBuilder id(Long id) { this.id = id; return this; }
        public ReturnRequestBuilder returnCode(String returnCode) { this.returnCode = returnCode; return this; }
        public ReturnRequestBuilder user(User user) { this.user = user; return this; }
        public ReturnRequestBuilder order(Order order) { this.order = order; return this; }
        public ReturnRequestBuilder reason(String reason) { this.reason = reason; return this; }
        public ReturnRequestBuilder reasonDetail(String reasonDetail) { this.reasonDetail = reasonDetail; return this; }
        public ReturnRequestBuilder status(ReturnRequestStatus status) { this.status = status; return this; }
        public ReturnRequestBuilder approvedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; return this; }
        public ReturnRequestBuilder approvedBy(Long approvedBy) { this.approvedBy = approvedBy; return this; }
        public ReturnRequestBuilder receivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; return this; }
        public ReturnRequestBuilder inspectedAt(LocalDateTime inspectedAt) { this.inspectedAt = inspectedAt; return this; }
        public ReturnRequestBuilder inspectedBy(Long inspectedBy) { this.inspectedBy = inspectedBy; return this; }
        public ReturnRequestBuilder rejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; return this; }
        public ReturnRequestBuilder customerConfirmedPlan(Boolean customerConfirmedPlan) { this.customerConfirmedPlan = customerConfirmedPlan; return this; }
        public ReturnRequestBuilder proposedChangeOfMind(Boolean proposedChangeOfMind) { this.proposedChangeOfMind = proposedChangeOfMind; return this; }
        public ReturnRequestBuilder customerRespondedAt(LocalDateTime customerRespondedAt) { this.customerRespondedAt = customerRespondedAt; return this; }
        public ReturnRequestBuilder customerNote(String customerNote) { this.customerNote = customerNote; return this; }
        public ReturnRequestBuilder restockedAt(LocalDateTime restockedAt) { this.restockedAt = restockedAt; return this; }
        public ReturnRequestBuilder restockedBy(Long restockedBy) { this.restockedBy = restockedBy; return this; }
        public ReturnRequestBuilder completedAt(LocalDateTime completedAt) {
            this.completedAt = completedAt;
            this.completedAtExplicitlySet = true;
            return this;
        }
        public ReturnRequestBuilder deletedAt(LocalDateTime deletedAt) { this.deletedAt = deletedAt; return this; }
        public ReturnRequestBuilder items(List<ReturnRequestItem> items) {
            this.items = items != null ? items : new ArrayList<>();
            return this;
        }
        public ReturnRequestBuilder images(List<ReturnRequestImage> images) {
            this.images = images != null ? images : new ArrayList<>();
            return this;
        }

        public ReturnRequestBuilder shipment(ReturnRequestShipment shipment) {
            this.shipment = shipment;
            return this;
        }
        public ReturnRequestBuilder settlement(ReturnRequestSettlement settlement) {
            this.settlement = settlement;
            return this;
        }
        public ReturnRequestBuilder slaTracking(ReturnRequestSlaTracking slaTracking) {
            this.slaTracking = slaTracking;
            this.slaTrackingExplicitlySetNull = (slaTracking == null);
            return this;
        }
        public ReturnRequestBuilder contactLogs(List<ReturnRequestContactLog> contactLogs) {
            this.contactLogs = contactLogs != null ? contactLogs : new ArrayList<>();
            return this;
        }

        // Các setter phẳng cho ReturnRequestShipment
        public ReturnRequestBuilder returnShippingProvider(ShippingProvider val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setReturnShippingProvider(val); }
            return this;
        }
        public ReturnRequestBuilder returnTrackingCode(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setReturnTrackingCode(val); }
            return this;
        }
        public ReturnRequestBuilder pickupContactName(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setPickupContactName(val); }
            return this;
        }
        public ReturnRequestBuilder pickupPhone(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setPickupPhone(val); }
            return this;
        }
        public ReturnRequestBuilder pickupAddress(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setPickupAddress(val); }
            return this;
        }
        public ReturnRequestBuilder pickupProvinceName(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setPickupProvinceName(val); }
            return this;
        }
        public ReturnRequestBuilder pickupWardName(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setPickupWardName(val); }
            return this;
        }
        public ReturnRequestBuilder handoverDeadline(LocalDateTime val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setHandoverDeadline(val); }
            return this;
        }
        public ReturnRequestBuilder previousHandoverDeadline(LocalDateTime val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setPreviousHandoverDeadline(val); }
            return this;
        }
        public ReturnRequestBuilder extensionReason(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setExtensionReason(val); }
            return this;
        }
        public ReturnRequestBuilder handedOverAt(LocalDateTime val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setHandedOverAt(val); }
            return this;
        }
        public ReturnRequestBuilder handoverNote(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setHandoverNote(val); }
            return this;
        }
        public ReturnRequestBuilder receiveNote(String val) {
            if (val != null || this.shipment != null) { getOrCreateShipment().setReceiveNote(val); }
            return this;
        }

        // Các setter phẳng cho ReturnRequestSettlement
        public ReturnRequestBuilder itemsRefundAmount(BigDecimal val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setItemsRefundAmount(val); }
            return this;
        }
        public ReturnRequestBuilder returnShippingFee(BigDecimal val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setReturnShippingFee(val); }
            return this;
        }
        public ReturnRequestBuilder ghnShippingFee(BigDecimal val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setGhnShippingFee(val); }
            return this;
        }
        public ReturnRequestBuilder refundAmount(BigDecimal val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setRefundAmount(val); }
            return this;
        }
        public ReturnRequestBuilder bankName(String val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setBankName(val); }
            return this;
        }
        public ReturnRequestBuilder accountNumber(String val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setAccountNumber(val); }
            return this;
        }
        public ReturnRequestBuilder accountHolderName(String val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setAccountHolderName(val); }
            return this;
        }
        public ReturnRequestBuilder refundTransactionCode(String val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setRefundTransactionCode(val); }
            return this;
        }
        public ReturnRequestBuilder refundProofImageUrl(String val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setRefundProofImageUrl(val); }
            return this;
        }
        public ReturnRequestBuilder refundEligibleAt(LocalDateTime val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setRefundEligibleAt(val); }
            return this;
        }
        public ReturnRequestBuilder refundedAt(LocalDateTime val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setRefundedAt(val); }
            return this;
        }
        public ReturnRequestBuilder refundedBy(Long val) {
            if (val != null || this.settlement != null) { getOrCreateSettlement().setRefundedBy(val); }
            return this;
        }

        // Các setter phẳng cho ReturnRequestSlaTracking
        public ReturnRequestBuilder isOverdue(Boolean val) {
            getOrCreateSlaTracking().setIsOverdue(val);
            return this;
        }
        public ReturnRequestBuilder overdueReason(String val) {
            if (val != null || !this.slaTrackingExplicitlySetNull) { getOrCreateSlaTracking().setOverdueReason(val); }
            return this;
        }
        public ReturnRequestBuilder estimatedCompletionAt(LocalDateTime val) {
            if (val != null || !this.slaTrackingExplicitlySetNull) { getOrCreateSlaTracking().setEstimatedCompletionAt(val); }
            return this;
        }
        public ReturnRequestBuilder handoverReminderSentAt(LocalDateTime val) {
            if (val != null || !this.slaTrackingExplicitlySetNull) { getOrCreateSlaTracking().setHandoverReminderSentAt(val); }
            return this;
        }
        public ReturnRequestBuilder inspectionResultSentAt(LocalDateTime val) {
            if (val != null || !this.slaTrackingExplicitlySetNull) { getOrCreateSlaTracking().setInspectionResultSentAt(val); }
            return this;
        }
        public ReturnRequestBuilder feedbackReminderSentAt(LocalDateTime val) {
            if (val != null || !this.slaTrackingExplicitlySetNull) { getOrCreateSlaTracking().setFeedbackReminderSentAt(val); }
            return this;
        }
        public ReturnRequestBuilder dormantReviewNotifiedAt(LocalDateTime val) {
            if (val != null || !this.slaTrackingExplicitlySetNull) { getOrCreateSlaTracking().setDormantReviewNotifiedAt(val); }
            return this;
        }

        // Setter phẳng cho staffContactLog (chuyển sang danh sách contactLogs 1-N)
        public ReturnRequestBuilder staffContactLog(String val) {
            if (val == null || val.isBlank()) {
                this.contactLogs = new ArrayList<>();
            } else {
                this.contactLogs = Arrays.stream(val.split("\\r?\\n"))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(line -> ReturnRequestContactLog.builder()
                                .actionType("NOTE")
                                .content(line)
                                .build())
                        .collect(Collectors.toCollection(ArrayList::new));
            }
            return this;
        }

        // Các setter alias tương thích ngược
        public ReturnRequestBuilder requestType(ReturnRequestType val) {
            if (val != null && val != ReturnRequestType.RETURN) {
                throw new IllegalArgumentException("Nghiệp vụ hiện tại chỉ hỗ trợ RETURN");
            }
            return this;
        }
        public ReturnRequestBuilder resolvedAt(LocalDateTime val) {
            if (!this.completedAtExplicitlySet) {
                this.completedAt = val;
            }
            return this;
        }
        public ReturnRequestBuilder handedOverToShipperAt(LocalDateTime val) {
            return handedOverAt(val);
        }
        public ReturnRequestBuilder bankAccountNumber(String val) {
            return accountNumber(val);
        }
        public ReturnRequestBuilder bankAccountHolder(String val) {
            return accountHolderName(val);
        }

        /**
         * Chức năng: Hoàn tất dựng thực thể {@link ReturnRequest} và đồng bộ liên kết hai chiều cho 4 bảng con 3NF.
         *
         * @return Thực thể {@link ReturnRequest} hoàn chỉnh.
         */
        public ReturnRequest build() {
            ReturnRequest rr = new ReturnRequest();
            rr.setId(this.id);
            rr.setReturnCode(this.returnCode);
            rr.setUser(this.user);
            rr.setOrder(this.order);
            rr.setReason(this.reason);
            rr.setReasonDetail(this.reasonDetail);
            rr.setStatus(this.status);
            rr.setApprovedAt(this.approvedAt);
            rr.setApprovedBy(this.approvedBy);
            rr.setReceivedAt(this.receivedAt);
            rr.setInspectedAt(this.inspectedAt);
            rr.setInspectedBy(this.inspectedBy);
            rr.setRejectionReason(this.rejectionReason);
            rr.setCustomerConfirmedPlan(this.customerConfirmedPlan);
            rr.setProposedChangeOfMind(this.proposedChangeOfMind);
            rr.setCustomerRespondedAt(this.customerRespondedAt);
            rr.setCustomerNote(this.customerNote);
            rr.setRestockedAt(this.restockedAt);
            rr.setRestockedBy(this.restockedBy);
            rr.setCompletedAt(this.completedAt);
            rr.setDeletedAt(this.deletedAt);

            rr.setShipment(this.shipment);
            rr.setSettlement(this.settlement);
            if (this.slaTrackingExplicitlySetNull) {
                rr.setSlaTracking(null);
            } else {
                rr.setSlaTracking(this.slaTracking);
            }
            if (this.contactLogs != null) {
                for (ReturnRequestContactLog logEntry : this.contactLogs) {
                    if (logEntry != null) {
                        logEntry.setReturnRequest(rr);
                    }
                }
                rr.setContactLogs(this.contactLogs);
            }
            rr.setItems(this.items);
            rr.setImages(this.images);
            return rr;
        }
    }
}
