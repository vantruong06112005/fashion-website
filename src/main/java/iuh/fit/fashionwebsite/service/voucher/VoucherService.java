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
     * 1. Validate và tính toán giảm giá tạm thời (Client gọi khi nhập code ở Giỏ hàng / Checkout)
     * - Nếu mã không tồn tại: báo lỗi VOUCHER_NOT_FOUND ("Mã giảm giá không tồn tại").
     * - Nếu người dùng chưa lưu mã nhưng có mã để nhập ở trang thanh toán: tự động lưu voucher đó vào Ví của người dùng
     *   và trả về cờ newlyClaimed = true để hiển thị thông báo đã lưu voucher cho khách hàng.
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
     * 2. Áp dụng Voucher khi ĐẶT HÀNG (Checkout) với Pessimistic Write Lock
     * - Nếu tài khoản chưa có voucher trong Ví thì tự động lưu vào Ví cá nhân (user_vouchers).
     * - Trừ ngay 1 lượt dùng (usedQuantity + 1) và ghi nhận lượt dùng cho tài khoản ngay khi tạo đơn
     *   (dù COD hay VNPay) để không thể dùng lại vượt quá maxUsesPerUser.
     * - Chỉ khi đơn bị hủy hoặc thanh toán VNPay thất bại mới rollback hoàn lại lượt dùng.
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
     * 3. Xác nhận thanh toán thành công: Chuyển trạng thái lượt dùng từ PENDING_PAYMENT sang USED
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
     * 4. Cơ chế Rollback: Hoàn lại lượt dùng khi đơn hàng bị huỷ hoặc thanh toán VNPay thất bại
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
     * 4e. Tự động tặng Voucher (WELCOME50K) vào Ví cá nhân và gửi thông báo cho tài khoản mới chưa có đơn hàng nào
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
