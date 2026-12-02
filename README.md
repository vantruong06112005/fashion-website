# Fashion Website — Backend

Backend REST API cho website bán quần áo, xây dựng bằng Java 21 và Spring Boot. Repository này hiện chứa backend; mã nguồn giao diện frontend không nằm trong repository này.

## Công nghệ

- Java 21, Spring Boot, Maven
- MariaDB (JPA/Hibernate)
- Redis (cache, xử lý hành vi người dùng)
- Google Gemini qua Spring AI (chat tư vấn và embedding)
- Docker Compose để chạy Redis

## Yêu cầu

- Git
- JDK 21
- Docker Desktop (khuyên dùng để chạy MariaDB và Redis), hoặc cài MariaDB/Redis riêng
- Khóa API Gemini để sử dụng các chức năng AI

Maven Wrapper đã có sẵn trong repository (`mvnw`, `mvnw.cmd`), không cần cài Maven riêng.

## Cài đặt và khởi chạy

### 1. Clone repository

```bash
git clone https://github.com/vantruong06112005/fashion-website.git
cd fashion-website
```

### 2. Khởi chạy MariaDB và Redis

Tạo container MariaDB (dữ liệu được lưu trong Docker volume):

```bash
docker run -d --name fashion-mariadb -e MARIADB_ROOT_PASSWORD=change_this_password -p 3306:3306 -v fashion_mariadb_data:/var/lib/mysql mariadb:11
```

Đợi MariaDB khởi động xong trước khi chạy backend. Nếu đã có MariaDB cài sẵn, có thể dùng instance đó thay cho container; ứng dụng sẽ tự tạo database `fashion-website` khi kết nối.

Khởi chạy Redis và giao diện Redis Commander từ cấu hình có sẵn:

```bash
docker compose up -d
```

Redis lắng nghe tại `localhost:6379`; Redis Commander (không bắt buộc) tại <http://localhost:8081>.

### 3. Cấu hình môi trường

Tạo file `.env` từ file mẫu:

```bash
cp .env.example .env
```

Trên PowerShell:

```powershell
Copy-Item .env.example .env
```

Chi tiết cấu hình trong `.env` từng phần được giải thích ở các tài liệu trong thư mục docs .
Mở `.env` và cập nhật ít nhất các giá trị sau:

```dotenv
DB_URL=jdbc:mariadb://localhost:3306/fashion-website?createDatabaseIfNotExist=true
DB_USERNAME=root
DB_PASSWORD=change_this_password
JWT_SIGNER_KEY=<khóa-ngẫu-nhiên-tối-thiểu-64-byte>
GEMINI_API_KEY=<Google-Gemini-API-key>
SEED_ENABLED=true
SEED_DEFAULT_PASSWORD=123456
```

Sinh khóa JWT 64 byte ngẫu nhiên trong PowerShell:

```powershell
$bytes = New-Object byte[] 64
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
-join ($bytes | ForEach-Object { $_.ToString('x2') })
```

Sao chép chuỗi kết quả vào `JWT_SIGNER_KEY`. Không dùng khóa ví dụ hoặc đưa file `.env`/secret lên GitHub.

**Cấu hình VNPay bắt buộc để ứng dụng khởi động:** các placeholder này hiện không có giá trị mặc định trong `application.properties`. Thêm thông tin sandbox VNPay của bạn vào `.env`:

```dotenv
PAY_URL=<VNPay-payment-URL>
TMN_CODE=<VNPay-terminal-code>
SECRET_KEY=<VNPay-hash-secret>
RETURN_URL=<URL-callback-có-thể-truy-cập-từ-VNPay>
VERSION=2.1.0
COMMAND=pay
ORDER_TYPE=other
```

`RETURN_URL` cần trỏ tới endpoint callback backend `/api/v1/payment/vn-pay-callback`. Khi chạy local, cổng 8080 phải được VNPay truy cập qua một địa chỉ công khai (ví dụ tunnel); nếu chưa cấu hình VNPay sandbox, ứng dụng vẫn cần các giá trị placeholder để khởi động, nhưng không thể thực hiện thanh toán VNPay.

Các dịch vụ tùy chọn khác:

- Cloudinary: cần `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` để tải ảnh lên.
- Gmail SMTP: cấu hình `MAIL_USERNAME` và `MAIL_PASSWORD` để gửi email.
- GHN: cấu hình `GHN_TOKEN` và `GHN_SHOP_ID` để sử dụng các luồng giao hàng.
- Google OAuth: cấu hình `GOOGLE_CLIENT_ID` nếu cần đăng nhập Google.

### 4. Chạy backend

Lần đầu chạy seed dữ liệu mẫu, để `SEED_ENABLED=true`. Sau khi ứng dụng chạy và nạp dữ liệu xong, đổi thành `SEED_ENABLED=false` để tránh chạy seed lại ở những lần khởi động tiếp theo.

Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

macOS/Linux:

```bash
./mvnw spring-boot:run
```

API mặc định ở <http://localhost:8080/api/v1>. Có thể kiểm tra endpoint sản phẩm công khai bằng:

```text
GET http://localhost:8080/api/v1/products
```

## Chạy kiểm thử

Windows:

```powershell
.\mvnw.cmd test
```

macOS/Linux:

```bash
./mvnw test
```

## Một số lỗi thường gặp

- **Không kết nối được database:** kiểm tra MariaDB đang chạy, thông tin `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` và cổng 3306.
- **Không kết nối được Redis:** chạy `docker compose up -d` và kiểm tra cổng 6379 chưa bị ứng dụng khác sử dụng.
- **Ứng dụng báo thiếu cấu hình VNPay:** kiểm tra đã khai báo đủ `PAY_URL`, `TMN_CODE`, `SECRET_KEY`, `RETURN_URL`, `VERSION`, `COMMAND`, `ORDER_TYPE` trong `.env`.
- **Gemini trả lỗi hoặc AI không hoạt động:** kiểm tra `GEMINI_API_KEY` hợp lệ và còn hạn mức. Các API backend khác vẫn cần database, Redis và cấu hình bắt buộc để khởi chạy.
- **Không thấy dữ liệu mẫu:** xác nhận `SEED_ENABLED=true` và xem log lúc ứng dụng khởi động.

## Tài liệu liên quan

- [Cấu hình bảo mật và JWT](docs/security/SECURITY.md)
- [Đăng nhập Google](docs/security/GOOGLE_LOGIN.md)
- [Tích hợp Cloudinary](docs/CLOUDINARY.md)
- [Cài đặt Redis](docs/common/REDIS_SETUP_GUIDE.md)
- [Hành vi người dùng, Feature Store và Spring AI](docs/USER_BEHAVIOR_FEATURE_STORE.md)
- [Cấu hình VNPay và GHN](docs/VNPAY_GHN_SETUP.md)
