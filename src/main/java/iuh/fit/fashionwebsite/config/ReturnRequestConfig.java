package iuh.fit.fashionwebsite.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Lớp cấu hình Spring cho module Trả hàng &amp; Hoàn tiền.
 * Cung cấp Bean đồng hồ dùng chung (múi giờ Việt Nam) và tác vụ tự động chuyển dữ liệu / dọn cột cũ
 * từ bảng phẳng {@code return_requests} sang 4 bảng chuẩn hóa 3NF khi khởi động ứng dụng.
 */
@Configuration
@Slf4j
public class ReturnRequestConfig {

    private static final List<String> SHIPMENT_COLUMNS = List.of(
            "return_shipping_provider", "return_tracking_code",
            "pickup_contact_name", "pickup_phone", "pickup_address", "pickup_province_name", "pickup_ward_name",
            "handover_deadline", "previous_handover_deadline", "extension_reason",
            "handed_over_at", "handover_note", "receive_note"
    );

    private static final List<String> SETTLEMENT_COLUMNS = List.of(
            "items_refund_amount", "return_shipping_fee", "ghn_shipping_fee", "refund_amount",
            "bank_name", "account_number", "account_holder_name",
            "refund_transaction_code", "refund_proof_image_url",
            "refund_eligible_at", "refunded_at", "refunded_by"
    );

    private static final List<String> SLA_COLUMNS = List.of(
            "is_overdue", "overdue_reason", "estimated_completion_at",
            "handover_reminder_sent_at", "inspection_result_sent_at",
            "feedback_reminder_sent_at", "dormant_review_notified_at"
    );

    private static final List<String> ALL_LEGACY_DROPPABLE_COLUMNS = List.of(
            "resolved_at", "request_type",
            "return_shipping_provider", "return_tracking_code",
            "pickup_contact_name", "pickup_phone", "pickup_address", "pickup_province_name", "pickup_ward_name",
            "handover_deadline", "previous_handover_deadline", "extension_reason",
            "handed_over_at", "handover_note", "receive_note",
            "items_refund_amount", "return_shipping_fee", "ghn_shipping_fee", "refund_amount",
            "bank_name", "account_number", "account_holder_name",
            "refund_transaction_code", "refund_proof_image_url",
            "refund_eligible_at", "refunded_at", "refunded_by",
            "is_overdue", "overdue_reason", "estimated_completion_at",
            "handover_reminder_sent_at", "inspection_result_sent_at",
            "feedback_reminder_sent_at", "dormant_review_notified_at",
            "staff_contact_log"
    );

    /**
     * Chức năng: Khởi tạo Bean {@link Clock} cố định theo múi giờ Việt Nam (Asia/Ho_Chi_Minh).
     * Đầu vào: Không có tham số.
     *
     * @return Đầu ra: Đối tượng {@link Clock} hệ thống sử dụng múi giờ UTC+7 (Việt Nam).
     */
    @Bean
    public Clock returnRequestClock() {
        // Ép múi giờ Việt Nam (UTC+7) để tính hạn 7 ngày trả hàng, hạn bàn giao và SLA 2 ngày làm việc chính xác,
        // tránh sai lệch khi server triển khai ở múi giờ UTC.
        return Clock.system(ZoneId.of("Asia/Ho_Chi_Minh"));
    }

    /**
     * Chức năng: Khởi tạo {@link ApplicationRunner} tự động di chuyển dữ liệu từ các cột phẳng cũ của {@code return_requests}
     * sang 4 bảng 3NF mới và xóa sạch các cột cũ dư thừa khi khởi động với {@code ddl-auto=update}.
     *
     * @param dataSource Nguồn kết nối CSDL hiện hành của ứng dụng.
     * @return {@link ApplicationRunner} thực thi chuyển dữ liệu và dọn schema legacy an toàn.
     */
    @Bean
    public ApplicationRunner returnRequestLegacySchemaCleanupRunner(ObjectProvider<DataSource> dataSourceProvider) {
        return args -> {
            DataSource dataSource = dataSourceProvider.getIfAvailable();
            if (dataSource != null) {
                migrateLegacyFlatColumnsToNormalizedTables(dataSource);
            }
        };
    }

    /**
     * Chức năng: Giữ hàm tương thích ngược, ủy quyền tới {@link #migrateLegacyFlatColumnsToNormalizedTables(DataSource)}.
     *
     * @param dataSource Nguồn kết nối JDBC cần kiểm tra và dọn schema.
     * @throws SQLException Nếu có lỗi truy vấn metadata hoặc thực thi DDL trên CSDL.
     */
    public static void dropLegacyRedundantColumnsIfPresent(DataSource dataSource) throws SQLException {
        migrateLegacyFlatColumnsToNormalizedTables(dataSource);
    }

    /**
     * Chức năng: Di chuyển toàn bộ dữ liệu cũ từ bảng phẳng {@code return_requests} (nếu vẫn còn cột legacy)
     * sang 4 bảng 3NF mới ({@code return_request_shipments}, {@code return_request_settlements},
     * {@code return_request_sla_trackings}, {@code return_request_contact_logs}), đồng bộ {@code resolved_at -> completed_at},
     * xóa index cũ {@code idx_return_requests_return_tracking_code} và xóa các cột đã tách khỏi {@code return_requests}.
     *
     * @param dataSource Nguồn kết nối JDBC cần kiểm tra và nâng cấp schema.
     * @throws SQLException Nếu có lỗi truy vấn metadata hoặc thực thi SQL/DDL.
     */
    public static void migrateLegacyFlatColumnsToNormalizedTables(DataSource dataSource) throws SQLException {
        if (dataSource == null) {
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            String catalog = connection.getCatalog();
            String returnRequestsTable = findTableName(metaData, catalog, "return_requests");
            if (returnRequestsTable == null) {
                return;
            }

            Set<String> rrColumns = findTableColumnsLowerCase(metaData, catalog, returnRequestsTable);

            // 1. Bảo toàn resolved_at -> completed_at trước khi xóa cột resolved_at.
            if (rrColumns.contains("resolved_at")) {
                try (Statement stmt = connection.createStatement()) {
                    int copied = stmt.executeUpdate(
                            "UPDATE return_requests SET completed_at = resolved_at "
                                    + "WHERE completed_at IS NULL AND resolved_at IS NOT NULL");
                    if (copied > 0) {
                        log.info("Đã đồng bộ {} bản ghi resolved_at -> completed_at trên return_requests.", copied);
                    }
                }
            }

            // 2. Di chuyển dữ liệu sang return_request_shipments nếu bảng mới đã được Hibernate tạo và bảng cũ còn cột shipment.
            String shipmentsTable = findTableName(metaData, catalog, "return_request_shipments");
            if (shipmentsTable != null) {
                migrateGroupToChildOneToOne(connection, rrColumns, SHIPMENT_COLUMNS, "return_request_shipments", true);
            }

            // 3. Di chuyển dữ liệu sang return_request_settlements nếu có ít nhất 1 cột tài chính khác null.
            String settlementsTable = findTableName(metaData, catalog, "return_request_settlements");
            if (settlementsTable != null) {
                migrateGroupToChildOneToOne(connection, rrColumns, SETTLEMENT_COLUMNS, "return_request_settlements", true);
            }

            // 4. Di chuyển dữ liệu sang return_request_sla_trackings cho mọi phiếu chưa có bản ghi SLA.
            String slaTable = findTableName(metaData, catalog, "return_request_sla_trackings");
            if (slaTable != null) {
                migrateGroupToChildOneToOne(connection, rrColumns, SLA_COLUMNS, "return_request_sla_trackings", false);
            }

            // 5. Tách chuỗi staff_contact_log nhiều dòng sang các bản ghi 1-N trong return_request_contact_logs.
            String logsTable = findTableName(metaData, catalog, "return_request_contact_logs");
            if (logsTable != null && rrColumns.contains("staff_contact_log")) {
                migrateStaffContactLogs(connection);
            }

            // 6. Gỡ index cũ gắn trực tiếp trên return_requests.return_tracking_code trước khi drop cột.
            dropLegacyTrackingIndexIfPresent(connection, metaData, catalog, returnRequestsTable);

            // 7. Xóa sạch các cột legacy đã tách để đưa return_requests về đúng 23 cột chuẩn 3NF.
            int droppedCount = 0;
            for (String col : ALL_LEGACY_DROPPABLE_COLUMNS) {
                if (rrColumns.contains(col)) {
                    try (Statement stmt = connection.createStatement()) {
                        stmt.execute("ALTER TABLE return_requests DROP COLUMN " + col);
                        droppedCount++;
                    }
                }
            }
            if (droppedCount > 0) {
                log.info("Đã dọn {} cột legacy trên bảng return_requests sau khi chuyển sang mô hình 3NF.", droppedCount);
            }
        }
    }

    /**
     * Chức năng: Sao chép dữ liệu các cột còn tồn tại của một nhóm 1–1 từ {@code return_requests}
     * sang bảng con tương ứng (chỉ chèn khi chưa có dòng tương ứng trong bảng con).
     *
     * @param connection     Kết nối JDBC đang mở.
     * @param rrColumns      Tập cột hiện có trên {@code return_requests}.
     * @param groupColumns   Danh sách cột thuộc nhóm cần sao chép.
     * @param targetTable    Tên bảng con đích.
     * @param onlyIfNonNull  Nếu {@code true}, chỉ chèn khi có ít nhất 1 cột trong nhóm khác {@code NULL}.
     * @throws SQLException Nếu câu lệnh SQL gặp lỗi.
     */
    private static void migrateGroupToChildOneToOne(
            Connection connection,
            Set<String> rrColumns,
            List<String> groupColumns,
            String targetTable,
            boolean onlyIfNonNull) throws SQLException {
        List<String> presentCols = groupColumns.stream()
                .filter(rrColumns::contains)
                .toList();
        if (presentCols.isEmpty()) {
            return;
        }
        String insertCols = "return_request_id, " + String.join(", ", presentCols) + ", created_at, updated_at";
        String selectCols = "r.id, " + presentCols.stream()
                .map(c -> "is_overdue".equals(c) ? "COALESCE(r.is_overdue, false)" : "r." + c)
                .collect(Collectors.joining(", "))
                + ", r.created_at, r.updated_at";
        String nonNullFilter = onlyIfNonNull
                ? " AND (" + presentCols.stream().map(c -> "r." + c + " IS NOT NULL").collect(Collectors.joining(" OR ")) + ")"
                : "";
        String sql = "INSERT INTO " + targetTable + " (" + insertCols + ") "
                + "SELECT " + selectCols + " FROM return_requests r "
                + "WHERE NOT EXISTS (SELECT 1 FROM " + targetTable + " c WHERE c.return_request_id = r.id)"
                + nonNullFilter;

        try (Statement stmt = connection.createStatement()) {
            int inserted = stmt.executeUpdate(sql);
            if (inserted > 0) {
                log.info("Đã di chuyển {} bản ghi sang bảng {}.", inserted, targetTable);
            }
        }
    }

    /**
     * Chức năng: Tách chuỗi nhật ký {@code staff_contact_log} nhiều dòng trên {@code return_requests}
     * thành từng bản ghi riêng trong {@code return_request_contact_logs}.
     *
     * @param connection Kết nối JDBC đang mở.
     * @throws SQLException Nếu truy vấn hoặc chèn dữ liệu gặp lỗi.
     */
    private static void migrateStaffContactLogs(Connection connection) throws SQLException {
        String selectSql = "SELECT r.id, r.staff_contact_log, r.created_at, r.updated_at FROM return_requests r "
                + "WHERE r.staff_contact_log IS NOT NULL "
                + "AND NOT EXISTS (SELECT 1 FROM return_request_contact_logs l WHERE l.return_request_id = r.id)";
        String insertSql = "INSERT INTO return_request_contact_logs "
                + "(return_request_id, staff_id, action_type, content, created_at, updated_at) "
                + "VALUES (?, NULL, 'LEGACY_MIGRATED', ?, ?, ?)";

        Timestamp fallbackNow = Timestamp.valueOf(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
        int totalRows = 0;
        try (Statement selectStmt = connection.createStatement();
             ResultSet rs = selectStmt.executeQuery(selectSql);
             PreparedStatement insertPs = connection.prepareStatement(insertSql)) {
            while (rs.next()) {
                long returnRequestId = rs.getLong(1);
                String rawLog = rs.getString(2);
                Timestamp createdAt = rs.getTimestamp(3) != null ? rs.getTimestamp(3) : fallbackNow;
                Timestamp updatedAt = rs.getTimestamp(4) != null ? rs.getTimestamp(4) : createdAt;
                if (rawLog == null || rawLog.isBlank()) {
                    continue;
                }
                for (String rawLine : rawLog.split("\\r?\\n")) {
                    String line = rawLine.trim();
                    if (line.isEmpty()) {
                        continue;
                    }
                    String boundedContent = line.length() > 1000 ? line.substring(0, 1000) : line;
                    insertPs.setLong(1, returnRequestId);
                    insertPs.setString(2, boundedContent);
                    insertPs.setTimestamp(3, createdAt);
                    insertPs.setTimestamp(4, updatedAt);
                    insertPs.addBatch();
                    totalRows++;
                }
            }
            if (totalRows > 0) {
                insertPs.executeBatch();
                log.info("Đã tách {} dòng staff_contact_log sang bảng return_request_contact_logs.", totalRows);
            }
        }
    }

    /**
     * Chức năng: Xóa index {@code idx_return_requests_return_tracking_code} trên bảng {@code return_requests}
     * nếu vẫn còn tồn tại trước khi drop cột {@code return_tracking_code}.
     */
    private static void dropLegacyTrackingIndexIfPresent(
            Connection connection,
            DatabaseMetaData metaData,
            String catalog,
            String returnRequestsTable) throws SQLException {
        boolean hasLegacyIndex = false;
        try (ResultSet idxs = metaData.getIndexInfo(catalog, null, returnRequestsTable, false, false)) {
            while (idxs.next()) {
                String indexName = idxs.getString("INDEX_NAME");
                if ("idx_return_requests_return_tracking_code".equalsIgnoreCase(indexName)) {
                    hasLegacyIndex = true;
                    break;
                }
            }
        }
        if (!hasLegacyIndex) {
            return;
        }
        String product = metaData.getDatabaseProductName();
        boolean isH2 = product != null && product.toLowerCase(Locale.ROOT).contains("h2");
        try (Statement stmt = connection.createStatement()) {
            if (isH2) {
                stmt.execute("DROP INDEX IF EXISTS idx_return_requests_return_tracking_code");
            } else {
                stmt.execute("DROP INDEX idx_return_requests_return_tracking_code ON return_requests");
            }
        }
    }

    /**
     * Chức năng: Tìm tên bảng thực tế theo đúng định dạng hoa/thường của hệ quản trị CSDL (MariaDB/H2).
     *
     * @param metaData    Metadata kết nối JDBC.
     * @param catalog     Tên database/catalog hiện tại.
     * @param targetLower Tên bảng cần tìm (không phân biệt hoa thường).
     * @return Tên bảng thực tế trong metadata hoặc {@code null} nếu bảng chưa tồn tại.
     * @throws SQLException Nếu truy vấn metadata gặp lỗi.
     */
    private static String findTableName(DatabaseMetaData metaData, String catalog, String targetLower)
            throws SQLException {
        try (ResultSet tables = metaData.getTables(catalog, null, "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                String tableName = tables.getString("TABLE_NAME");
                if (targetLower.equalsIgnoreCase(tableName)) {
                    return tableName;
                }
            }
        }
        return null;
    }

    /**
     * Chức năng: Lấy tập tên cột (viết thường) hiện có của một bảng từ JDBC metadata.
     *
     * @param metaData  Metadata kết nối JDBC.
     * @param catalog   Tên database/catalog hiện tại.
     * @param tableName Tên bảng thực tế tìm được trong metadata.
     * @return Tập hợp tên cột đã chuẩn hóa chữ thường.
     * @throws SQLException Nếu truy vấn metadata gặp lỗi.
     */
    private static Set<String> findTableColumnsLowerCase(DatabaseMetaData metaData, String catalog, String tableName)
            throws SQLException {
        Set<String> columns = new HashSet<>();
        try (ResultSet rs = metaData.getColumns(catalog, null, tableName, "%")) {
            while (rs.next()) {
                String columnName = rs.getString("COLUMN_NAME");
                if (columnName != null) {
                    columns.add(columnName.toLowerCase(Locale.ROOT));
                }
            }
        }
        return columns;
    }
}
