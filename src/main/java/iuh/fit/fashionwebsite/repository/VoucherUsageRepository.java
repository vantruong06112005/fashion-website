package iuh.fit.fashionwebsite.repository;

import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.VoucherUsage;
import iuh.fit.fashionwebsite.enums.VoucherUsageStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface VoucherUsageRepository extends JpaRepository<VoucherUsage, Long> {

    long countByVoucherIdAndUserIdAndStatus(Long voucherId, Long userId, VoucherUsageStatus status);

    long countByVoucherIdAndUserIdAndStatusIn(Long voucherId, Long userId, Collection<VoucherUsageStatus> statuses);

    List<VoucherUsage> findByVoucherIdAndUserIdAndStatusOrderByCreatedAtAsc(Long voucherId, Long userId, VoucherUsageStatus status);

    Optional<VoucherUsage> findByOrderAndStatus(Order order, VoucherUsageStatus status);

    Optional<VoucherUsage> findByOrder(Order order);

    Optional<VoucherUsage> findFirstByVoucherIdAndUserIdAndOrderIsNullOrderByCreatedAtDesc(Long voucherId, Long userId);

    List<VoucherUsage> findByOrderId(Long orderId);

    List<VoucherUsage> findByUserIdOrderByCreatedAtDesc(Long userId);
}
