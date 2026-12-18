package com.xanhsm.repository;

import com.xanhsm.entity.RentalSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RentalSessionRepository extends JpaRepository<RentalSession, Long> {

    Optional<RentalSession> findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(String vehicleId, String status);

    List<RentalSession> findAllByOrderByCheckoutAtDesc();

    List<RentalSession> findByCustomerIdOrderByCheckoutAtDesc(Long customerId);

    boolean existsByCardUidAndStatus(String cardUid, String status);
}
