package iuh.fit.fashionwebsite.repository;

import iuh.fit.fashionwebsite.entity.UserVoucher;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserVoucherRepository extends JpaRepository<UserVoucher, Long> {

    boolean existsByUserIdAndVoucherId(Long userId, Long voucherId);

    Optional<UserVoucher> findByUserIdAndVoucherId(Long userId, Long voucherId);

    @Query("SELECT uv FROM UserVoucher uv JOIN FETCH uv.voucher v WHERE uv.user.id = :userId ORDER BY uv.claimedAt DESC")
    List<UserVoucher> findAllByUserIdWithVoucher(@Param("userId") Long userId);

    List<UserVoucher> findByUserId(Long userId);
}
