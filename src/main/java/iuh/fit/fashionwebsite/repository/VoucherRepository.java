package iuh.fit.fashionwebsite.repository;

import iuh.fit.fashionwebsite.entity.Voucher;
import iuh.fit.fashionwebsite.enums.VoucherStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface VoucherRepository extends JpaRepository<Voucher, Long> {

    Optional<Voucher> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    /**
     * Lock dòng Voucher (PESSIMISTIC_WRITE) khi checkout đặt hàng,
     * ngăn chặn xung đột đồng thời (Race Condition) và bán âm voucher (Overselling).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Voucher v WHERE UPPER(v.code) = UPPER(:code)")
    Optional<Voucher> findByCodeWithLock(@Param("code") String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Voucher v WHERE v.id = :id")
    Optional<Voucher> findByIdWithLock(@Param("id") Long id);

    /**
     * Giảm số lượng đã dùng khi rollback (Huỷ đơn hàng / Thanh toán lỗi)
     */
    @Modifying
    @Query("UPDATE Voucher v SET v.usedQuantity = v.usedQuantity - 1 WHERE v.id = :id AND v.usedQuantity > 0")
    int decrementUsedQuantity(@Param("id") Long id);

    /**
     * Lấy danh sách voucher đang hoạt động và còn thời hạn
     */
    @Query("SELECT v FROM Voucher v WHERE v.status = :status " +
           "AND v.startDate <= :now AND v.endDate >= :now " +
           "AND v.usedQuantity < v.totalQuantity ORDER BY v.createdAt DESC")
    List<Voucher> findAvailableVouchers(
            @Param("status") VoucherStatus status,
            @Param("now") LocalDateTime now
    );

    Page<Voucher> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
