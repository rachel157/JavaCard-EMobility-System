package com.xanhsm.dto;

public record UpsertVehicleRequest(
        String vehicleId,
        Long stationId,
        String model,
        String batterySerial,
        Integer batterySoc,
        String status
) {
}
