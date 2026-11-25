package iuh.fit.fashionwebsite.service.voucher;

import iuh.fit.fashionwebsite.dto.voucher.CreateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.UpdateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.ValidateVoucherRequest;
import iuh.fit.fashionwebsite.dto.voucher.VoucherCalculationResult;
import iuh.fit.fashionwebsite.dto.voucher.VoucherResponse;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.entity.Voucher;
import iuh.fit.fashionwebsite.entity.VoucherUsage;
import iuh.fit.fashionwebsite.enums.DiscountType;
import iuh.fit.fashionwebsite.enums.VoucherStatus;
import iuh.fit.fashionwebsite.enums.VoucherUsageStatus;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.ErrorCode;
import iuh.fit.fashionwebsite.repository.VoucherRepository;
import iuh.fit.fashionwebsite.repository.VoucherUsageRepository;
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
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class VoucherService {

    private final VoucherRepository voucherRepository;
    private final VoucherUsageRepository voucherUsageRepository;

    /**
     * 1. Validate và tính toán giảm giá tạm thời (Client gọi khi nhập code ở Giỏ hàng / Checkout)
     */
    @Transactional(readOnly = true)
    public VoucherCalculationResult calculateDiscount(ValidateVoucherRequest request, Long userId) {
        Voucher voucher = voucherRepository.findByCodeIgnoreCase(request.getCode().trim())
                .orElseThrow(() -> new AppException(ErrorCode.VOUCHER_NOT_FOUND));

        validateVoucherConditions(voucher, userId, request.getSubtotal());

        BigDecimal discountAmount = computeDiscount(voucher, request.getSubtotal());
        BigDecimal finalAmount = request.getSubtotal().subtract(discountAmount).max(BigDecimal.ZERO);

        int maxUses = (voucher.getMaxUsesPerUser() != null && voucher.getMaxUsesPerUser() > 0)
                ? voucher.getMaxUsesPerUser()
                : 1;
        int userUsedCount = userId != null
                ? (int) voucherUsageRepository.countByVoucherIdAndUserIdAndStatus(
                        voucher.getId(), userId, VoucherUsageStatus.USED)
                : 0;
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
                .build();
    }

    /**
     * 2. Áp dụng Voucher khi ĐẶT HÀNG (Checkout) với Pessimistic Write Lock
     * Đảm bảo mỗi tài khoản chỉ được dùng đúng số lần quy định (maxUsesPerUser) và không bị oversell:
     * - Với đơn COD (confirmImmediately = true): Đơn hàng được xác nhận ngay -> tính ngay 1 lượt USED và tăng usedQuantity.
     * - Với đơn VNPay (confirmImmediately = false): Đơn hàng đang chờ thanh toán online -> lưu PENDING_PAYMENT,
     *   khi VNPay thanh toán thành công mới chuyển sang USED và tăng usedQuantity.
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

        int maxUses = (voucher.getMaxUsesPerUser() != null && voucher.getMaxUsesPerUser() > 0)
                ? voucher.getMaxUsesPerUser()
                : 1;
        long usedCount = voucherUsageRepository.countByVoucherIdAndUserIdAndStatus(
                voucher.getId(), user.getId(), VoucherUsageStatus.USED);

        // Nếu tài khoản có các bản ghi PENDING_PAYMENT cũ (do thoát trang VNPay chưa thanh toán),
        // tự động hủy các bản ghi chờ cũ vượt quá hạn mức để không thể thanh toán vượt số lần cho phép
        List<VoucherUsage> pendingUsages = voucherUsageRepository
                .findByVoucherIdAndUserIdAndStatusOrderByCreatedAtAsc(
                        voucher.getId(), user.getId(), VoucherUsageStatus.PENDING_PAYMENT);
        int allowedRemainingPending = Math.max(0, (int) (maxUses - usedCount - 1));
        int toCancelCount = Math.max(0, pendingUsages.size() - allowedRemainingPending);
        for (int i = 0; i < toCancelCount; i++) {
            VoucherUsage stalePending = pendingUsages.get(i);
            stalePending.setStatus(VoucherUsageStatus.ROLLED_BACK);
            stalePending.setRollbackAt(LocalDateTime.now());
            voucherUsageRepository.save(stalePending);
        }

        // Tính tiền giảm giá
        BigDecimal discountAmount = computeDiscount(voucher, subtotal);

        VoucherUsageStatus initialStatus;
        if (confirmImmediately) {
            // Đơn COD được xác nhận ngay khi đặt hàng -> chính thức tính lượt dùng
            voucher.setUsedQuantity(voucher.getUsedQuantity() + 1);
            voucherRepository.save(voucher);
            initialStatus = VoucherUsageStatus.USED;
        } else {
            // Đơn VNPay chờ khách thanh toán thành công trên cổng VNPay
            initialStatus = VoucherUsageStatus.PENDING_PAYMENT;
        }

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
     * 3. Xác nhận thanh toán thành công: Chính thức tính lượt dùng voucher (usedQuantity + 1 và chuyển USED)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirmVoucherPayment(Order order) {
        if (order == null) return;

        voucherUsageRepository.findByOrder(order).ifPresent(usage -> {
            if (usage.getStatus() == VoucherUsageStatus.PENDING_PAYMENT) {
                Voucher voucher = usage.getVoucher();
                // Khóa voucher và tăng usedQuantity
                Voucher lockedVoucher = voucherRepository.findByIdWithLock(voucher.getId())
                        .orElse(voucher);

                lockedVoucher.setUsedQuantity(lockedVoucher.getUsedQuantity() + 1);
                voucherRepository.save(lockedVoucher);

                usage.setStatus(VoucherUsageStatus.USED);
                voucherUsageRepository.save(usage);

                log.info("Xác nhận thanh toán thành công cho đơn [{}], voucher [{}] chính thức tính lượt dùng (usedQuantity: {})",
                        order.getOrderCode(), lockedVoucher.getCode(), lockedVoucher.getUsedQuantity());
            }
        });
    }

    /**
     * 4. Cơ chế Rollback: Hoàn lại lượt dùng hoặc hủy trạng thái Pending khi đơn hàng bị huỷ hoặc thanh toán VNPay thất bại
     */
    @Transactional
    public void rollbackVoucher(Order order) {
        if (order == null) return;

        voucherUsageRepository.findByOrder(order).ifPresent(usage -> {
            if (usage.getStatus() == VoucherUsageStatus.USED) {
                // Đã tính usedQuantity thì trừ lại
                Voucher voucher = usage.getVoucher();
                voucherRepository.decrementUsedQuantity(voucher.getId());

                usage.setStatus(VoucherUsageStatus.ROLLED_BACK);
                usage.setRollbackAt(LocalDateTime.now());
                voucherUsageRepository.save(usage);

                log.info("Rollback voucher [{}] từ USED sang ROLLED_BACK cho đơn [{}]",
                        voucher.getCode(), order.getOrderCode());
            } else if (usage.getStatus() == VoucherUsageStatus.PENDING_PAYMENT) {
                // Nếu đang chờ thanh toán mà hủy đơn / thất bại thì chuyển sang ROLLED_BACK (không cần trừ usedQuantity)
                usage.setStatus(VoucherUsageStatus.ROLLED_BACK);
                usage.setRollbackAt(LocalDateTime.now());
                voucherUsageRepository.save(usage);

                log.info("Hủy bỏ voucher [{}] từ PENDING_PAYMENT sang ROLLED_BACK cho đơn [{}]",
                        usage.getVoucher().getCode(), order.getOrderCode());
            }
        });
    }

    /**
     * 4. Lấy danh sách voucher công khai khả dụng cho khách hàng (kèm số lượt đã dùng của tài khoản hiện tại)
     */
    @Transactional(readOnly = true)
    public List<VoucherResponse> getAvailableVouchers(Long userId) {
        return voucherRepository.findAvailableVouchers(VoucherStatus.ACTIVE, LocalDateTime.now())
                .stream()
                .map(v -> mapToVoucherResponse(v, userId))
                .toList();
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
            // Kiểm tra số lần tài khoản này đã sử dụng voucher thành công (USED)
            long usedCount = voucherUsageRepository.countByVoucherIdAndUserIdAndStatus(
                    voucher.getId(), userId, VoucherUsageStatus.USED);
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
        return mapToVoucherResponse(voucher, null);
    }

    private VoucherResponse mapToVoucherResponse(Voucher voucher, Long userId) {
        int remaining = Math.max(0, voucher.getTotalQuantity() - voucher.getUsedQuantity());
        int maxUses = (voucher.getMaxUsesPerUser() != null && voucher.getMaxUsesPerUser() > 0)
                ? voucher.getMaxUsesPerUser()
                : 1;
        Integer userUsedCount = null;
        Integer remainingUserUses = null;
        if (userId != null) {
            int used = (int) voucherUsageRepository.countByVoucherIdAndUserIdAndStatus(
                    voucher.getId(), userId, VoucherUsageStatus.USED);
            userUsedCount = used;
            remainingUserUses = Math.max(0, maxUses - used);
        }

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
                .startDate(voucher.getStartDate())
                .endDate(voucher.getEndDate())
                .status(voucher.getStatus())
                .isValid(voucher.isValid())
                .createdAt(voucher.getCreatedAt())
                .build();
    }
}
