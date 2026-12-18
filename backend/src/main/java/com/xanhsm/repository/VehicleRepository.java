package com.xanhsm.repository;

import com.xanhsm.entity.Vehicle;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VehicleRepository extends JpaRepository<Vehicle, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Vehicle v WHERE v.vehicleId = :vehicleId")
    Optional<Vehicle> findByIdForUpdate(@Param("vehicleId") String vehicleId);

    List<Vehicle> findByStationIdOrderByVehicleIdAsc(Long stationId);

    List<Vehicle> findAllByOrderByVehicleIdAsc();

    Optional<Vehicle> findByBatterySerial(String batterySerial);

    boolean existsByCurrentCardUid(String currentCardUid);
}
