# Cấu hình VNPay và Giao Hàng Nhanh (GHN)

Tài liệu này hướng dẫn cấu hình thông tin kết nối VNPay và GHN cho backend Fashion Website khi chạy local hoặc môi trường triển khai. Các giá trị nhạy cảm cần đặt trong file `.env` ở thư mục gốc; không ghi secret trực tiếp vào mã nguồn hoặc commit lên GitHub.

## 1. Chuẩn bị file môi trường

Nếu chưa có `.env`, tạo từ file mẫu ở thư mục gốc:

```bash
cp .env.example .env
```

Trên Windows PowerShell:

```powershell
Copy-Item .env.example .env
```

Spring Boot tự đọc file `.env` nhờ cấu hình `spring.config.import=optional:file:.env[.properties]`.

## 2. Cấu hình VNPay

Đăng ký thông tin tích hợp với VNPay để nhận URL thanh toán, mã terminal và khóa bí mật. Dùng thông tin môi trường sandbox khi phát triển, không dùng thông tin production trong môi trường local.

Thêm các biến sau vào `.env`:

```dotenv
PAY_URL=<VNPay-payment-URL>
TMN_CODE=<VNPay-terminal-code>
SECRET_KEY=<VNPay-hash-secret>
RETURN_URL=https://<public-host>/api/v1/payment/vn-pay-callback
VERSION=2.1.0
COMMAND=pay
ORDER_TYPE=other
```

| Biến | Ý nghĩa |
|---|---|
| `PAY_URL` | URL cổng thanh toán VNPay tương ứng môi trường sandbox hoặc production do VNPay cung cấp. |
| `TMN_CODE` | Mã terminal/website được VNPay cấp. |
| `SECRET_KEY` | Khóa bí mật dùng tạo và kiểm tra chữ ký giao dịch; tuyệt đối không chia sẻ hoặc commit. |
| `RETURN_URL` | URL callback backend đã đăng ký/cấu hình với VNPay. Backend nhận kết quả tại `/api/v1/payment/vn-pay-callback`. |
| `VERSION` | Phiên bản giao thức VNPay; cần khớp với thông tin tích hợp của VNPay. |
| `COMMAND` | Lệnh thanh toán theo cấu hình VNPay, thông thường là `pay`. |
| `ORDER_TYPE` | Loại đơn hàng theo cấu hình VNPay, ví dụ `other`. |

`RETURN_URL` phải là URL công khai mà VNPay có thể truy cập và cần khớp với URL đăng ký ở VNPay. `localhost` không thể được VNPay gọi trực tiếp; khi phát triển local, cần dùng tunnel hoặc môi trường staging có HTTPS công khai.

Backend cung cấp hai endpoint callback:

- `GET /api/v1/payment/vn-pay-callback`: nhận callback trình duyệt, xử lý kết quả thanh toán rồi chuyển hướng khách hàng về frontend.
- `GET /api/v1/payment/vn-pay-ipn`: endpoint nhận thông báo IPN từ VNPay và trả mã phản hồi giao dịch.

Đường dẫn frontend nhận kết quả có thể cấu hình qua biến tùy chọn:

```dotenv
FRONTEND_PAYMENT_RESULT_URL=http://localhost:5173/account/orders
```

Khi triển khai, thay URL trên bằng trang kết quả thanh toán của frontend. URL mặc định được khai báo trong `application.properties`.

> Các thuộc tính VNPay được inject bắt buộc khi ứng dụng khởi động. Nếu thiếu biến tương ứng, Spring Boot có thể dừng do không phân giải được cấu hình.

## 3. Cấu hình GHN

Tạo/đăng ký tài khoản GHN và lấy Token cùng Shop ID trong trang quản lý của GHN. Thêm vào `.env`:

```dotenv
GHN_BASE_URL=https://dev-online-gateway.ghn.vn/shiip/public-api/v3
GHN_TOKEN=<GHN-token>
GHN_SHOP_ID=<GHN-shop-id>
```

| Biến | Ý nghĩa |
|---|---|
| `GHN_BASE_URL` | Base URL của API GHN. Mặc định trong ứng dụng là `https://dev-online-gateway.ghn.vn/shiip/public-api/v3`. Dùng URL đúng theo môi trường/tài khoản được GHN cấp. |
| `GHN_TOKEN` | Token xác thực GHN; gửi trong header `Token`. |
| `GHN_SHOP_ID` | Mã shop GHN; gửi trong header `ShopId`. |

Khi các giá trị trên không được khai báo, backend vẫn có thể khởi động vì `GHN_TOKEN` và `GHN_SHOP_ID` có giá trị mặc định rỗng. Tuy nhiên, các thao tác cần gọi GHN thật như tạo vận đơn có thể thất bại. Một số chức năng có dự phòng: nếu không lấy được tỉnh/phường từ GHN thì dùng dữ liệu offline; nếu API xem trước phí giao hàng lỗi thì hệ thống tạm dùng phí chuẩn 30.000 VNĐ. Điều này không thay thế cấu hình GHN hợp lệ khi cần tạo đơn giao hàng thực tế.

## 4. Kiểm tra cấu hình

1. Kiểm tra `.env` đã có các biến bắt buộc và không còn placeholder.
2. Khởi động backend:

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

   Hoặc trên macOS/Linux:

   ```bash
   ./mvnw spring-boot:run
   ```

3. Kiểm tra log khởi động không có lỗi thiếu cấu hình.
4. Với VNPay, dùng sandbox để tạo giao dịch thử và xác nhận callback có thể truy cập từ bên ngoài.
5. Với GHN, kiểm tra API địa chỉ/xem trước phí và tạo vận đơn bằng thông tin tài khoản phù hợp.

## 5. Bảo mật và lưu ý triển khai

- Không commit `.env`, VNPay `SECRET_KEY`, `TMN_CODE`, GHN Token hoặc thông tin tài khoản thật. File `.env` đã được `.gitignore` loại trừ.
- Chỉ dùng thông tin sandbox trong phát triển/kiểm thử; tách riêng cấu hình production.
- Không đưa URL callback local (`localhost`) vào cấu hình VNPay ở môi trường thật.
- Hạn chế quyền truy cập vào thông tin cấu hình và thay khóa/token ngay nếu nghi ngờ bị lộ.
- Không đăng tải log hoặc ảnh chụp có chứa token, chữ ký, dữ liệu giao dịch nhạy cảm.
