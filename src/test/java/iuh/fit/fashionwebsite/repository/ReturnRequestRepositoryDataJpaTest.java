package iuh.fit.fashionwebsite.repository;

import iuh.fit.fashionwebsite.config.ReturnRequestConfig;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.ReturnRequest;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.enums.ShippingProvider;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm thử tích hợp tầng JPA/Hibernate ({@code @DataJpaTest}) cho mô hình 8 bảng chuẩn hóa 3NF
 * sau khi tách {@link ReturnRequest} (23 cột) sang 4 bảng con mới:
 * {@code return_request_shipments}, {@code return_request_settlements},
 * {@code return_request_sla_trackings}, và {@code return_request_contact_logs}.
 */
@DataJpaTest(
        properties = {
                "spring.datasource.url=jdbc:h2:mem:return_jpa_3nf_test;MODE=MariaDB;DB_CLOSE_DELAY=-1",
                "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.jpa.show-sql=false"
        },
        showSql = false
)
class ReturnRequestRepositoryDataJpaTest {

    @Autowired
    private ReturnRequestRepository returnRequestRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User customer;
    private Order order;
    private final LocalDateTime baseNow = LocalDateTime.of(2026, 11, 30, 10, 0);

    @BeforeEach
    void setUp() throws Exception {
        // Tránh bug ConditionInConstantSet (The database has been closed [90098-240]) trên H2 2.4.240
        // đối với CHECK constraint sinh tự động từ cột enum dùng @Convert trên return_requests.
        dropH2CheckConstraintsOnReturnRequests();

        transactionTemplate.executeWithoutResult(status -> {
            customer = User.builder()
                    .username("return_jpa_user_" + System.nanoTime())
                    .passwordHash("hash-123")
                    .fullname("Nguyễn Văn Test")
                    .email("return_jpa_" + System.nanoTime() + "@example.com")
                    .build();
            entityManager.persist(customer);

            order = Order.builder()
                    .orderCode("ORD-JPA-" + System.nanoTime())
                    .user(customer)
                    .shippingRecipientName("Nguyễn Văn Test")
                    .shippingPhone("0901234567")
                    .shippingAddress("12 Nguyễn Văn Bảo")
                    .subtotal(new BigDecimal("300000"))
                    .totalAmount(new BigDecimal("300000"))
                    .orderStatus(OrderStatus.DELIVERED)
                    .paymentStatus(PaymentStatus.PAID)
                    .deliveredAt(baseNow.minusDays(2))
                    .build();
            entityManager.persist(order);
            entityManager.flush();
        });
    }

    /**
     * Kiểm thử cấu trúc bảng 3NF trong DB: {@code return_requests} chỉ còn đúng 23 cột,
     * đồng thời 4 bảng con mới có đầy đủ số cột theo thiết kế (17, 16, 11, 7).
     */
    @Test
    void normalizedSchemaHasExactColumnCountsAcrossAllFiveTables() throws Exception {
        Set<String> rrCols = readTableColumns("return_requests");
        Set<String> shipCols = readTableColumns("return_request_shipments");
        Set<String> settleCols = readTableColumns("return_request_settlements");
        Set<String> slaCols = readTableColumns("return_request_sla_trackings");
        Set<String> logCols = readTableColumns("return_request_contact_logs");

        assertEquals(23, rrCols.size());
        assertEquals(17, shipCols.size());
        assertEquals(16, settleCols.size());
        assertEquals(11, slaCols.size());
        assertEquals(7, logCols.size());

        assertFalse(rrCols.contains("request_type"));
        assertFalse(rrCols.contains("resolved_at"));
        assertFalse(rrCols.contains("return_tracking_code"));
        assertFalse(rrCols.contains("refund_amount"));
        assertFalse(rrCols.contains("is_overdue"));
        assertFalse(rrCols.contains("staff_contact_log"));

        assertTrue(shipCols.containsAll(List.of("return_request_id", "return_tracking_code", "receive_note")));
        assertTrue(settleCols.containsAll(List.of("return_request_id", "refund_amount", "refund_transaction_code", "refunded_by")));
        assertTrue(slaCols.containsAll(List.of("return_request_id", "is_overdue", "inspection_result_sent_at")));
        assertTrue(logCols.containsAll(List.of("return_request_id", "staff_id", "action_type", "content")));
    }

    /**
     * Kiểm thử toàn bộ các truy vấn JPQL, {@code @EntityGraph} và Native SQL trong {@link ReturnRequestRepository}
     * qua các bảng 3NF, bao gồm cả phiếu tự mang hàng không sinh bản ghi {@code return_request_shipments},
     * nhật ký CSKH 1–N và xóa cứng tuần tự toàn bộ các bảng con.
     */
    @Test
    void allRepositoryQueriesWorkAcrossNormalized3NfTables() {
        // 1. Phiếu đang chờ lấy hàng qua GHN thật + quá hạn SLA + sắp tới hạn bàn giao
        ReturnRequest ghnWaiting = ReturnRequest.builder()
                .returnCode("RT-3NF-GHN-01")
                .user(customer)
                .order(order)
                .reason("CHANGE_OF_MIND")
                .status(ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY)
                .returnShippingProvider(ShippingProvider.GHN)
                .returnTrackingCode("GHN-REAL-123456")
                .handoverDeadline(baseNow.plusHours(12))
                .isOverdue(true)
                .build();

        // 2. Phiếu selfDropOff (không sinh bản ghi return_request_shipments & return_request_settlements)
        ReturnRequest selfDropInspecting = ReturnRequest.builder()
                .returnCode("RT-3NF-SELF-02")
                .user(customer)
                .order(order)
                .reason("DEFECTIVE")
                .status(ReturnRequestStatus.INSPECTING)
                .receivedAt(baseNow.minusDays(1))
                .isOverdue(false)
                .build();

        // 3. Phiếu chờ khách phản hồi đã chạm mốc 30 ngày kèm 2 dòng log CSKH 1-N
        ReturnRequest dormantFeedback = ReturnRequest.builder()
                .returnCode("RT-3NF-DORMANT-03")
                .user(customer)
                .order(order)
                .reason("DEFECTIVE")
                .status(ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK)
                .receivedAt(baseNow.minusDays(35))
                .inspectedAt(baseNow.minusDays(34))
                .inspectionResultSentAt(baseNow.minusDays(34))
                .dormantReviewNotifiedAt(baseNow.minusDays(4))
                .isOverdue(false)
                .build();
        dormantFeedback.appendContactLogEntry(5L, "STAFF_CONTACT", "Gọi khách lần 1");
        dormantFeedback.appendContactLogEntry(5L, "STAFF_CONTACT", "Niêm phong kệ B2");

        // 4. Phiếu đã hoàn tiền (chưa xóa mềm) có mã giao dịch & ảnh chứng từ
        ReturnRequest refundedActive = ReturnRequest.builder()
                .returnCode("RT-3NF-REFUNDED-04")
                .user(customer)
                .order(order)
                .reason("WRONG_ITEM")
                .status(ReturnRequestStatus.REFUNDED)
                .refundedAt(baseNow.minusDays(1))
                .completedAt(baseNow.minusDays(1))
                .refundAmount(new BigDecimal("180000"))
                .refundTransactionCode("REFUND-20261130-RT3NF-ABC123")
                .refundProofImageUrl("https://cdn.example/proof-shared.jpg")
                .isOverdue(false)
                .build();

        // 5. Phiếu đã đóng đủ 5 năm và đã xóa mềm dùng để test retention cleanup & native SQL
        ReturnRequest refundedSoftDeleted = ReturnRequest.builder()
                .returnCode("RT-3NF-EXPIRED-05")
                .user(customer)
                .order(order)
                .reason("WRONG_ITEM")
                .status(ReturnRequestStatus.REFUNDED)
                .refundedAt(baseNow.minusYears(5).minusDays(1))
                .completedAt(baseNow.minusYears(5).minusDays(1))
                .refundAmount(new BigDecimal("120000"))
                .refundTransactionCode("REFUND-20211129-RT3NF-OLD999")
                .refundProofImageUrl("https://cdn.example/proof-shared.jpg")
                .deletedAt(baseNow.minusDays(10))
                .isOverdue(false)
                .build();

        returnRequestRepository.saveAllAndFlush(List.of(
                ghnWaiting, selfDropInspecting, dormantFeedback, refundedActive, refundedSoftDeleted
        ));
        entityManager.clear();

        // Kiểm tra phiếu selfDropOff không sinh bản ghi rỗng trong shipment/settlement và delegate vẫn an toàn
        ReturnRequest reloadedSelfDrop = returnRequestRepository.findByReturnCode("RT-3NF-SELF-02").orElseThrow();
        assertNull(reloadedSelfDrop.getShipment());
        assertNull(reloadedSelfDrop.getSettlement());
        assertNull(reloadedSelfDrop.getReturnTrackingCode());

        // Kiểm tra đọc lại 2 dòng nhật ký CSKH từ bảng return_request_contact_logs
        ReturnRequest reloadedDormant = returnRequestRepository.findByReturnCode("RT-3NF-DORMANT-03").orElseThrow();
        assertEquals(2, reloadedDormant.getContactLogs().size());
        assertEquals("Gọi khách lần 1\nNiêm phong kệ B2", reloadedDormant.getStaffContactLog());

        assertTrue(returnRequestRepository.findByReturnTrackingCodeForUpdate("GHN-REAL-123456").isPresent());
        assertEquals(1, returnRequestRepository.findActiveGhnReturnRequestsForSync(
                ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY, ShippingProvider.GHN).size());

        assertEquals(1, returnRequestRepository.searchForAdmin(
                null, "ORD-JPA", true, PageRequest.of(0, 10)).getTotalElements());

        assertTrue(returnRequestRepository.existsByRefundTransactionCodeAndIdNot(
                "REFUND-20261130-RT3NF-ABC123", ghnWaiting.getId()));
        assertFalse(returnRequestRepository.existsByRefundTransactionCodeAndIdNot(
                "REFUND-20261130-RT3NF-ABC123", refundedActive.getId()));

        assertEquals(1, returnRequestRepository.findPendingSlaCandidates(
                List.of(ReturnRequestStatus.PENDING_APPROVAL, ReturnRequestStatus.INSPECTING, ReturnRequestStatus.WAITING_REFUND)).size());

        assertEquals(1, returnRequestRepository.findHandoverReminderCandidates(
                ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY, baseNow, baseNow.plusDays(1)).size());

        assertEquals(1, returnRequestRepository.findCustomerNoResponseCandidates(
                ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK, ReturnRequestStatus.REJECTED).size());

        assertEquals(1, returnRequestRepository.findDormantReviewRequests(PageRequest.of(0, 10)).getTotalElements());
        assertEquals(1, returnRequestRepository.countActiveOverdueRequests(
                List.of(ReturnRequestStatus.REFUNDED, ReturnRequestStatus.REJECTED, ReturnRequestStatus.CANCELLED)));
        assertEquals(1, returnRequestRepository.countDormantReviewRequests());
        assertEquals(1, returnRequestRepository.findRefundedInRange(
                ReturnRequestStatus.REFUNDED, baseNow.minusDays(2), baseNow.plusDays(1)).size());

        // Kiểm tra native query kiểm tra ảnh chứng từ trong bảng return_request_settlements
        assertEquals(1, returnRequestRepository.countOtherRequestsUsingRefundProofUrl(
                "https://cdn.example/proof-shared.jpg", refundedActive.getId()));

        // Kiểm tra xóa cứng tuần tự 4 bảng con mới + phiếu cha (hết hạn 5 năm)
        ReturnRequest loadedExpired = returnRequestRepository
                .findByIdIncludingSoftDeleted(refundedSoftDeleted.getId())
                .orElseThrow();
        assertEquals(ReturnRequestStatus.REFUNDED, loadedExpired.getStatus());
        assertEquals(1, returnRequestRepository.findExpiredRetentionReturnIds(baseNow.minusYears(5)).size());

        returnRequestRepository.hardDeleteContactLogsByReturnRequestId(refundedSoftDeleted.getId());
        returnRequestRepository.hardDeleteShipmentByReturnRequestId(refundedSoftDeleted.getId());
        returnRequestRepository.hardDeleteSettlementByReturnRequestId(refundedSoftDeleted.getId());
        returnRequestRepository.hardDeleteSlaTrackingByReturnRequestId(refundedSoftDeleted.getId());
        assertEquals(1, returnRequestRepository.hardDeleteById(refundedSoftDeleted.getId()));
        assertTrue(returnRequestRepository.findByIdIncludingSoftDeleted(refundedSoftDeleted.getId()).isEmpty());
    }

    /**
     * Kiểm thử {@link ReturnRequestRepository#searchForAdmin} khi lọc theo {@code WAITING_CUSTOMER_FEEDBACK}
     * trả về cả phiếu đang ở trạng thái chờ phản hồi lẫn phiếu đã hoàn tiền một phần nhưng còn giữ hàng tại kho ({@code completedAt == null}).
     */
    @Test
    void searchForAdminWaitingCustomerFeedbackIncludesPartialRefundHoldingGoods() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 30, 14, 0);
        ReturnRequest waiting = ReturnRequest.builder()
                .returnCode("RT-FILTER-WAIT-01")
                .user(customer)
                .order(order)
                .reason("DEFECTIVE")
                .status(ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK)
                .isOverdue(false)
                .build();
        ReturnRequest partialHolding = ReturnRequest.builder()
                .returnCode("RT-FILTER-HOLD-02")
                .user(customer)
                .order(order)
                .reason("DEFECTIVE")
                .status(ReturnRequestStatus.REFUNDED)
                .receivedAt(now.minusDays(2))
                .inspectedAt(now.minusDays(1))
                .refundedAt(now)
                .completedAt(null)
                .refundAmount(new BigDecimal("90000"))
                .isOverdue(false)
                .build();
        ReturnRequest closedRefund = ReturnRequest.builder()
                .returnCode("RT-FILTER-CLOSED-03")
                .user(customer)
                .order(order)
                .reason("DEFECTIVE")
                .status(ReturnRequestStatus.REFUNDED)
                .refundedAt(now.minusDays(1))
                .completedAt(now)
                .refundAmount(new BigDecimal("180000"))
                .isOverdue(false)
                .build();

        returnRequestRepository.saveAllAndFlush(List.of(waiting, partialHolding, closedRefund));
        entityManager.clear();

        List<String> codes = returnRequestRepository.searchForAdmin(
                        ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK, null, null, PageRequest.of(0, 10))
                .getContent().stream().map(ReturnRequest::getReturnCode).toList();

        assertTrue(codes.contains("RT-FILTER-WAIT-01"));
        assertTrue(codes.contains("RT-FILTER-HOLD-02"));
        assertFalse(codes.contains("RT-FILTER-CLOSED-03"));
    }

    /**
     * Kiểm thử migration dữ liệu tự động {@link ReturnRequestConfig#migrateLegacyFlatColumnsToNormalizedTables(DataSource)}:
     * khi bảng {@code return_requests} cũ còn các cột phẳng ({@code request_type}, {@code resolved_at},
     * {@code return_tracking_code}, {@code refund_amount}, {@code is_overdue}, {@code staff_contact_log}),
     * runner tự chép dữ liệu sang 4 bảng 3NF mới rồi dọn sạch cột cũ về đúng 23 cột.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void legacyFlatColumnsAreMigratedToNormalizedTablesAndDroppedSafely() throws Exception {
        LocalDateTime legacyResolvedTime = LocalDateTime.of(2026, 10, 15, 16, 30);
        ReturnRequest saved = transactionTemplate.execute(status -> {
            ReturnRequest legacyPlaceholder = new ReturnRequest();
            legacyPlaceholder.setReturnCode("RT-LEGACY-3NF-01");
            legacyPlaceholder.setUser(customer);
            legacyPlaceholder.setOrder(order);
            legacyPlaceholder.setReason("CHANGE_OF_MIND");
            legacyPlaceholder.setStatus(ReturnRequestStatus.CANCELLED);
            legacyPlaceholder.setSlaTracking(null);
            return returnRequestRepository.saveAndFlush(legacyPlaceholder);
        });
        assertNotNull(saved);

        try {
            // Giả lập DB chưa từng chạy 3NF: xóa record slaTracking vừa tạo và thêm lại các cột phẳng cũ trên return_requests
            try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
                stmt.execute("DELETE FROM return_request_sla_trackings WHERE return_request_id = " + saved.getId());
                stmt.execute("ALTER TABLE return_requests ADD COLUMN request_type VARCHAR(30) NOT NULL DEFAULT 'RETURN'");
                stmt.execute("ALTER TABLE return_requests ADD COLUMN resolved_at TIMESTAMP NULL");
                stmt.execute("ALTER TABLE return_requests ADD COLUMN return_tracking_code VARCHAR(100) NULL");
                stmt.execute("ALTER TABLE return_requests ADD COLUMN refund_amount DECIMAL(15,2) NULL");
                stmt.execute("ALTER TABLE return_requests ADD COLUMN is_overdue BOOLEAN NOT NULL DEFAULT FALSE");
                stmt.execute("ALTER TABLE return_requests ADD COLUMN staff_contact_log VARCHAR(4000) NULL");
                stmt.execute("UPDATE return_requests SET "
                        + "resolved_at = TIMESTAMP '2026-10-15 16:30:00', "
                        + "return_tracking_code = 'GHN-LEGACY-999', "
                        + "refund_amount = 175000.00, "
                        + "is_overdue = TRUE, "
                        + "staff_contact_log = 'Dòng log 1\nDòng log 2' "
                        + "WHERE id = " + saved.getId());
            }

            ReturnRequestConfig.migrateLegacyFlatColumnsToNormalizedTables(dataSource);

            Set<String> columnsAfterCleanup = readTableColumns("return_requests");
            assertEquals(23, columnsAfterCleanup.size());
            assertFalse(columnsAfterCleanup.contains("request_type"));
            assertFalse(columnsAfterCleanup.contains("resolved_at"));
            assertFalse(columnsAfterCleanup.contains("return_tracking_code"));
            assertFalse(columnsAfterCleanup.contains("refund_amount"));
            assertFalse(columnsAfterCleanup.contains("is_overdue"));
            assertFalse(columnsAfterCleanup.contains("staff_contact_log"));

            ReturnRequest reloaded = returnRequestRepository.findByReturnCode("RT-LEGACY-3NF-01").orElseThrow();
            assertEquals(legacyResolvedTime, reloaded.getCompletedAt());
            assertEquals(legacyResolvedTime, reloaded.getResolvedAt());
            assertEquals("GHN-LEGACY-999", reloaded.getReturnTrackingCode());
            assertEquals(0, new BigDecimal("175000.00").compareTo(reloaded.getRefundAmount()));
            assertTrue(reloaded.getIsOverdue());
            assertEquals("Dòng log 1\nDòng log 2", reloaded.getStaffContactLog());
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                returnRequestRepository.hardDeleteContactLogsByReturnRequestId(saved.getId());
                returnRequestRepository.hardDeleteShipmentByReturnRequestId(saved.getId());
                returnRequestRepository.hardDeleteSettlementByReturnRequestId(saved.getId());
                returnRequestRepository.hardDeleteSlaTrackingByReturnRequestId(saved.getId());
                returnRequestRepository.hardDeleteById(saved.getId());
            });
        }
    }

    private Set<String> readTableColumns(String targetTableLower) throws Exception {
        Set<String> cols = new HashSet<>();
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            String tableName = targetTableLower;
            try (ResultSet tables = meta.getTables(conn.getCatalog(), null, "%", new String[]{"TABLE"})) {
                while (tables.next()) {
                    String candidate = tables.getString("TABLE_NAME");
                    if (targetTableLower.equalsIgnoreCase(candidate)) {
                        tableName = candidate;
                        break;
                    }
                }
            }
            try (ResultSet rs = meta.getColumns(conn.getCatalog(), null, tableName, "%")) {
                while (rs.next()) {
                    cols.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
                }
            }
        }
        return cols;
    }

    private void dropH2CheckConstraintsOnReturnRequests() throws Exception {
        try (Connection conn = dataSource.getConnection();
             Statement queryStmt = conn.createStatement();
             ResultSet rs = queryStmt.executeQuery(
                     "SELECT CONSTRAINT_NAME FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS "
                             + "WHERE UPPER(TABLE_NAME) = 'RETURN_REQUESTS' AND CONSTRAINT_TYPE = 'CHECK'")) {
            while (rs.next()) {
                String constraintName = rs.getString(1);
                try (Statement dropStmt = conn.createStatement()) {
                    dropStmt.execute("ALTER TABLE return_requests DROP CONSTRAINT IF EXISTS \"" + constraintName + "\"");
                }
            }
        }
    }
}
