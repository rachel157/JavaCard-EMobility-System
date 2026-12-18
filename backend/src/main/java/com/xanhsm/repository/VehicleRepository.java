package com.xanhsm.repository;

import com.xanhsm.entity.Vehicle;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VehicleRepository extends JpaRepository<Vehicle, String> {

    List<Vehicle> findByStationIdOrderByVehicleIdAsc(Long stationId);

    List<Vehicle> findAllByOrderByVehicleIdAsc();

    Optional<Vehicle> findByBatterySerial(String batterySerial);

    boolean existsByCurrentCardUid(String currentCardUid);
}
