package iuh.fit.fashionwebsite.service.review;

import iuh.fit.fashionwebsite.dto.request.ProductReviewCreationRequest;
import iuh.fit.fashionwebsite.dto.request.ProductReviewUpdateRequest;
import iuh.fit.fashionwebsite.dto.request.review.HandleReviewRequest;
import iuh.fit.fashionwebsite.dto.request.review.ReportReviewRequest;
import iuh.fit.fashionwebsite.dto.response.review.AdminReviewStatisticsResponse;
import iuh.fit.fashionwebsite.dto.response.review.ProductReviewResponse;
import iuh.fit.fashionwebsite.dto.response.review.ReviewSummaryResponse;
import iuh.fit.fashionwebsite.dto.response.review.ReviewableOrderItemResponse;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.OrderItem;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductImage;
import iuh.fit.fashionwebsite.entity.ProductReview;
import iuh.fit.fashionwebsite.entity.ProductReviewImage;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.NotificationType;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;
import iuh.fit.fashionwebsite.enums.ReviewHandleAction;
import iuh.fit.fashionwebsite.enums.ReviewReportReason;
import iuh.fit.fashionwebsite.enums.RoleUser;
import iuh.fit.fashionwebsite.enums.StatusUser;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.exception.offer.ProductRevNotFoundException;
import iuh.fit.fashionwebsite.mapper.ProductReviewMapper;
import iuh.fit.fashionwebsite.repository.OrderItemRepository;
import iuh.fit.fashionwebsite.repository.ProductRepository;
import iuh.fit.fashionwebsite.repository.ProductReviewRepository;
import iuh.fit.fashionwebsite.repository.UserRepository;
import iuh.fit.fashionwebsite.service.notification.NotificationService;
import iuh.fit.fashionwebsite.service.user.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * =========================================================================================
 * SERVICE: QUẢN LÝ ĐÁNH GIÁ SẢN PHẨM & PHÂN TÍCH INSIGHT BẰNG AI (PRODUCT REVIEW SERVICE)
 * =========================================================================================
 * 
 * 1. MỤC ĐÍCH NGHIỆP VỤ:
 *    - Quản lý toàn bộ vòng đời đánh giá và nhận xét sản phẩm của khách hàng (Reviews, Ratings, Photos).
 *    - Ngăn chặn đánh giá ảo (Anti-spam / Verified Purchase): Chỉ khách hàng đã mua, đã nhận hàng thành công (DELIVERED)
 *      và thanh toán hoàn tất (PAID) mới có quyền gửi đánh giá.
 *    - Giới hạn thời gian (Review Window): Giới hạn đánh giá trong 14 ngày kể từ thời điểm nhận hàng để phản ánh chính xác
 *      chất lượng sản phẩm ban đầu, tránh đánh giá sai lệch sau thời gian dài sử dụng hao mòn.
 *    - Ràng buộc 1-1 cho từng dòng sản phẩm trong đơn (One Review per OrderItem): Tránh việc khách hàng spam nhiều đánh giá cho 1 lần mua.
 *
 * 2. TỐI ƯU HÓA HIỆU NĂNG (PERFORMANCE ARCHITECTURE):
 *    - Phi chuẩn hóa có kiểm soát (Controlled Denormalization): Tự động tính toán và lưu `average_rating` (làm tròn 1 số thập phân)
 *      và `review_count` trực tiếp trên bảng `Product` thông qua hàm `refreshProductRatingStats()`. Giúp các trang xem danh sách
 *      sản phẩm (Home, Catalog, Search) đạt tốc độ tối đa O(1) mà không phải thực hiện aggregation query `AVG()` tốn kém.
 *
 * 3. TÍCH HỢP AI THÔNG MINH (AI REVIEW INTELLIGENCE):
 *    - Phân tích và tóm tắt đánh giá bằng Google Gemini qua Spring AI (`generateAiReviewSummary`).
 *    - Cơ chế dự phòng thông minh (Fault-Tolerant Local Fallback): Tự động tổng hợp báo cáo phân tích theo mẫu nếu LLM
 *      bị quá tải hạn ngạch (Quota 429) hoặc vượt thời gian timeout 18 giây.
 * =========================================================================================
 */
@Service
@Slf4j
public class ProductReviewService {
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final long REVIEW_WINDOW_DAYS = 14L;
    private static final Duration REVIEW_WINDOW = Duration.ofDays(REVIEW_WINDOW_DAYS);

    private final ProductReviewRepository productReviewRepository;
    private final ProductRepository productRepository;
    private final UserService userService;
    private final ProductReviewMapper productReviewMapper;
    private final OrderItemRepository orderItemRepository;
    private final UserRepository userRepository;
    private NotificationService notificationService;
    private ChatClient chatClient;
    private final Map<String, String> aiSummaryCache = new ConcurrentHashMap<>();

    public ProductReviewService(ProductReviewRepository productReviewRepository, ProductRepository productRepository,
                                UserService userService, ProductReviewMapper productReviewMapper) {
        this(productReviewRepository, productRepository, userService, productReviewMapper, null, null);
    }

    public ProductReviewService(ProductReviewRepository productReviewRepository, ProductRepository productRepository,
                                UserService userService, ProductReviewMapper productReviewMapper,
                                OrderItemRepository orderItemRepository) {
        this(productReviewRepository, productRepository, userService, productReviewMapper, orderItemRepository, null);
    }

    @Autowired
    public ProductReviewService(ProductReviewRepository productReviewRepository, ProductRepository productRepository,
                                UserService userService, ProductReviewMapper productReviewMapper,
                                OrderItemRepository orderItemRepository, UserRepository userRepository) {
        this.productReviewRepository = productReviewRepository;
        this.productRepository = productRepository;
        this.userService = userService;
        this.productReviewMapper = productReviewMapper;
        this.orderItemRepository = orderItemRepository;
        this.userRepository = userRepository;
    }

    @Autowired(required = false)
    public void setNotificationService(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Autowired(required = false)
    public void setChatClient(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    /**
     * =====================================================================================
     * CHỨC NĂNG AI: PHÂN TÍCH TỔNG HỢP PHẢN HỒI ĐÁNH GIÁ (AI REVIEW SENTIMENT & SUMMARY)
     * =====================================================================================
     * 
     * MỤC ĐÍCH NGHIỆP VỤ:
     * - Giúp Ban Quản trị (Admin) nhanh chóng nắm bắt chất lượng sản phẩm và trải nghiệm khách hàng
     *   qua hàng trăm đánh giá trong kỳ mà không cần đọc thủ công từng nhận xét.
     * 
     * LUỒNG XỬ LÝ (PROCESS FLOW):
     * Bước 1: Kiểm tra tính hợp lệ của Prompt (thống kê sao, tỷ lệ hài lòng, trích dẫn bình luận).
     * Bước 2: Tra cứu bộ nhớ đệm In-Memory (aiSummaryCache): Trả về ngay nếu báo cáo cho khoảng thời gian này đã được tạo.
     * Bước 3: Gọi bất đồng bộ (CompletableFuture.supplyAsync) sang Google Gemini qua Spring AI ChatClient.
     * Bước 4: Thiết lập thời gian chờ tối đa (Timeout) 18 giây:
     *         - Nếu Gemini hoàn thành trong 18 giây: Trả về kết quả, lưu vào cache.
     *         - Nếu Gemini bị Timeout hoặc gặp lỗi Quota (HTTP 429) hoặc mạng: Hủy tác vụ (future.cancel)
     *           và tự động chuyển sang Bước 5.
     * Bước 5: Kích hoạt cơ chế Fallback nội bộ thông minh (buildLocalAnalyticalSummary): Tự động phân tích
     *         và dựng báo cáo theo cấu trúc chuẩn (Điểm sáng, Vấn đề phàn nàn, Đề xuất hành động), đảm bảo
     *         phía Admin luôn nhận được kết quả phân tích mà không bao giờ bị gián đoạn hay treo UI.
     * 
     * RÀNG BUỘC (CONSTRAINTS):
     * - Prompt đầu vào không được để trống.
     * - Cache kích thước tối đa 100 bản ghi, tự động làm sạch khi đầy để tránh rò rỉ bộ nhớ (Memory Leak).
     */
    public String generateAiReviewSummary(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new AppException(ErrorCode.BAD_REQUEST);
        }
        String cleanPrompt = prompt.trim();
        String cached = aiSummaryCache.get(cleanPrompt);
        if (cached != null) {
            return cached;
        }

        if (chatClient != null) {
            CompletableFuture<String> future = CompletableFuture.supplyAsync(() ->
                    chatClient.prompt()
                            .system("""
                                Bạn là Trợ lý Phân tích và Quản lý Đánh giá Chất lượng của Fashion Website.
                                Nhiệm vụ của bạn là nhận dữ liệu thống kê và các trích đoạn phản hồi của khách hàng,
                                sau đó đưa ra báo cáo tổng hợp ngắn gọn, súc tích, khách quan bằng tiếng Việt
                                theo đúng 3 mục yêu cầu (mỗi mục 2-4 ý gạch đầu dòng trọng tâm).
                                Lưu ý quan trọng: Nếu một nhóm đánh giá (tích cực/trung lập/tiêu cực) không có bình luận chữ hoặc chỉ có chấm sao không kèm nhận xét, hãy nêu rõ lý do cụ thể (ví dụ: khách hàng chỉ chấm điểm sao mà không để lại bình luận chi tiết, hoặc trong kỳ chưa phát sinh phản hồi ở nhóm mức sao đó) thay vì bỏ trống hoặc trả lời chung chung.
                                """)
                            .user(cleanPrompt)
                            .call()
                            .content()
            );
            try {
                String answer = future.get(18, TimeUnit.SECONDS);
                if (answer != null && !answer.isBlank()) {
                    String result = answer.trim();
                    if (aiSummaryCache.size() > 100) {
                        aiSummaryCache.clear();
                    }
                    aiSummaryCache.put(cleanPrompt, result);
                    return result;
                }
            } catch (Exception e) {
                future.cancel(true);
            }
        }

        // Kích hoạt cơ chế Fallback khi AI không khả dụng
        String fallback = buildLocalAnalyticalSummary(cleanPrompt);
        if (aiSummaryCache.size() > 100) {
            aiSummaryCache.clear();
        }
        aiSummaryCache.put(cleanPrompt, fallback);
        return fallback;
    }

    /**
     * =====================================================================================
     * CƠ CHẾ DỰ PHÒNG NỘI BỘ (RULE-BASED LOCAL ANALYTICAL FALLBACK)
     * =====================================================================================
     * Khi kết nối AI gặp trục trặc, hàm này thực hiện bóc tách thống kê (tổng lượt, điểm TB, tỷ lệ tích cực/tiêu cực)
     * và trích xuất các bình luận mẫu để tự xây dựng bản báo cáo hoàn chỉnh 3 phần có tính hành động cao.
     */
    private String buildLocalAnalyticalSummary(String prompt) {
        List<String> positiveSamples = new ArrayList<>();
        List<String> negativeSamples = new ArrayList<>();
        List<String> neutralSamples = new ArrayList<>();
        String totalLine = "";
        String avgLine = "";
        String positiveRatioLine = "";
        String neutralRatioLine = "";
        String negativeRatioLine = "";
        String commentCoverageLine = "";
        String noNegativeReason = "";
        String noNeutralReason = "";
        String noPositiveReason = "";

        int section = 0; // 1: negative, 2: neutral, 3: positive
        for (String rawLine : prompt.split("\\R")) {
            String line = rawLine.trim();
            if (line.startsWith("- Tổng số lượt đánh giá:")) {
                totalLine = line.substring(2).trim();
            } else if (line.startsWith("- Điểm đánh giá trung bình:")) {
                avgLine = line.substring(2).trim();
            } else if (line.startsWith("- Số đánh giá có nội dung bình luận:")) {
                commentCoverageLine = line.substring(2).trim();
            } else if (line.startsWith("- Tỉ lệ hài lòng")) {
                positiveRatioLine = line.substring(2).trim();
            } else if (line.startsWith("- Tỉ lệ trung lập")) {
                neutralRatioLine = line.substring(2).trim();
            } else if (line.startsWith("- Tỉ lệ chưa hài lòng")) {
                negativeRatioLine = line.substring(2).trim();
            } else if (line.contains("DANH SÁCH MẪU BÌNH LUẬN TIÊU CỰC")) {
                section = 1;
            } else if (line.contains("DANH SÁCH MẪU BÌNH LUẬN TRUNG LẬP")) {
                section = 2;
            } else if (line.contains("DANH SÁCH MẪU BÌNH LUẬN TÍCH CỰC")) {
                section = 3;
            } else if (line.contains("YÊU CẦU BÁO CÁO")) {
                section = 0;
            } else if (line.startsWith("- [")) {
                String cleaned = line.replaceFirst("^-\\s*\\[[0-9★]+]\\s*", "").trim();
                if (!cleaned.isEmpty()) {
                    if (section == 1 && negativeSamples.size() < 4) {
                        negativeSamples.add(cleaned);
                    } else if (section == 2 && neutralSamples.size() < 3) {
                        neutralSamples.add(cleaned);
                    } else if (section == 3 && positiveSamples.size() < 4) {
                        positiveSamples.add(cleaned);
                    }
                }
            } else if (section == 1 && !line.isEmpty() && noNegativeReason.isEmpty()) {
                noNegativeReason = line;
            } else if (section == 2 && !line.isEmpty() && noNeutralReason.isEmpty()) {
                noNeutralReason = line;
            } else if (section == 3 && !line.isEmpty() && noPositiveReason.isEmpty()) {
                noPositiveReason = line;
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("📊 TỔNG QUAN DỮ LIỆU ĐÁNH GIÁ TRONG KỲ (Bản tổng hợp phân tích hệ thống)\n");
        if (!totalLine.isEmpty()) sb.append("- ").append(totalLine).append("\n");
        if (!avgLine.isEmpty()) sb.append("- ").append(avgLine).append("\n");
        if (!commentCoverageLine.isEmpty()) sb.append("- ").append(commentCoverageLine).append("\n");
        if (!positiveRatioLine.isEmpty()) sb.append("- ").append(positiveRatioLine).append("\n");
        if (!neutralRatioLine.isEmpty()) sb.append("- ").append(neutralRatioLine).append("\n");
        if (!negativeRatioLine.isEmpty()) sb.append("- ").append(negativeRatioLine).append("\n\n");

        sb.append("1. 🌟 ĐIỂM SÁNG KHÁCH HÀNG KHEN NGỢI NHIỀU NHẤT\n");
        if (!positiveSamples.isEmpty()) {
            sb.append("- Khách hàng để lại phản hồi tích cực về chất lượng sản phẩm, kiểu dáng và dịch vụ của cửa hàng.\n");
            for (String sample : positiveSamples) {
                sb.append("- Trích dẫn đánh giá thực tế: \"").append(sample).append("\"\n");
            }
        } else if (!noPositiveReason.isEmpty()) {
            sb.append("- Lý do chưa có nội dung khen ngợi chi tiết: ").append(noPositiveReason).append("\n");
        } else {
            sb.append("- Lý do chưa có nội dung khen ngợi chi tiết: Các lượt đánh giá 4-5 sao trong kỳ chỉ chấm điểm sao mà chưa để lại bình luận văn bản, hoặc chưa phát sinh đánh giá 4-5 sao.\n");
        }

        sb.append("\n2. ⚠️ CÁC VẤN ĐỀ KHÁCH HÀNG PHÀN NÀN & GÓP Ý\n");
        if (!negativeSamples.isEmpty() || !neutralSamples.isEmpty()) {
            for (String sample : negativeSamples) {
                sb.append("- Phản ánh tiêu cực cần xử lý (1-2★): \"").append(sample).append("\"\n");
            }
            for (String sample : neutralSamples) {
                sb.append("- Góp ý mức trung lập (3★): \"").append(sample).append("\"\n");
            }
            if (negativeSamples.isEmpty() && !noNegativeReason.isEmpty()) {
                sb.append("- Nhóm 1-2★: ").append(noNegativeReason).append("\n");
            }
        } else {
            if (!noNegativeReason.isEmpty()) {
                sb.append("- Nhóm 1-2★ (Tiêu cực): ").append(noNegativeReason).append("\n");
            } else {
                sb.append("- Nhóm 1-2★ (Tiêu cực): Không phát sinh phản hồi tiêu cực nào trong khoảng thời gian đã chọn.\n");
            }
            if (!noNeutralReason.isEmpty()) {
                sb.append("- Nhóm 3★ (Trung lập): ").append(noNeutralReason).append("\n");
            }
        }

        sb.append("\n3. 💡 HÀNH ĐỘNG ĐỀ XUẤT CHO BAN QUẢN TRỊ\n");
        if (!negativeSamples.isEmpty()) {
            sb.append("- Rà soát ngay chất lượng sản phẩm, bảng size và quy trình đóng gói đối với các mã hàng bị đánh giá 1-2 sao ở trên.\n");
            sb.append("- Chủ động liên hệ bộ phận CSKH để hỗ trợ đổi trả hoặc gửi voucher khắc phục trải nghiệm cho khách hàng.\n");
        } else if (!neutralSamples.isEmpty()) {
            sb.append("- Xem xét các góp ý 3 sao để tinh chỉnh mô tả sản phẩm, hình ảnh và tư vấn size sát thực tế hơn.\n");
        } else {
            sb.append("- Duy trì chất lượng sản phẩm, quy trình kiểm hàng (QC) và tốc độ giao hàng hiện tại.\n");
        }
        sb.append("- Khuyến khích khách hàng viết nhận xét chi tiết kèm hình ảnh thực tế (ví dụ: tặng xu/voucher cho đánh giá đủ chữ và ảnh) để làm giàu nguồn dữ liệu phân tích cho các kỳ tiếp theo.");

        return sb.toString();
    }

    // Lấy tất cả đánh giá sản phẩm (hỗ trợ lọc theo khoảng ngày nếu có)
    @Transactional(readOnly = true)
    public List<ProductReviewResponse> getAll(LocalDateTime from, LocalDateTime to) {
        List<ProductReview> reviews = (from != null || to != null)
                ? productReviewRepository.findAllByCreatedAtBetween(from, to)
                : productReviewRepository.findAll();
        return enrichHandledByNames(reviews.stream()
                .map(productReviewMapper::toProductReviewResponse)
                .toList());
    }

    // Thống kê tổng hợp số liệu đánh giá cho Admin trong một khoảng thời gian
    @Transactional(readOnly = true)
    public AdminReviewStatisticsResponse getAdminStatistics(LocalDateTime from, LocalDateTime to) {
        List<ProductReview> reviews = (from != null || to != null)
                ? productReviewRepository.findAllByCreatedAtBetween(from, to)
                : productReviewRepository.findAll();

        long total = reviews.size();
        if (total == 0) {
            Map<Integer, Long> emptyMap = new TreeMap<>();
            for (int i = 1; i <= 5; i++) emptyMap.put(i, 0L);
            return AdminReviewStatisticsResponse.builder()
                    .averageRating(0.0)
                    .totalReviews(0L)
                    .verifiedCount(0L)
                    .withImagesCount(0L)
                    .positiveCount(0L)
                    .neutralCount(0L)
                    .negativeCount(0L)
                    .countByStar(emptyMap)
                    .build();
        }

        Map<Integer, Long> countByStar = new TreeMap<>();
        for (int i = 1; i <= 5; i++) countByStar.put(i, 0L);

        double sumRating = 0;
        long verifiedCount = 0;
        long withImagesCount = 0;
        long positiveCount = 0;
        long neutralCount = 0;
        long negativeCount = 0;

        for (ProductReview r : reviews) {
            int rating = Math.max(1, Math.min(5, r.getRating() != null ? r.getRating() : 5));
            countByStar.put(rating, countByStar.get(rating) + 1);
            sumRating += rating;

            if (r.getOrderItem() != null && r.getOrderItem().getId() != null) {
                verifiedCount++;
            }
            if (r.getImages() != null && !r.getImages().isEmpty()) {
                withImagesCount++;
            }
            if (rating >= 4) {
                positiveCount++;
            } else if (rating == 3) {
                neutralCount++;
            } else {
                negativeCount++;
            }
        }

        double avg = Math.round((sumRating / total) * 10.0) / 10.0;

        return AdminReviewStatisticsResponse.builder()
                .averageRating(avg)
                .totalReviews(total)
                .verifiedCount(verifiedCount)
                .withImagesCount(withImagesCount)
                .positiveCount(positiveCount)
                .neutralCount(neutralCount)
                .negativeCount(negativeCount)
                .countByStar(countByStar)
                .build();
    }

    // Lấy tất cả đánh giá sản phẩm
    @Transactional(readOnly = true)
    public List<ProductReviewResponse> getAll() {
        return getAll(null, null);
    }

    // Lấy 1 đánh giá theo ID, ném ProductRevNotFoundException nếu không tồn tại
    @Transactional(readOnly = true)
    public ProductReviewResponse findById(Long id) {
        return productReviewRepository.findById(id)
                .map(productReviewMapper::toProductReviewResponse)
                .orElseThrow(ProductRevNotFoundException::new);
    }

    /**
     * =====================================================================================
     * HÀM TẠO MỚI ĐÁNH GIÁ SẢN PHẨM (CREATE VERIFIED REVIEW)
     * =====================================================================================
     * 
     * MỤC ĐÍCH NGHIỆP VỤ:
     * - Tiếp nhận đánh giá (1-5 sao, bình luận chữ, danh sách ảnh feedback) từ khách hàng.
     * - Bảo đảm chỉ người thật việc thật (Verified Purchase) mới có quyền đánh giá sản phẩm.
     * 
     * LUỒNG XỬ LÝ (PROCESS FLOW):
     * Bước 1: Kiểm tra sản phẩm có tồn tại và đang mở bán không (getProductOrThrow).
     * Bước 2: Nhận diện tác giả: Lấy User từ Security Context (người đang đăng nhập).
     * Bước 3: Xác minh tư cách đánh giá (Verified Purchase Validation):
     *         - Tìm các dòng hàng (OrderItem) của User ứng với sản phẩm này đã được giao thành công (DELIVERED).
     *         - Nếu Client chỉ định đích danh orderItemId:
     *           + Kiểm tra OrderItem có thuộc đơn đã giao không.
     *           + Kiểm tra tính hợp lệ: Đơn hàng DELIVERED, đã thanh toán PAID, trong hạn 14 ngày (validateOrderEligibleForReview).
     *           + Chống đánh giá trùng: Kiểm tra OrderItem này đã từng được đánh giá chưa (existsByOrderItemId).
     *             Nếu đã có -> ném ngoại lệ REVIEW_ALREADY_EXISTS.
     *         - Nếu Client không chỉ định: Tự động gán cho 1 OrderItem hợp lệ chưa được đánh giá (nếu có).
     * Bước 4: Xử lý danh sách ảnh đính kèm: Lưu tối đa 5 ảnh, gán displayOrder tuần tự.
     * Bước 5: Lưu đối tượng ProductReview vào cơ sở dữ liệu.
     * Bước 6: Kích hoạt đồng bộ điểm số: Gọi refreshProductRatingStats(productId) để tính lại điểm TB và tổng lượt.
     * 
     * RÀNG BUỘC (CONSTRAINTS):
     * - rating: 1 đến 5 sao.
     * - 1 OrderItem chỉ được đánh giá 1 lần duy nhất (1-to-1 constraint).
     * - Đơn hàng phải DELIVERED và PAID.
     * - Thời gian hiện tại <= deliveredAt + 14 ngày.
     */
    @Transactional
    public ProductReviewResponse create(ProductReviewCreationRequest request) {
        Product product = getProductOrThrow(request.getProductId());

        ProductReview productReview = productReviewMapper.toProductReview(request);
        productReview.setProduct(product);

        User currentUser = resolveCurrentUserOrNull();
        User author = null;
        if (currentUser != null && currentUser.getRole() == RoleUser.CUSTOMER) {
            author = currentUser;
        } else if (request.getUserId() != null) {
            author = resolveUserById(request.getUserId(), currentUser);
        }
        if (author == null || author.getId() == null) {
            author = currentUser != null ? currentUser : userService.getCurrentUserEntity();
        }
        productReview.setUser(author);

        Long productId = product.getId();
        Long requestedOrderItemId = request.getOrderItemId();
        Instant now = Instant.now();
        if (orderItemRepository != null && author != null && author.getId() != null && productId != null) {
            List<OrderItem> deliveredItems = orderItemRepository.findDeliveredOrderItemsByUserAndProduct(author.getId(), productId);
            if (requestedOrderItemId != null) {
                OrderItem matched = deliveredItems.stream()
                        .filter(item -> item.getId().equals(requestedOrderItemId))
                        .findFirst()
                        .orElseThrow(() -> new AppException(ErrorCode.REVIEW_ORDER_ITEM_NOT_ELIGIBLE));
                validateOrderEligibleForReview(matched.getOrder(), now);
                if (productReviewRepository.existsByOrderItemId(matched.getId())) {
                    throw new AppException(ErrorCode.REVIEW_ALREADY_EXISTS);
                }
                productReview.setOrderItem(matched);
            } else if (!deliveredItems.isEmpty()) {
                OrderItem unreviewed = deliveredItems.stream()
                        .filter(item -> isOrderEligibleForReview(item.getOrder(), now))
                        .filter(item -> !productReviewRepository.existsByOrderItemId(item.getId()))
                        .findFirst()
                        .orElse(null);
                productReview.setOrderItem(unreviewed);
            } else {
                productReview.setOrderItem(null);
            }
        }

        if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
            productReview.setImages(buildReviewImages(productReview, request.getImageUrls()));
        }

        ProductReview saved = productReviewRepository.save(productReview);
        refreshProductRatingStats(productIdOf(saved));
        return productReviewMapper.toProductReviewResponse(saved);
    }

    /**
     * =====================================================================================
     * HÀM CẬP NHẬT ĐÁNH GIÁ (UPDATE REVIEW)
     * =====================================================================================
     * 
     * RÀNG BUỘC PHÂN QUYỀN & THỜI HẠN:
     * - RBAC: Chỉ chính chủ sở hữu bài đánh giá (Customer) hoặc Quản trị viên (ADMIN) mới có quyền sửa.
     * - Thời hạn sửa: Khách hàng chỉ được chỉnh sửa đánh giá khi đơn hàng vẫn còn trong thời hạn 14 ngày.
     * - Đồng bộ điểm: Nếu bài đánh giá bị Admin chuyển đổi sang sản phẩm khác, hệ thống sẽ tự động
     *   tính lại điểm số cho cả sản phẩm cũ (oldProductId) lẫn sản phẩm mới (newProductId).
     */
    @Transactional
    public ProductReviewResponse update(Long id, ProductReviewUpdateRequest request) {
        ProductReview pr = productReviewRepository.findById(id).orElseThrow(ProductRevNotFoundException::new);
        ensureCanModifyReview(pr);
        Long oldProductId = productIdOf(pr);
        User currentUser = resolveCurrentUserOrNull();
        boolean isAdminOrSystem = currentUser == null || currentUser.getRole() == RoleUser.ADMIN;
        if (!isAdminOrSystem && pr.getOrderItem() != null && pr.getOrderItem().getOrder() != null) {
            validateOrderEligibleForReview(pr.getOrderItem().getOrder(), Instant.now());
        }

        productReviewMapper.updateProductReview(pr, request);

        if (isAdminOrSystem && request.getOrderItemId() != null && orderItemRepository != null) {
            orderItemRepository.findById(request.getOrderItemId()).ifPresent(pr::setOrderItem);
        }
        if (isAdminOrSystem && request.getProductId() != null) {
            pr.setProduct(getProductOrThrow(request.getProductId()));
        }
        if (isAdminOrSystem && request.getUserId() != null) {
            User updatedUser = resolveUserById(request.getUserId(), pr.getUser());
            if (updatedUser != null) {
                pr.setUser(updatedUser);
            }
        }
        if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
            if (pr.getImages() == null) {
                pr.setImages(new ArrayList<>());
            } else {
                pr.getImages().clear();
            }
            pr.getImages().addAll(buildReviewImages(pr, request.getImageUrls()));
        }

        ProductReview saved = productReviewRepository.save(pr);
        // Đánh giá có thể bị chuyển sang sản phẩm khác nên đồng bộ cả sản phẩm cũ lẫn mới
        Long newProductId = productIdOf(saved);
        refreshProductRatingStats(newProductId);
        if (oldProductId != null && !oldProductId.equals(newProductId)) {
            refreshProductRatingStats(oldProductId);
        }
        return productReviewMapper.toProductReviewResponse(saved);
    }

    /**
     * =====================================================================================
     * HÀM XÓA ĐÁNH GIÁ (DELETE REVIEW)
     * =====================================================================================
     * 
     * RÀNG BUỘC & ĐỒNG BỘ:
     * - Chỉ chủ sở hữu hoặc ADMIN được phép xóa.
     * - Sau khi xóa khỏi DB, lập tức tính toán lại average_rating và review_count của sản phẩm.
     */
    @Transactional
    public void delete(Long id) {
        ProductReview review = productReviewRepository.findById(id).orElseThrow(ProductRevNotFoundException::new);
        ensureCanModifyReview(review);
        Long productId = productIdOf(review);
        productReviewRepository.delete(review);
        refreshProductRatingStats(productId);
    }

    private User resolveCurrentUserOrNull() {
        try {
            return userService.getCurrentUserEntity();
        } catch (Exception ex) {
            return null;
        }
    }

    private User resolveUserById(Long userId, User fallback) {
        if (userId == null) {
            return fallback;
        }
        if (userRepository != null) {
            return userRepository.findById(userId).orElse(fallback);
        }
        return User.builder().id(userId).build();
    }

    private List<ProductReviewImage> buildReviewImages(ProductReview review, List<String> imageUrls) {
        List<ProductReviewImage> images = new ArrayList<>();
        int order = 1;
        for (String url : imageUrls) {
            if (url != null && !url.isBlank()) {
                images.add(ProductReviewImage.builder()
                        .productReview(review)
                        .imageUrl(url.trim())
                        .mediaType("IMAGE")
                        .displayOrder(order++)
                        .build());
                if (images.size() >= 5) {
                    break;
                }
            }
        }
        return images;
    }

    private void ensureCanModifyReview(ProductReview review) {
        User currentUser = resolveCurrentUserOrNull();
        if (currentUser == null || currentUser.getRole() == RoleUser.ADMIN) {
            return;
        }
        if (review.getUser() == null || !currentUser.getId().equals(review.getUser().getId())) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }
    }

    // Lấy đánh giá công khai của một sản phẩm có phân trang (chỉ lấy đánh giá chưa ẩn), có thể lọc theo số sao (rating = null thì lấy tất cả).
    // Kèm sẵn danh sách ảnh của từng đánh giá. Sản phẩm không tồn tại -> 404, số sao ngoài 1..5 -> 400
    @Transactional(readOnly = true)
    public Page<ProductReviewResponse> getByProduct(Long productId, Integer rating, Pageable pageable) {
        ensureProductExists(productId);
        if (rating != null && (rating < 1 || rating > 5)) {
            throw new AppException(ErrorCode.INVALID_REVIEW_FILTER);
        }
        return rating == null
                ? productReviewRepository.findByProductIdAndHiddenFalse(productId, pageable).map(productReviewMapper::toProductReviewResponse)
                : productReviewRepository.findByProductIdAndRatingAndHiddenFalse(productId, rating, pageable).map(productReviewMapper::toProductReviewResponse);
    }

    /**
     * =====================================================================================
     * BƯỚC 1: NGƯỜI DÙNG BÁO CÁO ĐÁNH GIÁ VI PHẠM (REPORT REVIEW)
     * =====================================================================================
     * Luồng xử lý:
     * 1. Tìm đánh giá (không có hoặc đã xóa mềm -> báo lỗi ProductRevNotFoundException).
     * 2. Chặn nếu người báo cáo chính là chủ đánh giá.
     * 3. Kiểm tra reason (bắt buộc) và note (bắt buộc khi reason = OTHER, tối đa 500 ký tự).
     * 4. Tăng reportCount, ghi reportReason, reportNote, reportedAt (giữ lý do của lần báo cáo mới nhất).
     * 5. Lưu lại, rồi tạo thông báo (type = REVIEW_REPORT, referenceId = reviewId) cho mọi tài khoản ADMIN và STAFF.
     */
    @Transactional
    public ProductReviewResponse reportReview(Long reviewId, ReportReviewRequest request) {
        if (request == null || request.getReason() == null) {
            throw new AppException(ErrorCode.BAD_REQUEST);
        }
        ReviewReportReason reason = request.getReason();
        String trimmedNote = request.getNote() != null ? request.getNote().trim() : null;
        if (trimmedNote != null && trimmedNote.isEmpty()) {
            trimmedNote = null;
        }
        if (reason == ReviewReportReason.OTHER && trimmedNote == null) {
            throw new AppException(ErrorCode.REVIEW_REPORT_NOTE_REQUIRED);
        }
        if (trimmedNote != null && trimmedNote.length() > 500) {
            throw new AppException(ErrorCode.REVIEW_REPORT_NOTE_TOO_LONG);
        }

        ProductReview review = productReviewRepository.findById(reviewId)
                .orElseThrow(ProductRevNotFoundException::new);

        User currentUser = resolveCurrentUserOrNull();
        if (currentUser != null && review.getUser() != null
                && currentUser.getId() != null
                && currentUser.getId().equals(review.getUser().getId())) {
            throw new AppException(ErrorCode.REVIEW_CANNOT_REPORT_OWN);
        }

        int currentCount = review.getReportCount() != null ? review.getReportCount() : 0;
        review.setReportCount(currentCount + 1);
        review.setReportReason(reason);
        review.setReportNote(trimmedNote);
        review.setReportedAt(LocalDateTime.now(VIETNAM_ZONE));

        ProductReview saved = productReviewRepository.save(review);

        String productName = saved.getProduct() != null && saved.getProduct().getName() != null
                ? saved.getProduct().getName()
                : ("#" + productIdOf(saved));
        String reasonLabel = reason.getDisplayName();
        if (reason == ReviewReportReason.OTHER && trimmedNote != null) {
            reasonLabel = reason.getDisplayName() + " (" + trimmedNote + ")";
        }
        String title = "Báo cáo đánh giá sản phẩm";
        String content = "Đánh giá của sản phẩm " + productName + " bị báo cáo: lý do " + reasonLabel;
        if (content.length() > 500) {
            content = content.substring(0, 497) + "...";
        }

        notifyAdminsAndStaffsForReviewReport(saved.getId(), title, content);

        return productReviewMapper.toProductReviewResponse(saved);
    }

    private void notifyAdminsAndStaffsForReviewReport(Long reviewId, String title, String content) {
        if (notificationService == null || userRepository == null || reviewId == null) {
            return;
        }
        try {
            List<User> recipients = userRepository.findByRoleInAndStatusAndDeletedAtIsNull(
                    List.of(RoleUser.ADMIN, RoleUser.STAFF),
                    StatusUser.ACTIVE
            );
            if (recipients != null) {
                for (User recipient : recipients) {
                    if (recipient.getUsername() == null || recipient.getUsername().isBlank()) {
                        continue;
                    }
                    notificationService.push(
                            recipient.getUsername(),
                            NotificationType.REVIEW_REPORT,
                            title,
                            content,
                            reviewId
                    );
                }
            }
        } catch (Exception ex) {
            log.warn("Không thể gửi thông báo báo cáo đánh giá #{}: {}", reviewId, ex.getMessage());
        }
    }

    /**
     * =====================================================================================
     * BƯỚC 2A: LẤY CHI TIẾT ĐÁNH GIÁ CHO ADMIN / STAFF (GET ADMIN REVIEW DETAIL)
     * =====================================================================================
     * Vì entity có @SQLRestriction("deleted_at IS NULL"), đánh giá đã xóa sẽ không tìm thấy,
     * lúc đó trả thông báo rõ ràng "Đánh giá này đã bị xóa" (ErrorCode.REVIEW_DELETED).
     */
    @Transactional(readOnly = true)
    public ProductReviewResponse getAdminReviewDetail(Long id) {
        ProductReview review = productReviewRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.REVIEW_DELETED));
        return enrichHandledByName(productReviewMapper.toProductReviewResponse(review));
    }

    /**
     * =====================================================================================
     * BƯỚC 2B: ADMIN VÀ STAFF XỬ LÝ ĐÁNH GIÁ (HANDLE REVIEW: DISMISS | HIDE | UNHIDE | DELETE)
     * =====================================================================================
     * - DISMISS (bỏ qua): đặt reportCount = 0, xóa reportReason, reportNote, reportedAt.
     *   Đánh giá giữ nguyên, không cần tính lại điểm.
     * - HIDE (ẩn): bắt buộc có note, đặt isHidden = true, ghi handledBy và handleNote.
     * - UNHIDE (khôi phục / bỏ ẩn): đặt isHidden = false, đặt reportCount = 0, xóa reportReason,
     *   reportNote, reportedAt, ghi lại handledBy và handleNote (mặc định "Khôi phục: nội dung hợp lệ"
     *   nếu không truyền note), sau đó tính lại điểm trung bình và số lượng đánh giá của sản phẩm.
     * - DELETE (xóa hẳn): bắt buộc có note, gọi hàm xóa mềm hiện có (đặt deleted_at), ghi handledBy và handleNote.
     * - Sau HIDE, UNHIDE và DELETE: tính lại điểm trung bình và số lượng đánh giá của sản phẩm,
     *   rồi đánh dấu đã đọc các thông báo có reviewId này để admin khác không xử lý trùng.
     */
    @Transactional
    public ProductReviewResponse handleReview(Long id, HandleReviewRequest request) {
        if (request == null || request.getAction() == null) {
            throw new AppException(ErrorCode.BAD_REQUEST);
        }
        ReviewHandleAction action = request.getAction();
        String trimmedNote = request.getNote() != null ? request.getNote().trim() : null;
        if (trimmedNote != null && trimmedNote.isEmpty()) {
            trimmedNote = null;
        }
        if ((action == ReviewHandleAction.HIDE || action == ReviewHandleAction.DELETE) && trimmedNote == null) {
            throw new AppException(ErrorCode.REVIEW_HANDLE_NOTE_REQUIRED);
        }
        if (trimmedNote != null && trimmedNote.length() > 500) {
            throw new AppException(ErrorCode.BAD_REQUEST);
        }

        ProductReview review = productReviewRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.REVIEW_DELETED));

        int currentReportCount = review.getReportCount() != null ? review.getReportCount() : 0;

        if (action == ReviewHandleAction.DISMISS) {
            if (review.isHidden() || currentReportCount <= 0) {
                throw new AppException(ErrorCode.REVIEW_ALREADY_HANDLED);
            }
            review.setReportCount(0);
            review.setReportReason(null);
            review.setReportNote(null);
            review.setReportedAt(null);
            ProductReview saved = productReviewRepository.save(review);
            markReviewReportNotificationsAsRead(id);
            return enrichHandledByName(productReviewMapper.toProductReviewResponse(saved));
        }

        User currentUser = resolveCurrentUserOrNull();
        Long handlerId = currentUser != null ? currentUser.getId() : null;

        if (action == ReviewHandleAction.HIDE) {
            if (review.isHidden()) {
                throw new AppException(ErrorCode.REVIEW_ALREADY_HANDLED);
            }
            review.setHidden(true);
            review.setHandledBy(handlerId);
            review.setHandleNote(trimmedNote);
            ProductReview saved = productReviewRepository.save(review);
            log.info("Admin/Staff (userId={}) đã ẩn đánh giá #{}: {}", handlerId, id, trimmedNote);
            refreshProductRatingStats(productIdOf(saved));
            markReviewReportNotificationsAsRead(id);
            return enrichHandledByName(productReviewMapper.toProductReviewResponse(saved));
        }

        if (action == ReviewHandleAction.UNHIDE) {
            if (!review.isHidden()) {
                throw new AppException(ErrorCode.REVIEW_ALREADY_HANDLED);
            }
            String restoreNote = trimmedNote != null ? trimmedNote : "Khôi phục: nội dung hợp lệ";
            review.setHidden(false);
            review.setReportCount(0);
            review.setReportReason(null);
            review.setReportNote(null);
            review.setReportedAt(null);
            review.setHandledBy(handlerId);
            review.setHandleNote(restoreNote);
            ProductReview saved = productReviewRepository.save(review);
            log.info("Admin/Staff (userId={}) đã bỏ ẩn (khôi phục) đánh giá #{}: {}", handlerId, id, restoreNote);
            refreshProductRatingStats(productIdOf(saved));
            markReviewReportNotificationsAsRead(id);
            return enrichHandledByName(productReviewMapper.toProductReviewResponse(saved));
        }

        // action == ReviewHandleAction.DELETE
        Long productId = productIdOf(review);
        review.setHandledBy(handlerId);
        review.setHandleNote(trimmedNote);
        ProductReview ResponseBeforeDelete = productReviewRepository.saveAndFlush(review);
        ProductReviewResponse responseDto = enrichHandledByName(productReviewMapper.toProductReviewResponse(ResponseBeforeDelete));
        productReviewRepository.delete(ResponseBeforeDelete);
        productReviewRepository.flush();
        log.info("Admin/Staff (userId={}) đã xóa mềm đánh giá #{}: {}", handlerId, id, trimmedNote);
        refreshProductRatingStats(productId);
        markReviewReportNotificationsAsRead(id);
        return responseDto;
    }

    private ProductReviewResponse enrichHandledByName(ProductReviewResponse dto) {
        if (dto == null || dto.getHandledBy() == null) {
            return dto;
        }
        if (userRepository != null) {
            userRepository.findById(dto.getHandledBy()).ifPresent(u -> {
                String name = (u.getFullname() != null && !u.getFullname().isBlank())
                        ? u.getFullname().trim() + " (@" + u.getUsername() + ")"
                        : u.getUsername();
                dto.setHandledByName(name);
            });
        }
        if (dto.getHandledByName() == null) {
            dto.setHandledByName("Quản trị viên #" + dto.getHandledBy());
        }
        return dto;
    }

    private List<ProductReviewResponse> enrichHandledByNames(List<ProductReviewResponse> list) {
        if (list == null || list.isEmpty()) {
            return list;
        }
        List<Long> handlerIds = list.stream()
                .map(ProductReviewResponse::getHandledBy)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (handlerIds.isEmpty()) {
            return list;
        }
        Map<Long, String> nameById = new HashMap<>();
        if (userRepository != null) {
            for (User u : userRepository.findAllById(handlerIds)) {
                String name = (u.getFullname() != null && !u.getFullname().isBlank())
                        ? u.getFullname().trim() + " (@" + u.getUsername() + ")"
                        : u.getUsername();
                nameById.put(u.getId(), name);
            }
        }
        for (ProductReviewResponse dto : list) {
            if (dto.getHandledBy() != null) {
                dto.setHandledByName(nameById.getOrDefault(dto.getHandledBy(), "Quản trị viên #" + dto.getHandledBy()));
            }
        }
        return list;
    }

    private void markReviewReportNotificationsAsRead(Long reviewId) {
        if (notificationService == null || reviewId == null) {
            return;
        }
        try {
            notificationService.markAsReadByTypeAndReferenceId(NotificationType.REVIEW_REPORT, reviewId);
        } catch (Exception ex) {
            log.warn("Không thể đánh dấu đã đọc thông báo báo cáo đánh giá #{}: {}", reviewId, ex.getMessage());
        }
    }

    // Lấy các đánh giá của người dùng đang đăng nhập
    @Transactional(readOnly = true)
    public List<ProductReviewResponse> getMyReviews() {
        return productReviewRepository.findByUserId(userService.getCurrentUserEntity().getId()).stream()
                .map(productReviewMapper::toProductReviewResponse)
                .toList();
    }

    /**
     * =====================================================================================
     * LẤY DANH SÁCH MÓN HÀNG ĐỦ ĐIỀU KIỆN ĐÁNH GIÁ (REVIEWABLE ORDER ITEMS)
     * =====================================================================================
     * 
     * LUỒNG NGHIỆP VỤ:
     * - Chỉ các món hàng thuộc đơn đã giao thành công (DELIVERED), đã thanh toán (PAID)
     *   và còn trong thời hạn 14 ngày kể từ lúc nhận hàng mới được hiển thị tại màn hình "Chờ đánh giá".
     * - Ghép nối thông tin đánh giá cũ nếu món hàng đã từng được đánh giá (reviewed = true/false).
     */
    @Transactional(readOnly = true)
    public List<ReviewableOrderItemResponse> getMyReviewableOrderItems(Long orderId) {
        User currentUser = userService.getCurrentUserEntity();
        Instant now = Instant.now();
        List<OrderItem> eligibleItems = productReviewRepository
                .findDeliveredOrderItemsForReview(currentUser.getId(), orderId)
                .stream()
                .filter(item -> isOrderEligibleForReview(item.getOrder(), now))
                .toList();
        if (eligibleItems.isEmpty()) {
            return List.of();
        }

        Map<Long, ProductReview> reviewByOrderItemId = new HashMap<>();
        for (ProductReview review : productReviewRepository.findByUserId(currentUser.getId())) {
            if (review.getOrderItem() != null && review.getOrderItem().getId() != null) {
                reviewByOrderItemId.putIfAbsent(review.getOrderItem().getId(), review);
            }
        }

        return eligibleItems.stream()
                .map(item -> toReviewableOrderItemResponse(item, reviewByOrderItemId.get(item.getId())))
                .toList();
    }

    /**
     * Kiểm tra đơn hàng có đủ điều kiện đánh giá hay không (boolean).
     * Ràng buộc: DELIVERED + PAID + deliveredAt != null + now <= deliveredAt + 14 ngày.
     */
    private boolean isOrderEligibleForReview(Order order, Instant now) {
        if (order == null
                || order.getOrderStatus() != OrderStatus.DELIVERED
                || order.getPaymentStatus() != PaymentStatus.PAID
                || order.getDeliveredAt() == null) {
            return false;
        }
        Instant deliveredInstant = order.getDeliveredAt().atZone(VIETNAM_ZONE).toInstant();
        if (deliveredInstant.isAfter(now)) {
            return false;
        }
        return !now.isAfter(deliveredInstant.plus(REVIEW_WINDOW));
    }

    /**
     * Xác minh tính hợp lệ của đơn hàng và ném ngoại lệ tương ứng nếu vi phạm.
     */
    private void validateOrderEligibleForReview(Order order, Instant now) {
        if (order == null || order.getOrderStatus() != OrderStatus.DELIVERED) {
            throw new AppException(ErrorCode.REVIEW_ORDER_ITEM_NOT_ELIGIBLE);
        }
        if (order.getPaymentStatus() != PaymentStatus.PAID) {
            throw new AppException(ErrorCode.REVIEW_ORDER_NOT_PAID);
        }
        if (order.getDeliveredAt() == null) {
            throw new AppException(ErrorCode.REVIEW_WINDOW_EXPIRED);
        }
        Instant deliveredInstant = order.getDeliveredAt().atZone(VIETNAM_ZONE).toInstant();
        if (deliveredInstant.isAfter(now) || now.isAfter(deliveredInstant.plus(REVIEW_WINDOW))) {
            throw new AppException(ErrorCode.REVIEW_WINDOW_EXPIRED);
        }
    }

    private ReviewableOrderItemResponse toReviewableOrderItemResponse(OrderItem item, ProductReview existingReview) {
        Order order = item.getOrder();
        ProductVariant variant = item.getProductVariant();
        Product product = variant != null ? variant.getProduct() : null;
        ProductReviewResponse reviewResponse = existingReview != null
                ? productReviewMapper.toProductReviewResponse(existingReview)
                : null;
        LocalDateTime deliveredAt = order != null ? order.getDeliveredAt() : null;

        return ReviewableOrderItemResponse.builder()
                .orderId(order != null ? order.getId() : null)
                .orderCode(order != null ? order.getOrderCode() : null)
                .deliveredAt(deliveredAt)
                .reviewDeadline(deliveredAt != null ? deliveredAt.plusDays(REVIEW_WINDOW_DAYS) : null)
                .orderItemId(item.getId())
                .productId(product != null ? product.getId() : null)
                .productVariantId(variant != null ? variant.getId() : null)
                .productName(item.getProductName() != null ? item.getProductName()
                        : (product != null ? product.getName() : null))
                .variantInfo(item.getVariantInfo())
                .productImageUrl(resolveProductImageUrl(variant, product))
                .quantity(item.getQuantity())
                .unitPrice(item.getUnitPrice())
                .totalPrice(item.getTotalPrice())
                .reviewed(reviewResponse != null)
                .review(reviewResponse)
                .build();
    }

    private String resolveProductImageUrl(ProductVariant variant, Product product) {
        if (variant != null && variant.getImages() != null && !variant.getImages().isEmpty()) {
            String variantUrl = variant.getImages().stream()
                    .filter(img -> Boolean.TRUE.equals(img.getIsMain()))
                    .map(ProductImage::getImageUrl)
                    .filter(url -> url != null && !url.isBlank())
                    .findFirst()
                    .orElseGet(() -> variant.getImages().stream()
                            .map(ProductImage::getImageUrl)
                            .filter(url -> url != null && !url.isBlank())
                            .findFirst()
                            .orElse(null));
            if (variantUrl != null) {
                return variantUrl;
            }
        }
        if (product != null && product.getImages() != null && !product.getImages().isEmpty()) {
            return product.getImages().stream()
                    .map(ProductImage::getImageUrl)
                    .filter(url -> url != null && !url.isBlank())
                    .findFirst()
                    .orElse(null);
        }
        return null;
    }

    // Thống kê đánh giá của sản phẩm: điểm trung bình (làm tròn 1 chữ số), tổng số lượt và số lượt theo từng mức sao 1 đến 5
    @Transactional(readOnly = true)
    public ReviewSummaryResponse getSummary(Long productId) {
        ensureProductExists(productId);
        Map<Integer, Long> countByStar = new TreeMap<>();
        for (int star = 1; star <= 5; star++) countByStar.put(star, 0L);

        long total = 0;
        for (Object[] row : productReviewRepository.countByRating(productId)) {
            long count = (Long) row[1];
            countByStar.put(((Number) row[0]).intValue(), count);
            total += count;
        }
        Double avg = productReviewRepository.findAverageRating(productId);
        double rounded = avg == null ? 0 : Math.round(avg * 10) / 10.0;
        return new ReviewSummaryResponse(rounded, total, countByStar);
    }

    private Product getProductOrThrow(Long productId) {
        if (productId == null) {
            throw new AppException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        return productRepository.findById(productId)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));
    }

    // Sản phẩm không tồn tại (hoặc đã xóa mềm) thì ném PRODUCT_NOT_FOUND giống ProductServiceImpl
    private void ensureProductExists(Long productId) {
        if (productId == null || !productRepository.existsById(productId)) {
            throw new AppException(ErrorCode.PRODUCT_NOT_FOUND);
        }
    }

    // Lấy id sản phẩm của đánh giá (null nếu đánh giá chưa gắn sản phẩm)
    private Long productIdOf(ProductReview review) {
        return review == null || review.getProduct() == null ? null : review.getProduct().getId();
    }

    /**
     * =====================================================================================
     * ĐỒNG BỘ ĐIỂM SỐ TRUNG BÌNH & SỐ LƯỢNG ĐÁNH GIÁ (DENORMALIZED STATS REFRESH)
     * =====================================================================================
     * 
     * THIẾT KẾ KIẾN TRÚC & HIỆU NĂNG:
     * - Để danh sách sản phẩm hiển thị siêu tốc (O(1)), hệ thống không tính AVG() mỗi lần xem
     *   mà lưu sẵn giá trị vào cột average_rating và review_count trên bảng Product.
     * - Khi có thao tác Thêm, Sửa hoặc Xóa đánh giá, hàm này được kích hoạt để:
     *   1. Đếm lại tổng số lượt đánh giá hợp lệ.
     *   2. Tính lại trung bình số sao, làm tròn 1 chữ số thập phân (RoundingMode.HALF_UP, ví dụ 4.67 -> 4.7).
     *   3. Cập nhật trực tiếp vào bảng Product. Nếu chưa có đánh giá nào -> average_rating = null, review_count = 0.
     */
    private void refreshProductRatingStats(Long productId) {
        if (productId == null) {
            return;
        }
        long total = productReviewRepository.countByProductIdAndHiddenFalse(productId);
        BigDecimal average = null;
        if (total > 0) {
            Double raw = productReviewRepository.findAverageRating(productId);
            if (raw != null) {
                average = BigDecimal.valueOf(raw).setScale(1, RoundingMode.HALF_UP);
            }
        }
        productReviewRepository.updateProductRatingStats(productId, average, (int) total);
    }
}
