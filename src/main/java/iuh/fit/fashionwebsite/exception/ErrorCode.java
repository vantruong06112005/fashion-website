package iuh.fit.fashionwebsite.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

@Getter
public enum ErrorCode implements BaseErrorCode {
    INVALID_PRODUCT_FILTER(400, "Bộ lọc không hợp lệ: kiểm tra danh mục, khoảng giá, cách sắp xếp và số ngày hàng mới (1–365)", HttpStatus.BAD_REQUEST),
    INVALID_REVIEW_FILTER(400, "Bộ lọc đánh giá không hợp lệ: số sao phải nằm trong khoảng từ 1 đến 5", HttpStatus.BAD_REQUEST),
    CATEGORY_NOT_FOUND(404, "error.category_not_found", HttpStatus.NOT_FOUND),
    PRODUCT_NOT_FOUND(404, "error.product_not_found", HttpStatus.NOT_FOUND),
    CATEGORY_SLUG_DUPLICATE(409, "error.category_slug_duplicate", HttpStatus.CONFLICT),
    PRODUCT_SLUG_DUPLICATE(409, "error.product_slug_duplicate", HttpStatus.CONFLICT),
    CATEGORY_HAS_CHILDREN_OR_PRODUCTS(409, "error.category_has_children_or_products", HttpStatus.CONFLICT),
    CATEGORY_PARENT_INVALID(400, "error.category_parent_invalid", HttpStatus.BAD_REQUEST),
    CATEGORY_INACTIVE(400, "error.category_inactive", HttpStatus.BAD_REQUEST),
    CART_ITEM_NOT_FOUND(404, "error.cart_item_not_found", HttpStatus.NOT_FOUND),
    PRODUCT_VARIANT_NOT_FOUND(404, "error.product_variant_not_found", HttpStatus.NOT_FOUND),
    PRODUCT_VARIANT_UNAVAILABLE(400, "error.product_variant_unavailable", HttpStatus.BAD_REQUEST),
    INSUFFICIENT_STOCK(400, "error.insufficient_stock", HttpStatus.BAD_REQUEST),
    Product_Review_NOT_FOUND(
            404,
            "Không tìm thấy đánh giá sản phẩm",
            HttpStatus.NOT_FOUND
    ),
    Product_Review_Image_NOT_FOUND(
            404,
            "Không tìm thấy hình ảnh đánh giá",
            HttpStatus.NOT_FOUND
    ),
    REVIEW_ALREADY_EXISTS(
            409,
            "Bạn đã đánh giá sản phẩm này trong đơn hàng rồi",
            HttpStatus.CONFLICT
    ),
    REVIEW_ORDER_ITEM_NOT_ELIGIBLE(
            400,
            "Chỉ được đánh giá sản phẩm thuộc đơn hàng đã giao thành công của bạn",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_ORDER_NOT_PAID(
            400,
            "Chỉ được đánh giá sản phẩm thuộc đơn hàng đã thanh toán",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_WINDOW_EXPIRED(
            400,
            "Đơn hàng đã quá thời hạn 14 ngày kể từ khi nhận hàng để đánh giá",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_DELETED(
            404,
            "Đánh giá này đã bị xóa",
            HttpStatus.NOT_FOUND
    ),
    REVIEW_CANNOT_REPORT_OWN(
            400,
            "Bạn không thể báo cáo đánh giá của chính mình",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_REPORT_NOTE_REQUIRED(
            400,
            "Vui lòng nhập mô tả chi tiết khi chọn lý do Khác",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_REPORT_NOTE_TOO_LONG(
            400,
            "Mô tả chi tiết báo cáo không được vượt quá 500 ký tự",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_HANDLE_NOTE_REQUIRED(
            400,
            "Vui lòng nhập ghi chú xử lý khi ẩn hoặc xóa đánh giá",
            HttpStatus.BAD_REQUEST
    ),
    REVIEW_ALREADY_HANDLED(
            409,
            "Đánh giá này đã được xử lý",
            HttpStatus.CONFLICT
    ),
    SpecialOffer_Product_NOT_FOUND(
            404,
            "error.order_not_found",
            HttpStatus.NOT_FOUND
    ),SpecialOffer_NOT_FOUND(
            404,
            "error.order_not_found",
            HttpStatus.NOT_FOUND
    ),

    ORDER_NOT_FOUND(
            404,
            "error.order_not_found",
            HttpStatus.NOT_FOUND
    ),
    ORDER_ITEM_NOT_FOUND(
            404,
            "error.order_item_not_found",
            HttpStatus.NOT_FOUND
    ),
    PAYMENT_TRANSACTION_NOT_FOUND(
            404,
            "error.payment_transaction_not_found",
            HttpStatus.NOT_FOUND
    ),
    PAYMENT_METHOD_NOT_FOUND(
            404,
            "error.payment_method_not_found",
            HttpStatus.NOT_FOUND
    ),
    USER_NOT_FOUND(
            404,
            "error.user_not_found",
            HttpStatus.NOT_FOUND
    ),
    USER_ADDRESS_NOT_FOUND(
            404,
            "error.user_address_not_found",
            HttpStatus.NOT_FOUND
    ),
    PAYMENT_METHOD_CODE_DUPLICATE(
            400,
            "error.payment_method_code_duplicate",
            HttpStatus.BAD_REQUEST),
    ORDER_STATUS_NOT_CHANGED(
            409,
            "Trạng thái đơn hàng không thay đổi",
            HttpStatus.CONFLICT
    ),
    ORDER_PENDING_PAYMENT_CANNOT_BE_UPDATED(
            409,
            "Đơn hàng đang chờ thanh toán VNPay và không thể cập nhật thủ công",
            HttpStatus.CONFLICT
    ),
    ORDER_ALREADY_FINISHED(
            409,
            "Đơn hàng đã kết thúc và không thể thay đổi trạng thái",
            HttpStatus.CONFLICT
    ),
    ORDER_STATUS_TARGET_NOT_ALLOWED(
            409,
            "Trạng thái đích không hợp lệ cho cập nhật thủ công",
            HttpStatus.CONFLICT
    ),
    ORDER_CANNOT_SHIPPING(
            409,
            "Chỉ đơn hàng đang ở trạng thái PROCESSING mới có thể chuyển sang SHIPPING",
            HttpStatus.CONFLICT
    ),
    ORDER_PAYMENT_NOT_READY_FOR_SHIPPING(
            409,
            "Đơn hàng chưa thanh toán hoặc chưa có trạng thái thanh toán hợp lệ để giao hàng",
            HttpStatus.CONFLICT
    ),
    ORDER_CANNOT_DELIVERED(
            409,
            "Chỉ đơn hàng đang ở trạng thái SHIPPING mới có thể chuyển sang DELIVERED",
            HttpStatus.CONFLICT
    ),
    ORDER_PAYMENT_NOT_READY_FOR_DELIVERY(
            409,
            "Đơn hàng chưa thanh toán hoặc chưa có trạng thái thanh toán hợp lệ để xác nhận đã giao",
            HttpStatus.CONFLICT
    ),
    ORDER_CANCEL_ONLY_COD(
            409,
            "Chỉ đơn hàng thanh toán COD mới có thể được hủy",
            HttpStatus.CONFLICT
    ),
    ORDER_COD_CANCEL_ONLY_PROCESSING(
            409,
            "Chỉ đơn COD đang ở trạng thái PROCESSING mới có thể hủy",
            HttpStatus.CONFLICT
    ),
    ADDRESS_NOT_FOUND(
            404,
            "error.address_not_found",
            HttpStatus.NOT_FOUND
    ),
    TOKEN_EXPIRED(401,"error.token_expired", HttpStatus.UNAUTHORIZED),
    TOKEN_INVALID(401, "error.token_invalid", HttpStatus.UNAUTHORIZED),
    BAD_REQUEST(
            400,
            "error.bad_request",
            HttpStatus.BAD_REQUEST
    ),
    INVALID_FILE(
            400,
            "error.invalid_file",
            HttpStatus.BAD_REQUEST
    ),
    FILE_UPLOAD_FAILED(
            500,
            "error.file_upload_failed",
            HttpStatus.INTERNAL_SERVER_ERROR
    ),

    DUPLICATE_EMAIL(
            400,
            "error.duplicate_email",
            HttpStatus.BAD_REQUEST
    ),

    DUPLICATE_USERNAME(
            400,
            "error.duplicate_username",
            HttpStatus.BAD_REQUEST
    ),

    INVALID_PASSWORD(
            400,
            "Mật khẩu không hợp lệ (từ 6 đến 100 ký tự)",
            HttpStatus.BAD_REQUEST
    ),

    OLD_PASSWORD_INCORRECT(
            400,
            "Mật khẩu cũ không chính xác",
            HttpStatus.BAD_REQUEST
    ),

    PASSWORD_CONFIRMATION_MISMATCH(
            400,
            "Mật khẩu xác nhận không trùng khớp",
            HttpStatus.BAD_REQUEST
    ),

    NEW_PASSWORD_SAME_AS_OLD(
            400,
            "Mật khẩu mới không được trùng với mật khẩu cũ",
            HttpStatus.BAD_REQUEST
    ),

    UNAUTHENTICATED(
            401,
            "Tên đăng nhập hoặc mật khẩu không chính xác",
            HttpStatus.UNAUTHORIZED
    ),

    UNAUTHORIZED(
            403,
            "Bạn không có quyền thực hiện thao tác này",
            HttpStatus.FORBIDDEN
    ),
    
    USER_EXISTED(
            400,
            "Tên đăng nhập hoặc người dùng đã tồn tại",
            HttpStatus.BAD_REQUEST
    ),

    USER_INACTIVE(
            403,
            "Tài khoản của bạn đã bị khóa hoặc chưa được kích hoạt",
            HttpStatus.FORBIDDEN
    ),

    RESET_TOKEN_INVALID(
            400,
            "error.reset_token_invalid",
            HttpStatus.BAD_REQUEST
    ),

    RESET_TOKEN_EXPIRED(
            400,
            "error.reset_token_expired",
            HttpStatus.BAD_REQUEST
    ),

    EMAIL_SEND_FAILED(
            500,
            "error.email_send_failed",
            HttpStatus.INTERNAL_SERVER_ERROR
    ),
    CREATE_ORDER_GHN_ERROR(
            500,
            "Không thể tạo đơn vận chuyển GHN",
            HttpStatus.INTERNAL_SERVER_ERROR
    ),

    AI_QUOTA_EXCEEDED(
            429,
            "Trợ lý AI đang quá tải hoặc đã hết lượt sử dụng. Vui lòng thử lại sau ít phút.",
            HttpStatus.TOO_MANY_REQUESTS
    ),

    AI_UNAVAILABLE(
            503,
            "Trợ lý AI tạm thời không phản hồi được. Vui lòng thử lại sau.",
            HttpStatus.SERVICE_UNAVAILABLE
    ),

    RESET_PASSWORD_COOLDOWN(
            429,
            "error.reset_password_cooldown",
            HttpStatus.TOO_MANY_REQUESTS
    ),
    VOUCHER_NOT_FOUND(
            404,
            "Mã giảm giá không tồn tại",
            HttpStatus.NOT_FOUND
    ),
    VOUCHER_INVALID_OR_EXPIRED(
            400,
            "Mã giảm giá không hợp lệ hoặc đã hết hạn",
            HttpStatus.BAD_REQUEST
    ),
    VOUCHER_OUT_OF_STOCK(
            400,
            "Mã giảm giá đã hết lượt sử dụng",
            HttpStatus.BAD_REQUEST
    ),
    VOUCHER_MIN_ORDER_NOT_MET(
            400,
            "Đơn hàng chưa đạt giá trị tối thiểu để áp dụng mã giảm giá này",
            HttpStatus.BAD_REQUEST
    ),
    VOUCHER_USER_MAX_USES_REACHED(
            400,
            "Bạn đã sử dụng hết số lần cho phép của mã giảm giá này",
            HttpStatus.BAD_REQUEST
    ),
    VOUCHER_CODE_DUPLICATE(
            409,
            "Mã giảm giá đã tồn tại trong hệ thống",
            HttpStatus.CONFLICT
    ),
    VOUCHER_ALREADY_CLAIMED(
            409,
            "Mã giảm giá này đã có trong Ví Voucher của bạn",
            HttpStatus.CONFLICT
    ),
    VOUCHER_NOT_CLAIMED(
            400,
            "Bạn chưa lưu mã giảm giá này vào Ví Voucher. Vui lòng lưu mã vào ví trước khi sử dụng",
            HttpStatus.BAD_REQUEST
    );
    private final int code;
    private final String message;
    private final HttpStatusCode statusCode;

    ErrorCode(int code, String message, HttpStatusCode statusCode) {
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }
}
