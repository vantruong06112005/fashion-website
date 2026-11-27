package iuh.fit.fashionwebsite.repository;

import iuh.fit.fashionwebsite.entity.ReturnRequestItem;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Repository thao tác dữ liệu bảng chi tiết sản phẩm xin trả (return_request_items).
 */
@Repository
public interface ReturnRequestItemRepository extends JpaRepository<ReturnRequestItem, Long> {

    /**
     * Chức năng: Tìm dòng sản phẩm trả đầu tiên khớp theo mã phiếu trả và mã dòng hàng gốc.
     *
     * @param returnRequestId Mã phiếu trả hàng.
     * @param orderItemId     Mã dòng sản phẩm trong đơn hàng gốc.
     * @return {@link Optional}&lt;{@link ReturnRequestItem}&gt; nếu tìm thấy.
     */
    Optional<ReturnRequestItem> findFirstByReturnRequestIdAndOrderItemId(Long returnRequestId, Long orderItemId);

    /**
     * Chức năng: Lấy toàn bộ các dòng sản phẩm đã từng xin trả liên quan đến một dòng hàng đã mua.
     *
     * @param orderItemId Mã dòng sản phẩm trong đơn hàng gốc.
     * @return Danh sách {@link ReturnRequestItem} liên quan.
     */
    // Lấy các dòng yêu cầu trả liên quan đến một dòng hàng đã mua.
    List<ReturnRequestItem> findByOrderItemId(Long orderItemId);

    /**
     * Chức năng: Lấy danh sách toàn bộ sản phẩm xin trả thuộc một phiếu trả hàng cụ thể.
     *
     * @param returnRequestId Mã phiếu trả hàng.
     * @return Danh sách {@link ReturnRequestItem} của phiếu đó.
     */
    // Lấy các sản phẩm trong một phiếu trả hàng.
    List<ReturnRequestItem> findByReturnRequestId(Long returnRequestId);

    /**
     * Chức năng: Đọc danh sách lịch sử trả hàng của một dòng hàng mua kèm khóa ghi bi quan (PESSIMISTIC_WRITE).
     * Tại sao cần khóa: Khi khách gửi 2 request tạo phiếu trả cùng lúc cho cùng 1 sản phẩm, khóa giúp luồng sau đọc đúng số lượng đã giữ chỗ của luồng trước, chống trả vượt số lượng mua.
     *
     * @param orderItemId Mã dòng sản phẩm trong đơn hàng gốc.
     * @return Danh sách {@link ReturnRequestItem} đã nạp sẵn thông tin phiếu trả cha (`join fetch`).
     */
    // Đọc bản ghi hiện tại sau khi khóa đơn, tránh dùng dữ liệu cũ khi có yêu cầu đồng thời.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ReturnRequestItem i join fetch i.returnRequest where i.orderItem.id = :orderItemId")
    List<ReturnRequestItem> findForReturnValidation(@Param("orderItemId") Long orderItemId);

    /**
     * Đọc toàn bộ các dòng đã xin trả của một đơn hàng (không khóa) để tính số lượng còn lại hiển thị trên chi tiết đơn.
     */
    @Query("select i from ReturnRequestItem i join fetch i.returnRequest where i.orderItem.order.id = :orderId")
    List<ReturnRequestItem> findAllByOrderIdWithReturnRequest(@Param("orderId") Long orderId);

    /**
     * Chức năng (Nhánh 4 - Mục 5 Phần V): Xóa vật lý toàn bộ dòng sản phẩm con thuộc một phiếu trả hàng đã đủ 5 năm
     * trước khi xóa vật lý bản ghi phiếu cha.
     *
     * @param returnRequestId Đầu vào: Mã ID phiếu trả hàng cần dọn sạch các dòng {@code return_request_items}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "DELETE FROM return_request_items WHERE return_request_id = :returnRequestId", nativeQuery = true)
    void hardDeleteByReturnRequestId(@Param("returnRequestId") Long returnRequestId);

    /**
     * Chức năng (Thống kê sản phẩm &amp; tồn kho): Lấy toàn bộ dòng sản phẩm trả thuộc các phiếu không bị hủy
     * tạo trong khoảng {@code [start, endExclusive)}, nạp sẵn thông tin phiếu cha, dòng đơn gốc, biến thể và sản phẩm.
     * Dùng {@code left join fetch} tới {@code product} để tránh mất dòng nếu sản phẩm cha đã bị xóa mềm.
     *
     * @param start           Đầu vào: Mốc thời gian bắt đầu kỳ thống kê (bao gồm).
     * @param endExclusive    Đầu vào: Mốc thời gian kết thúc kỳ thống kê (loại trừ).
     * @param cancelledStatus Đầu vào: Trạng thái hủy ({@link ReturnRequestStatus#CANCELLED}) cần loại trừ.
     * @return Đầu ra: Danh sách {@link ReturnRequestItem} phục vụ xếp hạng biến thể và tính thu hồi tồn kho.
     */
    @Query("""
            select i from ReturnRequestItem i
            join fetch i.returnRequest r
            join fetch i.orderItem oi
            left join fetch i.oldVariant ov
            left join fetch oi.productVariant pv
            left join fetch ov.product
            left join fetch pv.product
            where r.createdAt >= :start
              and r.createdAt < :endExclusive
              and r.status <> :cancelledStatus
            """)
    List<ReturnRequestItem> findItemsForProductStatistics(
            @Param("start") LocalDateTime start,
            @Param("endExclusive") LocalDateTime endExclusive,
            @Param("cancelledStatus") ReturnRequestStatus cancelledStatus
    );

    /**
     * Chức năng (Thống kê sản phẩm): Tính tổng số lượng đã giao thành công trong kỳ cho từng biến thể sản phẩm
     * (bao gồm cả đơn đã hoàn toàn bộ {@code RETURNED}) để làm mẫu số tính tỷ lệ trả hàng của riêng từng size/màu.
     *
     * @param variantIds        Đầu vào: Danh sách ID biến thể xuất hiện trong top trả hàng.
     * @param deliveredStatuses Đầu vào: Danh sách trạng thái đơn đã giao ({@code DELIVERED}, {@code RETURNED}).
     * @param start             Đầu vào: Mốc thời gian bắt đầu kỳ thống kê (bao gồm).
     * @param endExclusive      Đầu vào: Mốc thời gian kết thúc kỳ thống kê (loại trừ).
     * @return Đầu ra: Danh sách cặp {@code [variantId, totalDeliveredUnits]}.
     */
    @Query("""
            select oi.productVariant.id, coalesce(sum(oi.quantity), 0)
            from OrderItem oi
            join oi.order o
            where oi.productVariant.id in :variantIds
              and o.orderStatus in :deliveredStatuses
              and o.deliveredAt >= :start
              and o.deliveredAt < :endExclusive
            group by oi.productVariant.id
            """)
    List<Object[]> sumDeliveredUnitsByVariantIdsInRange(
            @Param("variantIds") List<Long> variantIds,
            @Param("deliveredStatuses") List<OrderStatus> deliveredStatuses,
            @Param("start") LocalDateTime start,
            @Param("endExclusive") LocalDateTime endExclusive
    );
}
