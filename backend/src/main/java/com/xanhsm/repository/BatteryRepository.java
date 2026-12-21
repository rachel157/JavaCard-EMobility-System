package com.xanhsm.repository;

import com.xanhsm.entity.Battery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BatteryRepository extends JpaRepository<Battery, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Battery b WHERE b.batterySerial = :serial")
    Optional<Battery> findByIdForUpdate(@Param("serial") String serial);

    List<Battery> findAllByOrderByBatterySerialAsc();

    List<Battery> findByStationIdOrderByBatterySerialAsc(Long stationId);
}
