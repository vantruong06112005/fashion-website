# Hướng dẫn chạy và kiểm tra Fashion Website

Đồ án website bán quần áo gồm backend Spring Boot và frontend React. Hướng dẫn dưới đây dùng PowerShell trên Windows, với hai thư mục `fashion-website` và `fashion-website-frontend` nằm cùng cấp. Mã nguồn frontend có tại https://github.com/TranDinhSi1401/fashion-website-frontend.

## Yêu cầu

- JDK 21, Docker Desktop đang chạy và kết nối Internet để tải thư viện.
- Node.js 20.19 trở lên trong nhánh 20, hoặc 22.12 trở lên. Kiểm tra bằng `java -version`, `node -v` và `docker --version`.
- Khóa Google Gemini cho chức năng AI. Các tính năng thanh toán, giao hàng, email, tải ảnh và đăng nhập Google cần cấu hình dịch vụ tương ứng.

## 1. Khởi động cơ sở dữ liệu và Redis

Mở PowerShell tại thư mục chứa hai dự án và chạy:

```powershell
docker run -d --name fashion-mariadb -e MARIADB_ROOT_PASSWORD=change_this_password -p 3306:3306 -v fashion_mariadb_data:/var/lib/mysql mariadb:11
cd fashion-website
docker compose up -d redis
```

Đợi MariaDB khởi động. Lệnh trên chỉ chạy Redis, dành cổng 8081 cho backend. Nếu container `fashion-mariadb` đã tồn tại, dùng `docker start fashion-mariadb`. Nếu cổng 3306 hoặc 6379 đã được sử dụng, điều chỉnh cấu hình tương ứng.

## 2. Cấu hình và chạy backend

Trong thư mục `fashion-website`, tạo `.env` từ mẫu:

```powershell
Copy-Item .env.example .env
```

Mở `.env` và điền các giá trị sau. Thay khóa Gemini bằng khóa hợp lệ. Các giá trị VNPay bên dưới phục vụ khởi động, muốn kiểm tra thanh toán cần thông tin sandbox thực tế.

```dotenv
DB_URL=jdbc:mariadb://localhost:3306/fashion-website?createDatabaseIfNotExist=true
DB_USERNAME=root
DB_PASSWORD=change_this_password
JWT_SIGNER_KEY=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
JWT_ISSUER=fashion-website
CORS_ALLOWED_ORIGINS=http://localhost:5173
SEED_ENABLED=true
SEED_DEFAULT_PASSWORD=123456
GEMINI_API_KEY=thay_bang_khoa_gemini
GEMINI_MODEL=gemini-3.5-flash-lite
PAY_URL=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html
TMN_CODE=demo
SECRET_KEY=demo
RETURN_URL=http://localhost:8081/api/v1/payment/vn-pay-callback
VERSION=2.1.0
COMMAND=pay
ORDER_TYPE=other
```

Các biến khác để trống theo file mẫu. Khởi chạy:

```powershell
.\mvnw.cmd spring-boot:run
```

Sau khi dữ liệu mẫu được nạp thành công, đổi `SEED_ENABLED=false` cho các lần chạy sau. API sản phẩm có địa chỉ `http://localhost:8081/api/v1/products`. Khóa JWT trong ví dụ chỉ dành cho môi trường kiểm tra.

## 3. Chạy frontend

Mở cửa sổ PowerShell khác tại thư mục bài nộp:

```powershell
cd fashion-website-frontend
npm install
npm run dev
```

Truy cập `http://localhost:5173`. Frontend mặc định chuyển tiếp yêu cầu `/api` tới backend tại cổng 8081. Nếu Vite thông báo một địa chỉ khác, dùng địa chỉ được in trên màn hình và cập nhật CORS tương ứng.

## 4. Tài khoản dữ liệu mẫu

Sau khi seed thành công trên cơ sở dữ liệu mới, đăng nhập bằng tên người dùng và mật khẩu đã cấu hình trong `SEED_DEFAULT_PASSWORD`.

| Vai trò | Tên người dùng | Mật khẩu theo hướng dẫn |
| --- | --- | --- |
| Quản trị viên | `admin01` | `123456` |
| Nhân viên | `staff01` | `123456` |
| Khách hàng | `truong01` | `123456` |

## 5. Các bước kiểm tra

1. Mở trang chủ, truy cập danh sách sản phẩm, lọc và xem chi tiết sản phẩm.
2. Đăng nhập bằng tài khoản khách hàng, thêm sản phẩm vào giỏ hàng và xem đơn hàng.
3. Đăng nhập bằng tài khoản nhân viên hoặc quản trị viên, truy cập `/admin` để xem bảng điều khiển và quản lý sản phẩm.
4. Dùng tài khoản quản trị viên để kiểm tra trang quản lý người dùng.

Các chức năng phụ thuộc dịch vụ bên ngoài cần thông tin cấu hình hợp lệ. Tài liệu chi tiết nằm trong [README backend](README.md), [README frontend](https://github.com/TranDinhSi1401/fashion-website-frontend) và thư mục `docs` của từng dự án. Hai README thành phần có thông tin cổng hoặc phiên bản Node cũ, dùng các giá trị trong hướng dẫn này.

## 6. Chạy kiểm thử

Trong `fashion-website`, chạy `.\mvnw.cmd test`. Trong `fashion-website-frontend`, chạy `npm run build` để kiểm tra biên dịch frontend. Các tài liệu kiểm thử và báo cáo cuối kỳ nằm cùng thư mục với README này.
