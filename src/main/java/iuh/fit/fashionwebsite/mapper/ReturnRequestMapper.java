package iuh.fit.fashionwebsite.mapper;

import iuh.fit.fashionwebsite.dto.request.ReturnRequestCreationRequest;
import iuh.fit.fashionwebsite.dto.request.ReturnRequestItemRequest;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestImageResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestItemResponse;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestResponse;
import iuh.fit.fashionwebsite.entity.ReturnRequest;
import iuh.fit.fashionwebsite.entity.ReturnRequestImage;
import iuh.fit.fashionwebsite.entity.ReturnRequestItem;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import org.mapstruct.Builder;
import org.mapstruct.IterableMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.NullValueMappingStrategy;
import org.mapstruct.ReportingPolicy;

import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Mapper chuyển đổi dữ liệu qua lại giữa Entity và DTO của module Trả hàng & Hoàn tiền (MapStruct).
 * Sử dụng ReportingPolicy.ERROR để ép kiểm tra chặt chẽ mọi trường, tránh ánh xạ sót hoặc sai lệch dữ liệu.
 */
@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ReturnRequestMapper {

    /**
     * Chức năng: Chuyển đổi DTO tạo yêu cầu từ khách hàng sang Entity {@link ReturnRequest}.
     * Các trường hệ thống (mã phiếu, user, order, trạng thái khởi tạo, mốc SLA) được khóa cố định hoặc bỏ qua để Service xử lý gán chuẩn xác.
     *
     * @param request DTO chứa dữ liệu tạo yêu cầu trả hàng từ phía client.
     * @return Đối tượng Entity {@link ReturnRequest} ở trạng thái mặc định PENDING_APPROVAL.
     */
    // Service phải lấy và kiểm tra các entity liên quan, gán quan hệ hai chiều và mã phiếu trước khi lưu.
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "returnCode", ignore = true)
    @Mapping(target = "user", ignore = true)
    @Mapping(target = "order", ignore = true)
    // Ép cứng requestType = RETURN và status = PENDING_APPROVAL ngay khi tạo để khách không thể giả mạo đổi hàng hoặc bỏ qua bước duyệt.
    @Mapping(target = "requestType", constant = "RETURN")
    @Mapping(target = "status", constant = "PENDING_APPROVAL")
    @Mapping(target = "approvedAt", ignore = true)
    @Mapping(target = "handoverDeadline", ignore = true)
    @Mapping(target = "previousHandoverDeadline", ignore = true)
    @Mapping(target = "extensionReason", ignore = true)
    @Mapping(target = "handedOverAt", ignore = true)
    @Mapping(target = "handoverNote", ignore = true)
    @Mapping(target = "handedOverToShipperAt", ignore = true)
    @Mapping(target = "handoverReminderSentAt", ignore = true)
    @Mapping(target = "receivedAt", ignore = true)
    @Mapping(target = "receiveNote", ignore = true)
    @Mapping(target = "inspectedAt", ignore = true)
    @Mapping(target = "inspectionResultSentAt", ignore = true)
    @Mapping(target = "customerRespondedAt", ignore = true)
    @Mapping(target = "feedbackReminderSentAt", ignore = true)
    @Mapping(target = "dormantReviewNotifiedAt", ignore = true)
    @Mapping(target = "staffContactLog", ignore = true)
    @Mapping(target = "refundEligibleAt", ignore = true)
    @Mapping(target = "refundedAt", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "completedAt", ignore = true)
    @Mapping(target = "isOverdue", constant = "false")
    @Mapping(target = "overdueReason", ignore = true)
    @Mapping(target = "estimatedCompletionAt", ignore = true)
    @Mapping(target = "itemsRefundAmount", ignore = true)
    @Mapping(target = "returnShippingProvider", ignore = true)
    @Mapping(target = "returnTrackingCode", ignore = true)
    @Mapping(target = "pickupContactName", ignore = true)
    @Mapping(target = "pickupPhone", ignore = true)
    @Mapping(target = "pickupAddress", ignore = true)
    @Mapping(target = "pickupProvinceName", ignore = true)
    @Mapping(target = "pickupWardName", ignore = true)
    @Mapping(target = "returnShippingFee", ignore = true)
    @Mapping(target = "ghnShippingFee", ignore = true)
    @Mapping(target = "refundAmount", ignore = true)
    @Mapping(target = "bankAccountNumber", ignore = true)
    @Mapping(target = "bankAccountHolder", ignore = true)
    @Mapping(target = "refundTransactionCode", ignore = true)
    @Mapping(target = "refundProofImageUrl", ignore = true)
    @Mapping(target = "rejectionReason", ignore = true)
    @Mapping(target = "customerConfirmedPlan", constant = "false")
    @Mapping(target = "proposedChangeOfMind", constant = "false")
    @Mapping(target = "customerNote", ignore = true)
    @Mapping(target = "restockedAt", ignore = true)
    @Mapping(target = "approvedBy", ignore = true)
    @Mapping(target = "inspectedBy", ignore = true)
    @Mapping(target = "refundedBy", ignore = true)
    @Mapping(target = "restockedBy", ignore = true)
    @Mapping(target = "deletedAt", ignore = true)
    // Bỏ qua 4 thực thể con 3NF để MapStruct ánh xạ trực tiếp qua các setter phẳng tương thích ngược của ReturnRequest.
    @Mapping(target = "shipment", ignore = true)
    @Mapping(target = "settlement", ignore = true)
    @Mapping(target = "slaTracking", ignore = true)
    @Mapping(target = "contactLogs", ignore = true)
    @Mapping(target = "images", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    ReturnRequest toReturnRequest(ReturnRequestCreationRequest request);

    /**
     * Chức năng: Chuyển đổi DTO của một dòng sản phẩm xin trả sang Entity {@link ReturnRequestItem}.
     *
     * @param request DTO chứa orderItemId và số lượng xin trả.
     * @return Entity {@link ReturnRequestItem} với số lượng đã nhập kho mặc định bằng 0.
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "returnRequest", ignore = true)
    @Mapping(target = "orderItem", ignore = true)
    @Mapping(target = "oldVariant", ignore = true)
    @Mapping(target = "acceptedQuantity", ignore = true)
    @Mapping(target = "restockedQuantity", constant = "0")
    @Mapping(target = "isRestocked", constant = "false")
    @Mapping(target = "inspectionNote", ignore = true)
    @Mapping(target = "itemRefundAmount", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    ReturnRequestItem toReturnRequestItem(ReturnRequestItemRequest request);

    /**
     * Chức năng: Chuyển đổi danh sách DTO sản phẩm xin trả sang danh sách Entity {@link ReturnRequestItem}.
     *
     * @param requests Danh sách DTO sản phẩm cần trả (trả về danh sách rỗng nếu null).
     * @return Danh sách Entity {@link ReturnRequestItem}.
     */
    @IterableMapping(nullValueMappingStrategy = NullValueMappingStrategy.RETURN_DEFAULT)
    List<ReturnRequestItem> toReturnRequestItems(List<ReturnRequestItemRequest> requests);

    /**
     * Chức năng: Tạo Entity {@link ReturnRequestImage} từ một đường dẫn URL ảnh đã tải lên Cloudinary.
     *
     * @param imageUrl Đường dẫn URL ảnh hợp lệ trên Cloudinary.
     * @return Entity {@link ReturnRequestImage}.
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "returnRequest", ignore = true)
    @Mapping(target = "imageUrl", source = "imageUrl")
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    ReturnRequestImage toReturnRequestImage(String imageUrl);

    /**
     * Chức năng: Chuyển đổi danh sách URL ảnh sang danh sách Entity {@link ReturnRequestImage}.
     *
     * @param imageUrls Danh sách URL ảnh Cloudinary.
     * @return Danh sách Entity {@link ReturnRequestImage} (trả về danh sách rỗng nếu null).
     */
    @IterableMapping(nullValueMappingStrategy = NullValueMappingStrategy.RETURN_DEFAULT)
    List<ReturnRequestImage> toReturnRequestImages(List<String> imageUrls);

    /**
     * Chức năng: Chuyển đổi Entity {@link ReturnRequest} sang DTO trả về cho Client.
     *
     * @param returnRequest Entity phiếu trả hàng đã lưu hoặc đọc từ CSDL.
     * @return DTO {@link ReturnRequestResponse} chứa đầy đủ trạng thái, tiền hoàn, ngân hàng, ảnh và danh sách món hàng.
     */
    @Mapping(target = "userId", source = "user.id")
    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "orderCode", source = "order.orderCode")
    @Mapping(target = "selfDropOff", expression = "java(resolveSelfDropOff(returnRequest))")
    @Mapping(target = "rejectionReason", expression = "java(resolveRejectionReason(returnRequest))")
    @Mapping(target = "generalInspectionNote", expression = "java(resolveGeneralInspectionNote(returnRequest))")
    @Mapping(target = "refundVietQrUrl", expression = "java(buildRefundVietQrUrl(returnRequest))")
    @Mapping(target = "holdingRejectedItems", expression = "java(resolveHoldingRejectedItems(returnRequest))")
    @Mapping(target = "followUpStatus", expression = "java(resolveFollowUpStatus(returnRequest))")
    @Mapping(target = "followUpStatusDisplayName", expression = "java(resolveFollowUpStatusDisplayName(returnRequest))")
    ReturnRequestResponse toReturnRequestResponse(ReturnRequest returnRequest);

    /**
     * Xác định phiếu thuộc diện tự mang hàng đến cửa hàng ({@code true}) khi cả 5 trường địa chỉ/liên hệ lấy hàng đều trống.
     */
    default Boolean resolveSelfDropOff(ReturnRequest returnRequest) {
        if (returnRequest == null) {
            return false;
        }
        return isBlank(returnRequest.getPickupAddress())
                && isBlank(returnRequest.getPickupProvinceName())
                && isBlank(returnRequest.getPickupWardName())
                && isBlank(returnRequest.getPickupContactName())
                && isBlank(returnRequest.getPickupPhone());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Chỉ trả {@code rejectionReason} khi phiếu thực sự ở trạng thái {@code REJECTED}.
     */
    default String resolveRejectionReason(ReturnRequest returnRequest) {
        if (returnRequest == null || returnRequest.getStatus() != ReturnRequestStatus.REJECTED) {
            return null;
        }
        return returnRequest.getRejectionReason();
    }

    /**
     * Tách riêng ghi chú kiểm tra / phản hồi từ shop cho các trạng thái không bị từ chối.
     */
    default String resolveGeneralInspectionNote(ReturnRequest returnRequest) {
        if (returnRequest == null || returnRequest.getStatus() == ReturnRequestStatus.REJECTED) {
            return null;
        }
        return returnRequest.getRejectionReason();
    }

    /**
     * Xác định phiếu đang còn giữ hàng không đạt chuẩn tại kho (đã hoàn tiền phần hợp lệ hoặc đã từ chối sau khi nhận hàng về kho nhưng chưa đóng hoàn tất).
     */
    default Boolean resolveHoldingRejectedItems(ReturnRequest returnRequest) {
        if (returnRequest == null || returnRequest.getCompletedAt() != null) {
            return false;
        }
        return returnRequest.getStatus() == ReturnRequestStatus.REFUNDED
                || (returnRequest.getStatus() == ReturnRequestStatus.REJECTED && returnRequest.getReceivedAt() != null);
    }

    /**
     * Trả về trạng thái theo dõi song song {@code WAITING_CUSTOMER_FEEDBACK} khi phiếu đang chờ khách phản hồi hoặc đang giữ hàng bị từ chối chưa đóng hồ sơ.
     */
    default ReturnRequestStatus resolveFollowUpStatus(ReturnRequest returnRequest) {
        if (returnRequest == null) {
            return null;
        }
        if (returnRequest.getStatus() == ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK
                || Boolean.TRUE.equals(resolveHoldingRejectedItems(returnRequest))) {
            return ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK;
        }
        return null;
    }

    /**
     * Trả về tên hiển thị tiếng Việt của {@code followUpStatus} nếu phiếu đang có đầu việc theo dõi phản hồi khách hàng.
     */
    default String resolveFollowUpStatusDisplayName(ReturnRequest returnRequest) {
        ReturnRequestStatus followUpStatus = resolveFollowUpStatus(returnRequest);
        return followUpStatus == null ? null : followUpStatus.getDisplayName();
    }

    /**
     * Chức năng: Tự động sinh đường dẫn ảnh VietQR khi phiếu đang ở trạng thái chờ hoàn tiền ({@code WAITING_REFUND}),
     * có số tiền hoàn dương và đã đủ 3 thông tin tài khoản ngân hàng, giúp kế toán quét chuyển khoản nhanh không nhập nhầm.
     *
     * @param returnRequest Entity {@link ReturnRequest} cần dựng mã VietQR.
     * @return URL ảnh VietQR chuẩn công khai, hoặc {@code null} nếu chưa đủ điều kiện hoặc tên ngân hàng chưa có trong bảng mã BIN.
     */
    default String buildRefundVietQrUrl(ReturnRequest returnRequest) {
        if (returnRequest == null
                || returnRequest.getStatus() != ReturnRequestStatus.WAITING_REFUND
                || returnRequest.getRefundAmount() == null
                || returnRequest.getRefundAmount().signum() <= 0
                || returnRequest.getBankName() == null || returnRequest.getBankName().isBlank()
                || returnRequest.getAccountNumber() == null || returnRequest.getAccountNumber().isBlank()
                || returnRequest.getAccountHolderName() == null || returnRequest.getAccountHolderName().isBlank()) {
            return null;
        }
        String bankBin = resolveVietQrBankBin(returnRequest.getBankName());
        if (bankBin == null) {
            return null;
        }
        long amountVnd = returnRequest.getRefundAmount().setScale(0, RoundingMode.HALF_UP).longValue();
        if (amountVnd <= 0) {
            return null;
        }
        String accountNo = returnRequest.getAccountNumber().trim();
        String orderCode = returnRequest.getOrder() == null ? null : returnRequest.getOrder().getOrderCode();
        String referenceCode = !isBlank(orderCode)
                ? orderCode.trim()
                : (!isBlank(returnRequest.getReturnCode()) ? returnRequest.getReturnCode().trim() : null);
        String addInfo = referenceCode != null
                ? "shop FashionWeb gui tien hoan cho don hang " + referenceCode
                : "shop FashionWeb gui tien hoan cho don hang";
        String accountName = returnRequest.getAccountHolderName().trim();
        return "https://img.vietqr.io/image/" + bankBin + "-" + accountNo + "-compact2.png"
                + "?amount=" + amountVnd
                + "&addInfo=" + URLEncoder.encode(addInfo, StandardCharsets.UTF_8).replace("+", "%20")
                + "&accountName=" + URLEncoder.encode(accountName, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * Chức năng: Ánh xạ tên ngân hàng Việt Nam phổ biến sang mã BIN 6 chữ số chuẩn Napas/VietQR.
     *
     * @param bankName Tên ngân hàng khách cung cấp.
     * @return Mã BIN 6 chữ số, hoặc {@code null} nếu không nhận diện được.
     */
    private static String resolveVietQrBankBin(String bankName) {
        return iuh.fit.fashionwebsite.service.returns.ReturnBankCatalog.resolveVietQrBin(bankName);
    }

    /**
     * Chức năng: Chuyển đổi từng dòng sản phẩm trả sang DTO phản hồi.
     * Tại sao lấy tên/biến thể từ orderItem: Để giữ đúng tên và phân loại sản phẩm tại thời điểm khách mua, không bị sai lệch nếu sau này shop sửa tên sản phẩm.
     *
     * @param item Entity {@link ReturnRequestItem}.
     * @return DTO {@link ReturnRequestItemResponse}.
     */
    // Lấy tên và thông tin biến thể đã lưu (snapshot) trong đơn mua lúc đặt hàng, không lấy từ bảng Product hiện tại để tránh lệch dữ liệu khi shop chỉnh sửa sản phẩm sau này.
    @Mapping(target = "orderItemId", source = "orderItem.id")
    @Mapping(target = "productVariantId", source = "orderItem.productVariant.id")
    @Mapping(target = "productName", source = "orderItem.productName")
    @Mapping(target = "variantInfo", source = "orderItem.variantInfo")
    ReturnRequestItemResponse toReturnRequestItemResponse(ReturnRequestItem item);

    /**
     * Chức năng: Chuyển đổi Entity ảnh minh chứng sang DTO phản hồi.
     *
     * @param image Entity {@link ReturnRequestImage}.
     * @return DTO {@link ReturnRequestImageResponse}.
     */
    ReturnRequestImageResponse toReturnRequestImageResponse(ReturnRequestImage image);
}
