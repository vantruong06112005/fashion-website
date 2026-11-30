# Thống kê doanh thu đơn hàng

Các endpoint yêu cầu quyền `ADMIN` hoặc `STAFF`, hỗ trợ `period=day|month|year` (mặc định `day`) và `from` / `to` theo định dạng `yyyy-MM-dd`. Mặc định thống kê 30 ngày gần nhất. Khoảng ngày được áp dụng theo ngày tạo đơn; các điểm thời gian của hai endpoint dùng cùng mốc để có thể so sánh trên biểu đồ.

## Tổng giá trị hóa đơn

`GET /api/v1/orders/statistics/revenue`

Tính tổng `totalAmount` của mọi hóa đơn được tạo trong kỳ, không loại đơn theo trạng thái thanh toán hoặc trạng thái đơn hàng. `totalRevenue` là tổng kỳ; từng phần tử `points` chứa `revenue` và `orderCount`.

## Doanh thu thực nhận sau hoàn/hủy

`GET /api/v1/orders/statistics/net-revenue`

`netRevenue` chỉ tính các đơn đã thanh toán (`PAID` hoặc `REFUNDED`), loại đơn `CANCELLED`, sau đó trừ các khoản hoàn tiền thành công (`ReturnRequestStatus.REFUNDED`). Đơn COD chỉ được tính sau khi chuyển sang đã giao và thanh toán. Tiền hoàn được quy về ngày tạo của đơn gốc để các điểm trên biểu đồ so sánh cùng kỳ với tổng hóa đơn.

Response tổng hợp có `totalInvoiceRevenue`, `collectedRevenue`, `cancelledRevenue`, `refundedAmount`, `netRevenue` và `totalOrders`. Các điểm trong `points` cung cấp cùng các số liệu theo từng ngày/tháng/năm. `cancelledRevenue` là tổng giá trị hóa đơn đã hủy để đối chiếu; vì đơn hủy không đủ điều kiện thanh toán, nó không bị trừ lần thứ hai khỏi `collectedRevenue`.
