package iuh.fit.fashionwebsite.service.review;

import iuh.fit.fashionwebsite.dto.request.ProductReviewCreationRequest;
import iuh.fit.fashionwebsite.dto.request.ProductReviewUpdateRequest;
import iuh.fit.fashionwebsite.dto.request.review.HandleReviewRequest;
import iuh.fit.fashionwebsite.dto.request.review.ReportReviewRequest;
import iuh.fit.fashionwebsite.dto.response.review.ProductReviewResponse;
import iuh.fit.fashionwebsite.dto.response.review.ReviewSummaryResponse;
import iuh.fit.fashionwebsite.dto.response.review.ReviewableOrderItemResponse;
import iuh.fit.fashionwebsite.entity.Category;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.OrderItem;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductImage;
import iuh.fit.fashionwebsite.entity.ProductReview;
import iuh.fit.fashionwebsite.entity.ProductReviewImage;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.enums.Gender;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;
import iuh.fit.fashionwebsite.enums.ReviewHandleAction;
import iuh.fit.fashionwebsite.enums.ReviewReportReason;
import iuh.fit.fashionwebsite.enums.RoleUser;
import iuh.fit.fashionwebsite.enums.StatusUser;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.exception.offer.ProductRevNotFoundException;
import iuh.fit.fashionwebsite.mapper.ProductReviewImageMapperImpl;
import iuh.fit.fashionwebsite.mapper.ProductReviewMapperImpl;
import iuh.fit.fashionwebsite.service.user.UserService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reviews;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
}, showSql = false)
@Import({ProductReviewService.class, ProductReviewMapperImpl.class, ProductReviewImageMapperImpl.class})
class ProductReviewServiceIntegrationTest {
    @Autowired EntityManager em;
    @Autowired ProductReviewService service;
    @MockitoBean private UserService userService;

    private User user;
    private Product product;

    @BeforeEach
    void setUp() {
        Category category = Category.builder().name("Shirts").slug("shirts").isActive(true).build();
        em.persist(category);
        product = Product.builder().name("Shirt").slug("shirt").basePrice(new BigDecimal("100000"))
                .isActive(true).category(category).reviewCount(0).build();
        em.persist(product);
        user = User.builder().username("u1").email("u1@gmail.com").fullname("U One").gender(Gender.MALE)
                .passwordHash("x").role(RoleUser.CUSTOMER).status(StatusUser.ACTIVE).build();
        em.persist(user);
        em.flush();
        when(userService.getCurrentUserEntity()).thenReturn(user);
    }

    private ProductReviewCreationRequest createRequest(int rating) {
        return ProductReviewCreationRequest.builder()
                .productId(product.getId())
                .userId(user.getId())
                .rating(rating)
                .comment("ok")
                .build();
    }

    private ProductReviewUpdateRequest updateRequest(int rating) {
        return ProductReviewUpdateRequest.builder()
                .rating(rating)
                .comment("updated")
                .build();
    }

    private BigDecimal storedAverage() {
        em.flush();
        em.clear();
        return em.find(Product.class, product.getId()).getAverageRating();
    }

    private Integer storedCount() {
        return em.find(Product.class, product.getId()).getReviewCount();
    }

    @Test
    void createUpdateDeleteKeepProductAverageRatingAndReviewCountInSync() {
        ProductReviewResponse five = service.create(createRequest(5));
        service.create(createRequest(4));
        assertEquals(new BigDecimal("4.5"), storedAverage());
        assertEquals(2, storedCount());

        service.update(five.getId(), updateRequest(1));
        assertEquals(new BigDecimal("2.5"), storedAverage());
        assertEquals(2, storedCount());

        service.delete(five.getId());
        assertEquals(new BigDecimal("4.0"), storedAverage());
        assertEquals(1, storedCount());

        ReviewSummaryResponse summary = service.getSummary(product.getId());
        assertEquals(4.0, summary.averageRating());
        assertEquals(1L, summary.totalReviews());
        assertEquals(1L, summary.countByStar().get(4));
        assertEquals(0L, summary.countByStar().get(5));
    }

    @Test
    void deletingLastReviewResetsAverageToNullAndCountToZero() {
        ProductReviewResponse only = service.create(createRequest(3));
        assertEquals(new BigDecimal("3.0"), storedAverage());
        service.delete(only.getId());
        assertNull(storedAverage());
        assertEquals(0, storedCount());
    }

    @Test
    void reviewListEmbedsImagesOrderedByDisplayOrderAndSupportsRatingFilter() {
        ProductReviewResponse created = service.create(createRequest(5));
        service.create(createRequest(2));
        ProductReview managed = em.find(ProductReview.class, created.getId());
        em.persist(ProductReviewImage.builder().productReview(managed).imageUrl("b.jpg").mediaType("IMAGE").displayOrder(2).build());
        em.persist(ProductReviewImage.builder().productReview(managed).imageUrl("a.jpg").mediaType("IMAGE").displayOrder(1).build());
        em.flush();
        em.clear();

        var pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<ProductReviewResponse> all = service.getByProduct(product.getId(), null, pageable);
        assertEquals(2, all.getTotalElements());

        Page<ProductReviewResponse> fiveStars = service.getByProduct(product.getId(), 5, pageable);
        assertEquals(1, fiveStars.getTotalElements());
        ProductReviewResponse firstReview = fiveStars.getContent().getFirst();
        assertEquals(user.getId(), firstReview.getUserId());
        assertEquals("u1", firstReview.getUserName());
        assertEquals("U One", firstReview.getFullName());
        var images = firstReview.getImages();
        assertEquals(2, images.size());
        assertEquals("a.jpg", images.get(0).getImageUrl());
        assertEquals("b.jpg", images.get(1).getImageUrl());
    }

    @Test
    void createWithImageUrlsPersistsEmbeddedImages() {
        ProductReviewCreationRequest req = ProductReviewCreationRequest.builder()
                .productId(product.getId())
                .rating(5)
                .comment("Nice fit")
                .fitRating(3)
                .imageUrls(List.of("https://example.com/1.jpg", "https://example.com/2.jpg"))
                .build();

        ProductReviewResponse created = service.create(req);
        assertNotNull(created.getImages());
        assertEquals(2, created.getImages().size());
        assertEquals("https://example.com/1.jpg", created.getImages().get(0).getImageUrl());
        assertEquals("https://example.com/2.jpg", created.getImages().get(1).getImageUrl());
    }

    @Test
    void unknownProductOrInvalidRatingThrowsConsistentErrors() {
        var pageable = PageRequest.of(0, 10);
        AppException notFound = assertThrows(AppException.class, () -> service.getByProduct(999999L, null, pageable));
        assertEquals(ErrorCode.PRODUCT_NOT_FOUND, notFound.getErrorCode());
        assertEquals(ErrorCode.PRODUCT_NOT_FOUND,
                assertThrows(AppException.class, () -> service.getSummary(999999L)).getErrorCode());

        Long productId = product.getId();
        assertEquals(ErrorCode.INVALID_REVIEW_FILTER,
                assertThrows(AppException.class, () -> service.getByProduct(productId, 6, pageable)).getErrorCode());
        assertEquals(ErrorCode.INVALID_REVIEW_FILTER,
                assertThrows(AppException.class, () -> service.getByProduct(productId, 0, pageable)).getErrorCode());
    }

    @Test
    void deleteAndUpdateMissingReviewKeepReviewNotFoundError() {
        assertThrows(ProductRevNotFoundException.class, () -> service.delete(424242L));
        assertThrows(ProductRevNotFoundException.class, () -> service.update(424242L, updateRequest(3)));
    }

    @Test
    void verifiedPurchaseAndOwnershipChecksWorkAsExpected() {
        ProductVariant variant = ProductVariant.builder()
                .product(product).sku("SKU-1").color("Gray").size("M")
                .price(new BigDecimal("100000")).stockQuantity(10).isActive(true).build();
        em.persist(variant);

        Order deliveredOrder = Order.builder()
                .orderCode("ORD-1").user(user).shippingRecipientName("U One")
                .shippingPhone("0901234567").shippingAddress("123 Street")
                .subtotal(new BigDecimal("100000")).totalAmount(new BigDecimal("100000"))
                .orderStatus(OrderStatus.DELIVERED).paymentStatus(PaymentStatus.PAID)
                .deliveredAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1)).build();
        em.persist(deliveredOrder);

        OrderItem deliveredItem = OrderItem.builder()
                .order(deliveredOrder).productVariant(variant).productName("Shirt")
                .variantInfo("Gray / M").originalPrice(new BigDecimal("100000"))
                .unitPrice(new BigDecimal("100000")).quantity(1)
                .totalPrice(new BigDecimal("100000")).build();
        em.persist(deliveredItem);

        User otherCustomer = User.builder().username("u2").email("u2@gmail.com").fullname("U Two")
                .gender(Gender.FEMALE).passwordHash("x").role(RoleUser.CUSTOMER).status(StatusUser.ACTIVE).build();
        em.persist(otherCustomer);
        em.flush();

        when(userService.getCurrentUserEntity()).thenReturn(user);
        ProductReviewResponse created = service.create(ProductReviewCreationRequest.builder()
                .productId(product.getId()).rating(5).comment("Great quality shirt!").build());

        assertEquals(user.getId(), created.getUserId());
        assertEquals(deliveredItem.getId(), created.getOrderItemId());
        assertTrue(Boolean.TRUE.equals(created.getVerifiedPurchase()));

        when(userService.getCurrentUserEntity()).thenReturn(otherCustomer);
        AppException updateDenied = assertThrows(AppException.class,
                () -> service.update(created.getId(), updateRequest(4)));
        assertEquals(ErrorCode.UNAUTHORIZED, updateDenied.getErrorCode());

        AppException deleteDenied = assertThrows(AppException.class,
                () -> service.delete(created.getId()));
        assertEquals(ErrorCode.UNAUTHORIZED, deleteDenied.getErrorCode());
    }

    @Test
    void myReviewableOrderItemsAndOrderItemGuardsWorkEndToEnd() {
        ProductVariant variant = ProductVariant.builder()
                .product(product).sku("SKU-REV-1").color("Đen").size("L")
                .price(new BigDecimal("250000")).stockQuantity(5).isActive(true).build();
        em.persist(variant);

        ProductImage productImg = ProductImage.builder()
                .product(product).productVariant(variant)
                .imageUrl("https://cdn.example.com/shirt-black.jpg")
                .isMain(true).displayOrder(1).build();
        em.persist(productImg);

        LocalDateTime nowVn = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        // Đơn hợp lệ: DELIVERED + PAID + giao cách đây 5 ngày (trong hạn 14 ngày)
        Order deliveredOrder = Order.builder()
                .orderCode("ORD-DEL-1").user(user).shippingRecipientName("U One")
                .shippingPhone("0901234567").shippingAddress("123 Street")
                .subtotal(new BigDecimal("250000")).totalAmount(new BigDecimal("250000"))
                .orderStatus(OrderStatus.DELIVERED).paymentStatus(PaymentStatus.PAID)
                .deliveredAt(nowVn.minusDays(5)).build();
        em.persist(deliveredOrder);

        OrderItem deliveredItem = OrderItem.builder()
                .order(deliveredOrder).productVariant(variant).productName("Shirt")
                .variantInfo("Đen / L").originalPrice(new BigDecimal("250000"))
                .unitPrice(new BigDecimal("250000")).quantity(1)
                .totalPrice(new BigDecimal("250000")).build();
        em.persist(deliveredItem);

        // Đơn chưa thanh toán: DELIVERED nhưng PENDING_COD
        Order unpaidOrder = Order.builder()
                .orderCode("ORD-UNPAID-1").user(user).shippingRecipientName("U One")
                .shippingPhone("0901234567").shippingAddress("123 Street")
                .subtotal(new BigDecimal("250000")).totalAmount(new BigDecimal("250000"))
                .orderStatus(OrderStatus.DELIVERED).paymentStatus(PaymentStatus.PENDING_COD)
                .deliveredAt(nowVn.minusDays(1)).build();
        em.persist(unpaidOrder);

        OrderItem unpaidItem = OrderItem.builder()
                .order(unpaidOrder).productVariant(variant).productName("Shirt")
                .variantInfo("Đen / L").originalPrice(new BigDecimal("250000"))
                .unitPrice(new BigDecimal("250000")).quantity(1)
                .totalPrice(new BigDecimal("250000")).build();
        em.persist(unpaidItem);

        // Đơn quá hạn 14 ngày: DELIVERED + PAID nhưng giao cách đây 15 ngày
        Order expiredOrder = Order.builder()
                .orderCode("ORD-EXP-1").user(user).shippingRecipientName("U One")
                .shippingPhone("0901234567").shippingAddress("123 Street")
                .subtotal(new BigDecimal("250000")).totalAmount(new BigDecimal("250000"))
                .orderStatus(OrderStatus.DELIVERED).paymentStatus(PaymentStatus.PAID)
                .deliveredAt(nowVn.minusDays(15)).build();
        em.persist(expiredOrder);

        OrderItem expiredItem = OrderItem.builder()
                .order(expiredOrder).productVariant(variant).productName("Shirt")
                .variantInfo("Đen / L").originalPrice(new BigDecimal("250000"))
                .unitPrice(new BigDecimal("250000")).quantity(1)
                .totalPrice(new BigDecimal("250000")).build();
        em.persist(expiredItem);

        // Đơn chưa giao: PROCESSING + PAID
        Order processingOrder = Order.builder()
                .orderCode("ORD-PROC-1").user(user).shippingRecipientName("U One")
                .shippingPhone("0901234567").shippingAddress("123 Street")
                .subtotal(new BigDecimal("250000")).totalAmount(new BigDecimal("250000"))
                .orderStatus(OrderStatus.PROCESSING).paymentStatus(PaymentStatus.PAID).build();
        em.persist(processingOrder);

        OrderItem processingItem = OrderItem.builder()
                .order(processingOrder).productVariant(variant).productName("Shirt")
                .variantInfo("Đen / L").originalPrice(new BigDecimal("250000"))
                .unitPrice(new BigDecimal("250000")).quantity(1)
                .totalPrice(new BigDecimal("250000")).build();
        em.persist(processingItem);
        em.flush();
        em.clear();

        // 1. Chỉ trả về đúng 1 dòng sản phẩm của đơn DELIVERED + PAID + trong hạn 14 ngày
        List<ReviewableOrderItemResponse> beforeReview = service.getMyReviewableOrderItems(null);
        assertEquals(1, beforeReview.size());
        ReviewableOrderItemResponse row = beforeReview.getFirst();
        assertEquals(deliveredOrder.getId(), row.getOrderId());
        assertEquals(deliveredItem.getId(), row.getOrderItemId());
        assertEquals(product.getId(), row.getProductId());
        assertNotNull(row.getReviewDeadline());
        assertEquals("Đen / L", row.getVariantInfo());
        assertEquals("https://cdn.example.com/shirt-black.jpg", row.getProductImageUrl());
        assertFalse(row.isReviewed());
        assertNull(row.getReview());

        // 2a. Chặn đánh giá orderItem thuộc đơn chưa giao (PROCESSING)
        AppException notDelivered = assertThrows(AppException.class, () -> service.create(
                ProductReviewCreationRequest.builder()
                        .productId(product.getId())
                        .orderItemId(processingItem.getId())
                        .rating(5)
                        .comment("Chưa giao")
                        .build()
        ));
        assertEquals(ErrorCode.REVIEW_ORDER_ITEM_NOT_ELIGIBLE, notDelivered.getErrorCode());

        // 2b. Chặn đánh giá orderItem thuộc đơn đã giao nhưng chưa thanh toán
        AppException notPaid = assertThrows(AppException.class, () -> service.create(
                ProductReviewCreationRequest.builder()
                        .productId(product.getId())
                        .orderItemId(unpaidItem.getId())
                        .rating(5)
                        .comment("Chưa thanh toán")
                        .build()
        ));
        assertEquals(ErrorCode.REVIEW_ORDER_NOT_PAID, notPaid.getErrorCode());

        // 2c. Chặn đánh giá orderItem thuộc đơn đã quá hạn 14 ngày kể từ khi nhận hàng
        AppException expired = assertThrows(AppException.class, () -> service.create(
                ProductReviewCreationRequest.builder()
                        .productId(product.getId())
                        .orderItemId(expiredItem.getId())
                        .rating(5)
                        .comment("Quá 14 ngày")
                        .build()
        ));
        assertEquals(ErrorCode.REVIEW_WINDOW_EXPIRED, expired.getErrorCode());

        // 3. Tạo đánh giá hợp lệ cho orderItem thuộc đơn DELIVERED
        ProductReviewResponse created = service.create(ProductReviewCreationRequest.builder()
                .productId(product.getId())
                .orderItemId(deliveredItem.getId())
                .rating(5)
                .comment("Mặc rất đẹp")
                .fitRating(2)
                .build());
        assertEquals(deliveredItem.getId(), created.getOrderItemId());
        assertEquals("Đen / L", created.getVariantInfo());
        assertTrue(Boolean.TRUE.equals(created.getVerifiedPurchase()));

        // 4. Chặn tạo đánh giá trùng cho cùng một orderItemId
        AppException duplicate = assertThrows(AppException.class, () -> service.create(
                ProductReviewCreationRequest.builder()
                        .productId(product.getId())
                        .orderItemId(deliveredItem.getId())
                        .rating(4)
                        .comment("Gửi trùng")
                        .build()
        ));
        assertEquals(ErrorCode.REVIEW_ALREADY_EXISTS, duplicate.getErrorCode());

        // 5. Sau khi đánh giá, my-order-items phản ánh reviewed = true kèm chi tiết đánh giá
        em.flush();
        em.clear();
        List<ReviewableOrderItemResponse> afterReview = service.getMyReviewableOrderItems(deliveredOrder.getId());
        assertEquals(1, afterReview.size());
        assertTrue(afterReview.getFirst().isReviewed());
        assertNotNull(afterReview.getFirst().getReview());
        assertEquals(created.getId(), afterReview.getFirst().getReview().getId());
        assertEquals("Đen / L", afterReview.getFirst().getReview().getVariantInfo());

        // 6. Xóa đánh giá -> quay lại reviewed = false
        service.delete(created.getId());
        em.flush();
        em.clear();
        List<ReviewableOrderItemResponse> afterDelete = service.getMyReviewableOrderItems(deliveredOrder.getId());
        assertEquals(1, afterDelete.size());
        assertFalse(afterDelete.getFirst().isReviewed());
        assertNull(afterDelete.getFirst().getReview());
    }

    @Test
    void reportAndHandleReviewFlowUpdatesVisibilityAndProductStats() {
        User reporter = User.builder().username("reporter").email("rep@gmail.com").fullname("Reporter")
                .gender(Gender.FEMALE).passwordHash("x").role(RoleUser.CUSTOMER).status(StatusUser.ACTIVE).build();
        User admin = User.builder().username("admin").email("admin@gmail.com").fullname("Admin")
                .gender(Gender.MALE).passwordHash("x").role(RoleUser.ADMIN).status(StatusUser.ACTIVE).build();
        em.persist(reporter);
        em.persist(admin);
        em.flush();

        // Tạo 2 đánh giá: 5 sao và 1 sao -> TB 3.0, tổng 2
        when(userService.getCurrentUserEntity()).thenReturn(user);
        ProductReviewResponse r5 = service.create(createRequest(5));
        ProductReviewResponse r1 = service.create(createRequest(1));
        assertEquals(new BigDecimal("3.0"), storedAverage());
        assertEquals(2, storedCount());

        // Chặn chủ đánh giá tự báo cáo đánh giá của chính mình
        AppException selfReport = assertThrows(AppException.class, () ->
                service.reportReview(r1.getId(), ReportReviewRequest.builder()
                        .reason(ReviewReportReason.SPAM)
                        .build()));
        assertEquals(ErrorCode.REVIEW_CANNOT_REPORT_OWN, selfReport.getErrorCode());

        // Người dùng khác báo cáo với OTHER nhưng thiếu note -> lỗi
        when(userService.getCurrentUserEntity()).thenReturn(reporter);
        AppException missingOtherNote = assertThrows(AppException.class, () ->
                service.reportReview(r1.getId(), ReportReviewRequest.builder()
                        .reason(ReviewReportReason.OTHER)
                        .note("   ")
                        .build()));
        assertEquals(ErrorCode.REVIEW_REPORT_NOTE_REQUIRED, missingOtherNote.getErrorCode());

        // Báo cáo lần 1 (SPAM) và lần 2 (OTHER + note) -> giữ lý do mới nhất, reportCount = 2
        service.reportReview(r1.getId(), ReportReviewRequest.builder()
                .reason(ReviewReportReason.SPAM)
                .build());
        ProductReviewResponse reported = service.reportReview(r1.getId(), ReportReviewRequest.builder()
                .reason(ReviewReportReason.OTHER)
                .note("Nội dung không phù hợp")
                .build());
        assertEquals(2, reported.getReportCount());
        assertEquals(ReviewReportReason.OTHER, reported.getReportReason());
        assertEquals("Nội dung không phù hợp", reported.getReportNote());
        assertNotNull(reported.getReportedAt());

        // Admin DISMISS (bỏ qua báo cáo) -> reportCount = 0, xóa lý do, điểm giữ nguyên 3.0
        when(userService.getCurrentUserEntity()).thenReturn(admin);
        ProductReviewResponse dismissed = service.handleReview(r1.getId(), HandleReviewRequest.builder()
                .action(ReviewHandleAction.DISMISS)
                .build());
        assertEquals(0, dismissed.getReportCount());
        assertNull(dismissed.getReportReason());
        assertNull(dismissed.getReportNote());
        assertNull(dismissed.getReportedAt());
        assertEquals(new BigDecimal("3.0"), storedAverage());

        // Bấm DISMISS lần nữa khi reportCount = 0 -> lỗi REVIEW_ALREADY_HANDLED
        AppException dismissAgain = assertThrows(AppException.class, () ->
                service.handleReview(r1.getId(), HandleReviewRequest.builder()
                        .action(ReviewHandleAction.DISMISS)
                        .build()));
        assertEquals(ErrorCode.REVIEW_ALREADY_HANDLED, dismissAgain.getErrorCode());

        // Admin HIDE nhưng không có note -> lỗi
        AppException hideWithoutNote = assertThrows(AppException.class, () ->
                service.handleReview(r1.getId(), HandleReviewRequest.builder()
                        .action(ReviewHandleAction.HIDE)
                        .build()));
        assertEquals(ErrorCode.REVIEW_HANDLE_NOTE_REQUIRED, hideWithoutNote.getErrorCode());

        // Admin HIDE có note -> hidden = true, điểm TB sản phẩm tính lại chỉ còn đánh giá 5 sao (5.0, count = 1)
        ProductReviewResponse hidden = service.handleReview(r1.getId(), HandleReviewRequest.builder()
                .action(ReviewHandleAction.HIDE)
                .note("Ẩn do vi phạm ngôn từ")
                .build());
        assertTrue(hidden.isHidden());
        assertEquals(admin.getId(), hidden.getHandledBy());
        assertEquals("Ẩn do vi phạm ngôn từ", hidden.getHandleNote());
        assertEquals(new BigDecimal("5.0"), storedAverage());
        assertEquals(1, storedCount());

        // Truy vấn công khai không trả về đánh giá đã ẩn, nhưng trang Admin vẫn thấy
        var pageable = PageRequest.of(0, 10);
        assertEquals(1, service.getByProduct(product.getId(), null, pageable).getTotalElements());
        assertEquals(1L, service.getSummary(product.getId()).totalReviews());
        assertEquals(2, service.getAll().size());

        // Admin UNHIDE (bỏ ẩn / khôi phục) -> hidden = false, reportCount = 0, điểm TB quay lại 3.0 (count = 2)
        ProductReviewResponse unhidden = service.handleReview(r1.getId(), HandleReviewRequest.builder()
                .action(ReviewHandleAction.UNHIDE)
                .note("Khôi phục: nội dung hợp lệ")
                .build());
        assertFalse(unhidden.isHidden());
        assertEquals(0, unhidden.getReportCount());
        assertNull(unhidden.getReportReason());
        assertNull(unhidden.getReportNote());
        assertNull(unhidden.getReportedAt());
        assertEquals(admin.getId(), unhidden.getHandledBy());
        assertEquals("Khôi phục: nội dung hợp lệ", unhidden.getHandleNote());
        assertEquals(new BigDecimal("3.0"), storedAverage());
        assertEquals(2, storedCount());

        // Bấm UNHIDE lần nữa khi đánh giá không còn ẩn -> lỗi REVIEW_ALREADY_HANDLED
        AppException unhideAgain = assertThrows(AppException.class, () ->
                service.handleReview(r1.getId(), HandleReviewRequest.builder()
                        .action(ReviewHandleAction.UNHIDE)
                        .build()));
        assertEquals(ErrorCode.REVIEW_ALREADY_HANDLED, unhideAgain.getErrorCode());

        // Ẩn lại r1 rồi chuyển từ trạng thái ẩn sang xóa hẳn (DELETE)
        service.handleReview(r1.getId(), HandleReviewRequest.builder()
                .action(ReviewHandleAction.HIDE)
                .note("Ẩn lại để kiểm tra kỹ")
                .build());
        assertEquals(new BigDecimal("5.0"), storedAverage());
        assertEquals(1, storedCount());

        service.handleReview(r1.getId(), HandleReviewRequest.builder()
                .action(ReviewHandleAction.DELETE)
                .note("Xóa hẳn đánh giá đã ẩn")
                .build());
        assertEquals(new BigDecimal("5.0"), storedAverage());
        assertEquals(1, storedCount());
        assertEquals(1, service.getAll().size());

        // Admin DELETE đánh giá còn lại (r5) -> xóa mềm, chi tiết admin báo REVIEW_DELETED ("Đánh giá này đã bị xóa")
        service.handleReview(r5.getId(), HandleReviewRequest.builder()
                .action(ReviewHandleAction.DELETE)
                .note("Xóa đánh giá spam")
                .build());
        assertNull(storedAverage());
        assertEquals(0, storedCount());

        AppException deletedDetail = assertThrows(AppException.class, () ->
                service.getAdminReviewDetail(r5.getId()));
        assertEquals(ErrorCode.REVIEW_DELETED, deletedDetail.getErrorCode());
    }
}
