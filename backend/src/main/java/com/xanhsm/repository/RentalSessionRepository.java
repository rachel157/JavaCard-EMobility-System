package com.xanhsm.repository;

import com.xanhsm.entity.RentalSession;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface RentalSessionRepository extends JpaRepository<RentalSession, Long>, JpaSpecificationExecutor<RentalSession> {

    Optional<RentalSession> findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(String vehicleId, String status);

    Optional<RentalSession> findFirstByCardUidAndStatusOrderByCheckoutAtDesc(String cardUid, String status);

    List<RentalSession> findAllByOrderByCheckoutAtDesc();

    Page<RentalSession> findAllByOrderByCheckoutAtDescIdDesc(Pageable pageable);

    List<RentalSession> findByCustomerIdOrderByCheckoutAtDesc(Long customerId);

    boolean existsByCardUid(String cardUid);

    boolean existsByCardUidAndStatus(String cardUid, String status);

    long countByStatusIgnoreCase(String status);

    @Query("SELECT COALESCE(SUM(r.finalFee), 0) FROM RentalSession r WHERE r.finalFee IS NOT NULL")
    long sumFinalFee();
}
