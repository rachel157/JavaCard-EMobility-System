package com.xanhsm.dto;

public record UpsertBatteryRequest(
        String batterySerial,
        Long stationId,
        Integer soc
) {
}
