import os
import re
import json

with open("tools/controllers_detailed.json", "r", encoding="utf-8") as f:
    controllers = json.load(f)

with open("tools/backend_summary.json", "r", encoding="utf-8") as f:
    summary = json.load(f)

lines = []

def p(text=""):
    lines.append(text)

# Helper for friendly Vietnamese descriptions of endpoints
def describe_endpoint(ctrl_class, http, url, method_name):
    m = method_name.lower()
    u = url.lower()
    
    if ctrl_class == "AuthenticationController":
        if "login" in m: return "Đăng nhập hệ thống bằng username/password, trả về Access Token và Refresh Token."
        if "introspect" in m: return "Kiểm tra tính hợp lệ của token JWT."
        if "refresh" in m: return "Cấp lại cặp Access/Refresh Token mới thông qua cơ chế Refresh Token Rotation."
        if "logout" in m: return "Đăng xuất, đưa token hiện tại vào danh sách thu hồi (invalidated_tokens)."
        if "register" in m: return "Đăng ký tài khoản thành viên mới với vai trò mặc định CUSTOMER."
        if "forgot" in m: return "Yêu cầu khôi phục mật khẩu, gửi mã tạm thời qua email."
        if "reset" in m: return "Đặt lại mật khẩu mới bằng mã xác thực đã nhận qua email."
        if "change" in m: return "Đổi mật khẩu người dùng (yêu cầu mật khẩu cũ)."
    
    if ctrl_class == "AiController":
        return "Gửi câu hỏi tư vấn phối đồ và nhận phản hồi từ trợ lý ảo AI Gemini."
    
    if ctrl_class == "UserUnderstandingController":
        if "preference" in m: return "Lấy hoặc cập nhật thông tin sở thích, gu thời trang của người dùng."
        if "profile" in m: return "Lấy thông tin hồ sơ phân tích hành vi và vector đặc trưng AI của người dùng."
        if "recommend" in m: return "Gợi ý danh sách sản phẩm thời trang cá nhân hóa dựa trên AI."
        return "Truy vấn dữ liệu hiểu biết người dùng (User Understanding) phục vụ AI."
    
    if ctrl_class == "CartController":
        if http == "GET": return "Lấy danh sách các sản phẩm hiện có trong giỏ hàng của người dùng."
        if http == "POST": return "Thêm sản phẩm và biến thể được chọn vào giỏ hàng."
        if http == "PUT": return "Cập nhật số lượng của một mục sản phẩm trong giỏ hàng."
        if http == "DELETE" and "item" in u: return "Xóa một sản phẩm cụ thể khỏi giỏ hàng."
        if http == "DELETE": return "Xóa toàn bộ các sản phẩm trong giỏ hàng."
        return "Quản lý thao tác giỏ hàng."

    if ctrl_class == "CategoryController":
        if http == "GET" and ("tree" in u or "all" in u): return "Lấy toàn bộ cây danh mục sản phẩm phân cấp cha - con."
        if http == "GET" and "{" in u: return "Lấy thông tin chi tiết một danh mục theo định danh ID."
        if http == "GET": return "Lấy danh sách danh mục sản phẩm (hỗ trợ phân trang)."
        if http == "POST": return "Tạo mới một danh mục sản phẩm thời trang."
        if http == "PUT": return "Cập nhật thông tin danh mục sản phẩm hiện có."
        if http == "DELETE": return "Xóa một danh mục sản phẩm khỏi hệ thống."
        return "Quản lý danh mục sản phẩm."

    if ctrl_class == "ChatController":
        if http == "GET" and "history" in u: return "Lấy lịch sử tin nhắn hội thoại tư vấn theo người dùng."
        if http == "GET" and "conversations" in u: return "Lấy danh sách các cuộc hội thoại khách hàng (dành cho Admin/Staff)."
        if http == "POST": return "Gửi tin nhắn tư vấn mới qua giao thức HTTP REST."
        return "Quản lý tin nhắn tư vấn khách hàng."

    if ctrl_class == "ChatWsController":
        if "send" in u: return "Khách hàng gửi tin nhắn trực tiếp qua kênh STOMP WebSocket."
        if "reply" in u: return "Nhân viên/Quản trị viên trả lời tin nhắn qua STOMP WebSocket."
        return "Xử lý tin nhắn thời gian thực qua WebSocket."

    if ctrl_class == "OrderController":
        if http == "POST" and "cancel" in u: return "Hủy đơn hàng đang chờ xử lý (chỉ áp dụng đơn COD hợp lệ)."
        if http == "POST": return "Tạo đơn đặt hàng mới từ giỏ hàng hoặc mua ngay."
        if http == "GET" and ("my" in u or "history" in u or ("users" in u and "orders" in u)): return "Xem lịch sử đơn hàng của người dùng hiện tại."
        if http == "GET" and "{" in u: return "Lấy thông tin chi tiết một đơn hàng theo ID hoặc mã đơn."
        if http == "GET": return "Lấy danh sách toàn bộ đơn hàng trong hệ thống (dành cho quản trị)."
        if http == "PUT" or http == "PATCH": return "Cập nhật trạng thái đơn hàng (PROCESSING, SHIPPING, DELIVERED,...)."
        return "Quản lý đơn đặt hàng."

    if ctrl_class == "OrderItemController":
        if http == "GET": return "Truy vấn danh sách chi tiết các mặt hàng thuộc đơn hàng."
        return "Thao tác trên chi tiết món hàng của đơn."

    if ctrl_class == "PaymentMethodController":
        if http == "GET" and "{" in u: return "Lấy thông tin chi tiết phương thức thanh toán theo ID."
        if http == "GET": return "Lấy danh sách tất cả các phương thức thanh toán đang kích hoạt."
        if http == "POST": return "Thêm mới phương thức thanh toán vào hệ thống."
        if http == "PUT": return "Cập nhật thông tin hoặc trạng thái bật/tắt của phương thức thanh toán."
        if http == "DELETE": return "Xóa phương thức thanh toán."
        return "Quản lý danh mục phương thức thanh toán."

    if ctrl_class == "PaymentTransactionController":
        if http == "GET": return "Truy vấn danh sách lịch sử giao dịch thanh toán (hỗ trợ lọc theo đơn hàng)."
        return "Quản lý nhật ký giao dịch thanh toán."

    if ctrl_class == "VNPayController":
        if "url" in u or "create" in u: return "Khởi tạo URL giao dịch chuyển hướng sang cổng thanh toán VNPay."
        if "callback" in u or "return" in u: return "Tiếp nhận và xử lý kết quả thanh toán trả về từ cổng VNPay."
        if "ipn" in u: return "Cổng tiếp nhận thông báo tức thời (IPN) từ máy chủ VNPay."
        return "Tích hợp cổng thanh toán trực tuyến VNPay."

    if ctrl_class == "NotificationController":
        if http == "GET": return "Lấy danh sách thông báo của tài khoản đang đăng nhập."
        if http == "PUT" or http == "PATCH": return "Đánh dấu một hoặc toàn bộ thông báo là đã đọc."
        return "Quản lý thông báo người dùng."

    if ctrl_class == "ProductController":
        if http == "GET" and "{" in u: return "Lấy thông tin chi tiết sản phẩm thời trang kèm các biến thể (SKU, màu, size)."
        if http == "GET": return "Tra cứu danh sách sản phẩm (tìm kiếm, lọc theo giá/danh mục, phân trang)."
        if http == "POST": return "Thêm mới sản phẩm thời trang và thiết lập các biến thể ban đầu."
        if http == "PUT": return "Cập nhật thông tin chung, giá gốc, danh mục của sản phẩm."
        if http == "DELETE": return "Xóa hoặc vô hiệu hóa sản phẩm."
        return "Quản lý thông tin sản phẩm thời trang."

    if ctrl_class == "ProductImageUploadController":
        return "Tải lên hình ảnh sản phẩm lên dịch vụ lưu trữ đám mây Cloudinary."

    if ctrl_class == "ProductStatisticsController":
        return "Thống kê số lượng, doanh thu và các chỉ số kinh doanh theo sản phẩm."

    if ctrl_class == "ReturnRequestAdminController":
        if "approve" in m: return "Quản trị viên phê duyệt phiếu yêu cầu hoàn trả hàng của khách."
        if "reject" in m: return "Quản trị viên từ chối phiếu yêu cầu hoàn trả kèm lý do."
        if "inspect" in m: return "Cập nhật kết quả kiểm định hàng hoàn thực tế tại kho."
        if "refund" in m: return "Thực hiện lệnh hoàn tiền cho khách hàng sau khi kiểm định đạt chuẩn."
        if "sla" in m: return "Kiểm tra danh sách các yêu cầu trả hàng sắp quá hạn SLA."
        if http == "GET" and "{" in u: return "Xem chi tiết biên bản yêu cầu hoàn trả của khách hàng."
        if http == "GET": return "Lấy danh sách toàn bộ phiếu hoàn trả hàng (hỗ trợ lọc trạng thái)."
        return "Quản trị quy trình xử lý yêu cầu đổi/trả hàng."

    if ctrl_class == "ReturnRequestController":
        if http == "POST": return "Khách hàng tạo mới một phiếu yêu cầu hoàn trả sản phẩm kèm hình ảnh minh chứng."
        if http == "GET" and ("my" in u or "users" in u): return "Khách hàng xem danh sách các phiếu hoàn trả của chính mình."
        if http == "GET" and "{" in u: return "Khách hàng xem chi tiết tiến độ xử lý phiếu hoàn trả."
        if "cancel" in m: return "Khách hàng tự hủy yêu cầu hoàn trả khi chưa được tiếp nhận xử lý."
        return "Khách hàng thao tác trên phiếu hoàn trả hàng."

    if ctrl_class == "ReturnRequestGhnWebhookController":
        return "Tiếp nhận Webhook thông báo hành trình bưu kiện hàng hoàn từ Giao Hàng Nhanh (GHN)."

    if ctrl_class == "ReturnRequestStatisticsController":
        return "Báo cáo thống kê số lượng đơn hoàn trả, tỷ lệ đổi trả và phân tích nguyên nhân."

    if ctrl_class.startswith("ProductReview"):
        if http == "POST": return "Gửi đánh giá nhận xét và chấm điểm sao cho sản phẩm đã mua."
        if http == "GET": return "Lấy danh sách các nhận xét, đánh giá của sản phẩm."
        if http == "DELETE": return "Xóa đánh giá không phù hợp."
        return "Quản lý đánh giá và hình ảnh nhận xét sản phẩm."

    if ctrl_class == "GhnController":
        if "province" in u: return "Lấy danh mục các tỉnh/thành phố trực tiếp từ API Giao Hàng Nhanh."
        if "ward" in u: return "Lấy danh mục các phường/xã theo mã tỉnh từ API Giao Hàng Nhanh."
        if "fee" in u or "preview" in u: return "Tính trước cước phí vận chuyển và thời gian giao hàng dự kiến."
        return "Tích hợp dịch vụ vận chuyển Giao Hàng Nhanh."

    if ctrl_class.startswith("SpecialOffer"):
        if http == "GET": return "Truy vấn thông tin các chương trình khuyến mãi đặc biệt và sản phẩm áp dụng."
        if http == "POST": return "Tạo đợt khuyến mãi mới hoặc thêm sản phẩm vào chương trình."
        if http == "PUT": return "Cập nhật thời hạn hoặc mức giảm giá của chương trình khuyến mãi."
        if http == "DELETE": return "Kết thúc chương trình khuyến mãi hoặc gỡ bỏ sản phẩm."
        return "Quản lý chương trình khuyến mãi theo đợt."

    if ctrl_class == "UserAddressController":
        if http == "GET": return "Lấy danh sách sổ địa chỉ nhận hàng của người dùng."
        if http == "POST": return "Thêm một địa chỉ nhận hàng mới vào sổ địa chỉ."
        if http == "PUT" and "default" in u: return "Thiết lập địa chỉ chỉ định làm địa chỉ nhận hàng mặc định."
        if http == "PUT": return "Cập nhật thông tin chi tiết của một địa chỉ nhận hàng."
        if http == "DELETE": return "Xóa một địa chỉ nhận hàng khỏi tài khoản."
        return "Quản lý sổ địa chỉ giao hàng."

    if ctrl_class == "UserBehaviorController":
        return "Ghi nhận sự kiện hành vi tương tác của người dùng (đẩy vào hàng đợi Redis)."

    if ctrl_class == "UserController":
        if http == "GET" and "info" in u: return "Lấy thông tin hồ sơ của người dùng hiện tại đang đăng nhập."
        if http == "PUT" and "info" in u: return "Cập nhật thông tin cá nhân của người dùng hiện tại."
        if http == "PUT" and "change-password" in u: return "Đổi mật khẩu người dùng (yêu cầu mật khẩu cũ)."
        if http == "POST" and "avatar" in u: return "Tải lên và cập nhật ảnh đại diện người dùng lên Cloudinary."
        if http == "GET" and "{" in u: return "Quản trị viên xem thông tin chi tiết một người dùng theo ID."
        if http == "GET": return "Quản trị viên lấy danh sách toàn bộ người dùng (hỗ trợ phân trang, lọc)."
        if http == "POST": return "Quản trị viên khởi tạo tài khoản người dùng mới."
        if http == "PUT" and "{" in u: return "Quản trị viên cập nhật thông tin, trạng thái (khóa/mở khóa) người dùng."
        if http == "DELETE": return "Quản trị viên xóa mềm tài khoản người dùng."
        return "Quản lý tài khoản người dùng và thông tin cá nhân."

    if ctrl_class == "UserPreferenceController":
        return "Lưu trữ và truy xuất thông tin sở thích thời trang phục vụ cá nhân hóa giao diện."

    if ctrl_class == "VoucherController":
        if "available" in u: return "Lấy danh sách các mã giảm giá công khai đang có hiệu lực trong hệ thống."
        if "claim" in u: return "Khách hàng lưu mã giảm giá vào Ví Voucher cá nhân."
        if "wallet" in u or "my" in u: return "Khách hàng xem danh sách mã giảm giá đang sở hữu trong ví."
        if http == "POST": return "Quản trị viên tạo mới mã giảm giá với các hạn mức và điều kiện áp dụng."
        if http == "PUT": return "Quản trị viên điều chỉnh thông tin hoặc thời hạn sử dụng của mã giảm giá."
        if http == "DELETE": return "Quản trị viên vô hiệu hóa hoặc xóa mã giảm giá."
        if http == "GET": return "Quản trị viên xem danh sách toàn bộ mã giảm giá trong hệ thống."
        return "Quản lý hệ thống mã giảm giá (Voucher)."

    return f"Thực hiện thao tác {http} tương ứng với chức năng {method_name}."

p("# 4.1. Backend")
p()

# ==============================================================================
# 4.1.1 Cấu trúc Backend
# ==============================================================================
p("## 4.1.1. Cấu trúc Backend")
p()
p("Toàn bộ mã nguồn phía máy chủ (Backend) của hệ thống được tổ chức trong thư mục `src/main/java/iuh/fit/fashionwebsite` theo cấu trúc gói (package) phân tách theo trách nhiệm nghiệp vụ và tầng kiến trúc. Cây thư mục cấp cao tối đa 3 cấp được biểu diễn như sau:")
p()
p("```text")
p("src/main/java/iuh/fit/fashionwebsite/")
p("├── FashionWebsiteApplication.java")
p("├── client/")
p("│   └── ghn/                    # Tích hợp HTTP Client đối tác Giao Hàng Nhanh (GHN)")
p("├── config/                     # Cấu hình Spring Security, Redis, Cloudinary, AI, CORS, InitData")
p("├── controller/                 # Tiếp nhận HTTP Request và STOMP Message từ Client")
p("│   ├── ai/                     # API Trợ lý tư vấn AI và User Understanding")
p("│   ├── auth/                   # API Xác thực, đăng nhập, cấp token, khôi phục mật khẩu")
p("│   ├── cart/                   # API Quản lý giỏ hàng và đồng bộ sản phẩm")
p("│   ├── category/               # API Quản lý cây danh mục sản phẩm")
p("│   ├── chat/                   # API và WebSocket STOMP tư vấn trực tuyến (Live Chat)")
p("│   ├── checkout/               # API Đơn hàng, thanh toán VNPay, phương thức thanh toán")
p("│   ├── notification/           # API Quản lý và đánh dấu thông báo người dùng")
p("│   ├── product/                # API Quản lý sản phẩm, biến thể, hình ảnh và thống kê")
p("│   ├── returns/                # API Đổi/trả hàng dành cho khách hàng và quản trị viên")
p("│   ├── review/                 # API Đánh giá sản phẩm và phản hồi khách hàng")
p("│   ├── shipping/               # API Vận chuyển, tính phí và đồng bộ đơn vị giao hàng")
p("│   ├── specialoffer/           # API Quản lý chương trình khuyến mãi đặc biệt")
p("│   ├── user/                   # API Người dùng, địa chỉ giao hàng, hành vi và sở thích")
p("│   └── voucher/                # API Mã giảm giá (Voucher) và Ví Voucher cá nhân")
p("├── dto/                        # Đối tượng truyền dữ liệu (Data Transfer Objects)")
p("│   ├── internal/               # DTO nội bộ phục vụ hàng đợi xử lý sự kiện ngầm")
p("│   ├── request/                # DTO đóng gói tham số đầu vào kèm validation (@Valid)")
p("│   ├── response/               # DTO chuẩn hóa kết quả phản hồi gửi về Client")
p("│   └── voucher/                # DTO chuyên biệt cho phân hệ khuyến mãi, mã giảm giá")
p("├── entity/                     # Các thực thể dữ liệu ánh xạ quan hệ ORM (JPA/Hibernate)")
p("├── enums/                      # Các kiểu liệt kê định nghĩa trạng thái, vai trò, phân loại")
p("├── event/                      # Định nghĩa sự kiện ứng dụng và Listener xử lý thời gian thực")
p("├── exception/                  # Cơ chế quản lý lỗi tập trung, mã lỗi nghiệp vụ và Global Handler")
p("├── mapper/                     # Tầng chuyển đổi qua lại giữa Entity và DTO (MapStruct)")
p("├── repository/                 # Giao diện truy vấn dữ liệu kế thừa Spring Data JPA")
p("├── security/                   # Giải mã JWT (CustomJwtDecoder), phân quyền và bảo mật WebSocket")
p("├── service/                    # Tầng thực thi nghiệp vụ cốt lõi (Business Logic Layer)")
p("├── util/                       # Các hàm tiện ích bổ trợ (Mã hóa, định dạng, sinh mã giao dịch)")
p("├── validator/                  # Annotation và Validator tùy chỉnh kiểm tra tính hợp lệ dữ liệu")
p("└── worker/                     # Bộ xử lý tác vụ nền định kỳ (Write-Behind Cache qua Redis)")
p("```")
p()
p("*Bảng 4.1: Tổng hợp các package chính trong Backend và vai trò nghiệp vụ*")
p()
p("| Package | Vai trò | Lớp tiêu biểu |")
p("| :--- | :--- | :--- |")
p("| `client.ghn` | Đóng gói HTTP REST Client gọi dịch vụ vận chuyển Giao Hàng Nhanh (GHN). | `GhnClient` |")
p("| `config` | Cấu hình hạ tầng: Spring Security, CORS, Redis, Cloudinary, AI Gemini, nạp dữ liệu mẫu ban đầu. | `SecurityConfig`, `RedisConfig`, `CloudinaryConfig`, `AiConfig`, `InitData` |")
p("| `controller` | Tiếp nhận và điều phối HTTP RESTful Request và STOMP Message, ánh xạ DTO đầu vào và gọi Service xử lý. | `AuthenticationController`, `ProductController`, `OrderController`, `ChatWsController` |")
p("| `dto` | Định nghĩa các hợp đồng dữ liệu (Data Contracts) đầu vào và đầu ra giữa Frontend và Backend. | `AuthenticationRequest`, `OrderCreationRequest`, `ApiResponse`, `UserResponse` |")
p("| `entity` | Ánh xạ trực tiếp các bảng quan hệ trong cơ sở dữ liệu MariaDB thông qua JPA/Hibernate. | `User`, `Product`, `ProductVariant`, `Order`, `ReturnRequest`, `Voucher` |")
p("| `enums` | Tập hợp các kiểu hằng số liệt kê chuẩn hóa trạng thái đơn hàng, phương thức thanh toán, quyền hạn. | `OrderStatus`, `PaymentStatus`, `RoleUser`, `ReturnRequestStatus`, `TokenType` |")
p("| `event` | Định nghĩa các sự kiện nghiệp vụ và lắng nghe sự kiện để đồng bộ dữ liệu hoặc gửi thông báo thời gian thực. | `OrderStatusChangedEvent`, `StockChangedEvent`, `RealtimeEventListener` |")
p("| `exception` | Quản lý ngoại lệ tập trung toàn ứng dụng, chuẩn hóa mã lỗi phản hồi qua HTTP. | `GlobalExceptionHandler`, `AppException`, `ErrorCode` |")
p("| `mapper` | Tự động hóa quá trình ánh xạ hai chiều giữa Entity và DTO tại thời điểm biên dịch bằng MapStruct. | `UserMapper`, `ProductMapper`, `OrderMapper`, `ReturnRequestMapper` |")
p("| `repository` | Cung cấp các thao tác CRUD và truy vấn cơ sở dữ liệu dựa trên Spring Data JPA và JPQL. | `UserRepository`, `ProductRepository`, `OrderRepository`, `InvalidatedTokenRepository` |")
p("| `security` | Xử lý kiểm tra chữ ký token JWT, kiểm tra danh sách token bị thu hồi và trích xuất quyền người dùng. | `CustomJwtDecoder`, `WsSecurityUtils` |")
p("| `service` | Đảm nhận xử lý toàn bộ logic nghiệp vụ, giao dịch cơ sở dữ liệu (`@Transactional`) và tích hợp dịch vụ. | `AuthenticationService`, `OrderService`, `ProductService`, `ReturnRequestService` |")
p("| `util` | Cung cấp các phương thức tiện ích hỗ trợ tính toán vector AI, tạo mã đơn hàng, tạo URL thanh toán VNPay. | `VectorUtils`, `VNPayUtil`, `StyleDetector`, `AppUtil` |")
p("| `validator` | Chứa các Annotation và bộ xử lý kiểm tra hợp lệ dữ liệu tùy biến cho các trường nghiệp vụ đặc thù. | `RequiredUUID`, `ValidDateOfBirth`, `ValidImageFile` |")
p("| `worker` | Chạy tác vụ nền định kỳ, thực hiện rút dữ liệu hàng đợi từ Redis và ghi hàng loạt xuống cơ sở dữ liệu. | `UserBehaviorBatchWorker` |")
p()

# ==============================================================================
# 4.1.2 Công nghệ và cấu hình
# ==============================================================================
p("## 4.1.2. Công nghệ và cấu hình")
p()
p("Dự án được xây dựng trên nền tảng **Java 21 LTS** và **Spring Boot 4.1.0** (cùng Spring AI 2.0.1). Danh mục các công nghệ và thư viện cốt lõi khai báo trong tệp `pom.xml` được tổng hợp trong Bảng 4.2.")
p()
p("*Bảng 4.2: Danh mục công nghệ và thư viện cốt lõi từ pom.xml*")
p()
p("| Công nghệ / Thư viện | Phiên bản | Mục đích sử dụng |")
p("| :--- | :--- | :--- |")
p("| `Java Development Kit (JDK)` | 21 | Môi trường thực thi ngôn ngữ Java phiên bản hỗ trợ dài hạn (LTS). |")
p("| `Spring Boot Starter WebMVC` | 4.1.0 | Khung phát triển ứng dụng web RESTful API đa tầng trên nền Spring MVC. |")
p("| `Spring Boot Starter Security` | 4.1.0 | Bảo mật hệ thống, quản lý cơ chế xác thực và phân quyền truy cập endpoint. |")
p("| `Spring Boot OAuth2 Resource Server` | 4.1.0 | Cấu hình ứng dụng đóng vai trò Resource Server xác thực Access Token JWT. |")
p("| `Spring Boot Starter Data JPA` | 4.1.0 | Quản lý tầng truy cập dữ liệu quan hệ, tích hợp Hibernate ORM. |")
p("| `MariaDB Java Client` | Tự động (Spring Boot) | Trình điều khiển kết nối cơ sở dữ liệu quan hệ MariaDB. |")
p("| `Spring Boot Starter Data Redis` | 4.1.0 | Quản lý kết nối bộ đệm Redis và xử lý hàng đợi sự kiện hành vi người dùng. |")
p("| `Spring Boot Starter WebSocket` | 4.1.0 | Cung cấp giao thức truyền thông hai chiều thời gian thực STOMP qua WebSocket. |")
p("| `Spring Boot Starter Validation` | 4.1.0 | Kiểm tra tính hợp lệ của tham số đầu vào (Hibernate Validator). |")
p("| `Spring Boot Starter Mail` | 4.1.0 | Dịch vụ gửi email thông báo và mã khôi phục mật khẩu qua giao thức SMTP. |")
p("| `Spring Boot Starter RestClient` | 4.1.0 | HTTP Client đồng bộ hiện đại để tích hợp API Giao Hàng Nhanh (GHN). |")
p("| `Spring AI Google GenAI & Embedding` | 2.0.1 | Tích hợp mô hình AI Google Gemini (chat tư vấn) và Gemini Text Embedding. |")
p("| `MapStruct & Processor` | 1.6.3 | Trình biên dịch tạo mã tự động ánh xạ dữ liệu giữa Entity và DTO. |")
p("| `Cloudinary HTTP5` | 2.0.0 | Thư viện tích hợp lưu trữ, quản lý và tối ưu hóa hình ảnh tải lên đám mây. |")
p("| `Project Lombok` | Tự động (Spring Boot) | Tự động sinh mã getter, setter, constructor, builder qua annotations. |")
p("| `H2 Database` | Tự động (Scope test) | Cơ sở dữ liệu trong bộ nhớ phục vụ chạy kiểm thử tự động (Unit Test). |")
p()
p("Toàn bộ các thông số nhạy cảm và cấu hình theo môi trường được tách biệt khỏi mã nguồn và quản lý thông qua biến môi trường nạp từ tệp `.env` (theo khuôn mẫu `.env.example`). Bảng 4.3 chi tiết các nhóm biến môi trường của hệ thống.")
p()
p("*Bảng 4.3: Danh mục các nhóm biến môi trường trong hệ thống*")
p()
p("| Nhóm cấu hình | Tên biến môi trường | Ý nghĩa và mô tả |")
p("| :--- | :--- | :--- |")
p("| **Cơ sở dữ liệu** | `DB_URL` | Đường dẫn kết nối JDBC đến cơ sở dữ liệu MariaDB. |")
p("| | `DB_USERNAME` | Tên người dùng quản trị cơ sở dữ liệu. |")
p("| | `DB_PASSWORD` | Mật khẩu truy cập cơ sở dữ liệu. |")
p("| **Bảo mật JWT** | `JWT_SIGNER_KEY` | Khóa bí mật đối xứng HMAC-SHA512 (tối thiểu 64 byte) dùng để ký và xác minh token. |")
p("| | `JWT_ISSUER` | Đơn vị định danh phát hành token (claim `iss`), mặc định là `fashion-website`. |")
p("| **Kiểm soát CORS** | `CORS_ALLOWED_ORIGINS` | Danh sách các tên miền Frontend được phép gửi yêu cầu gọi API (ví dụ: `http://localhost:5173`). |")
p("| **Dữ liệu mẫu** | `SEED_ENABLED` | Cờ bật/tắt tự động khởi tạo dữ liệu mẫu ban đầu (`InitData`) khi khởi động ứng dụng. |")
p("| | `SEED_DEFAULT_PASSWORD` | Mật khẩu mặc định gán cho các tài khoản người dùng mẫu khi seed. |")
p("| **Lưu trữ Cloudinary** | `CLOUDINARY_CLOUD_NAME` | Tên không gian lưu trữ tài nguyên trên dịch vụ đám mây Cloudinary. |")
p("| | `CLOUDINARY_API_KEY` | Khóa API công khai dùng để xác thực quyền tải ảnh lên Cloudinary. |")
p("| | `CLOUDINARY_API_SECRET` | Khóa bí mật của tài khoản Cloudinary để ký yêu cầu tải dữ liệu. |")
p("| **Dịch vụ Email** | `MAIL_HOST`, `MAIL_PORT` | Địa chỉ máy chủ (ví dụ `smtp.gmail.com`) và cổng gửi mail SMTP (587). |")
p("| | `MAIL_USERNAME`, `MAIL_PASSWORD` | Tài khoản và mật khẩu ứng dụng Gmail (App Password 16 ký tự) dùng để gửi thư. |")
p("| | `MAIL_FROM_NAME` | Tên hiển thị người gửi trong hòm thư của khách hàng. |")
p("| **Google OAuth2** | `GOOGLE_CLIENT_ID` | Mã định danh ứng dụng Google Client ID dùng để xác thực đăng nhập Google. |")
p("| **Trí tuệ nhân tạo (AI)** | `GEMINI_API_KEY` | Khóa API dịch vụ Google Gemini lấy từ Google AI Studio. |")
p("| | `GEMINI_MODEL` | Tên mô hình ngôn ngữ lớn xử lý hội thoại (ví dụ: `gemini-3.5-flash-lite`). |")
p("| | `GEMINI_EMBEDDING_MODEL` | Tên mô hình vector hóa văn bản (ví dụ: `text-embedding-004`). |")
p("| | `GEMINI_EMBEDDING_DIMENSIONS`| Số chiều vector đặc trưng văn bản sinh ra từ mô hình (mặc định: `768`). |")
p("| **Vận chuyển GHN** | `GHN_BASE_URL` | Địa chỉ máy chủ cổng giao tiếp API của đơn vị Giao Hàng Nhanh. |")
p("| | `GHN_TOKEN`, `GHN_SHOP_ID` | Mã định danh dịch vụ và mã cửa hàng định danh trên hệ sinh thái GHN. |")
p("| **Bộ đệm Redis** | `REDIS_HOST`, `REDIS_PORT` | Địa chỉ máy chủ và cổng kết nối đến cụm nhớ đệm Redis (mặc định `localhost:6379`). |")
p("| **Cổng thanh toán VNPay**| `PAY_URL`, `TMN_CODE`, `SECRET_KEY` | Địa chỉ cổng thanh toán, mã định danh website (Merchant) và khóa bí mật băm dữ liệu VNPay. |")
p("| | `RETURN_URL`, `FRONTEND_PAYMENT_RESULT_URL` | URL nhận kết quả phản hồi thanh toán từ máy chủ VNPay và URL điều hướng Frontend. |")
p()

# ==============================================================================
# 4.1.3 Kiến trúc phân tầng
# ==============================================================================
p("## 4.1.3. Kiến trúc phân tầng")
p()
p("Backend được thiết kế chặt chẽ theo mô hình **Kiến trúc Phân tầng (Layered Architecture)**, phân định độc lập các lớp chức năng:")
p()
p("1. **Tầng Trình bày (Presentation Layer - Controllers):**")
p("   - Đảm nhiệm vai trò cửa ngõ tiếp nhận các yêu cầu HTTP/HTTPS từ Client và tin nhắn STOMP từ WebSocket.")
p("   - Sử dụng các Annotation như `@RestController`, `@RequestMapping`, `@PreAuthorize` để phân luồng và kiểm soát quyền truy cập.")
p("   - Không trực tiếp chứa logic nghiệp vụ; Controller tiếp nhận dữ liệu đầu vào dưới dạng **Request DTO**, kích hoạt kiểm tra hợp lệ (`@Valid`), sau đó gọi các hàm tương ứng tại tầng Service.")
p()
p("2. **Tầng Truyền dữ liệu và Chuyển đổi (DTO & Mapper):**")
p("   - **DTO (Data Transfer Object):** Đóng gói dữ liệu gửi lên và trả về, che giấu các trường thông tin nhạy cảm của Entity (như mật khẩu, khóa bí mật) và ngăn chặn hiện tượng Over-posting.")
p("   - **MapStruct Mappers:** Hoạt động tại thời điểm biên dịch (Compile-time), tự động sinh mã chuyển đổi qua lại giữa Entity và DTO mà không gây suy giảm hiệu năng do phản chiếu (Reflection).")
p()
p("3. **Tầng Nghiệp vụ (Business Logic Layer - Services):**")
p("   - Là trái tim của hệ thống, hiện thực hóa toàn bộ các quy tắc nghiệp vụ: tính giá trị đơn hàng, áp dụng voucher, quản lý vòng đời yêu cầu trả hàng, tích hợp thanh toán VNPay, kết nối đơn vị vận chuyển GHN và sinh gợi ý sản phẩm qua AI.")
p("   - Quản lý tính toàn vẹn của giao dịch cơ sở dữ liệu thông qua annotation `@Transactional` (hỗ trợ rollback tự động khi phát sinh ngoại lệ).")
p("   - Giao tiếp với tầng bất đồng bộ thông qua `ApplicationEventPublisher` nhằm tách rời các tác vụ gửi thông báo và dọn dẹp bộ nhớ.")
p()
p("4. **Tầng Truy cập Dữ liệu (Data Access Layer - Repositories):**")
p("   - Kế thừa giao diện `JpaRepository` của Spring Data JPA, cung cấp sẵn các phương thức CRUD chuẩn mực và cho phép mở rộng bằng các truy vấn tùy biến dựa trên JPQL hoặc Native SQL.")
p("   - Thực hiện tương tác với MariaDB thông qua cơ chế quản lý vòng đời thực thể của Hibernate ORM.")
p()
p("5. **Tầng Thực thể Dữ liệu (Entity Layer):**")
p("   - Đại diện cho các bảng dữ liệu trong cơ sở dữ liệu quan hệ, được chú thích bởi `@Entity`, `@Table` cùng các mối quan hệ ánh xạ khóa ngoại (`@ManyToOne`, `@OneToMany`, `@ManyToMany`).")
p()
p("Luồng xử lý dữ liệu chuẩn qua các tầng được trực quan hóa trong Hình 4.1.")
p()
p("![Sơ đồ kiến trúc phân tầng Backend](images/4_1_kien_truc_phan_tang.png)")
p()
p("*Hình 4.1: Sơ đồ kiến trúc phân tầng hệ thống Backend*")
p()

# ==============================================================================
# 4.1.4 Mô hình dữ liệu
# ==============================================================================
p("## 4.1.4. Mô hình dữ liệu")
p()
p("Hệ thống cơ sở dữ liệu được xây dựng trên MariaDB với 33 thực thể JPA, bảo đảm tính toàn vẹn tham chiếu và chuẩn hóa dữ liệu. Bảng 4.4 liệt kê chi tiết các thực thể chính, bảng ánh xạ và mối quan hệ ràng buộc.")
p()
p("*Bảng 4.4: Danh mục thực thể (Entity) và quan hệ liên kết trong cơ sở dữ liệu*")
p()
p("| Thực thể (Entity) | Bảng CSDL | Mô tả chức năng | Quan hệ chính |")
p("| :--- | :--- | :--- | :--- |")
p("| `User` | `users` | Lưu trữ thông tin tài khoản người dùng, vai trò, trạng thái và mật khẩu đã băm. | `@OneToMany` UserAddress, Cart, Order, ProductReview, UserVoucher |")
p("| `UserAddress` | `user_addresses` | Sổ địa chỉ nhận hàng của người dùng, bao gồm thông tin tỉnh/thành, quận/huyện, phường/xã. | `@ManyToOne` User |")
p("| `UserAiProfile` | `user_ai_profiles` | Lưu trữ hồ sơ gu thẩm mỹ, sở thích và vector đặc trưng của người dùng do AI phân tích. | `@OneToOne` User |")
p("| `UserBehavior` | `user_behaviors` | Ghi vết các sự kiện tương tác của khách hàng (xem sản phẩm, thêm giỏ, mua hàng). | Lưu khóa ngoại `user_id`, `product_id` (ghi theo lô) |")
p("| `InvalidatedToken` | `invalidated_tokens` | Danh sách các token (JTI) đã bị đăng xuất hoặc thu hồi nhằm ngăn chặn sử dụng lại. | Khóa chính là chuỗi UUID `id` (JTI của JWT) |")
p("| `PasswordResetToken` | `password_reset_tokens` | Lưu mã số tạm thời (OTP) và thời hạn phục vụ quy trình khôi phục mật khẩu. | Lưu `email` và chuỗi token ngẫu nhiên |")
p("| `Category` | `categories` | Cây danh mục sản phẩm thời trang, hỗ trợ phân cấp cha - con nhiều tầng. | `@ManyToOne` Category (parent), `@OneToMany` Category (sub-categories), Product |")
p("| `Product` | `products` | Thông tin tổng quan của sản phẩm thời trang (mã sản phẩm, tên, mô tả, giá gốc, danh mục). | `@ManyToOne` Category, `@OneToMany` ProductVariant, ProductImage, ProductReview |")
p("| `ProductVariant` | `product_variants` | Chi tiết từng phiên bản sản phẩm theo màu sắc, kích cỡ, giá bán lẻ, số lượng kho và kích thước đóng gói. | `@ManyToOne` Product, `@OneToMany` CartItem, OrderItem |")
p("| `ProductImage` | `product_images` | Lưu trữ URL hình ảnh sản phẩm được lưu trên Cloudinary và chỉ số thứ tự hiển thị. | `@ManyToOne` Product |")
p("| `ProductAiMetadata` | `product_ai_metadata` | Chứa dữ liệu vector nhúng (Embedding Vector 768 chiều) của sản phẩm để AI tìm kiếm tương đồng. | `@OneToOne` Product |")
p("| `Cart` | `carts` | Giỏ hàng cá nhân của người dùng lưu trữ trạng thái các món hàng đang dự định mua. | `@OneToOne` User, `@OneToMany` CartItem |")
p("| `CartItem` | `cart_items` | Từng mục hàng trong giỏ, gắn liền với một biến thể sản phẩm và số lượng đặt. | `@ManyToOne` Cart, `@ManyToOne` ProductVariant |")
p("| `Order` | `orders` | Đơn hàng mua sắm, lưu mã đơn hàng, địa chỉ giao hàng, tổng tiền, trạng thái đơn và vận đơn GHN. | `@ManyToOne` User, `@OneToMany` OrderItem, PaymentTransaction, ReturnRequest |")
p("| `OrderItem` | `order_items` | Chi tiết từng sản phẩm trong đơn hàng cùng giá bán tại thời điểm chốt đơn. | `@ManyToOne` Order, `@ManyToOne` ProductVariant |")
p("| `OrderCodeSequence` | `order_code_sequence` | Bảng quản lý cấp phát số thứ tự tăng dần tự động phục vụ sinh mã đơn hàng chuẩn định dạng. | Khóa chính lưu ngày và giá trị tuần tự hiện tại |")
p("| `PaymentMethod` | `payment_methods` | Danh mục các hình thức thanh toán được hỗ trợ (COD, VNPAY, Chuyển khoản ngân hàng). | Độc lập, được tham chiếu bởi các giao dịch |")
p("| `PaymentTransaction` | `payment_transactions` | Bản ghi nhật ký các giao dịch thanh toán hoặc hoàn tiền qua cổng thanh toán VNPay / COD. | `@ManyToOne` Order |")
p("| `ReturnRequest` | `return_requests` | Phiếu yêu cầu hoàn trả hàng của khách hàng theo quy trình kiểm tra chất lượng và hoàn tiền. | `@ManyToOne` Order, `@OneToMany` ReturnRequestItem, ReturnRequestImage |")
p("| `ReturnRequestItem` | `return_request_items` | Chi tiết các món hàng và số lượng khách hàng yêu cầu hoàn trả trong phiếu. | `@ManyToOne` ReturnRequest, `@ManyToOne` OrderItem |")
p("| `ReturnRequestImage` | `return_request_images` | Hình ảnh/video bằng chứng tình trạng sản phẩm do khách hàng cung cấp khi yêu cầu hoàn trả. | `@ManyToOne` ReturnRequest |")
p("| `ReturnRequestHoliday` | `return_request_holidays` | Danh sách các ngày nghỉ lễ để thuật toán tính hạn chót xử lý SLA loại trừ ngày nghỉ. | Bảng độc lập lưu ngày và mô tả dịp lễ |")
p("| `Voucher` | `vouchers` | Thông tin mã giảm giá, hình thức giảm (phần trăm/số tiền), hạn mức tối đa, điều kiện đơn tối thiểu. | `@OneToMany` UserVoucher, VoucherUsage |")
p("| `UserVoucher` | `user_vouchers` | Ví voucher của khách hàng, lưu trữ các voucher khách hàng đã thu thập về tài khoản. | `@ManyToOne` User, `@ManyToOne` Voucher |")
p("| `VoucherUsage` | `voucher_usages` | Ghi vết việc sử dụng mã giảm giá trên từng đơn hàng nhằm khống chế số lượt sử dụng tối đa. | `@ManyToOne` User, `@ManyToOne` Voucher, `@ManyToOne` Order |")
p("| `SpecialOffer` | `special_offers` | Chương trình khuyến mãi theo đợt áp dụng giảm giá trực tiếp trên danh sách sản phẩm chỉ định. | `@OneToMany` SpecialOfferProduct |")
p("| `SpecialOfferProduct` | `special_offer_products` | Danh sách sản phẩm được áp dụng mức giá chiết khấu trong chương trình khuyến mãi. | `@ManyToOne` SpecialOffer, `@ManyToOne` Product |")
p("| `ProductReview` | `product_reviews` | Nhận xét và điểm số đánh giá (sao) của khách hàng sau khi nhận hàng thành công. | `@ManyToOne` User, `@ManyToOne` Product, `@OneToMany` ProductReviewImage |")
p("| `ProductReviewImage` | `product_review_images` | Ảnh thực tế khách hàng đính kèm khi đánh giá chất lượng sản phẩm. | `@ManyToOne` ProductReview |")
p("| `Notification` | `notifications` | Thông báo gửi tới tài khoản người dùng về trạng thái đơn hàng, hoàn trả hoặc khuyến mãi. | Lưu `username`, mã định danh đối tượng liên quan |")
p("| `ChatMessage` | `chat_messages` | Nội dung tin nhắn hội thoại tư vấn trực tuyến giữa khách hàng và nhân viên hỗ trợ. | Lưu `sender_id`, `receiver_id`, nội dung và thời gian |")
p()
p("Toàn bộ các trạng thái và định danh nghiệp vụ được khống chế bằng 19 kiểu liệt kê (Enum) nhằm loại trừ hoàn toàn việc sử dụng chuỗi tự do (Hardcoded Strings). Bảng 4.5 tổng hợp các enum cốt lõi trong hệ thống.")
p()
p("*Bảng 4.5: Danh mục các kiểu liệt kê (Enums) và ý nghĩa nghiệp vụ*")
p()
p("| Tên Enum | Danh sách giá trị | Ý nghĩa nghiệp vụ |")
p("| :--- | :--- | :--- |")
p("| `RoleUser` | `ADMIN`, `STAFF`, `CUSTOMER` | Phân quyền vai trò người dùng trong hệ thống. |")
p("| `StatusUser` | `ACTIVE`, `INACTIVE`, `BLOCKED` | Trạng thái hoạt động của tài khoản người dùng. |")
p("| `TokenType` | `ACCESS`, `REFRESH` | Phân loại token JWT: Token truy cập ngắn hạn hoặc Token làm mới dài hạn. |")
p("| `OrderStatus` | `PENDING_PAYMENT`, `PROCESSING`, `SHIPPING`, `DELIVERED`, `CANCELLED`, `RETURNED` | Vòng đời trạng thái xử lý của đơn đặt hàng. |")
p("| `PaymentStatus` | `PENDING`, `PENDING_COD`, `PAID`, `FAILED`, `REFUNDED` | Trạng thái thanh toán của đơn hàng qua các cổng. |")
p("| `ReturnRequestStatus` | `PENDING_APPROVAL`, `WAITING_FOR_RETURN_DELIVERY`, `INSPECTING`, `WAITING_CUSTOMER_FEEDBACK`, `WAITING_REFUND`, `REFUNDED`, `REJECTED`, `CANCELLED` | Quy trình quản lý yêu cầu hoàn trả hàng 8 bước. |")
p("| `ReturnRequestType` | `RETURN` | Phân loại yêu cầu: Hoàn trả sản phẩm. |")
p("| `NotificationType` | `ORDER_STATUS`, `RETURN_REQUEST`, `PROMOTION`, `SYSTEM` | Phân loại tin nhắn thông báo đẩy đến người dùng. |")
p("| `DiscountType` | `PERCENTAGE`, `FIXED_AMOUNT` | Cơ chế giảm giá của voucher: Theo phần trăm (%) hoặc Số tiền cố định (VNĐ). |")
p("| `AddressType` | `HOME`, `OFFICE`, `OTHER` | Phân loại địa chỉ nhận hàng của người dùng. |")
p("| `Gender` | `MALE`, `FEMALE`, `OTHER` | Giới tính của người dùng. |")
p("| `ChatRole` | `CUSTOMER`, `ADMIN` | Vai trò của người gửi trong phiên hội thoại tư vấn trực tuyến. |")
p("| `BehaviorType` | `VIEW`, `DWELL_15S`, `SELECT_VARIANT`, `ADD_TO_CART`, `PURCHASE`, `REMOVE_FROM_CART` | Các hành vi tương tác của người dùng phục vụ mô hình học máy gợi ý sản phẩm. |")
p("| `ShippingProvider` | `GHN` | Đơn vị cung cấp dịch vụ giao vận được tích hợp trong hệ thống. |")
p()
p("Mô hình thực thể liên kết (ERD) thể hiện mối quan hệ giữa các phân hệ cốt lõi được mô tả trong Hình 4.2.")
p()
p("![Sơ đồ thực thể liên kết ERD](images/4_1_erd.png)")
p()
p("*Hình 4.2: Sơ đồ thực thể liên kết (ERD) các bảng cốt lõi của hệ thống*")
p()

# ==============================================================================
# 4.1.5 Bảo mật và xác thực
# ==============================================================================
p("## 4.1.5. Bảo mật và xác thực")
p()
p("Hệ thống bảo mật được xây dựng theo mô hình **Resource Server** chuẩn hóa dựa trên **Spring Security (OAuth2 Resource Server)** và thư viện **Nimbus JOSE + JWT**, kế thừa và tóm tắt từ tài liệu `docs/security/SECURITY.md`.")
p()
p("### 1. Luồng đăng nhập và cấp phát cặp Token")
p()
p("Hệ thống áp dụng cơ chế xác thực kép phân tách rõ rệt giữa Access Token và Refresh Token:")
p("1. Khi người dùng gửi yêu cầu đăng nhập (`POST /auth/login`), hệ thống kiểm tra mật khẩu đã băm bằng `BCryptPasswordEncoder(cost=10)`.")
p("2. Sau khi xác thực danh tính thành công, `AuthenticationService` cấp phát đồng thời một cặp token:")
p("   - **Access Token:** Có thời hạn sống rất ngắn (**15 phút** = 900 giây), chứa thông tin định danh và vai trò người dùng trong claim `scope`. Access Token được dùng để đính kèm trong header `Authorization: Bearer <token>` khi gọi các API tài nguyên.")
p("   - **Refresh Token:** Có thời hạn sống dài hạn (**7 ngày** = 604.800 giây), chỉ chứa định danh người dùng và ID ngẫu nhiên `jti`, được lưu trữ an toàn tại Client và chỉ gửi duy nhất tới endpoint `POST /auth/refresh`.")
p("3. **Cơ chế xoay vòng Refresh Token (Refresh Token Rotation):** Mỗi lần gọi `POST /auth/refresh`, Refresh Token cũ sẽ bị thu hồi ngay lập tức (lưu vào bảng `invalidated_tokens`), đồng thời máy chủ cấp phát một cặp Access Token và Refresh Token hoàn toàn mới. Nếu một Refresh Token đã bị thu hồi bị sử dụng lại (dấu hiệu tấn công Replay Attack), hệ thống sẽ từ chối và vô hiệu hóa phiên đăng nhập.")
p()
p("### 2. Cấu trúc Payload của JWT Claims")
p()
p("Toàn bộ token JWT được ký bằng thuật toán đối xứng an toàn cao **HMAC-SHA512** với khóa bí mật đọc từ biến môi trường `JWT_SIGNER_KEY` (tối thiểu 64 byte). Bảng 4.6 mô tả chi tiết các claim tiêu chuẩn và claim tùy biến trong token.")
p()
p("*Bảng 4.6: Cấu trúc các Claim trong JWT Payload*")
p()
p("| Claim | Tên đầy đủ | Kiểu dữ liệu | Mô tả chi tiết |")
p("| :--- | :--- | :--- | :--- |")
p("| `sub` | Subject | `String` | Tên đăng nhập (`username`) của người dùng đại diện cho chủ thể xác thực. |")
p("| `iss` | Issuer | `String` | Đơn vị phát hành token, cấu hình từ biến môi trường `JWT_ISSUER` (mặc định: `fashion-website`). |")
p("| `iat` | Issued At | `NumericDate` | Dấu thời gian (Unix timestamp tính bằng giây) xác định thời điểm tạo token. |")
p("| `exp` | Expiration Time | `NumericDate` | Dấu thời gian hết hạn của token (sau 15 phút với Access Token, 7 ngày với Refresh Token). |")
p("| `jti` | JWT ID | `String (UUID)` | Mã định danh duy nhất của từng token, dùng để tra cứu trạng thái thu hồi trong cơ sở dữ liệu. |")
p("| `type` | Token Type | `String` | Phân loại mục đích sử dụng của token: nhận giá trị `ACCESS` hoặc `REFRESH`. |")
p("| `scope` | Authorities | `String` | Danh sách vai trò của người dùng (ví dụ `CUSTOMER` hoặc `ADMIN`), chỉ xuất hiện trong Access Token. |")
p()
p("### 3. Cơ chế xác thực trong CustomJwtDecoder")
p()
p("Lớp `CustomJwtDecoder` hiện thực hóa giao diện `JwtDecoder` của Spring Security, trực tiếp can thiệp vào quy trình kiểm tra từng request gửi đến:")
p("1. **Kiểm tra định dạng:** Trích xuất chuỗi token từ header `Authorization`, loại bỏ tiền tố `Bearer `.")
p("2. **Xác minh chữ ký và thời hạn:** Sử dụng `NimbusJwtDecoder` với khóa bí mật `HmacSHA512` để kiểm tra tính toàn vẹn chữ ký số, thời hạn `exp`, `nbf` và đơn vị phát hành `iss` khớp với cấu hình hệ thống.")
p("3. **Kiểm tra loại Token (Token Type Enforcement):** Bắt buộc claim `type` phải bằng `ACCESS`. Nếu Client cố tình gửi Refresh Token để truy cập API tài nguyên, hệ thống lập tức quăng ngoại lệ `BadJwtException(\"Invalid token type: ACCESS token required\")`.")
p("4. **Kiểm tra danh sách vô hiệu hóa (Blacklist Check):** Lấy giá trị `tokenId` (`jti`) và thực hiện truy vấn `invalidatedTokenRepository.existsById(tokenId)`. Do tra cứu trực tiếp theo khóa chính trên bảng `invalidated_tokens`, tốc độ phản hồi đạt mức mili-giây, đảm bảo khi người dùng đăng xuất (`POST /auth/logout`), token bị vô hiệu hóa ngay lập tức mà không cần chờ hết hạn 15 phút.")
p()
p("### 4. Cơ chế phân quyền và kiểm soát Endpoint")
p()
p("- **Ánh xạ quyền (`JwtAuthenticationConverter`):** Claim `scope` trong JWT (ví dụ `CUSTOMER`) được tiền tố hóa thành `ROLE_CUSTOMER` để tương thích hoàn toàn với hệ thống `GrantedAuthority` của Spring Security, cho phép sử dụng annotation `@PreAuthorize(\"hasRole('ADMIN')\")` trên các phương thức Controller.")
p("- **Bộ phân giải `BearerTokenResolver` tùy biến:** Bỏ qua việc trích xuất token đối với các đường dẫn `/auth/**`, `/ws/**` và Webhook, giải quyết dứt điểm lỗi Client bị kẹt mã lỗi 401 khi token cũ hết hạn trong lúc đang truy cập trang đăng nhập hoặc yêu cầu cấp lại token.")
p("- **Phân loại endpoint:**")
p("  - *Công khai (Public):* Các API đăng nhập, đăng ký, refresh token (`/auth/**`), cổng thanh toán callback (`/payment/**`), Webhook giao vận (`/returns/webhooks/**`), xem danh sách và chi tiết sản phẩm/danh mục (`GET /products/**`, `GET /categories/**`), xem voucher khả dụng (`GET /vouchers/available`), danh mục hành chính (`GET /shipping/**`).")
p("  - *Yêu cầu xác thực (Authenticated):* Mọi API còn lại đều yêu cầu Access Token hợp lệ; các thao tác quản trị yêu cầu quyền `hasRole('ADMIN')` hoặc `hasAnyRole('ADMIN', 'STAFF')`.")
p()

# ==============================================================================
# 4.1.6 Danh sách API
# ==============================================================================
p("## 4.1.6. Danh sách API")
p()
p("Toàn bộ hệ thống Backend cung cấp 31 Controller đảm nhiệm tiếp nhận các yêu cầu HTTP RESTful và thông điệp STOMP qua WebSocket. Dưới đây là bảng đặc tả chi tiết của từng Controller, liệt kê đầy đủ Phương thức (Method), Đường dẫn (URL), Phân quyền truy cập và Mô tả chức năng nghiệp vụ tương ứng theo đúng mã nguồn thực tế.")
p()

table_idx = 7
for ctrl in controllers:
    c_name = ctrl["class"]
    c_base = ctrl["base_url"]
    endpoints = ctrl["endpoints"]
    
    p(f"### 4.1.6.{table_idx - 6}. Controller: `{c_name}`")
    p()
    p(f"- **Vai trò:** Điều phối các yêu cầu API thuộc phân hệ `{c_name.replace('Controller', '')}`, đường dẫn cơ sở: `{c_base if c_base else '/'}`.")
    p(f"- **Vị trí tệp:** `{ctrl['rel_path']}`")
    p()
    p(f"*Bảng 4.{table_idx}: Danh sách API thuộc `{c_name}`*")
    p()
    p("| Method | URL | Quyền truy cập | Mô tả chức năng |")
    p("| :--- | :--- | :--- | :--- |")
    
    if not endpoints:
        p("| *(Không có)* | *(Trống)* | - | Controller hỗ trợ WebSocket hoặc bộ lọc nội bộ. |")
    else:
        for ep in endpoints:
            http = ep["http"]
            url = ep["url"]
            preauth = ep["preauth"]
            if "hasRole('ADMIN')" in preauth:
                auth_str = "`ADMIN`"
            elif "hasAnyRole('ADMIN', 'STAFF')" in preauth or "hasAnyRole('STAFF', 'ADMIN')" in preauth:
                auth_str = "`ADMIN`, `STAFF`"
            elif "hasRole('CUSTOMER')" in preauth:
                auth_str = "`CUSTOMER`"
            elif "permitAll" in preauth or "Public" in preauth:
                auth_str = "Công khai (Public)"
            else:
                auth_str = f"`{preauth}`" if preauth != "Mặc định (SecurityConfig)" else "Yêu cầu đăng nhập (Authenticated)"
            
            desc = describe_endpoint(c_name, http, url, ep["method"])
            p(f"| `{http}` | `{url}` | {auth_str} | {desc} |")
    
    p()
    table_idx += 1

# ==============================================================================
# 4.1.7 Event, Worker và tích hợp bên ngoài
# ==============================================================================
p("## 4.1.7. Event, Worker và tích hợp bên ngoài")
p()
p("### 1. Cơ chế Event và Xử lý Bất đồng bộ (Application Events)")
p()
p("Để đảm bảo tính liên kết lỏng (Loose Coupling) và tối ưu hóa thời gian phản hồi của các giao dịch nghiệp vụ cốt lõi, hệ thống ứng dụng mô hình phát hành và lắng nghe sự kiện của Spring Framework (`ApplicationEventPublisher`):")
p()
p("- **`OrderStatusChangedEvent`:** Phát hành khi trạng thái đơn hàng thay đổi (ví dụ chuyển từ `PROCESSING` sang `SHIPPING`). Được lắng nghe bởi `RealtimeEventListener` thông qua `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` để gửi thông báo đẩy (`NotificationService`) đến khách hàng ngay sau khi giao dịch cơ sở dữ liệu đã commit thành công.")
p("- **`StockChangedEvent`:** Phát sinh khi có biến động tồn kho (do đặt hàng, hủy đơn hoặc kiểm kê kho). Listener sẽ gửi thông điệp STOMP trực tiếp tới topic WebSocket `/topic/products/{productId}/stock` để toàn bộ các trình duyệt đang xem sản phẩm đó tự động cập nhật số lượng tồn tức thì mà không cần tải lại trang.")
p("- **`ReturnRequestCreatedEvent` & `ReturnRequestStatusChangedEvent`:** Quản lý vòng đời phiếu trả hàng. Khi khách tạo yêu cầu, sự kiện tự động kích hoạt tạo thông báo chuông cho khách hàng và thông báo khẩn tới toàn bộ nhân viên/quản trị viên trên topic `/topic/admin/returns`.")
p()
p("### 2. Bộ xử lý tác vụ nền và Hàng đợi Redis (Background Workers)")
p()
p("- **`UserBehaviorBatchWorker` (Mô hình Write-Behind Cache):**")
p("  - Khi hàng triệu lượt tương tác của khách hàng (xem sản phẩm, thêm giỏ hàng, chọn biến thể) xảy ra, việc ghi trực tiếp vào cơ sở dữ liệu quan hệ MariaDB sẽ gây nghẽn cổ chai I/O.")
p("  - Hệ thống sử dụng Redis List (`queue:user_behaviors`) làm bộ đệm hàng đợi siêu tốc. `UserBehaviorBatchWorker` được kích hoạt định kỳ mỗi 3 giây (`@Scheduled(fixedDelay = 3000)`), thực hiện rút tối đa 100 sự kiện từ Redis và thực thi lệnh **Bulk Batch Insert** xuống bảng `user_behaviors` chỉ trong một câu lệnh JDBC (`jdbcTemplate.batchUpdate`) duy nhất.")
p("- **Hệ thống Lập lịch định kỳ (Schedulers):**")
p("  - `ReturnRequestSlaScheduler`: Quét định kỳ kiểm tra các phiếu trả hàng vi phạm thời hạn cam kết SLA xử lý để tự động cảnh báo nhân viên.")
p("  - `ReturnRequestCustomerFollowUpScheduler`: Tự động gửi email/thông báo nhắc nhở khách hàng sau 3 ngày và đánh giá sau 30 ngày nếu khách chưa phản hồi phương án hoàn tiền.")
p("  - `InvalidatedTokenCleanup`: Chạy định kỳ vào ban đêm để quét và xóa sạch các token đã hết hạn lưu trong bảng `invalidated_tokens`, giữ cho kích thước bảng luôn nhỏ gọn và tốc độ tra cứu luôn đạt mức tối đa.")
p()
p("### 3. Tích hợp Dịch vụ Bên ngoài (External Integrations)")
p()
p("Hệ thống tích hợp 4 dịch vụ trực tuyến phục vụ vận hành thương mại điện tử chuyên nghiệp:")
p()
p("1. **Giao Hàng Nhanh (GHN Express - `client.ghn.GhnClient`):**")
p("   - Tích hợp qua `RestClient` đồng bộ với giao thức REST API v3 của GHN.")
p("   - Truy vấn danh mục hành chính chuẩn: Tỉnh/Thành phố (`/v3/master-data/province/all`), Phường/Xã (`/v3/master-data/ward/all-by-province-id`).")
p("   - Tự động tính trước cước phí và thời gian giao hàng (`/v2/shipping-order/preview`), tự động đẩy vận đơn GHN khi chuyển đơn sang trạng thái vận chuyển.")
p("2. **Cổng thanh toán VNPay (`util.VNPayUtil`):**")
p("   - Tạo chuỗi tham số mã hóa bảo mật HMAC-SHA512 để sinh URL chuyển hướng người dùng sang cổng thanh toán ngân hàng/QR VNPay.")
p("   - Tiếp nhận xử lý kết quả tức thời tại `/payment/vn-pay-ipn` và `/payment/vn-pay-callback` để cập nhật trạng thái thanh toán `PAID` an toàn tuyệt đối.")
p("3. **Lưu trữ đám mây Cloudinary (`service.cloudinary.CloudinaryService`):**")
p("   - Đảm nhận toàn bộ tác vụ tải lên và lưu trữ hình ảnh sản phẩm, ảnh đại diện tài khoản và ảnh bằng chứng hàng hoàn trả với khả năng tự động nén và tối ưu hóa CDN.")
p("4. **Trí tuệ nhân tạo Google Gemini AI (`service.ai.AiService`):**")
p("   - Tích hợp mô hình ngôn ngữ lớn `gemini-3.5-flash-lite` phục vụ hội thoại tư vấn gu thời trang cá nhân hóa.")
p("   - Tích hợp mô hình `text-embedding-004` (768 chiều) nhằm vector hóa ngữ nghĩa sản phẩm và hành vi khách hàng, hỗ trợ công cụ tìm kiếm và gợi ý thông minh.")
p()

# ==============================================================================
# 4.1.8 Validate và xử lý ngoại lệ
# ==============================================================================
p("## 4.1.8. Validate và xử lý ngoại lệ")
p()
p("### 1. Các Validator tùy biến (Custom Validators)")
p()
p("Bên cạnh các annotation tiêu chuẩn của Hibernate Validator (`@NotNull`, `@NotBlank`, `@Size`, `@Min`, `@Email`), hệ thống xây dựng 3 Annotation kiểm tra nghiệp vụ đặc thù:")
p()
p("- **`@RequiredUUID` / `RequiredUUIDValidator`:** Đảm bảo chuỗi tham số gửi lên bắt buộc phải đúng định dạng chuẩn UUID (RFC 4122), ngăn chặn các cuộc tấn công chèn chuỗi bất thường vào định danh đối tượng.")
p("- **`@ValidDateOfBirth` / `ValidDateOfBirthValidator`:** Kiểm tra ngày sinh của người dùng phải nằm trong quá khứ và thỏa mãn điều kiện độ tuổi tối thiểu theo quy định (từ 13 tuổi trở lên).")
p("- **`@ValidImageFile` / `ValidImageFileValidator`:** Kiểm tra tệp tin tải lên (MultipartFile) phải thuộc danh sách định dạng ảnh hợp lệ (`image/jpeg`, `image/png`, `image/webp`) và không vượt quá dung lượng tối đa cho phép (10MB).")
p()
p("### 2. Cơ chế xử lý ngoại lệ toàn cục (Global Exception Handling)")
p()
p("Toàn bộ ngoại lệ phát sinh trong quá trình xử lý được đánh chặn tập trung tại lớp `GlobalExceptionHandler` chú thích bởi `@RestControllerAdvice`. Cơ chế này loại bỏ hoàn toàn việc sử dụng khối `try-catch` thủ công trong các Controller, bảo đảm tính nhất quán của cấu trúc phản hồi HTTP.")
p()
p("Định dạng phản hồi lỗi chuẩn tắc gửi về cho Client có cấu trúc JSON như sau:")
p()
p("```json")
p("{")
p('  "code": 400,')
p('  "message": "Tên đăng nhập hoặc mật khẩu không chính xác",')
p('  "data": null')
p("}")
p("```")
p()
p("### 3. Bảng mã lỗi nghiệp vụ chuẩn hóa (Business Error Codes)")
p()
p(f"Bảng 4.{table_idx} tổng hợp các mã lỗi nghiệp vụ chính được định nghĩa trong `ErrorCode` và các lớp ngoại lệ con.")
p()
p(f"*Bảng 4.{table_idx}: Danh mục các mã lỗi chuẩn hóa trong hệ thống*")
p()
p("| Mã lỗi (Code) | Tên định danh Enum | HTTP Status | Thông điệp mô tả lỗi |")
p("| :--- | :--- | :--- | :--- |")

for ec in summary["exceptions"]["error_codes"]:
    p(f"| `{ec['code']}` | `{ec['name']}` | `{ec['status']}` | {ec['message']} |")

p()
table_idx += 1

# ==============================================================================
# 4.1.9 Công cụ hỗ trợ và dữ liệu mẫu
# ==============================================================================
p("## 4.1.9. Công cụ hỗ trợ và dữ liệu mẫu")
p()
p("Để hỗ trợ quá trình phát triển, kiểm thử tích hợp và chuyển đổi dữ liệu khi nâng cấp hệ thống, dự án xây dựng bộ công cụ tự động hóa và kho dữ liệu mẫu chuẩn:")
p()
p("### 1. Công cụ chuyển đổi dữ liệu mẫu (`tools/update_import_demo.py`)")
p()
p("Tệp kịch bản Python `tools/update_import_demo.py` có nhiệm vụ tự động đọc bản sao lưu dữ liệu gốc (`demo-data/import-demo.sql.bak`) và biên dịch thành tệp SQL hoàn chỉnh (`demo-data/import-demo.sql`) tương thích 100% với phiên bản kiến trúc mới:")
p()
p("- **Bổ sung kích thước vận chuyển:** Tự động phân tích giá bán của hơn 830 biến thể sản phẩm (`product_variants`) để tính toán trọng lượng (`weight`), chiều dài (`length`), chiều rộng (`width`), chiều cao (`height`) chuẩn theo quy chuẩn bưu kiện GHN (ví dụ: sản phẩm giá trên 400.000 VNĐ gán kích thước 500g, 32x24x4cm; sản phẩm dưới 150.000 VNĐ gán 100g, 18x14x2cm).")
p("- **Tự động sinh mã vận đơn:** Quét 300 bản ghi đơn hàng (`orders`), tự động gắn nhà vận chuyển `GHN` và sinh chuỗi mã bưu tá `tracking_code` (ví dụ `GHN20261112001`).")
p("- **Khởi tạo dữ liệu giao dịch thanh toán:** Chuyển đổi 313 bản ghi giao dịch (`payment_transactions`), tự động bổ sung trường `request_id` và URL thanh toán VNPay tương ứng (`pay_url`).")
p("- **Cập nhật ràng buộc kiểm tra toàn vẹn:** Bổ sung điều kiện kiểm tra hợp lệ các trường kích thước đóng gói không được rỗng (`IS NOT NULL`) trong kịch bản kiểm thử dữ liệu.")
p()
p("### 2. Thư mục dữ liệu mẫu (`demo-data/`)")
p()
p("Thư mục `demo-data/` chứa toàn bộ tài nguyên dữ liệu hạt giống (Seed Data) sẵn sàng đưa vào môi trường kiểm thử:")
p()
p("- **`import-demo.sql` (Kích thước ~2.56 MB):** Kịch bản SQL hoàn chỉnh chứa dữ liệu đầy đủ của toàn bộ các bảng: tài khoản quản trị, danh mục thời trang đa cấp, hàng trăm mẫu áo/quần cùng biến thể màu sắc, kích cỡ, tồn kho, đơn đặt hàng mẫu và lịch sử giao dịch.")
p("- **`provinces.json` (11.4 KB):** Dữ liệu mẫu danh mục toàn bộ 63 Tỉnh/Thành phố của Việt Nam theo chuẩn mã định danh GHN.")
p("- **`wards.json` (506.6 KB):** Dữ liệu mẫu danh mục Phường/Xã chi tiết phục vụ cơ chế tự động điền địa chỉ giao hàng mượt mà.")
p()

# ==============================================================================
# Điểm cần xác nhận
# ==============================================================================
p("## Điểm cần xác nhận")
p()
p("Dưới đây là danh sách các nội dung kỹ thuật phát hiện trong mã nguồn cần được người quản trị dự án xác nhận thêm trước khi xuất bản bản nghiệm thu chính thức:")
p()
p("| STT | Tệp tin liên quan | Nội dung cần xác nhận |")
p("| :---: | :--- | :--- |")

points_to_confirm = [
    ("docs/security/SECURITY.md (dòng 88)", "Kế hoạch mở rộng: Khi hệ thống mở rộng quy mô lớn (high-scale), có thể cân nhắc chuyển bảng `invalidated_tokens` từ MariaDB sang Redis để chuyển hoàn toàn sang cơ chế in-memory."),
    ("src/main/resources/application.properties (dòng 64)", "Thông số retry của Spring AI: `spring.ai.retry.max-attempts=1` hiện đang đặt bằng 1, cần xác nhận nếu môi trường production yêu cầu tăng số lần retry khi Gemini API bị gián đoạn mạng.")
]

for idx, (fpath, note) in enumerate(points_to_confirm, 1):
    p(f"| {idx} | `{fpath}` | {note} |")

p()

with open("docs/backend/BACKEND.md", "w", encoding="utf-8") as f:
    f.write("\n".join(lines))

print(f"Successfully generated complete docs/backend/BACKEND.md with {len(lines)} lines!")
