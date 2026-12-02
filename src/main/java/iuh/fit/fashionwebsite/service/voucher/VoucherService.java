package iuh.fit.fashionwebsite.service.voucher;

import iuh.fit.fashionwebsite.dto.voucher.CreateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.UpdateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.ValidateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.VoucherCalculationResult;
import iuh.fit.fashionwebsite.dto.voucher.VoucherResponse;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.entity.UserVoucher;
import iuh.fit.fashionwebsite.entity.Voucher;
import iuh.fit.fashionwebsite.entity.VoucherUsage;
import iuh.fit.fashionwebsite.enums.DiscountType;
import iuh.fit.fashionwebsite.enums.NotificationType;
import iuh.fit.fashionwebsite.enums.VoucherStatus;
import iuh.fit.fashionwebsite.enums.VoucherUsageStatus;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.repository.NotificationRepository;
import iuh.fit.fashionwebsite.repository.OrderRepository;
import iuh.fit.fashionwebsite.repository.UserRepository;
import iuh.fit.fashionwebsite.repository.UserVoucherRepository;
import iuh.fit.fashionwebsite.repository.VoucherRepository;
import iuh.fit.fashionwebsite.repository.VoucherUsageRepository;
import iuh.fit.fashionwebsite.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * =========================================================================================
 * SERVICE: QUẢN LÝ KHUYẾN MÃI & MÃ GIẢM GIÁ (VOUCHER & PROMOTION SERVICE)
 * =========================================================================================
 * 
 * 1. MỤC ĐÍCH NGHIỆP VỤ:
 *    - Quản lý toàn bộ vòng đời của mã giảm giá (Voucher Lifecycle): Tạo, cập nhật, xóa mềm, bật/tắt kích hoạt.
 *    - Quản lý Ví Voucher cá nhân (Customer Voucher Wallet): Lưu mã vào ví (`UserVoucher`), kiểm tra hạn mức sử dụng.
 *    - Chương trình Chào mừng khách mới (New Customer Acquisition): Tự động tặng voucher `WELCOME50K` cho tài khoản
 *      chưa từng phát sinh đơn hàng, gửi thông báo đẩy Notification.
 *    - Áp dụng mã khi đặt hàng (Checkout Promotion): Tính toán giảm giá theo % (kèm trần tối đa) hoặc số tiền cố định.
 * 
 * 2. THIẾT KẾ BẢO VỆ GIAO DỊCH & CHỐNG TRANH CHẤP DỮ LIỆU (CONCURRENCY CONTROL):
 *    - Khóa bi quan (Pessimistic Write Lock): Sử dụng `@Lock(LockModeType.PESSIMISTIC_WRITE)` trong `findByCodeWithLock`
 *      để khóa dòng dữ liệu của Voucher trong suốt Transaction Đặt hàng. Ngăn chặn triệt để tình trạng Race Condition
 *      khi hàng trăm người cùng nhấn đặt hàng cho 1 mã sắp hết số lượng (chống Over-selling / Over-claiming).
 *    - Cơ chế Giữ chỗ lượt dùng (Reserved Usage State): Khi đặt đơn VNPay, lượt dùng được ghi nhận ngay ở trạng thái
 *      `PENDING_PAYMENT` để ngăn khách hàng mở nhiều tab trình duyệt để lạm dụng mã vượt quá `maxUsesPerUser`.
 *    - Cơ chế Hoàn lượt dùng (Rollback Mechanism): Khi đơn hàng bị hủy hoặc giao dịch VNPay thất bại, hệ thống tự động
 *      hoàn lại số lượng khả dụng (`decrementUsedQuantity`) và chuyển trạng thái lượt dùng sang `ROLLED_BACK`.
 * 
 * 3. TOÀN VẸN DỮ LIỆU (DATA INTEGRITY):
 *    - Áp dụng Xóa mềm (Soft Delete): Thiết lập `deletedAt = now()` và `status = INACTIVE` thay vì xóa vật lý (Hard Delete),
 *      đảm bảo không làm đứt gãy khóa ngoại tham chiếu từ các đơn hàng lịch sử trong bảng `voucher_usages`.
 * =========================================================================================
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VoucherService {

    public static final String WELCOME_VOUCHER_CODE = "WELCOME50K";

    /**
     * Cả đơn COD (USED) và đơn VNPay đang giữ chỗ (PENDING_PAYMENT) đều được tính là đã tiêu thụ lượt dùng
     * để ngăn người dùng sử dụng vượt số lần quy định (maxUsesPerUser).
     */
    private static final List<VoucherUsageStatus> CONSUMED_STATUSES = List.of(
            VoucherUsageStatus.USED,
            VoucherUsageStatus.PENDING_PAYMENT
    );

    private final VoucherRepository voucherRepository;
    private final VoucherUsageRepository voucherUsageRepository;
    private final UserVoucherRepository userVoucherRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;

    /**
     * =====================================================================================
     * HÀM 1: KIỂM TRA ĐIỀU KIỆN & TÍNH TOÁN GIẢM GIÁ TẠM THỜI (PRE-VALIDATE & CALCULATE)
     * =====================================================================================
     * 
     * MỤC ĐÍCH NGHIỆP VỤ:
     * - Được Client gọi tại Giỏ hàng hoặc bước Checkout khi khách hàng nhập mã Voucher hoặc chọn từ Ví.
     * - Cung cấp phản hồi ngay lập tức cho người dùng biết mã có hợp lệ không, được giảm bao nhiêu tiền
     *   và số tiền thanh toán cuối cùng.
     * 
     * LUỒNG XỬ LÝ (PROCESS FLOW):
     * Bước 1: Kiểm tra xác thực User (userId != null), nếu chưa đăng nhập -> ném UNAUTHENTICATED.
     * Bước 2: Tìm Voucher theo Code (không phân biệt hoa thường). Nếu không có -> ném VOUCHER_NOT_FOUND.
     * Bước 3: Kiểm tra tính hợp lệ cơ bản qua validateVoucherConditions:
     *         - Voucher còn hoạt động (ACTIVE) và chưa bị xóa mềm (deletedAt == null).
     *         - Nằm trong khoảng thời gian có hiệu lực: startDate <= now <= endDate.
     *         - Số lượng tồn kho toàn hệ thống còn: usedQuantity < totalQuantity.
     *         - Kiểm tra số lần tài khoản đã dùng so với maxUsesPerUser.
     * Bước 4: Tự động lưu vào Ví (Auto-claim): Nếu khách hàng có mã nhưng chưa lưu vào UserVoucher, hệ thống
     *         tự động tạo bản ghi lưu vào ví và gắn cờ `newlyClaimed = true` để UI hiển thị thông báo chúc mừng.
     * Bước 5: Kiểm tra giá trị đơn hàng tối thiểu: subtotal >= minOrderAmount.
     * Bước 6: Tính toán mức giảm thực tế:
     *         - PERCENTAGE: (subtotal * discountValue) / 100, chặn trần bởi maxDiscountAmount nếu có.
     *         - FIXED_AMOUNT: Giảm đúng số tiền quy định.
     *         - Tiền giảm luôn bị chặn bởi giá trị đơn hàng: min(discountAmount, subtotal).
     * Bước 7: Trả về VoucherCalculationResult kèm thông tin số lượt còn lại của tài khoản.
     */
    @Transactional(noRollbackFor = AppException.class)
    public VoucherCalculationResult calculateDiscount(ValidateVoucherRequest request, Long userId) {
        if (userId == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }

        Voucher voucher = voucherRepository.findByCodeIgnoreCase(request.getCode().trim())
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        // Kiểm tra hiệu lực, tồn kho và số lượt dùng còn lại của tài khoản trước
        validateVoucherConditions(voucher, userId, null);

        // Nếu người dùng chưa lưu mã vào Ví thì tự động lưu vào Ví cá nhân của họ
        boolean newlyClaimed = false;
        if (!userVoucherRepository.existsByUserIdAndVoucherId(userId, voucher.getId())) {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
            userVoucherRepository.save(UserVoucher.builder()
                    .user(user)
                    .voucher(voucher)
                    .claimedAt(LocalDateTime.now())
                    .build());
            newlyClaimed = true;
            log.info("Đã tự động lưu voucher [{}] vào Ví cá nhân của tài khoản [{}] khi nhập mã tại Checkout",
                    voucher.getCode(), user.getUsername());
        }

        // Kiểm tra điều kiện giá trị đơn hàng tối thiểu
        if (request.getSubtotal() != null
                && voucher.getMinOrderAmount() != null
                && request.getSubtotal().compareTo(voucher.getMinOrderAmount()) < 0) {
            if (newlyClaimed) {
                throw new AppException(
                        "Đã lưu mã " + voucher.getCode() + " vào Ví Voucher của bạn! Tuy nhiên đơn hàng chưa đạt giá trị tối thiểu để áp dụng mã này."
                );
            }
            throw new AppException(ErrorCode.VOUCHER_MIN_ORDER_NOT_MET);
        }

        BigDecimal discountAmount = computeDiscount(voucher, request.getSubtotal());
        BigDecimal finalAmount = request.getSubtotal().subtract(discountAmount).max(BigDecimal.ZERO);

        int maxUses = (voucher.getMaxUsesPerUser() != null && voucher.getMaxUsesPerUser() > 0)
                ? voucher.getMaxUsesPerUser()
                : 1;
        int userUsedCount = (int) voucherUsageRepository.countByVoucherIdAndUserIdAndStatusIn(
                voucher.getId(), userId, CONSUMED_STATUSES);
        int remainingUserUses = Math.max(0, maxUses - userUsedCount);

        return VoucherCalculationResult.builder()
                .voucherId(voucher.getId())
                .code(voucher.getCode())
                .name(voucher.getName())
                .discountType(voucher.getDiscountType())
                .discountValue(voucher.getDiscountValue())
                .discountAmount(discountAmount)
                .subtotal(request.getSubtotal())
                .finalAmount(finalAmount)
                .maxUsesPerUser(maxUses)
                .userUsedCount(userUsedCount)
                .remainingUserUses(remainingUserUses)
                .newlyClaimed(newlyClaimed)
                .build();
    }

    /**
     * =====================================================================================
     * HÀM 2: ÁP DỤNG VOUCHER KHI ĐẶT HÀNG (APPLY VOUCHER WITH PESSIMISTIC WRITE LOCK)
     * =====================================================================================
     * 
     * THIẾT KẾ BẢO VỆ GIAO DỊCH & CHỐNG RACE CONDITION:
     * - Khi nhiều người dùng cùng lúc đặt hàng sử dụng cùng 1 mã giảm giá sắp hết, hàm này sử dụng
     *   `findByCodeWithLock` với cơ chế PESSIMISTIC_WRITE (tương đương `SELECT ... FOR UPDATE`).
     * - Database sẽ khóa dòng voucher đó lại; các giao dịch khác phải xếp hàng chờ cho đến khi transaction
     *   hiện tại hoàn tất commit hoặc rollback.
     * 
     * LUỒNG XỬ LÝ (PROCESS FLOW):
     * Bước 1: Khóa dòng Voucher trong DB Transaction bằng Pessimistic Lock.
     * Bước 2: Kiểm tra lại các điều kiện hợp lệ (Validate Conditions) và hạn mức tài khoản (maxUsesPerUser).
     * Bước 3: Double Check tồn kho trong Transaction Lock: usedQuantity < totalQuantity.
     *         Nếu đã hết suất -> ném VOUCHER_OUT_OF_STOCK ngay lập tức.
     * Bước 4: Tự động lưu vào Ví nếu tài khoản chưa có bản ghi UserVoucher.
     * Bước 5: Tính tiền giảm giá thực tế (computeDiscount).
     * Bước 6: Trừ tồn kho ngay: `usedQuantity = usedQuantity + 1` và lưu vào DB.
     * Bước 7: Tạo bản ghi sử dụng VoucherUsage:
     *         - COD: Trạng thái ban đầu là `USED`.
     *         - VNPay: Trạng thái ban đầu là `PENDING_PAYMENT` (đang giữ chỗ thanh toán).
     *         Nhờ đó, dù khách hàng mở nhiều tab hoặc tạo nhiều đơn liên tiếp, hệ thống đều nhận diện
     *         đã tiêu hao lượt dùng và chặn đứng hành vi gian lận.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BigDecimal applyVoucherForOrder(String code, User user, Order order, BigDecimal subtotal, boolean confirmImmediately) {
        if (code == null || code.trim().isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (user == null || user.getId() == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }

        // Lock PESSIMISTIC_WRITE để khóa dòng voucher này trong DB Transaction
        Voucher voucher = voucherRepository.findByCodeWithLock(code.trim())
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        // Kiểm tra điều kiện áp dụng (bao gồm giới hạn số lần dùng trên 1 tài khoản maxUsesPerUser)
        validateVoucherConditions(voucher, user.getId(), subtotal);

        // Kiểm tra số lượng tồn (Double check trong transaction lock)
        if (voucher.getUsedQuantity() >= voucher.getTotalQuantity()) {
            throw new AppException(ErrorCode.VOUCHER_OUT_OF_STOCK);
        }

        // Nếu tài khoản chưa lưu voucher vào Ví cá nhân thì tự động lưu vào Ví
        if (!userVoucherRepository.existsByUserIdAndVoucherId(user.getId(), voucher.getId())) {
            userVoucherRepository.save(UserVoucher.builder()
                    .user(user)
                    .voucher(voucher)
                    .claimedAt(LocalDateTime.now())
                    .build());
        }

        // Tính tiền giảm giá
        BigDecimal discountAmount = computeDiscount(voucher, subtotal);

        // Khấu trừ ngay lượt sử dụng khi đơn hàng được đặt (cả COD lẫn VNPay)
        voucher.setUsedQuantity(voucher.getUsedQuantity() + 1);
        voucherRepository.save(voucher);

        VoucherUsageStatus initialStatus = confirmImmediately
                ? VoucherUsageStatus.USED
                : VoucherUsageStatus.PENDING_PAYMENT;

        VoucherUsage usage = VoucherUsage.builder()
                .voucher(voucher)
                .user(user)
                .order(order)
                .discountAmount(discountAmount)
                .status(initialStatus)
                .build();
        voucherUsageRepository.save(usage);

        log.info("Áp dụng voucher [{}] (status={}) cho tài khoản [{}], đơn hàng [{}], giảm: {}",
                voucher.getCode(), initialStatus, user.getUsername(),
                order != null ? order.getOrderCode() : "N/A", discountAmount);

        return discountAmount;
    }

    /**
     * =====================================================================================
     * HÀM 3: XÁC NHẬN THANH TOÁN THÀNH CÔNG (CONFIRM PAYMENT)
     * =====================================================================================
     * - Được gọi khi VNPay IPN / Return URL trả về trạng thái giao dịch thành công.
     * - Chuyển trạng thái VoucherUsage từ PENDING_PAYMENT sang USED để hoàn tất chu kỳ.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirmVoucherPayment(Order order) {
        if (order == null) return;

        voucherUsageRepository.findByOrder(order).ifPresent(usage -> {
            if (usage.getStatus() == VoucherUsageStatus.PENDING_PAYMENT) {
                usage.setStatus(VoucherUsageStatus.USED);
                voucherUsageRepository.save(usage);

                log.info("Xác nhận thanh toán thành công cho đơn [{}], voucher [{}] chuyển sang trạng thái USED",
                        order.getOrderCode(), usage.getVoucher().getCode());
            }
        });
    }

    /**
     * =====================================================================================
     * HÀM 4: CƠ CHẾ HOÀN LƯỢT DÙNG (VOUCHER ROLLBACK MECHANISM)
     * =====================================================================================
     * - Được kích hoạt khi: Đơn hàng bị HỦY (Cancel) hoặc Giao dịch VNPay thất bại / quá hạn 15 phút.
     * - Xử lý logic:
     *   1. Giảm usedQuantity của Voucher bằng câu lệnh nguyên tử DB `decrementUsedQuantity(voucherId)`.
     *   2. Đổi trạng thái VoucherUsage sang `ROLLED_BACK`, ghi nhận `rollbackAt = LocalDateTime.now()`.
     *   3. Người dùng được hoàn lại quyền sử dụng mã cho đơn hàng tiếp theo mà không bị trừ oan.
     */
    @Transactional
    public void rollbackVoucher(Order order) {
        if (order == null) return;

        voucherUsageRepository.findByOrder(order).ifPresent(usage -> {
            if (usage.getStatus() == VoucherUsageStatus.USED
                    || usage.getStatus() == VoucherUsageStatus.PENDING_PAYMENT) {
                Voucher voucher = usage.getVoucher();
                voucherRepository.decrementUsedQuantity(voucher.getId());

                usage.setStatus(VoucherUsageStatus.ROLLED_BACK);
                usage.setRollbackAt(LocalDateTime.now());
                voucherUsageRepository.save(usage);

                log.info("Rollback voucher [{}] về ROLLED_BACK và hoàn lại lượt dùng cho đơn [{}]",
                        voucher.getCode(), order.getOrderCode());
            }
        });
    }

    /**
     * 4. Lấy danh sách voucher công khai khả dụng cho khách hàng (kèm số lượt đã dùng và trạng thái đã lưu vào ví)
     * - Đối với tài khoản mới chưa có đơn hàng nào: tự động tặng voucher WELCOME50K thông qua thông báo và hiển thị
     *   ở Trang chủ cùng với các voucher khác.
     * - Đối với tài khoản đã từng có đơn hàng: ẩn voucher WELCOME50K (chỉ dành cho đơn hàng đầu tiên).
     */
    @Transactional
    public List<VoucherResponse> getAvailableVouchers(Long userId) {
        try {
            notificationRepository.deleteLegacyVipNotifications();
        } catch (Exception ignored) {
        }

        boolean hasOrders = false;
        Map<Long, LocalDateTime> claimedMap = new HashMap<>();
        if (userId != null) {
            hasOrders = syncNewAccountWelcomeVoucher(userId);
            userVoucherRepository.findByUserId(userId).forEach(uv -> {
                if (uv.getVoucher() != null && uv.getVoucher().getId() != null) {
                    claimedMap.put(uv.getVoucher().getId(), uv.getClaimedAt());
                }
            });
        }

        final boolean userAlreadyHasOrders = hasOrders;
        return voucherRepository.findAvailableVouchers(VoucherStatus.ACTIVE, LocalDateTime.now())
                .stream()
                .filter(v -> {
                    if (userId != null && userAlreadyHasOrders && WELCOME_VOUCHER_CODE.equalsIgnoreCase(v.getCode())) {
                        return false;
                    }
                    return true;
                })
                .map(v -> {
                    boolean claimed = userId != null && claimedMap.containsKey(v.getId());
                    LocalDateTime claimedAt = claimed ? claimedMap.get(v.getId()) : null;
                    return mapToVoucherResponse(v, userId, claimed, claimedAt);
                })
                .toList();
    }

    /**
     * 4b. Khách hàng lưu Voucher vào Ví cá nhân theo ID
     */
    @Transactional
    public VoucherResponse claimVoucher(Long voucherId, User user) {
        if (user == null || user.getId() == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }

        Voucher voucher = voucherRepository.findById(voucherId)
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        var existing = userVoucherRepository.findByUserIdAndVoucherId(user.getId(), voucher.getId());
        if (existing.isPresent()) {
            return mapToVoucherResponse(voucher, user.getId(), true, existing.get().getClaimedAt());
        }

        validateVoucherConditions(voucher, user.getId(), null);

        UserVoucher saved = userVoucherRepository.save(UserVoucher.builder()
                .user(user)
                .voucher(voucher)
                .claimedAt(LocalDateTime.now())
                .build());

        log.info("Tài khoản [{}] đã lưu voucher [{}] vào Ví cá nhân", user.getUsername(), voucher.getCode());
        return mapToVoucherResponse(voucher, user.getId(), true, saved.getClaimedAt());
    }

    /**
     * 4c. Khách hàng nhập mã code để lưu Voucher vào Ví cá nhân
     */
    @Transactional
    public VoucherResponse claimVoucherByCode(String code, User user) {
        if (user == null || user.getId() == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        if (code == null || code.trim().isEmpty()) {
            throw new AppException(ErrorCode.VOUCHER_NOT_FOUND);
        }

        Voucher voucher = voucherRepository.findByCodeIgnoreCase(code.trim())
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        if (userVoucherRepository.existsByUserIdAndVoucherId(user.getId(), voucher.getId())) {
            throw new AppException(ErrorCode.VOUCHER_ALREADY_CLAIMED);
        }

        validateVoucherConditions(voucher, user.getId(), null);

        UserVoucher saved = userVoucherRepository.save(UserVoucher.builder()
                .user(user)
                .voucher(voucher)
                .claimedAt(LocalDateTime.now())
                .build());

        log.info("Tài khoản [{}] đã nhập mã và lưu voucher [{}] vào Ví cá nhân", user.getUsername(), voucher.getCode());
        return mapToVoucherResponse(voucher, user.getId(), true, saved.getClaimedAt());
    }

    /**
     * 4d. Lấy danh sách Voucher trong Ví cá nhân của tài khoản đang đăng nhập
     */
    @Transactional
    public List<VoucherResponse> getMyVouchers(Long userId) {
        if (userId == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }

        boolean hasOrders = syncNewAccountWelcomeVoucher(userId);

        return userVoucherRepository.findAllByUserIdWithVoucher(userId)
                .stream()
                .filter(uv -> uv.getVoucher() != null && uv.getVoucher().getDeletedAt() == null)
                .filter(uv -> {
                    if (hasOrders && WELCOME_VOUCHER_CODE.equalsIgnoreCase(uv.getVoucher().getCode())) {
                        long used = voucherUsageRepository.countByVoucherIdAndUserIdAndStatusIn(
                                uv.getVoucher().getId(), userId, CONSUMED_STATUSES);
                        if (used == 0) {
                            userVoucherRepository.delete(uv);
                            return false;
                        }
                    }
                    return true;
                })
                .map(uv -> mapToVoucherResponse(uv.getVoucher(), userId, true, uv.getClaimedAt()))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * Kiểm tra tài khoản mới chưa có đơn hàng nào để tự động tặng voucher WELCOME50K và thông báo
     */
    private boolean syncNewAccountWelcomeVoucher(Long userId) {
        if (userId == null) return false;
        boolean hasOrders = orderRepository.existsByUserId(userId);
        if (!hasOrders) {
            userRepository.findById(userId).ifPresent(this::grantWelcomeVoucher);
        }
        return hasOrders;
    }

    /**
     * =====================================================================================
     * HÀM 5: CHƯƠNG TRÌNH TẶNG VOUCHER TÂN THỦ (WELCOME VOUCHER FOR NEW CUSTOMERS)
     * =====================================================================================
     * 
     * QUY TẮC NGHIỆP VỤ:
     * - Đối tượng áp dụng: Chỉ dành riêng cho tài khoản mới CHƯA CÓ BẤT KỲ ĐƠN HÀNG NÀO (orderRepository.existsByUserId == false).
     * - Cơ chế tự động:
     *   1. Tự động kiểm tra hoặc khởi tạo mã hệ thống WELCOME50K (Giảm 50.000đ cho đơn từ 300.000đ, maxUsesPerUser = 1).
     *   2. Tự động gắn voucher vào Ví cá nhân (UserVoucher) của tài khoản mà khách hàng không cần nhập mã thủ công.
     *   3. Bắn thông báo đẩy (Notification) vào chuông thông báo để thu hút khách hàng trải nghiệm mua sắm lần đầu.
     *   4. Khi tài khoản đã phát sinh đơn hàng đầu tiên, mã WELCOME50K sẽ tự động bị ẩn khỏi danh sách voucher công khai.
     */
    @Transactional
    public void grantWelcomeVoucher(User newUser) {
        if (newUser == null || newUser.getId() == null) {
            return;
        }
        try {
            if (orderRepository.existsByUserId(newUser.getId())) {
                return;
            }

            LocalDateTime now = LocalDateTime.now();
            Voucher welcomeVoucher = voucherRepository.findByCodeIgnoreCase(WELCOME_VOUCHER_CODE)
                    .map(v -> {
                        boolean changed = false;
                        if (v.getStatus() != VoucherStatus.ACTIVE) {
                            v.setStatus(VoucherStatus.ACTIVE);
                            changed = true;
                        }
                        if (v.getEndDate() == null || v.getEndDate().isBefore(now)) {
                            v.setEndDate(now.plusYears(1));
                            changed = true;
                        }
                        if (v.getUsedQuantity() >= v.getTotalQuantity()) {
                            v.setTotalQuantity(v.getTotalQuantity() + 200);
                            changed = true;
                        }
                        return changed ? voucherRepository.save(v) : v;
                    })
                    .orElseGet(() -> voucherRepository.save(Voucher.builder()
                            .code(WELCOME_VOUCHER_CODE)
                            .name("Ưu đãi tài khoản mới chưa có đơn hàng")
                            .description("Giảm ngay 50.000đ cho đơn hàng đầu tiên từ 300.000đ dành cho tài khoản mới chưa có đơn hàng nào.")
                            .discountType(DiscountType.FIXED_AMOUNT)
                            .discountValue(new BigDecimal("50000"))
                            .maxDiscountAmount(null)
                            .minOrderAmount(new BigDecimal("300000"))
                            .totalQuantity(500)
                            .usedQuantity(0)
                            .maxUsesPerUser(1)
                            .startDate(now.minusDays(1))
                            .endDate(now.plusYears(1))
                            .status(VoucherStatus.ACTIVE)
                            .build()));

            boolean newlyAddedToWallet = false;
            if (!userVoucherRepository.existsByUserIdAndVoucherId(newUser.getId(), welcomeVoucher.getId())) {
                userVoucherRepository.save(UserVoucher.builder()
                        .user(newUser)
                        .voucher(welcomeVoucher)
                        .claimedAt(now)
                        .build());
                newlyAddedToWallet = true;
            }

            if (newUser.getUsername() != null && !newUser.getUsername().isBlank()) {
                boolean hasPromoNotif = notificationRepository.existsByUsernameAndType(
                        newUser.getUsername(), NotificationType.PROMOTION);
                if (newlyAddedToWallet || !hasPromoNotif) {
                    notificationService.push(
                            newUser.getUsername(),
                            NotificationType.PROMOTION,
                            "Quà tặng tài khoản mới chưa có đơn hàng!",
                            "Tặng bạn mã giảm giá WELCOME50K (Giảm 50.000đ cho đơn đầu tiên từ 300.000đ). Voucher đã được thêm vào Ví và hiển thị tại Trang chủ!",
                            welcomeVoucher.getId()
                    );
                }
            }

            if (newlyAddedToWallet) {
                log.info("Đã tự động tặng voucher tài khoản mới chưa có đơn hàng [{}] cho [{}]",
                        welcomeVoucher.getCode(), newUser.getUsername());
            }
        } catch (Exception e) {
            log.warn("Không thể cấp voucher tài khoản mới tự động cho user {}: {}", newUser.getUsername(), e.getMessage());
        }
    }

    /**
     * 5. Quản lý Admin: Tạo mới Voucher
     */
    @Transactional
    public VoucherResponse createVoucher(CreateVoucherRequest request) {
        if (voucherRepository.existsByCodeIgnoreCase(request.getCode().trim())) {
            throw new AppException(ErrorCode.VOUCHER_CODE_DUPLICATE);
        }

        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new AppException(ErrorCode.BAD_REQUEST);
        }

        int maxUsesPerUser = (request.getMaxUsesPerUser() != null && request.getMaxUsesPerUser() > 0)
                ? request.getMaxUsesPerUser()
                : 1;
        if (maxUsesPerUser > request.getTotalQuantity()) {
            throw new AppException("Số lượt dùng tối đa cho mỗi tài khoản không được vượt quá tổng số lượng voucher.");
        }

        Voucher voucher = Voucher.builder()
                .code(request.getCode().trim().toUpperCase())
                .name(request.getName().trim())
                .description(request.getDescription())
                .discountType(request.getDiscountType())
                .discountValue(request.getDiscountValue())
                .maxDiscountAmount(request.getMaxDiscountAmount())
                .minOrderAmount(request.getMinOrderAmount() != null ? request.getMinOrderAmount() : BigDecimal.ZERO)
                .totalQuantity(request.getTotalQuantity())
                .usedQuantity(0)
                .maxUsesPerUser(maxUsesPerUser)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .status(request.getStatus() != null ? request.getStatus() : VoucherStatus.ACTIVE)
                .build();

        return mapToVoucherResponse(voucherRepository.save(voucher));
    }

    /**
     * 6. Quản lý Admin: Lấy danh sách tất cả voucher có phân trang
     */
    @Transactional(readOnly = true)
    public Page<VoucherResponse> getAllVouchers(Pageable pageable) {
        return voucherRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(this::mapToVoucherResponse);
    }

    /**
     * 7. Quản lý Admin: Đổi trạng thái Voucher (ACTIVE <-> INACTIVE)
     */
    @Transactional
    public VoucherResponse toggleVoucherStatus(Long voucherId) {
        Voucher voucher = voucherRepository.findById(voucherId)
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        voucher.setStatus(voucher.getStatus() == VoucherStatus.ACTIVE ? VoucherStatus.INACTIVE : VoucherStatus.ACTIVE);
        return mapToVoucherResponse(voucherRepository.save(voucher));
    }

    /**
     * 8. Quản lý Admin: Cập nhật thông tin Voucher
     */
    @Transactional
    public VoucherResponse updateVoucher(Long voucherId, UpdateVoucherRequest request) {
        Voucher voucher = voucherRepository.findById(voucherId)
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new AppException(ErrorCode.BAD_REQUEST);
        }

        int maxUsesPerUser = (request.getMaxUsesPerUser() != null && request.getMaxUsesPerUser() > 0)
                ? request.getMaxUsesPerUser()
                : 1;
        if (maxUsesPerUser > request.getTotalQuantity()) {
            throw new AppException("Số lượt dùng tối đa cho mỗi tài khoản không được vượt quá tổng số lượng voucher.");
        }

        voucher.setName(request.getName().trim());
        voucher.setDescription(request.getDescription());
        voucher.setDiscountType(request.getDiscountType());
        voucher.setDiscountValue(request.getDiscountValue());
        voucher.setMaxDiscountAmount(request.getMaxDiscountAmount());
        voucher.setMinOrderAmount(request.getMinOrderAmount() != null ? request.getMinOrderAmount() : BigDecimal.ZERO);
        voucher.setTotalQuantity(request.getTotalQuantity());
        voucher.setMaxUsesPerUser(maxUsesPerUser);
        voucher.setStartDate(request.getStartDate());
        voucher.setEndDate(request.getEndDate());
        if (request.getStatus() != null) {
            voucher.setStatus(request.getStatus());
        }

        return mapToVoucherResponse(voucherRepository.save(voucher));
    }

    /**
     * 9. Quản lý Admin: Xóa mềm (Ẩn) Voucher, không làm đứt gãy khóa ngoại với các đơn hàng đã dùng (voucher_usages)
     */
    @Transactional
    public void deleteVoucher(Long voucherId) {
        Voucher voucher = voucherRepository.findById(voucherId)
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));
        voucher.setDeletedAt(LocalDateTime.now());
        voucher.setStatus(VoucherStatus.INACTIVE);
        voucherRepository.save(voucher);
        log.info("Đã xóa mềm (ẩn) voucher [{}] (id: {}) thành công", voucher.getCode(), voucher.getId());
    }

    // --- Private Helper Methods ---

    private void validateVoucherConditions(Voucher voucher, Long userId, BigDecimal subtotal) {
        if (voucher.getDeletedAt() != null || voucher.getStatus() != VoucherStatus.ACTIVE) {
            throw new AppException(ErrorCode.VOUCHER_INVALID_OR_EXPIRED);
        }

        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(voucher.getStartDate()) || now.isAfter(voucher.getEndDate())) {
            throw new AppException(ErrorCode.VOUCHER_INVALID_OR_EXPIRED);
        }

        if (voucher.getUsedQuantity() >= voucher.getTotalQuantity()) {
            throw new AppException(ErrorCode.VOUCHER_OUT_OF_STOCK);
        }

        if (subtotal != null && voucher.getMinOrderAmount() != null && subtotal.compareTo(voucher.getMinOrderAmount()) < 0) {
            throw new AppException(ErrorCode.VOUCHER_MIN_ORDER_NOT_MET);
        }

        int maxUsesPerUser = (voucher.getMaxUsesPerUser() != null && voucher.getMaxUsesPerUser() > 0)
                ? voucher.getMaxUsesPerUser()
                : 1;

        if (userId != null) {
            if (WELCOME_VOUCHER_CODE.equalsIgnoreCase(voucher.getCode()) && orderRepository.existsByUserId(userId)) {
                throw new AppException("Mã giảm giá WELCOME50K chỉ áp dụng cho tài khoản mới chưa có đơn hàng nào.");
            }

            // Kiểm tra tổng số lần tài khoản này đã sử dụng voucher (bao gồm cả USED và PENDING_PAYMENT)
            long usedCount = voucherUsageRepository.countByVoucherIdAndUserIdAndStatusIn(
                    voucher.getId(), userId, CONSUMED_STATUSES);
            if (usedCount >= maxUsesPerUser) {
                throw new AppException(ErrorCode.VOUCHER_USER_MAX_USES_REACHED);
            }
        }
    }

    private BigDecimal computeDiscount(Voucher voucher, BigDecimal subtotal) {
        BigDecimal discount;
        if (voucher.getDiscountType() == DiscountType.PERCENTAGE) {
            discount = subtotal.multiply(voucher.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            if (voucher.getMaxDiscountAmount() != null && discount.compareTo(voucher.getMaxDiscountAmount()) > 0) {
                discount = voucher.getMaxDiscountAmount();
            }
        } else {
            discount = voucher.getDiscountValue();
        }
        return discount.min(subtotal);
    }

    private VoucherResponse mapToVoucherResponse(Voucher voucher) {
        return mapToVoucherResponse(voucher, null, false, null);
    }

    private VoucherResponse mapToVoucherResponse(Voucher voucher, Long userId) {
        Boolean isClaimed = false;
        LocalDateTime claimedAt = null;
        if (userId != null && voucher.getId() != null) {
            var uv = userVoucherRepository.findByUserIdAndVoucherId(userId, voucher.getId());
            if (uv.isPresent()) {
                isClaimed = true;
                claimedAt = uv.get().getClaimedAt();
            }
        }
        return mapToVoucherResponse(voucher, userId, isClaimed, claimedAt);
    }

    private VoucherResponse mapToVoucherResponse(Voucher voucher, Long userId, Boolean isClaimed, LocalDateTime claimedAt) {
        int remaining = Math.max(0, voucher.getTotalQuantity() - voucher.getUsedQuantity());
        int maxUses = (voucher.getMaxUsesPerUser() != null && voucher.getMaxUsesPerUser() > 0)
                ? voucher.getMaxUsesPerUser()
                : 1;
        Integer userUsedCount = null;
        Integer remainingUserUses = null;
        if (userId != null) {
            int used = (int) voucherUsageRepository.countByVoucherIdAndUserIdAndStatusIn(
                    voucher.getId(), userId, CONSUMED_STATUSES);
            userUsedCount = used;
            remainingUserUses = Math.max(0, maxUses - used);
        }

        boolean validForUser = voucher.isValid()
                && (remainingUserUses == null || remainingUserUses > 0);

        return VoucherResponse.builder()
                .id(voucher.getId())
                .code(voucher.getCode())
                .name(voucher.getName())
                .description(voucher.getDescription())
                .discountType(voucher.getDiscountType())
                .discountValue(voucher.getDiscountValue())
                .maxDiscountAmount(voucher.getMaxDiscountAmount())
                .minOrderAmount(voucher.getMinOrderAmount())
                .totalQuantity(voucher.getTotalQuantity())
                .usedQuantity(voucher.getUsedQuantity())
                .remainingQuantity(remaining)
                .maxUsesPerUser(maxUses)
                .userUsedCount(userUsedCount)
                .remainingUserUses(remainingUserUses)
                .isClaimed(Boolean.TRUE.equals(isClaimed))
                .claimedAt(claimedAt)
                .startDate(voucher.getStartDate())
                .endDate(voucher.getEndDate())
                .status(voucher.getStatus())
                .isValid(validForUser)
                .createdAt(voucher.getCreatedAt())
                .build();
    }
}
