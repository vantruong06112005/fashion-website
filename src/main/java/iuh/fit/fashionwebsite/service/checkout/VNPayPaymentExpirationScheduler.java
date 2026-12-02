package iuh.fit.fashionwebsite.service.checkout;

import iuh.fit.fashionwebsite.entity.OrderItem;
import iuh.fit.fashionwebsite.entity.PaymentTransaction;
import iuh.fit.fashionwebsite.entity.ProductVariant;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.PaymentStatus;
import iuh.fit.fashionwebsite.enums.TransactionStatus;
import iuh.fit.fashionwebsite.repository.OrderItemRepository;
import iuh.fit.fashionwebsite.repository.PaymentTransactionRepository;
import iuh.fit.fashionwebsite.repository.ProductVariantRepository;
import iuh.fit.fashionwebsite.service.voucher.VoucherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class VNPayPaymentExpirationScheduler {
    private static final String VNPAY_METHOD_CODE = "FWDEMO1_VNPAY";

    private final PaymentTransactionRepository paymentTransactionRepository;
    private final OrderItemRepository orderItemRepository;
    private final ProductVariantRepository productVariantRepository;
    private final VoucherService voucherService;

    @Scheduled(fixedDelayString = "${payment.vnPay.expiration-check-delay-ms:30000}")
    @Transactional
    public void cancelExpiredPendingPayments() {
        LocalDateTime expirationTime = LocalDateTime.now().minusMinutes(15);
        List<PaymentTransaction> expiredCandidates =
                paymentTransactionRepository.findByStatusAndCreatedAtBeforeAndPaymentMethod_Code(
                        TransactionStatus.PENDING, expirationTime, VNPAY_METHOD_CODE);

        for (PaymentTransaction candidate : expiredCandidates) {
            PaymentTransaction transaction = paymentTransactionRepository
                    .findByRequestIdForUpdate(candidate.getRequestId())
                    .orElse(null);
            if (transaction == null
                    || transaction.getStatus() != TransactionStatus.PENDING
                    || transaction.getCreatedAt() == null
                    || transaction.getCreatedAt().isAfter(expirationTime)) {
                continue;
            }

            var order = transaction.getOrder();
            if (order.getOrderStatus() != OrderStatus.PENDING_PAYMENT
                    || order.getPaymentStatus() != PaymentStatus.PENDING) {
                continue;
            }

            transaction.setStatus(TransactionStatus.FAILED);
            order.setOrderStatus(OrderStatus.CANCELLED);
            order.setPaymentStatus(PaymentStatus.FAILED);

            List<OrderItem> orderItems = orderItemRepository.findAllByOrderId(order.getId());
            restock(orderItems);
            voucherService.rollbackVoucher(order);
            paymentTransactionRepository.save(transaction);

            log.info("Cancelled unpaid VNPay order {} after payment timeout",
                    order.getOrderCode());
        }
    }

    private void restock(List<OrderItem> orderItems) {
        List<ProductVariant> variants = new ArrayList<>();
        for (OrderItem item : orderItems) {
            ProductVariant variant = productVariantRepository.findById(
                    item.getProductVariant().getId()).orElseThrow();
            variant.setStockQuantity(variant.getStockQuantity() + item.getQuantity());
            variants.add(variant);
        }
        productVariantRepository.saveAll(variants);
    }
}
