package iuh.fit.fashionwebsite.enums;

public enum VoucherUsageStatus {
    PENDING_PAYMENT, // Đơn hàng đã đặt, đang chờ thanh toán (chưa tính đã sử dụng)
    USED,            // Đã thanh toán thành công (chính thức tính lượt dùng)
    ROLLED_BACK      // Đơn hàng bị hủy hoặc giao dịch không thành công
}
