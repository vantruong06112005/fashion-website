# Tích hợp VNPay: luồng xử lý và các hàm

Tài liệu này mô tả cách backend Fashion Website tích hợp VNPay hiện tại, từ lúc khách đặt hàng đến khi giao dịch được xác nhận hoặc hết hạn. Các tên hàm và hành vi dưới đây đối chiếu với mã nguồn backend; đây không phải tài liệu giao thức tổng quát của VNPay.

## 1. Sơ đồ luồng tổng thể

```text
Frontend
  └─ POST /api/v1/orders (đã đăng nhập, chọn phương thức VNPay)
       └─ OrderController.createOrder()
            └─ OrderService.createOrder()
                 ├─ kiểm tra giỏ hàng, tính tiền, trừ tồn kho, lưu đơn PENDING_PAYMENT
                 ├─ lưu PaymentTransaction PENDING và requestId
                 └─ VNPayService.createVnPayPayment()
                      ├─ VNPAYConfig.getVNPayConfig()
                      └─ VNPayUtil tạo query + HMAC-SHA512
       └─ trả OrderResponse.paymentUrl
  └─ chuyển trình duyệt tới paymentUrl
       └─ khách hoàn tất/hủy tại VNPay
            ├─ VNPay gọi IPN: GET /api/v1/payment/vn-pay-ipn
            │    └─ xác minh chữ ký/amount, cập nhật giao dịch và đơn hàng
            └─ trình duyệt trở về: GET /api/v1/payment/vn-pay-callback
                 └─ xử lý callback, đọc trạng thái, redirect về frontend
```

IPN và callback trình duyệt có thể đến vào các thời điểm khác nhau. Backend xử lý kết quả theo `requestId` và kiểm tra trạng thái giao dịch để tránh xử lý lặp như một giao dịch mới. Cả hai endpoint callback đều được cho phép truy cập không cần đăng nhập; chữ ký VNPay là bước xác thực dữ liệu giao dịch.

## 2. Cấu hình cần có

Backend đọc các giá trị từ `.env` thông qua `application.properties`:

| Biến | Công dụng |
|---|---|
| `PAY_URL` | URL cổng thanh toán sandbox hoặc production. |
| `TMN_CODE` | Mã terminal/website do VNPay cấp. |
| `SECRET_KEY` | Khóa tạo và kiểm tra chữ ký HMAC-SHA512. |
| `RETURN_URL` | URL backend nhận callback, thường là `https://<host>/api/v1/payment/vn-pay-callback`. |
| `VERSION`, `COMMAND`, `ORDER_TYPE` | Thông tin phiên bản giao thức, lệnh thanh toán và loại đơn hàng. |
| `FRONTEND_PAYMENT_RESULT_URL` | Trang frontend nhận redirect sau callback; mặc định `http://localhost:5173/account/orders`. |
| `VNPAY_EXPIRATION_CHECK_DELAY_MS` | Chu kỳ kiểm tra giao dịch hết hạn; mặc định 30.000 ms. |

`RETURN_URL` phải truy cập được từ VNPay. Với môi trường local, cần dùng tunnel hoặc staging công khai; VNPay không thể gọi trực tiếp `localhost`. Hướng dẫn cấu hình chi tiết ở [VNPAY_GHN_SETUP.md](VNPAY_GHN_SETUP.md).

## 3. Khởi tạo đơn hàng và URL thanh toán

1. Frontend gửi `POST /api/v1/orders` với thông tin như `userAddressId`, `paymentMethodId`, các dòng giỏ hàng tùy chọn `cartItemIds`, voucher/ưu đãi và ghi chú. Endpoint yêu cầu khách hàng đã đăng nhập. `paymentMethodId` phải ứng với phương thức đang hoạt động có mã `FWDEMO1_VNPAY`.
2. `OrderController.createOrder(request, httpRequest)` gọi `OrderService.createOrder(...)`, rồi đóng kết quả trong `ApiResponse<OrderResponse>` với mã 201.
3. `OrderService.createOrder(...)` xác thực địa chỉ và phương thức thanh toán, lấy các dòng giỏ đã chọn, tính giá/giảm giá/phí ship và tổng tiền. Đơn VNPay được lưu ban đầu với `OrderStatus.PENDING_PAYMENT` và `PaymentStatus.PENDING`; tồn kho được trừ ngay. Phí ship được lấy từ GHN preview, chưa tạo vận đơn ở bước này.
4. Backend tạo `PaymentTransaction` trạng thái `PENDING`, gắn với đơn và phương thức VNPay. `transactionCode` có dạng `VNPAY-<orderId>`, `requestId` có dạng `<orderId>_<timestamp-millis>`. `requestId` được dùng làm `vnp_TxnRef` để đối chiếu giao dịch khi VNPay phản hồi.
5. `OrderService.createOrder(...)` gọi `VNPayService.createVnPayPayment(order, transaction, httpRequest)`. URL kết quả được lưu trong `PaymentTransaction.payUrl`, và cũng được đặt vào `OrderResponse.paymentUrl`.
6. Backend trả `ApiResponse<OrderResponse>` cho frontend. Frontend dùng trường `paymentUrl` để điều hướng trình duyệt sang VNPay. Người dùng thanh toán trực tiếp trên giao diện của VNPay; backend không thu thập thông tin thẻ.

### Cách tạo URL

`VNPayService.createVnPayPayment(...)` lấy tổng tiền đơn theo VND, nhân 100 theo định dạng `vnp_Amount` của VNPay, rồi tạo các tham số gồm cấu hình VNPay, `vnp_TxnRef`, nội dung đơn hàng và IP khách. Hàm tạo:

- `hashData`: các cặp key/value được sắp xếp theo tên key và nối bằng `&`, dùng làm dữ liệu ký.
- `query`: cùng tập tham số đã URL-encode để gắn vào URL thanh toán.
- `signature`: HMAC-SHA512 của `hashData` với `SECRET_KEY`.

Giá trị trả về là chuỗi URL hoàn chỉnh: `PAY_URL?query&vnp_SecureHash=signature`.

## 4. VNPay phản hồi và cập nhật trạng thái

### IPN: `GET /api/v1/payment/vn-pay-ipn`

`VNPayController.paymentIpn(params)` nhận toàn bộ tham số query, gọi `VNPayService.processIpn(params)` và trả kết quả dưới dạng HTTP 200 với JSON gồm `RspCode` và `Message`.

`VNPayService.processIpn(...)` thực hiện lần lượt:

1. Bỏ `vnp_SecureHash` và `vnp_SecureHashType` khỏi tập dữ liệu cần ký, tính lại chữ ký bằng `VNPayUtil.hashAllFields(...)`, rồi so sánh an toàn với chữ ký nhận được.
2. Tìm giao dịch bằng `vnp_TxnRef` qua `findByRequestIdForUpdate(...)`. Giao dịch phải tồn tại và thuộc phương thức `FWDEMO1_VNPAY`.
3. Kiểm tra `vnp_Amount` bằng số tiền giao dịch lưu trong DB nhân 100.
4. Nếu giao dịch đang `PENDING`:
   - Khi `vnp_ResponseCode == "00"` và `vnp_TransactionStatus == "00"`: đánh dấu giao dịch `SUCCESS`, lưu `paidAt`, chuyển đơn thành `PAID` và `PROCESSING`, xác nhận voucher, tạo vận đơn GHN và xóa các sản phẩm đã mua khỏi giỏ.
   - Nếu không thỏa cả hai mã thành công: đánh dấu giao dịch `FAILED`, đơn `FAILED`/`CANCELLED`, cộng lại tồn kho và hoàn lượt voucher đã giữ chỗ.
5. Lưu giao dịch và trả mã phản hồi IPN. Nếu tạo vận đơn GHN lỗi sau khi VNPay báo thành công, code hiện tại ghi log, đánh dấu giao dịch/đơn thất bại, hoàn tồn kho và voucher, rồi ném lỗi `CREATE_ORDER_GHN_ERROR`.

Các phản hồi `RspCode` được triển khai:

| Mã | Ý nghĩa trong code |
|---|---|
| `97` | Chữ ký không hợp lệ hoặc thiếu chữ ký (`Invalid Checksum`). |
| `01` | Thiếu `vnp_TxnRef` hoặc không tìm thấy giao dịch. |
| `04` | `vnp_Amount` thiếu, không đọc được hoặc không bằng số tiền đã lưu. |
| `02` | Giao dịch đã được xử lý nhưng trạng thái không thuộc trường hợp lặp `SUCCESS`/`FAILED` được xử lý riêng. |
| `00` | Xác nhận đã xử lý. Lưu ý: trong nhánh giao dịch `PENDING` có kết quả thanh toán không thành công, code vẫn lưu trạng thái `FAILED` nhưng trả `00 / Confirm Success` cho IPN, tức xác nhận đã nhận/xử lý thông báo. |

Nếu thông báo lặp lại cho giao dịch `SUCCESS`, backend đặt lại trạng thái đơn thành đã thanh toán/đang xử lý và trả `00`. Nếu giao dịch đã `FAILED`, backend đặt trạng thái đơn tương ứng và trả `02`.

### Callback trình duyệt: `GET /api/v1/payment/vn-pay-callback`

`VNPayController.paymentReturn(params)` gọi `processIpn(params)` để xử lý cùng các kiểm tra và cập nhật như IPN, sau đó gọi `getPaymentResult(vnp_TxnRef)` để đọc trạng thái đã lưu. Endpoint phản hồi HTTP 302, chuyển hướng tới `FRONTEND_PAYMENT_RESULT_URL?status=...`.

`VNPayService.getPaymentResult(requestId)` trả:

- `success` khi giao dịch là `SUCCESS`;
- `failed` khi giao dịch là `FAILED` hoặc `REFUNDED`;
- `pending` khi giao dịch là `PENDING`;
- `failed` nếu không tìm thấy giao dịch.

Redirect này phục vụ trải nghiệm trình duyệt. Trạng thái đơn hàng cần căn cứ dữ liệu backend đã xác minh và lưu, không nên chỉ tin vào query string redirect ở frontend.

## 5. Hết hạn thanh toán

`VNPayPaymentExpirationScheduler.cancelExpiredPendingPayments()` được Spring gọi định kỳ theo `payment.vnPay.expiration-check-delay-ms` (mặc định mỗi 30 giây). Hàm tìm các giao dịch VNPay `PENDING` đã tạo quá 15 phút, khóa và kiểm tra lại trạng thái để tránh đụng độ với callback. Nếu đơn vẫn `PENDING_PAYMENT`, hàm:

- đánh dấu giao dịch `FAILED`, đơn `CANCELLED` và thanh toán `FAILED`;
- cộng lại tồn kho sản phẩm;
- gọi `VoucherService.rollbackVoucher(order)` để hoàn lượt voucher đã giữ chỗ.

## 6. Danh sách hàm quan trọng và giá trị trả về

| Lớp / hàm | Làm gì | Trả về |
|---|---|---|
| `OrderController.createOrder(request, httpRequest)` | API tạo đơn có xác thực; gọi service tạo đơn và bọc response. | `ApiResponse<OrderResponse>`; code 201, trong `data.paymentUrl` có URL VNPay. |
| `OrderService.createOrder(request, httpRequest)` | Tạo đơn, tính tổng, trừ kho, tạo giao dịch và gọi hàm sinh URL VNPay. | `OrderResponse`, bao gồm `paymentUrl`; COD và VNPay có xử lý tiếp theo khác nhau. |
| `VNPAYConfig.getVNPayConfig()` | Tập hợp các tham số nền như version, command, terminal, tiền tệ, locale, return URL, thời gian tạo/hết hạn. | `Map<String, String>`. |
| `VNPayService.createVnPayPayment(order, transaction, request)` | Bổ sung số tiền, mã giao dịch, nội dung, IP; dựng query và ký URL thanh toán. | `String` URL chuyển hướng sang VNPay. |
| `VNPayController.paymentIpn(params)` | Endpoint IPN; gọi xử lý kết quả. | `ResponseEntity<Map<String,String>>`, body có `RspCode` và `Message`. |
| `VNPayController.paymentReturn(params)` | Endpoint return cho trình duyệt; xử lý kết quả, đọc trạng thái và redirect frontend. | `ResponseEntity<Void>` với HTTP 302 và `Location` chứa `status`. |
| `VNPayService.processIpn(params)` | Kiểm tra chữ ký, giao dịch, số tiền; cập nhật giao dịch/đơn, voucher, kho, vận đơn và giỏ hàng. | `Map<String,String>` gồm `RspCode` và `Message`; lỗi GHN sau thanh toán thành công có thể ném `AppException`. |
| `VNPayService.getPaymentResult(requestId)` | Đọc trạng thái giao dịch đã lưu để đưa vào URL redirect frontend. | `String`: `success`, `failed` hoặc `pending`. |
| `VNPayService.clearPurchasedCartItems(order, orderItems)` | Trừ số lượng đã mua khỏi giỏ của khách, xóa dòng giỏ nếu hết số lượng. | `void`; không làm gì nếu đơn không gắn với user. |
| `VNPayService.isValidSignature(...)` | So sánh chữ ký nhận được với chữ ký HMAC tính từ tham số. | `boolean` (private). |
| `VNPayService.restock(orderItems)` | Cộng lại tồn kho các biến thể sản phẩm khi giao dịch thất bại; private. | `void`. |
| `VNPayService.ipnResponse(code, message)` | Tạo body phản hồi IPN. | `Map<String,String>` (private). |
| `VNPayPaymentExpirationScheduler.cancelExpiredPendingPayments()` | Hủy đơn VNPay đang chờ quá hạn, hoàn kho và voucher. | `void`. |
| `VNPayPaymentExpirationScheduler.restock(orderItems)` | Hoàn lại tồn kho khi đơn hết hạn; private. | `void`. |
| `VNPayUtil.hmacSHA512(key, data)` | Tạo chuỗi chữ ký HMAC-SHA512 dạng hex; ném lỗi nếu không tạo được chữ ký. | `String`. |
| `VNPayUtil.getIpAddress(request)` | Lấy IP từ `X-FORWARDED-FOR` hoặc remote address, chuẩn hóa IPv6 localhost. | `String`. |
| `VNPayUtil.getPaymentURL(params, encodeKey)` | Sắp xếp tham số, bỏ giá trị rỗng và tạo chuỗi query; có tùy chọn encode tên key. | `String`. |
| `VNPayUtil.hashAllFields(fields, secretKey)` | Sắp xếp và tạo chuỗi dữ liệu ký cho các trường callback, sau đó gọi HMAC-SHA512. | `String`. |
| `VNPayUtil.getRandomNumber(len)` | Sinh chuỗi số có độ dài chỉ định; dùng để tạo tham số mặc định trong cấu hình. | `String`. |

## 7. Các trạng thái cần trình bày

| Thời điểm | Giao dịch | Đơn hàng | Thanh toán |
|---|---|---|---|
| Vừa đặt VNPay | `PENDING` | `PENDING_PAYMENT` | `PENDING` |
| VNPay thành công và xử lý GHN thành công | `SUCCESS` | `PROCESSING` | `PAID` |
| VNPay báo thất bại hoặc quá hạn | `FAILED` | `CANCELLED` | `FAILED` |

Khi đặt đơn VNPay, tồn kho đã bị trừ và sản phẩm vẫn còn trong giỏ cho tới khi thanh toán thành công được xử lý. Khi thất bại hoặc hết hạn, tồn kho và voucher được hoàn lại; khi thành công, các dòng hàng đã mua được xóa khỏi giỏ.
